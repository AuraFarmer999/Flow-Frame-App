package com.example.engine

object MotionShaders {

    const val QUAD_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
out vec2 vUv;
void main() {
    vUv = aUv;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

    const val OES_TO_RGBA_FRAGMENT_SHADER = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
in vec2 vUv;
uniform samplerExternalOES uOesTex;
uniform mat4 uTexMatrix;
out vec4 fragColor;
void main() {
    vec2 transformedUv = (uTexMatrix * vec4(vUv, 0.0, 1.0)).xy;
    fragColor = texture(uOesTex, transformedUv);
}
"""

    const val LUMA_EXTRACT_FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uSrcTex;
uniform vec2 uSrcTexel;
out vec4 fragColor;
float luma(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}
void main() {
    vec2 o = uSrcTexel * 0.5;
    float l0 = luma(texture(uSrcTex, vUv + vec2(-o.x, -o.y)).rgb);
    float l1 = luma(texture(uSrcTex, vUv + vec2( o.x, -o.y)).rgb);
    float l2 = luma(texture(uSrcTex, vUv + vec2(-o.x,  o.y)).rgb);
    float l3 = luma(texture(uSrcTex, vUv + vec2( o.x,  o.y)).rgb);
    float avg = (l0 + l1 + l2 + l3) * 0.25;
    fragColor = vec4(avg, avg, avg, 1.0);
}
"""

    const val DOWNSAMPLE_LUMA_FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uSrcTex;
uniform vec2 uSrcTexel;
out vec4 fragColor;
void main() {
    vec2 o = uSrcTexel * 0.5;
    float l0 = texture(uSrcTex, vUv + vec2(-o.x, -o.y)).r;
    float l1 = texture(uSrcTex, vUv + vec2( o.x, -o.y)).r;
    float l2 = texture(uSrcTex, vUv + vec2(-o.x,  o.y)).r;
    float l3 = texture(uSrcTex, vUv + vec2( o.x,  o.y)).r;
    float avg = (l0 + l1 + l2 + l3) * 0.25;
    fragColor = vec4(avg, avg, avg, 1.0);
}
"""

    /**
     * Hierarchical 8x8 SAD block-motion estimation shader.
     * Supports either RGBA16F direct float output or normalized RGBA8 fallback encoding.
     */
    const val MOTION_ESTIMATION_FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uPrevLuma;
uniform sampler2D uCurrLuma;
uniform sampler2D uParentFlow;
uniform int uHasParent;
uniform int uUseFloatTarget;
uniform vec2 uLumaTexel;
uniform vec2 uParentTexel;
uniform int uSearchRadius;
uniform float uSmoothnessPenalty;
uniform float uMaxDisp;
uniform int uSubpixelRefine;
out vec4 fragColor;

vec2 decodeFlow(vec4 raw) {
    if (uUseFloatTarget == 1) {
        return raw.xy;
    }
    return (raw.xy * 2.0 - 1.0) * uMaxDisp;
}

vec4 encodeFlow(vec2 flow, float sadNorm) {
    if (uUseFloatTarget == 1) {
        return vec4(flow.x, flow.y, sadNorm, 1.0);
    }
    vec2 norm = clamp(flow / uMaxDisp * 0.5 + 0.5, 0.0, 1.0);
    return vec4(norm.x, norm.y, clamp(sadNorm, 0.0, 1.0), 1.0);
}

float computeBlockSad(vec2 blockCenterUv, vec2 dispPx) {
    vec2 dispUv = dispPx * uLumaTexel;
    float sad = 0.0;
    // 8x8 block sampled on 4x4 2x2-filtered taps for high speed and full 8x8 coverage
    for (int y = -3; y <= 3; y += 2) {
        for (int x = -3; x <= 3; x += 2) {
            vec2 offsetUv = vec2(float(x), float(y)) * uLumaTexel;
            float p = texture(uPrevLuma, clamp(blockCenterUv + offsetUv, 0.001, 0.999)).r;
            float c = texture(uCurrLuma, clamp(blockCenterUv + offsetUv + dispUv, 0.001, 0.999)).r;
            sad += abs(p - c);
        }
    }
    return sad / 16.0;
}

void main() {
    vec2 parentPred = vec2(0.0);
    if (uHasParent == 1) {
        // Bilinearly sample coarse level flow and scale x2 to current pyramid level
        vec2 p0 = decodeFlow(texture(uParentFlow, vUv));
        vec2 p1 = decodeFlow(texture(uParentFlow, clamp(vUv + vec2(uParentTexel.x, 0.0), 0.0, 1.0)));
        vec2 p2 = decodeFlow(texture(uParentFlow, clamp(vUv - vec2(uParentTexel.x, 0.0), 0.0, 1.0)));
        vec2 p3 = decodeFlow(texture(uParentFlow, clamp(vUv + vec2(0.0, uParentTexel.y), 0.0, 1.0)));
        vec2 p4 = decodeFlow(texture(uParentFlow, clamp(vUv - vec2(0.0, uParentTexel.y), 0.0, 1.0)));
        parentPred = (p0 * 0.5 + (p1 + p2 + p3 + p4) * 0.125) * 2.0;
    }

    vec2 bestDisp = parentPred;
    float bestCost = 1e9;
    float bestSad = 1.0;

    int r = uSearchRadius;
    for (int dy = -r; dy <= r; ++dy) {
        for (int dx = -r; dx <= r; ++dx) {
            vec2 cand = parentPred + vec2(float(dx), float(dy));
            float sad = computeBlockSad(vUv, cand);
            float distPenalty = uSmoothnessPenalty * (length(cand - parentPred) / max(1.0, float(r)));
            float cost = sad + distPenalty;
            if (cost < bestCost) {
                bestCost = cost;
                bestSad = sad;
                bestDisp = cand;
            }
        }
    }

    if (uSubpixelRefine == 1) {
        float cL = computeBlockSad(vUv, bestDisp + vec2(-0.5, 0.0));
        float cR = computeBlockSad(vUv, bestDisp + vec2( 0.5, 0.0));
        float cU = computeBlockSad(vUv, bestDisp + vec2(0.0, -0.5));
        float cD = computeBlockSad(vUv, bestDisp + vec2(0.0,  0.5));
        float denomX = max(0.001, cL + cR - 2.0 * bestSad);
        float denomY = max(0.001, cU + cD - 2.0 * bestSad);
        float subX = clamp(0.25 * (cL - cR) / denomX, -0.5, 0.5);
        float subY = clamp(0.25 * (cU - cD) / denomY, -0.5, 0.5);
        bestDisp += vec2(subX, subY);
    }

    bestDisp = clamp(bestDisp, vec2(-uMaxDisp), vec2(uMaxDisp));
    fragColor = encodeFlow(bestDisp, bestSad);
}
"""

    /**
     * Bidirectional motion-compensated warp + anti-ghosting error fallback + optional watermark.
     */
    const val INTERPOLATE_WARP_FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uPrevTex;
uniform sampler2D uCurrTex;
uniform sampler2D uFlowTex;
uniform sampler2D uWatermarkTex;
uniform int uUseFloatTarget;
uniform float uMaxDisp;
uniform vec2 uFrameTexel;
uniform vec2 uFlowTexel;
uniform float uAlpha;
uniform float uGhostThreshold;
uniform int uFlipY;
uniform int uBurnWatermark;
uniform vec4 uWatermarkRect; // x, y, w, h in normalized output UV
out vec4 fragColor;

vec3 readFlow(vec2 uv) {
    vec4 raw = texture(uFlowTex, uv);
    if (uUseFloatTarget == 1) {
        return raw.xyz;
    }
    vec2 f = (raw.xy * 2.0 - 1.0) * uMaxDisp;
    return vec3(f, raw.z);
}

void main() {
    vec2 sampleUv = uFlipY == 1 ? vec2(vUv.x, 1.0 - vUv.y) : vUv;

    // 5-tap smoothed motion field across 8x8 block boundaries to prevent blocking
    vec3 f0 = readFlow(sampleUv);
    vec3 f1 = readFlow(clamp(sampleUv + vec2(uFlowTexel.x, 0.0), 0.0, 1.0));
    vec3 f2 = readFlow(clamp(sampleUv - vec2(uFlowTexel.x, 0.0), 0.0, 1.0));
    vec3 f3 = readFlow(clamp(sampleUv + vec2(0.0, uFlowTexel.y), 0.0, 1.0));
    vec3 f4 = readFlow(clamp(sampleUv - vec2(0.0, uFlowTexel.y), 0.0, 1.0));
    vec2 flowPx = f0.xy * 0.4 + (f1.xy + f2.xy + f3.xy + f4.xy) * 0.15;
    float blockSad = f0.z;

    vec2 flowUv = flowPx * uFrameTexel;
    vec2 prevUv = clamp(sampleUv - uAlpha * flowUv, vec2(0.001), vec2(0.999));
    vec2 currUv = clamp(sampleUv + (1.0 - uAlpha) * flowUv, vec2(0.001), vec2(0.999));

    vec3 warpedPrev = texture(uPrevTex, prevUv).rgb;
    vec3 warpedCurr = texture(uCurrTex, currUv).rgb;
    vec3 warpedBlend = mix(warpedPrev, warpedCurr, uAlpha);

    // Bidirectional photometric consistency + SAD error anti-ghosting fallback
    float warpDiff = dot(abs(warpedPrev - warpedCurr), vec3(0.299, 0.587, 0.114));
    float combinedError = max(warpDiff, blockSad * 1.15);
    float fallbackMix = smoothstep(uGhostThreshold * 0.65, uGhostThreshold * 1.35, combinedError);

    vec3 nearestReal = (uAlpha < 0.5)
        ? texture(uPrevTex, sampleUv).rgb
        : texture(uCurrTex, sampleUv).rgb;

    vec3 outRgb = mix(warpedBlend, nearestReal, fallbackMix);

    if (uBurnWatermark == 1) {
        vec2 wmUv = (vUv - uWatermarkRect.xy) / uWatermarkRect.zw;
        if (wmUv.x >= 0.0 && wmUv.x <= 1.0 && wmUv.y >= 0.0 && wmUv.y <= 1.0) {
            vec4 wm = texture(uWatermarkTex, vec2(wmUv.x, 1.0 - wmUv.y));
            outRgb = mix(outRgb, wm.rgb, wm.a);
        }
    }

    fragColor = vec4(outRgb, 1.0);
}
"""

    const val PASSTHROUGH_FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
uniform sampler2D uWatermarkTex;
uniform int uFlipY;
uniform int uBurnWatermark;
uniform vec4 uWatermarkRect;
out vec4 fragColor;
void main() {
    vec2 sampleUv = uFlipY == 1 ? vec2(vUv.x, 1.0 - vUv.y) : vUv;
    vec3 rgb = texture(uTex, sampleUv).rgb;
    if (uBurnWatermark == 1) {
        vec2 wmUv = (vUv - uWatermarkRect.xy) / uWatermarkRect.zw;
        if (wmUv.x >= 0.0 && wmUv.x <= 1.0 && wmUv.y >= 0.0 && wmUv.y <= 1.0) {
            vec4 wm = texture(uWatermarkTex, vec2(wmUv.x, 1.0 - wmUv.y));
            rgb = mix(rgb, wm.rgb, wm.a);
        }
    }
    fragColor = vec4(rgb, 1.0);
}
"""
}
