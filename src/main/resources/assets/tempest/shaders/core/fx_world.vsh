#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

// Tempest world effects (water, mist, snow / rain, target ring). Positions are relative to the camera;
// the settings ride along in UV0, Color and UV2 (see each effect's .fsh).

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in ivec2 UV2;

out vec3 vPos;
out vec2 vUV;
out vec4 vColor;
flat out ivec2 vI;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vPos = Position;
    vUV = UV0;
    vColor = Color;
    vI = UV2;
}
