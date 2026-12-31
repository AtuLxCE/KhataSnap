package np.paisaledger;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;

/** A 48 dp download target with byte-based progress around, not over, the icon. */
@android.annotation.SuppressLint("ViewConstructor")
final class ModelDownloadControl extends FrameLayout {
    private final Appearance.Palette colors;
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ModelDownloads.Status status;
    private String icon;

    ModelDownloadControl(Context context, Appearance.Palette colors) {
        super(context);
        this.colors = colors;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        ring.setStrokeWidth(dp(2));
        GradientDrawable surface = new GradientDrawable();
        surface.setShape(GradientDrawable.OVAL);
        surface.setColor(colors.tint());
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(android.graphics.Color.WHITE);
        setBackground(new RippleDrawable(ColorStateList.valueOf((colors.accent() & 0x00ffffff) | 0x28000000),
            surface, mask));
        setWillNotDraw(false);
        setFocusable(true);
        setMinimumWidth(dp(48));
        setMinimumHeight(dp(48));
    }

    void update(ModelDownloads.Status status) {
        this.status = status;
        String next = switch (status.state()) {
            case READY -> "trash";
            case DOWNLOADING -> "stop";
            default -> "download";
        };
        if (!next.equals(icon)) {
            icon = next;
            removeAllViews();
            addView(new Mark(getContext(), icon, colors.accent()),
                new LayoutParams(dp(22), dp(22), Gravity.CENTER));
        }
        setEnabled(status.state() != ModelDownloads.State.VERIFYING);
        setAlpha(1f);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (status == null || (status.state() != ModelDownloads.State.DOWNLOADING
                && status.state() != ModelDownloads.State.VERIFYING)) return;
        float side = Math.min(getWidth(), getHeight());
        float inset = dp(4);
        float left = (getWidth() - side) / 2f + inset;
        float top = (getHeight() - side) / 2f + inset;
        float right = left + side - 2 * inset;
        float bottom = top + side - 2 * inset;
        ring.setColor(colors.border());
        canvas.drawArc(left, top, right, bottom, -90, 360, false, ring);
        ring.setColor(colors.accent());
        canvas.drawArc(left, top, right, bottom, -90, 360 * status.progress(), false, ring);
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(android.widget.Button.class.getName());
        if (status != null && status.state() == ModelDownloads.State.DOWNLOADING) {
            info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, 0, 1, status.progress()));
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
