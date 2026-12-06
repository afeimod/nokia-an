#extension GL_OES_EGL_image_external : require
precision highp float;
uniform samplerExternalOES uTexture;
uniform mat4 uTransform;
uniform vec2 uTextureSize;
uniform int uEffect;
varying highp vec2 vUv;
// Catmull-Rom cubic interpolation. Sixteen point samples rebuild an actual RGBA intermediate.
vec4 cubic(float t) {
    float t2 = t * t;
    float t3 = t2 * t;
    return vec4(-0.5 * t + t2 - 0.5 * t3,
        1.0 - 2.5 * t2 + 1.5 * t3,
        0.5 * t + 2.0 * t2 - 1.5 * t3,
        -0.5 * t2 + 0.5 * t3);
}
vec4 samplePixel(vec2 pixel) {
    vec2 uv = clamp((pixel + 0.5) / uTextureSize,
        0.5 / uTextureSize, vec2(1.0) - 0.5 / uTextureSize);
    return texture2D(uTexture, (uTransform * vec4(uv, 0.0, 1.0)).xy);
}
vec4 row(vec2 base, float y, vec4 weights) {
    return samplePixel(base + vec2(-1.0, y)) * weights.x
        + samplePixel(base + vec2(0.0, y)) * weights.y
        + samplePixel(base + vec2(1.0, y)) * weights.z
        + samplePixel(base + vec2(2.0, y)) * weights.w;
}
void main() {
    if (uEffect == 3) {
        // Pixel-art mode still uses a real enlarged FBO, without introducing interpolated edges.
        gl_FragColor = samplePixel(floor(vUv * uTextureSize));
        return;
    }
    vec2 pixel = vUv * uTextureSize - 0.5;
    vec2 base = floor(pixel);
    vec2 fraction = fract(pixel);
    vec4 wx = cubic(fraction.x);
    vec4 wy = cubic(fraction.y);
    vec4 c00 = samplePixel(base);
    vec4 c10 = samplePixel(base + vec2(1.0, 0.0));
    vec4 c01 = samplePixel(base + vec2(0.0, 1.0));
    vec4 c11 = samplePixel(base + vec2(1.0, 1.0));
    vec4 middle0 = samplePixel(base + vec2(-1.0, 0.0)) * wx.x
        + c00 * wx.y + c10 * wx.z + samplePixel(base + vec2(2.0, 0.0)) * wx.w;
    vec4 middle1 = samplePixel(base + vec2(-1.0, 1.0)) * wx.x
        + c01 * wx.y + c11 * wx.z + samplePixel(base + vec2(2.0, 1.0)) * wx.w;
    vec4 color = row(base, -1.0, wx) * wy.x + middle0 * wy.y
        + middle1 * wy.z + row(base, 2.0, wx) * wy.w;
    // Restrict ringing to the central four source pixels' range without adding more samples.
    vec4 lower = min(min(c00, c10), min(c01, c11));
    vec4 upper = max(max(c00, c10), max(c01, c11));
    color = clamp(color, lower, upper);
    // Surface pixels and Android window composition are premultiplied.
    color.a = clamp(color.a, 0.0, 1.0);
    color.rgb = clamp(color.rgb, vec3(0.0), vec3(color.a));
    gl_FragColor = color;
}
