package np.paisaledger;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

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

    @Test public void feedbackCanReuseACustomCategoryForTheRightType() {
        var expense = TransactionParser.Kind.EXPENSE;
        var category = TransactionParser.Category.newCustom("  Pet   care  ", expense);
        assertEquals("Pet care", category.label());
        assertFalse(category.appliesTo(TransactionParser.Kind.INCOME));
        assertThrows(IllegalArgumentException.class, () -> TransactionParser.Category.newCustom(" TRANSPORT ", expense));

        var previous = new TransactionParser.Preference(TransactionParser.learningKey("I paid 120 for pet food"),
            expense, category);
        var result = TransactionParser.parse("I paid 300 for pet food", List.of(previous));
        assertEquals(new TransactionParser.Draft(30000L, expense, category), result);
    }

    @Test public void spellingFeedbackChangesOnlyTheSelectedWord() {
        String heard = "I paid Sria 250 for a tire";
        String withTyre = "I paid Sria 250 for a tyre";
        var tyre = TransactionParser.wordCorrection(heard, heard, withTyre);
        var shreeya = TransactionParser.wordCorrection(heard, withTyre, "I paid Shreeya 250 for a tyre");
        assertEquals(new TransactionParser.WordCorrection("tire", "tyre"), tyre);
        assertEquals(new TransactionParser.WordCorrection("sria", "Shreeya"), shreeya);
        var corrections = java.util.Map.of(tyre.heard(), tyre.corrected(), shreeya.heard(), shreeya.corrected());
        assertEquals("I paid Shreeya 300 for a tyre, not tires.",
            TransactionParser.correctTranscript("I paid SRIA 300 for a TIRE, not tires.", corrections));
        assertEquals("Shreeya paid for the tyre.",
            TransactionParser.correctTranscript("Sria paid for the tire.", corrections));
        assertNull(TransactionParser.wordCorrection(heard, withTyre, withTyre));
        assertNull(TransactionParser.wordCorrection(heard, heard, "I paid Sria 300 for a tire"));
        assertNull(TransactionParser.wordCorrection("fifty rupees", "fifty rupees", "hundred rupees"));
        assertNull(TransactionParser.wordCorrection(heard, heard, "I paid Shreeya 250 for a tyre"));
    }

    @Test public void revisingSpellingFeedbackUpdatesTheOriginalMisheardWord() {
        String heard = "Paid Sria २५०";
        String displayed = TransactionParser.correctTranscript(heard, java.util.Map.of("sria", "shreeya"));
        var updated = TransactionParser.wordCorrection(heard, displayed, "Paid Shreeya २५०");
        assertEquals(new TransactionParser.WordCorrection("sria", "Shreeya"), updated);
        assertEquals("Paid Shreeya ३००",
            TransactionParser.correctTranscript("Paid Sria ३००", java.util.Map.of(updated.heard(), updated.corrected())));
    }

    @Test public void parsesPaisaExactlyAndRejectsInvalidManualValues() {
        assertEquals(Long.valueOf(1250), TransactionParser.enteredPaisa("12.50"));
        assertEquals(Long.valueOf(123456789), TransactionParser.enteredPaisa("12,34,567.89"));
        for (String invalid : List.of("0", "-12", "2.101", "25,0", "not an amount", "9999999999999999999")) {
            assertNull(TransactionParser.enteredPaisa(invalid));
        }
    }
}
