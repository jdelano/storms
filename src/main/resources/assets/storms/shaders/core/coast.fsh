#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:globals.glsl>
#moj_import <storms:noise.glsl>

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec2 texCoord0;
in vec4 vertexColor;
in vec3 light;
in vec3 normal;
in vec3 viewPos;
in float flowAngle;
flat in int part;

out vec4 fragColor;

// A tsunami's water. Over the sea it's deep blue-green, greener and cloudier in the shallows where
// it's stirred up the bottom; over the land it's a brown torrent thick with mud and debris. It
// reflects the sky, more so at a glancing angle. Foam streams along with the current in streaks
// and patches, and where the front is steep and breaking, or the water runs fast and shallow, it's
// churning white water. The surface is roughened by small waves running with the flow.
void main() {
    float t = GameTime * 1200.0;
    float foam = vertexColor.r;
    float stir = vertexColor.g;
    float mud = smoothstep(0.65, 1.0, stir);
    float deep = 1.0 - clamp(stir / 0.6, 0.0, 1.0);
    float speed = vertexColor.b;
    float shown = vertexColor.a;
    vec2 dir = vec2(cos(flowAngle), sin(flowAngle));
    vec2 p = texCoord0;
    // Along the flow and across it, so the detail streams with the water.
    vec2 q = vec2(dot(p, dir), dot(p, vec2(-dir.y, dir.x)));
    float run = t * (0.3 + 9.0 * speed);

    // Small waves roughen the surface: tilt the normal by the slope of a noise field.
    float e = 0.35;
    float h0 = storms_fbm(vec3(q.x * 0.45 - run * 0.5, q.y * 0.6, t * 0.4), 4);
    float hx = storms_fbm(vec3((q.x + e) * 0.45 - run * 0.5, q.y * 0.6, t * 0.4), 4);
    float hz = storms_fbm(vec3(q.x * 0.45 - run * 0.5, (q.y + e) * 0.6, t * 0.4), 4);
    float rough = 0.6 + 1.4 * min(1.0, speed * 2.0 + foam);
    vec3 n = normalize(normal + vec3((h0 - hx) * dir.x - (h0 - hz) * dir.y, 0.0, (h0 - hx) * dir.y + (h0 - hz) * dir.x) * rough);
    vec3 toEye = normalize(-viewPos);
    float facing = clamp(dot(n, toEye), 0.0, 1.0);
    float fresnel = 0.03 + 0.97 * pow(1.0 - facing, 5.0);

    vec3 deepCol = vec3(0.09, 0.2, 0.33);
    vec3 shelfCol = vec3(0.13, 0.32, 0.36);
    // Muddy water swirls, darker and lighter as the silt boils up in it.
    float swirl = storms_fbm(vec3(p * 0.12 + dir * run * 0.08, t * 0.12), 4);
    vec3 mudCol = vec3(0.27, 0.22, 0.15) * (0.7 + 0.35 * h0 + 0.35 * swirl);
    vec3 body = mix(shelfCol, deepCol, smoothstep(0.0, 1.0, deep));
    body = mix(body, mudCol, mud);
    vec3 sky = mix(FogColor.rgb, vec3(0.55, 0.62, 0.7), 0.3);
    vec3 col = mix(body, sky, fresnel * (1.0 - 0.5 * mud)) * light;
    // A glint off the waves where they face up into the light.
    col += vec3(0.9, 0.9, 0.85) * pow(max(0.0, n.y), 40.0) * 0.08 * light;

    // Foam: a lace of thin lines, as the bubbles gather along the edges of the cells the water
    // churns in, drawn out along the current; and where it breaks, dense churning white water.
    vec2 lp = vec2(q.x * 0.22 - run * 0.35, q.y * 0.5);
    vec2 cells = storms_cells(lp + vec2(storms_noise(vec3(lp * 0.7, 1.0)), storms_noise(vec3(lp * 0.7, 5.0))) * 0.8);
    float lines = 1.0 - smoothstep(0.0, 0.06 + 0.12 * foam, cells.y - cells.x);
    float churn = storms_fbm(vec3(p * 0.5 + dir * run * 0.3, t * 1.1), 4);
    float cover = clamp(foam, 0.0, 1.0);
    float white = smoothstep(1.05 - cover, 1.2 - cover, 0.5 * churn + 0.55 * lines + 0.2 * h0);
    float lace = lines * smoothstep(0.03, 0.3, speed + 0.4 * cover) * (1.0 - white) * smoothstep(0.35, 0.6, churn) * (1.0 - 0.8 * mud);
    vec3 foamCol = vec3(0.9, 0.92, 0.93) * (0.82 + 0.25 * churn) * light;
    col = mix(col, foamCol, white);
    col = mix(col, foamCol * 0.85, lace * 0.35);

    float alpha = (mix(0.82, 0.97, max(1.0 - deep, mud)) + white * 0.2) * shown;
    if (alpha < 0.01) {
        discard;
    }
    float fog = storms_fog(sphericalVertexDistance, cylindricalVertexDistance);
    fragColor = vec4(mix(col, FogColor.rgb, fog * FogColor.a), clamp(alpha, 0.0, 1.0));
}
