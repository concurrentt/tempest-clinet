#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

// Main menu background: one quad over the screen; the fragment shader draws the sky scene for each pixel.

in vec3 Position;
in vec2 UV0;
in vec4 Color;

out vec2 vNdc;
out vec2 vParams;
out vec4 vExtra;
out float vAspect;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vNdc = gl_Position.xy / gl_Position.w;
    vParams = UV0;
    vExtra = Color;
    vAspect = abs(ProjMat[1][1] / ProjMat[0][0]);
}
