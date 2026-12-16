package dev.coloros17.gboard.extension.motion;

import android.content.Context;
import android.view.View;

import java.util.WeakHashMap;

import dev.coloros17.gboard.extension.theme.ColorOs17Prefs;

/**
 * Bytecode hook entry points invoked from SoftKeyView.setPressed(boolean) and
 * SoftKeyView.drawableHotspotChanged(float, float).
 */
public final class ColorOs17MotionRuntime {
    private static final WeakHashMap<View, Boolean> LAST_PRESSED = new WeakHashMap<>();

    private ColorOs17MotionRuntime() {
    }

    public static void onKeyPressedChanged(View keyView, boolean pressed) {
        try {
            if (keyView == null) return;
            Boolean prev = LAST_PRESSED.get(keyView);
            if (prev != null && prev == pressed) {
                return;
            }
            LAST_PRESSED.put(keyView, pressed);

            Context context = keyView.getContext();
            if (!ColorOs17Prefs.isUserUnlocked(context)) return;

            ColorOs17Prefs.Config cfg = ColorOs17Prefs.snapshot(context);
            if (!cfg.enabled) {
                if (keyView.getScaleX() != 1f || keyView.getScaleY() != 1f) {
                    keyView.setScaleX(1f);
                    keyView.setScaleY(1f);
                }
                return;
            }

            // Skip candidate suggestion chips that don't represent tactile keycaps
            Object tag = keyView.getTag();
            if (tag instanceof String s && s.contains(".for-candidate-key")) {
                return;
            }

            boolean spring = cfg.effectiveSpring(context);
            boolean spotlight = cfg.effectiveSpotlight(context);
            if (spring || spotlight) {
                DampedSpringEngine.get().onKeyPress(
                        keyView, pressed, spring, spotlight, cfg.springStrength);
            }

            if (pressed && cfg.oplusHapticsEnabled) {
                OplusHaptics.triggerKeyTap(context);
            }
        } catch (Throwable ignored) {
            // Never allow motion hook to fail key input
        }
    }

    public static void onKeyHotspotChanged(View keyView, float x, float y) {
        try {
            if (keyView == null) return;
            Context context = keyView.getContext();
            if (!ColorOs17Prefs.isUserUnlocked(context)) return;
            ColorOs17Prefs.Config cfg = ColorOs17Prefs.snapshot(context);
            if (!cfg.enabled || !cfg.effectiveSpotlight(context)) return;
            DampedSpringEngine.get().updateHotspot(keyView, x, y);
        } catch (Throwable ignored) {
        }
    }
}
