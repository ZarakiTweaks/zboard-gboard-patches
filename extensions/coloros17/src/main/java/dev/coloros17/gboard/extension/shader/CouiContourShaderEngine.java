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
 * ColorOS 17 Luminous Contour & Glass Material Shader Engine.
 * Ports COUI-Kit's squircle SDF (Lp norm superellipse), directional top/bottom specular contour
 * rim, and subtle noise-dithered inner glow into pure Android AGSL RuntimeShader (API 33+)
 * with automatic LRU bitmap caching so 35+ keyboard keys render at locked 120 fps.
 */
public final class CouiContourShaderEngine {
    public static final int STYLE_KEY = 0;
    public static final int STYLE_CIRCLE = 1;
    public static final int STYLE_PANEL_TOP = 2;
    public static final int STYLE_ACTION = 3;
    public static final int STYLE_POPUP = 4;

    // Cache up to 64 rendered keycap geometries (~1.5 - 3 MB total RAM).
    private static final LruCache<String, Bitmap> BITMAP_CACHE = new LruCache<>(64);
    private static final Object SHADER_LOCK = new Object();

    private static volatile boolean shaderInitAttempted;
    private static volatile Object compiledContourShader; // RuntimeShader on API 33+

    /**
     * Authentic ColorOS 17 squircle SDF + top/bottom directional specular rim + soft inner glow.
     * - Top rim: full specular highlight (1.0x lineAlpha)
     * - Bottom rim: softer luminous catchlight (uBottomScale * lineAlpha)
     * - Vertical sides: smooth cosine/smoothstep falloff so glass feels organically lit from above
     * - Inner glow: gentle inward glass sheen from top edge with subtle soft-light dithering
     */
    private static final String CONTOUR_AGSL = ""
            + "uniform float2 uSize;\n"
            + "uniform float uTopRadius;\n"
            + "uniform float uBottomRadius;\n"
            + "uniform float uCornerWeight;\n"
            + "uniform float4 uFillColor;\n"
            + "uniform float uLineAlpha;\n"
            + "uniform float uBottomLineScale;\n"
            + "uniform float uInnerGlowAlpha;\n"
            + "uniform float uLineWidth;\n"
            + "uniform float uTopOnly;\n"
            + "uniform float uIsDark;\n"
            + "uniform float uActionSheen;\n"
            + "const float EPS = 1e-5;\n"
            + "float rand2(float2 p) {\n"
            + "    return fract(sin(dot(p, float2(79.1214, 78.233))) * 43760.5453);\n"
            + "}\n"
            + "float powFast(float x, float n) {\n"
            + "    return exp2(log2(max(x, 1e-6)) * n);\n"
            + "}\n"
            + "float lpNorm(float2 v, float n) {\n"
            + "    v = abs(v);\n"
            + "    float m = max(v.x, v.y);\n"
            + "    if (m < 1e-6) return 0.0;\n"
            + "    float2 u = v / m;\n"
            + "    float s = powFast(u.x, n) + powFast(u.y, n);\n"
            + "    return m * exp2(log2(max(s, EPS)) / n);\n"
            + "}\n"
            + "float sdSquircle(float2 p, float2 halfSize, float r, float n) {\n"
            + "    float clampedR = clamp(r, 0.0, min(halfSize.x, halfSize.y));\n"
            + "    float2 q = abs(p) - halfSize + float2(clampedR);\n"
            + "    if (q.x > 0.0 && q.y > 0.0) {\n"
            + "        return lpNorm(q, max(n, 2.0)) - clampedR;\n"
            + "    }\n"
            + "    return max(q.x, q.y) - clampedR;\n"
            + "}\n"
            + "half4 main(float2 fragCoord) {\n"
            + "    float2 halfSize = max(uSize * 0.5, float2(1.0));\n"
            + "    float2 p = fragCoord - halfSize;\n"
            + "    // p.y < 0 is TOP, p.y > 0 is BOTTOM\n"
            + "    float radius = p.y < 0.0 ? uTopRadius : uBottomRadius;\n"
            + "    float d = sdSquircle(p, halfSize, radius, uCornerWeight);\n"
            + "    float coverage = 1.0 - smoothstep(-0.75, 0.65, d);\n"
            + "    if (coverage <= 0.001) return half4(0.0);\n"
            + "    // Base fill (premultiplied)\n"
            + "    float3 rgb = uFillColor.rgb;\n"
            + "    float alpha = uFillColor.a;\n"
            + "    // Optional delicate top-to-bottom glass sheen for vibrant Action/Enter button\n"
            + "    if (uActionSheen > 0.5) {\n"
            + "        float vNorm = clamp(fragCoord.y / max(uSize.y, 1.0), 0.0, 1.0);\n"
            + "        float sheen = (1.0 - vNorm) * 0.12 - vNorm * 0.06;\n"
            + "        rgb = clamp(rgb + float3(sheen), 0.0, 1.0);\n"
            + "    }\n"
            + "    // Authentic ColorOS 17 directional contour lighting:\n"
            + "    // Strong specular catchlight on top horizontal rim & top corners, softer catchlight on\n"
            + "    // bottom rim, fading nearly to zero along the vertical mid-sides (no boxy wireframe!).\n"
            + "    float ny = p.y / max(halfSize.y, 1.0);\n"
            + "    float nx = abs(p.x) / max(halfSize.x, 1.0);\n"
            + "    float topWeight = smoothstep(-0.32, -0.94, ny);\n"
            + "    float bottomWeight = (uTopOnly > 0.5) ? 0.0 : smoothstep(0.36, 0.95, ny) * uBottomLineScale;\n"
            + "    float verticalWall = smoothstep(0.70, 0.99, nx) * (1.0 - max(topWeight, bottomWeight));\n"
            + "    float sideFade = mix(1.0, 0.06, verticalWall);\n"
            + "    // Panel top rim also fades cleanly toward the extreme vertical edges below the curve\n"
            + "    if (uTopOnly > 0.5) {\n"
            + "        topWeight = smoothstep(-0.12, -0.88, ny);\n"
            + "        sideFade = mix(1.0, 0.0, smoothstep(0.0, 0.35, ny));\n"
            + "    }\n"
            + "    // Crisp luminous outer contour band along inner edge (-uLineWidth .. 0)\n"
            + "    float rimBand = smoothstep(-uLineWidth, -0.30, d) * smoothstep(0.55, -0.15, d);\n"
            + "    float sharpRim = pow(clamp(rimBand, 0.0, 1.0), 1.75);\n"
            + "    float rimStrength = clamp((topWeight + bottomWeight) * sideFade * sharpRim * uLineAlpha, 0.0, 1.0);\n"
            + "    // Gentle inner glow radiating inward from top edge (ColorOS 17 luminous glass wash)\n"
            + "    float innerDepth = max(uLineWidth * 5.6, min(halfSize.y * 0.52, 24.0));\n"
            + "    float innerBand = smoothstep(-innerDepth, 0.0, d);\n"
            + "    float innerDir = (uTopOnly > 0.5) ? smoothstep(0.05, -0.96, ny) : (smoothstep(0.15, -0.96, ny) * 0.85 + smoothstep(0.45, 0.96, ny) * 0.22);\n"
            + "    float dither = (rand2(fragCoord) - 0.5) * 0.006;\n"
            + "    float innerGlow = clamp(pow(innerBand, 2.3) * innerDir * uInnerGlowAlpha + dither * uInnerGlowAlpha, 0.0, 0.50);\n"
            + "    // Composite white specular rim + inner glow over fill\n"
            + "    float3 glowColor = float3(1.0);\n"
            + "    float lightAlpha = clamp(rimStrength + innerGlow * (1.0 - rimStrength), 0.0, 1.0);\n"
            + "    float outAlpha = alpha + lightAlpha * (1.0 - alpha);\n"
            + "    float3 premulBase = rgb * alpha;\n"
            + "    float3 premulOut = premulBase * (1.0 - lightAlpha) + glowColor * lightAlpha;\n"
            + "    return half4(premulOut * coverage, outAlpha * coverage);\n"
            + "}\n";

    private CouiContourShaderEngine() {
    }

    public static void clearCache() {
        BITMAP_CACHE.evictAll();
    }

    /**
     * Returns a cached, pre-rendered ColorOS 17 squircle/circle glass surface bitmap with authentic
     * top/bottom contour glow & inner glow. Safe to call on UI thread; renders once per geometry.
     */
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
        // Light mode subtle bottom elevation shadow underneath milky keycaps so they separate crisply.
        float shadowPadBottom = 0f;
        if (!dark && shadowColor != 0 && Color.alpha(shadowColor) > 0
                && (style == STYLE_KEY || style == STYLE_CIRCLE || style == STYLE_POPUP)) {
            shadowPadBottom = Math.max(1f, density * 0.85f);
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
                style, fillArgb, lineAlpha, innerGlowAlpha, dark)) {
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
            float innerGlowAlpha,
            boolean dark) {
        RuntimeShader shader = obtainContourShader();
        if (shader == null) {
            return false;
        }
        try {
            synchronized (SHADER_LOCK) {
                float minHalf = Math.min(width, height) * 0.5f;
                float clampedTopR = Math.max(0f, Math.min(topRadiusPx, minHalf));
                float clampedBotR = Math.max(0f, Math.min(bottomRadiusPx, minHalf));
                float weight = (style == STYLE_CIRCLE) ? 2.0f : 2.65f;
                float bottomScale = (style == STYLE_PANEL_TOP) ? 0f : (style == STYLE_ACTION ? 0.55f : 0.72f);
                float lineWidth = (style == STYLE_PANEL_TOP)
                        ? Math.max(2.2f, density * 1.45f)
                        : Math.max(1.8f, density * 1.15f);

                shader.setFloatUniform("uSize", (float) width, (float) height);
                shader.setFloatUniform("uTopRadius", clampedTopR);
                shader.setFloatUniform("uBottomRadius", clampedBotR);
                shader.setFloatUniform("uCornerWeight", weight);
                shader.setFloatUniform("uFillColor",
                        Color.red(fillArgb) / 255f,
                        Color.green(fillArgb) / 255f,
                        Color.blue(fillArgb) / 255f,
                        Color.alpha(fillArgb) / 255f);
                shader.setFloatUniform("uLineAlpha", clamp01(lineAlpha));
                shader.setFloatUniform("uBottomLineScale", bottomScale);
                shader.setFloatUniform("uInnerGlowAlpha", clamp01(innerGlowAlpha));
                shader.setFloatUniform("uLineWidth", lineWidth);
                shader.setFloatUniform("uTopOnly", style == STYLE_PANEL_TOP ? 1f : 0f);
                shader.setFloatUniform("uIsDark", dark ? 1f : 0f);
                shader.setFloatUniform("uActionSheen", style == STYLE_ACTION ? 1f : 0f);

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
            float strokeW = Math.max(1f, density * 0.9f);
            Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(strokeW);
            int topColor = Color.argb(Math.round(clamp01(lineAlpha) * 255f), 255, 255, 255);
            int midColor = Color.argb(Math.round(clamp01(lineAlpha * 0.12f) * 255f), 255, 255, 255);
            int botColor = style == STYLE_PANEL_TOP
                    ? Color.TRANSPARENT
                    : Color.argb(Math.round(clamp01(lineAlpha * 0.65f) * 255f), 255, 255, 255);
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
            int topGlow = Color.argb(Math.round(clamp01(innerGlowAlpha) * 255f), 255, 255, 255);
            glowPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, Math.min(height * 0.45f, density * 18f),
                    topGlow, Color.TRANSPARENT, Shader.TileMode.CLAMP));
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
