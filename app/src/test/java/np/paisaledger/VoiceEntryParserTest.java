package np.paisaledger;

import org.junit.Test;
import java.time.LocalDate;
import java.util.List;
import static org.junit.Assert.*;

public class VoiceEntryParserTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 31);

    @Test public void extractsTitleDateAndWallet() {
        var entry = VoiceEntryParser.parse("I spent 250 rupees on lunch yesterday using eSewa", List.of(), TODAY, "Cash");
        assertNotNull(entry);
        assertEquals("Lunch", entry.title());
        assertEquals("eSewa", entry.wallet());
        assertEquals(TODAY.minusDays(1), entry.date());
        assertEquals(Long.valueOf(25000), entry.draft().paisa());
    }

    @Test public void usesDefaultsAndKeepsIncome() {
        var entry = VoiceEntryParser.parse("I received twelve thousand rupees salary", List.of(), TODAY, "Khalti");
        assertNotNull(entry);
        assertEquals(TransactionParser.Kind.INCOME, entry.draft().kind());
        assertEquals("Salary", entry.title());
        assertEquals("Khalti", entry.wallet());
        assertEquals(TODAY, entry.date());
    }

    @Test public void rejectsUnrelatedNonsensePlansQuestionsAndAmbiguity() {
        for (String text : List.of("hello how are you", "purple banana 250", "I watched 250 birds at lunch",
            "I will pay 250 rupees for lunch", "I didn't spend 250 on lunch", "How much would lunch cost 250?",
            "My balance is 250 rupees", "I spent 250 and 120 on lunch", "I spent money on lunch",
            "I paid USD 30 for dinner", "I paid 250 tomorrow for lunch")) {
            assertNull(text, VoiceEntryParser.parse(text, List.of(), TODAY, "Cash"));
        }
    }

    @Test public void resolvesDatesAndNamedBankWithoutTreatingDateAsAmount() {
        var entry = VoiceEntryParser.parse("I paid 800 for medicine on 2026-12-15 using Nabil bank", List.of(), TODAY, "Cash");
        assertNotNull(entry);
        assertEquals(LocalDate.of(2026, 12, 15), entry.date());
        assertEquals("Nabil bank", entry.wallet());
        assertEquals(Long.valueOf(80000), entry.draft().paisa());
        assertEquals(TODAY.minusDays(3), VoiceEntryParser.spokenDate("three days ago", TODAY));
        assertEquals(LocalDate.of(2026, 12, 25), VoiceEntryParser.spokenDate("last Friday", TODAY));
        assertEquals(LocalDate.of(2026, 11, 2), VoiceEntryParser.spokenDate("2 November 2026", TODAY));
        var named = VoiceEntryParser.parse("I paid 250 for lunch on December 20", List.of(), TODAY, "Cash");
        assertNotNull(named);
        assertEquals(LocalDate.of(2026, 12, 20), named.date());
    }
}
