package np.paisaledger;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;
import java.util.Locale;

/** Offline grouped bars; monetary values remain integer paisa until drawing. */
final class CashFlowChart extends View {
    private final Appearance.Palette colors;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final long[] income;
    private final long[] expense;
    private final int days;
    private final float density;
    private final long maximum;

    CashFlowChart(Context context, Appearance.Palette colors, Typeface font,
                  long[] income, long[] expense, int days) {
        super(context);
        this.colors = colors;
        this.income = income.clone();
        this.expense = expense.clone();
        this.days = days;
        density = getResources().getDisplayMetrics().density;
        paint.setTypeface(font);
        paint.setTextSize(12 * getResources().getDisplayMetrics().scaledDensity);
        long max = 1;
        StringBuilder description = new StringBuilder("Cash flow in Nepali rupees. ");
        for (int i = 0; i * 7 < days; i++) {
            max = Math.max(max, Math.max(income[i], expense[i]));
            description.append("Days ").append(i * 7 + 1).append(" to ")
                .append(Math.min(days, (i + 1) * 7)).append(": income ")
                .append(String.format(Locale.ENGLISH, "%.2f", income[i] / 100.0))
                .append(", expenses ").append(String.format(Locale.ENGLISH, "%.2f", expense[i] / 100.0))
                .append(". ");
        }
        maximum = max;
        setContentDescription(description);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = 42 * density;
        float top = 12 * density;
        float bottom = getHeight() - 28 * density;
        float width = Math.max(1, getWidth() - left);
        float height = Math.max(1, bottom - top);
        paint.setStrokeWidth(density);
        for (int tick = 0; tick < 3; tick++) {
            float y = bottom - height * tick / 2;
            paint.setColor(colors.border());
            canvas.drawLine(left, y, getWidth(), y, paint);
            paint.setColor(colors.muted());
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(label(maximum * (tick / 2.0) / 100), left - 8 * density, y + 4 * density, paint);
        }
        int count = (days + 6) / 7;
        float slot = width / count;
        float barWidth = Math.min(16 * density, slot * .28f);
        for (int i = 0; i < count; i++) {
            float center = left + slot * (i + .5f);
            paint.setColor(colors.accent());
            float incomeHeight = height * (float) ((double) income[i] / maximum);
            if (incomeHeight > 0) canvas.drawRoundRect(center - barWidth - density, bottom - incomeHeight,
                center - density, bottom, 3 * density, 3 * density, paint);
            paint.setColor(colors.expense());
            float expenseHeight = height * (float) ((double) expense[i] / maximum);
            if (expenseHeight > 0) canvas.drawRoundRect(center + density, bottom - expenseHeight,
                center + barWidth + density, bottom, 3 * density, 3 * density, paint);
            paint.setColor(colors.muted());
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText((i * 7 + 1) + "–" + Math.min((i + 1) * 7, days),
                center, getHeight() - 5 * density, paint);
        }
    }

    private static String label(double rupees) {
        if (rupees >= 1_000_000) return String.format(Locale.ENGLISH, "%.1fm", rupees / 1_000_000);
        if (rupees >= 1_000) return String.format(Locale.ENGLISH, "%.1fk", rupees / 1_000);
        return String.format(Locale.ENGLISH, "%.0f", rupees);
    }
}
