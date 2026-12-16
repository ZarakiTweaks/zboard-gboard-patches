package dev.coloros17.gboard.extension.drawable;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import dev.coloros17.gboard.extension.shader.CouiContourShaderEngine;
import dev.coloros17.gboard.extension.shader.CouiSpotlightShader;

/**
 * ColorOS 17 Frosted Glass Keycap / Pill Drawable.
 * - Uses pre-rendered LRU bitmap cache for 120fps zero-shader-overhead idle draws.
 * - Preserves original Gboard keycap visual insets so inter-key spacing stays pixel-exact.
 * - Supports live fingertip AGSL radial spotlight glow and contour rim boost on press!
 */
public final class CouiGlassKeyDrawable extends Drawable {
    public static final int ROLE_LETTER = 0;
    public static final int ROLE_MODIFIER = 1;
    public static final int ROLE_SPACE = 2;
    public static final int ROLE_CIRCLE_PILL = 3;
    public static final int ROLE_CHIP = 4;
    public static final int ROLE_POPUP = 5;

    private final Drawable original;
    private final int role;
    private final float density;
    private final Rect inset = new Rect();
    private final Rect padding = new Rect();
    private final boolean hasPadding;
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint pressWashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int fillArgb;
    private int activatedFillArgb;
    private float cornerRadiusPx;
    private float lineAlpha;
    private float innerGlowAlpha;
    private boolean dark;
    private int shadowColor;
    private int configVersion;

    private boolean isActivated;
    private boolean isPressed;
    private float spotlightProgress;
    private float spotlightRadiusPx;
    private float hotspotX = -1f;
    private float hotspotY = -1f;
    private Path clipPath;
    private int clipW = -1;
    private int clipH = -1;
    private float clipR = -1f;

    public CouiGlassKeyDrawable(
            Drawable original,
            int role,
            float density,
            Rect visualInset,
            Rect originalPadding,
            boolean hasOriginalPadding) {
        this.original = original;
        this.role = role;
        this.density = density;
        if (visualInset != null) {
            this.inset.set(visualInset);
        }
        if (originalPadding != null) {
            this.padding.set(originalPadding);
        }
        this.hasPadding = hasOriginalPadding;
    }

    public Drawable getOriginal() {
        return original;
    }

    public int getRole() {
        return role;
    }

    public void updateStyle(
            int fillArgb,
            int activatedFillArgb,
            float cornerRadiusPx,
            float lineAlpha,
            float innerGlowAlpha,
            boolean dark,
            int shadowColor,
            int configVersion) {
        if (this.fillArgb == fillArgb
                && this.activatedFillArgb == activatedFillArgb
                && Math.abs(this.cornerRadiusPx - cornerRadiusPx) < 0.25f
                && Math.abs(this.lineAlpha - lineAlpha) < 0.005f
                && Math.abs(this.innerGlowAlpha - innerGlowAlpha) < 0.005f
                && this.dark == dark
                && this.shadowColor == shadowColor
                && this.configVersion == configVersion) {
            return;
        }
        this.fillArgb = fillArgb;
        this.activatedFillArgb = activatedFillArgb;
        this.cornerRadiusPx = cornerRadiusPx;
        this.lineAlpha = lineAlpha;
        this.innerGlowAlpha = innerGlowAlpha;
        this.dark = dark;
        this.shadowColor = shadowColor;
        this.configVersion = configVersion;
        clipW = -1;
        invalidateSelf();
    }

    public void setSpotlightState(float progress, float radiusPx) {
        if (Math.abs(this.spotlightProgress - progress) < 0.002f
                && Math.abs(this.spotlightRadiusPx - radiusPx) < 1f) {
            return;
        }
        this.spotlightProgress = progress;
        this.spotlightRadiusPx = radiusPx;
        invalidateSelf();
    }

    public void setHotspotCoords(float x, float y) {
        this.hotspotX = x;
        this.hotspotY = y;
    }

    @Override
    public void setHotspot(float x, float y) {
        super.setHotspot(x, y);
        this.hotspotX = x;
        this.hotspotY = y;
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean pressed = false;
        boolean activated = false;
        if (state != null) {
            for (int s : state) {
                if (s == android.R.attr.state_pressed) pressed = true;
                else if (s == android.R.attr.state_activated || s == android.R.attr.state_selected) {
                    activated = true;
                }
            }
        }
        boolean changed = (pressed != this.isPressed) || (activated != this.isActivated);
        this.isPressed = pressed;
        this.isActivated = activated;
        if (changed) {
            invalidateSelf();
        }
        return changed;
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        int left = b.left + inset.left;
        int top = b.top + inset.top;
        int right = b.right - inset.right;
        int bottom = b.bottom - inset.bottom;
        int w = right - left;
        int h = bottom - top;
        if (w <= 1 || h <= 1) return;

        // Keep toolbar circular glass pills uniform & truly circular across all 5 toolbar items
        if (role == ROLE_CIRCLE_PILL) {
            int size = Math.min(Math.min(w, h), Math.round(36f * density));
            if (size > 0) {
                left += (w - size) / 2;
                top += (h - size) / 2;
                w = size;
                h = size;
            }
        }

        int style = (role == ROLE_CIRCLE_PILL)
                ? CouiContourShaderEngine.STYLE_CIRCLE
                : (role == ROLE_POPUP ? CouiContourShaderEngine.STYLE_POPUP : CouiContourShaderEngine.STYLE_KEY);
        float effRadius = (role == ROLE_CIRCLE_PILL) ? Math.min(w, h) * 0.5f : cornerRadiusPx;
        int baseFill = (isActivated && activatedFillArgb != 0) ? activatedFillArgb : fillArgb;

        Bitmap cached = CouiContourShaderEngine.getOrRenderCachedSurface(
                w, h, effRadius, effRadius, density, style, baseFill,
                lineAlpha, innerGlowAlpha, dark, shadowColor);

        int saved = canvas.save();
        canvas.translate(left, top);
        try {
            if (cached != null) {
                canvas.drawBitmap(cached, 0f, 0f, bitmapPaint);
            } else {
                CouiContourShaderEngine.drawSurfaceToCanvas(
                        canvas, w, h, effRadius, effRadius, density, style, baseFill,
                        lineAlpha, innerGlowAlpha, dark, shadowColor);
            }

            float pressIntensity = Math.max(spotlightProgress, isPressed ? 0.55f : 0f);
            if (pressIntensity > 0.005f) {
                ensureClipPath(w, h, effRadius);
                // Subtle luminous press wash so quick taps always feel immediately responsive
                int washAlpha = Math.round(pressIntensity * (dark ? 44f : 22f));
                pressWashPaint.setColor(dark
                        ? Color.argb(washAlpha, 255, 255, 255)
                        : Color.argb(washAlpha, 0, 0, 0));
                canvas.drawPath(clipPath, pressWashPaint);

                // Fingertip AGSL radial spotlight bloom
                if (spotlightProgress > 0.005f && spotlightRadiusPx > 1f) {
                    float hx = (hotspotX >= 0f) ? (hotspotX - left) : (w * 0.5f);
                    float hy = (hotspotY >= 0f) ? (hotspotY - top) : (h * 0.5f);
                    hx = Math.max(0f, Math.min(w, hx));
                    hy = Math.max(0f, Math.min(h, hy));
                    CouiSpotlightShader.drawSpotlight(
                            canvas, clipPath, w, h, hx, hy,
                            spotlightProgress, spotlightRadiusPx,
                            dark, dark ? Color.WHITE : 0xFFE6EEFF);
                }
            }
        } catch (Throwable ignored) {
            // Never escape View draw traversal
        } finally {
            canvas.restoreToCount(saved);
        }
    }

    private void ensureClipPath(int w, int h, float r) {
        if (clipPath == null || clipW != w || clipH != h || Math.abs(clipR - r) > 0.25f) {
            clipPath = CouiContourShaderEngine.buildRoundedPath(w, h, r, r);
            clipW = w;
            clipH = h;
            clipR = r;
        }
    }

    @Override
    public boolean getPadding(Rect pad) {
        if (hasPadding) {
            pad.set(padding);
            return true;
        }
        return super.getPadding(pad);
    }

    @Override
    public void getOutline(Outline outline) {
        Rect b = getBounds();
        int left = b.left + inset.left;
        int top = b.top + inset.top;
        int right = b.right - inset.right;
        int bottom = b.bottom - inset.bottom;
        if (right > left && bottom > top) {
            int ow = right - left;
            int oh = bottom - top;
            if (role == ROLE_CIRCLE_PILL) {
                int size = Math.min(Math.min(ow, oh), Math.round(36f * density));
                int cl = left + (ow - size) / 2;
                int ct = top + (oh - size) / 2;
                outline.setRoundRect(cl, ct, cl + size, ct + size, size * 0.5f);
            } else {
                float r = Math.min(cornerRadiusPx, Math.min(ow, oh) * 0.5f);
                outline.setRoundRect(left, top, right, bottom, r);
            }
        } else {
            outline.setEmpty();
        }
    }

    @Override
    public void setAlpha(int alpha) {
        bitmapPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return bitmapPaint.getAlpha();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        bitmapPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
