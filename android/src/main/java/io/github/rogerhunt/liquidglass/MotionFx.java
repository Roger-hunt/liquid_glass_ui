package io.github.rogerhunt.liquidglass;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Android View helpers for liquid-glass micro-animations. Everything here animates
 * only alpha / translation / scale (never layout params), uses a hardware
 * layer only for the duration of an animation, cancels when a view
 * detaches, and lands instantly when the system animator duration scale
 * is 0. All durations/easing come from {@link Motion}.
 */
public final class MotionFx {
    private MotionFx() {}

    private static final DecelerateInterpolator DECEL = new DecelerateInterpolator();

    /**
     * Reference liquid-glass easing: cubic-bezier(.175,.885,.32,2.2)
     * with elastic overshoot, solved in {@link LiquidGlass}.
     */
    public static android.view.animation.Interpolator
            glassElasticInterpolator() {
        return new android.view.animation.Interpolator() {
            @Override public float getInterpolation(float input) {
                return LiquidGlass.glassElastic(input);
            }
        };
    }
    private static volatile boolean userAnimationsEnabled = true;

    /** Toggle in-app animations independently of system animator scale. */
    public static void setUserAnimationsEnabled(boolean enabled) {
        userAnimationsEnabled = enabled;
    }

    public static boolean isUserAnimationsEnabled() {
        return userAnimationsEnabled;
    }

    private static final Set<View> DETACH_GUARDED =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());

    /** System animator duration scale (1 = normal, 0 = animations off). */
    public static float animatorScale(Context ctx) {
        try {
            return Settings.Global.getFloat(ctx.getContentResolver(),
                    "animator_duration_scale", 1f);
        } catch (Exception e) {
            return 1f;
        }
    }

    public static boolean enabled(Context ctx) {
        if (!userAnimationsEnabled) return false;
        return Motion.scaledDuration(1, animatorScale(ctx)) > 0;
    }

    public static long duration(Context ctx, long baseMs) {
        return enabled(ctx) ? Motion.scaledDuration(baseMs, animatorScale(ctx)) : 0;
    }

    private static float dp(View v, float value) {
        return value * v.getResources().getDisplayMetrics().density;
    }

    /** Cancel a view's property animation when it leaves the window. */
    public static void cancelOnDetach(final View v) {
        if (v == null || DETACH_GUARDED.contains(v)) return;
        DETACH_GUARDED.add(v);
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void onViewDetachedFromWindow(View view) {
                view.animate().cancel();
                view.setLayerType(View.LAYER_TYPE_NONE, null);
            }
        });
    }

    private static void clearLayer(View v) {
        v.setLayerType(View.LAYER_TYPE_NONE, null);
    }

    /**
     * Animation generation per view: starting a new
     * animation supersedes the old one, whose end/cancel callback
     * must not reset the new animation's start values. Only the
     * current generation may settle the view.
     */
    private static final Map<View, Integer> GENERATION =
            Collections.synchronizedMap(new WeakHashMap<View, Integer>());

    private static int nextGeneration(View v) {
        Integer g = GENERATION.get(v);
        int next = g == null ? 1 : g + 1;
        GENERATION.put(v, next);
        return next;
    }

    private static boolean isCurrent(View v, int generation) {
        Integer g = GENERATION.get(v);
        return g != null && g == generation;
    }

    /** Land a view exactly on the settled identity, layer cleared. */
    public static void settle(View v) {
        if (v == null) return;
        v.setAlpha(Motion.SETTLED_ALPHA);
        v.setTranslationY(0f);
        v.setScaleX(Motion.SETTLED_SCALE);
        v.setScaleY(Motion.SETTLED_SCALE);
        clearLayer(v);
    }

    /**
     * End/cancel listener that deterministically settles the view
     * (alpha 1, no offset, no scale, no hardware layer) unless a
     * newer animation has superseded this one. This is the ghost
     * fix: a cancelled or interrupted fade can no longer leave a
     * translucent offset copy of the header/grid behind.
     */
    private static AnimatorListenerAdapter settleOnDone(
            final View v, final int generation) {
        return new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (isCurrent(v, generation)) settle(v);
            }
            @Override public void onAnimationCancel(Animator animation) {
                if (isCurrent(v, generation)) settle(v);
            }
        };
    }

    /**
     * Screen enter: fade in while rising a few dp. {@code direction} > 0
     * is forward navigation, < 0 is back (content settles from slightly
     * above instead, giving a reverse feel in a single-Activity app).
     */
    public static void enterScreen(View root, int direction) {
        if (root == null) return;
        cancelOnDetach(root);
        int generation = nextGeneration(root);
        root.animate().cancel();
        if (!enabled(root.getContext())) {
            settle(root);
            return;
        }
        root.setAlpha(Motion.ENTER_FROM_ALPHA);
        root.setTranslationY(dp(root, Motion.RISE_DP) * (direction < 0 ? -0.6f : 1f));
        // No hardware layer: it would snapshot the whole screen,
        // freezing any liquid-glass backdrop inside it.
        // Alpha/translation are RenderNode properties, already
        // composited on the GPU.
        clearLayer(root);
        root.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(duration(root.getContext(), Motion.SCREEN_MS))
                .setInterpolator(DECEL)
                .setListener(settleOnDone(root, generation))
                .start();
    }

    /** One item fading in while rising, after a stagger delay. */
    public static void fadeRise(final View v, long delayMs) {
        if (v == null) return;
        cancelOnDetach(v);
        int generation = nextGeneration(v);
        v.animate().cancel();
        if (!enabled(v.getContext())) {
            settle(v);
            return;
        }
        v.setAlpha(Motion.ITEM_FROM_ALPHA);
        v.setTranslationY(dp(v, Motion.ITEM_RISE_DP));
        v.setScaleX(0.995f);
        v.setScaleY(0.995f);
        // No hardware layer: alpha/translation/scale are RenderNode
        // properties; a layer snapshot of a large container (grid,
        // header) froze stale content and read as a ghost layer.
        clearLayer(v);
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(Motion.scaledDuration(delayMs, animatorScale(v.getContext())))
                .setDuration(duration(v.getContext(), Motion.ITEM_MS))
                .setInterpolator(DECEL)
                .setListener(settleOnDone(v, generation))
                .start();
    }

    /** Stagger the first {@code maxItems} children of a container in. */
    public static void stagger(ViewGroup group, int maxItems) {
        if (group == null) return;
        int n = Math.min(group.getChildCount(), Math.max(0, maxItems));
        for (int i = 0; i < n; i++) {
            fadeRise(group.getChildAt(i), Motion.staggerDelay(i));
        }
    }

    /** Plain fade-in (images arriving, retry buttons, dialogs). */
    public static void fadeIn(final View v, long baseMs) {
        if (v == null) return;
        cancelOnDetach(v);
        int generation = nextGeneration(v);
        v.animate().cancel();
        if (!enabled(v.getContext())) {
            settle(v);
            return;
        }
        v.setAlpha(Motion.ITEM_FROM_ALPHA);
        // No hardware layer (glass backdrop must stay live).
        clearLayer(v);
        v.animate()
                .alpha(1f)
                .setDuration(duration(v.getContext(), baseMs))
                .setInterpolator(DECEL)
                .setListener(settleOnDone(v, generation))
                .start();
    }

    /** Fade out, then run {@code end} (e.g. set GONE / remove the row). */
    public static void fadeOut(final View v, final Runnable end) {
        if (v == null) {
            if (end != null) end.run();
            return;
        }
        cancelOnDetach(v);
        final int generation = nextGeneration(v);
        v.animate().cancel();
        if (!enabled(v.getContext())) {
            v.setAlpha(0f);
            clearLayer(v);
            if (end != null) end.run();
            return;
        }
        // No hardware layer (glass backdrop must stay live).
        clearLayer(v);
        final boolean[] ran = {false};
        v.animate()
                .alpha(0f)
                .setDuration(duration(v.getContext(), Motion.FADE_MS))
                .setInterpolator(DECEL)
                .setListener(new AnimatorListenerAdapter() {
                    private void finish() {
                        if (ran[0] || !isCurrent(v, generation)) return;
                        ran[0] = true;
                        v.setAlpha(0f);
                        clearLayer(v);
                        if (end != null) end.run();
                    }
                    @Override public void onAnimationEnd(Animator a) {
                        finish();
                    }
                    @Override public void onAnimationCancel(Animator a) {
                        finish();
                    }
                })
                .start();
    }

    /**
     * Press feedback: scale to {@link Motion#PRESS_SCALE} while touched,
     * spring back on release/cancel. The touch listener never consumes,
     * so clicks and ripples keep working exactly as before.
     */
    public static void press(final View v) {
        if (v == null) return;
        cancelOnDetach(v);
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    scaleTo(view, Motion.PRESS_SCALE);
                } else if (action == MotionEvent.ACTION_MOVE) {
                    // Finger slid off the button: release the
                    // press look instead of holding it shrunk.
                    float x = event.getX(), y = event.getY();
                    if (x < 0f || y < 0f
                            || x > view.getWidth()
                            || y > view.getHeight()) {
                        scaleTo(view, 1f);
                    }
                } else if (action == MotionEvent.ACTION_UP
                        || action == MotionEvent.ACTION_CANCEL
                        || action == MotionEvent.ACTION_POINTER_UP) {
                    scaleTo(view, 1f);
                }
                return false;
            }
        });
    }

    private static void scaleTo(final View v, float scale) {
        if (!enabled(v.getContext())) {
            // Animations off: no scale at all. Snapping to the
            // press scale in one frame was itself a flash.
            v.animate().cancel();
            v.setScaleX(1f);
            v.setScaleY(1f);
            return;
        }
        // Listener cleared: a settleOnDone left over from an
        // enter/fade on the same ViewPropertyAnimator would
        // otherwise fire at press end and snap alpha/scale.
        v.animate()
                .setListener(null)
                .scaleX(scale)
                .scaleY(scale)
                .setDuration(duration(v.getContext(), Motion.PRESS_MS))
                .setInterpolator(DECEL)
                .start();
    }

    /** Cross-fade a status label to new text instead of snapping. */
    public static void crossFadeText(final TextView view, final String text) {
        if (view == null) return;
        if (text == null ? view.getText() == null
                : text.contentEquals(view.getText())) return;
        cancelOnDetach(view);
        final int generation = nextGeneration(view);
        view.animate().cancel();
        if (!enabled(view.getContext())) {
            view.setText(text);
            settle(view);
            return;
        }
        view.animate()
                .alpha(0f)
                .setDuration(duration(view.getContext(), Motion.FADE_MS / 2))
                .setInterpolator(DECEL)
                .setListener(new AnimatorListenerAdapter() {
                    private boolean swapped = false;
                    private void swap() {
                        if (swapped || !isCurrent(view, generation)) return;
                        swapped = true;
                        view.setText(text);
                        view.animate()
                                .alpha(1f)
                                .setDuration(duration(view.getContext(),
                                        Motion.FADE_MS / 2))
                                .setInterpolator(DECEL)
                                .setListener(settleOnDone(view, generation))
                                .start();
                    }
                    @Override public void onAnimationEnd(Animator a) {
                        swap();
                    }
                    @Override public void onAnimationCancel(Animator a) {
                        // Interrupted mid-fade: text + alpha settle
                        // now instead of leaving a translucent label.
                        if (!isCurrent(view, generation)) return;
                        swapped = true;
                        view.setText(text);
                        settle(view);
                    }
                })
                .start();
    }

    /**
     * Breathing alpha for a loading placeholder. Returns the animator so
     * the caller can cancel it when content arrives; null when system
     * animations are off (placeholder just sits at a steady alpha).
     */
    public static ObjectAnimator breathing(final View v) {
        if (v == null) return null;
        cancelOnDetach(v);
        if (!enabled(v.getContext())) {
            v.setAlpha(0.9f);
            return null;
        }
        ObjectAnimator anim = ObjectAnimator.ofFloat(v, "alpha",
                Motion.breathAlpha(0f, 0.75f), 1f);
        anim.setDuration(duration(v.getContext(), Motion.BREATH_MS));
        anim.setRepeatMode(ValueAnimator.REVERSE);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(DECEL);
        anim.start();
        return anim;
    }

    public static void stopBreathing(ObjectAnimator anim, View v) {
        if (anim != null) anim.cancel();
        if (v != null) v.setAlpha(1f);
    }
}
