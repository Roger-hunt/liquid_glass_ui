package io.github.rogerhunt.liquidglass;

/**
 * Pure-Java unit tests for LiquidGlass, Motion, and IndicatorMath.
 * Runs standalone with javac + java (zero external dependencies).
 */
public final class LiquidGlassTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(boolean cond, String msg) {
        if (cond) {
            passed++;
        } else {
            failed++;
            System.err.println("FAIL: " + msg);
        }
    }

    private static void checkNear(double actual, double expected, double eps, String msg) {
        check(Math.abs(actual - expected) <= eps,
                msg + " (expected " + expected + ", got " + actual + ")");
    }

    public static void main(String[] args) {
        testTiersAndMaterials();
        testKernelAndShaders();
        testSdfAndRefraction();
        testRimAndOpacity();
        testFrameGuard();
        testSpringAndElastic();
        testMotion();
        testIndicatorMath();

        System.out.println("Results: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    private static void testTiersAndMaterials() {
        check(LiquidGlass.isOpaqueByDefault(), "opaque by default");
        check(LiquidGlass.materialTier(LiquidGlass.MATERIAL_FULL, 33, 0, 120f)
                == LiquidGlass.TIER_REFRACTION, "API 33 full -> refraction");
        check(LiquidGlass.materialTier(LiquidGlass.MATERIAL_FULL, 32, 0, 120f)
                == LiquidGlass.TIER_LIGHT_BLUR, "API 32 full -> light blur");
        check(LiquidGlass.materialTier(LiquidGlass.MATERIAL_FULL, 30, 0, 60f)
                == LiquidGlass.TIER_TINT, "API 30 full -> tint");
        check(LiquidGlass.effectiveMaterial(LiquidGlass.MATERIAL_FULL, 1)
                == LiquidGlass.MATERIAL_SIMPLE, "guard steps full down to simple");
        check(LiquidGlass.effectiveMaterial(LiquidGlass.MATERIAL_SIMPLE, 1)
                == LiquidGlass.MATERIAL_SIMPLE, "guard never drops to opaque");
        check(LiquidGlass.forcedGlassTier(33, 0, false)
                == LiquidGlass.TIER_REFRACTION, "forced glass API 33 -> refraction");
        check(LiquidGlass.forcedGlassTier(33, 0, true)
                == LiquidGlass.TIER_TINT, "tripped forced glass -> tint");
        check(LiquidGlass.backdropAreaAllowed(360, 64), "normal capsule allowed");
        check(!LiquidGlass.backdropAreaAllowed(1200, 1800), "fullscreen rejected for per-frame cap");
        check(LiquidGlass.backdropTranslate(12f, 30f) == -18f, "backdrop translate math");
        check(LiquidGlass.windowDelta(100f, 40f) == 60f, "window delta math");
    }

    private static void testKernelAndShaders() {
        checkNear(LiquidGlass.blurKernelWeightSum(), 1.0, 1e-4, "5x5 binomial weights sum to 1");
        check(LiquidGlass.REFRACTION_SHADER.contains("uniform shader content;"), "refraction shader header");
        check(LiquidGlass.REFRACTION_SHADER.contains("uniform float2 lightDir;"), "refraction shader lightDir");
        check(LiquidGlass.REFRACTION_SHADER.contains("blurSample"), "refraction shader uses 5x5 blur helper");
        check(LiquidGlass.BLUR_SHADER.contains("uniform shader content;"), "blur shader header");
        check(!LiquidGlass.BLUR_SHADER.contains("refractPx"), "blur shader omits refraction");
    }

    private static void testSdfAndRefraction() {
        check(LiquidGlass.sdfRoundBox(50f, 25f, 100f, 50f, 20f) < 0f, "centre inside sdf");
        check(LiquidGlass.sdfRoundBox(0f, 25f, 100f, 50f, 20f) == 0f, "edge on sdf");
        check(LiquidGlass.sdfRoundBox(-5f, 25f, 100f, 50f, 20f) > 0f, "outside sdf");

        checkNear(LiquidGlass.slopeFor(0f, LiquidGlass.REFRACTION_FALLOFF), 1.0, 1e-4, "slope at rim = 1");
        checkNear(LiquidGlass.slopeFor(1f, LiquidGlass.REFRACTION_FALLOFF), 0.0, 1e-4, "slope at bevel end = 0");

        float[] dCenter = LiquidGlass.displacement(100f, 50f, 200f, 100f, 28f, 0f);
        checkNear(dCenter[0], 0.0, 1e-4, "zero x displacement at center");
        checkNear(dCenter[1], 0.0, 1e-4, "zero y displacement at center");

        float[] dLeft = LiquidGlass.displacement(1f, 50f, 200f, 100f, 28f, 0f);
        check(dLeft[0] > 0f, "inward x displacement at left rim");

        float[] nTop = LiquidGlass.analyticNormal(50f, 1f, 100f, 50f, 20f);
        checkNear(nTop[0], 0.0, 1e-4, "top normal x = 0");
        checkNear(nTop[1], -1.0, 1e-4, "top normal y = -1");

        check(LiquidGlass.dispersionScale(0, 1f) < 1f, "red channel less displaced");
        check(LiquidGlass.dispersionScale(1, 1f) == 1f, "green channel nominal");
        check(LiquidGlass.dispersionScale(2, 1f) > 1f, "blue channel more displaced");
    }

    private static void testRimAndOpacity() {
        checkNear(LiquidGlass.rimShortestArcDeg(350f, 10f), 20.0, 1e-4, "shortest arc wrap forward");
        checkNear(LiquidGlass.rimShortestArcDeg(10f, 350f), -20.0, 1e-4, "shortest arc wrap back");
        check(!LiquidGlass.rimRedrawNeeded(10.2f, 10f, 100L, 0L), "dead zone suppresses jitter");
        check(LiquidGlass.rimRedrawNeeded(11.0f, 10f, 100L, 0L), "beyond dead zone redraws");
        check(!LiquidGlass.rimRedrawNeeded(15.0f, 10f, 10L, 0L), "min interval throttles");
        float[] ld = LiquidGlass.rimLightDir(0f);
        checkNear(ld[0], 1.0, 1e-4, "lightDir cos(0)");
        checkNear(ld[1], 0.0, 1e-4, "lightDir sin(0)");

        check(LiquidGlass.normalizeGlassOpacity(5) == LiquidGlass.GLASS_OPACITY_MIN, "clamp opacity min");
        check(LiquidGlass.normalizeGlassOpacity(99) == LiquidGlass.GLASS_OPACITY_MAX, "clamp opacity max");
        checkNear(LiquidGlass.glassRefractionScale(0), 0.0, 1e-4, "refraction 0% -> 0.0x");
        checkNear(LiquidGlass.glassRefractionScale(50), 1.0, 1e-4, "refraction 50% -> 1.0x");
        checkNear(LiquidGlass.glassRefractionScale(100), 1.8, 1e-4, "refraction 100% -> 1.8x");
    }

    private static void testFrameGuard() {
        LiquidGlass.FrameGuard g = new LiquidGlass.FrameGuard();
        check(!LiquidGlass.FrameGuard.frameCountable(55.0, false), "spikes > 50ms ignored");
        check(!LiquidGlass.FrameGuard.frameCountable(12.0, true), "first draw ignored");
        check(!LiquidGlass.FrameGuard.isBadFrame(12.0, 8.33, 3.0), "vsync wait not GPU-bound");
        check(LiquidGlass.FrameGuard.isBadFrame(12.0, 8.33, 7.0), "missed deadline + GPU-bound is bad");

        // 59 healthy frames should never degrade
        boolean stepped = false;
        for (int i = 0; i < 60; i++) {
            stepped |= g.noteFrameMetrics(7.0, 8.33, 3.0, false, true, true);
        }
        check(!stepped && g.level() == 0, "healthy frames stay at level 0");

        // 21 bad frames out of 60 = 35% -> single step down
        for (int i = 0; i < 20; i++) {
            stepped |= g.noteFrameMetrics(12.0, 8.33, 8.0, false, true, true);
        }
        check(!stepped, "20/60 (33.3%) does not step down yet");
        stepped = g.noteFrameMetrics(12.0, 8.33, 8.0, false, true, true);
        check(stepped && g.level() == 1, "21/60 (35%) steps down once");

        // Further bad frames never exceed MAX_LEVEL
        boolean again = g.noteFrameMetrics(12.0, 8.33, 8.0, false, true, true);
        check(!again && g.level() == LiquidGlass.FrameGuard.MAX_LEVEL, "capped at MAX_LEVEL");
    }

    private static void testSpringAndElastic() {
        LiquidGlass.Spring s = new LiquidGlass.Spring(0f);
        s.setTarget(1f);
        for (int i = 0; i < 120; i++) s.step(0.016f);
        check(s.isSettled() && Math.abs(s.value() - 1f) < 0.01f, "spring converges to target");

        float peak = 0f;
        for (int i = 0; i <= 20; i++) {
            peak = Math.max(peak, LiquidGlass.glassElastic(i / 20f));
        }
        check(peak > 1.0f, "elastic bezier overshoots past 1.0");
        checkNear(LiquidGlass.glassElastic(0f), 0.0, 1e-4, "elastic(0) = 0");
        checkNear(LiquidGlass.glassElastic(1f), 1.0, 1e-4, "elastic(1) = 1");
        checkNear(LiquidGlass.expandScale(1f), 1.032, 1e-4, "expand scale at 1");
    }

    private static void testMotion() {
        check(Motion.clamp01(Float.NaN) == 0f, "clamp NaN -> 0");
        check(Motion.scaledDuration(200, 0f) == 0L, "system scale 0 -> instant");
        check(Motion.scaledDuration(200, 0.5f) == 100L, "system scale 0.5 -> 100ms");
        check(Motion.staggerDelay(10) == Motion.STAGGER_MAX_MS, "stagger delay capped");
        check(Motion.isSettled(1f, 0f, 1f, 1f), "identity transform settled");
    }

    private static void testIndicatorMath() {
        check(IndicatorMath.indicatorStateAfter(
                IndicatorMath.IndicatorState.IDLE,
                IndicatorMath.IndicatorEvent.DRAG_START)
                == IndicatorMath.IndicatorState.DRAGGING, "IDLE + DRAG_START -> DRAGGING");
        check(IndicatorMath.indicatorStateAfter(
                IndicatorMath.IndicatorState.DRAGGING,
                IndicatorMath.IndicatorEvent.RELEASE)
                == IndicatorMath.IndicatorState.SETTLING, "DRAGGING + RELEASE -> SETTLING");
        check(IndicatorMath.indicatorStateAfter(
                IndicatorMath.IndicatorState.SETTLING,
                IndicatorMath.IndicatorEvent.SETTLED)
                == IndicatorMath.IndicatorState.IDLE, "SETTLING + SETTLED -> IDLE");
        checkNear(IndicatorMath.indicatorCoverage(1f, 1), 1.0, 1e-4, "coverage centred = 1");
        checkNear(IndicatorMath.indicatorCoverage(1f, 0), 0.0, 1e-4, "coverage adjacent = 0");
        check(IndicatorMath.indicatorMagnetic(1.1f, 3) < 1.1f, "magnet pulls toward nearest item");
        checkNear(IndicatorMath.indicatorMagnetic(1.4f, 3), 1.4, 1e-4, "outside magnet radius = 1:1");
        float[] frame = IndicatorMath.indicatorFrame(0.5f, new float[]{50f, 150f}, new float[]{80f, 120f});
        checkNear(frame[0], 50.0, 1e-4, "interpolated frame left");
        checkNear(frame[1], 100.0, 1e-4, "interpolated frame width");
    }
}
