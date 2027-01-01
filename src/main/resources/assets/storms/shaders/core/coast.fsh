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
in vec2 flowVel;
flat in int part;

out vec4 fragColor;

// A tsunami's water. It's sea churned up from the bottom: blue-green and cloudy with sand over the
// sea, greener in the shallows, a brown torrent thick with mud over the land, about as bright as
// the sea round it. Its slopes catch the light, so the swell of a wave and the face of its front
// show. It reflects the sky, more so at a glancing angle. Where the front is steep and breaking,
// or the water runs fast and shallow, it's thick churning white water, boiling and streaming
// with the flow; behind it, patches of foam drift along with the current.
// The foam streams with the water, drawn along its velocity (smooth across the surface) in two
// layers that take turns: each slides along the flow for a while, then fades out as it starts over
// while the other takes its place, so the pattern moves with the water without ever smearing out.
float flowed(vec2 p, vec2 vel, float t, float scale, float salt, int octaves) {
    float cycle = 1.8;
    float ph0 = fract(t / cycle);
    float ph1 = fract(t / cycle + 0.5);
    float w0 = 1.0 - abs(2.0 * ph0 - 1.0);
    float a = storms_fbm(vec3((p - vel * ph0 * cycle) * scale, salt + floor(t / cycle) * 3.1), octaves);
    float b = storms_fbm(vec3((p - vel * ph1 * cycle) * scale + 17.3, salt + floor(t / cycle + 0.5) * 3.1 + 1.7), octaves);
    return mix(b, a, w0);
}

void main() {
    float t = GameTime * 1200.0;
    float foam = vertexColor.r;
    float stir = vertexColor.g;
    float mud = smoothstep(0.62, 1.0, stir);
    float deep = 1.0 - clamp(stir / 0.6, 0.0, 1.0);
    float speed = vertexColor.b;
    float shown = vertexColor.a;
    vec2 vel = flowVel * 20.0;
    vec2 p = texCoord0;

    // Small waves roughen the surface: tilt the normal by the slope of a noise field.
    float e = 0.35;
    float h0 = storms_fbm(vec3(p * 0.5, t * 0.5), 3);
    float hx = storms_fbm(vec3((p + vec2(e, 0.0)) * 0.5, t * 0.5), 3);
    float hz = storms_fbm(vec3((p + vec2(0.0, e)) * 0.5, t * 0.5), 3);
    float rough = 0.5 + 1.2 * min(1.0, speed * 2.0 + foam);
    vec3 n = normalize(normal + vec3(h0 - hx, 0.0, h0 - hz) * rough);
    vec3 toEye = normalize(-viewPos);
    float facing = clamp(dot(n, toEye), 0.0, 1.0);
    float fresnel = 0.04 + 0.6 * pow(1.0 - facing, 5.0);
    // The big slopes (the swell, the face of the front) lit by the sky above and a little to one side.
    vec3 sun = normalize(vec3(0.35, 0.85, 0.4));
    float lit = 0.78 + 0.35 * max(0.0, dot(normalize(normal), sun)) - 0.2 * (1.0 - normalize(normal).y);

    // Churned-up sea: the faster it runs, the more sand and bubbles cloud it.
    float cloud = clamp(speed * 1.5, 0.0, 1.0);
    // About as bright as the sea the blocks show round it, a little greener and cloudier.
    vec3 deepCol = mix(vec3(0.19, 0.33, 0.58), vec3(0.27, 0.4, 0.5), cloud);
    vec3 shelfCol = mix(vec3(0.2, 0.37, 0.56), vec3(0.3, 0.42, 0.46), cloud);
    // Muddy water swirls, darker and lighter as the silt boils up in it, carried with the flow.
    float swirl = flowed(p, vel, t, 0.12, 5.0, 3);
    vec3 mudCol = vec3(0.33, 0.27, 0.19) * (0.75 + 0.3 * h0 + 0.35 * swirl);
    vec3 body = mix(shelfCol, deepCol, smoothstep(0.0, 1.0, deep));
    body = mix(body, mudCol, mud) * lit;
    vec3 sky = mix(FogColor.rgb, vec3(0.6, 0.68, 0.76), 0.35);
    vec3 col = mix(body, sky, fresnel * (1.0 - 0.5 * mud)) * light;
    // A glint off the waves where they face up into the light.
    col += vec3(0.9, 0.9, 0.85) * pow(max(0.0, dot(reflect(-toEye, n), sun)), 60.0) * 0.25 * light * (1.0 - mud);

    // White water: boiling froth in clumps that stream with the flow, solid where the water breaks,
    // breaking up into patches and drifting foam behind.
    float churn = flowed(p, vel, t, 0.35, 11.0, 3);
    float boil = flowed(p, vel, t * 1.6, 1.2, 23.0, 2);
    float cover = clamp(foam, 0.0, 1.0);
    // Never a solid sheet: even where it breaks hardest the churning water shows through.
    float white = smoothstep(1.1 - 0.75 * cover, 1.3 - 0.75 * cover, 0.6 * churn + 0.4 * boil + 0.2 * cover) * (0.8 + 0.2 * boil);
    // Drifting foam: broad, soft patches carried along the current, fading as it slows.
    float drift = smoothstep(0.58, 0.8, flowed(p, vel, t * 0.7, 0.07, 31.0, 3)) * smoothstep(0.05, 0.35, speed) * (1.0 - 0.7 * mud);
    // Over the land the froth is stained with the mud it's churning.
    vec3 froth = mix(vec3(0.92, 0.94, 0.95), vec3(0.74, 0.68, 0.58), mud * 0.6);
    vec3 foamCol = froth * (0.78 + 0.3 * churn) * (0.85 + 0.2 * lit) * light;
    col = mix(col, foamCol, white);
    col = mix(col, foamCol * 0.9, drift * (1.0 - white) * (0.15 + 0.2 * boil));

    float alpha = (mix(0.85, 0.97, max(1.0 - deep, max(mud, cloud))) + white * 0.2) * shown;
    if (alpha < 0.01) {
        discard;
    }
    float fog = storms_fog(sphericalVertexDistance, cylindricalVertexDistance);
    fragColor = vec4(mix(col, FogColor.rgb, fog * FogColor.a), clamp(alpha, 0.0, 1.0));
}
