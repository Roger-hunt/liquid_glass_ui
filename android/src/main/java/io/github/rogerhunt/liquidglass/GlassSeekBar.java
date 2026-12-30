package io.github.rogerhunt.liquidglass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/**
 * Apple Liquid Glass inspired seek bar: thin rounded track with
 * accent progress fill and a translucent capsule-lens thumb edged
 * with a fine ice-blue/white refractive border.
 */
public final class GlassSeekBar extends View {
    public interface OnChangeListener {
        void onChanged(int progress, boolean fromUser);
    }

    public interface TrackingListener {
        void onStartTracking();
        void onStopTracking(int progress);
    }

    private int max = 100;
    private int progress = 0;
    private int accentColor = Color.rgb(180, 125, 36);
    private boolean dark = false;
    private boolean compact = false;
    private boolean dragging = false;
    private OnChangeListener listener;
    private TrackingListener trackingListener;

    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final RectF thumbRect = new RectF();
    private LinearGradient thumbBorderShader;
    private float cachedThumbH = -1f;
    private boolean cachedDark = false;

    public GlassSeekBar(Context context) {
        super(context);
        this.density = context.getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(true);
    }

    private float dp(float v) {
        return v * density;
    }

    public void setStyle(int accentColor, boolean dark) {
        this.accentColor = accentColor;
        this.dark = dark;
        cachedThumbH = -1f;
        invalidate();
    }

    public void setCompact(boolean compact) {
        if (this.compact != compact) {
            this.compact = compact;
            cachedThumbH = -1f;
            requestLayout();
            invalidate();
        }
    }

    public void setMax(int max) {
        this.max = Math.max(0, max);
        this.progress = Math.max(0, Math.min(this.max, this.progress));
        invalidate();
    }

    public int getProgress() {
        return progress;
    }

    public void setProgress(int progress) {
        int next = Math.max(0, Math.min(max, progress));
        if (this.progress != next) {
            this.progress = next;
            invalidate();
        }
    }

    public void setOnChangeListener(OnChangeListener listener) {
        this.listener = listener;
    }

    public void setTrackingListener(TrackingListener trackingListener) {
        this.trackingListener = trackingListener;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int h = Math.round(dp(compact ? 40 : 44));
        int w = resolveSize(Math.round(dp(200)), widthMeasureSpec);
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec));
    }

    private float fraction() {
        return max <= 0 ? 0f : (float) progress / (float) max;
    }

    private void updateFromX(float x) {
        if (max <= 0) return;
        float thumbW = dp(compact ? 30f : 42f);
        float pad = thumbW / 2f + dp(2);
        float usable = Math.max(1f, getWidth() - pad * 2f);
        float f = Math.max(0f, Math.min(1f, (x - pad) / usable));
        int next = Math.round(f * max);
        if (next != progress) {
            progress = next;
            invalidate();
            if (listener != null) listener.onChanged(progress, true);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (trackingListener != null) {
                    trackingListener.onStartTracking();
                }
                updateFromX(event.getX());
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    updateFromX(event.getX());
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    if (trackingListener != null) {
                        trackingListener.onStopTracking(progress);
                    }
                    invalidate();
                    return true;
                }
                break;
            default:
                break;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cy = h / 2f;
        float trackH = dp(compact ? 4.5f : 6f);
        float baseThumbW = dp(compact ? 30f : 42f);
        float baseThumbH = dp(compact ? 21f : 28f);
        float scale = dragging ? 1.08f : 1.0f;
        float thumbW = baseThumbW * scale;
        float thumbH = baseThumbH * scale;
        float pad = baseThumbW / 2f + dp(2f);
        float usable = Math.max(1f, w - pad * 2f);
        float cx = pad + usable * fraction();

        // 1. Background track
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(dark
                ? Color.argb(65, 255, 255, 255)
                : Color.argb(42, 60, 72, 92));
        trackRect.set(pad - dp(6), cy - trackH / 2f,
                w - pad + dp(6), cy + trackH / 2f);
        canvas.drawRoundRect(trackRect, trackH / 2f, trackH / 2f, paint);

        // 2. Accent active track
        paint.setColor(accentColor);
        trackRect.set(pad - dp(6), cy - trackH / 2f,
                Math.max(pad - dp(6) + trackH, cx), cy + trackH / 2f);
        canvas.drawRoundRect(trackRect, trackH / 2f, trackH / 2f, paint);

        // 3. Soft shadow behind lens thumb
        float tr = thumbH / 2f;
        thumbRect.set(cx - thumbW / 2f, cy - thumbH / 2f + dp(1.2f),
                cx + thumbW / 2f, cy + thumbH / 2f + dp(1.2f));
        paint.setColor(dark ? Color.argb(55, 0, 0, 0) : Color.argb(24, 20, 35, 55));
        canvas.drawRoundRect(thumbRect, tr, tr, paint);

        // 4. Smoked obsidian glass thumb fill in dark mode; crystal white in light.
        thumbRect.set(cx - thumbW / 2f, cy - thumbH / 2f,
                cx + thumbW / 2f, cy + thumbH / 2f);
        paint.setColor(dark
                ? Color.argb(dragging ? 156 : 176, 36, 39, 45)
                : Color.argb(dragging ? 105 : 138, 255, 255, 255));
        canvas.drawRoundRect(thumbRect, tr, tr, paint);

        // 5. Unified restrained neutral hairline border in dark mode (no accent bleed)
        if (thumbBorderShader == null
                || Math.abs(cachedThumbH - thumbH) > 0.5f
                || cachedDark != dark) {
            int hiTop = dark ? Color.argb(58, 240, 244, 250)
                    : Color.argb(245,
                            Math.round(255 + (Color.red(accentColor) - 255) * 0.25f),
                            Math.round(255 + (Color.green(accentColor) - 255) * 0.25f),
                            Math.round(255 + (Color.blue(accentColor) - 255) * 0.25f));
            int mid = dark ? Color.argb(6, 255, 255, 255)
                    : Color.argb(120,
                            Math.round(205 + (Color.red(accentColor) - 205) * 0.32f),
                            Math.round(215 + (Color.green(accentColor) - 215) * 0.32f),
                            Math.round(228 + (Color.blue(accentColor) - 228) * 0.32f));
            int hiBot = dark ? Color.argb(34, 232, 236, 244)
                    : Color.argb(205,
                            Math.round(235 + (Color.red(accentColor) - 235) * 0.28f),
                            Math.round(240 + (Color.green(accentColor) - 240) * 0.28f),
                            Math.round(248 + (Color.blue(accentColor) - 248) * 0.28f));
            thumbBorderShader = new LinearGradient(
                    0, thumbRect.top, 0, thumbRect.bottom,
                    new int[]{hiTop, mid, hiBot},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP);
            cachedThumbH = thumbH;
            cachedDark = dark;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(0.75f, dp(dark ? 0.55f : 1.0f)));
        paint.setShader(thumbBorderShader);
        float inset = paint.getStrokeWidth() / 2f;
        thumbRect.inset(inset, inset);
        canvas.drawRoundRect(thumbRect, tr, tr, paint);
        paint.setShader(null);
    }
}
