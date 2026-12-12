#version 330

#moj_import <minecraft:fog.glsl>

// Better Water: a layer laid just above the water's surface, after the game's own water. It gives the water a
// deeper, clearer colour (tinted by its biome), moving ripples, the sky reflected in them (stronger at low angles -
// fresnel), a sun glint and sparkles, and rings from raindrops when it rains. Cheap: the sky's light comes from the
// vertex shader, the ripples are 2-4 slope noises.
//   vUV.x  time (s);  vUV.y  whole part: sky scene bits (see shader_sky.fsh) + ripples 0-7 (bits 10-12)
//          + range 24/32/48/64 (bits 13-14); fraction: sun angle
//   vColor rgb = the biome's water colour, a = strength;  vRain 0..1
//   vI     camera x/z modulo 256, in 1/64 blocks

in vec3 vPos;
in vec2 vUV;
in vec4 vColor;
flat in ivec2 vI;
flat in vec3 vZen;
flat in vec3 vHorS;
flat in vec3 vHorA;
flat in vec3 vSun;
flat in float vSunVis;
flat in float vRain;
flat in float vFoam;
in float vAcross;

out vec4 fragColor;

#moj_import <tempest:fx_noise.glsl>

void main() {
    float t = vUV.x;
    int code = int(floor(vUV.y));
    float ripple = float((code >> 10) & 7) / 4.0;
    int ri = (code >> 13) & 3;
    float range = ri == 0 ? 24.0 : ri == 1 ? 32.0 : ri == 2 ? 48.0 : 64.0;
    vec2 w = fxWorld(vPos, vI);
    float dist = length(vPos);
    vec3 V = vPos / max(dist, 1e-4);

    // ripples: big slow swells + smaller faster chop, drifting different ways (periods match the 256-block wrap)
    vec3 n1 = pnoise2d(w * 0.5 + vec2(t * 0.22, t * 0.08), 1.0, 128.0);
    vec3 n2 = pnoise2d(w * 1.0 + vec2(-t * 0.33, t * 0.25), 2.0, 256.0);
    vec2 slope = n1.yz * 0.5 * 0.5 + n2.yz * 0.25 * 1.0;
    if (dist < 28.0) {
        vec3 n3 = pnoise2d(w * 2.0 + vec2(t * 0.5, -t * 0.4), 3.0, 512.0);
        vec3 n4 = pnoise2d(w * 4.0 + vec2(-t * 0.7, -t * 0.55), 4.0, 1024.0);
        slope += (n3.yz * 0.13 * 2.0 + n4.yz * 0.06 * 4.0) * smoothstep(28.0, 14.0, dist);
    }
    float amp = ripple * 0.32 * exp(-dist * 0.02);
    slope *= amp;

    // raindrops: each little cell gets a ring now and then, spreading out and fading (two layers, offset)
    if (vRain > 0.02 && dist < 18.0) {
        for (int k = 0; k < 2; k++) {
            vec2 g = w * 2.0 + float(k) * 0.5;
            vec2 cell = floor(g);
            vec2 wrapped = mod(cell, 512.0);                         // 256 blocks * 2: no jump when the camera wraps
            float h = fxHash(vec3(wrapped, float(k) * 7.0));
            float life = fract(t * (0.9 + 0.4 * h) + h * 13.0);
            if (h > vRain * 0.6) continue;                          // light rain: fewer drops
            vec2 ctr = cell + 0.25 + 0.5 * vec2(fxHash(vec3(wrapped, 3.0 + float(k))), fxHash(vec3(wrapped, 5.0 + float(k))));
            vec2 dv = g - ctr;
            float r = length(dv);
            float rad = life * 0.45;
            float ring = exp(-pow((r - rad) * 14.0, 2.0)) * (1.0 - life) * (1.0 - life);
            slope += (dv / max(r, 1e-3)) * ring * 1.2 * smoothstep(18.0, 6.0, dist);
        }
    }
    vec3 N = normalize(vec3(-slope.x, 1.0, -slope.y));

    // the sky in the ripples
    vec3 R = reflect(V, N);
    R.y = max(R.y, 0.0);
    vec2 rh = normalize(R.xz + 1e-4), sh = normalize(vSun.xz + 1e-4);
    float toward = dot(rh, sh) * 0.5 + 0.5;
    vec3 hor = mix(vHorA, vHorS, toward * toward);
    vec3 sky = mix(hor, vZen, smoothstep(0.0, 0.55, R.y));

    // the water itself: deep blue-green, lit by the sky, a little lighter on the swells
    float skyLum = dot(vZen, vec3(0.2126, 0.7152, 0.0722));
    vec3 tint = pow(vColor.rgb, vec3(2.2));
    vec3 deep = mix(vec3(0.010, 0.040, 0.065), tint * 0.11, 0.8);
    vec3 swell = mix(vec3(0.020, 0.085, 0.10), tint * 0.20, 0.8);
    vec3 body = mix(deep, swell, n1.x) * (skyLum * 2.6 + 0.015);

    float cosT = max(dot(-V, N), 0.0);
    float fres = 0.03 + 0.97 * pow(1.0 - cosT, 4.0);
    vec3 col = mix(body, sky, fres);

    // sun (or moon) glint and sparkles
    float sd = max(dot(R, vSun), 0.0);
    float peak = max(max(vHorS.r, vHorS.g), max(vHorS.b, 1e-4));
    vec3 sunCol = mix(vHorS / peak, vec3(1.0, 0.97, 0.9), smoothstep(0.05, 0.4, vSun.y));
    float spec = (pow(sd, 700.0) * 30.0 + pow(sd, 50.0) * 0.4) * vSunVis;
    vec2 sc = w * 24.0;
    float sparkle = pow(sd, 16.0) * step(0.985, fxHash(vec3(floor(sc), floor(t * 6.0)))) * smoothstep(0.3, 0.1, length(fract(sc) - 0.5))
                  * 3.0 * vSunVis * ripple * smoothstep(3.0, 8.0, dist);
    col += sunCol * (spec + sparkle);

    // shore foam strips: soft white foam hugging the shore, with lines washing in and out
    if (vFoam > 0.5) {
        float fn = pnoise2d(w * 3.0 + vec2(t * 0.25, -t * 0.18), 9.0, 768.0).x;
        float fn2 = pnoise2d(w * 7.0 - vec2(t * 0.4, t * 0.3), 11.0, 1792.0).x;
        float across = vAcross + (fn - 0.5) * 0.35;
        float edge = smoothstep(0.55, 0.0, across);
        float wash = smoothstep(0.12, 0.0, abs(fract(vAcross * 1.1 - t * 0.22 + fn * 0.4) - 0.5) - 0.36) * (1.0 - vAcross);
        float foam = clamp(edge * 0.85 + wash * 0.45, 0.0, 1.0) * smoothstep(0.25, 0.65, fn2 * 0.7 + fn * 0.5);
        foam *= smoothstep(26.0, 12.0, dist);
        if (foam < 0.01) discard;
        vec3 fc = vec3(0.9, 0.94, 0.96) * (skyLum * 2.8 + 0.02) + sunCol * vSunVis * 0.25;
        fc = max(fc, 0.0);
        fc = (fc * (2.51 * fc + 0.03)) / (fc * (2.43 * fc + 0.59) + 0.14);
        fc = pow(clamp(fc, 0.0, 1.0), vec3(1.0 / 2.2));
        float fa = foam * 0.8 * vColor.a;
        float fogF = total_fog_value(dist, max(length(vPos.xz), abs(vPos.y)),
                                     FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
        fragColor = vec4(fc, fa * (1.0 - fogF * FogColor.a));
        return;
    }

    // filmic tone map + gamma, the same as the sky
    col = max(col, 0.0);
    col = (col * (2.51 * col + 0.03)) / (col * (2.43 * col + 0.59) + 0.14);
    col = pow(clamp(col, 0.0, 1.0), vec3(1.0 / 2.2));

    float a = mix(0.55, 0.93, fres);
    a = max(a, clamp(spec + sparkle, 0.0, 1.0));
    a *= vColor.a * smoothstep(range, range * 0.72, dist) * smoothstep(0.3, 1.2, dist);
    float fogV = total_fog_value(dist, max(length(vPos.xz), abs(vPos.y)),
                                 FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
    a *= 1.0 - fogV * FogColor.a;
    fragColor = vec4(col, a);
}
