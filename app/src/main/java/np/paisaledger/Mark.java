package np.paisaledger;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.view.View;

@android.annotation.SuppressLint("ViewConstructor")
final class Mark extends View {
    private final String icon;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable settingsGear;
    private final Path eye = new Path();

    Mark(Context context, String icon, int color) {
        super(context);
        this.icon = icon;
        settingsGear = "settings".equals(icon) ? context.getDrawable(R.drawable.ic_settings).mutate() : null;
        if (settingsGear != null) {
            settingsGear.setTint(color);
            settingsGear.setBounds(0, 0, 24, 24);
        }
        pen.setColor(color);
        pen.setStrokeWidth(1.75f);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setStyle(Paint.Style.STROKE);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setColor(int color) {
        pen.setColor(color);
        if (settingsGear != null) settingsGear.setTint(color);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float side = Math.min(getWidth(), getHeight());
        canvas.save();
        canvas.translate((getWidth() - side) / 2, (getHeight() - side) / 2);
        canvas.scale(side / 24, side / 24);
        switch (icon) {
            case "home" -> {
                line(canvas, 3, 11, 12, 4, 21, 11);
                line(canvas, 5, 10, 5, 20, 19, 20, 19, 10);
                line(canvas, 10, 20, 10, 14, 14, 14, 14, 20);
            }
            case "activity" -> {
                line(canvas, 5, 6, 19, 6);
                line(canvas, 5, 12, 16, 12);
                line(canvas, 5, 18, 19, 18);
            }
            case "insights" -> {
                line(canvas, 4, 19, 20, 19);
                line(canvas, 7, 15, 7, 11);
                line(canvas, 12, 15, 12, 7);
                line(canvas, 17, 15, 17, 4);
            }
            case "qr" -> {
                canvas.drawRect(4, 4, 9, 9, pen);
                canvas.drawRect(15, 4, 20, 9, pen);
                canvas.drawRect(4, 15, 9, 20, pen);
                line(canvas, 14, 14, 17, 14, 17, 17, 20, 17, 20, 20);
                line(canvas, 14, 18, 14, 20, 16, 20);
            }
            case "mic" -> {
                canvas.drawRoundRect(9, 3, 15, 15, 3, 3, pen);
                canvas.drawArc(6, 6, 18, 18, 0, 180, false, pen);
                line(canvas, 12, 18, 12, 21, 9, 21);
                line(canvas, 12, 21, 15, 21);
            }
            case "plus" -> {
                line(canvas, 12, 5, 12, 19);
                line(canvas, 5, 12, 19, 12);
            }
            case "stop" -> canvas.drawRoundRect(6, 6, 18, 18, 2, 2, pen);
            case "down" -> {
                line(canvas, 12, 4, 12, 20);
                line(canvas, 6, 14, 12, 20, 18, 14);
            }
            case "download" -> {
                line(canvas, 12, 3, 12, 15);
                line(canvas, 7, 10, 12, 15, 17, 10);
                line(canvas, 4, 16, 4, 21, 20, 21, 20, 16);
            }
            case "up" -> {
                line(canvas, 12, 20, 12, 4);
                line(canvas, 6, 10, 12, 4, 18, 10);
            }
            case "check" -> {
                canvas.drawCircle(12, 12, 9, pen);
                line(canvas, 7, 12, 11, 16, 17, 8);
            }
            case "theme" -> {
                canvas.drawCircle(12, 12, 8, pen);
                canvas.save();
                canvas.clipRect(12, 3, 21, 21);
                pen.setStyle(Paint.Style.FILL);
                canvas.drawCircle(12, 12, 8, pen);
                pen.setStyle(Paint.Style.STROKE);
                canvas.restore();
            }
            case "eye", "eye-off" -> {
                eye.rewind();
                eye.moveTo(2, 12);
                eye.cubicTo(7, 4, 17, 4, 22, 12);
                eye.cubicTo(17, 20, 7, 20, 2, 12);
                eye.close();
                canvas.drawPath(eye, pen);
                canvas.drawCircle(12, 12, 2.75f, pen);
                if ("eye-off".equals(icon)) line(canvas, 4, 4, 20, 20);
            }
            case "expense" -> {
                line(canvas, 7, 17, 17, 7, 10, 7);
                line(canvas, 17, 7, 17, 14);
            }
            case "income" -> {
                line(canvas, 17, 7, 7, 17, 14, 17);
                line(canvas, 7, 17, 7, 10);
            }
            case "logo" -> line(canvas, 3, 18, 8, 9, 12, 15, 16, 6, 21, 18);
            case "chevron" -> line(canvas, 9, 5, 16, 12, 9, 19);
            case "back" -> line(canvas, 15, 5, 8, 12, 15, 19);
            case "wave" -> {
                line(canvas, 3, 12, 6, 12, 8, 7, 12, 17, 15, 5, 18, 12, 21, 12);
            }
            case "image" -> {
                canvas.drawRoundRect(3, 4, 21, 20, 3, 3, pen);
                canvas.drawCircle(8, 9, 1, pen);
                line(canvas, 5, 17, 10, 12, 13, 15, 17, 11, 20, 14);
            }
            case "share" -> {
                line(canvas, 12, 16, 12, 4, 8, 8);
                line(canvas, 12, 4, 16, 8);
                line(canvas, 5, 13, 5, 20, 19, 20, 19, 13);
            }
            case "close" -> {
                line(canvas, 6, 6, 18, 18);
                line(canvas, 18, 6, 6, 18);
            }
            case "edit" -> {
                line(canvas, 4, 20, 8, 19, 19, 8, 16, 5, 5, 16, 4, 20);
                line(canvas, 14, 7, 17, 10);
            }
            case "trash" -> {
                line(canvas, 5, 7, 19, 7);
                line(canvas, 9, 7, 10, 4, 14, 4, 15, 7);
                line(canvas, 7, 7, 8, 20, 16, 20, 17, 7);
                line(canvas, 10, 11, 10.5f, 17);
                line(canvas, 14, 11, 13.5f, 17);
            }
            case "settings" -> settingsGear.draw(canvas);
        }
        canvas.restore();
    }

    private void line(Canvas canvas, float... coords) {
        for (int i = 2; i < coords.length; i += 2) {
            canvas.drawLine(coords[i - 2], coords[i - 1], coords[i], coords[i + 1], pen);
        }
    }
}
