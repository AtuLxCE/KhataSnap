package np.paisaledger;

import static np.paisaledger.TransactionParser.Category;
import static np.paisaledger.TransactionParser.Kind;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int INK = 0xff182c25;
    private static final int MUTED = 0xff53665e;
    private static final int GREEN = 0xff14523f;
    private static final int DARK = 0xff103d31;
    private static final int LIME = 0xffdaef9c;
    private static final int PAPER = 0xfff6f7f2;
    private static final int BORDER = 0xffe0e7dd;
    private static final int WHITE = Color.WHITE;
    private static final int RUST = 0xffa04029;
    private static final int MIC_REQUEST = 10;
    private static final int IMAGE_REQUEST = 11;
    private static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    private enum Tab { HOME, ACTIVITY, INSIGHTS, QR }
    private enum Speech { IDLE, RECORDING, PROCESSING }

    private LedgerStore store;
    private VoiceEngine voice;
    private final ExecutorService images = Executors.newSingleThreadExecutor();
    private Tab tab = Tab.HOME;
    private Speech speech = Speech.IDLE;
    private VoiceEngine.Language voiceLanguage;
    private YearMonth month = YearMonth.now(NEPAL);
    private LinearLayout content;
    private File pendingQr;
    private boolean qrBusy;
    private boolean foreground;
    private String voiceStatus = "";
    private String activityFilter = "All";
    private int activityLimit = 50;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new LedgerStore(this);
        voice = new VoiceEngine(this);
        voiceLanguage = VoiceEngine.Language.valueOf(getPreferences(MODE_PRIVATE).getString(
            "voiceLanguage", VoiceEngine.Language.ENGLISH.name()));
        if (state != null) {
            tab = Tab.valueOf(state.getString("tab", Tab.HOME.name()));
            month = YearMonth.parse(state.getString("month", month.toString()));
            activityFilter = state.getString("filter", "All");
            activityLimit = state.getInt("limit", 50);
        }
        render();
        voice.warmUp(voiceLanguage);
        if (state == null) handleShare(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShare(intent);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("tab", tab.name());
        state.putString("month", month.toString());
        state.putString("filter", activityFilter);
        state.putInt("limit", activityLimit);
    }

    @Override protected void onStart() {
        super.onStart();
        foreground = true;
    }

    @Override protected void onStop() {
        foreground = false;
        if (speech == Speech.RECORDING) voice.cancel();
        super.onStop();
    }

    @Override protected void onDestroy() {
        voice.close();
        images.shutdown();
        if (pendingQr != null) pendingQr.delete();
        store.close();
        super.onDestroy();
    }

    private void render() {
        LinearLayout root = column();
        root.setBackgroundColor(PAPER);
        // Respect display cutouts and gesture navigation when Android enforces edge-to-edge.
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            }
            return insets;
        });

        LinearLayout header = row();
        header.setPadding(dp(20), dp(10), dp(20), dp(10));
        LinearLayout logo = iconBox("logo", LIME, DARK, 40);
        header.addView(logo);
        TextView title = text(getString(R.string.app_name), 21, INK, true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1);
        titleParams.leftMargin = dp(10);
        header.addView(title, titleParams);
        header.addView(iconButton("settings", "Settings", this::settings, PAPER, GREEN));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        content = column();
        content.setPadding(dp(20), dp(12), dp(20), dp(24));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        switch (tab) {
            case HOME -> home();
            case ACTIVITY -> activity();
            case INSIGHTS -> insights();
            case QR -> qrVault();
        }

        View divider = new View(this);
        divider.setBackgroundColor(BORDER);
        root.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        LinearLayout navigation = row();
        navigation.setBackgroundColor(WHITE);
        navigation.setPadding(dp(8), dp(4), dp(8), dp(4));
        nav(navigation, Tab.HOME, "Home", "home");
        nav(navigation, Tab.ACTIVITY, "Activity", "activity");
        nav(navigation, Tab.INSIGHTS, "Insights", "insights");
        nav(navigation, Tab.QR, "Bank QR", "qr");
        root.addView(navigation);
        setContentView(root);
    }

    private void nav(LinearLayout navigation, Tab target, String label, String icon) {
        boolean active = target == tab;
        LinearLayout item = column();
        item.setGravity(Gravity.CENTER);
        item.setPadding(0, dp(2), 0, dp(3));
        LinearLayout marker = iconBox(icon, active ? 0xffe2eedb : WHITE, active ? GREEN : MUTED, 32);
        item.addView(marker, new LinearLayout.LayoutParams(dp(48), dp(32)));
        TextView caption = text(label, 11, active ? GREEN : MUTED, active);
        caption.setGravity(Gravity.CENTER);
        item.addView(caption);
        item.setContentDescription(label);
        item.setSelected(active);
        item.setOnClickListener(v -> {
            tab = target;
            render();
        });
        item.setBackground(tappable(WHITE, 12));
        navigation.addView(item, new LinearLayout.LayoutParams(0, dp(61), 1));
    }

    private void home() {
        YearMonth current = YearMonth.now(NEPAL);
        List<LedgerStore.Entry> records = monthEntries(current);
        long income = total(records, Kind.INCOME);
        long expense = total(records, Kind.EXPENSE);
        LinearLayout hero = panel(DARK, 25, 20);
        place(content, hero, 0);
        add(hero, "MONTHLY BALANCE", 11, LIME, true, 0).setLetterSpacing(.13f);
        TextView balance = add(hero, currency(income - expense), 36, WHITE, true, 7);
        balance.setMaxLines(1);
        balance.setAutoSizeTextTypeUniformWithConfiguration(16, 36, 1, TypedValue.COMPLEX_UNIT_SP);
        add(hero, current.format(MONTH), 13, 0xffc9dbd2, false, 3);
        LinearLayout totals = row();
        totals.addView(metric("Income", income, 0xff235646, LIME), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams expenseParams = new LinearLayout.LayoutParams(0, -2, 1);
        expenseParams.leftMargin = dp(10);
        totals.addView(metric("Expenses", expense, 0xff235646, 0xffffd4c4), expenseParams);
        place(hero, totals, 19);

        LinearLayout record = panel(LIME, 23, 17);
        place(content, record, 17);
        LinearLayout prompt = row();
        prompt.addView(iconBox("mic", DARK, LIME, 43));
        LinearLayout words = column();
        words.setPadding(dp(12), 0, 0, 0);
        add(words, "Add by voice", 20, DARK, true, 0);
        add(words, "On-device dictation", 12, GREEN, false, 3);
        prompt.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        record.addView(prompt);
        LinearLayout languages = row();
        languageChoice(languages, VoiceEngine.Language.ENGLISH, "English");
        languageChoice(languages, VoiceEngine.Language.NEPALI, "नेपाली (preview)");
        place(record, languages, 10);
        String example = voiceLanguage == VoiceEngine.Language.ENGLISH
            ? "“I spent 250 rupees on lunch”" : "“Lunch मा २५० रुपैयाँ खर्च भयो”";
        String instruction = switch (speech) {
            case RECORDING -> "Listening… Pause or tap Stop to review.";
            case PROCESSING -> "Transcribing on this device…";
            case IDLE -> voiceStatus.isEmpty() ? example : voiceStatus;
        };
        add(record, instruction, 14, DARK, false, 12);
        String cta = switch (speech) {
            case IDLE -> "Start recording";
            case RECORDING -> "Stop recording";
            case PROCESSING -> "Processing…";
        };
        LinearLayout start = action(cta, speech == Speech.RECORDING ? "stop" : "mic", DARK, WHITE, this::record);
        if (speech == Speech.PROCESSING) start.setEnabled(false);
        place(record, start, 12);
        place(content, action("Add manually", "plus", WHITE, GREEN, () -> entryEditor(null, null, 0)), 10);

        heading(content, "Recent activity", "See all", () -> {
            tab = Tab.ACTIVITY;
            render();
        }, 24);
        List<LedgerStore.Entry> recent = store.entries(null, null, 4);
        if (recent.isEmpty()) {
            empty(content, "activity", "No entries yet", "Add an expense or income to start tracking your money.");
        } else {
            for (LedgerStore.Entry entry : recent) place(content, entryCard(entry), 8);
        }
    }

    private void languageChoice(LinearLayout row, VoiceEngine.Language language, String label) {
        boolean selected = voiceLanguage == language;
        LinearLayout choice = action(label, null, selected ? GREEN : 0xffe9f5c2, selected ? WHITE : GREEN, () -> {
            if (speech != Speech.IDLE || voiceLanguage == language) return;
            voiceLanguage = language;
            voiceStatus = "";
            getPreferences(MODE_PRIVATE).edit().putString("voiceLanguage", language.name()).apply();
            voice.warmUp(language);
            render();
        });
        choice.setSelected(selected);
        choice.setEnabled(speech == Speech.IDLE);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() != 0) params.leftMargin = dp(7);
        row.addView(choice, params);
    }

    private void activity() {
        heading(content, "Activity", "Add entry", () -> entryEditor(null, null, 0), 0);
        add(content, "Your expenses and income in NPR", 14, MUTED, false, 5);
        LinearLayout filters = row();
        for (String filter : new String[]{"All", "Expenses", "Income"}) {
            boolean active = filter.equals(activityFilter);
            LinearLayout item = action(filter, null, active ? GREEN : WHITE, active ? WHITE : GREEN, () -> {
                activityFilter = filter;
                activityLimit = 50;
                render();
            });
            LinearLayout.LayoutParams parameters = new LinearLayout.LayoutParams(0, -2, 1);
            if (filters.getChildCount() > 0) parameters.leftMargin = dp(8);
            filters.addView(item, parameters);
        }
        place(content, filters, 17);

        List<LedgerStore.Entry> entries = store.entries(null, null, 0);
        String previous = "";
        int matches = 0;
        for (LedgerStore.Entry entry : entries) {
            if ("Expenses".equals(activityFilter) && entry.kind() != Kind.EXPENSE
                || "Income".equals(activityFilter) && entry.kind() != Kind.INCOME) continue;
            if (matches++ >= activityLimit) break;
            if (!entry.day().equals(previous)) {
                add(content, LocalDate.parse(entry.day()).format(DAY), 12, MUTED, true, 18);
                previous = entry.day();
            }
            place(content, entryCard(entry), 7);
        }
        if (matches == 0) {
            empty(content, "activity", "No matching entries", "Your saved entries will appear here.");
        }
        if (matches > activityLimit) {
            place(content, action("Show more", null, WHITE, GREEN, () -> {
                activityLimit += 50;
                render();
            }), 12);
        }
    }

    private LinearLayout entryCard(LedgerStore.Entry entry) {
        boolean income = entry.kind() == Kind.INCOME;
        LinearLayout card = row();
        card.setPadding(dp(11), dp(10), dp(11), dp(10));
        card.setBackground(tappable(WHITE, 16));
        card.addView(iconBox(income ? "income" : "expense", income ? 0xffe2f0df : 0xfffaeae3,
            income ? GREEN : RUST, 37));
        LinearLayout words = column();
        words.setPadding(dp(10), 0, dp(7), 0);
        TextView name = add(words, entry.note().isBlank() ? entry.category().label : entry.note(), 14, INK, true, 0);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        add(words, entry.category().label + "  ·  " + LocalDate.parse(entry.day()).format(DAY),
            11, MUTED, false, 3);
        card.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = text((income ? "+" : "−") + currency(entry.paisa()), 14, income ? GREEN : RUST, true);
        value.setMaxWidth(dp(146));
        card.addView(value);
        card.setOnClickListener(v -> entryEditor(entry, null, 0));
        return card;
    }

    private void insights() {
        heading(content, "Insights", null, null, 0);
        LinearLayout period = row();
        period.setBackground(shape(WHITE, 15));
        period.addView(iconButton("back", "Previous month", () -> {
            month = month.minusMonths(1);
            render();
        }, WHITE, GREEN));
        TextView display = text(month.format(MONTH), 16, INK, true);
        display.setGravity(Gravity.CENTER);
        period.addView(display, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout next = iconButton("chevron", "Next month", () -> {
            month = month.plusMonths(1);
            render();
        }, WHITE, GREEN);
        if (!month.isBefore(YearMonth.now(NEPAL))) {
            next.setEnabled(false);
            next.setAlpha(.35f);
        }
        period.addView(next);
        place(content, period, 12);

        List<LedgerStore.Entry> records = monthEntries(month);
        long income = total(records, Kind.INCOME);
        long expense = total(records, Kind.EXPENSE);
        LinearLayout summary = panel(DARK, 22, 17);
        add(summary, "Net balance", 13, LIME, true, 0);
        add(summary, currency(income - expense), 30, WHITE, true, 3);
        add(summary, "Income " + currency(income) + "   •   Expenses " + currency(expense),
            13, 0xffd6e8dc, false, 10);
        place(content, summary, 12);

        heading(content, "Cash flow", null, null, 22);
        LinearLayout trend = panel(WHITE, 17, 15);
        place(content, trend, 9);
        long[] weeklyIncome = new long[5];
        long[] weeklyExpense = new long[5];
        long maximum = 1;
        for (LedgerStore.Entry entry : records) {
            int week = (LocalDate.parse(entry.day()).getDayOfMonth() - 1) / 7;
            long[] values = entry.kind() == Kind.INCOME ? weeklyIncome : weeklyExpense;
            values[week] += entry.paisa();
            maximum = Math.max(maximum, values[week]);
        }
        add(trend, "Income in green · Expenses in orange", 12, MUTED, false, 0);
        for (int i = 0; i < 5 && i * 7 < month.lengthOfMonth(); i++) {
            String label = (i * 7 + 1) + "–" + Math.min((i + 1) * 7, month.lengthOfMonth());
            LinearLayout bars = column();
            bars.setContentDescription("Days " + label + ", income " + currency(weeklyIncome[i])
                + ", expenses " + currency(weeklyExpense[i]));
            bars.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            LinearLayout barRow = row();
            TextView bucket = text(label, 12, MUTED, true);
            barRow.addView(bucket, new LinearLayout.LayoutParams(dp(49), -2));
            LinearLayout tracks = column();
            place(tracks, bar(weeklyIncome[i], maximum, GREEN), 0);
            place(tracks, bar(weeklyExpense[i], maximum, 0xffc26547), 4);
            barRow.addView(tracks, new LinearLayout.LayoutParams(0, -2, 1));
            bars.addView(barRow);
            place(trend, bars, 11);
        }

        heading(content, "Spending by category", null, null, 21);
        if (expense == 0) {
            empty(content, "insights", "No spending this month", "Expense categories will appear after you add entries.");
            return;
        }
        Map<Category, Long> categories = new EnumMap<>(Category.class);
        for (LedgerStore.Entry entry : records) {
            if (entry.kind() == Kind.EXPENSE) categories.merge(entry.category(), entry.paisa(), Long::sum);
        }
        List<Map.Entry<Category, Long>> sorted = new ArrayList<>(categories.entrySet());
        sorted.sort(Map.Entry.<Category, Long>comparingByValue().reversed());
        LinearLayout breakdown = panel(WHITE, 17, 15);
        for (Map.Entry<Category, Long> category : sorted) {
            heading(breakdown, category.getKey().label, currency(category.getValue()), null,
                breakdown.getChildCount() == 0 ? 0 : 11);
            place(breakdown, bar(category.getValue(), expense, GREEN), 7);
        }
        place(content, breakdown, 9);
    }

    private void qrVault() {
        heading(content, "Bank QR", null, null, 0);
        add(content, "Keep your payment QR codes together and share them from here.", 14, MUTED, false, 5);
        place(content, action("Import QR image", "plus", GREEN, WHITE, this::pickImage), 17);
        add(content, "You can also share an image directly from a banking or gallery app.", 12, MUTED, false, 9);
        List<LedgerStore.Qr> codes = store.codes();
        if (codes.isEmpty()) {
            empty(content, "qr", "No QR codes yet", "Choose a screenshot or a saved payment QR image.");
        }
        for (LedgerStore.Qr code : codes) {
            LinearLayout card = row();
            card.setPadding(dp(12), dp(11), dp(8), dp(11));
            card.setBackground(tappable(WHITE, 17));
            card.addView(iconBox("qr", 0xffe6efdd, GREEN, 42));
            TextView title = text(code.label(), 16, INK, true);
            title.setPadding(dp(12), 0, dp(5), 0);
            card.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(iconButton("share", "Share " + code.label(), () -> shareQr(code), WHITE, GREEN));
            card.setOnClickListener(v -> qrDetails(code));
            place(content, card, 10);
        }
    }

    private void record() {
        if (speech == Speech.RECORDING) {
            voice.stop();
            return;
        }
        if (speech != Speech.IDLE) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_REQUEST);
            return;
        }
        voiceStatus = "";
        speech = Speech.RECORDING;
        render();
        voice.start(voiceLanguage, new VoiceEngine.Listener() {
            @Override public void onProcessing() {
                speech = Speech.PROCESSING;
                if (tab == Tab.HOME) render();
            }

            @Override public void onResult(String transcript, long inferenceMs) {
                speech = Speech.IDLE;
                if (foreground) {
                    render();
                    entryEditor(null, TransactionParser.correctTranscript(transcript, store.corrections()), inferenceMs);
                } else {
                    voiceStatus = "Recording ended while the app was in the background.";
                    if (tab == Tab.HOME) render();
                }
            }

            @Override public void onError(String message) {
                speech = Speech.IDLE;
                voiceStatus = message;
                if (tab == Tab.HOME) render();
                else if (foreground) toast(message);
            }
        });
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request != MIC_REQUEST) return;
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) record();
        else toast("Microphone access is needed for voice entry. Manual entry is available.");
    }

    private void entryEditor(LedgerStore.Entry existing, String transcript, long inferenceMs) {
        boolean fromVoice = transcript != null;
        boolean editing = existing != null;
        List<TransactionParser.Preference> preferences = fromVoice ? store.preferences() : List.of();
        TransactionParser.Draft parsed = fromVoice ? TransactionParser.parse(transcript, preferences)
            : editing ? new TransactionParser.Draft(existing.paisa(), existing.kind(), existing.category())
            : new TransactionParser.Draft(null, Kind.EXPENSE, Category.OTHER);

        LinearLayout form = column();
        form.setPadding(dp(21), dp(5), dp(21), dp(12));
        if (fromVoice) {
            add(form, "Check the amount, type, and category before saving.", 14, MUTED, false, 4);
            add(form, "On-device transcription · " + String.format(Locale.ROOT, "%.1f s", inferenceMs / 1000.0),
                12, GREEN, false, 6);
        }

        add(form, "Amount (NPR)", 13, INK, true, 12);
        EditText amount = field("e.g. 250 or २५०", parsed.paisa() == null ? "" : decimal(parsed.paisa()),
            InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, 22);
        form.addView(amount);

        add(form, "Type", 13, INK, true, 10);
        Spinner kind = spinner(List.of("Choose income or expense", "Expense", "Income"));
        form.addView(kind);
        add(form, "Category", 13, INK, true, 10);
        Spinner category = new Spinner(this);
        form.addView(category);
        List<Category> available = new ArrayList<>();
        Category[] pending = {parsed.category()};
        kind.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Category selected = pending[0] != null ? pending[0]
                    : category.getSelectedItemPosition() < 0 ? Category.OTHER : available.get(category.getSelectedItemPosition());
                pending[0] = null;
                setCategories(category, available, position, selected);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        kind.setSelection(kindPosition(parsed.kind()));
        setCategories(category, available, kindPosition(parsed.kind()), parsed.category());

        add(form, "Date", 13, INK, true, 11);
        LocalDate[] day = {editing ? LocalDate.parse(existing.day()) : LocalDate.now(NEPAL)};
        TextView date = text(day[0].format(DAY), 16, GREEN, true);
        date.setGravity(Gravity.CENTER_VERTICAL);
        date.setMinHeight(dp(45));
        date.setOnClickListener(v -> new DatePickerDialog(this,
            (picker, year, monthIndex, dayOfMonth) -> {
                day[0] = LocalDate.of(year, monthIndex + 1, dayOfMonth);
                date.setText(day[0].format(DAY));
            }, day[0].getYear(), day[0].getMonthValue() - 1, day[0].getDayOfMonth()).show());
        form.addView(date);

        add(form, fromVoice ? "Transcript / note" : "Note", 13, INK, true, 8);
        String oldNote = editing ? existing.note() : fromVoice ? transcript : "";
        EditText note = field("Optional", oldNote, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 500);
        note.setMaxLines(3);
        form.addView(note);
        CheckBox learn = new CheckBox(this);
        CheckBox learnWord = new CheckBox(this);
        learnWord.setText(R.string.remember_word);
        if (fromVoice) {
            place(form, action("Recheck edited transcript", null, 0xffe8f0e4, GREEN, () -> {
                String revised = note.getText().toString();
                TransactionParser.Draft updated = TransactionParser.parse(revised, preferences);
                amount.setText(updated.paisa() == null ? "" : decimal(updated.paisa()));
                int position = kindPosition(updated.kind());
                pending[0] = updated.category();
                kind.setSelection(position);
                setCategories(category, available, position, updated.category());
            }), 5);
            learn.setText(R.string.remember_suggestions);
            learn.setChecked(true);
            place(form, learn, 5);
            learnWord.setVisibility(View.GONE);
            place(form, learnWord, 0);
            note.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                    learnWord.setChecked(false);
                    boolean eligible = TransactionParser.wordCorrection(transcript, text.toString()) != null;
                    learnWord.setVisibility(eligible ? View.VISIBLE : View.GONE);
                }
                @Override public void afterTextChanged(android.text.Editable text) {}
            });
        }

        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setTitle(editing ? "Edit entry" : fromVoice ? "Review voice entry" : "Add entry")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null);
        if (editing) builder.setNeutralButton("Delete", (dialog, button) -> confirm("Delete this entry?",
            "Delete", () -> {
                store.deleteEntry(existing.id());
                render();
            }));
        AlertDialog dialog = builder.create();
        dialog.show();
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            Long value = TransactionParser.enteredPaisa(amount.getText().toString());
            if (value == null) {
                amount.setError("Enter a positive NPR amount with up to two decimal places.");
                amount.requestFocus();
                return;
            }
            int position = kind.getSelectedItemPosition();
            if (position <= 0) {
                toast("Choose Expense or Income.");
                return;
            }
            Kind selectedKind = position == 1 ? Kind.EXPENSE : Kind.INCOME;
            Category selectedCategory = available.get(category.getSelectedItemPosition());
            String key = "";
            if (fromVoice && learn.isChecked()
                && (parsed.kind() != selectedKind || parsed.category() != selectedCategory)) {
                key = TransactionParser.learningKey(transcript);
            }
            TransactionParser.WordCorrection correction = fromVoice && learnWord.isChecked()
                ? TransactionParser.wordCorrection(transcript, note.getText().toString()) : null;
            try {
                store.save(new LedgerStore.Entry(editing ? existing.id() : 0, selectedKind, selectedCategory,
                    value, note.getText().toString().trim(), day[0].toString()), key, correction);
                dialog.dismiss();
                render();
                toast(key.isEmpty() && correction == null ? "Entry saved" : "Entry saved and feedback remembered");
            } catch (RuntimeException error) {
                toast("Could not save the entry. Try again.");
            }
        });
    }

    private int kindPosition(Kind kind) {
        if (kind == null) return 0;
        return kind == Kind.EXPENSE ? 1 : 2;
    }

    private void setCategories(Spinner spinner, List<Category> available, int position, Category preferred) {
        available.clear();
        for (Category option : Category.values()) {
            if (position == 0 || option == Category.OTHER
                || position == 1 && option.kind == Kind.EXPENSE
                || position == 2 && option.kind == Kind.INCOME) available.add(option);
        }
        List<String> labels = new ArrayList<>();
        for (Category option : available) labels.add(option.label);
        setAdapter(spinner, labels);
        int index = available.indexOf(preferred);
        spinner.setSelection(index >= 0 ? index : available.indexOf(Category.OTHER));
    }

    private void settings() {
        int learned = store.preferences().size();
        int words = store.corrections().size();
        new AlertDialog.Builder(this).setTitle("Voice feedback")
            .setMessage(learned + (learned == 1 ? " phrase learned" : " phrases learned")
                + " · " + words + (words == 1 ? " word corrected" : " words corrected")
                + "\n\nReview feedback improves type, category, and spelling suggestions on this device. "
                + "You can optionally teach a single corrected word during voice review. "
                + "Voice recordings are processed on this device and discarded.")
            .setPositiveButton("Done", null)
            .setNeutralButton("Clear feedback", (dialog, button) -> confirm("Clear learned suggestions?",
                "Clear", () -> {
                    store.clearPreferences();
                    toast("Voice feedback cleared");
                }))
            .show();
    }

    private void handleShare(Intent intent) {
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            Uri image;
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                image = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            } else {
                image = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            }
            if (image != null) importQr(image);
            else toast("The sharing app did not include an image.");
        }
    }

    private void pickImage() {
        if (qrBusy || pendingQr != null) {
            toast("A QR image is already being imported.");
            return;
        }
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.setType("image/*");
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(picker, IMAGE_REQUEST);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == IMAGE_REQUEST && result == RESULT_OK && data != null && data.getData() != null) {
            importQr(data.getData());
        }
    }

    private void importQr(Uri uri) {
        if (qrBusy || isDestroyed() || pendingQr != null) {
            toast("A QR image is already being imported.");
            return;
        }
        if (!"content".equals(uri.getScheme())) {
            toast("Open a QR image from your gallery or banking app.");
            return;
        }
        qrBusy = true;
        tab = Tab.QR;
        render();
        images.execute(() -> {
            File staged = null;
            try {
                var bitmap = QrImages.readBankImage(getContentResolver(), uri);
                try {
                    staged = File.createTempFile("qr-import-", ".png", getCacheDir());
                    QrImages.savePng(bitmap, staged);
                } finally {
                    bitmap.recycle();
                }
                File ready = staged;
                runOnUiThread(() -> {
                    qrBusy = false;
                    if (isDestroyed() || isFinishing()) ready.delete();
                    else nameQr(ready, null);
                });
            } catch (IOException | RuntimeException error) {
                if (staged != null) staged.delete();
                runOnUiThread(() -> {
                    qrBusy = false;
                    if (!isDestroyed()) toast(error instanceof IOException && error.getMessage() != null
                        ? error.getMessage() : "Could not import the QR image.");
                });
            }
        });
    }

    private void nameQr(File staged, LedgerStore.Qr existing) {
        pendingQr = staged;
        LinearLayout form = column();
        form.setPadding(dp(21), dp(7), dp(21), dp(7));
        EditText label = field("e.g. Nabil Bank or eSewa", existing == null ? "" : existing.label(),
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 60);
        label.setSingleLine(true);
        form.addView(label);
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(existing == null ? "Name this QR code" : "Rename QR code")
            .setView(form)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null)
            .create();
        dialog.setOnDismissListener(ignored -> {
            pendingQr = null;
            if (staged != null) staged.delete();
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = label.getText().toString().trim();
            if (name.isEmpty()) {
                label.setError("Enter a label for this QR code.");
                return;
            }
            File destination = null;
            try {
                if (existing == null) {
                    File directory = new File(getFilesDir(), "bank-qr");
                    Files.createDirectories(directory.toPath());
                    destination = new File(directory, UUID.randomUUID() + ".png");
                    Files.move(staged.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE);
                    try {
                        store.addQr(name, destination.getName());
                    } catch (RuntimeException error) {
                        Files.move(destination.toPath(), staged.toPath(), StandardCopyOption.ATOMIC_MOVE);
                        throw error;
                    }
                } else {
                    store.renameQr(existing.id(), name);
                }
                dialog.dismiss();
                tab = Tab.QR;
                render();
                toast(existing == null ? "QR code saved" : "QR label updated");
            } catch (IOException | RuntimeException error) {
                toast("Could not save the QR code. Try again.");
            }
        });
    }

    private File qrFile(LedgerStore.Qr code) {
        return new File(new File(getFilesDir(), "bank-qr"), code.file());
    }

    private void qrDetails(LedgerStore.Qr code) {
        LinearLayout body = column();
        body.setPadding(dp(17), 0, dp(17), dp(12));
        ImageView image = new ImageView(this);
        image.setImageURI(Uri.fromFile(qrFile(code)));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription("Payment QR image for " + code.label());
        body.addView(image, new LinearLayout.LayoutParams(-1, dp(280)));
        place(body, action("Rename", null, 0xffe9f0e6, GREEN, () -> nameQr(null, code)), 8);
        new AlertDialog.Builder(this).setTitle(code.label()).setView(body)
            .setPositiveButton("Share", (dialog, button) -> shareQr(code))
            .setNeutralButton("Delete", (dialog, button) -> confirm("Delete this QR code?", "Delete", () -> {
                File file = qrFile(code);
                if (file.exists() && !file.delete()) {
                    toast("Could not delete the QR image.");
                    return;
                }
                store.deleteQr(code.id());
                render();
            }))
            .setNegativeButton("Close", null).show();
    }

    private void shareQr(LedgerStore.Qr code) {
        File file = qrFile(code);
        if (!file.isFile()) {
            toast("This QR image is unavailable.");
            return;
        }
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".qr", file);
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("image/png");
        share.putExtra(Intent.EXTRA_STREAM, uri);
        share.setClipData(ClipData.newRawUri(code.label(), uri));
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share, "Share " + code.label()));
    }

    private void confirm(String title, String action, Runnable task) {
        new AlertDialog.Builder(this).setTitle(title).setNegativeButton("Cancel", null)
            .setPositiveButton(action, (dialog, button) -> task.run()).show();
    }

    private List<LedgerStore.Entry> monthEntries(YearMonth selected) {
        return store.entries(selected.atDay(1).toString(), selected.plusMonths(1).atDay(1).toString(), 0);
    }

    private long total(List<LedgerStore.Entry> entries, Kind kind) {
        long result = 0;
        for (LedgerStore.Entry entry : entries) if (entry.kind() == kind) result += entry.paisa();
        return result;
    }

    private static String decimal(long paisa) {
        return java.math.BigDecimal.valueOf(paisa, 2).stripTrailingZeros().toPlainString();
    }

    private static String currency(long paisa) {
        return "रु " + String.format(Locale.ENGLISH, paisa % 100 == 0 ? "%,d" : "%,.2f",
            paisa % 100 == 0 ? (Object) (paisa / 100) : java.math.BigDecimal.valueOf(paisa, 2));
    }

    private LinearLayout metric(String label, long paisa, int fill, int accent) {
        LinearLayout metric = panel(fill, 13, 11);
        add(metric, label, 12, accent, true, 0);
        TextView number = add(metric, currency(paisa), 17, WHITE, true, 4);
        number.setMaxLines(1);
        number.setAutoSizeTextTypeUniformWithConfiguration(10, 17, 1, TypedValue.COMPLEX_UNIT_SP);
        return metric;
    }

    private View bar(long value, long maximum, int fill) {
        LinearLayout track = row();
        track.setBackground(shape(0xffebefea, 4));
        track.setWeightSum(1);
        if (value > 0) {
            View segment = new View(this);
            segment.setBackground(shape(fill, 4));
            track.addView(segment, new LinearLayout.LayoutParams(0, dp(6), (float) value / maximum));
        }
        track.setMinimumHeight(dp(6));
        return track;
    }

    private void empty(LinearLayout parent, String icon, String title, String subtitle) {
        LinearLayout card = panel(WHITE, 17, 15);
        card.addView(iconBox(icon, 0xffe6efdd, GREEN, 35));
        add(card, title, 16, INK, true, 8);
        add(card, subtitle, 13, MUTED, false, 4);
        place(parent, card, 10);
    }

    private void heading(LinearLayout parent, String title, String trailing, Runnable click, int margin) {
        LinearLayout heading = row();
        TextView label = text(title, parent == content ? 22 : 14, INK, true);
        heading.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (trailing != null) {
            TextView end = text(trailing, 13, GREEN, true);
            if (click != null) {
                end.setGravity(Gravity.CENTER_VERTICAL);
                end.setMinimumHeight(dp(44));
                end.setPadding(dp(8), 0, dp(3), 0);
                end.setBackground(tappable(PAPER, 10));
                end.setOnClickListener(v -> click.run());
            }
            heading.addView(end);
        }
        place(parent, heading, margin);
    }

    private EditText field(String hint, String value, int input, int length) {
        EditText field = new EditText(this);
        field.setTextSize(16);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setHint(hint);
        field.setInputType(input);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(length)});
        field.setText(value);
        field.setMinimumHeight(dp(46));
        return field;
    }

    private Spinner spinner(List<String> labels) {
        Spinner spinner = new Spinner(this);
        setAdapter(spinner, labels);
        return spinner;
    }

    private void setAdapter(Spinner spinner, List<String> labels) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setMinimumHeight(dp(42));
        spinner.setAdapter(adapter);
    }

    private LinearLayout action(String label, String icon, int fill, int foreground, Runnable click) {
        LinearLayout button = row();
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(8), dp(5), dp(8), dp(5));
        button.setBackground(tappable(fill, 13));
        if (icon != null) {
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(19), dp(19));
            iconParams.rightMargin = dp(7);
            button.addView(new Mark(this, icon, foreground), iconParams);
        }
        TextView caption = text(label, 14, foreground, true);
        caption.setGravity(Gravity.CENTER);
        button.addView(caption);
        button.setContentDescription(label);
        button.setFocusable(true);
        button.setOnClickListener(v -> click.run());
        return button;
    }

    private LinearLayout iconButton(String icon, String label, Runnable click, int fill, int foreground) {
        LinearLayout button = iconBox(icon, fill, foreground, 48);
        button.setBackground(tappable(fill, 13));
        button.setContentDescription(label);
        button.setFocusable(true);
        button.setOnClickListener(v -> click.run());
        return button;
    }

    private LinearLayout iconBox(String icon, int fill, int foreground, int size) {
        LinearLayout box = row();
        box.setGravity(Gravity.CENTER);
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        box.setBackground(shape(fill, 12));
        box.addView(new Mark(this, icon, foreground), new LinearLayout.LayoutParams(dp(21), dp(21)));
        return box;
    }

    private LinearLayout panel(int fill, int radius, int padding) {
        LinearLayout panel = column();
        panel.setBackground(shape(fill, radius));
        panel.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        return panel;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private LinearLayout row() {
        LinearLayout view = new LinearLayout(this);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private TextView text(String label, int size, int color, boolean strong) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(strong ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return view;
    }

    private TextView add(LinearLayout parent, String label, int size, int color, boolean strong, int margin) {
        TextView view = text(label, size, color, strong);
        place(parent, view, margin);
        return view;
    }

    private void place(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams parameters = new LinearLayout.LayoutParams(-1, -2);
        parameters.topMargin = dp(margin);
        parent.addView(child, parameters);
    }

    private GradientDrawable shape(int fill, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private RippleDrawable tappable(int fill, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x2814604d),
            shape(fill, radius), shape(WHITE, radius));
    }

    private int dp(float amount) {
        return Math.round(amount * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
