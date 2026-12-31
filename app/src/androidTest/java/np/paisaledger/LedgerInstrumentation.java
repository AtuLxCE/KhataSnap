package np.paisaledger;

import android.app.Instrumentation;
import android.os.Bundle;
import org.json.JSONObject;
import static np.paisaledger.TransactionParser.Category;
import static np.paisaledger.TransactionParser.Kind;

/** Database integration checks use a unique temporary database, never the user's ledger. */
public final class LedgerInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        java.io.File database = new java.io.File(getTargetContext().getCacheDir(), "ledger-test-" + java.util.UUID.randomUUID() + ".db");
        android.content.Context context = new android.content.ContextWrapper(getTargetContext()) {
            @Override public java.io.File getDatabasePath(String name) { return database; }
        };
        try {
            try (LedgerStore store = new LedgerStore(context)) {
                store.addCategory("Pet care", Kind.EXPENSE, "leaf");
                Category category = store.customCategories().get(0);
                store.save(new LedgerStore.Entry(0, Kind.EXPENSE, category, 25050, "Pet food", "2026-12-31", "eSewa"), "pet", null);
                store.editCategory(category, "Pets", "star");
                check(store.entries(null, null, 0).get(0).category().id().equals(category.id()), "Rename changed category ID");
                check(store.entries(null, null, 0).get(0).category().label().equals("Pets"), "Entry did not pick up renamed category");
                check(store.preferences().get(0).category().label().equals("Pets"), "Learning reference lost");
                check(store.categoryIcon(category).equals("star"), "Custom icon not saved");
                store.editCategory(Category.FOOD, "Meals", "food");
                check(store.categoryLabel(Category.FOOD).equals("Meals"), "Built-in rename not saved");
                JSONObject backup = store.backupData();
                store.restoreBackup(backup);
                check(store.categoryLabel(Category.FOOD).equals("Meals"), "Built-in style lost in restore");
                check(store.categoryIcon(category).equals("star"), "Custom icon lost in restore");
                check(store.entries(null, null, 0).get(0).wallet().equals("eSewa"), "Payment method lost in restore");
                JSONObject invalid = new JSONObject(backup.toString());
                invalid.getJSONArray("category_styles").getJSONObject(0).put("icon", "invalid-icon");
                boolean rejected = false;
                try { store.restoreBackup(invalid); } catch (IllegalArgumentException error) { rejected = true; }
                check(rejected, "Invalid icon backup was accepted");
                check(store.entries(null, null, 0).size() == 1, "Failed restore did not roll back");
                backup.remove("category_styles");
                store.restoreBackup(backup);
                check(store.entries(null, null, 0).size() == 1, "Legacy backup did not restore");
                check(store.categoryIcon(category).equals("tag"), "Legacy backup did not default icons");
                boolean duplicate = false;
                try { store.addCategory("Pets", Kind.EXPENSE, "leaf"); }
                catch (IllegalArgumentException error) { duplicate = true; }
                check(duplicate, "Duplicate category accepted");
            }
            try (android.database.sqlite.SQLiteDatabase db = android.database.sqlite.SQLiteDatabase.openDatabase(
                database.getPath(), null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE)) {
                db.execSQL("DROP TABLE category_styles");
                db.execSQL("DROP TABLE category_preferences");
                db.execSQL("DROP TABLE payment_methods");
                db.setVersion(4);
            }
            try (LedgerStore upgraded = new LedgerStore(context)) {
                check(upgraded.entries(null, null, 0).size() == 1, "Migration lost entries");
                check(upgraded.categoryIcon(Category.FOOD).equals("food"), "Migration did not default built-in icons");
                upgraded.editCategory(Category.FOOD, "Dining", "food");
                check(upgraded.categoryLabel(Category.FOOD).equals("Dining"), "Migrated styles cannot be edited");
                choiceTests(upgraded);
            }
            try (android.database.sqlite.SQLiteDatabase db = android.database.sqlite.SQLiteDatabase.openDatabase(
                database.getPath(), null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE)) {
                db.execSQL("DROP TABLE category_preferences");
                db.execSQL("DROP TABLE payment_methods");
                db.setVersion(5);
            }
            try (LedgerStore upgraded = new LedgerStore(context)) {
                check(upgraded.entries(null, null, 0).size() == 2, "v5 migration lost entries");
                check(upgraded.categoryLabel(Category.FOOD).equals("Dining"), "v5 migration lost category styles");
                check(upgraded.paymentMethods(true).size() == 7, "v5 migration did not seed payment methods");
            }
            result.putString("stream", "Category/payment CRUD, toggles, preserved history, backup compatibility, rollback and migration: PASS\n");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("stream", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(0, result);
        } finally { android.database.sqlite.SQLiteDatabase.deleteDatabase(database); }
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void choiceTests(LedgerStore store) throws Exception {
        check(store.paymentMethods(true).size() == 7, "Default payment methods missing");
        store.savePaymentMethod(null, "Nabil", "bank");
        LedgerStore.PaymentMethod bank = store.paymentMethods(false).stream().filter(method -> method.label().equals("Nabil")).findFirst().orElseThrow();
        store.save(new LedgerStore.Entry(0, Kind.EXPENSE, Category.FOOD, 12000, "Bank test", "2026-12-31", "Nabil"), "", null);
        long bankEntry = store.entries(null, null, 0).get(0).id();
        store.savePaymentMethod(bank, "Nabil Bank", "bank");
        check(store.entries(null, null, 0).get(0).wallet().equals("Nabil Bank"), "Payment rename did not update history");
        bank = store.paymentMethods(false).stream().filter(method -> method.label().equals("Nabil Bank")).findFirst().orElseThrow();
        store.setCategoryEnabled(Category.FOOD, false);
        check(!store.selectableCategories(Kind.EXPENSE).contains(Category.FOOD), "Disabled built-in still selectable");
        check(store.canUseCategory(Category.FOOD, bankEntry), "Cannot keep historic disabled category");
        check(!store.canUseCategory(Category.FOOD, 0), "New entry allowed disabled category");
        store.save(new LedgerStore.Entry(bankEntry, Kind.EXPENSE, Category.FOOD, 12000, "Edited bank test", "2026-12-31", "Nabil Bank"), "", null);
        store.setCategoryEnabled(Category.FOOD, true);
        check(store.selectableCategories(Kind.EXPENSE).contains(Category.FOOD), "Built-in cannot be re-enabled");
        Category pets = store.customCategories().get(0);
        store.deleteCategory(pets);
        check(store.customCategories().isEmpty(), "Deleted custom category still listed");
        check(store.entries(null, null, 0).stream().anyMatch(entry -> entry.category().id().equals(pets.id())), "Category deletion lost history");
        check(!store.canUseCategory(pets, 0), "Deleted category selectable for new entry");
        store.addCategory("Pets", Kind.EXPENSE, "leaf");
        check(store.customCategories().get(0).id().equals(pets.id()), "Re-adding archived category lost identity");
        store.setPaymentEnabled(bank, false);
        check(!store.paymentSelectable("Nabil Bank"), "Disabled payment method still selectable");
        check(store.canUsePayment("Nabil Bank", bankEntry), "Cannot keep historic disabled payment");
        store.setPaymentEnabled(bank, true);
        check(store.paymentSelectable("Nabil Bank"), "Payment method cannot be re-enabled");
        store.deletePaymentMethod(bank);
        check(store.paymentMethods(false).stream().noneMatch(method -> method.label().equals("Nabil Bank")), "Deleted payment still listed");
        check(store.canUsePayment("Nabil Bank", bankEntry), "Deleting payment broke historic entry");
        check(!store.canUsePayment("Nabil Bank", 0), "Deleted payment accepted for new entry");
        store.save(new LedgerStore.Entry(bankEntry, Kind.EXPENSE, Category.FOOD, 12000, "Kept old payment", "2026-12-31", "Nabil Bank"), "", null);
        store.setCategoryEnabled(Category.SALARY, false);
        JSONObject backup = store.backupData();
        store.restoreBackup(backup);
        check(!store.categoryEnabled(Category.SALARY), "Category toggle lost in backup");
        check(!store.paymentSelectable("Nabil Bank"), "Deleted method reappeared after restore");
        store.savePaymentMethod(null, "Nabil Bank", "bank");
        check(store.paymentSelectable("Nabil Bank"), "Cannot re-add archived payment method");
        JSONObject legacy = store.backupData(); legacy.remove("payment_methods"); legacy.remove("category_preferences");
        store.restoreBackup(legacy);
        check(store.paymentMethods(true).size() == 7, "Legacy backup did not seed payment methods");
        check(store.categoryEnabled(Category.SALARY), "Legacy backup did not enable categories");
        check(store.canUsePayment("Nabil Bank", bankEntry), "Legacy payment name was lost");
        JSONObject malformed = store.backupData(); malformed.put("payment_methods", "not an array");
        boolean rejected = false;
        try { store.restoreBackup(malformed); } catch (org.json.JSONException error) { rejected = true; }
        check(rejected && store.entries(null, null, 0).size() == 2, "Malformed method backup did not roll back");
        for (LedgerStore.PaymentMethod method : store.paymentMethods(false)) store.setPaymentEnabled(method, false);
        check(store.paymentMethods(true).isEmpty(), "Cannot turn off all methods");
        store.setPaymentEnabled(store.paymentMethods(false).get(0), true);
        check(store.paymentMethods(true).size() == 1, "Cannot restore a method after turning all off");
    }
}
