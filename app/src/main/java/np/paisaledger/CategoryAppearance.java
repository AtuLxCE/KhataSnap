package np.paisaledger;

import java.util.List;

final class CategoryAppearance {
    static final List<String> ICONS = List.of("food", "transport", "cart", "bag", "home", "health",
        "book", "cash", "briefcase", "gift", "wallet", "bank", "leaf", "star", "tag");
    static final List<String> NAMES = List.of("Food", "Transport", "Groceries", "Shopping", "Home",
        "Health", "Education", "Money", "Business", "Gift", "Wallet", "Bank", "Nature", "Star", "Other");
    static final List<String> PAYMENTS = List.of("eSewa", "Khalti", "Bank", "connectIPS", "Cash", "Cheque", "Others");
    static String defaultIcon(TransactionParser.Category category) {
        return switch (category.id()) {
            case "FOOD" -> "food";
            case "TRANSPORT" -> "transport";
            case "GROCERIES" -> "cart";
            case "SHOPPING" -> "bag";
            case "BILLS" -> "home";
            case "HEALTH" -> "health";
            case "EDUCATION" -> "book";
            case "SALARY" -> "cash";
            case "BUSINESS" -> "briefcase";
            case "GIFT" -> "gift";
            default -> "tag";
        };
    }
    static void validate(String icon) {
        if (!ICONS.contains(icon)) throw new IllegalArgumentException("Choose a category icon.");
    }
}
