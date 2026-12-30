#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <storms:noise.glsl>

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

// Added onto what's behind: a white-hot core with a violet-blue fringe, and a broad glow that
// falls off softly to nothing. Lightning is bright enough to be seen through rain far beyond
// where the rain hides everything else, so fog takes it only slowly.
void main() {
    float across = abs(texCoord0.y * 2.0 - 1.0);
    vec3 color;
    if (texCoord0.x < 0.5) {
        float core = exp(-across * across * 5.0);
        color = mix(vec3(0.62, 0.66, 1.0), vec3(1.0, 1.0, 1.0), core * core) * core;
    } else {
        float glow = exp(-across * across * 5.5) * 0.42 + (1.0 - across) * 0.06;
        color = vec3(0.5, 0.56, 1.0) * glow;
    }
    float fog = storms_fog(sphericalVertexDistance * 0.6, cylindricalVertexDistance);
    fragColor = vec4(color * vertexColor.rgb * (1.0 - fog * 0.85), 1.0);
}
