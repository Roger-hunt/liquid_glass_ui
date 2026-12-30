package io.github.rogerhunt.liquidglass;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.CompoundButton;

/**
 * Apple Liquid Glass inspired toggle switch: rounded capsule track
 * with accent active fill and a translucent pill-lens thumb edged
 * with a fine ice-blue/white refractive border.
 */
public final class GlassSwitch extends View {
    public interface OnCheckedChangeListener {
        void onCheckedChanged(boolean checked);
    }

    private boolean checked;
    private float thumbPos; // 0 = off, 1 = on
    private int accentColor = Color.rgb(180, 125, 36);
    private boolean dark = false;
    private ValueAnimator anim;
    private CompoundButton.OnCheckedChangeListener compatListener;

    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final RectF thumbRect = new RectF();
    private LinearGradient thumbBorderShader;
    private float cachedThumbH = -1f;
    private boolean cachedDark = false;

    public GlassSwitch(Context context) {
        super(context);
        this.density = context.getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(true);
        setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                toggle();
            }
        });
    }

    private float dp(float v) {
        return v * density;
    }

    public void setStyle(int accentColor, boolean dark) {
        this.accentColor = accentColor;
        this.dark = dark;
        invalidate();
    }

    public void setChecked(boolean checked) {
        setChecked(checked, false);
    }

    public void setChecked(boolean checked, boolean animate) {
        if (this.checked == checked && anim == null) {
            thumbPos = checked ? 1f : 0f;
            invalidate();
            return;
        }
        this.checked = checked;
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        float target = checked ? 1f : 0f;
        if (!animate || !MotionFx.enabled(getContext())) {
            thumbPos = target;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(thumbPos, target);
        anim.setDuration(MotionFx.duration(getContext(), 200L));
        anim.setInterpolator(new DecelerateInterpolator(1.6f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                thumbPos = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.start();
    }

    public boolean isChecked() {
        return checked;
    }

    public void toggle() {
        setChecked(!checked, true);
        if (compatListener != null) {
            compatListener.onCheckedChanged(null, checked);
        }
    }

    public void setOnCheckedChangeListener(
            CompoundButton.OnCheckedChangeListener listener) {
        this.compatListener = listener;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = Math.round(dp(54));
        int h = Math.round(dp(32));
        setMeasuredDimension(
                resolveSize(w, widthMeasureSpec),
                resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float trackW = dp(50f);
        float trackH = dp(28f);
        float tx = (w - trackW) / 2f;
        float ty = (h - trackH) / 2f;
        float tr = trackH / 2f;

        // 1. Track color blended off -> accent
        int offColor = dark
                ? Color.argb(90, 255, 255, 255)
                : Color.argb(56, 70, 82, 102);
        int onColor = accentColor;
        int trackColor = Color.argb(
                Math.round(Color.alpha(offColor)
                        + (Color.alpha(onColor) - Color.alpha(offColor)) * thumbPos),
                Math.round(Color.red(offColor)
                        + (Color.red(onColor) - Color.red(offColor)) * thumbPos),
                Math.round(Color.green(offColor)
                        + (Color.green(onColor) - Color.green(offColor)) * thumbPos),
                Math.round(Color.blue(offColor)
                        + (Color.blue(onColor) - Color.blue(offColor)) * thumbPos));
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(trackColor);
        trackRect.set(tx, ty, tx + trackW, ty + trackH);
        canvas.drawRoundRect(trackRect, tr, tr, paint);

        // Water-drop capsule lens protruding slightly above/below track
        float thumbW = dp(32f);
        float thumbH = dp(26f);
        float pad = dp(2f);
        float travel = trackW - thumbW - pad * 2f;
        float left = tx + pad + travel * thumbPos;
        float top = (h - thumbH) / 2f;
        float lr = thumbH / 2f;

        // Soft contact shadow
        thumbRect.set(left, top + dp(1.5f), left + thumbW, top + thumbH + dp(1.5f));
        paint.setColor(dark ? Color.argb(72, 0, 0, 0) : Color.argb(28, 20, 35, 55));
        canvas.drawRoundRect(thumbRect, lr, lr, paint);

        // Smoked obsidian glass thumb fill in dark mode; crystal white in light.
        thumbRect.set(left, top, left + thumbW, top + thumbH);
        paint.setColor(dark
                ? Color.argb(176, 36, 39, 45)
                : Color.argb(128, 255, 255, 255));
        canvas.drawRoundRect(thumbRect, lr, lr, paint);

        // Unified restrained neutral hairline border matching dark-glass reference
        if (thumbBorderShader == null
                || Math.abs(cachedThumbH - thumbH) > 0.5f
                || cachedDark != dark) {
            int hiTop = dark ? Color.argb(58, 240, 244, 250)
                    : Color.argb(160, 255, 255, 255);
            int mid = dark ? Color.argb(6, 255, 255, 255)
                    : Color.argb(22, 255, 255, 255);
            int hiBot = dark ? Color.argb(34, 232, 236, 244)
                    : Color.argb(110, 255, 255, 255);
            thumbBorderShader = new LinearGradient(
                    0, thumbRect.top, thumbRect.width() * 0.6f, thumbRect.bottom,
                    new int[]{hiTop, mid, hiBot},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP);
            cachedThumbH = thumbH;
            cachedDark = dark;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(0.75f, dp(dark ? 0.55f : 0.65f)));
        paint.setShader(thumbBorderShader);
        float inset = paint.getStrokeWidth() / 2f;
        thumbRect.inset(inset, inset);
        canvas.drawRoundRect(thumbRect, lr, lr, paint);
        paint.setShader(null);
    }
}
