# liquid_glass_ui

[English Documentation](README.md)

面向 **Android 原生 View** 的**液态玻璃（Liquid Glass）**开源套件：**Agent Skill 实战指南 + 解耦可复用 Java 组件库**。涵盖 AGSL SDF 边缘折射、引用计数 `RenderEffect` 弹窗模糊（避坑 OEM `FLAG_BLUR_BEHIND` 失灵）、重力感应细高光、按压膨胀防裁切，以及基于 `FrameMetrics` 滑动窗口的 GPU 性能守卫。

> 除 Android SDK 外零第三方依赖；纯 Java 数学、弹簧物理与性能守卫均配有独立单元测试。

![liquid_glass_ui hero showcase](assets/hero-showcase.png)

> *说明：`assets/` 中的预览图由 `LiquidGlass.java` 的精确数学公式、5×5 卷积核权重与 tint/refraction 参数直接渲染生成。*

## 效果预览

### 动态透镜指示器 Dock（`SlidingPillLayout`）

![Animated sliding lens dock indicator](assets/dock-lens.gif)

### 光学折射与色散微距（`0%` / `50%` / `100%` + 3.5× 圆角放大）

![Optical refraction and chromatic dispersion demo](assets/refraction-demo.png)

### 浅色 / 深色 × 清晰 / 磨砂

![Style matrix comparing Light/Dark and Clear/Frosted glass](assets/style-matrix.png)

### 解耦组件（`GlassSwitch`、`GlassSeekBar`、`GlassSegmentedControl`、`GlassRimHighlightView`）

![Decoupled Android View components in Light and Dark themes](assets/components.png)

### `DialogBlurHelper` — 折射底图匹配修复

![DialogBlurHelper comparison with and without compositeNode](assets/dialog-blur-comparison.png)

## 目录结构

```text
liquid_glass_ui/
├── SKILL.md                         # 英文 Agent Skill 指南与检查清单
├── SKILL.zh-CN.md                   # 中文 Agent Skill 指南与检查清单
├── skill.yaml                       # Agent Skill 元数据
├── references/
│   ├── parameters.md                # 实测参数速查表（英文）
│   └── parameters.zh-CN.md          # 实测参数速查表（中文）
├── templates/
│   ├── fullscreen_glass_dialog_theme.xml
│   ├── glass_refraction.agsl        # API 33+ AGSL 折射 + 5×5 二项式模糊模板
│   └── glass_blur.agsl              # API 33+ AGSL 密集 5×5 二项式模糊模板
└── android/
    ├── src/main/java/io/github/rogerhunt/liquidglass/
    │   ├── LiquidGlass.java         # 纯 Java 数学、分级、弹簧、FrameGuard、AGSL 构建器
    │   ├── Motion.java              # 纯 Java 动效常量与缓动工具
    │   ├── IndicatorMath.java       # 滑动指示胶囊状态机与磁吸数学
    │   ├── MotionFx.java            # View 微动效工具（尊重系统动画缩放）
    │   ├── BackdropSourceLayout.java# 单次录制共享 RenderNode 背景容器
    │   ├── DialogBlurHelper.java    # 引用计数 RenderEffect 模糊 + 匹配遮罩底图
    │   ├── GlassRimHighlightView.java # 双瓣扫光细高光 + 指尖径向光斑
    │   ├── GlassBar.java            # 液态玻璃浮动容器（Dock / 胶囊 / 卡片 / 弹窗）
    │   ├── GlassSwitch.java         # 液态玻璃胶囊开关
    │   ├── GlassSeekBar.java        # 液态玻璃滑块
    │   ├── GlassSegmentedControl.java # 液态玻璃分段滑动选择条
    │   ├── SlidingPillLayout.java   # 弹簧驱动滑动指示胶囊（含放大透镜效应）
    │   └── BounceScrollView.java    # 阻尼撞边回弹 ScrollView
    ├── src/main/res/values/
    │   └── styles.xml               # FullscreenGlassDialogTheme（Android 15/16/17）
    └── src/test/java/io/github/rogerhunt/liquidglass/
        └── LiquidGlassTest.java     # 纯 Java 独立单元测试
```

## 核心特性

- **真 AGSL 折射（API 33+）**：反幂次边缘斜坡、沿 SDF 法线向内折射、R/B 通道色散、密集 25 采样 `5×5` 二项式高斯模糊并回混中心像素，保证玻璃下文字清晰不马赛克。
- **避坑 OEM 弹窗模糊失灵（API 31+）**：直接对底层 Activity 内容根挂引用计数 `RenderEffect.createBlurEffect`（解决 OriginOS / Android 17 等 ROM 静默丢弃 `FLAG_BLUR_BEHIND` 的问题），并合成 `blurred + dim + scrim` 的 `compositeNode` 供折射采样，避免折射把模糊遮罩“抠出清晰洞”。
- **严格渲染顺序与零每帧分配**：`GlassRimHighlightView` 始终位于子视图 index `0`（内容之下）；所有 shader 与 matrix 在 `onDraw()` / `dispatchDraw()` 外缓存。
- **FrameMetrics 滑动窗口守卫**：仅当最近 `60` 帧滚动活跃帧中 ≥`35%` 同时满足 `total > deadline × 1.15` 且 `GPU > 6.5ms` 时才降级一档；每会话最多一次，绝不降到不透明。
- **双风格与深浅主题**：支持清晰 / 磨砂两种风格、烟熏黑曜石深色渐变（`#282B31 → #131519`）与 `0.6dp` 极细高光描边。

## SDK 兼容矩阵

| API 级别 | 渲染行为 |
| --- | --- |
| API 33+（Android 13+） | 完整 AGSL 折射、色散、动态 `lightDir`、5×5 密集模糊 shader |
| API 31–32（Android 12/12L） | `RenderEffect.createBlurEffect` 模糊 + 细高光 |
| API 29–30（Android 10–11） | 可用 `RenderNode` 采集；降级为半透明渐变 + dim + 细描边 |
| API < 29 | 优雅降级为半透明填充 + dim + 静态描边 |

## 快速开始

### 1. 引入组件

将 `android/src/main/java/io/github/rogerhunt/liquidglass/` 与 `android/src/main/res/values/styles.xml` 复制到你的 Android 工程（默认包名 `io.github.rogerhunt.liquidglass`，可按需重构）。

### 2. 包裹内容根并挂载玻璃容器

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

### 3. 打开模态玻璃弹窗

```java
Dialog dialog = new Dialog(this, DialogBlurHelper.fullscreenDialogTheme(this));
DialogBlurHelper.Handle blur = DialogBlurHelper.acquire(
        this,
        contentRoot,
        LiquidGlass.DIALOG_BLUR_DP,
        dialog.getWindow(),
        LiquidGlass.GLASS_DIALOG_DIM,
        0);
// 设置内容并调用 dialog.show() 后：
blur.attachGlassTree(dialogRoot);
// 滚动或入场动画每帧调用 DialogBlurHelper.invalidateGlassTree(dialogRoot)，
// 在 dismiss 监听器中调用 blur.release()。
```

### 4. 作为 Agent Skill 使用

将仓库放进你的 Agent 技能目录，或在提示词中引用 [`SKILL.zh-CN.md`](SKILL.zh-CN.md) / [`SKILL.md`](SKILL.md)。

### 5. 运行纯 Java 单元测试

```bash
mkdir -p out
javac --release 8 -encoding UTF-8 -d out \
  android/src/main/java/io/github/rogerhunt/liquidglass/LiquidGlass.java \
  android/src/main/java/io/github/rogerhunt/liquidglass/Motion.java \
  android/src/main/java/io/github/rogerhunt/liquidglass/IndicatorMath.java \
  android/src/test/java/io/github/rogerhunt/liquidglass/LiquidGlassTest.java
java -cp out io.github.rogerhunt.liquidglass.LiquidGlassTest
```

## 致谢与协议

- 仓库协议：[MIT License](LICENSE) — Copyright (c) 2026 Roger-hunt。
- 镜头折射参数模型与动态背景管线对齐自 `QWEA0/Liquid-Glass-Android`（MIT，Copyright (c) 2025-2026 pandadog），详见 [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md)。
