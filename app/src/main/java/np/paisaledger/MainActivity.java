package np.paisaledger;

import static np.paisaledger.TransactionParser.Category;
import static np.paisaledger.TransactionParser.Kind;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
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
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.RadioButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.security.GeneralSecurityException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final String APPEARANCE_PREFS = "appearance";
    private static final String THEME_KEY = "theme";
    private static final String HIDDEN_FIGURE = "****";
    private static final int MIC_REQUEST = 10;
    private static final int IMAGE_REQUEST = 11;
    private static final int UPDATE_SOURCE_REQUEST = 12;
    private static final int UPDATE_ALERTS_REQUEST = 13;
    private static final int SMART_IMAGE_REQUEST = 14;
    private static final int EXPORT_BACKUP_REQUEST = 15;
    private static final int IMPORT_BACKUP_REQUEST = 16;
    private static final ExecutorService BACKUP_WORK = Executors.newSingleThreadExecutor();
    private static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    private enum Tab { HOME, ACTIVITY, INSIGHTS, QR }
    private enum Speech { IDLE, RECORDING, PROCESSING }

    private LedgerStore store;
    private VoiceEngine voice;
    private ModelDownloads models;
    private boolean dictationReady;
    private OpenAiSettings openAiSettings;
    private final ExecutorService openAiWork = Executors.newCachedThreadPool();
    private OpenAiClient.Request smartRequest;
    private OpenAiClient.Request testRequest;
    private boolean settingsOpen;
    private android.window.OnBackInvokedCallback settingsBack;
    private boolean modelRefreshRunning;
    private final Handler modelHandler = new Handler(Looper.getMainLooper());
    private final Runnable modelPoll = this::refreshModels;
    private final Map<ModelDownloads.Model, ModelRow> modelRows = new EnumMap<>(ModelDownloads.Model.class);
    private record ModelRow(TextView status, TextView transferred, ModelDownloadControl action) {}
    private final ExecutorService images = Executors.newSingleThreadExecutor();
    private Tab tab = Tab.HOME;
    private Speech speech = Speech.IDLE;
    private boolean pendingSmartRecording;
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
    private EntryEditor entryDialog;
    private Dialog backupProgress;
    private final List<Dialog> popups = new ArrayList<>();
    private BackupOperation backupOperation;
    private record BackupOperation(boolean export, CompletableFuture<Boolean> done) {}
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
        openAiSettings = new OpenAiSettings(this);
        models.retireLegacyModel();
        dictationReady = models.ready(ModelDownloads.Model.DICTATION);
        if (state != null) {
            settingsOpen = state.getBoolean("settingsOpen");
            tab = Tab.valueOf(state.getString("tab", Tab.HOME.name()));
            month = YearMonth.parse(state.getString("month", month.toString()));
            activityFilter = state.getString("filter", "All");
            activityLimit = state.getInt("limit", 50);
            pendingSmartRecording = state.getBoolean("pendingSmartRecording");
            int[] offsets = state.getIntArray("tabOffsets");
            selectedQrId = state.getLong("selectedQrId", 0);
            if (offsets != null) System.arraycopy(offsets, 0, tabOffsets, 0,
                Math.min(offsets.length, tabOffsets.length));
        }
        if (settingsOpen) registerSettingsBack();
        render();
        if (getLastNonConfigurationInstance() instanceof BackupOperation operation) showBackupProgress(operation);
        if (dictationReady) voice.warmUp();
        if (state == null) {
            handleShare(getIntent());
            if (!BuildConfig.DEBUG && AppUpdates.OPEN_UPDATES.equals(getIntent().getAction())) {
                updateSettings();
            } else if (!BuildConfig.DEBUG && Intent.ACTION_MAIN.equals(getIntent().getAction())
                && AppUpdates.shouldPrompt(this)) {
                messagePanel("KhataSnap update ready", "Open App updates to finish installing the downloaded update.",
                    "App updates", this::updateSettings, "Later");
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
        state.putBoolean("settingsOpen", settingsOpen);
        state.putString("tab", tab.name());
        state.putString("month", month.toString());
        state.putString("filter", activityFilter);
        state.putInt("limit", activityLimit);
        state.putBoolean("pendingSmartRecording", pendingSmartRecording);
        if (!settingsOpen && tabScroll != null) tabOffsets[tab.ordinal()] = tabScroll.getScrollY();
        state.putIntArray("tabOffsets", tabOffsets);
        state.putLong("selectedQrId", selectedQrId);
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return backupOperation;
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
        cancelSmartParse();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (pageMotion != null) pageMotion.cancel();
        if (qrDialog != null) qrDialog.dismiss();
        if (settingsDialog != null) settingsDialog.dismiss();
        if (entryDialog != null) entryDialog.dismiss();
        for (Dialog popup : new ArrayList<>(popups)) popup.dismiss();
        if (backupProgress != null) backupProgress.dismiss();
        if (voice != null) voice.close();
        cancelConnectionTest();
        openAiWork.shutdownNow();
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
            int bottom = settingsOpen ? Math.max(bars.bottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
                : bars.bottom;
            view.setPadding(bars.left, bars.top, bars.right, bottom);
            return insets;
        });

        if (settingsOpen) {
            showSettingsPage(root);
            setContentView(root);
            ViewCompat.requestApplyInsets(root);
            return;
        }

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

        entryActions();
        List<LedgerStore.Entry> recent = store.entries(null, null, 4);
        heading(content, "Recent activity", recent.isEmpty() ? null : "See all",
            () -> selectTab(Tab.ACTIVITY), 40);
        if (recent.isEmpty()) {
            empty(content, "activity", "No entries yet", null);
        } else {
            for (LedgerStore.Entry entry : recent) {
                place(content, entryCard(entry), 0);
                rule(content, 0);
            }
        }
    }

    private void entryActions() {
        if (speech != Speech.IDLE) {
            boolean recording = speech == Speech.RECORDING;
            LinearLayout control = action(recording ? "Stop recording" : "Transcribing…",
                recording ? "stop" : "mic", recording ? colors.expense() : colors.surface(),
                recording ? colors.onAccent() : colors.muted(), voice::stop);
            control.setMinimumHeight(dp(56));
            control.setEnabled(recording);
            control.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            place(content, control, 24);
            return;
        }

        LinearLayout manual = action("Add entry", "plus", colors.ink(), colors.page(), () -> entryEditor(null));
        manual.setMinimumHeight(dp(56));
        place(content, manual, 24);

        LinearLayout methods = row();
        methods.addView(action("Voice", "mic", colors.surface(), colors.ink(), () -> record(false)),
            new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams smartParams = new LinearLayout.LayoutParams(0, -2, 1);
        smartParams.leftMargin = dp(8);
        methods.addView(action("Smart entry", "wave", colors.surface(), colors.ink(), this::smartEntry),
            smartParams);
        place(content, methods, 8);
        if (!voiceStatus.isEmpty()) {
            add(content, voiceStatus, 13, colors.muted(), false, 8)
                .setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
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
        screenTitle("Activity", "Add entry", () -> entryEditor(null), true);
        LinearLayout controls = row();
        LinearLayout results = column();
        ActivityFilters filters = new ActivityFilters(this, colors, strongFont, activityFilter, filter -> {
            activityFilter = filter;
            activityLimit = 50;
            tabOffsets[Tab.ACTIVITY.ordinal()] = 0;
            showActivityEntries(results);
            tabScroll.scrollTo(0, 0);
            glassTabs.invalidateBackdrop();
        });
        controls.addView(filters, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        toggleParams.setMarginStart(dp(8));
        controls.addView(figureToggle(), toggleParams);
        place(content, controls, 28);

        place(content, results, 0);
        showActivityEntries(results);
    }

    private void showActivityEntries(LinearLayout results) {
        results.removeAllViews();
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
                place(results, day, 32);
                rule(results, 10);
                previous = entry.day();
            }
            place(results, entryCard(entry), 0);
            rule(results, 0);
        }
        if (matches == 0) {
            empty(results, "activity", "No matching entries", "Your saved entries will appear here.");
        }
        if (matches > 0) {
            TextView count = add(results, Math.min(matches, activityLimit) + " entries · Amounts in NPR",
                13, colors.muted(), false, 20);
            count.setGravity(Gravity.CENTER);
        }
        if (matches > activityLimit) {
            place(results, action("Show more", null, colors.surface(), colors.accent(), () -> {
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
        LinearLayout icon = iconBox(store.categoryIcon(entry.category()), colors.tint(),
            income ? colors.accent() : colors.expense(), 48);
        icon.setBackground(shape(colors.tint(), 24));
        card.addView(icon);
        LinearLayout words = column();
        words.setPadding(dp(16), 0, dp(8), 0);
        boolean hasNote = !entry.note().isBlank();
        TextView name = add(words, hasNote ? entry.note() : store.categoryLabel(entry.category()), 18, colors.ink(), true, 0);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        String date = LocalDate.parse(entry.day()).format(DAY);
        String detail = tab == Tab.ACTIVITY ? (income ? "Income" : "Expense") : date;
        add(words, (hasNote ? store.categoryLabel(entry.category()) + " · " + detail : detail) + " · " + entry.wallet(), 14, colors.muted(), false, 4);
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
        card.setOnClickListener(v -> entryEditor(entry));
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
        Map<Category, Long> categories = new LinkedHashMap<>();
        for (Category category : Category.builtIns()) categories.put(category, 0L);
        for (LedgerStore.Entry entry : records) {
            if (entry.kind() == Kind.EXPENSE) categories.merge(entry.category(), entry.paisa(), Long::sum);
        }
        categories.values().removeIf(value -> value == 0L);
        List<Map.Entry<Category, Long>> sorted = new ArrayList<>(categories.entrySet());
        if (figuresVisible) sorted.sort(Map.Entry.<Category, Long>comparingByValue().reversed());
        LinearLayout breakdown = column();
        for (Map.Entry<Category, Long> category : sorted) {
            String title = category.getKey().label();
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
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImageBitmap(QrImages.loadForPreview(qrFile(featured)));
        image.setContentDescription("Payment QR for " + featured.label());
        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(dp(220), dp(220));
        imageParams.gravity = Gravity.CENTER_HORIZONTAL;
        imageParams.topMargin = dp(16);
        preview.addView(image, imageParams);
        TextView hint = add(preview, "Open fullscreen", 13, 0xff63625e, false, 12);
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
        Dialog dialog = new Dialog(this);
        LinearLayout options = settingsPanel(dialog, "Add a QR");
        place(options, action("Choose from gallery", "qr", colors.ink(), colors.page(), () -> {
            dialog.dismiss();
            pickImage();
        }), 0);
        rule(options, 20);
        add(options, "From a bank or wallet app", 18, colors.ink(), true, 20);
        add(options, "1. Open your QR in that app\n2. Tap Share\n3. Choose KhataSnap",
            16, colors.muted(), false, 12);
        place(options, action("Close", null, colors.surface(), colors.ink(), dialog::dismiss), 16);
        showPopup(dialog, null);
    }

    private void record(boolean smart) {
        if (speech != Speech.IDLE || smartRequest != null) return;
        if (!dictationReady) {
            modelSettings();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingSmartRecording = smart;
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
                    if (smart) parseSmartEntry(corrected, transcript, null);
                    else {
                        SmartParser.Suggestion suggestion = VoiceEntryParser.parse(corrected, store.preferences(),
                            LocalDate.now(NEPAL), defaultWallet());
                        if (suggestion == null) {
                            noVoiceEntry(() -> entryEditor(null, transcript, null, corrected, true, null));
                        } else entryEditor(null, transcript, suggestion, corrected, true, null);
                    }
                } else {
                    voiceStatus = "Recording ended.";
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
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) record(pendingSmartRecording);
        else toast("Voice entry needs microphone access.");
    }

    private void entryEditor(LedgerStore.Entry existing) {
        entryEditor(existing, null, null, null, false, null);
    }

    private String defaultWallet() {
        return getSharedPreferences("entry_defaults", MODE_PRIVATE).getString("wallet", "Cash");
    }

    private void noVoiceEntry(Runnable onEdit) {
        messagePanel("No transaction found", "Say one completed transaction with an amount, such as “I paid 250 rupees for lunch.”",
            onEdit == null ? null : "Edit transcript", onEdit, "Close");
    }

    private void smartEntry() {
        if (smartRequest != null || speech != Speech.IDLE) return;
        if (!openAiSettings.hasKey()) {
            settings();
            return;
        }
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, "Smart entry");
        add(body, "Say the amount, what it was for, and when it happened.", 15, colors.muted(), false, 8);
        LinearLayout record = action(dictationReady ? "Start recording" : "Set up dictation",
            "mic", colors.ink(), colors.page(), () -> {
                dialog.dismiss();
                record(true);
            });
        record.setMinimumHeight(dp(56));
        place(body, record, 16);
        place(body, action("Add text or image", "plus", colors.surface(), colors.ink(), () -> {
            dialog.dismiss();
            smartInputOptions();
        }), 8);
        showSettingsPanel(dialog, null);
    }

    private void smartInputOptions() {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, "Add text or image");
        place(body, settingsItem("Type a description", "Enter the transaction details", "edit", () -> {
            dialog.dismiss();
            smartTextEntry();
        }), 12);
        place(body, settingsItem("Choose an image", "Use a bill or transaction screenshot", "image", () -> {
            dialog.dismiss();
            pickSmartImage();
        }), 8);
        showSettingsPanel(dialog, null);
    }

    private void smartTextEntry() {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, "Smart entry");
        EditText entry = field("e.g. Yesterday I paid 3 bus fares at NPR 75 each via eSewa", "",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 500);
        entry.setMinLines(3);
        body.addView(entry);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        place(body, action("Review", null, colors.ink(), colors.page(), () -> {
            String description = entry.getText().toString().trim();
            if (description.isEmpty()) {
                entry.setError("Enter a transaction description.");
                return;
            }
            dialog.dismiss();
            parseSmartEntry(description, null, null);
        }), 16);
        place(body, action("Cancel", null, colors.surface(), colors.ink(), dialog::dismiss), 8);
        showPopup(dialog, null);
    }

    private void pickSmartImage() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.setType("image/*");
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(picker, SMART_IMAGE_REQUEST);
    }

    private void previewSmartImage(Uri uri) {
        if (!"content".equals(uri.getScheme())) return;
        images.execute(() -> {
            SmartEntryImage.Attachment image;
            try {
                image = SmartEntryImage.read(getContentResolver(), uri);
            } catch (IOException | RuntimeException error) {
                runOnUiThread(() -> {
                    if (!isDestroyed() && !isFinishing()) toast("Couldn’t open that image.");
                });
                return;
            }
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing() || speech != Speech.IDLE || smartRequest != null) return;
                Dialog dialog = new Dialog(this);
                LinearLayout body = settingsPanel(dialog, "Review image");
                ImageView preview = new ImageView(this);
                preview.setImageBitmap(image.preview());
                preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                preview.setContentDescription("Selected bill or transaction screenshot");
                LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(-1, dp(208));
                previewParams.topMargin = dp(12);
                body.addView(preview, previewParams);
                add(body, "Review sends this image to your configured endpoint.", 14, colors.muted(), false, 8);
                place(body, action("Review", null, colors.ink(), colors.page(), () -> {
                    dialog.dismiss();
                    parseSmartEntry(null, null, image.jpeg());
                }), 16);
                place(body, action("Cancel", null, colors.surface(), colors.ink(), dialog::dismiss), 8);
                showSettingsPanel(dialog, null);
            });
        });
    }

    private void parseSmartEntry(String description, String heard, byte[] image) {
        if (smartRequest != null) return;
        if (!openAiSettings.hasKey()) {
            settings();
            return;
        }
        OpenAiClient.Request request = new OpenAiClient.Request();
        smartRequest = request;
        ProgressBar spinner = new ProgressBar(this);
        FrameLayout body = new FrameLayout(this);
        body.setPadding(dp(24), dp(12), dp(24), dp(12));
        body.addView(spinner, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
        smartDialog = new Dialog(this);
        LinearLayout panel = settingsPanel(smartDialog, "Reading entry…");
        place(panel, body, 12);
        place(panel, action("Cancel", null, colors.surface(), colors.ink(), this::cancelSmartParse), 16);
        smartDialog.setOnCancelListener(dialog -> cancelSmartParse());
        showPopup(smartDialog, null);
        LocalDate today = LocalDate.now(NEPAL);
        openAiWork.execute(() -> {
            List<SmartParser.Suggestion> result = List.of();
            String error = null;
            try {
                if (image != null || SmartParser.hasFinancialEvidence(description)) {
                    var endpoint = OpenAiClient.Endpoint.parse(openAiSettings.url());
                    String instructions = image == null ? SmartParser.instructions(description, today)
                        : SmartParser.imageInstructions(today);
                    String input = image == null ? SmartParser.normalizeAmounts(description) : "Read this bill or transaction screenshot.";
                    String response = request.complete(endpoint, openAiSettings.model(), openAiSettings.apiKey(),
                        instructions, input, image);
                    result = SmartParser.decode(response, today);
                    if (image == null) result = SmartParser.groundMetadata(result, description, today);
                }
            } catch (Exception failure) {
                error = connectionError(failure);
            }
            List<SmartParser.Suggestion> suggestions = result;
            String message = error;
            runOnUiThread(() -> {
                if (smartRequest != request || isDestroyed()) return;
                smartRequest = null;
                smartDialog.dismiss();
                smartDialog = null;
                if (!foreground) return;
                if (message != null || suggestions.isEmpty()) {
                    messagePanel(message != null ? "Couldn’t read this entry" : "No transaction found",
                        message != null ? message : image == null
                            ? "Describe a completed transaction with an amount in NPR."
                            : "Choose an image that shows a completed NPR payment.",
                        "Enter manually", () -> entryEditor(null, heard, null, description, false, null), "Close");
                } else reviewSmartEntries(description, suggestions, 0, heard);
            });
        });
    }

    private void cancelSmartParse() {
        if (smartRequest == null) return;
        smartRequest.cancel();
        smartRequest = null;
        smartDialog.dismiss();
        smartDialog = null;
    }

    private void reviewSmartEntries(String description, List<SmartParser.Suggestion> entries, int index,
                                    String heard) {
        if (index == entries.size()) return;
        entryEditor(null, index == 0 ? heard : null, entries.get(index), description, false,
            () -> reviewSmartEntries(description, entries, index + 1, heard));
    }

    private void entryEditor(LedgerStore.Entry existing, String heard, SmartParser.Suggestion smart,
                             String description, boolean learnCategories, Runnable onSaved) {
        boolean fromVoice = heard != null;
        boolean editing = existing != null;
        TransactionParser.Draft parsed = smart != null ? smart.draft()
            : editing ? new TransactionParser.Draft(existing.paisa(), existing.kind(), existing.category())
            : new TransactionParser.Draft(null, Kind.EXPENSE, Category.OTHER);

        String suggestedWallet = smart != null && !smart.wallet().isBlank() ? smart.wallet() : defaultWallet();
        String oldNote = editing ? existing.note() : smart != null ? smart.title() : "";
        if (entryDialog != null) entryDialog.dismiss();
        entryDialog = new EntryEditor(this, colors, regularFont, strongFont, store,
            editing ? "Edit entry" : fromVoice ? "Voice entry" : smart != null ? "Smart entry" : "Add entry",
            parsed, oldNote, editing ? LocalDate.parse(existing.day()) : smart != null ? smart.date() : LocalDate.now(NEPAL),
            editing ? existing.wallet() : suggestedWallet, heard, description, learnCategories, editing ? existing.id() : 0, result -> {
            String key = "";
            if (learnCategories && result.learnCategory()
                && (parsed.kind() != result.kind() || !parsed.category().id().equals(result.category().id()))) {
                key = TransactionParser.learningKey(description);
            }
            TransactionParser.WordCorrection correction = fromVoice && result.learnWord()
                ? TransactionParser.wordCorrection(heard, description, result.transcript()) : null;
            try {
                store.save(new LedgerStore.Entry(editing ? existing.id() : 0, result.kind(), result.category(),
                    result.paisa(), result.title(), result.day().toString(), result.payment()), key, correction);
                getSharedPreferences("entry_defaults", MODE_PRIVATE).edit().putString("wallet", result.payment()).apply();
                entryDialog.dismiss();
                render();
                toast(key.isEmpty() && correction == null ? "Entry saved" : "Entry saved and feedback remembered");
                if (onSaved != null) onSaved.run();
                return true;
            } catch (RuntimeException error) {
                toast("Could not save the entry. Try again.");
                return false;
            }
        }, editing ? () -> confirm("Delete this entry?", "Delete", () -> {
            store.deleteEntry(existing.id());
            entryDialog.dismiss();
            render();
        }) : null);
        entryDialog.show();
    }

    private void settings() {
        if (settingsOpen) return;
        if (tabScroll != null) tabOffsets[tab.ordinal()] = tabScroll.getScrollY();
        settingsOpen = true;
        registerSettingsBack();
        render();
    }

    private void registerSettingsBack() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            settingsBack = this::closeSettings;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, settingsBack);
        }
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (settingsOpen) closeSettings();
        else super.onBackPressed();
    }

    private void closeSettings() {
        cancelConnectionTest();
        if (android.os.Build.VERSION.SDK_INT >= 33 && settingsBack != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(settingsBack);
            settingsBack = null;
        }
        settingsOpen = false;
        if (getCurrentFocus() != null) {
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
        }
        render();
    }

    private void showSettingsPage(LinearLayout root) {
        LinearLayout header = row();
        header.setPadding(dp(12), dp(8), dp(24), dp(8));
        header.addView(iconButton("back", "Back", this::closeSettings, colors.page(), colors.ink()));
        TextView title = text("Settings", 26, colors.ink(), true);
        title.setPadding(dp(8), 0, 0, 0);
        ViewCompat.setAccessibilityHeading(title, true);
        header.addView(title);
        place(root, header, 0);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = column();
        body.setFocusableInTouchMode(true);
        body.setPadding(dp(24), dp(8), dp(24), dp(24));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        body.requestFocus();

        OpenAiSettings.Status connection = openAiSettings.status();
        place(body, settingsItem("OpenAI connection", connectionSummary(),
            connection == OpenAiSettings.Status.CONNECTED ? "check" : "settings",
            connectionColor(connection), () -> new ConnectionEditor().show()), 0);
        place(body, settingsItem("Backup & restore", "Export or import your ledger data",
            "download", this::backupSettings), 8);
        place(body, settingsItem("Categories", "Edit names, choose icons, or add your own",
            "plus", this::categorySettings), 8);
        place(body, settingsItem("Payment methods", "Add methods, edit names, or turn them off",
            "wallet", this::paymentSettings), 8);
        rule(body, 16);
        String theme = appearance.label;
        if (appearance == Appearance.SYSTEM) theme += " · currently " + (colors.isDark() ? "Dark" : "Light");
        place(body, settingsItem("Theme", theme, "theme", this::themeSettings), 12);
        place(body, settingsItem("Dictation", "Manage offline speech recognition", "down", this::modelSettings), 8);
        place(body, settingsItem("Voice feedback", "Review or clear learned corrections", "mic", this::voiceFeedback), 8);
        if (!BuildConfig.DEBUG) {
            place(body, settingsItem("App updates", "Installed version " + BuildConfig.VERSION_NAME,
                "down", this::updateSettings), 8);
        }
    }

    private String connectionSummary() {
        if (!openAiSettings.hasKey()) return "Set up a model for Smart entry";
        String model = openAiSettings.model();
        String status = switch (openAiSettings.status()) {
            case CONNECTED -> "Connected";
            case FAILED -> "Test failed";
            case UNTESTED -> "Ready to test";
        };
        return model.isEmpty() ? status : status + " · " + model;
    }

    private int connectionColor(OpenAiSettings.Status status) {
        return switch (status) {
            case CONNECTED -> colors.accent();
            case FAILED -> colors.expense();
            case UNTESTED -> colors.muted();
        };
    }

    private void categorySettings() {
        Dialog dialog = new Dialog(this, colors.isDark() ? R.style.AppThemeAmoled : R.style.AppTheme);
        LinearLayout body = managementPanel(dialog, "Categories", this::addCategory);
        List<Category> categories = new ArrayList<>(Category.builtIns());
        categories.addAll(store.customCategories());
        for (Kind kind : Kind.values()) {
            TextView heading = add(body, kind == Kind.EXPENSE ? "Expense" : "Income", 13, colors.muted(), false, 20);
            ViewCompat.setAccessibilityHeading(heading, true);
            for (Category category : categories) {
                if (category.kind() == kind) {
                    place(body, managedChoice(store.categoryLabel(category),
                        store.categoryIcon(category), store.categoryEnabled(category),
                        checked -> store.setCategoryEnabled(category, checked), () -> categoryEditor(category)), 0);
                    rule(body, 0);
                }
            }
        }
        place(body, managedChoice(store.categoryLabel(Category.OTHER),
            store.categoryIcon(Category.OTHER), store.categoryEnabled(Category.OTHER),
            checked -> store.setCategoryEnabled(Category.OTHER, checked), () -> categoryEditor(Category.OTHER)), 12);
        showManagementPanel(dialog);
    }

    private void addCategory() { categoryEditor(null); }

    private void categoryEditor(Category existing) {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, existing == null ? "Add category" : "Edit category");
        EditText name = labeledField(body, "Category name", "e.g. Pet care", existing == null ? "" : store.categoryLabel(existing),
            InputType.TYPE_TEXT_FLAG_CAP_WORDS, Category.MAX_NAME);
        Kind[] kind = {existing == null ? Kind.EXPENSE : existing.kind()};
        if (existing == null) {
            LinearLayout types = row();
            Runnable[] draw = new Runnable[1];
            draw[0] = () -> {
                types.removeAllViews();
                for (Kind option : Kind.values()) {
                    LinearLayout choice = action(option == Kind.EXPENSE ? "Expense" : "Income", null,
                        kind[0] == option ? colors.tint() : colors.surface(), colors.ink(), () -> {
                            kind[0] = option; draw[0].run();
                        });
                    choice.setSelected(kind[0] == option);
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
                    if (option == Kind.EXPENSE) params.rightMargin = dp(8);
                    types.addView(choice, params);
                }
            };
            draw[0].run(); place(body, types, 12);
        } else add(body, kind[0] == null ? "Expense and income" : kind[0] == Kind.EXPENSE ? "Expense category" : "Income category",
            13, colors.muted(), false, 8);
        String[] selectedIcon = {existing == null ? "tag" : store.categoryIcon(existing)};
        add(body, "Icon", 13, colors.muted(), true, 16);
        LinearLayout icons = column();
        Runnable[] drawIcons = new Runnable[1];
        drawIcons[0] = () -> {
            icons.removeAllViews();
            for (int start = 0; start < CategoryAppearance.ICONS.size(); start += 3) {
                LinearLayout line = row();
                for (int i = start; i < Math.min(start + 3, CategoryAppearance.ICONS.size()); i++) {
                    String symbol = CategoryAppearance.ICONS.get(i);
                    String label = CategoryAppearance.NAMES.get(i);
                    boolean selected = symbol.equals(selectedIcon[0]);
                    LinearLayout item = column(); item.setGravity(Gravity.CENTER);
                    item.setPadding(dp(4), dp(10), dp(4), dp(10));
                    item.setBackground(tappable(selected ? colors.tint() : colors.page(), 12));
                    item.addView(new Mark(this, symbol, selected ? colors.accent() : colors.ink()),
                        new LinearLayout.LayoutParams(dp(24), dp(24)));
                    TextView caption = add(item, label, 12, selected ? colors.accent() : colors.muted(), false, 4);
                    caption.setGravity(Gravity.CENTER);
                    item.setSelected(selected); item.setFocusable(true);
                    item.setContentDescription(label + (selected ? ", selected" : ""));
                    item.setOnClickListener(view -> { selectedIcon[0] = symbol; drawIcons[0].run(); });
                    line.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
                }
                icons.addView(line);
            }
        };
        drawIcons[0].run(); place(body, icons, 8);
        place(body, action("Save", null, colors.ink(), colors.page(), () -> {
            try {
                if (existing == null) store.addCategory(name.getText().toString(), kind[0], selectedIcon[0]);
                else store.editCategory(existing, name.getText().toString(), selectedIcon[0]);
                dialog.dismiss();
                render();
                categorySettings();
            } catch (IllegalArgumentException error) {
                name.setError(error.getMessage());
                name.requestFocus();
            } catch (RuntimeException error) {
                toast("Couldn’t save the category.");
            }
        }), 12);
        place(body, action("Cancel", null, colors.surface(), colors.ink(), this::categorySettings), 8);
        if (existing != null && existing.isCustom()) place(body, action("Delete category", "trash", colors.page(), colors.expense(), () ->
            messagePanel("Delete " + store.categoryLabel(existing) + "?",
                "This removes the category from future selections. Existing entries and their history are kept.", "Delete", () -> {
                    store.deleteCategory(existing); dialog.dismiss(); render(); categorySettings();
                }, "Cancel")), 12);
        showSettingsPanel(dialog, null);
    }

    private LinearLayout managedChoice(String label, String icon, boolean enabled,
                                       java.util.function.Consumer<Boolean> toggle, Runnable edit) {
        LinearLayout row = row();
        row.setPadding(0, dp(4), 0, dp(4));
        row.setMinimumHeight(dp(56));
        row.setBackground(tappable(colors.page(), 12));
        LinearLayout.LayoutParams mark = new LinearLayout.LayoutParams(dp(24), dp(24));
        mark.rightMargin = dp(12);
        row.addView(new Mark(this, icon, colors.muted()), mark);
        TextView title = text(label, 16, enabled ? colors.ink() : colors.muted(), false);
        title.setMinimumHeight(dp(48)); title.setGravity(Gravity.CENTER_VERTICAL);
        title.setFocusable(true); title.setContentDescription("Edit " + label);
        title.setOnClickListener(view -> edit.run());
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        ChoiceToggle check = new ChoiceToggle(this, colors, "Enable " + label, enabled, checked -> {
            toggle.accept(checked);
            title.setTextColor(checked ? colors.ink() : colors.muted());
        });
        row.addView(check, new LinearLayout.LayoutParams(dp(48), dp(48)));
        return row;
    }

    private void paymentSettings() {
        Dialog dialog = new Dialog(this, colors.isDark() ? R.style.AppThemeAmoled : R.style.AppTheme);
        LinearLayout body = managementPanel(dialog, "Payment methods", () -> paymentEditor(null));
        for (LedgerStore.PaymentMethod method : store.paymentMethods(false)) {
            place(body, managedChoice(method.label(), method.icon(), method.enabled(),
                checked -> store.setPaymentEnabled(method, checked), () -> paymentEditor(method)), 0);
            rule(body, 0);
        }
        showManagementPanel(dialog);
    }

    private LinearLayout managementPanel(Dialog dialog, String title, Runnable add) {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(title);
        LinearLayout page = column(); page.setBackgroundColor(colors.page());
        ViewCompat.setOnApplyWindowInsetsListener(page, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom); return insets;
        });
        LinearLayout header = row(); header.setPadding(dp(12), dp(8), dp(12), dp(8));
        header.addView(iconButton("back", "Back", dialog::dismiss, colors.page(), colors.ink()));
        TextView heading = text(title, 26, colors.ink(), true); heading.setPadding(dp(8), 0, 0, 0);
        ViewCompat.setAccessibilityHeading(heading, true);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(iconButton("plus", "Add " + (title.equals("Categories") ? "category" : "payment method"), add,
            colors.page(), colors.ink()));
        page.addView(header);
        ScrollView scroll = new ScrollView(this); scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = column(); body.setPadding(dp(24), dp(8), dp(24), dp(24));
        scroll.addView(body); page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.setContentView(page); return body;
    }

    private void showManagementPanel(Dialog dialog) {
        if (settingsDialog != null) settingsDialog.dismiss();
        settingsDialog = dialog;
        dialog.setOnDismissListener(ignored -> { if (settingsDialog == dialog) settingsDialog = null; });
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(colors.page()));
        dialog.show(); dialog.getWindow().setLayout(-1, -1);
        WindowCompat.setDecorFitsSystemWindows(dialog.getWindow(), false);
        WindowCompat.getInsetsController(dialog.getWindow(), dialog.getWindow().getDecorView())
            .setAppearanceLightStatusBars(!colors.isDark());
        WindowCompat.getInsetsController(dialog.getWindow(), dialog.getWindow().getDecorView())
            .setAppearanceLightNavigationBars(!colors.isDark());
        ViewCompat.requestApplyInsets(dialog.findViewById(android.R.id.content));
    }

    private void paymentEditor(LedgerStore.PaymentMethod existing) {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, existing == null ? "Add payment method" : "Edit payment method");
        EditText name = labeledField(body, "Method name", "e.g. Nabil Bank", existing == null ? "" : existing.label(),
            InputType.TYPE_TEXT_FLAG_CAP_WORDS, 60);
        String[] selected = {existing == null ? "wallet" : existing.icon()};
        add(body, "Icon", 13, colors.muted(), true, 16);
        LinearLayout icons = column();
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            icons.removeAllViews();
            LinearLayout line = row();
            for (int i = 0; i < CategoryAppearance.PAYMENT_ICONS.size(); i++) {
                String icon = CategoryAppearance.PAYMENT_ICONS.get(i);
                String caption = CategoryAppearance.PAYMENT_ICON_NAMES.get(i);
                LinearLayout item = column(); item.setGravity(Gravity.CENTER); item.setPadding(dp(4), dp(10), dp(4), dp(10));
                boolean chosen = selected[0].equals(icon);
                item.setBackground(tappable(chosen ? colors.tint() : colors.page(), 12));
                item.addView(new Mark(this, icon, chosen ? colors.accent() : colors.ink()),
                    new LinearLayout.LayoutParams(dp(24), dp(24)));
                TextView label = text(caption, 12, chosen ? colors.accent() : colors.muted(), false);
                label.setGravity(Gravity.CENTER); place(item, label, 6);
                item.setSelected(chosen); item.setFocusable(true);
                item.setContentDescription(caption + (chosen ? ", selected" : ""));
                item.setOnClickListener(view -> { selected[0] = icon; draw[0].run(); });
                line.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
            }
            icons.addView(line);
        };
        draw[0].run(); place(body, icons, 8);
        LinearLayout actions = row();
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(0, -2, 1); cancelParams.rightMargin = dp(8);
        actions.addView(action("Cancel", null, colors.surface(), colors.ink(), this::paymentSettings), cancelParams);
        actions.addView(action("Save", null, colors.ink(), colors.page(), () -> {
            try {
                store.savePaymentMethod(existing, name.getText().toString(), selected[0]);
                if (existing != null && defaultWallet().equals(existing.label())) {
                    String savedName = store.paymentMethods(false).stream().filter(method -> method.id().equals(existing.id()))
                        .findFirst().orElseThrow().label();
                    getSharedPreferences("entry_defaults", MODE_PRIVATE).edit().putString("wallet", savedName).apply();
                }
                dialog.dismiss(); render(); paymentSettings();
            } catch (IllegalArgumentException error) {
                name.setError(error.getMessage()); name.requestFocus();
            } catch (RuntimeException error) { toast("Couldn’t save the payment method."); }
        }), new LinearLayout.LayoutParams(0, -2, 1));
        place(body, actions, 20);
        if (existing != null && !existing.builtin()) place(body, action("Delete payment method", "trash", colors.page(), colors.expense(), () ->
            messagePanel("Delete " + existing.label() + "?", "Existing entries keep this payment name. It won't appear in new selections.", "Delete", () -> {
                store.deletePaymentMethod(existing); dialog.dismiss(); render(); paymentSettings();
            }, "Cancel")), 12);
        showSettingsPanel(dialog, null);
    }

    private void backupSettings() {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, "Backup & restore");
        add(body, "Backups include transactions, custom categories, saved QR codes, and learned voice suggestions.",
            14, colors.muted(), false, 6);
        place(body, settingsItem("Export backup", "Save a copy to a location you choose", "download", () ->
            pickBackupFile(true)), 16);
        place(body, settingsItem("Import backup", "Replace ledger data from a backup file", "up", () ->
            pickBackupFile(false)), 8);
        showSettingsPanel(dialog, null);
    }

    private void pickBackupFile(boolean export) {
        Intent picker = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType(export ? "application/zip" : "*/*");
        if (export) picker.putExtra(Intent.EXTRA_TITLE, "KhataSnap-" + LocalDate.now(NEPAL) + ".zip");
        try {
            startActivityForResult(picker, export ? EXPORT_BACKUP_REQUEST : IMPORT_BACKUP_REQUEST);
        } catch (ActivityNotFoundException error) {
            toast("No file picker is available on this device.");
        }
    }

    private void confirmBackupRestore(Uri file) {
        messagePanel("Restore this backup?",
            "This replaces your current transactions, categories, saved QR codes, and learned voice suggestions.",
            "Restore", () -> runBackup(file, false), "Cancel");
    }

    private void runBackup(Uri file, boolean export) {
        if (backupOperation != null) return;
        var context = getApplicationContext();
        CompletableFuture<Boolean> done = CompletableFuture.supplyAsync(() -> {
            try {
                if (export) LedgerBackup.exportTo(context, file);
                else LedgerBackup.restoreFrom(context, file);
                return true;
            } catch (IOException | JSONException | RuntimeException error) {
                return false;
            }
        }, BACKUP_WORK);
        showBackupProgress(new BackupOperation(export, done));
    }

    private void showBackupProgress(BackupOperation operation) {
        backupOperation = operation;
        boolean export = operation.export();
        ProgressBar spinner = new ProgressBar(this);
        FrameLayout progress = new FrameLayout(this);
        progress.setPadding(0, dp(16), 0, dp(20));
        progress.addView(spinner, new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER));
        backupProgress = new Dialog(this);
        LinearLayout body = settingsPanel(backupProgress, export ? "Exporting backup…" : "Restoring backup…");
        place(body, progress, 12);
        backupProgress.setCancelable(false);
        showPopup(backupProgress, null);
        operation.done().whenComplete((result, error) -> runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            backupProgress.dismiss();
            backupProgress = null;
            backupOperation = null;
            boolean finished = Boolean.TRUE.equals(result);
            if (finished && !export) {
                selectedQrId = 0;
                render();
            }
            if (export) toast(finished ? "Backup exported" : "Couldn’t export the backup.");
            else toast(finished ? "Backup restored" : "Couldn’t restore this KhataSnap backup.");
        }));
    }

    private record ConnectionInput(String url, String model, String replacement) {}

    private final class ConnectionEditor {
        private final Dialog dialog = new Dialog(MainActivity.this);
        private final EditText address;
        private final EditText model;
        private final EditText key;
        private final TextView status;
        private final LinearLayout save;
        private ConnectionInput testing;
        private ConnectionInput tested;
        private OpenAiSettings.Status result;
        private String message;

        ConnectionEditor() {
            LinearLayout body = settingsPanel(dialog, "OpenAI connection");
            add(body, "Smart entry sends your text or selected image to this endpoint.",
                13, colors.muted(), false, 4);
            address = labeledField(body, "Endpoint", "HTTPS Chat Completions URL",
                openAiSettings.url(), InputType.TYPE_TEXT_VARIATION_URI, 2048);
            model = labeledField(body, "Model or deployment", "Model name",
                openAiSettings.model(), InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 160);
            key = labeledField(body, "API key", openAiSettings.hasKey() ? "Saved key · enter to replace" : "API key",
                "", InputType.TYPE_TEXT_VARIATION_PASSWORD, 4096);
            key.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
            key.setSaveEnabled(false);
            key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);

            status = add(body, "", 13, colors.muted(), true, 10);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            LinearLayout buttons = row();
            buttons.addView(action("Test", null, colors.surface(), colors.ink(), () -> submit(true)),
                new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(0, -2, 1);
            saveParams.leftMargin = dp(8);
            save = action("Save", null, colors.ink(), colors.page(), () -> submit(false));
            buttons.addView(save, saveParams);
            place(body, buttons, 8);
            if (openAiSettings.hasKey()) {
                place(body, action("Clear connection", null, colors.page(), colors.expense(), this::clear), 4);
            }
            TextWatcher watcher = new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable text) { updateStatus(); }
            };
            for (EditText field : List.of(address, model, key)) field.addTextChangedListener(watcher);
            body.setFocusableInTouchMode(true);
            body.requestFocus();
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            updateStatus();
        }

        void show() {
            showSettingsPanel(dialog, MainActivity.this::cancelConnectionTest);
        }

        private ConnectionInput input() {
            return new ConnectionInput(address.getText().toString().trim(), model.getText().toString().trim(),
                key.getText().toString().trim());
        }

        private boolean isActive(ConnectionInput input) {
            return openAiSettings.hasKey() && input.replacement().isEmpty()
                && input.url().equals(openAiSettings.url()) && input.model().equals(openAiSettings.model());
        }

        private void updateStatus() {
            ConnectionInput current = input();
            boolean active = isActive(current);
            OpenAiSettings.Status state = active ? openAiSettings.status() : OpenAiSettings.Status.UNTESTED;
            String label = active ? switch (state) {
                case CONNECTED -> "Connected";
                case FAILED -> "Last connection test failed";
                case UNTESTED -> "Saved · ready to test";
            } : "Test your model before saving";
            if (current.equals(testing)) {
                label = state == OpenAiSettings.Status.CONNECTED ? "Connected · testing again…" : "Testing connection…";
            } else if (current.equals(tested)) {
                state = result;
                label = message;
            }
            status.setTextColor(connectionColor(state));
            status.setText(label);
            save.setEnabled(testing == null);
            save.setAlpha(save.isEnabled() ? 1f : 0.5f);
            if (dialog.isShowing()) sizeSettingsPanel(dialog);
        }

        private void clear() {
            confirm("Clear saved connection?", "Clear", () -> {
                    try {
                        openAiSettings.clear();
                        cancelConnectionTest();
                        dialog.dismiss();
                        render();
                    } catch (IOException error) {
                        toast("Couldn’t clear the connection. Try again.");
                    }
                });
        }

        private void submit(boolean test) {
            ConnectionInput input = input();
            OpenAiClient.Endpoint endpoint;
            try {
                endpoint = OpenAiClient.Endpoint.parse(input.url());
            } catch (IllegalArgumentException error) {
                address.requestFocus();
                address.setError("Enter a valid HTTPS Chat Completions endpoint.");
                return;
            }
            if (!endpoint.deploymentInPath() && input.model().isEmpty()) {
                model.requestFocus();
                model.setError("Enter your model or Foundry deployment name.");
                return;
            }
            if (input.replacement().isEmpty() && (!openAiSettings.hasKey()
                    || !endpoint.sameOrigin(OpenAiClient.Endpoint.parse(openAiSettings.url())))) {
                key.requestFocus();
                key.setError("Enter an API key for this endpoint.");
                return;
            }
            if (!input.replacement().chars().allMatch(ch -> ch > 32 && ch < 127)) {
                key.requestFocus();
                key.setError("Enter an API key without whitespace.");
                return;
            }

            cancelConnectionTest();
            testing = null;
            if (!test) {
                try {
                    if (input.replacement().isEmpty()) openAiSettings.apiKey();
                    OpenAiSettings.Status state = input.equals(tested) ? result
                        : isActive(input) ? openAiSettings.status() : OpenAiSettings.Status.UNTESTED;
                    openAiSettings.save(input.url(), input.model(), input.replacement(), state);
                    dialog.dismiss();
                    render();
                    toast("Connection saved");
                } catch (IOException | GeneralSecurityException error) {
                    key.setError("Couldn’t save the connection. Re-enter your API key.");
                    updateStatus();
                }
                return;
            }

            OpenAiClient.Request request = new OpenAiClient.Request();
            testRequest = request;
            testing = input;
            updateStatus();
            openAiWork.execute(() -> {
                String failure = null;
                try {
                    String apiKey = input.replacement().isEmpty() ? openAiSettings.apiKey() : input.replacement();
                    request.complete(endpoint, input.model(), apiKey, "Reply with OK.", "Connection test.");
                } catch (Exception error) {
                    failure = connectionError(error);
                }
                String errorMessage = failure;
                runOnUiThread(() -> {
                    if (testRequest != request || isDestroyed() || !dialog.isShowing()) return;
                    testRequest = null;
                    testing = null;
                    tested = input;
                    result = errorMessage == null ? OpenAiSettings.Status.CONNECTED : OpenAiSettings.Status.FAILED;
                    boolean active = isActive(input);
                    message = errorMessage == null ? (active ? "Connected" : "Test passed · save to activate") : errorMessage;
                    if (active) {
                        openAiSettings.recordTest(result);
                        render();
                    }
                    updateStatus();
                });
            });
        }
    }

    private EditText labeledField(LinearLayout parent, String label, String hint, String value, int flags, int maxLength) {
        TextView caption = add(parent, label, 13, colors.ink(), true, 8);
        EditText input = field(hint, value, InputType.TYPE_CLASS_TEXT | flags, maxLength);
        input.setSingleLine(true);
        input.setId(View.generateViewId());
        caption.setLabelFor(input.getId());
        place(parent, input, 0);
        return input;
    }

    private void cancelConnectionTest() {
        if (testRequest == null) return;
        testRequest.cancel();
        testRequest = null;
    }

    private String connectionError(Exception error) {
        if (error instanceof OpenAiClient.EndpointException) return error.getMessage();
        if (error instanceof SocketTimeoutException) return "The endpoint took too long to respond.";
        if (error instanceof GeneralSecurityException) return "Re-enter your API key in Settings.";
        if (error instanceof IOException) return "Couldn’t reach the endpoint. Check the address and your connection.";
        return "The endpoint returned an unexpected response. Check your model and endpoint settings.";
    }

    private void updateSettings() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle("App updates");
        LinearLayout card = panel(colors.page(), 24, 20);
        GradientDrawable outline = shape(colors.page(), 24);
        outline.setStroke(dp(1), colors.border());
        card.setBackground(outline);
        card.setClipToOutline(true);
        TextView heading = add(card, "App updates", 22, colors.ink(), true, 0);
        ViewCompat.setAccessibilityHeading(heading, true);
        LinearLayout identity = row();
        ImageView appIcon = new ImageView(this);
        appIcon.setImageResource(R.drawable.ic_paisa);
        appIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams appIconParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        appIconParams.rightMargin = dp(16);
        identity.addView(appIcon, appIconParams);
        LinearLayout appWords = column();
        add(appWords, "KhataSnap", 18, colors.ink(), true, 0);
        add(appWords, "Version " + BuildConfig.VERSION_NAME, 13, colors.muted(), false, 4);
        identity.addView(appWords, new LinearLayout.LayoutParams(0, -2, 1));
        place(card, identity, 20);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = column();
        body.setPadding(0, dp(16), 0, dp(16));
        scroll.addView(body);
        card.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        dialog.setContentView(card);

        TextView release = add(body, "", 17, colors.ink(), true, 0);
        TextView status = add(body, "", 13, colors.muted(), false, 6);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        rule(body, 20);

        LinearLayout preference = row();
        preference.setPadding(0, dp(8), 0, dp(8));
        preference.setBackground(tappable(colors.page(), 12));
        LinearLayout words = column();
        words.setPadding(0, 0, dp(8), 0);
        TextView label = add(words, getString(R.string.automatic_updates_short), 15, colors.ink(), false, 0);
        TextView summary = add(words, getString(R.string.automatic_updates_summary), 13, colors.muted(), false, 4);
        preference.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        CheckBox automatic = new CheckBox(this);
        automatic.setButtonTintList(new ColorStateList(
            new int[][] { { android.R.attr.state_checked }, {} },
            new int[] { colors.accent(), colors.muted() }));
        automatic.setGravity(Gravity.CENTER);
        automatic.setChecked(AppUpdates.autoEnabled(this));
        automatic.setOnCheckedChangeListener((view, checked) -> AppUpdates.setAutomatic(this, checked));
        automatic.setContentDescription(getString(R.string.automatic_updates) + ", "
            + getString(R.string.automatic_updates_summary));
        preference.addView(automatic, new LinearLayout.LayoutParams(dp(48), dp(48)));
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        summary.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        preference.setOnClickListener(view -> automatic.toggle());
        preference.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        place(body, preference, 12);

        LinearLayout alerts = row();
        alerts.setPadding(0, dp(8), 0, dp(8));
        alerts.setBackground(tappable(colors.page(), 12));
        LinearLayout alertWords = column();
        alertWords.setPadding(0, 0, dp(8), 0);
        add(alertWords, getString(R.string.enable_update_alerts), 15, colors.ink(), false, 0);
        add(alertWords, "Get notified when an update is ready", 13, colors.muted(), false, 4);
        alerts.addView(alertWords, new LinearLayout.LayoutParams(0, -2, 1));
        alerts.addView(new Mark(this, "chevron", colors.muted()), new LinearLayout.LayoutParams(dp(20), dp(20)));
        alerts.setFocusable(true);
        alerts.setContentDescription(getString(R.string.enable_update_alerts) + ", Get notified when an update is ready");
        alerts.setOnClickListener(view -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, UPDATE_ALERTS_REQUEST));
        if (android.os.Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            place(body, alerts, 4);
        }

        View install = action("Update", "download", colors.accent(), colors.onAccent(), () -> {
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
        LinearLayout check = action("Check now", null, colors.accent(), colors.onAccent(), () -> {
            AppUpdates.check(this, true);
            toast("Update check queued.");
        });
        LinearLayout footer = row();
        LinearLayout done = action("Done", null, colors.page(), colors.accent(), dialog::dismiss);
        GradientDrawable buttonOutline = shape(colors.page(), 32);
        buttonOutline.setStroke(dp(1), colors.accent());
        done.setBackground(new RippleDrawable(ColorStateList.valueOf(
            (colors.accent() & 0x00ffffff) | 0x28000000), buttonOutline, shape(colors.page(), 32)));
        LinearLayout.LayoutParams doneParams = new LinearLayout.LayoutParams(0, -2, 1);
        doneParams.rightMargin = dp(12);
        footer.addView(done, doneParams);
        FrameLayout primary = new FrameLayout(this);
        primary.addView(check, new FrameLayout.LayoutParams(-1, -2));
        primary.addView(install, new FrameLayout.LayoutParams(-1, -2));
        footer.addView(primary, new LinearLayout.LayoutParams(0, -2, 1));
        // Play Store-style actions sit directly under the version/update status, not in separate cards.
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(-1, -2);
        footerParams.topMargin = dp(16);
        body.addView(footer, 2, footerParams);

        Runnable resize = () -> { if (dialog.isShowing()) sizeSettingsPanel(dialog); };
        Runnable refresh = () -> {
            UpdateRelease available = AppUpdates.release(this);
            String text = AppUpdates.status(this);
            release.setText(available == null ? "Already up to date" : "Update available");
            if (available == null && !"You're up to date.".equals(text)) release.setText("Check for updates");
            status.setText(available == null ? ("You're up to date.".equals(text) ? "You're using the latest version." : text)
                : text);
            // Only actual failures get error color; an unchecked version is not an error.
            String installState = AppUpdates.prefs(this).getString("installStatus", "");
            boolean failed = "failed".equals(installState) || "invalid".equals(installState)
                || "downloadFailed".equals(installState) || text.toLowerCase(Locale.ROOT).contains("couldn’t")
                || text.toLowerCase(Locale.ROOT).contains("failed");
            status.setTextColor(failed ? colors.expense() : colors.muted());
            boolean ready = AppUpdates.readyToInstall(this);
            if (ready) release.setText("Ready to install");
            install.setVisibility(ready ? View.VISIBLE : View.GONE);
            check.setVisibility(ready ? View.GONE : View.VISIBLE);
            String actionLabel = available == null ? "Check now" : "Update";
            ((TextView) check.getChildAt(0)).setText(actionLabel);
            check.setContentDescription(actionLabel);
            alerts.setVisibility(android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ? View.VISIBLE : View.GONE);
            card.removeCallbacks(resize);
            card.post(resize);
        };
        SharedPreferences prefs = AppUpdates.prefs(this);
        SharedPreferences.OnSharedPreferenceChangeListener listener = (preferences, key) -> refresh.run();
        android.view.ViewTreeObserver.OnWindowFocusChangeListener focusListener = focused -> {
            if (focused) refresh.run();
        };
        prefs.registerOnSharedPreferenceChangeListener(listener);
        card.getViewTreeObserver().addOnWindowFocusChangeListener(focusListener);
        refresh.run();
        showSettingsPanel(dialog, () -> {
            card.removeCallbacks(resize);
            prefs.unregisterOnSharedPreferenceChangeListener(listener);
            if (card.getViewTreeObserver().isAlive()) {
                card.getViewTreeObserver().removeOnWindowFocusChangeListener(focusListener);
            }
        });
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
        LinearLayout body = settingsPanel(dialog, "Dictation");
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

    private void refreshHome() {
        if (settingsOpen || tab != Tab.HOME || tabScroll == null) return;
        tabOffsets[tab.ordinal()] = tabScroll.getScrollY();
        showTabContent(0);
    }

    private void refreshModels() {
        modelHandler.removeCallbacks(modelPoll);
        if (!foreground || isDestroyed() || modelRefreshRunning) return;
        modelRefreshRunning = true;
        models.refresh(status -> runOnUiThread(() -> showModelStatus(status)), statuses -> runOnUiThread(() -> {
            modelRefreshRunning = false;
            if (!foreground || isDestroyed()) return;
            boolean newDictation = models.ready(ModelDownloads.Model.DICTATION);
            if (dictationReady != newDictation) {
                dictationReady = newDictation;
                if (newDictation) voice.warmUp();
                else voice.unload();
                refreshHome();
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
        boolean showProgress = status.state() == ModelDownloads.State.DOWNLOADING
            || status.state() == ModelDownloads.State.VERIFYING;
        modelRow.transferred().setVisibility(showProgress ? View.VISIBLE : View.GONE);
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
        button.setContentDescription(label + " " + status.model().label + (showProgress ? ", " + status.megabytes() : ""));
        button.setTooltipText(label + " " + status.model().label);
        button.setOnClickListener(view -> {
            if (status.state() == ModelDownloads.State.READY) {
                if (speech != Speech.IDLE) {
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
        return settingsItem(title, summary, icon, colors.muted(), click);
    }

    private LinearLayout settingsItem(String title, String summary, String icon, int summaryColor, Runnable click) {
        LinearLayout item = row();
        item.setMinimumHeight(dp(72));
        item.setPadding(dp(12), dp(12), dp(12), dp(12));
        item.setBackground(tappable(colors.surface(), 16));
        item.addView(iconBox(icon, colors.tint(), summaryColor == colors.accent() ? summaryColor : colors.ink(), 40));
        LinearLayout words = column();
        words.setPadding(dp(12), 0, dp(8), 0);
        add(words, title, 18, colors.ink(), true, 0);
        TextView detail = add(words, summary, 14, summaryColor, false, 4);
        detail.setMaxLines(2);
        detail.setEllipsize(TextUtils.TruncateAt.END);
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
        add(body, "Voice Entry feedback improves type, category, and spelling suggestions. Smart entry also uses the spelling corrections.",
            15, colors.muted(), false, 8);
        add(body, "Edit one misheard word in the transcript and save the entry to remember it. "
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
        if (result == RESULT_OK && data != null && data.getData() != null) {
            if (request == IMAGE_REQUEST) importQr(data.getData());
            if (request == SMART_IMAGE_REQUEST) previewSmartImage(data.getData());
            if (request == EXPORT_BACKUP_REQUEST) runBackup(data.getData(), true);
            if (request == IMPORT_BACKUP_REQUEST) confirmBackupRestore(data.getData());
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
        Dialog dialog = new Dialog(this);
        LinearLayout form = settingsPanel(dialog, existing == null ? "Name this QR code" : "Rename QR code");
        EditText label = field("e.g. Nabil Bank or eSewa", existing == null ? "" : existing.label(),
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 60);
        label.setSingleLine(true);
        form.addView(label);
        place(form, action("Save", null, colors.ink(), colors.page(), () -> {
            String name = label.getText().toString().trim();
            if (name.isEmpty()) {
                label.setError("Enter a label for this QR code.");
                return;
            }
            File destination = null;
            try {
                if (existing == null) {
                    File directory = QrImages.directory(this);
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
        }), 16);
        place(form, action("Cancel", null, colors.surface(), colors.ink(), dialog::dismiss), 8);
        showPopup(dialog, () -> {
            pendingQr = null;
            if (staged != null) staged.delete();
        });
    }

    private File qrFile(LedgerStore.Qr code) {
        return new File(QrImages.directory(this), code.file());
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
        messagePanel(title, "", action, task, "Cancel");
    }

    private void messagePanel(String title, String message, String positive, Runnable task, String negative) {
        Dialog dialog = new Dialog(this);
        LinearLayout body = settingsPanel(dialog, title);
        if (!message.isEmpty()) add(body, message, 15, colors.muted(), false, 12);
        if (positive != null) place(body, action(positive, null, colors.ink(), colors.page(), () -> {
            dialog.dismiss();
            task.run();
        }), 16);
        place(body, action(negative, null, colors.surface(), colors.ink(), dialog::dismiss), 8);
        showPopup(dialog, null);
    }

    private void showPopup(Dialog dialog, Runnable onDismiss) {
        popups.add(dialog);
        dialog.setOnDismissListener(ignored -> {
            popups.remove(dialog);
            if (onDismiss != null) onDismiss.run();
        });
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.show();
        sizeSettingsPanel(dialog);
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
        if (subtitle != null) add(card, subtitle, 13, colors.muted(), false, 4);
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
        field.setTypeface(regularFont);
        field.setTextColor(colors.ink());
        field.setHintTextColor(colors.muted());
        field.setHint(hint);
        field.setInputType(input);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(length)});
        field.setText(value);
        field.setMinimumHeight(dp(48));
        field.setPadding(0, dp(14), 0, dp(14));
        android.graphics.drawable.LayerDrawable underline = new android.graphics.drawable.LayerDrawable(
            new android.graphics.drawable.Drawable[]{new ColorDrawable(Color.TRANSPARENT), new ColorDrawable(colors.border())});
        underline.setLayerHeight(1, dp(1));
        underline.setLayerGravity(1, Gravity.BOTTOM);
        field.setBackground(underline);
        return field;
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
