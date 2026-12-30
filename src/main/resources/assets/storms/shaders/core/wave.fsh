#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <storms:noise.glsl>

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec2 texCoord0;
in vec4 vertexColor;
in vec3 normal;
in vec3 viewPos;
in float flow;
flat in int part;

out vec4 fragColor;

const vec3 DEEP = vec3(0.035, 0.16, 0.18);
const vec3 GLASS = vec3(0.12, 0.42, 0.39);
const vec3 FOAM = vec3(0.86, 0.9, 0.92);
const vec3 SKY = vec3(0.46, 0.51, 0.56);

// Sea water dark in the body of the wave and glowing green where the lip is thin enough for
// light to come through it, reflecting the grey sky where it's seen edge-on. Foam churns along
// the crest, pours down the face in streaks, boils at the foot and lies in patches behind.
// With DEPTH_CUTOUT defined this draws the depth-only pass.
void main() {
    vec3 n = normalize(normal);
    vec3 toEye = normalize(-viewPos);
    float facing = abs(dot(n, toEye));
    float x = texCoord0.x;
    float v = texCoord0.y;
    vec3 light = vertexColor.rgb;
    float alpha = vertexColor.a;
    vec3 rgb;

    if (part == 0) {
        // Light coming through the thin water just under the lip, darker down the thick face.
        float thin = smoothstep(0.44, 0.56, v) * (1.0 - smoothstep(0.66, 0.78, v));
        vec3 water = mix(DEEP, GLASS, clamp(thin * 0.95 + 0.18 * smoothstep(0.2, 0.45, v), 0.0, 1.0));
        float churn = storms_fbm(vec3(x * 0.34, v * 9.0 - flow * 1.3, flow * 0.22), 4);
        float streak = storms_ridged(vec3(x * 0.55, v * 2.4 - flow * 1.9, 3.0), 2);
        float lace = storms_ridged(vec3(x * 0.3, v * 6.0 - flow * 0.6, 11.0), 3);
        // White water pouring off the pitching lip, thinning streaks down the face, a boiling
        // foot, and lacy foam on the back.
        float lip = smoothstep(0.53, 0.58, v) * (1.0 - smoothstep(0.62, 0.68, v));
        float face = smoothstep(0.62, 0.72, v) * (1.0 - smoothstep(0.86, 0.92, v));
        float foot = smoothstep(0.85, 0.94, v);
        float back = 1.0 - smoothstep(0.06, 0.36, v);
        float foam = lip * smoothstep(0.4, 0.66, churn)
            + face * smoothstep(0.72, 0.97, streak) * smoothstep(0.35, 0.65, churn) * 0.6
            + foot * smoothstep(0.25, 0.52, churn)
            + back * smoothstep(0.66, 0.88, lace) * 0.6;
        foam = clamp(foam, 0.0, 1.0);
        float fresnel = pow(1.0 - facing, 3.0);
        water = mix(water, SKY, fresnel * 0.5);
        rgb = mix(water, FOAM, foam) * light;
        alpha *= mix(0.94, 1.0, foam);
    } else if (part == 1) {
        float mist = storms_fbm(vec3(x * 0.11, v * 3.0 - flow * 1.7, flow * 0.3), 5);
        rgb = FOAM * light;
        alpha *= smoothstep(0.42, 0.74, mist);
    } else {
        float lace = storms_ridged(vec3(x * 0.22, v * 6.0 - flow * 0.8, 9.0), 3);
        float patches = storms_fbm(vec3(x * 0.09, v * 2.0 - flow * 0.4, 2.0), 3);
        rgb = FOAM * light;
        alpha *= smoothstep(0.38, 0.8, lace * 0.6 + patches * 0.6);
    }

#ifdef DEPTH_CUTOUT
    if (alpha < DEPTH_CUTOUT) {
        discard;
    }
#endif
    if (alpha < 0.004) {
        discard;
    }
    float fog = storms_fog(sphericalVertexDistance, cylindricalVertexDistance);
    fragColor = vec4(mix(rgb, FogColor.rgb, fog * FogColor.a), min(alpha, 1.0));
}
