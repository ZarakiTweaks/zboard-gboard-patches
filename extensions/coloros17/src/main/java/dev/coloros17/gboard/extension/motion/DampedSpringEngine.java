package dev.coloros17.gboard.extension.motion;

import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.graphics.drawable.Drawable;

import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.WeakHashMap;

import dev.coloros17.gboard.extension.drawable.CouiActionKeyDrawable;
import dev.coloros17.gboard.extension.drawable.CouiGlassKeyDrawable;
import dev.coloros17.gboard.extension.theme.ColorOs17Prefs;

/**
 * Single-Choreographer 120fps Damped Harmonic Spring Engine for ColorOS 17 key press physics.
 * Implements COUI-Kit's CouiPressMotion (area & aspect-ratio calibrated squeeze + elastic rebound)
 * and CouiSpotlight (snappy bloom + soft expanding glow decay) with zero idle CPU cost.
 */
public final class DampedSpringEngine implements Choreographer.FrameCallback {
    private static final DampedSpringEngine INSTANCE = new DampedSpringEngine();

    private final WeakHashMap<View, KeyAnimState> activeKeys = new WeakHashMap<>();
    private boolean frameScheduled;
    private long lastFrameNanos;

    private DampedSpringEngine() {
    }

    public static DampedSpringEngine get() {
        return INSTANCE;
    }

    public void onKeyPress(
            View keyView,
            boolean pressed,
            boolean enableSpring,
            boolean enableSpotlight,
            int springStrength) {
        if (keyView == null) return;
        KeyAnimState state = activeKeys.get(keyView);
        if (state == null) {
            if (!pressed) return;
            state = new KeyAnimState(keyView);
            activeKeys.put(keyView, state);
        }

        int w = keyView.getWidth();
        int h = keyView.getHeight();
        float density = keyView.getResources().getDisplayMetrics().density;

        if (enableSpring && w > 0 && h > 0) {
            keyView.setPivotX(w * 0.5f);
            keyView.setPivotY(h * 0.5f);
            if (pressed) {
                float targetScale = computeCouiPressTargetScale(w, h, density, springStrength);
                state.scaleTarget = targetScale;
                state.scaleResponse = 0.16f;
                state.scaleBounce = 0.0f;
                state.springActive = true;
            } else {
                state.scaleTarget = 1.0f;
                state.scaleResponse = springStrength == ColorOs17Prefs.SPRING_BOUNCY ? 0.36f : 0.30f;
                state.scaleBounce = springStrength == ColorOs17Prefs.SPRING_SUBTLE ? 0.20f
                        : (springStrength == ColorOs17Prefs.SPRING_BOUNCY ? 0.48f : 0.35f);
                state.springActive = true;
            }
        } else {
            state.scaleValue = 1.0f;
            state.scaleTarget = 1.0f;
            state.scaleVelocity = 0.0f;
            state.springActive = false;
            keyView.setScaleX(1.0f);
            keyView.setScaleY(1.0f);
        }

        if (enableSpotlight && w > 0 && h > 0) {
            state.maxDim = Math.max(w, h);
            if (pressed) {
                state.spotTarget = 1.0f;
                state.spotResponse = 0.14f;
                state.spotExtinguishing = false;
                state.spotActive = true;
            } else {
                state.spotTarget = 0.0f;
                state.spotResponse = 0.36f;
                state.spotExtinguishing = true;
                state.spotActive = true;
            }
        } else if (!pressed && state.spotValue > 0f) {
            state.spotValue = 0f;
            state.spotTarget = 0f;
            state.spotActive = false;
            applySpotlightToKeyDrawables(keyView, 0f, 0f);
        }

        scheduleFrameIfNeeded();
    }

    public void updateHotspot(View keyView, float x, float y) {
        if (keyView == null) return;
        propagateHotspot(keyView, x, y);
    }

    /**
     * Port of COUI-Kit's CouiPressMotion area & aspect-ratio scale calibration:
     * Small letter keys compress slightly deeper (~0.90x); wider keys (spacebar/Enter)
     * compress subtler (~0.94-0.96x) so typing feels physically weighted rather than mushy.
     */
    private static float computeCouiPressTargetScale(int width, int height, float density, int strength) {
        float w = (float) width;
        float h = (float) height;
        float minArea = 24f * density * 24f * density;
        float maxArea = 150f * density * 150f * density;
        float areaProgress = clamp01((w * h - minArea) / Math.max(1f, maxArea - minArea));
        // Cubic ease-out matching PathInterpolator(0, 0, 0, 1)
        float easedArea = 1f - (1f - areaProgress) * (1f - areaProgress) * (1f - areaProgress);
        float areaScale = 0.88f + 0.09f * easedArea;

        float aspect = Math.max(w, h) / Math.max(1f, Math.min(w, h));
        float target;
        if (aspect > 2.0f) {
            float ap = clamp01((aspect - 2f) / 10f);
            float easedAspect = 1f - (1f - ap) * (1f - ap) * (1f - ap);
            float aspectScale = 0.90f + 0.08f * easedAspect;
            target = (areaScale + aspectScale) * 0.5f;
        } else {
            target = areaScale;
        }

        float delta = 1f - target;
        if (strength == ColorOs17Prefs.SPRING_SUBTLE) {
            delta *= 0.62f;
        } else if (strength == ColorOs17Prefs.SPRING_BOUNCY) {
            delta *= 1.32f;
        }
        return Math.max(0.84f, Math.min(0.985f, 1f - delta));
    }

    private void scheduleFrameIfNeeded() {
        if (!frameScheduled && !activeKeys.isEmpty()) {
            frameScheduled = true;
            lastFrameNanos = 0L;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        frameScheduled = false;
        float dt = lastFrameNanos == 0L
                ? (1f / 120f)
                : Math.min(0.033f, Math.max(0.002f, (frameTimeNanos - lastFrameNanos) / 1_000_000_000f));
        lastFrameNanos = frameTimeNanos;

        Iterator<java.util.Map.Entry<View, KeyAnimState>> it = activeKeys.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<View, KeyAnimState> entry = it.next();
            View view = entry.getKey();
            KeyAnimState st = entry.getValue();
            if (view == null || !view.isAttachedToWindow()) {
                it.remove();
                continue;
            }

            if (st.springActive) {
                stepSpring(st, dt);
                view.setScaleX(st.scaleValue);
                view.setScaleY(st.scaleValue);
            }

            if (st.spotActive) {
                stepSpotlight(st, dt);
                float baseR = st.maxDim * 0.36f;
                float endR = st.maxDim * 1.15f;
                float radius = baseR + (endR - baseR) * st.spotValue
                        + (st.spotExtinguishing && st.spotValue > 0f ? endR * 0.55f * (1f - st.spotValue) : 0f);
                applySpotlightToKeyDrawables(view, st.spotValue, radius);
            }

            if (!st.springActive && !st.spotActive) {
                if (Math.abs(st.scaleValue - 1f) < 0.002f) {
                    view.setScaleX(1f);
                    view.setScaleY(1f);
                }
                it.remove();
            }
        }

        if (!activeKeys.isEmpty()) {
            frameScheduled = true;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    private static void stepSpring(KeyAnimState st, float dt) {
        // Sub-step twice for unconditional stability even at 60Hz refresh rates
        float subDt = dt * 0.5f;
        float omega = (float) (2.0 * Math.PI / Math.max(0.05f, st.scaleResponse));
        float stiffness = omega * omega;
        float damping = 2f * (1f - st.scaleBounce) * omega;

        for (int i = 0; i < 2; i++) {
            float disp = st.scaleValue - st.scaleTarget;
            float accel = -stiffness * disp - damping * st.scaleVelocity;
            st.scaleVelocity += accel * subDt;
            st.scaleValue += st.scaleVelocity * subDt;
        }

        if (Math.abs(st.scaleValue - st.scaleTarget) < 0.0008f
                && Math.abs(st.scaleVelocity) < 0.008f) {
            st.scaleValue = st.scaleTarget;
            st.scaleVelocity = 0f;
            st.springActive = false;
        }
    }

    private static void stepSpotlight(KeyAnimState st, float dt) {
        float subDt = dt * 0.5f;
        float omega = (float) (2.0 * Math.PI / Math.max(0.05f, st.spotResponse));
        float stiffness = omega * omega;
        float damping = 2f * omega; // critically damped

        for (int i = 0; i < 2; i++) {
            float disp = st.spotValue - st.spotTarget;
            float accel = -stiffness * disp - damping * st.spotVelocity;
            st.spotVelocity += accel * subDt;
            st.spotValue = clamp01(st.spotValue + st.spotVelocity * subDt);
        }

        if (Math.abs(st.spotValue - st.spotTarget) < 0.004f
                && Math.abs(st.spotVelocity) < 0.02f) {
            st.spotValue = st.spotTarget;
            st.spotVelocity = 0f;
            st.spotActive = false;
        }
    }

    private static void applySpotlightToKeyDrawables(View root, float progress, float radiusPx) {
        updateDrawableSpotlight(root.getBackground(), progress, radiusPx);
        if (root instanceof android.widget.ImageView img) {
            updateDrawableSpotlight(img.getDrawable(), progress, radiusPx);
        }
        if (root instanceof ViewGroup group) {
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                View child = group.getChildAt(i);
                updateDrawableSpotlight(child.getBackground(), progress, radiusPx);
                if (child instanceof android.widget.ImageView img) {
                    updateDrawableSpotlight(img.getDrawable(), progress, radiusPx);
                }
                if (child instanceof ViewGroup subGroup) {
                    for (int j = 0, sc = subGroup.getChildCount(); j < sc; j++) {
                        View grand = subGroup.getChildAt(j);
                        updateDrawableSpotlight(grand.getBackground(), progress, radiusPx);
                        if (grand instanceof android.widget.ImageView img2) {
                            updateDrawableSpotlight(img2.getDrawable(), progress, radiusPx);
                        }
                    }
                }
            }
        }
    }

    private static void updateDrawableSpotlight(Drawable d, float progress, float radiusPx) {
        if (d instanceof CouiGlassKeyDrawable glass) {
            glass.setSpotlightState(progress, radiusPx);
        } else if (d instanceof CouiActionKeyDrawable action) {
            action.setSpotlightState(progress, radiusPx);
        }
    }

    private static void propagateHotspot(View root, float x, float y) {
        setDrawableHotspot(root.getBackground(), x, y);
        if (root instanceof ViewGroup group) {
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                View child = group.getChildAt(i);
                float cx = x - child.getLeft();
                float cy = y - child.getTop();
                setDrawableHotspot(child.getBackground(), cx, cy);
                if (child instanceof android.widget.ImageView img) {
                    setDrawableHotspot(img.getDrawable(), cx, cy);
                }
                if (child instanceof ViewGroup subGroup) {
                    for (int j = 0, sc = subGroup.getChildCount(); j < sc; j++) {
                        View grand = subGroup.getChildAt(j);
                        float gx = cx - grand.getLeft();
                        float gy = cy - grand.getTop();
                        setDrawableHotspot(grand.getBackground(), gx, gy);
                        if (grand instanceof android.widget.ImageView img2) {
                            setDrawableHotspot(img2.getDrawable(), gx, gy);
                        }
                    }
                }
            }
        }
    }

    private static void setDrawableHotspot(Drawable d, float x, float y) {
        if (d instanceof CouiGlassKeyDrawable glass) {
            glass.setHotspotCoords(x, y);
        } else if (d instanceof CouiActionKeyDrawable action) {
            action.setHotspotCoords(x, y);
        }
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static final class KeyAnimState {
        final WeakReference<View> view;
        float scaleValue = 1.0f;
        float scaleVelocity = 0.0f;
        float scaleTarget = 1.0f;
        float scaleResponse = 0.16f;
        float scaleBounce = 0.0f;
        boolean springActive;

        float spotValue = 0.0f;
        float spotVelocity = 0.0f;
        float spotTarget = 0.0f;
        float spotResponse = 0.14f;
        boolean spotExtinguishing;
        boolean spotActive;
        float maxDim = 96f;

        KeyAnimState(View view) {
            this.view = new WeakReference<>(view);
        }
    }
}
