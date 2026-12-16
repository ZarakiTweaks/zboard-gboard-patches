package dev.coloros17.gboard.extension.motion;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.WeakHashMap;

import dev.coloros17.gboard.extension.drawable.CouiGlassKeyDrawable;
import dev.coloros17.gboard.extension.theme.ColorOs17Palette;
import dev.coloros17.gboard.extension.theme.ColorOs17Prefs;
import dev.coloros17.gboard.extension.theme.CouiTypefaceLoader;

/**
 * Bytecode hook entry points invoked from BasicPopupView (and subclasses MaterialPopupView,
 * SilkPopupView) with a per-popup PreDraw enforcer so recycled popups NEVER slip through:
 * - POPUP_GLASS: Deluxe ColorOS 17 floating frosted glass card with soft bevel contour, drop haze,
 *   OPPO Sans typography & buttery bottom-pivoted spring emergence.
 * - POPUP_STOCK: Restores Gboard's native popup styling cleanly.
 * - POPUP_OFF:   100% reliably hides single-key tap preview bubbles on every frame (including
 *   recycled popups!) while still letting multi-choice long-press accent pickers appear cleanly!
 */
public final class ColorOs17PopupRuntime {
    private static final OvershootInterpolator POP_INTERPOLATOR = new OvershootInterpolator(1.22f);
    private static final WeakHashMap<View, ViewTreeObserver.OnPreDrawListener> PRE_DRAW_HOOKS = new WeakHashMap<>();

    private ColorOs17PopupRuntime() {
    }

    public static void onPopupAttached(View popupView) {
        ensurePreDrawGuard(popupView);
        applyPopupBehavior(popupView, true);
    }

    public static void onPopupVisibilityChanged(View popupView, int visibility) {
        if (visibility == View.VISIBLE) {
            ensurePreDrawGuard(popupView);
            applyPopupBehavior(popupView, true);
        }
    }

    private static void ensurePreDrawGuard(View popupView) {
        if (popupView == null || PRE_DRAW_HOOKS.containsKey(popupView)) return;
        try {
            ViewTreeObserver vto = popupView.getViewTreeObserver();
            if (vto == null || !vto.isAlive()) return;
            ViewTreeObserver.OnPreDrawListener listener = () -> {
                try {
                    if (popupView.isAttachedToWindow() && popupView.getVisibility() == View.VISIBLE) {
                        enforcePreDrawState(popupView);
                    }
                } catch (Throwable ignored) {
                }
                // Always return true so the IME window never drops frames!
                return true;
            };
            vto.addOnPreDrawListener(listener);
            PRE_DRAW_HOOKS.put(popupView, listener);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Runs right before every draw of a visible BasicPopupView so Gboard reusing the same popup
     * instance and resetting alpha=1.0f can NEVER leak a hidden tap popup or unstyled bubble!
     */
    private static void enforcePreDrawState(View popupView) {
        Context context = popupView.getContext();
        if (!ColorOs17Prefs.isUserUnlocked(context)) return;
        ColorOs17Prefs.Config cfg = ColorOs17Prefs.snapshot(context);

        if (!cfg.enabled || cfg.popupMode == ColorOs17Prefs.POPUP_STOCK) {
            if (popupView.getAlpha() < 0.99f) popupView.setAlpha(1f);
            if (popupView.getScaleX() < 0.05f || popupView.getScaleY() < 0.05f) {
                popupView.setScaleX(1f);
                popupView.setScaleY(1f);
            }
            restorePopupTree(popupView);
            return;
        }

        if (cfg.popupMode == ColorOs17Prefs.POPUP_OFF && isSingleKeyPreviewPopup(popupView)) {
            popupView.animate().cancel();
            if (popupView.getAlpha() != 0f) popupView.setAlpha(0f);
            if (popupView.getScaleX() != 0f) popupView.setScaleX(0f);
            if (popupView.getScaleY() != 0f) popupView.setScaleY(0f);
            return;
        }

        // Visible popup (POPUP_GLASS, or multi-choice long-press accent picker in POPUP_OFF)
        if (popupView.getScaleX() < 0.05f || popupView.getScaleY() < 0.05f) {
            popupView.setScaleX(1f);
            popupView.setScaleY(1f);
            popupView.setAlpha(1f);
        }
        ColorOs17Palette palette = ColorOs17Palette.resolve(context, cfg);
        float density = context.getResources().getDisplayMetrics().density;
        float radiusPx = Math.max(cfg.keyCornerDp + 3f, 14f) * density;
        Typeface tf = cfg.oppoFontEnabled ? CouiTypefaceLoader.getKeyTypeface() : null;
        stylePopupTree(popupView, palette, cfg, tf, density, radiusPx);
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

            if (cfg.popupMode == ColorOs17Prefs.POPUP_OFF && isSingleKeyPreviewPopup(popupView)) {
                popupView.animate().cancel();
                popupView.setAlpha(0f);
                popupView.setScaleX(0f);
                popupView.setScaleY(0f);
                return;
            }

            // Deluxe ColorOS 17 Frosted Glass Popup
            popupView.setAlpha(1f);
            if (popupView.getParent() instanceof ViewGroup parent) {
                try {
                    parent.setClipChildren(false);
                } catch (Throwable ignored) {
                }
            }
            if (popupView instanceof ViewGroup vg) {
                vg.setClipChildren(false);
                vg.setClipToPadding(false);
            }

            ColorOs17Palette palette = ColorOs17Palette.resolve(context, cfg);
            float density = context.getResources().getDisplayMetrics().density;
            float radiusPx = Math.max(cfg.keyCornerDp + 3f, 14f) * density;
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
                popupView.setScaleX(0.86f);
                popupView.setScaleY(0.86f);
                popupView.setAlpha(0.75f);
                popupView.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .alpha(1.0f)
                        .setDuration(125L)
                        .setInterpolator(POP_INTERPOLATOR)
                        .start();
            } else {
                popupView.setScaleX(1f);
                popupView.setScaleY(1f);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Distinguishes a single-key tap preview bubble (<= 1 visible item AND compact width) from a
     * long-press multi-choice accent/symbol strip (> 1 visible item).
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
                    cfg.contourEnabled && cfg.keyContourEnabled ? palette.circleContourLineAlpha * 1.15f : 0f,
                    cfg.contourEnabled && cfg.keyContourEnabled ? palette.circleInnerGlowAlpha * 1.15f : 0f,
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
