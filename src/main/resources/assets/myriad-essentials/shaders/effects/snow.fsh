#version 330
#extension GL_ARB_separate_shader_objects : require
#include <myriad:effect.glsl>

// Snow: flakes of every size fluttering down across the whole screen (three layers, the near ones bigger and quicker,
// so windows look like glass in front of one snowfall; the bigger ones six-armed crystals, slowly turning), and a low,
// lumpy drift settling along each window's bottom edge over the first minute, never tall enough to cover its last row.
// Options: Color, Amount, Size, Speed, Settle, Depth.

// How much of a flake of radius r covers offset p from its middle: a soft dot when it's small, a six-armed crystal
// (arms, a hub and a pair of side branches on each arm) once it's big enough to show one, turned by spin.
float flakeShape(vec2 p, float r, float spin) {
    float d = length(p);
    if (d > r + 1.0) return 0.0;
    if (r < 4.0) return 1.0 - smoothstep(r - 0.55, r + 0.55, d);
    // Fold into one arm's sixth of the circle, the arm along +x.
    float a = mod(atan(p.y, p.x) + spin, 1.0471976) - 0.5235988;
    vec2 q = d * vec2(cos(a), sin(a));
    float w = max(0.6, r * 0.07);
    float arm = (1.0 - smoothstep(w - 0.5, w + 0.5, abs(q.y))) * (1.0 - smoothstep(r - 0.6, r + 0.4, q.x));
    // A pair of side branches 60% of the way out, each a short segment at 60 degrees to the arm.
    vec2 b = q - vec2(r * 0.6, 0.0);
    float len = r * 0.32;
    vec2 d1 = vec2(0.5, 0.8660254), d2 = vec2(0.5, -0.8660254);
    float near = min(length(b - d1 * clamp(dot(b, d1), 0.0, len)), length(b - d2 * clamp(dot(b, d2), 0.0, len)));
    // Only on flakes big enough to show them: on smaller ones they'd blur the arms together.
    float branch = r >= 6.5 ? 1.0 - smoothstep(w - 0.5, w + 0.5, near) : 0.0;
    float hub = 1.0 - smoothstep(r * 0.22 - 0.5, r * 0.22 + 0.5, d);
    return max(max(arm, branch), hub);
}

// How much of one layer's flake covers pixel p (screen pixels, y down). cell: the layer's spacing in pixels; each cell
// holds at most one flake, which sways and bobs to its own rhythm inside it.
float flakes(vec2 p, float cell, float t, float fall, float size, float density, float layer) {
    vec2 q = p - vec2(t * fall * 0.12, t * fall);
    vec2 id = floor(q / cell);
    if (effectHash(id + layer * 31.7) > density) return 0.0;
    float a = effectHash(id * 1.73 + layer * 5.1 + 3.1);
    float b = effectHash(id * 2.31 + layer * 9.7 + 7.7);
    // Mostly small flakes, now and then a big one.
    float radius = size * mix(0.45, 3.2, b * b * b);
    vec2 center = vec2(mix(0.28, 0.72, a), mix(0.28, 0.72, b)) * cell;
    // Flutter: a sideways sway and a little bob, each flake its own speed and phase.
    float phase = a * 6.2831;
    center.x += sin(t * (0.8 + 0.9 * b) + phase) * cell * 0.17;
    center.y += cos(t * (0.6 + 0.7 * a) + phase * 1.3) * cell * 0.05;
    return flakeShape(q - id * cell - center, radius, t * (0.3 + 0.4 * a) * (b > 0.5 ? 1.0 : -1.0) + phase);
}

vec4 effect(EffectInput e) {
    vec4 color = effectOption(0);
    float amount = mix(0.15, 1.0, effectOption(1).x);
    float size = mix(0.6, 2.0, effectOption(2).x);
    float speed = mix(0.3, 2.0, effectOption(3).x);
    bool settle = effectOption(4).x > 0.5;
    float depth = mix(2.0, 9.0, effectOption(5).x);
    float t = e.time;
    // Sizes and speeds in screen-height units, so a 4K screen gets the same snow as a small window does (540 tall is 1).
    float u = max(1.0, e.resolution.y / 540.0);

    // Far, middle and near flakes: smaller, slower and fainter the further off.
    float far = flakes(e.pixel, 22.0 * u, t, 16.0 * u * speed, size * 0.7 * u, amount * 0.55, 0.0) * 0.5;
    float mid = flakes(e.pixel, 38.0 * u, t, 28.0 * u * speed, size * 0.95 * u, amount * 0.5, 1.0) * 0.75;
    float near = flakes(e.pixel, 64.0 * u, t, 46.0 * u * speed, size * 1.25 * u, amount * 0.42, 2.0);
    float fall = max(far, max(mid, near));

    float settled = 0.0, shade = 1.0;
    // Short backgrounds (an effect card, a tooltip, a toast) only get the falling flakes: a drift there would read as
    // a white underline rather than snow.
    if (settle && e.size.y >= 70.0 * u) {
        // It builds up over the first minute, and never shows less than a dusting (time stands still when animations are off).
        float grow = clamp(t / 45.0, 0.5, 1.0);
        float x = e.local.x * e.size.x;
        float fromBottom = (1.0 - e.local.y) * e.size.y;
        // Low enough to leave the last row readable: at most 9 of a 540-tall screen's pixels (half a row), and never
        // more than a tenth of a small background (a tooltip gets a sliver).
        float most = min(9.0 * u, e.size.y * 0.1);
        // Lumpy, and heaped up a little against the window's sides, as snow piles into corners.
        float lumps = smoothstep(0.3, 0.7, effectFbm(vec2(x / (30.0 * u), 1.3)));
        float wall = 1.0 - smoothstep(0.0, 30.0 * u, min(x, e.size.x - x));
        float drift = min(depth * u * grow * (0.4 + 0.6 * lumps + 0.3 * wall * wall), most);
        settled = 1.0 - smoothstep(drift - 0.8, drift + 0.6, fromBottom);
        // A brighter crust where the snow meets the air, a touch darker and bluer deeper in.
        float underDrift = clamp((drift - fromBottom) / max(drift, 1.0), 0.0, 1.0);
        shade = mix(1.0, 0.86, smoothstep(0.15, 1.0, underDrift));
    }

    float alpha = max(fall * color.a * 0.9, settled * min(1.0, color.a + 0.15));
    if (alpha <= 0.0) return vec4(0.0);
    vec3 rgb = settled > fall ? color.rgb * shade + vec3(-0.02, 0.0, 0.03) * (1.0 - shade) * 4.0 : color.rgb;
    return vec4(clamp(rgb, 0.0, 1.0), alpha);
}
