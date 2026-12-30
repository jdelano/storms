#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>

// A wildfire's flames, smoke, steam and ash cloud (see FireMesh): sheets facing the eye.
// UV0: across the sheet 0..1 and up it 0..1. UV1: x = which part (0 flames, 1 smoke, 2 steam
// where rain doused the fire, 3 the ash cloud spreading aloft), y = a seed, in eighths. Colour:
// r = how fiercely it burns or how thickly it smokes, g = how much is tree crowns, a = opacity.

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec2 texCoord0;
out vec4 vertexColor;
out vec3 light;
out float seed;
flat out int part;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    texCoord0 = UV0;
    vertexColor = Color;
    light = sample_lightmap(Sampler2, UV2).rgb;
    seed = float(UV1.y) / 8.0;
    part = UV1.x;
}
