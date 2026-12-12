// Tempest sky, part 2: every scene, for the sky (core/shader_sky) and the main menu (core/menu_sky).
// Needs sky_atmo.glsl imported before it. tempestSky(direction, params, extra) gives the sky in linear light;
// tempestToneMap() turns it into screen colour.

// Sky quality: 0 = full, 1 = light (Custom Sky -> Quality: Performance). Set at the start of tempestSky().
int tempestQ = 0;

float pixelWidth(vec3 d) { return max(length(fwidth(d)), 0.0004); }

// ------------------------------------------------------------------ stars, the Milky Way, nebulae
// Stars: cells on the sky, some hold a star. Real colours (blue-white to orange), most of them faint, a slight
// shimmer near the horizon, never smaller than about a pixel.
vec3 starLayer(vec3 d, float scale, float keep, float size, float t, float gain) {
    vec3 p = d * scale;
    vec3 c = floor(p);
    vec3 h = hash33(c);
    if (h.x > keep) return vec3(0.0);
    vec3 sp = c + 0.2 + 0.6 * hash33(c + 17.3);
    float px = length(fwidth(p)) * 0.7;
    float r = max(size, px);
    float b = clamp(1.0 - length(p - sp) / r, 0.0, 1.0);
    b = b * b * (size * size) / (r * r);
    float temp = h.y;
    vec3 col = temp < 0.15 ? vec3(0.65, 0.75, 1.0) : temp < 0.55 ? vec3(1.0, 0.97, 0.93) : temp < 0.85 ? vec3(1.0, 0.86, 0.68) : vec3(1.0, 0.7, 0.5);
    float mag = pow(h.z, 4.0) * 3.0 + 0.15;                                     // a few bright, many faint
    float tw = 1.0 + 0.25 * sin(t * (2.0 + 4.0 * h.y) + h.z * 60.0) * smoothstep(0.35, 0.0, d.y);
    return col * b * mag * tw * gain;
}

vec3 stars(vec3 d, float t, float amount) {
    if (amount <= 0.0) return vec3(0.0);
    return starLayer(d, 95.0, 0.11 * amount, 0.16, t, 3.0) + starLayer(d, 240.0, 0.32 * amount, 0.12, t, 1.6);
}

// The Milky Way: a band of light with a warm core and a dark dust lane (the Great Rift) down the middle.
vec3 milkyWay(vec3 d, float t, float amount) {
    vec3 core = dirOf(140.0, 30.0);
    vec3 n = normalize(cross(core, normalize(vec3(0.25, 0.35, 1.0))));
    float b = dot(d, n);
    float band = exp(-b * b * 70.0);
    if (band < 0.01) return vec3(0.0);
    float centre = pow(max(dot(d, core), 0.0), 5.0);
    float cloud = fbm(d * 14.0, tempestQ == 1 ? 3 : 4);
    float dust = smoothstep(0.44, 0.66, fbm(d * 9.0 + 11.0, 4)) * exp(-pow(b + 0.015, 2.0) * 260.0);
    vec3 col = mix(vec3(0.78, 0.8, 0.9), vec3(1.0, 0.84, 0.64), centre);
    float lum = band * (0.12 + pow(cloud, 2.5) * 1.9) * (0.35 + 1.4 * centre);
    lum *= 1.0 - 0.92 * dust;
    // most of its light is countless faint stars: two dense layers that keep it grainy, not smoky
    vec3 dense = starLayer(d, 520.0, 0.65 * band, 0.12, t, 1.3);
    if (tempestQ == 0) dense += starLayer(d, 900.0, 0.5 * band * (0.4 + centre), 0.1, t, 1.0);
    dense *= 1.0 - dust;
    return (col * lum * 0.055 + dense) * amount;
}

// Glowing gas: noise pushed around by noise. c1 / c2 / c3: the gas colours.
vec3 nebula(vec3 d, float t, vec3 c1, vec3 c2, vec3 c3, float scale, float gain) {
    vec3 q = d * scale + vec3(0.0, t * 0.002, 0.0);
    vec3 w = vec3(fbm(q, 3), fbm(q + vec3(5.2, 1.3, 2.8), 3), 0.0);
    float f = fbm(q + 2.4 * vec3(w.xy, w.x * w.y), tempestQ == 1 ? 3 : 4);
    float dens = smoothstep(0.42, 0.9, f);
    if (dens <= 0.0) return vec3(0.0);
    vec3 col = mix(c1, c2, clamp(w.x * 1.7 - 0.35, 0.0, 1.0));
    col = mix(col, c3, smoothstep(0.62, 0.95, f));
    return col * dens * dens * gain;
}

// Curtains of light: the view ray crosses a stack of layers high up; ribbons glow green low down with a red /
// violet top, fine vertical rays, slowly folding.
vec3 aurora(vec3 d, float t, float strength) {
    if (d.y < 0.03) return vec3(0.0);
    vec3 acc = vec3(0.0);
    int N = tempestQ == 1 ? 7 : 12;
    for (int i = 0; i < N; i++) {
        float fi = float(i);
        float h = 1.0 + fi * 0.09;
        float dist = h / d.y;
        if (dist > 14.0) break;
        vec2 p = d.xz * dist;
        float warp = noise(vec3(p * 0.22, t * 0.03)) - 0.5;
        float line1 = p.y + 1.6 + sin(p.x * 0.5 + t * 0.06) * 0.6 + warp * 2.0;
        float line2 = p.y + 3.4 + sin(p.x * 0.37 - t * 0.05 + 2.0) * 0.8 + warp * 2.4;
        float rib = exp(-abs(line1) * 3.0) + 0.7 * exp(-abs(line2) * 2.5);
        float rays = 0.5 + 0.5 * noise(vec3(p.x * 6.0 + warp * 3.0, fi * 0.2, t * 0.2));
        float k = fi / float(N);
        vec3 col = mix(vec3(0.15, 1.0, 0.45), vec3(0.75, 0.2, 0.4), smoothstep(0.35, 1.0, k));     // green, then red on top
        acc += col * rib * rays * exp(-fi * 0.12);
    }
    return acc * 0.035 * (12.0 / float(N)) * strength * smoothstep(0.03, 0.2, d.y);
}

vec3 meteors(vec3 d, float t) {
    vec3 acc = vec3(0.0);
    for (int k = 0; k < 2; k++) {
        float fk = float(k);
        float period = 7.0 + fk * 3.3;
        float tt = t + fk * 3.7;
        float cycle = floor(tt / period);
        float ph = fract(tt / period);
        const float life = 0.12;
        if (ph > life) continue;
        vec3 r = hash33(vec3(cycle, fk, 7.0));
        vec3 S = dirOf(r.x * 360.0, 30.0 + r.y * 45.0);
        vec3 T = normalize(cross(S, normalize(vec3(r.z - 0.5, -1.0, r.x - 0.5))));
        float head = ph / life * 0.5;
        vec3 v = d - S;
        float along = dot(v, T);
        float perp = length(v - T * along - S * dot(v, S));
        const float tail = 0.2;
        if (along > head || along < head - tail) continue;
        float w = 0.0015 + pixelWidth(d) * 0.6;
        float s = smoothstep(w, 0.0, perp) * pow((along - (head - tail)) / tail, 2.0);
        acc += vec3(1.0, 0.95, 0.85) * s * smoothstep(life, life * 0.6, ph) * 0.6;
    }
    return acc;
}

// ------------------------------------------------------------------ sun, moon, clouds
vec3 sunDisc(vec3 d, vec3 s, vec3 trans, float radius) {
    float ang = acos(clamp(dot(d, s), -1.0, 1.0));
    float pw = pixelWidth(d);
    float disc = smoothstep(radius + pw, radius - pw, ang);
    if (disc <= 0.0) return vec3(0.0);
    float limb = sqrt(max(0.0, 1.0 - pow(ang / radius, 2.0)));
    return vec3(1.0, 0.96, 0.9) * trans * disc * (0.45 + 0.55 * limb) * 60.0;
}

vec3 moonDisc(vec3 d, vec3 m, float radius, vec3 tint) {
    float ang = acos(clamp(dot(d, m), -1.0, 1.0));
    float pw = pixelWidth(d);
    float disc = smoothstep(radius + pw, radius - pw, ang);
    vec3 col = vec3(0.0);
    if (disc > 0.0) {
        vec3 u = normalize(cross(m, vec3(0.0, 1.0, 0.001)));
        vec3 v = cross(u, m);
        vec2 q = vec2(dot(d, u), dot(d, v)) / radius;
        float maria = fbm(vec3(q * 2.2, 3.0), 3);
        col = tint * (0.55 + 0.45 * smoothstep(0.62, 0.38, maria)) * disc;
    }
    float halo = exp(-max(ang - radius, 0.0) * 30.0) * 0.08;
    return col + tint * halo;
}

// A layer of cumulus / strato-cumulus overhead, lit by the sun: bright tops, darker bases, glowing edges toward the
// sun. Returns colour (linear) and coverage.
vec4 clouds(vec3 d, vec3 s, float t, float cover, vec3 sunLight, vec3 ambient) {
    if (d.y < 0.015) return vec4(0.0);
    float dist = 1.0 / (d.y + 0.04);
    vec2 p = d.xz * dist * 1.4 + vec2(t * 0.01, t * 0.003);
    float base = tempestQ == 1 ? fbm(vec3(p, t * 0.004), 3) + 0.047 : fbm(vec3(p, t * 0.004), 5);   // (same average cover)
    float c = smoothstep(1.0 - cover, 1.0 - cover + 0.28, base);
    if (c <= 0.0) return vec4(0.0);
    // how much cloud sits between this point and the sun (two little steps toward it)
    vec2 toSun = normalize(s.xz + 1e-4) * 0.18;
    float o1 = fbm(vec3(p + toSun, t * 0.004), tempestQ == 1 ? 2 : 3);
    float o2 = tempestQ == 1 ? o1 : fbm(vec3(p + toSun * 2.5, t * 0.004), 3);
    float shadow = clamp((o1 + o2) - 0.9 + (1.0 - cover), 0.0, 1.0);
    float beer = exp(-shadow * 2.4);
    float powder = 1.0 - exp(-c * 3.0);
    float mu = dot(d, s);
    float forward = pow(max(mu, 0.0), 8.0) * 1.6 * (1.0 - c * 0.6);               // silver lining
    vec3 col = ambient * (0.55 + 0.45 * d.y) + sunLight * (beer * powder * 0.9 + forward);
    return vec4(col, c * smoothstep(0.015, 0.16, d.y));
}


// Day / twilight / night sky with real scattering: used by Dynamic, Clear Day, Golden Sunset, Eclipse, Ringed Planet.
vec3 realSky(vec3 d, vec3 s, float t, float cover, float starAmt, float dimSun, bool night, bool withClouds, out vec3 hor) {
    vec3 trans;
    vec3 sky = tempestQ == 1 ? atmosphere(d, s, SUN_I * dimSun, 5, 2, trans) : atmosphere(d, s, SUN_I * dimSun, 8, 3, trans);
    vec3 col = sky * EXPOSURE;
    float day = smoothstep(-0.12, 0.08, s.y);
    // sunlight reaching the clouds (reddens and fades near the horizon), and the light under the sky
    vec3 sunT;
    vec3 zen = atmosphere(vec3(0.0, 1.0, 0.0), s, SUN_I * dimSun, 4, 2, sunT);
    vec3 sunLight = exp(-(BETA_R * 8000.0 + BETA_M * 1200.0) * 1.1 / max(s.y + 0.06, 0.02) * 0.9) * 2.2 * dimSun * smoothstep(-0.08, 0.02, s.y);
    vec3 ambient = zen * EXPOSURE * 0.9 + vec3(0.002, 0.003, 0.006);
    if (night) {
        // starlight, the Milky Way, faint green airglow low down, and the moon
        float nf = 1.0 - day;
        if (nf > 0.0 && d.y > -0.1) {
            vec3 nsky = stars(rotY(d, 0.0), t, starAmt) * smoothstep(-0.02, 0.15, d.y) + milkyWay(d, t, 1.0);
            nsky += vec3(0.02, 0.05, 0.03) * exp(-max(d.y, 0.0) * 9.0) * 0.12;
            col += nsky * nf * (1.0 - smoothstep(0.0, 0.4, length(sky)));
            col += vec3(0.004, 0.006, 0.012) * nf;
            col += moonDisc(d, -s, 0.025, vec3(0.9, 0.92, 0.95)) * smoothstep(-0.05, 0.05, -s.y);
        }
        ambient += vec3(0.004, 0.006, 0.012) * (1.0 - day);
    }
    col += sunDisc(d, s, trans, 0.0095) * EXPOSURE * dimSun;
    if (withClouds && cover > 0.0) {
        vec4 cl = clouds(d, s, t, cover, sunLight, ambient);
        col = mix(col, cl.rgb, cl.a);
    }
    hor = ambient * 0.45;                                                       // what the ground / fog below the horizon looks like
    return col;
}

// A big spiral galaxy (Andromeda-like): warm core, blue arms with pink star-forming spots, dust lanes.
vec3 galaxyDisk(vec3 d, float t) {
    vec3 C = dirOf(200.0, 38.0);
    vec3 n = normalize(C + vec3(0.25, 0.9, 0.3));
    vec3 u = normalize(cross(n, C)), v = normalize(cross(C, u));
    vec2 q = vec2(dot(d, u), dot(d, v)) / 0.36;
    q.y /= 0.38;
    float r = length(q);
    if (dot(d, C) < 0.0 || r > 3.0) return vec3(0.0);
    float th = atan(q.y, q.x);
    float arms = 0.5 + 0.5 * cos(2.0 * (th - log(r + 0.05) * 2.4));
    float dust = fbm(vec3(q * 4.0, 2.0), 4);
    float core = exp(-r * 7.0) * 1.6 + exp(-r * 2.2) * 0.35;
    float disk = exp(-r * 1.9) * (0.25 + 0.9 * pow(arms, 3.0));
    vec3 col = vec3(1.0, 0.86, 0.68) * core + mix(vec3(0.7, 0.78, 1.0), vec3(0.95, 0.9, 1.0), dust) * disk * 0.8;
    float hii = step(0.86, hash13(floor(vec3(q * 14.0, 1.0)))) * pow(arms, 4.0) * exp(-r * 1.4);
    col += vec3(1.0, 0.45, 0.55) * hii * 0.5;
    float lanes = smoothstep(0.5, 0.72, fbm(vec3(q * 7.0, 5.0), 3)) * pow(arms, 1.5) * exp(-r * 1.0);
    return col * (1.0 - 0.75 * lanes) * smoothstep(3.0, 1.3, r) * 0.55;
}

// A black hole seen almost edge-on (like Gargantua): the shadow, the thin disk across the front, and the far side of
// the disk bent up over the top and under the bottom into a glowing ring. Stars behind are bent around it.
vec3 blackHole(vec3 d, float t, float starAmt) {
    vec3 C = dirOf(180.0, 26.0);
    float rs = 0.1;
    float r = acos(clamp(dot(d, C), -1.0, 1.0));
    vec3 axis = cross(C, d);
    float al = length(axis);
    vec3 dl = d;
    if (al > 1e-5 && r < 1.0) dl = normalize(rotAxis(d, axis / al, rs * rs * 2.6 / max(r, rs * 0.9)));
    vec3 bg = stars(dl, t, starAmt) + milkyWay(dl, t, 0.6);
    vec3 u = normalize(cross(C, vec3(0.0, 1.0, 0.0)));
    vec3 v = cross(u, C);
    vec2 q = vec2(dot(d, u), dot(d, v)) / rs;
    float rr = r / rs;
    // front disk: a thin, slightly tilted band
    float tilt = 0.09;
    float rho = length(vec2(q.x, q.y / tilt));
    float phi = atan(q.y / tilt, q.x);
    float grain = 0.75 + 0.25 * noise(vec3(cos(phi - t * 0.25) * 4.0, sin(phi - t * 0.25) * 4.0, rho * 3.0));
    float disk = smoothstep(1.4, 1.9, rho) * smoothstep(7.0, 3.5, rho) * exp(-abs(q.y) * 4.0);
    float beam = 1.0 + 0.85 * clamp(q.x / max(rho, 0.001), -1.0, 1.0);          // brighter on the side coming at us
    vec3 hot = mix(vec3(1.0, 0.9, 0.75), vec3(1.0, 0.55, 0.22), smoothstep(1.8, 6.0, rho));
    vec3 front = hot * disk * grain * beam * 2.2;
    // the far side of the disk, lensed into a ring around the shadow (brightest over the top)
    float ringR = 1.32 + 0.12 * clamp(q.y / max(rr, 0.001), -1.0, 1.0);
    float ring = exp(-abs(rr - ringR) * 9.0) * (0.7 + 0.5 * clamp(q.y / max(rr, 0.001), -1.0, 1.0) + 0.5);
    float photon = exp(-abs(rr - 1.04) * 40.0) * 0.8;
    vec3 col = rr < 1.0 ? vec3(0.0) : bg * smoothstep(1.0, 1.6, rr);
    col += vec3(1.0, 0.75, 0.45) * (ring * grain * 1.4 + photon);
    if (rr >= 1.0 || q.y < 0.0) col += front;
    return col;
}

// A total solar eclipse: dark blue-violet sky, an orange glow all round the horizon, the black moon with the pearly
// corona streaming out and little red prominences, Venus nearby.
vec3 eclipse(vec3 d, float t, float starAmt, out vec3 hor) {
    vec3 S = dirOf(180.0, 34.0);
    float y = max(d.y, 0.0);
    vec3 col = mix(vec3(0.020, 0.024, 0.05), vec3(0.004, 0.006, 0.016), pow(y, 0.5));
    // 360-degree "sunset": outside the shadow the sky is still lit
    col += vec3(0.32, 0.12, 0.04) * exp(-max(d.y, 0.0) * 12.0) * 0.8 + vec3(0.06, 0.05, 0.08) * exp(-max(d.y, 0.0) * 4.0);
    col += stars(d, t, starAmt) * 0.6 * smoothstep(0.05, 0.4, d.y);
    // Venus
    float va = acos(clamp(dot(d, dirOf(214.0, 24.0)), -1.0, 1.0));
    col += vec3(1.0, 0.97, 0.9) * exp(-va * va / (pow(pixelWidth(d), 2.0) * 2.0)) * 1.4;
    float a = acos(clamp(dot(d, S), -1.0, 1.0));
    float rm = 0.03;
    vec3 u = normalize(cross(S, vec3(0.0, 1.0, 0.0))), v = cross(u, S);
    float ang = atan(dot(d, v), dot(d, u));
    float pw = pixelWidth(d);
    if (a > rm) {
        float x = (a - rm) / rm;
        float streak = 0.55 + 0.45 * fbm(vec3(cos(ang) * 3.0, sin(ang) * 3.0, 1.0), 3);
        streak *= 0.6 + 0.4 * pow(abs(sin(ang * 2.0 + 0.6)), 0.6);              // longer streamers along the equator
        float corona = exp(-x * 0.9 / streak) * 1.2 + exp(-x * 5.0) * 4.0;
        col += vec3(0.95, 0.96, 1.0) * corona * 0.6;
        float prom = smoothstep(0.82, 0.95, noise(vec3(ang * 6.0, 1.0, 3.0))) * exp(-x * 25.0);
        col += vec3(1.0, 0.25, 0.3) * prom * 2.0;
    }
    col *= smoothstep(rm - pw, rm + pw, a);                                     // the moon itself: black
    hor = vec3(0.12, 0.05, 0.03);
    return col;
}

// A ringed gas giant high in a blue-hour sky, lit from the side by the sun just under the horizon.
vec3 ringedPlanet(vec3 d, float t, float starAmt, out vec3 hor) {
    vec3 s = normalize(dirOf(250.0, -5.0));
    vec3 col = realSky(d, s, t, 0.0, starAmt, 1.0, true, false, hor);
    vec3 P = dirOf(150.0, 30.0);
    float R = 0.16;
    vec3 u = normalize(cross(P, vec3(0.0, 1.0, 0.0))), v = cross(u, P);
    vec2 q = vec2(dot(d, u), dot(d, v)) / R;
    float facing = dot(d, P);
    float pw = pixelWidth(d) / R;
    float rr = length(q);
    // planet sphere in its own frame: normal from q
    vec3 light = normalize(vec3(-0.9, 0.25, 0.35));
    float tiltA = 0.42;
    mat2 rot = mat2(cos(tiltA), -sin(tiltA), sin(tiltA), cos(tiltA));
    vec2 qr = rot * q;
    // rings first (behind the planet's top half, in front of the bottom half)
    float ry = qr.y / 0.22;
    float rd = length(vec2(qr.x, ry));
    float ringMask = smoothstep(1.35, 1.38, rd) * smoothstep(2.35, 2.3, rd) * (1.0 - 0.75 * smoothstep(1.86, 1.88, rd) * smoothstep(1.95, 1.93, rd));
    float bandsR = 0.75 + 0.25 * sin(rd * 60.0) * sin(rd * 23.0);
    vec3 ringCol = vec3(0.86, 0.78, 0.64) * bandsR * ringMask * 0.5;
    bool ringFront = ry < 0.0;
    vec3 planet = vec3(0.0);
    float pm = 0.0;
    if (rr < 1.0 + pw && facing > 0.0) {
        vec3 nrm = vec3(q, sqrt(max(0.0, 1.0 - rr * rr)));
        float lat = (rot * q).y;
        float bands = 0.6 + 0.4 * sin(lat * 18.0 + noise(vec3(lat * 6.0, (rot * q).x * 1.5, 1.0)) * 2.0);
        vec3 base = mix(vec3(0.78, 0.6, 0.42), vec3(0.95, 0.86, 0.7), bands);
        float lam = max(dot(nrm, light), 0.0);
        planet = base * (lam * 0.9 + 0.03) * 0.6;
        // the rings' shadow on the planet
        planet *= 1.0 - 0.6 * smoothstep(0.04, 0.0, abs(lat + 0.05)) * step(0.0, nrm.x);
        pm = smoothstep(1.0 + pw, 1.0 - pw, rr);
    }
    if (facing > 0.0) {
        if (!ringFront) col = mix(col, ringCol + col * 0.4, ringMask * 0.85);
        col = mix(col, planet, pm);
        if (ringFront) col = mix(col, ringCol, ringMask * 0.9);
        col += vec3(0.5, 0.6, 0.8) * exp(-max(rr - 1.0, 0.0) * 30.0) * 0.03 * step(1.0, rr);    // thin haze rim
    }
    return col;
}

// ------------------------------------------------------------------ the whole sky
// What the sky looks like well below the horizon (normally hidden by the ground or fog). The sky is drawn behind
// the whole screen before the world, so working this out cheaply instead of the full scene saves a lot when you
// look down.
vec3 skyGround(int scene, vec3 sun) {
    vec3 s;
    bool night = true;
    if (scene == DYNAMIC) s = sun;
    else if (scene == CLEAR_DAY) { s = dirOf(130.0, 48.0); night = false; }
    else if (scene == SUNSET) { s = dirOf(270.0, 1.5); night = false; }
    else if (scene == RINGED) s = normalize(dirOf(250.0, -5.0));
    else if (scene == AURORA) return vec3(0.01, 0.02, 0.02);
    else if (scene == ECLIPSE) return vec3(0.12, 0.05, 0.03) * 0.3;
    else if (scene == NEBULA) return vec3(0.01, 0.004, 0.006) * 0.6;
    else return vec3(0.004, 0.004, 0.006) * 0.6;
    vec3 tr;
    vec3 amb = atmosphere(vec3(0.0, 1.0, 0.0), s, SUN_I, 4, 2, tr) * EXPOSURE * 0.9 + vec3(0.002, 0.003, 0.006);
    if (night) amb += vec3(0.004, 0.006, 0.012) * (1.0 - smoothstep(-0.12, 0.08, s.y));
    return amb * 0.45;
}

vec3 tempestSky(vec3 d, vec2 params, vec4 extra) {
    float t = params.x;
    int code = int(floor(params.y));
    int scene = code & 63;
    tempestQ = (code >> 10) & 1;
    bool shooting = ((code >> 6) & 1) == 1;
    float starAmt = float((code >> 7) & 7) / 4.0;
    vec3 sun = sunDirFor(fract(params.y));
    float turn = extra.r * TAU;
    vec3 dr = rotY(d, turn);
    float bright = extra.g * 2.0;
    float cover = extra.b;
    if (d.y < -0.07) return skyGround(scene, sun) * bright;
    vec3 col = vec3(0.0), hor = vec3(0.0);
    bool space = false;

    if (scene == DYNAMIC) {
        col = realSky(d, sun, t, cover, starAmt, 1.0, true, true, hor);
        if (shooting && sun.y < -0.1) col += meteors(dr, t);
    } else if (scene == CLEAR_DAY) {
        col = realSky(dr, dirOf(130.0, 48.0), t, cover * 0.7, starAmt, 1.0, false, true, hor);
    } else if (scene == SUNSET) {
        col = realSky(dr, dirOf(270.0, 1.5), t, min(cover + 0.1, 0.9), starAmt, 1.0, false, true, hor);
    } else if (scene == DEEP_SPACE) {
        space = true;
        col = vec3(0.0005, 0.0006, 0.001);
        col += stars(dr, t, starAmt * 1.3) + milkyWay(dr, t, 1.6);
        col += nebula(dr, t, vec3(0.08, 0.01, 0.015), vec3(0.01, 0.04, 0.06), vec3(0.12, 0.05, 0.05), 1.6, 0.25);
        if (shooting) col += meteors(dr, t) * 0.5;
        hor = vec3(0.004, 0.004, 0.006);
    } else if (scene == AURORA) {
        vec3 night = normalize(dirOf(0.0, -22.0));
        col = realSky(dr, night, t, 0.0, starAmt, 1.0, true, false, hor);
        col += aurora(dr, t, 1.0);
        col += vec3(0.02, 0.06, 0.04) * exp(-max(d.y, 0.0) * 6.0) * 0.08;            // the aurora lighting the horizon
        if (shooting) col += meteors(dr, t);
        hor = vec3(0.01, 0.02, 0.02);
    } else if (scene == GALAXY) {
        space = true;
        col = vec3(0.0006, 0.0006, 0.0012);
        col += stars(dr, t, starAmt) + milkyWay(dr, t, 0.5);
        col += galaxyDisk(dr, t);
        hor = vec3(0.004, 0.004, 0.007);
    } else if (scene == NEBULA) {
        space = true;
        col = vec3(0.0008, 0.0006, 0.0012);
        // ionised hydrogen (red / pink), oxygen (teal) near the hot centre, dark dust in front
        col += nebula(dr, t, vec3(0.55, 0.06, 0.09), vec3(0.85, 0.25, 0.35), vec3(0.15, 0.55, 0.6), 1.3, 0.55);
        float dust = smoothstep(0.55, 0.75, fbm(dr * 3.2 + 7.0, 4));
        col *= 1.0 - 0.85 * dust;
        col += stars(dr, t, starAmt * 1.2);
        hor = vec3(0.01, 0.004, 0.006);
    } else if (scene == BLACK_HOLE) {
        space = true;
        col = blackHole(dr, t, starAmt);
        hor = vec3(0.004, 0.003, 0.004);
    } else if (scene == ECLIPSE) {
        col = eclipse(dr, t, starAmt, hor);
    } else {
        col = ringedPlanet(dr, t, starAmt, hor);
    }

    // haze toward the horizon so the sky meets the fog without a seam; darker below
    float haze = exp(-max(d.y, 0.0) * 10.0);
    bool real = scene <= SUNSET || scene == AURORA || scene == RINGED;
    if (!real) col = mix(col, hor, haze * (space ? 0.35 : 0.45));
    if (d.y < 0.0) {
        float below = smoothstep(0.0, -0.07, d.y);
        vec3 ground = real ? hor : skyGround(scene, sun);
        col = mix(col, ground, below);
    }
    return col * bright;
}

// Filmic tone map + gamma (+ a touch of dither against banding).
vec3 tempestToneMap(vec3 col, float t) {
    col = max(col, 0.0);
    col = (col * (2.51 * col + 0.03)) / (col * (2.43 * col + 0.59) + 0.14);
    col = pow(clamp(col, 0.0, 1.0), vec3(1.0 / 2.2));
    col += (hash13(vec3(gl_FragCoord.xy, t)) - 0.5) / 255.0;
    return clamp(col, 0.0, 1.0);
}
