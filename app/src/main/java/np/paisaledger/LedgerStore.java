package np.paisaledger;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

final class LedgerStore extends SQLiteOpenHelper {
    private static final String[][] BACKUP_TABLES = {
        {"entries", "id", "kind", "category", "paisa", "note", "day", "wallet"},
        {"feedback", "phrase", "kind", "category", "updated"},
        {"word_feedback", "heard", "corrected", "updated"},
        {"qr", "id", "label", "file"}
    };

    record Entry(long id, TransactionParser.Kind kind, TransactionParser.Category category,
                 long paisa, String note, String day, String wallet) {}
    record Qr(long id, String label, String file) {}

    LedgerStore(Context context) {
        super(context, "ledger.db", null, 3);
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
    }

    private void createCorrections(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE word_feedback (heard TEXT PRIMARY KEY, corrected TEXT NOT NULL, updated INTEGER NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) createCorrections(db);
        if (oldVersion < 3) db.execSQL("ALTER TABLE entries ADD COLUMN wallet TEXT NOT NULL DEFAULT 'Cash'");
    }

    List<Entry> entries(String from, String until, int limit) {
        List<Entry> entries = new ArrayList<>();
        String filter = from == null ? null : "day >= ? AND day < ?";
        String[] dates = from == null ? null : new String[]{from, until};
        try (Cursor cursor = getReadableDatabase().query("entries", null, filter, dates, null, null,
            "day DESC, id DESC", limit > 0 ? Integer.toString(limit) : null)) {
            while (cursor.moveToNext()) {
                entries.add(new Entry(cursor.getLong(0), TransactionParser.Kind.valueOf(cursor.getString(1)),
                    TransactionParser.Category.valueOf(cursor.getString(2)), cursor.getLong(3), cursor.getString(4),
                    cursor.getString(5), cursor.getString(6)));
            }
        }
        return entries;
    }

    void save(Entry entry, String feedbackKey, TransactionParser.WordCorrection correction) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues row = new ContentValues();
            row.put("kind", entry.kind.name());
            row.put("category", entry.category.name());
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
                feedback.put("category", entry.category.name());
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
        try (Cursor cursor = getReadableDatabase().query("feedback", new String[]{"phrase", "kind", "category"},
            null, null, null, null, "updated DESC, rowid DESC")) {
            while (cursor.moveToNext()) {
                result.add(new TransactionParser.Preference(cursor.getString(0),
                    TransactionParser.Kind.valueOf(cursor.getString(1)),
                    TransactionParser.Category.valueOf(cursor.getString(2))));
            }
        }
        return result;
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
            for (String[] table : BACKUP_TABLES) {
                JSONArray rows = data.getJSONArray(table[0]);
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
                                case "kind" -> TransactionParser.Kind.valueOf(text);
                                case "category" -> TransactionParser.Category.valueOf(text);
                                case "day" -> LocalDate.parse(text);
                            }
                            values.put(column, text);
                        }
                    }
                    db.insertOrThrow(table[0], null, values);
                }
            }
            db.setTransactionSuccessful();
            return previousCodes;
        } finally {
            db.endTransaction();
        }
    }

    private static boolean isBackupInteger(String column) {
        return column.equals("id") || column.equals("paisa") || column.equals("updated");
    }

    private static String[] idArgs(long id) {
        return new String[]{Long.toString(id)};
    }
}
