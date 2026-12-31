package np.paisaledger;

import static np.paisaledger.TransactionParser.Category;
import static np.paisaledger.TransactionParser.Kind;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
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
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.ImageView;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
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
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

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
    private static final String HIDDEN_FIGURE = "××××";
    private static final int MIC_REQUEST = 10;
    private static final int IMAGE_REQUEST = 11;
    private static final int UPDATE_SOURCE_REQUEST = 12;
    private static final int UPDATE_ALERTS_REQUEST = 13;
    private static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    private enum Tab { HOME, ACTIVITY, INSIGHTS, QR }
    private enum Speech { IDLE, RECORDING, PROCESSING }
    private enum EntryMode { VOICE, SMART }

    private LedgerStore store;
    private VoiceEngine voice;
    private SmartEngine smartEngine;
    private ExecutorService smartWork;
    private ModelDownloads models;
    private boolean dictationReady;
    private boolean smartReady;
    private boolean smartParsing;
    private boolean modelRefreshRunning;
    private final Handler modelHandler = new Handler(Looper.getMainLooper());
    private final Runnable modelPoll = this::refreshModels;
    private final Map<ModelDownloads.Model, ModelRow> modelRows = new EnumMap<>(ModelDownloads.Model.class);
    private record ModelRow(TextView status, TextView transferred, ModelDownloadControl action) {}
    private final ExecutorService images = Executors.newSingleThreadExecutor();
    private Tab tab = Tab.HOME;
    private Speech speech = Speech.IDLE;
    private EntryMode entryMode = EntryMode.VOICE;
    private YearMonth month = YearMonth.now(NEPAL);
    private LinearLayout content;
    private LinearLayout appHeader;
    private Typeface regularFont;
    private Typeface strongFont;
    private long selectedQrId;
    private ScrollView tabScroll;
    private FrameLayout pageHost;
    private ValueAnimator pageMotion;
    private Dialog qrDialog;
    private Dialog settingsDialog;
    private Dialog smartDialog;
    private final int[] tabOffsets = new int[Tab.values().length];
    private GlassTabs glassTabs;
    private Appearance appearance;
    private Appearance.Palette colors;
    private View figuresToggle;
    private boolean figuresVisible;
    private File pendingQr;
    private boolean qrBusy;
    private boolean foreground;
    private String voiceStatus = "";
    private String activityFilter = "All";
    private int activityLimit = 50;

    @Override public void onCreate(Bundle state) {
        appearance = Appearance.from(getSharedPreferences(APPEARANCE_PREFS, MODE_PRIVATE)
            .getString(THEME_KEY, Appearance.SYSTEM.name()));
        boolean systemDark = (getResources().getConfiguration().uiMode
            & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
            == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        Appearance resolved = appearance.resolve(systemDark);
        colors = resolved.palette;
        setTheme(resolved.style);
        super.onCreate(state);
        regularFont = getResources().getFont(R.font.geist);
        strongFont = android.os.Build.VERSION.SDK_INT >= 28
            ? Typeface.create(regularFont, 600, false) : Typeface.create(regularFont, Typeface.BOLD);
        store = new LedgerStore(this);
        models = new ModelDownloads(this);
        voice = new VoiceEngine(this);
        smartEngine = new SmartEngine(this);
        smartWork = Executors.newSingleThreadExecutor();
        dictationReady = models.ready(ModelDownloads.Model.DICTATION);
        smartReady = models.ready(ModelDownloads.Model.SMART);
        if (state != null) {
            tab = Tab.valueOf(state.getString("tab", Tab.HOME.name()));
            month = YearMonth.parse(state.getString("month", month.toString()));
            activityFilter = state.getString("filter", "All");
            activityLimit = state.getInt("limit", 50);
            entryMode = EntryMode.valueOf(state.getString("entryMode", EntryMode.VOICE.name()));
            int[] offsets = state.getIntArray("tabOffsets");
            selectedQrId = state.getLong("selectedQrId", 0);
            if (offsets != null) System.arraycopy(offsets, 0, tabOffsets, 0,
                Math.min(offsets.length, tabOffsets.length));
        }
        render();
        if (dictationReady) voice.warmUp();
        if (state == null) {
            handleShare(getIntent());
            if (!BuildConfig.DEBUG && AppUpdates.OPEN_UPDATES.equals(getIntent().getAction())) {
                updateSettings();
            } else if (!BuildConfig.DEBUG && Intent.ACTION_MAIN.equals(getIntent().getAction())
                && AppUpdates.shouldPrompt(this)) {
                new AlertDialog.Builder(this).setTitle("KhataSnap update ready")
                    .setMessage("Open App updates to finish installing the downloaded update.")
                    .setPositiveButton("App updates", (dialog, button) -> updateSettings())
                    .setNegativeButton("Later", null).show();
            }
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShare(intent);
        if (!BuildConfig.DEBUG && AppUpdates.OPEN_UPDATES.equals(intent.getAction())) updateSettings();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("tab", tab.name());
        state.putString("month", month.toString());
        state.putString("filter", activityFilter);
        state.putInt("limit", activityLimit);
        state.putString("entryMode", entryMode.name());
        if (tabScroll != null) tabOffsets[tab.ordinal()] = tabScroll.getScrollY();
        state.putIntArray("tabOffsets", tabOffsets);
        state.putLong("selectedQrId", selectedQrId);
    }

    @Override protected void onStart() {
        super.onStart();
        foreground = true;
        refreshModels();
        AppUpdates.onLaunch(this);
    }

    @Override protected void onStop() {
        foreground = false;
        modelHandler.removeCallbacks(modelPoll);
        if (speech == Speech.RECORDING) voice.cancel();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (pageMotion != null) pageMotion.cancel();
        if (qrDialog != null) qrDialog.dismiss();
        if (settingsDialog != null) settingsDialog.dismiss();
        if (smartDialog != null) smartDialog.dismiss();
        if (voice != null) voice.close();
        if (smartWork != null) {
            smartWork.execute(smartEngine::close);
            smartWork.shutdown();
        }
        images.shutdown();
        if (pendingQr != null) pendingQr.delete();
        store.close();
        super.onDestroy();
    }

    private void render() {
        if (pageMotion != null) pageMotion.cancel();
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
            .setAppearanceLightStatusBars(!colors.isDark());
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
            .setAppearanceLightNavigationBars(!colors.isDark());
        LinearLayout root = column();
        root.setBackgroundColor(colors.page());
        // Respect display cutouts and gesture navigation when Android enforces edge-to-edge.
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        LinearLayout header = row();
        appHeader = header;
        header.setVisibility(tab == Tab.HOME ? View.VISIBLE : View.GONE);
        header.setPadding(dp(24), dp(16), dp(16), 0);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_paisa);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(logo, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView title = text(getString(R.string.app_name), 18, colors.ink(), true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1);
        titleParams.leftMargin = dp(10);
        header.addView(title, titleParams);
        header.addView(iconButton("settings", "Settings", this::settings, colors.page(), colors.muted()));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout body = new FrameLayout(this);
        pageHost = new FrameLayout(this);
        pageHost.setClipChildren(true);
        body.addView(pageHost, new FrameLayout.LayoutParams(-1, -1));

        glassTabs = new GlassTabs(this, colors, tab.ordinal(), index -> selectTab(Tab.values()[index]));
        FrameLayout.LayoutParams dock = new FrameLayout.LayoutParams(-1, dp(GlassTabs.HEIGHT),
            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dock.bottomMargin = dp(GlassTabs.BOTTOM_MARGIN);
        body.addView(glassTabs, dock);
        body.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int width = Math.max(1, Math.min(dp(440), r - l - dp(32)));
            if (dock.width != width) {
                dock.width = width;
                glassTabs.setLayoutParams(dock);
            }
        });
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        ViewCompat.requestApplyInsets(root);
        showTabContent(0);
    }

    private void selectTab(Tab next) {
        if (tab == next) return;
        tabOffsets[tab.ordinal()] = tabScroll.getScrollY();
        int direction = Integer.compare(next.ordinal(), tab.ordinal());
        tab = next;
        appHeader.setVisibility(tab == Tab.HOME ? View.VISIBLE : View.GONE);
        glassTabs.select(next.ordinal());
        showTabContent(direction);
    }

    private void showTabContent(int direction) {
        if (pageMotion != null) pageMotion.cancel();
        ScrollView outgoing = tabScroll;
        tabScroll = new ScrollView(this);
        tabScroll.setFillViewport(true);
        tabScroll.setVerticalScrollBarEnabled(false);
        tabScroll.setOnScrollChangeListener((view, x, y, px, py) -> glassTabs.invalidateBackdrop());
        content = column();
        content.setPadding(dp(24), dp(tab == Tab.HOME ? 40 : 28), dp(24),
            dp(GlassTabs.HEIGHT + GlassTabs.BOTTOM_MARGIN + 32));
        tabScroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        ScrollView incoming = tabScroll;
        pageHost.addView(incoming, new FrameLayout.LayoutParams(-1, -1));
        int offset = tabOffsets[tab.ordinal()];
        incoming.post(() -> incoming.scrollTo(0, offset));
        glassTabs.setBackdrop(pageHost);
        figuresToggle = null;
        switch (tab) {
            case HOME -> home();
            case ACTIVITY -> activity();
            case INSIGHTS -> insights();
            case QR -> qrVault();
        }
        if (direction != 0 && outgoing != null && pageHost.getWidth() > 0
                && ValueAnimator.areAnimatorsEnabled()) {
            float distance = pageHost.getWidth() * direction;
            incoming.setTranslationX(distance);
            outgoing.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            pageMotion = ValueAnimator.ofFloat(0f, 1f);
            pageMotion.setDuration(380);
            pageMotion.setInterpolator(new PathInterpolator(.22f, .8f, .24f, 1f));
            pageMotion.addUpdateListener(animation -> {
                float progress = (float) animation.getAnimatedValue();
                incoming.setTranslationX(TabMotion.incoming(distance, progress));
                outgoing.setTranslationX(TabMotion.outgoing(distance, progress));
                glassTabs.invalidateBackdrop();
            });
            pageMotion.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    incoming.setTranslationX(0f);
                    pageHost.removeView(outgoing);
                    glassTabs.invalidateBackdrop();
                }
            });
            pageMotion.start();
        } else {
            if (outgoing != null) pageHost.removeView(outgoing);
        }
    }

    private void home() {
        YearMonth current = YearMonth.now(NEPAL);
        List<LedgerStore.Entry> records = monthEntries(current);
        long income = total(records, Kind.INCOME);
        long expense = total(records, Kind.EXPENSE);
        place(content, balanceCard(current, income, expense), 0);

        if (dictationReady) voiceActions();
        else {
            place(content, action("Manual Entry", "plus", colors.ink(), colors.page(),
                () -> entryEditor(null, null)), 24);
            add(content, "Tap + to enter an amount, title, date, and payment source yourself.", 13, colors.muted(), false, 8);
        }
        if (smartReady) {
            place(content, action("Describe an entry", "edit", colors.surface(), colors.ink(),
                this::smartTextEntry), 12);
        }
        if (!dictationReady || !smartReady) {
            place(content, action("Offline models", "down", colors.surface(), colors.ink(), this::modelSettings), 12);
            add(content, "Download Dictation for Voice Entry, and Smart parsing for Smart Voice. Installed models are kept when the app updates.",
                13, colors.muted(), false, 8);
        }
        List<LedgerStore.Entry> recent = store.entries(null, null, 4);
        heading(content, "Recent activity", recent.isEmpty() ? null : "See all",
            () -> selectTab(Tab.ACTIVITY), 40);
        if (recent.isEmpty()) {
            empty(content, "activity", "No entries yet", dictationReady
                ? "Record or enter your first transaction." : "Enter your first transaction.");
        } else {
            for (LedgerStore.Entry entry : recent) {
                place(content, entryCard(entry), 0);
                rule(content, 0);
            }
        }
    }

    private void voiceActions() {
        {
            LinearLayout modes = row();
            for (EntryMode mode : EntryMode.values()) {
                View choice = action(mode == EntryMode.VOICE ? "Voice Entry" : "Smart Voice", null,
                    entryMode == mode ? colors.ink() : colors.surface(),
                    entryMode == mode ? colors.page() : colors.ink(), () -> {
                        if (mode == EntryMode.SMART && !smartReady) {
                            modelSettings();
                            return;
                        }
                        entryMode = mode;
                        voiceStatus = "";
                        render();
                    });
                choice.setSelected(entryMode == mode);
                choice.setEnabled(speech == Speech.IDLE);
                modes.addView(choice, new LinearLayout.LayoutParams(0, -2, 1));
            }
            place(content, modes, 20);
        }
        String label = switch (speech) {
            case IDLE -> entryMode == EntryMode.SMART ? "Record Smart Voice" : "Record Voice Entry";
            case RECORDING -> "Stop recording";
            case PROCESSING -> "Transcribing…";
        };
        String icon = speech == Speech.RECORDING ? "stop" : "mic";
        LinearLayout record = action(label, icon, speech == Speech.RECORDING ? colors.expense() : colors.ink(),
            speech == Speech.RECORDING ? colors.onAccent() : colors.page(), this::record);
        record.setMinimumHeight(dp(64));
        if (speech == Speech.PROCESSING) {
            record.setEnabled(false);
            record.setAlpha(.65f);
        }
        LinearLayout quickAdd = row();
        quickAdd.addView(record, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout manual = iconButton("plus", "Add manually", () -> entryEditor(null, null),
            colors.surface(), colors.ink());
        manual.setMinimumHeight(dp(64));
        manual.setBackground(tappable(colors.surface(), 32));
        LinearLayout.LayoutParams manualParams = new LinearLayout.LayoutParams(dp(64), dp(64));
        manualParams.leftMargin = dp(12);
        quickAdd.addView(manual, manualParams);
        manual.setEnabled(speech == Speech.IDLE);
        if (speech != Speech.IDLE) manual.setAlpha(.55f);
        place(content, quickAdd, 24);
        add(content, entryMode == EntryMode.SMART
            ? "Describe completed payments in English: ‘Yesterday I paid 3 bus fares at NPR 75 each via eSewa.’ Smart Voice calculates totals and suggests titles, dates, and payment sources. Review before saving."
            : "Say one completed transaction in English: ‘I spent 250 rupees on lunch yesterday using cash.’ Voice Entry uses the basic parser, not the LLM. Review before saving; use Smart Voice for calculations.",
            13, colors.muted(), false, 8);
        add(content, "Tap + for Manual Entry. Unrelated speech is not added. Missing dates use today; missing payment sources use your last selection (initially Cash).",
            13, colors.muted(), false, 8);
        if (speech == Speech.RECORDING || !voiceStatus.isEmpty()) {
            String status = speech == Speech.RECORDING ? "Listening. Tap Stop recording when you’re done." : voiceStatus;
            TextView voiceMessage = add(content, status, 13, colors.muted(), false, 8);
            voiceMessage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
    }

    private LinearLayout balanceCard(YearMonth period, long income, long expense) {
        LinearLayout card = column();
        figureHeading(card, "Net balance · " + period.format(MONTH), 0);
        LinearLayout amount = row();
        amount.setGravity(Gravity.BOTTOM);
        TextView prefix = text("NPR", 20, colors.muted(), true);
        prefix.setPadding(0, 0, dp(10), dp(8));
        amount.addView(prefix);
        String formatted = figuresVisible ? currency(income - expense).substring(4) : HIDDEN_FIGURE;
        SpannableString styled = new SpannableString(formatted);
        int point = formatted.indexOf('.');
        if (point >= 0) styled.setSpan(new ForegroundColorSpan(colors.muted()), point, formatted.length(),
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView balance = text(formatted, 60, colors.ink(), true);
        balance.setText(styled);
        balance.setContentDescription(figuresVisible ? currency(income - expense) : "Net balance hidden");
        balance.setLetterSpacing(-.05f);
        balance.setSingleLine(true);
        balance.setAutoSizeTextTypeUniformWithConfiguration(28, 60, 1, TypedValue.COMPLEX_UNIT_SP);
        amount.addView(balance, new LinearLayout.LayoutParams(0, dp(76), 1));
        place(card, amount, 12);
        rule(card, 28);
        LinearLayout totals = row();
        totals.setPadding(0, dp(20), 0, dp(20));
        totals.addView(metric("Income", income, colors.accent()), new LinearLayout.LayoutParams(0, -2, 1));
        View divider = new View(this);
        divider.setBackgroundColor(colors.border());
        totals.addView(divider, new LinearLayout.LayoutParams(dp(1), -1));
        LinearLayout expenses = metric("Expenses", expense, colors.expense());
        expenses.setPadding(dp(24), 0, 0, 0);
        totals.addView(expenses, new LinearLayout.LayoutParams(0, -2, 1));
        place(card, totals, 0);
        rule(card, 0);
        return card;
    }

    private void activity() {
        screenTitle("Activity", "Add entry", () -> entryEditor(null, null), true);
        LinearLayout controls = row();
        LinearLayout filters = row();
        filters.setPadding(dp(4), dp(4), dp(4), dp(4));
        filters.setBackground(shape(colors.tint(), 28));
        for (String filter : new String[]{"All", "Expenses", "Income"}) {
            boolean active = filter.equals(activityFilter);
            LinearLayout item = action(filter, null, active ? colors.ink() : colors.tint(),
                active ? colors.page() : colors.muted(), () -> {
                activityFilter = filter;
                activityLimit = 50;
                tabOffsets[Tab.ACTIVITY.ordinal()] = 0;
                render();
            });
            LinearLayout.LayoutParams parameters = new LinearLayout.LayoutParams(0, -2, 1);
            item.setSelected(active);
            item.setMinimumHeight(dp(44));
            filters.addView(item, parameters);
        }
        controls.addView(filters, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        toggleParams.setMarginStart(dp(8));
        controls.addView(figureToggle(), toggleParams);
        place(content, controls, 28);

        List<LedgerStore.Entry> entries = store.entries(null, null, 0);
        Map<String, Long> dayNets = new java.util.HashMap<>();
        for (LedgerStore.Entry entry : entries) {
            if ("Expenses".equals(activityFilter) && entry.kind() != Kind.EXPENSE
                || "Income".equals(activityFilter) && entry.kind() != Kind.INCOME) continue;
            dayNets.merge(entry.day(), entry.kind() == Kind.INCOME ? entry.paisa() : -entry.paisa(), Long::sum);
        }
        String previous = "";
        int matches = 0;
        for (LedgerStore.Entry entry : entries) {
            if ("Expenses".equals(activityFilter) && entry.kind() != Kind.EXPENSE
                || "Income".equals(activityFilter) && entry.kind() != Kind.INCOME) continue;
            if (matches++ >= activityLimit) break;
            if (!entry.day().equals(previous)) {
                long net = dayNets.get(entry.day());
                LinearLayout day = row();
                TextView date = text(LocalDate.parse(entry.day()).format(
                    DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)), 16, colors.muted(), true);
                date.setSingleLine(true);
                date.setEllipsize(TextUtils.TruncateAt.END);
                day.addView(date, new LinearLayout.LayoutParams(0, -2, 1));
                String dayAmount = figuresVisible ? (net >= 0 ? "+" : "−") + currency(Math.abs(net)) : HIDDEN_FIGURE;
                TextView dayTotal = text(dayAmount, 14, colors.muted(), false);
                if (!figuresVisible) dayTotal.setContentDescription("Daily total hidden");
                dayTotal.setPadding(dp(8), 0, 0, 0);
                day.addView(dayTotal);
                place(content, day, 32);
                rule(content, 10);
                previous = entry.day();
            }
            place(content, entryCard(entry), 0);
            rule(content, 0);
        }
        if (matches == 0) {
            empty(content, "activity", "No matching entries", "Your saved entries will appear here.");
        }
        if (matches > 0) {
            TextView count = add(content, Math.min(matches, activityLimit) + " entries · Amounts in NPR",
                13, colors.muted(), false, 20);
            count.setGravity(Gravity.CENTER);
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
        card.setPadding(0, dp(20), 0, dp(20));
        card.setBackground(tappable(colors.page(), 0));
        LinearLayout icon = iconBox(income ? "down" : "up", colors.tint(),
            income ? colors.accent() : colors.expense(), 48);
        icon.setBackground(shape(colors.tint(), 24));
        card.addView(icon);
        LinearLayout words = column();
        words.setPadding(dp(16), 0, dp(8), 0);
        boolean hasNote = !entry.note().isBlank();
        TextView name = add(words, hasNote ? entry.note() : entry.category().label, 18, colors.ink(), true, 0);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        String date = LocalDate.parse(entry.day()).format(DAY);
        String detail = tab == Tab.ACTIVITY ? (income ? "Income" : "Expense") : date;
        add(words, (hasNote ? entry.category().label + " · " + detail : detail) + " · " + entry.wallet(), 14, colors.muted(), false, 4);
        card.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        String amount = figuresVisible ? (income ? "+" : "−") + currency(entry.paisa()).substring(4) : HIDDEN_FIGURE;
        TextView value = text(amount, 18,
            income ? colors.accent() : colors.ink(), true);
        value.setMaxWidth(dp(138));
        value.setSingleLine(true);
        value.setAutoSizeTextTypeUniformWithConfiguration(12, 18, 1, TypedValue.COMPLEX_UNIT_SP);
        value.setContentDescription(figuresVisible
            ? (income ? "Income " : "Expense ") + currency(entry.paisa()) : "Transaction amount hidden");
        card.addView(value);
        card.setOnClickListener(v -> entryEditor(entry, null));
        return card;
    }

    private void insights() {
        screenTitle("Insights", null, null, false);
        LinearLayout period = row();
        rule(content, 24);
        period.addView(iconButton("back", "Previous month", () -> {
            month = month.minusMonths(1);
            render();
        }, colors.page(), colors.ink()));
        TextView display = text(month.format(MONTH), 16, colors.ink(), true);
        display.setGravity(Gravity.CENTER);
        period.addView(display, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout next = iconButton("chevron", "Next month", () -> {
            month = month.plusMonths(1);
            render();
        }, colors.page(), colors.ink());
        if (!month.isBefore(YearMonth.now(NEPAL))) {
            next.setEnabled(false);
            next.setAlpha(.35f);
        }
        period.addView(next);
        place(content, period, 6);
        rule(content, 6);

        List<LedgerStore.Entry> records = monthEntries(month);
        long income = total(records, Kind.INCOME);
        long expense = total(records, Kind.EXPENSE);
        figureHeading(content, "You kept", 32);
        TextView kept = add(content, figure(income - expense), 36, colors.ink(), true, 8);
        if (!figuresVisible) kept.setContentDescription("Savings amount hidden");
        kept.setSingleLine(true);
        kept.setAutoSizeTextTypeUniformWithConfiguration(22, 36, 1, TypedValue.COMPLEX_UNIT_SP);
        String savings = !figuresVisible ? "Savings rate hidden" : income > 0
            ? "That's " + Math.round((income - expense) * 100.0 / income)
            + "% of your income this month." : "Add income to see your savings rate.";
        add(content, savings, 16, colors.muted(), false, 8);
        LinearLayout summary = row();
        LinearLayout incomeCard = panel(colors.surface(), 16, 16);
        incomeCard.addView(metric("Income", income, colors.accent()));
        LinearLayout expenseCard = panel(colors.surface(), 16, 16);
        expenseCard.addView(metric("Expenses", expense, colors.expense()));
        summary.addView(incomeCard, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams expenseParams = new LinearLayout.LayoutParams(0, -2, 1);
        expenseParams.leftMargin = dp(12);
        summary.addView(expenseCard, expenseParams);
        place(content, summary, 24);

        heading(content, "Cash flow", "By days of month", null, 40);
        LinearLayout.LayoutParams chartParams = new LinearLayout.LayoutParams(-1, dp(210));
        chartParams.topMargin = dp(16);
        content.addView(figuresVisible ? cashFlowChart(records) : hiddenCashFlow(), chartParams);

        heading(content, "Spending by category", null, null, 36);
        if (expense == 0) {
            empty(content, "insights", "No spending this month", "Expense categories will appear after you add entries.");
            return;
        }
        Map<Category, Long> categories = new EnumMap<>(Category.class);
        for (LedgerStore.Entry entry : records) {
            if (entry.kind() == Kind.EXPENSE) categories.merge(entry.category(), entry.paisa(), Long::sum);
        }
        List<Map.Entry<Category, Long>> sorted = new ArrayList<>(categories.entrySet());
        if (figuresVisible) sorted.sort(Map.Entry.<Category, Long>comparingByValue().reversed());
        LinearLayout breakdown = column();
        for (Map.Entry<Category, Long> category : sorted) {
            String title = category.getKey().label;
            long value = category.getValue();
            if (figuresVisible) title += " · " + Math.round(value * 100.0 / expense) + "%";
            heading(breakdown, title, figure(value), null, breakdown.getChildCount() == 0 ? 0 : 24);
            place(breakdown, bar(figuresVisible ? value : 0, expense, colors.ink()), 12);
        }
        place(content, breakdown, 20);
    }

    private View cashFlowChart(List<LedgerStore.Entry> records) {
        long[] weeklyIncome = new long[5];
        long[] weeklyExpense = new long[5];
        for (LedgerStore.Entry entry : records) {
            int week = (LocalDate.parse(entry.day()).getDayOfMonth() - 1) / 7;
            long[] values = entry.kind() == Kind.INCOME ? weeklyIncome : weeklyExpense;
            values[week] += entry.paisa();
        }
        return new CashFlowChart(this, colors, regularFont,
            weeklyIncome, weeklyExpense, month.lengthOfMonth());
    }

    private View hiddenCashFlow() {
        TextView hidden = text("Cash flow figures hidden", 14, colors.muted(), false);
        hidden.setGravity(Gravity.CENTER);
        hidden.setBackground(shape(colors.tint(), 16));
        return hidden;
    }

    private void qrVault() {
        screenTitle("Bank QR", "Add QR", this::qrImportOptions, false);
        List<LedgerStore.Qr> codes = store.codes();
        if (codes.isEmpty()) {
            empty(content, "qr", "No QR codes yet", "Choose a screenshot or a saved payment QR image.");
            return;
        }
        LedgerStore.Qr selected = codes.get(0);
        for (LedgerStore.Qr code : codes) if (code.id() == selectedQrId) selected = code;
        selectedQrId = selected.id();
        LedgerStore.Qr featured = selected;
        LinearLayout preview = panel(Color.WHITE, 24, 20);
        TextView label = add(preview, featured.label(), 20, 0xff17171a, true, 0);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        TextView detail = add(preview, "Saved payment QR", 14, 0xff63625e, false, 4);
        detail.setGravity(Gravity.CENTER);
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImageBitmap(QrImages.loadForPreview(qrFile(featured)));
        image.setContentDescription("Payment QR for " + featured.label());
        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(dp(220), dp(220));
        imageParams.gravity = Gravity.CENTER_HORIZONTAL;
        imageParams.topMargin = dp(16);
        preview.addView(image, imageParams);
        TextView hint = add(preview, "Scan to pay · Tap to open fullscreen", 13, 0xff63625e, false, 12);
        hint.setGravity(Gravity.CENTER);
        preview.setContentDescription("Open " + featured.label() + " QR fullscreen");
        preview.setFocusable(true);
        preview.setOnClickListener(v -> openQrViewer(featured));
        place(content, preview, 24);
        LinearLayout shareFeatured = action("Share QR", "share", colors.ink(), colors.page(), () -> shareQr(featured));
        shareFeatured.setMinimumHeight(dp(56));
        place(content, shareFeatured, 12);
        heading(content, "Your accounts", codes.size() + " saved", null, 36);
        for (LedgerStore.Qr code : codes) {
            LinearLayout card = row();
            card.setPadding(0, dp(16), 0, dp(16));
            card.setBackground(tappable(colors.page(), 0));
            LinearLayout symbol = iconBox("qr", colors.tint(), colors.muted(), 48);
            symbol.setBackground(shape(colors.tint(), 24));
            card.addView(symbol);
            LinearLayout words = column();
            words.setPadding(dp(16), 0, dp(8), 0);
            TextView title = add(words, code.label(), 18, colors.ink(), true, 0);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            add(words, "Saved payment QR", 14, colors.muted(), false, 4);
            card.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(iconButton("share", "Share " + code.label(), () -> shareQr(code),
                colors.page(), colors.muted()));
            card.addView(new Mark(this, code.id() == featured.id() ? "check" : "chevron", colors.ink()),
                new LinearLayout.LayoutParams(dp(20), dp(20)));
            card.setOnClickListener(v -> {
                selectedQrId = code.id();
                render();
                openQrViewer(code);
            });
            place(content, card, 0);
            rule(content, 0);
        }
    }

    private void qrImportOptions() {
        LinearLayout options = column();
        options.setPadding(dp(24), dp(8), dp(24), dp(20));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Add a QR")
            .setView(options).setNegativeButton("Close", null).create();
        place(options, action("Choose from gallery", "qr", colors.ink(), colors.page(), () -> {
            dialog.dismiss();
            pickImage();
        }), 0);
        add(options, "A screenshot or saved payment QR image", 14, colors.muted(), false, 12);
        rule(options, 20);
        add(options, "From a bank or wallet app", 18, colors.ink(), true, 20);
        add(options, "1. Open your QR in that app\n2. Tap Share\n3. Choose KhataSnap",
            16, colors.muted(), false, 12);
        dialog.show();
    }

    private void record() {
        if (speech == Speech.RECORDING) {
            voice.stop();
            return;
        }
        if (speech != Speech.IDLE) return;
        if (smartParsing) { toast("Finish the current smart entry first."); return; }
        if (!dictationReady || (entryMode == EntryMode.SMART && !smartReady)) {
            modelSettings();
            return;
        }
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
                    String corrected = TransactionParser.correctTranscript(transcript, store.corrections());
                    if (entryMode == EntryMode.SMART) parseSmartEntry(corrected, true);
                    else {
                        SmartParser.Suggestion suggestion = VoiceEntryParser.parse(corrected, store.preferences(),
                            LocalDate.now(NEPAL), defaultWallet());
                        if (suggestion == null) noVoiceEntry();
                        else entryEditor(null, corrected, suggestion, corrected, null);
                    }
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
        entryEditor(existing, transcript, null, null, null);
    }

    private String defaultWallet() {
        return getSharedPreferences("entry_defaults", MODE_PRIVATE).getString("wallet", "Cash");
    }

    private void noVoiceEntry() {
        new AlertDialog.Builder(this).setTitle("No transaction found")
            .setMessage("Nothing was added. Say a completed expense or income with a clear amount, for example: ‘I paid 250 rupees for lunch using cash.’ For quantities or multiple payments, use Smart Voice.")
            .setPositiveButton("Close", null).show();
    }

    private void smartTextEntry() {
        if (!smartReady) { modelSettings(); return; }
        if (smartParsing) { toast("Finish the current smart entry first."); return; }
        LinearLayout body = column();
        body.setPadding(dp(21), dp(8), dp(21), 0);
        add(body, "Optional typed input for Smart Voice. Describe completed NPR transactions; review suggestions before saving.",
            13, colors.muted(), false, 0);
        EditText entry = field("e.g. Yesterday I paid 3 bus fares at NPR 75 each via eSewa", "",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 500);
        entry.setMinLines(3);
        body.addView(entry);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Describe an entry")
            .setView(body).setNegativeButton("Cancel", null).setPositiveButton("Review", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String description = entry.getText().toString().trim();
            if (description.isEmpty()) {
                entry.setError("Enter a transaction description.");
                return;
            }
            dialog.dismiss();
            parseSmartEntry(description, false);
        });
    }

    private void parseSmartEntry(String description, boolean fromVoice) {
        if (!smartReady) { modelSettings(); return; }
        if (smartParsing) return;
        smartParsing = true;
        AlertDialog progress = new AlertDialog.Builder(this).setTitle("Reading entry on this device")
            .setMessage("Smart Voice reasons through the transaction and its title on this device. This can take longer than Voice Entry, especially while the model first loads.")
            .setNegativeButton("Cancel", null).show();
        smartDialog = progress;
        LocalDate today = LocalDate.now(NEPAL);
        smartWork.execute(() -> {
            List<SmartParser.Suggestion> suggestions;
            boolean failed = false;
            try {
                suggestions = smartEngine.parse(description, today);
            } catch (Exception | LinkageError error) {
                suggestions = List.of();
                failed = true;
            }
            List<SmartParser.Suggestion> result = suggestions;
            boolean unavailable = failed;
            runOnUiThread(() -> {
                smartParsing = false;
                if (!progress.isShowing() || isDestroyed()) return;
                progress.dismiss();
                if (!foreground) return;
                if (unavailable) {
                    new AlertDialog.Builder(this).setTitle("Smart Voice could not read this entry")
                        .setMessage("Nothing was added. The on-device model could not produce a valid result. Try a shorter description, Voice Entry, or manual entry.")
                        .setPositiveButton("Close", null).show();
                    return;
                }
                if (result.isEmpty()) {
                    new AlertDialog.Builder(this).setTitle("No entry to review")
                        .setMessage("Try describing a completed transaction with an amount in NPR.")
                        .setNegativeButton("Close", null)
                        .setPositiveButton("Enter manually", (dialog, button) ->
                            entryEditor(null, fromVoice ? description : null, null, description, null)).show();
                } else reviewSmartEntries(description, result, 0, fromVoice);
            });
        });
    }

    private void reviewSmartEntries(String description, List<SmartParser.Suggestion> entries, int index,
                                    boolean fromVoice) {
        if (index == entries.size()) return;
        entryEditor(null, fromVoice && index == 0 ? description : null, entries.get(index), description,
            () -> reviewSmartEntries(description, entries, index + 1, fromVoice));
    }

    private void entryEditor(LedgerStore.Entry existing, String transcript, SmartParser.Suggestion smart,
                             String description, Runnable onSaved) {
        boolean fromVoice = transcript != null;
        boolean learnCategories = fromVoice && entryMode == EntryMode.VOICE;
        boolean editing = existing != null;
        List<TransactionParser.Preference> preferences = learnCategories ? store.preferences() : List.of();
        TransactionParser.Draft parsed = smart != null ? smart.draft()
            : learnCategories ? TransactionParser.parse(transcript, preferences)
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
        LocalDate[] day = {editing ? LocalDate.parse(existing.day()) : smart != null ? smart.date() : LocalDate.now(NEPAL)};
        TextView date = text(day[0].format(DAY), 16, colors.accent(), true);
        date.setGravity(Gravity.CENTER_VERTICAL);
        date.setMinHeight(dp(45));
        date.setOnClickListener(v -> new DatePickerDialog(this,
            (picker, year, monthIndex, dayOfMonth) -> {
                day[0] = LocalDate.of(year, monthIndex + 1, dayOfMonth);
                date.setText(day[0].format(DAY));
            }, day[0].getYear(), day[0].getMonthValue() - 1, day[0].getDayOfMonth()).show());
        form.addView(date);

        add(form, "Payment source / wallet", 13, colors.ink(), true, 8);
        String suggestedWallet = smart != null && !smart.wallet().isBlank() ? smart.wallet() : defaultWallet();
        EditText wallet = field("e.g. Cash, eSewa, Khalti, or your bank", editing ? existing.wallet() : suggestedWallet,
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 60);
        form.addView(wallet);
        add(form, "Entry title", 13, colors.ink(), true, 8);
        String oldNote = editing ? existing.note() : smart != null ? smart.title() : "";
        EditText note = field("e.g. Lunch, Bus fare, or December salary", oldNote, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 500);
        note.setMaxLines(3);
        form.addView(note);
        CheckBox learn = new CheckBox(this);
        CheckBox learnWord = new CheckBox(this);
        learnWord.setText(R.string.remember_word);
        EditText transcriptField = field("Correct any misheard words here", transcript == null ? "" : transcript,
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 500);
        if (description != null || fromVoice) {
            add(form, fromVoice ? "Transcript (not the entry title)" : "Original description", 13, colors.ink(), true, 8);
            if (!fromVoice) transcriptField.setText(description);
            form.addView(transcriptField);
        }
        if (learnCategories) {
            place(form, action("Recheck edited transcript", null, colors.tint(), colors.accent(), () -> {
                String revised = transcriptField.getText().toString();
                SmartParser.Suggestion checked = VoiceEntryParser.parse(revised, preferences, LocalDate.now(NEPAL), wallet.getText().toString());
                if (checked == null) { noVoiceEntry(); return; }
                TransactionParser.Draft updated = checked.draft();
                amount.setText(updated.paisa() == null ? "" : decimal(updated.paisa()));
                selectKind(kinds, expenseChoice, incomeChoice, updated.kind());
                setCategories(category, available, updated.kind(), updated.category());
                note.setText(checked.title());
                wallet.setText(checked.wallet());
                day[0] = checked.date();
                date.setText(day[0].format(DAY));
            }), 5);
            learn.setText(R.string.remember_suggestions);
            learn.setChecked(true);
            place(form, learn, 5);
        }
        if (fromVoice) {
            learnWord.setVisibility(View.GONE);
            place(form, learnWord, 0);
            transcriptField.addTextChangedListener(new android.text.TextWatcher() {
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
            .setTitle(editing ? "Edit entry" : smart != null ? "Review suggested entry"
                : fromVoice ? "Review voice entry" : "Add entry")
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
            if (learnCategories && learn.isChecked()
                && (parsed.kind() != selectedKind || parsed.category() != selectedCategory)) {
                key = TransactionParser.learningKey(transcript);
            }
            TransactionParser.WordCorrection correction = fromVoice && learnWord.isChecked()
                ? TransactionParser.wordCorrection(transcript, transcriptField.getText().toString()) : null;
            String paymentSource = wallet.getText().toString().trim();
            if (paymentSource.isEmpty()) { wallet.setError("Enter a wallet, app, bank, or Cash."); return; }
            try {
                store.save(new LedgerStore.Entry(editing ? existing.id() : 0, selectedKind, selectedCategory,
                    value, note.getText().toString().trim(), day[0].toString(), paymentSource), key, correction);
                getSharedPreferences("entry_defaults", MODE_PRIVATE).edit().putString("wallet", paymentSource).apply();
                dialog.dismiss();
                render();
                toast(key.isEmpty() && correction == null ? "Entry saved" : "Entry saved and feedback remembered");
                if (onSaved != null) onSaved.run();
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
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, "Settings");
        String theme = appearance.label;
        if (appearance == Appearance.SYSTEM) theme += " · currently " + (colors.isDark() ? "Dark" : "Light");
        place(body, settingsItem("Theme", theme, "theme", () -> {
            dialog.dismiss();
            themeSettings();
        }), 16);
        place(body, settingsItem("Offline models", "Download or remove dictation and smart parsing", "down", () -> {
            dialog.dismiss();
            modelSettings();
        }), 8);
        {
            place(body, settingsItem("Voice feedback", "Review or clear learned corrections", "mic", () -> {
                dialog.dismiss();
                voiceFeedback();
            }), 8);
        }
        if (!BuildConfig.DEBUG) {
            place(body, settingsItem("App updates", "Installed version " + BuildConfig.VERSION_NAME, "down", () -> {
                dialog.dismiss();
                updateSettings();
            }), 8);
        }
        place(body, action("Done", null, colors.ink(), colors.page(), dialog::dismiss), 16);
        showSettingsPanel(dialog, null);
    }

    private void updateSettings() {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, "App updates");
        TextView status = add(body, "", 15, colors.muted(), false, 12);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        CheckBox automatic = new CheckBox(this);
        automatic.setText(R.string.automatic_updates);
        styleSettingsChoice(automatic);
        automatic.setChecked(AppUpdates.autoEnabled(this));
        automatic.setOnCheckedChangeListener((view, checked) -> AppUpdates.setAutomatic(this, checked));
        place(body, automatic, 16);
        if (android.os.Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            View alerts = action(getString(R.string.enable_update_alerts), null, colors.surface(), colors.ink(),
                () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, UPDATE_ALERTS_REQUEST));
            place(body, alerts, 8);
        }

        place(body, action("Check now", null, colors.surface(), colors.ink(), () -> {
            AppUpdates.check(this, true);
            toast("Update check queued.");
        }), 8);
        View install = action("Install update", "down", colors.accent(), colors.onAccent(), () -> {
            if (getPackageManager().canRequestPackageInstalls()) {
                AppUpdates.requestInstall(this);
            } else {
                try {
                    startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.fromParts("package", getPackageName(), null)), UPDATE_SOURCE_REQUEST);
                } catch (ActivityNotFoundException e) {
                    toast("Allow app installs for KhataSnap in Android settings.");
                }
            }
        });
        place(body, install, 8);
        place(body, action("Done", null, colors.ink(), colors.page(), dialog::dismiss), 16);

        Runnable refresh = () -> {
            status.setText(AppUpdates.status(this));
            install.setVisibility(AppUpdates.readyToInstall(this) ? View.VISIBLE : View.GONE);
        };
        SharedPreferences prefs = AppUpdates.prefs(this);
        SharedPreferences.OnSharedPreferenceChangeListener listener = (preferences, key) -> refresh.run();
        prefs.registerOnSharedPreferenceChangeListener(listener);
        refresh.run();
        showSettingsPanel(dialog, () -> prefs.unregisterOnSharedPreferenceChangeListener(listener));
    }

    private LinearLayout settingsPanel(Dialog dialog, String title) {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(title);
        LinearLayout body = column();
        body.setPadding(dp(20), dp(20), dp(20), dp(20));
        TextView heading = add(body, title, 26, colors.ink(), true, 0);
        ViewCompat.setAccessibilityHeading(heading, true);

        ScrollView scroll = new ScrollView(this);
        GradientDrawable background = shape(colors.page(), 24);
        background.setStroke(dp(1), colors.border());
        scroll.setBackground(background);
        scroll.setClipToOutline(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(body);
        dialog.setContentView(scroll);
        return body;
    }

    private void showSettingsPanel(Dialog dialog, Runnable onDismiss) {
        if (settingsDialog != null) settingsDialog.dismiss();
        settingsDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (settingsDialog == dialog) settingsDialog = null;
            if (onDismiss != null) onDismiss.run();
        });
        dialog.setCanceledOnTouchOutside(true);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.show();
        sizeSettingsPanel(dialog);
    }

    private void sizeSettingsPanel(Dialog dialog) {
        int width = dp(Math.min(420, getResources().getConfiguration().screenWidthDp - 32));
        int maxHeight = dp(Math.max(120, getResources().getConfiguration().screenHeightDp - 80));
        View content = dialog.findViewById(android.R.id.content);
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST));
        dialog.getWindow().setLayout(width, Math.min(content.getMeasuredHeight(), maxHeight));
    }

    private void modelSettings() {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, "Offline models");
        add(body, "A connection is needed for downloads. Voice and smart entry work offline once installed. App updates keep installed models.",
            14, colors.muted(), false, 12);
        modelRows.clear();
        for (ModelDownloads.Model model : ModelDownloads.Model.values()) {
            LinearLayout card = panel(colors.surface(), 16, 16);
            LinearLayout header = row();
            LinearLayout words = column();
            words.setPadding(0, 0, dp(12), 0);
            add(words, model.label, 18, colors.ink(), true, 0);
            add(words, model.sizeLabel, 14, colors.muted(), false, 4);
            header.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            ModelDownloadControl button = new ModelDownloadControl(this, colors);
            button.setVisibility(View.INVISIBLE);
            header.addView(button, new LinearLayout.LayoutParams(dp(48), dp(48)));
            card.addView(header);
            TextView status = add(card, "Checking…", 14, colors.muted(), false, 8);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            TextView transferred = add(card, "", 14, colors.ink(), true, 4);
            place(body, card, 12);
            modelRows.put(model, new ModelRow(status, transferred, button));
        }
        place(body, action("Done", null, colors.ink(), colors.page(), dialog::dismiss), 16);
        showSettingsPanel(dialog, modelRows::clear);
        refreshModels();
    }

    private void refreshModels() {
        modelHandler.removeCallbacks(modelPoll);
        if (!foreground || isDestroyed() || modelRefreshRunning) return;
        modelRefreshRunning = true;
        models.refresh(status -> runOnUiThread(() -> showModelStatus(status)), statuses -> runOnUiThread(() -> {
            modelRefreshRunning = false;
            if (!foreground || isDestroyed()) return;
            boolean newDictation = models.ready(ModelDownloads.Model.DICTATION);
            boolean newSmart = models.ready(ModelDownloads.Model.SMART);
            if (dictationReady != newDictation || smartReady != newSmart) {
                if (dictationReady != newDictation) {
                    if (newDictation) voice.warmUp();
                    else voice.unload();
                }
                if (smartReady && !newSmart) {
                    smartWork.execute(smartEngine::close);
                    entryMode = EntryMode.VOICE;
                }
                dictationReady = newDictation;
                smartReady = newSmart;
                if (tab == Tab.HOME) {
                    tabOffsets[tab.ordinal()] = tabScroll.getScrollY();
                    showTabContent(0);
                }
            }
            statuses.forEach(this::showModelStatus);
            if (!modelRows.isEmpty() || models.pending()) modelHandler.postDelayed(modelPoll, 1200);
        }));
    }

    private void showModelStatus(ModelDownloads.Status status) {
        ModelRow modelRow = modelRows.get(status.model());
        if (modelRow == null || isDestroyed()) return;
        modelRow.status().setText(status.detail());
        modelRow.transferred().setText(status.megabytes());
        ModelDownloadControl button = modelRow.action();
        button.setVisibility(View.VISIBLE);
        button.update(status);
        String label = switch (status.state()) {
            case MISSING -> "Download";
            case DOWNLOADING -> "Cancel download";
            case VERIFYING -> "Checking";
            case READY -> "Remove";
            case FAILED -> "Retry";
        };
        button.post(() -> {
            if (settingsDialog != null && modelRows.get(status.model()) == modelRow) sizeSettingsPanel(settingsDialog);
        });
        button.setContentDescription(label + " " + status.model().label + ", " + status.megabytes());
        button.setTooltipText(label + " " + status.model().label);
        button.setOnClickListener(view -> {
            if (status.state() == ModelDownloads.State.READY) {
                if ((status.model() == ModelDownloads.Model.DICTATION && speech != Speech.IDLE)
                    || (status.model() == ModelDownloads.Model.SMART && smartParsing)) {
                    toast("Finish the current entry before removing the model.");
                    return;
                }
                modelRemoval(status.model());
            } else if (status.state() == ModelDownloads.State.DOWNLOADING) {
                button.setEnabled(false);
                button.setAlpha(.55f);
                models.remove(status.model(), () -> runOnUiThread(this::refreshModels));
            } else {
                button.setEnabled(false);
                button.setAlpha(.55f);
                models.download(status.model(), () -> runOnUiThread(this::refreshModels));
            }
        });
    }

    private void modelRemoval(ModelDownloads.Model model) {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, "Remove " + model.label.toLowerCase(Locale.ROOT) + "?");
        add(body, "Only remove a model if you no longer need it. Updates never require removal. Your saved entries will stay on this device.",
            15, colors.muted(), false, 12);
        place(body, action("Remove", null, colors.expenseTint(), colors.expense(), () -> {
            dialog.dismiss();
            modelSettings();
            models.remove(model, () -> runOnUiThread(this::refreshModels));
        }), 16);
        place(body, action("Cancel", null, colors.ink(), colors.page(), () -> {
            dialog.dismiss();
            modelSettings();
        }), 8);
        showSettingsPanel(dialog, null);
    }

    private void styleSettingsChoice(CompoundButton choice) {
        choice.setTypeface(strongFont);
        choice.setTextSize(16);
        choice.setTextColor(colors.ink());
        choice.setMinimumHeight(dp(52));
        choice.setPadding(dp(12), dp(8), dp(12), dp(8));
        choice.setCompoundDrawablePadding(dp(8));
        choice.setBackground(tappable(colors.surface(), 16));
        choice.setButtonTintList(new ColorStateList(
            new int[][] { { android.R.attr.state_checked }, {} },
            new int[] { colors.accent(), colors.muted() }));
    }

    private LinearLayout settingsItem(String title, String summary, String icon, Runnable click) {
        LinearLayout item = row();
        item.setMinimumHeight(dp(72));
        item.setPadding(dp(12), dp(12), dp(12), dp(12));
        item.setBackground(tappable(colors.surface(), 16));
        item.addView(iconBox(icon, colors.tint(), colors.ink(), 40));
        LinearLayout words = column();
        words.setPadding(dp(12), 0, dp(8), 0);
        add(words, title, 18, colors.ink(), true, 0);
        add(words, summary, 14, colors.muted(), false, 4);
        item.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        item.addView(new Mark(this, "chevron", colors.muted()), new LinearLayout.LayoutParams(dp(20), dp(20)));
        item.setContentDescription(title + ", " + summary);
        item.setFocusable(true);
        item.setOnClickListener(v -> click.run());
        return item;
    }

    private void themeSettings() {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, "Theme");
        add(body, "Choose how KhataSnap looks on this device.", 15, colors.muted(), false, 12);
        for (Appearance option : Appearance.values()) {
            boolean selected = option == appearance;
            LinearLayout choice = row();
            choice.setPadding(dp(16), dp(14), dp(16), dp(14));
            choice.setMinimumHeight(dp(64));
            choice.setBackground(tappable(selected ? colors.tint() : colors.surface(), 16));
            LinearLayout words = column();
            add(words, option.label, 17, colors.ink(), true, 0);
            String summary = switch (option) {
                case LIGHT -> "Warm, light surfaces";
                case DARK -> "True black, easy on the eyes";
                case SYSTEM -> "Follow your device appearance";
            };
            add(words, summary, 13, colors.muted(), false, 4);
            choice.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            choice.addView(new Mark(this, selected ? "check" : "theme",
                selected ? colors.accent() : colors.muted()), new LinearLayout.LayoutParams(dp(24), dp(24)));
            choice.setSelected(selected);
            choice.setFocusable(true);
            choice.setContentDescription(option.label + ", " + summary + (selected ? ", selected" : ""));
            choice.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName(RadioButton.class.getName());
                    info.setCheckable(true);
                    info.setChecked(selected);
                }
            });
            choice.setOnClickListener(view -> {
                dialog.dismiss();
                if (option == appearance) return;
                getSharedPreferences(APPEARANCE_PREFS, MODE_PRIVATE)
                    .edit().putString(THEME_KEY, option.name()).apply();
                recreate();
            });
            place(body, choice, 8);
        }
        place(body, action("Done", null, colors.ink(), colors.page(), dialog::dismiss), 16);
        showSettingsPanel(dialog, null);
    }

    private void voiceFeedback() {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, "Voice feedback");
        int words = store.corrections().size();
        int learned = store.preferences().size();
        String summary = learned + (learned == 1 ? " phrase learned" : " phrases learned") + " · "
            + words + (words == 1 ? " word corrected" : " words corrected");
        add(body, summary, 16, colors.ink(), true, 16);
        add(body, "Voice Entry feedback improves type, category, and spelling suggestions. Smart Voice uses the spelling corrections.",
            15, colors.muted(), false, 8);
        add(body, "You can teach a corrected word during voice review. "
            + "Voice recordings are processed on this device and discarded.", 15, colors.muted(), false, 8);
        place(body, action("Clear feedback", null, colors.expenseTint(), colors.expense(), () -> {
            dialog.dismiss();
            clearVoiceFeedback();
        }), 16);
        place(body, action("Done", null, colors.ink(), colors.page(), dialog::dismiss), 8);
        showSettingsPanel(dialog, null);
    }

    private void clearVoiceFeedback() {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, "Clear learned suggestions?");
        place(body, action("Clear", null, colors.expenseTint(), colors.expense(), () -> {
            store.clearPreferences();
            dialog.dismiss();
            toast("Voice feedback cleared");
        }), 16);
        place(body, action("Cancel", null, colors.surface(), colors.ink(), dialog::dismiss), 8);
        showSettingsPanel(dialog, null);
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
        if (request == UPDATE_SOURCE_REQUEST && getPackageManager().canRequestPackageInstalls()) {
            AppUpdates.requestInstall(this);
        }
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
        Dialog dialog = new Dialog(this, colors.isDark() ? R.style.AppThemeAmoled : R.style.AppTheme);
        if (qrDialog != null) qrDialog.dismiss();
        qrDialog = dialog;
        LinearLayout page = column();
        page.setBackgroundColor(colors.page());
        page.setClipChildren(true);
        page.setClipToPadding(true);
        ViewCompat.setOnApplyWindowInsetsListener(page, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left + dp(24), safe.top + dp(20),
                safe.right + dp(24), safe.bottom + dp(20));
            return WindowInsetsCompat.CONSUMED;
        });

        LinearLayout top = row();
        top.setMinimumHeight(dp(48));
        TextView title = text("Bank QR", 34, colors.ink(), true);
        title.setLetterSpacing(-.025f);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout close = iconButton("close", "Close QR viewer", dialog::dismiss,
            colors.surface(), colors.muted());
        close.setBackground(tappable(colors.surface(), 24));
        top.addView(close);
        page.addView(top, new LinearLayout.LayoutParams(-1, -2));

        ZoomableQRView qr = new ZoomableQRView(this);
        qr.setContentDescription("Payment QR image for " + code.label() + ". Pinch or double-tap to zoom.");
        qr.setImageBitmap(bitmap);
        boolean landscape = getResources().getConfiguration().orientation
            == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout stage = landscape ? row() : column();
        stage.setClipChildren(true);
        LinearLayout.LayoutParams stageParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        stageParams.topMargin = dp(24);
        page.addView(stage, stageParams);
        LinearLayout preview = panel(Color.WHITE, 24, 16);
        preview.setClipChildren(true);
        preview.setClipToPadding(true);
        TextView bankName = add(preview, code.label(), 20, 0xff17171a, true, 4);
        bankName.setGravity(Gravity.CENTER);
        bankName.setSingleLine(true);
        bankName.setEllipsize(TextUtils.TruncateAt.END);
        TextView caption = add(preview, "Scan to pay", 14, 0xff63625e, false, 6);
        caption.setGravity(Gravity.CENTER);
        preview.addView(qr, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView hint = add(preview, "Pinch to zoom · Double-tap to enlarge", 12, 0xff63625e, false, 8);
        hint.setGravity(Gravity.CENTER);
        stage.addView(preview, landscape ? new LinearLayout.LayoutParams(0, -1, 1f)
            : new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout controls = column();
        ScrollView controlScroll = new ScrollView(this);
        controlScroll.setVerticalScrollBarEnabled(false);
        controlScroll.addView(controls);
        LinearLayout.LayoutParams controlParams = landscape ? new LinearLayout.LayoutParams(dp(240), -1)
            : new LinearLayout.LayoutParams(-1, -2);
        if (landscape) controlParams.leftMargin = dp(20);
        else controlParams.topMargin = dp(12);
        stage.addView(controlScroll, controlParams);
        if (landscape) add(controls, "Manage your QR", 18, colors.ink(), true, 0);
        LinearLayout share = action("Share QR", "share", colors.ink(), colors.page(), () -> shareQr(code));
        share.setMinimumHeight(dp(56));
        place(controls, share, landscape ? 20 : 0);

        LinearLayout secondary = row();
        LinearLayout rename = action("Rename", "edit", colors.surface(), colors.ink(), () -> {
            dialog.dismiss();
            nameQr(null, code);
        });
        LinearLayout delete = action("Delete", "trash", colors.surface(), colors.expense(), () ->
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
        place(controls, secondary, 12);

        dialog.setContentView(page);
        dialog.setOnShowListener(ignored -> {
            Window window = dialog.getWindow();
            if (window == null) return;
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            WindowCompat.setDecorFitsSystemWindows(window, false);
            window.setBackgroundDrawable(new ColorDrawable(colors.page()));
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL;
            window.setAttributes(attributes);
            window.setNavigationBarColor(colors.page());
            window.setStatusBarColor(colors.page());
            WindowCompat.getInsetsController(window, page).setAppearanceLightStatusBars(!colors.isDark());
            WindowCompat.getInsetsController(window, page).setAppearanceLightNavigationBars(!colors.isDark());
            ViewCompat.requestApplyInsets(page);
        });
        dialog.setOnDismissListener(ignored -> {
            if (qrDialog == dialog) qrDialog = null;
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

    private String figure(long paisa) {
        return figuresVisible ? currency(paisa) : HIDDEN_FIGURE;
    }

    private void figureHeading(LinearLayout parent, String label, int margin) {
        LinearLayout heading = row();
        heading.addView(text(label, 16, colors.muted(), false), new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(figureToggle());
        place(parent, heading, margin);
    }

    private View figureToggle() {
        LinearLayout button = iconButton(figuresVisible ? "eye" : "eye-off",
            figuresVisible ? "Hide financial figures" : "Show financial figures",
            this::toggleFigures, colors.tint(), colors.muted());
        figuresToggle = button;
        return button;
    }

    private void toggleFigures() {
        boolean keyboardFocused = figuresToggle.isFocused();
        boolean accessibilityFocused = figuresToggle.createAccessibilityNodeInfo().isAccessibilityFocused();
        figuresVisible = !figuresVisible;
        tabOffsets[tab.ordinal()] = tabScroll.getScrollY();
        showTabContent(0);
        View button = figuresToggle;
        if (keyboardFocused) button.requestFocus();
        if (accessibilityFocused) {
            button.post(() -> button.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
        }
    }

    private LinearLayout metric(String label, long paisa, int accent) {
        LinearLayout metric = column();
        LinearLayout caption = row();
        View dot = new View(this);
        dot.setBackground(shape(accent, 4));
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotParams.rightMargin = dp(8);
        caption.addView(dot, dotParams);
        caption.addView(text(label, 14, colors.muted(), false));
        metric.addView(caption);
        TextView number = add(metric, figure(paisa), 20, colors.ink(), true, 6);
        if (!figuresVisible) number.setContentDescription(label + " total hidden");
        number.setMaxLines(1);
        number.setAutoSizeTextTypeUniformWithConfiguration(12, 20, 1, TypedValue.COMPLEX_UNIT_SP);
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
        TextView label = text(title, parent == content ? 20 : 18, colors.ink(), true);
        heading.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (trailing != null) {
            TextView end = text(trailing, 14, colors.muted(), false);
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

    private void screenTitle(String title, String trailing, Runnable click, boolean primary) {
        LinearLayout header = row();
        TextView name = text(title, 34, colors.ink(), true);
        name.setLetterSpacing(-.025f);
        name.setSingleLine(true);
        name.setAutoSizeTextTypeUniformWithConfiguration(24, 34, 1, TypedValue.COMPLEX_UNIT_SP);
        header.addView(name, new LinearLayout.LayoutParams(0, dp(48), 1));
        if (trailing != null) {
            LinearLayout button = compactAction(trailing, "plus", primary ? colors.ink() : colors.surface(),
                primary ? colors.page() : colors.ink(), click);
            button.setMinimumHeight(dp(44));
            header.addView(button);
        }
        LinearLayout settings = iconButton("settings", "Settings", this::settings, colors.page(), colors.muted());
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        settingsParams.leftMargin = dp(8);
        header.addView(settings, settingsParams);
        place(content, header, 0);
    }

    private void rule(LinearLayout parent, int margin) {
        View line = new View(this);
        line.setBackgroundColor(colors.border());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.topMargin = dp(margin);
        parent.addView(line, params);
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
        button.setBackground(tappable(fill, 32));
        if (icon != null) {
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(19), dp(19));
            iconParams.rightMargin = dp(7);
            button.addView(new Mark(this, icon, foreground), iconParams);
        }
        TextView caption = text(label, 16, foreground, true);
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
        button.setBackground(tappable(fill, 24));
        if (icon != null) {
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(17), dp(17));
            iconParams.rightMargin = dp(5);
            button.addView(new Mark(this, icon, foreground), iconParams);
        }
        button.addView(text(label, 14, foreground, true));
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
        view.setTypeface(strong ? strongFont : regularFont);
        view.setIncludeFontPadding(false);
        view.setFontFeatureSettings("tnum");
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
