// Tempest sky, part 1: the basics shared by every sky shader, vertex or fragment - noise, directions, the
// physical atmosphere (Rayleigh + Mie) and the scene ids. Part 2 (sky_common.glsl) draws the scenes.
// Import this one first.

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

vec3 sunDirFor(float angle) {
    float a = angle * TAU;
    return normalize(vec3(-sin(a), cos(a), 0.12));
}


// ------------------------------------------------------------------ the atmosphere (Rayleigh + Mie, single scattering)
const float R_E = 6360e3;
const float R_A = 6420e3;
const vec3 BETA_R = vec3(5.8e-6, 13.5e-6, 33.1e-6);
const float BETA_M = 21e-6;
const float H_R = 8000.0;
const float H_M = 1200.0;

vec2 raySphere(vec3 ro, vec3 rd, float r) {
    float b = dot(ro, rd);
    float c = dot(ro, ro) - r * r;
    float h = b * b - c;
    if (h < 0.0) return vec2(-1.0);
    h = sqrt(h);
    return vec2(-b - h, -b + h);
}

// Light scattered toward the eye along rd, from a sun in direction s. `trans` = how much of the sun gets through
// along rd (for the sun disc / colouring things far away). steps / lsteps: quality.
vec3 atmosphere(vec3 rd, vec3 s, float sunI, int steps, int lsteps, out vec3 trans) {
    vec3 ro = vec3(0.0, R_E + 200.0, 0.0);
    rd.y = max(rd.y, 0.0);                         // below the horizon: reuse the horizon (the ground covers it anyway)
    rd = normalize(rd);
    float tmax = raySphere(ro, rd, R_A).y;
    float seg = tmax / float(steps);
    float mu = dot(rd, s);
    float phR = 3.0 / (16.0 * PI) * (1.0 + mu * mu);
    const float g = 0.76;
    float phM = 3.0 / (8.0 * PI) * ((1.0 - g * g) * (1.0 + mu * mu)) / ((2.0 + g * g) * pow(1.0 + g * g - 2.0 * g * mu, 1.5));
    vec3 sumR = vec3(0.0), sumM = vec3(0.0);
    float odR = 0.0, odM = 0.0;
    for (int i = 0; i < 16; i++) {
        if (i >= steps) break;
        vec3 p = ro + rd * (seg * (float(i) + 0.5));
        float h = length(p) - R_E;
        float hr = exp(-h / H_R) * seg, hm = exp(-h / H_M) * seg;
        odR += hr;
        odM += hm;
        float tl = raySphere(p, s, R_A).y;
        float sl = tl / float(lsteps);
        float lR = 0.0, lM = 0.0;
        bool lit = true;
        for (int j = 0; j < 8; j++) {
            if (j >= lsteps) break;
            vec3 q = p + s * (sl * (float(j) + 0.5));
            float hq = length(q) - R_E;
            if (hq < 0.0) { lit = false; break; }
            lR += exp(-hq / H_R) * sl;
            lM += exp(-hq / H_M) * sl;
        }
        if (lit) {
            // the 0.5 on the view path is a cheap stand-in for multiple scattering: keeps the horizon pale, not orange
            vec3 att = exp(-(BETA_R * (odR * 0.5 + lR) + BETA_M * 1.1 * (odM * 0.5 + lM)));
            sumR += att * hr;
            sumM += att * hm;
        }
    }
    trans = exp(-(BETA_R * odR + BETA_M * 1.1 * odM));
    return sunI * (sumR * BETA_R * phR + sumM * BETA_M * phM);
}

// ------------------------------------------------------------------ scenes
const int DYNAMIC = 0, CLEAR_DAY = 1, SUNSET = 2, DEEP_SPACE = 3, AURORA = 4, GALAXY = 5,
          NEBULA = 6, BLACK_HOLE = 7, ECLIPSE = 8, RINGED = 9;

const float SUN_I = 22.0;
const float EXPOSURE = 0.9;

// The light of a scene's sky in a few directions, cheap enough for a vertex shader (water reflections use it):
// zen = straight up, horSun / horAway = the horizon toward / away from the sun, sunW = the sun (world axes),
// sunVis = how much of a sun / moon glint there is (0 = none). Linear light, like tempestSky().
void tempestSkyLight(vec2 params, vec4 extra, out vec3 zen, out vec3 horSun, out vec3 horAway, out vec3 sunW, out float sunVis) {
    int scene = int(floor(params.y)) & 63;
    float turn = extra.r * TAU;
    float bright = extra.g * 2.0;
    bool atmo = true;
    vec3 night = vec3(0.004, 0.006, 0.012);
    sunW = sunDirFor(fract(params.y));
    if (scene == CLEAR_DAY) sunW = rotY(dirOf(130.0, 48.0), -turn);
    else if (scene == SUNSET) sunW = rotY(dirOf(270.0, 1.5), -turn);
    else if (scene == RINGED) sunW = rotY(normalize(dirOf(250.0, -5.0)), -turn);
    else if (scene != DYNAMIC) atmo = false;
    if (atmo) {
        vec3 tr;
        vec3 fl = normalize(vec3(sunW.x, 0.0, sunW.z) + vec3(0.0, 0.0, 1e-4));
        zen = atmosphere(vec3(0.0, 1.0, 0.0), sunW, SUN_I, 6, 2, tr) * EXPOSURE + night;
        horSun = atmosphere(normalize(fl + vec3(0.0, 0.06, 0.0)), sunW, SUN_I, 6, 2, tr) * EXPOSURE + night;
        horAway = atmosphere(normalize(-fl + vec3(0.0, 0.06, 0.0)), sunW, SUN_I, 6, 2, tr) * EXPOSURE + night;
        sunVis = smoothstep(-0.04, 0.06, sunW.y);
        if (sunVis <= 0.0 && scene == DYNAMIC) { sunW = -sunW; sunVis = smoothstep(0.0, 0.1, sunW.y) * 0.12; }   // moon glint
    } else if (scene == AURORA) {
        zen = vec3(0.01, 0.035, 0.025); horSun = vec3(0.02, 0.08, 0.05); horAway = vec3(0.006, 0.012, 0.014);
        sunW = rotY(dirOf(0.0, 15.0), -turn); sunVis = 0.0;
    } else if (scene == ECLIPSE) {
        zen = vec3(0.006, 0.008, 0.02); horSun = vec3(0.16, 0.07, 0.035); horAway = vec3(0.12, 0.05, 0.03);
        sunW = rotY(dirOf(180.0, 34.0), -turn); sunVis = 0.15;
    } else if (scene == BLACK_HOLE) {
        zen = vec3(0.002); horSun = vec3(0.03, 0.018, 0.01); horAway = vec3(0.003);
        sunW = rotY(dirOf(180.0, 26.0), -turn); sunVis = 0.35;
    } else {
        zen = vec3(0.002, 0.002, 0.004); horSun = vec3(0.004, 0.004, 0.007); horAway = horSun;
        if (scene == NEBULA) horSun = vec3(0.02, 0.004, 0.008);
        sunVis = 0.0;
    }
    zen *= bright; horSun *= bright; horAway *= bright;
}
