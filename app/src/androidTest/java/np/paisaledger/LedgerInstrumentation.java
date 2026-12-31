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
                db.setVersion(4);
            }
            try (LedgerStore upgraded = new LedgerStore(context)) {
                check(upgraded.entries(null, null, 0).size() == 1, "Migration lost entries");
                check(upgraded.categoryIcon(Category.FOOD).equals("food"), "Migration did not default built-in icons");
                upgraded.editCategory(Category.FOOD, "Dining", "food");
                check(upgraded.categoryLabel(Category.FOOD).equals("Dining"), "Migrated styles cannot be edited");
            }
            result.putString("stream", "Category rename, icons, references, payments, backup roundtrip, legacy restore, rollback and v4 migration: PASS\n");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("stream", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(0, result);
        } finally { android.database.sqlite.SQLiteDatabase.deleteDatabase(database); }
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
