# liquid_glass_ui

[中文文档](README.zh-CN.md)

An **Agent Skill + decoupled native Android View components** for building production **liquid glass** interfaces — featuring AGSL SDF-edge refraction, reference-counted `RenderEffect` dialog blur (with OEM `FLAG_BLUR_BEHIND` fallback), gravity-reactive specular rim highlights, press-expand anti-clipping, and a GPU-bound `FrameMetrics` performance guard.

> Zero third-party dependencies beyond the Android SDK. Pure-Java math, spring physics, and guard logic are unit-tested standalone.

![liquid_glass_ui hero showcase](assets/hero-showcase.png)

> *Note: Preview renders in `assets/` are shader-simulated using the exact math, kernel weights, tint uniforms, and constants from `LiquidGlass.java`.*

## Preview Gallery

### Spring Lens Dock (`SlidingPillLayout` — animated GIF)

![Animated sliding lens dock indicator](assets/dock-lens.gif)

### Optical Refraction & Chromatic Dispersion (`0%` / `50%` / `100%` + 3.5× Corner Macro)

![Optical refraction and chromatic dispersion demo](assets/refraction-demo.png)

### Light / Dark × Clear / Frosted

![Style matrix comparing Light/Dark and Clear/Frosted glass](assets/style-matrix.png)

### Components (`GlassSwitch`, `GlassSeekBar`, `GlassSegmentedControl`, `GlassRimHighlightView`)

![Decoupled Android View components in Light and Dark themes](assets/components.png)

### `DialogBlurHelper` — Matched Frosted Backdrop Fix

![DialogBlurHelper comparison with and without compositeNode](assets/dialog-blur-comparison.png)

## What's Inside

```text
liquid_glass_ui/
├── SKILL.md                         # English Agent Skill guide & review checklist
├── SKILL.zh-CN.md                   # Chinese Agent Skill guide & review checklist
├── skill.yaml                       # Agent Skill metadata
├── references/
│   ├── parameters.md                # Tuned constants quick reference (EN)
│   └── parameters.zh-CN.md          # Tuned constants quick reference (ZH)
├── templates/
│   ├── fullscreen_glass_dialog_theme.xml
│   ├── glass_refraction.agsl        # API 33+ AGSL lens refraction + 5×5 binomial blur
│   └── glass_blur.agsl              # API 33+ AGSL dense 5×5 binomial blur
└── android/
    ├── src/main/java/io/github/rogerhunt/liquidglass/
    │   ├── LiquidGlass.java         # Pure math, tiers, spring, FrameGuard, AGSL builders
    │   ├── Motion.java              # Pure motion constants & easing helpers
    │   ├── IndicatorMath.java       # Sliding pill state machine & magnetic detent
    │   ├── MotionFx.java            # View micro-animations (respects system scale)
    │   ├── BackdropSourceLayout.java# Single-pass shared RenderNode backdrop recorder
    │   ├── DialogBlurHelper.java    # Ref-counted RenderEffect blur + matched scrim node
    │   ├── GlassRimHighlightView.java # Dual-lobe sweep rim + fingertip radial spotlight
    │   ├── GlassBar.java            # Floating liquid-glass container (docks/pills/modals)
    │   ├── GlassSwitch.java         # Translucent pill-lens toggle switch
    │   ├── GlassSeekBar.java        # Translucent capsule-lens seek bar
    │   ├── GlassSegmentedControl.java # Sliding segmented capsule control
    │   ├── SlidingPillLayout.java   # Spring-driven sliding pill layout w/ magnification
    │   └── BounceScrollView.java    # Damped overscroll bounce ScrollView
    ├── src/main/res/values/
    │   └── styles.xml               # FullscreenGlassDialogTheme (Android 15/16/17)
    └── src/test/java/io/github/rogerhunt/liquidglass/
        └── LiquidGlassTest.java     # Standalone pure-Java test suite
```

## Key Highlights

- **Real AGSL refraction (API 33+)** — inverse-power bevel slope, inward SDF normal displacement, R/B chromatic dispersion, dense 25-tap `5×5` binomial blur with crisp centre mix-back so underlying text never looks blocky.
- **OEM-safe dialog blur (API 31+)** — reference-counted `RenderEffect.createBlurEffect` on the underlying Activity content root (fixes silent `FLAG_BLUR_BEHIND` drops on ROMs like OriginOS / Android 17), plus a per-dialog blurred + dimmed + scrimmed `compositeNode` so refraction matches the frosted backdrop instead of punching a clear hole.
- **Strict z-order & zero allocs per frame** — `GlassRimHighlightView` stays at child index `0` behind foreground content; shaders and matrices are cached outside `onDraw()` / `dispatchDraw()`.
- **FrameMetrics rolling guard** — steps down at most once per session (never to opaque) only when ≥35% of the last 60 scroll-active frames are **both** past `deadline × 1.15` **and** GPU-bound (`> 6.5ms`).
- **Clear / Frosted styles & Light / Dark modes** — tuned smoked-obsidian dark glass (`#282B31 → #131519`) and whisper-thin `0.6dp` rims.

## SDK Compatibility

| API Level | Behavior |
| --- | --- |
| API 33+ (Android 13+) | Full AGSL refraction, chromatic dispersion, dynamic `lightDir`, dense 5×5 blur shader |
| API 31–32 (Android 12/12L) | `RenderEffect.createBlurEffect` frosted blur + rim highlight |
| API 29–30 (Android 10–11) | `RenderNode` backdrop available; falls back to translucent fill + dim + rim |
| API < 29 | Graceful translucent fill + dim + static hairline |

## Quick Start

### 1. Copy the Android Components

Copy `android/src/main/java/io/github/rogerhunt/liquidglass/` and `android/src/main/res/values/styles.xml` into your Android project (package `io.github.rogerhunt.liquidglass`, or refactor to your own package).

### 2. Wrap Your Content Root & Attach Floating Glass

```java
BackdropSourceLayout backdrop = new BackdropSourceLayout(this, bgColor);
backdrop.addView(mainContent);
backdrop.setCaptureEnabled(true);

GlassBar bar = new GlassBar(this, glassHost, 28f);
bar.addView(barContent);

root.addView(backdrop);
root.addView(bar);
BackdropSourceLayout.attachAllGlass(root, backdrop);
```

### 3. Open a Frosted Glass Dialog

```java
Dialog dialog = new Dialog(this, DialogBlurHelper.fullscreenDialogTheme(this));
DialogBlurHelper.Handle blur = DialogBlurHelper.acquire(
        this,
        contentRoot,
        LiquidGlass.DIALOG_BLUR_DP,
        dialog.getWindow(),
        LiquidGlass.GLASS_DIALOG_DIM,
        0);
// Set dialog content, call dialog.show(), then:
blur.attachGlassTree(dialogRoot);
// Call DialogBlurHelper.invalidateGlassTree(dialogRoot) during scroll/enter animations,
// and call blur.release() in dialog.setOnDismissListener(...).
```

### 4. Use as an Agent Skill

Point your coding agent (Antigravity, Claude Code, Codex, Cursor, etc.) at [`SKILL.md`](SKILL.md) or [`SKILL.zh-CN.md`](SKILL.zh-CN.md), or copy the repo into your agent's skills directory.

### 5. Run Pure-Java Unit Tests

```bash
mkdir -p out
javac --release 8 -encoding UTF-8 -d out \
  android/src/main/java/io/github/rogerhunt/liquidglass/LiquidGlass.java \
  android/src/main/java/io/github/rogerhunt/liquidglass/Motion.java \
  android/src/main/java/io/github/rogerhunt/liquidglass/IndicatorMath.java \
  android/src/test/java/io/github/rogerhunt/liquidglass/LiquidGlassTest.java
java -cp out io.github.rogerhunt.liquidglass.LiquidGlassTest
```

## Attribution & License

- Repository license: [MIT License](LICENSE) — Copyright (c) 2026 Roger-hunt.
- The lens refraction parameter model and dynamic-background pipeline are aligned with `QWEA0/Liquid-Glass-Android` (MIT, Copyright (c) 2025-2026 pandadog). See [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
