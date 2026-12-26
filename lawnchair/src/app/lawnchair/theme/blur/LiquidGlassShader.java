package app.lawnchair.theme.blur;

import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

/**
 * AGSL {@link RuntimeShader} for Liquid Glass edge refraction, chromatic dispersion,
 * vibrancy boost, and Fresnel rim lighting on Android 13+ (API 33+).
 *
 * Kept in its own API 33 class so ART on API 26–32 never attempts to resolve
 * {@link RuntimeShader}.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
final class LiquidGlassShader {
    private static final String TAG = "LiquidGlassShader";

    private static final String AGSL = ""
            + "uniform shader content;\n"
            + "uniform float2 size;\n"
            + "uniform float4 radii;\n"
            + "uniform float refractionPx;\n"
            + "uniform float edgeWidthPx;\n"
            + "uniform float dispersion;\n"
            + "uniform float saturation;\n"
            + "\n"
            + "float sdRoundRect(float2 p, float2 halfSize, float4 r) {\n"
            + "    float2 rr = (p.x > 0.0) ? float2(r.y, r.z) : float2(r.x, r.w);\n"
            + "    float rad = (p.y > 0.0) ? rr.y : rr.x;\n"
            + "    float2 q = abs(p) - halfSize + rad;\n"
            + "    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - rad;\n"
            + "}\n"
            + "\n"
            + "half4 main(float2 fragCoord) {\n"
            + "    float2 halfSize = max(size * 0.5, float2(1.0));\n"
            + "    float2 p = fragCoord - halfSize;\n"
            + "    float maxR = min(halfSize.x, halfSize.y);\n"
            + "    float4 r = min(radii, float4(maxR));\n"
            + "\n"
            + "    float dist = sdRoundRect(p, halfSize, r);\n"
            + "    float inset = max(-dist, 0.0);\n"
            + "    float ew = max(edgeWidthPx, 1.0);\n"
            + "    float edgeFactor = 1.0 - smoothstep(0.0, ew, inset);\n"
            + "\n"
            + "    float eps = 1.0;\n"
            + "    float gx = sdRoundRect(p + float2(eps, 0.0), halfSize, r)\n"
            + "             - sdRoundRect(p - float2(eps, 0.0), halfSize, r);\n"
            + "    float gy = sdRoundRect(p + float2(0.0, eps), halfSize, r)\n"
            + "             - sdRoundRect(p - float2(0.0, eps), halfSize, r);\n"
            + "    float2 grad = float2(gx, gy);\n"
            + "    float gradLen = length(grad);\n"
            + "    float2 normal = (gradLen > 0.0001) ? (grad / gradLen) : float2(0.0, -1.0);\n"
            + "\n"
            + "    float bend = edgeFactor * edgeFactor * refractionPx;\n"
            + "    float2 baseOffset = -normal * bend;\n"
            + "    float dispScale = dispersion * 0.38;\n"
            + "\n"
            + "    float2 uvR = clamp(fragCoord + baseOffset * (1.0 + dispScale), float2(0.0), size);\n"
            + "    float2 uvG = clamp(fragCoord + baseOffset, float2(0.0), size);\n"
            + "    float2 uvB = clamp(fragCoord + baseOffset * (1.0 - dispScale), float2(0.0), size);\n"
            + "\n"
            + "    half4 sR = content.eval(uvR);\n"
            + "    half4 sG = content.eval(uvG);\n"
            + "    half4 sB = content.eval(uvB);\n"
            + "    half alpha = max(sG.a, max(sR.a, sB.a));\n"
            + "    if (alpha <= 0.001) {\n"
            + "        return half4(0.0);\n"
            + "    }\n"
            + "    half3 unpremul = half3(\n"
            + "        sR.r / max(sR.a, 0.001),\n"
            + "        sG.g / max(sG.a, 0.001),\n"
            + "        sB.b / max(sB.a, 0.001)\n"
            + "    );\n"
            + "\n"
            + "    half luma = dot(unpremul, half3(0.2126, 0.7152, 0.0722));\n"
            + "    half3 boosted = clamp(mix(half3(luma), unpremul, half(saturation)), half3(0.0), half3(1.0));\n"
            + "\n"
            + "    float2 lightDir1 = normalize(float2(-0.7, -0.7));\n"
            + "    float2 lightDir2 = normalize(float2(0.7, 0.7));\n"
            + "    float spec1 = pow(max(dot(normal, lightDir1), 0.0), 2.4);\n"
            + "    float spec2 = pow(max(dot(normal, lightDir2), 0.0), 3.0) * 0.65;\n"
            + "    float rimThin = 1.0 - smoothstep(0.0, max(ew * 0.25, 2.0), inset);\n"
            + "    float rimGlow = edgeFactor * edgeFactor * 0.16 + rimThin * (0.14 + 0.55 * (spec1 + spec2));\n"
            + "    float gloss = (1.0 - smoothstep(0.0, max(size.y * 0.42, 1.0), fragCoord.y)) * 0.09;\n"
            + "\n"
            + "    half3 outRgb = clamp(boosted + half3(rimGlow + gloss), half3(0.0), half3(1.0)) * alpha;\n"
            + "    return half4(outRgb, alpha);\n"
            + "}\n";

    @Nullable private RuntimeShader mShader;
    @Nullable private RenderEffect mCachedEffect;
    private boolean mFailed;

    private float mLastW = -1f;
    private float mLastH = -1f;
    private float mLastR0 = -1f;
    private float mLastR1 = -1f;
    private float mLastR2 = -1f;
    private float mLastR3 = -1f;

    /**
     * Returns a cached {@link RenderEffect} configured for the current tile size and corner
     * radii (TL, TR, BR, BL), or {@code null} if AGSL compilation failed on this device.
     */
    @Nullable
    RenderEffect getEffect(float width, float height, float[] radii, float density) {
        if (mFailed || width <= 1f || height <= 1f) return null;
        float r0 = radii[0];
        float r1 = radii[2];
        float r2 = radii[4];
        float r3 = radii[6];
        if (mCachedEffect != null
                && mLastW == width && mLastH == height
                && mLastR0 == r0 && mLastR1 == r1 && mLastR2 == r2 && mLastR3 == r3) {
            return mCachedEffect;
        }
        try {
            if (mShader == null) {
                mShader = new RuntimeShader(AGSL);
            }
            float minDim = Math.min(width, height);
            float refractionPx = Math.min(14f * density, minDim * 0.22f);
            float edgeWidthPx = Math.min(20f * density, minDim * 0.36f);
            mShader.setFloatUniform("size", width, height);
            mShader.setFloatUniform("radii", r0, r1, r2, r3);
            mShader.setFloatUniform("refractionPx", refractionPx);
            mShader.setFloatUniform("edgeWidthPx", edgeWidthPx);
            mShader.setFloatUniform("dispersion", 0.45f);
            mShader.setFloatUniform("saturation", 1.28f);
            mCachedEffect = RenderEffect.createRuntimeShaderEffect(mShader, "content");
            mLastW = width;
            mLastH = height;
            mLastR0 = r0;
            mLastR1 = r1;
            mLastR2 = r2;
            mLastR3 = r3;
            return mCachedEffect;
        } catch (Throwable t) {
            Log.w(TAG, "AGSL Liquid Glass shader unavailable", t);
            mFailed = true;
            mShader = null;
            mCachedEffect = null;
            return null;
        }
    }
}
