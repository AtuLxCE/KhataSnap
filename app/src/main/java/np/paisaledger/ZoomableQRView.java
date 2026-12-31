package np.paisaledger;

import android.content.Context;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/**
 * Fullscreen QR preview with pinch-to-zoom, double-tap zoom and panning.
 * Bitmap filtering is disabled so QR modules stay sharp when scaled.
 */
final class ZoomableQRView extends ImageView {
    private final Matrix matrix = new Matrix();
    private final Matrix baseMatrix = new Matrix();
    private final RectF imageBounds = new RectF();
    private final float[] values = new float[9];
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    private float baseScale = 1f;
    private float minScale = 1f;
    private float maxScale = 1f;
    private boolean ready;
    private ValueAnimator zoomMotion;

    ZoomableQRView(Context context) {
        super(context);
        setScaleType(ScaleType.MATRIX);
        setCropToPadding(true);
        setBackgroundColor(Color.WHITE);
        setContentDescription("Payment QR code. Pinch or double-tap to zoom.");
        scaleDetector = new ScaleGestureDetector(context,
            new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    zoom(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                    return true;
                }
            });
        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) {
                if (zoomMotion != null) zoomMotion.cancel();
                return true;
            }

            @Override public boolean onScroll(MotionEvent start, MotionEvent current, float dx, float dy) {
                if (scaleDetector.isInProgress()) return false;
                matrix.postTranslate(-dx, -dy);
                clampTranslation();
                setImageMatrix(matrix);
                return true;
            }

            @Override public boolean onDoubleTap(MotionEvent event) {
                if (!ready) return false;
                matrix.getValues(values);
                float current = values[Matrix.MSCALE_X];
                float target = current > baseScale * 1.5f ? baseScale
                    : Math.min(maxScale, baseScale * 2.5f);
                if (!ValueAnimator.areAnimatorsEnabled()) {
                    zoom(target / current, event.getX(), event.getY());
                    return true;
                }
                zoomMotion = ValueAnimator.ofFloat(current, target);
                float focusX = event.getX();
                float focusY = event.getY();
                zoomMotion.setDuration(220);
                zoomMotion.addUpdateListener(animation -> {
                    matrix.getValues(values);
                    zoom((float) animation.getAnimatedValue() / values[Matrix.MSCALE_X],
                        focusX, focusY);
                });
                zoomMotion.start();
                return true;
            }
        });
    }

    @Override public void setImageBitmap(Bitmap bitmap) {
        super.setImageBitmap(bitmap);
        Drawable drawable = getDrawable();
        if (drawable instanceof BitmapDrawable) {
            BitmapDrawable bitmapDrawable = (BitmapDrawable) drawable;
            bitmapDrawable.setFilterBitmap(false);
            bitmapDrawable.setAntiAlias(false);
            bitmapDrawable.setDither(false);
        }
        ready = false;
        configureBase();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (zoomMotion != null) zoomMotion.cancel();
        configureBase();
    }

    private void configureBase() {
        Drawable drawable = getDrawable();
        int width = getWidth();
        int height = getHeight();
        if (drawable == null || width <= 0 || height <= 0) return;
        int imageWidth = drawable.getIntrinsicWidth();
        int imageHeight = drawable.getIntrinsicHeight();
        if (imageWidth <= 0 || imageHeight <= 0) return;

        float padding = 16f * getResources().getDisplayMetrics().density;
        float availableWidth = Math.max(1f, width - padding * 2);
        float availableHeight = Math.max(1f, height - padding * 2);
        baseScale = Math.min(availableWidth / imageWidth, availableHeight / imageHeight);
        minScale = baseScale;
        maxScale = baseScale * 5f;

        baseMatrix.reset();
        baseMatrix.postScale(baseScale, baseScale);
        baseMatrix.postTranslate((width - imageWidth * baseScale) / 2f,
            (height - imageHeight * baseScale) / 2f);
        matrix.set(baseMatrix);
        setImageMatrix(matrix);
        ready = true;
    }

    private void zoom(float factor, float focusX, float focusY) {
        if (!ready) return;
        matrix.getValues(values);
        float current = values[Matrix.MSCALE_X];
        if (current <= 0f) return;
        float target = Math.max(minScale, Math.min(maxScale, current * factor));
        float applied = target / current;
        matrix.postScale(applied, applied, focusX, focusY);
        clampTranslation();
        setImageMatrix(matrix);
    }

    private void clampTranslation() {
        Drawable drawable = getDrawable();
        if (drawable == null) return;
        int width = getWidth();
        int height = getHeight();
        int imageWidth = drawable.getIntrinsicWidth();
        int imageHeight = drawable.getIntrinsicHeight();
        if (width <= 0 || height <= 0 || imageWidth <= 0 || imageHeight <= 0) return;

        imageBounds.set(0, 0, imageWidth, imageHeight);
        matrix.mapRect(imageBounds);
        float dx = 0f;
        float dy = 0f;
        if (imageBounds.width() <= width) {
            dx = (width - imageBounds.width()) / 2f - imageBounds.left;
        } else if (imageBounds.left > 0f) {
            dx = -imageBounds.left;
        } else if (imageBounds.right < width) {
            dx = width - imageBounds.right;
        }
        if (imageBounds.height() <= height) {
            dy = (height - imageBounds.height()) / 2f - imageBounds.top;
        } else if (imageBounds.top > 0f) {
            dy = -imageBounds.top;
        } else if (imageBounds.bottom < height) {
            dy = height - imageBounds.bottom;
        }
        if (dx != 0f || dy != 0f) matrix.postTranslate(dx, dy);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_UP) performClick();
        return true;
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    @Override protected void onDraw(Canvas canvas) {
        // ImageView's MATRIX mode can draw beyond its measured area when zoomed.
        // Keep the white gutter and the controls outside the image viewport intact.
        int saved = canvas.save();
        float gutter = 12f * getResources().getDisplayMetrics().density;
        canvas.clipRect(gutter, gutter, Math.max(gutter, getWidth() - gutter),
            Math.max(gutter, getHeight() - gutter));
        super.onDraw(canvas);
        canvas.restoreToCount(saved);
    }

    @Override protected void onDetachedFromWindow() {
        if (zoomMotion != null) zoomMotion.cancel();
        super.onDetachedFromWindow();
    }
}
