#version 330

#moj_import <minecraft:fog.glsl>

// Ground mist: a few flat layers a little above the ground, each a slowly drifting cloud of noise.
// Kept light: two 2D noises per pixel (no 3D noise), three layers.
//   vUV.x time (s); vUV.y layer (0 lowest .. 1 highest);  vColor mist colour, a = density;  vI camera (see fx_noise)

in vec3 vPos;
in vec2 vUV;
in vec4 vColor;
flat in ivec2 vI;

out vec4 fragColor;

#moj_import <tempest:fx_noise.glsl>

void main() {
    float t = vUV.x, layer = vUV.y;
    float dist = length(vPos);
    float fade = smoothstep(1.5, 9.0, dist) * smoothstep(64.0, 40.0, dist);
    if (fade <= 0.0) discard;
    vec2 w = fxWorld(vPos, vI);
    vec2 drift = vec2(t * 0.35, t * 0.12);
    float seed = floor(layer * 2.0 + 0.5) * 7.0;
    float n = 0.65 * pnoise2d((w + drift) / 32.0, seed, 8.0).x
            + 0.35 * pnoise2d((w - drift.yx) / 8.0 + 0.5, seed + 3.0, 32.0).x;
    // a layer seen almost edge-on (you're standing in the mist) fades out, so it never shows as a hard line
    float edgeOn = smoothstep(0.005, 0.05, abs(vPos.y) / max(dist, 1e-3));
    float dens = smoothstep(0.36, 0.78, n) * vColor.a * fade * edgeOn * mix(1.0, 0.55, layer);
    vec3 col = vColor.rgb * mix(0.92, 1.08, layer);
    float fogV = total_fog_value(dist, max(length(vPos.xz), abs(vPos.y)),
                                 FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
    col = mix(col, FogColor.rgb, fogV * FogColor.a);
    fragColor = vec4(col, dens);
}
