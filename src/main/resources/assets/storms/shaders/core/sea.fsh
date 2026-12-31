#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <storms:noise.glsl>

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec3 viewPos;
in vec2 worldXZ;
in vec2 windDir;
in float rough;
in float edgeAlpha;
in float shore;
in float churn;
in float seconds;
in float waveHeight;
in vec3 waveNormal;
in vec3 light;

out vec4 fragColor;

const vec3 DEEP = vec3(0.06, 0.12, 0.13);
const vec3 CREST = vec3(0.11, 0.21, 0.21);
const vec3 SKY = vec3(0.47, 0.5, 0.55);
const vec3 FOAM = vec3(0.84, 0.87, 0.9);

// Dark, greenish storm water, lighter in the crests where the light comes through, mirroring
// the grey sky where it's seen at a glancing angle, roughened by small chop. Whitecaps break on
// the crests, foam streaks out along the wind, and surf washes against the shore.
void main() {
    vec2 drift = windDir * seconds;
    // Small chop on top of the waves: tilt the normal by the noise's slope.
    float c0 = storms_fbm(vec3(worldXZ * 0.8 + drift * 1.3, seconds * 0.45), 3);
    float cx = storms_fbm(vec3((worldXZ + vec2(0.35, 0.0)) * 0.8 + drift * 1.3, seconds * 0.45), 3);
    float cz = storms_fbm(vec3((worldXZ + vec2(0.0, 0.35)) * 0.8 + drift * 1.3, seconds * 0.45), 3);
    vec3 n = normalize(waveNormal + vec3(c0 - cx, 0.0, c0 - cz) * (0.6 + 1.4 * rough));
    vec3 toEye = normalize(-viewPos);
    float cosT = clamp(dot(n, toEye), 0.0, 1.0);
    float fresnel = 0.03 + 0.97 * pow(1.0 - cosT, 5.0);
    vec3 color = mix(DEEP, CREST, waveHeight);
    color = mix(color, SKY, min(1.0, fresnel * 0.9));

    // Along the wind and across it: whitecaps and foam are drawn out along the wind.
    vec2 along = vec2(dot(worldXZ, windDir), dot(worldXZ, vec2(-windDir.y, windDir.x)));
    // Whitecaps break only on the highest crests, as ragged bands across the wind, spilling down
    // the front of the wave; behind each a fading lace of foam is left on the water.
    float capNoise = storms_fbm(vec3(along.x * 0.25 - seconds * 0.4, along.y * 0.12, seconds * 0.2), 4);
    float crest = smoothstep(0.68, 0.9, waveHeight + (capNoise - 0.5) * 0.35);
    float caps = crest * smoothstep(0.35, 0.9, rough) * smoothstep(0.42, 0.6, capNoise);
    vec2 lp = vec2(along.x * 0.18 - seconds * 0.25, along.y * 0.4);
    vec2 cells = storms_cells(lp + vec2(storms_noise(vec3(lp * 0.6, 2.0)), storms_noise(vec3(lp * 0.6, 7.0))) * 0.7);
    float lines = 1.0 - smoothstep(0.0, 0.07, cells.y - cells.x);
    float patchy = smoothstep(0.45, 0.7, storms_fbm(vec3(along.x * 0.05 - seconds * 0.15, along.y * 0.09, 9.0), 3));
    float lace = lines * patchy * smoothstep(0.4, 1.0, rough) * 0.5;
    // Long streaks of foam blown along the wind in a full gale.
    float streak = storms_ridged(vec3(along.x * 0.03 - seconds * 0.3, along.y * 0.5, 5.0), 3);
    float streaks = smoothstep(0.78, 0.96, streak) * smoothstep(0.6, 1.0, rough) * 0.4;
    float surfNoise = storms_fbm(vec3(worldXZ * 0.25, seconds * 0.6), 3);
    float surf = shore * smoothstep(0.3, 0.62, surfNoise + 0.25 * sin(seconds * 1.4 + dot(worldXZ, windDir) * 0.45));
    float foam = clamp(caps + lace + streaks + surf * 0.9, 0.0, 1.0);
    color = mix(color, FOAM, foam) * light;

    float alpha = edgeAlpha * mix(0.82, 0.97, foam) * smoothstep(0.03, 0.22, max(rough, churn));
    if (alpha < 0.004) {
        discard;
    }
    float fog = total_fog_value(sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd,
        FogRenderDistanceStart, FogRenderDistanceEnd);
    fragColor = vec4(mix(color, FogColor.rgb, fog * FogColor.a), alpha);
}
