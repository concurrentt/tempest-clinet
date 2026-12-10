#version 330

// Snow and rain drawn as soft quads facing you.
//   vUV   0..1 across the quad;  vI.x 0 = snowflake (soft round glow), 1 = rain streak;  vColor colour + alpha

in vec3 vPos;
in vec2 vUV;
in vec4 vColor;
flat in ivec2 vI;

out vec4 fragColor;

void main() {
    vec2 q = vUV * 2.0 - 1.0;
    float a;
    if (vI.x == 0) {
        float r2 = dot(q, q);
        a = exp(-r2 * 5.0) * 0.55 + exp(-r2 * 22.0) * 0.9;
    } else {
        a = (1.0 - abs(q.x)) * smoothstep(-1.0, 0.5, q.y) * smoothstep(1.0, 0.75, q.y);
        a *= a;
    }
    float dist = length(vPos);
    a *= vColor.a * smoothstep(0.4, 1.5, dist);
    if (a < 0.004) discard;
    fragColor = vec4(vColor.rgb, a);
}
