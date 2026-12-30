package io.github.rogerhunt.liquidglass;

/**
 * Pure motion math for liquid-glass micro-animations (no Android dependencies,
 * unit-tested). Durations stay quiet and snappy, easing is a natural
 * decelerate, and every helper clamps its inputs so stray values can never
 * leave a view invisible or a zoom animation out of range.
 */
public final class Motion {
    private Motion() {}

    public static final long SCREEN_MS = 150;
    public static final long ITEM_MS = 140;
    public static final long FADE_MS = 120;
    public static final long PRESS_MS = 130;
    public static final long CONTROLS_MS = 140;
    public static final long ZOOM_MS = 180;
    public static final long PROGRESS_MS = 120;
    public static final long DIALOG_MS = 140;
    /** Liquid-glass elastic transition duration. */
    public static final long GLASS_MS = 220;
    public static final long BREATH_MS = 1500;

    /** Motion ceilings: nothing exceeds these. */
    public static final long MAX_DURATION_MS = 220;
    public static final float MAX_RISE_DP = 6f;
    public static final float MIN_PRESS_SCALE = 0.99f;
    /** Enter fade starts here, never from transparent (no black frame). */
    public static final float ENTER_FROM_ALPHA = 0.96f;
    public static final float ITEM_FROM_ALPHA = 0.85f;

    /** Per-item stagger step and cap so long lists never crawl in. */
    public static final long STAGGER_STEP_MS = 18;
    public static final long STAGGER_MAX_MS = 90;

    /** How far (dp) entering content rises from. */
    public static final float RISE_DP = 6f;
    public static final float ITEM_RISE_DP = 4f;

    /**
     * Deterministic settled state: every enter/fade/stagger animation lands
     * exactly here on end AND on cancel, so no view is left translucent or
     * offset as a ghost layer.
     */
    public static final float SETTLED_ALPHA = 1f;
    public static final float SETTLED_TRANSLATION_DP = 0f;
    public static final float SETTLED_SCALE = 1f;

    /** True when a view transform is exactly the settled identity. */
    public static boolean isSettled(float alpha, float translationY,
                                    float scaleX, float scaleY) {
        return alpha == SETTLED_ALPHA && translationY == 0f
                && scaleX == SETTLED_SCALE && scaleY == SETTLED_SCALE;
    }

    /** Subtle press feedback scale for non-GlassBar controls. */
    public static final float PRESS_SCALE = 0.994f;
    public static final float DIALOG_FROM_SCALE = 0.985f;

    public static float clamp01(float t) {
        if (Float.isNaN(t) || t < 0f) return 0f;
        return Math.min(t, 1f);
    }

    /** Cubic decelerate: fast start, gentle landing. easeOut(0)=0, (1)=1. */
    public static float easeOutCubic(float t) {
        float u = 1f - clamp01(t);
        return 1f - u * u * u;
    }

    /** Cubic ease-in-out where both ends feel soft. */
    public static float easeInOutCubic(float t) {
        float x = clamp01(t);
        if (x < 0.5f) return 4f * x * x * x;
        float u = -2f * x + 2f;
        return 1f - (u * u * u) / 2f;
    }

    public static float lerp(float from, float to, float fraction) {
        return from + (to - from) * clamp01(fraction);
    }

    /** Stagger delay for the item at {@code index}, capped. */
    public static long staggerDelay(int index) {
        if (index <= 0) return 0;
        return Math.min(index * STAGGER_STEP_MS, STAGGER_MAX_MS);
    }

    /**
     * Duration honoring the system animator duration scale. A scale of 0
     * (animations off in developer/accessibility settings) returns 0.
     * Negative/NaN scales fall back to the base duration.
     */
    public static long scaledDuration(long baseMs, float animatorScale) {
        if (baseMs <= 0) return 0;
        if (Float.isNaN(animatorScale) || animatorScale < 0f) return baseMs;
        if (animatorScale == 0f) return 0;
        return Math.max(1L, Math.round(baseMs * animatorScale));
    }

    /** Progress as a 0..1 fraction. */
    public static float progressFraction(int currentStep, int totalSteps) {
        if (totalSteps <= 0) return 0f;
        return clamp01((float) Math.max(0, currentStep) / (float) totalSteps);
    }

    /** Interpolated zoom value between start/end (eased). */
    public static float zoomAt(float startZoom, float endZoom, float fraction) {
        return lerp(startZoom, endZoom, easeInOutCubic(fraction));
    }

    /** Interpolated translation between start/end (eased). */
    public static float translationAt(float start, float end, float fraction) {
        return lerp(start, end, easeInOutCubic(fraction));
    }

    /**
     * Breathing alpha for loading placeholders: a slow sine between
     * {@code min} and 1 as {@code phase} goes 0..1 over one cycle.
     */
    public static float breathAlpha(float phase, float min) {
        float lo = clamp01(min);
        double s = Math.sin(clamp01(phase) * Math.PI * 2.0 - Math.PI / 2.0);
        return (float) (lo + (1f - lo) * (0.5 + 0.5 * s));
    }
}
