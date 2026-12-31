package np.paisaledger;

import java.time.DayOfWeek;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.Month;
import java.time.MonthDay;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conservative validation around the original amount/category parser. */
final class VoiceEntryParser {
    private static final Pattern NOT_TRANSACTION = Pattern.compile(
        "\\b(will|would|should|could|might|plan|planning|want|owe|budget|if|pretend|imagine|ignore|not|never|didn't|did not|haven't|tomorrow|next|how|what|why|when|can you)\\b");
    private static final Pattern FINANCIAL = Pattern.compile(
        "\\b(paid|spent|bought|purchased|received|earned|credited|transferred|sent|deposited|cost|fare|fares|salary|wage|income|expense|refund|remittance|invoice|payment)\\b");
    private static final String MONTHS = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)";
    private static final Pattern ISO_DATE = Pattern.compile("[0-9]{4}(?:-[0-9]{2}-|/[0-9]{2}/)[0-9]{2}");
    private static final Pattern NUMERIC_DATE = Pattern.compile("([0-9]{1,2})([/.-])([0-9]{1,2})\\2([0-9]{4})");
    private static final String DAY_OF_MONTH = "([0-9]{1,2})(?:st|nd|rd|th)?";
    private static final Pattern NAMED_DATE = Pattern.compile("(?:" + DAY_OF_MONTH + "\\s+(?:of\\s+)?(" + MONTHS
        + ")|(" + MONTHS + ")\\.?\\s+" + DAY_OF_MONTH + ")(?:,?\\s+([0-9]{4}))?");
    private static final List<String> DAY_COUNTS = List.of("zero", "one", "two", "three", "four", "five",
        "six", "seven", "eight", "nine", "ten", "eleven", "twelve");
    private static final Pattern AGO = Pattern.compile("(a|an|[0-9]{1,4}|" + String.join("|", DAY_COUNTS)
        + ")\\s+(day|week|month)s?\\s+ago");
    private static final Pattern WEEKDAY = Pattern.compile("(last|this|on)\\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday)");
    private static final Pattern DATE_CUE = Pattern.compile(
        "\\b(?:" + ISO_DATE + "|" + NUMERIC_DATE + "|" + NAMED_DATE + "|" + AGO + "|" + WEEKDAY
            + "|day before yesterday|last night|yesterday|today|this morning|this afternoon|this evening"
            + "|tomorrow|last week|last month)\\b");

    private VoiceEntryParser() {}

    static boolean hasFinancialEvidence(String text) {
        return hasFinancialEvidence(text, null);
    }

    static boolean hasFinancialEvidence(String text, Pattern additionalCues) {
        String normalized = TransactionParser.normalizeDigits(text);
        if (normalized.isBlank() || normalized.contains("?") || NOT_TRANSACTION.matcher(normalized).find()) return false;
        if (normalized.matches(".*\\b(usd|dollars?|eur|euros?|gbp|pounds?)\\b.*")) return false;
        if (additionalCues != null && additionalCues.matcher(normalized).find()
            && TransactionParser.containsNumber(normalized)) return true;
        var draft = TransactionParser.parse(text, List.of());
        boolean shorthand = draft.category() != TransactionParser.Category.OTHER
            && normalized.matches(".*\\b(npr|rs|rupees?|paisa)\\b.*");
        boolean amountEvidence = draft.paisa() != null || normalized.matches(".*[0-9].*");
        return amountEvidence && (shorthand || FINANCIAL.matcher(normalized).find());
    }

    static SmartParser.Suggestion parse(String text, List<TransactionParser.Preference> preferences,
                                        LocalDate today, String defaultWallet) {
        if (!hasFinancialEvidence(text)) return null;
        String amountText = DATE_CUE.matcher(TransactionParser.normalizeDigits(text)).replaceAll(" ");
        var draft = TransactionParser.parse(amountText, preferences);
        if (draft.paisa() == null || draft.kind() == null) return null;
        LocalDate date;
        try {
            date = spokenDate(text, today);
        } catch (RuntimeException error) {
            return null;
        }
        if (date.isAfter(today)) return null;
        return new SmartParser.Suggestion(draft, date, title(text, draft.category(), draft.kind()),
            wallet(text, defaultWallet));
    }

    static LocalDate spokenDate(String text, LocalDate today) {
        Matcher dates = DATE_CUE.matcher(TransactionParser.normalizeDigits(text));
        return dates.find() ? resolveDate(dates.group(), today) : today;
    }

    static LocalDate unambiguousDate(String text, LocalDate today) {
        Matcher dates = DATE_CUE.matcher(TransactionParser.normalizeDigits(text));
        LocalDate result = null;
        while (dates.find()) {
            LocalDate candidate;
            try {
                candidate = resolveDate(dates.group(), today);
            } catch (DateTimeException invalidDate) {
                return null;
            }
            if (result != null && !result.equals(candidate)) return null;
            result = candidate;
        }
        return result;
    }

    private static LocalDate resolveDate(String expression, LocalDate today) {
        if (ISO_DATE.matcher(expression).matches()) return LocalDate.parse(expression.replace('/', '-'));
        Matcher numeric = NUMERIC_DATE.matcher(expression);
        if (numeric.matches()) {
            int first = Integer.parseInt(numeric.group(1));
            int middle = Integer.parseInt(numeric.group(3));
            int year = Integer.parseInt(numeric.group(4));
            return middle > 12 ? LocalDate.of(year, first, middle) : LocalDate.of(year, middle, first);
        }
        Matcher named = NAMED_DATE.matcher(expression);
        if (named.matches()) {
            String monthName = named.group(2) != null ? named.group(2) : named.group(3);
            int day = Integer.parseInt(named.group(1) != null ? named.group(1) : named.group(4));
            for (Month month : Month.values()) {
                if (month.getDisplayName(TextStyle.FULL, Locale.ENGLISH).toLowerCase(Locale.ROOT).startsWith(monthName)) {
                    if (named.group(5) != null) return LocalDate.of(Integer.parseInt(named.group(5)), month, day);
                    MonthDay annual = MonthDay.of(month, day);
                    int year = today.getYear();
                    if (annual.compareTo(MonthDay.from(today)) > 0) year--;
                    while (!annual.isValidYear(year)) year--;
                    return annual.atYear(year);
                }
            }
        }
        Matcher ago = AGO.matcher(expression);
        if (ago.matches()) {
            String count = ago.group(1);
            int words = DAY_COUNTS.indexOf(count);
            int number = switch (count) {
                case "a", "an" -> 1;
                default -> words >= 0 ? words : Integer.parseInt(count);
            };
            return SmartParser.date("-" + number + ago.group(2).charAt(0), today);
        }
        Matcher weekday = WEEKDAY.matcher(expression);
        if (weekday.matches()) {
            DayOfWeek day = DayOfWeek.valueOf(weekday.group(2).toUpperCase(Locale.ROOT));
            return switch (weekday.group(1)) {
                case "last" -> today.with(TemporalAdjusters.previous(day));
                case "this" -> today.with(day);
                default -> today.with(TemporalAdjusters.previousOrSame(day));
            };
        }
        return switch (expression) {
            case "day before yesterday" -> today.minusDays(2);
            case "last night", "yesterday" -> today.minusDays(1);
            case "tomorrow" -> today.plusDays(1);
            case "last week" -> today.minusWeeks(1);
            case "last month" -> today.minusMonths(1);
            default -> today;
        };
    }

    static String wallet(String text, String fallback) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (String name : List.of("eSewa", "Khalti", "Fonepay", "connectIPS", "IME Pay", "Cash", "Credit card", "Debit card")) {
            if (Pattern.compile("\\b" + Pattern.quote(name.toLowerCase(Locale.ROOT)) + "\\b").matcher(lower).find()) return name;
        }
        Matcher bank = Pattern.compile("(?i)\\b(?:using|via|through|with|from my|from|into my|to my)\\s+([a-z][a-z ]{0,35}?\\bbank)\\b").matcher(text);
        return bank.find() ? bank.group(1).trim() : fallback;
    }

    static String title(String text, TransactionParser.Category category, TransactionParser.Kind kind) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (String subject : List.of("lunch", "dinner", "breakfast", "coffee", "tea", "bus fare", "taxi", "groceries",
            "vegetables", "shoes", "rent", "internet", "electricity", "medicine", "tuition", "salary", "refund", "remittance")) {
            if (Pattern.compile("\\b" + subject + "\\b").matcher(lower).find()) {
                return Character.toUpperCase(subject.charAt(0)) + subject.substring(1);
            }
        }
        return category == TransactionParser.Category.OTHER
            ? (kind == TransactionParser.Kind.INCOME ? "Payment received" : "Payment") : category.label();
    }
}
