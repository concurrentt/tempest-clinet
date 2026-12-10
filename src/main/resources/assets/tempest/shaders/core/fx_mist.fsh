#version 330

#moj_import <minecraft:fog.glsl>

// Ground mist: a few flat layers a little above the ground, each a slowly drifting cloud of noise.
//   vUV.x time (s); vUV.y layer (0 lowest .. 1 highest);  vColor mist colour, a = density;  vI camera (see fx_noise)

in vec3 vPos;
in vec2 vUV;
in vec4 vColor;
flat in ivec2 vI;

out vec4 fragColor;

#moj_import <tempest:fx_noise.glsl>

void main() {
    float t = vUV.x, layer = vUV.y;
    vec2 w = fxWorld(vPos, vI);
    vec2 drift = vec2(t * 0.35, t * 0.12);
    float n = 0.55 * pnoise(vec3((w.x + drift.x) / 32.0, layer * 2.0 + t * 0.01, (w.y + drift.y) / 32.0), 8.0)
            + 0.30 * pnoise(vec3((w.x - drift.y) / 16.0, layer * 3.0 + t * 0.02 + 5.0, (w.y + drift.x) / 16.0), 16.0)
            + 0.15 * pnoise(vec3(w.x / 8.0, layer * 4.0 + t * 0.04 + 9.0, w.y / 8.0), 32.0);
    float dens = smoothstep(0.38, 0.78, n) * vColor.a;
    float dist = length(vPos);
    dens *= smoothstep(1.5, 9.0, dist) * smoothstep(80.0, 48.0, dist);
    dens *= mix(1.0, 0.55, layer);
    vec3 col = vColor.rgb * mix(0.92, 1.08, layer);
    float fogV = total_fog_value(dist, max(length(vPos.xz), abs(vPos.y)),
                                 FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
    col = mix(col, FogColor.rgb, fogV * FogColor.a);
    fragColor = vec4(col, dens);
}
