#version 330

// Target ring: a glowing band (or the wall rising from it, or an orbiting trail), drawn additively so it glows.
//   vUV.x 0..1 around the ring (or along a trail: 0 head .. 1 tail);  vUV.y 0..1 across the band / up the wall
//   vI.x  bits 0-1: 0 band, 1 wall, 2 trail;  bit 4: rainbow;  vI.y time in 1/100 s (wraps)
//   vColor colour, a = strength

in vec3 vPos;
in vec2 vUV;
in vec4 vColor;
flat in ivec2 vI;

out vec4 fragColor;

vec3 hue(float h) {
    vec3 k = abs(fract(vec3(h) + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0;
    return clamp(k, 0.0, 1.0);
}

void main() {
    float t = float(vI.y) * 0.01;
    int kind = vI.x & 3;
    bool rainbow = (vI.x & 16) != 0;
    float u = vUV.x, v = vUV.y;
    vec3 col = rainbow ? hue(u + t * 0.15) * 1.1 + 0.1 : vColor.rgb;
    float a;
    if (kind == 0) {
        float across = (v - 0.5) * 2.0;
        float core = exp(-across * across * 10.0);
        float soft = exp(-across * across * 2.2) * 0.45;
        float runner = pow(0.5 + 0.5 * sin(u * 6.2831853 * 2.0 - t * 3.5), 10.0);   // two bright spots chasing round
        float ticks = 0.75 + 0.25 * sin(u * 6.2831853 * 24.0 + t * 2.0);
        a = (core * (0.85 + 1.4 * runner) * ticks + soft);
        col = mix(col, vec3(1.0), core * runner * 0.5);
    } else if (kind == 1) {
        float fade = pow(1.0 - v, 2.2);
        float stripes = 0.7 + 0.3 * sin(u * 6.2831853 * 18.0 - t * 2.5 + v * 4.0);
        a = fade * stripes * 0.42;
    } else {
        float tail = pow(1.0 - u, 1.6);
        float across = (v - 0.5) * 2.0;
        a = tail * exp(-across * across * 6.0) * 1.3;
        col = mix(col, vec3(1.0), pow(1.0 - u, 8.0) * 0.6);
    }
    fragColor = vec4(col * a * vColor.a, a * vColor.a);
}
