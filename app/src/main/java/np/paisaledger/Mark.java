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
            case "food" -> {
                line(canvas, 5, 3, 5, 9, 9, 9, 9, 3);
                line(canvas, 7, 3, 7, 21);
                line(canvas, 18, 3, 15, 9, 15, 13, 18, 13, 18, 21);
            }
            case "transport" -> {
                canvas.drawRoundRect(4, 4, 20, 18, 3, 3, pen);
                line(canvas, 4, 11, 20, 11);
                line(canvas, 7, 18, 7, 21);
                line(canvas, 17, 18, 17, 21);
                canvas.drawCircle(8, 15, 1, pen);
                canvas.drawCircle(16, 15, 1, pen);
            }
            case "cart" -> {
                line(canvas, 2, 4, 5, 4, 8, 16, 19, 16);
                line(canvas, 6, 7, 22, 7, 20, 13, 8, 13);
                canvas.drawCircle(9, 20, 1, pen);
                canvas.drawCircle(18, 20, 1, pen);
            }
            case "bag" -> {
                canvas.drawRoundRect(4, 7, 20, 21, 2, 2, pen);
                canvas.drawArc(8, 2, 16, 12, 180, 180, false, pen);
            }
            case "health" -> {
                canvas.drawRoundRect(3, 3, 21, 21, 4, 4, pen);
                line(canvas, 12, 7, 12, 17);
                line(canvas, 7, 12, 17, 12);
            }
            case "book" -> {
                line(canvas, 12, 5, 4, 3, 3, 18, 12, 21, 21, 18, 20, 3, 12, 5, 12, 21);
            }
            case "cash" -> {
                canvas.drawRoundRect(2, 5, 22, 19, 2, 2, pen);
                canvas.drawCircle(12, 12, 3, pen);
                line(canvas, 5, 10, 5, 14);
                line(canvas, 19, 10, 19, 14);
            }
            case "briefcase" -> {
                canvas.drawRoundRect(3, 7, 21, 21, 2, 2, pen);
                line(canvas, 8, 7, 8, 3, 16, 3, 16, 7);
                line(canvas, 3, 12, 12, 15, 21, 12);
            }
            case "gift" -> {
                canvas.drawRect(3, 8, 21, 12, pen);
                line(canvas, 5, 12, 5, 21, 19, 21, 19, 12);
                line(canvas, 12, 8, 12, 21);
                canvas.drawOval(5, 2, 12, 8, pen);
                canvas.drawOval(12, 2, 19, 8, pen);
            }
            case "wallet" -> {
                canvas.drawRoundRect(3, 5, 21, 20, 3, 3, pen);
                canvas.drawRoundRect(14, 10, 22, 15, 1, 1, pen);
            }
            case "bank" -> {
                line(canvas, 3, 8, 12, 3, 21, 8, 3, 8);
                for (int x : new int[]{6, 12, 18}) line(canvas, x, 11, x, 18);
                line(canvas, 3, 21, 21, 21);
            }
            case "leaf" -> {
                line(canvas, 4, 20, 17, 7);
                canvas.drawArc(4, 3, 21, 20, 0, 270, false, pen);
                line(canvas, 21, 12, 21, 3, 12, 3);
            }
            case "star" -> line(canvas, 12, 3, 15, 9, 22, 10, 17, 15, 18, 22, 12, 18, 6, 22, 7, 15, 2, 10, 9, 9, 12, 3);
            case "tag" -> {
                line(canvas, 3, 3, 12, 3, 22, 13, 13, 22, 3, 12, 3, 3);
                canvas.drawCircle(8, 8, 1, pen);
            }
            case "calendar" -> {
                canvas.drawRoundRect(3, 5, 21, 21, 2, 2, pen);
                line(canvas, 7, 3, 7, 7);
                line(canvas, 17, 3, 17, 7);
                line(canvas, 3, 10, 21, 10);
            }
            case "cheque" -> {
                canvas.drawRoundRect(2, 5, 22, 19, 2, 2, pen);
                line(canvas, 5, 9, 11, 9);
                line(canvas, 5, 15, 11, 15);
                line(canvas, 14, 14, 16, 16, 20, 11);
            }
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
