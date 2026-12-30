package io.github.rogerhunt.liquidglass;

/**
 * Pure liquid-glass math (no Android dependencies).
 *
 * Lens model aligned with the open-source QWEA0/
 * Liquid-Glass-Android (MIT) parameter model instead of the
 * earlier home-grown field: refractionHeight is the rim
 * displacement in px, bevelWidth the edge thickness band,
 * falloff an inverse-power profile slope = ((1+4t)^-p - 5^-p)
 * / (1 - 5^-p) with t = distance-inside/bevel (1 at the rim,
 * 0 at the band end), sampling points move INWARD along the
 * SDF normal (refractDir = -1, iOS-style edge compression
 * ring), and dispersion scales the same offset per channel
 * (R x (1-d*slope), B x (1+d*slope), d ~ 0.10). No noise
 * wobble: the earlier low-frequency displacement stacked on
 * top of the SDF term tore the backdrop.
 *
 * Dynamic background: content lives
 * in a BackdropSourceLayout that single-pass records itself
 * into a shared RenderNode; onDescendantInvalidated propagates
 * every deep scroll/image/animation invalidation to the glass
 * bars, which only re-record three instructions referencing
 * that node. The old sibling.draw(rc) + isDirty() polling lost
 * the sibling's own scroll offset (frozen backdrop) and never
 * fired under hardware acceleration. Default material is
 * opaque solid with zero sampling; transparency only exists
 * after the user explicitly picks an experimental material.
 */
public final class LiquidGlass {
    private LiquidGlass() {}

    // ---------------- tiers ----------------

    /** Tint + inner highlight only; no backdrop sampling at all. */
    public static final int TIER_TINT = 0;
    /** Light (3px-equivalent) backdrop blur, no displacement. */
    public static final int TIER_LIGHT_BLUR = 1;
    /** AGSL SDF-edge refraction + low-frequency displacement. */
    public static final int TIER_REFRACTION = 2;

    // ---------------- material levels (user-facing) ----------------

    /** Compatible: opaque solid material (default), no sampling. */
    public static final int MATERIAL_COMPAT = 0;
    /** Simplified: recorded backdrop + blur + static highlight. */
    public static final int MATERIAL_SIMPLE = 1;
    /** Full: refraction + dispersion + dynamic light (experimental). */
    public static final int MATERIAL_FULL = 2;
    public static final String[] MATERIAL_LABELS =
            {"Opaque", "Simple", "Full (Experimental)"};
    /** Default dark scrim RGB/alpha used by forced-dark GlassBar instances. */
    public static final int DARK_SCRIM_RGB = 0x090C11;
    public static final float DARK_SCRIM_ALPHA = 0.62f;

    /** Default is opaque solid: zero sampling, zero translucency. */
    public static final int MATERIAL_DEFAULT = MATERIAL_COMPAT;
    /** Glass area cap: sampling is local, never whole-screen. */
    public static final int MAX_GLASS_WIDTH_DP = 720;
    public static final int MAX_GLASS_HEIGHT_DP = 160;

    public static int normalizeMaterial(int material) {
        return Math.max(MATERIAL_COMPAT,
                Math.min(MATERIAL_FULL, material));
    }

    /** Surface alpha for a material: default opaque, glass translucent. */
    public static int surfaceAlpha(int material) {
        return normalizeMaterial(material) == MATERIAL_COMPAT ? 255 : 176;
    }

    public static boolean isOpaqueByDefault() {
        return MATERIAL_DEFAULT == MATERIAL_COMPAT
                && surfaceAlpha(MATERIAL_DEFAULT) == 255;
    }

    /**
     * Home header floats (sticky glass over scrolling
     * content) only on a liquid-glass material; the
     * opaque material restores the in-flow header
     *.
     */
    public static boolean homeHeaderFloating(int material) {
        return normalizeMaterial(material) != MATERIAL_COMPAT;
    }

    public static String materialLabel(int material) {
        return MATERIAL_LABELS[normalizeMaterial(material)];
    }

    /** Whether a glass element is small enough to sample behind. */
    public static boolean backdropAreaAllowed(int widthDp, int heightDp) {
        return widthDp > 0 && heightDp > 0
                && widthDp <= MAX_GLASS_WIDTH_DP
                && heightDp <= MAX_GLASS_HEIGHT_DP;
    }

    /** Frame budget for a refresh rate; 120Hz is 8.33ms. */
    public static double frameBudgetMs(float refreshHz) {
        float hz = refreshHz > 20f && refreshHz < 400f ? refreshHz : 60f;
        return 1000.0 / hz;
    }

    /**
     * Slow-frame threshold for the FrameMetrics guard:
     * 1.5x the frame budget -- about 12.5ms at 120Hz, 25ms at
     * 60Hz. TOTAL_DURATION includes vsync wait and decode
     * spikes, so the old 10ms/1.2x line counted healthy
     * scrolling frames as slow and degraded a fluid UI.
     */
    public static double slowFrameThresholdMs(float refreshHz) {
        return frameBudgetMs(refreshHz) * 1.5;
    }

    /**
     * Effective material after the guard step-down: at most one
     * step per session, and an experimental choice never drops
     * below simple -- the guard lowers the effect tier only, it
     * never rewrites the user's stored material to opaque.
     */
    public static int effectiveMaterial(int material, int perfLevel) {
        int m = normalizeMaterial(material);
        int step = Math.max(0, Math.min(FrameGuard.MAX_LEVEL, perfLevel));
        if (m == MATERIAL_COMPAT) return MATERIAL_COMPAT;
        return Math.max(MATERIAL_SIMPLE, m - step);
    }

    /**
     * Effective tier from the chosen material, platform, guard
     * step-down level and refresh rate. Full needs API 33 for
     * AGSL refraction; simple needs API 31 for RenderEffect blur;
     * anything else lands on compatible tint. Each guard level
     * steps one material down.
     */
    public static int materialTier(int material, int sdkInt,
                                   int perfLevel, float refreshHz) {
        int m = effectiveMaterial(material, perfLevel);
        if (m >= MATERIAL_FULL && sdkInt >= REFRACTION_MIN_SDK) {
            return TIER_REFRACTION;
        }
        if (m >= MATERIAL_SIMPLE && sdkInt >= LIGHT_BLUR_MIN_SDK) {
            return TIER_LIGHT_BLUR;
        }
        return TIER_TINT;
    }

    /**
     * Forced-glass tier:
     * these two always sample the backdrop -- refraction on
     * API 33+, blur on 31-32 -- even when the unified material
     * switch sits on opaque, which otherwise painted them as
     * solid beige blocks. The perf guard still steps the
     * effect down and a tripped guard falls back to tint.
     */
    public static int forcedGlassTier(int sdkInt, int perfLevel,
                                      boolean guardTripped) {
        if (guardTripped) return TIER_TINT;
        int level = Math.max(0, Math.min(2, perfLevel));
        if (sdkInt >= REFRACTION_MIN_SDK && level == 0) {
            return TIER_REFRACTION;
        }
        if (sdkInt >= LIGHT_BLUR_MIN_SDK && level <= 1) {
            return TIER_LIGHT_BLUR;
        }
        return TIER_TINT;
    }

    /**
     * Pseudo-liquid-glass tint from the appearance base
     * colour: the fixed home search/site glass
     * derives its tint from the theme background instead of
     * a fixed white/beige, so it reads as the same material
     * as the page in every accent/base combination. Light
     * bases lift toward white; dark bases lift only a
     * whisper (a white wash over dark chrome reads grey).
     * Returns packed ARGB; alpha is the tint strength.
     */
    public static int pseudoGlassTintArgb(int baseRgb,
                                          boolean dark) {
        int rgb = dark ? mixRgb(baseRgb, 0xFFFFFF, 0.10f)
                : mixRgb(baseRgb, 0xFFFFFF, 0.45f);
        int alpha = dark ? 82 : 71;
        return (alpha << 24) | rgb;
    }

    /** Fallback gradient stops from the base colour. */
    public static int pseudoGlassTopRgb(int baseRgb,
                                        boolean dark) {
        return dark ? mixRgb(baseRgb, 0xFFFFFF, 0.16f)
                : mixRgb(baseRgb, 0xFFFFFF, 0.62f);
    }

    public static int pseudoGlassBaseRgb(int baseRgb,
                                         boolean dark) {
        return dark ? mixRgb(baseRgb, 0xFFFFFF, 0.06f)
                : mixRgb(baseRgb, 0xFFFFFF, 0.34f);
    }

    /**
     * Opaque-material gradient stops: derived
     * from the interface base colour like the pseudo
     * glass, so a blue theme gets a blue-tinted search
     * box instead of the old fixed warm beige.
     */
    public static int opaqueTopRgb(int baseRgb, boolean dark) {
        return pseudoGlassTopRgb(baseRgb, dark);
    }
    public static int opaqueBaseRgb(int baseRgb, boolean dark) {
        return pseudoGlassBaseRgb(baseRgb, dark);
    }

    /** Per-channel linear mix, t clamped to [0,1]. */
    public static int mixRgb(int fromRgb, int toRgb, float t) {
        float k = Math.max(0f, Math.min(1f, t));
        int r = Math.round(((fromRgb >> 16) & 0xFF) * (1f - k)
                + ((toRgb >> 16) & 0xFF) * k);
        int g = Math.round(((fromRgb >> 8) & 0xFF) * (1f - k)
                + ((toRgb >> 8) & 0xFF) * k);
        int b = Math.round((fromRgb & 0xFF) * (1f - k)
                + (toRgb & 0xFF) * k);
        return (r << 16) | (g << 8) | b;
    }

    /** RuntimeShader (AGSL) needs API 33; RenderEffect blur API 31. */
    public static final int REFRACTION_MIN_SDK = 33;
    public static final int LIGHT_BLUR_MIN_SDK = 31;

    /**
     * Tier for this device/session. The toggle off always means
     * tint-only (cheapest). {@code perfLevel} is the guard's step:
     * 0 = full, 1 = one step down, 2 = tint only.
     */
    public static int tierFor(int sdkInt, boolean enabled, int perfLevel) {
        if (!enabled) return TIER_TINT;
        int level = Math.max(0, Math.min(2, perfLevel));
        if (sdkInt >= REFRACTION_MIN_SDK && level == 0) {
            return TIER_REFRACTION;
        }
        if (sdkInt >= LIGHT_BLUR_MIN_SDK && level <= 1) {
            return TIER_LIGHT_BLUR;
        }
        return TIER_TINT;
    }

    // ---------------- material parameters ----------------

    /** Reference blur is a whisper: blur(3px), not frosted glass. */
    public static final float BLUR_DP = 2f;
    /** Rim displacement at the edge (pronounced convex liquid-glass bend). */
    public static final float REFRACTION_HEIGHT_DP = 28f;
    /** Edge thickness band (wider smooth optical bevel). */
    public static final float BEVEL_WIDTH_DP = 34f;
    /** Inverse-power falloff exponent (softer decay keeps curvature visible). */
    public static final float REFRACTION_FALLOFF = 1.35f;
    /** Per-channel dispersion strength (subtle prism edge separation). */
    public static final float DISPERSION_STRENGTH = 0.12f;
    /** Sampling direction: -1 = inward along the normal (iOS). */
    public static final float REFRACT_DIR = -1f;
    /** Dialog window blur-behind radius (softens text into colour washes). */
    public static final float DIALOG_BLUR_DP = 24f;
    /**
     * One corner radius for every liquid-glass component
     *: dock, search, site rows, dialogs, cover
     * actions all share it; components shorter than twice
     * the radius cap at half height and read as capsules.
     */
    public static final int GLASS_RADIUS_DP = 28;
    /** Fullscreen modal blur: stronger, it IS the surface. */
    public static final float FULLSCREEN_BLUR_DP = 18f;
    /** Fullscreen modal dim over the blur. */
    public static final float FULLSCREEN_DIM = 0.18f;

    /** Effective radius for a glass component of this height. */
    public static float glassRadiusDp(float heightDp) {
        return Math.max(0f, Math.min(GLASS_RADIUS_DP,
                heightDp / 2f));
    }
    /** White tint strength: 25% in light, gentler over dark UI. */
    public static final float TINT_ALPHA_LIGHT = 0.25f;
    public static final float TINT_ALPHA_DARK = 0.13f;
    /** Extra darkening so dark-theme icons stay readable. */
    public static final float DARK_OVERLAY_ALPHA = 0.30f;
    /** Inner-highlight alphas (reference: rgba(255,255,255,.5)). */
    public static final float HIGHLIGHT_ALPHA = 0.50f;
    public static final float HIGHLIGHT_ALPHA_SOFT = 0.28f;

    public static float tintAlpha(boolean dark) {
        return dark ? TINT_ALPHA_DARK : TINT_ALPHA_LIGHT;
    }

    // ---------------- backdrop capture geometry ----------------

    /**
     * Extra backdrop recorded around the element (dp). Refraction
     * samples inward, so no outside pixels are borrowed for the
     * lens; the margin only feeds the 3dp blur kernel (~9dp
     * reach). 12dp covers it with headroom (was 24dp, ~22% more
     * offscreen pixels for identical visuals).
     */
    public static final int MARGIN_X_DP = 12;
    public static final int MARGIN_Y_DP = 12;
    /**
     * Backdrop recording scale vs. device pixels. v2.5.11 used
     * 0.75f; on device that read as mosaic/pixelation under the
     * sparse 4-tap kernel, so v2.5.12 returns to full resolution
     * (smoothness and the guard are proven; quality first, the
     * FrameGuard remains the safety net).
     */
    public static final float CAPTURE_SCALE = 1.0f;
    /**
     * Blur kernel: dense 5x5 binomial Gaussian, 25 taps
     * at half-blur spacing. The 9-tap sparse Kawase ring sampled
     * high-frequency text on a regular grid and read as mosaic
     * blocks even at full resolution; dense taps at ~1dp spacing
     * blur smoothly with no visible lattice. Centre is mixed back
     * in the shader so text under glass stays legible.
     */
    public static final int BLUR_KERNEL_TAPS = 25;
    public static final int BLUR_KERNEL_RADIUS = 2;
    /** Tap spacing as a fraction of blurPx. */
    public static final float BLUR_KERNEL_SPACING = 0.5f;
    /** Exact centre sample mixed over the blurred base. */
    public static final float BLUR_CENTRE_MIX = 0.35f;
    /** Dispersion delta gain (sharp channel ghosts read as fringe). */
    public static final float DISPERSION_DELTA_GAIN = 0.5f;

    /** 1D binomial weight for tap offset -2..2 (1,4,6,4,1)/16. */
    public static float blurKernelWeight1d(int offset) {
        switch (Math.abs(offset)) {
            case 0: return 6f / 16f;
            case 1: return 4f / 16f;
            case 2: return 1f / 16f;
            default: return 0f;
        }
    }

    /** 2D separable kernel weight; all 25 weights sum to 1. */
    public static float blurKernelWeight(int dx, int dy) {
        return blurKernelWeight1d(dx) * blurKernelWeight1d(dy);
    }

    public static float blurKernelWeightSum() {
        float sum = 0f;
        for (int dy = -BLUR_KERNEL_RADIUS; dy <= BLUR_KERNEL_RADIUS; dy++) {
            for (int dx = -BLUR_KERNEL_RADIUS; dx <= BLUR_KERNEL_RADIUS; dx++) {
                sum += blurKernelWeight(dx, dy);
            }
        }
        return sum;
    }

    /** Tap offset in dp for a kernel step at the given blur. */
    public static float blurTapOffsetDp(int step, float blurDp) {
        return step * BLUR_KERNEL_SPACING * blurDp;
    }
    // ---- Dock rim highlight ----
    // Wrist-flow rim + fingertip spotlight live in an
    // independent foreground stroke view: sensor/touch only
    // invalidate that view, never the backdrop node or its
    // RenderEffect. Default opaque material registers no
    // sensor and draws no rim at all.

    /** Slow baseline tracking rate for the gravity vector. */
    public static final float RIM_BASELINE_RATE = 0.004f;
    /** Dead zone: redraw only past this angle change. */
    public static final float RIM_DEAD_ZONE_DEG = 0.4f;
    /** Minimum interval between rim redraws. */
    public static final long RIM_MIN_REDRAW_MS = 16L;
    /** Default light direction (top-left), unit-ish. */
    public static final float RIM_LIGHT_X = -0.65f;
    public static final float RIM_LIGHT_Y = -0.75f;
    /** Relative tilt gain into the light direction. */
    public static final float RIM_TILT_GAIN = 0.42f;

    /**
     * Normalized 2D light direction derived from the live rim
     * highlight angle (degrees), so AGSL specular highlights
     * rotate together with the rim stroke as the phone tilts.
     */
    public static float[] rimLightDir(float angleDeg) {
        double rad = Math.toRadians(angleDeg);
        return new float[]{(float) Math.cos(rad), (float) Math.sin(rad)};
    }

    /** One slow-baseline step: base += rate * (raw - base). */
    public static float rimBaselineStep(float base, float raw) {
        return base + RIM_BASELINE_RATE * (raw - base);
    }

    /** Low-pass step for the accelerometer fallback. */
    public static float rimLowPassStep(float prev, float raw) {
        return prev + 0.12f * (raw - prev);
    }

    /**
     * Target rim highlight angle (degrees, screen coords,
     * 0 = +x, clockwise) from relative tilt dx/dy against
     * the slow baseline. Zero tilt keeps the default
     * top-left light; tilting shifts it without locking
     * when the phone lies flat or is held at an angle.
     */
    public static float rimTargetAngleDeg(float dx, float dy) {
        float lx = RIM_LIGHT_X + dx * RIM_TILT_GAIN;
        float ly = RIM_LIGHT_Y - dy * RIM_TILT_GAIN;
        if (lx == 0f && ly == 0f) {
            lx = RIM_LIGHT_X;
            ly = RIM_LIGHT_Y;
        }
        return (float) Math.toDegrees(Math.atan2(ly, lx));
    }

    /** Shortest signed arc from -> to, in (-180, 180]. */
    public static float rimShortestArcDeg(float from, float to) {
        float d = (to - from) % 360f;
        if (d > 180f) d -= 360f;
        if (d <= -180f) d += 360f;
        return d;
    }

    /** Smooth angle step along the shortest arc. */
    public static float rimSmoothAngleDeg(float current,
                                         float target,
                                         float factor) {
        float k = Math.max(0f, Math.min(1f, factor));
        return current + rimShortestArcDeg(current, target) * k;
    }

    /**
     * Redraw gate: only when the angle moved past the dead
     * zone AND at least RIM_MIN_REDRAW_MS elapsed. A phone
     * lying still therefore triggers zero rim redraws.
     */
    public static boolean rimRedrawNeeded(float angleDeg,
                                          float lastDrawnDeg,
                                          long nowMs,
                                          long lastDrawMs) {
        return Math.abs(rimShortestArcDeg(lastDrawnDeg, angleDeg))
                        >= RIM_DEAD_ZONE_DEG
                && nowMs - lastDrawMs >= RIM_MIN_REDRAW_MS;
    }

    /**
     * Rim material gate (v2.9.57 scope expansion): every
     * liquid-glass component carries the rim -- experimental
     * material components, plus forced/pseudo-glass fixed
     * components (floating search / switcher capsules) even while the
     * unified switch sits on opaque.
     */
    public static boolean rimMaterialActive(
            boolean experimentalMaterial, boolean forceGlass) {
        return experimentalMaterial || forceGlass;
    }

    /**
     * Glass dialog rows: translucent glass
     * fills over the window blur-behind, never opaque
     * cream / solid accent blocks. Selected rows carry a
     * stronger accent wash; the accent outline (drawn by
     * the caller) carries the selection read.
     */
    public static int glassDialogRowAlpha(boolean selected,
                                          boolean dark) {
        if (selected) return dark ? 72 : 64;
        return dark ? 36 : 96;
    }

    /** Dialog dim for the forced-glass site menu: lighter
     *  than the standard 0.62 so the blur reads as glass. */
    public static final float GLASS_DIALOG_DIM = 0.38f;

    // ---- adjustable material opacity ----
    // Adjustable liquid glass: user-adjustable translucency
    // with an obvious rim highlight. Percent = surface
    // opacity; 60 keeps the pre-slider look, lower is more
    // transparent (backdrop shows through), higher is more
    // solid/readable. Bounds keep text legible at both ends.
    public static final int GLASS_OPACITY_MIN = 25;
    public static final int GLASS_OPACITY_MAX = 95;
    public static final int GLASS_OPACITY_DEFAULT = 60;

    public static int normalizeGlassOpacity(int percent) {
        return Math.max(GLASS_OPACITY_MIN,
                Math.min(GLASS_OPACITY_MAX, percent));
    }

    /** Adjustable glass lens refraction strength percent (0..100, 50 = 1.0x). */
    public static final int GLASS_REFRACTION_MIN = 0;
    public static final int GLASS_REFRACTION_MAX = 100;
    public static final int GLASS_REFRACTION_DEFAULT = 50;

    public static int normalizeGlassRefraction(int percent) {
        return Math.max(GLASS_REFRACTION_MIN,
                Math.min(GLASS_REFRACTION_MAX, percent));
    }

    /** Scale factor for AGSL lens displacement (0.0 at 0%, 1.0 at 50%, 1.8 at 100%). */
    public static float glassRefractionScale(int percent) {
        int p = normalizeGlassRefraction(percent);
        if (p <= GLASS_REFRACTION_DEFAULT) {
            return p / (float) GLASS_REFRACTION_DEFAULT;
        }
        return 1f + (p - GLASS_REFRACTION_DEFAULT) / 50f * 0.8f;
    }

    /** Scale factor for chromatic dispersion (tracks refraction strength). */
    public static float glassDispersionScale(int percent) {
        return glassRefractionScale(percent);
    }

    /** Scale factor vs the default look (1.0 at 60%). */
    public static float glassOpacityScale(int percent) {
        return normalizeGlassOpacity(percent)
                / (float) GLASS_OPACITY_DEFAULT;
    }

    /** Tint alpha for sampled glass at this opacity. */
    public static float glassTintAlpha(int percent,
                                       boolean dark,
                                       boolean forceGlass) {
        float base = forceGlass
                ? (dark ? 82f : 71f) / 255f
                : tintAlpha(dark);
        return Math.max(0.04f, Math.min(0.85f,
                base * glassOpacityScale(percent)));
    }

    /** Fallback (non-sampling) fill alpha 0..255. */
    public static int glassFillAlpha(int percent,
                                     boolean top) {
        int base = top ? 150 : 176;
        return Math.max(40, Math.min(245, Math.round(
                base * glassOpacityScale(percent))));
    }

    /**
     * Unified home-standard glass fill: the
     * capsule / disc sampled tint (forceGlass alpha
     * 71 light / 82 dark) expressed as a top->base
     * gradient for non-sampling dialog glass (search
     * popup bars, modal globe disc), so all three
     * read as the same material.
     */
    public static int homeGlassFillAlpha(int percent,
            boolean dark, boolean top) {
        int base = dark ? (top ? 64 : 44) : (top ? 64 : 36);
        return Math.max(12, Math.min(160, Math.round(
                base * glassOpacityScale(percent))));
    }

    /** Shared top-sheen peak for home-standard glass. */
    public static int homeGlassSheenAlpha(boolean dark) {
        return dark ? 24 : 64;
    }

    /** Shared rim outline alpha for home-standard glass. */
    public static int homeGlassRimAlpha(boolean dark) {
        return dark ? 42 : 170;
    }

    /** Dialog row alpha scaled by the same opacity. */
    public static int glassDialogRowAlpha(int percent,
                                          boolean selected,
                                          boolean dark) {
        return Math.max(16, Math.min(220, Math.round(
                glassDialogRowAlpha(selected, dark)
                        * glassOpacityScale(percent))));
    }

    /** Rim runs only on active material + visible component. */
    public static boolean rimActive(boolean experimentalMaterial,
                                    boolean dockVisible,
                                    float dockAlpha,
                                    boolean resumed) {
        return experimentalMaterial && dockVisible
                && dockAlpha > 0.01f && resumed;
    }

    /** Refraction is opt-in only; default glass captures nothing. */
    public static final boolean REFRACTION_DEFAULT_ENABLED = false;

    /**
     * Capture gate: the BackdropSourceLayout records its content
     * node only while an experimental tier is actually sampling.
     * Opaque default = zero recording, zero sampling.
     */
    public static boolean captureEnabled(int tier) {
        return tier > TIER_TINT;
    }

    /** Back-compat gate shape: enabled + sampling tier. */
    public static boolean shouldCapture(boolean enabled, int tier,
                                        boolean scrolling,
                                        long quietMs,
                                        boolean hasBackdrop,
                                        boolean stale,
                                        float driftPx, float marginPx) {
        return enabled && captureEnabled(tier);
    }

    /** Scroll/content invalidation must redraw experimental glass. */
    public static boolean dynamicRedraw(boolean enabled, int tier) {
        return enabled && captureEnabled(tier);
    }

    // ---- backdrop recording coordinates ----
    // The glass bar records three instructions only: drawColor,
    // translate(margin - dx, margin - dy), drawRenderNode(
    // contentNode), where (dx, dy) is the glass bar's window
    // position minus the source layout's window position. Window
    // coordinates include every ancestor offset and the bar's own
    // translation, so the sampled content aligns with the real
    // background even mid-animation. Scroll lives inside the
    // content node's display list (recorded by the source layout
    // through dispatchDraw/drawChild), applied exactly once.

    /** Window-space delta between glass bar and source layout. */
    public static float windowDelta(float glassWindowPosPx,
                                    float sourceWindowPosPx) {
        return glassWindowPosPx - sourceWindowPosPx;
    }

    /** Canvas translate mapping source space into recording space. */
    public static float backdropTranslate(float marginPx,
                                          float deltaPx) {
        return marginPx - deltaPx;
    }

    /** Recording-space position of a source-space point. */
    public static float sourceToRecord(float sourcePosPx,
                                       float deltaPx,
                                       float marginPx) {
        return sourcePosPx + backdropTranslate(marginPx, deltaPx);
    }

    /**
     * Invalidation propagation decision: when capture is on, any
     * descendant invalidation (deep scroll, async image, text or
     * animation change) notifies every visible glass observer.
     * Replaces sibling.isDirty() polling, which is almost always
     * false under hardware acceleration (API 26+ invalidation
     * travels via onDescendantInvalidated, not PFLAG_DIRTY).
     */
    public static boolean descendantInvalidatedNotifies(
            boolean captureEnabled, boolean observerVisible) {
        return captureEnabled && observerVisible;
    }

    /** Back-compat alias with the v2.5.8 semantics. */
    public static boolean backdropNeedsRedraw(boolean captureEnabled,
                                              boolean visible) {
        return descendantInvalidatedNotifies(captureEnabled, visible);
    }

    /**
     * RenderEffect uniform snapshot rule: createRuntimeShader
     * Effect snapshots uniform values at creation, so any uniform
     * change (press, light, size, tier, theme) must rebuild the
     * effect and re-set it on the node; setFloatUniform alone
     * never reaches the GPU pipeline.
     */
    public static boolean effectRebuildNeeded(boolean uniformsDirty,
                                              boolean hasEffect,
                                              int cachedTier,
                                              int wantTier,
                                              int cachedW, int w,
                                              int cachedH, int h) {
        return uniformsDirty || !hasEffect
                || cachedTier != wantTier
                || cachedW != w || cachedH != h;
    }

    /**
     * The recording rect covers the glass rect plus the margin on
     * BOTH sides, so blur never reads past the recorded area.
     */
    public static boolean marginCoversBothSides(float marginPx,
                                                float maxSampleReachPx) {
        return marginPx >= Math.max(0f, maxSampleReachPx);
    }

    // ---- v2.5.11 cost cuts (GPU-bound ratio window) ----

    /** Scale a px uniform into recording space (dimensionless
     *  quantities -- falloff, dispersion, press, tint -- never). */
    public static float scaledPx(float fullResPx) {
        return fullResPx * CAPTURE_SCALE;
    }

    /** Recording size for a view rect + margin at CAPTURE_SCALE. */
    public static int[] recordingSize(int wPx, int hPx, int marginPx) {
        return captureBitmapSize(wPx, hPx, marginPx, marginPx,
                CAPTURE_SCALE);
    }

    /**
     * Notification-storm gate: one descendant-invalidation
     * notification per frame. The first invalidation notifies
     * glass observers and sets pending; the rest of the frame's
     * invalidations only mark content dirty. dispatchDraw
     * clears pending at frame end.
     */
    public static boolean notifyDecision(boolean captureEnabled,
                                         boolean notifyPending,
                                         boolean hasVisibleGlass) {
        return captureEnabled && !notifyPending && hasVisibleGlass;
    }

    /** A glass bar counts for capture only when actually shown. */
    public static boolean glassCountsForCapture(boolean visible,
                                                float alpha) {
        return visible && alpha > 0.01f;
    }

    /**
     * Content node re-records only when dirty or never recorded;
     * a press animation on the glass bar alone costs the
     * content tree zero. All glass hidden: skip recording
     * entirely (zero cost, immersive fullscreen content).
     */
    public static boolean contentRecordNeeded(boolean captureEnabled,
                                              boolean hasVisibleGlass,
                                              boolean contentDirty,
                                              boolean hasDisplayList) {
        return captureEnabled && hasVisibleGlass
                && (contentDirty || !hasDisplayList);
    }

    /**
     * Press uniform gate: rebuilding the RenderEffect for every
     * spring frame is waste; rebuild only when press moved at
     * least 0.02 or reached an endpoint (0 / 1) not yet bound.
     */
    public static boolean pressRebuildNeeded(float press,
                                             float lastBoundPress) {
        if (Math.abs(press - lastBoundPress) >= 0.02f) return true;
        boolean endpoint = press <= 0.001f || press >= 0.999f;
        return endpoint && press != lastBoundPress;
    }

    /**
     * Centre of the capsule uses the SAME blur kernel as the edge
     * band: the v2.5.11 single-sample early-out made
     * centre and edge pixel granularity visibly differ (mosaic
     * boundary). Slope/offset are naturally zero there.
     */
    public static boolean centreUsesSameKernel() {
        return true;
    }

    /**
     * Analytic outward normal of a rounded box (replaces 4x
     * finite-difference SDF evaluations in the shader and in
     * displacement()). Point is shape-local, w/h/radius share
     * one unit. Corner arc: normalize(q)*sign; straight edges:
     * axis normals. Matches the SDF gradient everywhere the
     * gradient is defined.
     */
    public static float[] analyticNormal(float x, float y,
                                         float w, float h,
                                         float radius) {
        float r = Math.max(0f, Math.min(radius,
                Math.min(w, h) / 2f));
        float px = x - w / 2f, py = y - h / 2f;
        float qx = Math.abs(px) - (w / 2f - r);
        float qy = Math.abs(py) - (h / 2f - r);
        float sx = px >= 0f ? 1f : -1f;
        float sy = py >= 0f ? 1f : -1f;
        if (qx > 0f && qy > 0f) {
            float len = (float) Math.sqrt(qx * qx + qy * qy);
            if (len > 1e-6f) {
                return new float[]{qx / len * sx, qy / len * sy};
            }
            return new float[]{sx, 0f};
        }
        if (qx > qy) return new float[]{sx, 0f};
        return new float[]{0f, sy};
    }

    /**
     * A glass bar's own translation/scale is now compensated by
     * the window-delta alignment, but the bar still animates
     * alpha-only by policy: geometry identity keeps the sampled
     * backdrop and the real background in lockstep by construction.
     */
    public static boolean glassOwnTransformSafe(boolean sampling,
                                                float translationXPx,
                                                float translationYPx,
                                                float scaleX,
                                                float scaleY) {
        if (!sampling) return true;
        return translationXPx == 0f && translationYPx == 0f
                && scaleX == 1f && scaleY == 1f;
    }

    /** Bitmap size for an element of wPx x hPx plus margins. */
    public static int[] captureBitmapSize(int wPx, int hPx,
                                          int marginXPx, int marginYPx,
                                          float scale) {
        float sc = scale > 0f ? scale : CAPTURE_SCALE;
        int w = Math.max(1, Math.round((wPx + marginXPx * 2) * sc));
        int h = Math.max(1, Math.round((hPx + marginYPx * 2) * sc));
        return new int[]{w, h};
    }

    // ---------------- refraction field ----------------

    /** Edge band = bevel width; displacement lives inside it. */
    public static final float EDGE_BAND_DP = BEVEL_WIDTH_DP;
    /** Peak rim displacement (dp) = refraction height. */
    public static final float MAX_DISPLACEMENT_DP =
            REFRACTION_HEIGHT_DP;
    /** Noise wobble removed in v2.5.3 (kept 0 for callers). */
    public static final float NOISE_AMPLITUDE_DP = 0f;
    /** Noise frequencies (per dp): very low, stretched vertically,
     *  mirroring the reference feTurbulence baseFrequency. */
    public static final float NOISE_FREQ_X = 0.0048f;
    public static final float NOISE_FREQ_Y = 0.0165f;

    /** Signed distance to a rounded box centred at (w/2, h/2);
     *  negative inside. Coordinates and size share one unit. */
    public static float sdfRoundBox(float x, float y, float w, float h,
                                    float radius) {
        float r = Math.max(0f, Math.min(radius, Math.min(w, h) / 2f));
        float qx = Math.abs(x - w / 2f) - (w / 2f - r);
        float qy = Math.abs(y - h / 2f) - (h / 2f - r);
        float ax = Math.max(qx, 0f), ay = Math.max(qy, 0f);
        return (float) Math.sqrt(ax * ax + ay * ay)
                + Math.min(Math.max(qx, qy), 0f) - r;
    }

    /**
     * Refraction strength across the edge band: 1 at the rim,
     * easing to 0 once {@code band} inside. Outside the shape the
     * factor stays 1 (the shape is clipped anyway).
     */
    public static float edgeFactor(float distanceInside, float band) {
        if (band <= 0f) return distanceInside <= 0f ? 1f : 0f;
        float t = Motion.clamp01(distanceInside / band);
        float smooth = t * t * (3f - 2f * t);
        return 1f - smooth;
    }

    /** Deterministic lattice hash in 0..1 (value-noise source). */
    static float latticeHash(int ix, int iy) {
        int h = ix * 374761393 + iy * 668265263;
        h = (h ^ (h >> 13)) * 1274126177;
        h = h ^ (h >> 16);
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }

    private static float smoother(float t) {
        return t * t * t * (t * (t * 6f - 15f) + 10f);
    }

    /** Smooth value noise in 0..1 at noise-space coordinates. */
    public static float valueNoise(float x, float y) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        float fx = x - ix, fy = y - iy;
        float a = latticeHash(ix, iy);
        float b = latticeHash(ix + 1, iy);
        float c = latticeHash(ix, iy + 1);
        float d = latticeHash(ix + 1, iy + 1);
        float ux = smoother(fx), uy = smoother(fy);
        float top = a + (b - a) * ux;
        float bottom = c + (d - c) * ux;
        return top + (bottom - top) * uy;
    }

    /**
     * Inverse-power slope profile (QWEA0): t is distance inside
     * the edge over bevel width (0 at rim, 1 at band end).
     * slope(0)=1, slope(1)=0, most bending piles at the rim.
     * falloff <= 0 selects the square-bevel profile (1-t)^2.
     */
    public static float slopeFor(float t, float falloff) {
        float tt = Motion.clamp01(t);
        if (falloff <= 0.001f) {
            float e = 1f - tt;
            return e * e;
        }
        double gB = Math.pow(5.0, -falloff);
        double v = (Math.pow(1.0 + 4.0 * tt, -falloff) - gB)
                / (1.0 - gB);
        return (float) Math.max(0.0, Math.min(1.0, v));
    }

    /** Slope at a signed distance (negative inside) in dp. */
    public static float slopeAtDistance(float signedDistanceDp,
                                        float bevelDp,
                                        float falloff) {
        float bevel = Math.max(1f, bevelDp);
        float t = Motion.clamp01(-signedDistanceDp / bevel);
        return slopeFor(t, falloff);
    }

    /**
     * Sampling offset (dp) at a point inside a w x h rounded
     * shape: along the SDF outward normal, scaled by
     * REFRACT_DIR (-1 = inward, edge compression ring), the
     * inverse-power slope and the refraction height. Centre
     * offset is zero; rim offset points inward on every side.
     * Press deepens by up to 60% (QWEA0 liquid press).
     */
    public static float[] displacement(float x, float y, float w, float h,
                                       float radius, float press) {
        float sd = sdfRoundBox(x, y, w, h, radius);
        if (sd >= 0f) return new float[]{0f, 0f};
        float slope = slopeAtDistance(sd, BEVEL_WIDTH_DP,
                REFRACTION_FALLOFF);
        if (slope <= 0f) return new float[]{0f, 0f};
        float[] n = analyticNormal(x, y, w, h, radius);
        float nx = n[0], ny = n[1];
        float refr = REFRACTION_HEIGHT_DP
                * (1f + 0.6f * Motion.clamp01(press));
        float mag = REFRACT_DIR * slope * refr;
        return new float[]{nx * mag, ny * mag};
    }

    // ---- coordinate mapping (view px <-> recording px) ----
    // Recording canvas is the view rect expanded by margin on
    // every side at CAPTURE_SCALE=1: record = view + margin.
    // One transform, no hidden scale factors.

    public static float viewToRecord(float viewPx, float marginPx) {
        return viewPx + marginPx;
    }

    public static float recordToView(float recordPx, float marginPx) {
        return recordPx - marginPx;
    }

    /** Clamp a recording-space sample into the content rect. */
    public static float clampSample(float recordPx, float loPx,
                                    float hiPx) {
        return Math.max(loPx, Math.min(hiPx, recordPx));
    }

    // ---------------- chromatic dispersion ----------------

    /**
     * Per-channel offset scale (QWEA0): R samples slightly less
     * displaced, B slightly more; separation is dispersion
     * (~0.10) times slope times the main offset -- an order of
     * magnitude below the refraction itself.
     */
    public static float dispersionScale(int channel, float slope) {
        float d = DISPERSION_STRENGTH * Motion.clamp01(slope);
        if (channel == 0) return 1f - d;
        if (channel == 2) return 1f + d;
        return 1f;
    }

    /** Peak channel separation (dp) for a main offset magnitude. */
    public static float dispersionSeparation(float offsetDp,
                                             float slope) {
        return Math.abs(offsetDp) * DISPERSION_STRENGTH
                * Motion.clamp01(slope);
    }

    // ---------------- spring physics ----------------

    /**
     * Damped spring (m*x'' + c*x' + k*x = 0 toward the target)
     * driving press stretch / rebound instead of a fixed-duration
     * curve. Semi-implicit Euler at frame dt; velocity survives
     * retargeting so interrupted presses stay continuous.
     */
    public static final class Spring {
        public static final float STIFFNESS = 260f;
        public static final float DAMPING = 30f;
        public static final float MASS = 1f;

        private final float stiffness;
        private final float damping;
        private float x;
        private float v;
        private float target;

        public Spring(float initial) {
            this(initial, STIFFNESS, DAMPING);
        }

        /** Custom tuning (v2.5.12 dock indicator: 320 / 34). */
        public Spring(float initial, float stiffness, float damping) {
            x = initial;
            target = initial;
            this.stiffness = stiffness > 0f ? stiffness : STIFFNESS;
            this.damping = damping > 0f ? damping : DAMPING;
        }

        public float value() { return x; }
        public float velocity() { return v; }
        public float target() { return target; }

        public void setTarget(float target) { this.target = target; }

        public void snap(float value) {
            x = value;
            target = value;
            v = 0f;
        }

        /** Advance by dt seconds (clamped); returns the new value. */
        public float step(float dtSeconds) {
            float dt = Math.max(0f, Math.min(0.05f, dtSeconds));
            if (dt <= 0f) return x;
            // Substep for stability at low frame rates.
            int steps = Math.max(1, (int) Math.ceil(dt / 0.008f));
            float h = dt / steps;
            for (int i = 0; i < steps; i++) {
                float accel = (-stiffness * (x - target)
                        - damping * v) / MASS;
                v += accel * h;
                x += v * h;
            }
            if (isSettled()) {
                x = target;
                v = 0f;
            }
            return x;
        }

        public boolean isSettled() {
            return Math.abs(x - target) < 0.0015f
                    && Math.abs(v) < 0.02f;
        }
    }

    // ---------------- elastic motion ----------------

    /** Reference transition: 0.4s cubic-bezier(.175,.885,.32,2.2). */
    public static final long ELASTIC_MS = 220L;
    public static final float BEZIER_X1 = 0.175f;
    public static final float BEZIER_Y1 = 0.885f;
    public static final float BEZIER_X2 = 0.32f;
    public static final float BEZIER_Y2 = 2.2f;
    /** Press expansion / content counter-shrink / radius swell. */
    public static final float PRESS_EXPAND = 0.032f;
    public static final float CONTENT_SHRINK = 0.004f;
    public static final float RADIUS_SWELL = 0.07f;

    private static float bezierAxis(float t, float a1, float a2) {
        float u = 1f - t;
        return 3f * u * u * t * a1 + 3f * u * t * t * a2 + t * t * t;
    }

    /**
     * CSS cubic-bezier easing: solve x(t) for the given progress,
     * return y(t). With y2 = 2.2 the output overshoots past 1
     * mid-flight, which is the elastic settle of the reference.
     */
    public static float cubicBezier(float progress, float x1, float y1,
                                    float x2, float y2) {
        float x = Motion.clamp01(progress);
        if (x <= 0f) return 0f;
        if (x >= 1f) return 1f;
        float lo = 0f, hi = 1f, t = x;
        for (int i = 0; i < 24; i++) {
            float cx = bezierAxis(t, x1, x2);
            if (Math.abs(cx - x) < 0.0005f) break;
            if (cx < x) lo = t; else hi = t;
            t = (lo + hi) / 2f;
        }
        return bezierAxis(t, y1, y2);
    }

    /** The reference elastic curve, overshoot included. */
    public static float glassElastic(float progress) {
        return cubicBezier(progress, BEZIER_X1, BEZIER_Y1,
                BEZIER_X2, BEZIER_Y2);
    }

    /**
     * Container scale while pressing. {@code easedProgress} is
     * already on the elastic curve (it may overshoot past 1), so
     * these map it linearly -- easing twice would double-bounce.
     */
    public static float expandScale(float easedProgress) {
        return 1f + PRESS_EXPAND * easedProgress;
    }

    /** Content counter-scale so icons/labels barely shrink. */
    public static float contentScale(float easedProgress) {
        return 1f - CONTENT_SHRINK * easedProgress;
    }

    /** Corner-radius multiplier while pressing. */
    public static float radiusScale(float easedProgress) {
        return 1f + RADIUS_SWELL * easedProgress;
    }

    // ---------------- frame-metrics guard ----------------

    /**
     * Steps the material down only on sustained, genuinely
     * GPU-bound frame misses.
     * TOTAL_DURATION includes pipeline queueing and vsync wait,
     * so at 120Hz healthy full-rate scrolling routinely reads
     * 10-14ms and the old threshold/streak degraded a fluid UI.
     * Now: a frame is "bad" only when total exceeds the system
     * DEADLINE x1.15 AND GPU_DURATION exceeds 6.5ms; first-draw
     * frames and >50ms decode/GC spikes are filtered out; only
     * scroll-active frames are eligible (caller gates); and
     * degradation needs bad frames to reach 35% of the last 60
     * eligible frames -- occasional hitches never degrade, a
     * GPU that truly cannot keep up degrades within ~0.5s.
     * At most one step per session, never to opaque, never
     * rewriting the user's stored material.
     */
    public static final class FrameGuard {
        /** Ring window of eligible frames judged as a ratio. */
        public static final int WINDOW_FRAMES = 60;
        /** Bad-frame share of the window that steps down. */
        public static final double BAD_RATIO = 0.35;
        /** GPU cost (ms) a bad frame must also exceed. */
        public static final double GPU_THRESHOLD_MS = 6.5;
        /** Total must exceed system deadline by this factor. */
        public static final double DEADLINE_FACTOR = 1.15;
        /** Totals above this are decode/GC spikes, filtered. */
        public static final double SPIKE_MS = 50.0;
        /** Single-session cap: at most one step down, ever. */
        public static final int MAX_LEVEL = 1;
        /** Legacy streak constant (window ratio replaced it). */
        public static final int SLOW_STREAK = WINDOW_FRAMES;
        /** Eligible frames after a step-down with no counting. */
        public static final int COOLDOWN_FRAMES = 600;

        private int level = 0;
        private int cooldown = 0;
        private final boolean[] ring = new boolean[WINDOW_FRAMES];
        private int ringPos = 0;
        private int ringCount = 0;
        private int badCount = 0;

        public int level() { return level; }
        /** Bad frames currently in the window (was: streak). */
        public int streak() { return badCount; }
        public int windowCount() { return ringCount; }
        public int cooldown() { return cooldown; }
        public boolean degraded() { return level > 0; }
        /** Never trips to opaque (kept for callers). */
        public boolean tripped() { return false; }

        /** Frame filter: first-draw and spike frames excluded. */
        public static boolean frameCountable(double totalMs,
                                             boolean firstDraw) {
            return !firstDraw && totalMs > 0 && totalMs <= SPIKE_MS;
        }

        /** Bad = missed deadline AND GPU-bound (not vsync wait). */
        public static boolean isBadFrame(double totalMs,
                                         double deadlineMs,
                                         double gpuMs) {
            return deadlineMs > 0
                    && totalMs > deadlineMs * DEADLINE_FACTOR
                    && gpuMs > GPU_THRESHOLD_MS;
        }

        /**
         * Record one eligible frame. Returns true only on the
         * single step-down frame.
         */
        public boolean noteFrameMetrics(double totalMs,
                                        double deadlineMs,
                                        double gpuMs,
                                        boolean firstDraw,
                                        boolean eligible,
                                        boolean guardEnabled) {
            if (!guardEnabled || !eligible) return false;
            if (!frameCountable(totalMs, firstDraw)) return false;
            if (level >= MAX_LEVEL) return false;
            if (cooldown > 0) { cooldown--; return false; }
            boolean bad = isBadFrame(totalMs, deadlineMs, gpuMs);
            if (ringCount == WINDOW_FRAMES) {
                if (ring[ringPos]) badCount--;
            } else {
                ringCount++;
            }
            ring[ringPos] = bad;
            if (bad) badCount++;
            ringPos = (ringPos + 1) % WINDOW_FRAMES;
            if (ringCount == WINDOW_FRAMES
                    && badCount >= WINDOW_FRAMES * BAD_RATIO) {
                level = Math.min(MAX_LEVEL, level + 1);
                cooldown = COOLDOWN_FRAMES;
                ringCount = 0;
                ringPos = 0;
                badCount = 0;
                return true;
            }
            return false;
        }

        /**
         * Legacy adapter (total-only): treats the refresh budget
         * as the deadline and assumes GPU-bound, so old callers
         * keep working; new callers pass real metrics.
         */
        public boolean noteFrame(double totalMs, float refreshHz,
                                 boolean eligible,
                                 boolean guardEnabled) {
            return noteFrameMetrics(totalMs,
                    frameBudgetMs(refreshHz),
                    GPU_THRESHOLD_MS + 1, false,
                    eligible, guardEnabled);
        }

        public boolean noteFrame(double totalMs, float refreshHz) {
            return noteFrame(totalMs, refreshHz, true, true);
        }

        /** User manually re-picked a material: fresh chance. */
        public void reset() {
            level = 0;
            cooldown = 0;
            ringPos = 0;
            ringCount = 0;
            badCount = 0;
        }
    }

    // ---------------- AGSL lens shader (single pass) ----------------

    /**
     * Dense 5x5 binomial blur helper shared by both shaders
     *. Generated unrolled: 25 taps at half-blur
     * spacing, float coordinates and float accumulation -- the
     * sparse 9-tap ring + half shading produced visible mosaic
     * blocks over text. blurPx uniform must be declared by the
     * including shader before this helper.
     */
    private static String blurHelper() {
        StringBuilder b = new StringBuilder();
        b.append("float3 blurSample(float2 uv, float2 lo, float2 hi) {\n");
        b.append("  float3 acc = float3(0.0);\n");
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                float w = blurKernelWeight(dx, dy);
                b.append("  acc += content.eval(clamp(uv + float2(")
                 .append(dx * BLUR_KERNEL_SPACING)
                 .append(" * blurPx, ")
                 .append(dy * BLUR_KERNEL_SPACING)
                 .append(" * blurPx), lo, hi)).rgb * ")
                 .append(w).append(";\n");
            }
        }
        b.append("  return acc;\n}\n");
        return b.toString();
    }

    /**
     * AGSL lens program (API 33+), single pass. Blur is the dense
     * 25-tap kernel above around the refracted sample point, with
     * the exact centre sample mixed back (BLUR_CENTRE_MIX) so
     * text under the glass stays smooth and legible instead of
     * blocky; dispersion deltas are halved for the same reason.
     * Analytic rounded-box normal; float coordinates and float
     * shading throughout (half banded over bright text).
     */
    public static final String REFRACTION_SHADER =
            "uniform shader content;\n"
            + "uniform float margin;\n"
            + "uniform float2 viewSize;\n"
            + "uniform float2 center;\n"
            + "uniform float2 halfSize;\n"
            + "uniform float2 innerHalf;\n"
            + "uniform float radius;\n"
            + "uniform float bevel;\n"
            + "uniform float invBevel;\n"
            + "uniform float refractPx;\n"
            + "uniform float blurPx;\n"
            + "uniform float falloff;\n"
            + "uniform float invSlopeNorm;\n"
            + "uniform float dispersion;\n"
            + "uniform float4 tintColor;\n"
            + "uniform float press;\n"
            + "uniform float2 lightDir;\n"
            + "uniform float specStrength;\n"
            + "float sdRoundBox(float2 p, float2 b, float r) {\n"
            + "  float2 q = abs(p) - b + r;\n"
            + "  return length(max(q, float2(0.0)))\n"
            + " + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + blurHelper()
            + "half4 main(float2 coord) {\n"
            + "  float2 p = coord - float2(margin, margin);\n"
            + "  if (p.x < 0.0 || p.y < 0.0 || p.x > viewSize.x\n"
            + " || p.y > viewSize.y) return half4(0.0);\n"
            + "  float2 pc = p - center;\n"
            + "  float d = sdRoundBox(pc, halfSize, radius);\n"
            + "  float cov = clamp(0.5 - d / 1.5, 0.0, 1.0);\n"
            + "  if (cov <= 0.004) return half4(0.0);\n"
            + "  float t = clamp(-d * invBevel, 0.0, 1.0);\n"
            + "  float2 q = abs(pc) - innerHalf;\n"
            + "  float2 s = float2(pc.x >= 0.0 ? 1.0 : -1.0,\n"
            + " pc.y >= 0.0 ? 1.0 : -1.0);\n"
            + "  float2 n;\n"
            + "  if (q.x > 0.0 && q.y > 0.0) {\n"
            + "    n = normalize(q) * s;\n"
            + "  } else if (q.x > q.y) {\n"
            + "    n = float2(s.x, 0.0);\n"
            + "  } else {\n"
            + "    n = float2(0.0, s.y);\n"
            + "  }\n"
            + "  float slope;\n"
            + "  if (falloff > 0.001) {\n"
            + "    float gB = 1.0 - 1.0 / invSlopeNorm;\n"
            + "    slope = (pow(1.0 + 4.0 * t, -falloff) - gB)\n"
            + " * invSlopeNorm;\n"
            + "  } else { slope = (1.0 - t) * (1.0 - t); }\n"
            + "  float refr = refractPx * (1.0 + 0.6 * press);\n"
            + "  float2 offset = n * (-slope * refr);\n"
            + "  float2 lo = float2(margin + 1.0);\n"
            + "  float2 hi = float2(margin) + viewSize - 1.0;\n"
            + "  float2 uvG = clamp(coord + offset, lo, hi);\n"
            + "  float2 uvR = clamp(coord + offset\n"
            + " * (1.0 - dispersion * slope), lo, hi);\n"
            + "  float2 uvB = clamp(coord + offset\n"
            + " * (1.0 + dispersion * slope), lo, hi);\n"
            + "  float3 centre = content.eval(uvG).rgb;\n"
            + "  float3 blurAvg = blurSample(uvG, lo, hi);\n"
            + "  float3 base = mix(blurAvg, centre, "
            + BLUR_CENTRE_MIX + ");\n"
            + "  float rC = content.eval(uvR).r;\n"
            + "  float bC = content.eval(uvB).b;\n"
            + "  float3 col = base + float3(rC - centre.r, 0.0,\n"
            + " bC - centre.b) * " + DISPERSION_DELTA_GAIN + ";\n"
            + "  col = mix(col, tintColor.rgb, tintColor.a);\n"
            + "  float facing = dot(n, -lightDir);\n"
            + "  float lobeF = pow(max(facing, 0.0), 4.5);\n"
            + "  float lobeB = pow(max(-facing, 0.0), 4.5);\n"
            + "  float bandW = clamp(bevel * 0.3, 2.0, 18.0);\n"
            + "  float glowIn = clamp((-d - 1.0) / 2.0, 0.0, 1.0);\n"
            + "  float glow = glowIn * pow(clamp(1.0\n"
            + " - (-d - 3.0) / bandW, 0.0, 1.0), 1.5) * cov;\n"
            + "  float hair = clamp(1.0 - abs(d + 1.0) / 2.0,\n"
            + " 0.0, 1.0) * cov;\n"
            + "  float spec = (hair * 0.58 * (lobeF + lobeB)\n"
            + " + glow * (0.16 * lobeF + 0.08 * lobeB)) * specStrength\n"
            + " * (1.0 - 0.35 * press);\n"
            + "  col = clamp(col + float3(spec), float3(0.0), float3(1.0));\n"
            + "  return half4(half3(col * cov), half(cov));\n"
            + "}\n";

    /**
     * Simple material (API 33+): same dense kernel + centre mix,
     * no refraction. API 31-32 (no AGSL) keeps createBlurEffect.
     */
    public static final String BLUR_SHADER =
            "uniform shader content;\n"
            + "uniform float margin;\n"
            + "uniform float2 viewSize;\n"
            + "uniform float2 center;\n"
            + "uniform float2 halfSize;\n"
            + "uniform float radius;\n"
            + "uniform float blurPx;\n"
            + "uniform float4 tintColor;\n"
            + "float sdRoundBox(float2 p, float2 b, float r) {\n"
            + "  float2 q = abs(p) - b + r;\n"
            + "  return length(max(q, float2(0.0)))\n"
            + " + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + blurHelper()
            + "half4 main(float2 coord) {\n"
            + "  float2 p = coord - float2(margin, margin);\n"
            + "  if (p.x < 0.0 || p.y < 0.0 || p.x > viewSize.x\n"
            + " || p.y > viewSize.y) return half4(0.0);\n"
            + "  float d = sdRoundBox(p - center, halfSize, radius);\n"
            + "  float cov = clamp(0.5 - d / 1.5, 0.0, 1.0);\n"
            + "  if (cov <= 0.004) return half4(0.0);\n"
            + "  float2 lo = float2(margin + 1.0);\n"
            + "  float2 hi = float2(margin) + viewSize - 1.0;\n"
            + "  float2 uv = clamp(coord, lo, hi);\n"
            + "  float3 centre = content.eval(uv).rgb;\n"
            + "  float3 col = mix(blurSample(uv, lo, hi), centre, "
            + BLUR_CENTRE_MIX + ");\n"
            + "  col = mix(col, tintColor.rgb, tintColor.a);\n"
            + "  return half4(half3(col * cov), half(cov));\n"
            + "}\n";
}
