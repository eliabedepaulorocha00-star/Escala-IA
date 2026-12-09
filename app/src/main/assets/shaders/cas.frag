#version 300 es
// CAS simplificado (nitidez adaptativa ao contraste) para o caminho GPU da fase 2.
precision mediump float;

uniform sampler2D uImage;
uniform float uSharpness; // 0..1

in vec2 vUv;
out vec4 fragColor;

void main() {
    ivec2 size = textureSize(uImage, 0);
    ivec2 p = clamp(ivec2(vUv * vec2(size)), ivec2(0), size - 1);
    vec4 center = texelFetch(uImage, p, 0);
    vec3 e = center.rgb;
    vec3 b = texelFetch(uImage, clamp(p + ivec2(0, -1), ivec2(0), size - 1), 0).rgb;
    vec3 d = texelFetch(uImage, clamp(p + ivec2(-1, 0), ivec2(0), size - 1), 0).rgb;
    vec3 f = texelFetch(uImage, clamp(p + ivec2(1, 0), ivec2(0), size - 1), 0).rgb;
    vec3 h = texelFetch(uImage, clamp(p + ivec2(0, 1), ivec2(0), size - 1), 0).rgb;

    vec3 mn = min(min(min(b, d), min(f, h)), e);
    vec3 mx = max(max(max(b, d), max(f, h)), e);
    vec3 amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, vec3(1e-4)), 0.0, 1.0));
    vec3 w = amp * (-1.0 / mix(8.0, 5.0, clamp(uSharpness, 0.0, 1.0)));
    vec3 color = ((b + d + f + h) * w + e) / (1.0 + 4.0 * w);

    fragColor = vec4(uSharpness > 0.0 ? clamp(color, 0.0, 1.0) : e, center.a);
}
