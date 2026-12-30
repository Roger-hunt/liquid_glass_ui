package io.github.rogerhunt.liquidglass;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Rim highlight layer for liquid-glass components:
 * wrist-flow dual-lobe sweep stroke + top sheen + fingertip
 * radial spotlight. All shaders/matrices are cached outside
 * onDraw() to avoid per-frame allocations during tilt/scroll.
 */
public final class GlassRimHighlightView extends View {
    public interface Host {
        boolean isDark();
        int accentColor();
        float rimAngleDeg();
        float dp(float value);
    }

    private final Host host;
    private final float radiusDp;
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rimRect = new RectF();
    private final Matrix rimMatrix = new Matrix();

    private SweepGradient sweepShader;
    private RadialGradient touchShader;
    private boolean cachedDark;
    private int cachedAccent;
    private int cachedW = -1;
    private int cachedH = -1;

    private float cx = 0f, cy = 0f;
    private float touchX = 0f, touchY = 0f;
    private float touchAlpha = 0f;
    private ValueAnimator touchAnimator;

    public GlassRimHighlightView(Context context, Host host, float radiusDp) {
        super(context);
        this.host = host;
        this.radiusDp = radiusDp;
        setClickable(false);
        setFocusable(false);
        setWillNotDraw(false);
        setLayerType(View.LAYER_TYPE_NONE, null);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(Math.max(0.85f, host.dp(0.6f)));
        setVisibility(View.GONE);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cachedW = w;
        cachedH = h;
        cx = w / 2f;
        cy = h / 2f;
        float inset = rimPaint.getStrokeWidth() / 2f;
        rimRect.set(inset, inset, Math.max(inset, w - inset),
                Math.max(inset, h - inset));
        rebuildShaders(w, h, host.isDark(), host.accentColor());
    }

    private static int blendArgb(int a, int b, float t, int alpha) {
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(alpha, r, g, bl);
    }

    private void rebuildShaders(int w, int h, boolean dark, int accent) {
        if (w <= 0 || h <= 0) {
            sweepShader = null;
            return;
        }
        cachedDark = dark;
        cachedAccent = accent;
        if (dark) {
            // Restrained neutral dark-glass rim: whisper-thin cool silver-white
            // specular lobes with no accent bleed and no harsh bright edge.
            int peak = Color.argb(115, 245, 247, 252);
            int shoulder = Color.argb(58, 228, 232, 240);
            int tail = Color.argb(12, 210, 216, 226);
            int counter = Color.argb(72, 235, 238, 245);
            sweepShader = new SweepGradient(
                    cx, cy,
                    new int[]{
                            peak, shoulder, tail,
                            0x00FFFFFF, counter, tail,
                            0x00FFFFFF, shoulder, peak},
                    new float[]{0f, 0.09f, 0.21f, 0.36f,
                            0.5f, 0.64f, 0.79f, 0.91f, 1f});
            touchShader = new RadialGradient(
                    0f, 0f, Math.max(1f, host.dp(64)),
                    new int[]{Color.argb(140, 240, 244, 250), 0x00FFFFFF},
                    new float[]{0f, 1f},
                    Shader.TileMode.CLAMP);
        } else {
            int shoulder = blendArgb(Color.WHITE, accent, 0.35f, 225);
            int tail = blendArgb(Color.WHITE, accent, 0.25f, 55);
            int counter = blendArgb(Color.WHITE, accent, 0.20f, 185);
            sweepShader = new SweepGradient(
                    cx, cy,
                    new int[]{
                            0xFFFFFFFF, shoulder, tail,
                            0x00FFFFFF, counter, tail,
                            0x00FFFFFF, shoulder, 0xFFFFFFFF},
                    new float[]{0f, 0.09f, 0.21f, 0.36f,
                            0.5f, 0.64f, 0.79f, 0.91f, 1f});
            touchShader = new RadialGradient(
                    0f, 0f, Math.max(1f, host.dp(64)),
                    new int[]{blendArgb(Color.WHITE, accent, 0.20f, 224), 0x00FFFFFF},
                    new float[]{0f, 1f},
                    Shader.TileMode.CLAMP);
        }
    }

    public void touchDown(float x, float y) {
        touchX = x;
        touchY = y;
        animateTouchAlpha(1f, 70);
    }

    public void touchMove(float x, float y) {
        touchX = x;
        touchY = y;
        if (touchAlpha > 0.01f) invalidate();
    }

    public void touchUp() {
        animateTouchAlpha(0f, 220);
    }

    private void animateTouchAlpha(float target, long durationMs) {
        if (touchAnimator != null) touchAnimator.cancel();
        if (!MotionFx.enabled(getContext())) {
            touchAlpha = target;
            invalidate();
            return;
        }
        final float from = touchAlpha;
        touchAnimator = ValueAnimator.ofFloat(from, target);
        touchAnimator.setDuration(MotionFx.duration(getContext(), durationMs));
        touchAnimator.setInterpolator(new DecelerateInterpolator());
        touchAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                touchAlpha = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        touchAnimator.start();
    }

    public void stopTouch() {
        if (touchAnimator != null) touchAnimator.cancel();
        touchAlpha = 0f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        boolean dark = host.isDark();
        int accent = host.accentColor();
        if (sweepShader == null
                || cachedDark != dark || cachedAccent != accent
                || cachedW != w || cachedH != h) {
            cachedW = w;
            cachedH = h;
            cx = w / 2f;
            cy = h / 2f;
            rebuildShaders(w, h, dark, accent);
            if (sweepShader == null) return;
        }
        float r = Math.min(host.dp(radiusDp), h / 2f);
        float coreW = rimPaint.getStrokeWidth();

        // 1. Subtle contrast base edge (very restrained in dark mode).
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setShader(null);
        rimPaint.setStrokeWidth(Math.max(0.75f, host.dp(0.5f)));
        rimPaint.setColor(dark
                ? Color.argb(28, 255, 255, 255)
                : Color.argb(72, 130, 145, 165));
        canvas.drawRoundRect(rimRect, r, r, rimPaint);

        // 2. Restrained dual-lobe sweep: gentle soft glow + thin neutral hairline.
        rimMatrix.setRotate(host.rimAngleDeg(), cx, cy);
        sweepShader.setLocalMatrix(rimMatrix);
        rimPaint.setShader(sweepShader);
        rimPaint.setStrokeWidth(coreW * (dark ? 1.6f : 2.0f));
        rimPaint.setAlpha(dark ? 26 : 55);
        canvas.drawRoundRect(rimRect, r, r, rimPaint);
        rimPaint.setStrokeWidth(coreW);
        rimPaint.setAlpha(dark ? 195 : 255);
        canvas.drawRoundRect(rimRect, r, r, rimPaint);

        // 3. Fingertip radial spotlight (no pseudo-3D top sheen band).
        if (touchAlpha > 0.01f && touchShader != null) {
            rimMatrix.setTranslate(touchX, touchY);
            touchShader.setLocalMatrix(rimMatrix);
            rimPaint.setShader(touchShader);
            rimPaint.setStrokeWidth(coreW * 2.2f);
            rimPaint.setAlpha(Math.round(
                    Math.max(0f, Math.min(1f, touchAlpha)) * 255f));
            canvas.drawRoundRect(rimRect, r, r, rimPaint);
            rimPaint.setStrokeWidth(coreW);
        }

        rimPaint.setShader(null);
        rimPaint.setAlpha(255);
    }
}
