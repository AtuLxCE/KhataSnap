package np.paisaledger;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Month;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SmartParser {
    private static final Pattern OFFSET = Pattern.compile("([+-][0-9]{1,4})([dwm])");
    private static final Pattern WEEKDAY = Pattern.compile("(last|next)-([a-z]{3})");
    private static final String MONTH_NAME = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|"
        + "jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?";
    private static final Pattern WRITTEN_DATE = Pattern.compile(
        "\\b(?:(?<iso>[0-9]{4}-[0-9]{2}-[0-9]{2})|(?<day>today|yesterday|tomorrow)"
            + "|(?<direction>last|next) (?<weekday>mon(?:day)?|tue(?:sday)?|wed(?:nesday)?|thu(?:rsday)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)"
            + "|(?<count>a|an|one|two|three|four|five|six|seven|eight|nine|ten|[0-9]{1,4}) (?<unit>day|week|month)s? ago"
            + "|(?<monthFirst>" + MONTH_NAME + ") (?<dayAfter>[0-9]{1,2})(?:st|nd|rd|th)?(?:,? (?<yearAfter>[0-9]{4}))?"
            + "|(?<dayBefore>[0-9]{1,2})(?:st|nd|rd|th)? (?<monthLast>" + MONTH_NAME + ")(?:,? (?<yearLast>[0-9]{4}))?)\\b");
    private static final List<String> NUMBER_WORDS = List.of(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten");
    private static final Pattern PROSPECTIVE = Pattern.compile(
        "^(?:i (?:will|plan to|intend to|am going to)|i['’]ll|how much would|what would|would i)\\b");
    private static final Pattern COMPLETED = Pattern.compile(
        "\\b(?:paid|spent|bought|purchased|received|credited|refunded|transferred)\\b");
    private static final Pattern DIGIT = Pattern.compile("[0-9]");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+(?:,[0-9]+)*(?:\\.[0-9]+)?");
    private static final Pattern FOREIGN_AMOUNT = Pattern.compile("\\b(?:usd|eur|gbp|inr|aud|cad|jpy|cny)\\s*[0-9]");
    private static final Pattern NPR_AMOUNT = Pattern.compile(
        "\\bnpr\\s*[0-9]|[0-9](?:[.,][0-9]+)*\\s+(?:npr\\b|nepali rupees\\b)");
    private static final Pattern UNIT_PRICE = Pattern.compile(
        "\\b([0-9]{1,5}) (?:[a-z]+ ){1,4}(?:at|for) (?:npr )?([0-9]+(?:,[0-9]+)*(?:\\.[0-9]{1,2})?) (?:rupees? )?(?:each|apiece)\\b");
    private static final Pattern ADJUSTMENT = Pattern.compile(
        "[%+*/]|\\b(?:vat|tax|discount|fee|fees|plus|minus|tip|change|rebate|coupon|share|split|only|off|withheld|interest)\\b");
    private static final Pattern UNCERTAIN = Pattern.compile(
        "\\b(?:will|would|could|might|owe|owed|planned|forgot|unknown|balance|estimate|estimated)\\b");
    private static final Pattern CLIENT_PAYMENT = Pattern.compile("\\bclient (?:has )?paid\\b");
    private static final Pattern CASH_CHANGE = Pattern.compile("\\b(?:as|in) change\\b");
    private static final Pattern REFUND = Pattern.compile("\\brefund(?:ed)?\\b");
    private static final Pattern LOAN_PAYMENT = Pattern.compile("\\b(?:loan principal|loan payment|loan repayment)\\b");
    private static final String SYSTEM = """
        Return an array with one row per completed transaction. The row format is ["EXPENSE" or "INCOME", "CATEGORY", "AMOUNT", "DATE"]. Do not return commentary.
        EXPENSE means money the user paid, INCOME means money the user received. Categories are FOOD for ready-to-eat meals or drinks, TRANSPORT for travel or fuel, GROCERIES for staple food and produce, SHOPPING for clothing or goods, BILLS for utilities and rent, HEALTH for medical costs, EDUCATION for tuition and courses, SALARY for wages, BUSINESS for work invoiced to clients, GIFT for a gift or remittance, OTHER for refunds, entertainment and loans.
        Include terse receipts. Return [] for questions, plans, balances, non-NPR amounts or unknown amounts.
        AMOUNT is the net amount actually paid or received. Write a formula in rupees using digits, decimal points and + - * / ( ). Keep counts, discounts, change, tax and fees on the same row as their payment. One lakh is 100000. Separate payments to different parties into separate rows.
        DATE supports today, yesterday, -Nd (days ago), -Nw (weeks ago), -Nm (months ago), last-mon through last-sun, and YYYY-MM-DD. Apply the note's opening date to subsequent transactions unless another date is specified. If absent use today.

        Examples of input and expected output:
        I paid 5,000 rupees for school fees three weeks ago. => [["EXPENSE","EDUCATION","5000","-3w"]]
        Movie admission: three tickets for NPR 350 each, plus NPR 20 fee. => [["EXPENSE","OTHER","3*350+20","today"]]
        Arrived yesterday: my freelance payment of NPR 8000 minus a 10% service fee. => [["INCOME","BUSINESS","8000*(1-10/100)","yesterday"]]
        Paid 75 for apples and 200 for bus fare last week. => [["EXPENSE","GROCERIES","75","-1w"],["EXPENSE","TRANSPORT","200","-1w"]]
        Would I pay 1000 rupees if I ordered this tomorrow? => []
        The store returned NPR 110 to me today. => [["INCOME","OTHER","110","today"]]
        """.trim();

    private static final String RETRY_INSTRUCTIONS = """
        Use [["EXPENSE" or "INCOME", category, "NPR calculation", "date"]]. Use today, yesterday, YYYY-MM-DD, or a date offset such as -3d. Categories: FOOD meals and drinks, TRANSPORT taxi and fares, GROCERIES food ingredients, SHOPPING goods, BILLS rent/utilities, HEALTH, EDUCATION, SALARY, BUSINESS client fees, GIFT gifts, OTHER miscellaneous.
        Include only the actual cash that changed hands for the user. When a total bill is split equally, one person's share is the total divided by the number of people. Do not make up an amount or turn a balance, a plan, or a question into an entry.
        Example: My own share was one seventh of a 700 rupee lunch bill. => [["EXPENSE","FOOD","700/7","today"]]
        Example: Paid for two hires of 500 rupees each. => [["EXPENSE","OTHER","2*500","today"]]
        Output the JSON array only.
        """.trim();

    record Suggestion(TransactionParser.Draft draft, LocalDate date) {}

    interface Inference {
        String run(String prompt) throws IOException;
    }

    private SmartParser() {}

    static List<Suggestion> parse(String description, LocalDate today, Inference inference) throws IOException {
        String note = description.trim().toLowerCase(Locale.ROOT);
        boolean prospective = PROSPECTIVE.matcher(note).find() && !COMPLETED.matcher(note).find();
        boolean foreignOnly = FOREIGN_AMOUNT.matcher(note).find() && !NPR_AMOUNT.matcher(note).find();
        String first = "You are the data extraction engine for a rupee ledger. Today in Nepal is "
            + today + ".\n" + SYSTEM + "\nToday in Nepal is " + today + ".";
        String raw = inference.run(prompt(description, first));
        if (prospective || foreignOnly) return List.of();
        try {
            List<Suggestion> result = decode(raw, description, today);
            if (!result.isEmpty() || !COMPLETED.matcher(note).find() || !DIGIT.matcher(note).find()) return result;
        } catch (JSONException | IllegalArgumentException | ArithmeticException | DateTimeException error) {
            if (!DIGIT.matcher(note).find()) return List.of();
        }
        String retry = "Convert the note to JSON ledger rows for completed NPR transactions. Today in Nepal is "
            + today + ".\n" + RETRY_INSTRUCTIONS;
        raw = inference.run(prompt(description, retry));
        try {
            List<Suggestion> result = decode(raw, description, today);
            return result.isEmpty() ? simpleEntry(description, note, today) : result;
        } catch (JSONException | IllegalArgumentException | ArithmeticException | DateTimeException error) {
            throw new IOException("LFM3 did not return a valid draft", error);
        }
    }

    private static List<Suggestion> simpleEntry(String description, String note, LocalDate today) {
        if (ADJUSTMENT.matcher(note).find() || UNCERTAIN.matcher(note).find() || note.endsWith("?")) return List.of();
        Matcher numbers = NUMBER.matcher(note);
        if (!numbers.find() || numbers.find()) return List.of();
        TransactionParser.Draft draft = TransactionParser.parse(description, List.of());
        if (draft.paisa() == null || draft.kind() == null) return List.of();
        LocalDate mentioned = dateInDescription(description, today);
        LocalDate day = mentioned == null ? today : mentioned;
        return day.isAfter(today) ? List.of() : List.of(new Suggestion(draft, day));
    }

    private static String prompt(String description, String instructions) {
        // The entry is data. Keep model control tokens out of the message body.
        String safe = description.replace('<', '‹').replace('>', '›');
        return "<|startoftext|><|im_start|>system\n" + instructions
            + "<|im_end|>\n<|im_start|>user\n" + safe
            + "<|im_end|>\n<|im_start|>assistant\n<think></think>";
    }

    static List<Suggestion> decode(String output, String description, LocalDate today) throws JSONException {
        String note = description.trim().toLowerCase(Locale.ROOT);
        JSONArray entries = new JSONArray(output);
        if (entries.length() > 6) throw new IllegalArgumentException("Too many transactions");
        boolean clientPaid = entries.length() == 1 && CLIENT_PAYMENT.matcher(note).find();
        boolean loanPayment = entries.length() == 1 && LOAN_PAYMENT.matcher(note).find();
        int incomeCount = 0;
        for (int i = 0; i < entries.length(); i++) {
            if ("INCOME".equals(entries.getJSONArray(i).getString(0))) incomeCount++;
        }
        boolean refund = incomeCount == 1 && REFUND.matcher(note).find();
        LocalDate unambiguous = entries.length() == 1 ? dateInDescription(description, today) : null;
        Long unitTotal = entries.length() == 1 ? unitPriceTotal(note) : null;
        List<Suggestion> suggestions = new ArrayList<>(entries.length());
        for (int i = 0; i < entries.length(); i++) {
            JSONArray row = entries.getJSONArray(i);
            if (row.length() != 4) throw new IllegalArgumentException("Invalid transaction fields");
            TransactionParser.Kind kind = TransactionParser.Kind.valueOf(row.getString(0));
            TransactionParser.Category category = TransactionParser.Category.valueOf(row.getString(1));
            if (clientPaid) {
                kind = TransactionParser.Kind.INCOME;
                category = TransactionParser.Category.BUSINESS;
            } else if ((kind == TransactionParser.Kind.EXPENSE && loanPayment)
                    || (kind == TransactionParser.Kind.INCOME && refund)) {
                category = TransactionParser.Category.OTHER;
            }
            if (category.kind != null && category.kind != kind) {
                throw new IllegalArgumentException("Category does not match transaction type");
            }
            long paisa = unitTotal == null ? new Arithmetic(row.getString(2)).paisa() : unitTotal;
            LocalDate day = unambiguous != null ? unambiguous : date(row.getString(3), today);
            if (day.isAfter(today)) throw new IllegalArgumentException("Transaction date is in the future");
            suggestions.add(new Suggestion(new TransactionParser.Draft(paisa, kind, category), day));
        }
        if (suggestions.size() == 2 && CASH_CHANGE.matcher(note).find()) {
            Suggestion paid = suggestions.get(0);
            Suggestion change = suggestions.get(1);
            if (paid.draft().kind() == TransactionParser.Kind.EXPENSE
                && change.draft().kind() == TransactionParser.Kind.INCOME && paid.date().equals(change.date())) {
                long net = paid.draft().paisa() - change.draft().paisa();
                if (net <= 0) throw new IllegalArgumentException("Change must be less than the amount paid");
                return List.of(new Suggestion(new TransactionParser.Draft(net, paid.draft().kind(),
                    paid.draft().category()), paid.date()));
            }
        }
        return List.copyOf(suggestions);
    }

    private static Long unitPriceTotal(String note) {
        if (ADJUSTMENT.matcher(note).find()) return null;
        Matcher price = UNIT_PRICE.matcher(note);
        if (!price.find()) return null;
        long quantity = Long.parseLong(price.group(1));
        Long unit = TransactionParser.enteredPaisa(price.group(2));
        if (quantity == 0 || unit == null || price.find()) return null;
        return Math.multiplyExact(quantity, unit);
    }

    private static LocalDate dateInDescription(String description, LocalDate today) {
        Matcher matches = WRITTEN_DATE.matcher(description.toLowerCase(Locale.ROOT));
        if (!matches.find()) return null;
        LocalDate found;
        try {
            if (matches.group("iso") != null) found = LocalDate.parse(matches.group("iso"));
            else if (matches.group("day") != null) found = date(matches.group("day"), today);
            else if (matches.group("weekday") != null) {
                found = date(matches.group("direction") + "-" + matches.group("weekday").substring(0, 3), today);
            } else if (matches.group("count") != null) {
                String value = matches.group("count");
                int count = switch (value) {
                    case "a", "an" -> 1;
                    default -> Character.isDigit(value.charAt(0)) ? Integer.parseInt(value) : NUMBER_WORDS.indexOf(value);
                };
                found = date("-" + count + matches.group("unit").charAt(0), today);
            } else {
                boolean monthFirst = matches.group("monthFirst") != null;
                String month = matches.group(monthFirst ? "monthFirst" : "monthLast").substring(0, 3);
                int day = Integer.parseInt(matches.group(monthFirst ? "dayAfter" : "dayBefore"));
                String year = matches.group(monthFirst ? "yearAfter" : "yearLast");
                Month resolved = java.util.Arrays.stream(Month.values())
                    .filter(value -> value.name().toLowerCase(Locale.ROOT).startsWith(month)).findFirst().orElseThrow();
                found = LocalDate.of(year == null ? today.getYear() : Integer.parseInt(year), resolved, day);
                if (year == null && found.isAfter(today)) found = found.minusYears(1);
            }
        } catch (DateTimeException error) {
            return null;
        }
        return matches.find() ? null : found;
    }

    private static LocalDate date(String value, LocalDate today) {
        if (value.equals("today")) return today;
        if (value.equals("yesterday")) return today.minusDays(1);
        if (value.equals("tomorrow")) return today.plusDays(1);
        Matcher offset = OFFSET.matcher(value);
        if (offset.matches()) {
            int count = Integer.parseInt(offset.group(1));
            return switch (offset.group(2)) {
                case "d" -> today.plusDays(count);
                case "w" -> today.plusWeeks(count);
                default -> today.plusMonths(count);
            };
        }
        Matcher weekday = WEEKDAY.matcher(value);
        if (weekday.matches()) {
            for (DayOfWeek day : DayOfWeek.values()) {
                if (day.name().toLowerCase(Locale.ROOT).startsWith(weekday.group(2))) {
                    return today.with(weekday.group(1).equals("last")
                        ? TemporalAdjusters.previous(day) : TemporalAdjusters.next(day));
                }
            }
        }
        return LocalDate.parse(value);
    }

    private static final class Arithmetic {
        private static final MathContext PRECISION = MathContext.DECIMAL128;
        private final String text;
        private int position;

        Arithmetic(String expression) {
            if (expression.length() > 96) throw new IllegalArgumentException("Expression is too long");
            text = expression.replace(" ", "");
        }

        long paisa() {
            BigDecimal amount = sum();
            if (position != text.length()) throw new IllegalArgumentException("Invalid NPR expression");
            long result = amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
            if (result <= 0) throw new IllegalArgumentException("Amount must be positive");
            return result;
        }

        private BigDecimal sum() {
            BigDecimal amount = product();
            while (true) {
                if (take('+')) amount = amount.add(product(), PRECISION);
                else if (take('-')) amount = amount.subtract(product(), PRECISION);
                else return amount;
            }
        }

        private BigDecimal product() {
            BigDecimal amount = term();
            while (true) {
                if (take('*')) amount = amount.multiply(term(), PRECISION);
                else if (take('/')) amount = amount.divide(term(), PRECISION);
                else return amount;
            }
        }

        private BigDecimal term() {
            if (take('-')) return term().negate();
            if (take('+')) return term();
            if (take('(')) {
                BigDecimal amount = sum();
                if (!take(')')) throw new IllegalArgumentException("Unclosed parentheses");
                return amount;
            }
            int start = position;
            while (position < text.length()) {
                char ch = text.charAt(position);
                if ((ch < '0' || ch > '9') && ch != '.') break;
                position++;
            }
            return new BigDecimal(text.substring(start, position), PRECISION);
        }

        private boolean take(char expected) {
            if (position == text.length() || text.charAt(position) != expected) return false;
            position++;
            return true;
        }
    }
}
