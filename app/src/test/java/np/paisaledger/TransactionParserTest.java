package np.paisaledger;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class TransactionParserTest {
    @Test public void mixedSpeechRecognizesDevanagariAmountAndExpense() {
        var result = TransactionParser.parse("आज lunch मा २५० रुपैयाँ खर्च भयो", List.of());
        assertEquals(Long.valueOf(25000), result.paisa());
        assertEquals(TransactionParser.Kind.EXPENSE, result.kind());
        assertEquals(TransactionParser.Category.FOOD, result.category());
    }

    @Test public void recognizesSpokenNepaliScalesAndSalary() {
        var result = TransactionParser.parse("आज तलब बाह्र हजार पाँच सय रुपैयाँ आयो", List.of());
        assertEquals(Long.valueOf(1250000), result.paisa());
        assertEquals(TransactionParser.Kind.INCOME, result.kind());
        assertEquals(TransactionParser.Category.SALARY, result.category());
    }

    @Test public void ambiguousAmountsRequireUserToEnterAmount() {
        assertNull(TransactionParser.parse("spent 250 and 120 on lunch", List.of()).paisa());
        assertEquals(Long.valueOf(25000),
            TransactionParser.parse("I paid NPR 250 on day 12", List.of()).paisa());
    }

    @Test public void contradictoryTypesRequireReview() {
        assertNull(TransactionParser.parse("received and spent 250", List.of()).kind());
    }

    @Test public void combinesSpokenRupeesAndPaisa() {
        assertEquals(Long.valueOf(10050), TransactionParser.parse("एकसय रुपैयाँ पचास पैसा खर्च", List.of()).paisa());
        assertEquals(Long.valueOf(50), TransactionParser.parse("५० पैसा", List.of()).paisa());
    }

    @Test public void readsSpokenDecimals() {
        assertEquals(Long.valueOf(1255), TransactionParser.parse("spent twelve point five five rupees", List.of()).paisa());
        assertEquals(Long.valueOf(1809), TransactionParser.parse("अठार दशमलव शून्य नौ रुपैयाँ", List.of()).paisa());
    }

    @Test public void feedbackReusesClassificationButNeverTheAmount() {
        var previous = new TransactionParser.Preference(
            TransactionParser.learningKey("मैले पठाओमा १२० रुपैयाँ खर्च गरेँ"),
            TransactionParser.Kind.EXPENSE, TransactionParser.Category.OTHER);
        var result = TransactionParser.parse("मैले पठाओमा ३०० रुपैयाँ खर्च गरेँ", List.of(previous));
        assertEquals(Long.valueOf(30000), result.paisa());
        assertEquals(TransactionParser.Category.OTHER, result.category());
    }

    @Test public void spellingFeedbackChangesOnlyTheSelectedWord() {
        var correction = TransactionParser.wordCorrection("Lons मा २५० खर्च", "Lunch मा २५० खर्च");
        assertEquals(new TransactionParser.WordCorrection("lons", "lunch"), correction);
        assertEquals("300 lunch, खर्च",
            TransactionParser.correctTranscript("300 Lons, खर्च", java.util.Map.of("lons", "lunch")));
        assertNull(TransactionParser.wordCorrection("५० रुपैयाँ", "१०० रुपैयाँ"));
        assertNull(TransactionParser.wordCorrection("पचास रुपैयाँ", "सय रुपैयाँ"));
        assertNull(TransactionParser.wordCorrection("Lons taxi", "Lunch local"));
    }

    @Test public void parsesPaisaExactlyAndRejectsInvalidManualValues() {
        assertEquals(Long.valueOf(1250), TransactionParser.enteredPaisa("१२.५०"));
        assertEquals(Long.valueOf(123456789), TransactionParser.enteredPaisa("१२,३४,५६७.८९"));
        for (String invalid : List.of("0", "-12", "2.101", "25,0", "not an amount", "9999999999999999999")) {
            assertNull(TransactionParser.enteredPaisa(invalid));
        }
    }
}
