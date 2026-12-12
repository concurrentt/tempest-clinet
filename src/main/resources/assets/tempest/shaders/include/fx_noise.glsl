// Noise that repeats every `period` lattice cells along x and z (time runs along y), so effects anchored to
// world coordinates stay seamless even though only the camera position modulo 256 blocks reaches the shader.

float fxHash(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.zyx + 31.32);
    return fract((p.x + p.y) * p.z);
}

float fxCell(vec3 c, float period) { return fxHash(vec3(mod(c.x, period), c.y, mod(c.z, period))); }

float pnoise(vec3 x, float period) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    float a = fxCell(i, period), b = fxCell(i + vec3(1, 0, 0), period);
    float c = fxCell(i + vec3(0, 1, 0), period), d = fxCell(i + vec3(1, 1, 0), period);
    float e = fxCell(i + vec3(0, 0, 1), period), g = fxCell(i + vec3(1, 0, 1), period);
    float h = fxCell(i + vec3(0, 1, 1), period), k = fxCell(i + vec3(1, 1, 1), period);
    return mix(mix(mix(a, b, f.x), mix(c, d, f.x), f.y), mix(mix(e, g, f.x), mix(h, k, f.x), f.y), f.z);
}

// World x/z of this pixel (camera position modulo 256, sent in UV2 as 1/64ths, plus the pixel's offset).
vec2 fxWorld(vec3 pos, ivec2 cam) { return pos.xz + vec2(cam) / 64.0; }

// 2D value noise repeating every `period` cells along x and z, with its slope: x = value, y = d/dx, z = d/dz.
// One noise gives both the height and the normal, so waves cost a quarter of the old 3D finite differences.
vec3 pnoise2d(vec2 x, float seed, float period) {
    vec2 i = floor(x);
    vec2 f = fract(x);
    vec2 u = f * f * (3.0 - 2.0 * f);
    vec2 du = 6.0 * f * (1.0 - f);
    float a = fxCell(vec3(i.x, seed, i.y), period), b = fxCell(vec3(i.x + 1.0, seed, i.y), period);
    float c = fxCell(vec3(i.x, seed, i.y + 1.0), period), d = fxCell(vec3(i.x + 1.0, seed, i.y + 1.0), period);
    float k = a - b - c + d;
    return vec3(a + (b - a) * u.x + (c - a) * u.y + k * u.x * u.y,
                du.x * ((b - a) + k * u.y),
                du.y * ((c - a) + k * u.x));
}
