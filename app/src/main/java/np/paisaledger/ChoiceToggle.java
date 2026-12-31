package np.paisaledger;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.function.Consumer;

/** A quiet, palette-matched switch with a full 48dp touch target. */
final class ChoiceToggle extends View {
    private final Appearance.Palette colors;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private boolean checked;

    ChoiceToggle(Context context, Appearance.Palette colors, String label, boolean checked, Consumer<Boolean> change) {
        super(context);
        this.colors = colors; this.checked = checked;
        density = getResources().getDisplayMetrics().density;
        setContentDescription(label);
        setFocusable(true);
        setOnClickListener(view -> {
            change.accept(!this.checked);
            this.checked = !this.checked;
            invalidate();
            sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        });
    }

    @Override protected void onDraw(Canvas canvas) {
        float left = (getWidth() - 36 * density) / 2, top = (getHeight() - 20 * density) / 2;
        paint.setColor(checked ? colors.accent() : colors.border());
        canvas.drawRoundRect(left, top, left + 36 * density, top + 20 * density, 10 * density, 10 * density, paint);
        paint.setColor(checked ? colors.onAccent() : colors.page());
        canvas.drawCircle(left + (checked ? 26 : 10) * density, top + 10 * density, 7 * density, paint);
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true); info.setChecked(checked);
    }
}
