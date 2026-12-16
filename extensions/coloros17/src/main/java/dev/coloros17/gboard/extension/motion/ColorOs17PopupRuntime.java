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
import dev.coloros17.gboard.extension.drawable.CouiKeyholePopupDrawable;
import dev.coloros17.gboard.extension.theme.ColorOs17Palette;
import dev.coloros17.gboard.extension.theme.ColorOs17Prefs;
import dev.coloros17.gboard.extension.theme.CouiTypefaceLoader;

/**
 * Bytecode hook entry points invoked from BasicPopupView (and subclasses MaterialPopupView,
 * SilkPopupView) with a per-popup PreDraw guard:
 * - POPUP_GLASS: Sculpted ColorOS 17 / XiaoBu teardrop keyhole popup for single-key tap previews,
 *   and frosted glass rounded capsules for multi-choice long-press accent strips.
 * - POPUP_STOCK: Restores Gboard's native popup styling cleanly.
 */
public final class ColorOs17PopupRuntime {
    private static final OvershootInterpolator POP_INTERPOLATOR = new OvershootInterpolator(1.18f);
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
                return true;
            };
            vto.addOnPreDrawListener(listener);
            PRE_DRAW_HOOKS.put(popupView, listener);
        } catch (Throwable ignored) {
        }
    }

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

        if (popupView.getScaleX() < 0.05f || popupView.getScaleY() < 0.05f) {
            popupView.setScaleX(1f);
            popupView.setScaleY(1f);
            popupView.setAlpha(1f);
        }
        disableAncestorClipping(popupView);
        ColorOs17Palette palette = ColorOs17Palette.resolve(context, cfg);
        float density = context.getResources().getDisplayMetrics().density;
        float radiusPx = Math.max(cfg.keyCornerDp + 3f, 14f) * density;
        Typeface tf = cfg.oppoFontEnabled ? CouiTypefaceLoader.getKeyTypeface() : null;
        boolean singlePreview = isSingleKeyPreviewPopup(popupView);
        stylePopupTree(popupView, singlePreview, palette, cfg, tf, density, radiusPx);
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

            popupView.setAlpha(1f);
            disableAncestorClipping(popupView);

            ColorOs17Palette palette = ColorOs17Palette.resolve(context, cfg);
            float density = context.getResources().getDisplayMetrics().density;
            float radiusPx = Math.max(cfg.keyCornerDp + 3f, 14f) * density;
            Typeface tf = cfg.oppoFontEnabled ? CouiTypefaceLoader.getKeyTypeface() : null;
            boolean singlePreview = isSingleKeyPreviewPopup(popupView);

            stylePopupTree(popupView, singlePreview, palette, cfg, tf, density, radiusPx);

            if (animate && cfg.effectiveSpring(context)) {
                popupView.animate().cancel();
                int w = popupView.getWidth();
                int h = popupView.getHeight();
                if (w > 0 && h > 0) {
                    popupView.setPivotX(w * 0.5f);
                    popupView.setPivotY(h);
                }
                popupView.setScaleX(0.88f);
                popupView.setScaleY(0.88f);
                popupView.setAlpha(0.82f);
                popupView.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .alpha(1.0f)
                        .setDuration(110L)
                        .setInterpolator(POP_INTERPOLATOR)
                        .start();
            } else {
                popupView.setScaleX(1f);
                popupView.setScaleY(1f);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void disableAncestorClipping(View view) {
        if (view instanceof ViewGroup vg) {
            vg.setClipChildren(false);
            vg.setClipToPadding(false);
        }
        android.view.ViewParent p = view.getParent();
        for (int depth = 0; depth < 3 && p instanceof ViewGroup parent; depth++) {
            try {
                parent.setClipChildren(false);
                parent.setClipToPadding(false);
            } catch (Throwable ignored) {
            }
            p = parent.getParent();
        }
    }

    /**
     * Distinguishes a single-key tap preview bubble (<= 1 visible item) from a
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
        } else if (bg instanceof CouiKeyholePopupDrawable keyhole) {
            view.setBackground(keyhole.getOriginal());
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0, c = group.getChildCount(); i < c; i++) {
                restorePopupTree(group.getChildAt(i));
            }
        }
    }

    private static void stylePopupTree(
            View view,
            boolean singlePreview,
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
            float lineAlpha = cfg.contourEnabled && cfg.keyContourEnabled
                    ? palette.circleContourLineAlpha * 1.05f : 0f;
            float glowAlpha = cfg.contourEnabled && cfg.keyContourEnabled
                    ? palette.circleInnerGlowAlpha * 1.05f : 0f;

            // Clear Gboard's circular outline clipping, Material backgroundTint, and circular shadow
            // so the sculpted teardrop keyhole shape renders completely unclipped!
            view.setBackgroundTintList(null);
            view.setClipToOutline(false);
            view.setOutlineProvider(null);
            view.setElevation(0f);
            view.setStateListAnimator(null);

            if (singlePreview) {
                // Sculpted XiaoBu/ColorOS teardrop keyhole popup!
                CouiKeyholePopupDrawable keyhole;
                if (bg instanceof CouiKeyholePopupDrawable existing) {
                    keyhole = existing;
                } else {
                    Drawable orig = (bg instanceof CouiGlassKeyDrawable g) ? g.getOriginal() : bg;
                    Rect pad = new Rect();
                    boolean hasPad = orig != null && orig.getPadding(pad);
                    keyhole = new CouiKeyholePopupDrawable(orig, density, pad, hasPad);
                    view.setBackground(keyhole);
                }
                int keyholeFill = palette.dark ? 0xF526262C : 0xFCFFFFFF;
                keyhole.updateStyle(keyholeFill, lineAlpha, glowAlpha, palette.dark, palette.configVersion);
            } else {
                // Multi-choice long-press accent/symbol strip: sleek rounded ColorOS glass capsule
                CouiGlassKeyDrawable glass;
                if (bg instanceof CouiGlassKeyDrawable existing) {
                    glass = existing;
                } else {
                    Drawable orig = (bg instanceof CouiKeyholePopupDrawable k) ? k.getOriginal() : bg;
                    Rect pad = new Rect();
                    boolean hasPad = orig != null && orig.getPadding(pad);
                    glass = new CouiGlassKeyDrawable(
                            orig, CouiGlassKeyDrawable.ROLE_POPUP, density, null, pad, hasPad);
                    view.setBackground(glass);
                }
                glass.updateStyle(
                        palette.popupFill,
                        palette.enterAccent,
                        radiusPx,
                        lineAlpha,
                        glowAlpha,
                        palette.dark,
                        palette.keyShadowColor,
                        false,
                        palette.configVersion);
            }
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
            group.setClipChildren(false);
            group.setClipToPadding(false);
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                stylePopupTree(group.getChildAt(i), singlePreview, palette, cfg, tf, density, radiusPx);
            }
        }
    }
}
