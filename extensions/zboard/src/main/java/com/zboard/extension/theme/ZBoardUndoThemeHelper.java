package com.zboard.extension.theme;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * High-contrast Undo / Redo theming helper for Dark, OLED, and Light modes.
 * Uses ColorStateList keyed on state_enabled with alpha=1.0f so disabled icons
 * stay readable (#9AA4B2, >= 5.2:1 in Dark Mode) instead of being double-dimmed.
 * Non-destructive: never modifies OnClickListener, clickable, focusable, or enabled.
 */
public final class ZBoardUndoThemeHelper {
    // Dark / OLED / Auto-Dark (white for high visibility)
    public static final int DARK_ENABLED_FG = 0xFFFFFFFF;
    public static final int DARK_DISABLED_FG = 0xFFDCE2EC;
    public static final int DARK_ENABLED_BG = 0xFF2E3440;
    public static final int DARK_DISABLED_BG = 0xFF1F242D;
    public static final int DARK_ENABLED_BORDER = 0x38FFFFFF;
    public static final int DARK_DISABLED_BORDER = 0x1FFFFFFF;

    // Light / Auto-Light
    public static final int LIGHT_ENABLED_FG = 0xFF14171D;
    public static final int LIGHT_DISABLED_FG = 0xFF5E6775;
    public static final int LIGHT_ENABLED_BG = 0xFFE6ECF5;
    public static final int LIGHT_DISABLED_BG = 0xFFF0F3F7;
    public static final int LIGHT_ENABLED_BORDER = 0x1F000000;
    public static final int LIGHT_DISABLED_BORDER = 0x14000000;

    // Subtle idle center suggestion slot highlight (replaces muddy dark rectangle)
    public static final int DARK_IDLE_CENTER_HIGHLIGHT = 0x1AFFFFFF;
    public static final int LIGHT_IDLE_CENTER_HIGHLIGHT = 0x0F000000;

    private static final int[][] STATES = new int[][]{
            new int[]{android.R.attr.state_enabled},
            new int[]{-android.R.attr.state_enabled}
    };

    private ZBoardUndoThemeHelper() {}

    public static ColorStateList createForegroundStateList(boolean isDark) {
        int[] colors = isDark
                ? new int[]{DARK_ENABLED_FG, DARK_DISABLED_FG}
                : new int[]{LIGHT_ENABLED_FG, LIGHT_DISABLED_FG};
        return new ColorStateList(STATES, colors);
    }

    public static void applyRecursive(View root, boolean isDark) {
        if (root == null) return;
        try {
            if (isUndoOrRedoView(root)) {
                styleUndoView(root, isDark);
            }
            if (root instanceof ViewGroup vg) {
                for (int i = 0, n = vg.getChildCount(); i < n; i++) {
                    applyRecursive(vg.getChildAt(i), isDark);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isUndoOrRedoView(View v) {
        CharSequence desc = v.getContentDescription();
        if (desc != null) {
            String d = desc.toString().toLowerCase();
            if (d.contains("undo") || d.contains("redo")) return true;
        }
        if (v instanceof TextView tv && tv.getText() != null) {
            String t = tv.getText().toString().trim().toLowerCase();
            if (t.equals("undo") || t.equals("redo")) return true;
        }
        int id = v.getId();
        if (id != View.NO_ID) {
            try {
                String entry = v.getResources().getResourceEntryName(id).toLowerCase();
                if (entry.contains("undo") || entry.contains("redo")) return true;
            } catch (Resources.NotFoundException ignored) {
            }
        }
        return false;
    }

    private static void styleUndoView(View v, boolean isDark) {
        ColorStateList fg = createForegroundStateList(isDark);
        // Prevent double-dimming when Gboard disables the Undo/Redo button
        v.setAlpha(1.0f);

        if (v instanceof ImageView iv) {
            Drawable d = iv.getDrawable();
            if (d != null) d.clearColorFilter();
            iv.setImageTintMode(PorterDuff.Mode.SRC_IN);
            iv.setImageTintList(fg);
        }

        if (v instanceof TextView tv) {
            tv.setTextColor(fg);
            for (Drawable d : tv.getCompoundDrawablesRelative()) {
                if (d != null) d.mutate().setTintList(fg);
            }
            for (Drawable d : tv.getCompoundDrawables()) {
                if (d != null) d.mutate().setTintList(fg);
            }
            float density = v.getResources().getDisplayMetrics().density;
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(14f * density);
            boolean enabled = v.isEnabled();
            bg.setColor(isDark
                    ? (enabled ? DARK_ENABLED_BG : DARK_DISABLED_BG)
                    : (enabled ? LIGHT_ENABLED_BG : LIGHT_DISABLED_BG));
            bg.setStroke(Math.max(1, Math.round(density)), isDark
                    ? (enabled ? DARK_ENABLED_BORDER : DARK_DISABLED_BORDER)
                    : (enabled ? LIGHT_ENABLED_BORDER : LIGHT_DISABLED_BORDER));
            v.setBackground(bg);
        }
    }
}
