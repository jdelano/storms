#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

// Storm clouds and tornado funnels are enormous: a real one is visible from tens of kilometres.
// Environmental fog (rain, blindness, water) applies as usual, so a tornado hidden in heavy rain
// stays "rain-wrapped", but render-distance fog only partly washes them out so that they remain
// visible on the horizon beyond the loaded terrain. Soft edges are kept by blending down to a
// very low alpha instead of the vanilla particle cutout.
void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (color.a < 0.004) {
        discard;
    }
    float environmental = linear_fog_value(sphericalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd);
    float distant = linear_fog_value(cylindricalVertexDistance, FogRenderDistanceStart, FogRenderDistanceEnd * 3.0) * 0.7;
    float fog = max(environmental, distant);
    fragColor = vec4(mix(color.rgb, FogColor.rgb, fog * FogColor.a), color.a);
}
