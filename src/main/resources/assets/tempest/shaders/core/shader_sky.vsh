#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

// Tempest Custom Sky: a box around the camera; the fragment shader paints the sky from the direction.
// The settings travel in UV0 and Color (see shader_sky.fsh).

in vec3 Position;
in vec2 UV0;
in vec4 Color;

out vec3 vDir;
out vec2 vParams;
out vec4 vExtra;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vDir = Position;
    vParams = UV0;
    vExtra = Color;
}
