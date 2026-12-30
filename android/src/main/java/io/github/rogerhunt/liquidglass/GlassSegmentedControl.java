package io.github.rogerhunt.liquidglass;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Liquid-glass sliding segmented capsule control for settings and tabbed controls.
 *
 * Renders a pill track with a smooth sliding active capsule. Supports
 * both the standard accent active pill and the translucent neutral
 * glass-lens mode (aligned with SlidingPillLayout / Dock).
 */
public final class GlassSegmentedControl extends LinearLayout {
    public interface OnSelectListener {
        void onSelected(int index);
    }

    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pillRect = new RectF();
    private final List<TextView> itemViews = new ArrayList<TextView>();

    private int selectedIndex = 0;
    private float animPos = 0f;
    private ValueAnimator animator;
    private OnSelectListener listener;

    private int accentColor = Color.rgb(180, 125, 36);
    private int accentTextColor = Color.WHITE;
    private int textColor = Color.BLACK;
    private int mutedColor = Color.GRAY;
    private int surface2Color = Color.LTGRAY;
    private int strokeColor = Color.GRAY;
    private boolean dark = false;
    private boolean glassMaterial = true;
    private boolean lensMode = false;
    private float textSp = 13.5f;

    public GlassSegmentedControl(Context context) {
        super(context);
        this.density = context.getResources().getDisplayMetrics().density;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setWillNotDraw(false);
        int pad = Math.round(dp(3));
        setPadding(pad, pad, pad, pad);
    }

    private float dp(float v) {
        return v * density;
    }

    public void setStyle(int accentColor, int accentTextColor, int textColor,
                  int mutedColor, int surface2Color, int strokeColor,
                  boolean dark, boolean glassMaterial, boolean lensMode) {
        this.accentColor = accentColor;
        this.accentTextColor = accentTextColor;
        this.textColor = textColor;
        this.mutedColor = mutedColor;
        this.surface2Color = surface2Color;
        this.strokeColor = strokeColor;
        this.dark = dark;
        this.glassMaterial = glassMaterial;
        this.lensMode = lensMode;
        applyTrackBackground();
        updateItemColors();
        invalidate();
    }

    public void setTextSizeSp(float sp) {
        this.textSp = sp;
        for (int i = 0; i < itemViews.size(); i++) {
            itemViews.get(i).setTextSize(sp);
        }
    }

    public void setItems(String[] labels) {
        removeAllViews();
        itemViews.clear();
        if (labels == null) return;
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView tv = new TextView(getContext());
            tv.setText(labels[i]);
            tv.setTextSize(textSp);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setIncludeFontPadding(false);
            tv.setPadding(Math.round(dp(6)), 0, Math.round(dp(6)), 0);
            tv.setContentDescription(labels[i]);
            tv.setClickable(true);
            tv.setFocusable(true);
            tv.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    setSelectedIndex(idx, true);
                    if (listener != null) {
                        listener.onSelected(idx);
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Math.round(dp(38)), 1f);
            addView(tv, lp);
            itemViews.add(tv);
        }
        selectedIndex = Math.max(0, Math.min(selectedIndex, Math.max(0, labels.length - 1)));
        animPos = selectedIndex;
        applyTrackBackground();
        updateItemColors();
        invalidate();
    }

    public void setSelectedIndex(int index, boolean animate) {
        if (itemViews.isEmpty()) return;
        int next = Math.max(0, Math.min(index, itemViews.size() - 1));
        selectedIndex = next;
        updateItemColors();
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        float target = next;
        if (!animate || !MotionFx.enabled(getContext())
                || Math.abs(animPos - target) < 0.001f) {
            animPos = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(animPos, target);
        animator.setDuration(MotionFx.duration(getContext(), 240L));
        animator.setInterpolator(new DecelerateInterpolator(1.8f));
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                animPos = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    public void setOnSelectListener(OnSelectListener listener) {
        this.listener = listener;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        int minH = Math.round(dp(44));
        if (getMeasuredHeight() < minH) {
            setMeasuredDimension(getMeasuredWidth(), minH);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    private void applyTrackBackground() {
        GradientDrawable track = new GradientDrawable();
        track.setCornerRadius(dp(999f));
        if (!glassMaterial) {
            track.setColor(surface2Color);
            track.setStroke(Math.max(1, Math.round(dp(0.8f))), strokeColor);
        } else if (dark) {
            track.setColor(Color.argb(30, 255, 255, 255));
            track.setStroke(Math.max(1, Math.round(dp(0.6f))),
                    Color.argb(40, 255, 255, 255));
        } else {
            track.setColor(Color.argb(18, 20, 28, 42));
            track.setStroke(Math.max(1, Math.round(dp(0.7f))),
                    Color.argb(26, 20, 28, 42));
        }
        setBackground(track);
    }

    private void updateItemColors() {
        for (int i = 0; i < itemViews.size(); i++) {
            TextView tv = itemViews.get(i);
            boolean on = i == selectedIndex;
            tv.setSelected(on);
            if (on) {
                tv.setTextColor(lensMode ? accentColor : accentTextColor);
                tv.setTypeface(Typeface.DEFAULT_BOLD);
            } else {
                tv.setTextColor(mutedColor);
                tv.setTypeface(Typeface.DEFAULT);
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int count = itemViews.size();
        if (count > 0 && getWidth() > 0 && getHeight() > 0) {
            float innerL = getPaddingLeft();
            float innerT = getPaddingTop();
            float innerW = Math.max(0f, getWidth() - getPaddingLeft() - getPaddingRight());
            float innerH = Math.max(0f, getHeight() - getPaddingTop() - getPaddingBottom());
            float segW = innerW / count;
            float left = innerL + animPos * segW;
            float right = left + segW;
            float r = innerH / 2f;
            pillRect.set(left, innerT, right, innerT + innerH);

            paint.setShader(null);
            if (lensMode && glassMaterial) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(dark
                        ? Color.argb(48, 255, 255, 255)
                        : Color.argb(190, 255, 255, 255));
                canvas.drawRoundRect(pillRect, r, r, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, dp(dark ? 0.6f : 0.8f)));
                paint.setColor(dark
                        ? Color.argb(66, 240, 244, 250)
                        : Color.argb(180, 255, 255, 255));
                float inset = paint.getStrokeWidth() / 2f;
                pillRect.inset(inset, inset);
                canvas.drawRoundRect(pillRect, r, r, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(accentColor);
                canvas.drawRoundRect(pillRect, r, r, paint);
            }
        }
        super.onDraw(canvas);
    }
}
