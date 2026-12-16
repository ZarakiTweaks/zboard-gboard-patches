package dev.coloros17.gboard.extension.drawable;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Sculpted ColorOS 17 / XiaoBu Teardrop Keyhole Popup Drawable.
 * Renders a wide rounded-squircle top head centered around Gboard's preview glyph, curving
 * smoothly inward via a concave cubic-Bezier waist into a narrower stem that fuses seamlessly
 * onto the pressed keycap beneath the finger.
 */
public final class CouiKeyholePopupDrawable extends Drawable {
    private final Drawable original;
    private final float density;
    private final Rect padding = new Rect();
    private final boolean hasPadding;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int fillArgb;
    private float lineAlpha;
    private float innerGlowAlpha;
    private boolean dark;
    private int configVersion;

    private Path cachedPath;
    private Path shadowPath1;
    private Path shadowPath2;
    private int cachedW = -1;
    private int cachedH = -1;
    private float cachedHeadLeft;
    private float cachedHeadRight;
    private float cachedTop;
    private float cachedBottom;

    public CouiKeyholePopupDrawable(
            Drawable original,
            float density,
            Rect originalPadding,
            boolean hasOriginalPadding) {
        this.original = original;
        this.density = density;
        if (originalPadding != null) {
            this.padding.set(originalPadding);
        }
        this.hasPadding = hasOriginalPadding;
        fillPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStyle(Paint.Style.FILL);
        rimOuterPaint.setStyle(Paint.Style.STROKE);
        rimInnerPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStyle(Paint.Style.FILL);
    }

    public Drawable getOriginal() {
        return original;
    }

    public void updateStyle(
            int fillArgb,
            float lineAlpha,
            float innerGlowAlpha,
            boolean dark,
            int configVersion) {
        if (this.fillArgb == fillArgb
                && Math.abs(this.lineAlpha - lineAlpha) < 0.005f
                && Math.abs(this.innerGlowAlpha - innerGlowAlpha) < 0.005f
                && this.dark == dark
                && this.configVersion == configVersion) {
            return;
        }
        this.fillArgb = fillArgb;
        this.lineAlpha = lineAlpha;
        this.innerGlowAlpha = innerGlowAlpha;
        this.dark = dark;
        this.configVersion = configVersion;
        cachedW = -1;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        int w = b.width();
        int h = b.height();
        if (w <= 4 || h <= 4) return;

        ensureGeometry(w, h);

        int saved = canvas.save();
        canvas.translate(b.left, b.top);
        try {
            // 1. Soft two-tier floating elevation haze behind the sculpted keyhole
            shadowPaint.setColor(dark ? 0x26000000 : 0x14000000);
            canvas.drawPath(shadowPath2, shadowPaint);
            shadowPaint.setColor(dark ? 0x38000000 : 0x1C000000);
            canvas.drawPath(shadowPath1, shadowPaint);

            // 2. Main sculpted teardrop fill
            fillPaint.setColor(fillArgb);
            canvas.drawPath(cachedPath, fillPaint);

            // 3. Soft feathered ColorOS 17 inner glass mist + pillowy bevel rim clipped cleanly inside
            int clipSaved = canvas.save();
            canvas.clipPath(cachedPath);

            if (innerGlowAlpha > 0.005f) {
                int topMist = Color.argb(Math.round(clamp01(innerGlowAlpha * (dark ? 0.85f : 0.45f)) * 255f), 255, 255, 255);
                int botMist = Color.argb(Math.round(clamp01(innerGlowAlpha * (dark ? 1.05f : 0.35f)) * 255f), 255, 255, 255);
                glowPaint.setShader(new LinearGradient(
                        0f, cachedTop, 0f, cachedBottom,
                        new int[]{topMist, Color.TRANSPARENT, Color.TRANSPARENT, botMist},
                        new float[]{0f, 0.24f, 0.72f, 1f},
                        Shader.TileMode.CLAMP));
                canvas.drawPath(cachedPath, glowPaint);
            }

            if (lineAlpha > 0.005f) {
                // Soft wider outer bevel cushion + subtler inner sheen (never a harsh 1px line)
                float broadW = Math.max(4.5f, 3.4f * density);
                float coreW = Math.max(2.2f, 1.7f * density);
                float effAlpha = dark ? clamp01(lineAlpha * 0.95f) : clamp01(lineAlpha * 0.40f);
                int rimRgb = dark ? 0x00FFFFFF : 0x00000000;
                int aBroadTop = Math.round(effAlpha * (dark ? 0.55f : 0.16f) * 255f);
                int aBroadMid = Math.round(effAlpha * (dark ? 0.14f : 0.08f) * 255f);
                int aBroadBot = Math.round(effAlpha * (dark ? 0.65f : 0.14f) * 255f);

                rimOuterPaint.setStrokeWidth(broadW);
                rimOuterPaint.setShader(new LinearGradient(
                        0f, cachedTop, 0f, cachedBottom,
                        new int[]{
                                (aBroadTop << 24) | rimRgb,
                                (aBroadMid << 24) | rimRgb,
                                (aBroadBot << 24) | rimRgb
                        },
                        new float[]{0f, 0.50f, 1f},
                        Shader.TileMode.CLAMP));
                canvas.drawPath(cachedPath, rimOuterPaint);

                int aCoreTop = Math.round(effAlpha * (dark ? 0.90f : 0.22f) * 255f);
                int aCoreMid = Math.round(effAlpha * (dark ? 0.20f : 0.10f) * 255f);
                int aCoreBot = Math.round(effAlpha * (dark ? 0.95f : 0.18f) * 255f);
                rimInnerPaint.setStrokeWidth(coreW);
                rimInnerPaint.setShader(new LinearGradient(
                        0f, cachedTop, 0f, cachedBottom,
                        new int[]{
                                (aCoreTop << 24) | rimRgb,
                                (aCoreMid << 24) | rimRgb,
                                (aCoreBot << 24) | rimRgb
                        },
                        new float[]{0f, 0.50f, 1f},
                        Shader.TileMode.CLAMP));
                canvas.drawPath(cachedPath, rimInnerPaint);
            }

            canvas.restoreToCount(clipSaved);
        } catch (Throwable ignored) {
        } finally {
            canvas.restoreToCount(saved);
        }
    }

    private void ensureGeometry(int w, int h) {
        if (cachedPath != null && cachedW == w && cachedH == h) {
            return;
        }
        cachedW = w;
        cachedH = h;

        float cx = w * 0.5f;
        // Wide sculpted rounded head matching the user's XiaoBu/ColorOS keyhole reference:
        // If Gboard's bubble container is tall (>= 86dp), keep stem inside bounds;
        // if Gboard's bubble is compact (sits above the key), extend the sculpted stem downward
        // so it connects smoothly right onto the pressed keycap while keeping the glyph centered!
        float headW = Math.max(w, 54f * density);
        float maxExpand = 6f * density;
        headW = Math.min(headW, w + maxExpand * 2f);
        float headLeft = cx - headW * 0.5f;
        float headRight = cx + headW * 0.5f;

        float targetTotalH = Math.max(h, 94f * density);
        float maxDownExtend = 34f * density;
        float totalH = Math.min(targetTotalH, h + maxDownExtend);

        float top = 0f;
        float bottom = totalH;

        // Upper head occupies the upper ~50-56% (framing the letter cleanly);
        // smooth concave neck transitions over ~15% into the narrower keycap-width stem!
        float headH = Math.max(Math.min(h * 0.92f, totalH * 0.52f), totalH * 0.45f);
        float neckH = Math.max(10f * density, totalH * 0.14f);
        if (headH + neckH > totalH - 14f * density) {
            headH = totalH * 0.50f;
            neckH = totalH * 0.15f;
        }

        float stemW = Math.max(26f * density, headW * 0.56f);
        float sx0 = cx - stemW * 0.5f;
        float sx1 = cx + stemW * 0.5f;

        float topR = Math.min(13.5f * density, Math.min(headW * 0.25f, headH * 0.34f));
        float shoulderR = Math.min(11f * density, Math.min((headW - stemW) * 0.55f, headH * 0.30f));
        float botR = Math.min(9.5f * density, stemW * 0.28f);

        cachedHeadLeft = headLeft;
        cachedHeadRight = headRight;
        cachedTop = top;
        cachedBottom = bottom;

        cachedPath = buildKeyholePath(
                headLeft, headRight, sx0, sx1, top, top + headH, top + headH + neckH, bottom,
                topR, shoulderR, botR);
        float pad1 = 1.6f * density;
        shadowPath1 = buildKeyholePath(
                headLeft - pad1 * 0.4f, headRight + pad1 * 0.4f,
                sx0 - pad1 * 0.35f, sx1 + pad1 * 0.35f,
                top + pad1 * 0.5f, top + headH + pad1 * 0.5f, top + headH + neckH + pad1 * 0.5f,
                bottom + pad1 * 1.1f,
                topR + pad1 * 0.2f, shoulderR, botR + pad1 * 0.2f);
        float pad2 = 3.6f * density;
        shadowPath2 = buildKeyholePath(
                headLeft - pad2 * 0.55f, headRight + pad2 * 0.55f,
                sx0 - pad2 * 0.45f, sx1 + pad2 * 0.45f,
                top + pad2 * 0.8f, top + headH + pad2 * 0.8f, top + headH + neckH + pad2 * 0.8f,
                bottom + pad2 * 1.6f,
                topR + pad2 * 0.35f, shoulderR, botR + pad2 * 0.3f);
    }

    private static Path buildKeyholePath(
            float x0,
            float x1,
            float sx0,
            float sx1,
            float yTop,
            float yHeadEnd,
            float yNeckEnd,
            float yBot,
            float topR,
            float shoulderR,
            float botR) {
        Path p = new Path();
        float neckSpan = Math.max(2f, yNeckEnd - yHeadEnd);
        float stepR = Math.max(1f, x1 - sx1);
        float stepL = Math.max(1f, sx0 - x0);
        float yMidNeck = yHeadEnd + neckSpan * 0.26f;
        float xMidR = sx1 + stepR * 0.46f;
        float xMidL = sx0 - stepL * 0.46f;

        p.moveTo(x0 + topR, yTop);
        // Top edge + top-right rounded corner
        p.lineTo(x1 - topR, yTop);
        p.quadTo(x1, yTop, x1, yTop + topR);
        // Right side of head
        p.lineTo(x1, yHeadEnd - shoulderR);
        // Smooth right lower shoulder curving into concave waist and vertical stem
        p.cubicTo(
                x1, yHeadEnd + neckSpan * 0.08f,
                x1 - stepR * 0.24f, yMidNeck - neckSpan * 0.06f,
                xMidR, yMidNeck);
        p.cubicTo(
                sx1 + stepR * 0.08f, yMidNeck + neckSpan * 0.14f,
                sx1, yNeckEnd - neckSpan * 0.42f,
                sx1, yNeckEnd);
        // Right vertical stem + bottom-right corner
        p.lineTo(sx1, yBot - botR);
        p.quadTo(sx1, yBot, sx1 - botR, yBot);
        // Bottom stem edge + bottom-left corner
        p.lineTo(sx0 + botR, yBot);
        p.quadTo(sx0, yBot, sx0, yBot - botR);
        // Left vertical stem going upward
        p.lineTo(sx0, yNeckEnd);
        // Smooth left concave waist curving out into left lower shoulder
        p.cubicTo(
                sx0, yNeckEnd - neckSpan * 0.42f,
                sx0 - stepL * 0.08f, yMidNeck + neckSpan * 0.14f,
                xMidL, yMidNeck);
        p.cubicTo(
                x0 + stepL * 0.24f, yMidNeck - neckSpan * 0.06f,
                x0, yHeadEnd + neckSpan * 0.08f,
                x0, yHeadEnd - shoulderR);
        // Left side of head + top-left corner
        p.lineTo(x0, yTop + topR);
        p.quadTo(x0, yTop, x0 + topR, yTop);
        p.close();
        return p;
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
    public void setAlpha(int alpha) {
        fillPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
