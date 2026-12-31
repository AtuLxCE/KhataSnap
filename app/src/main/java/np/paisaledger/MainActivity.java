package np.paisaledger;

import static np.paisaledger.TransactionParser.Category;
import static np.paisaledger.TransactionParser.Kind;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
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
    private static final String APPEARANCE_PREFS = "appearance";
    private static final String THEME_KEY = "theme";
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
    private YearMonth month = YearMonth.now(NEPAL);
    private LinearLayout content;
    private ScrollView tabScroll;
    private GlassTabs glassTabs;
    private Appearance appearance;
    private Appearance.Palette colors;
    private File pendingQr;
    private boolean qrBusy;
    private boolean foreground;
    private String voiceStatus = "";
    private String activityFilter = "All";
    private int activityLimit = 50;

    @Override public void onCreate(Bundle state) {
        appearance = Appearance.from(getSharedPreferences(APPEARANCE_PREFS, MODE_PRIVATE)
            .getString(THEME_KEY, Appearance.LIGHT.name()));
        colors = appearance.palette;
        setTheme(appearance.style);
        super.onCreate(state);
        store = new LedgerStore(this);
        voice = new VoiceEngine(this);
        if (state != null) {
            tab = Tab.valueOf(state.getString("tab", Tab.HOME.name()));
            month = YearMonth.parse(state.getString("month", month.toString()));
            activityFilter = state.getString("filter", "All");
            activityLimit = state.getInt("limit", 50);
        }
        render();
        voice.warmUp();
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
        root.setBackgroundColor(colors.page());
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
        header.setPadding(dp(20), dp(6), dp(14), dp(6));
        LinearLayout logo = iconBox("logo", colors.accent(), colors.onAccent(), 36);
        header.addView(logo);
        TextView title = text(getString(R.string.app_name), 21, colors.ink(), true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1);
        titleParams.leftMargin = dp(10);
        header.addView(title, titleParams);
        header.addView(iconButton("settings", "Settings", this::settings, colors.page(), colors.accent()));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout body = new FrameLayout(this);
        tabScroll = new ScrollView(this);
        tabScroll.setFillViewport(true);
        tabScroll.setVerticalScrollBarEnabled(false);
        body.addView(tabScroll, new FrameLayout.LayoutParams(-1, -1));

        glassTabs = new GlassTabs(this, colors, tab.ordinal(), index -> selectTab(Tab.values()[index]));
        int maxWidth = Math.min(dp(480), getResources().getDisplayMetrics().widthPixels - dp(32));
        FrameLayout.LayoutParams dock = new FrameLayout.LayoutParams(maxWidth, dp(GlassTabs.HEIGHT),
            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dock.bottomMargin = dp(GlassTabs.BOTTOM_MARGIN);
        body.addView(glassTabs, dock);
        tabScroll.setOnScrollChangeListener((view, x, y, previousX, previousY) -> glassTabs.invalidateBackdrop());
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        showTabContent(0);
    }

    private void selectTab(Tab next) {
        if (tab == next) return;
        int direction = Integer.compare(next.ordinal(), tab.ordinal());
        tab = next;
        glassTabs.select(next.ordinal());
        showTabContent(direction);
    }

    private void showTabContent(int direction) {
        tabScroll.removeAllViews();
        content = column();
        content.setPadding(dp(20), dp(12), dp(20), dp(GlassTabs.HEIGHT + GlassTabs.BOTTOM_MARGIN + 24));
        tabScroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        tabScroll.scrollTo(0, 0);
        glassTabs.setBackdrop(content);
        switch (tab) {
            case HOME -> home();
            case ACTIVITY -> activity();
            case INSIGHTS -> insights();
            case QR -> qrVault();
        }
        if (direction != 0 && ValueAnimator.areAnimatorsEnabled()) {
            content.setAlpha(.64f);
            content.setTranslationX(dp(13) * direction);
            content.animate().alpha(1f).translationX(0f).setDuration(260)
                .setInterpolator(new PathInterpolator(.2f, .65f, .25f, 1f)).start();
        }
    }

    private void home() {
        YearMonth current = YearMonth.now(NEPAL);
        List<LedgerStore.Entry> records = monthEntries(current);
        long income = total(records, Kind.INCOME);
        long expense = total(records, Kind.EXPENSE);
        place(content, balanceCard(current, income, expense), 0);

        heading(content, "Quick add", null, null, 23);
        String label = switch (speech) {
            case IDLE -> "Record expense or income";
            case RECORDING -> "Stop recording";
            case PROCESSING -> "Transcribing…";
        };
        String icon = speech == Speech.RECORDING ? "stop" : "mic";
        LinearLayout record = action(label, icon, speech == Speech.RECORDING ? colors.expense() : colors.accent(), colors.onAccent(), this::record);
        record.setMinimumHeight(dp(56));
        if (speech == Speech.PROCESSING) {
            record.setEnabled(false);
            record.setAlpha(.65f);
        }
        place(content, record, 9);
        if (speech == Speech.RECORDING || !voiceStatus.isEmpty()) {
            String status = speech == Speech.RECORDING ? "Listening. Tap Stop recording when you’re done." : voiceStatus;
            TextView voiceMessage = add(content, status, 13, colors.muted(), false, 8);
            voiceMessage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
        LinearLayout manual = action("Add manually", "plus", colors.tint(), colors.accent(), () -> entryEditor(null, null));
        manual.setEnabled(speech == Speech.IDLE);
        if (speech != Speech.IDLE) manual.setAlpha(.55f);
        place(content, manual, 8);

        List<LedgerStore.Entry> recent = store.entries(null, null, 4);
        heading(content, "Recent activity", recent.isEmpty() ? null : "See all",
            () -> selectTab(Tab.ACTIVITY), 22);
        if (recent.isEmpty()) {
            empty(content, "activity", "No entries yet", "Record or enter your first transaction.");
        } else {
            for (LedgerStore.Entry entry : recent) place(content, entryCard(entry), 8);
        }
    }

    private LinearLayout balanceCard(YearMonth period, long income, long expense) {
        LinearLayout card = panel(colors.surface(), 21, 18);
        LinearLayout top = row();
        TextView title = text("Net balance", 14, colors.ink(), true);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(text(period.format(MONTH), 12, colors.muted(), false));
        card.addView(top);
        TextView balance = add(card, currency(income - expense), 32, colors.ink(), true, 5);
        balance.setMaxLines(1);
        balance.setAutoSizeTextTypeUniformWithConfiguration(16, 32, 1, TypedValue.COMPLEX_UNIT_SP);
        View rule = new View(this);
        rule.setBackgroundColor(colors.border());
        LinearLayout.LayoutParams ruleParams = new LinearLayout.LayoutParams(-1, dp(1));
        ruleParams.topMargin = dp(12);
        card.addView(rule, ruleParams);

        LinearLayout totals = row();
        totals.addView(metric("Income", income, colors.accent()), new LinearLayout.LayoutParams(0, -2, 1));
        totals.addView(metric("Expenses", expense, colors.expense()), new LinearLayout.LayoutParams(0, -2, 1));
        place(card, totals, 11);
        return card;
    }

    private void activity() {
        heading(content, "Activity", "Add entry", () -> entryEditor(null, null), 0);
        LinearLayout filters = row();
        for (String filter : new String[]{"All", "Expenses", "Income"}) {
            boolean active = filter.equals(activityFilter);
            LinearLayout item = action(filter, null, active ? colors.accent() : colors.surface(), active ? colors.onAccent() : colors.accent(), () -> {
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
                add(content, LocalDate.parse(entry.day()).format(DAY), 12, colors.muted(), true, 18);
                previous = entry.day();
            }
            place(content, entryCard(entry), 7);
        }
        if (matches == 0) {
            empty(content, "activity", "No matching entries", "Your saved entries will appear here.");
        }
        if (matches > activityLimit) {
            place(content, action("Show more", null, colors.surface(), colors.accent(), () -> {
                activityLimit += 50;
                render();
            }), 12);
        }
    }

    private LinearLayout entryCard(LedgerStore.Entry entry) {
        boolean income = entry.kind() == Kind.INCOME;
        LinearLayout card = row();
        card.setPadding(dp(11), dp(10), dp(11), dp(10));
        card.setBackground(tappable(colors.surface(), 16));
        card.addView(iconBox(income ? "income" : "expense", income ? colors.tint() : colors.expenseTint(),
            income ? colors.accent() : colors.expense(), 37));
        LinearLayout words = column();
        words.setPadding(dp(10), 0, dp(7), 0);
        boolean hasNote = !entry.note().isBlank();
        TextView name = add(words, hasNote ? entry.note() : entry.category().label, 14, colors.ink(), true, 0);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        String date = LocalDate.parse(entry.day()).format(DAY);
        add(words, hasNote ? entry.category().label + "  ·  " + date : date, 11, colors.muted(), false, 3);
        card.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = text((income ? "+" : "−") + currency(entry.paisa()), 14, income ? colors.accent() : colors.expense(), true);
        value.setMaxWidth(dp(146));
        card.addView(value);
        card.setOnClickListener(v -> entryEditor(entry, null));
        return card;
    }

    private void insights() {
        heading(content, "Insights", null, null, 0);
        LinearLayout period = row();
        period.setBackground(shape(colors.surface(), 15));
        period.addView(iconButton("back", "Previous month", () -> {
            month = month.minusMonths(1);
            render();
        }, colors.surface(), colors.accent()));
        TextView display = text(month.format(MONTH), 16, colors.ink(), true);
        display.setGravity(Gravity.CENTER);
        period.addView(display, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout next = iconButton("chevron", "Next month", () -> {
            month = month.plusMonths(1);
            render();
        }, colors.surface(), colors.accent());
        if (!month.isBefore(YearMonth.now(NEPAL))) {
            next.setEnabled(false);
            next.setAlpha(.35f);
        }
        period.addView(next);
        place(content, period, 12);

        List<LedgerStore.Entry> records = monthEntries(month);
        long income = total(records, Kind.INCOME);
        long expense = total(records, Kind.EXPENSE);
        place(content, balanceCard(month, income, expense), 12);

        heading(content, "Cash flow", null, null, 22);
        LinearLayout trend = panel(colors.surface(), 17, 15);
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
        add(trend, "Income in green · Expenses in orange", 12, colors.muted(), false, 0);
        for (int i = 0; i < 5 && i * 7 < month.lengthOfMonth(); i++) {
            String label = (i * 7 + 1) + "–" + Math.min((i + 1) * 7, month.lengthOfMonth());
            LinearLayout bars = column();
            bars.setContentDescription("Days " + label + ", income " + currency(weeklyIncome[i])
                + ", expenses " + currency(weeklyExpense[i]));
            bars.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            LinearLayout barRow = row();
            TextView bucket = text(label, 12, colors.muted(), true);
            barRow.addView(bucket, new LinearLayout.LayoutParams(dp(49), -2));
            LinearLayout tracks = column();
            place(tracks, bar(weeklyIncome[i], maximum, colors.accent()), 0);
            place(tracks, bar(weeklyExpense[i], maximum, colors.expense()), 4);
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
        LinearLayout breakdown = panel(colors.surface(), 17, 15);
        for (Map.Entry<Category, Long> category : sorted) {
            heading(breakdown, category.getKey().label, currency(category.getValue()), null,
                breakdown.getChildCount() == 0 ? 0 : 11);
            place(breakdown, bar(category.getValue(), expense, colors.accent()), 7);
        }
        place(content, breakdown, 9);
    }

    private void qrVault() {
        heading(content, "Bank QR", null, null, 0);
        place(content, action("Add QR code", "plus", colors.accent(), colors.onAccent(), this::pickImage), 12);
        List<LedgerStore.Qr> codes = store.codes();
        if (codes.isEmpty()) {
            empty(content, "qr", "No QR codes yet", "Choose a screenshot or a saved payment QR image.");
        }
        for (LedgerStore.Qr code : codes) {
            LinearLayout card = row();
            card.setPadding(dp(12), dp(11), dp(8), dp(11));
            card.setBackground(tappable(colors.surface(), 17));
            card.addView(iconBox("qr", colors.tint(), colors.accent(), 42));
            TextView title = text(code.label(), 16, colors.ink(), true);
            title.setPadding(dp(12), 0, dp(8), 0);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout share = compactAction("Share", "share", colors.tint(), colors.accent(), () -> shareQr(code));
            share.setContentDescription("Share " + code.label());
            card.addView(share, new LinearLayout.LayoutParams(-2, -2));
            card.setOnClickListener(v -> openQrViewer(code));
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
        voice.start(new VoiceEngine.Listener() {
            @Override public void onProcessing() {
                speech = Speech.PROCESSING;
                if (tab == Tab.HOME) render();
            }

            @Override public void onResult(String transcript) {
                speech = Speech.IDLE;
                if (foreground) {
                    render();
                    entryEditor(null, TransactionParser.correctTranscript(transcript, store.corrections()));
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

    private void entryEditor(LedgerStore.Entry existing, String transcript) {
        boolean fromVoice = transcript != null;
        boolean editing = existing != null;
        List<TransactionParser.Preference> preferences = fromVoice ? store.preferences() : List.of();
        TransactionParser.Draft parsed = fromVoice ? TransactionParser.parse(transcript, preferences)
            : editing ? new TransactionParser.Draft(existing.paisa(), existing.kind(), existing.category())
            : new TransactionParser.Draft(null, Kind.EXPENSE, Category.OTHER);

        LinearLayout form = column();
        form.setPadding(dp(21), dp(5), dp(21), dp(12));
        add(form, "Amount (NPR)", 13, colors.ink(), true, 12);
        EditText amount = field("e.g. 250.50", parsed.paisa() == null ? "" : decimal(parsed.paisa()),
            InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, 22);
        form.addView(amount);

        add(form, "Type", 13, colors.ink(), true, 10);
        RadioGroup kinds = new RadioGroup(this);
        kinds.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton expenseChoice = kindButton(kinds, "Expense");
        RadioButton incomeChoice = kindButton(kinds, "Income");
        form.addView(kinds, new LinearLayout.LayoutParams(-1, -2));

        add(form, "Category", 13, colors.ink(), true, 8);
        Spinner category = new Spinner(this, Spinner.MODE_DROPDOWN);
        form.addView(category, new LinearLayout.LayoutParams(-1, -2));
        List<Category> available = new ArrayList<>();
        selectKind(kinds, expenseChoice, incomeChoice, parsed.kind());
        setCategories(category, available, parsed.kind(), parsed.category());
        kinds.setOnCheckedChangeListener((group, checkedId) -> {
            int selection = category.getSelectedItemPosition();
            Category selected = selection < 0 ? Category.OTHER : available.get(selection);
            setCategories(category, available, selectedKind(kinds, expenseChoice, incomeChoice), selected);
        });

        add(form, "Date", 13, colors.ink(), true, 11);
        LocalDate[] day = {editing ? LocalDate.parse(existing.day()) : LocalDate.now(NEPAL)};
        TextView date = text(day[0].format(DAY), 16, colors.accent(), true);
        date.setGravity(Gravity.CENTER_VERTICAL);
        date.setMinHeight(dp(45));
        date.setOnClickListener(v -> new DatePickerDialog(this,
            (picker, year, monthIndex, dayOfMonth) -> {
                day[0] = LocalDate.of(year, monthIndex + 1, dayOfMonth);
                date.setText(day[0].format(DAY));
            }, day[0].getYear(), day[0].getMonthValue() - 1, day[0].getDayOfMonth()).show());
        form.addView(date);

        add(form, fromVoice ? "Transcript / note" : "Note", 13, colors.ink(), true, 8);
        String oldNote = editing ? existing.note() : fromVoice ? transcript : "";
        EditText note = field("Optional", oldNote, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 500);
        note.setMaxLines(3);
        form.addView(note);
        CheckBox learn = new CheckBox(this);
        CheckBox learnWord = new CheckBox(this);
        learnWord.setText(R.string.remember_word);
        if (fromVoice) {
            place(form, action("Recheck edited transcript", null, colors.tint(), colors.accent(), () -> {
                String revised = note.getText().toString();
                TransactionParser.Draft updated = TransactionParser.parse(revised, preferences);
                amount.setText(updated.paisa() == null ? "" : decimal(updated.paisa()));
                selectKind(kinds, expenseChoice, incomeChoice, updated.kind());
                setCategories(category, available, updated.kind(), updated.category());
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
            Kind selectedKind = selectedKind(kinds, expenseChoice, incomeChoice);
            if (selectedKind == null) {
                toast("Choose Expense or Income.");
                return;
            }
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

    private RadioButton kindButton(RadioGroup group, String label) {
        RadioButton choice = new RadioButton(this);
        choice.setId(View.generateViewId());
        choice.setText(label);
        choice.setTextColor(colors.ink());
        choice.setMinimumHeight(dp(48));
        group.addView(choice, new RadioGroup.LayoutParams(0, -2, 1));
        return choice;
    }

    private void selectKind(RadioGroup group, RadioButton expense, RadioButton income, Kind kind) {
        if (kind == null) group.clearCheck();
        else group.check(kind == Kind.EXPENSE ? expense.getId() : income.getId());
    }

    private Kind selectedKind(RadioGroup group, RadioButton expense, RadioButton income) {
        int id = group.getCheckedRadioButtonId();
        if (id == expense.getId()) return Kind.EXPENSE;
        return id == income.getId() ? Kind.INCOME : null;
    }

    private void setCategories(Spinner spinner, List<Category> available, Kind kind, Category preferred) {
        available.clear();
        for (Category option : Category.values()) {
            if (kind == null || option == Category.OTHER || option.kind == kind) available.add(option);
        }
        List<String> labels = new ArrayList<>();
        for (Category option : available) labels.add(option.label);
        setAdapter(spinner, labels);
        int index = available.indexOf(preferred);
        spinner.setSelection(index >= 0 ? index : available.indexOf(Category.OTHER));
    }

    private void settings() {
        Appearance[] options = Appearance.values();
        String[] labels = java.util.Arrays.stream(options).map(option -> option.label).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle("Appearance")
            .setSingleChoiceItems(labels, appearance.ordinal(), (dialog, index) -> {
                Appearance selected = options[index];
                dialog.dismiss();
                if (selected != appearance) {
                    getSharedPreferences(APPEARANCE_PREFS, MODE_PRIVATE)
                        .edit().putString(THEME_KEY, selected.name()).apply();
                    recreate();
                }
            })
            .setNeutralButton("Voice feedback", (dialog, button) -> voiceFeedback())
            .setPositiveButton("Done", null)
            .show();
    }

    private void voiceFeedback() {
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

    private void openQrViewer(LedgerStore.Qr code) {
        File file = qrFile(code);
        Bitmap bitmap = file.isFile() ? QrImages.loadForPreview(file) : null;
        if (bitmap == null) {
            toast("This QR image is unavailable.");
            return;
        }
        int ink = 0xff182c25;
        int muted = 0xff53665e;
        int accent = 0xff14523f;
        int tint = 0xffe8f1eb;
        int danger = 0xffa04029;
        int dangerTint = 0xfffaeae3;

        Dialog dialog = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout page = column();
        page.setBackgroundColor(Color.WHITE);
        page.setPadding(dp(14), dp(8), dp(14), dp(12));

        LinearLayout top = row();
        top.setMinimumHeight(dp(48));
        TextView title = text(code.label(), 18, ink, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(iconButton("close", "Close QR viewer", dialog::dismiss, tint, ink));
        page.addView(top, new LinearLayout.LayoutParams(-1, -2));

        ZoomableQRView qr = new ZoomableQRView(this);
        qr.setImageBitmap(bitmap);
        LinearLayout.LayoutParams qrParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        qrParams.topMargin = dp(4);
        page.addView(qr, qrParams);

        TextView hint = text("Pinch to zoom · Double-tap to enlarge", 12, muted, false);
        hint.setGravity(Gravity.CENTER);
        page.addView(hint, new LinearLayout.LayoutParams(-1, -2));

        place(page, action("Share QR", "share", accent, Color.WHITE, () -> shareQr(code)), 10);

        LinearLayout secondary = row();
        LinearLayout rename = action("Rename", "edit", tint, ink, () -> {
            dialog.dismiss();
            nameQr(null, code);
        });
        LinearLayout delete = action("Delete", "trash", dangerTint, danger, () ->
            confirm("Delete this QR code?", "Delete", () -> {
                File target = qrFile(code);
                if (target.exists() && !target.delete()) {
                    toast("Could not delete the QR image.");
                    return;
                }
                store.deleteQr(code.id());
                dialog.dismiss();
                render();
            }));
        LinearLayout.LayoutParams renameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        secondary.addView(rename, renameParams);
        LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(0, -2, 1f);
        deleteParams.leftMargin = dp(8);
        secondary.addView(delete, deleteParams);
        place(page, secondary, 8);

        dialog.setContentView(page);
        dialog.setOnShowListener(ignored -> {
            Window window = dialog.getWindow();
            if (window == null) return;
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(Color.WHITE));
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL;
            window.setAttributes(attributes);
            window.setNavigationBarColor(Color.WHITE);
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        });
        dialog.setOnDismissListener(ignored -> {
            qr.setImageDrawable(null);
            if (!bitmap.isRecycled()) bitmap.recycle();
        });
        dialog.show();
    }

    private void shareQr(LedgerStore.Qr code) {
        File file = qrFile(code);
        if (!file.isFile()) {
            toast("This QR image is unavailable.");
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".qr", file);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("image/png");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.putExtra(Intent.EXTRA_SUBJECT, code.label());
            share.setClipData(ClipData.newRawUri(code.label(), uri));
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(share, "Share " + code.label());
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(chooser);
        } catch (RuntimeException error) {
            toast("No app available to share this QR image.");
        }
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
        return "NPR " + String.format(Locale.ENGLISH, paisa % 100 == 0 ? "%,d" : "%,.2f",
            paisa % 100 == 0 ? (Object) (paisa / 100) : java.math.BigDecimal.valueOf(paisa, 2));
    }

    private LinearLayout metric(String label, long paisa, int accent) {
        LinearLayout metric = column();
        add(metric, label, 12, colors.muted(), false, 0);
        TextView number = add(metric, currency(paisa), 17, accent, true, 3);
        number.setMaxLines(1);
        number.setAutoSizeTextTypeUniformWithConfiguration(10, 17, 1, TypedValue.COMPLEX_UNIT_SP);
        return metric;
    }

    private View bar(long value, long maximum, int fill) {
        LinearLayout track = row();
        track.setBackground(shape(colors.tint(), 4));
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
        LinearLayout card = panel(colors.surface(), 17, 15);
        card.addView(iconBox(icon, colors.tint(), colors.accent(), 35));
        add(card, title, 16, colors.ink(), true, 8);
        add(card, subtitle, 13, colors.muted(), false, 4);
        place(parent, card, 10);
    }

    private void heading(LinearLayout parent, String title, String trailing, Runnable click, int margin) {
        LinearLayout heading = row();
        TextView label = text(title, parent == content ? 22 : 14, colors.ink(), true);
        heading.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (trailing != null) {
            TextView end = text(trailing, 13, colors.accent(), true);
            if (click != null) {
                end.setGravity(Gravity.CENTER_VERTICAL);
                end.setMinimumHeight(dp(44));
                end.setPadding(dp(8), 0, dp(3), 0);
                end.setBackground(tappable(colors.page(), 10));
                end.setOnClickListener(v -> click.run());
            }
            heading.addView(end);
        }
        place(parent, heading, margin);
    }

    private EditText field(String hint, String value, int input, int length) {
        EditText field = new EditText(this);
        field.setTextSize(16);
        field.setTextColor(colors.ink());
        field.setHintTextColor(colors.muted());
        field.setHint(hint);
        field.setInputType(input);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(length)});
        field.setText(value);
        field.setMinimumHeight(dp(46));
        return field;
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

    private LinearLayout compactAction(String label, String icon, int fill, int foreground, Runnable click) {
        LinearLayout button = row();
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(40));
        button.setPadding(dp(11), 0, dp(11), 0);
        button.setBackground(tappable(fill, 12));
        if (icon != null) {
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(17), dp(17));
            iconParams.rightMargin = dp(5);
            button.addView(new Mark(this, icon, foreground), iconParams);
        }
        button.addView(text(label, 13, foreground, true));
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
        GradientDrawable surface = shape(fill, radius);
        if (fill == colors.surface()) surface.setStroke(dp(1), colors.border());
        panel.setBackground(surface);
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
        return new RippleDrawable(ColorStateList.valueOf((colors.accent() & 0x00ffffff) | 0x28000000),
            shape(fill, radius), shape(colors.surface(), radius));
    }

    private int dp(float amount) {
        return Math.round(amount * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
