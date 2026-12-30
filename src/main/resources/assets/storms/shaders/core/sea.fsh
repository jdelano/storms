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

    float foamNoise = storms_fbm(vec3(worldXZ * 0.33 + drift * 0.7, seconds * 0.25), 4);
    float caps = smoothstep(0.6, 0.82, waveHeight + (foamNoise - 0.5) * 0.55) * smoothstep(0.25, 0.85, rough);
    vec2 along = vec2(dot(worldXZ, windDir), dot(worldXZ, vec2(-windDir.y, windDir.x)));
    float streak = storms_ridged(vec3(along.x * 0.045 - seconds * 0.35, along.y * 0.6, 5.0), 3);
    float streaks = smoothstep(0.7, 0.95, streak) * smoothstep(0.45, 1.0, rough) * 0.55;
    float surfNoise = storms_fbm(vec3(worldXZ * 0.25, seconds * 0.6), 3);
    float surf = shore * smoothstep(0.3, 0.62, surfNoise + 0.25 * sin(seconds * 1.4 + dot(worldXZ, windDir) * 0.45));
    // A tsunami's water boils with lacy foam, in lines and patches.
    float laceLines = storms_ridged(vec3(worldXZ * 0.42 + drift * 0.5, seconds * 0.35), 3);
    float patches = storms_fbm(vec3(worldXZ * 0.12 - drift * 0.2, seconds * 0.15 + 4.0), 3);
    float boil = churn * clamp(smoothstep(0.66, 0.9, laceLines) * 0.9 + smoothstep(0.55, 0.75, patches) * 0.5, 0.0, 1.0);
    float foam = clamp(caps + streaks + surf * 0.9 + boil, 0.0, 1.0);
    color = mix(color, FOAM, foam) * light;

    float alpha = edgeAlpha * mix(0.82, 0.97, foam) * smoothstep(0.03, 0.22, max(rough, churn));
    if (alpha < 0.004) {
        discard;
    }
    float fog = total_fog_value(sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd,
        FogRenderDistanceStart, FogRenderDistanceEnd);
    fragColor = vec4(mix(color, FogColor.rgb, fog * FogColor.a), alpha);
}
