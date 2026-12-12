#version 330

// Main menu background: the Custom Sky scene, live, the camera slowly turning and looking a little up.
//   vParams: as shader_sky (time, scene code + sun angle);  vExtra: g = brightness / 2, b = clouds

uniform sampler2D Sampler0;

in vec2 vNdc;
in vec2 vParams;
in vec4 vExtra;
in float vAspect;

out vec4 fragColor;

#moj_import <tempest:sky_atmo.glsl>
#moj_import <tempest:sky_common.glsl>

void main() {
    float t = vParams.x;
    float f = tan(radians(37.0));
    vec3 d = normalize(vec3(vNdc.x * vAspect * f, vNdc.y * f, -1.0));
    float pitch = radians(16.0) + 0.04 * sin(t * 0.05);
    d = vec3(d.x, d.y * cos(pitch) + d.z * sin(pitch), -d.y * sin(pitch) + d.z * cos(pitch));
    d = rotY(d, -t * 0.02);
    vec3 col = tempestSky(d, vParams, vec4(0.0, vExtra.g, vExtra.b, 1.0));
    col = tempestToneMap(col, t);
    fragColor = vec4(col, texture(Sampler0, vec2(0.5)).a * vExtra.a);
}
