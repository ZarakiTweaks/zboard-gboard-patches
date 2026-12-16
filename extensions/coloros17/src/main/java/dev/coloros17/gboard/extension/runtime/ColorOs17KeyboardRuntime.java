package dev.coloros17.gboard.extension.runtime;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import dev.coloros17.gboard.extension.blur.ColorOs17BlurController;
import dev.coloros17.gboard.extension.drawable.CouiActionKeyDrawable;
import dev.coloros17.gboard.extension.drawable.CouiGlassKeyDrawable;
import dev.coloros17.gboard.extension.shader.CouiContourShaderEngine;
import dev.coloros17.gboard.extension.theme.ColorOs17Palette;
import dev.coloros17.gboard.extension.theme.ColorOs17Prefs;

/**
 * Main ColorOS 17 UI Orchestrator hooked onto Gboard's unobfuscated InputView lifecycle.
 *
 * Fast path on steady typing frames: checks dirty bit + config version + dark/accent hash in O(1),
 * adding < 0.05 ms overhead per frame. Full view discovery runs only on layout/theme changes.
 */
public final class ColorOs17KeyboardRuntime {
    private static final String DOCKED_ROOT_TAG = ".keyboard-base-area.keyboard-outline";
    private static final String FLOATING_ROOT_TAG = ".keyboard-base-area";
    private static final long HIDE_GRACE_MS = 450L;

    private static final int KIND_SURFACE = 1;
    private static final int KIND_LETTER_KEY = 2;
    private static final int KIND_MODIFIER_KEY = 4;
    private static final int KIND_SPACE_KEY = 8;
    private static final int KIND_ACTION_KEY = 16;
    private static final int KIND_CIRCLE_PILL = 32;
    private static final int KIND_CHIP = 64;
    private static final int KIND_ACTION_FG = 128;

    private static final WeakHashMap<View, SessionState> SESSIONS = new WeakHashMap<>();

    private ColorOs17KeyboardRuntime() {
    }

    public static void onInputViewAttached(View inputView) {
        try {
            if (inputView == null) return;
            SessionState state = getOrCreateSession(inputView);
            cancelPendingCleanup(state);
            state.hiding = false;
            state.structureDirty = true;
            installObservers(inputView, state);
            applyIfReady(inputView, state);
        } catch (Throwable ignored) {
        }
    }

    public static void onInputViewDetached(View inputView) {
        try {
            if (inputView == null) return;
            SessionState state = SESSIONS.remove(inputView);
            if (state != null) {
                teardownSession(inputView, state);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void onInputViewWindowVisibilityChanged(View inputView, int visibility) {
        try {
            if (inputView == null) return;
            if (visibility == View.VISIBLE) {
                SessionState state = getOrCreateSession(inputView);
                cancelPendingCleanup(state);
                state.hiding = false;
                state.structureDirty = true;
                state.appliedConfigVersion = -1; // refresh Monet / theme on every keyboard open
                installObservers(inputView, state);
                applyIfReady(inputView, state);
            } else {
                SessionState state = SESSIONS.get(inputView);
                if (state != null) {
                    scheduleHideGrace(inputView, state);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static SessionState getOrCreateSession(View inputView) {
        SessionState state = SESSIONS.get(inputView);
        if (state == null) {
            state = new SessionState();
            state.observedInputView = inputView;
            SESSIONS.put(inputView, state);
        }
        return state;
    }

    private static void installObservers(View inputView, SessionState state) {
        ViewTreeObserver vto = inputView.getViewTreeObserver();
        if (state.vto != vto) {
            detachPreDraw(state);
            ViewTreeObserver.OnPreDrawListener preDraw = () -> {
                try {
                    if (!state.hiding) {
                        applyIfReady(inputView, state);
                    }
                } catch (Throwable ignored) {
                }
                return true;
            };
            ViewTreeObserver.OnGlobalLayoutListener globalLayout = () -> state.structureDirty = true;
            vto.addOnPreDrawListener(preDraw);
            vto.addOnGlobalLayoutListener(globalLayout);
            state.vto = vto;
            state.preDrawListener = preDraw;
            state.globalLayoutListener = globalLayout;
        }
        if (state.layoutListener == null) {
            View.OnLayoutChangeListener layout = (v, l, t, r, b, ol, ot, or, ob) -> {
                state.structureDirty = true;
            };
            inputView.addOnLayoutChangeListener(layout);
            state.layoutListener = layout;
        }
    }

    private static void applyIfReady(View inputView, SessionState state) {
        if (!inputView.isAttachedToWindow()) return;
        Context context = inputView.getContext();
        if (!ColorOs17Prefs.isUserUnlocked(context)) return;

        ColorOs17Prefs.Config cfg = ColorOs17Prefs.snapshot(context);
        if (!cfg.enabled) {
            if (state.wasApplied) {
                restoreAllVisuals(state);
                state.wasApplied = false;
            }
            return;
        }

        ColorOs17Palette palette = ColorOs17Palette.resolve(context, cfg);

        // Ultra-fast steady-state check: skip all work on idle typing frames!
        View cachedRoot = state.keyboardRoot != null ? state.keyboardRoot.get() : null;
        boolean forceTextColors = cfg.themeMode != ColorOs17Prefs.THEME_AUTO;
        boolean canaryStale = false;
        if (forceTextColors) {
            TextView canary = state.tintCanary != null ? state.tintCanary.get() : null;
            if (canary == null || !canary.isAttachedToWindow()
                    || canary.getCurrentTextColor() != palette.primaryText) {
                canaryStale = true;
            }
            if (!canaryStale) {
                ImageView iconCanary = state.iconTintCanary != null ? state.iconTintCanary.get() : null;
                if (iconCanary != null && iconCanary.isAttachedToWindow()
                        && iconCanary.getColorFilter() == null) {
                    canaryStale = true;
                }
            }
        }
        if (!state.structureDirty
                && !canaryStale
                && cachedRoot != null
                && cachedRoot.isAttachedToWindow()
                && cachedRoot.getVisibility() == View.VISIBLE
                && state.appliedConfigVersion == cfg.version
                && state.appliedDark == palette.dark
                && state.appliedAccent == palette.enterAccent
                && state.appliedRootW == cachedRoot.getWidth()
                && state.appliedRootH == cachedRoot.getHeight()) {
            return;
        }

        View root = findKeyboardRoot(inputView);
        if (root == null || root.getWidth() <= 0 || root.getHeight() <= 0) {
            return;
        }
        boolean isDocked = DOCKED_ROOT_TAG.equals(root.getTag());
        float density = context.getResources().getDisplayMetrics().density;

        if (state.appliedDark != palette.dark || state.appliedConfigVersion != cfg.version) {
            CouiContourShaderEngine.clearCache();
        }

        // 1. Apply backdrop blur, rounded top panel outline, seamless nav bar & top contour rim
        state.blurController.apply(inputView, root, isDocked, cfg, palette, density);

        // 2. Discover & style inner surfaces, keycaps, toolbar pills, and Enter button
        if (state.structureDirty || canaryStale || cachedRoot != root) {
            discoverTargets(root, state);
            state.structureDirty = false;
        }
        applyTargets(root, state, cfg, palette, density);

        state.keyboardRoot = new WeakReference<>(root);
        state.appliedConfigVersion = cfg.version;
        state.appliedDark = palette.dark;
        state.appliedAccent = palette.enterAccent;
        state.appliedRootW = root.getWidth();
        state.appliedRootH = root.getHeight();
        state.wasApplied = true;
    }

    private static void discoverTargets(View root, SessionState state) {
        state.targets.clear();
        state.wrapperClearTargets.clear();
        collectTargets(root, root, state.targets, state.wrapperClearTargets);
    }

    private static void collectTargets(
            View view,
            View keyboardRoot,
            List<TaggedTarget> out,
            List<WeakReference<View>> wrapperClearTargets) {
        if (view == null || view.getVisibility() != View.VISIBLE) return;
        int startIndex = out.size();
        if (view instanceof ViewGroup group) {
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                collectTargets(group.getChildAt(i), keyboardRoot, out, wrapperClearTargets);
            }
        }
        Object rawTag = view.getTag();
        if (rawTag instanceof String tag) {
            int kind = classifyTag(tag, view == keyboardRoot);
            if (kind != 0) {
                // Prevent double-keycap stacking (e.g. spacebar SoftKeyView wrapping .space_bar,
                // Enter SoftKeyView holder wrapping .keytop.for-action-key, or Row 2 'a'/'l' outer box).
                // Clear the outer wrapper's stock Gboard background so it never bleeds behind our glass!
                boolean isKeyContainer = (kind & (KIND_LETTER_KEY | KIND_MODIFIER_KEY | KIND_SPACE_KEY
                        | KIND_ACTION_KEY | KIND_CIRCLE_PILL | KIND_CHIP)) != 0;
                if (isKeyContainer && hasKeyDescendant(out, startIndex)) {
                    if (view.getBackground() != null) {
                        wrapperClearTargets.add(new WeakReference<>(view));
                    }
                    return;
                }
                if (kind == KIND_ACTION_KEY && view instanceof ImageView
                        && (view.getWidth() < 32 || view.getHeight() < 32)) {
                    return;
                }
                boolean isNonActionKey = (kind & (KIND_LETTER_KEY | KIND_MODIFIER_KEY | KIND_SPACE_KEY
                        | KIND_CIRCLE_PILL | KIND_CHIP)) != 0;
                if (isNonActionKey && isSoftKeyWrapper(view) && view.getBackground() == null) {
                    return;
                }
                out.add(new TaggedTarget(view, tag, kind));
            }
        }
    }

    private static boolean isSoftKeyWrapper(View view) {
        String name = view.getClass().getName();
        return name.endsWith(".SoftKeyView") || name.endsWith(".EnterSoftKeyView")
                || name.endsWith(".ShadowedSoftKeyView") || name.endsWith(".SplittableSoftKeyView");
    }

    private static boolean hasKeyDescendant(List<TaggedTarget> list, int fromIndex) {
        int mask = KIND_LETTER_KEY | KIND_MODIFIER_KEY | KIND_SPACE_KEY
                | KIND_ACTION_KEY | KIND_CIRCLE_PILL | KIND_CHIP;
        for (int i = fromIndex, n = list.size(); i < n; i++) {
            if ((list.get(i).kind & mask) != 0) return true;
        }
        return false;
    }

    private static int classifyTag(String tag, boolean isRoot) {
        if (tag == null || tag.isEmpty()) return 0;
        if (hasToken(tag, ".for-candidate-key")) return 0;

        // Action / Enter key background or keytop (also match EnterSoftKeyView directly)
        if (hasToken(tag, ".for-action-key") || hasToken(tag, ".for-action-key-holder")) {
            if (tag.contains(".icon.") || tag.startsWith(".icon")) {
                return KIND_ACTION_FG;
            }
            return KIND_ACTION_KEY;
        }

        // Inner surfaces (header/body/candidates/expression footer) must be transparent over blur!
        if (!isRoot && isInnerSurfaceTag(tag)) {
            return KIND_SURFACE;
        }

        // Top toolbar circular buttons & mic pill (includes middle bar items like Sticker/GIF/Clipboard!)
        if (tag.equals(".access-point-menu-icon")
                || tag.startsWith(".access-point-menu-icon.")
                || tag.equals(".access-point-entry-menu-icon")
                || tag.startsWith(".access-point-entry-menu-icon.")
                || tag.equals(".access-point-bar-item-ripple-background")
                || tag.startsWith(".access-point-bar-item-ripple-background.")
                || tag.equals(".icon.for-access-point-icon")
                || tag.startsWith(".icon.for-access-point-icon.")
                || hasToken(tag, ".access-point-item-background")
                || tag.equals(".background-icon.for-mic")
                || tag.startsWith(".background-icon.for-mic.")
                || tag.equals(".nav_back_key")
                || tag.startsWith(".nav_back_key.")) {
            return KIND_CIRCLE_PILL;
        }

        // Spacebar
        if (tag.equals(".space_bar") || tag.startsWith(".space_bar.")
                || hasToken(tag, ".for-space-bar")) {
            return KIND_SPACE_KEY;
        }

        // Modifier keys (Shift, Backspace, 123, Symbols, Globe, Comma)
        if (tag.startsWith(".keytop") && (hasToken(tag, ".dark")
                || hasToken(tag, ".for-modifier-key")
                || hasToken(tag, ".for-capslock-key")
                || hasToken(tag, ".for-capslock-key-holder"))) {
            return KIND_MODIFIER_KEY;
        }

        // Standard alphanumeric keycaps
        if (tag.equals(".keytop") || tag.startsWith(".keytop.")) {
            if (hasToken(tag, ".transparent") || hasToken(tag, ".for-action-key-holder")) {
                return 0;
            }
            return KIND_LETTER_KEY;
        }

        // Suggestion chips & clipboard cards
        if (hasToken(tag, ".bg-chip-item-suggestion")
                || hasToken(tag, ".bg-chip-item-suggestion-widget")
                || hasToken(tag, ".keyboard-clipboard-item")
                || tag.equals(".expression-search-box")
                || tag.startsWith(".expression-search-box.")) {
            return KIND_CHIP;
        }

        return 0;
    }

    private static boolean isInnerSurfaceTag(String tag) {
        return tag.contains(".keyboard-header-area")
                || tag.contains(".keyboard-body-area")
                || tag.startsWith(".candidates-area")
                || tag.equals(".navbar.for-expression-footer")
                || tag.startsWith(".navbar.for-expression-footer.")
                || tag.equals(".bg.expression-keyboard-background");
    }

    private static boolean hasToken(String tag, String token) {
        return tag.equals(token) || tag.endsWith(token) || tag.contains(token + ".");
    }

    private static void applyTargets(
            View root,
            SessionState state,
            ColorOs17Prefs.Config cfg,
            ColorOs17Palette palette,
            float density) {
        float keyRadiusPx = cfg.keyCornerDp * density;
        boolean keyContour = cfg.contourEnabled && cfg.keyContourEnabled;
        float keyLine = keyContour ? palette.keyContourLineAlpha : 0f;
        float keyGlow = keyContour ? palette.keyInnerGlowAlpha : 0f;
        float circleLine = keyContour ? palette.circleContourLineAlpha : 0f;
        float circleGlow = keyContour ? palette.circleInnerGlowAlpha : 0f;
        float actionLine = keyContour ? palette.actionContourLineAlpha : 0f;

        boolean forceTextColors = cfg.themeMode != ColorOs17Prefs.THEME_AUTO;
        if (!forceTextColors) {
            restoreTintedViews(state);
        }
        state.tintCanary = null;
        state.iconTintCanary = null;

        // Clear stock Gboard backgrounds on outer SoftKeyView wrappers whose inner child is styled
        // (e.g. .keytop.for-bottom-key.for-space-bar wrapping .space_bar, preventing dark border bleed)
        for (int i = 0, n = state.wrapperClearTargets.size(); i < n; i++) {
            View wrapper = state.wrapperClearTargets.get(i).get();
            if (wrapper == null || !wrapper.isAttachedToWindow()) continue;
            Drawable bg = wrapper.getBackground();
            if (bg != null && !(bg instanceof ColorDrawable cd && cd.getColor() == Color.TRANSPARENT)) {
                if (!state.replacedBackgrounds.containsKey(wrapper)) {
                    state.replacedBackgrounds.put(wrapper, bg);
                }
                wrapper.setBackgroundColor(Color.TRANSPARENT);
            }
        }

        for (int i = 0, n = state.targets.size(); i < n; i++) {
            TaggedTarget t = state.targets.get(i);
            View v = t.view.get();
            if (v == null || !v.isAttachedToWindow()) continue;

            switch (t.kind) {
                case KIND_SURFACE:
                    // Keep inner header/body surfaces transparent so the panel's live blur shines through
                    if (!state.blurController.isCoexistingWithExternalBlur()) {
                        makeInnerSurfaceTransparent(v, state);
                    }
                    // When user forces Dark/Light Glass opposite to system/Gboard theme, tint header icons/labels!
                    if (forceTextColors && t.tag.contains(".keyboard-header-area")) {
                        tintHeaderDescendants(v, palette.primaryText, palette.secondaryText, state);
                    }
                    break;

                case KIND_LETTER_KEY:
                    applyGlassKey(v, CouiGlassKeyDrawable.ROLE_LETTER,
                            palette.letterKeyFill, palette.modifierActivatedFill,
                            keyRadiusPx, keyLine, keyGlow, palette, density, state);
                    if (forceTextColors) {
                        tintKeyScope(v, false, palette.primaryText, palette.secondaryText, state);
                    }
                    break;

                case KIND_MODIFIER_KEY:
                    applyGlassKey(v, CouiGlassKeyDrawable.ROLE_MODIFIER,
                            palette.modifierKeyFill, palette.modifierActivatedFill,
                            keyRadiusPx, keyLine * 0.85f, keyGlow * 0.8f, palette, density, state);
                    if (forceTextColors) {
                        tintKeyScope(v, false, palette.primaryText, palette.secondaryText, state);
                    }
                    break;

                case KIND_SPACE_KEY:
                    applyGlassKey(v, CouiGlassKeyDrawable.ROLE_SPACE,
                            palette.spaceKeyFill, palette.modifierActivatedFill,
                            keyRadiusPx, keyLine, keyGlow, palette, density, state);
                    if (forceTextColors) {
                        tintKeyScope(v, true, palette.secondaryText, palette.secondaryText, state);
                    }
                    break;

                case KIND_CIRCLE_PILL: {
                    View pillTarget = resolveCirclePillTarget(v, t.tag, density);
                    applyGlassKey(pillTarget, CouiGlassKeyDrawable.ROLE_CIRCLE_PILL,
                            palette.circlePillFill, palette.modifierActivatedFill,
                            999f, circleLine, circleGlow, palette, density, state);
                    if (forceTextColors) {
                        tintKeyScope(pillTarget, false, palette.primaryText, palette.secondaryText, state);
                    }
                    break;
                }

                case KIND_CHIP:
                    applyGlassKey(v, CouiGlassKeyDrawable.ROLE_CHIP,
                            palette.chipFill, palette.modifierActivatedFill,
                            Math.max(keyRadiusPx, 12f * density),
                            keyLine * 0.9f, keyGlow * 0.8f, palette, density, state);
                    if (forceTextColors) {
                        tintKeyScope(v, false, palette.primaryText, palette.secondaryText, state);
                    }
                    break;

                case KIND_ACTION_KEY:
                    applyActionKey(v, keyRadiusPx, actionLine, cfg, palette, density, state);
                    break;

                case KIND_ACTION_FG:
                    tintActionForeground(v, palette.enterForeground);
                    break;
            }
        }
    }

    private static void makeInnerSurfaceTransparent(View v, SessionState state) {
        Drawable bg = v.getBackground();
        if (bg == null) return;
        if (bg instanceof ColorDrawable cd && cd.getColor() == Color.TRANSPARENT) return;
        if (!state.originalSurfaceBackgrounds.containsKey(v)) {
            state.originalSurfaceBackgrounds.put(v, bg);
        }
        v.setBackgroundColor(Color.TRANSPARENT);
    }

    private static void applyGlassKey(
            View view,
            int role,
            int fillArgb,
            int activatedFillArgb,
            float radiusPx,
            float lineAlpha,
            float innerGlowAlpha,
            ColorOs17Palette palette,
            float density,
            SessionState state) {
        Drawable current = view.getBackground();
        if (view.getVisibility() != View.VISIBLE || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return;
        }
        boolean isPrimaryKey = (role == CouiGlassKeyDrawable.ROLE_LETTER
                || role == CouiGlassKeyDrawable.ROLE_MODIFIER
                || role == CouiGlassKeyDrawable.ROLE_SPACE
                || role == CouiGlassKeyDrawable.ROLE_CIRCLE_PILL);
        if (current == null && !isPrimaryKey) {
            return;
        }

        CouiGlassKeyDrawable glass;
        if (current instanceof CouiGlassKeyDrawable existing) {
            glass = existing;
        } else {
            Rect visualInset = extractVisualInset(current, role, density);
            if (isPrimaryKey && role != CouiGlassKeyDrawable.ROLE_CIRCLE_PILL
                    && visualInset.isEmpty() && (current == null || current.getAlpha() == 0)) {
                int hx = Math.round(2.5f * density);
                int vy = Math.round(4.5f * density);
                visualInset.set(hx, vy, hx, vy);
            }
            Rect pad = new Rect();
            boolean hasPad = current != null && current.getPadding(pad);
            glass = new CouiGlassKeyDrawable(current, role, density, visualInset, pad, hasPad);
            state.replacedBackgrounds.put(view, current);
            view.setBackground(glass);
        }

        glass.updateStyle(
                fillArgb,
                activatedFillArgb,
                radiusPx,
                lineAlpha,
                innerGlowAlpha,
                palette.dark,
                palette.keyShadowColor,
                palette.configVersion);
    }

    private static void applyActionKey(
            View view,
            float radiusPx,
            float lineAlpha,
            ColorOs17Prefs.Config cfg,
            ColorOs17Palette palette,
            float density,
            SessionState state) {
        // Allow caustic halo to softly bleed slightly past the action key bounds when enabled
        if (cfg.enterCausticGlow && view.getParent() instanceof ViewGroup parent) {
            try {
                parent.setClipChildren(false);
            } catch (Throwable ignored) {
            }
        }

        // Gboard's Material You Enter key frequently paints its pill via ImageView.getDrawable()
        // on .background-icon.for-action-key rather than View.getBackground()!
        if (view instanceof ImageView img && img.getDrawable() != null) {
            Drawable currentImg = img.getDrawable();
            CouiActionKeyDrawable action;
            if (currentImg instanceof CouiActionKeyDrawable existing) {
                action = existing;
            } else {
                Rect visualInset = extractVisualInset(currentImg, CouiGlassKeyDrawable.ROLE_LETTER, density);
                Rect pad = new Rect();
                boolean hasPad = currentImg.getPadding(pad);
                action = new CouiActionKeyDrawable(currentImg, density, visualInset, pad, hasPad);
                state.replacedImageDrawables.put(img, currentImg);
                img.setImageDrawable(action);
                // Ensure the drawable fills the ImageView bounds cleanly
                img.setScaleType(ImageView.ScaleType.FIT_XY);
            }
            action.updateStyle(
                    palette.enterAccent,
                    radiusPx,
                    lineAlpha,
                    palette.dark,
                    cfg.enterCausticGlow,
                    palette.configVersion);
            // Clear any duplicate solid background on the same ImageView
            if (view.getBackground() != null && !(view.getBackground() instanceof ColorDrawable)) {
                state.replacedBackgrounds.putIfAbsent(view, view.getBackground());
                view.setBackground(null);
            }
        } else {
            Drawable currentBg = view.getBackground();
            if (currentBg == null) return;
            CouiActionKeyDrawable action;
            if (currentBg instanceof CouiActionKeyDrawable existing) {
                action = existing;
            } else {
                Rect visualInset = extractVisualInset(currentBg, CouiGlassKeyDrawable.ROLE_LETTER, density);
                Rect pad = new Rect();
                boolean hasPad = currentBg.getPadding(pad);
                action = new CouiActionKeyDrawable(currentBg, density, visualInset, pad, hasPad);
                state.replacedBackgrounds.put(view, currentBg);
                view.setBackground(action);
            }
            action.updateStyle(
                    palette.enterAccent,
                    radiusPx,
                    lineAlpha,
                    palette.dark,
                    cfg.enterCausticGlow,
                    palette.configVersion);
        }

        // Also ensure sibling foreground icon/label inside the same Enter SoftKeyView has crisp contrast
        if (view.getParent() instanceof ViewGroup parent) {
            for (int i = 0, c = parent.getChildCount(); i < c; i++) {
                View sibling = parent.getChildAt(i);
                if (sibling != view) {
                    tintActionForeground(sibling, palette.enterForeground);
                }
            }
        }
    }

    private static void tintActionForeground(View view, int fgColor) {
        if (view instanceof TextView tv) {
            tv.setTextColor(fgColor);
        } else if (view instanceof ImageView img) {
            Object tag = view.getTag();
            if (tag instanceof String s && s.contains(".background-icon")) return;
            img.setImageTintList(ColorStateList.valueOf(fgColor));
            img.setColorFilter(fgColor, PorterDuff.Mode.SRC_IN);
        } else if (view instanceof ViewGroup group) {
            for (int i = 0, c = group.getChildCount(); i < c; i++) {
                tintActionForeground(group.getChildAt(i), fgColor);
            }
        }
    }

    private static View resolveCirclePillTarget(View iconOrPill, String tag, float density) {
        if (!tag.startsWith(".icon.for-access-point-icon")) {
            return iconOrPill;
        }
        int minSlot = Math.round(34f * density);
        int maxSlotW = Math.round(80f * density);
        int maxSlotH = Math.round(64f * density);
        View best = iconOrPill;
        View cur = iconOrPill;
        for (int depth = 0; depth < 3; depth++) {
            if (!(cur.getParent() instanceof View parent)) break;
            Object pTag = parent.getTag();
            if (pTag instanceof String s && isInnerSurfaceTag(s)) break;
            int pw = parent.getWidth();
            int ph = parent.getHeight();
            if (pw > maxSlotW || ph > maxSlotH) break;
            if (parent instanceof ViewGroup vg && countVisibleChildren(vg) > 2) break;
            if (Math.min(pw, ph) >= minSlot) {
                best = parent;
                // Stop once we find a clean toolbar item slot (typically 36-56dp)
                if (Math.min(pw, ph) >= Math.round(38f * density)) {
                    break;
                }
            }
            cur = parent;
        }
        return best;
    }

    private static int countVisibleChildren(ViewGroup group) {
        int visible = 0;
        for (int i = 0, c = group.getChildCount(); i < c; i++) {
            if (group.getChildAt(i).getVisibility() == View.VISIBLE) visible++;
        }
        return visible;
    }

    private static void tintKeyScope(
            View keyBgView,
            boolean isSpaceBar,
            int primaryColor,
            int secondaryColor,
            SessionState state) {
        View scope = keyBgView;
        // On bottom-row keys (?123, comma, emoji, period), the .keytop view is often a sibling
        // inside SoftKeyView rather than the parent of the TextView/ImageView label.
        if (!isSoftKeyWrapper(scope)) {
            View cur = scope;
            for (int depth = 0; depth < 2; depth++) {
                if (cur.getParent() instanceof View parent) {
                    if (isSoftKeyWrapper(parent)) {
                        scope = parent;
                        break;
                    }
                    cur = parent;
                } else {
                    break;
                }
            }
        }
        tintForegroundRecursive(scope, keyBgView, isSpaceBar, primaryColor, secondaryColor, state);
    }

    private static void tintForegroundRecursive(
            View view,
            View keyBgView,
            boolean isSpaceBar,
            int primaryColor,
            int secondaryColor,
            SessionState state) {
        if (view == null || view.getVisibility() != View.VISIBLE) return;
        Object rawTag = view.getTag();
        String tag = rawTag instanceof String s ? s : "";
        if (tag.contains(".for-action-key")) return;

        if (view instanceof TextView tv) {
            if (!state.originalTextColors.containsKey(tv)) {
                state.originalTextColors.put(tv, tv.getTextColors());
            }
            tv.setTextColor(primaryColor);
            // Track a bottom-row function/punctuation label as our O(1) re-bind canary
            if (tag.contains(".label.for-function-key")
                    || (state.tintCanary == null && tv.getText() != null && tv.getText().length() > 0)) {
                state.tintCanary = new WeakReference<>(tv);
            }
        } else if (view instanceof ImageView img) {
            if (isBackgroundOrBorderImageView(img, view == keyBgView, tag, isSpaceBar)) {
                return;
            }
            if (!state.originalImageTints.containsKey(img)) {
                state.originalImageTints.put(img, img.getImageTintList());
            }
            img.setImageTintList(ColorStateList.valueOf(primaryColor));
            img.setColorFilter(primaryColor, PorterDuff.Mode.SRC_IN);
            if (tag.contains(".icon.for-function-key")) {
                state.iconTintCanary = new WeakReference<>(img);
            }
        } else if (view instanceof ViewGroup group) {
            for (int i = 0, c = group.getChildCount(); i < c; i++) {
                View child = group.getChildAt(i);
                Object cTag = child.getTag();
                int color = (cTag instanceof String s && s.contains("sub_label"))
                        ? secondaryColor : primaryColor;
                tintForegroundRecursive(child, keyBgView, isSpaceBar, color, secondaryColor, state);
            }
        }
    }

    private static boolean isBackgroundOrBorderImageView(
            ImageView img,
            boolean isKeyBgTarget,
            String tag,
            boolean isSpaceBar) {
        Drawable d = img.getDrawable();
        if (d == null || d instanceof CouiActionKeyDrawable || d instanceof CouiGlassKeyDrawable) {
            return true;
        }
        if (tag.contains(".background-icon") || tag.contains(".space_bar") || tag.contains(".keytop")) {
            return true;
        }
        if (isKeyBgTarget && !tag.contains(".icon")) {
            return true;
        }
        // On the spacebar, skip wide structural border/shape ImageViews; only allow compact square icons
        if (isSpaceBar && img.getHeight() > 0 && img.getWidth() > img.getHeight() * 1.6f) {
            return true;
        }
        return false;
    }

    private static void tintHeaderDescendants(
            View view,
            int primaryColor,
            int secondaryColor,
            SessionState state) {
        if (view == null || view.getVisibility() != View.VISIBLE) return;
        Object rawTag = view.getTag();
        String tag = rawTag instanceof String s ? s : "";
        if (tag.contains(".for-action-key")) return;
        if (view instanceof TextView tv) {
            if (!state.originalTextColors.containsKey(tv)) {
                state.originalTextColors.put(tv, tv.getTextColors());
            }
            tv.setTextColor(primaryColor);
        } else if (view instanceof ImageView img) {
            if (!isBackgroundOrBorderImageView(img, false, tag, false)) {
                if (!state.originalImageTints.containsKey(img)) {
                    state.originalImageTints.put(img, img.getImageTintList());
                }
                img.setImageTintList(ColorStateList.valueOf(primaryColor));
                img.setColorFilter(primaryColor, PorterDuff.Mode.SRC_IN);
            }
        } else if (view instanceof ViewGroup group) {
            for (int i = 0, c = group.getChildCount(); i < c; i++) {
                tintHeaderDescendants(group.getChildAt(i), primaryColor, secondaryColor, state);
            }
        }
    }

    private static void restoreTintedViews(SessionState state) {
        if (!state.originalTextColors.isEmpty()) {
            for (Map.Entry<TextView, ColorStateList> e : state.originalTextColors.entrySet()) {
                try {
                    if (e.getValue() != null) {
                        e.getKey().setTextColor(e.getValue());
                    }
                } catch (Throwable ignored) {
                }
            }
            state.originalTextColors.clear();
        }
        if (!state.originalImageTints.isEmpty()) {
            for (Map.Entry<ImageView, ColorStateList> e : state.originalImageTints.entrySet()) {
                try {
                    e.getKey().clearColorFilter();
                    e.getKey().setImageTintList(e.getValue());
                } catch (Throwable ignored) {
                }
            }
            state.originalImageTints.clear();
        }
    }

    /**
     * Extracts outer visual insets from Gboard's InsetDrawable / StateListDrawable keycaps
     * so our glass keycaps preserve Gboard's exact inter-key spacing without touching neighbors.
     */
    private static Rect extractVisualInset(Drawable drawable, int role, float density) {
        Rect out = new Rect();
        Drawable cur = drawable;
        for (int depth = 0; depth < 8 && cur != null; depth++) {
            if (cur instanceof InsetDrawable inset) {
                Rect pad = new Rect();
                if (inset.getPadding(pad)) {
                    out.left += pad.left;
                    out.top += pad.top;
                    out.right += pad.right;
                    out.bottom += pad.bottom;
                }
                cur = inset.getDrawable();
            } else if (cur instanceof StateListDrawable sld) {
                cur = sld.getCurrent();
            } else if (cur instanceof RippleDrawable ripple) {
                Drawable bg = ripple.findDrawableByLayerId(android.R.id.background);
                if (bg == null || bg == cur) break;
                cur = bg;
            } else if (cur instanceof DrawableWrapper wrapper) {
                cur = wrapper.getDrawable();
            } else {
                break;
            }
        }
        if (role == CouiGlassKeyDrawable.ROLE_CIRCLE_PILL && out.isEmpty()) {
            int p = Math.round(2f * density);
            out.set(p, p, p, p);
        }
        return out;
    }

    private static View findKeyboardRoot(View scope) {
        View docked = findVisibleByTag(scope, DOCKED_ROOT_TAG);
        return docked != null ? docked : findVisibleByTag(scope, FLOATING_ROOT_TAG);
    }

    private static View findVisibleByTag(View view, String expectedTag) {
        if (view == null) return null;
        if (expectedTag.equals(view.getTag())
                && view.getVisibility() == View.VISIBLE
                && view.getWidth() > 0 && view.getHeight() > 0) {
            return view;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0, c = group.getChildCount(); i < c; i++) {
                View match = findVisibleByTag(group.getChildAt(i), expectedTag);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static void scheduleHideGrace(View inputView, SessionState state) {
        state.hiding = true;
        cancelPendingCleanup(state);
        float scale = 1f;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                scale = android.animation.ValueAnimator.getDurationScale();
            }
        } catch (Throwable ignored) {
        }
        long delay = scale <= 0f ? 0L : Math.round(HIDE_GRACE_MS * scale);
        Runnable cleanup = () -> {
            state.hideCleanup = null;
            if (state.hiding) {
                detachPreDraw(state);
            }
        };
        state.hideCleanup = cleanup;
        if (delay <= 0L) {
            cleanup.run();
        } else {
            inputView.postDelayed(cleanup, delay);
        }
    }

    private static void cancelPendingCleanup(SessionState state) {
        if (state.hideCleanup != null && state.observedInputView != null) {
            state.observedInputView.removeCallbacks(state.hideCleanup);
        }
        state.hideCleanup = null;
    }

    private static void detachPreDraw(SessionState state) {
        if (state.vto != null) {
            try {
                if (state.vto.isAlive()) {
                    if (state.preDrawListener != null) {
                        state.vto.removeOnPreDrawListener(state.preDrawListener);
                    }
                    if (state.globalLayoutListener != null) {
                        state.vto.removeOnGlobalLayoutListener(state.globalLayoutListener);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        state.vto = null;
        state.preDrawListener = null;
        state.globalLayoutListener = null;
    }

    private static void restoreAllVisuals(SessionState state) {
        state.blurController.clearAll();
        for (Map.Entry<View, Drawable> e : state.originalSurfaceBackgrounds.entrySet()) {
            try {
                e.getKey().setBackground(e.getValue());
            } catch (Throwable ignored) {
            }
        }
        state.originalSurfaceBackgrounds.clear();

        for (Map.Entry<View, Drawable> e : state.replacedBackgrounds.entrySet()) {
            try {
                e.getKey().setBackground(e.getValue());
            } catch (Throwable ignored) {
            }
        }
        state.replacedBackgrounds.clear();

        for (Map.Entry<ImageView, Drawable> e : state.replacedImageDrawables.entrySet()) {
            try {
                e.getKey().setImageDrawable(e.getValue());
            } catch (Throwable ignored) {
            }
        }
        state.replacedImageDrawables.clear();
        restoreTintedViews(state);
        state.tintCanary = null;
        state.iconTintCanary = null;
        state.targets.clear();
        state.wrapperClearTargets.clear();
    }

    private static void teardownSession(View inputView, SessionState state) {
        cancelPendingCleanup(state);
        detachPreDraw(state);
        if (state.layoutListener != null) {
            try {
                inputView.removeOnLayoutChangeListener(state.layoutListener);
            } catch (Throwable ignored) {
            }
            state.layoutListener = null;
        }
        restoreAllVisuals(state);
    }

    private static final class TaggedTarget {
        final WeakReference<View> view;
        final String tag;
        final int kind;

        TaggedTarget(View view, String tag, int kind) {
            this.view = new WeakReference<>(view);
            this.tag = tag;
            this.kind = kind;
        }
    }

    private static final class SessionState {
        final ColorOs17BlurController blurController = new ColorOs17BlurController();
        final List<TaggedTarget> targets = new ArrayList<>(64);
        final List<WeakReference<View>> wrapperClearTargets = new ArrayList<>(8);
        final Map<View, Drawable> originalSurfaceBackgrounds = new IdentityHashMap<>();
        final Map<View, Drawable> replacedBackgrounds = new IdentityHashMap<>();
        final Map<ImageView, Drawable> replacedImageDrawables = new IdentityHashMap<>();
        final Map<TextView, ColorStateList> originalTextColors = new IdentityHashMap<>();
        final Map<ImageView, ColorStateList> originalImageTints = new IdentityHashMap<>();
        WeakReference<TextView> tintCanary;
        WeakReference<ImageView> iconTintCanary;

        View observedInputView;
        ViewTreeObserver vto;
        ViewTreeObserver.OnPreDrawListener preDrawListener;
        ViewTreeObserver.OnGlobalLayoutListener globalLayoutListener;
        View.OnLayoutChangeListener layoutListener;
        WeakReference<View> keyboardRoot;

        boolean structureDirty = true;
        boolean hiding;
        boolean wasApplied;
        Runnable hideCleanup;

        int appliedConfigVersion = -1;
        boolean appliedDark;
        int appliedAccent;
        int appliedRootW = -1;
        int appliedRootH = -1;
    }
}
