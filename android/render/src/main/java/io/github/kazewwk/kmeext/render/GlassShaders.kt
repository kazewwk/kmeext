/*
 * Rounded-rectangle SDF and spectral sampling adapted from WeChat-LiquidGlass
 * LiquidGlassPanel.java and DropletPanel.java. Lens originally from Kyant0
 * AndroidLiquidGlass (Apache License, Version 2.0).
 * See docs/research/licenses/Apache-2.0.txt for the Apache license.
 * Kmeext centers quadrant selection and accounts for capture padding and scale.
 *
 * MIT License
 *
 * Copyright (c) 2026 liuran001
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package io.github.kazewwk.kmeext.render

internal const val GLASS_LENS = """
uniform shader content;
uniform float2 size;
uniform float2 pad;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float dispersion;

float radiusAt(float2 centered, float4 radii) {
    if (centered.x >= 0.0) return centered.y <= 0.0 ? radii.y : radii.z;
    return centered.y <= 0.0 ? radii.x : radii.w;
}

float sdRoundedRect(float2 centered, float2 halfSize, float radius) {
    float2 corner = abs(centered) - (halfSize - float2(radius));
    return length(max(corner, 0.0)) + min(max(corner.x, corner.y), 0.0) - radius;
}

float2 gradRoundedRect(float2 centered, float2 halfSize, float radius) {
    float2 corner = abs(centered) - (halfSize - float2(radius));
    float2 positive = max(corner, 0.0);
    if (dot(positive, positive) > 0.000001) return sign(centered) * normalize(positive);
    float x = step(corner.y, corner.x);
    return sign(centered) * float2(x, 1.0 - x);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centered = coord - pad - halfSize;
    float radius = radiusAt(centered, cornerRadii);
    float sd = sdRoundedRect(centered, halfSize, radius);
    if (-sd >= refractionHeight) return content.eval(coord);
    float curve = clamp(1.0 + sd / refractionHeight, 0.0, 1.0);
    float d = -(1.0 - sqrt(max(0.0, 1.0 - curve * curve))) * refractionHeight;
    float2 bend = d * gradRoundedRect(centered, halfSize, min(radius * 1.5, min(halfSize.x, halfSize.y)));
    float2 refracted = coord + bend;
    if (dispersion <= 0.0) return content.eval(refracted);
    float2 split = bend * dispersion * centered.x * centered.y / (halfSize.x * halfSize.y);
    half4 r = content.eval(refracted + split);
    half4 o = content.eval(refracted + split * (2.0 / 3.0));
    half4 y = content.eval(refracted + split * (1.0 / 3.0));
    half4 g = content.eval(refracted);
    half4 c = content.eval(refracted - split * (1.0 / 3.0));
    half4 b = content.eval(refracted - split * (2.0 / 3.0));
    half4 v = content.eval(refracted - split);
    return half4((2.0 * (r.r + o.r + y.r) + v.r) / 7.0,
                 (o.g + 2.0 * (y.g + g.g + c.g)) / 7.0,
                 (c.b + b.b + v.b) / 3.0,
                 (r.a + o.a + y.a + g.a + c.a + b.a + v.a) / 7.0);
}
"""
