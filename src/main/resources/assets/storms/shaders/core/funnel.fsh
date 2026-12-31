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
in float radius;
flat in int shell;

out vec4 fragColor;

// The funnel's look comes from noise laid on its surface at its true size, turning with the
// vortex and creeping up it: big billows of cloud with darker clefts between them, finer detail,
// and thin horizontal striations, as the condensation on a real funnel has. Where the surface
// turns away from the eye it thins out, so the outline is soft and ragged rather than a hard
// tube. The outer shell is broken up into wisps, and the debris cloud into churning dust.
// With DEPTH_CUTOUT defined this draws the depth-only pass: only the dense parts count.
void main() {
    vec3 n = normalize(normal);
    vec3 toEye = normalize(-viewPos);
    float facing = abs(dot(n, toEye));
    float ang = texCoord0.x * 6.2831853;
    // A point on the surface in blocks, turned with the vortex: x, y around it, z up it.
    vec3 p = vec3(cos(ang) * radius, sin(ang) * radius, texCoord0.y);
    vec3 rgb = vertexColor.rgb;
    float alpha = vertexColor.a;

    if (shell == 0) {
        float billows = storms_fbm(p * vec3(0.09, 0.09, 0.07), 4);
        float detail = storms_fbm(p * 0.32 + vec3(7.1, 3.3, 1.9), 3);
        // Thin horizontal striations, wrapping round the funnel and varying slowly along it.
        float striations = storms_ridged(vec3(p.xy * 0.025, p.z * 0.55), 3);
        float cleft = smoothstep(0.35, 0.62, billows);
        // Up close, finer striations and grain show too.
        float near = 1.0 - smoothstep(25.0, 110.0, sphericalVertexDistance);
        float fine = near > 0.0 ? storms_ridged(vec3(p.xy * 0.07, p.z * 1.7) + vec3(19.0), 2) : 0.5;
        rgb *= 0.5 + 0.62 * cleft + 0.22 * (detail - 0.5) - 0.16 * striations - 0.14 * near * (fine - 0.5);
        // Dense through the middle, thinning to a ragged edge.
        alpha *= smoothstep(0.0, 0.38, facing + (billows - 0.5) * 0.7 + (detail - 0.5) * 0.25);
    } else if (shell == 1) {
        float wisp = storms_fbm(p * vec3(0.13, 0.13, 0.09) + vec3(37.0), 5);
        float fine = storms_fbm(p * 0.5 + vec3(5.0), 2);
        rgb *= 0.72 + 0.5 * wisp + 0.1 * (fine - 0.5);
        alpha *= smoothstep(0.5, 0.8, wisp + (fine - 0.5) * 0.2) * smoothstep(0.08, 0.6, facing);
    } else if (shell == 3) {
        // The wall cloud: a lowered, ragged collar of cloud under the storm's base, around the top
        // of the funnel. UV y runs from where the funnel enters it (0) out to its edge (1), where it
        // breaks up into the base.
        float rf = texCoord0.y;
        vec3 q = vec3(cos(ang) * radius, sin(ang) * radius, 0.0);
        float lumps = storms_fbm(q * 0.04 + vec3(0.0, 0.0, 3.0), 5);
        float detail = storms_fbm(q * 0.15 + vec3(11.0, 5.0, 0.0), 3);
        rgb *= 0.55 + 0.6 * lumps + 0.15 * (detail - 0.5);
        // Solid around the funnel, breaking up into ragged scud toward its edge.
        float edge = rf + (lumps - 0.5) * 0.6 + (detail - 0.5) * 0.2;
        alpha *= 1.0 - smoothstep(0.35, 0.95, edge);
    } else {
        float churn = storms_fbm(p * vec3(0.14, 0.14, 0.11) + vec3(73.0), 5);
        float grit = storms_fbm(p * 0.8, 2);
        rgb *= 0.6 + 0.65 * churn + 0.12 * (grit - 0.5);
        alpha *= smoothstep(0.38, 0.72, churn + (grit - 0.5) * 0.15) * smoothstep(0.0, 0.5, facing);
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
