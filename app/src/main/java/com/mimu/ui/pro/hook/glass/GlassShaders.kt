package com.mimu.ui.pro.hook.glass

/**
 * 从桌面 APK 的 com.hsc.lib.shaded.z 解密出的原始 GLSL ES 1.00 着色器，
 * 与桌面液态玻璃列表完全一致：sdRoundBox、Snell 边缘折射、伪 3D 法线、
 * Schlick 菲涅尔、bevel 银边、方向性高光和顶部细高光。
 */
internal object GlassShaders {

    val VERT = """
attribute vec2 aPos;
attribute vec2 aUv;
attribute vec4 aBgOS;
attribute vec4 aVSCE;
attribute float aAlpha;
varying vec2 vUv;
varying vec4 vBgOS;
varying vec4 vVSCE;
varying float vAlpha;
void main() {
    vUv = aUv;
    vBgOS = aBgOS;
    vVSCE = aVSCE;
    vAlpha = aAlpha;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

    val FRAG = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
#define LG_DISPERSION 0
#define LG_WOBBLE 0
varying vec2 vUv;
varying vec4 vBgOS;
varying vec4 vVSCE;
varying float vAlpha;
uniform sampler2D uBgTex;
uniform vec2 uBgTexel;
uniform float uRefract;
uniform float uLiquid;
uniform float uHighlight;
uniform vec4 uTint;
uniform float uTopSpec;
uniform float uMotionLite;
uniform float uFrosted;
float sdRoundBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + vec2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}
vec3 sampleBg(vec2 uv, vec2 minUv, vec2 maxUv) {
    return texture2D(uBgTex, clamp(uv, minUv, maxUv)).rgb;
}
vec3 glassTint(vec3 c) {
    float l = dot(c, vec3(0.299, 0.587, 0.114));
    c = clamp(mix(vec3(l), c, 1.08), 0.0, 1.0);
    return mix(c, uTint.rgb, uTint.a * 0.22);
}
void main() {
    vec2 uViewSizePx = vVSCE.xy;
    float uCornerPx = vVSCE.z;
    float uEdgeThickness = vVSCE.w;
    vec2 uBgOffset = vBgOS.xy;
    vec2 uBgScale = vBgOS.zw;
    float uAlpha = vAlpha;
    vec2 pPx = (vUv - 0.5) * uViewSizePx;
    vec2 halfSz = uViewSizePx * 0.5;
    float d = sdRoundBox(pPx, halfSz, uCornerPx);
    float aa = clamp(0.85 * 400.0 / min(uViewSizePx.x, uViewSizePx.y), 0.6, 1.2);
    float alpha = 1.0 - smoothstep(-aa, aa, d);
    float depth = max(0.0, -d);
    float autoBevel = max(uCornerPx * 1.35, 30.0);
    float bevelPx = uEdgeThickness > 0.5 ? uEdgeThickness : autoBevel;
    bevelPx = min(bevelPx, min(halfSz.x, halfSz.y));
    float t = clamp(depth / bevelPx, 0.0, 1.0);
    float edge = 1.0 - t;
    vec2 baseUv = uBgOffset + vUv * uBgScale;
    vec2 minUv = uBgOffset + uBgTexel * 1.5;
    vec2 maxUv = uBgOffset + uBgScale - uBgTexel * 1.5;
    vec2 q2 = abs(pPx) - halfSz + vec2(uCornerPx);
    vec2 grad = (max(q2.x, q2.y) > 0.0)
              ? max(q2, vec2(0.0))
              : (q2.x > q2.y ? vec2(1.0, 0.0) : vec2(0.0, 1.0));
    vec2 nDir = normalize(sign(pPx) * grad + vec2(1e-5));
    float cl = clamp(t, 0.04, 1.0);
    float omc = 1.0 - cl;
    float slope = omc / sqrt(max(1.0 - omc * omc, 0.02));
    // GLSL smoothstep requires ordered edges; the reversed edge pair produced
    // undefined results on some GLES2 drivers and made refraction collapse.
    float edgeRamp = 1.0 - smoothstep(0.0, 1.0, t);
    slope *= mix(1.0, 1.6, edgeRamp);
    float n = 1.52;
    float kBend = bevelPx * uRefract;
    float bendG = slope * (1.0 - 1.0 / n) * kBend;
    vec2 toUv = uBgScale / uViewSizePx;
    vec2 wob = vec2(0.0);
    // A shallow domed surface subtly magnifies the entire panel, then its bevel
    // adds stronger Snell refraction at the boundary. This deforms the content,
    // rather than only drawing a bright outline over an unchanged screenshot.
    vec2 normPos = pPx / max(halfSz, vec2(1.0));
    float dome = 1.0 - smoothstep(0.0, 0.95, max(abs(normPos.x), abs(normPos.y)));
    vec2 domeWarpPx = pPx * (0.055 * dome);
    vec2 uvG = baseUv - (nDir * bendG + domeWarpPx + wob) * toUv;
    vec3 col;
    vec3 rimRefl;
    float s = slope * 0.7;
    float NdotV = inversesqrt(s * s + 1.0);
    float f1 = 1.0 - NdotV;
    float f2 = f1 * f1;
    float fres = 0.04 + 0.96 * f2 * f2 * f1;
    float rimWide = 1.0 - smoothstep(0.0, max(bevelPx * 0.20, 6.0), depth);
    rimWide *= rimWide;
    float lineW = 3.0;
    float rimLine = 1.0 - smoothstep(0.0, lineW, depth);
    vec3 specCol = vec3(0.78, 0.88, 1.0);
    const vec2 lightAxis = vec2(-0.70710678, -0.70710678);
    float along = abs(dot(nDir, lightAxis));
    float arc = along * along * along * rimLine;
    float hair = 1.0 - smoothstep(0.0, 1.8, depth);
    float glintWidth = max(uCornerPx * 0.075, 2.0);
    float topGlint = exp(-pow((pPx.y + halfSz.y * 0.70) / glintWidth, 2.0));
    topGlint *= 1.0 - smoothstep(halfSz.x * 0.36, halfSz.x * 0.92, abs(pPx.x));
    float softGlintWidth = max(uCornerPx * 0.24, 6.0);
    float softTopGlint = exp(-pow((pPx.y + halfSz.y * 0.70) / softGlintWidth, 2.0));
    softTopGlint *= 1.0 - smoothstep(halfSz.x * 0.38, halfSz.x * 0.96, abs(pPx.x));
    if (alpha <= 0.001) {
        gl_FragColor = vec4(0.0);
        return;
    }
    if (uFrosted > 0.5) {
        vec3 frosted = sampleBg(baseUv, minUv, maxUv);
        frosted = mix(frosted, uTint.rgb, clamp(uTint.a * 0.32, 0.0, 0.18));
        float softEdge = (1.0 - smoothstep(0.0, max(uCornerPx * 0.24, 7.0), depth));
        frosted += specCol * softEdge * 0.045;
        gl_FragColor = vec4(clamp(frosted, 0.0, 1.0), alpha * uAlpha);
        return;
    }
    if (edge > 0.0025) {
        // Tiny RGB separation makes the moving silhouette read as a refractive lens,
        // while keeping text in the pane clear and avoiding a colored outline everywhere.
        float dispersionPx = min(uLiquid / 14.0, 1.4) * 1.15;
        vec2 dispersionUv = nDir * toUv * dispersionPx;
        col = vec3(
            sampleBg(uvG - dispersionUv, minUv, maxUv).r,
            sampleBg(uvG, minUv, maxUv).g,
            sampleBg(uvG + dispersionUv, minUv, maxUv).b
        );
        col = glassTint(col);
        float liquidGain = clamp(uLiquid / 14.0, 0.0, 1.6);
        rimRefl = mix(col, specCol, 0.74);
        col = mix(col, rimRefl, clamp(fres * rimWide * (0.15 + 0.08 * liquidGain), 0.0, 0.42));
        col += arc * (0.48 + 0.52 * fres) * uHighlight * 1.4 * specCol;
        col += specCol * rimWide * uHighlight * 0.055;
        col += topGlint * uTopSpec * 0.22 * specCol;
        col += softTopGlint * uTopSpec * 0.11 * specCol;
        col += hair * fres * uTopSpec * 0.85 * specCol;
    } else {
        vec2 bodyUv = baseUv - domeWarpPx * toUv;
        col = glassTint(sampleBg(bodyUv, minUv, maxUv));
        col += topGlint * uTopSpec * 0.16 * specCol;
        col += softTopGlint * uTopSpec * 0.09 * specCol;
    }
    gl_FragColor = vec4(col, alpha * uAlpha);
}
"""
}
