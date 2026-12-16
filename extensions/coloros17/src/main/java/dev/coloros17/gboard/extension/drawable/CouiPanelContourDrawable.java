package dev.coloros17.gboard.extension.drawable;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import dev.coloros17.gboard.extension.shader.CouiContourShaderEngine;

/**
 * Non-intrusive ViewOverlay Drawable for the ColorOS 17 Keyboard Panel Top Contour Rim & Soft Glow.
 * Renders only a shallow top band (matching the rounded top corners) so memory and GPU overhead
 * stay negligible while tracing the curved top edge with razor-sharp ColorOS 17 specular light!
 */
public final class CouiPanelContourDrawable extends Drawable {
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private float topRadiusPx;
    private float lineAlpha;
    private float innerGlowAlpha;
    private boolean dark;
    private boolean enabled;

    public CouiPanelContourDrawable(float density) {
        this.density = density;
    }

    public void updateStyle(
            float topRadiusPx,
            float lineAlpha,
            float innerGlowAlpha,
            boolean dark,
            boolean enabled) {
        if (Math.abs(this.topRadiusPx - topRadiusPx) < 0.25f
                && Math.abs(this.lineAlpha - lineAlpha) < 0.005f
                && Math.abs(this.innerGlowAlpha - innerGlowAlpha) < 0.005f
                && this.dark == dark
                && this.enabled == enabled) {
            return;
        }
        this.topRadiusPx = topRadiusPx;
        this.lineAlpha = lineAlpha;
        this.innerGlowAlpha = innerGlowAlpha;
        this.dark = dark;
        this.enabled = enabled;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        if (!enabled || (lineAlpha <= 0.005f && innerGlowAlpha <= 0.005f)) {
            return;
        }
        Rect b = getBounds();
        int w = b.width();
        int totalH = b.height();
        if (w <= 4 || totalH <= 4) return;

        // Only rasterize the top strip where top rounded corners and inward top glow live!
        int stripH = Math.min(totalH, Math.max(Math.round(topRadiusPx * 1.85f), Math.round(density * 52f)));
        Bitmap cached = CouiContourShaderEngine.getOrRenderCachedSurface(
                w, stripH, topRadiusPx, 0f, density,
                CouiContourShaderEngine.STYLE_PANEL_TOP,
                Color.TRANSPARENT, lineAlpha, innerGlowAlpha, dark, 0);

        int saved = canvas.save();
        canvas.translate(b.left, b.top);
        try {
            if (cached != null) {
                canvas.drawBitmap(cached, 0f, 0f, paint);
            } else {
                CouiContourShaderEngine.drawSurfaceToCanvas(
                        canvas, w, stripH, topRadiusPx, 0f, density,
                        CouiContourShaderEngine.STYLE_PANEL_TOP,
                        Color.TRANSPARENT, lineAlpha, innerGlowAlpha, dark, 0);
            }
        } catch (Throwable ignored) {
            // Never escape overlay draw
        } finally {
            canvas.restoreToCount(saved);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
