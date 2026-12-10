#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:globals.glsl>

// Shader capes and wings: the texture only gives the shape (its alpha) and a little detail; the colour is a moving
// effect worked out per pixel. FX (a define per pipeline): 1 galaxy, 2 aurora, 3 lava, 4 holographic.
// Same inputs as the game's entity shader (core/entity.vsh), so lighting, hurt flash and fog still work.

uniform sampler2D Sampler0;

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
#ifdef PER_FACE_LIGHTING
in vec4 vertexPerFaceColorBack;
in vec4 vertexPerFaceColorFront;
#else
in vec4 vertexColor;
#endif
in vec4 lightMapColor;
in vec4 overlayColor;
in vec2 texCoord0;

out vec4 fragColor;

float h21(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float n2(vec2 x) {
    vec2 i = floor(x), f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(h21(i), h21(i + vec2(1, 0)), f.x), mix(h21(i + vec2(0, 1)), h21(i + vec2(1, 1)), f.x), f.y);
}

float fbm2(vec2 p) {
    float s = 0.0, a = 0.5;
    for (int i = 0; i < 5; i++) { s += a * n2(p); p = p * 2.03 + vec2(3.1, 1.7); a *= 0.5; }
    return s;
}

vec3 hue(float h) {
    vec3 k = abs(fract(vec3(h) + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0;
    return clamp(k, 0.0, 1.0);
}

// Returns the colour; `glow` is how much of it shines on its own (not darkened by the lighting).
vec3 effect(vec2 uv, float t, out float glow) {
    glow = 0.0;
#if FX == 1
    // galaxy: deep space with drifting nebula and twinkling stars
    vec2 q = uv * 1.2 + vec2(t * 0.02, t * 0.01);
    float neb = fbm2(q * 1.5 + fbm2(q * 0.8 + t * 0.03) * 1.5);
    vec3 col = mix(vec3(0.02, 0.01, 0.07), vec3(0.32, 0.08, 0.5), smoothstep(0.35, 0.8, neb));
    col = mix(col, vec3(0.1, 0.45, 0.85), smoothstep(0.6, 0.95, fbm2(q * 2.3 + 7.0)) * 0.7);
    vec2 cell = floor(uv * 9.0);
    vec2 sp = fract(uv * 9.0) - 0.5 - (vec2(h21(cell), h21(cell + 7.3)) - 0.5) * 0.6;
    float star = step(0.72, h21(cell + 3.1)) * smoothstep(0.12, 0.0, length(sp)) * (0.6 + 0.4 * sin(t * 3.0 + h21(cell) * 40.0));
    col += vec3(1.0, 0.95, 1.0) * star * 1.5;
    glow = 0.55 + star;
    return col;
#elif FX == 2
    // aurora: green and violet curtains rippling down
    float y = uv.y;
    float wave = sin(uv.x * 2.2 + t * 0.9 + fbm2(vec2(uv.x * 1.3, t * 0.2)) * 3.0);
    float band = exp(-pow((y * 1.4 - 1.2 - wave * 0.35), 2.0) * 3.0) + 0.6 * exp(-pow((y * 1.4 - 2.6 - wave * 0.5), 2.0) * 2.0);
    float rays = 0.6 + 0.4 * n2(vec2(uv.x * 7.0, t * 0.6));
    vec3 c1 = mix(vec3(0.1, 1.0, 0.55), vec3(0.7, 0.3, 1.0), clamp(y * 0.35, 0.0, 1.0));
    vec3 col = vec3(0.01, 0.03, 0.06) + c1 * band * rays * 1.3;
    glow = clamp(band * rays, 0.0, 1.0) * 0.9 + 0.2;
    return col;
#elif FX == 3
    // lava: glowing cracks flowing slowly between dark crust
    vec2 q = uv * 2.2 + vec2(0.0, -t * 0.12);
    float f = fbm2(q + fbm2(q * 1.7 + t * 0.05) * 1.4);
    float crack = smoothstep(0.07, 0.0, abs(f - 0.5));
    float heat = smoothstep(0.55, 0.85, fbm2(q * 1.3 - t * 0.08));
    vec3 crust = mix(vec3(0.07, 0.02, 0.015), vec3(0.2, 0.05, 0.02), fbm2(q * 4.0));
    vec3 hot = mix(vec3(1.0, 0.28, 0.03), vec3(1.0, 0.82, 0.3), crack * heat + 0.2);
    float pulse = 0.85 + 0.15 * sin(t * 2.0 + f * 12.0);
    vec3 col = mix(crust, hot * pulse, clamp(crack + heat * 0.55, 0.0, 1.0));
    glow = clamp(crack + heat * 0.55, 0.0, 1.0);
    return col;
#else
    // holographic: rainbow foil sweeping across, with a bright shine and scan lines
    float sweep = uv.x * 0.35 + uv.y * 0.25 - t * 0.25;
    vec3 col = hue(fract(sweep)) * 0.75 + 0.3;
    float shine = pow(max(0.0, sin((uv.x + uv.y) * 1.2 - t * 1.8)), 24.0);
    col += shine * 0.8;
    col *= 0.95 + 0.05 * sin(uv.y * 24.0 + t * 4.0);
    glow = 0.5 + shine;
    return col;
#endif
}

void main() {
    vec4 tex = texture(Sampler0, texCoord0);
#ifdef ALPHA_CUTOUT
    if (tex.a < ALPHA_CUTOUT) {
        discard;
    }
#endif
    float t = GameTime * 1200.0;
    vec2 uv = texCoord0 * vec2(textureSize(Sampler0, 0)) / 32.0;
    float glow;
    vec3 fx = effect(uv, t, glow);
    float detail = dot(tex.rgb, vec3(0.299, 0.587, 0.114));
    fx *= 0.8 + 0.4 * detail;                                    // keep a hint of the texture's shading
#ifdef PER_FACE_LIGHTING
    vec4 shade = (gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack) * ColorModulator;
#else
    vec4 shade = vertexColor * ColorModulator;
#endif
    vec3 lit = fx * shade.rgb * lightMapColor.rgb;
    vec3 col = mix(lit, fx, clamp(glow, 0.0, 1.0) * 0.85);      // the effect glows a little in the dark
#ifndef NO_OVERLAY
    col = mix(overlayColor.rgb, col, overlayColor.a);
#endif
    vec4 color = vec4(col, tex.a * shade.a);
    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
