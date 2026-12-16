package dev.coloros17.gboard.extension.shader;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.util.LruCache;

import androidx.annotation.RequiresApi;

/**
 * Authentic ColorOS 17 Luminous Contour & Liquid Glass Material Shader Engine.
 * Calibrated directly against pixel luminance profiles sampled from OPPO CPH2797 ColorOS 17
 * Calculator (floating glass circles & segmented capsule) and Breeno Keyboard on pure OLED black:
 *
 * Key ColorOS 17 optical traits:
 * 1. Soft, thicker (~2.2-3.4dp) feathered optical bevel rim peaking ~1.2px inward (NEVER a harsh
 *    1px white needle outline at pixel 0!).
 * 2. Asymmetric vertical glass refraction: crisp soft top bevel + thicker, pillowy bottom luminous
 *    bevel & deep inward glass bloom (~7-12dp), leaving the key/button center darker & richer.
 * 3. Smooth vertical-side fade on rectangular keys/panels; graceful opposing diagonal arcs on circles.
 * 4. Soft-light dithered inner glow for zero banding + 64-entry LRU Bitmap cache for locked 120 fps.
 */
public final class CouiContourShaderEngine {
    public static final int STYLE_KEY = 0;
    public static final int STYLE_CIRCLE = 1;
    public static final int STYLE_PANEL_TOP = 2;
    public static final int STYLE_ACTION = 3;
    public static final int STYLE_POPUP = 4;

    private static final LruCache<String, Bitmap> BITMAP_CACHE = new LruCache<>(64);
    private static final Object SHADER_LOCK = new Object();

    private static volatile boolean shaderInitAttempted;
    private static volatile Object compiledContourShader; // RuntimeShader on API 33+

    private static final String CONTOUR_AGSL = ""
            + "uniform float2 uSize;\n"
            + "uniform float uTopRadius;\n"
            + "uniform float uBottomRadius;\n"
            + "uniform float uCornerWeight;\n"
            + "uniform float4 uSurfaceColor;\n"
            + "uniform float uTopRimAlpha;\n"
            + "uniform float uBottomRimAlpha;\n"
            + "uniform float uTopRimWidth;\n"
            + "uniform float uBottomRimWidth;\n"
            + "uniform float uInnerGlowAlpha;\n"
            + "uniform float uInnerGlowDepth;\n"
            + "uniform float uSideMinFactor;\n"
            + "uniform float uTopOnly;\n"
            + "uniform float uActionSheen;\n"
            + "uniform float uIsCircle;\n"
            + "const float EPS = 1e-6;\n"
            + "float rand2(vec2 p) {\n"
            + "    return fract(sin(dot(p.yx, vec2(79.1214, 78.233))) * 43760.5453);\n"
            + "}\n"
            + "float softLight(float A, float B) {\n"
            + "    float l = B - (1.0 - 2.0 * A) * B * (1.0 - B);\n"
            + "    float h = B + (2.0 * A - 1.0) * (sqrt(max(B, 0.0)) - B);\n"
            + "    return mix(l, h, step(0.5, A));\n"
            + "}\n"
            + "float powFast(float x, float n) {\n"
            + "    x = max(x, 1e-8);\n"
            + "    return exp2(log2(x) * n);\n"
            + "}\n"
            + "float lpNorm(vec2 v, float n) {\n"
            + "    v = abs(v);\n"
            + "    float m = max(v.x, v.y);\n"
            + "    if (m < 1e-8) return 0.0;\n"
            + "    vec2 u = v / m;\n"
            + "    float s = powFast(u.x, n) + powFast(u.y, n);\n"
            + "    return m * exp2(log2(max(s, EPS)) / n);\n"
            + "}\n"
            + "float sdSquircle(vec2 p, vec2 halfSize, float r, float n) {\n"
            + "    float clampedR = clamp(r, 0.0, min(halfSize.x, halfSize.y));\n"
            + "    vec2 q = abs(p) - halfSize + vec2(clampedR);\n"
            + "    if (q.x > 0.0 && q.y > 0.0) {\n"
            + "        return lpNorm(q, max(n, 2.0)) - clampedR;\n"
            + "    }\n"
            + "    return max(q.x, q.y) - clampedR;\n"
            + "}\n"
            + "half4 main(float2 fragCoord) {\n"
            + "    float2 halfSize = max(uSize * 0.5, float2(1.0));\n"
            + "    // p.y < 0 is TOP, p.y > 0 is BOTTOM\n"
            + "    float2 p = fragCoord - halfSize;\n"
            + "    float radius = (p.y < 0.0) ? uTopRadius : uBottomRadius;\n"
            + "    float d = sdSquircle(p, halfSize, radius, uCornerWeight);\n"
            + "    // Smooth anti-aliased edge coverage (no jagged 1px hard rim)\n"
            + "    float coverage = 1.0 - smoothstep(-1.15, 0.65, d);\n"
            + "    if (coverage <= 0.001) return half4(0.0);\n"
            + "    float3 baseRgb = uSurfaceColor.rgb;\n"
            + "    float baseAlpha = uSurfaceColor.a;\n"
            + "    if (uActionSheen > 0.5) {\n"
            + "        float vNorm = clamp(fragCoord.y / max(uSize.y, 1.0), 0.0, 1.0);\n"
            + "        float sheen = (1.0 - vNorm) * 0.11 - vNorm * 0.05;\n"
            + "        baseRgb = clamp(baseRgb + float3(sheen), 0.0, 1.0);\n"
            + "    }\n"
            + "    float ny = clamp(p.y / max(halfSize.y, 1.0), -1.0, 1.0);\n"
            + "    float nx = clamp(abs(p.x) / max(halfSize.x, 1.0), 0.0, 1.0);\n"
            + "    float dirTop;\n"
            + "    float dirBot;\n"
            + "    if (uTopOnly > 0.5) {\n"
            + "        // Curved top panel rim: shines smoothly across top edge and fades down top corners\n"
            + "        dirTop = smoothstep(0.18, -0.78, ny);\n"
            + "        dirBot = 0.0;\n"
            + "    } else if (uIsCircle > 0.5) {\n"
            + "        // ColorOS 17 CircleButton (matched to Calculator 4:54pm): smooth opposing top-left\n"
            + "        // and bottom-right luminous arcs that wrap softly around the full ring\n"
            + "        float2 nDir = normalize(p + float2(1e-5, 0.0));\n"
            + "        float topArc = smoothstep(-0.25, 0.92, dot(nDir, normalize(float2(-0.18, -0.98))));\n"
            + "        float botArc = smoothstep(-0.22, 0.92, dot(nDir, normalize(float2(0.18, 0.98))));\n"
            + "        dirTop = mix(uSideMinFactor, 1.0, topArc);\n"
            + "        dirBot = mix(uSideMinFactor, 1.0, botArc);\n"
            + "    } else {\n"
            + "        // ColorOS 17 squircle keys & capsules (matched to Breeno on Black & Calculator):\n"
            + "        // Soft top bevel + pillowy bottom bevel wrapping gracefully around corners,\n"
            + "        // gently tapering to a low whisper along straight vertical walls.\n"
            + "        float topY = smoothstep(0.10, -0.82, ny);\n"
            + "        float botY = smoothstep(-0.10, 0.82, ny);\n"
            + "        // Keep full brightness around rounded corners; gently soften straight mid-vertical sides\n"
            + "        float midVertical = (1.0 - max(smoothstep(0.35, 0.95, abs(ny)), 0.0)) * smoothstep(0.65, 0.98, nx);\n"
            + "        float sideAtten = mix(1.0, uSideMinFactor, midVertical);\n"
            + "        dirTop = topY * sideAtten;\n"
            + "        dirBot = botY * sideAtten;\n"
            + "    }\n"
            + "    // Soft, thicker feathered optical bevel profile (peaks ~1.2px inside edge, NOT a hard\n"
            + "    // pixel-0 needle line; feathers smoothly inward with pow(x, 2.4) optical bloom!)\n"
            + "    float outerSoft = smoothstep(0.55, -1.10, d);\n"
            + "    float topInward = smoothstep(-uTopRimWidth, -0.90, d);\n"
            + "    float topBevel = (pow(clamp(topInward, 0.0, 1.0), 2.35) * 0.72 + topInward * 0.28) * outerSoft;\n"
            + "    float botInward = smoothstep(-uBottomRimWidth, -0.90, d);\n"
            + "    float botBevel = (pow(clamp(botInward, 0.0, 1.0), 2.10) * 0.65 + botInward * 0.35) * outerSoft;\n"
            + "    float rimAlpha = clamp(topBevel * dirTop * uTopRimAlpha + botBevel * dirBot * uBottomRimAlpha, 0.0, 0.85);\n"
            + "    // Deep, pillowy ColorOS 17 inward glass bloom (stronger from bottom & corners just like\n"
            + "    // Calculator's [59,67,57,48,44,43,42...30] and Breeno's [61,60,53,50,48,46] profile!)\n"
            + "    float glowBand = smoothstep(-uInnerGlowDepth, 0.0, d);\n"
            + "    float glowCurve = pow(clamp(glowBand, 0.0, 1.0), 2.2) * 0.75 + glowBand * 0.25;\n"
            + "    float glowDir;\n"
            + "    if (uTopOnly > 0.5) {\n"
            + "        glowDir = smoothstep(0.20, -0.92, ny);\n"
            + "    } else if (uIsCircle > 0.5) {\n"
            + "        // Rich bottom-weighted glass bowl glow + subtle top cushion\n"
            + "        glowDir = smoothstep(-0.35, 0.95, ny) * 0.95 + smoothstep(0.35, -0.95, ny) * 0.32;\n"
            + "    } else {\n"
            + "        glowDir = smoothstep(-0.25, 0.95, ny) * 0.92 + smoothstep(0.25, -0.95, ny) * 0.42;\n"
            + "    }\n"
            + "    float innerGlow = clamp(glowCurve * glowDir * uInnerGlowAlpha, 0.0, 0.45);\n"
            + "    // Subtle soft-light dither prevents any 8-bit gradient banding on OLED screens\n"
            + "    float n = clamp((rand2(fragCoord * 0.015) - 0.5) * 0.014 + 0.5, 0.0, 1.0);\n"
            + "    innerGlow = clamp(softLight(n, innerGlow), 0.0, 0.45);\n"
            + "    // Combine soft luminous bevel + pillowy inner glass bloom over base surface (premultiplied)\n"
            + "    float lightAlpha = clamp(rimAlpha + innerGlow * (1.0 - rimAlpha), 0.0, 1.0);\n"
            + "    float3 premulBase = baseRgb * baseAlpha;\n"
            + "    float3 premulOut = premulBase * (1.0 - lightAlpha) + float3(1.0) * lightAlpha;\n"
            + "    float outAlpha = baseAlpha + lightAlpha * (1.0 - baseAlpha);\n"
            + "    return half4(premulOut * coverage, outAlpha * coverage);\n"
            + "}\n";

    private CouiContourShaderEngine() {
    }

    public static void clearCache() {
        BITMAP_CACHE.evictAll();
    }

    public static Bitmap getOrRenderCachedSurface(
            int width,
            int height,
            float topRadiusPx,
            float bottomRadiusPx,
            float density,
            int style,
            int fillArgb,
            float lineAlpha,
            float innerGlowAlpha,
            boolean dark,
            int shadowColor) {
        if (width <= 0 || height <= 0 || width > 2048 || height > 1200) {
            return null;
        }
        int qTopR = Math.round(topRadiusPx * 2f);
        int qBotR = Math.round(bottomRadiusPx * 2f);
        int qLine = Math.round(lineAlpha * 100f);
        int qGlow = Math.round(innerGlowAlpha * 100f);
        String key = width + "x" + height + ":" + qTopR + ":" + qBotR + ":" + style
                + ":" + fillArgb + ":" + qLine + ":" + qGlow + ":" + (dark ? 1 : 0) + ":" + shadowColor;

        Bitmap cached = BITMAP_CACHE.get(key);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }

        Bitmap bmp;
        try {
            bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError oom) {
            BITMAP_CACHE.evictAll();
            return null;
        }

        Canvas canvas = new Canvas(bmp);
        drawSurfaceToCanvas(canvas, width, height, topRadiusPx, bottomRadiusPx, density,
                style, fillArgb, lineAlpha, innerGlowAlpha, dark, shadowColor);

        BITMAP_CACHE.put(key, bmp);
        return bmp;
    }

    public static void drawSurfaceToCanvas(
            Canvas canvas,
            int width,
            int height,
            float topRadiusPx,
            float bottomRadiusPx,
            float density,
            int style,
            int fillArgb,
            float lineAlpha,
            float innerGlowAlpha,
            boolean dark,
            int shadowColor) {
        float shadowPadBottom = 0f;
        if (!dark && shadowColor != 0 && Color.alpha(shadowColor) > 0
                && (style == STYLE_KEY || style == STYLE_CIRCLE || style == STYLE_POPUP)) {
            shadowPadBottom = Math.max(1f, density * 0.9f);
            Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            shadowPaint.setColor(shadowColor);
            float r = Math.min(topRadiusPx, Math.min(width, height) * 0.5f);
            RectF shadowRect = new RectF(1.2f * density, shadowPadBottom,
                    width - 1.2f * density, height);
            canvas.drawRoundRect(shadowRect, r, r, shadowPaint);
        }

        int drawH = Math.max(1, Math.round(height - shadowPadBottom));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && drawWithAgsl(canvas, width, drawH, topRadiusPx, bottomRadiusPx, density,
                style, fillArgb, lineAlpha, innerGlowAlpha)) {
            return;
        }
        drawFallbackCanvas(canvas, width, drawH, topRadiusPx, bottomRadiusPx, density,
                style, fillArgb, lineAlpha, innerGlowAlpha);
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static boolean drawWithAgsl(
            Canvas canvas,
            int width,
            int height,
            float topRadiusPx,
            float bottomRadiusPx,
            float density,
            int style,
            int fillArgb,
            float lineAlpha,
            float innerGlowAlpha) {
        RuntimeShader shader = obtainContourShader();
        if (shader == null) {
            return false;
        }
        try {
            synchronized (SHADER_LOCK) {
                float w = Math.max(1f, (float) width);
                float h = Math.max(1f, (float) height);
                float minHalf = Math.min(w, h) * 0.5f;
                float clampedTopR = Math.max(0f, Math.min(topRadiusPx, minHalf));
                float clampedBotR = Math.max(0f, Math.min(bottomRadiusPx, minHalf));
                boolean isCircle = style == STYLE_CIRCLE;
                boolean isPanel = style == STYLE_PANEL_TOP;
                boolean isPopup = style == STYLE_POPUP;

                // Soft, thicker feathered bevel widths calibrated to OPPO CPH2797 Calculator & Breeno:
                // Top bevel: ~2.1-2.5dp soft cushion; Bottom bevel: ~3.2-3.8dp thicker pillowy glow!
                float topRimW = isPanel
                        ? Math.max(3.5f, 2.3f * density)
                        : (isCircle ? Math.max(4.0f, 2.3f * density) : Math.max(3.8f, 2.2f * density));
                float botRimW = isPanel
                        ? 1.0f
                        : (isCircle ? Math.max(6.0f, 3.6f * density) : Math.max(5.5f, 3.3f * density));

                // Bottom rim slightly warmer/softer and as bright as (or slightly brighter than) top,
                // matching Calculator's [53,63,45] top vs [59,67,57,48,44] bottom profile!
                float topRimAlpha = clamp01(lineAlpha);
                float botRimAlpha = isPanel ? 0f : clamp01(lineAlpha * (style == STYLE_ACTION ? 0.72f : 1.08f));

                // Deep velvety inner glass bloom (~9-14dp inward feather)
                float innerDepth = isPanel
                        ? Math.min(h * 0.65f, 18f * density)
                        : (isPopup ? Math.min(minHalf * 0.85f, 16f * density)
                        : (isCircle ? Math.min(minHalf * 0.90f, 14f * density)
                        : Math.min(minHalf * 0.75f, 11.5f * density)));

                // Gentle side retention so keys feel softly wrapped in glass, never harsh wireframes
                float sideMin = isCircle ? 0.24f : (isPopup ? 0.30f : 0.22f);

                shader.setFloatUniform("uSize", w, h);
                shader.setFloatUniform("uTopRadius", clampedTopR);
                shader.setFloatUniform("uBottomRadius", clampedBotR);
                shader.setFloatUniform("uCornerWeight", isCircle ? 2.0f : 2.85f);
                shader.setFloatUniform("uSurfaceColor",
                        Color.red(fillArgb) / 255f,
                        Color.green(fillArgb) / 255f,
                        Color.blue(fillArgb) / 255f,
                        Color.alpha(fillArgb) / 255f);
                shader.setFloatUniform("uTopRimAlpha", topRimAlpha);
                shader.setFloatUniform("uBottomRimAlpha", botRimAlpha);
                shader.setFloatUniform("uTopRimWidth", topRimW);
                shader.setFloatUniform("uBottomRimWidth", botRimW);
                shader.setFloatUniform("uInnerGlowAlpha", clamp01(innerGlowAlpha));
                shader.setFloatUniform("uInnerGlowDepth", Math.max(4f, innerDepth));
                shader.setFloatUniform("uSideMinFactor", sideMin);
                shader.setFloatUniform("uTopOnly", isPanel ? 1f : 0f);
                shader.setFloatUniform("uActionSheen", style == STYLE_ACTION ? 1f : 0f);
                shader.setFloatUniform("uIsCircle", isCircle ? 1f : 0f);

                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setShader(shader);
                canvas.drawRect(0f, 0f, width, height, paint);
                return true;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static RuntimeShader obtainContourShader() {
        if (shaderInitAttempted) {
            return (RuntimeShader) compiledContourShader;
        }
        synchronized (SHADER_LOCK) {
            if (!shaderInitAttempted) {
                try {
                    compiledContourShader = new RuntimeShader(CONTOUR_AGSL);
                } catch (Throwable ignored) {
                    compiledContourShader = null;
                } finally {
                    shaderInitAttempted = true;
                }
            }
            return (RuntimeShader) compiledContourShader;
        }
    }

    private static void drawFallbackCanvas(
            Canvas canvas,
            int width,
            int height,
            float topRadiusPx,
            float bottomRadiusPx,
            float density,
            int style,
            int fillArgb,
            float lineAlpha,
            float innerGlowAlpha) {
        Path path = buildRoundedPath(width, height, topRadiusPx, bottomRadiusPx);
        if (Color.alpha(fillArgb) > 0) {
            Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            fillPaint.setColor(fillArgb);
            canvas.drawPath(path, fillPaint);
        }
        if (lineAlpha > 0.01f) {
            float strokeW = Math.max(1.5f, density * 1.4f);
            Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(strokeW);
            int topColor = Color.argb(Math.round(clamp01(lineAlpha) * 255f), 255, 255, 255);
            int midColor = Color.argb(Math.round(clamp01(lineAlpha * 0.22f) * 255f), 255, 255, 255);
            int botColor = style == STYLE_PANEL_TOP
                    ? Color.TRANSPARENT
                    : Color.argb(Math.round(clamp01(lineAlpha * 1.05f) * 255f), 255, 255, 255);
            strokePaint.setShader(new LinearGradient(
                    0f, 0f, 0f, height,
                    new int[]{topColor, midColor, botColor},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
            int saved = canvas.save();
            canvas.clipPath(path);
            canvas.drawPath(path, strokePaint);
            canvas.restoreToCount(saved);
        }
        if (innerGlowAlpha > 0.01f) {
            Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            int botGlow = Color.argb(Math.round(clamp01(innerGlowAlpha) * 255f), 255, 255, 255);
            glowPaint.setShader(new LinearGradient(
                    0f, height, 0f, Math.max(0f, height - density * 14f),
                    botGlow, Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawPath(path, glowPaint);
        }
    }

    public static Path buildRoundedPath(float width, float height, float topR, float botR) {
        Path path = new Path();
        float maxR = Math.min(width, height) * 0.5f;
        float tr = Math.max(0f, Math.min(topR, maxR));
        float br = Math.max(0f, Math.min(botR, maxR));
        float[] radii = new float[]{tr, tr, tr, tr, br, br, br, br};
        path.addRoundRect(new RectF(0f, 0f, width, height), radii, Path.Direction.CW);
        return path;
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
