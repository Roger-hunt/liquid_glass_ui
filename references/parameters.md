# Liquid Glass Parameter Reference

[中文版](parameters.zh-CN.md)

All tuned constants live in [`LiquidGlass.java`](../android/src/main/java/io/github/rogerhunt/liquidglass/LiquidGlass.java), [`Motion.java`](../android/src/main/java/io/github/rogerhunt/liquidglass/Motion.java), and [`IndicatorMath.java`](../android/src/main/java/io/github/rogerhunt/liquidglass/IndicatorMath.java).

## 1. SDK Tiers & Material Levels

| Constant | Value | Meaning |
| --- | --- | --- |
| `LIGHT_BLUR_MIN_SDK` | `31` | Minimum API for `RenderEffect.createBlurEffect` |
| `REFRACTION_MIN_SDK` | `33` | Minimum API for AGSL `RuntimeShader` refraction & 5×5 blur shader |
| `MATERIAL_COMPAT` | `0` | Opaque solid (default): zero sampling, zero translucency |
| `MATERIAL_SIMPLE` | `1` | Recorded backdrop + blur + static highlight |
| `MATERIAL_FULL` | `2` | AGSL refraction + chromatic dispersion + dynamic light |
| `TIER_TINT` | `0` | Tint + rim only |
| `TIER_LIGHT_BLUR` | `1` | Blur shader (API 33+) or `createBlurEffect` (API 31–32) |
| `TIER_REFRACTION` | `2` | Full SDF-edge refraction shader (API 33+) |

## 2. Lens Refraction & Blur (AGSL)

| Constant | Value | Notes |
| --- | --- | --- |
| `BLUR_DP` | `2f` | Base blur radius before style multiplier |
| `REFRACTION_HEIGHT_DP` | `28f` | Peak inward rim displacement along SDF normal |
| `BEVEL_WIDTH_DP` | `34f` | Edge thickness band where bending decays to 0 |
| `REFRACTION_FALLOFF` | `1.35f` | Inverse-power slope exponent |
| `DISPERSION_STRENGTH` | `0.12f` | Per-channel R/B offset separation scale |
| `DISPERSION_DELTA_GAIN` | `0.5f` | Halves sharp channel ghosting |
| `REFRACT_DIR` | `-1f` | Inward normal direction (edge compression ring) |
| `BLUR_KERNEL_TAPS` | `25` | Dense 5×5 binomial Gaussian (`(1,4,6,4,1)/16`) |
| `BLUR_KERNEL_SPACING` | `0.5f` | Tap step as fraction of `blurPx` |
| `BLUR_CENTRE_MIX` | `0.35f` | Crisp centre mix-back so underlying text stays legible |
| `MARGIN_X_DP` / `MARGIN_Y_DP` | `12` | Extra backdrop capture margin around element |
| `CAPTURE_SCALE` | `1.0f` | Full resolution (avoids mosaic on text) |

## 3. Clear vs. Frosted Styles & Opacity

| Parameter | Clear Style | Frosted Style |
| --- | --- | --- |
| `blurMult` | `0.38×` | `1.45×` |
| `refractMult` | `1.18×` | `0.90×` |
| `glassOpacity` range | `25%–95%` (default `60%`) | `25%–95%` (default `60%`) |
| `glassRefraction` range | `0%–100%` (default `50%` = `1.0×`, `100%` = `1.8×`) | Same |
| Default home-glass fill alpha (light) | top `64`, bottom `36` | Scaled by `glassOpacity / 60f` |
| Default dark fill gradient | `#282B31 → #131519` (smoked obsidian) | Same |

## 4. Dialog & Modal Backdrop Blur

| Constant | Value | Notes |
| --- | --- | --- |
| `FULLSCREEN_BLUR_DP` | `18f` | Fullscreen glass menu/overlay |
| `FULLSCREEN_DIM` | `0.18f` | Dim behind fullscreen glass surface |
| `DIALOG_BLUR_DP` | `24f` | Modal dialog blur behind card |
| `GLASS_DIALOG_DIM` | `0.38f` | Lighter than standard `0.62` dim so blur reads as glass |
| `DARK_SCRIM_RGB` / `DARK_SCRIM_ALPHA` | `0x090C11` / `0.62f` | Forced-dark scrim tint |
| `GLASS_RADIUS_DP` | `28` | Shared corner radius (caps at `height / 2`) |

## 5. Area Caps & Sampling Guards

| Constant | Value | Notes |
| --- | --- | --- |
| `MAX_GLASS_WIDTH_DP` | `720` | Per-frame local capture width cap |
| `MAX_GLASS_HEIGHT_DP` | `160` | Per-frame local capture height cap |
| External dialog backdrop cap | `1200×1800dp` | One-shot pre-recorded modal card cap in `GlassBar` |

## 6. Specular Rim & Gravity Sensor

| Constant | Value | Notes |
| --- | --- | --- |
| Rim core stroke | `0.6dp` | Fine hairline (`Math.max(0.85f, dp(0.6f))`) |
| `RIM_BASELINE_RATE` | `0.004f` | Slow gravity baseline tracking rate |
| `RIM_DEAD_ZONE_DEG` | `0.4f` | Rim view redraw dead zone |
| `LIGHT_REBUILD_DEG` | `2.0f` | AGSL `lightDir` `RenderEffect` rebuild dead zone |
| `RIM_MIN_REDRAW_MS` | `16L` | Throttle between rim redraws |

## 7. Press Expand, Spring & FrameMetrics Guard

| Constant | Value | Notes |
| --- | --- | --- |
| `PRESS_EXPAND` | `0.032f` | Container scale delta (`1.032×` at press=1) |
| `CONTENT_SHRINK` | `0.004f` | Counter-scale for inner content |
| `RADIUS_SWELL` | `0.07f` | Corner-radius swell multiplier |
| `ELASTIC_MS` | `220L` | `cubic-bezier(0.175, 0.885, 0.32, 2.2)` |
| `INDICATOR_STIFFNESS` / `DAMPING` | `420f` / `32f` | Sliding pill spring |
| `INDICATOR_MAGNET_RADIUS` / `PULL` | `0.22f` / `0.55f` | Magnetic detent while dragging |
| `FrameGuard.WINDOW_FRAMES` | `60` | Rolling window of eligible scroll frames |
| `FrameGuard.BAD_RATIO` | `0.35` | Step down once ≥35% bad frames |
| `FrameGuard.GPU_THRESHOLD_MS` | `6.5` | Must be GPU-bound (filters vsync wait) |
| `FrameGuard.DEADLINE_FACTOR` | `1.15` | Must exceed system frame deadline × 1.15 |
| `FrameGuard.SPIKE_MS` | `50.0` | Ignore decode / GC spikes > 50 ms |
| `FrameGuard.MAX_LEVEL` | `1` | At most one step down per session (never to opaque) |
| `FrameGuard.COOLDOWN_FRAMES` | `600` | Eligible frames skipped after stepping down |
