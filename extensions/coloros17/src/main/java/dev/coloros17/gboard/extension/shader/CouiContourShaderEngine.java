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
 * Direct AGSL port of ItosEO/COUI-Kit's official ColorOS 17 CouiContour / CouiEdge / CouiContourPresets
 * pipeline:
 * - G2 smooth superellipse SDF (lpNorm + shadowEdgeCoverage AA)
 * - Asymmetric offset superellipse inner glass bloom (blendMenuInnerGlow with softLight dithering)
 * - Perimeter-swept opposing luminous contour arcs (blendEdge with pow(sdf, 4.0) optical tail)
 * Backed by a 64-entry LRU Bitmap cache so 35+ keyboard keys render at locked 120 fps.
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

    /**
     * Direct AGSL port of COUI-Kit's CouiContour + CouiEdge (smoothSDF_D, shadowEdgeCoverage,
     * blendMenuInnerGlow, blendEdge) with optional top-only mask for the keyboard panel rim and
     * gentle vertical sheen for the Monet Action/Enter key.
     */
    private static final String CONTOUR_AGSL = ""
            + "uniform float u_commonArray[8];\n"
            + "uniform float u_shadowArray[16];\n"
            + "uniform float u_edgeArray[16];\n"
            + "uniform float4 uSurfaceColor;\n"
            + "uniform float uBottomRadius;\n"
            + "uniform float uTopOnly;\n"
            + "uniform float uActionSheen;\n"
            + "uniform float uSideFadeWidth;\n"
            + "const float EPS = 1e-6;\n"
            + "const float EFFECT_PARAM_THRESHOLD = 0.001;\n"
            + "struct CommonDataRect {\n"
            + "    vec2 halfResolution;\n"
            + "    vec2 pos;\n"
            + "    vec2 halfSize;\n"
            + "    float coner;\n"
            + "    float weight;\n"
            + "};\n"
            + "float random2(vec2 p) {\n"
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
            + "float sdRoundRect(vec2 p, vec2 halfSize, float r, float n) {\n"
            + "    vec2 q = abs(p) - halfSize + vec2(r);\n"
            + "    float nClamped = max(n, 2.0);\n"
            + "    if (q.x > 0.0 && q.y > 0.0) {\n"
            + "        return lpNorm(q, nClamped) - r;\n"
            + "    }\n"
            + "    return max(q.x, q.y) - r;\n"
            + "}\n"
            + "float shadowEdgeCoverage(CommonDataRect rectData, float d) {\n"
            + "    vec2 q = abs(rectData.pos) - rectData.halfSize + vec2(rectData.coner);\n"
            + "    float zone = min(q.x, q.y);\n"
            + "    float factor = smoothstep(-6.0, -0.8, zone);\n"
            + "    float aa = mix(0.65, 1.0, factor);\n"
            + "    return 1.0 - smoothstep(-aa, aa, d);\n"
            + "}\n"
            + "float4 blendMenuInnerGlow(CommonDataRect rectData, float4 color, float d, float2 fragCoord, float innerCorner) {\n"
            + "    float3 uFadeColor = float3(u_shadowArray[0], u_shadowArray[1], u_shadowArray[2]);\n"
            + "    float3 uFadeAlpha = float3(u_shadowArray[3], u_shadowArray[4], u_shadowArray[5]);\n"
            + "    float uFadeIn = u_shadowArray[6];\n"
            + "    float2 uFadeOffset = float2(u_shadowArray[7], u_shadowArray[8]);\n"
            + "    float2 uFadeScale = float2(u_shadowArray[9], u_shadowArray[10]);\n"
            + "    float uFadeInPara1 = u_shadowArray[11];\n"
            + "    float uFadeInPara2 = u_shadowArray[12];\n"
            + "    float fadeAlpha = 0.0;\n"
            + "    if (uFadeAlpha.x > EFFECT_PARAM_THRESHOLD) {\n"
            + "        float2 pos_new = rectData.pos - uFadeOffset;\n"
            + "        float fadeLine = -uFadeIn;\n"
            + "        float2 halfSizeFade = rectData.halfSize * uFadeScale;\n"
            + "        float fadeCorner = min(min(halfSizeFade.x, halfSizeFade.y), max(uFadeIn * 1.2, innerCorner));\n"
            + "        float fadeSdf = sdRoundRect(pos_new, halfSizeFade, fadeCorner, rectData.weight);\n"
            + "        float alpha = smoothstep(fadeLine, 0.0, fadeSdf);\n"
            + "        if (uFadeInPara2 > EFFECT_PARAM_THRESHOLD) {\n"
            + "            alpha = pow(alpha, uFadeInPara1) * uFadeInPara2 + (1.0 - uFadeInPara2) * alpha;\n"
            + "        }\n"
            + "        fadeAlpha = alpha * (uFadeAlpha.x - uFadeAlpha.y) + uFadeAlpha.y;\n"
            + "    }\n"
            + "    if (uTopOnly > 0.5) {\n"
            + "        // rectData.pos.y > 0 is TOP, < 0 is BOTTOM\n"
            + "        float topMask = smoothstep(-0.30, 0.55, rectData.pos.y / max(rectData.halfSize.y, 1.0));\n"
            + "        fadeAlpha *= topMask;\n"
            + "    }\n"
            + "    float2 uv_pos = fragCoord.xy * 0.013;\n"
            + "    float n = clamp((random2(uv_pos) - 0.5) * 0.012 + 0.5, 0.0, 1.0);\n"
            + "    fadeAlpha = clamp(softLight(n, fadeAlpha), 0.0, 1.0);\n"
            + "    float4 fadeColor = float4(uFadeColor * fadeAlpha, fadeAlpha);\n"
            + "    float4 reColor;\n"
            + "    reColor.rgb = color.rgb * (1.0 - fadeColor.a) + fadeColor.rgb;\n"
            + "    reColor.a = color.a * (1.0 - fadeColor.a) + fadeColor.a;\n"
            + "    return reColor;\n"
            + "}\n"
            + "float getDis(float2 pos, float2 halfsize) {\n"
            + "    float2 rect = abs(pos - halfsize);\n"
            + "    return rect.x + rect.y;\n"
            + "}\n"
            + "half4 blendEdge(CommonDataRect rectData, half4 color, float d) {\n"
            + "    float3 uRectLineColor = float3(u_edgeArray[0], u_edgeArray[1], u_edgeArray[2]);\n"
            + "    float2 rectLineNear = float2(u_edgeArray[3], u_edgeArray[4]);\n"
            + "    float2 rectLineFar = float2(u_edgeArray[5], u_edgeArray[6]);\n"
            + "    float2 uRectLineAlpha = float2(u_edgeArray[7], u_edgeArray[8]);\n"
            + "    half4 rectLineFade = half4(u_edgeArray[9], u_edgeArray[10], u_edgeArray[11], u_edgeArray[12]);\n"
            + "    float uAngle = u_edgeArray[13];\n"
            + "    float uRectLinePara1 = u_edgeArray[14];\n"
            + "    float uRectLinePara2 = u_edgeArray[15];\n"
            + "    if (d < -max(rectLineNear.y, rectLineFar.y)) {\n"
            + "        return color;\n"
            + "    }\n"
            + "    float distanceAll = (rectData.halfSize.x + rectData.halfSize.y) * 2.0;\n"
            + "    float2 halfSize = rectData.halfSize;\n"
            + "    float ratio = mod(uAngle + rectData.halfSize.x / distanceAll * 0.5 + 0.5, 1.0);\n"
            + "    float2 dir_pos = normalize(rectData.pos);\n"
            + "    float2 dirAbs_pos = abs(dir_pos);\n"
            + "    float2 pos_n = min(float2(dirAbs_pos.xy * halfSize.yx / max(float2(0.001), dirAbs_pos.yx)), halfSize) * sign(dir_pos);\n"
            + "    float2 halfSize_symbol = float2(-halfSize.y, halfSize.x);\n"
            + "    float flag = mix(-1.0, 1.0, step(ratio, 0.5)) * dot(halfSize_symbol, pos_n);\n"
            + "    float dis_point = distanceAll * min(ratio, 1.0 - ratio) * 2.0;\n"
            + "    float dis_pos = getDis(pos_n, halfSize);\n"
            + "    float distance_near = mix(dis_point + dis_pos, abs(dis_point - dis_pos), step(0.0, flag));\n"
            + "    distance_near = min(2.0 * distanceAll - distance_near, distance_near);\n"
            + "    float lineNearAlpha = uRectLineAlpha.x * smoothstep(rectLineFade.y * distanceAll, rectLineFade.x * distanceAll, distance_near);\n"
            + "    float lineFarAlpha = uRectLineAlpha.y * smoothstep(rectLineFade.w * distanceAll, rectLineFade.z * distanceAll, distanceAll - distance_near);\n"
            + "    float lineNearSdf = smoothstep(-rectLineNear.y, -rectLineNear.x, d);\n"
            + "    float lineFarSdf = smoothstep(-rectLineFar.y, -rectLineFar.x, d);\n"
            + "    if (uRectLinePara2 > EPS) {\n"
            + "        lineNearSdf = pow(lineNearSdf, uRectLinePara1) * uRectLinePara2 + (1.0 - uRectLinePara2) * lineNearSdf;\n"
            + "        lineFarSdf = pow(lineFarSdf, uRectLinePara1) * uRectLinePara2 + (1.0 - uRectLinePara2) * lineFarSdf;\n"
            + "    }\n"
            + "    lineNearAlpha *= lineNearSdf;\n"
            + "    lineFarAlpha *= lineFarSdf;\n"
            + "    float lineAlpha = clamp(lineNearAlpha + lineFarAlpha, 0.0, 1.0);\n"
            + "    if (uSideFadeWidth > 0.0) {\n"
            + "        float fadeStart = max(halfSize.x - uSideFadeWidth, halfSize.x * 0.45);\n"
            + "        lineAlpha *= smoothstep(halfSize.x, fadeStart, abs(rectData.pos.x));\n"
            + "    }\n"
            + "    if (uTopOnly > 0.5) {\n"
            + "        float ny = rectData.pos.y / max(halfSize.y, 1.0);\n"
            + "        lineAlpha *= smoothstep(-0.08, 0.48, ny);\n"
            + "    }\n"
            + "    half4 edge = half4(uRectLineColor * lineAlpha, lineAlpha);\n"
            + "    return color * (1.0 - lineAlpha) + edge;\n"
            + "}\n"
            + "half4 main(float2 fragCoord) {\n"
            + "    // Flip Y to match COUI-Kit coordinate system: rectData.pos.y > 0 is TOP, < 0 is BOTTOM\n"
            + "    float2 coords = float2(fragCoord.x, u_commonArray[1] * 2.0 - fragCoord.y);\n"
            + "    CommonDataRect rectData;\n"
            + "    rectData.halfResolution = float2(u_commonArray[0], u_commonArray[1]);\n"
            + "    rectData.pos = coords - float2(u_commonArray[2], u_commonArray[3]) - rectData.halfResolution;\n"
            + "    rectData.halfSize = float2(u_commonArray[4], u_commonArray[5]);\n"
            + "    rectData.coner = (rectData.pos.y < 0.0) ? uBottomRadius : u_commonArray[6];\n"
            + "    rectData.weight = u_commonArray[7];\n"
            + "    float d = sdRoundRect(rectData.pos, rectData.halfSize, rectData.coner, rectData.weight);\n"
            + "    float coverage = shadowEdgeCoverage(rectData, d);\n"
            + "    if (coverage < EFFECT_PARAM_THRESHOLD) return half4(0.0);\n"
            + "    float3 baseRgb = uSurfaceColor.rgb;\n"
            + "    if (uActionSheen > 0.5) {\n"
            + "        float vNorm = clamp(fragCoord.y / max(u_commonArray[1] * 2.0, 1.0), 0.0, 1.0);\n"
            + "        float sheen = (1.0 - vNorm) * 0.11 - vNorm * 0.05;\n"
            + "        baseRgb = clamp(baseRgb + float3(sheen), 0.0, 1.0);\n"
            + "    }\n"
            + "    half4 surface = half4(baseRgb * uSurfaceColor.a, uSurfaceColor.a);\n"
            + "    float innerCorner = (rectData.pos.y - u_shadowArray[8] < 0.0) ? uBottomRadius : u_commonArray[6];\n"
            + "    half4 color = half4(blendMenuInnerGlow(rectData, surface, d, fragCoord, innerCorner));\n"
            + "    if (dot(rectData.pos, rectData.pos) >= EPS) {\n"
            + "        color = blendEdge(rectData, color, d);\n"
            + "    }\n"
            + "    return color * coverage;\n"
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
                float weight = (style == STYLE_CIRCLE) ? 2.0f : 2.85f;

                float[] commonArray = new float[]{
                        w * 0.5f, h * 0.5f,
                        0f, 0f,
                        w * 0.5f, h * 0.5f,
                        clampedTopR, weight
                };

                float[] edgeArray = buildCouiEdgeArray(w, h, density, clamp01(lineAlpha), style);
                float[] shadowArray = buildCouiShadowArray(w, h, density, clamp01(innerGlowAlpha), style);

                // Smooth vertical-side fade so rectangular keys show luminous ColorOS top/bottom arcs
                // wrapping gracefully through the squircle corners while fading cleanly on straight vertical sides.
                float sideFadeWidth = 0f;
                if (style == STYLE_KEY || style == STYLE_ACTION) {
                    sideFadeWidth = Math.max(clampedTopR * 0.28f, 2.0f * density);
                }

                shader.setFloatUniform("u_commonArray", commonArray);
                shader.setFloatUniform("u_edgeArray", edgeArray);
                shader.setFloatUniform("u_shadowArray", shadowArray);
                shader.setFloatUniform("uSurfaceColor",
                        Color.red(fillArgb) / 255f,
                        Color.green(fillArgb) / 255f,
                        Color.blue(fillArgb) / 255f,
                        Color.alpha(fillArgb) / 255f);
                shader.setFloatUniform("uBottomRadius", clampedBotR);
                shader.setFloatUniform("uTopOnly", style == STYLE_PANEL_TOP ? 1f : 0f);
                shader.setFloatUniform("uActionSheen", style == STYLE_ACTION ? 1f : 0f);
                shader.setFloatUniform("uSideFadeWidth", sideFadeWidth);

                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setShader(shader);
                canvas.drawRect(0f, 0f, width, height, paint);
                return true;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Port of COUI-Kit's CouiContourPresets.shadowEdgeArray():
     * Computes perimeter arc solid/fade spans and dual-band SDF edge thickness so ColorOS 17
     * highlights have a crisp outer specular crest with a silky pow(sdf, 4.0) optical bloom inward.
     */
    private static float[] buildCouiEdgeArray(
            float width,
            float height,
            float density,
            float lineAlpha,
            int style) {
        boolean circle = style == STYLE_CIRCLE;
        boolean panel = style == STYLE_PANEL_TOP;
        boolean control = circle || style == STYLE_KEY || style == STYLE_ACTION;

        float scale = Math.max(1f, density) * 0.34f;
        float widthUnits = Math.max(1f, width) / scale;
        float heightUnits = Math.max(1f, height) / scale;

        // Edge band width (px): crisp outer hairline + soft optical refraction tail inward
        float lineWidthPx = panel
                ? Math.max(2.6f, 2.2f * density)
                : (circle ? Math.max(2.4f, 2.1f * density) : Math.max(2.2f, 2.0f * density));

        float nearInner = 1.6f;
        float nearTail = control ? 5.6f : 7.0f;
        float farInner = 1.6f;
        float farTail = control ? 3.4f : 2.2f;
        float denom = Math.max(nearInner + nearTail, farInner + farTail);
        float factor = lineWidthPx / Math.max(denom, 1e-4f);

        float[] out = new float[16];
        out[0] = 1f;
        out[1] = 1f;
        out[2] = 1f;
        out[3] = Math.max(nearInner * factor, 1.35f);
        out[4] = out[3] + Math.max(nearTail * factor, 2.2f);
        out[5] = Math.max(farInner * factor, 1.35f);
        out[6] = out[5] + Math.max(farTail * factor, 1.8f);

        // Near = bottom-right/lower sweep, Far = top-left/upper primary highlight (in flipped Y coords)
        if (panel) {
            out[7] = 0.0f;
            out[8] = 1.0f * lineAlpha;
        } else if (circle) {
            out[7] = 0.72f * lineAlpha;
            out[8] = 1.0f * lineAlpha;
        } else {
            out[7] = 0.74f * lineAlpha;
            out[8] = 1.0f * lineAlpha;
        }

        float refW = circle ? 160f : (control ? 400f : 600f);
        float refH = circle ? 160f : (control ? 120f : 200f);

        float[] nearFade = rectLineFadeForSize(
                circle ? 0.08f : (control ? 0.22f : 0.18f),
                circle ? 0.36f : (control ? 0.36f : 0.35f),
                refW, refH, widthUnits, heightUnits);
        float[] farFade = rectLineFadeForSize(
                circle ? 0.04f : (control ? 0.24f : 0.28f),
                circle ? 0.32f : (control ? 0.36f : 0.26f),
                refW, refH, widthUnits, heightUnits);

        out[9] = nearFade[0];
        out[10] = nearFade[0] + Math.max(nearFade[1], 0.001f);
        out[11] = farFade[0];
        out[12] = farFade[0] + Math.max(farFade[1], 0.001f);
        // Subtle ColorOS diagonal offset on circular buttons; centered top/bottom sweep on keys & panel
        out[13] = circle ? 0.065f : 0.0f;
        out[14] = 4.0f;
        out[15] = 0.80f;
        return out;
    }

    /**
     * Port of COUI-Kit's CouiContourPresets.shadowGlowArray():
     * Computes offset superellipse inner glass glow parameters for velvety 3D liquid glass depth.
     */
    private static float[] buildCouiShadowArray(
            float width,
            float height,
            float density,
            float innerGlowAlpha,
            int style) {
        boolean panel = style == STYLE_PANEL_TOP;
        boolean circle = style == STYLE_CIRCLE;
        float scale = Math.max(1f, density) * 0.34f;
        float widthUnits = Math.max(1f, width) / scale;
        float heightUnits = Math.max(1f, height) / scale;

        float[] out = new float[16];
        out[0] = 1f;
        out[1] = 1f;
        out[2] = 1f;
        out[3] = innerGlowAlpha * (panel ? 0.75f : (circle ? 0.65f : 1.0f));
        out[4] = 0f;
        out[5] = 0f;
        out[6] = (panel ? 72f : (circle ? 115f : 96f)) * scale;
        out[7] = 0f;
        out[8] = (panel ? 10f : 16f) * scale;
        out[9] = (panel ? 600f * 0.10f : (circle ? 160f * 0.35f : 340f * 0.26f)) / widthUnits + 1f;
        out[10] = (panel ? 600f * 0.07f : (circle ? 160f * 0.30f : 105f * 0.16f)) / heightUnits + 1f;
        out[11] = 4.0f;
        out[12] = panel ? 0.72f : 0.88f;
        out[13] = (panel ? 1f : 18f) * scale;
        out[14] = panel ? 1f : 4f;
        out[15] = panel ? 0f : 0.7f;
        return out;
    }

    private static float[] rectLineFadeForSize(
            float solid,
            float fade,
            float baseWidth,
            float baseHeight,
            float width,
            float height) {
        float basePerimeter = (baseWidth + baseHeight) * 2f;
        float perimeter = Math.max(1f, (width + height) * 2f);
        float total = solid + fade;
        float end = total * basePerimeter;
        if (end > baseWidth) {
            float fadeLength = fade * basePerimeter;
            float mappedSolid = Math.max(0.02f, (end - baseWidth + width - fadeLength) / perimeter);
            float mappedFade = Math.max(0.05f, fadeLength / perimeter);
            return new float[]{mappedSolid, mappedFade};
        }
        if (total <= 0f) {
            return new float[]{solid, fade};
        }
        float mappedTotal = Math.max(0.08f, (width - (baseWidth - end)) / perimeter);
        return new float[]{solid * mappedTotal / total, mappedTotal * fade / total};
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
            int midColor = Color.argb(Math.round(clamp01(lineAlpha * 0.10f) * 255f), 255, 255, 255);
            int botColor = style == STYLE_PANEL_TOP
                    ? Color.TRANSPARENT
                    : Color.argb(Math.round(clamp01(lineAlpha * 0.58f) * 255f), 255, 255, 255);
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
