package np.paisaledger;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import java.util.function.Consumer;

@android.annotation.SuppressLint("ViewConstructor")
final class ActivityFilters extends LinearLayout {
    private static final String[] LABELS = {"All", "Expenses", "Income"};

    private final Appearance.Palette colors;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextView[] labels = new TextView[LABELS.length];
    private int selected;
    private float position;
    private ValueAnimator motion;

    ActivityFilters(Context context, Appearance.Palette colors, Typeface font,
                    String filter, Consumer<String> onSelect) {
        super(context);
        this.colors = colors;
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(4), dp(4), dp(4), dp(4));
        setBackground(pill(colors.tint()));
        setWillNotDraw(false);
        fill.setColor(colors.ink());

        for (int i = 0; i < LABELS.length; i++) {
            int index = i;
            if (LABELS[i].equals(filter)) selected = i;
            TextView label = new TextView(context);
            label.setText(LABELS[i]);
            label.setTextSize(16);
            label.setTypeface(font);
            label.setGravity(Gravity.CENTER);
            label.setMinimumHeight(dp(44));
            label.setFocusable(true);
            label.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(colors.accent(), 38)),
                null, pill(Color.WHITE)));
            label.setAccessibilityDelegate(new AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName(Button.class.getName());
                }
            });
            label.setOnClickListener(view -> {
                if (selected == index) return;
                select(index);
                onSelect.accept(LABELS[index]);
            });
            labels[i] = label;
            addView(label, new LayoutParams(0, -2, 1f));
        }

        position = selected;
        updateLabels();
    }

    private void select(int index) {
        selected = index;
        if (motion != null) motion.cancel();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            position = selected;
            updateLabels();
            invalidate();
            return;
        }
        motion = ValueAnimator.ofFloat(position, selected);
        motion.setDuration(380);
        motion.setInterpolator(TabMotion::spring);
        motion.addUpdateListener(animation -> {
            position = (float) animation.getAnimatedValue();
            updateLabels();
            invalidate();
        });
        motion.start();
    }

    private void updateLabels() {
        float visiblePosition = visiblePosition();
        for (int i = 0; i < labels.length; i++) {
            labels[i].setSelected(i == selected);
            float emphasis = Math.max(0f, 1f - Math.abs(visiblePosition - i));
            labels[i].setTextColor(ColorUtils.blendARGB(colors.muted(), colors.page(), emphasis));
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float visiblePosition = visiblePosition();
        int from = (int) visiblePosition;
        int to = Math.min(from + 1, labels.length - 1);
        float fraction = visiblePosition - from;
        float left = labels[from].getLeft() + fraction * (labels[to].getLeft() - labels[from].getLeft());
        float right = labels[from].getRight() + fraction * (labels[to].getRight() - labels[from].getRight());
        float top = getPaddingTop();
        float bottom = getHeight() - getPaddingBottom();
        float radius = (bottom - top) / 2f;
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, fill);
    }

    @Override protected void onDetachedFromWindow() {
        if (motion != null) {
            motion.cancel();
            motion = null;
        }
        position = selected;
        updateLabels();
        super.onDetachedFromWindow();
    }

    private float visiblePosition() {
        return Math.max(0f, Math.min(labels.length - 1f, position));
    }

    private GradientDrawable pill(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(28));
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
