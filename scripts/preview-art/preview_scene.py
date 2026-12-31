#!/usr/bin/env python3
"""Pixel-art "Preparing preview…" scene for the Android library cards.

Follows the Wet Pixels model (github.com/DeadInternetStudios/wet-pixels): flat painted
albedo, a per-pixel tangent normal map and a material mask, lit at run time. Nothing from
that repo is copied; only its conventions are used:

  albedo   RGBA, alpha 0 or 255 only (Android stores premultiplied pixels, so binary
           alpha keeps every colour exact).
  material R, G = tangent normal X (right) and Y (up), 128 = 0. Z is rebuilt as
           sqrt(1 - x² - y²), as Wet Pixels' stage does.
           B = emissive << 4 | specular << 2 | motion
             emissive 0-15, specular 0-3,
             motion 0 none, 1 twinkle (stars, fireflies), 2 flame, 3 water shimmer.

Three parallax layers of 160×90 are stacked top to bottom (back, mid, front), so each
atlas is 160×270. Output goes to android/app/src/main/res/drawable-nodpi/.

    python3 scripts/preview-art/preview_scene.py [--proof /tmp/proof.png]
"""
from __future__ import annotations

import argparse
import math
from pathlib import Path

import numpy as np
from PIL import Image

W, H = 160, 90
HORIZON = 57          # first lake row
MOON = (92.5, 13.5)
MOON_R = 7.2
OUT = Path(__file__).resolve().parents[2] / "android/app/src/main/res/drawable-nodpi"

BAYER = np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]) / 16.0


Color = tuple[int, int, int]


def rgb(h: str) -> Color:
    return int(h[1:3], 16), int(h[3:5], 16), int(h[5:7], 16)


def brighten(c: Color, by: int) -> Color:
    return min(255, c[0] + by), min(255, c[1] + by), min(255, c[2] + by)


class Layer:
    def __init__(self, opaque: bool = False):
        self.albedo = np.zeros((H, W, 4), np.uint8)
        if opaque:
            self.albedo[..., 3] = 255
        self.nx = np.zeros((H, W))
        self.ny = np.zeros((H, W))
        self.emit = np.zeros((H, W), np.uint8)
        self.spec = np.zeros((H, W), np.uint8)
        self.motion = np.zeros((H, W), np.uint8)

    def put(self, x, y, color, n=(0.0, 0.0), emit=0, spec=0, motion=0):
        x, y = int(x), int(y)
        if not (0 <= x < W and 0 <= y < H):
            return
        self.albedo[y, x] = (*rgb(color), 255) if isinstance(color, str) else (*color, 255)
        self.nx[y, x], self.ny[y, x] = n
        self.emit[y, x], self.spec[y, x], self.motion[y, x] = emit, spec, motion

    def material(self) -> np.ndarray:
        x, y = self.nx, self.ny
        length = np.sqrt(x * x + y * y)
        scale = np.where(length > 0.97, 0.97 / np.maximum(length, 1e-6), 1.0)
        r = np.round(128 + 127 * x * scale).astype(np.uint8)
        g = np.round(128 + 127 * y * scale).astype(np.uint8)
        b = (self.emit.astype(np.uint16) << 4 | self.spec.astype(np.uint16) << 2 | self.motion).astype(np.uint8)
        return np.dstack([r, g, b])


def hash01(x: int, y: int, seed: int = 0) -> float:
    n = (x * 374761393 + y * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    n = (n ^ (n >> 13)) * 1274126177 & 0xFFFFFFFF
    return ((n ^ (n >> 16)) & 0xFFFF) / 65535.0


def lerp_hex(a: str | Color, b: str | Color, t: float) -> Color:
    ca = rgb(a) if isinstance(a, str) else a
    cb = rgb(b) if isinstance(b, str) else b
    return (round(ca[0] + (cb[0] - ca[0]) * t), round(ca[1] + (cb[1] - ca[1]) * t),
            round(ca[2] + (cb[2] - ca[2]) * t))


# ---------------------------------------------------------------- back: sky, moon, stars

SKY = ["#070b1c", "#0b1128", "#101834", "#162041", "#1d294e", "#26335b"]


def sky_color(x: int, y: int) -> Color:
    # Banded gradient with ordered dithering between bands (no smooth ramps in pixel art).
    t = min(1.0, max(0.0, y / (HORIZON + 4))) ** 0.9 * (len(SKY) - 1)
    band = int(t)
    frac = t - band
    if band < len(SKY) - 1 and frac > BAYER[y % 4, x % 4]:
        band += 1
    color = rgb(SKY[band])
    # A soft halo around the moon, also dithered.
    d = math.hypot(x + 0.5 - MOON[0], y + 0.5 - MOON[1])
    halo = max(0.0, 1.0 - (d - MOON_R) / 16.0)
    if halo > 0 and halo * 0.85 > BAYER[(y + 1) % 4, (x + 2) % 4]:
        color = brighten(color, 12)
    if halo > 0.55 and d > MOON_R + 0.6:
        color = brighten(color, 8)
    return color


def paint_back() -> Layer:
    L = Layer(opaque=True)
    for y in range(H):
        for x in range(W):
            d = math.hypot(x + 0.5 - MOON[0], y + 0.5 - MOON[1])
            near_halo = 1 if d < MOON_R + 9 else 0
            L.put(x, y, sky_color(x, y), (0.0, 0.0), emit=near_halo, motion=0)
    # Stars: kept off the moon and its halo; a few bright ones get a 1-pixel cross.
    star_colors = ["#cdd6ff", "#fff1d0", "#aebdf5", "#e9ecff"]
    for y in range(1, HORIZON - 4):
        for x in range(1, W - 1):
            h = hash01(x, y, 7)
            if h < 0.012 and math.hypot(x - MOON[0], y - MOON[1]) > MOON_R + 7:
                bright = h < 0.0035
                c = star_colors[int(hash01(x, y, 3) * len(star_colors))]
                fade = 1.0 - y / HORIZON * 0.55
                col = lerp_hex("#3a4470", c, fade if bright else fade * 0.75)
                L.put(x, y, col, emit=15 if bright else 9, motion=1)
                if bright and y > 2 and hash01(x, y, 11) < 0.5:
                    arm = lerp_hex("#26335b", c, 0.35)
                    for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                        L.put(x + dx, y + dy, arm, emit=6, motion=1)
    # Moon: a sphere normal, dithered limb, a few craters.
    cx, cy = MOON
    for y in range(int(cy - MOON_R - 1), int(cy + MOON_R + 2)):
        for x in range(int(cx - MOON_R - 1), int(cx + MOON_R + 2)):
            dx, dy = (x + 0.5 - cx) / MOON_R, (y + 0.5 - cy) / MOON_R
            r2 = dx * dx + dy * dy
            if r2 > 1.0:
                continue
            nz = math.sqrt(1 - r2)
            # Baked: brighter toward the upper right, the side the default light comes from.
            shade = 0.5 + 0.5 * (0.55 * dx - 0.45 * dy + 0.7 * nz)
            col = lerp_hex("#a9a38d", "#f4f0dc", min(1.0, shade))
            crater = (math.hypot(dx + 0.3, dy + 0.25) < 0.22 or math.hypot(dx - 0.35, dy - 0.3) < 0.17
                      or math.hypot(dx + 0.05, dy - 0.5) < 0.12 or math.hypot(dx - 0.45, dy + 0.38) < 0.1)
            if crater:
                col = lerp_hex(col, (0, 0, 0), 0.14)
            L.put(x, y, col, (dx * 0.9, -dy * 0.9), emit=11, spec=1)
    return L


# ---------------------------------------------------------------- mid: ranges and lake

def ridge(points, x: float) -> float:
    for (x0, h0), (x1, h1) in zip(points, points[1:]):
        if x0 <= x <= x1:
            return h0 + (h1 - h0) * (x - x0) / (x1 - x0)
    return points[-1][1]


FAR = [(-2, 15), (10, 21), (21, 14), (35, 28), (47, 19), (60, 33), (71, 24), (86, 40), (97, 27),
       (110, 22), (124, 30), (136, 18), (148, 25), (162, 16)]
NEAR = [(-2, 9), (12, 13), (25, 7), (41, 15), (54, 9), (66, 17), (79, 8), (93, 14), (107, 6),
        (120, 12), (133, 7), (146, 14), (162, 8)]


def peaks(points):
    return [p for a, p, b in zip(points, points[1:], points[2:]) if p[1] > a[1] and p[1] > b[1]]


def facet(points, x: int, y: int) -> int:
    """-1 for the face turned left (away from the moon), +1 for the right face."""
    pk = min(peaks(points), key=lambda p: abs(p[0] - x))
    top = HORIZON - pk[1]
    lean = (y - top) * 0.42 + (hash01(x, y, 5) - 0.5) * 1.2   # ridge line drifts down-right
    return -1 if x < pk[0] + lean * 0.35 - 0.5 else 1


def paint_range(L: Layer, points, lit: str, dark: str, snow: str | None, snow_from: int):
    for x in range(W):
        top = HORIZON - ridge(points, x + 0.5)
        for y in range(max(0, int(math.ceil(top))), HORIZON):
            side = facet(points, x, y)
            depth = y - top
            slope_up = 0.38 if depth < 3 else 0.22
            n = (0.55 * side, slope_up)
            col = lit if side > 0 else dark
            emit = 0
            # Snow on the tall peaks, ragged lower edge.
            h = HORIZON - top
            if snow and h >= snow_from and depth < 2.5 + (h - snow_from) * 0.35 + hash01(x, 0, 9) * 2.2:
                col = snow if side > 0 else lerp_hex(snow, dark, 0.45)
                n = (0.5 * side, 0.55)
            # Bottom rows sink into haze over the water.
            if y >= HORIZON - 3 and BAYER[y % 4, x % 4] < (y - (HORIZON - 4)) / 4 * 0.7:
                col = lerp_hex(col if isinstance(col, str) else "#1c2547", "#26335b", 0.5)
            L.put(x, y, col, n, emit=emit, spec=1 if snow and col != lit and col != dark else 0)


def paint_mid() -> Layer:
    L = Layer()
    paint_range(L, FAR, "#3a4a7d", "#232e57", "#c9d3ee", 30)
    paint_range(L, NEAR, "#1f2a4f", "#141b37", None, 99)
    # Lake: mirror of the sky and ranges above, slightly darker and bluer, rows nudged
    # by ripples. Normals change by row band only (no per-pixel noise), so a highlight
    # slides along whole ripples instead of sparkling at random.
    back = paint_back()
    above = back.albedo.copy()
    mask = L.albedo[..., 3] > 0
    above[mask] = L.albedo[mask]
    for y in range(HORIZON, H):
        depth = y - HORIZON
        src_y = max(0, HORIZON - 1 - int(depth * 1.15))
        band = (y * 5 + depth // 3) % 4
        for x in range(W):
            wobble = int(round(math.sin(y * 1.3 + x * 0.07) * min(2.0, depth / 8)))
            r, g, b, _ = above[src_y, min(W - 1, max(0, x + wobble))]
            k = 0.66 - min(0.22, depth / 110)
            col = (round(r * k + 3), round(g * k + 6), round(b * k + 14))
            if band == 0 and hash01(x // 4, y, 2) < 0.5:
                col = brighten(col, 9)       # a lighter ripple line
            ny = (0.72, 0.52, 0.62, 0.42)[band]
            nx = 0.12 * math.sin(x * 0.21 + y * 0.9)
            L.put(x, y, col, (nx, ny), spec=2, motion=3)
    # Moon path: a column of horizontal dashes under the moon, widening toward us.
    for y in range(HORIZON + 1, H):
        depth = y - HORIZON
        half = 2.0 + depth * 0.22
        centre = MOON[0] + math.sin(y * 0.8) * 0.9
        for x in range(W):
            off = abs(x + 0.5 - centre)
            run = hash01((x + y * 3) // 3, y, 4)       # dashes 3 pixels long
            if y % 2 == 0 and off < half and run < 0.8 - depth * 0.01:
                t = max(0.0, 1 - off / half) ** 0.8 * (1 - depth / 40) * 0.85
                c = lerp_hex("#3c466f", "#efe8c8", max(0.0, t))
                L.put(x, y, c, (0.08 * math.sin(x * 0.7), 0.7), emit=round(3 + 5 * t), spec=3, motion=3)
    # Shoreline glint along the horizon.
    for x in range(W):
        if hash01(x, 1, 8) < 0.7:
            L.put(x, HORIZON, lerp_hex("#26335b", "#4b5a8c", 0.6), (0.0, 0.7), spec=2, motion=3)
    # Lantern reflection under the dock (front layer has the lantern itself).
    for y in range(78, 88):
        if (y % 2 == 0) and hash01(104, y, 3) < 0.85:
            w = 1 if y < 82 else 2
            for x in range(104 - w // 2, 104 + w - w // 2):
                L.put(x, y, lerp_hex("#3b2c2a", "#f0a85a", 1 - (y - 78) / 12), (0.0, 0.66), emit=7, spec=3, motion=2)
    return L


# ---------------------------------------------------------------- front: shore, trees, cabin

def pine(L: Layer, cx: int, base: int, height: int):
    trunk = "#090d18"
    for i in range(height):
        y = base - i
        t = i / height
        # Tiered silhouette: width shrinks with height and steps out every few rows.
        tier = (i % 4) / 3.0
        half = (1 - t) * (height * 0.32) * (0.75 + 0.25 * tier) + 0.4
        for x in range(int(cx - half), int(cx + half) + 1):
            side = -1 if x < cx else 1
            edge = abs(x - cx) > half - 1.2
            col = "#0b1222"
            if side > 0 and edge:
                col = "#1d2b45"       # moonlit right edge
            elif side < 0 and edge:
                col = "#080c18"
            L.put(x, y, col, (0.6 * side if edge else 0.25 * side, 0.3 + 0.4 * t))
    for y in range(base, min(H, base + 3)):
        L.put(cx, y, trunk, (0.0, 0.1))


def paint_front() -> Layer:
    L = Layer()
    # Left forested hill.
    def hill(x):
        return 71 + (x / 46) ** 1.6 * 15 if x < 46 else 99
    for x in range(0, 50):
        top = hill(x)
        for y in range(int(top), H):
            n = (0.35, 0.6) if y - top < 2 else (0.1, 0.45)
            L.put(x, y, "#121a2c" if y - top < 2 else "#0b1120", n)
    for cx, h in ([(3, 22), (9, 26), (15, 19), (21, 24), (27, 17), (33, 14), (39, 11), (44, 8)]):
        pine(L, cx, int(hill(cx)) + 1, h)
    # Right shore with a cabin and a dock.
    def shore(x):
        return 76 - (x - 108) * 0.12 if x >= 108 else 99
    for x in range(108, W):
        top = shore(x)
        for y in range(int(top), H):
            n = (-0.3, 0.65) if y - top < 2 else (-0.1, 0.45)
            L.put(x, y, "#1a1f2e" if y - top < 2 else "#0d1220", n)
    # Stones and grass tufts so the bank is not one flat slab.
    for i in range(22):
        sx = 110 + int(hash01(i, 0, 41) * 48)
        sy = int(shore(sx)) + 3 + int(hash01(i, 1, 41) * 10)
        if hash01(i, 2, 41) < 0.55:
            for dx in range(3):
                L.put(sx + dx, sy, "#1e2436" if dx < 2 else "#151a29", (-0.2 + 0.3 * dx, 0.6))
                L.put(sx + dx, sy + 1, "#111626", (0.0, 0.2))
        else:
            for k in range(2 + int(hash01(i, 3, 41) * 3)):
                L.put(sx + (k % 2), sy - k, "#1a2335", (0.4, 0.4))
    # Cabin: plank walls, a two-face roof, a warm window, a chimney.
    x0, x1, wall_top, ground = 124, 147, 63, int(shore(124)) - 1
    for y in range(wall_top, ground + 1):
        for x in range(x0, x1):
            plank = "#3d2b27" if (y - wall_top) % 3 else "#2a1d1b"
            if x in (x0, x1 - 1):
                plank = "#22181a"
            L.put(x, y, plank, (0.0, -0.05 if (y - wall_top) % 3 == 0 else 0.1))
    apex_x, apex_y = (x0 + x1) / 2, wall_top - 9
    for y in range(int(apex_y), wall_top + 1):
        half = (y - apex_y) / (wall_top - apex_y) * ((x1 - x0) / 2 + 2)
        for x in range(int(apex_x - half), int(apex_x + half) + 1):
            side = -1 if x < apex_x else 1
            eave = y == wall_top
            col = "#252232" if side > 0 else "#17151f"
            if abs(x - apex_x) > half - 1:
                col = "#3a3650" if side > 0 else "#1d1a27"
            L.put(x, y, "#141219" if eave else col, (0.55 * side, 0.6))
    for y in range(int(apex_y) + 1, wall_top - 3):
        for x in (141, 142):
            L.put(x, y, "#2b2026", (0.4 if x == 142 else -0.4, 0.3))
    # Window with a cross bar; door.
    for y in range(66, 71):
        for x in range(128, 134):
            bar = x == 130 or y == 68
            frame = x in (128, 133) or y in (66, 70)
            if frame:
                L.put(x, y, "#1a1214", (0.0, 0.0))
            elif bar:
                L.put(x, y, "#5a3a22", (0.0, 0.0), emit=5, motion=2)
            else:
                L.put(x, y, "#ffc46b" if y < 68 else "#f39a3c", (0.0, 0.0), emit=15, motion=2)
    for y in range(66, ground + 1):
        for x in range(138, 142):
            L.put(x, y, "#1e1416" if x in (138, 141) or y == 66 else "#2d1f1d", (0.0, 0.1))
    # Window light spilled on the ground below.
    for y in range(ground + 1, min(H, ground + 4)):
        for x in range(127, 136):
            if hash01(x, y, 12) < 0.7 - (y - ground) * 0.15:
                L.put(x, y, "#4a3527", (0.0, 0.6), emit=3, motion=2)
    # Dock out over the water, with a lantern post at its end.
    for x in range(100, 125):
        L.put(x, 76, "#3a2a24" if x % 3 else "#2a1e1b", (0.0, 0.55))
        L.put(x, 77, "#1b1414", (0.0, -0.3))
        if x % 6 == 2:
            for y in range(78, 81):
                L.put(x, y, "#140f10", (0.2, 0.0))
    for y in range(68, 76):
        L.put(104, y, "#1f1717", (0.3, 0.0))
    for y, row in ((68, "#2a1e1b"), (69, "#ffd27a"), (70, "#ff9f43"), (71, "#2a1e1b")):
        for x in (103, 104, 105):
            core = row.startswith("#ff") and x == 104
            L.put(x, y, row if core or not row.startswith("#ff") else "#c76a2a", (0.0, 0.0),
                  emit=15 if core else (9 if row.startswith("#ff") else 0), motion=2 if row.startswith("#ff") else 0)
    # Reeds across the bottom, the right-hand edges catch the moon.
    for i in range(26):
        x = 50 + int(hash01(i, 0, 21) * 56)
        h = 4 + int(hash01(i, 1, 21) * 8)
        lean = (hash01(i, 2, 21) - 0.5) * 0.5
        for k in range(h):
            xx = int(round(x + lean * k))
            L.put(xx, H - 1 - k, "#1a2438" if k > h - 3 else "#0c1322", (0.45, 0.3))
    # Fireflies drifting near the forest.
    for i in range(7):
        x = 6 + int(hash01(i, 5, 31) * 44)
        y = 58 + int(hash01(i, 6, 31) * 18)
        L.put(x, y, "#e9f59a", (0.0, 0.0), emit=13, motion=1)
    return L


# ---------------------------------------------------------------- output

def exact_palette(img: Image.Image) -> Image.Image:
    """Indexed PNG with every colour kept (no quantising error); far smaller than RGBA."""
    mode = img.mode
    colors = img.getcolors(256 * 256)
    if colors is None or len(colors) > 256:
        return img
    pal = [c for _, c in colors]
    index = {c: i for i, c in enumerate(pal)}
    out = Image.new("P", img.size)
    out.putdata([index[p] for p in img.getdata()])
    flat = []
    for c in pal:
        flat.extend(c[:3])
    out.putpalette(flat)
    if mode == "RGBA":
        out.info["transparency"] = bytes(c[3] for c in pal)
    return out


def light_cpu(albedo: np.ndarray, material: np.ndarray, lx: float, ly: float) -> np.ndarray:
    """Same terms as the AGSL shader, for looking at the result off-device."""
    a = (albedo[..., :3] / 255.0) ** 2.2
    n = np.dstack([(material[..., 0] - 128) / 127.0, (material[..., 1] - 128) / 127.0])
    nz = np.sqrt(np.clip(1 - (n ** 2).sum(-1), 0.03, 1))
    b = material[..., 2].astype(int)
    emit, spec = (b >> 4) / 15.0, ((b >> 2) & 3) / 3.0
    l = np.array([lx, ly, 0.75]); l /= np.linalg.norm(l)
    h = l + [0, 0, 1]; h /= np.linalg.norm(h)
    nn = np.dstack([n, nz])
    diff = np.clip((nn * l).sum(-1), 0, 1)
    hi = np.clip((nn * h).sum(-1), 0, 1) ** (9 + 91 * spec)
    moon = np.array([0.62, 0.68, 0.95])
    sky = np.array([0.10, 0.13, 0.26])
    amb = sky * (0.75 + 0.55 * n[..., 1:2])
    c = a * (amb + moon * diff[..., None] * 0.9) + moon * (hi * spec * 0.55)[..., None] + a * (emit * 2.2)[..., None]
    c = c / (1 + c) * 1.35
    return (np.clip(c, 0, 1) ** (1 / 2.2) * 255).astype(np.uint8)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--proof", type=Path, help="also write an enlarged proof sheet here")
    args = ap.parse_args()
    layers = [paint_back(), paint_mid(), paint_front()]
    albedo = np.concatenate([lay.albedo for lay in layers])
    material = np.concatenate([lay.material() for lay in layers])
    material[albedo[..., 3] == 0] = (128, 128, 0)
    OUT.mkdir(parents=True, exist_ok=True)
    exact_palette(Image.fromarray(albedo, "RGBA")).save(OUT / "preview_scene_albedo.png", optimize=True)
    exact_palette(Image.fromarray(material, "RGB")).save(OUT / "preview_scene_material.png", optimize=True)
    if args.proof:
        flat_a = np.zeros((H, W, 3), np.uint8)
        flat_m = np.zeros((H, W, 3), np.uint8)
        for i in range(3):
            a = albedo[i * H:(i + 1) * H]
            m = a[..., 3] > 0
            flat_a[m] = a[..., :3][m]
            flat_m[m] = material[i * H:(i + 1) * H][m]
        tiles = [flat_a, flat_m] + [light_cpu(flat_a, flat_m, lx, ly) for lx, ly in
                                     ((0.55, 0.45), (-0.7, 0.3), (0.0, -0.4), (0.9, 0.9))]
        sheet = Image.new("RGB", (W * 2 * 4 + 8, H * 3 * 4 + 16), "#000")
        for i, t in enumerate(tiles):
            big = Image.fromarray(t).resize((W * 4, H * 4), Image.Resampling.NEAREST)
            sheet.paste(big, ((i % 2) * (W * 4 + 8), (i // 2) * (H * 4 + 8)))
        sheet.save(args.proof)


if __name__ == "__main__":
    main()
