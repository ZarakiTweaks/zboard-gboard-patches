package dev.coloros17.gboard.extension.motion;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import dev.coloros17.gboard.extension.drawable.CouiGlassKeyDrawable;
import dev.coloros17.gboard.extension.theme.ColorOs17Palette;
import dev.coloros17.gboard.extension.theme.ColorOs17Prefs;
import dev.coloros17.gboard.extension.theme.CouiTypefaceLoader;

/**
 * Bytecode hook entry points invoked from BasicPopupView (and subclasses MaterialPopupView,
 * SilkPopupView) to support three clean user-selectable modes:
 * - POPUP_GLASS: ColorOS 17 frosted glass + COUI contour rim + spring emergence
 * - POPUP_STOCK: Restores Gboard's native popup styling cleanly (even on recycled popup views)
 * - POPUP_OFF:   Hides single-key tap preview popups while preserving multi-choice long-press accents!
 */
public final class ColorOs17PopupRuntime {
    private static final OvershootInterpolator POP_INTERPOLATOR = new OvershootInterpolator(1.30f);

    private ColorOs17PopupRuntime() {
    }

    public static void onPopupAttached(View popupView) {
        applyPopupBehavior(popupView, true);
    }

    public static void onPopupVisibilityChanged(View popupView, int visibility) {
        if (visibility == View.VISIBLE) {
            applyPopupBehavior(popupView, true);
        }
    }

    private static void applyPopupBehavior(View popupView, boolean animate) {
        try {
            if (popupView == null) return;
            Context context = popupView.getContext();
            if (!ColorOs17Prefs.isUserUnlocked(context)) return;

            ColorOs17Prefs.Config cfg = ColorOs17Prefs.snapshot(context);
            if (!cfg.enabled || cfg.popupMode == ColorOs17Prefs.POPUP_STOCK) {
                popupView.animate().cancel();
                popupView.setAlpha(1f);
                popupView.setScaleX(1f);
                popupView.setScaleY(1f);
                restorePopupTree(popupView);
                return;
            }

            // POPUP_OFF: Hide single-key tap preview bubbles cleanly, while still keeping multi-choice
            // long-press accent/symbol pickers visible and styled!
            if (cfg.popupMode == ColorOs17Prefs.POPUP_OFF) {
                if (isSingleKeyPreviewPopup(popupView)) {
                    popupView.animate().cancel();
                    popupView.setAlpha(0f);
                    // Post one more frame guard in case Gboard sets alpha=1 after attach
                    popupView.post(() -> {
                        try {
                            ColorOs17Prefs.Config latest = ColorOs17Prefs.snapshot(popupView.getContext());
                            if (latest.enabled && latest.popupMode == ColorOs17Prefs.POPUP_OFF
                                    && isSingleKeyPreviewPopup(popupView)) {
                                popupView.setAlpha(0f);
                            }
                        } catch (Throwable ignored) {
                        }
                    });
                    return;
                }
            }

            // Frosted Glass popup styling (for POPUP_GLASS, and for multi-choice long-press popups in POPUP_OFF)
            popupView.setAlpha(1f);
            ColorOs17Palette palette = ColorOs17Palette.resolve(context, cfg);
            float density = context.getResources().getDisplayMetrics().density;
            float radiusPx = Math.max(cfg.keyCornerDp + 2f, 11f) * density;
            Typeface tf = cfg.oppoFontEnabled ? CouiTypefaceLoader.getKeyTypeface() : null;

            stylePopupTree(popupView, palette, cfg, tf, density, radiusPx);

            if (animate && cfg.effectiveSpring(context)) {
                popupView.animate().cancel();
                int w = popupView.getWidth();
                int h = popupView.getHeight();
                if (w > 0 && h > 0) {
                    popupView.setPivotX(w * 0.5f);
                    popupView.setPivotY(h);
                }
                popupView.setScaleX(0.84f);
                popupView.setScaleY(0.84f);
                popupView.setAlpha(0.78f);
                popupView.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .alpha(1.0f)
                        .setDuration(140L)
                        .setInterpolator(POP_INTERPOLATOR)
                        .start();
            }
        } catch (Throwable ignored) {
            // Popup styling must never block key input
        }
    }

    /**
     * Distinguishes a single-character key press preview bubble (<= 1 visible item) from a
     * long-press multi-choice accent/symbol popup (> 1 visible item).
     */
    private static boolean isSingleKeyPreviewPopup(View popupView) {
        int visibleItems = countVisibleItems(popupView, 0);
        return visibleItems <= 1;
    }

    private static int countVisibleItems(View view, int countSoFar) {
        if (view == null || view.getVisibility() != View.VISIBLE || countSoFar > 2) {
            return countSoFar;
        }
        Object rawTag = view.getTag();
        String tag = rawTag instanceof String s ? s : "";
        if (tag.contains(".for-popup-item")) {
            if (view instanceof TextView tv && tv.getText() != null && tv.getText().length() > 0) {
                return countSoFar + 1;
            }
            if (view instanceof ImageView img && img.getDrawable() != null) {
                return countSoFar + 1;
            }
        }
        int total = countSoFar;
        if (view instanceof ViewGroup group) {
            for (int i = 0, c = group.getChildCount(); i < c && total <= 2; i++) {
                total = countVisibleItems(group.getChildAt(i), total);
            }
        }
        return total;
    }

    private static void restorePopupTree(View view) {
        if (view == null) return;
        Drawable bg = view.getBackground();
        if (bg instanceof CouiGlassKeyDrawable glass) {
            view.setBackground(glass.getOriginal());
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0, c = group.getChildCount(); i < c; i++) {
                restorePopupTree(group.getChildAt(i));
            }
        }
    }

    private static void stylePopupTree(
            View view,
            ColorOs17Palette palette,
            ColorOs17Prefs.Config cfg,
            Typeface tf,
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
                    cfg.contourEnabled && cfg.keyContourEnabled ? palette.keyContourLineAlpha * 1.15f : 0f,
                    cfg.contourEnabled && cfg.keyContourEnabled ? palette.keyInnerGlowAlpha : 0f,
                    palette.dark,
                    palette.keyShadowColor,
                    false,
                    palette.configVersion);
        }

        if (view instanceof TextView tv) {
            if (tf != null && tv.getTypeface() != tf) {
                tv.setTypeface(tf);
            }
            if (cfg.themeMode != ColorOs17Prefs.THEME_AUTO) {
                tv.setTextColor(palette.primaryText);
            }
        }

        if (view instanceof ViewGroup group) {
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                stylePopupTree(group.getChildAt(i), palette, cfg, tf, density, radiusPx);
            }
        }
    }
}
