#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

// Better Water's vertex shader. The light of the sky is worked out once per corner (not per pixel), so the water
// can reflect it almost for free. What rides on the vertices (entity vertex format):
//   Color  rgb = the biome's water colour, a = strength
//   UV0    x = time (s), y = sky scene code + ripples + range (whole part) and the sun angle (fraction)
//   UV1    x = scene turn | brightness / 2 << 8,  y = clouds | rain << 8   (0..255 each)
//   UV2    camera x / z modulo 256, in 1/64 blocks
//   Normal x = 1 for shore foam strips (then z goes 0 at the shore -> 1 out on the water), else 0

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

out vec3 vPos;
out vec2 vUV;
out vec4 vColor;
flat out ivec2 vI;
flat out vec3 vZen;
flat out vec3 vHorS;
flat out vec3 vHorA;
flat out vec3 vSun;
flat out float vSunVis;
flat out float vRain;
flat out float vFoam;
out float vAcross;

#moj_import <tempest:sky_atmo.glsl>

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vPos = Position;
    vUV = UV0;
    vColor = Color;
    vI = UV2;
    vFoam = Normal.x;
    vAcross = Normal.z;
    ivec2 e = UV1 & 0xFFFF;
    vec4 extra = vec4(float(e.x & 255) / 255.0, float((e.x >> 8) & 255) / 255.0, float(e.y & 255) / 255.0, 1.0);
    vRain = float((e.y >> 8) & 255) / 255.0;
    tempestSkyLight(UV0, extra, vZen, vHorS, vHorA, vSun, vSunVis);
    // rain: a duller, greyer sky in the water
    float grey = vRain * 0.6;
    vZen = mix(vZen, vec3(dot(vZen, vec3(0.3, 0.5, 0.2))) * 0.7, grey);
    vHorS = mix(vHorS, vec3(dot(vHorS, vec3(0.3, 0.5, 0.2))) * 0.7, grey);
    vHorA = mix(vHorA, vec3(dot(vHorA, vec3(0.3, 0.5, 0.2))) * 0.7, grey);
    vSunVis *= 1.0 - vRain * 0.9;
}
