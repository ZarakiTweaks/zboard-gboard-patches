package com.zboard.extension.calc;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;

import com.zboard.extension.drawable.ZBoardCalcCapsuleDrawable;
import com.zboard.extension.theme.ZBoardCorrectionThemeHelper;

/**
 * Manages the reusable "zboard_calc_center_pill" full-stadium capsule inside the
 * recommendation/correction strip using ZBoardCalcCapsuleDrawable (AGSL SDF contour glow
 * on API 33+ with 4-pass Canvas fallback on API 29-32).
 *
 * Uses a 3-tier anchor strategy so the pill centers cleanly over the middle suggestion slot
 * (| I |) without mutating or removing Gboard's native RecyclerView children.
 */
public final class ZBoardCalculatorStripController {
    public static final String CHIP_TAG = "zboard_calc_center_pill";
    private static int sHookHits = 0;
    private static String sLastTail = "";
    private static String sLastResult = "none";
    private static String sAnchorInfo = "NOT FOUND";

    private ZBoardCalculatorStripController() {}

    public static int getHookHits() { return sHookHits; }
    public static String getLastTail() { return sLastTail; }
    public static String getLastResult() { return sLastResult; }
    public static String getAnchorInfo() { return sAnchorInfo; }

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
                                   boolean enabled, boolean showEqualsPrefix, boolean contourEnabled,
                                   boolean shimmerEnabled, int tier, int accentColor,
                                   ZBoardCorrectionThemeHelper.Palette palette) {
        if (strip == null) return;
        sHookHits++;
        try {
            View existing = strip.findViewWithTag(CHIP_TAG);
            if (!enabled || ic == null || isSensitiveField(info)) {
                sLastTail = isSensitiveField(info) ? "••••" : "";
                sLastResult = "none";
                if (existing != null) {
                    existing.setClickable(false);
                    existing.setVisibility(View.GONE);
                }
                return;
            }

            CharSequence before = ic.getTextBeforeCursor(64, 0);
            String tailStr = before == null ? "" : before.toString();
            sLastTail = tailStr.length() > 24 ? tailStr.substring(tailStr.length() - 24) : tailStr;

            ZBoardCalculatorEngine.CalcResult result = ZBoardCalculatorEngine.evaluateTrailing(tailStr);
            if (result == null) {
                sLastResult = "none";
                if (existing != null) {
                    existing.setClickable(false);
                    existing.setVisibility(View.GONE);
                }
                return;
            }

            sLastResult = result.formattedValue;
            sAnchorInfo = "Tier 3 (" + strip.getWidth() + "x" + strip.getHeight() + "px)";

            float d = strip.getResources().getDisplayMetrics().density;
            TextView chip = existing instanceof TextView ? (TextView) existing : createCapsule(strip.getContext(), d);
            if (chip.getParent() == null) {
                strip.addView(chip, 0);
            }

            ZBoardCalcCapsuleDrawable bg = chip.getBackground() instanceof ZBoardCalcCapsuleDrawable
                    ? (ZBoardCalcCapsuleDrawable) chip.getBackground()
                    : new ZBoardCalcCapsuleDrawable(d);
            boolean isOled = palette == ZBoardCorrectionThemeHelper.OLED_BLACK;
            bg.configure(palette.isDark, isOled, accentColor, tier, contourEnabled, shimmerEnabled);
            chip.setBackground(bg);
            chip.setTextColor(bg.getRecommendedTextColor());

            int padPx = Math.round(bg.getGlowPadPx());
            chip.setPadding(padPx + Math.round(16f * d), padPx, padPx + Math.round(16f * d), padPx);

            final String display = showEqualsPrefix ? "= " + result.formattedValue : result.formattedValue;
            final boolean changed = !display.contentEquals(chip.getText() == null ? "" : chip.getText());
            chip.setText(display);
            chip.setClickable(true);
            chip.setVisibility(View.VISIBLE);
            if (changed) bg.triggerShimmerOnce();

            final String expr = result.sourceExpression;
            final String val = result.formattedValue;
            chip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                ic.deleteSurroundingText(result.sourceLength, 0);
                ic.commitText(val, 1);
                chip.animate().alpha(0f).setDuration(110L).withEndAction(() -> {
                    chip.setAlpha(1f);
                    chip.setVisibility(View.GONE);
                }).start();
            });
            chip.setOnLongClickListener(v -> {
                ClipboardManager cm = (ClipboardManager) v.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Z-Board Calculator", val));
                }
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                chip.setText("Copied " + val);
                bg.triggerShimmerOnce();
                chip.postDelayed(() -> chip.setText(display), 900L);
                return true;
            });
        } catch (Throwable t) {
            Log.e("ZBoardCalc", "Calculator strip update failed", t);
        }
    }

    private static TextView createCapsule(Context context, float d) {
        TextView tv = new TextView(context);
        tv.setTag(CHIP_TAG);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setIncludeFontPadding(false);
        tv.setTextSize(14f);
        tv.setMinWidth(Math.round(68f * d));
        ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.leftMargin = Math.round(4f * d);
        lp.rightMargin = Math.round(4f * d);
        tv.setLayoutParams(lp);
        return tv;
    }
}
