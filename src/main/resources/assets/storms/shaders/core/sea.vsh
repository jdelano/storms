#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>

// The storm-tossed sea (see StormSea): a quad over each column of open water, heaved up into
// waves here. UV0: world x and z (wrapped). Colour: r, g = the wind's direction (0.5 + 0.5 cos,
// sin); b = how rough the sea is; alpha = opacity at the edge of the patch. Normal: x = nearness
// to the shore, y = a tsunami's churn. UV1.y: seconds in eighths.

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec3 viewPos;
out vec2 worldXZ;
out vec2 windDir;
out float rough;
out float edgeAlpha;
out float shore;
out float churn;
out float seconds;
out float waveHeight;
out vec3 waveNormal;
out vec3 light;

// Four trains of waves, two running with the wind and two across it a little, each steeper at
// its crests than in its troughs, as wind-driven waves are.
const vec4 ANGLES = vec4(0.0, 0.42, -0.55, 0.95);
const vec4 LENGTHS = vec4(11.0, 6.7, 4.3, 2.8);
const vec4 AMPS = vec4(1.0, 0.55, 0.36, 0.2);

void main() {
    vec2 w = normalize(Color.rg * 2.0 - 1.0 + vec2(1e-4, 0.0));
    rough = Color.b;
    seconds = float(UV1.y) / 8.0;
    vec2 p = UV0;
    float h = 0.0;
    vec2 grad = vec2(0.0);
    float total = 0.0;
    for (int i = 0; i < 4; i++) {
        float a = ANGLES[i];
        vec2 d = vec2(w.x * cos(a) - w.y * sin(a), w.x * sin(a) + w.y * cos(a));
        float k = 6.2831853 / LENGTHS[i];
        float omega = sqrt(9.8 * k) * 0.8;
        float phase = k * dot(d, p) - omega * seconds + float(i) * 1.7;
        float s = sin(phase);
        float crest = pow((s + 1.0) * 0.5, 1.7);
        h += AMPS[i] * crest;
        grad += AMPS[i] * 1.7 * pow(max((s + 1.0) * 0.5, 1e-4), 0.7) * 0.5 * cos(phase) * k * d;
        total += AMPS[i];
    }
    waveHeight = h / total;
    float amplitude = 0.55 * rough;
    vec3 pos = Position + vec3(0.0, 0.02 + amplitude * waveHeight, 0.0);
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    waveNormal = normalize(vec3(-grad.x * amplitude / total, 1.0, -grad.y * amplitude / total));

    sphericalVertexDistance = fog_spherical_distance(pos);
    cylindricalVertexDistance = fog_cylindrical_distance(pos);
    viewPos = pos;
    worldXZ = p;
    windDir = w;
    edgeAlpha = Color.a;
    shore = Normal.x;
    churn = Normal.y;
    light = sample_lightmap(Sampler2, UV2).rgb;
}
