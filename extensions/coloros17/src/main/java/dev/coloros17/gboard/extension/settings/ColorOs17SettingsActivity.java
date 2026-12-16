package dev.coloros17.gboard.extension.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import dev.coloros17.gboard.extension.blur.ColorOs17BlurController;
import dev.coloros17.gboard.extension.drawable.CouiActionKeyDrawable;
import dev.coloros17.gboard.extension.drawable.CouiGlassKeyDrawable;
import dev.coloros17.gboard.extension.drawable.CouiPanelContourDrawable;
import dev.coloros17.gboard.extension.motion.DampedSpringEngine;
import dev.coloros17.gboard.extension.motion.OplusHaptics;
import dev.coloros17.gboard.extension.shader.CouiContourShaderEngine;
import dev.coloros17.gboard.extension.theme.ColorOs17Palette;
import dev.coloros17.gboard.extension.theme.ColorOs17Prefs;
import dev.coloros17.gboard.extension.theme.HctColorUtil;

/**
 * Native ColorOS 17–styled Settings Activity (zero external layout/resource IDs).
 * Features a live interactive ColorOS 17 mini-keyboard preview at the top over a frosted wallpaper
 * backdrop so you can test keys, springs, spotlight, contour glow, and Monet colors in real time.
 */
public final class ColorOs17SettingsActivity extends Activity {
    private float density;
    private boolean pageDark;
    private int pageBg;
    private int cardBg;
    private int textPrimary;
    private int textSecondary;
    private int dividerColor;
    private int accentColor;

    private FrameLayout previewPanelContainer;
    private View previewBackdrop;
    private CouiPanelContourDrawable previewPanelContour;
    private GradientDrawable previewPanelTint;
    private final List<PreviewKeySlot> previewKeys = new ArrayList<>();
    private TextView previewEnterView;
    private CouiActionKeyDrawable previewEnterDrawable;
    private TextView statusPill;
    private EditText testInputField;

    private static final class PreviewKeySlot {
        final TextView view;
        final CouiGlassKeyDrawable drawable;
        final int role;

        PreviewKeySlot(TextView view, CouiGlassKeyDrawable drawable, int role) {
            this.view = view;
            this.drawable = drawable;
            this.role = role;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        rebuildUi();
    }

    private void rebuildUi() {
        ColorOs17Prefs.Config cfg = ColorOs17Prefs.snapshot(this);
        ColorOs17Palette palette = ColorOs17Palette.resolve(this, cfg);
        pageDark = palette.dark;
        accentColor = palette.enterAccent;

        // Authentic ColorOS 17 flat content palette (OLED #000000 dark / #F0F1F2 light)
        pageBg = pageDark ? 0xFF000000 : 0xFFF0F1F2;
        cardBg = pageDark ? 0xFF1A1A1A : 0xFFFFFFFF;
        textPrimary = pageDark ? 0xE6FFFFFF : 0xE6000000;
        textSecondary = pageDark ? 0x8AFFFFFF : 0x8A000000;
        dividerColor = pageDark ? 0x26FFFFFF : 0x1A000000;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(pageBg);
        root.setFitsSystemWindows(true);

        // Top Bar (ColorOS 17 circular back glass button + title + Reset pill)
        root.addView(buildTopBar());

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(36));

        // 1. Live Interactive ColorOS 17 Mini-Keyboard Preview Card
        content.addView(buildLivePreviewCard());

        // 2. Quick Test Input Field (tap here to summon the real patched Gboard right inside Settings!)
        content.addView(buildTestInputCard());

        // 3. Master & Mode Card
        content.addView(buildSectionTitle("Appearance & Mode"));
        LinearLayout appearanceCard = buildCard();
        appearanceCard.addView(buildToggleRow(
                "Enable ColorOS 17 UI",
                "Apply frosted glass, luminous contour glow & 120fps motion",
                cfg.enabled,
                v -> updateBool(ColorOs17Prefs.KEY_ENABLED, v)));
        appearanceCard.addView(buildDivider());
        appearanceCard.addView(buildSegmentedRow(
                "Visual Effects Tier",
                new String[]{"Full Luminous", "Balanced", "Solid"},
                cfg.visualTier,
                idx -> updateInt(ColorOs17Prefs.KEY_VISUAL_TIER, idx)));
        appearanceCard.addView(buildDivider());
        appearanceCard.addView(buildSegmentedRow(
                "Theme Mode",
                new String[]{"Auto", "Dark Glass", "Light Glass"},
                cfg.themeMode,
                idx -> {
                    updateInt(ColorOs17Prefs.KEY_THEME_MODE, idx);
                    rebuildUi();
                }));
        content.addView(appearanceCard);

        // 4. Frosted Glass & Geometry Card
        content.addView(buildSectionTitle("Frosted Glass & Geometry"));
        LinearLayout glassCard = buildCard();
        glassCard.addView(buildSliderRow(
                "Backdrop Blur Radius",
                0, 120, cfg.blurRadiusPx, " px",
                val -> updateInt(ColorOs17Prefs.KEY_BLUR_RADIUS, val)));
        glassCard.addView(buildDivider());
        glassCard.addView(buildSliderRowWithAuto(
                "Panel Glass Opacity",
                10, 100, cfg.panelOpacity, "%",
                val -> updateInt(ColorOs17Prefs.KEY_PANEL_OPACITY, val)));
        glassCard.addView(buildDivider());
        glassCard.addView(buildSliderRowWithAuto(
                "Keycap Glass Opacity",
                5, 100, cfg.keyOpacity, "%",
                val -> updateInt(ColorOs17Prefs.KEY_KEY_OPACITY, val)));
        glassCard.addView(buildDivider());
        glassCard.addView(buildSliderRow(
                "Panel Top Corner Radius",
                0, 36, cfg.panelCornerDp, " dp",
                val -> updateInt(ColorOs17Prefs.KEY_PANEL_CORNER_DP, val)));
        glassCard.addView(buildDivider());
        glassCard.addView(buildSliderRow(
                "Keycap Corner Radius",
                4, 18, cfg.keyCornerDp, " dp",
                val -> updateInt(ColorOs17Prefs.KEY_KEY_CORNER_DP, val)));
        glassCard.addView(buildDivider());
        glassCard.addView(buildToggleRow(
                "Seamless Navigation Bar",
                "Extend blurred glass smoothly under gesture bar",
                cfg.seamlessNavBar,
                v -> updateBool(ColorOs17Prefs.KEY_SEAMLESS_NAV, v)));
        content.addView(glassCard);

        // 5. Luminous Contour Effects Card
        content.addView(buildSectionTitle("Contour Glow (凝光视效)"));
        LinearLayout contourCard = buildCard();
        contourCard.addView(buildToggleRow(
                "Luminous Contour Rim",
                "Signature ColorOS 17 specular top & bottom edge catchlights",
                cfg.contourEnabled,
                v -> updateBool(ColorOs17Prefs.KEY_CONTOUR_ENABLED, v)));
        contourCard.addView(buildDivider());
        contourCard.addView(buildSliderRow(
                "Contour Glow Intensity",
                0, 100, cfg.contourIntensity, "%",
                val -> updateInt(ColorOs17Prefs.KEY_CONTOUR_INTENSITY, val)));
        contourCard.addView(buildDivider());
        contourCard.addView(buildToggleRow(
                "Keyboard Panel Top Rim Glow",
                "Soft curved specular highlight along the top edge of keyboard",
                cfg.panelTopGlowEnabled,
                v -> updateBool(ColorOs17Prefs.KEY_PANEL_TOP_GLOW, v)));
        contourCard.addView(buildDivider());
        contourCard.addView(buildToggleRow(
                "Keycap & Pill Contour Glow",
                "Top (stronger) & bottom (softer) glass rim on each key",
                cfg.keyContourEnabled,
                v -> updateBool(ColorOs17Prefs.KEY_KEY_CONTOUR, v)));
        content.addView(contourCard);

        // 6. Enter Button Dynamic Accent Card
        content.addView(buildSectionTitle("Enter / Action Button Accent"));
        LinearLayout accentCard = buildCard();
        accentCard.addView(buildAccentSwatchRow(cfg));
        accentCard.addView(buildDivider());
        accentCard.addView(buildToggleRow(
                "ColorOS HCT Chroma Boost",
                "Enhance muted wallpaper Monet accents so Enter pops vibrantly",
                cfg.enterMonetBoost,
                v -> updateBool(ColorOs17Prefs.KEY_ENTER_MONET_BOOST, v)));
        accentCard.addView(buildDivider());
        accentCard.addView(buildToggleRow(
                "Caustic Outer Glow",
                "Subtle colored luminous halo around the Enter button",
                cfg.enterCausticGlow,
                v -> updateBool(ColorOs17Prefs.KEY_ENTER_CAUSTIC_GLOW, v)));
        content.addView(accentCard);

        // 7. Motion, Popups & Haptics Card
        content.addView(buildSectionTitle("Touch Motion & Haptics"));
        LinearLayout motionCard = buildCard();
        motionCard.addView(buildToggleRow(
                "120fps Spring Key Press",
                "ColorOS area-weighted squeeze and elastic spring rebound",
                cfg.springPressEnabled,
                v -> updateBool(ColorOs17Prefs.KEY_SPRING_PRESS, v)));
        motionCard.addView(buildDivider());
        motionCard.addView(buildSegmentedRow(
                "Spring Strength",
                new String[]{"Subtle", "ColorOS", "Bouncy"},
                cfg.springStrength,
                idx -> updateInt(ColorOs17Prefs.KEY_SPRING_STRENGTH, idx)));
        motionCard.addView(buildDivider());
        motionCard.addView(buildToggleRow(
                "Fingertip Spotlight Glow",
                "AGSL radial light blooming under your finger on keypress",
                cfg.spotlightEnabled,
                v -> updateBool(ColorOs17Prefs.KEY_SPOTLIGHT, v)));
        motionCard.addView(buildDivider());
        motionCard.addView(buildToggleRow(
                "Frosted Glass Key Popups",
                "Glass contour preview bubbles with snappy spring pop-in",
                cfg.glassPopupsEnabled,
                v -> updateBool(ColorOs17Prefs.KEY_GLASS_POPUPS, v)));
        motionCard.addView(buildDivider());
        boolean oplusSupported = OplusHaptics.isSupported(this);
        motionCard.addView(buildToggleRow(
                "ColorOS O-Haptics (Waveform 490)",
                oplusSupported
                        ? "OPPO linear-motor keyboard tap (turn off Gboard stock vibration if double-tapping)"
                        : "Native OPPO linear-motor service not detected on this device",
                cfg.oplusHapticsEnabled,
                v -> {
                    updateBool(ColorOs17Prefs.KEY_OPLUS_HAPTICS, v);
                    if (v) OplusHaptics.triggerKeyTap(this);
                }));
        motionCard.addView(buildDivider());
        motionCard.addView(buildToggleRow(
                "Respect Power Saver & Reduce Motion",
                "Automatically switch to low-power rendering when active",
                cfg.respectPowerMode,
                v -> updateBool(ColorOs17Prefs.KEY_RESPECT_POWER_MODE, v)));
        content.addView(motionCard);

        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        configureSystemBars();
        refreshPreview();
    }

    private void configureSystemBars() {
        try {
            Window window = getWindow();
            if (window == null) return;
            window.setStatusBarColor(pageBg);
            window.setNavigationBarColor(pageBg);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && window.peekDecorView() != null) {
                WindowInsetsController ctrl = window.getInsetsController();
                if (ctrl != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(pageDark ? 0 : mask, mask);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(12), dp(16), dp(8));

        TextView backBtn = new TextView(this);
        backBtn.setText("←");
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        backBtn.setTextColor(textPrimary);
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setBackground(pillDrawable(cardBg, 999f));
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        backBtn.setLayoutParams(backLp);
        backBtn.setOnClickListener(v -> finish());
        bar.addView(backBtn);

        TextView title = new TextView(this);
        title.setText("ColorOS 17 UI");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(textPrimary);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(14);
        title.setLayoutParams(titleLp);
        bar.addView(title);

        TextView resetBtn = new TextView(this);
        resetBtn.setText("Reset");
        resetBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        resetBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        resetBtn.setTextColor(textPrimary);
        resetBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        resetBtn.setBackground(pillDrawable(cardBg, dp(20)));
        resetBtn.setOnClickListener(v -> {
            ColorOs17Prefs.resetDefaults(this);
            CouiContourShaderEngine.clearCache();
            Toast.makeText(this, "Reset to ColorOS 17 defaults", Toast.LENGTH_SHORT).show();
            rebuildUi();
        });
        bar.addView(resetBtn);
        return bar;
    }

    private View buildLivePreviewCard() {
        previewKeys.clear();

        FrameLayout outer = new FrameLayout(this);
        LinearLayout.LayoutParams outerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        outerLp.bottomMargin = dp(12);
        outer.setLayoutParams(outerLp);
        outer.setClipToOutline(true);
        GradientDrawable clipBg = new GradientDrawable();
        clipBg.setCornerRadius(dp(26));
        clipBg.setColor(0xFF10131C);
        outer.setBackground(clipBg);

        // Colorful simulated wallpaper behind the mini-keyboard so glass blur & translucency shine!
        previewBackdrop = new View(this) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas canvas) {
                int w = getWidth();
                int h = getHeight();
                if (w <= 0 || h <= 0) return;
                p.setShader(new LinearGradient(
                        0f, 0f, w, h,
                        pageDark
                                ? new int[]{0xFF2B1C3D, 0xFF1E3254, 0xFF47213E, 0xFF152938}
                                : new int[]{0xFFE6D5F7, 0xFFCDE5FA, 0xFFFADAE8, 0xFFD9EEF5},
                        null, Shader.TileMode.CLAMP));
                canvas.drawRect(0f, 0f, w, h, p);
                p.setShader(null);
                // Soft bokeh circles like ColorOS Inspiration Wallpapers
                p.setColor(pageDark ? 0x66FF4D9E : 0x55FF7DB8);
                canvas.drawCircle(w * 0.80f, h * 0.72f, w * 0.24f, p);
                p.setColor(pageDark ? 0x553B9EFF : 0x5564B5FF);
                canvas.drawCircle(w * 0.22f, h * 0.35f, w * 0.26f, p);
                p.setColor(pageDark ? 0x44FFB84D : 0x44FFD080);
                canvas.drawCircle(w * 0.56f, h * 0.28f, w * 0.16f, p);
            }
        };
        outer.addView(previewBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(238)));

        // Top diagnostic pill floating above the mini-keyboard
        statusPill = new TextView(this);
        statusPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        statusPill.setTextColor(0xFFFFFFFF);
        statusPill.setPadding(dp(10), dp(4), dp(10), dp(4));
        statusPill.setBackground(pillDrawable(0x66000000, dp(12)));
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        pillLp.topMargin = dp(10);
        outer.addView(statusPill, pillLp);

        // Mini-keyboard glass panel docked at bottom of preview card
        previewPanelContainer = new FrameLayout(this);
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(194));
        panelLp.gravity = Gravity.BOTTOM;
        previewPanelContainer.setLayoutParams(panelLp);
        previewPanelTint = new GradientDrawable();
        previewPanelContainer.setBackground(previewPanelTint);
        previewPanelContainer.setClipToOutline(true);

        previewPanelContour = new CouiPanelContourDrawable(density);
        previewPanelContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            previewPanelContour.setBounds(0, 0, r - l, b - t);
        });
        previewPanelContainer.getOverlay().add(previewPanelContour);

        LinearLayout kbColumn = new LinearLayout(this);
        kbColumn.setOrientation(LinearLayout.VERTICAL);
        kbColumn.setPadding(dp(8), dp(10), dp(8), dp(10));
        kbColumn.setClipChildren(false);
        kbColumn.setClipToPadding(false);

        // Row 0: Circular toolbar pills (matching Xiaohongshu screenshot)
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.addView(makePreviewKey("⊞", CouiGlassKeyDrawable.ROLE_CIRCLE_PILL, dp(32), dp(32), 0f));
        View spacer = new View(this);
        toolbar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        toolbar.addView(makePreviewKey("🎤", CouiGlassKeyDrawable.ROLE_CIRCLE_PILL, dp(32), dp(32), 0f));
        toolbar.addView(makePreviewKey("☺", CouiGlassKeyDrawable.ROLE_CIRCLE_PILL, dp(32), dp(32), 0f));
        toolbar.addView(makePreviewKey("⌄", CouiGlassKeyDrawable.ROLE_CIRCLE_PILL, dp(32), dp(32), 0f));
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.bottomMargin = dp(8);
        kbColumn.addView(toolbar, tbLp);

        // Row 1: Q W E R T Y U I O P
        LinearLayout row1 = makeKeyRow();
        for (String ch : new String[]{"Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"}) {
            row1.addView(makePreviewKey(ch, CouiGlassKeyDrawable.ROLE_LETTER, 0, dp(38), 1f));
        }
        kbColumn.addView(row1);

        // Row 2: A S D F G H J K L
        LinearLayout row2 = makeKeyRow();
        row2.setPadding(dp(12), 0, dp(12), 0);
        for (String ch : new String[]{"A", "S", "D", "F", "G", "H", "J", "K", "L"}) {
            row2.addView(makePreviewKey(ch, CouiGlassKeyDrawable.ROLE_LETTER, 0, dp(38), 1f));
        }
        kbColumn.addView(row2);

        // Row 3: 123 , [Space] . [Search/Enter]
        LinearLayout row3 = makeKeyRow();
        row3.setClipChildren(false);
        row3.addView(makePreviewKey("123", CouiGlassKeyDrawable.ROLE_MODIFIER, 0, dp(38), 1.4f));
        row3.addView(makePreviewKey(",", CouiGlassKeyDrawable.ROLE_MODIFIER, 0, dp(38), 0.9f));
        row3.addView(makePreviewKey("ColorOS 17", CouiGlassKeyDrawable.ROLE_SPACE, 0, dp(38), 3.6f));
        row3.addView(makePreviewKey(".", CouiGlassKeyDrawable.ROLE_MODIFIER, 0, dp(38), 0.9f));

        // Enter action button with dynamic Monet + caustic glow
        previewEnterView = new TextView(this);
        previewEnterView.setText("Search");
        previewEnterView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        previewEnterView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        previewEnterView.setGravity(Gravity.CENTER);
        previewEnterDrawable = new CouiActionKeyDrawable(null, density, null, null, false);
        previewEnterView.setBackground(previewEnterDrawable);
        LinearLayout.LayoutParams enterLp = new LinearLayout.LayoutParams(0, dp(38), 1.9f);
        enterLp.setMargins(dp(3), dp(3), dp(3), dp(3));
        previewEnterView.setLayoutParams(enterLp);
        attachInteractivePreviewMotion(previewEnterView);
        row3.addView(previewEnterView);
        kbColumn.addView(row3);

        previewPanelContainer.addView(kbColumn);
        outer.addView(previewPanelContainer);
        return outer;
    }

    private LinearLayout makeKeyRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(2);
        row.setLayoutParams(lp);
        return row;
    }

    private TextView makePreviewKey(String label, int role, int fixedW, int heightPx, float weight) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, role == CouiGlassKeyDrawable.ROLE_SPACE ? 11 : 13);
        tv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        tv.setGravity(Gravity.CENTER);
        CouiGlassKeyDrawable drawable = new CouiGlassKeyDrawable(null, role, density, null, null, false);
        tv.setBackground(drawable);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(fixedW, heightPx, weight);
        lp.setMargins(dp(2.5f), dp(2.5f), dp(2.5f), dp(2.5f));
        tv.setLayoutParams(lp);
        attachInteractivePreviewMotion(tv);
        previewKeys.add(new PreviewKeySlot(tv, drawable, role));
        return tv;
    }

    private void attachInteractivePreviewMotion(View keyView) {
        keyView.setClickable(true);
        keyView.setOnTouchListener((v, ev) -> {
            ColorOs17Prefs.Config cfg = ColorOs17Prefs.snapshot(this);
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.setPressed(true);
                DampedSpringEngine.get().updateHotspot(v, ev.getX(), ev.getY());
                DampedSpringEngine.get().onKeyPress(
                        v, true, cfg.effectiveSpring(this), cfg.effectiveSpotlight(this), cfg.springStrength);
                if (cfg.oplusHapticsEnabled) {
                    OplusHaptics.triggerKeyTap(this);
                }
            } else if (action == MotionEvent.ACTION_MOVE) {
                DampedSpringEngine.get().updateHotspot(v, ev.getX(), ev.getY());
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.setPressed(false);
                DampedSpringEngine.get().onKeyPress(
                        v, false, cfg.effectiveSpring(this), cfg.effectiveSpotlight(this), cfg.springStrength);
            }
            return true;
        });
    }

    private void refreshPreview() {
        ColorOs17Prefs.Config cfg = ColorOs17Prefs.snapshot(this);
        ColorOs17Palette pal = ColorOs17Palette.resolve(this, cfg);

        boolean blurOn = cfg.effectiveBlur(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && previewBackdrop != null) {
            if (blurOn && cfg.blurRadiusPx > 0) {
                float sigma = Math.max(4f, cfg.blurRadiusPx * 0.45f);
                previewBackdrop.setRenderEffect(
                        RenderEffect.createBlurEffect(sigma, sigma, Shader.TileMode.CLAMP));
            } else {
                previewBackdrop.setRenderEffect(null);
            }
        }

        float panelR = cfg.panelCornerDp * density;
        previewPanelTint.setColor(pal.panelFill);
        previewPanelTint.setCornerRadii(new float[]{panelR, panelR, panelR, panelR, 0, 0, 0, 0});
        previewPanelContainer.invalidateOutline();

        previewPanelContour.updateStyle(
                panelR,
                cfg.panelTopGlowEnabled ? pal.panelContourLineAlpha : 0f,
                cfg.panelTopGlowEnabled ? pal.panelInnerGlowAlpha : 0f,
                pal.dark,
                cfg.enabled && cfg.contourEnabled && cfg.panelTopGlowEnabled);

        float keyR = cfg.keyCornerDp * density;
        boolean keyContour = cfg.contourEnabled && cfg.keyContourEnabled;
        for (PreviewKeySlot slot : previewKeys) {
            int fill;
            float line;
            float glow;
            if (slot.role == CouiGlassKeyDrawable.ROLE_CIRCLE_PILL) {
                fill = pal.circlePillFill;
                line = keyContour ? pal.circleContourLineAlpha : 0f;
                glow = keyContour ? pal.circleInnerGlowAlpha : 0f;
            } else if (slot.role == CouiGlassKeyDrawable.ROLE_MODIFIER) {
                fill = pal.modifierKeyFill;
                line = keyContour ? pal.keyContourLineAlpha * 0.85f : 0f;
                glow = keyContour ? pal.keyInnerGlowAlpha * 0.8f : 0f;
            } else if (slot.role == CouiGlassKeyDrawable.ROLE_SPACE) {
                fill = pal.spaceKeyFill;
                line = keyContour ? pal.keyContourLineAlpha : 0f;
                glow = keyContour ? pal.keyInnerGlowAlpha : 0f;
            } else {
                fill = pal.letterKeyFill;
                line = keyContour ? pal.keyContourLineAlpha : 0f;
                glow = keyContour ? pal.keyInnerGlowAlpha : 0f;
            }
            slot.drawable.updateStyle(fill, pal.modifierActivatedFill, keyR,
                    line, glow, pal.dark, pal.keyShadowColor, pal.configVersion);
            slot.view.setTextColor(slot.role == CouiGlassKeyDrawable.ROLE_SPACE
                    ? pal.secondaryText : pal.primaryText);
        }

        if (previewEnterDrawable != null && previewEnterView != null) {
            previewEnterDrawable.updateStyle(
                    pal.enterAccent,
                    keyR,
                    keyContour ? pal.actionContourLineAlpha : 0f,
                    pal.dark,
                    cfg.enterCausticGlow,
                    pal.configVersion);
            previewEnterView.setTextColor(pal.enterForeground);
        }

        if (statusPill != null) {
            String blurStatus = ColorOs17BlurController.isCrossWindowBlurSupported(this)
                    ? "Live Blur Ready" : "Solid Fallback";
            String accentHex = String.format("#%06X", pal.enterAccent & 0xFFFFFF);
            statusPill.setText("API " + Build.VERSION.SDK_INT + " · " + blurStatus
                    + " · Accent " + accentHex + " · Tap keys to test");
        }
    }

    private View buildTestInputCard() {
        LinearLayout card = buildCard();
        testInputField = new EditText(this);
        testInputField.setHint("Tap here to test your live ColorOS 17 Gboard...");
        testInputField.setHintTextColor(textSecondary);
        testInputField.setTextColor(textPrimary);
        testInputField.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        testInputField.setBackground(null);
        testInputField.setSingleLine(true);
        testInputField.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.addView(testInputField);
        return card;
    }

    private View buildSectionTitle(String title) {
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setTextColor(textSecondary);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        lp.bottomMargin = dp(6);
        lp.leftMargin = dp(8);
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout buildCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(pillDrawable(cardBg, dp(22)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private View buildDivider() {
        View d = new View(this);
        d.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(density * 0.6f)));
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(16);
        d.setLayoutParams(lp);
        return d;
    }

    private View buildToggleRow(String title, String subtitle, boolean initial, BoolCallback onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        t.setTextColor(textPrimary);
        texts.addView(t);

        if (!TextUtils.isEmpty(subtitle)) {
            TextView s = new TextView(this);
            s.setText(subtitle);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            s.setTextColor(textSecondary);
            s.setPadding(0, dp(2), dp(8), 0);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(initial);
        sw.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        sw.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{accentColor, pageDark ? 0x40FFFFFF : 0x29000000}));
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> onChange.onChanged(isChecked));
        row.addView(sw);

        row.setOnClickListener(v -> sw.toggle());
        return row;
    }

    private View buildSegmentedRow(String title, String[] labels, int selected, IntCallback onSelect) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(13), dp(16), dp(14));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        t.setTextColor(textPrimary);
        t.setPadding(0, 0, 0, dp(10));
        container.addView(t);

        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setPadding(dp(3), dp(3), dp(3), dp(3));
        track.setBackground(pillDrawable(pageDark ? 0xFF28282E : 0xFFE8EAEE, dp(14)));

        TextView[] pills = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView pill = new TextView(this);
            pill.setText(labels[i]);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(dp(6), dp(8), dp(6), dp(8));
            styleSegmentPill(pill, i == selected);
            pill.setOnClickListener(v -> {
                for (int j = 0; j < pills.length; j++) {
                    styleSegmentPill(pills[j], j == index);
                }
                onSelect.onChanged(index);
            });
            pills[i] = pill;
            track.addView(pill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        container.addView(track);
        return container;
    }

    private void styleSegmentPill(TextView pill, boolean active) {
        if (active) {
            pill.setBackground(pillDrawable(accentColor, dp(11)));
            pill.setTextColor(HctColorUtil.contrastForeground(accentColor));
        } else {
            pill.setBackground(null);
            pill.setTextColor(textSecondary);
        }
    }

    private View buildSliderRow(String title, int min, int max, int current, String unit, IntCallback onChange) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(13), dp(16), dp(12));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        t.setTextColor(textPrimary);
        header.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView valLabel = new TextView(this);
        valLabel.setText(current + unit);
        valLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        valLabel.setTextColor(accentColor);
        header.addView(valLabel);
        container.addView(header);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(Math.max(0, current - min));
        sb.setProgressTintList(ColorStateList.valueOf(accentColor));
        sb.setThumbTintList(ColorStateList.valueOf(accentColor));
        sb.setPadding(dp(6), dp(8), dp(6), dp(4));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = min + progress;
                valLabel.setText(v + unit);
                if (fromUser) onChange.onChanged(v);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        container.addView(sb);
        return container;
    }

    private View buildSliderRowWithAuto(String title, int min, int max, int current, String unit, IntCallback onChange) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(13), dp(16), dp(12));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        t.setTextColor(textPrimary);
        header.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView valLabel = new TextView(this);
        valLabel.setText(current < 0 ? "Auto" : (current + unit));
        valLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        valLabel.setTextColor(accentColor);
        header.addView(valLabel);

        TextView autoBtn = new TextView(this);
        autoBtn.setText("Auto");
        autoBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        autoBtn.setTextColor(textPrimary);
        autoBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        autoBtn.setBackground(pillDrawable(pageDark ? 0xFF2B2B32 : 0xFFE6E8EC, dp(10)));
        LinearLayout.LayoutParams autoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        autoLp.leftMargin = dp(8);
        autoBtn.setLayoutParams(autoLp);
        header.addView(autoBtn);
        container.addView(header);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(current < 0 ? ((max - min) / 2) : Math.max(0, current - min));
        sb.setProgressTintList(ColorStateList.valueOf(accentColor));
        sb.setThumbTintList(ColorStateList.valueOf(accentColor));
        sb.setPadding(dp(6), dp(8), dp(6), dp(4));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    int v = min + progress;
                    valLabel.setText(v + unit);
                    onChange.onChanged(v);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        autoBtn.setOnClickListener(v -> {
            valLabel.setText("Auto");
            onChange.onChanged(-1);
        });
        container.addView(sb);
        return container;
    }

    private View buildAccentSwatchRow(ColorOs17Prefs.Config cfg) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(13), dp(16), dp(14));

        TextView t = new TextView(this);
        t.setText("Accent Source");
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        t.setTextColor(textPrimary);
        t.setPadding(0, 0, 0, dp(10));
        container.addView(t);

        String[] names = {"Wallpaper", "COUI Blue", "Rose", "Emerald", "Amber", "Custom"};
        int monetPreview = HctColorUtil.enhanceColorOsAccent(
                HctColorUtil.readSystemMonetAccent(this, pageDark), pageDark);
        int[] colors = {
                monetPreview,
                HctColorUtil.COUI_BLUE_DARK,
                HctColorUtil.ROSE_PINK,
                HctColorUtil.EMERALD,
                HctColorUtil.AMBER,
                cfg.enterCustomColor
        };

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < names.length; i++) {
            final int mode = i;
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);

            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(colors[i]);
            if (cfg.enterAccentMode == mode) {
                dotBg.setStroke(dp(2.5f), pageDark ? 0xFFFFFFFF : 0xFF000000);
            }
            dot.setBackground(dotBg);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(34), dp(34));
            col.addView(dot, dotLp);

            TextView lbl = new TextView(this);
            lbl.setText(names[i]);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            lbl.setTextColor(cfg.enterAccentMode == mode ? textPrimary : textSecondary);
            lbl.setPadding(0, dp(5), 0, 0);
            col.addView(lbl);

            col.setOnClickListener(v -> {
                if (mode == ColorOs17Prefs.ACCENT_CUSTOM) {
                    promptCustomHexColor(cfg.enterCustomColor);
                } else {
                    updateInt(ColorOs17Prefs.KEY_ENTER_ACCENT_MODE, mode);
                    rebuildUi();
                }
            });

            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        container.addView(row);
        return container;
    }

    private void promptCustomHexColor(int currentColor) {
        EditText input = new EditText(this);
        input.setText(String.format("#%06X", currentColor & 0xFFFFFF));
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(9)});
        input.setSingleLine(true);

        new AlertDialog.Builder(this)
                .setTitle("Custom Enter Accent Hex")
                .setMessage("Enter a hex color (e.g. #FF2E93 or #1A8CFF):")
                .setView(input)
                .setPositiveButton("Apply", (d, which) -> {
                    try {
                        String raw = input.getText().toString().trim();
                        if (!raw.startsWith("#")) raw = "#" + raw;
                        int parsed = Color.parseColor(raw) | 0xFF000000;
                        SharedPreferences sp = ColorOs17Prefs.prefs(this);
                        if (sp != null) {
                            sp.edit()
                                    .putInt(ColorOs17Prefs.KEY_ENTER_CUSTOM_COLOR, parsed)
                                    .putInt(ColorOs17Prefs.KEY_ENTER_ACCENT_MODE, ColorOs17Prefs.ACCENT_CUSTOM)
                                    .apply();
                            ColorOs17Prefs.notifyChanged();
                            CouiContourShaderEngine.clearCache();
                            rebuildUi();
                        }
                    } catch (Throwable err) {
                        Toast.makeText(this, "Invalid hex color", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void updateBool(String key, boolean val) {
        SharedPreferences sp = ColorOs17Prefs.prefs(this);
        if (sp == null) return;
        sp.edit().putBoolean(key, val).apply();
        ColorOs17Prefs.notifyChanged();
        CouiContourShaderEngine.clearCache();
        refreshPreview();
    }

    private void updateInt(String key, int val) {
        SharedPreferences sp = ColorOs17Prefs.prefs(this);
        if (sp == null) return;
        sp.edit().putInt(key, val).apply();
        ColorOs17Prefs.notifyChanged();
        CouiContourShaderEngine.clearCache();
        refreshPreview();
    }

    private GradientDrawable pillDrawable(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    private interface BoolCallback {
        void onChanged(boolean value);
    }

    private interface IntCallback {
        void onChanged(int value);
    }
}
