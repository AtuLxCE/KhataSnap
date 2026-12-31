package np.paisaledger;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TransactionParser {
    enum Kind { EXPENSE, INCOME }

    record Category(String id, String label, Kind kind, Set<String> cues) {
        static final int MAX_NAME = 48;
        private static final String CUSTOM_PREFIX = "custom:";
        static final Category FOOD = builtIn("FOOD", "Food & drink", Kind.EXPENSE, "food lunch dinner breakfast coffee tea momo khaja");
        static final Category TRANSPORT = builtIn("TRANSPORT", "Transport", Kind.EXPENSE, "bus taxi cab pathao indrive petrol diesel fare");
        static final Category GROCERIES = builtIn("GROCERIES", "Groceries", Kind.EXPENSE, "grocery groceries vegetable vegetables rice milk");
        static final Category SHOPPING = builtIn("SHOPPING", "Shopping", Kind.EXPENSE, "shopping clothes shoes");
        static final Category BILLS = builtIn("BILLS", "Home & bills", Kind.EXPENSE, "rent internet electricity water utility recharge");
        static final Category HEALTH = builtIn("HEALTH", "Health", Kind.EXPENSE, "hospital doctor pharmacy medicine");
        static final Category EDUCATION = builtIn("EDUCATION", "Education", Kind.EXPENSE, "school tuition course college");
        static final Category SALARY = builtIn("SALARY", "Salary", Kind.INCOME, "salary wage");
        static final Category BUSINESS = builtIn("BUSINESS", "Business & freelance", Kind.INCOME, "freelance freelancing business profit");
        static final Category GIFT = builtIn("GIFT", "Gift & remittance", Kind.INCOME, "gift remittance");
        static final Category OTHER = builtIn("OTHER", "Other", null, "");
        private static final List<Category> BUILT_INS = List.of(FOOD, TRANSPORT, GROCERIES, SHOPPING, BILLS,
            HEALTH, EDUCATION, SALARY, BUSINESS, GIFT, OTHER);

        private static Category builtIn(String id, String label, Kind kind, String cues) {
            return new Category(id, label, kind, Set.copyOf(Arrays.asList(cues.split(" "))));
        }

        static List<Category> builtIns() { return BUILT_INS; }

        static Category builtIn(String id) {
            for (Category category : BUILT_INS) {
                if (category.id.equals(id)) return category;
            }
            throw new IllegalArgumentException("Unknown built-in category");
        }

        static Category newCustom(String label, Kind kind) {
            return custom(CUSTOM_PREFIX + UUID.randomUUID(), label, kind);
        }

        static Category custom(String id, String label, Kind kind) {
            if (!id.startsWith(CUSTOM_PREFIX) || kind == null
                || !id.equals(CUSTOM_PREFIX + UUID.fromString(id.substring(CUSTOM_PREFIX.length())))) {
                throw new IllegalArgumentException("Invalid custom category");
            }
            if (label.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Enter a single-line category name.");
            }
            String name = label.replaceAll("[\\p{Zs} ]+", " ").trim();
            if (name.isEmpty() || name.length() > MAX_NAME) {
                throw new IllegalArgumentException("Enter a category name of up to " + MAX_NAME + " characters.");
            }
            String key = nameKey(name);
            for (Category option : BUILT_INS) {
                if (option.appliesTo(kind) && nameKey(option.label).equals(key)) {
                    throw new IllegalArgumentException("A category with this name already exists.");
                }
            }
            return new Category(id, name, kind, Set.of());
        }

        static String nameKey(String label) {
            return Normalizer.normalize(label, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        }

        boolean isCustom() { return id.startsWith(CUSTOM_PREFIX); }
        boolean appliesTo(Kind type) { return kind == null || kind == type; }
    }

    record Draft(Long paisa, Kind kind, Category category) {}
    record Preference(String key, Kind kind, Category category) {}
    record WordCorrection(String heard, String corrected) {}
    private record Amount(long paisa, boolean marked) {}

    private static final String DIGITS = "(?:[0-9]+(?:,[0-9]{2,3})+|[0-9]+)(?:\\.[0-9]{1,2})?";
    private static final Pattern TOKEN = Pattern.compile(DIGITS + "|[\\p{L}\\p{M}]+|[₹₨]");
    private static final Pattern ENTERED = Pattern.compile(
        "(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,2}(?:,[0-9]{2})*,[0-9]{3})(?:\\.[0-9]{1,2})?");
    private static final Set<String> CURRENCY = Set.of("rs", "npr", "rupee", "rupees", "₹", "₨");
    private static final Set<String> INCOME_WORDS = words("income earned earn received credited deposit got");
    private static final Set<String> EXPENSE_WORDS = words("expense spent spend paid bought purchased");
    private static final Set<String> PAISA = Set.of("paisa", "paise");
    private static final Set<String> FILLERS = words("i a an the for to on from my of by and yesterday today please");
    private static final Map<String, Integer> NUMBERS = numbers();
    private static final Map<String, Integer> SCALES = Map.of(
        "hundred", 100, "thousand", 1000, "lakh", 100000, "lac", 100000, "million", 1000000,
        "crore", 10000000);

    private static Set<String> words(String text) {
        return new HashSet<>(Arrays.asList(text.split(" ")));
    }

    private static Map<String, Integer> numbers() {
        Map<String, Integer> result = new HashMap<>();
        String[] english = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(" ");
        for (int i = 0; i < english.length; i++) result.put(english[i], i);
        String[] tens = "twenty thirty forty fifty sixty seventy eighty ninety".split(" ");
        for (int i = 0; i < tens.length; i++) result.put(tens[i], (i + 2) * 10);
        return result;
    }

    static String normalizeDigits(String text) {
        return normalizeSpelling(text).toLowerCase(Locale.ROOT);
    }

    private static String normalizeSpelling(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC);
        StringBuilder result = new StringBuilder();
        normalized.codePoints().forEach(point -> {
            int digit = Character.digit(point, 10);
            result.appendCodePoint(digit >= 0 ? '0' + digit : point);
        });
        return result.toString();
    }

    private static List<String> tokens(String text) {
        List<String> result = new ArrayList<>();
        Matcher matcher = TOKEN.matcher(normalizeDigits(text));
        while (matcher.find()) result.add(matcher.group());
        return result;
    }

    static Long enteredPaisa(String text) {
        String number = normalizeDigits(text.trim());
        if (!ENTERED.matcher(number).matches()) return null;
        try {
            long paisa = new BigDecimal(number.replace(",", "")).movePointRight(2).longValueExact();
            return paisa > 0 && paisa <= 999_999_999_99L ? paisa : null;
        } catch (ArithmeticException ex) {
            return null;
        }
    }

    private static boolean numeral(String token) {
        return Character.isDigit(token.charAt(0)) || NUMBERS.containsKey(token) || SCALES.containsKey(token);
    }

    static boolean containsNumber(String text) {
        return tokens(text).stream().anyMatch(TransactionParser::numeral);
    }

    private static Long amount(List<String> tokens) {
        List<Amount> amounts = new ArrayList<>();
        for (int i = 0; i < tokens.size();) {
            if (!numeral(tokens.get(i))) {
                i++;
                continue;
            }
            int start = i;
            BigDecimal total = BigDecimal.ZERO;
            BigDecimal group = BigDecimal.ZERO;
            int lastScale = Integer.MAX_VALUE;
            boolean groupStarted = false;
            while (i < tokens.size()) {
                String token = tokens.get(i);
                Integer scale = SCALES.get(token);
                if (scale != null) {
                    if (scale == 100) {
                        group = (groupStarted ? group : BigDecimal.ONE).multiply(BigDecimal.valueOf(scale));
                    } else {
                        if (scale >= lastScale) break;
                        total = total.add((groupStarted ? group : BigDecimal.ONE).multiply(BigDecimal.valueOf(scale)));
                        group = BigDecimal.ZERO;
                        groupStarted = false;
                        lastScale = scale;
                        i++;
                        continue;
                    }
                } else if (numeral(token)) {
                    BigDecimal value = NUMBERS.containsKey(token) ? BigDecimal.valueOf(NUMBERS.get(token))
                        : new BigDecimal(token.replace(",", ""));
                    if (groupStarted && group.signum() != 0 &&
                        !(value.compareTo(BigDecimal.TEN) < 0 && group.remainder(BigDecimal.TEN).signum() == 0
                            || group.remainder(BigDecimal.valueOf(100)).signum() == 0 && value.compareTo(BigDecimal.valueOf(100)) < 0)) break;
                    group = group.add(value);
                } else if ("and".equals(token) && i > start && i + 1 < tokens.size()
                    && SCALES.containsKey(tokens.get(i - 1)) && numeral(tokens.get(i + 1))) {
                    i++;
                    continue;
                } else break;
                groupStarted = true;
                i++;
            }
            BigDecimal value = total.add(group);
            if (i + 1 < tokens.size() && "point".equals(tokens.get(i))) {
                String fraction = fractionToken(tokens.get(i + 1));
                if (!fraction.isEmpty()) {
                    i += 2;
                    if (fraction.length() == 1 && i < tokens.size()) {
                        String next = fractionToken(tokens.get(i));
                        if (next.length() == 1) {
                            fraction += next;
                            i++;
                        }
                    }
                    value = value.add(new BigDecimal("0." + fraction));
                }
            }
            boolean marked = (start > 0 && CURRENCY.contains(tokens.get(start - 1)))
                || (i < tokens.size() && CURRENCY.contains(tokens.get(i)));
            if (i < tokens.size() && PAISA.contains(tokens.get(i))) {
                if (start > 0 && CURRENCY.contains(tokens.get(start - 1)) && !amounts.isEmpty()
                    && value.signum() > 0 && value.compareTo(BigDecimal.valueOf(100)) < 0 && value.scale() == 0) {
                    Amount rupees = amounts.remove(amounts.size() - 1);
                    amounts.add(new Amount(rupees.paisa + value.longValueExact(), true));
                    i++;
                    continue;
                }
                value = value.movePointLeft(2);
                marked = true;
            }
            Long paisa = enteredPaisa(value.stripTrailingZeros().toPlainString());
            if (paisa != null) amounts.add(new Amount(paisa, marked));
        }
        if (amounts.size() == 1) return amounts.get(0).paisa;
        List<Amount> marked = amounts.stream().filter(Amount::marked).collect(java.util.stream.Collectors.toList());
        return marked.size() == 1 ? marked.get(0).paisa : null;
    }

    private static String fractionToken(String token) {
        if (token.matches("[0-9]{1,2}")) return token;
        Integer value = NUMBERS.get(token);
        return value != null && value < 100 ? value.toString() : "";
    }

    static WordCorrection wordCorrection(String heard, String displayed, String corrected) {
        List<String> source = tokens(heard);
        Matcher baseline = TOKEN.matcher(normalizeSpelling(displayed));
        Matcher target = TOKEN.matcher(normalizeSpelling(corrected));
        WordCorrection result = null;
        for (int i = 0; i < source.size(); i++) {
            if (!baseline.find() || !target.find()) return null;
            String original = source.get(i);
            String replacement = target.group();
            if (baseline.group().equals(replacement)) continue;
            if (result != null || !learnableWord(original) || !learnableWord(normalizeDigits(replacement))) return null;
            result = new WordCorrection(original, replacement);
        }
        return baseline.find() || target.find() ? null : result;
    }

    private static boolean learnableWord(String word) {
        return word.length() >= 2 && word.codePoints().allMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.LATIN)
            && !numeral(word)
            && !CURRENCY.contains(word) && !PAISA.contains(word) && !"point".equals(word) && !FILLERS.contains(word)
            && !INCOME_WORDS.contains(word) && !EXPENSE_WORDS.contains(word);
    }

    static String correctTranscript(String transcript, Map<String, String> corrections) {
        if (corrections.isEmpty()) return transcript;
        Matcher matcher = TOKEN.matcher(transcript);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            String token = matcher.group();
            String replacement = corrections.get(normalizeDigits(token));
            matcher.appendReplacement(result, Matcher.quoteReplacement(
                replacement != null && learnableWord(normalizeDigits(replacement)) ? replacement : token));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    static String learningKey(String text) {
        Set<String> key = new TreeSet<>();
        for (String token : tokens(text)) {
            if (!numeral(token) && !CURRENCY.contains(token) && !PAISA.contains(token) && !"point".equals(token) && !FILLERS.contains(token)) key.add(token);
        }
        return String.join(" ", key);
    }

    static Draft parse(String transcript, List<Preference> preferences) {
        List<String> pieces = tokens(transcript);
        Long amount = amount(pieces);
        Set<String> text = new HashSet<>(pieces);
        boolean income = text.stream().anyMatch(INCOME_WORDS::contains);
        boolean expense = text.stream().anyMatch(EXPENSE_WORDS::contains);
        Kind kind = income == expense ? null : (income ? Kind.INCOME : Kind.EXPENSE);
        Category category = Category.OTHER;
        int best = 0;
        boolean tied = false;
        for (Category candidate : Category.builtIns()) {
            if (kind != null && candidate.kind != kind) continue;
            int hits = (int) candidate.cues.stream().filter(text::contains).count();
            if (hits > best) {
                best = hits;
                category = candidate;
                tied = false;
            } else if (hits > 0 && hits == best) {
                tied = true;
            }
        }
        if (tied) category = Category.OTHER;
        if (kind == null && !income && !expense) kind = category.kind;

        Preference learned = match(learningKey(transcript), preferences);
        if (learned != null) {
            kind = learned.kind;
            category = learned.category;
        }
        return new Draft(amount, kind, category);
    }

    private static Preference match(String key, List<Preference> preferences) {
        if (key.isEmpty()) return null;
        Set<String> input = words(key);
        Preference winner = null;
        double best = 0.74;
        boolean ambiguous = false;
        for (Preference preference : preferences) {
            if (preference.key.equals(key)) return preference;
            Set<String> previous = words(preference.key);
            int overlap = (int) input.stream().filter(previous::contains).count();
            double score = (double) overlap / (input.size() + previous.size() - overlap);
            if (overlap >= 2 && score > best) {
                winner = preference;
                best = score;
                ambiguous = false;
            } else if (winner != null && score == best
                && (preference.kind != winner.kind || !preference.category.equals(winner.category))) {
                ambiguous = true;
            }
        }
        return ambiguous ? null : winner;
    }
}
