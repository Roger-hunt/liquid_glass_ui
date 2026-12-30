package io.github.rogerhunt.liquidglass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared backdrop capture source for liquid-glass bars.
 *
 * Wraps screen content underneath glass bars and single-pass
 * records it into a shared RenderNode when sampling is active,
 * so every observing GlassBar reads from the same display list
 * without sibling traversal.
 */
public final class BackdropSourceLayout extends FrameLayout {
    private final RenderNode contentNode;
    private final List<GlassBar> glassObservers = new ArrayList<GlassBar>();
    private boolean captureEnabled = false;
    private int bgColor;
    private boolean contentDirty = true;
    private boolean notifyPending = false;
    private long lastActiveMs = 0L;

    public BackdropSourceLayout(Context context, int bgColor) {
        super(context);
        this.bgColor = bgColor;
        setBackgroundColor(bgColor);
        contentNode = Build.VERSION.SDK_INT >= 29
                ? new RenderNode("BackdropSource")
                : null;
    }

    public void setBgColor(int color) {
        if (this.bgColor != color) {
            this.bgColor = color;
            setBackgroundColor(color);
            contentDirty = true;
            invalidate();
        }
    }

    public void setCaptureEnabled(boolean enabled) {
        boolean next = enabled && contentNode != null;
        if (captureEnabled != next) {
            captureEnabled = next;
            contentDirty = true;
            invalidate();
            notifyObservers();
        }
    }

    public long lastActiveMs() {
        return lastActiveMs;
    }

    /** A glass bar became visible again: refresh capture. */
    public void requestCaptureRefresh() {
        contentDirty = true;
        if (captureEnabled) {
            invalidate();
            notifyObservers();
        }
    }

    private boolean hasVisibleGlass() {
        for (int i = 0, n = glassObservers.size(); i < n; i++) {
            GlassBar bar = glassObservers.get(i);
            if (LiquidGlass.glassCountsForCapture(
                    bar.getVisibility() == View.VISIBLE,
                    bar.getAlpha())) {
                return true;
            }
        }
        return false;
    }

    public boolean isCaptureEnabled() {
        return captureEnabled;
    }

    /** Any forced-glass observer. */
    public boolean hasForcedGlass() {
        for (int i = 0, n = glassObservers.size(); i < n; i++) {
            if (glassObservers.get(i).forceGlass) return true;
        }
        return false;
    }

    public RenderNode contentNode() {
        return contentNode;
    }

    public void registerGlass(GlassBar bar) {
        if (!glassObservers.contains(bar)) {
            glassObservers.add(bar);
        }
    }

    public void unregisterGlass(GlassBar bar) {
        glassObservers.remove(bar);
    }

    /**
     * Recursively attach every non-external GlassBar inside {@code root}
     * (excluding views inside this source itself if {@code skipSelf} is true)
     * to {@code source}, so nested bars also sample live backdrops.
     */
    public static void attachAllGlass(View root, BackdropSourceLayout source) {
        if (root == null || source == null) return;
        if (root == source) return;
        if (root instanceof GlassBar) {
            GlassBar bar = (GlassBar) root;
            if (!bar.externalBackdrop) {
                bar.attachSource(source);
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0, n = vg.getChildCount(); i < n; i++) {
                attachAllGlass(vg.getChildAt(i), source);
            }
        }
    }

    @Override
    public void onDescendantInvalidated(View child, View target) {
        super.onDescendantInvalidated(child, target);
        contentDirty = true;
        lastActiveMs = SystemClock.uptimeMillis();
        if (LiquidGlass.notifyDecision(captureEnabled,
                notifyPending, hasVisibleGlass())) {
            notifyPending = true;
            invalidate();
            notifyObservers();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        contentDirty = true;
    }

    private void notifyObservers() {
        for (int i = 0, n = glassObservers.size(); i < n; i++) {
            GlassBar bar = glassObservers.get(i);
            if (LiquidGlass.descendantInvalidatedNotifies(
                    captureEnabled,
                    bar.getVisibility() == View.VISIBLE)) {
                bar.invalidate();
            }
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (!captureEnabled || contentNode == null
                || !canvas.isHardwareAccelerated()
                || !hasVisibleGlass()) {
            super.dispatchDraw(canvas);
            notifyPending = false;
            return;
        }
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) {
            super.dispatchDraw(canvas);
            notifyPending = false;
            return;
        }
        if (LiquidGlass.contentRecordNeeded(captureEnabled,
                true, contentDirty,
                contentNode.hasDisplayList())) {
            contentDirty = false;
            contentNode.setPosition(0, 0, w, h);
            RecordingCanvas rc = contentNode.beginRecording(w, h);
            try {
                rc.drawColor(bgColor);
                super.dispatchDraw(rc);
            } finally {
                contentNode.endRecording();
            }
        }
        canvas.drawRenderNode(contentNode);
        notifyPending = false;
    }

    @Override
    protected void onDetachedFromWindow() {
        glassObservers.clear();
        if (contentNode != null && Build.VERSION.SDK_INT >= 29) {
            contentNode.discardDisplayList();
        }
        super.onDetachedFromWindow();
    }
}
