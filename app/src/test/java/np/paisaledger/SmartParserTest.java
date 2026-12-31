package np.paisaledger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class SmartParserTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 31);

    @Test public void calculatesPaisaAndResolvesDatesWithoutModelArithmetic() throws Exception {
        assertEquals(List.of("EXPENSE BILLS 2026-12-24 98875", "INCOME OTHER 2026-12-30 3350"), signatures(
             "[[\"EXPENSE\",\"BILLS\",\"1000*(1-15/100)+138.75\",\"-1w\",\"Electricity bill\",\"eSewa\"],"
                 + "[\"INCOME\",\"OTHER\",\"100.50/3\",\"yesterday\",\"Refund\",\"\"]]"));
        assertThrows(ArithmeticException.class,
            () -> signatures("[[\"EXPENSE\",\"OTHER\",\"1/0\",\"today\",\"Payment\",\"Cash\"]]"));
        assertThrows(IllegalArgumentException.class,
            () -> signatures("[[\"EXPENSE\",\"SALARY\",\"200\",\"today\",\"Salary\",\"Cash\"]]"));
        assertThrows(IllegalArgumentException.class,
            () -> signatures("[[\"EXPENSE\",\"FOOD\",\"200\",\"tomorrow\",\"Lunch\",\"Cash\"]]"));
    }

    @Test public void validatesTitlesWalletsAndAmountLimits() throws Exception {
        var result = SmartParser.decode("[[\"EXPENSE\",\"FOOD\",\"3*75\",\"yesterday\",\"Lunch with friends\",\"Khalti\"]]", TODAY).get(0);
        assertEquals("Lunch with friends", result.title());
        assertEquals("Khalti", result.wallet());
        assertEquals(Long.valueOf(22500), result.draft().paisa());
        assertThrows(IllegalArgumentException.class,
            () -> SmartParser.decode("[[\"EXPENSE\",\"FOOD\",\"200\",\"today\",\"\",\"Cash\"]]", TODAY));
        assertThrows(IllegalArgumentException.class,
            () -> SmartParser.decode("[[\"EXPENSE\",\"OTHER\",\"1000000000\",\"today\",\"Payment\",\"\"]]", TODAY));
    }

    @Test public void acceptsJsonCodeFencesInEndpointReplies() throws Exception {
        assertEquals(List.of("EXPENSE TRANSPORT 2026-12-30 22500"), signatures(
            "```json\n[[\"EXPENSE\",\"TRANSPORT\",\"3*75\",\"yesterday\",\"Bus fares\",\"eSewa\"]]\n```"));
    }

    @Test public void normalizesOnlyValidNumberGroupingsBeforeInference() {
        assertEquals("Salary 62500 and NPR 120500.75", SmartParser.normalizeAmounts("Salary 62,500 and NPR 1,20,500.75"));
        assertEquals("items 1,2 and 25,0", SmartParser.normalizeAmounts("items 1,2 and 25,0"));
        assertEquals("Paid 250, then received 300", SmartParser.normalizeAmounts("Paid 250, then received 300"));
    }

    @Test public void discardsInventedWalletsAndGroundsSinglePaymentDates() throws Exception {
        var invented = SmartParser.decode("[[\"EXPENSE\",\"FOOD\",\"250\",\"today\",\"Lunch\",\"eSewa\"]]", TODAY);
        var grounded = SmartParser.groundMetadata(invented, "I paid 250 for lunch yesterday", TODAY).get(0);
        assertEquals("", grounded.wallet());
        assertEquals(TODAY.minusDays(1), grounded.date());
        assertEquals("Khalti", SmartParser.groundMetadata(invented, "I paid 250 for lunch using Khalti", TODAY).get(0).wallet());
        var multiple = SmartParser.decode("[[\"EXPENSE\",\"HEALTH\",\"900\",\"yesterday\",\"Dentist\",\"900 rupees cash\"],"
            + "[\"EXPENSE\",\"TRANSPORT\",\"60\",\"yesterday\",\"Bus fare\",\"60 rupees eSewa\"]]", TODAY);
        var groundedMultiple = SmartParser.groundMetadata(multiple, "Paid the dentist 900 rupees in cash and 60 bus fare via eSewa", TODAY);
        assertEquals("Cash", groundedMultiple.get(0).wallet());
        assertEquals("eSewa", groundedMultiple.get(1).wallet());
    }

    @Test public void accountingHintsNeverContainAmountsOrInventTransactionRows() {
        String rules = SmartParser.relevantRules("Client sent 10,000 less 3% fee and I paid internet 1200");
        org.junit.Assert.assertTrue(rules.contains("INCOME BUSINESS"));
        org.junit.Assert.assertTrue(rules.contains("EXPENSE BILLS"));
        org.junit.Assert.assertFalse(rules.contains("10,000"));
        org.junit.Assert.assertFalse(rules.contains("1200"));
        assertFalse(SmartParser.relevantRules("Lunch cost 250").contains("change returned"));
    }

    @Test public void sendsColloquialCashChangeToSmartEntryAndReviewsOneNetExpense() throws Exception {
        String description = "i gave cashir 700 cash and got 230 back cash.";
        assertTrue(SmartParser.hasFinancialEvidence(description));
        assertFalse(VoiceEntryParser.hasFinancialEvidence(description));
        assertTrue(SmartParser.relevantRules(description).contains("amount tendered minus change"));
        assertTrue(SmartParser.hasFinancialEvidence("I handed the cashier seven hundred and got two hundred thirty back"));
        assertFalse(SmartParser.hasFinancialEvidence("I handed the cashier some cash and got change back"));
        assertFalse(SmartParser.hasFinancialEvidence("If I gave the cashier 700 cash and got 230 back"));

        var decoded = SmartParser.decode("[[\"EXPENSE\",\"OTHER\",\"700-230\",\"today\",\"Shop purchase\",\"Cash\"]]", TODAY);
        var suggestions = SmartParser.groundMetadata(decoded, description, TODAY);
        assertEquals(1, suggestions.size());
        assertEquals(new TransactionParser.Draft(47000L, TransactionParser.Kind.EXPENSE, TransactionParser.Category.OTHER),
            suggestions.get(0).draft());
        assertEquals("Cash", suggestions.get(0).wallet());
    }

    @Test public void prefillsAnExplicitPaymentDateEvenWhenTheModelDefaultsToToday() throws Exception {
        var suggestion = SmartParser.decode("[[\"EXPENSE\",\"OTHER\",\"85\",\"today\",\"Shop purchase\",\"Cash\"]]", TODAY);
        for (String date : List.of("2026-12-18", "2026/12/18", "18/12/2026", "12/18/2026", "१८/१२/२०२६",
            "18th of December", "Dec. 18, 2026")) {
            assertEquals(date, LocalDate.of(2026, 12, 18), SmartParser.groundMetadata(suggestion,
                "I paid 85 cash on " + date, TODAY).get(0).date());
        }
        assertEquals(TODAY.minusDays(1), SmartParser.groundMetadata(suggestion,
            "I paid 85 cash last night", TODAY).get(0).date());
        assertEquals(TODAY.minusWeeks(2), SmartParser.groundMetadata(suggestion,
            "I paid 85 cash two weeks ago", TODAY).get(0).date());
        assertEquals(TODAY.minusDays(3), SmartParser.groundMetadata(suggestion,
            "I paid 85 cash on Monday", TODAY).get(0).date());
    }

    @Test public void preservesThePaymentDateWhenOtherDatesAppearInTheDescription() throws Exception {
        var payment = SmartParser.decode("[[\"EXPENSE\",\"BILLS\",\"85\",\"2026-12-18\",\"Water bill\",\"Cash\"]]", TODAY);
        assertEquals(LocalDate.of(2026, 12, 18), SmartParser.groundMetadata(payment,
            "My bill was issued on 15/12/2026 and I paid 85 cash on 18/12/2026", TODAY).get(0).date());
        assertEquals(TODAY, SmartParser.groundMetadata(payment, "I paid 85 this morning", TODAY).get(0).date());

        var separatePayments = SmartParser.decode("""
            [["EXPENSE","FOOD","85","yesterday","Lunch","Cash"],
             ["EXPENSE","TRANSPORT","120","today","Taxi","Cash"]]
            """, TODAY);
        assertEquals(List.of(TODAY.minusDays(1), TODAY), SmartParser.groundMetadata(separatePayments,
            "I paid 85 for lunch yesterday and 120 for a taxi today", TODAY).stream()
            .map(SmartParser.Suggestion::date).toList());
    }

    private static List<String> signatures(String raw) throws Exception {
        List<String> result = new ArrayList<>();
        for (SmartParser.Suggestion suggestion : SmartParser.decode(raw, TODAY)) {
            var draft = suggestion.draft();
            result.add(draft.kind() + " " + draft.category().id() + " " + suggestion.date() + " " + draft.paisa());
        }
        return result;
    }
}
