package io.github.rogerhunt.liquidglass;

/**
 * Pure math and state machine for a spring-driven sliding pill indicator
 * (no Android dependencies, unit-tested).
 */
public final class IndicatorMath {
    private IndicatorMath() {}

    /** Indicator spring: slightly underdamped, restrained overshoot. */
    public static final float INDICATOR_STIFFNESS = 420f;
    public static final float INDICATOR_DAMPING = 32f;
    /** Horizontal travel (dp) before a touch becomes an indicator drag. */
    public static final int INDICATOR_DRAG_SLOP_DP = 8;

    /** Drag detent radius (item units) for magnetic snapping. */
    public static final float INDICATOR_MAGNET_RADIUS = 0.22f;
    /** Fraction of the remaining distance the magnet eats. */
    public static final float INDICATOR_MAGNET_PULL = 0.55f;

    public enum IndicatorState { IDLE, DRAGGING, SETTLING }
    public enum IndicatorEvent { DRAG_START, RELEASE, SETTLED, RETARGET }

    /**
     * Indicator state machine. Dragging always wins (interrupts a settle);
     * release settles; retarget mid-settle keeps settling with velocity
     * preserved by the spring; settled lands idle.
     */
    public static IndicatorState indicatorStateAfter(
            IndicatorState state, IndicatorEvent event) {
        if (state == null) state = IndicatorState.IDLE;
        if (event == null) return state;
        switch (event) {
            case DRAG_START:
                return IndicatorState.DRAGGING;
            case RELEASE:
                return state == IndicatorState.DRAGGING
                        ? IndicatorState.SETTLING : state;
            case RETARGET:
                return state == IndicatorState.DRAGGING
                        ? IndicatorState.DRAGGING
                        : IndicatorState.SETTLING;
            case SETTLED:
                return state == IndicatorState.SETTLING
                        ? IndicatorState.IDLE : state;
            default:
                return state;
        }
    }

    /** Clamp an indicator position to the item range. */
    public static float clampIndicatorPos(float pos, int count) {
        if (count <= 1 || Float.isNaN(pos)) return 0f;
        return Math.max(0f, Math.min(count - 1f, pos));
    }

    /** How much the capsule covers an item: 1 centred, 0 one away. */
    public static float indicatorCoverage(float pos, int index) {
        return Motion.clamp01(1f - Math.abs(pos - index));
    }

    /** Nearest item a released indicator snaps to. */
    public static int indicatorSnap(float pos, int count) {
        if (count <= 1) return 0;
        return Math.max(0, Math.min(count - 1,
                Math.round(clampIndicatorPos(pos, count))));
    }

    /**
     * Finger x to indicator position: linear between item centres,
     * clamped at both ends so the capsule never leaves the track.
     */
    public static float indicatorDragPosition(float xPx,
                                              float firstCenterPx,
                                              float stepPx, int count) {
        if (count <= 1 || stepPx <= 0f) return 0f;
        return clampIndicatorPos((xPx - firstCenterPx) / stepPx, count);
    }

    /**
     * Magnetic detent while dragging: within the radius of an item centre
     * the capsule is pulled toward that item instead of floating freely;
     * outside the radius it follows the finger 1:1.
     */
    public static float indicatorMagnetic(float pos, int count) {
        float p = clampIndicatorPos(pos, count);
        float nearest = Math.round(p);
        float dist = nearest - p;
        if (Math.abs(dist) >= INDICATOR_MAGNET_RADIUS) return p;
        return p + dist * INDICATOR_MAGNET_PULL;
    }

    /**
     * Indicator left/width for a fractional position: centre and width both
     * interpolate between neighbouring items, so the capsule stretches
     * smoothly when item widths differ. Returns {leftPx, widthPx}.
     */
    public static float[] indicatorFrame(float pos, float[] centersPx,
                                         float[] widthsPx) {
        int n = Math.min(centersPx.length, widthsPx.length);
        if (n == 0) return new float[]{0f, 0f};
        if (n == 1) {
            return new float[]{centersPx[0] - widthsPx[0] / 2f,
                    widthsPx[0]};
        }
        float p = Math.max(-0.5f, Math.min(n - 0.5f, pos));
        int i = (int) Math.floor(p);
        if (i < 0) i = 0;
        if (i > n - 2) i = n - 2;
        float t = p - i;
        float center = centersPx[i] + (centersPx[i + 1] - centersPx[i]) * t;
        float width = widthsPx[i] + (widthsPx[i + 1] - widthsPx[i]) * t;
        return new float[]{center - width / 2f, width};
    }
}
