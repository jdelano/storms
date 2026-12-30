#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>

// A tornado's condensation funnel and debris cloud, built as nested tubes (see FunnelMesh).
// UV0: x = turns around the axis, spin included; y = height up the funnel in blocks, less how far
// the cloud has risen. UV1: x = which shell (0 condensation, 1 outer wisps, 2 debris cloud),
// y = the shell's radius there in eighths of a block. Colour: lit by the code; alpha = the
// shell's opacity there. Position is relative to the camera.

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
out float radius;
flat out int shell;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    texCoord0 = UV0;
    vertexColor = vec4(Color.rgb * sample_lightmap(Sampler2, UV2).rgb, Color.a);
    normal = Normal;
    viewPos = Position;
    radius = float(UV1.y) / 8.0;
    shell = UV1.x;
}
