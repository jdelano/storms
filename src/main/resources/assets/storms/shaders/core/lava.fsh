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

    if (part == 5) {
        // A landslide's or avalanche's moving mass: rubble (or snow) churning and tumbling as it
        // pours downhill. UV: across 0..1, along in blocks. Colour r: its speed, in 4ths of a block
        // a tick; b: 1 for snow.
        bool snow = vertexColor.b > 0.5;
        float across = abs(uv.x - 0.5) * 2.0;
        float run = speed * 4.0 * 20.0;
        vec2 p = vec2(uv.x * 3.5, uv.y * 0.7 - t * run * 0.7);
        float n = storms_fbm(vec3(p * 1.5, seed + t * 1.5), 4);
        float churn = storms_fbm(vec3(p * 4.0, seed * 2.0 + t * 3.0), 3);
        vec2 rocks = storms_cells(p * 2.2 + seed);
        float rock = smoothstep(0.12, 0.05, rocks.x) * (snow ? 0.0 : 1.0);
        vec3 c;
        if (snow) {
            c = mix(vec3(0.6, 0.66, 0.76), vec3(0.98, 0.99, 1.0), smoothstep(0.3, 0.75, n * 0.7 + churn * 0.5));
        } else {
            c = mix(vec3(0.2, 0.15, 0.1), vec3(0.5, 0.42, 0.32), smoothstep(0.25, 0.8, n * 0.7 + churn * 0.4));
            c = mix(c, vec3(0.45, 0.44, 0.42) * (0.7 + 0.4 * churn), rock);
        }
        float edge = across + (n - 0.5) * 0.45;
        alpha *= 1.0 - smoothstep(0.7, 1.0, edge);
        if (alpha < 0.04) {
            discard;
        }
        rgb = c * light;
    } else if (part == 4) {
        // Cracks opening in the ground over a sinkhole: dark, jagged and branching, spreading out
        // from the middle. UV: blocks from the middle. Colour r: how far they reach, in 32nds.
        vec2 p = uv;
        float reach = vertexColor.r * 32.0;
        float r = length(p);
        vec2 big = storms_cells((p + (vec2(storms_noise(vec3(p * 0.3, seed)), storms_noise(vec3(p * 0.3, seed + 7.0))) - 0.5) * 2.0) * 0.42 + seed);
        vec2 small = storms_cells(p * 1.25 - seed);
        float line = 1.0 - smoothstep(0.0, 0.05, big.y - big.x);
        float fine = (1.0 - smoothstep(0.0, 0.04, small.y - small.x)) * smoothstep(reach * 0.95, reach * 0.2, r);
        float inside = 1.0 - smoothstep(reach * 0.7, reach, r + (storms_noise(vec3(p * 0.5, seed)) - 0.5) * 3.0);
        float crack = max(line, fine * 0.7) * inside;
        if (crack < 0.05) {
            discard;
        }
        rgb = vec3(0.035, 0.03, 0.025);
        alpha *= crack * 0.92;
    } else if (part == 3) {
        // The flow's banks and front: a slope of rubbly, cooling crust, glowing through its
        // cracks where it's freshest and near the top, darker down toward the ground. UV: along
        // the flow in blocks, and down the bank in blocks.
        vec2 p = vec2(uv.x * 0.9, uv.y * 1.4 - t * 0.02 * speed);
        float n = storms_fbm(vec3(p * 2.2, seed), 4);
        vec2 cells = storms_cells(p * 1.7 + seed);
        float crack = 1.0 - smoothstep(0.0, 0.1 + 0.08 * heat, cells.y - cells.x);
        float hot = heat * (0.3 + 0.7 * front) * exp(-uv.y * 1.1);
        glow = incandescence(0.25 + 0.5 * heat * (0.5 + 0.5 * front)) * crack * hot;
        rgb = crust(p, n) * light * (1.0 - 0.6 * crack * hot) + glow;
    } else if (part == 2) {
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
    } else if (part == 1) {
        // A lava lake, as the real ones look: a skin of dark, cooling crust broken into plates that
        // drift slowly across it, their seams glowing orange-red, wider and brighter where the plates
        // pull apart; patches of open, churning melt where the crust has foundered, more of them the
        // hotter it is; and a ragged band of bright lava fretting and spattering against the shore.
        // UV: blocks (offset by 50). Colour g: heat; b: how far out toward the shore, 0..1.
        vec2 q = uv - 50.0;
        float rf = front;
        vec2 driftDir = vec2(cos(seed * 2.3), sin(seed * 2.3));
        vec2 p = q * 0.2 + driftDir * t * 0.012;
        float n = storms_fbm(vec3(p * 1.3, seed), 4);
        vec2 warp = vec2(n, storms_noise(vec3(p * 1.7, seed + 3.0))) - 0.5;
        vec2 plates = storms_cells((p + warp * 0.8) * 1.1 + seed);
        // Some plates are big rafts, cut only by the larger seams.
        vec2 rafts = storms_cells((p + warp * 1.2) * 0.45 + seed + 17.0);
        float big = smoothstep(0.45, 0.6, storms_fbm(vec3(p * 0.5, seed + 31.0), 2));
        float gap = mix(plates.y - plates.x, rafts.y - rafts.x, big);
        // Spreading zones, where the plates pull apart and the seams open wide.
        float spread = smoothstep(0.55, 0.75, storms_fbm(vec3(p * 0.7, seed + 8.0), 3));
        float seamWidth = 0.025 + 0.09 * spread * heat;
        float seam = 1.0 - smoothstep(0.0, seamWidth, gap);
        float seamHalo = 1.0 - smoothstep(0.0, seamWidth * 3.0 + 0.06, gap);
        // Foundered crust: open melt, mostly toward the middle where the lava wells up.
        float openNoise = storms_fbm(vec3(q * 0.07 + driftDir * t * 0.004, seed + 13.0 + t * 0.01), 4);
        float openAmount = heat * heat * (0.35 + 0.45 * (1.0 - smoothstep(0.0, 0.6, rf)));
        float open = smoothstep(0.74 - 0.3 * openAmount, 0.79 - 0.3 * openAmount, openNoise + (n - 0.5) * 0.08) * step(0.12, heat);
        // The melt churns, with dark skins forming and tearing on it.
        float swirl = storms_fbm(vec3(q * 0.18 + vec2(t * 0.05, -t * 0.03), seed * 1.7 + t * 0.06), 4);
        float skinNoise = storms_ridged(vec3(q * 0.22 - vec2(0.0, t * 0.04), seed + 9.0 + t * 0.03), 3);
        float skin = smoothstep(0.55, 0.8, skinNoise);
        float meltTemp = 0.4 + 0.38 * swirl + 0.1 * heat - 0.18 * skin;
        vec3 melt = mix(incandescence(meltTemp), crust(p, n) * light * 0.8 + incandescence(0.28) * 0.35, skin * 0.8);
        // Where crust tears open the edge of the hole is brightest.
        float tear = smoothstep(0.66 - 0.3 * openAmount, 0.74 - 0.3 * openAmount, openNoise) - open;
        melt += incandescence(0.7) * max(0.0, tear) * 0.6;
        // The crust: near black basalt, a dull sheen on its folds, faintly red through its thinnest
        // parts beside the seams.
        float age = storms_fbm(vec3(p * 0.9, seed + 41.0), 2);
        vec3 rock = crust(p * 3.0, n) * light * (0.8 + 0.5 * age);
        vec3 seamGlow = incandescence(0.42 + 0.18 * heat + 0.15 * spread * heat) * seam;
        vec3 throughCrust = incandescence(0.2) * (seamHalo * 0.35 + 0.08 * age) * heat;
        vec3 surface = rock + seamGlow + throughCrust;
        surface = mix(surface, melt, open);
        // The shore: lava pushing against the rock, bright and spattering, under a ragged rim of
        // spatter cooled onto the edge.
        float ragged = (storms_noise(vec3(q * 0.35, seed + 2.0)) - 0.5) * 0.12 + (n - 0.5) * 0.06;
        float shore = smoothstep(0.84, 0.95, rf + ragged) * smoothstep(0.1, 0.5, heat);
        float fret = storms_fbm(vec3(q * 0.6, t * 0.9 + seed), 3);
        surface = mix(surface, incandescence(0.55 + 0.2 * fret * heat), shore * (0.55 + 0.45 * fret));
        float rim = smoothstep(0.95, 1.0, rf + ragged);
        surface = mix(surface, crust(p * 4.0, n) * light + incandescence(0.35) * 0.3 * heat * fret, rim);
        if (rf + ragged * 0.5 > 1.02) {
            discard;
        }
        rgb = surface;
        glow = seamGlow + melt * open;
    } else {
        // A lava flow as a real channelled flow looks: a river of orange melt down the middle,
        // drawn out into streaks along the flow by the shear, dark skins forming on it and
        // streaming with it in folds, rafts of torn crust riding down; thin bright seams along its
        // margins where it shears past the levees; and levees of dark, rubbly crust either side,
        // glowing through their cracks. The cooler it is, the narrower the channel and the more of
        // it crusts over, until a stopped flow is dark rock veined with red. Lumpy, lobed edges and
        // a skin cracking open over the bulging front.
        float across = abs(uv.x - 0.5) * 2.0;
        float flowT = t * (0.15 + 0.6 * speed) * 0.6;
        vec2 p = vec2(uv.x * 4.0, uv.y * 0.6 - flowT);
        float n = storms_fbm(vec3(p * 1.7, seed + t * 0.05), 4);
        float edge = across + (n - 0.5) * 0.35 + front * 0.25 * storms_noise(vec3(uv * vec2(3.0, 1.5), seed));
        edge = min(edge, 1.0);
        // The open channel, narrowing as the flow cools.
        float channelHalf = 0.05 + 0.27 * heat;
        float channel = (1.0 - smoothstep(channelHalf - 0.12, channelHalf, edge)) * step(0.06, heat);
        // The melt moves fastest in the middle, and the shear draws it out into streaks.
        float centre = 1.0 - across * across;
        // One speed for all of it: a speed varying across would shear the pattern without end.
        float run = flowT;
        vec2 sw = vec2(storms_noise(vec3(uv.x * 2.0, uv.y * 0.2 - run, seed + 2.0)), 0.0) - 0.5;
        float streaks = storms_fbm(vec3(uv.x * 8.0 + sw.x * 1.5, uv.y * 0.1 - run * 0.5, seed + 4.0), 4);
        float folds = storms_fbm(vec3(uv.x * 7.0 + sw.x * 2.0, uv.y * 0.13 - run * 0.5, seed + 9.0), 4);
        float skin = smoothstep(0.56, 0.72, folds + (streaks - 0.5) * 0.3) * (0.5 + 0.5 * (1.0 - heat));
        // Hottest, yellow-orange, down the middle of the channel; deep red toward its margins
        // where it cools against the levees; streaked brighter and darker along the flow.
        float inChannel = 1.0 - clamp(edge / max(channelHalf, 0.05), 0.0, 1.0);
        float meltTemp = 0.3 + 0.32 * streaks + 0.28 * heat * inChannel * inChannel - 0.22 * skin;
        vec3 melt = incandescence(meltTemp);
        melt = mix(melt, crust(p, n) * light * 0.9 + incandescence(0.3) * 0.5, skin * 0.6);
        // Rafts of torn crust riding down the channel, glowing round their edges.
        float raftNoise = storms_fbm(vec3(uv.x * 7.0, uv.y * 0.7 - run, seed + 21.0), 3);
        float raft = smoothstep(0.66, 0.7, raftNoise + (n - 0.5) * 0.1);
        float raftRim = smoothstep(0.62, 0.66, raftNoise + (n - 0.5) * 0.1) - raft;
        melt = mix(melt, crust(p * 2.0, n) * light + incandescence(0.22) * 0.25, raft * 0.92) + incandescence(0.6) * raftRim * 0.5;
        // Bright seams of melt where the channel shears past the levees.
        float m = (edge - channelHalf + 0.05) / 0.035;
        float margin = exp(-m * m) * smoothstep(0.1, 0.4, heat) * (0.6 + 0.4 * streaks);
        // The levees: dark crust in plates of all sizes, glowing through some of the cracks.
        vec2 warp = vec2(n, storms_noise(vec3(p * 1.9, seed + 3.0))) - 0.5;
        vec2 plates = storms_cells((p + warp * 0.9) * vec2(1.3, 0.95) + seed);
        float gap = plates.y - plates.x;
        float seam = 1.0 - smoothstep(0.0, 0.02 + 0.03 * heat, gap);
        float seamHalo = 1.0 - smoothstep(0.0, 0.12, gap);
        // Only some of the cracks glow, more of them near the channel where the crust is thin.
        float lit = smoothstep(0.5, 0.68, storms_fbm(vec3(p * 1.2, seed + 5.0), 3) + 0.25 * (1.0 - smoothstep(channelHalf, channelHalf + 0.35, edge)));
        // The levee's crust is rubbly clinker: lumps of dark, glassy rock, lit on their tops.
        vec2 clinker = storms_cells(p * vec2(2.6, 1.8) + seed * 1.3);
        float lumpTop = 1.0 - smoothstep(0.0, 0.5, clinker.x);
        vec3 rock = crust(p * 1.5, n) * light * (0.55 + 0.75 * lumpTop) + vec3(0.03) * light * smoothstep(0.75, 1.0, lumpTop);
        vec3 cracks = incandescence(0.28 + 0.24 * heat) * seam * lit * smoothstep(0.02, 0.35, heat)
            + incandescence(0.14) * seamHalo * lit * 0.25 * heat;
        rgb = mix(rock + cracks, melt, channel) + incandescence(0.62) * margin * 0.8;
        // The front: a skin cracking open as it bulges forward.
        rgb += incandescence(0.55) * front * seam * heat * 0.7;
        // Toward its very edge the levee is cooled, dark rock.
        rgb = mix(rgb, rock + cracks * 0.35, smoothstep(0.86, 1.0, edge));
        glow = cracks + melt * channel;
    }

    float fog = storms_fog(sphericalVertexDistance, cylindricalVertexDistance);
    // Glowing lava shows through haze further than lit rock does.
    float keep = 1.0 - fog * 0.7;
    fragColor = vec4(mix(FogColor.rgb, rgb, keep), alpha);
}
