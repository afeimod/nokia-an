precision highp float;
uniform sampler2D uTexture;
uniform vec2 uSourceSize;
uniform vec2 uTextureSize;
uniform int uEffect;
varying highp vec2 vUv;
void main() {
    vec4 color = texture2D(uTexture, vUv);
    if (uEffect == 1) {
        vec2 pixel = 1.0 / uTextureSize;
        vec4 neighbors = texture2D(uTexture, vUv + vec2(pixel.x, 0.0))
            + texture2D(uTexture, vUv - vec2(pixel.x, 0.0))
            + texture2D(uTexture, vUv + vec2(0.0, pixel.y))
            + texture2D(uTexture, vUv - vec2(0.0, pixel.y));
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
    gl_FragColor = color;
}
