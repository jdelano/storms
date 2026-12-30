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
in float seed;
flat in int part;

out vec4 fragColor;

// Molten rock's glow, by temperature: dull red, cherry, orange, yellow, near white.
vec3 incandescence(float t) {
    vec3 c = mix(vec3(0.28, 0.02, 0.0), vec3(0.75, 0.08, 0.01), smoothstep(0.0, 0.3, t));
    c = mix(c, vec3(1.0, 0.36, 0.03), smoothstep(0.25, 0.6, t));
    c = mix(c, vec3(1.0, 0.7, 0.2), smoothstep(0.55, 0.85, t));
    return mix(c, vec3(1.0, 0.93, 0.7), smoothstep(0.85, 1.0, t));
}

// Basalt crust: near black, a dull sheen on the ropy folds, lit by the day.
vec3 crust(vec2 p, float n) {
    float folds = storms_ridged(vec3(p * vec2(1.2, 2.6), seed), 3);
    return vec3(0.055, 0.048, 0.045) * (0.7 + 0.6 * n) + vec3(0.05, 0.045, 0.04) * folds;
}

void main() {
    float t = GameTime * 1200.0;
    vec2 uv = texCoord0;
    float heat = vertexColor.g;
    float speed = vertexColor.r;
    float front = vertexColor.b;
    vec3 rgb;
    float alpha = vertexColor.a;
    vec3 glow = vec3(0.0);

    if (part == 2) {
        // The fountain: a jet of incandescent spatter, ragged and pulsing.
        float n = storms_fbm(vec3(uv.x * 4.0 + seed, uv.y * 3.0 - t * 3.5, t * 0.8), 4);
        float across = abs(uv.x - 0.5) * 2.0;
        float width = 0.95 - 0.5 * uv.y + (n - 0.5) * 0.5;
        float body = 1.0 - smoothstep(width * 0.55, width, across);
        float blobs = smoothstep(0.45, 0.75, storms_fbm(vec3(uv.x * 9.0, uv.y * 7.0 - t * 5.0, seed), 3));
        float m = body * (0.55 + 0.6 * n) * (1.0 - smoothstep(0.55, 1.0, uv.y)) + blobs * body * 0.5;
        if (m < 0.05) {
            discard;
        }
        float temp = clamp(m * 1.2 * (1.0 - 0.5 * uv.y), 0.0, 1.0);
        glow = incandescence(temp) * 1.3;
        rgb = mix(vec3(0.05, 0.03, 0.02), glow, smoothstep(0.1, 0.4, m));
        alpha *= smoothstep(0.05, 0.35, m);
    } else {
        // Lava: a glowing river in the middle, crusting over toward the edges as it cools, the
        // crust breaking into plates that drift with the flow, glowing between them; the edges
        // a levee of dark, cooled rock with red cracks. Lumpy, lobed edges and toes at the front.
        vec2 p;
        float across;
        float centre;
        if (part == 1) {
            // A lava lake: churning in cells, crust plates jostling over it.
            p = uv * 0.35;
            across = 0.0;
            centre = 1.0;
        } else {
            across = abs(uv.x - 0.5) * 2.0;
            p = vec2(uv.x * 4.0, uv.y * 0.6 - t * (0.15 + 0.6 * speed) * 0.6);
            centre = 1.0 - across;
        }
        float n = storms_fbm(vec3(p * 1.7, seed + t * 0.05), 4);
        // Lumpy edges.
        float edge = across + (n - 0.5) * 0.35 + front * 0.25 * storms_noise(vec3(uv * vec2(3.0, 1.5), seed));
        if (part == 0 && edge > 1.0) {
            discard;
        }
        // How much of the flow is still open, molten channel: narrower as it cools.
        float open = heat * (part == 1 ? 1.0 : 1.0 - smoothstep(0.15 + 0.45 * heat, 0.4 + 0.45 * heat, edge));
        // Plates of crust riding on the melt; the cracks between them glow.
        vec2 plates = storms_cells(p * vec2(1.4, 1.0) + vec2(0.0, part == 1 ? t * 0.02 : 0.0) + seed);
        float crack = 1.0 - smoothstep(0.0, 0.09 + 0.12 * open, plates.y - plates.x);
        float melt = smoothstep(0.3, 0.7, open + 0.3 * (n - 0.5));
        // The melt itself: hottest in the middle, oozing along in streaks drawn out by the flow,
        // swirling slowly, with darker skins forming and tearing on it.
        float swirl = storms_fbm(vec3(p * 3.1 + vec2(0.0, -t * 0.12), seed * 1.7 + t * 0.03), 4);
        float streaks = part == 1 ? swirl : storms_fbm(vec3(p.x * 5.0, p.y * 0.9 - t * 0.25 * (0.3 + speed), seed + 4.0), 4);
        float skin = smoothstep(0.55, 0.75, storms_fbm(vec3(p * 2.2 - vec2(0.0, t * 0.08), seed + 9.0), 3));
        float temp = clamp(0.45 + 0.55 * melt * (0.55 + 0.35 * swirl + 0.3 * streaks) * (0.75 + 0.25 * centre) - 0.25 * skin * melt, 0.0, 1.0);
        vec3 molten = incandescence(temp);
        // Cracks glow redder as the lava cools; cold rock's cracks barely at all.
        vec3 cracks = incandescence(0.25 + 0.5 * heat) * crack * smoothstep(0.02, 0.4, heat + open * 0.5);
        float covered = 1.0 - melt;
        vec3 rock = crust(p, n);
        glow = mix(molten, cracks, covered);
        rgb = rock * light * covered + glow;
        // The front: a skin cracking open as it bulges forward.
        rgb += incandescence(0.6) * front * crack * heat * 0.8;
        alpha *= part == 0 ? 1.0 - smoothstep(0.85, 1.0, edge) : 1.0;
    }

    float fog = storms_fog(sphericalVertexDistance, cylindricalVertexDistance);
    // Glowing lava shows through haze further than lit rock does.
    float keep = 1.0 - fog * 0.7;
    fragColor = vec4(mix(FogColor.rgb, rgb, keep), alpha);
}
