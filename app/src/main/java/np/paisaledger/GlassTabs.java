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
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.HapticFeedbackConstants;
import android.view.ViewOutlineProvider;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.RequiresApi;

import java.util.function.IntConsumer;

@android.annotation.SuppressLint("ViewConstructor")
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
    private final Mark[] icons;
    private final TextView[] captions;
    private final int[] sourceLocation = new int[2];
    private final int[] glassLocation = new int[2];
    private final BackdropBlur blur;
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Shader specular;
    private Shader edge;
    private Shader selectionSheen;
    private View backdrop;
    private Bitmap sample;
    private boolean backdropDirty = true;
    private int selected;
    private float position;
    private float stretch;
    private ValueAnimator motion;
    private final IntConsumer onSelect;
    private final int touchSlop;
    private float downX;
    private float downY;
    private boolean scrubbing;

    GlassTabs(Context context, Appearance.Palette colors, int selected, IntConsumer select) {
        this(context, colors, LABELS, ICONS, selected, select);
    }

    GlassTabs(Context context, Appearance.Palette colors, String[] labels, int selected, IntConsumer select) {
        this(context, colors, labels, null, selected, select);
    }

    private GlassTabs(Context context, Appearance.Palette colors, String[] labels, String[] glyphs,
                      int selected, IntConsumer select) {
        super(context);
        this.colors = colors;
        boolean compact = glyphs == null;
        captions = new TextView[labels.length];
        icons = compact ? null : new Mark[labels.length];
        onSelect = select;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.selected = selected;
        position = selected;
        density = getResources().getDisplayMetrics().density;
        blur = !compact && Build.VERSION.SDK_INT >= 31 ? new BackdropBlur(dp(18)) : null;
        setOrientation(HORIZONTAL);
        setPadding(dp(5), dp(4), dp(5), dp(4));
        setWillNotDraw(false);
        if (!compact) setElevation(dp(10));
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), view.getHeight() / 2f);
            }
        });
        for (int i = 0; i < captions.length; i++) {
            int index = i;
            LinearLayout button = new LinearLayout(context);
            button.setOrientation(VERTICAL);
            button.setGravity(Gravity.CENTER);
            button.setFocusable(true);
            button.setContentDescription(labels[i]);
            button.setOnClickListener(view -> activate(index));
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(dp(26));
            button.setBackground(new RippleDrawable(ColorStateList.valueOf(alpha(colors.accent(), 40)), null, mask));

            if (!compact) {
                icons[i] = new Mark(context, glyphs[i], colors.muted());
                button.addView(icons[i], new LayoutParams(dp(22), dp(22)));
            }
            TextView caption = new TextView(context);
            caption.setText(labels[i]);
            caption.setTextSize(compact ? 14 : 11);
            caption.setGravity(Gravity.CENTER);
            caption.setSingleLine();
            caption.setIncludeFontPadding(false);
            caption.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams label = compact ? new LayoutParams(-1, -1) : new LayoutParams(-2, -2);
            if (compact) {
                caption.setPadding(dp(3), 0, dp(3), 0);
                caption.setEllipsize(TextUtils.TruncateAt.END);
                caption.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_SP);
            } else label.topMargin = dp(4);
            button.addView(caption, label);
            captions[i] = caption;
            addView(button, new LayoutParams(0, -1, 1f));
        }
        tintTabs();
    }

    private void activate(int index) {
        if (index == selected) return;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        onSelect.accept(index);
        if (selected != index) select(index);
    }

    private float mirrorPosition(float position) {
        return getLayoutDirection() == LAYOUT_DIRECTION_RTL ? captions.length - 1f - position : position;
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
        if (selected == index && Math.abs(position - index) < .001f) return;
        selected = index;
        if (motion != null) motion.cancel();
        stretch = 0;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            position = index;
            tintTabs();
            invalidate();
            return;
        }

        motion = ValueAnimator.ofFloat(position, index);
        motion.setDuration(380);
        // Damped response: continuous translation, a small elastic settle, no icon bounce.
        motion.setInterpolator(TabMotion::spring);
        motion.addUpdateListener(animation -> {
            position = (float) animation.getAnimatedValue();
            float pulse = (float) Math.sin(Math.PI * animation.getAnimatedFraction());
            stretch = dp(6) * pulse;
            tintTabs();
            invalidate();
        });
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                stretch = 0;
                invalidate();
            }
        });
        motion.start();
    }

    private void tintTabs() {
        for (int i = 0; i < captions.length; i++) {
            boolean active = i == selected;
            float emphasis = Math.max(0f, 1f - Math.abs(position - i));
            int color = blend(colors.muted(), colors.accent(), emphasis);
            getChildAt(i).setSelected(active);
            if (icons != null) icons[i].setColor(color);
            captions[i].setTextColor(color);
            captions[i].setTypeface(android.graphics.Typeface.create(
                active ? "sans-serif-medium" : "sans-serif", android.graphics.Typeface.NORMAL));
        }
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            scrubbing = false;
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE
                && Math.abs(event.getX() - downX) > touchSlop
                && Math.abs(event.getX() - downX) > Math.abs(event.getY() - downY)) {
            scrubbing = true;
            if (motion != null) motion.cancel();
            getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        return scrubbing;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!scrubbing) return super.onTouchEvent(event);
        float slot = (getWidth() - getPaddingLeft() - getPaddingRight()) / (float) captions.length;
        position = mirrorPosition(TabMotion.position(event.getX(), getPaddingLeft(), slot, captions.length));
        tintTabs();
        invalidate();
        if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            int target = event.getActionMasked() == MotionEvent.ACTION_CANCEL ? selected : Math.round(position);
            scrubbing = false;
            getParent().requestDisallowInterceptTouchEvent(false);
            if (target != selected) activate(target);
            else select(selected);
            performClick();
        }
        return true;
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        bounds.set(.5f, .5f, width - .5f, height - .5f);
        glassOutline.reset();
        glassOutline.addRoundRect(bounds, height / 2f, height / 2f, Path.Direction.CW);
        if (width == 0 || height == 0) return;
        specular = new LinearGradient(0, 0, width * .36f, height,
            new int[]{alpha(Color.WHITE, colors.isDark() ? 18 : 36),
                alpha(Color.WHITE, colors.isDark() ? 3 : 8), Color.TRANSPARENT},
            new float[]{0f, .44f, 1f}, Shader.TileMode.CLAMP);
        edge = new LinearGradient(0, 0, 0, height,
            new int[]{alpha(Color.WHITE, colors.isDark() ? 72 : 148), alpha(colors.border(), 84)},
            null, Shader.TileMode.CLAMP);
        selectionSheen = new LinearGradient(0, dp(5), 0, height - dp(5),
            alpha(Color.WHITE, colors.isDark() ? 22 : 48), alpha(colors.surface(), 8), Shader.TileMode.CLAMP);
        releaseSample();
        backdropDirty = true;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (getWidth() == 0 || getHeight() == 0) return;
        canvas.save();
        canvas.clipPath(glassOutline);
        // Never fill the dock opaquely: the live backdrop and the actual content below
        // remain visible through the thin material, including on the no-blur fallback.
        boolean blurred = Build.VERSION.SDK_INT >= 31 && drawBackdrop(canvas);

        paint.setColor(alpha(colors.surface(), blurred ? (colors.isDark() ? 88 : 62)
            : (colors.isDark() ? 208 : 192)));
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
        paint.setStrokeWidth(density * .75f);
        canvas.drawRoundRect(bounds, getHeight() / 2f, getHeight() / 2f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
    }

    private void drawHighlight(Canvas canvas) {
        float tabWidth = (getWidth() - getPaddingLeft() - getPaddingRight()) / (float) captions.length;
        float visualPosition = mirrorPosition(Math.max(0f, Math.min(captions.length - 1f, position)));
        float center = getPaddingLeft() + tabWidth * (visualPosition + .5f);
        float half = tabWidth / 2f - dp(4) + stretch / 2f;
        highlight.set(Math.max(dp(5), center - half), dp(5),
            Math.min(getWidth() - dp(5), center + half), getHeight() - dp(5));
        float radius = highlight.height() / 2f;
        paint.setColor(alpha(colors.tint(), colors.isDark() ? 140 : 118));
        canvas.drawRoundRect(highlight, radius, radius, paint);
        paint.setShader(selectionSheen);
        canvas.drawRoundRect(highlight, radius, radius, paint);
        paint.setShader(null);
        paint.setColor(alpha(Color.WHITE, colors.isDark() ? 48 : 100));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density * .65f);
        canvas.drawRoundRect(highlight, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    @RequiresApi(31)
    private boolean drawBackdrop(Canvas canvas) {
        if (blur == null || !canvas.isHardwareAccelerated() || backdrop == null) return false;

        int padding = dp(24);
        if (backdropDirty && backdrop.getWidth() > 0 && getWidth() > 0 && getHeight() > 0) {
            // Capture just the area behind the bar, at reduced resolution to limit redraw cost.
            if (sample == null) {
                sample = Bitmap.createBitmap(Math.max(1, (getWidth() + padding * 2) / 4),
                    Math.max(1, (getHeight() + padding * 2) / 4), Bitmap.Config.ARGB_8888);
            }
            Canvas snapshot = new Canvas(sample);
            snapshot.drawColor(colors.page());
            snapshot.scale((float) sample.getWidth() / (getWidth() + padding * 2),
                (float) sample.getHeight() / (getHeight() + padding * 2));
            backdrop.getLocationInWindow(sourceLocation);
            getLocationInWindow(glassLocation);
            snapshot.translate(padding + sourceLocation[0] - glassLocation[0],
                padding + sourceLocation[1] - glassLocation[1]);
            backdrop.draw(snapshot);
            blur.record(sample, getWidth(), getHeight(), padding, bitmapPaint);
            backdropDirty = false;
        }
        canvas.save();
        canvas.translate(-padding, -padding);
        blur.draw(canvas);
        canvas.restore();
        return blur.ready();
    }

    @Override protected void onDetachedFromWindow() {
        if (motion != null) motion.cancel();
        releaseSample();
        backdrop = null;
        if (Build.VERSION.SDK_INT >= 31 && blur != null) blur.clear();
        super.onDetachedFromWindow();
    }

    private void releaseSample() {
        // RenderNode may retain a recorded bitmap until the next frame; do not recycle it early.
        sample = null;
    }

    private static int blend(int from, int to, float amount) {
        return Color.rgb(Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * amount),
            Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * amount),
            Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * amount));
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

        void record(Bitmap sample, int width, int height, int padding, Paint bitmapPaint) {
            layer.setPosition(0, 0, width + padding * 2, height + padding * 2);
            Canvas drawing = layer.beginRecording();
            drawing.drawBitmap(sample, null, new RectF(0, 0, width + padding * 2, height + padding * 2), bitmapPaint);
            layer.endRecording();
        }

        void draw(Canvas canvas) {
            if (layer.hasDisplayList()) canvas.drawRenderNode(layer);
        }

        boolean ready() {
            return layer.hasDisplayList();
        }

        void clear() {
            layer.discardDisplayList();
        }
    }
}
