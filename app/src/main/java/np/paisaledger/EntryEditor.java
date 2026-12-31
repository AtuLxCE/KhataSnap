package np.paisaledger;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import static np.paisaledger.TransactionParser.Category;
import static np.paisaledger.TransactionParser.Kind;

/** One full-screen amount → details editor for manual, voice, smart and existing transactions. */
final class EntryEditor extends Dialog {
    record Result(long paisa, Kind kind, Category category, String title, LocalDate day,
                  String payment, String transcript, boolean learnCategory, boolean learnWord) {}
    interface Save { boolean save(Result result); }
    private final Activity activity;
    private final Appearance.Palette colors;
    private final Typeface regular, strong;
    private final LedgerStore store;
    private final Save save;
    private final Runnable delete;
    private final long existingId;
    private final String heading, heard, original;
    private final boolean learnCategories;
    private final EntryCalculator calculator = new EntryCalculator();
    private final EditText title, transcript;
    private final CheckBox learn, learnWord;
    private final List<Dialog> sheets = new ArrayList<>();
    private Kind kind;
    private Category category;
    private LocalDate day;
    private String payment;
    private LinearLayout root;
    private boolean details;
    private TextView amountDisplay;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    EntryEditor(Activity activity, Appearance.Palette colors, Typeface regular, Typeface strong, LedgerStore store,
                String heading, TransactionParser.Draft draft, String initialTitle, LocalDate day, String payment,
                String heard, String description, boolean learnCategories, long existingId, Save save, Runnable delete) {
        super(activity, colors.isDark() ? R.style.AppThemeAmoled : R.style.AppTheme);
        this.activity = activity; this.colors = colors; this.regular = regular; this.strong = strong;
        this.store = store; this.heading = heading; this.day = day; this.payment = payment;
        this.heard = heard; this.original = description; this.learnCategories = learnCategories;
        this.save = save; this.delete = delete;
        this.existingId = existingId;
        this.kind = draft.kind() == null ? Kind.EXPENSE : draft.kind();
        this.category = draft.category() == null ? Category.OTHER : draft.category();
        if (!store.canUseCategory(this.category, existingId)) {
            List<Category> enabled = store.selectableCategories(kind);
            this.category = enabled.isEmpty() ? Category.OTHER : enabled.get(0);
        }
        if (!store.canUsePayment(this.payment, existingId)) {
            List<LedgerStore.PaymentMethod> enabled = store.paymentMethods(true);
            this.payment = enabled.isEmpty() ? "" : enabled.stream().filter(method -> "Cash".equals(method.label()))
                .findFirst().orElse(enabled.get(0)).label();
        }
        calculator.set(draft.paisa());
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setTitle(heading);
        title = input("Entry title (optional)", initialTitle, 500);
        title.setSingleLine(true);
        title.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        title.setOnEditorActionListener((view, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            hideKeyboard(); return true;
        });
        transcript = input("Correct the transcript", description == null ? "" : description, 500);
        transcript.setMaxLines(4);
        learn = choice("Remember category corrections", true);
        learnWord = choice("Remember corrected words", true);
        setOnDismissListener(ignored -> {
            for (Dialog sheet : new ArrayList<>(sheets)) sheet.dismiss();
        });
    }

    @Override public void show() {
        amountPage();
        super.show();
        getWindow().setBackgroundDrawable(new ColorDrawable(colors.page()));
        getWindow().setLayout(-1, -1);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
            .setAppearanceLightStatusBars(!colors.isDark());
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
            .setAppearanceLightNavigationBars(!colors.isDark());
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBackPressed);
        }
    }

    @Override public void onBackPressed() { if (details) amountPage(); else dismiss(); }

    private void page(boolean next) {
        details = next;
        root = column();
        root.setFocusableInTouchMode(true);
        root.setBackgroundColor(colors.page());
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            int bottom = Math.max(bars.bottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
            view.setPadding(dp(24) + bars.left, bars.top + dp(8), dp(24) + bars.right, bottom + dp(16));
            return insets;
        });
        setContentView(root);
        root.requestFocus();
        LinearLayout header = row();
        header.addView(icon(next ? "back" : "close", next ? "Back to amount" : "Cancel entry",
            () -> { if (next) amountPage(); else dismiss(); }), new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView caption = text(heading, 26, colors.ink(), true);
        ViewCompat.setAccessibilityHeading(caption, true);
        header.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header);
        ViewCompat.requestApplyInsets(root);
    }

    private void amountPage() {
        page(false);
        move(title, root, 12);
        LinearLayout types = row();
        for (Kind option : Kind.values()) {
            boolean selected = kind == option;
            TextView button = text((selected ? "●  " : "○  ") + (option == Kind.EXPENSE ? "Expense" : "Income"),
                15, selected ? (option == Kind.EXPENSE ? colors.expense() : colors.accent()) : colors.muted(), selected);
            button.setGravity(Gravity.CENTER);
            button.setBackground(tap(colors.page(), 12));
            button.setSelected(selected); button.setFocusable(true);
            button.setContentDescription((option == Kind.EXPENSE ? "Expense" : "Income") + (selected ? ", selected" : ""));
            button.setOnClickListener(view -> {
                kind = option;
                if (!category.appliesTo(kind) || !store.canUseCategory(category, existingId)) {
                    List<Category> enabled = store.selectableCategories(kind);
                    category = enabled.isEmpty() ? Category.OTHER : enabled.get(0);
                }
                hideKeyboard(); amountPage();
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(44), 1);
            if (option == Kind.EXPENSE) params.rightMargin = dp(8);
            types.addView(button, params);
        }
        place(root, types, 12);
        LinearLayout amount = column();
        amount.setGravity(Gravity.CENTER_VERTICAL);
        amount.addView(text("Amount", 14, colors.muted(), false));
        LinearLayout figure = row(); figure.setGravity(Gravity.BOTTOM);
        TextView currency = text("NPR", 20, colors.muted(), true);
        currency.setPadding(0, 0, dp(10), dp(8));
        figure.addView(currency);
        amountDisplay = text(calculator.display(), 60, colors.ink(), true);
        amountDisplay.setLetterSpacing(-.05f);
        amountDisplay.setGravity(Gravity.CENTER_VERTICAL);
        amountDisplay.setSingleLine(true);
        amountDisplay.setAutoSizeTextTypeUniformWithConfiguration(24, 60, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        amountDisplay.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        figure.addView(amountDisplay, new LinearLayout.LayoutParams(0, dp(76), 1));
        place(amount, figure, 12);
        root.addView(amount, new LinearLayout.LayoutParams(-1, 0, 1));
        View rule = new View(activity); rule.setBackgroundColor(colors.border());
        root.addView(rule, new LinearLayout.LayoutParams(-1, dp(1)));
        LinearLayout keypad = column();
        String[][] keys = {{"C", "⌫", "÷", "×"}, {"7", "8", "9", "−"}, {"4", "5", "6", "+"},
            {"1", "2", "3", "="}, {"00", "0", ".", "Next"}};
        for (String[] line : keys) {
            LinearLayout keyRow = row();
            for (String key : line) {
                boolean next = "Next".equals(key);
                TextView keyView = text(key, next ? 18 : 32, next ? colors.page()
                    : key.matches("[0-9]+|\\.") ? colors.ink() : colors.muted(), next);
                keyView.setGravity(Gravity.CENTER);
                keyView.setMinimumHeight(dp(48));
                keyView.setBackground(tap(next ? colors.ink() : colors.page(), next ? 32 : 12));
                keyView.setContentDescription("⌫".equals(key) ? "Delete last digit" : "C".equals(key) ? "Clear amount" : key);
                keyView.setFocusable(true);
                keyView.setOnClickListener(view -> {
                    hideKeyboard();
                    if (next) {
                        if (calculator.paisa() == null) { message("Enter a positive amount up to NPR 999,999,999.99."); return; }
                        calculator.set(calculator.paisa()); detailsPage(); return;
                    }
                    try { calculator.press(key); amountDisplay.setText(calculator.display()); }
                    catch (ArithmeticException | IllegalArgumentException error) { message("Check the calculation; division by zero isn't allowed."); }
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
                params.setMargins(dp(3), dp(3), dp(3), dp(3));
                keyRow.addView(keyView, params);
            }
            keypad.addView(keyRow, new LinearLayout.LayoutParams(-1, 0, 1));
        }
        int screenHeight = activity.getResources().getConfiguration().screenHeightDp;
        int keypadHeight = Math.min(440, Math.max(200, Math.round((screenHeight - 80) * .48f)));
        root.addView(keypad, new LinearLayout.LayoutParams(-1, dp(keypadHeight)));
        title.setOnFocusChangeListener((view, focused) -> keypad.setVisibility(focused ? View.GONE : View.VISIBLE));
    }

    private void detailsPage() {
        title.setOnFocusChangeListener(null);
        page(true);
        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = column();
        body.setPadding(0, dp(16), 0, dp(16));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView amount = text("NPR " + calculator.display(), 36, colors.ink(), true);
        amount.setLetterSpacing(-.04f);
        amount.setOnClickListener(view -> amountPage());
        amount.setContentDescription("Edit amount, NPR " + calculator.display());
        amount.setFocusable(true);
        place(body, amount, 0);
        place(body, text(kind == Kind.EXPENSE ? "Expense" : "Income", 13, colors.muted(), false), 4);
        move(title, body, 16);
        place(body, detail("Category", store.categoryLabel(category), store.categoryIcon(category), this::pickCategory), 16);
        place(body, detail("Date", day.format(DATE), "calendar", this::pickDate), 0);
        place(body, detail("Mode of payment", payment.isEmpty() ? "Choose a method" : payment, "wallet", this::pickPayment), 0);
        if (original != null || heard != null) {
            place(body, text(heard != null ? "Transcript" : "Original description", 13, colors.muted(), false), 16);
            move(transcript, body, 8);
            if (learnCategories) {
                place(body, button("Recheck transcript", false, () -> {
                    SmartParser.Suggestion checked = VoiceEntryParser.parse(transcript.getText().toString(),
                        store.preferences(), LocalDate.now(ZoneId.of("Asia/Kathmandu")), payment);
                    if (checked == null) { message("No completed transaction found. You can still edit the fields yourself."); return; }
                    calculator.set(checked.draft().paisa());
                    kind = checked.draft().kind(); category = checked.draft().category();
                    title.setText(checked.title()); day = checked.date(); payment = checked.wallet();
                    detailsPage();
                }), 8);
                move(learn, body, 8);
            }
            if (heard != null) move(learnWord, body, 4);
        }
        if (delete != null) place(body, button("Delete entry", false, delete), 20);
        place(root, button("Save entry", true, () -> {
            Long paisa = calculator.paisa();
            if (paisa == null) { message("Check the amount before saving."); amountPage(); return; }
            if (!store.canUseCategory(category, existingId)) { message("Choose an enabled category, or add one in Settings."); return; }
            if (!store.canUsePayment(payment, existingId)) { message("Choose an enabled payment method, or add one in Settings."); return; }
            Result result = new Result(paisa, kind, category, title.getText().toString().trim(), day,
                payment, transcript.getText().toString(), learn.isChecked(), learnWord.isChecked());
            if (save.save(result)) dismiss();
        }), 12);
    }

    private void pickCategory() {
        LinearLayout body = column();
        Dialog sheet = sheet("Category", body);
        List<Category> available = store.selectableCategories(kind);
        if (available.isEmpty()) place(body, text("No categories enabled. Add or enable one in Settings → Categories.",
            14, colors.muted(), false), 16);
        for (Category option : available) {
            if (!option.appliesTo(kind)) continue;
            place(body, detail(store.categoryLabel(option), category.id().equals(option.id()) ? "Selected" : "",
                store.categoryIcon(option), () -> { category = option; sheet.dismiss(); detailsPage(); }), 0);
        }
        showSheet(sheet);
    }

    private void pickPayment() {
        LinearLayout body = column();
        Dialog sheet = sheet("Mode of payment", body);
        List<LedgerStore.PaymentMethod> methods = store.paymentMethods(true);
        if (methods.isEmpty()) place(body, text("No payment methods enabled. Add or enable one in Settings → Payment methods.",
            14, colors.muted(), false), 16);
        for (LedgerStore.PaymentMethod method : methods) {
            place(body, detail(method.label(), method.label().equals(payment) ? "Selected" : "", method.icon(),
                () -> { payment = method.label(); sheet.dismiss(); detailsPage(); }), 0);
        }
        showSheet(sheet);
    }

    private void pickDate() {
        LinearLayout body = column();
        Dialog sheet = sheet("Payment date", body);
        YearMonth[] month = {YearMonth.from(day)};
        LocalDate[] selected = {day};
        LinearLayout calendar = column();
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            calendar.removeAllViews();
            LinearLayout header = row();
            header.addView(icon("back", "Previous month", () -> { month[0] = month[0].minusMonths(1); draw[0].run(); }));
            TextView caption = text(month[0].format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)), 17, colors.ink(), true);
            caption.setGravity(Gravity.CENTER);
            header.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
            header.addView(icon("chevron", "Next month", () -> { month[0] = month[0].plusMonths(1); draw[0].run(); }));
            calendar.addView(header);
            LinearLayout days = row();
            for (String name : List.of("M", "T", "W", "T", "F", "S", "S")) {
                TextView label = text(name, 12, colors.muted(), false); label.setGravity(Gravity.CENTER);
                days.addView(label, new LinearLayout.LayoutParams(0, dp(32), 1));
            }
            calendar.addView(days);
            int offset = month[0].atDay(1).getDayOfWeek().getValue() - 1;
            for (int week = 0; week < (offset + month[0].lengthOfMonth() + 6) / 7; week++) {
                LinearLayout line = row();
                for (int weekday = 0; weekday < 7; weekday++) {
                    int number = week * 7 + weekday - offset + 1;
                    TextView cell = text("", 15, colors.ink(), false);
                    cell.setGravity(Gravity.CENTER);
                    if (number > 0 && number <= month[0].lengthOfMonth()) {
                        LocalDate date = month[0].atDay(number);
                        cell.setText(Integer.toString(number));
                        cell.setContentDescription(date.format(DATE));
                        boolean checked = selected[0].equals(date);
                        cell.setBackground(tap(checked ? colors.accent() : colors.page(), 24));
                        cell.setTextColor(checked ? colors.onAccent() : colors.ink());
                        cell.setSelected(checked); cell.setFocusable(true);
                        cell.setOnClickListener(view -> { selected[0] = date; draw[0].run(); });
                    }
                    line.addView(cell, new LinearLayout.LayoutParams(0, dp(48), 1));
                }
                calendar.addView(line);
            }
        };
        draw[0].run(); body.addView(calendar);
        place(body, button("Today", false, () -> {
            selected[0] = LocalDate.now(ZoneId.of("Asia/Kathmandu")); month[0] = YearMonth.from(selected[0]); draw[0].run();
        }), 12);
        place(body, button("Use date", true, () -> { day = selected[0]; sheet.dismiss(); detailsPage(); }), 8);
        showSheet(sheet);
    }

    private Dialog sheet(String title, LinearLayout body) {
        hideKeyboard();
        Dialog sheet = new Dialog(activity);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        sheet.setTitle(title);
        body.setPadding(dp(20), dp(20), dp(20), dp(20));
        TextView heading = text(title, 26, colors.ink(), true);
        ViewCompat.setAccessibilityHeading(heading, true);
        body.addView(heading);
        ScrollView scroll = new ScrollView(activity);
        scroll.setBackground(shape(colors.page(), 24)); scroll.setClipToOutline(true);
        scroll.setVerticalScrollBarEnabled(false); scroll.addView(body);
        sheet.setContentView(scroll);
        sheets.add(sheet);
        sheet.setOnDismissListener(ignored -> sheets.remove(sheet));
        return sheet;
    }

    private void showSheet(Dialog sheet) {
        sheet.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        sheet.show();
        int width = dp(Math.min(420, activity.getResources().getConfiguration().screenWidthDp - 32));
        int height = dp(Math.max(120, activity.getResources().getConfiguration().screenHeightDp - 80));
        View content = sheet.findViewById(android.R.id.content);
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
        sheet.getWindow().setLayout(width, Math.min(height, content.getMeasuredHeight()));
    }

    private LinearLayout detail(String label, String value, String symbol, Runnable click) {
        LinearLayout item = row(); item.setPadding(0, dp(12), 0, dp(12)); item.setMinimumHeight(dp(64));
        item.setBackground(tap(colors.page(), 12));
        LinearLayout.LayoutParams mark = new LinearLayout.LayoutParams(dp(24), dp(24)); mark.rightMargin = dp(16);
        item.addView(new Mark(activity, symbol, colors.muted()), mark);
        LinearLayout words = column(); words.addView(text(label, 15, colors.ink(), false));
        if (!value.isEmpty()) place(words, text(value, 13, colors.muted(), false), 4);
        item.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        item.addView(new Mark(activity, "chevron", colors.muted()), new LinearLayout.LayoutParams(dp(20), dp(20)));
        item.setContentDescription(label + (value.isEmpty() ? "" : ", " + value));
        item.setFocusable(true); item.setOnClickListener(view -> click.run()); return item;
    }

    private TextView button(String caption, boolean primary, Runnable click) {
        TextView view = text(caption, 16, primary ? colors.page() : colors.ink(), true);
        view.setGravity(Gravity.CENTER); view.setMinimumHeight(dp(48));
        view.setPadding(dp(12), dp(8), dp(12), dp(8));
        view.setBackground(tap(primary ? colors.ink() : colors.surface(), 32));
        view.setFocusable(true); view.setOnClickListener(ignored -> click.run()); return view;
    }
    private View icon(String symbol, String label, Runnable click) {
        LinearLayout view = row(); view.setGravity(Gravity.CENTER);
        view.setMinimumWidth(dp(48)); view.setMinimumHeight(dp(48));
        view.addView(new Mark(activity, symbol, colors.ink()), new LinearLayout.LayoutParams(dp(24), dp(24)));
        view.setContentDescription(label); view.setFocusable(true);
        view.setBackground(tap(colors.page(), 24)); view.setOnClickListener(ignored -> click.run()); return view;
    }
    private EditText input(String hint, String value, int max) {
        EditText view = new EditText(activity); view.setHint(hint); view.setText(value);
        view.setTextSize(16); view.setTextColor(colors.ink()); view.setHintTextColor(colors.muted());
        view.setTypeface(regular); view.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        view.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        view.setPadding(0, dp(14), 0, dp(14)); view.setMinimumHeight(dp(48));
        android.graphics.drawable.LayerDrawable underline = new android.graphics.drawable.LayerDrawable(
            new android.graphics.drawable.Drawable[]{new ColorDrawable(Color.TRANSPARENT), new ColorDrawable(colors.border())});
        underline.setLayerHeight(1, dp(1)); underline.setLayerGravity(1, Gravity.BOTTOM);
        view.setBackground(underline); view.setContentDescription(hint); return view;
    }
    private CheckBox choice(String label, boolean checked) {
        CheckBox view = new CheckBox(activity); view.setText(label); view.setChecked(checked);
        view.setTypeface(regular); view.setTextSize(14); view.setTextColor(colors.ink()); view.setMinimumHeight(dp(48));
        view.setButtonTintList(ColorStateList.valueOf(colors.accent())); return view;
    }
    private TextView text(String label, int size, int color, boolean bold) {
        TextView view = new TextView(activity); view.setText(label); view.setTextSize(size);
        view.setTextColor(color); view.setTypeface(bold ? strong : regular); view.setIncludeFontPadding(false); return view;
    }
    private LinearLayout column() { LinearLayout view = new LinearLayout(activity); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private LinearLayout row() { LinearLayout view = new LinearLayout(activity); view.setGravity(Gravity.CENTER_VERTICAL); return view; }
    private GradientDrawable shape(int color, int radius) { GradientDrawable drawable = new GradientDrawable(); drawable.setColor(color); drawable.setCornerRadius(dp(radius)); return drawable; }
    private RippleDrawable tap(int color, int radius) { return new RippleDrawable(ColorStateList.valueOf((colors.accent() & 0x00ffffff) | 0x28000000), shape(color, radius), shape(color, radius)); }
    private void place(LinearLayout parent, View child, int margin) { LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.topMargin = dp(margin); parent.addView(child, params); }
    private void move(View child, LinearLayout parent, int margin) { if (child.getParent() instanceof android.view.ViewGroup old) old.removeView(child); place(parent, child, margin); }
    private void hideKeyboard() {
        ((android.view.inputmethod.InputMethodManager) activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE))
            .hideSoftInputFromWindow(root.getWindowToken(), 0);
        title.clearFocus(); transcript.clearFocus();
        root.requestFocus();
    }
    private void message(String text) { Toast.makeText(activity, text, Toast.LENGTH_SHORT).show(); }
    private int dp(float value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
}
