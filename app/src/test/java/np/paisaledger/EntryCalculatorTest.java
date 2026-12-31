package np.paisaledger;

import org.junit.Test;
import static org.junit.Assert.*;

public class EntryCalculatorTest {
    private EntryCalculator input(String... keys) {
        EntryCalculator calculator = new EntryCalculator();
        for (String key : keys) calculator.press(key);
        return calculator;
    }
    @Test public void entersCurrencyWithoutFloatingPoint() {
        assertEquals(Long.valueOf(25050), input("2", "5", "0", ".", "5", "0").paisa());
    }
    @Test public void respectsMultiplicationBeforeAddition() {
        assertEquals(Long.valueOf(1400), input("2", "+", "3", "×", "4").paisa());
    }
    @Test public void roundsDivisionToPaisa() {
        assertEquals(Long.valueOf(3333), input("1", "0", "0", "÷", "3").paisa());
    }
    @Test public void rejectsZeroNegativeIncompleteAndOversizedAmounts() {
        assertNull(input("0").paisa());
        assertNull(input("1", "−", "2").paisa());
        assertNull(input("1", "+").paisa());
        assertNull(input("1", "0", "0", "0", "0", "0", "0", "0", "0", "0").paisa());
        assertNull(input("1", "÷", "0").paisa());
    }
    @Test public void supportsCorrectingAndClearingInput() {
        EntryCalculator calculator = input("2", "5", "0", "⌫", "1");
        assertEquals(Long.valueOf(25100), calculator.paisa());
        calculator.press("C");
        assertEquals("0", calculator.display());
        assertNull(calculator.paisa());
    }
    @Test public void preventsExtraDecimalPlacesAndDuplicateOperators() {
        assertEquals(Long.valueOf(123), input("1", ".", "2", "3", "4", ".").paisa());
        assertEquals(Long.valueOf(600), input("2", "+", "×", "3").paisa());
    }
    @Test public void preservesSuggestedAndExistingAmounts() {
        EntryCalculator calculator = new EntryCalculator();
        calculator.set(123456L);
        assertEquals("1234.56", calculator.display());
        assertEquals(Long.valueOf(123456), calculator.paisa());
    }
    @Test public void startsANewNumberAfterEqualsButCanChainOperations() {
        assertEquals(Long.valueOf(500), input("2", "+", "3", "=", "5").paisa());
        assertEquals(Long.valueOf(1000), input("2", "+", "3", "=", "×", "2").paisa());
    }
    @Test public void givesEveryBuiltInAValidIcon() {
        for (TransactionParser.Category category : TransactionParser.Category.builtIns()) {
            assertTrue(CategoryAppearance.ICONS.contains(CategoryAppearance.defaultIcon(category)));
        }
        assertEquals(7, CategoryAppearance.PAYMENTS.size());
    }
}
