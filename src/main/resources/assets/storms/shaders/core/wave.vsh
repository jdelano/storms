#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>

// A tsunami's wave (see TsunamiMesh). UV0: x = along the front in blocks; y = across it, 0 at the
// back of the wave to 1 at its foot (0 to 1 outward on the spray and the foam ahead).
// UV1: x = which part (0 water, 1 spray, 2 foam ahead), y = seconds in eighths, for the foam's
// streaming. Colour: lit by the code; alpha = opacity there. Position is relative to the camera.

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
out vec3 normal;
out vec3 viewPos;
out float flow;
flat out int part;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    texCoord0 = UV0;
    vertexColor = vec4(Color.rgb * sample_lightmap(Sampler2, UV2).rgb, Color.a);
    normal = Normal;
    viewPos = Position;
    flow = float(UV1.y) / 8.0;
    part = UV1.x;
}
