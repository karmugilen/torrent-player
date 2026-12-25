#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.11"
# dependencies = ["numpy", "pillow"]
# ///
"""Draws night.gif and night.png (a still, for reduced motion) for the README.

A moon that is a play button over a quiet sea, in dots. The horizon is the seek bar.

Run: uv run scripts/readme-graphics/night.py [OUTDIR]
"""

import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

OUT = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[2] / "docs/images/readme"
C, R, S = 150, 70, 8
N, MS = 80, 100
rng = np.random.default_rng(21)
y, x = np.mgrid[0:R, 0:C].astype(float)
SEA = 50
MX, MY, MR = 75, 25, 17.5
B4 = np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]) / 16 - 0.47
bay = np.tile(B4, (R // 4 + 1, C // 4 + 1))[:R, :C]


def noise(w, h, cx, cy, seed):
    r = np.random.default_rng(seed)
    out = np.zeros((h, w))
    a = 1
    t = 0
    for _ in range(4):
        g = r.random((int(h / cy) + 3, int(w / cx) + 3)).astype("f4")
        im = Image.fromarray(g).resize((int(g.shape[1] * cx), int(g.shape[0] * cy)), Image.BICUBIC)
        out += np.asarray(im)[:h, :w] * a
        t += a
        a *= 0.5
        cx = max(2, cx / 2)
        cy = max(1.5, cy / 2)
    return out / t


sheet = noise(C + 60, R, 34, 9, 5)
sheet2 = noise(C + 60, R, 34, 9, 9)
stars = [(int(rng.integers(0, C)), int(rng.integers(0, 36)), rng.random(), int(rng.integers(1, 4))) for _ in range(70)]
stars = [s for s in stars if np.hypot(s[0] - MX, s[1] - MY) > MR + 3]


# ink ramps, darkest to brightest
def hexs(s):
    return [tuple(int(h[i : i + 2], 16) for i in (0, 2, 4)) for h in s.split()]


RAMP = {
    "sky": hexs("1a2333 26334a 35465f 4d617d 7288a3 a3b4c8 d5dee9"),
    "sea": hexs("16202f 1e2c42 2c4162 3f5a82 6381ab 9fb6d2 e6edf5"),
    "moon": hexs("2b3445 5d6a7e 8d9aac b9c4d2 dce4ec eef3f7 ffffff"),
    "amb": hexs("3d2a12 6b4415 9c6518 cf8a1f f0b03a f9cc6b ffe6a8"),
    "land": hexs("14211e 1a2c26 22392f 2c4a3c 3a5f4c 4d7a62 6a9a7f"),
    "red": hexs("3a1614 5a1f1b 7f2a22 a8362a cc4a38 e0644f f08a72"),
}
KEYS = list(RAMP)
BG = (9, 13, 20)
Z = 4
tiles = {}
for ki, k in enumerate(KEYS):
    for l in range(7):
        im = Image.new("RGB", (S * Z, S * Z), BG)
        rad = (1.0 + l * 0.44 + (k == "land") * 0.8) * Z
        c = S * Z / 2
        ImageDraw.Draw(im).ellipse((c - rad, c - rad, c + rad, c + rad), fill=RAMP[k][l])
        tiles[ki, l] = np.asarray(im.resize((S, S), Image.BOX))
T = np.stack([np.stack([tiles[k, l] for l in range(7)]) for k in range(len(KEYS))])


def loop(a, sh, p, span):  # drift that joins up with itself
    f = lambda s: (lambda i, q: a[:, i : i + C] * (1 - q) + a[:, i + 1 : i + 1 + C] * q)(int(s), s % 1)
    w = 0.5 - 0.5 * np.cos(2 * np.pi * p)
    s1 = span * p
    s2 = span * ((p + 0.5) % 1)
    return (f(s1) * w + f(s2) * (1 - w) - 0.5) / np.sqrt(w * w + (1 - w) ** 2) + 0.5


tri = lambda e: (x - (MX - 5.6) >= -e) & (np.abs(y - MY) <= (MX + 9.6 + e - x) * 0.60)


def frame(i):
    p = i / N
    v = np.zeros((R, C))
    k = np.zeros((R, C), int)
    d = np.hypot(x - MX, y - MY)
    sky = y < SEA
    v = 0.06 + 0.20 * (y / SEA) ** 2.2 + 0.36 * np.exp(-np.clip(d - MR, 0, None) / 8.5)
    c = loop(sheet, 0, p, 14)
    c2 = loop(sheet2, 0, (p + 0.3) % 1, 22)
    cl = np.clip((c - 0.50) * 4.2, 0, 1) * np.clip(1.1 - np.abs(y - 13) / 17, 0, 1) + np.clip((c2 - 0.52) * 4.2, 0, 1) * np.clip(1 - np.abs(y - 40) / 9, 0, 1)
    v = v + cl * (0.32 + 0.34 * np.exp(-np.clip(d - MR, 0, None) / 26))
    moon = d <= MR
    face = 0.97 - 0.10 * np.clip((x - MX + y - MY) / MR / 1.4, 0, 1)
    for cx, cy, r in ((-9, -8, 3.2), (8, -10, 2.3), (-10, 7, 2.4), (5, 12, 2.8), (12, 5, 1.8)):
        face = face - 0.16 * (np.hypot(x - MX - cx, y - MY - cy) < r)
    wisp = np.clip((c2 - 0.60) * 4, 0, 1) * np.clip((y - MY - 6) / 8, 0, 1) * 0.35
    v = np.where(moon, face - wisp, v)
    k[moon] = 2
    edge = tri(1.3) & moon
    hole = tri(0) & moon
    v = np.where(edge, 0.30, v)
    v = np.where(hole, 0.05, v)
    k[hole] = 0
    j = np.where(moon, 0.25, 1)
    v = v + bay * 0.20 * j
    v[y >= SEA] = 0
    for sx, sy, ph, cy in stars:
        if cl[sy, sx] < 0.25:
            v[sy, sx] = 0.5 + 0.5 * np.sin(2 * np.pi * (cy * p + ph))
            k[sy, sx] = 2
    # sea: long swells, and the moon broken up on them
    q = np.clip((y - SEA) / (R - SEA), 0, 1)
    w = y >= SEA
    sw = np.sin(x * 0.16 + y * 1.9 + 2 * np.pi * p) * 0.5 + np.sin(x * 0.07 - y * 1.2 - 2 * np.pi * p) * 0.5
    sv = 0.18 + 0.12 * sw + 0.10 * (1 - q) + bay * 0.18
    gl = np.exp(-(((x - MX) / (6 + q * 20)) ** 2))
    rip = np.sin(x * 0.55 + y * 2.7 + 4 * np.pi * p) + np.sin(x * 0.31 - y * 3.6 - 2 * np.pi * p * 3 + 1)
    sv = sv + gl * np.clip(rip * 0.42 + 0.12, 0, 1) * (1.05 - 0.55 * q)
    v = np.where(w, sv * (1 - 0.35 * q), v)
    k = np.where(w, 1, k)
    # headlands
    h1 = SEA - np.clip(11 - (x * 0.42), 0, 99) - 1.6 * np.sin(x * 0.5) * (x < 24)
    h2 = SEA - np.clip((x - 122) * 0.30, 0, 8) - 1.2 * np.sin(x * 0.7) * (x > 122)
    land = ((y >= h1) & (x < 25) | (y >= h2) & (x > 123)) & sky
    rim = land & ~np.roll(land, 1, 0)
    v = np.where(land, 0.30 + 0.14 * (bay > 0.1) + 0.30 * rim, v)
    k = np.where(land, 4, k)
    # a house with its lights on
    for hx, hy in ((8, 40), (9, 40), (11, 40), (12, 40)):
        v[hy : hy + 2, hx] = 0.80 + 0.06 * np.sin(2 * np.pi * (2 * p + hx))
        k[hy : hy + 2, hx] = 3
    for r in range(3):
        v[38 - r, 5 + r : 16 - r] = 0.5
        k[38 - r, 5 + r : 16 - r] = 1
    for hx in (6, 7, 10, 13, 14):
        v[39:43, hx] = 0.45
        k[39:43, hx] = 2
    v[39, 6:15] = 0.45
    k[39, 6:15] = 2
    v[42, 6:15] = 0.4
    k[42, 6:15] = 2
    v[33:36, 13] = 0.5
    k[33:36, 13] = 5
    for hx, hy in ((134, 45), (139, 43), (145, 43)):
        v[hy, hx] = 0.75
        k[hy, hx] = 3
    for hx in (8, 9, 11, 12):
        for r in range(2, 9, 2):
            v[SEA + r, hx + int(round(np.sin(2 * np.pi * (2 * p) + r)))] = 0.55 - 0.05 * r
            k[SEA + r, hx + int(round(np.sin(2 * np.pi * (2 * p) + r)))] = 3
    # a boat with a lantern
    by = SEA + 5 + int(round(0.5 + 0.5 * np.sin(2 * np.pi * 2 * p)))
    bx = 112
    for r, (a, b) in enumerate(((0, 10), (1, 9))):
        v[by + r, bx + a : bx + b] = 0.5 - 0.2 * r
        k[by + r, bx + a : bx + b] = 5
    v[by - 6 : by, bx + 4] = 0.4
    k[by - 6 : by, bx + 4] = 2
    for a, b in ((-1, 2), (-2, 2), (-3, 1), (-4, 1), (-5, 0)):
        if b:
            v[by + a, bx + 5 : bx + 5 + b + 1] = 0.7
            k[by + a, bx + 5 : bx + 5 + b + 1] = 2
    v[by - 1, bx + 1] = 0.98
    k[by - 1, bx + 1] = 3
    for r in range(3, 8, 2):
        o = int(round(np.sin(2 * np.pi * 2 * p + r * 1.3)))
        v[by + r, bx + 1 + o] = 0.7 - 0.08 * r
        k[by + r, bx + 1 + o] = 3
    # the horizon is the seek bar
    pl = int(8 + p * (C - 16))
    v[SEA, :] = 0.42
    k[SEA, :] = 1
    fade = min(1, p * 14, (1 - p) * 14)
    v[SEA, :pl] = np.where(np.arange(pl) >= 0, 0.42 + 0.38 * fade, 0)
    k[SEA, :pl] = 3 if fade > 0.25 else 1
    if fade > 0.3:
        for a, b in ((0, 0), (0, -1), (0, 1), (1, 0), (-1, 0)):
            v[SEA + a, pl + b] = 1
            k[SEA + a, pl + b] = 3
    if 30 <= i < 37:  # one shooting star a loop
        for q2 in range(6):
            a, b = int(118 + (i - 30) * 3 - q2 * 2), int(5 + (i - 30) * 1.2 - q2 * 0.8)
            if 0 <= b < R and 0 <= a < C:
                v[b, a] = 1 - q2 * 0.16
                k[b, a] = 2
    l = np.clip((v * 7).astype(int), 0, 6)
    im = T[k, l]
    im = im.transpose(0, 2, 1, 3, 4).reshape(R * S, C * S, 3).copy()
    im[np.repeat(np.repeat(v < 0.045, S, 0), S, 1)] = BG
    return Image.fromarray(im.astype("u1"))


fr = [frame(i) for i in range(N)]
cols = sorted({tuple(c) for f in fr[::16] for _, c in f.getcolors(99999)})
print("colours", len(cols))
pal = Image.new("P", (1, 1))
if len(cols) > 250:
    pal = Image.fromarray(np.concatenate([np.asarray(f) for f in fr[::20]])).quantize(250, Image.MEDIANCUT)
else:
    pal.putpalette(sum(map(list, cols), []) + [0] * (768 - 3 * len(cols)))
q = [f.quantize(palette=pal, dither=Image.NONE) for f in fr]
q[0].save(OUT / "night.gif", save_all=True, append_images=q[1:], duration=MS, loop=0, optimize=False)
fr[40].save(OUT / "night.png", optimize=True)
print((OUT / "night.gif").stat().st_size // 1024, "KB", (OUT / "night.png").stat().st_size // 1024)
