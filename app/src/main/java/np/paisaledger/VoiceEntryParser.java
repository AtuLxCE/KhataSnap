package np.paisaledger;

import java.time.LocalDate;
import java.time.Month;
import java.time.format.TextStyle;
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
    private static final String MONTHS = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)";
    private static final Pattern NAMED_DATE = Pattern.compile("(?i)\\b(?:([0-9]{1,2})(?:st|nd|rd|th)?\\s+(" + MONTHS
        + ")|(" + MONTHS + ")\\s+([0-9]{1,2})(?:st|nd|rd|th)?)(?:,?\\s+([0-9]{4}))?\\b");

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
        String amountText = text.replaceAll("\\b[0-9]{4}-[0-9]{2}-[0-9]{2}\\b", "")
            .replaceAll("(?i)\\b([0-9]+|one|two|three|four|five|six|seven)\\s+(days?|weeks?|months?)\\s+ago\\b", "");
        amountText = NAMED_DATE.matcher(amountText).replaceAll("");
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
        String lower = text.toLowerCase(Locale.ROOT);
        Matcher iso = Pattern.compile("\\b[0-9]{4}-[0-9]{2}-[0-9]{2}\\b").matcher(lower);
        if (iso.find()) return LocalDate.parse(iso.group());
        Matcher named = NAMED_DATE.matcher(lower);
        if (named.find()) {
            String month = named.group(2) != null ? named.group(2) : named.group(3);
            int day = Integer.parseInt(named.group(1) != null ? named.group(1) : named.group(4));
            for (Month candidate : Month.values()) {
                if (candidate.getDisplayName(TextStyle.FULL, Locale.ENGLISH).toLowerCase(Locale.ROOT).startsWith(month)) {
                    int year = named.group(5) != null ? Integer.parseInt(named.group(5)) : today.getYear();
                    LocalDate result = LocalDate.of(year, candidate, day);
                    return named.group(5) == null && result.isAfter(today) ? result.minusYears(1) : result;
                }
            }
        }
        if (lower.contains("day before yesterday")) return today.minusDays(2);
        if (lower.contains("yesterday")) return today.minusDays(1);
        if (lower.contains("tomorrow")) return today.plusDays(1);
        Matcher ago = Pattern.compile("\\b([0-9]+|one|two|three|four|five|six|seven) (days?|weeks?|months?) ago\\b").matcher(lower);
        if (ago.find()) {
            List<String> words = List.of("zero", "one", "two", "three", "four", "five", "six", "seven");
            int count = words.contains(ago.group(1)) ? words.indexOf(ago.group(1)) : Integer.parseInt(ago.group(1));
            return SmartParser.date("-" + count + ago.group(2).charAt(0), today);
        }
        Matcher weekday = Pattern.compile("\\blast (monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b").matcher(lower);
        if (weekday.find()) return SmartParser.date("last-" + weekday.group(1).substring(0, 3), today);
        if (lower.contains("last week") || lower.contains("a week ago")) return today.minusWeeks(1);
        if (lower.contains("last month")) return today.minusMonths(1);
        return today;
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
            ? (kind == TransactionParser.Kind.INCOME ? "Payment received" : "Payment") : category.label;
    }
}
