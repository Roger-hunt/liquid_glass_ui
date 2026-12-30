package io.github.rogerhunt.liquidglass;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.ScrollView;

/**
 * ScrollView with damped overscroll bounce at clamped edges.
 * Disables native stretch EdgeEffect to prevent double ghosting.
 */
public class BounceScrollView extends ScrollView {
    public boolean bottomBounceEnabled = true;
    private boolean bouncedThisFling = false;
    private ValueAnimator bounceAnimator;
    private final float density;

    public BounceScrollView(Context context) {
        super(context);
        this.density = context.getResources().getDisplayMetrics().density;
        setOverScrollMode(OVER_SCROLL_NEVER);
    }

    private int dpPx(float v) {
        return Math.round(v * density);
    }

    @Override
    protected boolean overScrollBy(int deltaX, int deltaY,
            int scrollX, int scrollY, int scrollRangeX,
            int scrollRangeY, int maxOverScrollX,
            int maxOverScrollY, boolean isTouchEvent) {
        boolean result = super.overScrollBy(deltaX, deltaY,
                scrollX, scrollY, scrollRangeX, scrollRangeY,
                maxOverScrollX, maxOverScrollY, isTouchEvent);
        boolean hitBottom = deltaY > 0 && scrollY >= scrollRangeY;
        if (result && !isTouchEvent && deltaY != 0
                && !bouncedThisFling
                && !(hitBottom && !bottomBounceEnabled)
                && (bounceAnimator == null || !bounceAnimator.isRunning())
                && MotionFx.enabled(getContext())) {
            bouncedThisFling = true;
            final View child = getChildAt(0);
            if (child != null) {
                float nudge = Math.max(-dpPx(36),
                        Math.min(dpPx(36), -deltaY * 0.35f));
                child.setTranslationY(nudge);
                bounceAnimator = ValueAnimator.ofFloat(nudge, 0f);
                bounceAnimator.setDuration(
                        MotionFx.duration(getContext(), 320));
                bounceAnimator.setInterpolator(new DecelerateInterpolator(2f));
                bounceAnimator.addUpdateListener(
                        new ValueAnimator.AnimatorUpdateListener() {
                            @Override public void onAnimationUpdate(
                                    ValueAnimator a) {
                                child.setTranslationY(
                                        (Float) a.getAnimatedValue());
                            }
                        });
                bounceAnimator.addListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator a) {
                        child.setTranslationY(0f);
                    }
                    @Override public void onAnimationCancel(Animator a) {
                        child.setTranslationY(0f);
                    }
                });
                bounceAnimator.start();
            }
        }
        return result;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            bouncedThisFling = false;
            if (bounceAnimator != null) {
                bounceAnimator.cancel();
            }
            View child = getChildAt(0);
            if (child != null) child.setTranslationY(0f);
        }
        return super.dispatchTouchEvent(ev);
    }
}
