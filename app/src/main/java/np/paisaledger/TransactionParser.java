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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TransactionParser {
    enum Kind { EXPENSE, INCOME }

    enum Category {
        FOOD("Food & drink", Kind.EXPENSE, "food lunch dinner breakfast coffee tea momo khaja चिया कफी खाजा खाना मम रेस्टुरेन्ट लन्च लञ्च लन्स"),
        TRANSPORT("Transport", Kind.EXPENSE, "bus taxi cab pathao indrive petrol diesel fare यातायात भाडा बस ट्याक्सी पेट्रोल पठाओ"),
        GROCERIES("Groceries", Kind.EXPENSE, "grocery groceries vegetable vegetables rice milk तरकारी दुध दूध चामल किराना ग्रोसरी ग्रोसराइ"),
        SHOPPING("Shopping", Kind.EXPENSE, "shopping clothes shoes कपडा लुगा जुत्ता"),
        BILLS("Home & bills", Kind.EXPENSE, "rent internet electricity water utility recharge बिजुली इन्टरनेट रिचार्ज घरभाडा बत्ती"),
        HEALTH("Health", Kind.EXPENSE, "hospital doctor pharmacy medicine औषधि औषधी अस्पताल डाक्टर"),
        EDUCATION("Education", Kind.EXPENSE, "school tuition course college किताब विद्यालय स्कुल कलेज पढाइ"),
        SALARY("Salary", Kind.INCOME, "salary wage तलब पारिश्रमिक स्यालरी"),
        BUSINESS("Business & freelance", Kind.INCOME, "freelance freelancing business profit नाफा व्यापार फ्रीलान्स फ्रिलेन्स फ्रिलान्स"),
        GIFT("Gift & remittance", Kind.INCOME, "gift remittance उपहार रेमिट्यान्स"),
        OTHER("Other", null, "");

        final String label;
        final Kind kind;
        final Set<String> cues;

        Category(String label, Kind kind, String cues) {
            this.label = label;
            this.kind = kind;
            this.cues = Set.copyOf(Arrays.asList(cues.split(" ")));
        }
    }

    record Draft(Long paisa, Kind kind, Category category) {}
    record Preference(String key, Kind kind, Category category) {}
    record WordCorrection(String heard, String corrected) {}
    private record Amount(long paisa, boolean marked) {}

    private static final String DIGITS = "(?:[0-9]+(?:,[0-9]{2,3})+|[0-9]+)(?:\\.[0-9]{1,2})?";
    private static final Pattern TOKEN = Pattern.compile(DIGITS + "|[\\p{L}\\p{M}]+|[₹₨]");
    private static final Pattern ENTERED = Pattern.compile(
        "(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,2}(?:,[0-9]{2})*,[0-9]{3})(?:\\.[0-9]{1,2})?");
    private static final Set<String> CURRENCY = Set.of(
        "रुपैयाँ", "रूपैयाँ", "रुपया", "रूपया", "रुपैया", "रूपैया", "रुपये", "रुपिया", "रुपियाँ", "रुपैँया",
        "रुपैंया", "रुपियाँमा", "रुपैयाँको", "रु", "rs", "npr", "rupee", "rupees", "rsd", "रुपिज", "रूपी", "₹", "₨");
    private static final Set<String> INCOME_WORDS = words(
        "income earned earn received credited deposit got आम्दानी कमाएँ कमाए कमाइ कमाई पाएँ पाए पाएको आय जम्मा इन्कम");
    private static final Set<String> EXPENSE_WORDS = words(
        "expense spent spend paid bought purchased खर्च तिरेँ तिरे तिरें तिरियो किने किनें किनेँ किनेको गयो खर्चियो पे");
    private static final Set<String> PAISA = Set.of("पैसा", "paisa", "paise");
    private static final Set<String> DECIMAL_WORD = Set.of("point", "दशमलव");
    private static final Set<String> FILLERS = words(
        "i a an the for to on from my of by and yesterday today please yesterday मैले मलाई आज हिजो अस्ति को मा र लाई भयो गरेको");
    private static final Map<String, Integer> NUMBERS = numbers();
    private static final Map<String, Integer> SCALES = Map.ofEntries(
        Map.entry("सय", 100), Map.entry("सौ", 100), Map.entry("hundred", 100),
        Map.entry("हजार", 1000), Map.entry("thousand", 1000),
        Map.entry("लाख", 100000), Map.entry("lakh", 100000), Map.entry("lac", 100000),
        Map.entry("करोड", 10000000), Map.entry("crore", 10000000));

    private static Set<String> words(String text) {
        return new HashSet<>(Arrays.asList(text.split(" ")));
    }

    private static Map<String, Integer> numbers() {
        Map<String, Integer> result = new HashMap<>();
        String nepali = "शून्य एक दुई तीन चार पाँच छ सात आठ नौ दस एघार बाह्र तेह्र चौध पन्ध्र सोह्र सत्र अठार उन्नाइस बीस "
            + "एक्काइस बाइस तेइस चौबीस पच्चीस छब्बीस सत्ताइस अठ्ठाइस उनन्तीस तीस "
            + "एकतीस बत्तीस तेत्तीस चौँतीस पैँतीस छत्तीस सैँतीस अठतीस उनन्चालीस चालीस "
            + "एकचालीस बयालीस त्रिचालीस चवालीस पैँतालीस छयालीस सड्चालीस अठचालीस उनन्चास पचास "
            + "एकाउन्न बाउन्न त्रिपन्न चौवन्न पचपन्न छपन्न सन्ताउन्न अन्ठाउन्न उनन्साठी साठी "
            + "एकसट्ठी बयसट्ठी त्रिसट्ठी चौँसट्ठी पैँसट्ठी छैसट्ठी सतसट्ठी अठसट्ठी उनन्सत्तरी सत्तरी "
            + "एकहत्तर बहत्तर त्रिहत्तर चौहत्तर पचहत्तर छयहत्तर सतहत्तर अठहत्तर उनासी असी "
            + "एकासी बयासी त्रियासी चौरासी पचासी छयासी सतासी अठासी उनान्नब्बे नब्बे "
            + "एकानब्बे बयानब्बे त्रियानब्बे चौरानब्बे पन्चानब्बे छयानब्बे सन्तानब्बे अन्ठानब्बे उनान्सय";
        String[] nepaliWords = nepali.split(" ");
        for (int i = 0; i < nepaliWords.length; i++) result.put(nepaliWords[i], i);
        String[] english = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(" ");
        for (int i = 0; i < english.length; i++) result.put(english[i], i);
        String[] tens = "twenty thirty forty fifty sixty seventy eighty ninety".split(" ");
        for (int i = 0; i < tens.length; i++) result.put(tens[i], (i + 2) * 10);
        result.putAll(Map.ofEntries(Map.entry("दश", 10), Map.entry("पांच", 5), Map.entry("बिस", 20),
            Map.entry("पच्चिस", 25), Map.entry("चौबिस", 24), Map.entry("उनन्तिस", 29),
            Map.entry("एकसय", 100), Map.entry("दुईसय", 200), Map.entry("तीनसय", 300),
            Map.entry("चारसय", 400), Map.entry("पाँचसय", 500), Map.entry("पैंतीस", 35), Map.entry("पैंतालीस", 45), Map.entry("पन्चानब्बे", 95),
            Map.entry("dui", 2), Map.entry("tin", 3), Map.entry("pach", 5), Map.entry("paanch", 5)));
        return result;
    }

    static String normalizeDigits(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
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
            if (i + 1 < tokens.size() && DECIMAL_WORD.contains(tokens.get(i))) {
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

    static WordCorrection wordCorrection(String heard, String corrected) {
        List<String> source = tokens(heard);
        List<String> target = tokens(corrected);
        if (source.size() != target.size()) return null;
        WordCorrection result = null;
        for (int i = 0; i < source.size(); i++) {
            String original = source.get(i);
            String replacement = target.get(i);
            if (original.equals(replacement)) continue;
            if (result != null || !learnableWord(original) || !learnableWord(replacement)) return null;
            result = new WordCorrection(original, replacement);
        }
        return result;
    }

    private static boolean learnableWord(String word) {
        return word.length() >= 2 && Character.isLetter(word.codePointAt(0)) && !numeral(word)
            && !CURRENCY.contains(word) && !PAISA.contains(word) && !DECIMAL_WORD.contains(word) && !FILLERS.contains(word)
            && !INCOME_WORDS.contains(word) && !EXPENSE_WORDS.contains(word);
    }

    static String correctTranscript(String transcript, Map<String, String> corrections) {
        if (corrections.isEmpty()) return transcript;
        Matcher matcher = TOKEN.matcher(transcript);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            String token = matcher.group();
            String replacement = corrections.getOrDefault(normalizeDigits(token), token);
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    static String learningKey(String text) {
        Set<String> key = new TreeSet<>();
        for (String token : tokens(text)) {
            if (!numeral(token) && !CURRENCY.contains(token) && !PAISA.contains(token) && !DECIMAL_WORD.contains(token) && !FILLERS.contains(token)) key.add(stem(token));
        }
        return String.join(" ", key);
    }

    private static String stem(String token) {
        for (String suffix : List.of("बाट", "लाई", "को", "मा")) {
            if (token.endsWith(suffix) && token.length() > suffix.length() + 1) {
                return token.substring(0, token.length() - suffix.length());
            }
        }
        return token;
    }

    static Draft parse(String transcript, List<Preference> preferences) {
        List<String> pieces = tokens(transcript);
        Long amount = amount(pieces);
        Set<String> text = new HashSet<>(pieces);
        pieces.stream().map(TransactionParser::stem).forEach(text::add);
        boolean income = text.stream().anyMatch(INCOME_WORDS::contains);
        boolean expense = text.stream().anyMatch(EXPENSE_WORDS::contains);
        Kind kind = income == expense ? null : (income ? Kind.INCOME : Kind.EXPENSE);
        Category category = Category.OTHER;
        int best = 0;
        boolean tied = false;
        for (Category candidate : Category.values()) {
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
                && (preference.kind != winner.kind || preference.category != winner.category)) {
                ambiguous = true;
            }
        }
        return ambiguous ? null : winner;
    }
}
