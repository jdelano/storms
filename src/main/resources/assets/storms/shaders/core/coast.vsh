#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>

// A tsunami's water as it really moves (see CoastMesh): the surface of the simulated water.
// UV0: world x and z, less a whole number of 512 blocks, for the surface's detail. UV1: x = part
// (0 the surface), y = the water's velocity, packed (see CoastMesh.packFlow). Colour: r = white water,
// g = how stirred up (0 deep sea, 0.6 the shelf, 1 over the land), b = how fast it runs, a = how
// solidly it's drawn (it fades into the calm sea at its edges).
// Position is relative to the camera.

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
out vec3 normal;
out vec3 viewPos;
out vec2 flowVel;
flat out int part;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    texCoord0 = UV0;
    vertexColor = Color;
    light = sample_lightmap(Sampler2, UV2).rgb;
    normal = Normal;
    viewPos = Position;
    // The water's velocity, packed by CoastMesh in sixtieths of a block a tick each way (0: still).
    int pk = UV1.y;
    flowVel = pk <= 0 ? vec2(0.0) : vec2(float(pk / 128) - 64.0, float(pk - (pk / 128) * 128) - 64.0) / 60.0;
    part = UV1.x;
}
