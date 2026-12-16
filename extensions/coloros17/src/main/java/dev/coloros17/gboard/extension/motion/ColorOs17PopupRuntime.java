package dev.coloros17.gboard.extension.motion;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.TextView;

import dev.coloros17.gboard.extension.drawable.CouiGlassKeyDrawable;
import dev.coloros17.gboard.extension.theme.ColorOs17Palette;
import dev.coloros17.gboard.extension.theme.ColorOs17Prefs;

/**
 * Bytecode hook entry points invoked from BasicPopupView (and subclasses MaterialPopupView,
 * SilkPopupView) to style key-preview bubbles with ColorOS 17 frosted glass + contour rim
 * and snappy bottom-pivoted spring emergence.
 */
public final class ColorOs17PopupRuntime {
    private static final OvershootInterpolator POP_INTERPOLATOR = new OvershootInterpolator(1.35f);

    private ColorOs17PopupRuntime() {
    }

    public static void onPopupAttached(View popupView) {
        applyPopupStylingAndAnim(popupView, true);
    }

    public static void onPopupVisibilityChanged(View popupView, int visibility) {
        if (visibility == View.VISIBLE) {
            applyPopupStylingAndAnim(popupView, true);
        }
    }

    private static void applyPopupStylingAndAnim(View popupView, boolean animate) {
        try {
            if (popupView == null) return;
            Context context = popupView.getContext();
            if (!ColorOs17Prefs.isUserUnlocked(context)) return;

            ColorOs17Prefs.Config cfg = ColorOs17Prefs.snapshot(context);
            if (!cfg.enabled || !cfg.glassPopupsEnabled) return;

            ColorOs17Palette palette = ColorOs17Palette.resolve(context, cfg);
            float density = context.getResources().getDisplayMetrics().density;
            float radiusPx = Math.max(cfg.keyCornerDp + 2f, 10f) * density;

            stylePopupTree(popupView, palette, cfg, density, radiusPx);

            if (animate && cfg.effectiveSpring(context)) {
                popupView.animate().cancel();
                int w = popupView.getWidth();
                int h = popupView.getHeight();
                if (w > 0 && h > 0) {
                    popupView.setPivotX(w * 0.5f);
                    popupView.setPivotY(h);
                }
                popupView.setScaleX(0.82f);
                popupView.setScaleY(0.82f);
                popupView.setAlpha(0.75f);
                popupView.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .alpha(1.0f)
                        .setDuration(145L)
                        .setInterpolator(POP_INTERPOLATOR)
                        .start();
            }
        } catch (Throwable ignored) {
            // Popup styling must never block key input
        }
    }

    private static void stylePopupTree(
            View view,
            ColorOs17Palette palette,
            ColorOs17Prefs.Config cfg,
            float density,
            float radiusPx) {
        if (view == null) return;
        Drawable bg = view.getBackground();
        Object rawTag = view.getTag();
        String tag = rawTag instanceof String ? (String) rawTag : "";

        boolean isPopupBubble = bg != null && (tag.contains(".popup") || view instanceof ViewGroup);
        if (isPopupBubble && !tag.contains(".popup-highlight")) {
            CouiGlassKeyDrawable glass;
            if (bg instanceof CouiGlassKeyDrawable existing) {
                glass = existing;
            } else {
                Rect pad = new Rect();
                boolean hasPad = bg.getPadding(pad);
                glass = new CouiGlassKeyDrawable(
                        bg, CouiGlassKeyDrawable.ROLE_POPUP, density, null, pad, hasPad);
                view.setBackground(glass);
            }
            glass.updateStyle(
                    palette.popupFill,
                    palette.enterAccent,
                    radiusPx,
                    cfg.keyContourEnabled ? palette.keyContourLineAlpha * 1.15f : 0f,
                    cfg.keyContourEnabled ? palette.keyInnerGlowAlpha : 0f,
                    palette.dark,
                    palette.keyShadowColor,
                    palette.configVersion);
        }

        if (cfg.themeMode != ColorOs17Prefs.THEME_AUTO && view instanceof TextView tv) {
            tv.setTextColor(palette.primaryText);
        }

        if (view instanceof ViewGroup group) {
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                stylePopupTree(group.getChildAt(i), palette, cfg, density, radiusPx);
            }
        }
    }
}
