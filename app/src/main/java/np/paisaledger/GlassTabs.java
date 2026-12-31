package np.paisaledger;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.RequiresApi;

import java.util.function.IntConsumer;

final class GlassTabs extends LinearLayout {
    static final int HEIGHT = 62;
    static final int BOTTOM_MARGIN = 12;
    private static final String[] LABELS = {"Home", "Activity", "Insights", "Bank QR"};
    private static final String[] ICONS = {"home", "activity", "insights", "qr"};

    private final Appearance.Palette colors;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF bounds = new RectF();
    private final RectF highlight = new RectF();
    private final Path glassOutline = new Path();
    private final float density;
    private final Mark[] icons = new Mark[LABELS.length];
    private final TextView[] captions = new TextView[LABELS.length];
    private final int[] sourceLocation = new int[2];
    private final int[] glassLocation = new int[2];
    private final BackdropBlur blur;
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Shader specular;
    private Shader edge;
    private View backdrop;
    private Bitmap sample;
    private boolean backdropDirty = true;
    private int selected;
    private float position;
    private float stretch;
    private ValueAnimator motion;

    GlassTabs(Context context, Appearance.Palette colors, int selected, IntConsumer select) {
        super(context);
        this.colors = colors;
        this.selected = selected;
        position = selected;
        density = getResources().getDisplayMetrics().density;
        blur = Build.VERSION.SDK_INT >= 31 ? new BackdropBlur(dp(14)) : null;
        setOrientation(HORIZONTAL);
        setPadding(dp(5), dp(4), dp(5), dp(4));
        setWillNotDraw(false);
        setElevation(dp(8));
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), view.getHeight() / 2f);
            }
        });
        for (int i = 0; i < LABELS.length; i++) {
            int index = i;
            LinearLayout button = new LinearLayout(context);
            button.setOrientation(VERTICAL);
            button.setGravity(Gravity.CENTER);
            button.setFocusable(true);
            button.setContentDescription(LABELS[i]);
            button.setOnClickListener(view -> select.accept(index));
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(dp(26));
            button.setBackground(new RippleDrawable(ColorStateList.valueOf(alpha(colors.accent(), 40)), null, mask));

            icons[i] = new Mark(context, ICONS[i], colors.muted());
            button.addView(icons[i], new LayoutParams(dp(22), dp(22)));
            TextView caption = new TextView(context);
            caption.setText(LABELS[i]);
            caption.setTextSize(11);
            caption.setGravity(Gravity.CENTER);
            caption.setSingleLine();
            caption.setIncludeFontPadding(false);
            caption.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams label = new LayoutParams(-2, -2);
            label.topMargin = dp(4);
            button.addView(caption, label);
            captions[i] = caption;
            addView(button, new LayoutParams(0, -1, 1f));
        }
        tintTabs();
    }

    void setBackdrop(View source) {
        backdrop = source;
        invalidateBackdrop();
    }

    void invalidateBackdrop() {
        backdropDirty = true;
        postInvalidateOnAnimation();
    }

    void select(int index) {
        if (selected == index) return;
        int previous = selected;
        selected = index;
        tintTabs();
        if (motion != null) motion.cancel();
        stretch = 0;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            position = index;
            invalidate();
            return;
        }

        motion = ValueAnimator.ofFloat(position, index);
        motion.setDuration(340);
        motion.setInterpolator(new PathInterpolator(.22f, .72f, .23f, 1f));
        motion.addUpdateListener(animation -> {
            position = (float) animation.getAnimatedValue();
            float pulse = (float) Math.sin(Math.PI * animation.getAnimatedFraction());
            stretch = dp(10) * pulse;
            invalidate();
        });
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                stretch = 0;
                invalidate();
            }
        });
        motion.start();

        icons[previous].animate().cancel();
        icons[previous].animate().scaleX(1f).scaleY(1f).translationY(0).setDuration(180).start();
        icons[index].animate().cancel();
        icons[index].setScaleX(.82f);
        icons[index].setScaleY(.82f);
        icons[index].setTranslationY(dp(4));
        icons[index].animate().scaleX(1f).scaleY(1f).translationY(0).setDuration(310)
            .setInterpolator(new PathInterpolator(.2f, .85f, .25f, 1.18f)).start();
    }

    private void tintTabs() {
        for (int i = 0; i < LABELS.length; i++) {
            boolean active = i == selected;
            int color = active ? colors.accent() : colors.muted();
            getChildAt(i).setSelected(active);
            icons[i].setColor(color);
            captions[i].setTextColor(color);
            captions[i].setTypeface(android.graphics.Typeface.create(
                active ? "sans-serif-medium" : "sans-serif", android.graphics.Typeface.NORMAL));
        }
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        bounds.set(.5f, .5f, width - .5f, height - .5f);
        glassOutline.reset();
        glassOutline.addRoundRect(bounds, height / 2f, height / 2f, Path.Direction.CW);
        if (width == 0 || height == 0) return;
        specular = new LinearGradient(0, 0, width * .36f, height,
            new int[]{alpha(Color.WHITE, 44), alpha(Color.WHITE, 10), Color.TRANSPARENT},
            new float[]{0f, .44f, 1f}, Shader.TileMode.CLAMP);
        edge = new LinearGradient(0, 0, 0, height,
            new int[]{alpha(Color.WHITE, 150), alpha(colors.border(), 240)},
            null, Shader.TileMode.CLAMP);
        sample = null;
        backdropDirty = true;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (getWidth() == 0 || getHeight() == 0) return;
        canvas.save();
        canvas.clipPath(glassOutline);
        canvas.drawColor(colors.page());
        if (Build.VERSION.SDK_INT >= 31) drawBackdrop(canvas);

        paint.setColor(alpha(colors.surface(), 186));
        canvas.drawRoundRect(bounds, getHeight() / 2f, getHeight() / 2f, paint);
        paint.setShader(specular);
        paint.setAlpha(255);
        canvas.drawRoundRect(bounds, getHeight() / 2f, getHeight() / 2f, paint);
        paint.setShader(null);
        drawHighlight(canvas);
        canvas.restore();

        paint.setShader(edge);
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        canvas.drawRoundRect(bounds, getHeight() / 2f, getHeight() / 2f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
    }

    private void drawHighlight(Canvas canvas) {
        float tabWidth = (getWidth() - getPaddingLeft() - getPaddingRight()) / (float) LABELS.length;
        float center = getPaddingLeft() + tabWidth * (position + .5f);
        float half = tabWidth / 2f - dp(4) + stretch / 2f;
        highlight.set(center - half, dp(6), center + half, getHeight() - dp(6));
        float radius = highlight.height() / 2f;
        paint.setColor(alpha(colors.tint(), 232));
        canvas.drawRoundRect(highlight, radius, radius, paint);
        paint.setColor(alpha(colors.accent(), 62));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        canvas.drawRoundRect(highlight, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    @RequiresApi(31)
    private void drawBackdrop(Canvas canvas) {
        if (blur == null || !canvas.isHardwareAccelerated() || backdrop == null) return;

        if (backdropDirty && backdrop.getWidth() > 0) {
            // Capture just the area behind the bar, at reduced resolution to limit redraw cost.
            if (sample == null) {
                sample = Bitmap.createBitmap(Math.max(1, getWidth() / 4),
                    Math.max(1, getHeight() / 4), Bitmap.Config.ARGB_8888);
            }
            Canvas snapshot = new Canvas(sample);
            snapshot.drawColor(colors.page());
            snapshot.scale((float) sample.getWidth() / getWidth(), (float) sample.getHeight() / getHeight());
            backdrop.getLocationInWindow(sourceLocation);
            getLocationInWindow(glassLocation);
            snapshot.translate(sourceLocation[0] - glassLocation[0], sourceLocation[1] - glassLocation[1]);
            backdrop.draw(snapshot);
            blur.record(sample, bounds, getWidth(), getHeight(), bitmapPaint);
            backdropDirty = false;
        }
        blur.draw(canvas);
    }

    @Override protected void onDetachedFromWindow() {
        if (motion != null) motion.cancel();
        super.onDetachedFromWindow();
    }

    private int dp(float value) {
        return Math.round(value * density);
    }

    private static int alpha(int color, int opacity) {
        return (color & 0x00ffffff) | (opacity << 24);
    }

    @RequiresApi(31)
    private static final class BackdropBlur {
        private final RenderNode layer = new RenderNode("KhataSnap glass backdrop");

        BackdropBlur(float radius) {
            layer.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
        }

        void record(Bitmap sample, RectF bounds, int width, int height, Paint bitmapPaint) {
            layer.setPosition(0, 0, width, height);
            Canvas drawing = layer.beginRecording();
            drawing.drawBitmap(sample, null, bounds, bitmapPaint);
            layer.endRecording();
        }

        void draw(Canvas canvas) {
            if (layer.hasDisplayList()) canvas.drawRenderNode(layer);
        }
    }
}
