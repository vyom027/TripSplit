/*
 * Portions adapted from Backdrop (https://github.com/Kyant0/AndroidLiquidGlass), Copyright 2025 Kyant,
 * Apache License 2.0. Modified for TripSplit: the rounded-rect SDF and refraction profile (with the
 * centred per-corner radius fix) are merged with centre magnification, 3-tap dispersion, colour
 * controls and an inner shade into one lens shader; the highlight shader is asymmetric and adds an
 * inner glow band.
 */
package com.ljku.tripsplit.ui.design

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** Shared SDF helpers (AGSL). Radii order: top left, top right, bottom right, bottom left. */
private const val SDF_FUNCTIONS = """
float radiusAt(float2 c, float4 r) {
    if (c.x >= 0.0) { return c.y <= 0.0 ? r.y : r.z; }
    return c.y <= 0.0 ? r.x : r.w;
}

float sdRoundedRect(float2 c, float2 hs, float r) {
    float2 k = abs(c) - (hs - float2(r));
    return length(max(k, 0.0)) - r + min(max(k.x, k.y), 0.0);
}

float2 gradSdRoundedRect(float2 c, float2 hs, float r) {
    float2 k = abs(c) - (hs - float2(r));
    if (k.x >= 0.0 || k.y >= 0.0) { return sign(c) * normalize(max(k, 0.0001)); }
    float gx = step(k.y, k.x);
    return sign(c) * float2(gx, 1.0 - gx);
}
"""

/**
 * Lens: bends the backdrop like a thick convex lens near the rim (circular profile within
 * refractionHeight of the edge), magnifies the centre slightly, splits colour a little at the rim,
 * applies vibrancy / contrast / brightness and darkens the rim on the side away from the light.
 */
internal const val LENS_SHADER = """
uniform shader content;
uniform float2 size;
uniform float4 radii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float magnify;
uniform float chroma;
uniform float saturation;
uniform float brightness;
uniform float contrast;
uniform float2 shadeDir;
uniform float shadeWidth;
uniform float innerShade;
uniform float3 tint;
uniform float tintAmount;
uniform float tintBase;
uniform float tintGain;
""" + SDF_FUNCTIONS + """
float2 clampIn(float2 p) { return clamp(p, float2(0.5), size - float2(0.5)); }

half4 main(float2 coord) {
    float2 hs = size * 0.5;
    float2 p = coord - hs;
    float r = radiusAt(p, radii);
    float inside = -sdRoundedRect(p, hs, r);
    float2 base = hs + p / magnify;
    float gr = min(r * 1.5, min(hs.x, hs.y));
    float4 c;
    if (inside >= refractionHeight) {
        c = float4(content.eval(clampIn(base)));
    } else {
        // Capped just short of the edge: the quarter circle is infinitely steep at x = 1, which
        // squeezes content into aliased dashes along the rim on a downsampled layer.
        float x = min(1.0 - max(inside, 0.0) / refractionHeight, 0.985);
        float d = (1.0 - sqrt(max(1.0 - x * x, 0.0))) * refractionAmount;
        float2 n = gradSdRoundedRect(p, hs, gr);
        float pl = length(p);
        float2 radial = pl > 0.001 ? p / pl : float2(0.0);
        float2 dir = normalize(n + depthEffect * radial);
        float2 s = base - d * dir;
        if (chroma > 0.0) {
            float4 g = float4(content.eval(clampIn(s)));
            float rr = float(content.eval(clampIn(s + d * dir * chroma)).r);
            float bb = float(content.eval(clampIn(s - d * dir * chroma)).b);
            c = float4(rr, g.g, bb, g.a);
        } else {
            c = float4(content.eval(clampIn(s)));
        }
    }
    float a = max(c.a, 0.0001);
    float3 rgb = c.rgb / a;
    // Contrast / brightness first, vibrancy last, so flattening for legibility never eats the
    // colour: what is behind comes out MORE vivid than outside the glass.
    rgb = rgb * contrast + (0.5 - 0.5 * contrast + brightness);
    float l = dot(rgb, float3(0.213, 0.715, 0.072));
    rgb = mix(float3(l), rgb, saturation);
    if (tintAmount > 0.0) {
        // Prominent glass: the tint colour, lighter or darker with what is behind, so the colour
        // stays close to the tint (label contrast) while the content still shows through.
        float tl = clamp(dot(rgb, float3(0.213, 0.715, 0.072)), 0.0, 1.0);
        rgb = mix(rgb, tint * (tintBase + tintGain * (tl - 0.5)), tintAmount);
    }
    if (innerShade > 0.0 && inside < shadeWidth) {
        float2 n2 = gradSdRoundedRect(p, hs, gr);
        float t = 1.0 - clamp(inside / shadeWidth, 0.0, 1.0);
        rgb *= 1.0 - innerShade * t * t * max(dot(n2, shadeDir), 0.0);
    }
    rgb = clamp(rgb, 0.0, 1.0);
    return half4(half3(rgb * c.a), half(c.a));
}
"""

/**
 * Specular rim: a crisp bright line plus a soft inner glow, strongest where the edge faces the
 * light, fainter on the opposite arc ([backFactor]) and gone where the edge is side-on.
 * Drawn with BlendMode.Plus as a stroke band clipped to the shape.
 */
internal const val SPECULAR_SHADER = """
uniform float2 size;
uniform float4 radii;
uniform float2 lightDir;
uniform float rimWidth;
uniform float glowWidth;
uniform float glow;
uniform float falloff;
uniform float backFactor;
uniform float plain;
uniform half4 color;
""" + SDF_FUNCTIONS + """
half4 main(float2 coord) {
    float2 hs = size * 0.5;
    float2 p = coord - hs;
    float r = radiusAt(p, radii);
    float inside = -sdRoundedRect(p, hs, r);
    if (inside > glowWidth) { return half4(0.0); }
    float2 n = gradSdRoundedRect(p, hs, min(r * 1.5, min(hs.x, hs.y)));
    float f = dot(n, lightDir);
    float ang = mix(pow(max(f, 0.0), falloff) + backFactor * pow(max(-f, 0.0), falloff), 1.0, plain);
    float crisp = 1.0 - smoothstep(rimWidth * 0.5, rimWidth * 1.5, inside);
    float soft = 1.0 - clamp(inside / glowWidth, 0.0, 1.0);
    float a = clamp(crisp + glow * soft * soft, 0.0, 1.0) * ang;
    return color * half(a);
}
"""

/** Lazily compiled shaders. A compile failure is remembered and the caller falls back. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object GlassShaders {
    private var lens: RuntimeShader? = null
    private var lensFailed = false
    private var specular: RuntimeShader? = null
    private var specularFailed = false

    /**
     * The lens shader (one instance, main thread only). A RenderEffect snapshots the uniforms
     * when it is created, so each element sets its uniforms right before building its effect.
     */
    fun lens(): RuntimeShader? {
        if (lensFailed) return null
        lens?.let { return it }
        return try {
            RuntimeShader(LENS_SHADER).also { lens = it }
        } catch (t: Throwable) {
            lensFailed = true
            null
        }
    }

    fun markLensFailed() {
        lensFailed = true
        lens = null
    }

    /**
     * The specular shader (one instance, main thread only). A drawing records the shader's
     * current uniforms, so each element sets all its uniforms right before drawing with it.
     */
    fun specular(): RuntimeShader? {
        if (specularFailed) return null
        specular?.let { return it }
        return try {
            RuntimeShader(SPECULAR_SHADER).also { specular = it }
        } catch (t: Throwable) {
            specularFailed = true
            null
        }
    }

    fun markSpecularFailed() {
        specularFailed = true
        specular = null
    }
}

/**
 * Intensity of the rim highlight at a point whose outward normal points at [normalDeg], for a
 * light at [lightDeg] (degrees, screen space, y down). Shared by the sweep-gradient fallback and
 * tests: lit arc `pow(cos, falloff)`, opposite arc scaled by [backFactor].
 */
internal fun specularIntensity(normalDeg: Float, lightDeg: Float, falloff: Float, backFactor: Float): Float {
    val f = cos((normalDeg - lightDeg) * PI.toFloat() / 180f)
    return max(f, 0f).pow(falloff) + backFactor * max(-f, 0f).pow(falloff)
}

/** Unit vector toward the light, screen space (y down). 225 degrees = upper left. */
internal fun lightVector(angleDeg: Float): Pair<Float, Float> {
    val rad = angleDeg * PI.toFloat() / 180f
    return cos(rad) to sin(rad)
}
