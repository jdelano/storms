#!/usr/bin/env python3
"""
Procedurally generates the Storms mod's particle, item and block textures, item and block models,
logo and sounds, and the avatar for its CurseForge page.

Everything is synthesised from noise, so the mod ships no third-party assets.
Re-run from the repository root to regenerate:

    python3 tools/generate_assets.py

Requires numpy and Pillow, plus ffmpeg (with libvorbis) on PATH for the sounds.
"""
import json
import os
import subprocess
import tempfile
import wave

import numpy as np
from PIL import Image

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources")
TEX = os.path.join(ROOT, "assets", "storms", "textures", "particle")
PARTICLES = os.path.join(ROOT, "assets", "storms", "particles")
SOUNDS = os.path.join(ROOT, "assets", "storms", "sounds")
ASSETS = os.path.join(ROOT, "assets", "storms")
ITEM_TEX = os.path.join(ASSETS, "textures", "item")
BLOCK_TEX = os.path.join(ASSETS, "textures", "block")
ENTITY_TEX = os.path.join(ASSETS, "textures", "entity")
# Pictures for the CurseForge project page, not part of the mod.
CURSEFORGE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "curseforge")
rng = np.random.default_rng(20261207)


# ----------------------------------------------------------------------------------------------
# Noise helpers

def fbm(size, octaves=5, persistence=0.55, base=4, stretch=(1.0, 1.0), seed=None):
    """Tileable-ish fractal value noise in [0, 1], shape (size, size)."""
    r = np.random.default_rng(seed) if seed is not None else rng
    out = np.zeros((size, size))
    amp = 1.0
    total = 0.0
    for o in range(octaves):
        cells_x = max(2, int(base * (2 ** o) * stretch[0]))
        cells_y = max(2, int(base * (2 ** o) * stretch[1]))
        grid = r.random((cells_y + 1, cells_x + 1))
        img = Image.fromarray((grid * 255).astype(np.uint8)).resize((size, size), Image.BICUBIC)
        out += amp * (np.asarray(img, dtype=np.float64) / 255.0)
        total += amp
        amp *= persistence
    out /= total
    return (out - out.min()) / (out.max() - out.min() + 1e-9)


def blur(a, radius):
    img = Image.fromarray(np.clip(a * 255, 0, 255).astype(np.uint8))
    from PIL import ImageFilter
    return np.asarray(img.filter(ImageFilter.GaussianBlur(radius)), dtype=np.float64) / 255.0


def save_rgba(path, rgb, alpha):
    rgba = np.dstack([np.clip(rgb, 0, 1), np.clip(alpha, 0, 1)])
    Image.fromarray((rgba * 255).astype(np.uint8), "RGBA").save(path)


def radial(size, cx=0.5, cy=0.5, sx=1.0, sy=1.0):
    y, x = np.mgrid[0:size, 0:size] / (size - 1.0)
    return np.sqrt(((x - cx) / sx) ** 2 + ((y - cy) / sy) ** 2)


# ----------------------------------------------------------------------------------------------
# Textures

def soft_window(r, inner, outer):
    """1 inside radius `inner`, easing to 0 at `outer` with no slope at either end.

    Sprites are magnified a lot on screen and the particle atlas is sampled without filtering, so
    an alpha edge that drops steeply shows up as a staircase of texels. Easing it out over many
    texels keeps each step too faint to see.
    """
    t = np.clip((outer - r) / (outer - inner), 0, 1)
    return t * t * (3 - 2 * t)


def ease(a, lo, hi):
    t = np.clip((a - lo) / (hi - lo), 0, 1)
    return t * t * (3 - 2 * t)


def cloud(i, size=128):
    """A billowy cumulus puff, lit from above with soft self-shadowing underneath."""
    k = size / 64.0
    density = np.zeros((size, size))
    # A few large lobes for the body, and smaller ones that make a lumpy, cauliflower edge.
    for _ in range(5 + i % 3):
        cx, cy = rng.uniform(0.32, 0.68), rng.uniform(0.34, 0.66)
        s = rng.uniform(0.2, 0.28)
        density = np.maximum(density, np.exp(-(radial(size, cx, cy) / s) ** 2 * 1.2))
    for _ in range(9):
        a, rr = rng.uniform(0, 2 * np.pi), rng.uniform(0.2, 0.32)
        s = rng.uniform(0.08, 0.14)
        lobe = np.exp(-(radial(size, 0.5 + rr * np.cos(a), 0.5 + rr * np.sin(a)) / s) ** 2 * 1.2)
        density = np.maximum(density, 0.9 * lobe)
    detail = fbm(size, octaves=6, base=3, seed=100 + i)
    d = density * (0.6 + 0.65 * detail)
    # Opaque through most of the body, so a storm built of puffs reads as solid cloud.
    d = ease(d, 0.06, 0.42) * soft_window(radial(size), 0.32, 0.5)
    alpha = blur(d, 1.5 * k)
    # Light from above: pixels with dense cloud above them are in shadow.
    # Kept gentle: with opaque puffs, strong rims would outline every puff like a bubble.
    shift = int(5 * k)
    shadow = np.roll(blur(d, 4 * k), shift, axis=0)
    shadow[:shift, :] = 0
    bright = 0.86 - 0.24 * shadow + 0.1 * (detail - 0.5)
    rgb = np.dstack([bright, bright, bright * 1.02])
    save_rgba(os.path.join(TEX, f"cloud_{i}.png"), rgb, alpha)


def cloud_slab(i, size=128):
    """A wide, flat stretch of cloud for a storm's base and anvil: flat beneath, lumpy on top.

    The sprite is square, as all particles are, but the cloud in it is three times wider than it
    is tall, so slabs laid side by side build a flat deck without piling up into a wall.
    """
    local = np.random.default_rng(300 + i)
    k = size / 64.0
    y, x = np.mgrid[0:size, 0:size] / (size - 1.0)
    density = np.zeros((size, size))
    for _ in range(8):
        cx, cy = local.uniform(0.14, 0.86), local.uniform(0.48, 0.54)
        sx, sy = local.uniform(0.18, 0.26), local.uniform(0.1, 0.13)
        density = np.maximum(density, np.exp(-(((x - cx) / sx) ** 2 + ((y - cy) / sy) ** 2) * 1.2))
    for _ in range(11):
        cx, cy = local.uniform(0.15, 0.85), local.uniform(0.37, 0.45)
        sl = local.uniform(0.06, 0.1)
        density = np.maximum(density, 0.85 * np.exp(-(((x - cx) / sl) ** 2 + ((y - cy) / (0.8 * sl)) ** 2) * 1.2))
    detail = fbm(size, octaves=6, base=3, seed=200 + i)
    d = density * (0.65 + 0.6 * detail)
    # A flat underside: the cloud ends along a line, softened over a few texels.
    d *= ease(0.66 - y, -0.015, 0.035)
    d = ease(d, 0.05, 0.4) * soft_window(radial(size, sy=0.55), 0.36, 0.5)
    alpha = blur(d, 1.5 * k)
    shift = int(4 * k)
    shadow = np.roll(blur(d, 4 * k), shift, axis=0)
    shadow[:shift, :] = 0
    bright = 0.86 - 0.24 * shadow + 0.1 * (detail - 0.5) - 0.12 * ease(y, 0.52, 0.66)
    rgb = np.dstack([bright, bright, bright * 1.02])
    save_rgba(os.path.join(TEX, f"cloud_slab_{i}.png"), rgb, alpha)


def funnel(i, size=128):
    """A patch of condensation funnel: dense cloud, banded with the funnel's horizontal striations.

    The bands are in the shading, not holes in the cloud, so the funnel stays solid while its
    stripes show it turning.
    """
    k = size / 64.0
    streaks = fbm(size, octaves=6, base=2, stretch=(0.35, 3.0), seed=200 + i)
    fine = fbm(size, octaves=4, base=6, stretch=(0.5, 2.0), seed=300 + i)
    ragged = fbm(size, octaves=4, base=3, seed=340 + i)
    shape = soft_window(radial(size, sx=1.0, sy=0.9) + 0.07 * (ragged - 0.5), 0.32, 0.5)
    alpha = np.clip(0.97 + 0.1 * (streaks - 0.5), 0, 1) * shape
    alpha = blur(alpha, 0.8 * k)
    bright = 0.6 + 0.36 * ease(streaks, 0.15, 0.85) + 0.08 * (fine - 0.5)
    rgb = np.dstack([bright, bright, bright])
    save_rgba(os.path.join(TEX, f"funnel_{i}.png"), rgb, alpha)


def dust(i, size=64):
    """Wispy, grainy debris dust."""
    k = size / 32.0
    n = fbm(size, octaves=5, base=3, seed=400 + i)
    grain = blur(rng.random((size, size)), 0.5 * k)
    shape = soft_window(radial(size, rng.uniform(0.45, 0.55), rng.uniform(0.45, 0.55)), 0.12, 0.49)
    alpha = ease(n, 0.1, 0.65) * shape * (0.75 + 0.25 * grain)
    alpha = blur(alpha, 0.6 * k)
    bright = 0.85 + 0.15 * n
    save_rgba(os.path.join(TEX, f"dust_{i}.png"), np.dstack([bright, bright, bright]), alpha)


def rain_shaft(i, size=128):
    """A veil of falling rain: soft-edged, with fine vertical streaks, faded at top and bottom."""
    streak = fbm(size, octaves=5, base=4, stretch=(3.0, 0.15), seed=500 + i)
    veil = fbm(size, octaves=3, base=2, stretch=(1.0, 0.5), seed=550 + i)
    y, x = np.mgrid[0:size, 0:size] / (size - 1.0)
    side = soft_window(np.abs(x - 0.5), 0.1, 0.5)
    vert = ease(np.minimum(y, 1 - y), 0.0, 0.22)
    alpha = (0.4 + 0.6 * ease(streak, 0.15, 0.85)) * (0.6 + 0.4 * veil) * side * vert
    bright = np.full((size, size), 0.8)
    save_rgba(os.path.join(TEX, f"rain_shaft_{i}.png"), np.dstack([bright, bright, bright]), alpha)


def snow_veil(i, size=128):
    """A curtain of snow seen from afar: a soft, pale haze, mottled rather than streaked."""
    haze = fbm(size, octaves=4, base=3, stretch=(1.0, 0.6), seed=600 + i)
    fine = fbm(size, octaves=3, base=8, seed=620 + i)
    y, x = np.mgrid[0:size, 0:size] / (size - 1.0)
    side = soft_window(np.abs(x - 0.5), 0.05, 0.5)
    vert = ease(np.minimum(y, 1 - y), 0.0, 0.3)
    alpha = (0.45 + 0.55 * ease(haze, 0.1, 0.9)) * (0.85 + 0.15 * fine) * side * vert
    bright = 0.92 + 0.08 * fine
    save_rgba(os.path.join(TEX, f"snow_veil_{i}.png"), np.dstack([bright, bright, bright]), alpha)


def snowflake(i, size=8):
    """A tiny clump of driven snow: a soft white speck with a ragged edge."""
    local = np.random.default_rng(700 + i)
    r = radial(size, local.uniform(0.45, 0.55), local.uniform(0.45, 0.55))
    ragged = local.random((size, size)) * 0.12
    alpha = np.clip((0.46 - r - ragged) * 5.0, 0, 1)
    bright = np.clip(1.02 - r * 0.25, 0.9, 1.0)
    save_rgba(os.path.join(TEX, f"snowflake_{i}.png"), np.dstack([bright * 0.97, bright * 0.99, bright]), alpha)


def hail(size=8):
    r = radial(size, 0.5, 0.5)
    alpha = np.clip((0.55 - r) * 6.0, 0, 1)
    light = np.clip(1.1 - radial(size, 0.38, 0.35) * 1.2, 0.6, 1.0)
    save_rgba(os.path.join(TEX, "hailstone.png"), np.dstack([light * 0.93, light * 0.97, light]), alpha)


# ----------------------------------------------------------------------------------------------
# Item and block textures (16x16 pixel art)

def hexrgb(h):
    return np.array([int(h[i:i + 2], 16) for i in (1, 3, 5)], dtype=np.float64) / 255.0


def pixel_grid(size=16):
    """Pixel-centre coordinates."""
    y, x = np.mgrid[0:size, 0:size].astype(np.float64)
    return x + 0.5, y + 0.5


def edge(mask):
    """Pixels of a mask that touch a pixel outside it (4-neighbourhood)."""
    pad = np.pad(mask, 1)
    inner = pad[:-2, 1:-1] & pad[2:, 1:-1] & pad[1:-1, :-2] & pad[1:-1, 2:]
    return mask & ~inner


def lerp_rgb(a, b, t):
    t = np.clip(t, 0, 1)[..., None]
    return a * (1 - t) + b * t


def paint(rgb, mask, color):
    rgb[mask] = color


def save_icon(path, rgb, mask):
    save_rgba(path, rgb, mask.astype(np.float64))


# Twisted wood: what a tornado leaves of the wood it didn't tear away. Its grain is drawn curling
# around swirl centres, as if the funnel had wrung it. Every texture tiles seamlessly.

TWIST_LIGHT, TWIST_MID, TWIST_DARK, TWIST_DEEP = (hexrgb("#d9c39b"), hexrgb("#b79b70"),
                                                  hexrgb("#8b6f4c"), hexrgb("#5a4530"))


def wrapped(d, size=16):
    """Shortest signed distance on a ring of `size` pixels, so patterns tile."""
    return (d + size / 2) % size - size / 2


def grain_shade(g, period, light, mid, dark):
    """Wood colour from a grain coordinate: soft bands with a sharp dark line in each."""
    phase = (g / period) % 1.0
    band = 0.5 + 0.5 * np.cos(phase * 2 * np.pi)
    rgb = lerp_rgb(mid, light, band)
    line = (phase > 0.78) & (phase < 0.92)
    rgb[line] = dark
    return rgb


def plot_curve(mask, xs, ys):
    """Marks the pixels a densely sampled curve passes through (wrapping sideways)."""
    for px, py in zip(xs, ys):
        ix, iy = int(np.floor(px)) % 16, int(np.floor(py))
        if 0 <= iy < 16:
            mask[iy, ix] = True


def swirl_board(mask, cx, cy, hand, turns, rows, run):
    """Grain on one board: a spiral wound `turns` times around an eye at (cx, cy), drawn as a
    line (sampled noise is too fine to read at 16 pixels), and straight grain running past it.

    hand: +1 or -1 for the direction of the swirl. rows: rows of the straight grain lines.
    run: the x range those lines cover.
    """
    t = np.linspace(0.0, turns * 2 * np.pi, 600)
    r = 0.25 + t / (turns * 2 * np.pi)
    plot_curve(mask, cx + hand * 4.0 * r * np.cos(t), cy + 2.9 * r * np.sin(t))
    for row in rows:
        xs = np.linspace(run[0], run[1], 200)
        plot_curve(mask, xs, np.full_like(xs, row + 0.5))


def swirled_boards(turns):
    """Two wide boards, each with a swirl in its grain (turning opposite ways)."""
    grain = np.zeros((16, 16), bool)
    swirl_board(grain, 5.5, 3.5, 1, turns, [1, 5], (10.5, 16.0))
    swirl_board(grain, 11.0, 11.5, -1, turns, [9, 13], (0.0, 5.5))
    return grain


def wood_finish(grain, grain_color, light, seed):
    """Colours a grain mask: light wood with faint streaks, shaded just under each grain line."""
    local = np.random.default_rng(seed)
    rgb = np.zeros((16, 16, 3))
    rgb[:] = light
    streak = local.random((16, 16)) > 0.72
    streak = streak | np.roll(streak, 1, axis=1)
    rgb[streak] = rgb[streak] * 0.55 + TWIST_MID * 0.45
    rgb[np.roll(grain, 1, axis=0) & ~grain] = TWIST_MID
    rgb[grain] = grain_color
    return rgb


def board_seams(rgb, x, y):
    """Seams between the boards, and staggered butt joints, as on the game's planks."""
    rgb[(y == 7) | (y == 15)] = TWIST_DEEP
    rgb[(y < 7) & (x == 12)] = TWIST_DEEP
    rgb[(y > 7) & (y < 15) & (x == 3)] = TWIST_DEEP


# Shaken sand: sand an earthquake has shaken. The shaking packs it down and sorts its grains into
# ripples, the way sand settles on a shaken plate, and it's a little darker, wet with the water
# the shaking squeezed up through it.

SHAKEN_SAND = (hexrgb("#e2d6a6"), hexrgb("#cbbb8a"), hexrgb("#a49468"))
SHAKEN_RED_SAND = (hexrgb("#c97a3a"), hexrgb("#ad6129"), hexrgb("#83461b"))


def shaken_sand(name, colours, seed):
    """Packed sand with gently waved ripples across it, light on their crests and dark in their
    troughs, flecked with darker wet grains. The ripples wrap round, so the texture tiles."""
    light, mid, dark = colours
    local = np.random.default_rng(seed)
    x, y = pixel_grid()
    wave = 1.3 * np.sin(2 * np.pi * x / 16) + 0.6 * np.sin(4 * np.pi * x / 16 + 1.0)
    f = (y + wave) / 4.0
    f = f - np.floor(f)
    crest = (0.5 + 0.5 * np.cos(2 * np.pi * (f - 0.25)))[..., None]
    rgb = mid * (1 - crest) + light * crest
    trough = (f > 0.72) & (f < 0.96)
    rgb[trough] = rgb[trough] * 0.35 + dark * 0.65
    rgb = rgb * (0.94 + 0.1 * local.random((16, 16)))[..., None]
    wet = local.random((16, 16)) > 0.92
    rgb[wet] = rgb[wet] * 0.55 + dark * 0.45
    save_icon(os.path.join(BLOCK_TEX, f"{name}.png"), np.clip(rgb, 0, 1), np.ones((16, 16), bool))


def twisted_planks():
    """Planks sawn from twisted wood: two wide boards, each with the storm's swirl in its grain."""
    x, y = pixel_grid()
    x, y = x - 0.5, y - 0.5
    grain = swirled_boards(1.5)
    rgb = wood_finish(grain, TWIST_DARK * 0.6 + TWIST_MID * 0.4, TWIST_LIGHT, 5)
    top = ((y == 0) | (y == 8)) & ~grain
    rgb[top] = rgb[top] * 0.7 + TWIST_LIGHT * 0.3
    board_seams(rgb, x, y)
    save_icon(os.path.join(BLOCK_TEX, "twisted_planks.png"), rgb, np.ones((16, 16), bool))


def twisted_timber():
    """A wooden wall wrenched by a tornado: the boards are bent into an S, so the seams and the
    swirled grain all curve, and they are split, holed and splintered."""
    x, y = pixel_grid()
    x, y = x - 0.5, y - 0.5
    grain = swirled_boards(1.5)
    rgb = wood_finish(grain, TWIST_DARK * 0.75 + TWIST_DEEP * 0.25, TWIST_LIGHT * 0.92 + TWIST_MID * 0.08, 9)
    board_seams(rgb, x, y)
    # Bend the boards: each column of pixels slides up or down along a sine.
    warp = np.round(1.4 * np.sin(2 * np.pi * (np.arange(16) + 0.5) / 16 + 0.6)).astype(int)
    bent = np.zeros_like(rgb)
    for c in range(16):
        bent[:, c] = np.roll(rgb[:, c], warp[c], axis=0)
    rgb = bent * 0.9

    def at(c, r):
        return (r + warp[c]) % 16, c

    for c in range(2, 9):
        rgb[at(c, 3)] = TWIST_DEEP  # a board split along its length
    for c, r in [(13, 10), (14, 10), (13, 11)]:
        rgb[at(c, r)] = hexrgb("#2b2017")  # a small hole torn through
    for c, r in [(12, 9), (15, 11), (9, 3), (6, 12)]:
        rgb[at(c, r)] = TWIST_LIGHT  # splinters
    rgb[at(10, 5)] = hexrgb("#a6a6ac")  # a nail
    save_icon(os.path.join(BLOCK_TEX, "twisted_timber.png"), rgb, np.ones((16, 16), bool))


def twisted_log():
    """A trunk wrung like a towel: bark ridges wound in a helix, and pale wood where the wind tore
    strips of bark away (real tornadoes debark trees). The top shows rings pulled into a spiral."""
    x, y = pixel_grid()
    x, y = x - 0.5, y - 0.5
    bark_light, bark_mid, bark_dark = hexrgb("#6f5b45"), hexrgb("#53432f"), hexrgb("#30251a")
    # The helix: ridges climb half a pixel sideways per pixel up, with a gentle S-bend. It repeats
    # every 16 pixels both ways, so the bark tiles.
    u = x + 0.5 * y + 0.9 * np.sin(y * 2 * np.pi / 16)
    ridge = (u / 4.0) % 1.0
    side = lerp_rgb(bark_mid, bark_light, np.clip(1.0 - np.abs(ridge - 0.45) * 2.4, 0, 1))
    side[ridge > 0.8] = bark_dark
    # Torn strips, lying along the helix.
    uu = u % 16
    torn = ((uu > 5.0) & (uu < 8.6) & (y >= 2) & (y <= 10)) | ((uu > 12.0) & (uu < 15.0) & ((y >= 11) | (y <= 1)))
    wood = grain_shade(u, 2.0, TWIST_LIGHT, TWIST_MID, TWIST_DARK)
    side[torn] = wood[torn]
    side[edge(torn) & ~torn] = bark_dark
    save_icon(os.path.join(BLOCK_TEX, "twisted_log.png"), side, np.ones((16, 16), bool))

    r = np.hypot(x - 7.5, y - 7.5)
    theta = np.arctan2(y - 7.5, x - 7.5)
    arm = (r - 2.2 * theta / (2 * np.pi)) % 2.2
    top = lerp_rgb(TWIST_LIGHT, TWIST_MID, np.clip(r / 7.0, 0, 1))
    top[arm < 0.75] = TWIST_DARK
    top[r < 1.0] = TWIST_DEEP
    crack = (np.abs(wrapped(theta * 16 / (2 * np.pi) - 3.0)) < 0.5) & (r > 2.5) & (r < 6.2)
    top[crack] = TWIST_DEEP
    top[r > 6.5] = bark_mid
    top[(r > 6.5) & (r < 7.3)] = bark_dark
    border = (x < 0.5) | (x > 14.5) | (y < 0.5) | (y > 14.5)
    top[border] = bark_dark
    save_icon(os.path.join(BLOCK_TEX, "twisted_log_top.png"), top, np.ones((16, 16), bool))


def hailstone_icon():
    """Three lumpy hailstones with the onion-like layers real hail grows."""
    x, y = pixel_grid()
    rgb = np.zeros((16, 16, 3))
    mask = np.zeros((16, 16), dtype=bool)
    milky, clear, shade, rim_c, shine = (hexrgb(c) for c in ("#f2f8fe", "#b9d7f0", "#86abd0", "#4b7299", "#ffffff"))
    for cx, cy, r, lumps in [(6.0, 9.8, 4.9, 0.09), (12.4, 4.4, 2.7, 0.06), (13.2, 12.6, 1.8, 0.0)]:
        theta = np.arctan2(y - cy, x - cx)
        reff = r * (1 + lumps * np.sin(3 * theta + 0.7) + 0.6 * lumps * np.cos(5 * theta))
        d = np.hypot(x - cx, y - cy)
        m = d < reff
        rn = d / reff
        layers = (np.floor(rn * 3.0) % 2 == 0)
        base = np.where(layers[..., None], milky, clear)
        nz = np.sqrt(np.clip(1 - rn ** 2, 0, 1))
        lightness = (x - cx) / reff * -0.55 + (y - cy) / reff * -0.65 + nz * 0.8
        col = lerp_rgb(shade, base, ease(lightness, -0.2, 0.7))
        rgb[m] = col[m]
        rgb[edge(m)] = rim_c
        mask |= m
        if r > 2:
            hx, hy = int(cx - r * 0.45), int(cy - r * 0.45)
            rgb[hy, hx] = shine
    save_icon(os.path.join(ITEM_TEX, "hailstone.png"), rgb, mask)


def bottled_rain():
    """A corked bottle of dark storm water, with rain streaks running through it."""
    x, y = pixel_grid()
    body = np.hypot(x - 8.0, y - 10.4) < 5.3
    neck = (x > 6) & (x < 10) & (y > 2) & (y < 6.5)
    cork = (x > 6) & (x < 10) & (y > 0.6) & (y < 3)
    mask = body | neck | cork
    glass, glass_dark, empty = hexrgb("#d6e8f4"), hexrgb("#6d8aa3"), hexrgb("#c3d6e4")
    water_top, water_bottom, streak = hexrgb("#5b7fa6"), hexrgb("#2a4466"), hexrgb("#9cc0e2")
    bolt, cork_c, cork_d = hexrgb("#ffe66b"), hexrgb("#9a6a3e"), hexrgb("#6e4724")
    rgb = np.zeros((16, 16, 3))
    rgb[mask] = empty
    water = body & (y > 7.2)
    rgb[water] = lerp_rgb(water_top, water_bottom, (y - 7.2) / 8.0)[water]
    for sx in (5.0, 8.5, 11.5):
        s = water & (np.abs((x - sx) - (y - 10.0) * 0.45) < 0.5) & ((np.floor(y) % 3) != 0)
        rgb[s] = streak
    rim = edge(mask)
    lower_right = (x + y) > 18
    rgb[rim] = glass
    rgb[rim & lower_right] = glass_dark
    rgb[cork] = cork_c
    rgb[cork & (y > 2)] = cork_d
    rgb[edge(cork) & (x < 7)] = cork_d
    rgb[3, 6] = glass_dark
    rgb[3, 9] = glass_dark
    rgb[7, 4] = hexrgb("#ffffff")
    rgb[8, 4] = glass
    save_icon(os.path.join(ITEM_TEX, "bottled_rain.png"), rgb, mask)


def storm_core():
    """An orb holding a tiny rotating storm, with a glowing eye and crackling rim."""
    x, y = pixel_grid()
    cx, cy = 8.0, 8.0
    d = np.hypot(x - cx, y - cy)
    theta = np.arctan2(y - cy, x - cx)
    mask = d < 6.9
    arms = np.sin(2 * theta + 3.4 * np.log(d + 0.6))
    deep, slate, light = hexrgb("#262859"), hexrgb("#55639a"), hexrgb("#a8b9ec")
    glow, eye = hexrgb("#78d6ff"), hexrgb("#f0fbff")
    rgb = lerp_rgb(deep, slate, (arms + 1) / 2)
    rgb = np.where((arms > 0.55)[..., None], light, rgb)
    shade = ease(((x - cx) * 0.5 + (y - cy) * 0.6) / 6.5, -0.2, 1.0)
    rgb = lerp_rgb(rgb, deep * 0.7, shade * 0.55)
    rgb[d < 3.0] = lerp_rgb(glow, slate, (d - 1.8) / 1.2)[d < 3.0]
    rgb[d < 1.8] = eye
    rgb[edge(mask)] = hexrgb("#16173a")
    for (px, py) in [(2, 5), (13, 10), (10, 1), (5, 14)]:
        rgb[py, px] = hexrgb("#ffe66b")
    rgb[4, 5] = hexrgb("#d7e2ff")
    save_icon(os.path.join(ITEM_TEX, "storm_core.png"), rgb, mask)


def lightning_in_a_bottle():
    """A corked bottle holding a crackling bolt of lightning in a dark violet haze."""
    x, y = pixel_grid()
    body = np.hypot(x - 8.0, y - 10.4) < 5.3
    neck = (x > 6) & (x < 10) & (y > 2) & (y < 6.5)
    cork = (x > 6) & (x < 10) & (y > 0.6) & (y < 3)
    mask = body | neck | cork
    glass, glass_dark = hexrgb("#d9e2f7"), hexrgb("#6d6aa3")
    haze_top, haze_bottom, glow = hexrgb("#3b2f7a"), hexrgb("#1a1440"), hexrgb("#8c7cf0")
    bolt, bolt_core = hexrgb("#ffe66b"), hexrgb("#ffffff")
    cork_c, cork_d = hexrgb("#9a6a3e"), hexrgb("#6e4724")
    rgb = np.zeros((16, 16, 3))
    inside = mask & ~cork
    d = np.hypot(x - 8.0, y - 10.0)
    rgb[inside] = lerp_rgb(haze_top, haze_bottom, (y - 5.0) / 10.0)[inside]
    halo = inside & (d < 3.6)
    rgb[halo] = lerp_rgb(glow, rgb, d / 3.6)[halo]
    bolt_pixels = [(9, 5), (8, 6), (9, 6), (7, 7), (8, 7), (6, 8), (7, 8), (8, 8), (9, 8), (10, 8),
                   (9, 9), (8, 10), (9, 10), (7, 11), (8, 11), (7, 12), (6, 13)]
    for (px, py) in bolt_pixels:
        rgb[py, px] = bolt
    for (px, py) in [(8, 6), (7, 8), (8, 8), (9, 8), (8, 10), (7, 12)]:
        rgb[py, px] = bolt_core
    for (px, py) in [(5, 10), (11, 12), (10, 7)]:
        rgb[py, px] = hexrgb("#c9b8ff")
    rim = edge(mask)
    rgb[rim] = glass
    rgb[rim & ((x + y) > 18)] = glass_dark
    rgb[cork] = cork_c
    rgb[cork & (y > 2)] = cork_d
    rgb[edge(cork) & (x < 7)] = cork_d
    rgb[3, 6] = glass_dark
    rgb[3, 9] = glass_dark
    rgb[7, 4] = hexrgb("#ffffff")
    save_icon(os.path.join(ITEM_TEX, "lightning_in_a_bottle.png"), rgb, mask)


def charged_ender_pearl():
    """An ender pearl crackling with storm energy."""
    x, y = pixel_grid()
    cx, cy = 8.0, 8.0
    d = np.hypot(x - cx, y - cy)
    mask = d < 6.2
    deep, mid, light = hexrgb("#0b3f4a"), hexrgb("#1f7f86"), hexrgb("#6fe0dc")
    shade = ((x - cx) * -0.5 + (y - cy) * -0.6) / 6.2 + np.sqrt(np.clip(1 - (d / 6.2) ** 2, 0, 1)) * 0.6
    rgb = lerp_rgb(deep, mid, ease(shade, -0.4, 0.5))
    rgb = lerp_rgb(rgb, light, ease(shade, 0.45, 1.0))
    rgb[d < 2.2] = hexrgb("#0a2a30")
    rgb[d < 1.2] = hexrgb("#2fd6c9")
    for (px, py) in [(4, 6), (5, 5), (6, 5), (10, 10), (11, 11), (11, 12), (3, 9), (12, 6), (12, 7)]:
        rgb[py, px] = hexrgb("#b8f4ff")
    for (px, py) in [(5, 5), (11, 11), (12, 6)]:
        rgb[py, px] = hexrgb("#ffffff")
    rgb[edge(mask)] = hexrgb("#062429")
    for (px, py) in [(1, 4), (14, 11), (13, 1), (2, 14)]:
        mask[py, px] = True
        rgb[py, px] = hexrgb("#ffe66b")
    rgb[4, 5] = hexrgb("#d8fffb")
    save_icon(os.path.join(ITEM_TEX, "charged_ender_pearl.png"), rgb, mask)


def charged_enderman_spawn_egg():
    """A spawn egg: enderman black with violet specks and crackles of storm blue."""
    x, y = pixel_grid()
    local = np.random.default_rng(31)
    egg = np.hypot((x - 8.0) / 5.4, (y - 8.6) / (6.8 + 0.8 * (y < 8.6))) < 1
    rgb = np.zeros((16, 16, 3))
    base, light = hexrgb("#161616"), hexrgb("#2c2c2c")
    shade = ((x - 8) * -0.5 + (y - 8) * -0.5) / 6.0
    rgb[:] = lerp_rgb(base, light, ease(shade, -0.3, 0.8))
    specks = local.random((16, 16))
    rgb[egg & (specks > 0.92)] = hexrgb("#b000e0")
    rgb[egg & (specks < 0.05)] = hexrgb("#7fd4ff")
    rgb[edge(egg)] = hexrgb("#0a0a0a")
    rgb[4, 6] = hexrgb("#5a5a5a")
    save_icon(os.path.join(ITEM_TEX, "charged_enderman_spawn_egg.png"), rgb, egg)


def charged_enderman_aura(w=64, h=32):
    """The scrolling aura texture: forked streaks of violet and storm blue over a faint violet haze.

    It is drawn additively (and at half brightness, like the charged creeper's), so black is
    see-through: the haze tints the enderman's black body and the streaks glow, which keeps a
    charged enderman easy to pick out in daylight.
    """
    y, x = np.mgrid[0:h, 0:w].astype(np.float64)
    local = np.random.default_rng(47)
    violet, blue, white = hexrgb("#c49bff"), hexrgb("#8adcff"), hexrgb("#f2ecff")
    haze = 0.22 + 0.12 * np.sin(x / w * 2 * np.pi * 3 + y / h * 2 * np.pi * 2)
    out = haze[..., None] * violet[None, None, :]
    for i in range(34):
        px, py = local.uniform(0, w), local.uniform(0, h)
        color = violet if i % 2 else blue
        for step in range(int(local.integers(10, 20))):
            ix, iy = int(px) % w, int(py) % h
            core = white if step % 5 == 0 else color
            out[iy, ix] = np.maximum(out[iy, ix], core)
            for nx in (ix - 1, ix + 1):
                out[iy, nx % w] = np.maximum(out[iy, nx % w], color * 0.55)
            px += local.choice([-1, 0, 1])
            py += 1
    save_rgba(os.path.join(ENTITY_TEX, "charged_enderman_aura.png"), np.clip(out, 0, 1), np.ones((h, w)))


CONTROLLER_MODES = ("off", "clear", "rain", "thunder", "snow")


def metal_base(seed):
    """Dark netherite-like plate with a little grain."""
    local = np.random.default_rng(seed)
    base, light, dark = hexrgb("#4a4549"), hexrgb("#5e585d"), hexrgb("#363236")
    n = local.random((16, 16))
    rgb = np.where((n > 0.8)[..., None], light, base)
    rgb = np.where((n < 0.15)[..., None], dark, rgb)
    rgb[0, :] = rgb[:, 0] = hexrgb("#625c61")
    rgb[15, :] = rgb[:, 15] = hexrgb("#2a272a")
    return rgb


def controller_window(mode, w):
    """The sky seen through the controller's side window, w x w pixels."""
    x, y = pixel_grid(w)
    t = y / w
    if mode == "off":
        rgb = lerp_rgb(hexrgb("#1d2326"), hexrgb("#151a1c"), t)
        rgb[np.abs((x - y) - 2) < 0.8] = hexrgb("#2f3a40")
        rgb[np.abs((x - y) + 3) < 0.5] = hexrgb("#283035")
    elif mode == "clear":
        rgb = lerp_rgb(hexrgb("#4f9ff5"), hexrgb("#a9d8ff"), t)
        d = np.hypot(x - 6.5, y - 3.5)
        rgb[d < 2.4] = hexrgb("#ffd95a")
        rgb[d < 1.5] = hexrgb("#fff6c8")
        cloud = (np.hypot((x - 2.5) / 1.8, (y - 7.5) / 0.9) < 1) | (np.hypot((x - 4.2) / 1.4, (y - 7.0) / 1.0) < 1)
        rgb[cloud] = hexrgb("#ffffff")
    elif mode == "rain":
        rgb = lerp_rgb(hexrgb("#77838f"), hexrgb("#4e5964"), t)
        cloud = y < 2.2 + 0.6 * np.sin(x * 1.3)
        rgb[cloud] = hexrgb("#5d6670")
        streaks = ~cloud & (((x + y * 0.4).astype(int) % 3) == 0) & ((y.astype(int) % 4) != 3)
        rgb[streaks] = hexrgb("#b8cde0")
    elif mode == "snow":
        # A whiteout: pale grey air thick with driven snow, over a snowdrift.
        rgb = lerp_rgb(hexrgb("#9aa6b2"), hexrgb("#c9d3dc"), t)
        cloud = y < 1.8 + 0.5 * np.sin(x * 1.2 + 2)
        rgb[cloud] = hexrgb("#8a95a1")
        drift = y > w - 2.6 + 0.9 * np.sin(x * 0.8 + 1)
        rgb[drift] = hexrgb("#f4f8fc")
        for (px, py) in [(1, 3), (4, 2), (7, 3), (2, 5), (6, 5), (9, 4), (3, 7), (8, 7), (5, 6), (0, 6)]:
            if px < w and py < w and not drift[py, px]:
                rgb[py, px] = hexrgb("#ffffff")
    else:
        rgb = lerp_rgb(hexrgb("#2b2f40"), hexrgb("#3d4359"), t)
        cloud = y < 2.6 + 0.7 * np.sin(x * 1.1 + 1)
        rgb[cloud] = hexrgb("#1d1f2b")
        bolt = [(5, 2), (5, 3), (4, 4), (4, 5), (5, 5), (6, 5), (6, 6), (5, 7), (5, 8), (4, 9)]
        for (px, py) in bolt:
            if px < w and py < w:
                rgb[py, px] = hexrgb("#fff3a0")
        for (px, py) in [(4, 3), (3, 5), (7, 6), (6, 7)]:
            rgb[py, px] = hexrgb("#8f86d9")
        streaks = ~cloud & (((x + y * 0.4).astype(int) % 4) == 1) & ((y.astype(int) % 3) != 2)
        rgb[streaks & (rgb.sum(axis=2) < 1.5)] = hexrgb("#7d8aa8")
    return rgb


def weather_controller():
    rivet, rivet_shadow = hexrgb("#8f888d"), hexrgb("#262326")
    copper, copper_light = hexrgb("#b4613f"), hexrgb("#e3916a")

    bottom = metal_base(11)
    for (px, py) in [(2, 2), (13, 2), (2, 13), (13, 13)]:
        bottom[py, px] = rivet
        bottom[py + 1, px] = rivet_shadow
    bottom[6:10, 6:10] = hexrgb("#363236")
    bottom[7:9, 7:9] = hexrgb("#2a272a")
    save_icon(os.path.join(BLOCK_TEX, "weather_controller_bottom.png"), bottom, np.ones((16, 16), bool))

    x, y = pixel_grid()
    for mode in CONTROLLER_MODES:
        side = metal_base(12)
        side[2, 2:14] = side[2:14, 2] = hexrgb("#2a272a")
        side[13, 2:14] = side[2:14, 13] = hexrgb("#6a6469")
        side[3:13, 3:13] = controller_window(mode, 10)
        for (px, py) in [(1, 1), (14, 1), (1, 14), (14, 14)]:
            side[py, px] = rivet
        lamp = {"off": "#3a363a", "clear": "#ffd95a", "rain": "#6fb3ff", "thunder": "#c9a8ff", "snow": "#eaf6ff"}[mode]
        side[14, 7:9] = hexrgb(lamp)
        save_icon(os.path.join(BLOCK_TEX, f"weather_controller_side_{mode}.png"), side, np.ones((16, 16), bool))

        top = metal_base(13)
        d = np.hypot(x - 8.0, y - 8.0)
        ring = d < 5.6
        top[ring] = hexrgb("#2a272a")
        lens = d < 4.6
        inner, outer = {
            "off": ("#3b3a40", "#232227"),
            "clear": ("#fff6c8", "#e0a53a"),
            "rain": ("#d4ecff", "#3d7bc0"),
            "thunder": ("#ffffff", "#7a5bd6"),
            "snow": ("#ffffff", "#8fb4d8"),
        }[mode]
        top[lens] = lerp_rgb(hexrgb(inner), hexrgb(outer), d / 4.6)[lens]
        if mode == "thunder":
            for (px, py) in [(8, 4), (7, 5), (7, 6), (8, 7), (9, 8), (8, 9), (8, 10), (7, 11)]:
                top[py, px] = hexrgb("#fff3a0")
        if mode == "rain":
            for (px, py) in [(6, 6), (9, 7), (7, 9), (10, 10), (5, 10)]:
                top[py, px] = hexrgb("#ffffff")
        if mode == "snow":
            # A snowflake: six arms around the lens's middle.
            for (px, py) in [(8, 5), (8, 6), (8, 7), (8, 8), (8, 9), (8, 10), (8, 11), (6, 6), (7, 7), (9, 9), (10, 10),
                             (10, 6), (9, 7), (7, 9), (6, 10)]:
                top[py, px] = hexrgb("#ffffff")
            top[8, 8] = hexrgb("#dff0ff")
        top[5, 6] = hexrgb("#ffffff") if mode != "off" else hexrgb("#55535b")
        for (px, py) in [(1, 1), (13, 1), (1, 13), (13, 13)]:
            top[py:py + 2, px:px + 2] = copper
            top[py, px] = copper_light
        save_icon(os.path.join(BLOCK_TEX, f"weather_controller_top_{mode}.png"), top, np.ones((16, 16), bool))


def radar_panel(seed):
    """Light grey painted steel, the colour of weather-service equipment."""
    local = np.random.default_rng(seed)
    base, light, dark = hexrgb("#c3c8cd"), hexrgb("#d3d7db"), hexrgb("#aeb3b8")
    n = local.random((16, 16))
    rgb = np.where((n > 0.82)[..., None], light, base)
    rgb = np.where((n < 0.14)[..., None], dark, rgb)
    rgb[0, :] = rgb[:, 0] = hexrgb("#e2e5e8")
    rgb[15, :] = rgb[:, 15] = hexrgb("#8d9298")
    return rgb


def radar_screen(rgb, angle, warning, blink):
    """The radar's little scope, rows 6 to 14, with its sweep at `angle` (radians, clockwise from up)."""
    bezel, bezel_light = hexrgb("#3a3f45"), hexrgb("#6b7178")
    rgb[6, 1:15] = bezel_light
    rgb[14, 1:15] = bezel
    rgb[6:15, 1] = bezel_light
    rgb[6:15, 14] = bezel
    screen_bg = hexrgb("#2a0707") if warning else hexrgb("#06170e")
    rgb[7:14, 2:14] = screen_bg
    cx, cy, r = 6.0, 10.0, 3.2
    ring = hexrgb("#7a2020") if warning else hexrgb("#1f5a3c")
    glow = hexrgb("#ff5050") if warning else hexrgb("#5cffa0")
    for py in range(7, 14):
        for px in range(2, 11):
            d = np.hypot(px - cx, py - cy)
            if abs(d - r) < 0.5:
                rgb[py, px] = ring
    # A storm echo on the scope: green and yellow, or a red tornado marker when warning.
    if warning:
        if blink:
            for (px, py) in [(7, 9), (8, 9), (9, 9), (8, 10)]:
                rgb[py, px] = hexrgb("#ff2a2a")
            rgb[9, 8] = hexrgb("#ffffff")
    else:
        for (px, py, c) in [(7, 9, "#2fd84a"), (8, 9, "#e8d21a"), (8, 10, "#2fd84a"), (7, 8, "#1f9e35")]:
            rgb[py, px] = hexrgb(c)
    # The sweep line from the centre.
    for k in np.linspace(0.6, r, 6):
        px = int(round(cx + np.sin(angle) * k))
        py = int(round(cy - np.cos(angle) * k))
        if 2 <= px <= 10 and 7 <= py <= 13:
            rgb[py, px] = glow
    rgb[int(cy), int(cx)] = hexrgb("#ffffff") if not warning else hexrgb("#ffb0b0")
    # Status lamps beside the scope.
    for i, py in enumerate((8, 10, 12)):
        if warning:
            lit = blink if i == 0 else not blink
            rgb[py, 12] = hexrgb("#ff3030") if lit else hexrgb("#5a1212")
        else:
            rgb[py, 12] = hexrgb(("#5cffa0", "#e8d21a", "#3d8c5e")[i])


def weather_radar():
    side = radar_panel(21)
    for py in (8, 10, 12):
        side[py, 3:13] = hexrgb("#7b8187")
        side[py + 1, 3:13] = hexrgb("#dde0e3")
    for (px, py) in [(1, 6), (14, 6), (1, 14), (14, 14)]:
        side[py, px] = hexrgb("#8d9298")
    save_icon(os.path.join(BLOCK_TEX, "weather_radar_side.png"), side, np.ones((16, 16), bool))

    bottom = radar_panel(22)
    save_icon(os.path.join(BLOCK_TEX, "weather_radar_bottom.png"), bottom, np.ones((16, 16), bool))

    # The console's top, round the radome: a hatch, vents and corner bolts.
    top = radar_panel(23)
    for (px, py) in [(1, 1), (14, 1), (1, 14), (14, 14)]:
        top[py, px] = hexrgb("#7b8187")
    save_icon(os.path.join(BLOCK_TEX, "weather_radar_top.png"), top, np.ones((16, 16), bool))

    # The radome: white panels with faint seams, shaded toward the bottom of each side.
    x, y = pixel_grid()
    dome = lerp_rgb(hexrgb("#f4f6f8"), hexrgb("#d5dade"), y / 15.0)
    seams = ((x + 2 * (y // 3)) % 5 == 0) | (y % 3 == 0)
    dome[seams] = dome[seams] * 0.93
    save_icon(os.path.join(BLOCK_TEX, "weather_radar_dome.png"), dome, np.ones((16, 16), bool))

    # Animated fronts: the sweep turning, or the warning flashing.
    for warning, frames in ((False, 16), (True, 8)):
        strip = np.zeros((16 * frames, 16, 3))
        for f in range(frames):
            rgb = radar_panel(24)
            angle = 2 * np.pi * f / frames if not warning else 2 * np.pi * f / frames * 2
            radar_screen(rgb, angle, warning, blink=(f // 2) % 2 == 0)
            for (px, py) in [(1, 1), (14, 1)]:
                rgb[py, px] = hexrgb("#8d9298")
            strip[16 * f:16 * (f + 1)] = rgb
        name = "weather_radar_front_warning" if warning else "weather_radar_front"
        save_icon(os.path.join(BLOCK_TEX, name + ".png"), strip, np.ones((16 * frames, 16), bool))
        write_json(os.path.join(BLOCK_TEX, name + ".png.mcmeta"), {"animation": {"frametime": 3 if warning else 2}})


def siren_metal(seed):
    """Galvanised steel, a little mottled by the weather."""
    local = np.random.default_rng(seed)
    base, light, dark = hexrgb("#9da3a8"), hexrgb("#b4b9bd"), hexrgb("#868c92")
    n = local.random((16, 16))
    rgb = np.where((n > 0.78)[..., None], light, base)
    return np.where((n < 0.16)[..., None], dark, rgb)


def siren_drum(shift):
    """The siren's drum, safety yellow with its louvred ports, turned `shift` pixels round."""
    local = np.random.default_rng(31)
    x, y = pixel_grid()
    rgb = lerp_rgb(hexrgb("#f0c845"), hexrgb("#c99a22"), np.clip((y - 4) / 7.0, 0, 1))
    rgb = np.where((local.random((16, 16)) > 0.85)[..., None], rgb * 0.94, rgb)
    rgb[4, :] = hexrgb("#f7dc7a")
    rgb[10, :] = hexrgb("#8f6a12")
    # Ports: a slot every four pixels, dark inside with a lit lower lip, round the drum.
    col = (x.astype(int) + shift) % 4
    ports = (col < 2) & (y >= 6) & (y <= 8)
    rgb[ports] = hexrgb("#2a2410")
    rgb[ports & (col == 1)] = hexrgb("#4a3c18")
    lip = (col < 2) & (y == 9)
    rgb[lip] = hexrgb("#ffe58f")
    return rgb


def tornado_siren():
    metal = siren_metal(41)
    for (px, py) in [(2, 2), (13, 2), (2, 13), (13, 13)]:
        metal[py, px] = hexrgb("#5f6569")
    save_icon(os.path.join(BLOCK_TEX, "tornado_siren_metal.png"), metal, np.ones((16, 16), bool))

    save_icon(os.path.join(BLOCK_TEX, "tornado_siren_drum.png"), siren_drum(0), np.ones((16, 16), bool))
    # Spinning: the drum turns, a port's width every other tick.
    frames = 4
    strip = np.zeros((16 * frames, 16, 3))
    for f in range(frames):
        strip[16 * f:16 * (f + 1)] = siren_drum(f)
    save_icon(os.path.join(BLOCK_TEX, "tornado_siren_drum_spinning.png"), strip, np.ones((16 * frames, 16), bool))
    write_json(os.path.join(BLOCK_TEX, "tornado_siren_drum_spinning.png.mcmeta"), {"animation": {"frametime": 2}})

    # The beacon on top: a red lens, dark when quiet, flashing as it turns while the siren wails.
    x, y = pixel_grid()
    d = np.hypot(x - 7.5, y - 7.5)
    off = lerp_rgb(hexrgb("#7a1d1d"), hexrgb("#4a1010"), np.clip(y / 15.0, 0, 1))
    off[2:5, 6:8] = hexrgb("#a94545")
    save_icon(os.path.join(BLOCK_TEX, "tornado_siren_lamp.png"), off, np.ones((16, 16), bool))
    frames = 4
    strip = np.zeros((16 * frames, 16, 3))
    for f in range(frames):
        glow = 0.55 + 0.45 * np.cos(2 * np.pi * (x / 16.0 - f / frames)) ** 2
        rgb = lerp_rgb(hexrgb("#ff8a6a"), hexrgb("#e01e1e"), np.clip(d / 9.0, 0, 1)) * glow[..., None]
        rgb = np.clip(rgb, 0, 1)
        rgb[2:5, 6:8] = hexrgb("#fff0e8")
        strip[16 * f:16 * (f + 1)] = rgb
    save_icon(os.path.join(BLOCK_TEX, "tornado_siren_lamp_on.png"), strip, np.ones((16 * frames, 16), bool))
    write_json(os.path.join(BLOCK_TEX, "tornado_siren_lamp_on.png.mcmeta"), {"animation": {"frametime": 2}})


def write_json(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        json.dump(data, f, indent=2)
        f.write("\n")


def models():
    """Item and block model definitions for the remnants and the weather controller."""
    for name in ("hailstone", "bottled_rain", "storm_core", "lightning_in_a_bottle",
                 "charged_ender_pearl", "charged_enderman_spawn_egg"):
        write_json(os.path.join(ASSETS, "models", "item", name + ".json"),
                   {"parent": "minecraft:item/generated", "textures": {"layer0": f"storms:item/{name}"}})
        write_json(os.path.join(ASSETS, "items", name + ".json"),
                   {"model": {"type": "minecraft:model", "model": f"storms:item/{name}"}})
    for mode in CONTROLLER_MODES:
        write_json(os.path.join(ASSETS, "models", "block", f"weather_controller_{mode}.json"), {
            "parent": "minecraft:block/cube_bottom_top",
            "textures": {
                "bottom": "storms:block/weather_controller_bottom",
                "side": f"storms:block/weather_controller_side_{mode}",
                "top": f"storms:block/weather_controller_top_{mode}",
            },
        })
    write_json(os.path.join(ASSETS, "blockstates", "weather_controller.json"), {
        "variants": {f"mode={mode}": {"model": f"storms:block/weather_controller_{mode}"} for mode in CONTROLLER_MODES}
    })
    write_json(os.path.join(ASSETS, "items", "weather_controller.json"),
               {"model": {"type": "minecraft:model", "model": "storms:block/weather_controller_thunder"}})

    # The weather radar: a console with its scope on the front, and a radome on top.
    def face(texture, uv, cull=None):
        f = {"texture": texture, "uv": uv}
        if cull:
            f["cullface"] = cull
        return f

    for state in ("", "_warning"):
        lower = [0, 5, 16, 16]
        write_json(os.path.join(ASSETS, "models", "block", f"weather_radar{state}.json"), {
            "parent": "minecraft:block/block",
            "textures": {
                "particle": "storms:block/weather_radar_side",
                "front": f"storms:block/weather_radar_front{state}",
                "side": "storms:block/weather_radar_side",
                "top": "storms:block/weather_radar_top",
                "bottom": "storms:block/weather_radar_bottom",
                "dome": "storms:block/weather_radar_dome",
            },
            "elements": [
                {"from": [0, 0, 0], "to": [16, 11, 16], "faces": {
                    "north": face("#front", lower, "north"),
                    "south": face("#side", lower, "south"),
                    "east": face("#side", lower, "east"),
                    "west": face("#side", lower, "west"),
                    "up": face("#top", [0, 0, 16, 16]),
                    "down": face("#bottom", [0, 0, 16, 16], "down"),
                }},
                {"from": [2.5, 11, 2.5], "to": [13.5, 14, 13.5], "faces": {
                    d: face("#dome", [2.5, 10, 13.5, 13]) for d in ("north", "south", "east", "west")
                } | {"up": face("#dome", [2.5, 2.5, 13.5, 13.5])}},
                {"from": [4.5, 14, 4.5], "to": [11.5, 15.5, 11.5], "faces": {
                    d: face("#dome", [4.5, 4, 11.5, 5.5]) for d in ("north", "south", "east", "west")
                } | {"up": face("#dome", [4.5, 4.5, 11.5, 11.5])}},
                {"from": [6.5, 15.5, 6.5], "to": [9.5, 16, 9.5], "faces": {
                    d: face("#dome", [6.5, 1, 9.5, 1.5]) for d in ("north", "south", "east", "west")
                } | {"up": face("#dome", [6.5, 6.5, 9.5, 9.5], "up")}},
            ],
        })
    rotation = {"north": 0, "east": 90, "south": 180, "west": 270}
    write_json(os.path.join(ASSETS, "blockstates", "weather_radar.json"), {"variants": {
        f"facing={facing},warning={str(warning).lower()}": {
            "model": "storms:block/weather_radar" + ("_warning" if warning else ""),
            **({"y": y} if y else {}),
        }
        for facing, y in rotation.items() for warning in (False, True)
    }})
    write_json(os.path.join(ASSETS, "items", "weather_radar.json"),
               {"model": {"type": "minecraft:model", "model": "storms:block/weather_radar"}})

    # The tornado siren: a yellow drum with louvred ports on a short post, and a beacon on top.
    def box(frm, to, side, uv_side, top=None, bottom=None, cull_down=False):
        w = to[0] - frm[0]
        faces = {d: face(side, uv_side) for d in ("north", "south", "east", "west")}
        lo, hi = 8 - w / 2, 8 + w / 2
        faces["up"] = face(top or side, [lo, lo, hi, hi])
        faces["down"] = face(bottom or top or side, [lo, lo, hi, hi], "down" if cull_down else None)
        return {"from": frm, "to": to, "faces": faces}

    for state in ("", "_sounding"):
        write_json(os.path.join(ASSETS, "models", "block", f"tornado_siren{state}.json"), {
            "parent": "minecraft:block/block",
            "textures": {
                "particle": "storms:block/tornado_siren_drum",
                "drum": "storms:block/tornado_siren_drum" + ("_spinning" if state else ""),
                "metal": "storms:block/tornado_siren_metal",
                "lamp": "storms:block/tornado_siren_lamp" + ("_on" if state else ""),
            },
            "elements": [
                box([2, 0, 2], [14, 2, 14], "#metal", [2, 14, 14, 16], cull_down=True),
                box([6, 2, 6], [10, 5, 10], "#metal", [6, 6, 10, 9]),
                box([2, 5, 2], [14, 12, 14], "#drum", [2, 4, 14, 11], top="#metal"),
                box([3, 12, 3], [13, 13, 13], "#metal", [3, 3, 13, 4]),
                box([5, 13, 5], [11, 14, 11], "#metal", [5, 7, 11, 8]),
                box([6.5, 14, 6.5], [9.5, 16, 9.5], "#lamp", [5, 4, 11, 8]),
            ],
        })
    write_json(os.path.join(ASSETS, "blockstates", "tornado_siren.json"), {"variants": {
        "sounding=false": {"model": "storms:block/tornado_siren"},
        "sounding=true": {"model": "storms:block/tornado_siren_sounding"},
    }})
    write_json(os.path.join(ASSETS, "items", "tornado_siren.json"),
               {"model": {"type": "minecraft:model", "model": "storms:block/tornado_siren"}})

    # Twisted wood: a log that can lie in any direction, and two plain cubes.
    for suffix, parent in (("", "cube_column"), ("_horizontal", "cube_column_horizontal")):
        write_json(os.path.join(ASSETS, "models", "block", f"twisted_log{suffix}.json"), {
            "parent": f"minecraft:block/{parent}",
            "textures": {"end": "storms:block/twisted_log_top", "side": "storms:block/twisted_log"},
        })
    write_json(os.path.join(ASSETS, "blockstates", "twisted_log.json"), {"variants": {
        "axis=x": {"model": "storms:block/twisted_log_horizontal", "x": 90, "y": 90},
        "axis=y": {"model": "storms:block/twisted_log"},
        "axis=z": {"model": "storms:block/twisted_log_horizontal", "x": 90},
    }})
    for name in ("twisted_timber", "twisted_planks"):
        write_json(os.path.join(ASSETS, "models", "block", f"{name}.json"),
                   {"parent": "minecraft:block/cube_all", "textures": {"all": f"storms:block/{name}"}})
        write_json(os.path.join(ASSETS, "blockstates", f"{name}.json"), {"variants": {"": {"model": f"storms:block/{name}"}}})
    for name in ("twisted_log", "twisted_timber", "twisted_planks"):
        write_json(os.path.join(ASSETS, "items", f"{name}.json"),
                   {"model": {"type": "minecraft:model", "model": f"storms:block/{name}"}})
    for name in ("shaken_sand", "shaken_red_sand"):
        write_json(os.path.join(ASSETS, "models", "block", f"{name}.json"),
                   {"parent": "minecraft:block/cube_all", "textures": {"all": f"storms:block/{name}"}})
        write_json(os.path.join(ASSETS, "blockstates", f"{name}.json"), {"variants": {"": {"model": f"storms:block/{name}"}}})
        write_json(os.path.join(ASSETS, "items", f"{name}.json"),
                   {"model": {"type": "minecraft:model", "model": f"storms:block/{name}"}})


def icons():
    for d in (ITEM_TEX, BLOCK_TEX, ENTITY_TEX):
        os.makedirs(d, exist_ok=True)
    twisted_log()
    twisted_timber()
    twisted_planks()
    shaken_sand("shaken_sand", SHAKEN_SAND, 61)
    shaken_sand("shaken_red_sand", SHAKEN_RED_SAND, 67)
    hailstone_icon()
    bottled_rain()
    storm_core()
    lightning_in_a_bottle()
    charged_ender_pearl()
    charged_enderman_spawn_egg()
    charged_enderman_aura()
    weather_controller()
    weather_radar()
    tornado_siren()
    models()


def supercell_scene(w, h, funnel_x, sway, radius, dust):
    """A tornado touching down under the eerie green sky of a supercell: an RGB array in [0, 1].
    The funnel stands at funnel_x of the width, wanders sway pixels either way, is radius pixels
    wide at the cloud base, and kicks up dust (rx, ry) = dust pixels wide."""
    y, x = np.mgrid[0:h, 0:w].astype(np.float64)
    yn = y / h
    sky_top = np.array([0.10, 0.12, 0.14])
    sky_low = np.array([0.45, 0.52, 0.47])  # the eerie green of a tornadic supercell
    t = np.clip(yn * 1.3, 0, 1)[..., None]
    img = sky_top * (1 - t) + sky_low * t
    clouds = fbm(256, octaves=6, base=3, stretch=(1.6, 0.8), seed=7)
    clouds = np.asarray(Image.fromarray((clouds * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC)) / 255.0
    base = np.clip(1.0 - np.abs(yn - 0.3) * 4.0, 0, 1)[..., None]
    img = img * (1 - 0.6 * base * clouds[..., None]) + 0.05 * base
    # Funnel: radius shrinking toward the ground, slight S-curve
    cx = w * funnel_x + sway * np.sin(yn * 3.3)
    width = 6 + radius * np.clip(1 - (yn - 0.32) / 0.55, 0, 1) ** 2.2
    inside = np.abs(x - cx) < width
    funnel_mask = inside & (yn > 0.3) & (yn < 0.88)
    shade = 0.28 + 0.12 * fbm(256, base=2, stretch=(0.3, 3), seed=9)
    shade = np.asarray(Image.fromarray((shade * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC)) / 255.0
    img[funnel_mask] = img[funnel_mask] * 0.35 + shade[funnel_mask][..., None] * 0.65
    # Debris cloud at the base
    dust_r = np.sqrt(((x - cx) / dust[0]) ** 2 + ((y - h * 0.86) / dust[1]) ** 2)
    d = np.clip(1.0 - dust_r, 0, 1)[..., None] * 0.8
    img = img * (1 - d) + np.array([0.30, 0.26, 0.21]) * d
    # Ground
    ground = (yn > 0.88)[..., None]
    return np.where(ground, np.array([0.13, 0.2, 0.11]), img)


def logo(w=512, h=256):
    img = supercell_scene(w, h, funnel_x=0.62, sway=18, radius=70, dust=(70.0, 24.0))
    # Title text drawn as simple block letters
    from PIL import ImageDraw, ImageFont
    out = Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8))
    draw = ImageDraw.Draw(out)
    try:
        font = ImageFont.truetype("DejaVuSans-Bold.ttf", 64)
    except OSError:
        font = ImageFont.load_default()
    draw.text((34, 150), "STORMS", fill=(235, 238, 240), font=font, stroke_width=3, stroke_fill=(20, 22, 26))
    out.save(os.path.join(ROOT, "storms_logo.png"))


def avatar(size=400):
    """The square picture on the CurseForge project page, which must be 400x400. It is shown
    small in search results, so it is a bold silhouette: a dark funnel hanging from the cloud base
    against the bright green-grey inflow sky, a lightning bolt, and blocky ground."""
    from PIL import ImageDraw, ImageFilter
    r = np.random.default_rng(31)
    w = h = size
    y, x = np.mgrid[0:h, 0:w].astype(np.float64)
    yn, xn = y / h, x / w
    horizon = 0.84
    # The sky under the storm: dark up high, lightening to an eerie green glow at the horizon.
    t = np.clip((yn - 0.25) / (horizon - 0.25), 0, 1)[..., None]
    img = np.array([0.20, 0.25, 0.25]) * (1 - t) + np.array([0.62, 0.72, 0.60]) * t
    # The cloud base: dark and lumpy, lowering into a wall cloud where the funnel hangs.
    texture = fbm(256, octaves=6, base=3, stretch=(1.4, 0.7), seed=41)
    texture = np.asarray(Image.fromarray((texture * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC)) / 255.0
    wobble = fbm(256, octaves=4, base=4, seed=43)[128]
    wobble = np.interp(np.linspace(0, 255, w), np.arange(256), wobble)
    cx0 = 0.55 * w
    base = 0.26 + 0.05 * (wobble - 0.5) + 0.08 * np.exp(-((np.arange(w) - cx0) / 105.0) ** 2)
    cloud = np.clip((base[None, :] - yn) / 0.025, 0, 1)[..., None]
    cloud_col = (0.09 + 0.10 * texture + 0.05 * yn)[..., None] * np.array([1.0, 1.05, 1.05])
    # Rain falling from the far side of the storm.
    rain = fbm(256, octaves=3, base=6, stretch=(4.0, 0.3), seed=47)
    rain = np.asarray(Image.fromarray((rain * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC)) / 255.0
    curtain = np.clip((xn - 0.72) / 0.12, 0, 1) * np.clip((horizon - yn) / 0.1, 0, 1)
    img = img * (1 - 0.45 * curtain[..., None] * (0.6 + 0.4 * rain[..., None])) + 0.12 * curtain[..., None]
    # The funnel: a curved, tapering cone with soft edges and banding that winds round it.
    top = base[int(cx0)] - 0.06
    f = np.clip((yn - top) / (horizon - top), 0, 1)
    cx = cx0 + 34 * np.sin(f * 3.6) - 20 * f
    half = 7 + 78 * (1 - f) ** 2.6
    edge = np.clip((half - np.abs(x - cx)) / 2.5, 0, 1) * (yn > top) * (yn < horizon + 0.01)
    bands = 0.5 + 0.5 * np.sin((x - cx) / half * 2.2 + yn * 70)
    funnel_col = (0.16 + 0.05 * bands)[..., None] * np.array([1.0, 1.02, 1.0])
    img = img * (1 - edge[..., None]) + funnel_col * edge[..., None]
    img = img * (1 - cloud) + cloud_col * cloud
    # Debris whirling round the base.
    gx = cx0 + 34 * np.sin(3.6) - 20
    dust_r = np.sqrt(((x - gx) / 62.0) ** 2 + ((y - h * (horizon - 0.02)) / 26.0) ** 2)
    d = (np.clip(1.0 - dust_r, 0, 1) ** 0.7 * (0.55 + 0.45 * texture))[..., None]
    img = img * (1 - d) + np.array([0.27, 0.23, 0.18]) * d
    out = Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8))
    # Lightning: a jagged bolt from the cloud base on the left, with a glow round it.
    bolt = [(0.22 * w, base[int(0.22 * w)] * h - 4)]
    while bolt[-1][1] < horizon * h - 2:
        bx, by = bolt[-1]
        bolt.append((bx + r.uniform(-14, 10), min(horizon * h, by + r.uniform(14, 30))))
    glow = Image.new("L", (w, h), 0)
    ImageDraw.Draw(glow).line(bolt, fill=255, width=9)
    glow = np.asarray(glow.filter(ImageFilter.GaussianBlur(7)), dtype=np.float64)[..., None] / 255.0
    arr = np.asarray(out, dtype=np.float64) / 255.0
    arr = arr + glow * 0.55 * np.array([0.85, 0.85, 1.0])
    out = Image.fromarray((np.clip(arr, 0, 1) * 255).astype(np.uint8))
    ImageDraw.Draw(out).line(bolt, fill=(246, 244, 255), width=3)
    # Blocky ground, a block tall here and there, grass on top, and a couple of trees.
    draw = ImageDraw.Draw(out)
    block = 16
    ground = int(horizon * h)
    for bx in range(0, w, block):
        gy = ground - block * int(r.choice([0, 0, 0, 1]))
        draw.rectangle([bx, gy, bx + block - 1, h], fill=(38, 58, 30))
        draw.rectangle([bx, gy, bx + block - 1, gy + 3], fill=(62, 92, 44))
    for tx, height in ((0.08, 2), (0.9, 3)):
        px = int(tx * w) // block * block
        trunk = ground - block * height
        draw.rectangle([px + 4, trunk, px + 11, ground], fill=(46, 34, 24))
        draw.rectangle([px - block, trunk - block, px + 2 * block - 1, trunk + block // 2], fill=(30, 48, 26))
        draw.rectangle([px - block // 2, trunk - 2 * block, px + 3 * block // 2 - 1, trunk - block], fill=(30, 48, 26))
    os.makedirs(CURSEFORGE, exist_ok=True)
    out.save(os.path.join(CURSEFORGE, "avatar.png"))


def particle_json(name, textures):
    with open(os.path.join(PARTICLES, name + ".json"), "w") as f:
        f.write('{\n  "textures": [\n' + ",\n".join(f'    "storms:{t}"' for t in textures) + "\n  ]\n}\n")


# ----------------------------------------------------------------------------------------------
# Sounds (periodic spectral synthesis → seamless loops)

SR = 44100


def shaped_noise(seconds, shape_fn, seed):
    n = int(SR * seconds)
    r = np.random.default_rng(seed)
    freqs = np.fft.rfftfreq(n, 1.0 / SR)
    mag = shape_fn(np.maximum(freqs, 1.0))
    phase = r.uniform(0, 2 * np.pi, len(freqs))
    spec = mag * np.exp(1j * phase)
    spec[0] = 0
    sig = np.fft.irfft(spec, n)
    return sig / (np.abs(sig).max() + 1e-12)


def lfo(seconds, cycles, phase=0.0):
    t = np.arange(int(SR * seconds)) / SR
    return np.sin(2 * np.pi * cycles * t / seconds + phase)


def band(f, lo, hi, slope=2.0):
    return 1.0 / (1.0 + (lo / f) ** (2 * slope)) / (1.0 + (f / hi) ** (2 * slope))


def write_ogg(name, signal):
    signal = signal / (np.abs(signal).max() + 1e-12) * 0.89
    pcm = (signal * 32767).astype(np.int16)
    with tempfile.TemporaryDirectory() as tmp:
        wav_path = os.path.join(tmp, "s.wav")
        with wave.open(wav_path, "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(SR)
            w.writeframes(pcm.tobytes())
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav_path, "-c:a", "libvorbis", "-q:a", "5",
                        "-fflags", "+bitexact", "-flags:a", "+bitexact",
                        os.path.join(SOUNDS, name + ".ogg")], check=True)


def tornado_roar():
    """Continuous freight-train / waterfall roar: deep rumble + broadband roar + debris hiss."""
    sec = 12.0
    rumble = shaped_noise(sec, lambda f: band(f, 18, 140, 1.5) / f ** 0.5, 1)
    roar = shaped_noise(sec, lambda f: band(f, 90, 1100, 1.2) / f ** 0.35, 2)
    hiss = shaped_noise(sec, lambda f: band(f, 1800, 7000, 1.0), 3)
    # Slow surges (whole number of cycles per loop so it repeats seamlessly)
    surge = 0.75 + 0.15 * lfo(sec, 2) + 0.1 * lfo(sec, 5, 1.3)
    flutter = 0.88 + 0.12 * lfo(sec, 41, 0.4) * lfo(sec, 3, 0.2)
    sig = (1.0 * rumble + 0.75 * roar * flutter + 0.12 * hiss * (0.7 + 0.3 * lfo(sec, 7))) * surge
    write_ogg("tornado_roar", sig)


def storm_wind():
    """Gusty wind with a faint howl from flow around obstacles."""
    sec = 10.0
    body = shaped_noise(sec, lambda f: band(f, 60, 900, 1.0) / f ** 0.6, 11)
    sig = body * (0.6 + 0.4 * (0.5 + 0.5 * lfo(sec, 3)) * (0.7 + 0.3 * lfo(sec, 7, 2.0)))
    for k, (fc, bw, cyc) in enumerate([(420, 25, 2), (610, 30, 3), (880, 40, 5)]):
        whistle = shaped_noise(sec, lambda f, fc=fc, bw=bw: np.exp(-((f - fc) / bw) ** 2), 20 + k)
        sig += 0.18 * whistle * np.clip(lfo(sec, cyc, k), 0, 1) ** 2
    write_ogg("storm_wind", sig)


def hail_clatter():
    """Dense clatter of hailstones on the ground and roofs."""
    sec = 4.0
    n = int(SR * sec)
    sig = np.zeros(n)
    r = np.random.default_rng(31)
    click = shaped_noise(0.02, lambda f: band(f, 1500, 9000, 1.0), 32)
    env = np.exp(-np.arange(len(click)) / (SR * 0.004))
    for _ in range(int(sec * 95)):
        pos = r.integers(0, n - len(click))
        sig[pos:pos + len(click)] += click * env * r.uniform(0.2, 1.0)
    sig += 0.12 * shaped_noise(sec, lambda f: band(f, 2000, 8000, 1.0), 33)
    write_ogg("hail", sig)


def debris_impact(i):
    sec = 0.6
    t = np.arange(int(SR * sec)) / SR
    thump = np.sin(2 * np.pi * (70 + 30 * i) * t * (1 - 0.3 * t)) * np.exp(-t / 0.09)
    crack = shaped_noise(sec, lambda f: band(f, 300, 4000, 1.0), 40 + i) * np.exp(-t / 0.05)
    write_ogg(f"debris_impact_{i}", thump * 0.9 + crack * 0.7)


def siren_wail():
    """
    One wail of a two-tone outdoor warning siren, sixteen seconds: its rotor winds up, holds its
    full blaring pitch while the horn turns past, then slows steadily and long, not dying away,
    to where the next wail picks it up again. The two tones a minor third apart give the eerie
    chord. Played back to back, wail after wail, it rises and falls as a siren does.
    """
    sec = 16.0
    t = np.arange(int(SR * sec)) / SR
    peak = 470.0
    low = 0.45
    rise, hold = 3.5, 10.0
    # Winding up from where the last wail left off, quickly at first and settling at full speed.
    up = low + (1.0 - low) * (1.0 - np.exp(-t / 0.9)) / (1.0 - np.exp(-rise / 0.9))
    # Easing off the power: a long, even slide back down, not a sudden droop.
    u = np.clip((t - hold) / (sec - hold), 0.0, 1.0)
    down = 1.0 - (1.0 - low) * u * u * (3.0 - 2.0 * u)
    speed = np.where(t < rise, up, np.where(t < hold, 1.0, down))
    f = peak * speed
    phase = 2 * np.pi * np.cumsum(f) / SR
    loud = speed ** 1.3
    sig = np.zeros_like(t)
    for ratio, gain in ((1.0, 1.0), (1.2, 0.8)):
        p = phase * ratio
        # Air chopped by the rotor's ports: a rounded square wave, rich in odd harmonics.
        sig += gain * (np.tanh(2.5 * np.sin(p)) + 0.25 * np.sin(2 * p))
    # The horn turns: louder each time it points this way.
    turning = 0.7 + 0.3 * np.cos(2 * np.pi * t / 4.5) ** 2
    rush = shaped_noise(sec, lambda fr: band(fr, 400, 3500, 1.0), 51)
    sig = (sig + 0.18 * rush) * loud * turning
    # Echoes off the land around: a siren is heard from far away.
    out = sig.copy()
    for delay, gain in ((0.23, 0.22), (0.61, 0.14), (1.07, 0.07)):
        k = int(SR * delay)
        out[k:] += gain * sig[:-k]
    fade = np.minimum(1.0, np.minimum(t / 0.05, (sec - t) / 0.05))
    write_ogg("siren_wail", out * fade)


def earthquake_rumble():
    """
    The ground shaking: a deep rumble felt as much as heard, a growl from the rock grinding, and
    things rattling and creaking. Jolts come and go irregularly. Loops seamlessly.
    """
    sec = 10.0
    n = int(SR * sec)
    t = np.arange(n) / SR
    rumble = shaped_noise(sec, lambda f: band(f, 14, 80, 2.0) / f ** 0.3, 61)
    growl = shaped_noise(sec, lambda f: band(f, 70, 420, 1.5) / f ** 0.5, 62)
    # Jolts: slow, irregular surges in strength (whole cycles, so the loop is seamless).
    jolts = 0.65 + 0.2 * lfo(sec, 3, 0.7) + 0.1 * lfo(sec, 7, 2.1) + 0.05 * lfo(sec, 13, 0.3)
    sig = 1.0 * rumble * jolts + 0.45 * growl * jolts ** 2
    # Rattling and creaking: short knocks scattered through the loop.
    r = np.random.default_rng(63)
    knock = shaped_noise(0.05, lambda f: band(f, 500, 3500, 1.0), 64)
    env = np.exp(-np.arange(len(knock)) / (SR * 0.008))
    for _ in range(int(sec * 14)):
        pos = r.integers(0, n - len(knock))
        sig[pos:pos + len(knock)] += 0.25 * knock * env * r.uniform(0.2, 1.0) * jolts[pos]
    write_ogg("earthquake_rumble", sig)


def tsunami_roar():
    """
    A tsunami coming in: the roar of a wall of broken water, deeper and steadier than surf,
    with the hiss of foam and surges as it smashes into things. Loops seamlessly.
    """
    sec = 12.0
    rumble = shaped_noise(sec, lambda f: band(f, 25, 160, 1.5) / f ** 0.4, 71)
    roar = shaped_noise(sec, lambda f: band(f, 120, 1600, 1.2) / f ** 0.3, 72)
    hiss = shaped_noise(sec, lambda f: band(f, 2000, 9000, 1.0), 73)
    surge = 0.75 + 0.15 * lfo(sec, 2, 0.4) + 0.1 * lfo(sec, 5, 1.9)
    churn = 0.85 + 0.15 * lfo(sec, 31, 0.2) * lfo(sec, 4, 1.1)
    sig = (0.9 * rumble + 0.8 * roar * churn + 0.3 * hiss * (0.6 + 0.4 * lfo(sec, 6, 0.8))) * surge
    write_ogg("tsunami_roar", sig)


# ----------------------------------------------------------------------------------------------
# Charred logs: what a firestorm leaves of a tree trunk.

CHAR_SIZE = 32
CHAR_FRAMES = 16


def char_cells(size, n, stretch, seed):
    """Charred wood cracks into blocks (alligatoring), drawn out along the grain: cells of a
    tiling Voronoi pattern. Returns the distance to each pixel's cell centre, how close it is to
    a crack between cells (0 on the crack), and which cell it's in."""
    r = np.random.default_rng(seed)
    pts = r.random((n, 2))
    y, x = (np.mgrid[0:size, 0:size] + 0.5) / size
    d1 = np.full((size, size), 9.0)
    d2 = np.full((size, size), 9.0)
    idx = np.zeros((size, size), int)
    for i, (px, py) in enumerate(pts):
        for ox in (-1, 0, 1):
            for oy in (-1, 0, 1):
                d = np.sqrt((x - px - ox) ** 2 + ((y - py - oy) / stretch) ** 2)
                closer = d < d1
                d2 = np.where(closer, d1, np.minimum(d2, d))
                idx = np.where(closer, i, idx)
                d1 = np.where(closer, d, d1)
    return d1, d2 - d1, idx


def ember_ramp(g):
    """Glowing charcoal from cool to hot: black, deep red, red, orange, yellow-white."""
    stops = [(0.0, (0.0, 0.0, 0.0)), (0.22, (0.32, 0.02, 0.0)), (0.48, (0.74, 0.1, 0.0)),
             (0.74, (1.0, 0.4, 0.04)), (1.0, (1.0, 0.82, 0.42))]
    out = np.zeros(g.shape + (3,))
    g = np.clip(g, 0, 1)
    for (a, ca), (b, cb) in zip(stops, stops[1:]):
        t = np.clip((g - a) / (b - a), 0, 1)[..., None]
        sel = ((g >= a) & (g <= b))[..., None]
        out = np.where(sel, np.array(ca) * (1 - t) + np.array(cb) * t, out)
    return out


def char_surface(d1, crack, idx, seed):
    """Cold charcoal: raised blocks lit a little from above, with a dull sheen, and black cracks."""
    r = np.random.default_rng(seed)
    n = idx.max() + 1
    tone = 0.11 + 0.05 * r.random(n)
    shade = tone[idx] + 0.07 * np.clip(1.0 - d1 / (d1.max() + 1e-6) * 1.6, 0, 1)
    shade = np.where(crack < 0.018, 0.025, shade)
    shade = np.where((crack >= 0.018) & (crack < 0.03), shade * 0.55, shade)
    speck = r.random(d1.shape) < 0.035
    shade = np.where(speck, shade + 0.12, shade)
    return shade[..., None] * np.array([1.0, 0.93, 0.86])


def char_glow(d1, crack, idx, t, seed):
    """How hot the embers glow at time t (0..1 round the loop): in the cracks, each crack
    breathing on its own rhythm, with a few blocks smouldering all over under a skin of ash."""
    r = np.random.default_rng(seed)
    n = idx.max() + 1
    phase = r.random(n)
    heat = 0.55 + 0.45 * r.random(n)
    pulse = 0.7 + 0.3 * np.sin(2 * np.pi * (t + phase))
    flicker = 0.88 + 0.12 * np.sin(2 * np.pi * (2 * t + phase * 3.1))
    in_crack = np.clip(1.0 - crack / 0.06, 0, 1) ** 1.2
    glow = in_crack * (heat * pulse * flicker)[idx]
    hot_cells = r.random(n) < 0.12
    under_ash = np.where(hot_cells[idx], 0.32 * pulse[idx] * np.clip(1.0 - d1 * 6.0, 0, 1), 0.0)
    return np.clip(np.maximum(glow, under_ash), 0, 1)


def charred_log():
    size = CHAR_SIZE
    d1, crack, idx = char_cells(size, 22, 2.6, seed=7301)
    cold = char_surface(d1, crack, idx, 7302)
    save_rgba(os.path.join(BLOCK_TEX, "charred_log.png"), cold, np.ones((size, size)))
    frames = []
    for f in range(CHAR_FRAMES):
        g = char_glow(d1, crack, idx, f / CHAR_FRAMES, 7303)
        # The glow bleeds a dull red onto the charcoal around it.
        bleed = blur(g, 1.2)
        hot = np.clip(g * 1.25, 0, 1)
        rgb = cold * (1 - np.clip(g * 1.6, 0, 1)[..., None]) + ember_ramp(hot) * np.clip(g * 1.6, 0, 1)[..., None]
        rgb = rgb + np.array([0.42, 0.07, 0.0]) * bleed[..., None] * 0.6
        frames.append(np.clip(rgb, 0, 1))
    strip = np.concatenate(frames, axis=0)
    save_rgba(os.path.join(BLOCK_TEX, "smouldering_log.png"), strip, np.ones(strip.shape[:2]))
    animation_mcmeta(os.path.join(BLOCK_TEX, "smouldering_log.png"))

    # The end grain: blackened rings with checks cracked out from the heart, a charred rind.
    y, x = (np.mgrid[0:size, 0:size] + 0.5)
    cx = cy = size / 2
    rr = np.hypot(x - cx, y - cy) / (size / 2)
    th = np.arctan2(y - cy, x - cx)
    rng = np.random.default_rng(7304)
    checks = np.zeros((size, size))
    for a in rng.random(7) * 2 * np.pi:
        da = np.abs((th - a + np.pi) % (2 * np.pi) - np.pi)
        checks = np.maximum(checks, np.clip(1.0 - da * rr * size / 2.2, 0, 1) * (rr > 0.15))
    rings = 0.5 + 0.5 * np.cos(rr * 2 * np.pi * 5.5)
    shade = 0.1 + 0.05 * rings
    shade = np.where(checks > 0.5, 0.025, shade)
    shade = np.where(rr > 0.86, 0.07 + 0.04 * rng.random((size, size)), shade)
    shade = np.where(rr > 1.0, 0.05, shade)
    top_cold = shade[..., None] * np.array([1.0, 0.93, 0.86])
    save_rgba(os.path.join(BLOCK_TEX, "charred_log_top.png"), top_cold, np.ones((size, size)))
    frames = []
    for f in range(CHAR_FRAMES):
        t = f / CHAR_FRAMES
        pulse = 0.6 + 0.4 * np.sin(2 * np.pi * (t + rr * 1.3))
        g = np.clip(checks * 0.9 * pulse + (rings > 0.85) * (rr < 0.8) * 0.35 * (0.6 + 0.4 * np.sin(2 * np.pi * (t + 0.4))), 0, 1)
        g = g * (rr < 0.95)
        bleed = blur(g, 1.2)
        rgb = top_cold * (1 - g[..., None]) + ember_ramp(g) * g[..., None] ** 0.6
        rgb = rgb + np.array([0.28, 0.04, 0.0]) * bleed[..., None] * 0.5
        frames.append(np.clip(rgb, 0, 1))
    strip = np.concatenate(frames, axis=0)
    save_rgba(os.path.join(BLOCK_TEX, "smouldering_log_top.png"), strip, np.ones(strip.shape[:2]))
    animation_mcmeta(os.path.join(BLOCK_TEX, "smouldering_log_top.png"))

    # Models and block states: a log along any axis, cold or smouldering.
    for name in ("charred_log", "smouldering_log"):
        for suffix, parent in (("", "cube_column"), ("_horizontal", "cube_column_horizontal")):
            write_json(os.path.join(ASSETS, "models", "block", f"{name}{suffix}.json"), {
                "parent": f"minecraft:block/{parent}",
                "textures": {"end": f"storms:block/{name}_top", "side": f"storms:block/{name}"},
            })
    variants = {}
    for hot in (False, True):
        name = "smouldering_log" if hot else "charred_log"
        key = "true" if hot else "false"
        variants[f"axis=x,smouldering={key}"] = {"model": f"storms:block/{name}_horizontal", "x": 90, "y": 90}
        variants[f"axis=y,smouldering={key}"] = {"model": f"storms:block/{name}"}
        variants[f"axis=z,smouldering={key}"] = {"model": f"storms:block/{name}_horizontal", "x": 90}
    write_json(os.path.join(ASSETS, "blockstates", "charred_log.json"), {"variants": variants})
    write_json(os.path.join(ASSETS, "items", "charred_log.json"),
               {"model": {"type": "minecraft:model", "model": "storms:block/charred_log"}})


def fire_particles():
    """An ember: a tiny white-hot spark with a soft glow (tinted as it cools). Ash: grey flakes,
    ragged at the edges, some pale, some charred dark."""
    size = 16
    r = radial(size)
    alpha = np.clip(1.0 - r / 0.5, 0, 1) ** 2.2
    core = np.clip(1.0 - r / 0.18, 0, 1)
    rgb = np.ones((size, size, 3)) * (0.75 + 0.25 * core)[..., None]
    save_rgba(os.path.join(TEX, "ember.png"), rgb, np.clip(alpha + core, 0, 1))
    for i in range(3):
        rr = np.random.default_rng(8800 + i)
        y, x = np.mgrid[0:size, 0:size] / (size - 1.0) - 0.5
        ang = np.arctan2(y, x)
        edge_r = 0.32 + 0.08 * np.sin(3 * ang + rr.random() * 6) + 0.05 * np.sin(7 * ang + rr.random() * 6)
        shape = np.sqrt((x * (1.0 + 0.4 * i)) ** 2 + y ** 2) < edge_r
        grain = fbm(size, octaves=3, base=4, seed=8810 + i)
        tone = 0.55 + 0.35 * grain
        rgb = np.dstack([tone, tone * 0.98, tone * 0.95])
        alpha = shape * (0.75 + 0.25 * grain)
        save_rgba(os.path.join(TEX, f"ash_{i}.png"), rgb, alpha)
    particle_json("ember", ["ember"])
    particle_json("ash", [f"ash_{i}" for i in range(3)])


def volcanic_ash():
    """Fallen ash: fine grey grit, a little lumpy, flecked dark and light, in snow-like layers."""
    size = 16
    grain = fbm(size, octaves=4, base=4, seed=9101)
    r = np.random.default_rng(9102)
    tone = 0.47 + 0.12 * grain + 0.05 * r.random((size, size))
    dark = r.random((size, size)) < 0.07
    light = r.random((size, size)) < 0.05
    tone = np.where(dark, tone * 0.62, np.where(light, tone * 1.25, tone))
    rgb = np.dstack([tone, tone * 0.98, tone * 0.94])
    save_rgba(os.path.join(BLOCK_TEX, "volcanic_ash.png"), rgb, np.ones((size, size)))
    variants = {}
    for n in range(1, 9):
        if n == 8:
            write_json(os.path.join(ASSETS, "models", "block", "volcanic_ash_block.json"),
                       {"parent": "minecraft:block/cube_all", "textures": {"all": "storms:block/volcanic_ash"}})
            variants["layers=8"] = {"model": "storms:block/volcanic_ash_block"}
        else:
            write_json(os.path.join(ASSETS, "models", "block", f"volcanic_ash_height{2 * n}.json"),
                       {"parent": f"minecraft:block/snow_height{2 * n}",
                        "textures": {"particle": "storms:block/volcanic_ash", "texture": "storms:block/volcanic_ash"}})
            variants[f"layers={n}"] = {"model": f"storms:block/volcanic_ash_height{2 * n}"}
    write_json(os.path.join(ASSETS, "blockstates", "volcanic_ash.json"), {"variants": variants})
    write_json(os.path.join(ASSETS, "items", "volcanic_ash.json"),
               {"model": {"type": "minecraft:model", "model": "storms:block/volcanic_ash_height2"}})


def meteorite():
    """A meteorite: a dark, pitted fusion crust over iron, flecked with bright metal, with
    thumbprint hollows (regmaglypts). Hot, its cracks glow and pulse like a forge's coals."""
    size = CHAR_SIZE
    d1, crack, idx = char_cells(size, 14, 1.0, seed=9301)
    r = np.random.default_rng(9302)
    n = idx.max() + 1
    grain = fbm(size, octaves=4, base=4, seed=9303)
    pits = np.clip(1.0 - d1 / (d1.max() + 1e-6) * 1.4, 0, 1)
    tone = 0.11 + 0.06 * grain + 0.05 * (r.random(n))[idx] - 0.04 * pits
    tone = np.where(crack < 0.025, tone * 0.5, tone)
    flecks = r.random((size, size)) < 0.06
    rgb = np.dstack([tone, tone * 0.97, tone * 0.95])
    metal = np.array([0.62, 0.6, 0.58]) * (0.8 + 0.4 * r.random((size, size)))[..., None]
    rgb = np.where(flecks[..., None], metal, rgb)
    # A rusty tinge in places.
    rust = np.clip(fbm(size, octaves=3, base=3, seed=9304) - 0.55, 0, 1) * 1.5
    rgb = rgb + np.array([0.08, 0.03, 0.0]) * rust[..., None]
    save_rgba(os.path.join(BLOCK_TEX, "meteorite.png"), np.clip(rgb, 0, 1), np.ones((size, size)))
    frames = []
    for f in range(CHAR_FRAMES):
        g = char_glow(d1, crack, idx, f / CHAR_FRAMES, 9305)
        bleed = blur(g, 1.3)
        hot = np.clip(g * 1.3, 0, 1)
        k = np.clip(g * 1.7, 0, 1)[..., None]
        frame = rgb * (1 - k) + ember_ramp(hot) * k + np.array([0.45, 0.08, 0.0]) * bleed[..., None] * 0.7
        frames.append(np.clip(frame, 0, 1))
    strip = np.concatenate(frames, axis=0)
    save_rgba(os.path.join(BLOCK_TEX, "meteorite_hot.png"), strip, np.ones(strip.shape[:2]))
    animation_mcmeta(os.path.join(BLOCK_TEX, "meteorite_hot.png"))
    for name in ("meteorite", "meteorite_hot"):
        write_json(os.path.join(ASSETS, "models", "block", f"{name}.json"),
                   {"parent": "minecraft:block/cube_all", "textures": {"all": f"storms:block/{name}"}})
    write_json(os.path.join(ASSETS, "blockstates", "meteorite.json"), {"variants": {
        "hot=false": {"model": "storms:block/meteorite"}, "hot=true": {"model": "storms:block/meteorite_hot"}}})
    write_json(os.path.join(ASSETS, "items", "meteorite.json"),
               {"model": {"type": "minecraft:model", "model": "storms:block/meteorite"}})


def animation_mcmeta(path):
    with open(path + ".mcmeta", "w") as f:
        f.write('{\n  "animation": {\n    "frametime": 3,\n    "interpolate": true\n  }\n}\n')


# ----------------------------------------------------------------------------------------------
# Raindrops on the screen (drawn by client.ScreenRain)

GUI_TEX = os.path.join(ASSETS, "textures", "gui")


def raindrop(i, size=64, stretch=1.0, name=None):
    """A drop of rain on glass, seen against the sky: like a tiny lens it shows the world upside
    down, the dark ground in its top half and the bright sky in its bottom half, with a darker rim
    where it bends the light most and a sharp highlight near the top. Drawn faint over the view."""
    r_ = np.random.default_rng(9100 + i)
    h = int(size * stretch)
    y, x = np.mgrid[0:h, 0:size]
    xn = x / (size - 1.0) - 0.5
    yn = (y / (h - 1.0) - 0.5) * stretch
    ang = np.arctan2(yn, xn)
    wobble = 1.0 + 0.025 * np.sin(3 * ang + r_.random() * 6) + 0.015 * np.sin(5 * ang + r_.random() * 6)
    if stretch > 1.0:
        # A running drop: round at its leading (lower) end, drawn out behind it.
        yn = np.where(yn < 0, yn / stretch, yn)
    r = np.sqrt(xn ** 2 + yn ** 2) / (0.46 * wobble)
    inside = np.clip((1.0 - r) * 18.0, 0.0, 1.0)
    v = np.clip(y / (h - 1.0), 0, 1)
    ground = np.array([0.16, 0.18, 0.21])
    sky = np.array([0.82, 0.86, 0.92])
    t = np.clip((v - 0.25) / 0.6, 0, 1)[..., None]
    rgb = ground * (1 - t) + sky * t
    rim = np.clip((r - 0.72) / 0.28, 0, 1) ** 1.5
    rgb = rgb * (1 - 0.55 * rim[..., None])
    alpha = inside * (0.26 + 0.42 * rim + 0.12 * (1 - t[..., 0]))
    # The highlight: a small sharp glint near the top, and a faint one low on the other side.
    hl = np.exp(-(((x / (size - 1.0) - 0.36) / 0.09) ** 2 + ((y / (h - 1.0) - 0.28 / stretch) / (0.07 / stretch)) ** 2))
    hl2 = np.exp(-(((x / (size - 1.0) - 0.62) / 0.12) ** 2 + ((y / (h - 1.0) - (1 - 0.26 / stretch)) / (0.06 / stretch)) ** 2)) * 0.35
    glint = np.clip(hl + hl2, 0, 1) * inside
    rgb = rgb * (1 - glint[..., None]) + glint[..., None]
    alpha = np.maximum(alpha, glint * 0.95)
    os.makedirs(GUI_TEX, exist_ok=True)
    path = os.path.join(GUI_TEX, (name or f"raindrop_{i}") + ".png")
    save_rgba(path, rgb, alpha)
    # Drawn much smaller than this, so smoothly filtered rather than as pixels.
    with open(path + ".mcmeta", "w") as f:
        f.write('{\n  "texture": {\n    "blur": true,\n    "clamp": true\n  }\n}\n')


def raindrops():
    for i in range(3):
        raindrop(i)
    raindrop(3, size=32, stretch=2.0, name="raindrop_running")


def main():
    for d in (TEX, PARTICLES, SOUNDS):
        os.makedirs(d, exist_ok=True)
    for i in range(6):
        cloud(i)
    for i in range(4):
        funnel(i)
        dust(i)
        cloud_slab(i)
    for i in range(2):
        rain_shaft(i)
    hail()
    for i in range(2):
        snow_veil(i)
    for i in range(3):
        snowflake(i)
    icons()
    logo()
    avatar()
    particle_json("storm_cloud", [f"cloud_{i}" for i in range(6)] + [f"funnel_{i}" for i in range(4)]
                  + [f"cloud_slab_{i}" for i in range(4)])
    particle_json("storm_dust", [f"dust_{i}" for i in range(4)])
    particle_json("rain_shaft", [f"rain_shaft_{i}" for i in range(2)])
    particle_json("hailstone", ["hailstone"])
    particle_json("snow", [f"snow_veil_{i}" for i in range(2)] + [f"snowflake_{i}" for i in range(3)])
    tornado_roar()
    storm_wind()
    hail_clatter()
    debris_impact(1)
    debris_impact(2)
    siren_wail()
    earthquake_rumble()
    tsunami_roar()
    raindrops()
    charred_log()
    fire_particles()
    volcanic_ash()
    meteorite()
    print("assets generated")


if __name__ == "__main__":
    main()
