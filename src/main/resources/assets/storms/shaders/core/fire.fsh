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

// Fire's colours by temperature, 0..1: dull red, orange, yellow, near white at the hottest.
vec3 flameColor(float t) {
    vec3 c = mix(vec3(0.6, 0.08, 0.0), vec3(0.95, 0.28, 0.02), smoothstep(0.0, 0.3, t));
    c = mix(c, vec3(1.0, 0.52, 0.09), smoothstep(0.25, 0.55, t));
    c = mix(c, vec3(1.0, 0.76, 0.32), smoothstep(0.55, 0.85, t));
    return mix(c, vec3(1.0, 0.93, 0.75), smoothstep(0.88, 1.0, t));
}

// Written with premultiplied alpha: flames add their own light (rgb) and hide little of what's
// behind them (alpha); smoke, steam and ash hide what's behind them and are lit by the day.
void main() {
    vec2 uv = texCoord0;
    float t = GameTime * 1200.0;
    float burn = vertexColor.r;
    float opacity = vertexColor.a;
    // Daylight, 0 at night: the fire's own light counts for more the darker it is.
    float day = clamp(max(light.r, max(light.g, light.b)), 0.0, 1.0);
    float night = 1.0 - day;
    vec3 rgb;
    float alpha;

    if (part == 0) {
        // One flame: broad and bright at its root, narrowing and breaking up into tongues of
        // turbulence that rise fast, bent by slow swirls that grow with height. Colour b: the
        // sheet's width over its height, so the turbulence is round whatever its shape.
        float aspect = max(0.15, vertexColor.b);
        vec2 p = vec2((uv.x - 0.5) * aspect, uv.y);
        vec3 q = vec3(p * vec2(2.2, 1.4), seed);
        float w1 = storms_fbm(q + vec3(0.0, -t * 1.1, t * 0.15), 4);
        float w2 = storms_fbm(q + vec3(5.2, -t * 1.3, 1.3 + t * 0.15), 4);
        vec2 r = p + (vec2(w1, w2) - 0.5) * vec2(0.55, 0.25) * (0.15 + uv.y);
        float n = storms_fbm(vec3(r.x * 6.0, r.y * 2.4 - t * 2.7, seed + t * 0.45), 5);
        float fine = storms_fbm(vec3(r.x * 18.0, r.y * 7.0 - t * 6.5, seed * 2.0), 2);
        float halfw = aspect * 0.5 * (1.0 - 0.4 * uv.y);
        float across = r.x / max(0.02, halfw);
        float body = exp(-across * across * 1.7);
        float field = body * (0.42 + 1.1 * n + 0.3 * (fine - 0.5)) - pow(uv.y, 0.9) * 1.05 - 0.1;
        field *= 0.75 + 0.4 * burn;
        field *= smoothstep(0.0, 0.08, uv.y + (n - 0.5) * 0.06);
        field *= 1.0 - smoothstep(0.8, 1.0, uv.y);
        if (field <= 0.0) {
            discard;
        }
        float mask = smoothstep(0.0, 0.2, field) * opacity;
        float temp = smoothstep(0.0, 0.9, field) * (1.0 - 0.3 * uv.y);
        // Glowing gas: it adds its light, and only its dense, hot core hides much of what's
        // behind. By day its light is no brighter than the sky's, so it hides more of it, and
        // even its thin edges glow orange rather than dull red.
        float shown = mix(temp, 0.3 + 0.7 * temp, day * 0.6);
        rgb = flameColor(shown) * (0.35 + 0.75 * temp) * mask;
        alpha = mask * mix(0.65 * pow(temp, 1.3), 0.2 + 0.65 * temp, day);
    } else if (part == 7) {
        // A fireball. Colour g 0: a meteor's head, a blinding white core in an orange glow,
        // seething. g 1: the fireball of an impact, a turbulent ball of flame darkening to smoke
        // as it cools (r: how hot it still is).
        vec2 p = uv - 0.5;
        float r = length(p) * 2.0;
        if (vertexColor.g < 0.5) {
            float n = storms_fbm(vec3(p * 6.0 + seed, t * 4.0), 4);
            float rr = r * (0.85 + 0.3 * n);
            float core = exp(-rr * rr * 14.0);
            float glow = exp(-rr * rr * 4.0);
            vec3 c = mix(vec3(1.0, 0.45, 0.12), vec3(1.0, 0.97, 0.88), clamp(core * 1.6, 0.0, 1.0));
            rgb = c * (core * 2.2 + glow * (0.75 + 0.5 * day)) * opacity;
            // Brighter than the daytime sky: its core hides the sky behind it, and its glow too by day.
            alpha = clamp(core * (0.6 + 0.4 * day) + glow * 0.35 * day, 0.0, 1.0) * opacity;
        } else {
            float n = storms_fbm(vec3(p * 3.2 + seed, t * 0.7), 5);
            float lumps = storms_fbm(vec3(p * 7.0 - seed, t * 1.3), 3);
            float edge = r + (n - 0.5) * 0.6 + (lumps - 0.5) * 0.2;
            float shape = 1.0 - smoothstep(0.55, 1.0, edge);
            if (shape < 0.01) {
                discard;
            }
            float temp = clamp(burn * (1.15 - 0.6 * r) * (0.55 + 0.7 * n), 0.0, 1.0);
            vec3 smokeCol = vec3(0.12, 0.1, 0.09) * (0.7 + 0.5 * n) * light;
            vec3 c = mix(smokeCol, flameColor(temp) * (0.6 + 0.9 * temp), smoothstep(0.08, 0.35, temp));
            alpha = shape * opacity * (0.55 + 0.4 * (1.0 - burn));
            rgb = c * shape * opacity;
        }
    } else if (part == 9 || part == 10) {
        // Incandescent lava: a clot of spatter or a lava bomb, blurred into a streak along its
        // flight as the eye sees it, or (colour b 1) the glow its light makes in the air around a
        // fountain. Colour r: how hot it still is; g: 1 for a bomb, a dark skin cracked over its
        // glow; b: the share of the streak's length its round head takes.
        float headShare = vertexColor.b;
        bool water = part == 10;
        if (headShare > 0.99) {
            vec2 p = uv - 0.5;
            float g = exp(-dot(p, p) * 14.0);
            if (water) {
                // Mist off the jets: fine spray hanging in the air.
                float n = storms_fbm(vec3(uv * 3.0, seed + t * 1.5), 3);
                float m = g * smoothstep(0.3, 0.7, n) * opacity * 0.45;
                rgb = vec3(0.86, 0.9, 0.93) * light * m;
                alpha = m;
            } else {
                // The glow around a fountain: added light, far stronger at night.
                rgb = flameColor(0.45 + 0.35 * burn) * g * (0.05 + 0.55 * night) * opacity;
                alpha = 0.0;
            }
        } else {
            // In half-widths: the head's centre at v = 1, the tail's end at vEnd.
            float vEnd = 2.0 / max(headShare, 0.02);
            float u = (uv.x - 0.5) * 2.0;
            float v = uv.y * vEnd;
            // One octave of noise is enough for a clot this size, and keeps hundreds of them cheap.
            float n = storms_noise(vec3(uv.x * 2.5, uv.y * 4.0, seed + t * 2.0));
            float d;
            float coverage;
            if (v < 1.0 || vEnd <= 2.0) {
                d = length(vec2(u, v - 1.0));
                coverage = 1.0;
            } else {
                float k = (v - 1.0) / max(0.01, vEnd - 1.0);
                d = abs(u) / mix(1.0, 0.35, k);
                // Blurred along its flight, the tail is the clot's passing: thinner and fainter.
                coverage = mix(0.85, 0.08, k);
            }
            float body = 1.0 - smoothstep(0.55, 1.0, d + (n - 0.5) * 0.3);
            if (body < 0.02) {
                discard;
            }
            float temp = clamp(burn * (0.85 + 0.25 * n) * (1.0 - 0.3 * smoothstep(0.3, 1.0, d)), 0.0, 1.0);
            vec3 hot = flameColor(temp) * (0.45 + 1.0 * temp);
            // Cooling, it skins over dark red, then near black.
            vec3 cold = vec3(0.07, 0.04, 0.03) * light + flameColor(0.0) * 0.25 * temp;
            vec3 c = mix(cold, hot, smoothstep(0.18, 0.5, temp));
            if (vertexColor.g > 0.5) {
                // A bomb: a skin of dark lava over the glow inside, torn open where it's hottest.
                float skin = smoothstep(0.35, 0.65, n + (0.6 - burn) * 1.2 + d * 0.3);
                c = mix(hot, vec3(0.08, 0.06, 0.05) * light + flameColor(0.0) * 0.15, skin);
            }
            if (water) {
                // A jet of water forced through a crack: white where it's broken up into spray,
                // clearer in its core.
                c = mix(vec3(0.62, 0.74, 0.8), vec3(0.9, 0.93, 0.95), smoothstep(0.35, 0.8, d + n * 0.3)) * light;
                coverage *= 0.8;
            }
            float a = body * coverage * opacity;
            rgb = c * a;
            alpha = a;
        }
    } else if (part == 8) {
        // A meteor's train: glowing ionised air, white behind the head, orange, fading to red.
        // UV y runs from the head (0) to the tail (1).
        float across = abs(uv.x - 0.5) * 2.0;
        float n = storms_fbm(vec3(uv.x * 3.0, uv.y * 9.0 - t * 5.0, seed), 4);
        float core = exp(-across * across * 7.0) * pow(1.0 - uv.y, 1.6);
        float glow = exp(-across * across * 1.6) * pow(1.0 - uv.y, 2.6);
        vec3 c = mix(vec3(1.0, 0.38, 0.08), vec3(1.0, 0.92, 0.75), clamp(core * 1.4, 0.0, 1.0));
        rgb = c * (core * 1.5 + glow * 0.6) * (0.65 + 0.6 * n) * opacity;
        // By day the sky is as bright as its glow: its hot core hides the sky behind, so it shows.
        alpha = clamp(core * (0.25 + 0.5 * day), 0.0, 1.0) * opacity;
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
        if (vertexColor.b > 0.5) {
            // Snow: an avalanche's powder cloud, white with blue-grey shadows.
            ash = mix(vec3(0.62, 0.67, 0.76), vec3(0.97, 0.98, 1.0), clamp(lit - 0.3, 0.0, 1.0)) * light;
        }
        ash += vec3(0.9, 0.25, 0.03) * burn * smoothstep(0.1, 0.5, p.y + 0.3) * (0.5 + 0.5 * lumps);
        alpha = shape * opacity;
        rgb = ash * alpha;
    } else if (part == 4) {
        // The burning ground under the flames: a dull glow, speckled with embers and little
        // flames flaring and dying among the grass and litter.
        vec2 p = uv - 0.5;
        float d = length(p) * 2.0;
        float falloff = pow(max(0.0, 1.0 - d), 1.4);
        float spots = smoothstep(0.6, 0.78, storms_fbm(vec3(uv * 11.0 + seed, t * 0.35), 3));
        float sparks = smoothstep(0.7, 0.85, storms_noise(vec3(uv * 26.0 - seed, t * 1.7)));
        float flicker = 0.7 + 0.3 * storms_noise(vec3(seed, t * 5.0, 0.0));
        float g = (0.28 * falloff + (1.3 * spots + 0.9 * sparks) * falloff) * burn * flicker;
        rgb = flameColor(0.35 + 0.5 * spots) * g * (0.6 + 0.6 * night) * opacity;
        alpha = 0.0;
    } else if (part == 6) {
        // The fire's light in the smoke over it: a great orange glow in the haze, brightest low
        // down over the flames, its brightness shifting as the smoke rolls. At night it's the
        // brightest thing in the sky.
        vec2 p = uv - 0.5;
        float r = length(p * vec2(1.0, 1.25)) * 2.0;
        float n = storms_fbm(vec3(uv * 2.6 + seed, t * 0.06 + seed), 4);
        float g = pow(max(0.0, 1.0 - r), 1.6) * (0.45 + 0.8 * n);
        // UV y runs down the sprite, so p.y > 0 is its lower half.
        g *= 0.6 + 0.6 * smoothstep(-0.4, 0.4, p.y);
        vec3 c = mix(vec3(0.55, 0.1, 0.01), vec3(1.0, 0.42, 0.08), clamp(g * 1.4, 0.0, 1.0));
        rgb = c * g * burn * (0.18 + 0.82 * night) * opacity;
        // A little smoke in it, dimming what's behind by day.
        alpha = g * 0.25 * day * opacity;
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
        // Lit orange from the flames beneath, and at night glowing with their light far up.
        if (!steam) {
            rgb += vec3(0.75, 0.25, 0.04) * burn * exp(-uv.y * (night > 0.5 ? 2.2 : 5.0)) * (0.35 + 0.9 * night);
        }
        alpha = density * opacity;
        rgb *= alpha;
    }

    // A meteor and its trails are high in the sky, above the haze near the ground that the fog is.
    bool high = part == 8 || (part == 7 && vertexColor.g < 0.5) || (part == 1 && vertexColor.b > 0.5);
    float thin = high ? 0.03 : 1.0;
    float fog = storms_fog(sphericalVertexDistance * thin, cylindricalVertexDistance * thin);
    float keep = part == 0 ? 1.0 - fog * 0.6 : 1.0;
    fragColor = vec4(mix(rgb, FogColor.rgb * alpha, part == 0 ? 0.0 : fog * FogColor.a) * keep, alpha * keep);
}
