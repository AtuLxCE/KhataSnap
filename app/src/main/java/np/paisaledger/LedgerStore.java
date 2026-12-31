package np.paisaledger;

import static np.paisaledger.TransactionParser.Category;
import static np.paisaledger.TransactionParser.Kind;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

final class LedgerStore extends SQLiteOpenHelper {
    private static final String[][] BACKUP_TABLES = {
        {"custom_categories", "category_id", "kind", "label"},
        {"entries", "id", "kind", "category", "paisa", "note", "day", "wallet"},
        {"feedback", "phrase", "kind", "category", "updated"},
        {"word_feedback", "heard", "corrected", "updated"},
        {"qr", "id", "label", "file"},
        {"category_styles", "category_id", "label", "icon"},
        {"category_preferences", "category_id", "enabled", "deleted"},
        {"payment_methods", "method_id", "label", "icon", "builtin", "enabled", "deleted"}
    };

    record Entry(long id, Kind kind, Category category, long paisa, String note, String day, String wallet) {}
    record Qr(long id, String label, String file) {}
    record PaymentMethod(String id, String label, String icon, boolean builtin, boolean enabled) {}

    LedgerStore(Context context) {
        super(context, "ledger.db", null, 6);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY, kind TEXT NOT NULL, category TEXT NOT NULL,"
            + " paisa INTEGER NOT NULL CHECK (paisa > 0), note TEXT NOT NULL, day TEXT NOT NULL,"
            + " wallet TEXT NOT NULL DEFAULT 'Cash')");
        db.execSQL("CREATE INDEX entry_day ON entries(day DESC, id DESC)");
        db.execSQL("CREATE TABLE feedback (phrase TEXT PRIMARY KEY, kind TEXT NOT NULL,"
            + " category TEXT NOT NULL, updated INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE qr (id INTEGER PRIMARY KEY, label TEXT NOT NULL, file TEXT UNIQUE NOT NULL)");
        createCorrections(db);
        createCategories(db);
        createCategoryStyles(db);
        createChoices(db);
    }

    private void createCorrections(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE word_feedback (heard TEXT PRIMARY KEY, corrected TEXT NOT NULL, updated INTEGER NOT NULL)");
    }

    private void createCategories(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE custom_categories (category_id TEXT PRIMARY KEY NOT NULL, kind TEXT NOT NULL,"
            + " label TEXT NOT NULL, name_key TEXT NOT NULL, UNIQUE(kind, name_key))");
    }

    private void createCategoryStyles(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE category_styles (category_id TEXT PRIMARY KEY NOT NULL, label TEXT NOT NULL, icon TEXT NOT NULL)");
    }

    private void createChoices(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS category_preferences (category_id TEXT PRIMARY KEY NOT NULL,"
            + " enabled INTEGER NOT NULL DEFAULT 1 CHECK(enabled IN (0,1)), deleted INTEGER NOT NULL DEFAULT 0 CHECK(deleted IN (0,1)))");
        db.execSQL("CREATE TABLE IF NOT EXISTS payment_methods (method_id TEXT PRIMARY KEY NOT NULL, label TEXT NOT NULL,"
            + " name_key TEXT UNIQUE NOT NULL, icon TEXT NOT NULL, builtin INTEGER NOT NULL CHECK(builtin IN (0,1)),"
            + " enabled INTEGER NOT NULL DEFAULT 1 CHECK(enabled IN (0,1)), deleted INTEGER NOT NULL DEFAULT 0 CHECK(deleted IN (0,1)))");
        seedPayments(db);
    }

    private void seedPayments(SQLiteDatabase db) {
        for (String label : CategoryAppearance.PAYMENTS) {
            ContentValues values = new ContentValues();
            values.put("method_id", "builtin:" + label.toLowerCase(java.util.Locale.ROOT));
            values.put("label", label);
            values.put("name_key", Category.nameKey(label));
            values.put("icon", CategoryAppearance.paymentIcon(label));
            values.put("builtin", 1);
            db.insertWithOnConflict("payment_methods", null, values, SQLiteDatabase.CONFLICT_IGNORE);
        }
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) createCorrections(db);
        if (oldVersion < 3) db.execSQL("ALTER TABLE entries ADD COLUMN wallet TEXT NOT NULL DEFAULT 'Cash'");
        if (oldVersion < 4) createCategories(db);
        if (oldVersion < 5) createCategoryStyles(db);
        if (oldVersion < 6) createChoices(db);
    }

    List<Category> customCategories() {
        List<Category> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query("custom_categories", new String[]{"category_id", "kind", "label"},
            "category_id NOT IN (SELECT category_id FROM category_preferences WHERE deleted=1)", null, null, null, "name_key, kind")) {
            while (cursor.moveToNext()) {
                result.add(readCategory(cursor.getString(0), Kind.valueOf(cursor.getString(1)), cursor.getString(2)));
            }
        }
        return result;
    }

    List<Category> selectableCategories(Kind kind) {
        List<Category> all = new ArrayList<>(Category.builtIns());
        all.addAll(customCategories());
        all.removeIf(category -> !category.appliesTo(kind) || !categoryEnabled(category));
        return all;
    }

    boolean categoryEnabled(Category category) {
        try (Cursor cursor = getReadableDatabase().query("category_preferences", new String[]{"enabled", "deleted"},
            "category_id=?", new String[]{category.id()}, null, null, null)) {
            return !cursor.moveToFirst() || (cursor.getInt(0) == 1 && cursor.getInt(1) == 0);
        }
    }

    void setCategoryEnabled(Category category, boolean enabled) {
        ContentValues values = new ContentValues();
        values.put("category_id", category.id()); values.put("enabled", enabled ? 1 : 0); values.put("deleted", 0);
        getWritableDatabase().insertWithOnConflict("category_preferences", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    void deleteCategory(Category category) {
        if (!category.isCustom()) throw new IllegalArgumentException("Built-in categories can be turned off, not deleted.");
        ContentValues values = new ContentValues();
        values.put("category_id", category.id()); values.put("enabled", 0); values.put("deleted", 1);
        getWritableDatabase().insertWithOnConflict("category_preferences", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    void addCategory(String name, Kind kind) {
        addCategory(name, kind, "tag");
    }

    void addCategory(String name, Kind kind, String icon) {
        CategoryAppearance.validate(icon);
        Category category = Category.newCustom(name, kind);
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Category other : Category.builtIns()) {
                if (other.appliesTo(kind) && Category.nameKey(categoryLabel(other)).equals(Category.nameKey(category.label()))) {
                    throw new IllegalArgumentException("A category with this name already exists.");
                }
            }
            ContentValues values = new ContentValues();
            values.put("category_id", category.id());
            values.put("kind", category.kind().name());
            values.put("label", category.label());
            values.put("name_key", Category.nameKey(category.label()));
            try (Cursor archived = db.rawQuery("SELECT c.category_id FROM custom_categories c JOIN category_preferences p"
                + " ON p.category_id=c.category_id WHERE c.kind=? AND c.name_key=? AND p.deleted=1",
                new String[]{kind.name(), Category.nameKey(category.label())})) {
                if (archived.moveToFirst()) {
                    String id = archived.getString(0);
                    Category restored = Category.custom(id, category.label(), kind);
                    db.update("custom_categories", valuesWithoutId(values), "category_id=?", new String[]{id});
                    setCategoryEnabled(restored, true);
                    putCategoryStyle(db, id, category.label(), icon);
                    db.setTransactionSuccessful();
                    return;
                }
            }
            try {
                db.insertOrThrow("custom_categories", null, values);
                putCategoryStyle(db, category.id(), category.label(), icon);
            } catch (SQLiteConstraintException error) {
                throw new IllegalArgumentException("A category with this name already exists.", error);
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    private static ContentValues valuesWithoutId(ContentValues original) {
        ContentValues values = new ContentValues(original); values.remove("category_id"); return values;
    }

    List<PaymentMethod> paymentMethods(boolean enabledOnly) {
        List<PaymentMethod> methods = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query("payment_methods",
            new String[]{"method_id", "label", "icon", "builtin", "enabled"},
            enabledOnly ? "deleted=0 AND enabled=1" : "deleted=0", null, null, null, "builtin DESC, rowid")) {
            while (cursor.moveToNext()) methods.add(new PaymentMethod(cursor.getString(0), cursor.getString(1),
                cursor.getString(2), cursor.getInt(3) == 1, cursor.getInt(4) == 1));
        }
        return methods;
    }

    private static String choiceName(String label) {
        String name = label.replaceAll("[\\p{Zs} ]+", " ").trim();
        if (name.isEmpty() || name.length() > 60 || name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Enter a single-line name of up to 60 characters.");
        }
        return name;
    }

    void savePaymentMethod(PaymentMethod existing, String label, String icon) {
        String name = choiceName(label);
        CategoryAppearance.validatePaymentIcon(icon);
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("label", name); values.put("name_key", Category.nameKey(name)); values.put("icon", icon);
            if (existing == null) {
                String restoredId = null;
                try (Cursor archived = db.query("payment_methods", new String[]{"method_id"}, "name_key=? AND deleted=1",
                    new String[]{Category.nameKey(name)}, null, null, null)) {
                    if (archived.moveToFirst()) restoredId = archived.getString(0);
                }
                values.put("enabled", 1); values.put("deleted", 0);
                if (restoredId != null) db.update("payment_methods", values, "method_id=?", new String[]{restoredId});
                else {
                    values.put("method_id", "custom:" + java.util.UUID.randomUUID()); values.put("builtin", 0);
                    db.insertOrThrow("payment_methods", null, values);
                }
            } else {
                if (db.update("payment_methods", values, "method_id=? AND deleted=0", new String[]{existing.id()}) != 1) {
                    throw new IllegalStateException("Payment method is no longer available.");
                }
                ContentValues entry = new ContentValues(); entry.put("wallet", name);
                db.update("entries", entry, "wallet=?", new String[]{existing.label()});
            }
            db.setTransactionSuccessful();
        } catch (SQLiteConstraintException error) {
            throw new IllegalArgumentException("A payment method with this name already exists.", error);
        } finally { db.endTransaction(); }
    }

    void setPaymentEnabled(PaymentMethod method, boolean enabled) {
        ContentValues values = new ContentValues(); values.put("enabled", enabled ? 1 : 0);
        getWritableDatabase().update("payment_methods", values, "method_id=? AND deleted=0", new String[]{method.id()});
    }

    void deletePaymentMethod(PaymentMethod method) {
        if (method.builtin()) throw new IllegalArgumentException("Built-in methods can be turned off, not deleted.");
        ContentValues values = new ContentValues(); values.put("enabled", 0); values.put("deleted", 1);
        getWritableDatabase().update("payment_methods", values, "method_id=?", new String[]{method.id()});
    }

    boolean paymentSelectable(String label) {
        return paymentMethods(true).stream().anyMatch(method -> method.label().equals(label));
    }

    boolean canUseCategory(Category category, long existingId) {
        return categoryEnabled(category) || keepsExistingChoice(existingId, "category", category.id());
    }

    boolean canUsePayment(String payment, long existingId) {
        return paymentSelectable(payment) || keepsExistingChoice(existingId, "wallet", payment);
    }

    private boolean keepsExistingChoice(long existingId, String column, String value) {
        if (existingId == 0) return false;
        try (Cursor cursor = getReadableDatabase().query("entries", new String[]{column}, "id=?",
            new String[]{Long.toString(existingId)}, null, null, null)) {
            return cursor.moveToFirst() && value.equals(cursor.getString(0));
        }
    }

    String categoryLabel(Category category) { return categoryStyle(category, "label", category.label()); }
    String categoryIcon(Category category) { return categoryStyle(category, "icon", CategoryAppearance.defaultIcon(category)); }

    private String categoryStyle(Category category, String column, String fallback) {
        try (Cursor cursor = getReadableDatabase().query("category_styles", new String[]{column},
            "category_id = ?", new String[]{category.id()}, null, null, null)) {
            return cursor.moveToFirst() ? cursor.getString(0) : fallback;
        }
    }

    void editCategory(Category category, String label, String icon) {
        CategoryAppearance.validate(icon);
        String name = label.replaceAll("[\\p{Zs} ]+", " ").trim();
        if (name.isEmpty() || name.length() > Category.MAX_NAME || name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Enter a single-line category name of up to " + Category.MAX_NAME + " characters.");
        }
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Category other : Category.builtIns()) {
                if (!other.id().equals(category.id()) && (category.kind() == null || other.appliesTo(category.kind()))
                    && Category.nameKey(categoryLabel(other)).equals(Category.nameKey(name))) {
                    throw new IllegalArgumentException("A category with this name already exists.");
                }
            }
            for (Category other : customCategories()) {
                if (!other.id().equals(category.id()) && (category.kind() == null || other.kind() == category.kind())
                    && Category.nameKey(categoryLabel(other)).equals(Category.nameKey(name))) {
                    throw new IllegalArgumentException("A category with this name already exists.");
                }
            }
            if (category.isCustom()) {
                Category.custom(category.id(), name, category.kind());
                ContentValues values = new ContentValues();
                values.put("label", name);
                values.put("name_key", Category.nameKey(name));
                if (db.update("custom_categories", values, "category_id = ?", new String[]{category.id()}) != 1) {
                    throw new IllegalStateException("Category is no longer available");
                }
            }
            putCategoryStyle(db, category.id(), name, icon);
            db.setTransactionSuccessful();
        } catch (SQLiteConstraintException error) {
            throw new IllegalArgumentException("A category with this name already exists.", error);
        } finally { db.endTransaction(); }
    }

    private void putCategoryStyle(SQLiteDatabase db, String id, String label, String icon) {
        ContentValues values = new ContentValues();
        values.put("category_id", id);
        values.put("label", label);
        values.put("icon", icon);
        db.insertWithOnConflict("category_styles", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    List<Entry> entries(String from, String until, int limit) {
        List<Entry> entries = new ArrayList<>();
        String filter = from == null ? null : "day >= ? AND day < ?";
        String[] dates = from == null ? null : new String[]{from, until};
        String[] columns = {"e.id", "e.kind", "e.category", "e.paisa", "e.note", "e.day", "e.wallet", "c.label"};
        try (Cursor cursor = getReadableDatabase().query("entries e LEFT JOIN custom_categories c ON c.category_id=e.category",
            columns, filter, dates, null, null, "e.day DESC, e.id DESC", limit > 0 ? Integer.toString(limit) : null)) {
            while (cursor.moveToNext()) {
                Kind kind = Kind.valueOf(cursor.getString(1));
                entries.add(new Entry(cursor.getLong(0), kind,
                    readCategory(cursor.getString(2), kind, cursor.getString(7)), cursor.getLong(3), cursor.getString(4),
                    cursor.getString(5), cursor.getString(6)));
            }
        }
        return entries;
    }

    void save(Entry entry, String feedbackKey, TransactionParser.WordCorrection correction) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (!entry.category.appliesTo(entry.kind)) throw new IllegalArgumentException("Category does not match transaction type");
            if (!canUseCategory(entry.category, entry.id)) throw new IllegalArgumentException("Choose an enabled category.");
            if (!canUsePayment(entry.wallet, entry.id)) throw new IllegalArgumentException("Choose an enabled payment method.");
            if (entry.category.isCustom()) {
                try (Cursor category = db.query("custom_categories", new String[]{"category_id"}, "category_id = ? AND kind = ?",
                    new String[]{entry.category.id(), entry.kind.name()}, null, null, null)) {
                    if (!category.moveToFirst()) throw new IllegalStateException("Category is no longer available");
                }
            }
            ContentValues row = new ContentValues();
            row.put("kind", entry.kind.name());
            row.put("category", entry.category.id());
            row.put("paisa", entry.paisa);
            row.put("note", entry.note);
            row.put("day", entry.day);
            row.put("wallet", entry.wallet);
            if (entry.id == 0) db.insertOrThrow("entries", null, row);
            else if (db.update("entries", row, "id = ?", idArgs(entry.id)) != 1) {
                throw new IllegalStateException("Entry is no longer available");
            }

            if (!feedbackKey.isEmpty()) {
                ContentValues feedback = new ContentValues();
                feedback.put("phrase", feedbackKey);
                feedback.put("kind", entry.kind.name());
                feedback.put("category", entry.category.id());
                feedback.put("updated", System.currentTimeMillis());
                db.insertWithOnConflict("feedback", null, feedback, SQLiteDatabase.CONFLICT_REPLACE);
                db.execSQL("DELETE FROM feedback WHERE phrase IN "
                    + "(SELECT phrase FROM feedback ORDER BY updated DESC, rowid DESC LIMIT -1 OFFSET 250)");
            }
            if (correction != null) {
                ContentValues word = new ContentValues();
                word.put("heard", correction.heard());
                word.put("corrected", correction.corrected());
                word.put("updated", System.currentTimeMillis());
                db.insertWithOnConflict("word_feedback", null, word, SQLiteDatabase.CONFLICT_REPLACE);
                db.execSQL("DELETE FROM word_feedback WHERE heard IN "
                    + "(SELECT heard FROM word_feedback ORDER BY updated DESC, rowid DESC LIMIT -1 OFFSET 250)");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    List<TransactionParser.Preference> preferences() {
        List<TransactionParser.Preference> result = new ArrayList<>();
        String[] columns = {"f.phrase", "f.kind", "f.category", "c.label"};
        try (Cursor cursor = getReadableDatabase().query("feedback f LEFT JOIN custom_categories c ON c.category_id=f.category",
            columns, null, null, null, null, "f.updated DESC, f.rowid DESC")) {
            while (cursor.moveToNext()) {
                Kind kind = Kind.valueOf(cursor.getString(1));
                result.add(new TransactionParser.Preference(cursor.getString(0), kind,
                    readCategory(cursor.getString(2), kind, cursor.getString(3))));
            }
        }
        return result;
    }

    private static Category readCategory(String id, Kind kind, String customLabel) {
        return customLabel == null ? Category.builtIn(id) : new Category(id, customLabel, kind, Set.of());
    }

    Map<String, String> corrections() {
        Map<String, String> result = new HashMap<>();
        try (Cursor cursor = getReadableDatabase().query("word_feedback", new String[]{"heard", "corrected"},
            null, null, null, null, null)) {
            while (cursor.moveToNext()) result.put(cursor.getString(0), cursor.getString(1));
        }
        return result;
    }

    void clearPreferences() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("feedback", null, null);
            db.delete("word_feedback", null, null);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void deleteEntry(long id) {
        getWritableDatabase().delete("entries", "id = ?", idArgs(id));
    }

    List<Qr> codes() {
        List<Qr> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query("qr", null, null, null, null, null, "id DESC")) {
            while (cursor.moveToNext()) result.add(new Qr(cursor.getLong(0), cursor.getString(1), cursor.getString(2)));
        }
        return result;
    }

    void addQr(String label, String file) {
        ContentValues row = new ContentValues();
        row.put("label", label);
        row.put("file", file);
        getWritableDatabase().insertOrThrow("qr", null, row);
    }

    void renameQr(long id, String label) {
        ContentValues row = new ContentValues();
        row.put("label", label);
        getWritableDatabase().update("qr", row, "id = ?", idArgs(id));
    }

    void deleteQr(long id) {
        getWritableDatabase().delete("qr", "id = ?", idArgs(id));
    }

    JSONObject backupData() throws JSONException {
        SQLiteDatabase db = getReadableDatabase();
        JSONObject data = new JSONObject();
        db.beginTransaction();
        try {
            for (String[] table : BACKUP_TABLES) {
                JSONArray rows = new JSONArray();
                try (Cursor cursor = db.query(table[0], null, null, null, null, null, "rowid")) {
                    while (cursor.moveToNext()) {
                        JSONObject row = new JSONObject();
                        for (int i = 1; i < table.length; i++) {
                            String column = table[i];
                            int index = cursor.getColumnIndexOrThrow(column);
                            if (isBackupInteger(column)) row.put(column, cursor.getLong(index));
                            else row.put(column, cursor.getString(index));
                        }
                        rows.put(row);
                    }
                }
                data.put(table[0], rows);
            }
            db.setTransactionSuccessful();
            return data;
        } finally {
            db.endTransaction();
        }
    }

    List<Qr> restoreBackup(JSONObject data) throws JSONException {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            List<Qr> previousCodes = codes();
            Map<String, Category> customCategories = new HashMap<>();
            for (String[] table : BACKUP_TABLES) {
                boolean optional = "category_styles".equals(table[0]) || "category_preferences".equals(table[0])
                    || "payment_methods".equals(table[0]);
                JSONArray rows = optional ? data.optJSONArray(table[0]) : data.getJSONArray(table[0]);
                if (optional && data.has(table[0]) && rows == null) throw new JSONException("Invalid " + table[0]);
                if (rows == null) rows = new JSONArray();
                db.delete(table[0], null, null);
                for (int index = 0; index < rows.length(); index++) {
                    JSONObject row = rows.getJSONObject(index);
                    ContentValues values = new ContentValues();
                    for (int i = 1; i < table.length; i++) {
                        String column = table[i];
                        if (isBackupInteger(column)) {
                            Object value = row.get(column);
                            if (!(value instanceof Integer || value instanceof Long)) throw new JSONException(column);
                            values.put(column, ((Number) value).longValue());
                        } else {
                            Object value = row.get(column);
                            if (!(value instanceof String text)) throw new JSONException(column);
                            switch (column) {
                                case "kind" -> Kind.valueOf(text);
                                case "day" -> LocalDate.parse(text);
                            }
                            values.put(column, text);
                        }
                    }
                    if ("custom_categories".equals(table[0])) {
                        Category category = Category.custom(values.getAsString("category_id"), values.getAsString("label"),
                            Kind.valueOf(values.getAsString("kind")));
                        values.put("label", category.label());
                        values.put("name_key", Category.nameKey(category.label()));
                        customCategories.put(category.id(), category);
                    }
                    if (values.containsKey("category")) {
                        String id = values.getAsString("category");
                        Category category = customCategories.get(id);
                        if (category == null) category = Category.builtIn(id);
                        if (!category.appliesTo(Kind.valueOf(values.getAsString("kind")))) {
                            throw new JSONException("Category does not match transaction type");
                        }
                    }
                    if ("category_styles".equals(table[0])) {
                        String id = values.getAsString("category_id");
                        Category category = customCategories.get(id);
                        if (category == null) category = Category.builtIn(id);
                        String label = values.getAsString("label");
                        if (label.isBlank() || label.length() > Category.MAX_NAME || label.chars().anyMatch(Character::isISOControl)) {
                            throw new JSONException("Invalid category label");
                        }
                        CategoryAppearance.validate(values.getAsString("icon"));
                    }
                    if ("category_preferences".equals(table[0])) {
                        String id = values.getAsString("category_id");
                        Category category = customCategories.get(id);
                        if (category == null) category = Category.builtIn(id);
                        if (!category.isCustom() && values.getAsInteger("deleted") == 1) throw new JSONException("Deleted built-in category");
                    }
                    if ("payment_methods".equals(table[0])) {
                        String name = choiceName(values.getAsString("label"));
                        values.put("label", name); values.put("name_key", Category.nameKey(name));
                        CategoryAppearance.validatePaymentIcon(values.getAsString("icon"));
                        String id = values.getAsString("method_id");
                        boolean builtin = values.getAsInteger("builtin") == 1;
                        if (builtin) {
                            if (CategoryAppearance.PAYMENTS.stream().noneMatch(label -> id.equals("builtin:" + label.toLowerCase(java.util.Locale.ROOT)))) {
                                throw new JSONException("Invalid payment method ID");
                            }
                        } else if (!id.startsWith("custom:")
                            || !id.equals("custom:" + java.util.UUID.fromString(id.substring(7)))) throw new JSONException("Invalid payment method ID");
                        if (builtin && values.getAsInteger("deleted") == 1) throw new JSONException("Deleted built-in payment method");
                    }
                    db.insertOrThrow(table[0], null, values);
                }
            }
            if (!data.has("payment_methods")) seedPayments(db);
            db.setTransactionSuccessful();
            return previousCodes;
        } finally {
            db.endTransaction();
        }
    }

    private static boolean isBackupInteger(String column) {
        return column.equals("id") || column.equals("paisa") || column.equals("updated")
            || column.equals("enabled") || column.equals("deleted") || column.equals("builtin");
    }

    private static String[] idArgs(long id) {
        return new String[]{Long.toString(id)};
    }
}
