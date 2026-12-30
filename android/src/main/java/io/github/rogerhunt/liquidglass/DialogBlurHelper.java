package io.github.rogerhunt.liquidglass;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import java.util.WeakHashMap;

/**
 * Reference-counted GPU blur + matched frosted backdrop RenderNode helper for
 * dialog/modal windows.
 *
 * Cross-window FLAG_BLUR_BEHIND is silently dropped on some OEM ROMs
 * (e.g. OriginOS / Android 17) and when power-saving disables cross-window
 * blur. On API 31+, this applies RenderEffect.createBlurEffect directly to
 * the underlying Activity content root (skipping WebView roots tagged
 * "no-backdrop-capture") and keeps a reference count so nested dialogs never
 * prematurely clear the blur. Before applying the blur effect, it records
 * the crisp content root once into a shared raw RenderNode; each dialog
 * Handle then wraps it in a per-dialog blurred + dimmed + scrimmed composite
 * RenderNode so GlassBar refraction bends the frosted modal backdrop itself
 * instead of punching a sharp "window" through the blur.
 */
public final class DialogBlurHelper {
    private DialogBlurHelper() {}

    private static final class SharedState {
        int refCount;
        RenderNode rawNode;
        int srcX;
        int srcY;
        int srcW;
        int srcH;
    }

    private static final WeakHashMap<View, SharedState> STATES =
            new WeakHashMap<View, SharedState>();

    public static final class Handle {
        private final View target;
        private final SharedState state;
        private final RenderNode blurredNode;
        private final RenderNode compositeNode;
        private boolean released = false;

        Handle(View target, SharedState state,
               RenderNode blurredNode, RenderNode compositeNode) {
            this.target = target;
            this.state = state;
            this.blurredNode = blurredNode;
            this.compositeNode = compositeNode;
        }

        public void attachGlassTree(View root) {
            if (released || root == null || state == null
                    || Build.VERSION.SDK_INT < 29) {
                return;
            }
            RenderNode src = compositeNode != null ? compositeNode : state.rawNode;
            if (src == null || !src.hasDisplayList()) {
                return;
            }
            attachRecursive(root, src,
                    state.srcX, state.srcY, state.srcW, state.srcH);
        }

        public void release() {
            if (released || target == null || state == null) return;
            released = true;
            if (Build.VERSION.SDK_INT >= 29) {
                if (compositeNode != null) {
                    try { compositeNode.discardDisplayList(); } catch (Throwable ignored) {}
                }
                if (blurredNode != null) {
                    try { blurredNode.discardDisplayList(); } catch (Throwable ignored) {}
                }
            }
            if (Build.VERSION.SDK_INT < LiquidGlass.LIGHT_BLUR_MIN_SDK) return;
            state.refCount -= 1;
            if (state.refCount <= 0) {
                STATES.remove(target);
                try {
                    target.setRenderEffect(null);
                } catch (Throwable ignored) {}
                if (state.rawNode != null && Build.VERSION.SDK_INT >= 29) {
                    try {
                        state.rawNode.discardDisplayList();
                    } catch (Throwable ignored) {}
                    state.rawNode = null;
                }
            }
        }
    }

    private static void attachRecursive(View view, RenderNode node,
                                        int srcX, int srcY, int srcW, int srcH) {
        if (view instanceof GlassBar) {
            ((GlassBar) view).setExternalRenderNode(node, srcX, srcY, srcW, srcH);
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0, n = vg.getChildCount(); i < n; i++) {
                attachRecursive(vg.getChildAt(i), node, srcX, srcY, srcW, srcH);
            }
        }
    }

    public static void invalidateGlassTree(View root) {
        if (root == null) return;
        if (root instanceof GlassBar) {
            root.invalidate();
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0, n = vg.getChildCount(); i < n; i++) {
                invalidateGlassTree(vg.getChildAt(i));
            }
        }
    }

    public static int fullscreenDialogTheme(Activity activity) {
        if (activity != null) {
            int res = activity.getResources().getIdentifier(
                    "FullscreenGlassDialogTheme", "style",
                    activity.getPackageName());
            if (res != 0) return res;
        }
        return android.R.style.Theme_Material_NoActionBar;
    }

    public static Handle acquire(Activity activity, View preferredTarget,
                          float blurDp, Window dialogWindow) {
        return acquire(activity, preferredTarget, blurDp, dialogWindow, 0f, 0);
    }

    public static Handle acquire(Activity activity, View preferredTarget,
                          float blurDp, Window dialogWindow,
                          float dimAmount, int scrimColor) {
        int blurPx = Math.max(1, Math.round(
                blurDp * activity.getResources().getDisplayMetrics().density));
        if (dialogWindow != null) {
            dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        if (Build.VERSION.SDK_INT < LiquidGlass.LIGHT_BLUR_MIN_SDK) {
            return new Handle(null, null, null, null);
        }
        View target = preferredTarget != null ? preferredTarget : contentChild(activity);
        if (target != null && !"no-backdrop-capture".equals(target.getTag())) {
            try {
                SharedState state = STATES.get(target);
                if (state == null) {
                    state = new SharedState();
                    captureCrispBackdrop(target, state);
                    target.setRenderEffect(RenderEffect.createBlurEffect(
                            blurPx, blurPx, Shader.TileMode.CLAMP));
                    STATES.put(target, state);
                }
                RenderNode blurredNode = null;
                RenderNode compositeNode = null;
                if (state.rawNode != null && state.rawNode.hasDisplayList()) {
                    try {
                        blurredNode = new RenderNode("dialog-glass-blurred");
                        blurredNode.setPosition(0, 0, state.srcW, state.srcH);
                        RecordingCanvas brc = blurredNode.beginRecording(state.srcW, state.srcH);
                        try {
                            brc.drawRenderNode(state.rawNode);
                        } finally {
                            blurredNode.endRecording();
                        }
                        blurredNode.setRenderEffect(RenderEffect.createBlurEffect(
                                blurPx, blurPx, Shader.TileMode.CLAMP));

                        compositeNode = new RenderNode("dialog-glass-composite");
                        compositeNode.setPosition(0, 0, state.srcW, state.srcH);
                        RecordingCanvas crc = compositeNode.beginRecording(state.srcW, state.srcH);
                        try {
                            crc.drawRenderNode(blurredNode);
                            int dimAlpha = Math.min(255, Math.max(0,
                                    Math.round(dimAmount * 255f)));
                            if (dimAlpha > 0) {
                                crc.drawColor(Color.argb(dimAlpha, 0, 0, 0));
                            }
                            if (scrimColor != 0) {
                                crc.drawColor(scrimColor);
                            }
                        } finally {
                            compositeNode.endRecording();
                        }
                    } catch (Throwable ignored) {
                        if (compositeNode != null) {
                            try { compositeNode.discardDisplayList(); } catch (Throwable ignored2) {}
                            compositeNode = null;
                        }
                        if (blurredNode != null) {
                            try { blurredNode.discardDisplayList(); } catch (Throwable ignored2) {}
                            blurredNode = null;
                        }
                    }
                }
                state.refCount += 1;
                return new Handle(target, state, blurredNode, compositeNode);
            } catch (Throwable ignored) {
                // Fall back to window blur-behind below.
            }
        }
        if (dialogWindow != null) {
            try {
                dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                WindowManager.LayoutParams lp = dialogWindow.getAttributes();
                lp.setBlurBehindRadius(blurPx);
                dialogWindow.setAttributes(lp);
            } catch (Throwable ignored) {}
        }
        return new Handle(null, null, null, null);
    }

    private static void captureCrispBackdrop(View target, SharedState state) {
        if (Build.VERSION.SDK_INT < 29) return;
        int w = target.getWidth();
        int h = target.getHeight();
        if (w <= 0 || h <= 0) return;
        try {
            int[] loc = new int[2];
            target.getLocationOnScreen(loc);
            RenderNode node = new RenderNode("dialog-glass-raw");
            node.setPosition(0, 0, w, h);
            RecordingCanvas rc = node.beginRecording(w, h);
            try {
                target.draw(rc);
            } finally {
                node.endRecording();
            }
            if (node.hasDisplayList()) {
                state.rawNode = node;
                state.srcX = loc[0];
                state.srcY = loc[1];
                state.srcW = w;
                state.srcH = h;
            }
        } catch (Throwable ignored) {
            state.rawNode = null;
        }
    }

    private static View contentChild(Activity activity) {
        if (activity == null) return null;
        View content = activity.findViewById(android.R.id.content);
        if (content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0) {
            return ((ViewGroup) content).getChildAt(0);
        }
        return null;
    }
}
