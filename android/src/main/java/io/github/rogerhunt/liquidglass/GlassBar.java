package io.github.rogerhunt.liquidglass;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RecordingCanvas;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

/**
 * Floating liquid-glass container (docks, capsules, cards, dialogs).
 *
 * Isolates material/shader/rim concerns
 * and fix:
 * - Rim highlight z-order (stays at index 0 behind foreground text/icons).
 * - Unified globe/popup/icon/handle glass branches (no dropped flags).
 * - Complete fillGradient cache key (theme, opacity, style flags).
 * - Zero per-frame shader/matrix allocations in dispatchDraw().
 * - Live gravity-driven lightDir uniform on AGSL lens shader.
 */
public class GlassBar extends FrameLayout {
    public interface Host {
        int bgColor();
        int readerBgColor();
        int strokeColor();
        int accentColor();
        boolean isThemeDark();
        int glassOpacity();
        int glassRefraction();
        int glassTier();
        boolean realBlurEnabled();
        boolean realBlurEffective();
        boolean clearGlassStyle();
        int guardLevel();
        boolean guardTripped();
        float rimAngleDeg();
        int dp(float value);
        void registerRimDock(GlassBar bar);
        void syncRimHighlight();
    }

    private static final float LIGHT_REBUILD_DEG = 2.0f;

    public final Host host;
    public final float radiusDp;
    public final boolean externalBackdrop;
    public final boolean forceDark;

    private RenderNode backdropNode;
    private RuntimeShader lensShader;
    private RuntimeShader blurShader;
    private float lastBoundPress = -1f;
    private float lastBoundLightDeg = Float.NaN;
    private RenderEffect nodeEffect;
    private int effectTier = -1;
    private int effectW = -1;
    private int effectH = -1;
    private boolean shaderFailed = false;
    private boolean touching = false;
    private float pressProgress = 0f;

    public boolean handleGlass = false;
    public boolean accentOutline = false;
    public boolean iconGlass = false;
    public boolean globeGlass = false;
    public boolean popupGlass = false;
    public boolean forceGlass = false;
    /** Disable press-expansion scaling (e.g. full dialog cards). */
    public boolean pressExpandEnabled = true;

    public boolean rimDock = false;
    public GlassRimHighlightView rimView;
    public boolean rimWasAttached = false;
    public float highlightPhase = 0.15f;
    public float highlightStrength = 0.55f;

    private ValueAnimator pressAnimator;
    private final LiquidGlass.Spring pressSpring = new LiquidGlass.Spring(0f);
    private long lastSpringPlayMs = 0L;

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();
    private final Matrix drawMatrix = new Matrix();

    private LinearGradient fillGradient;
    private int fillGradientH = -1;
    private int fillGradientBaseRgb = -1;
    private int fillGradientOpacity = -1;
    private int fillGradientFlags = -1;
    private boolean fillGradientDark;
    private boolean fillGradientTranslucent;
    private boolean fillGradientPressed;

    // Cached overlay shaders for handle/popup/icon/globe glass
    private SweepGradient cachedHandleSweep;
    private int cachedHandleSweepW = -1, cachedHandleSweepH = -1;
    private int cachedHandleSweepPeak = -1;
    private LinearGradient cachedHandleSheen;
    private int cachedHandleSheenH = -1;
    private int cachedHandleSheenPeak = -1;
    private LinearGradient cachedOverlaySheen;
    private int cachedOverlaySheenH = -1;
    private int cachedOverlaySheenAlpha = -1;
    private LinearGradient diagRimShader;
    private int cachedDiagW = -1, cachedDiagH = -1;
    private boolean cachedDiagDark = false;
    private int cachedDiagAccent = 0;

    private BackdropSourceLayout sourceLayout;
    private RenderNode externalNode;
    private int externalSrcX;
    private int externalSrcY;
    private int externalSrcW;
    private int externalSrcH;
    private boolean effectDirty = true;
    private final int[] selfLoc = new int[2];
    private final int[] srcLoc = new int[2];

    public GlassBar(Context context, Host host, float radiusDp) {
        this(context, host, radiusDp, false, false);
    }

    public GlassBar(Context context, Host host, float radiusDp,
             boolean externalBackdrop, boolean forceDark) {
        super(context);
        this.host = host;
        this.radiusDp = radiusDp;
        this.externalBackdrop = externalBackdrop;
        this.forceDark = forceDark;
        setWillNotDraw(false);
        setElevation(0f);
        setLayerType(View.LAYER_TYPE_NONE, null);
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(),
                        view.getHeight(),
                        currentRadiusPx(view.getHeight()));
            }
        });
        enableRimHighlight();
    }

    @Override
    public void addView(View child, int index, ViewGroup.LayoutParams params) {
        super.addView(child, index, params);
        // Keep rimView behind content so labels/icons stay sharp.
        if (rimView != null && child != rimView && indexOfChild(rimView) > 0) {
            removeView(rimView);
            super.addView(rimView, 0, new FrameLayout.LayoutParams(0, 0));
        }
    }

    private boolean dark() {
        return forceDark || host.isThemeDark();
    }

    private int tier() {
        return forceGlass
                ? LiquidGlass.forcedGlassTier(
                        Build.VERSION.SDK_INT,
                        host.guardLevel(),
                        host.guardTripped())
                : host.glassTier();
    }

    private float currentRadiusPx(int heightPx) {
        float base = Math.min(host.dp(radiusDp), heightPx / 2f);
        return base * LiquidGlass.radiusScale(pressProgress);
    }

    public void setScrollOffsetPx(int scrollY) {
    }

    public void setScrollFraction(float f) {
    }

    private boolean canSampleExternal() {
        return externalNode != null && Build.VERSION.SDK_INT >= 29
                && externalNode.hasDisplayList();
    }

    public void setExternalRenderNode(RenderNode node, int srcX, int srcY,
                               int srcW, int srcH) {
        this.externalNode = node;
        this.externalSrcX = srcX;
        this.externalSrcY = srcY;
        this.externalSrcW = srcW;
        this.externalSrcH = srcH;
        this.effectDirty = true;
        invalidate();
    }

    public void markBackdropStale() {
        if (getVisibility() == View.VISIBLE
                && LiquidGlass.dynamicRedraw(
                        host.realBlurEnabled() || forceGlass, tier())
                && (!externalBackdrop || canSampleExternal())) {
            invalidate();
        }
    }

    public void refreshBackdrop(boolean settled) {
        markBackdropStale();
    }

    /** Material/guard/opacity changed: rebuild effect and repaint. */
    public void applyTier(boolean recaptureIfNeeded) {
        fillGradient = null;
        effectDirty = true;
        effectTier = -1;
        markBackdropStale();
        invalidate();
        if (rimDock) host.syncRimHighlight();
    }

    /** Called by the controller when gravity updates the rim angle. */
    public void onRimAngleChanged(float angleDeg) {
        if (rimView != null && rimView.getVisibility() == View.VISIBLE) {
            rimView.invalidate();
        }
        if (lensShader != null && tier() == LiquidGlass.TIER_REFRACTION
                && (!externalBackdrop || canSampleExternal())
                && getVisibility() == View.VISIBLE) {
            if (Float.isNaN(lastBoundLightDeg)
                    || Math.abs(LiquidGlass.rimShortestArcDeg(
                            lastBoundLightDeg, angleDeg)) >= LIGHT_REBUILD_DEG) {
                effectDirty = true;
                invalidate();
            }
        }
    }

    public void attachSource(BackdropSourceLayout source) {
        if (sourceLayout != null) {
            sourceLayout.unregisterGlass(this);
        }
        sourceLayout = source;
        if (source != null && !externalBackdrop) {
            source.registerGlass(this);
        }
    }

    public void enableRimHighlight() {
        if (rimDock) return;
        rimDock = true;
        rimView = new GlassRimHighlightView(
                getContext(),
                new GlassRimHighlightView.Host() {
                    @Override public boolean isDark() { return dark(); }
                    @Override public int accentColor() { return host.accentColor(); }
                    @Override public float rimAngleDeg() {
                        return host.rimAngleDeg();
                    }
                    @Override public float dp(float value) {
                        return host.dp(value);
                    }
                },
                radiusDp);
        super.addView(rimView, 0, new FrameLayout.LayoutParams(0, 0));
        host.registerRimDock(this);
        host.syncRimHighlight();
    }

    public void setRimLayerVisible(boolean visible) {
        if (rimView == null) return;
        boolean suppressForClear = host.clearGlassStyle() && !accentOutline;
        int want = (visible && !suppressForClear) ? View.VISIBLE : View.GONE;
        if (rimView.getVisibility() != want) {
            rimView.setVisibility(want);
            if (want != View.VISIBLE) rimView.stopTouch();
        }
    }

    public void invalidateRim() {
        onRimAngleChanged(host.rimAngleDeg());
    }

    public boolean rimTouchActive() {
        return rimDock && rimView != null
                && rimView.getVisibility() == View.VISIBLE;
    }

    @Override
    public void setVisibility(int visibility) {
        super.setVisibility(visibility);
        if (visibility == View.VISIBLE
                && sourceLayout != null && !externalBackdrop) {
            sourceLayout.requestCaptureRefresh();
        }
        if (rimDock) host.syncRimHighlight();
    }

    @Override
    public void setAlpha(float alpha) {
        boolean was = getAlpha() > 0.01f;
        super.setAlpha(alpha);
        if (rimDock && was != (alpha > 0.01f)) {
            host.syncRimHighlight();
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (rimView != null) {
            rimView.layout(0, 0, r - l, b - t);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (rimDock) {
            rimWasAttached = true;
            host.syncRimHighlight();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (sourceLayout != null) {
            sourceLayout.unregisterGlass(this);
        }
        externalNode = null;
        if (pressAnimator != null) pressAnimator.cancel();
        if (rimView != null) rimView.stopTouch();
        if (backdropNode != null && Build.VERSION.SDK_INT >= 29) {
            backdropNode.discardDisplayList();
        }
        super.onDetachedFromWindow();
        if (rimDock) host.syncRimHighlight();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fillGradient = null;
        effectDirty = true;
        effectTier = -1;
    }

    private boolean drawBackdrop(Canvas canvas, int tier) {
        int w = getWidth(), h = getHeight();
        boolean useExternal = canSampleExternal();
        if (w <= 0 || h <= 0 || (!useExternal && sourceLayout == null)
                || Build.VERSION.SDK_INT < 29
                || !canvas.isHardwareAccelerated()) {
            return false;
        }
        RenderNode contentNode = useExternal
                ? externalNode
                : sourceLayout.contentNode();
        if (contentNode == null || !contentNode.hasDisplayList()) {
            return false;
        }
        float density = getResources().getDisplayMetrics().density;
        int wDp = Math.round(w / density);
        int hDp = Math.round(h / density);
        if (useExternal) {
            // External dialog backdrops are pre-recorded once per dialog open,
            // so allow larger modal cards without relaxing the per-frame cap.
            if (wDp <= 0 || hDp <= 0 || wDp > 1200 || hDp > 1800) {
                return false;
            }
        } else if (!LiquidGlass.backdropAreaAllowed(wDp, hDp)) {
            return false;
        }
        int margin = host.dp(LiquidGlass.MARGIN_X_DP);
        float scale = LiquidGlass.CAPTURE_SCALE;
        int[] rec = LiquidGlass.recordingSize(w, h, margin);
        int recW = rec[0], recH = rec[1];
        try {
            if (backdropNode == null) {
                backdropNode = new RenderNode("glass-backdrop");
            }
            backdropNode.setPosition(
                    Math.round(-margin * scale),
                    Math.round(-margin * scale),
                    Math.round((w + margin) * scale),
                    Math.round((h + margin) * scale));
            float dx, dy;
            if (useExternal) {
                getLocationOnScreen(selfLoc);
                dx = selfLoc[0] - externalSrcX;
                dy = selfLoc[1] - externalSrcY;
            } else if (getParent() != null
                    && getParent() == sourceLayout.getParent()) {
                dx = (getLeft() + getTranslationX())
                        - (sourceLayout.getLeft()
                                + sourceLayout.getTranslationX());
                dy = (getTop() + getTranslationY())
                        - (sourceLayout.getTop()
                                + sourceLayout.getTranslationY());
            } else {
                getLocationInWindow(selfLoc);
                sourceLayout.getLocationInWindow(srcLoc);
                dx = LiquidGlass.windowDelta(selfLoc[0], srcLoc[0]);
                dy = LiquidGlass.windowDelta(selfLoc[1], srcLoc[1]);
            }
            RecordingCanvas rc = backdropNode.beginRecording(recW, recH);
            try {
                rc.drawColor(forceDark ? host.readerBgColor() : host.bgColor());
                rc.scale(scale, scale);
                rc.translate(
                        LiquidGlass.backdropTranslate(margin, dx),
                        LiquidGlass.backdropTranslate(margin, dy));
                rc.drawRenderNode(contentNode);
            } finally {
                backdropNode.endRecording();
            }
            updateNodeEffect(tier, w, h, margin);
            if (nodeEffect != null && Build.VERSION.SDK_INT >= 31) {
                backdropNode.setRenderEffect(nodeEffect);
            }
            canvas.save();
            canvas.scale(1f / scale, 1f / scale);
            canvas.drawRenderNode(backdropNode);
            canvas.restore();
        } catch (Throwable t) {
            shaderFailed = true;
            return false;
        }
        return true;
    }

    private void updateNodeEffect(int tier, int w, int h, int margin) {
        if (Build.VERSION.SDK_INT < LiquidGlass.LIGHT_BLUR_MIN_SDK) {
            nodeEffect = null;
            return;
        }
        boolean wantLens = tier == LiquidGlass.TIER_REFRACTION
                && !shaderFailed
                && Build.VERSION.SDK_INT >= LiquidGlass.REFRACTION_MIN_SDK;
        boolean wantBlurShader = !wantLens && !shaderFailed
                && Build.VERSION.SDK_INT >= LiquidGlass.REFRACTION_MIN_SDK;
        int wantTier = wantLens ? LiquidGlass.TIER_REFRACTION
                : LiquidGlass.TIER_LIGHT_BLUR;
        if (!LiquidGlass.effectRebuildNeeded(effectDirty,
                nodeEffect != null, effectTier, wantTier,
                effectW, w, effectH, h)) {
            return;
        }
        try {
            if (wantLens) {
                if (lensShader == null) {
                    lensShader = new RuntimeShader(LiquidGlass.REFRACTION_SHADER);
                }
                bindLensUniforms(w, h, margin);
                nodeEffect = RenderEffect.createRuntimeShaderEffect(
                        lensShader, "content");
            } else if (wantBlurShader) {
                if (blurShader == null) {
                    blurShader = new RuntimeShader(LiquidGlass.BLUR_SHADER);
                }
                bindBlurUniforms(w, h, margin);
                nodeEffect = RenderEffect.createRuntimeShaderEffect(
                        blurShader, "content");
            } else {
                float blurMult = host.clearGlassStyle() ? 0.38f : 1.45f;
                float blur = LiquidGlass.scaledPx(
                        host.dp(LiquidGlass.BLUR_DP * blurMult));
                nodeEffect = RenderEffect.createBlurEffect(
                        blur, blur, Shader.TileMode.CLAMP);
            }
            effectTier = wantTier;
            effectW = w;
            effectH = h;
            effectDirty = false;
        } catch (Throwable t) {
            shaderFailed = true;
            nodeEffect = null;
            effectTier = -1;
            effectDirty = false;
        }
    }

    private float opacityFrac() {
        return Math.max(0f, Math.min(1f,
                (host.glassOpacity() - LiquidGlass.GLASS_OPACITY_MIN)
                        / (float) Math.max(1,
                                LiquidGlass.GLASS_OPACITY_MAX
                                        - LiquidGlass.GLASS_OPACITY_MIN)));
    }

    private void bindTintUniform(RuntimeShader shader) {
        boolean clear = host.clearGlassStyle();
        float t = opacityFrac();
        if (globeGlass) {
            if (dark()) {
                shader.setFloatUniform("tintColor",
                        0.055f, 0.060f, 0.070f,
                        clear ? (0.14f + t * 0.28f) : (0.30f + t * 0.42f));
            } else {
                shader.setFloatUniform("tintColor", 1f, 1f, 1f,
                        clear ? (0.06f + t * 0.20f) : (0.24f + t * 0.44f));
            }
        } else if (forceDark) {
            shader.setFloatUniform("tintColor",
                    ((LiquidGlass.DARK_SCRIM_RGB >> 16) & 0xFF) / 255f,
                    ((LiquidGlass.DARK_SCRIM_RGB >> 8) & 0xFF) / 255f,
                    (LiquidGlass.DARK_SCRIM_RGB & 0xFF) / 255f,
                    LiquidGlass.DARK_SCRIM_ALPHA);
        } else if (clear) {
            // High-transparency liquid crystal glass: very low fill alpha so
            // scrolled content stays vivid behind the dock/tab pill.
            if (dark()) {
                shader.setFloatUniform("tintColor",
                        0.045f, 0.052f, 0.064f, 0.08f + t * 0.34f);
            } else {
                shader.setFloatUniform("tintColor",
                        1f, 1f, 1f, 0.04f + t * 0.28f);
            }
        } else {
            // Frosted glass: rich soft milky/graphite tint scaling clearly
            // across the opacity slider (25%..95%).
            if (dark()) {
                shader.setFloatUniform("tintColor",
                        0.085f, 0.095f, 0.115f, 0.26f + t * 0.56f);
            } else {
                shader.setFloatUniform("tintColor",
                        1f, 1f, 1f, 0.28f + t * 0.52f);
            }
        }
    }

    private void bindBlurUniforms(int w, int h, int margin) {
        if (blurShader == null) return;
        float density = getResources().getDisplayMetrics().density;
        float sc = LiquidGlass.CAPTURE_SCALE;
        float blurMult = host.clearGlassStyle() ? 0.38f : 1.45f;
        blurShader.setFloatUniform("margin", margin * sc);
        blurShader.setFloatUniform("viewSize", w * sc, h * sc);
        blurShader.setFloatUniform("center", w / 2f * sc, h / 2f * sc);
        blurShader.setFloatUniform("halfSize", w / 2f * sc, h / 2f * sc);
        blurShader.setFloatUniform("radius",
                currentRadiusPx(Math.max(1, h)) * sc);
        blurShader.setFloatUniform("blurPx",
                LiquidGlass.BLUR_DP * blurMult * density * sc);
        bindTintUniform(blurShader);
    }

    private void bindLensUniforms(int w, int h, int margin) {
        if (lensShader == null) return;
        float density = getResources().getDisplayMetrics().density;
        float sc = LiquidGlass.CAPTURE_SCALE;
        float radius = currentRadiusPx(Math.max(1, h));
        float bevel = LiquidGlass.BEVEL_WIDTH_DP * density;
        boolean clear = host.clearGlassStyle();
        float blurMult = clear ? 0.38f : 1.45f;
        float refractMult = (clear ? 1.18f : 0.90f)
                * LiquidGlass.glassRefractionScale(host.glassRefraction());
        float dispScale = LiquidGlass.glassDispersionScale(host.glassRefraction());
        lensShader.setFloatUniform("margin", margin * sc);
        lensShader.setFloatUniform("viewSize", w * sc, h * sc);
        lensShader.setFloatUniform("center", w / 2f * sc, h / 2f * sc);
        lensShader.setFloatUniform("halfSize", w / 2f * sc, h / 2f * sc);
        lensShader.setFloatUniform("innerHalf",
                (w / 2f - radius) * sc,
                (h / 2f - radius) * sc);
        lensShader.setFloatUniform("radius", radius * sc);
        lensShader.setFloatUniform("bevel", bevel * sc);
        lensShader.setFloatUniform("invBevel", 1f / Math.max(1f, bevel * sc));
        lensShader.setFloatUniform("refractPx",
                LiquidGlass.REFRACTION_HEIGHT_DP * refractMult * density * sc);
        lensShader.setFloatUniform("blurPx",
                LiquidGlass.BLUR_DP * blurMult * density * sc);
        lensShader.setFloatUniform("falloff", LiquidGlass.REFRACTION_FALLOFF);
        double gB = Math.pow(5.0, -LiquidGlass.REFRACTION_FALLOFF);
        lensShader.setFloatUniform("invSlopeNorm",
                (float) (1.0 / (1.0 - gB)));
        lensShader.setFloatUniform("dispersion",
                LiquidGlass.DISPERSION_STRENGTH * dispScale);
        bindTintUniform(lensShader);
        lensShader.setFloatUniform("press", Motion.clamp01(pressProgress));
        lastBoundPress = pressProgress;
        // Live gravity-driven light direction so lens specular rotates with rim.
        float angleDeg = host.rimAngleDeg();
        float[] ld = LiquidGlass.rimLightDir(angleDeg);
        lensShader.setFloatUniform("lightDir", ld[0], ld[1]);
        lastBoundLightDeg = angleDeg;
        lensShader.setFloatUniform("specStrength",
                clear ? (dark() ? 0.32f : 0.45f)
                : dark() ? 0.48f
                : rimDock && LiquidGlass.rimMaterialActive(
                        host.realBlurEnabled(), forceGlass)
                        ? 0.95f : 1.15f);
    }

    private int styleFlagBits() {
        return (handleGlass ? 1 : 0)
                | (iconGlass ? 2 : 0)
                | (globeGlass ? 4 : 0)
                | (popupGlass ? 8 : 0)
                | (forceGlass ? 16 : 0)
                | (accentOutline ? 32 : 0);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = currentRadiusPx((int) h);
        int tier = tier();
        boolean sampling = (!externalBackdrop || canSampleExternal())
                && tier > LiquidGlass.TIER_TINT;
        if (sampling && drawBackdrop(canvas, tier)) {
            if ((tier == LiquidGlass.TIER_LIGHT_BLUR
                    && (shaderFailed || Build.VERSION.SDK_INT
                            < LiquidGlass.REFRACTION_MIN_SDK))
                    || shaderFailed) {
                barPaint.setStyle(Paint.Style.FILL);
                barPaint.setShader(null);
                barPaint.setColor(forceDark
                        ? Color.argb(Math.round(
                                LiquidGlass.DARK_SCRIM_ALPHA * 255f),
                                9, 12, 17)
                        : dark()
                        ? Color.argb(96, 9, 11, 16)
                        : Color.argb(64, 255, 255, 255));
                barRect.set(0, 0, w, h);
                canvas.drawRoundRect(barRect, r, r, barPaint);
            }
            super.onDraw(canvas);
            return;
        }
        boolean translucent = handleGlass || forceGlass
                || (externalBackdrop && host.realBlurEffective());
        boolean pressed = touching || pressProgress > 0.5f;
        boolean clearStyle = host.clearGlassStyle();
        int opacity = host.glassOpacity();
        float opT = opacityFrac();
        int topA = handleGlass ? 104
                : (externalBackdrop && translucent)
                ? (clearStyle
                        ? Math.round((dark() ? 88 : 66) + opT * 88)
                        : Math.round((dark() ? 156 : 162) + opT * 74))
                : translucent ? (clearStyle
                        ? Math.round((dark() ? 76 : 58) + opT * 92)
                        : Math.round((dark() ? 148 : 158) + opT * 84)) : 255;
        int baseA = handleGlass ? 128
                : (externalBackdrop && translucent)
                ? (clearStyle
                        ? Math.round((dark() ? 72 : 52) + opT * 84)
                        : Math.round((dark() ? 140 : 148) + opT * 76))
                : translucent ? (clearStyle
                        ? Math.round((dark() ? 64 : 46) + opT * 88)
                        : Math.round((dark() ? 136 : 146) + opT * 84)) : 255;
        if (globeGlass || popupGlass) {
            topA = clearStyle
                    ? Math.round((dark() ? 82 : 62) + opT * 86)
                    : Math.round((dark() ? 150 : 154) + opT * 78);
            baseA = clearStyle
                    ? Math.round((dark() ? 70 : 50) + opT * 82)
                    : Math.round((dark() ? 138 : 142) + opT * 80);
        } else if (iconGlass) {
            topA = Math.max(topA, dark() ? 140 : 180);
            baseA = Math.max(baseA, dark() ? 152 : 120);
        }
        int baseRgb = (forceDark ? host.readerBgColor() : host.bgColor())
                & 0xFFFFFF;
        // Neutral smoked-obsidian gradient stops in dark mode (soft graphite top
        // lift deepening into rich charcoal), matching the dark glass reference.
        int pseudoTop = dark() ? 0x282B31 : LiquidGlass.opaqueTopRgb(baseRgb, false);
        int pseudoBase = dark() ? 0x131519 : LiquidGlass.opaqueBaseRgb(baseRgb, false);
        int top = dark()
                ? Color.argb(topA,
                        (pseudoTop >> 16) & 0xFF,
                        (pseudoTop >> 8) & 0xFF,
                        pseudoTop & 0xFF)
                : (iconGlass || popupGlass || globeGlass
                        ? Color.argb(topA, 255, 255, 255)
                        : Color.argb(topA,
                                (pseudoTop >> 16) & 0xFF,
                                (pseudoTop >> 8) & 0xFF,
                                pseudoTop & 0xFF));
        int base = dark()
                ? Color.argb(baseA,
                        (pseudoBase >> 16) & 0xFF,
                        (pseudoBase >> 8) & 0xFF,
                        pseudoBase & 0xFF)
                : (popupGlass || globeGlass
                        ? Color.argb(baseA, 255, 255, 255)
                        : iconGlass
                                ? Color.argb(baseA, 235, 242, 250)
                                : Color.argb(baseA,
                                        (pseudoBase >> 16) & 0xFF,
                                        (pseudoBase >> 8) & 0xFF,
                                        pseudoBase & 0xFF));
        if (pressed && !translucent && !iconGlass) {
            int pTop = LiquidGlass.mixRgb(pseudoTop, baseRgb, 0.45f);
            int pBase = LiquidGlass.mixRgb(pseudoBase, baseRgb, 0.45f);
            top = Color.argb(topA,
                    (pTop >> 16) & 0xFF, (pTop >> 8) & 0xFF, pTop & 0xFF);
            base = Color.argb(baseA,
                    (pBase >> 16) & 0xFF, (pBase >> 8) & 0xFF, pBase & 0xFF);
        }
        int flags = styleFlagBits();
        boolean pressedState = pressed && !translucent;
        if (fillGradient == null
                || fillGradientH != (int) h
                || fillGradientBaseRgb != baseRgb
                || fillGradientOpacity != opacity
                || fillGradientFlags != flags
                || fillGradientDark != dark()
                || fillGradientTranslucent != translucent
                || fillGradientPressed != pressedState) {
            fillGradient = new LinearGradient(
                    0, 0, 0, h, top, base, Shader.TileMode.CLAMP);
            fillGradientH = (int) h;
            fillGradientBaseRgb = baseRgb;
            fillGradientOpacity = opacity;
            fillGradientFlags = flags;
            fillGradientDark = dark();
            fillGradientTranslucent = translucent;
            fillGradientPressed = pressedState;
        }
        barPaint.setStyle(Paint.Style.FILL);
        barPaint.setShader(fillGradient);
        barRect.set(0, 0, w, h);
        canvas.drawRoundRect(barRect, r, r, barPaint);
        barPaint.setShader(null);
        super.onDraw(canvas);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = currentRadiusPx((int) h);
        if (handleGlass) {
            int peak = Math.round((dark() ? 105f : 255f) * Math.max(0f,
                    Math.min(1f, highlightStrength)));
            if (!rimTouchActive()) {
                if (cachedHandleSweep == null
                        || cachedHandleSweepW != (int) w
                        || cachedHandleSweepH != (int) h
                        || cachedHandleSweepPeak != peak) {
                    cachedHandleSweep = new SweepGradient(
                            w / 2f, h / 2f,
                            new int[]{Color.argb(0, 255, 255, 255),
                                    Color.argb(peak, 255, 255, 255),
                                    Color.argb(0, 255, 255, 255),
                                    Color.argb(peak / 2, 255, 255, 255),
                                    Color.argb(0, 255, 255, 255)},
                            new float[]{0f, 0.18f, 0.42f, 0.68f, 1f});
                    cachedHandleSweepW = (int) w;
                    cachedHandleSweepH = (int) h;
                    cachedHandleSweepPeak = peak;
                }
                drawMatrix.setRotate(highlightPhase * 360f, w / 2f, h / 2f);
                cachedHandleSweep.setLocalMatrix(drawMatrix);
                barPaint.setStyle(Paint.Style.STROKE);
                barPaint.setShader(cachedHandleSweep);
                barPaint.setStrokeWidth(Math.max(0.85f, host.dp(dark() ? 0.65f : 1.6f)));
                float inset = barPaint.getStrokeWidth() / 2f;
                barRect.set(inset, inset, w - inset, h - inset);
                canvas.drawRoundRect(barRect, r, r, barPaint);
                barPaint.setShader(null);
            }
            return;
        }
        boolean clearStyle = host.clearGlassStyle();
        boolean translucent = handleGlass || forceGlass
                || (externalBackdrop && host.realBlurEffective())
                || tier() > LiquidGlass.TIER_TINT;
        if (clearStyle && translucent && !accentOutline) {
            if (diagRimShader == null
                    || cachedDiagW != (int) w || cachedDiagH != (int) h
                    || cachedDiagDark != dark()) {
                // Restrained hairline rim: whisper-thin neutral top-left &
                // bottom-right highlights that melt into dark obsidian.
                int cTL = dark() ? Color.argb(48, 240, 243, 248)
                        : Color.argb(120, 255, 255, 255);
                int cMid = dark() ? Color.argb(4, 255, 255, 255)
                        : Color.argb(12, 255, 255, 255);
                int cBR = dark() ? Color.argb(30, 235, 239, 245)
                        : Color.argb(80, 255, 255, 255);
                diagRimShader = new LinearGradient(
                        0, 0, w, h,
                        new int[]{cTL, cMid, cMid, cBR},
                        new float[]{0f, 0.35f, 0.65f, 1f},
                        Shader.TileMode.CLAMP);
                cachedDiagW = (int) w;
                cachedDiagH = (int) h;
                cachedDiagDark = dark();
            }
            barPaint.setStyle(Paint.Style.STROKE);
            barPaint.setStrokeWidth(Math.max(0.75f, host.dp(0.55f)));
            barPaint.setShader(diagRimShader);
            float inset = barPaint.getStrokeWidth() / 2f;
            barRect.set(inset, inset, w - inset, h - inset);
            canvas.drawRoundRect(barRect, r, r, barPaint);
            barPaint.setShader(null);
            return;
        }
        // Unified branch: crisp restrained rim stroke without harsh glow.
        if (iconGlass || popupGlass || globeGlass) {
            if (accentOutline) {
                int accent = host.accentColor();
                barPaint.setShader(null);
                barPaint.setStyle(Paint.Style.FILL);
                barPaint.setColor(Color.argb(dark() ? 26 : 34,
                        Color.red(accent), Color.green(accent),
                        Color.blue(accent)));
                barRect.set(0, 0, w, h);
                canvas.drawRoundRect(barRect, r, r, barPaint);
            }
            barPaint.setShader(null);
            barPaint.setStyle(Paint.Style.STROKE);
            barPaint.setStrokeWidth(accentOutline
                    ? Math.max(0.95f, host.dp(dark() ? 0.85f : 1.1f))
                    : Math.max(0.75f, host.dp(0.6f)));
            int accent = host.accentColor();
            barPaint.setColor(accentOutline
                    ? Color.argb(dark() ? 155 : 180,
                            Color.red(accent), Color.green(accent),
                            Color.blue(accent))
                    : dark()
                            ? Color.argb(48, 238, 242, 248)
                            : Color.argb(globeGlass || popupGlass
                                    ? LiquidGlass.homeGlassRimAlpha(false)
                                    : 190,
                                    255, 255, 255));
            barRect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f);
            canvas.drawRoundRect(barRect, r, r, barPaint);
            return;
        }
        if (rimTouchActive()) return;
        if (accentOutline) {
            int accent = host.accentColor();
            barPaint.setShader(null);
            barPaint.setStyle(Paint.Style.FILL);
            barPaint.setColor(Color.argb(dark() ? 46 : 30,
                    Color.red(accent), Color.green(accent),
                    Color.blue(accent)));
            barRect.set(0, 0, w, h);
            canvas.drawRoundRect(barRect, r, r, barPaint);
        }
        barPaint.setStyle(Paint.Style.STROKE);
        barPaint.setShader(null);
        barPaint.setStrokeWidth(accentOutline
                ? Math.max(1.3f, host.dp(1.1f))
                : Math.max(1f, host.dp(0.75f)));
        int accent = host.accentColor();
        barPaint.setColor(accentOutline
                ? Color.argb(dark() ? 200 : 180,
                        Color.red(accent), Color.green(accent),
                        Color.blue(accent))
                : forceDark ? Color.rgb(52, 60, 74)
                : host.strokeColor());
        barRect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f);
        canvas.drawRoundRect(barRect, r, r, barPaint);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touching = true;
                animatePress(1f);
                if (rimTouchActive()) {
                    rimView.touchDown(ev.getX(), ev.getY());
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (rimTouchActive()) {
                    rimView.touchMove(ev.getX(), ev.getY());
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                touching = false;
                animatePress(0f);
                if (rimTouchActive()) {
                    rimView.touchUp();
                }
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    public void animatePress(final float target) {
        if (!MotionFx.enabled(getContext())) {
            if (pressAnimator != null) pressAnimator.cancel();
            pressSpring.snap(target);
            setPressProgress(target);
            return;
        }
        pressSpring.setTarget(target);
        if (pressAnimator != null && pressAnimator.isRunning()) {
            return;
        }
        lastSpringPlayMs = 0L;
        pressAnimator = ValueAnimator.ofFloat(0f, 1f);
        pressAnimator.setDuration(1200);
        pressAnimator.setInterpolator(new LinearInterpolator());
        pressAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                long play = a.getCurrentPlayTime();
                float dt = lastSpringPlayMs == 0L ? 0.016f
                        : (play - lastSpringPlayMs) / 1000f;
                lastSpringPlayMs = play;
                setPressProgress(pressSpring.step(dt));
                if (pressSpring.isSettled()) a.cancel();
            }
        });
        pressAnimator.start();
    }

    private void setPressProgress(float progress) {
        pressProgress = progress;
        if (LiquidGlass.pressRebuildNeeded(progress, lastBoundPress)) {
            effectDirty = true;
        }
        if (pressExpandEnabled) {
            float expand = LiquidGlass.expandScale(progress);
            setScaleX(expand);
            setScaleY(expand);
            setTranslationX(0f);
            setTranslationY(0f);
            float content = LiquidGlass.contentScale(progress);
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child == rimView) continue;
                child.setScaleX(content);
                child.setScaleY(content);
            }
        } else {
            setScaleX(1f);
            setScaleY(1f);
            setTranslationX(0f);
            setTranslationY(0f);
        }
        invalidateOutline();
        invalidate();
    }

    public void entranceElastic() {
        setScaleX(1f);
        setScaleY(1f);
        setTranslationX(0f);
        setTranslationY(0f);
        if (!MotionFx.enabled(getContext())) {
            setAlpha(1f);
            return;
        }
        setAlpha(0.96f);
        animate().alpha(1f)
                .setDuration(MotionFx.duration(
                        getContext(), LiquidGlass.ELASTIC_MS))
                .setInterpolator(MotionFx.glassElasticInterpolator())
                .start();
    }
}
