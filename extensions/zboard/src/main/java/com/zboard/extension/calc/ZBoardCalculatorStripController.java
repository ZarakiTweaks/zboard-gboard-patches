package com.zboard.extension.calc;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;

import com.zboard.extension.theme.ZBoardCorrectionThemeHelper;

/**
 * Manages the reusable "zboard_calc_chip" pill inside the recommendation/correction strip.
 * Coexists with Gboard's native word correction candidates — never hides, removes, or
 * replaces native candidate views.
 */
public final class ZBoardCalculatorStripController {
    public static final String CHIP_TAG = "zboard_calc_chip";

    private ZBoardCalculatorStripController() {}

    public static boolean isSensitiveField(EditorInfo info) {
        if (info == null) return false;
        int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
        int cls = info.inputType & InputType.TYPE_MASK_CLASS;
        if (cls == InputType.TYPE_CLASS_TEXT) {
            return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                    || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
        }
        if (cls == InputType.TYPE_CLASS_NUMBER) {
            return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        }
        return false;
    }

    public static void updateStrip(ViewGroup strip, InputConnection ic, EditorInfo info,
                                   boolean enabled, ZBoardCorrectionThemeHelper.Palette palette) {
        if (strip == null) return;
        try {
            View existing = strip.findViewWithTag(CHIP_TAG);
            if (!enabled || ic == null || isSensitiveField(info)) {
                if (existing != null) existing.setVisibility(View.GONE);
                return;
            }

            CharSequence before = ic.getTextBeforeCursor(64, 0);
            ZBoardCalculatorEngine.CalcResult result = before == null
                    ? null
                    : ZBoardCalculatorEngine.evaluateTrailing(before.toString());

            if (result == null) {
                if (existing != null) existing.setVisibility(View.GONE);
                return;
            }

            TextView chip = existing instanceof TextView ? (TextView) existing : createChip(strip.getContext());
            if (chip.getParent() == null) {
                strip.addView(chip, 0);
            }

            styleChip(chip, palette);
            chip.setText("= " + result.formattedValue);
            chip.setVisibility(View.VISIBLE);

            final String expr = result.expression;
            final String val = result.formattedValue;
            chip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                ic.deleteSurroundingText(expr.length(), 0);
                ic.commitText(val, 1);
                chip.setVisibility(View.GONE);
            });
            chip.setOnLongClickListener(v -> {
                ClipboardManager cm = (ClipboardManager) v.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Z-Board Calculator", val));
                }
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                chip.setText("Copied " + val);
                chip.postDelayed(() -> chip.setText("= " + val), 900L);
                return true;
            });
        } catch (Throwable ignored) {
            // Never abort Gboard's native text correction or cursor updates.
        }
    }

    private static TextView createChip(Context context) {
        TextView tv = new TextView(context);
        tv.setTag(CHIP_TAG);
        tv.setGravity(Gravity.CENTER);
        tv.setIncludeFontPadding(false);
        tv.setTextSize(14f);
        float d = context.getResources().getDisplayMetrics().density;
        int padH = Math.round(12f * d);
        int padV = Math.round(6f * d);
        tv.setPadding(padH, padV, padH, padV);
        ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.leftMargin = Math.round(6f * d);
        lp.rightMargin = Math.round(6f * d);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static void styleChip(TextView chip, ZBoardCorrectionThemeHelper.Palette p) {
        float d = chip.getResources().getDisplayMetrics().density;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(14f * d);
        bg.setColor(p.chipBg);
        bg.setStroke(Math.max(1, Math.round(1f * d)), p.chipBorder);
        chip.setBackground(bg);
        chip.setTextColor(ZBoardCorrectionThemeHelper.ensureReadableTextColor(p.primaryText, p.chipBg));
    }
}
