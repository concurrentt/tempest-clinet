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

#moj_import <tempest:sky_atmo.glsl>
#moj_import <tempest:sky_common.glsl>

void main() {
    vec3 col = tempestSky(normalize(vDir), vParams, vExtra);
    fragColor = vec4(tempestToneMap(col, vParams.x), vExtra.a);
}
