#version 330
#extension GL_ARB_separate_shader_objects : require

// Snow on what's highlighted, as Essentials' Snow background: flakes of every size (the bigger ones six-armed crystals)
// over a faint tint of the highlight's colour. They're laid on the thing's own faces, so they stay with it as the camera
// moves: sliding down its sides, drifting across its top. No settled drifts, so the block or mob still reads as itself.
// Pattern Spacing sets how far apart the flakes are, Pattern Size how big.
#include <myriad:highlight_fill.glsl>

const vec3 SNOW = vec3(0.95, 0.97, 1.0);

float snowHash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// A flake of radius r at offset p from its middle, as in Essentials' Snow background: a soft dot when small, a six-armed
// crystal (arms, a hub, a pair of side branches on each arm) once big enough to show one, turned by spin.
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

// One layer of flakes at framebuffer pixel p (y up), as in Essentials' Snow background: at most one per cell, each
// swaying to its own rhythm.
float snowFlakes(vec2 p, float cell, float t, float fall, float size, float density, float layer) {
    vec2 q = p + vec2(-t * fall * 0.12, t * fall);
    vec2 id = floor(q / cell);
    if (snowHash(id + layer * 31.7) > density) return 0.0;
    float a = snowHash(id * 1.73 + layer * 5.1 + 3.1);
    float b = snowHash(id * 2.31 + layer * 9.7 + 7.7);
    float radius = size * mix(0.45, 3.2, b * b * b);
    vec2 center = vec2(mix(0.28, 0.72, a), mix(0.28, 0.72, b)) * cell;
    float phase = a * 6.2831;
    center.x += sin(t * (0.8 + 0.9 * b) + phase) * cell * 0.17;
    center.y += cos(t * (0.6 + 0.7 * a) + phase * 1.3) * cell * 0.05;
    return flakeShape(q - id * cell - center, radius, t * (0.3 + 0.4 * a) * (b > 0.5 ? 1.0 : -1.0) + phase);
}

// One layer of flakes laid on a face at uv (blocks), ppb screen pixels to a block there: as snowFlakes, but in blocks,
// each flake's shape drawn in screen pixels so it stays crisp near and far. fall in blocks a second (0 lies still).
float faceFlakes(vec2 uv, float ppb, float cell, float t, float fall, float size, float density, float layer) {
    vec2 q = uv + vec2(-t * fall * 0.12, t * fall);
    vec2 id = floor(q / cell);
    if (snowHash(id + layer * 31.7) > density) return 0.0;
    float a = snowHash(id * 1.73 + layer * 5.1 + 3.1);
    float b = snowHash(id * 2.31 + layer * 9.7 + 7.7);
    float radius = size * mix(0.45, 3.2, b * b * b);
    vec2 center = vec2(mix(0.28, 0.72, a), mix(0.28, 0.72, b)) * cell;
    float phase = a * 6.2831;
    float sway = fall > 0.0 ? 1.0 : 0.0;
    center.x += sin(t * (0.8 + 0.9 * b) + phase) * cell * 0.17 * sway;
    center.y += cos(t * (0.6 + 0.7 * a) + phase * 1.3) * cell * 0.05 * sway;
    float spin = t * (0.3 + 0.4 * a) * (b > 0.5 ? 1.0 : -1.0) * sway + phase;
    // A flake smaller than a pixel on screen isn't drawn, and fades in as it grows past one: sub-pixel flakes would blink
    // on and off as the face slides across the screen's pixels while you move (shimmer, read as jitter).
    float px = radius * ppb;
    if (px < 0.6) return 0.0;
    return flakeShape((q - id * cell - center) * ppb, px, spin) * smoothstep(0.6, 1.4, px);
}

vec4 customFill(HighlightFill f) {
    float strength = f.color.a * f.opacity;
    vec4 tint = vec4(f.color.rgb, strength * 0.3);

    // Laid on the thing's faces three ways at once (looking down, along x, along z), each its own continuous layout, and
    // weighted sharply by which way the surface faces: at an edge, where the facing is blended, the layouts cross-fade
    // instead of one face's being smeared over the next. All worked out before any branch, so the derivatives are sound.
    vec3 p = f.objectPosition;
    // On a box face (a block, a chest): the point again, exactly, where the ray from the camera through this pixel meets
    // that face's plane. The ray's direction is exact; only its length comes from the depth buffer, whose error grows with
    // distance (zoomed in on far blocks it showed as jitter and streaks). The face is the box's side nearest the point,
    // when it's near enough to be on it; a mob's body isn't its box, and keeps the point as it came.
    vec3 extent = vec3(f.objectSize.x * 0.5, f.objectSize.y * 0.5, f.objectSize.z * 0.5);
    vec3 fromMiddle = p - vec3(0.0, extent.y, 0.0);
    vec3 gap = extent - abs(fromMiddle);
    float tolerance = 0.08;
    float onX = step(gap.x, min(gap.y, gap.z)) * step(gap.x, tolerance);
    float onY = (1.0 - onX) * step(gap.y, gap.z) * step(gap.y, tolerance);
    float onZ = (1.0 - onX) * (1.0 - onY) * step(gap.z, tolerance);
    vec3 v = f.objectView;
    vec3 face = sign(fromMiddle) * extent;
    float t = onX * (face.x - fromMiddle.x) / (abs(v.x) > 1.0e-4 ? v.x : 1.0e-4)
            + onY * (face.y - fromMiddle.y) / (abs(v.y) > 1.0e-4 ? v.y : 1.0e-4)
            + onZ * (face.z - fromMiddle.z) / (abs(v.z) > 1.0e-4 ? v.z : 1.0e-4);
    p += v * clamp(t, -0.5, 0.5);
    float onBox = onX + onY + onZ;

    vec2 uvTop = p.xz, uvX = vec2(p.z, p.y), uvZ = vec2(p.x, p.y);
    float ppbTop = 1.0 / max(length(fwidth(uvTop)) * 0.70710678, 1.0e-5);
    float ppbX = 1.0 / max(length(fwidth(uvX)) * 0.70710678, 1.0e-5);
    float ppbZ = 1.0 / max(length(fwidth(uvZ)) * 0.70710678, 1.0e-5);
    // Which way the face looks: on a box face, that face's axis outright; elsewhere from how the surface moves between
    // neighbouring pixels (exact on flat faces, where the facing the fill is handed can come out blended or missing), or
    // that facing where this can't tell. Weighted sharply, so where it's blended the layouts cross-fade.
    vec3 geometric = cross(dFdx(p), dFdy(p));
    vec3 facing = dot(geometric, geometric) > 1.0e-12 ? normalize(geometric) : f.objectNormal;
    vec3 weight = onBox > 0.5 ? vec3(onX, onY, onZ) : pow(abs(facing), vec3(12.0));
    weight /= max(weight.x + weight.y + weight.z, 1.0e-5);

    float fall;
    // A pattern scale in blocks from the look's Pattern Spacing and Size (pixels at the default GUI scale).
    float spread = clamp(f.spacing / (6.0 * f.scale), 0.5, 3.0), grain = clamp(f.dotSize / (2.0 * f.scale), 0.5, 3.0);
    if (f.hasDepth) {
        float cell = 0.24 * spread, size = 0.012 * grain;
        // Sliding down the sides, drifting more slowly across the top.
        float top = weight.y > 0.02 ? max(faceFlakes(uvTop, ppbTop, cell, f.time, 0.2, size, 0.5, 0.0),
                                          faceFlakes(uvTop, ppbTop, cell * 1.7, f.time, 0.32, size * 1.4, 0.45, 1.0)) : 0.0;
        float alongX = weight.x > 0.02 ? max(faceFlakes(uvX, ppbX, cell, f.time, 0.35, size, 0.5, 2.0),
                                             faceFlakes(uvX, ppbX, cell * 1.7, f.time, 0.56, size * 1.4, 0.45, 3.0)) : 0.0;
        float alongZ = weight.z > 0.02 ? max(faceFlakes(uvZ, ppbZ, cell, f.time, 0.35, size, 0.5, 4.0),
                                             faceFlakes(uvZ, ppbZ, cell * 1.7, f.time, 0.56, size * 1.4, 0.45, 5.0)) : 0.0;
        fall = top * weight.y + alongX * weight.x + alongZ * weight.z;
    } else {
        // No surface known here (an older core, a flat preview): the flakes fall across the screen instead.
        float cell = max(f.spacing * 3.0, 14.0 * f.scale);
        float size = max(f.dotSize * 0.6, 0.8 * f.scale);
        fall = max(snowFlakes(f.pixel, cell, f.time, 12.0 * f.scale, size, 0.5, 0.0),
                   snowFlakes(f.pixel, cell * 1.7, f.time, 20.0 * f.scale, size * 1.4, 0.45, 1.0));
    }

    float snow = fall * 0.85;
    if (snow <= 0.0) return tint;
    float alpha = max(tint.a, snow * max(strength, 0.35) * 1.6);
    return vec4(mix(f.color.rgb, SNOW, clamp(snow * 1.4, 0.0, 1.0)), clamp(alpha, 0.0, f.color.a));
}
