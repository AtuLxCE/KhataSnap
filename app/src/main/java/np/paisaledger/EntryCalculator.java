package np.paisaledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** Currency-safe keypad model, shared by all entry sources. */
final class EntryCalculator {
    private String expression = "";
    private boolean calculated;
    String display() { return expression.isEmpty() ? "0" : expression; }
    void set(Long paisa) {
        expression = paisa == null ? "" : BigDecimal.valueOf(paisa, 2).stripTrailingZeros().toPlainString();
        calculated = false;
    }
    void press(String key) {
        if ("C".equals(key)) { expression = ""; calculated = false; return; }
        if ("⌫".equals(key)) {
            calculated = false;
            if (!expression.isEmpty()) expression = expression.substring(0, expression.length() - 1);
            return;
        }
        if ("=".equals(key)) { evaluate(); return; }
        if (expression.length() >= 40) return;
        if (isOperator(key)) {
            calculated = false;
            if (expression.isEmpty()) return;
            if (isOperator(expression.substring(expression.length() - 1))) {
                expression = expression.substring(0, expression.length() - 1);
            }
            expression += key;
            return;
        }
        if (!key.matches("[0-9]+|\\.")) return;
        if (calculated) { expression = ""; calculated = false; }
        String operand = expression.substring(lastOperator() + 1);
        if (".".equals(key)) {
            if (operand.contains(".")) return;
            if (operand.isEmpty()) expression += "0";
        } else {
            int point = operand.indexOf('.');
            if (point >= 0 && operand.length() - point - 1 + key.length() > 2) return;
            if (point < 0 && operand.length() + key.length() > 11) return;
            if ("0".equals(operand)) expression = expression.substring(0, expression.length() - 1);
        }
        expression += key;
    }
    Long paisa() {
        try { return TransactionParser.enteredPaisa(result()); }
        catch (IllegalArgumentException | ArithmeticException error) { return null; }
    }
    void evaluate() { expression = result(); calculated = true; }
    private int lastOperator() {
        for (int i = expression.length() - 1; i >= 0; i--) {
            if (isOperator(expression.substring(i, i + 1))) return i;
        }
        return -1;
    }
    private static boolean isOperator(String key) { return List.of("+", "−", "×", "÷").contains(key); }
    private String result() {
        if (expression.isEmpty()) throw new IllegalArgumentException("Enter an amount first.");
        List<BigDecimal> numbers = new ArrayList<>();
        List<String> operators = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < expression.length(); i++) {
            String token = expression.substring(i, i + 1);
            if (!isOperator(token)) continue;
            numbers.add(new BigDecimal(expression.substring(start, i)));
            operators.add(token);
            start = i + 1;
        }
        numbers.add(new BigDecimal(expression.substring(start)));
        for (int i = 0; i < operators.size();) {
            String op = operators.get(i);
            if (!"×".equals(op) && !"÷".equals(op)) { i++; continue; }
            BigDecimal value = "×".equals(op) ? numbers.get(i).multiply(numbers.get(i + 1))
                : numbers.get(i).divide(numbers.get(i + 1), 8, RoundingMode.HALF_UP);
            numbers.set(i, value);
            numbers.remove(i + 1);
            operators.remove(i);
        }
        BigDecimal total = numbers.get(0);
        for (int i = 0; i < operators.size(); i++) {
            total = "+".equals(operators.get(i)) ? total.add(numbers.get(i + 1)) : total.subtract(numbers.get(i + 1));
        }
        if (total.signum() < 0) throw new IllegalArgumentException("Amount cannot be negative.");
        return total.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}
