package io.github.rogerhunt.liquidglass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Horizontal segmented layout with a spring-driven sliding pill indicator.
 * Caches Paint and shaders to avoid allocations in onDraw.
 */
public final class SlidingPillLayout extends FrameLayout {
    public interface PillForeground { void setCoverage(float coverage); }
    public interface PillOnSelect { void onSelect(int index); }
    public interface PillOnPosition { void onPosition(float pos); }
    public interface Host {
        int accentColor();
        boolean isDark();
        int dp(float value);
    }

    private final Host host;
    private final int count;
    private final int padPx;
    private final int gapPx;
    private final int itemHeightPx;
    private final LinearLayout row;
    private final View indicator;
    private final Paint indicatorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lensStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF lensRect = new RectF();
    private LinearGradient lensBorderShader;
    private LinearGradient lensFillShader;
    private final android.graphics.Matrix lensMatrix =
            new android.graphics.Matrix();
    private boolean cachedLensDark = false;
    private boolean cachedLensFillDark = false;
    private float lensBoost = 0f;
    private final List<PillForeground> foregrounds =
            new ArrayList<PillForeground>();
    private final LiquidGlass.Spring spring;
    private IndicatorMath.IndicatorState state = IndicatorMath.IndicatorState.IDLE;
    private int selected;
    private PillOnSelect onSelect;
    private PillOnPosition onPosition;
    private boolean animating = false;
    public boolean hideIndicator = false;
    public boolean lensMode = false;
    private long lastFrameMs = 0L;
    private float downX = 0f;
    private float downY = 0f;

    public SlidingPillLayout(Context context, Host host, int count, int selected,
                      float startPos, int padDp, int gapDp, int itemHeightDp) {
        super(context);
        this.host = host;
        this.count = count;
        this.selected = selected;
        this.padPx = host.dp(padDp);
        this.gapPx = host.dp(gapDp);
        this.itemHeightPx = host.dp(itemHeightDp);
        float start = startPos >= 0f
                ? IndicatorMath.clampIndicatorPos(startPos, count)
                : selected;
        spring = new LiquidGlass.Spring(start,
                IndicatorMath.INDICATOR_STIFFNESS,
                IndicatorMath.INDICATOR_DAMPING);
        spring.setTarget(selected);
        indicator = new View(context) {
            @Override protected void onDraw(Canvas canvas) {
                if (hideIndicator) return;
                float[][] geo = itemGeometry();
                if (geo == null) return;
                float[] frame = IndicatorMath.indicatorFrame(
                        spring.value(), geo[0], geo[1]);
                float left = frame[0];
                float top = padPx;
                float right = frame[0] + frame[1];
                float bottom = top + itemHeightPx;
                float radius = itemHeightPx / 2f;
                if (lensMode) {
                    boolean dark = SlidingPillLayout.this.host.isDark();
                    // Smooth velocity-driven stretch (zero binary snap on start/stop).
                    float exX = SlidingPillLayout.this.host.dp(3.0f + 4.0f * lensBoost);
                    float exY = SlidingPillLayout.this.host.dp(2.5f + 2.5f * lensBoost);
                    float ll = left - exX;
                    float lt = top - exY;
                    float lr = right + exX;
                    float lb = bottom + exY;
                    float lh = Math.max(1f, lb - lt);
                    float lRad = lh / 2f;

                    // Soft elevated shadow under the convex lens
                    lensRect.set(ll, lt + SlidingPillLayout.this.host.dp(1.5f),
                            lr, lb + SlidingPillLayout.this.host.dp(1.5f));
                    indicatorPaint.setStyle(Paint.Style.FILL);
                    indicatorPaint.setShader(null);
                    indicatorPaint.setColor(dark
                            ? Color.argb(82, 0, 0, 0)
                            : Color.argb(26, 20, 32, 50));
                    canvas.drawRoundRect(lensRect, lRad, lRad, indicatorPaint);

                    // Smoked obsidian lens body in dark mode (soft graphite top lift
                    // into deep charcoal); clear neutral white glass in light mode.
                    // Unit-height shader transformed by Matrix = zero allocs/frame.
                    lensRect.set(ll, lt, lr, lb);
                    if (dark) {
                        if (lensFillShader == null || cachedLensFillDark != dark) {
                            lensFillShader = new LinearGradient(
                                    0, 0, 0, 1f,
                                    new int[]{
                                            Color.argb(150, 54, 57, 64),
                                            Color.argb(166, 28, 30, 35),
                                            Color.argb(180, 19, 21, 25)},
                                    new float[]{0f, 0.45f, 1f},
                                    Shader.TileMode.CLAMP);
                            cachedLensFillDark = dark;
                        }
                        lensMatrix.setScale(1f, lh);
                        lensMatrix.postTranslate(0f, lt);
                        lensFillShader.setLocalMatrix(lensMatrix);
                        indicatorPaint.setShader(lensFillShader);
                    } else {
                        indicatorPaint.setShader(null);
                        indicatorPaint.setColor(Color.argb(145, 255, 255, 255));
                    }
                    canvas.drawRoundRect(lensRect, lRad, lRad, indicatorPaint);
                    indicatorPaint.setShader(null);

                    // Restrained hairline border (unit-height shader + Matrix)
                    if (lensBorderShader == null || cachedLensDark != dark) {
                        int hiTop = dark ? Color.argb(58, 240, 244, 250)
                                : Color.argb(210, 255, 255, 255);
                        int mid = dark ? Color.argb(6, 255, 255, 255)
                                : Color.argb(45, 255, 255, 255);
                        int hiBot = dark ? Color.argb(34, 232, 236, 244)
                                : Color.argb(145, 255, 255, 255);
                        lensBorderShader = new LinearGradient(
                                0, 0, 0, 1f,
                                new int[]{hiTop, mid, hiBot},
                                new float[]{0f, 0.5f, 1f},
                                Shader.TileMode.CLAMP);
                        cachedLensDark = dark;
                    }
                    lensMatrix.setScale(1f, lh);
                    lensMatrix.postTranslate(0f, lt);
                    lensBorderShader.setLocalMatrix(lensMatrix);
                    lensStrokePaint.setStyle(Paint.Style.STROKE);
                    lensStrokePaint.setStrokeWidth(Math.max(
                            0.75f, SlidingPillLayout.this.host.dp(dark ? 0.55f : 0.7f)));
                    lensStrokePaint.setShader(lensBorderShader);
                    float inset = lensStrokePaint.getStrokeWidth() / 2f;
                    lensRect.set(ll + inset, lt + inset, lr - inset, lb - inset);
                    canvas.drawRoundRect(lensRect, lRad, lRad, lensStrokePaint);
                    lensStrokePaint.setShader(null);
                    return;
                }
                indicatorPaint.setStyle(Paint.Style.FILL);
                indicatorPaint.setShader(null);
                indicatorPaint.setColor(
                        SlidingPillLayout.this.host.accentColor());
                canvas.drawRoundRect(left, top, right, bottom,
                        radius, radius, indicatorPaint);
            }
        };
        indicator.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(indicator, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(padPx, padPx, padPx, padPx);
        addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public void setOnSelect(PillOnSelect listener) { onSelect = listener; }
    public void setOnPosition(PillOnPosition listener) { onPosition = listener; }

    public float[] indicatorFrameNow() {
        float[][] geo = itemGeometry();
        if (geo == null) return null;
        float[] f = IndicatorMath.indicatorFrame(spring.value(), geo[0], geo[1]);
        return new float[]{f[0], padPx, f[0] + f[1], padPx + itemHeightPx};
    }

    public float position() { return spring.value(); }
    public int selectedIndex() { return selected; }

    public void snapPosition(float pos) {
        animating = false;
        state = IndicatorMath.IndicatorState.IDLE;
        spring.snap(IndicatorMath.clampIndicatorPos(pos, count));
        applyPosition();
    }

    public void addItem(View item, PillForeground foreground) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, itemHeightPx, 1f);
        if (row.getChildCount() > 0) lp.leftMargin = gapPx;
        row.addView(item, lp);
        foregrounds.add(foreground);
        applyPosition();
    }

    private float[][] itemGeometry() {
        int n = row.getChildCount();
        if (n == 0 || getWidth() <= 0) return null;
        float[] centers = new float[n];
        float[] widths = new float[n];
        for (int i = 0; i < n; i++) {
            View child = row.getChildAt(i);
            if (child.getWidth() <= 0) return null;
            centers[i] = row.getLeft() + child.getLeft()
                    + child.getWidth() / 2f;
            widths[i] = child.getWidth();
        }
        return new float[][]{centers, widths};
    }

    private void applyPosition() {
        indicator.invalidate();
        float pos = spring.value();
        for (int i = 0; i < foregrounds.size(); i++) {
            float cov = IndicatorMath.indicatorCoverage(pos, i);
            foregrounds.get(i).setCoverage(cov);
            // Physical lens magnification as the glass pill passes over items.
            if (i < row.getChildCount()) {
                float s = lensMode ? (1f + 0.22f * cov) : 1f;
                View child = row.getChildAt(i);
                if (Math.abs(child.getScaleX() - s) > 0.001f) {
                    child.setScaleX(s);
                    child.setScaleY(s);
                }
            }
        }
        if (onPosition != null) onPosition.onPosition(pos);
    }

    public void animateTo(int index) {
        selected = index;
        state = IndicatorMath.indicatorStateAfter(state,
                IndicatorMath.IndicatorEvent.RETARGET);
        spring.setTarget(index);
        if (!MotionFx.enabled(getContext())) {
            spring.snap(index);
            state = IndicatorMath.IndicatorState.IDLE;
            applyPosition();
            return;
        }
        startLoop();
    }

    private void startLoop() {
        if (animating) return;
        animating = true;
        lastFrameMs = 0L;
        postOnAnimation(frameRunnable);
    }

    private final Runnable frameRunnable = new Runnable() {
        @Override public void run() {
            if (!animating) return;
            long now = SystemClock.uptimeMillis();
            float dt = lastFrameMs == 0L ? 0.016f
                    : (now - lastFrameMs) / 1000f;
            lastFrameMs = now;
            float scale = MotionFx.animatorScale(getContext());
            if (scale > 0f) dt /= scale;
            spring.step(dt);
            float targetBoost = Math.min(1f, Math.abs(spring.velocity()) / 5.5f);
            float alpha = Math.min(1f, dt * 14f);
            lensBoost += (targetBoost - lensBoost) * alpha;
            applyPosition();
            if ((spring.isSettled() && lensBoost < 0.01f)
                    || state != IndicatorMath.IndicatorState.SETTLING) {
                animating = false;
                lensBoost = 0f;
                if (state == IndicatorMath.IndicatorState.SETTLING) {
                    state = IndicatorMath.indicatorStateAfter(state,
                            IndicatorMath.IndicatorEvent.SETTLED);
                }
                applyPosition();
                return;
            }
            postOnAnimation(this);
        }
    };

    @Override
    protected void onDetachedFromWindow() {
        animating = false;
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (count <= 1) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                return false;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (Math.abs(dx) > host.dp(IndicatorMath.INDICATOR_DRAG_SLOP_DP)
                        && Math.abs(dx) > Math.abs(dy)) {
                    state = IndicatorMath.indicatorStateAfter(state,
                            IndicatorMath.IndicatorEvent.DRAG_START);
                    animating = false;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    dragTo(e.getX());
                    return true;
                }
                return false;
            }
            default:
                return false;
        }
    }

    private void dragTo(float x) {
        float[][] geo = itemGeometry();
        if (geo == null || geo[0].length < 2) return;
        float step = geo[0][1] - geo[0][0];
        float pos = IndicatorMath.indicatorMagnetic(
                IndicatorMath.indicatorDragPosition(x, geo[0][0], step, count),
                count);
        spring.snap(pos);
        applyPosition();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (state != IndicatorMath.IndicatorState.DRAGGING) {
            return super.onTouchEvent(e);
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                dragTo(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                int snap = IndicatorMath.indicatorSnap(spring.value(), count);
                state = IndicatorMath.indicatorStateAfter(state,
                        IndicatorMath.IndicatorEvent.RELEASE);
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                boolean changed = snap != selected;
                selected = snap;
                animateTo(snap);
                if (changed && onSelect != null) {
                    onSelect.onSelect(snap);
                }
                return true;
            }
            default:
                return true;
        }
    }
}
