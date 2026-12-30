#version 330

// Smooth value noise and fractal sums, for the storm meshes: funnels, waves and the sea.
// Coordinates are kept within a few thousand units by the code that sets them up.

float storms_hash(vec3 p) {
    p = fract(p * 0.3183099 + vec3(0.71, 0.113, 0.419));
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}

float storms_noise(vec3 x) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(storms_hash(i), storms_hash(i + vec3(1.0, 0.0, 0.0)), f.x),
                   mix(storms_hash(i + vec3(0.0, 1.0, 0.0)), storms_hash(i + vec3(1.0, 1.0, 0.0)), f.x), f.y),
               mix(mix(storms_hash(i + vec3(0.0, 0.0, 1.0)), storms_hash(i + vec3(1.0, 0.0, 1.0)), f.x),
                   mix(storms_hash(i + vec3(0.0, 1.0, 1.0)), storms_hash(i + vec3(1.0, 1.0, 1.0)), f.x), f.y), f.z);
}

// 0..1, about 0.5 on average.
float storms_fbm(vec3 p, int octaves) {
    float sum = 0.0;
    float amp = 0.5;
    float norm = 0.0;
    for (int i = 0; i < octaves; i++) {
        sum += amp * storms_noise(p);
        norm += amp;
        p = p * 2.03 + vec3(1.7, 9.2, 3.1);
        amp *= 0.5;
    }
    return sum / norm;
}

// Sharp ridges where the noise crosses its middle: foam lines, striations. 0..1.
float storms_ridged(vec3 p, int octaves) {
    float sum = 0.0;
    float amp = 0.5;
    float norm = 0.0;
    for (int i = 0; i < octaves; i++) {
        float n = 1.0 - abs(storms_noise(p) * 2.0 - 1.0);
        sum += amp * n * n;
        norm += amp;
        p = p * 2.07 + vec3(4.3, 1.9, 7.7);
        amp *= 0.5;
    }
    return sum / norm;
}

// Fog for things as big as storms: environmental fog (rain, blindness) only closes in well
// beyond its usual distance, and render-distance fog only partly washes them out, so a storm
// stays visible on the horizon beyond the loaded land (as storm_cloud.fsh does for sprites).
float storms_fog(float spherical, float cylindrical) {
    float environmental = linear_fog_value(spherical, max(FogEnvironmentalStart * 3.0, FogEnvironmentalEnd * 1.5),
        FogEnvironmentalEnd * 6.0);
    float distant = linear_fog_value(cylindrical, FogRenderDistanceStart, FogRenderDistanceEnd * 4.0) * 0.55;
    return max(environmental, distant);
}

// Cellular noise: (distance to the nearest cell point, to the second nearest), for plates of
// crust, cracked mud and the like. Cells a unit across.
vec2 storms_cells(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    float d1 = 8.0;
    float d2 = 8.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 g = vec2(float(x), float(y));
            vec2 o = vec2(storms_hash(vec3(i + g, 3.1)), storms_hash(vec3(i + g, 7.7)));
            float d = length(g + o - f);
            if (d < d1) {
                d2 = d1;
                d1 = d;
            } else if (d < d2) {
                d2 = d;
            }
        }
    }
    return vec2(d1, d2);
}
