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
// Minecraft's rain fog closes in at about 100 blocks, far nearer than real rain would hide a
// tornado, so storm particles see environmental fog (rain, blindness, water) starting at one and
// a half times its end distance and thickening out to six times it, and render-distance fog only
// partly washes them out so that they remain visible on the horizon beyond the loaded terrain.
// Soft edges are kept by blending down to a low alpha instead of the vanilla particle cutout.
void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (color.a < 0.012) {
        discard;
    }
    float environmental = linear_fog_value(sphericalVertexDistance, max(FogEnvironmentalStart * 3.0, FogEnvironmentalEnd * 1.5),
        FogEnvironmentalEnd * 6.0);
    float distant = linear_fog_value(cylindricalVertexDistance, FogRenderDistanceStart, FogRenderDistanceEnd * 4.0) * 0.55;
    float fog = max(environmental, distant);
    fragColor = vec4(mix(color.rgb, FogColor.rgb, fog * FogColor.a), color.a);
}
