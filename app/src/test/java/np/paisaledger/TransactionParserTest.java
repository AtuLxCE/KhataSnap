package np.paisaledger;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class TransactionParserTest {
    @Test public void recognizesEnglishExpense() {
        var result = TransactionParser.parse("I spent 250 rupees on lunch today", List.of());
        assertEquals(Long.valueOf(25000), result.paisa());
        assertEquals(TransactionParser.Kind.EXPENSE, result.kind());
        assertEquals(TransactionParser.Category.FOOD, result.category());
    }

    @Test public void recognizesSpokenScalesAndSalary() {
        var result = TransactionParser.parse("I received a salary of twelve thousand five hundred rupees", List.of());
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
        assertEquals(Long.valueOf(10050), TransactionParser.parse("spent one hundred rupees fifty paisa", List.of()).paisa());
        assertEquals(Long.valueOf(50), TransactionParser.parse("50 paisa", List.of()).paisa());
    }

    @Test public void readsSpokenDecimals() {
        assertEquals(Long.valueOf(1255), TransactionParser.parse("spent twelve point five five rupees", List.of()).paisa());
        assertEquals(Long.valueOf(1809), TransactionParser.parse("eighteen point zero nine rupees", List.of()).paisa());
    }

    @Test public void feedbackReusesClassificationButNeverTheAmount() {
        var previous = new TransactionParser.Preference(
            TransactionParser.learningKey("I spent 120 rupees on Pathao"),
            TransactionParser.Kind.EXPENSE, TransactionParser.Category.OTHER);
        var result = TransactionParser.parse("I spent 300 rupees on Pathao", List.of(previous));
        assertEquals(Long.valueOf(30000), result.paisa());
        assertEquals(TransactionParser.Category.OTHER, result.category());
    }

    @Test public void spellingFeedbackChangesOnlyTheSelectedWord() {
        var correction = TransactionParser.wordCorrection("Lons cost 250", "Lunch cost 250");
        assertEquals(new TransactionParser.WordCorrection("lons", "lunch"), correction);
        assertEquals("300 lunch, paid",
            TransactionParser.correctTranscript("300 Lons, paid", java.util.Map.of("lons", "lunch")));
        assertNull(TransactionParser.wordCorrection("50 rupees", "100 rupees"));
        assertNull(TransactionParser.wordCorrection("fifty rupees", "hundred rupees"));
        assertNull(TransactionParser.wordCorrection("Lons taxi", "Lunch local"));
    }

    @Test public void parsesPaisaExactlyAndRejectsInvalidManualValues() {
        assertEquals(Long.valueOf(1250), TransactionParser.enteredPaisa("12.50"));
        assertEquals(Long.valueOf(123456789), TransactionParser.enteredPaisa("12,34,567.89"));
        for (String invalid : List.of("0", "-12", "2.101", "25,0", "not an amount", "9999999999999999999")) {
            assertNull(TransactionParser.enteredPaisa(invalid));
        }
    }
}
