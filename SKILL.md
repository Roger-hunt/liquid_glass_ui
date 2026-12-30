# Liquid Glass UI Development (Native Android Views)

[中文版](SKILL.zh-CN.md) | [Parameter Reference](references/parameters.md) | [Android Components](android/src/main/java/io/github/rogerhunt/liquidglass/)

Battle-tested engineering guide for building native Android View **liquid glass** UI. True liquid glass is not "translucent fill + blur" — the tactile quality comes from strict four-layer compositing and z-ordering, and production stability comes from cross-window blur fallbacks, anti-clipping margins, and GPU-bound performance guards.

> The lens refraction model (`refractionHeight`, `bevelWidth`, inverse-power falloff, multiplicative dispersion) aligns with [`QWEA0/Liquid-Glass-Android`](THIRD_PARTY_LICENSES.md) (MIT).

## Four-Layer Architecture (Bottom to Top)

1. **Backdrop sampling layer**: live-samples content behind the glass bar, then blurs/refracts it.
   - **SDK tiering**: `LIGHT_BLUR_MIN_SDK = 31` (`RenderEffect.createBlurEffect`), `REFRACTION_MIN_SDK = 33` (AGSL `RuntimeShader` refraction & dense 5×5 blur); gracefully falls back on older APIs or if `shaderFailed` triggers.
   - **Fullscreen & modal dialogs (OEM `FLAG_BLUR_BEHIND` workaround)**:
     - Some OEM ROMs (e.g. OriginOS / Android 17) or battery-saver modes silently drop cross-window `FLAG_BLUR_BEHIND`.
     - On API 31+, apply a **reference-counted** `RenderEffect.createBlurEffect` directly to the underlying Activity content root (nested dialogs won't prematurely clear the blur). Tag WebView roots `"no-backdrop-capture"` so they skip capture and fall back to window `FLAG_BLUR_BEHIND`.
     - **Match the refraction source to the modal scrim**: first record the crisp content into a shared `rawNode`, then wrap it per dialog in a **blurred + dim + scrim** `compositeNode` passed to `GlassBar.setExternalRenderNode(...)`. Otherwise AGSL refraction punches a sharp "clear hole" through the blurred backdrop.
     - Reference values: fullscreen `FULLSCREEN_BLUR_DP = 18f` / `FULLSCREEN_DIM = 0.18f`; modal dialog `DIALOG_BLUR_DP = 24f` / `GLASS_DIALOG_DIM = 0.38f`.
     - API < 31 degrades cleanly to dim + translucent fill.
   - **Local glass bars**: wrap screen content in `BackdropSourceLayout` (single-pass `RenderNode` display list) and align bars via window coordinates (`windowDelta`). External backdrops rely on `getLocationOnScreen`, so dialog `ScrollView` scrolls and enter animations must call `DialogBlurHelper.invalidateGlassTree(root)` each frame.
   - **Area cap guard**: per-frame local sampling rejects bars larger than `720×160dp` and never puts hardware layers on long lists or fullscreen containers (GPU max texture 16384px clips to white). One-shot pre-recorded modal backdrops relax the cap (`1200×1800dp`).
   - See templates: [`glass_refraction.agsl`](templates/glass_refraction.agsl), [`glass_blur.agsl`](templates/glass_blur.agsl).
2. **Fill & refraction layer**:
   - Low-alpha gradient fill — **alpha must stay well below dialog rows**; light default top `64` / bottom `36`, dark uses a neutral smoked-obsidian gradient (`#282B31 → #131519`). Alpha 150+ reads as opaque white.
   - **Clear vs. Frosted styles & opacity**: `glassOpacity` spans `25%–95%` (default `60%`). Clear uses blur `0.38×` / stronger refraction (`1.18×`); Frosted uses blur `1.45×` / thicker tint (`0.90×` refraction).
   - **AGSL defaults**: `BLUR_DP = 2f`, `REFRACTION_HEIGHT_DP = 28f`, `BEVEL_WIDTH_DP = 34f`, `REFRACTION_FALLOFF = 1.35f`, `DISPERSION_STRENGTH = 0.12f`, `MARGIN_X_DP = 12`, `CAPTURE_SCALE = 1.0f`.
3. **Specular rim layer**: thin and restrained.
   - Core hairline stroke **`0.6dp`** (`2.4dp` looks chunky; even `1.1dp` feels thick on device).
   - Soft glow `1.4–2.0×` core width at low alpha (`26–55`), barely a hint.
   - Dual-lobe `SweepGradient` driven by gravity tilt: slow baseline tracking (`0.004`), `0.4°` dead zone, `≥16ms` redraw throttle.
   - AGSL `lightDir` follows gravity angle with a **`2°` dead zone** before rebuilding `RenderEffect` (never recompile shaders every frame).
   - On opaque material, render a static hairline stroke with zero sensor overhead.
4. **Content layer**: text, icons, and badges always sit above the rim highlight.

## Strict Z-Order Rule

`Content (text / icons / badges) > Specular rim > Glass fill / backdrop`

The rim highlight child view (`GlassRimHighlightView`) must always stay at **index 0** of the glass container (`addView(rimView, 0, ...)`). Do not clip or punch holes around badges — correct z-order lets foreground content naturally cover the rim. Keep the rim view `0×0` during measure (so it never inflates `wrap_content` glass) and explicitly lay it out to full bounds in `onLayout`.

## Shared Styling & Independent Dialog Windows

- Share one set of fill/sheen/rim parameters across all glass surfaces in the app (capsules, modals, rows, docks). Selected state keeps an accent border; unselected borders use fine white / cool-gray hairlines.
- **Edge-to-edge fullscreen translucent dialog theme (Android 15/16/17)**: copy [`fullscreen_glass_dialog_theme.xml`](templates/fullscreen_glass_dialog_theme.xml) (`windowIsTranslucent=true`, `windowIsFloating=false`, `windowDrawsSystemBarBackgrounds=true`, transparent status/nav bars, `hardwareAccelerated=true`). Re-sync edge-to-edge system bars both before and after `dialog.show()`.
- **Dialogs are separate windows**: `FLAG_SECURE` and `setForceDarkAllowed(false)` do **not** inherit from the Activity root — apply them individually to each Dialog window.

## Morph, Motion & Anti-Clipping

- **Press expansion (hard anti-clipping rule)**:
  - Small capsules/buttons expand to `1.032×` with subtle content counter-shrink (`0.996×`) and radius swell (`1.07×`), ~`220ms` elastic bezier.
  - **Wide glass cards need overflow padding**: a `312–512dp` card scaled `1.032×` overflows `5–8.2dp` per side. Give scrollable list inner containers ≥`12dp` horizontal / `8dp` vertical padding with `clipChildren=false` and `clipToPadding=false` (subtract the same amount from outer horizontal margin to preserve visual width).
  - **Disable press expansion on full dialog cards** (`bar.pressExpandEnabled = false`). Wrap dialog roots in a transparent `FrameLayout` with `12dp` padding and clipping disabled to absorb entrance overshoot and `translationY`.
  - **Never stack two press animators**: `GlassBar` already runs its own `dispatchTouchEvent` spring scale. Do not attach `MotionFx.press()` outside a `GlassBar`.
- **No `LAYER_TYPE_HARDWARE` during animations**: hardware layers snapshot-freeze glass backdrops, causing stuck refraction or ghost frames. Keep `LAYER_TYPE_NONE` (alpha/translation/scale are already GPU `RenderNode` properties).
- **Morph transitions (capsule → modal search)**: grow from the source control's screen rect with a **clean ease-out and no overshoot** (`DecelerateInterpolator(1.6f)`). Stagger secondary elements in; reverse on dismiss.
- **Scrollable modal panels**: ensure keyboard resize (`ADJUST_RESIZE`) keeps lower controls reachable while outside taps still dismiss.
- **Overscroll bounce**: trigger only when `overScrollBy` reports clamped edges, once per fling, ≤`36dp`, with native stretch `EdgeEffect` disabled (`OVER_SCROLL_NEVER`). Disable bounce on edges shared with pull-to-refresh/pull-up gestures. (See `BounceScrollView`.)
- **Sliding pill indicator**: spring-driven (`SlidingPillLayout`) with magnetic detent (`IndicatorMath`) and continuous icon coverage blending.

## Performance Guards

- **60-frame rolling `FrameMetrics` guard (`LiquidGlass.FrameGuard`)**: consider a frame "bad" only when **both** `total > deadline × 1.15` **and** `GPU > 6.5ms` (ignoring first-draw and `>50ms` decode/GC spikes). Step down one tier only when ≥`35%` of the last `60` scroll-active frames are bad. At most **one** step-down per session, never down to opaque, never overwriting user preference; zero sampling overhead in opaque mode.
- Throttle background work during active flings; defer heavy thumbnail decoding; render only the first few grid rows on initial frame.
- Run rim/backdrop updates only while visible + attached + `alpha > 0.01f` + resumed.
- Respect `MotionFx.enabled(ctx)` (checks both in-app toggle and system `animator_duration_scale`).

## Gesture Coexistence Inside Scroll Containers

- Compute drag deltas with **raw coordinates** (`getRawX()` / `getRawY()`) so container `translationY` doesn't eat the gesture (~41% coordinate feedback loss).
- Reset horizontal anchors when hitting top/bottom edges so mid-scroll drift doesn't skew gesture detection.
- Arm pull-up gestures only when `!canScrollVertically(1)` **and** all lazy items have actually rendered (measure against rendered height, not placeholder spacers).

## Review Checklist

- [ ] API 31+ dialogs use ref-counted `RenderEffect` blur (WebView roots tagged `"no-backdrop-capture"`), plus a blurred+dim+scrim `compositeNode` for `GlassBar` refraction
- [ ] Fullscreen translucent dialogs use `FullscreenGlassDialogTheme` and re-sync edge-to-edge bars before and after `show()`
- [ ] Each Dialog independently applies `FLAG_SECURE` and `setForceDarkAllowed(false)`
- [ ] Rim highlight core stroke ≤`0.6dp`; AGSL `lightDir` throttled with ≥`2°` dead zone
- [ ] Light default fill alpha top ≤`64`; dark smoked-obsidian & Clear/Frosted parameters wired
- [ ] Rim sits at child index 0 behind foreground content; dialog scroll/enter animations call `invalidateGlassTree()`
- [ ] Wide glass card containers reserve ≥`12dp` overflow padding; dialog cards set `pressExpandEnabled = false`
- [ ] No `MotionFx.press()` stacked outside `GlassBar`; no `LAYER_TYPE_HARDWARE` during animations
- [ ] Morph transitions have no bounce; modal content scrolls under IME; overscroll fires once per fling
- [ ] No hardware layers on long lists; sampling enforces area caps and the 60-frame `FrameGuard`
- [ ] Real-device check: Light/Dark × Clear/Frosted matrix, OEM ROM blur fallback (e.g. OriginOS), zero corner clipping on press, smooth keyboard scroll & fast fling
