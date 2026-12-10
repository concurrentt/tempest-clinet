#version 330

#moj_import <minecraft:fog.glsl>

// Better Water: drawn just above the water's surface, after the game's own water. It adds what a shader pack
// would: moving ripples, the sky reflected in them (the actual Custom Sky scene - sunsets, auroras, stars...),
// stronger at low angles (fresnel), a bright sun glint and little sparkles.
//   vUV.x  time (s);  vUV.y  whole part: sky scene bits (see shader_sky.fsh) + ripples 0-7 (bits 10-12)
//          + range 24/32/48/64 (bits 13-14); fraction: sun angle
//   vColor r = scene turn, g = brightness / 2, b = clouds, a = reflection strength
//   vI     camera x/z modulo 256, in 1/64 blocks

in vec3 vPos;
in vec2 vUV;
in vec4 vColor;
flat in ivec2 vI;

out vec4 fragColor;

#moj_import <tempest:sky_common.glsl>
#moj_import <tempest:fx_noise.glsl>

float waveH(vec2 w, float t) {
    float h = 0.5 * pnoise(vec3(w.x * 0.5 + t * 0.30, t * 0.35, w.y * 0.5), 128.0);
    h += 0.25 * pnoise(vec3(w.x * 1.0 - t * 0.40, t * 0.50 + 7.0, w.y * 1.0 + t * 0.2), 256.0);
    h += 0.14 * pnoise(vec3(w.x * 2.0, t * 0.80 + 13.0, w.y * 2.0 - t * 0.5), 512.0);
    h += 0.07 * pnoise(vec3(w.x * 4.0 + t * 0.6, t * 1.1 + 29.0, w.y * 4.0), 1024.0);
    return h;
}

void main() {
    float t = vUV.x;
    int code = int(floor(vUV.y));
    float ripple = float((code >> 10) & 7) / 4.0;
    int ri = (code >> 13) & 3;
    float range = ri == 0 ? 24.0 : ri == 1 ? 32.0 : ri == 2 ? 48.0 : 64.0;
    vec2 w = fxWorld(vPos, vI);
    float dist = length(vPos);
    vec3 V = vPos / max(dist, 1e-4);

    float amp = ripple * 0.55 * exp(-dist * 0.03);
    float e = 0.05;
    float h0 = waveH(w, t), hx = waveH(w + vec2(e, 0.0), t), hz = waveH(w + vec2(0.0, e), t);
    vec3 N = normalize(vec3(-(hx - h0) / e * amp, 1.0, -(hz - h0) / e * amp));

    vec3 R = reflect(V, N);
    if (R.y < 0.03) R = normalize(vec3(R.x, 0.03, R.z));
    vec3 sky = tempestToneMap(tempestSky(R, vUV, vec4(vColor.rgb, 1.0)), t);

    float cosT = max(dot(-V, N), 0.0);
    float fres = 0.02 + 0.98 * pow(1.0 - cosT, 5.0);
    vec3 sun = sunDirFor(fract(vUV.y));
    float up = smoothstep(-0.05, 0.12, sun.y);
    float sd = max(dot(R, sun), 0.0);
    float spec = pow(sd, 900.0) * 9.0 * up;
    float glow = pow(sd, 40.0) * 0.35 * up;
    float sparkle = pow(sd, 18.0) * step(0.982, fxHash(vec3(floor(w * 20.0), floor(t * 5.0)))) * 2.5 * up;
    vec3 sunCol = mix(vec3(1.0, 0.62, 0.32), vec3(1.0, 0.96, 0.88), smoothstep(0.0, 0.35, sun.y));

    vec3 col = sky + sunCol * (spec + glow + sparkle);
    float a = clamp(0.10 + fres * 0.95, 0.0, 0.94);
    a = max(a, clamp(spec + sparkle, 0.0, 1.0));
    a *= vColor.a * smoothstep(range, range * 0.72, dist) * smoothstep(0.3, 1.2, dist);
    float fogV = total_fog_value(length(vPos), max(length(vPos.xz), abs(vPos.y)),
                                 FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
    a *= 1.0 - fogV * FogColor.a;
    fragColor = vec4(col, a);
}
