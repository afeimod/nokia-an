attribute vec2 aPosition;
attribute vec2 aUv;
uniform float uFlipY;
varying mediump vec2 vUv;
void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vUv = vec2(aUv.x, mix(aUv.y, 1.0 - aUv.y, uFlipY));
}
