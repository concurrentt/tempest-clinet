#version 330

// Tempest Custom Sky - every scene is drawn here, per pixel, on the GPU (no textures).
// Inputs come from the vertex shader (shader_sky.vsh); the settings ride along on every vertex:
//   vDir      direction from the camera (world axes)
//   vParams.x time in seconds (already scaled by Animation Speed)
//   vParams.y whole part: scene id (bits 0-5), shooting stars on (bit 6), star amount 0-7 (bits 7-9);
//             fraction: the sun's angle (0..1 of a day, like the game's)
//   vExtra    r = scene turn (0..1 = 360 deg), g = brightness / 2, b = cloud amount, a = visibility

in vec3 vDir;
in vec2 vParams;
in vec4 vExtra;

out vec4 fragColor;

const float PI = 3.14159265;
const float TAU = 6.2831853;

// ------------------------------------------------------------------ hashing and noise
float hash13(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.zyx + 31.32);
    return fract((p.x + p.y) * p.z);
}

vec3 hash33(vec3 p) {
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.xxy + p.yxx) * p.zyx);
}

float noise(vec3 x) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash13(i), b = hash13(i + vec3(1, 0, 0)), c = hash13(i + vec3(0, 1, 0)), d = hash13(i + vec3(1, 1, 0));
    float e = hash13(i + vec3(0, 0, 1)), g = hash13(i + vec3(1, 0, 1)), h = hash13(i + vec3(0, 1, 1)), k = hash13(i + vec3(1, 1, 1));
    return mix(mix(mix(a, b, f.x), mix(c, d, f.x), f.y), mix(mix(e, g, f.x), mix(h, k, f.x), f.y), f.z);
}

float fbm(vec3 p, int oct) {
    float s = 0.0, a = 0.5;
    for (int i = 0; i < 6; i++) {
        if (i >= oct) break;
        s += a * noise(p);
        p = p * 2.02 + vec3(1.7, 9.2, 3.1);
        a *= 0.5;
    }
    return s;
}

vec3 rotY(vec3 d, float a) {
    float c = cos(a), s = sin(a);
    return vec3(c * d.x + s * d.z, d.y, -s * d.x + c * d.z);
}

vec3 rotAxis(vec3 v, vec3 k, float a) {
    float c = cos(a), s = sin(a);
    return v * c + cross(k, v) * s + k * dot(k, v) * (1.0 - c);
}

// A direction from azimuth (0 = north, 90 = east) and elevation, in degrees.
vec3 dirOf(float az, float el) {
    float a = radians(az), e = radians(el);
    return vec3(sin(a) * cos(e), sin(e), -cos(a) * cos(e));
}

// ------------------------------------------------------------------ stars
// One layer: the sky is cut into cells; some cells hold a star at a random spot. The star never gets smaller
// than about a pixel (so it doesn't shimmer away) and keeps the same brightness when it's widened.
vec3 starLayer(vec3 d, float scale, float keep, float size, float t, float gain) {
    vec3 p = d * scale;
    vec3 c = floor(p);
    vec3 h = hash33(c);
    if (h.x > keep) return vec3(0.0);
    vec3 sp = c + 0.2 + 0.6 * hash33(c + 17.3);
    float px = length(fwidth(p)) * 0.7;
    float r = max(size, px);
    float dist = length(p - sp);
    float b = clamp(1.0 - dist / r, 0.0, 1.0);
    b = b * b * (size * size) / (r * r);
    float tw = 0.7 + 0.3 * sin(t * (1.3 + 3.5 * h.y) + h.z * 60.0);
    vec3 col = mix(vec3(0.62, 0.74, 1.0), vec3(1.0, 0.82, 0.62), h.y);
    col = mix(col, vec3(1.0), 0.45);
    return col * b * tw * gain * (0.4 + 1.4 * h.z * h.z);
}

vec3 stars(vec3 d, float t, float amount) {
    if (amount <= 0.0) return vec3(0.0);
    vec3 s = starLayer(d, 80.0, 0.08 * amount, 0.17, t, 5.0);
    s += starLayer(d, 170.0, 0.22 * amount, 0.14, t, 2.6);
    s += starLayer(d, 380.0, 0.40 * amount, 0.11, t, 1.5);
    return s;
}

// ------------------------------------------------------------------ space things
// A band of the galaxy around a great circle, with dust lanes down the middle and a warm centre.
vec3 milkyWay(vec3 d, float t, float amount) {
    vec3 n = normalize(vec3(0.35, 0.62, 0.70));
    vec3 core = normalize(cross(n, vec3(0.0, 1.0, 0.0)));
    float b = dot(d, n) + (fbm(d * 3.0 + 5.0, 3) - 0.5) * 0.12;
    float band = exp(-b * b * 40.0);
    if (band < 0.003) return vec3(0.0);
    float cloud = fbm(d * 6.0, 5);
    float fine = fbm(d * 22.0 + 3.0, 4);
    float dust = smoothstep(0.45, 0.66, fbm(d * 9.0 + 11.0, 5)) * exp(-b * b * 160.0);
    float centre = pow(max(dot(d, core), 0.0), 4.0);
    vec3 col = mix(vec3(0.55, 0.62, 0.95), vec3(1.0, 0.82, 0.6), centre);
    col = mix(col, vec3(0.95, 0.45, 0.6), smoothstep(0.62, 0.8, fbm(d * 11.0 + 7.0, 4)) * 0.6);   // pink gas
    float lum = band * (0.2 + 1.1 * cloud * cloud * cloud + 0.35 * fine * fine) * (0.5 + 1.4 * centre);
    lum *= 1.0 - 0.9 * dust;
    vec3 dense = starLayer(d, 520.0, 0.55 * band, 0.12, t, 1.2) + starLayer(d, 260.0, 0.3 * band, 0.13, t, 1.6);
    return (col * lum * 0.45 + dense * (1.0 - dust)) * amount;
}

// Glowing gas: noise pushed around by more noise, coloured by how it was pushed.
vec3 nebula(vec3 d, float t, vec3 c1, vec3 c2, vec3 c3, float scale, float gain) {
    vec3 q = d * scale + vec3(0.0, t * 0.004, t * 0.002);
    vec3 w = vec3(fbm(q, 4), fbm(q + vec3(5.2, 1.3, 2.8), 4), fbm(q + vec3(1.7, 9.2, 4.1), 4));
    float f = fbm(q + 2.6 * w, 5);
    float dens = smoothstep(0.38, 0.9, f);
    vec3 col = mix(c1, c2, clamp(w.x * 1.6 - 0.3, 0.0, 1.0));
    col = mix(col, c3, clamp(w.y * w.y * 1.8, 0.0, 1.0));
    float glow = smoothstep(0.55, 1.0, f);
    return (col * dens * dens * 1.3 + col * glow * glow * 1.6) * gain;
}

// Curtains of light: the view ray crosses a stack of layers high up; on each layer, wavy ribbons glow,
// green low down and pink / violet higher up, with fine vertical rays.
vec3 aurora(vec3 d, float t, float strength) {
    if (d.y < 0.015) return vec3(0.0);
    vec3 acc = vec3(0.0);
    const int N = 22;
    for (int i = 0; i < N; i++) {
        float fi = float(i);
        float h = 1.0 + fi * 0.055;
        float dist = h / d.y;
        if (dist > 40.0) break;
        vec2 p = d.xz * dist;
        float warp = fbm(vec3(p * 0.12, t * 0.035), 3);
        float line1 = p.y + 1.6 + sin(p.x * 0.55 + t * 0.09) * 0.7 + (warp - 0.5) * 2.2;
        float line2 = p.y + 3.2 + sin(p.x * 0.4 - t * 0.07 + 2.0) * 0.9 + (warp - 0.5) * 2.6;
        float line3 = p.y - 0.4 + sin(p.x * 0.7 + t * 0.05 + 4.0) * 0.5 + (warp - 0.5) * 1.6;
        float rib = exp(-abs(line1) * 3.2) + 0.8 * exp(-abs(line2) * 2.6) + 0.45 * exp(-abs(line3) * 3.5);
        float rays = 0.45 + 0.55 * noise(vec3(p.x * 6.0 + warp * 4.0, fi * 0.12, t * 0.25));
        float k = fi / float(N);
        vec3 col = mix(vec3(0.15, 1.0, 0.55), vec3(0.25, 0.75, 1.0), smoothstep(0.15, 0.55, k));
        col = mix(col, vec3(0.85, 0.3, 1.0), smoothstep(0.5, 1.0, k));
        float fade = exp(-fi * 0.075) * smoothstep(14.0, 4.0, dist);
        acc += col * rib * rays * fade;
    }
    return acc * 0.22 * strength * smoothstep(0.03, 0.2, d.y);
}

// Meteors: a few slots, each fires now and then from a random spot, leaving a fading streak.
vec3 meteors(vec3 d, float t) {
    vec3 acc = vec3(0.0);
    for (int k = 0; k < 3; k++) {
        float fk = float(k);
        float period = 5.5 + fk * 2.3;
        float tt = t + fk * 3.7;
        float cycle = floor(tt / period);
        float ph = fract(tt / period);
        float life = 0.16;
        if (ph > life) continue;
        vec3 r = hash33(vec3(cycle, fk, 7.0));
        vec3 S = dirOf(r.x * 360.0, 30.0 + r.y * 45.0);
        vec3 T = normalize(cross(S, normalize(vec3(r.z - 0.5, -1.0, r.x - 0.5))));
        float L = 0.55;
        float head = ph / life * L;
        vec3 v = d - S;
        float along = dot(v, T);
        float perp = length(v - T * along - S * dot(v, S));
        float tail = 0.22;
        if (along > head || along < head - tail) continue;
        float w = 0.0022 + length(fwidth(d)) * 0.6;
        float s = smoothstep(w, 0.0, perp) * pow((along - (head - tail)) / tail, 2.0);
        float fade = smoothstep(life, life * 0.6, ph) * smoothstep(0.0, 0.02, ph);
        acc += vec3(1.0, 0.95, 0.85) * s * fade * 2.5;
    }
    return acc;
}

// ------------------------------------------------------------------ sun, moon, clouds, sky colour
vec3 sunDirFor(float angle) {
    float a = angle * TAU;
    return normalize(vec3(-sin(a), cos(a), 0.12));
}

vec3 moonDisc(vec3 d, vec3 m, float radius, vec3 tint, float t) {
    float cs = dot(d, m);
    float ang = acos(clamp(cs, -1.0, 1.0));
    float edge = max(length(fwidth(d)), 0.0006);
    float disc = smoothstep(radius + edge, radius - edge, ang);
    vec3 col = vec3(0.0);
    if (disc > 0.0) {
        vec3 u = normalize(cross(m, vec3(0.0, 1.0, 0.001)));
        vec3 v = cross(u, m);
        vec2 q = vec2(dot(d, u), dot(d, v)) / radius;
        float maria = fbm(vec3(q * 2.2, 3.0), 4);
        float craters = fbm(vec3(q * 7.0, 9.0), 3);
        float shade = 0.75 + 0.25 * sqrt(max(0.0, 1.0 - dot(q, q)));
        col = tint * (0.55 + 0.45 * smoothstep(0.62, 0.35, maria)) * (0.85 + 0.3 * craters) * shade * disc;
    }
    float halo = exp(-max(ang - radius, 0.0) * 18.0) * 0.25 + exp(-max(ang - radius, 0.0) * 4.0) * 0.08;
    return col * 1.4 + tint * halo;
}

// Soft clouds on a layer above, lit by the sun (orange when it's low).
vec4 clouds(vec3 d, vec3 sun, float t, float cover, vec3 lit, vec3 shade) {
    if (d.y < 0.01) return vec4(0.0);
    float dist = 1.0 / (d.y + 0.05);
    vec2 p = d.xz * dist * 1.6 + vec2(t * 0.012, t * 0.004);
    float base = fbm(vec3(p, t * 0.006), 5);
    float c = smoothstep(1.0 - cover, 1.0 - cover + 0.32, base);
    if (c <= 0.0) return vec4(0.0);
    float thick = fbm(vec3(p * 1.8 + 4.0, t * 0.01), 4);
    float toward = pow(max(dot(d, sun), 0.0), 6.0);
    vec3 col = mix(shade, lit, clamp(0.35 + 0.65 * (1.0 - thick) + toward * 0.6, 0.0, 1.0));
    col += lit * toward * 0.5 * (1.0 - c);                     // bright, thin edges towards the sun
    float a = c * smoothstep(0.01, 0.18, d.y);
    return vec4(col, a);
}

// The normal sky through the day: blue, golden at sunset, deep blue at night. Returns colour, and puts how
// much it's day in `day`.
vec3 daySky(vec3 d, vec3 sun, out float day) {
    float sunH = sun.y;
    day = smoothstep(-0.16, 0.14, sunH);
    float y = max(d.y, 0.0);
    vec3 zen = vec3(0.13, 0.33, 0.78), hor = vec3(0.62, 0.78, 0.96);
    vec3 col = mix(hor, zen, pow(y, 0.5));
    // sunset: warm band along the horizon, strongest towards the sun
    float sunset = smoothstep(0.42, 0.0, sunH) * smoothstep(-0.32, -0.02, sunH);
    vec3 hd = normalize(vec3(d.x, 0.0, d.z) + 1e-5);
    vec3 hs = normalize(vec3(sun.x, 0.0, sun.z) + 1e-5);
    float toward = pow(max(dot(hd, hs), 0.0), 2.0);
    vec3 warm = mix(vec3(1.0, 0.52, 0.22), vec3(0.85, 0.38, 0.55), smoothstep(0.0, 0.35, y));
    col = mix(col, warm, sunset * (1.0 - smoothstep(0.0, 0.55, y)) * (0.35 + 0.65 * toward));
    // night: deep blue
    vec3 night = mix(vec3(0.035, 0.05, 0.11), vec3(0.008, 0.012, 0.035), pow(y, 0.6));
    col = mix(night, col, day);
    // sun glow and disc
    float cs = dot(d, sun);
    float glow = pow(max(cs, 0.0), 8.0) * 0.18 + pow(max(cs, 0.0), 90.0) * 0.5;
    vec3 sunCol = mix(vec3(1.0, 0.95, 0.85), vec3(1.0, 0.55, 0.25), sunset);
    col += sunCol * glow * smoothstep(-0.25, 0.05, sunH);
    float edge = max(length(fwidth(d)), 0.0005);
    float disc = smoothstep(0.0275 + edge, 0.0275 - edge, acos(clamp(cs, -1.0, 1.0)));
    col += sunCol * disc * 5.0 * smoothstep(-0.05, 0.02, sunH);
    return col;
}

// ------------------------------------------------------------------ scenes
const int DYNAMIC = 0, CLEAR_DAY = 1, SUNSET = 2, DEEP_SPACE = 3, AURORA = 4, GALAXY = 5,
          NEBULA = 6, BLACK_HOLE = 7, BLOOD_MOON = 8, SYNTHWAVE = 9;

vec3 spaceBase(vec3 d, vec3 top, vec3 hor) {
    float y = d.y;
    return mix(hor, top, smoothstep(-0.05, 0.6, y));
}

vec3 galaxyDisk(vec3 d, float t) {
    vec3 C = dirOf(200.0, 38.0);
    vec3 n = normalize(C + vec3(0.0, 0.0, 0.0) + vec3(0.25, 0.9, 0.3));       // the disk's axis
    vec3 u = normalize(cross(n, C)), v = normalize(cross(C, u));
    vec2 q = vec2(dot(d, u), dot(d, v)) / 0.33;
    q.y /= 0.45;                                                                 // seen at an angle
    float r = length(q);
    if (dot(d, C) < 0.0 || r > 3.0) return vec3(0.0);
    float th = atan(q.y, q.x);
    float arms = 0.5 + 0.5 * cos(2.0 * (th - log(r + 0.05) * 2.6 - t * 0.01));
    float dust = fbm(vec3(q * 3.5, 2.0), 4);
    float core = exp(-r * 6.0) * 2.2 + exp(-r * 2.0) * 0.4;
    float disk = exp(-r * 2.0) * (0.25 + 0.95 * pow(arms, 3.0)) * (0.6 + 0.6 * dust);
    vec3 col = vec3(1.0, 0.86, 0.66) * core + mix(vec3(0.55, 0.65, 1.0), vec3(0.95, 0.6, 0.85), dust) * disk;
    float lanes = smoothstep(0.55, 0.75, fbm(vec3(q * 6.0, 5.0), 4)) * pow(arms, 2.0) * exp(-r * 1.2);
    return col * (1.0 - 0.6 * lanes) * smoothstep(3.0, 1.2, r);
}

vec3 blackHole(vec3 d, float t, float starAmt) {
    vec3 C = dirOf(180.0, 28.0);
    float rs = 0.11;
    float cs = clamp(dot(d, C), -1.0, 1.0);
    float r = acos(cs);
    // bend the light around it: the background is looked up along a deflected direction
    vec3 axis = cross(C, d);
    float al = length(axis);
    vec3 dl = d;
    if (al > 1e-5 && r < 1.2) dl = normalize(rotAxis(d, axis / al, rs * rs * 2.4 / max(r, rs * 0.9)));
    vec3 bg = stars(dl, t, starAmt) + nebula(dl, t, vec3(0.08, 0.04, 0.25), vec3(0.45, 0.12, 0.35), vec3(0.1, 0.3, 0.6), 1.8, 0.45);
    bg += vec3(0.01, 0.008, 0.02);
    // the disk around it, flattened (seen almost edge-on), spinning; the near side is brighter (moving at you)
    vec3 u = normalize(cross(C, vec3(0.0, 1.0, 0.0)));
    vec3 v = cross(u, C);
    vec2 q = vec2(dot(d, u), dot(d, v)) / rs;
    float tilt = 0.24;
    float rho = length(vec2(q.x, q.y / tilt));
    float phi = atan(q.y / tilt, q.x);
    float swirl = fbm(vec3(cos(phi - t * 0.35) * 3.0, sin(phi - t * 0.35) * 3.0, rho * 2.5), 4);
    float diskMask = smoothstep(1.35, 1.7, rho) * smoothstep(4.6, 3.2, rho);
    float doppler = 1.0 + 0.75 * clamp(q.x / max(rho, 0.001), -1.0, 1.0);
    vec3 hot = mix(vec3(1.0, 0.95, 0.85), vec3(1.0, 0.55, 0.18), smoothstep(1.6, 4.2, rho));
    vec3 disk = hot * diskMask * (0.6 + 0.9 * swirl) * doppler * 1.6;
    // light from the far side of the disk bent over the top and under the bottom of the shadow
    float rr = r / rs;
    float halo = exp(-abs(rr - 1.55) * 6.0) * 0.9 + exp(-abs(rr - 1.18) * 22.0) * 1.6;
    vec3 ringCol = vec3(1.0, 0.72, 0.4) * halo * (0.7 + 0.5 * swirl);
    bool inShadow = rr < 1.0;
    vec3 col = inShadow ? vec3(0.0) : bg + ringCol;
    // the near half of the disk passes in front of the shadow
    if (!inShadow || q.y < 0.0) col += disk;
    col += vec3(1.0, 0.7, 0.4) * exp(-max(rr - 1.0, 0.0) * 1.1) * 0.06;       // warm glow around it
    return col;
}

void main() {
    vec3 d = normalize(vDir);
    float t = vParams.x;
    int code = int(floor(vParams.y));
    int scene = code & 63;
    bool shooting = ((code >> 6) & 1) == 1;
    float starAmt = float((code >> 7) & 7) / 4.0;
    vec3 sun = sunDirFor(fract(vParams.y));
    float turn = vExtra.r * TAU;
    vec3 dr = rotY(d, turn);                           // the scene turned by "Turn Scene"
    float bright = vExtra.g * 2.0;
    float cover = vExtra.b;

    vec3 col = vec3(0.0);
    vec3 hor = vec3(0.0);                              // horizon colour (also what the fog is tinted to)
    bool space = false;

    if (scene == DYNAMIC || scene == CLEAR_DAY) {
        float day;
        col = daySky(d, sun, day);
        float night = 1.0 - day;
        float sunset = smoothstep(0.42, 0.0, sun.y) * smoothstep(-0.32, -0.02, sun.y);
        vec4 cl = clouds(d, sun, t, cover, mix(vec3(1.0), vec3(1.0, 0.62, 0.38), sunset) * mix(0.12, 1.0, day),
                         mix(vec3(0.62, 0.66, 0.74), vec3(0.42, 0.3, 0.4), sunset) * mix(0.08, 1.0, day));
        if (scene == DYNAMIC && night > 0.0) {
            vec3 sky = stars(dr, t, starAmt) + milkyWay(dr, t, 1.0) * 0.8;
            col += sky * night * smoothstep(-0.02, 0.2, d.y) * (1.0 - cl.a);
            col += moonDisc(d, -sun, 0.03, vec3(0.92, 0.95, 1.0), t) * smoothstep(-0.1, 0.05, -sun.y);
        }
        col = mix(col, cl.rgb, cl.a);
        hor = mix(vec3(0.035, 0.05, 0.11), vec3(0.62, 0.78, 0.96), day);
    } else if (scene == SUNSET) {
        vec3 s = normalize(rotY(dirOf(270.0, 3.0), -turn));
        float day;
        col = daySky(d, s, day);
        vec4 cl = clouds(d, s, t, min(cover + 0.08, 1.0), vec3(1.0, 0.6, 0.36), vec3(0.45, 0.26, 0.38));
        col = mix(col, cl.rgb, cl.a);
        col += stars(dr, t, starAmt) * smoothstep(0.35, 0.8, d.y) * 0.35 * (1.0 - cl.a);
        hor = vec3(0.95, 0.55, 0.32);
    } else if (scene == DEEP_SPACE) {
        space = true;
        col = spaceBase(d, vec3(0.004, 0.005, 0.014), vec3(0.03, 0.035, 0.07));
        col += nebula(dr, t, vec3(0.1, 0.12, 0.45), vec3(0.5, 0.12, 0.55), vec3(0.08, 0.5, 0.55), 1.6, 0.8);
        col += milkyWay(dr, t, 1.0);
        col += stars(dr, t, starAmt);
        hor = vec3(0.03, 0.035, 0.07);
    } else if (scene == AURORA) {
        col = spaceBase(d, vec3(0.006, 0.012, 0.03), vec3(0.03, 0.07, 0.1));
        col += stars(dr, t, starAmt) * 0.9 + milkyWay(dr, t, 0.5);
        col += aurora(dr, t, 1.0);
        hor = vec3(0.03, 0.08, 0.1);
    } else if (scene == GALAXY) {
        space = true;
        col = spaceBase(d, vec3(0.006, 0.004, 0.016), vec3(0.05, 0.03, 0.08));
        col += nebula(dr, t, vec3(0.08, 0.03, 0.2), vec3(0.3, 0.08, 0.3), vec3(0.08, 0.2, 0.4), 1.4, 0.35);
        col += stars(dr, t, starAmt);
        col += galaxyDisk(dr, t);
        hor = vec3(0.05, 0.03, 0.08);
    } else if (scene == NEBULA) {
        space = true;
        col = spaceBase(d, vec3(0.006, 0.004, 0.02), vec3(0.06, 0.03, 0.09));
        col += nebula(dr, t, vec3(0.9, 0.2, 0.45), vec3(0.15, 0.35, 1.0), vec3(1.0, 0.6, 0.25), 1.3, 1.0);
        col += nebula(dr + 3.0, t, vec3(0.2, 0.05, 0.4), vec3(0.6, 0.1, 0.5), vec3(0.1, 0.6, 0.7), 2.6, 0.35);
        col += stars(dr, t, starAmt) * 1.2;
        hor = vec3(0.12, 0.05, 0.14);
    } else if (scene == BLACK_HOLE) {
        space = true;
        col = blackHole(dr, t, starAmt);
        hor = vec3(0.04, 0.025, 0.05);
    } else if (scene == BLOOD_MOON) {
        col = spaceBase(d, vec3(0.025, 0.002, 0.004), vec3(0.32, 0.04, 0.03));
        col += nebula(dr, t, vec3(0.35, 0.02, 0.02), vec3(0.2, 0.0, 0.05), vec3(0.5, 0.12, 0.02), 1.5, 0.35);
        col += stars(dr, t, starAmt) * vec3(1.0, 0.55, 0.5);
        col += moonDisc(dr, dirOf(150.0, 30.0), 0.15, vec3(1.0, 0.24, 0.12), t) * 1.15;
        float mist = fbm(vec3(dr.xz / max(dr.y + 0.25, 0.05) * 0.8, t * 0.02), 4);
        col = mix(col, vec3(0.45, 0.05, 0.04), smoothstep(0.35, 0.0, d.y) * 0.5 * mist);
        hor = vec3(0.32, 0.04, 0.03);
    } else if (scene == SYNTHWAVE) {
        float y = d.y;
        col = mix(vec3(1.0, 0.32, 0.45), vec3(0.08, 0.02, 0.2), smoothstep(-0.02, 0.55, y));
        col = mix(col, vec3(1.0, 0.62, 0.25), smoothstep(0.12, 0.0, y) * 0.6);
        col += stars(dr, t, starAmt) * smoothstep(0.25, 0.6, y);
        vec3 sd = dirOf(0.0, 13.0);
        float ang = acos(clamp(dot(dr, sd), -1.0, 1.0));
        float rad = 0.2;
        float edge = max(length(fwidth(d)), 0.0006);
        float disc = smoothstep(rad + edge, rad - edge, ang);
        float local = (dr.y - sd.y) / rad;                                        // -1 bottom .. 1 top of the sun
        float stripes = local > 0.0 ? 1.0 : step(0.5 + local * 0.45, fract(local * 7.0 + 0.5 - t * 0.2));
        vec3 sunCol = mix(vec3(1.0, 0.2, 0.55), vec3(1.0, 0.88, 0.3), clamp(local * 0.5 + 0.5, 0.0, 1.0));
        col = mix(col, sunCol * 1.3, disc * stripes);
        col += vec3(1.0, 0.3, 0.6) * exp(-max(ang - rad, 0.0) * 6.0) * 0.35;
        hor = vec3(1.0, 0.35, 0.45);
    }

    if (shooting && (space || scene == AURORA || scene == BLOOD_MOON || scene == SYNTHWAVE || scene == DEEP_SPACE
            || (scene == DYNAMIC && sun.y < -0.05))) {
        col += meteors(dr, t) * smoothstep(0.05, 0.25, d.y);
    }

    // haze towards the horizon, so the sky meets the fog without a seam; darker below the horizon
    float haze = exp(-max(d.y, 0.0) * 9.0);
    col = mix(col, hor, haze * (space ? 0.45 : 0.6));
    if (d.y < 0.0 && !space) col = mix(col, hor * 0.55, smoothstep(0.0, -0.35, d.y));

    col *= bright;
    col = 1.0 - exp(-col * 1.25);                                                  // soft tone map (keeps the sun from clipping)
    col += (hash13(vec3(gl_FragCoord.xy, t)) - 0.5) / 255.0;                        // dither: no banding
    fragColor = vec4(max(col, 0.0), vExtra.a);
}
