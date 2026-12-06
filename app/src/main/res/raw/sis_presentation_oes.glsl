#extension GL_OES_EGL_image_external : require
#define FULL_FILTERS 1
precision mediump float;
uniform samplerExternalOES uTexture;
uniform mat4 uTransform;
uniform vec2 uSourceSize;
uniform vec2 uTextureSize;
uniform int uEffect;
varying mediump vec2 vUv;
vec4 sampleSource(vec2 uv) {
    // Clamp in producer space, then apply the complete SurfaceTexture crop/rotation/flip matrix.
    vec2 halfTexel = 0.5 / uTextureSize;
    uv = clamp(uv, halfTexel, vec2(1.0) - halfTexel);
    return texture2D(uTexture, (uTransform * vec4(uv, 0.0, 1.0)).xy);
}
void main() {
    vec4 color = sampleSource(vUv);
#if FULL_FILTERS
    if (uEffect == 1) {
        vec2 pixel = 1.0 / uTextureSize;
        vec4 neighbors = sampleSource(vUv + vec2(pixel.x, 0.0))
            + sampleSource(vUv - vec2(pixel.x, 0.0))
            + sampleSource(vUv + vec2(0.0, pixel.y))
            + sampleSource(vUv - vec2(0.0, pixel.y));
        color.rgb = clamp(color.rgb * 1.6 - neighbors.rgb * 0.15,
            vec3(0.0), vec3(color.a));
    } else if (uEffect == 2) {
        float scanline = 0.88 + 0.12 * cos(vUv.y * uSourceSize.y * 3.14159265);
        float triad = mod(floor(gl_FragCoord.x), 3.0);
        vec3 mask = vec3(0.94);
        if (triad < 1.0) mask.r = 1.0;
        else if (triad < 2.0) mask.g = 1.0;
        else mask.b = 1.0;
        color.rgb *= scanline * mask;
    }
#endif
    gl_FragColor = color;
}
