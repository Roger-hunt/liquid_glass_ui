# 液态玻璃界面开发（Android 原生 View）

[English](SKILL.md) | [参数速查表](references/parameters.zh-CN.md) | [Android 组件源码](android/src/main/java/io/github/rogerhunt/liquidglass/)

Android 原生 View 液态玻璃（Liquid Glass）实战指南：质感来自四层叠加和严格的渲染顺序，稳定性来自跨窗口模糊合成、防裁切留白与 GPU 性能守卫。

> 镜头折射模型（`refractionHeight`、`bevelWidth`、反幂次衰减与乘性色散）对齐自 [`QWEA0/Liquid-Glass-Android`](THIRD_PARTY_LICENSES.md)（MIT）。

## 四层结构（自下而上）

1. **背景采样层**：实时采样玻璃条背后的内容并模糊/折射。
   - **SDK 分级**：`LIGHT_BLUR_MIN_SDK = 31`（模糊）、`REFRACTION_MIN_SDK = 33`（AGSL 折射着色器与 5×5 模糊）；低版本或 `shaderFailed` 运行时自动降级。
   - **全屏与模态弹窗（避坑 OEM `FLAG_BLUR_BEHIND` 失灵）**：
     - 部分 OEM ROM（如 OriginOS / Android 17）或省电模式会静默丢弃跨窗口 `FLAG_BLUR_BEHIND`。
     - API 31+ 推荐直接对底层 Activity 内容根挂**引用计数**的 `RenderEffect.createBlurEffect`（支持嵌套弹窗不提前清模糊）；含 WebView 的根标记 `"no-backdrop-capture"` 跳过，回退窗口 `FLAG_BLUR_BEHIND`。
     - **折射底图必须与遮罩匹配**：先预录清晰 `rawNode`，再为每个弹窗合成一层**「已模糊 + dim + scrim」**的 `compositeNode` 作为 `GlassBar.setExternalRenderNode(...)` 采样源，否则 AGSL 折射会把模糊遮罩“抠出一个清晰的洞”。
     - 参考数值：全屏 `FULLSCREEN_BLUR_DP = 18f` / `FULLSCREEN_DIM = 0.18f`；模态弹窗 `DIALOG_BLUR_DP = 24f` / `GLASS_DIALOG_DIM = 0.38f`。
     - API < 31 仅保留 dim + 透明背景，接受降级。
   - **局部玻璃条**：用 `BackdropSourceLayout` 单次记录背后内容节点（`RenderNode` / display list），在条内以窗口坐标（`windowDelta`）对齐采样；外部采样依赖 `getLocationOnScreen`，弹窗内 `ScrollView` 滚动或入场动画每帧更新时必须主动调用 `DialogBlurHelper.invalidateGlassTree(root)`。
   - **采样面积守卫**：局部每帧采样超过 `720×160dp` 直接降级为静态填充；长列表、整屏容器绝不挂硬件层（GPU 纹理上限 16384px 会裁白）。一次性预录的弹窗外部底图可放宽上限（`1200×1800dp`）。
   - 参考模板：[`glass_refraction.agsl`](templates/glass_refraction.agsl)、[`glass_blur.agsl`](templates/glass_blur.agsl)。
2. **填充层与折射参数**：
   - 低 alpha 渐变填充，**alpha 必须远低于弹窗行**；浅色默认顶部 `64`、底部 `36`，深色走中性烟熏黑曜石渐变（`#282B31 → #131519`）。alpha 150+ 读起来就是不透明白。
   - **清晰 / 磨砂双风格 & 透明度**：`glassOpacity` 范围 `25%–95%`（默认 `60%`）；清晰风格 blur 倍率 `0.38×`、折射更强（`1.18×`）；磨砂风格 blur 倍率 `1.45×`、tint 更厚（折射 `0.90×`）。
   - **AGSL 折射默认常量**：`BLUR_DP = 2f`、`REFRACTION_HEIGHT_DP = 28f`、`BEVEL_WIDTH_DP = 34f`、`REFRACTION_FALLOFF = 1.35f`、`DISPERSION_STRENGTH = 0.12f`、`MARGIN_X_DP = 12`、`CAPTURE_SCALE = 1.0f`。
3. **高光层**：细，克制。
   - 边缘高光芯 **`0.6dp`**（2.4dp 太粗，1.1dp 仍显厚，真机多轮调定）。
   - 辉光 1.4–2.0 倍芯宽、低 alpha（26–55），几乎只是暗示。
   - 流动高光（重力感应）：双瓣 `SweepGradient`，主瓣窄而亮，对侧弱瓣；基线慢速跟踪（rate `0.004`），死区 `0.4°`，重绘间隔 ≥`16ms`。
   - AGSL `lightDir` 跟随重力角度，按 **`2°` 死区**节流重建 `RenderEffect`，避免每帧重编 shader。
   - 不透明模式下只画静态描边、零传感器成本。
4. **内容层**：文字/图标/色块永远在高光之上。

## 渲染顺序铁律

`内容（文字/色块） > 高光 > 玻璃填充/背景`

高光层（`GlassRimHighlightView`）必须是玻璃容器子视图栈的**最底层**（`addView(rimView, 0, ...)`）。不要用裁剪/挖洞去避开色块——顺序对了，前景内容自然盖住高光。高光子视图在 measure 时保持 `0×0`（避免撑大 `wrap_content` 玻璃），在 `onLayout` 里拉伸到真实尺寸；忘了拉伸 = 高光永远不画。

## 统一参数与独立窗口

- 同一 App 内所有玻璃（胶囊、弹窗、菜单行、Dock）共用一套 fill/sheen/rim 参数；选中态保留 accent 描边，其余描边统一白色/冷灰细线。
- **全屏透明弹窗主题（Edge-to-Edge，Android 15/16/17 必配）**：直接复用 [`fullscreen_glass_dialog_theme.xml`](templates/fullscreen_glass_dialog_theme.xml)（`windowIsTranslucent=true`、`windowIsFloating=false`、`windowDrawsSystemBarBackgrounds=true`、状态栏/导航栏全透明、`hardwareAccelerated=true`）；在 `dialog.show()` 前后都重新同步 edge-to-edge 系统栏设置，避免掉沉浸或黑状态栏。
- **Dialog 是独立窗口**：隐私模式 `FLAG_SECURE` 和防全局深色反色的 `setForceDarkAllowed(false)` 不会从 Activity 根继承，必须对每个 Dialog 窗口单独应用。

## 形变、动效与防裁切

- **按压膨胀（防裁切硬规则）**：
  - 小胶囊/按钮启用整体膨胀 `1.032×`、内容反向收缩 `0.996×`、圆角同步膨胀 `1.07×`，弹性时长 ~`220ms`。
  - **宽卡片容器必须留出溢出余量**：`312–512dp` 宽卡片放大 `1.032×` 会单边溢出 `5–8.2dp`，滚动列表内层容器需预留 ≥`12dp` 左右 / `8dp` 上下 padding 并设 `clipChildren=false`、`clipToPadding=false`（可从外层水平边距扣回同等数值，保持视觉宽度不变）。
  - **整张弹窗卡片禁用按压膨胀**（`bar.pressExpandEnabled = false`）；弹窗根外包一层透明 `FrameLayout`（四周 `12dp` 留白、关闭裁切），吸收弹性入场过冲和 `translationY`。
  - **严禁重复叠加缩放**：`GlassBar` 自带 `dispatchTouchEvent` 弹簧缩放，外层不要再挂 `MotionFx.press()`，否则两个动画器会抢同一个 `scaleX/Y`。
- **动画期禁用 `LAYER_TYPE_HARDWARE`**：给含玻璃的父容器开硬件层会快照冻结背景，导致折射卡死或出残影；保持 `LAYER_TYPE_NONE`（alpha/translation/scale 已是 GPU RenderNode 属性）。
- **Morph（胶囊→弹窗搜索框）**：从源控件屏幕 rect 生长，**干净 ease-out 直接到位，不冲过头回弹**（`DecelerateInterpolator(1.6f)`）。其余元素错峰淡入上升；退出反向 morph 回源控件。
- **弹窗面板必须可滚动**：键盘弹出（`ADJUST_RESIZE`）时下面元素上滑可达，空白处点击退出仍然有效。
- **Overscroll 回弹**：只在 `overScrollBy` 返回 clamped（真撞边）时触发，一次惯性只弹一次，幅度 ≤`36dp`，柔和减速；关掉原生 Stretch EdgeEffect（`OVER_SCROLL_NEVER`）避免双重重影（见 `BounceScrollView`）。与上拉/下拉手势共存的边缘禁用回弹。
- **滑动指示胶囊**：弹簧物理驱动（`SlidingPillLayout`）+ 磁吸吸附（`IndicatorMath`），图标颜色与缩放按覆盖率连续混合。

## 性能守卫

- **FrameMetrics 滚动窗口守卫（`LiquidGlass.FrameGuard`）**：最近 `60` 帧滚动活跃帧中，同时满足 `total > deadline × 1.15` 且 `GPU > 6.5ms`（过滤首帧及 `>50ms` 解码/GC 尖峰），占比 ≥`35%` 才降级一档；每会话最多降一次，绝不降到不透明，绝不覆写用户偏好；不透明模式零采样成本。
- 滑动/加载期间降低后台任务优先级，暂停重型缩略图启动，网格首帧只渲染前几行、其余逐帧追加。
- 高光/采样只在可见 + 已 attach + `alpha > 0.01f` + 前台时工作。
- 所有动效尊重 `MotionFx.enabled(ctx)`（同时检查应用内开关与系统 `animator_duration_scale`）。

## 手势共存（滚动容器内）

- 用 Raw 坐标（`getRawX()` / `getRawY()`）算手势位移，避免容器自身 `translationY` 反向吃掉 delta（坐标回授约 41%）。
- 触底/触顶瞬间重置横向锚点，滑动途中的横漂不污染触发判定。
- 判底用 `!canScrollVertically(1)` + 内容全部渲染完才武装上拉手势（用已渲染高度判定，不含占位 spacer），避免高速甩动落进空白区。

## 检查清单

- [ ] API 31+ 弹窗模糊走引用计数 `RenderEffect`（WebView 根回退窗口模糊），并合成 blurred+dim+scrim 底图供 `GlassBar` 折射采样
- [ ] 全屏透明弹窗使用 `FullscreenGlassDialogTheme`，`show()` 前后同步 edge-to-edge 系统栏
- [ ] 每个 Dialog 单独同步 `FLAG_SECURE` 和 `setForceDarkAllowed(false)`
- [ ] 高光芯 ≤`0.6dp`，辉光克制；AGSL `lightDir` 按 ≥`2°` 节流重建
- [ ] 浅色默认填充 alpha 顶部 ≤`64`；深色烟熏黑曜石与清晰/磨砂双风格参数齐备
- [ ] 高光位于子视图 index 0（内容之下）；弹窗滚动/入场动画主动 `invalidateGlassTree()`
- [ ] 宽玻璃卡片容器预留 ≥`12dp` 溢出 padding，弹窗卡关闭 `pressExpandEnabled` 并外包透明留白
- [ ] 不在 `GlassBar` 外叠加 `MotionFx.press()`；动画期不开 `LAYER_TYPE_HARDWARE`
- [ ] Morph 无回弹，弹窗键盘下可滚动；回弹只撞边触发、一次惯性一次
- [ ] 长列表无硬件层，采样有面积守卫和 60 帧窗口比例降级
- [ ] 真机核查：浅色/深色 × 清晰/磨砂组合、OEM ROM（如 OriginOS）模糊降级、按压边角无裁切、键盘滚动与高速甩动无重影/空白
