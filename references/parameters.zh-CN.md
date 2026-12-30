# 液态玻璃参数速查表

[English](parameters.md)

所有实测常量均位于 [`LiquidGlass.java`](../android/src/main/java/io/github/rogerhunt/liquidglass/LiquidGlass.java)、[`Motion.java`](../android/src/main/java/io/github/rogerhunt/liquidglass/Motion.java) 与 [`IndicatorMath.java`](../android/src/main/java/io/github/rogerhunt/liquidglass/IndicatorMath.java)。

## 1. SDK 分级与材质档位

| 常量 | 数值 | 说明 |
| --- | --- | --- |
| `LIGHT_BLUR_MIN_SDK` | `31` | `RenderEffect.createBlurEffect` 最低 API |
| `REFRACTION_MIN_SDK` | `33` | AGSL `RuntimeShader` 折射与 5×5 模糊最低 API |
| `MATERIAL_COMPAT` | `0` | 不透明纯色（默认）：零采样、零半透明 |
| `MATERIAL_SIMPLE` | `1` | 录制背景 + 模糊 + 静态高光 |
| `MATERIAL_FULL` | `2` | AGSL 折射 + 色散 + 动态高光 |
| `TIER_TINT` | `0` | 仅着色 + 细描边 |
| `TIER_LIGHT_BLUR` | `1` | 模糊 shader（API 33+）或 `createBlurEffect`（API 31–32） |
| `TIER_REFRACTION` | `2` | 完整 SDF 边缘折射（API 33+） |

## 2. 镜头折射与模糊（AGSL）

| 常量 | 数值 | 说明 |
| --- | --- | --- |
| `BLUR_DP` | `2f` | 基础模糊半径（会乘风格倍率） |
| `REFRACTION_HEIGHT_DP` | `28f` | 沿 SDF 法线向内最大折射偏移 |
| `BEVEL_WIDTH_DP` | `34f` | 边缘斜坡厚度带 |
| `REFRACTION_FALLOFF` | `1.35f` | 反幂次衰减指数 |
| `DISPERSION_STRENGTH` | `0.12f` | R/B 通道色散分离强度 |
| `DISPERSION_DELTA_GAIN` | `0.5f` | 衰减色散重影 |
| `REFRACT_DIR` | `-1f` | 沿法线向内采样（边缘压缩环） |
| `BLUR_KERNEL_TAPS` | `25` | 密集 5×5 二项式高斯核（`(1,4,6,4,1)/16`） |
| `BLUR_KERNEL_SPACING` | `0.5f` | 采样步长（占 `blurPx` 比例） |
| `BLUR_CENTRE_MIX` | `0.35f` | 回混中心原图，保证玻璃下文字清晰不马赛克 |
| `MARGIN_X_DP` / `MARGIN_Y_DP` | `12` | 元素四周额外录制留白 |
| `CAPTURE_SCALE` | `1.0f` | 全分辨率录制（避免文字马赛克） |

## 3. 清晰 / 磨砂双风格与透明度

| 参数 | 清晰风格（Clear） | 磨砂风格（Frosted） |
| --- | --- | --- |
| `blurMult` | `0.38×` | `1.45×` |
| `refractMult` | `1.18×` | `0.90×` |
| `glassOpacity` 范围 | `25%–95%`（默认 `60%`） | `25%–95%`（默认 `60%`） |
| `glassRefraction` 范围 | `0%–100%`（默认 `50%` = `1.0×`，`100%` = `1.8×`） | 同左 |
| 浅色默认填充 alpha | 顶部 `64`、底部 `36` | 按 `glassOpacity / 60f` 缩放 |
| 深色默认渐变 | `#282B31 → #131519`（烟熏黑曜石） | 同左 |

## 4. 弹窗与全屏模糊

| 常量 | 数值 | 说明 |
| --- | --- | --- |
| `FULLSCREEN_BLUR_DP` | `18f` | 全屏玻璃菜单/覆盖层 |
| `FULLSCREEN_DIM` | `0.18f` | 全屏玻璃遮罩 dim |
| `DIALOG_BLUR_DP` | `24f` | 模态弹窗背景模糊 |
| `GLASS_DIALOG_DIM` | `0.38f` | 低于标准 `0.62`，保证玻璃通透感 |
| `DARK_SCRIM_RGB` / `DARK_SCRIM_ALPHA` | `0x090C11` / `0.62f` | 强制深色模式 scrim |
| `GLASS_RADIUS_DP` | `28` | 全局统一圆角（矮胶囊自动截断为 `height / 2`） |

## 5. 采样面积上限

| 常量 | 数值 | 说明 |
| --- | --- | --- |
| `MAX_GLASS_WIDTH_DP` | `720` | 局部每帧采样宽度上限 |
| `MAX_GLASS_HEIGHT_DP` | `160` | 局部每帧采样高度上限 |
| 外部弹窗底图上限 | `1200×1800dp` | `GlassBar` 一次性预录弹窗卡片放宽上限 |

## 6. 高光描边与重力感应

| 常量 | 数值 | 说明 |
| --- | --- | --- |
| 高光芯线宽 | `0.6dp` | 极细描边（`Math.max(0.85f, dp(0.6f))`） |
| `RIM_BASELINE_RATE` | `0.004f` | 重力基线慢速跟踪系数 |
| `RIM_DEAD_ZONE_DEG` | `0.4f` | 高光视图重绘死区 |
| `LIGHT_REBUILD_DEG` | `2.0f` | AGSL `lightDir` 重建 `RenderEffect` 死区 |
| `RIM_MIN_REDRAW_MS` | `16L` | 重绘最小间隔 |

## 7. 按压膨胀、弹簧与 FrameMetrics 守卫

| 常量 | 数值 | 说明 |
| --- | --- | --- |
| `PRESS_EXPAND` | `0.032f` | 按压膨胀系数（`1.032×`） |
| `CONTENT_SHRINK` | `0.004f` | 内容反向收缩 |
| `RADIUS_SWELL` | `0.07f` | 圆角同步膨胀 |
| `ELASTIC_MS` | `220L` | `cubic-bezier(0.175, 0.885, 0.32, 2.2)` |
| `INDICATOR_STIFFNESS` / `DAMPING` | `420f` / `32f` | 滑动指示胶囊弹簧参数 |
| `INDICATOR_MAGNET_RADIUS` / `PULL` | `0.22f` / `0.55f` | 拖动磁吸吸附半径与拉力 |
| `FrameGuard.WINDOW_FRAMES` | `60` | 滚动活跃帧滑动窗口 |
| `FrameGuard.BAD_RATIO` | `0.35` | 坏帧占比 ≥35% 触发降级 |
| `FrameGuard.GPU_THRESHOLD_MS` | `6.5` | 必须 GPU 耗时超标（过滤 vsync 等待） |
| `FrameGuard.DEADLINE_FACTOR` | `1.15` | 总耗时必须超出系统 deadline × 1.15 |
| `FrameGuard.SPIKE_MS` | `50.0` | 过滤 >50ms 解码/GC 尖峰 |
| `FrameGuard.MAX_LEVEL` | `1` | 每会话最多降 1 档（绝不降到不透明） |
| `FrameGuard.COOLDOWN_FRAMES` | `600` | 降级后冷却帧数 |
