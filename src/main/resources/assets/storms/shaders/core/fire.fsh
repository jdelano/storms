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

// Fire's colours, from the dull red at the tips of the flames to the yellow-white at their roots.
vec3 flameColor(float heat) {
    vec3 c = mix(vec3(0.45, 0.04, 0.0), vec3(0.95, 0.25, 0.02), smoothstep(0.0, 0.35, heat));
    c = mix(c, vec3(1.0, 0.58, 0.1), smoothstep(0.3, 0.65, heat));
    return mix(c, vec3(1.0, 0.92, 0.62), smoothstep(0.65, 1.0, heat));
}

// Written with premultiplied alpha: flames add their own light (rgb) and hide little of what's
// behind them (alpha); smoke, steam and ash hide what's behind them and are lit by the day.
void main() {
    vec2 uv = texCoord0;
    float t = GameTime * 1200.0;
    float burn = vertexColor.r;
    float opacity = vertexColor.a;
    vec3 rgb;
    float alpha;

    if (part == 0) {
        // Turbulence rising through the flame, breaking its top into tongues that lick upward
        // and its sides into flickering edges.
        float n = storms_fbm(vec3(uv.x * 3.2 + seed, uv.y * 2.4 - t * 2.6, t * 0.7 + seed), 5);
        float m = storms_fbm(vec3(uv.x * 7.0 - seed, uv.y * 5.0 - t * 4.2, t * 1.3), 3);
        float wobble = (n - 0.5) * 0.55 * uv.y;
        float across = abs(uv.x - 0.5 + wobble) * 2.0;
        // A broad body of flame, breaking up into tongues toward the top.
        float width = 1.0 - 0.6 * pow(uv.y, 1.4);
        float body = 1.0 - smoothstep(width * 0.6, width, across + (m - 0.5) * 0.35);
        float flame = body * (n * 1.3 + m * 0.45 - pow(uv.y, 1.3) * 1.0 + 0.12) * (0.75 + 0.45 * burn);
        flame *= smoothstep(0.0, 0.06, uv.y + (m - 0.5) * 0.08);
        float heat = clamp(flame * 1.9, 0.0, 1.0);
        if (heat < 0.02) {
            discard;
        }
        vec3 c = flameColor(heat * (1.0 - 0.35 * uv.y));
        // Bright, so mostly light added; the tips darken toward soot.
        rgb = c * heat * 1.25 * opacity;
        alpha = heat * 0.3 * opacity + smoothstep(0.55, 1.0, uv.y) * heat * 0.25;
        rgb = mix(rgb, vec3(0.05, 0.03, 0.02) * alpha, smoothstep(0.7, 1.0, uv.y) * 0.6);
    } else if (part == 5) {
        // A billow of a pyroclastic flow: a boiling, cauliflower-headed puff of ash, lit from
        // above, glowing red-hot low down where it's fresh.
        vec2 p = uv - 0.5;
        float r = length(p) * 2.0;
        float n = storms_fbm(vec3(uv * 3.0 + seed, t * 0.35 + seed), 5);
        float lumps = storms_fbm(vec3(uv * 7.0 - seed, t * 0.6), 3);
        float shape = 1.0 - smoothstep(0.55, 1.0, r + (n - 0.5) * 0.6 + (lumps - 0.5) * 0.25);
        if (shape < 0.01) {
            discard;
        }
        float lit = 0.55 + 0.6 * clamp(0.5 - p.y + (n - 0.5) * 0.6, 0.0, 1.0);
        vec3 ash = mix(vec3(0.24, 0.21, 0.19), vec3(0.5, 0.47, 0.44), vertexColor.g) * lit * light;
        ash += vec3(0.9, 0.25, 0.03) * burn * smoothstep(0.1, 0.5, p.y + 0.3) * (0.5 + 0.5 * lumps);
        alpha = shape * opacity;
        rgb = ash * alpha;
    } else if (part == 4) {
        // The glow of the flames on the ground beneath them: light added, flickering.
        float d = length(uv - 0.5) * 2.0;
        float flicker = 0.75 + 0.25 * storms_noise(vec3(seed, t * 6.0, 0.0));
        float g = pow(max(0.0, 1.0 - d), 2.0) * burn * flicker;
        rgb = vec3(1.0, 0.38, 0.07) * g * 0.7 * opacity;
        alpha = 0.0;
    } else if (part == 3) {
        // The cloud of smoke and ash over the fire: a billowing deck spread out aloft, brown-black
        // over a burning fire, paler grey over one rain is putting out.
        vec2 p = uv - 0.5;
        float n = storms_fbm(vec3(uv * 3.0 + seed, t * 0.04), 5);
        float edge = 1.0 - smoothstep(0.22, 0.5, length(p) + (n - 0.5) * 0.15);
        float density = smoothstep(0.34, 0.66, n) * edge;
        vec3 tone = mix(vec3(0.2, 0.17, 0.15), vec3(0.46, 0.45, 0.44), vertexColor.g);
        rgb = tone * (0.75 + 0.35 * n) * light;
        alpha = density * opacity;
        rgb *= alpha;
    } else {
        // Smoke (or steam), billowing up the sheet: thick near the fire, spreading and thinning.
        bool steam = part == 2;
        float rise = steam ? 1.1 : 0.55;
        float n = storms_fbm(vec3(uv.x * 2.6 + seed, uv.y * 3.2 - t * rise, t * 0.18 + seed), 5);
        float across = abs(uv.x - 0.5) * 2.0;
        float edge = 1.0 - smoothstep(0.35, 1.0, across + (n - 0.5) * 0.5);
        float density = (steam ? smoothstep(0.2, 0.6, n) : smoothstep(0.32, 0.72, n)) * edge;
        density *= smoothstep(0.0, 0.12, uv.y) * (1.0 - smoothstep(steam ? 0.7 : 0.55, 1.0, uv.y));
        vec3 low = steam ? vec3(0.78, 0.78, 0.79) : mix(vec3(0.17, 0.14, 0.12), vec3(0.27, 0.25, 0.24), vertexColor.g);
        vec3 high = steam ? vec3(0.5, 0.48, 0.47) : mix(vec3(0.36, 0.34, 0.32), vec3(0.33, 0.31, 0.3), vertexColor.g);
        rgb = mix(low, high, smoothstep(0.1, 0.8, uv.y)) * (0.8 + 0.35 * n) * light;
        // Lit orange from the flames beneath.
        if (!steam) {
            rgb += vec3(0.55, 0.2, 0.04) * burn * exp(-uv.y * 7.0);
        }
        alpha = density * opacity;
        rgb *= alpha;
    }

    float fog = storms_fog(sphericalVertexDistance, cylindricalVertexDistance);
    float keep = part == 0 ? 1.0 - fog * 0.6 : 1.0;
    fragColor = vec4(mix(rgb, FogColor.rgb * alpha, part == 0 ? 0.0 : fog * FogColor.a) * keep, alpha * keep);
}
