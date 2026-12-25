#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.11"
# dependencies = ["pillow"]
# ///
"""Builds the README graphics in docs/images/readme/.

  specs       the numbers, in terminal boxes
  seek        animated explainer: jump, and that spot is fetched first
  engine      animated diagram of swarm -> engine -> player
  tour.gif    animated tour made from the real captures in docs/store-raw/
  tour.png    still of the tour, for readers who prefer reduced motion
  add.gif, swarm.gif, peers.gif   close-ups that pan over one capture each

The first three are text, see textpics.py, each with a -dark and a -light SVG.
Made elsewhere: the star chart (stars.py), the night scene (night.py) and the
title, hero-*.svg (banner.mjs).

Run: uv run scripts/readme-graphics/build.py [specs seek engine tour closeups]
The GIFs need gifski, and JetBrains Mono Bold or README_FONT.
"""

import os
import random
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

from textpics import Grid, big, save

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "docs/images/readme"
FONT = os.environ.get("README_FONT", "/usr/share/fonts/TTF/JetBrainsMonoNerdFont-Bold.ttf")

A0, A1, AV, A4 = big("0"), big("1 GiB"), big("v1+v2"), big("4x")


def specs(f):
    g = Grid(88, 28)

    def tile(x, y, w, t, art, l1, l2, off):
        g.box(x, y, w, 13, t)
        g.art(x + 3, y + 2, art, glint=f - off if f >= off else None)
        g.put(x + 3, y + 9, l1, "i")
        g.put(x + 3, y + 10, l2, "m")

    tile(0, 0, 34, "privacy", A0, "Ads. Zero tracking.", "No account needed.", 0)
    tile(36, 0, 52, "memory", A1, "Direct Play plays from memory.", "RAM cache up to 1 GiB. Storage stays free.", 8)
    tile(0, 14, 54, "protocol", AV, "BitTorrent, old and new.", "Plus WebTorrent peers and IPv6 hole punching.", 4)
    tile(56, 14, 32, "speed", A4, "Hold. Slide. Faster.", "From 0.25x to 4x.", 24)
    return g


def draw_specs():
    save(
        OUT,
        "specs",
        88,
        27,
        64,
        4.8,
        specs,
        "Zero ads and zero tracking. RAM cache up to 1 GiB. BitTorrent v1 and v2. Playback speed from 0.25 to 4 times.",
        63,
    )


def seek(f):
    g = Grid(88, 13)
    g.box(0, 0, 88, 13, "jump anywhere")
    X, N = 4, 80
    J = 40
    P0, P1 = 18, 48
    have = [""] * N
    if f < J:
        ph = f * P0 // J
    elif f < J + 6:
        ph = P0 + (P1 - P0) * (f - J) // 6
    else:
        ph = P1 + (f - J - 14) * 18 // 50 if f > J + 14 else P1
    for i in range(N):
        if i <= min(f, J) * 26 // J + 3:
            have[i] = "m"
        if f > J + 7 and P1 <= i < P1 + min(8, (f - J - 7) * 2):
            have[i] = "o"
        if f > J + 13 and P1 + 8 <= i < P1 + 8 + (f - J - 13) * 22 // 40:
            have[i] = "p"
    t = 26 * 60 * ph // N
    a, b = "Playing. The next pieces arrive in order.", "You jump. That part comes first."
    s = a[: f * 3] if f < J else b[: (f - J) * 3]
    g.put(X, 2, "> ", "o")
    g.put(X + 2, 2, s, "i")
    if f % 8 < 4 or len(s) < len(a if f < J else b):
        g.put(X + 2 + len(s), 2, "▌", "m")
    g.put(X + ph, 5, "▼", "i")
    lab = f"{t // 60:02}:{t % 60:02}"
    g.put(min(X + ph + 2, 79), 5, lab, "m")
    if J <= f < J + 6:
        for q in range(P0, ph):
            g.put(X + q, 5, "·", "o")
    for i in range(N):
        k = have[i]
        g.put(X + i, 6, {"": "░", "m": "▓", "o": "█", "p": "▓"}[k], k or "d")
        g.put(X + i, 7, {"": "░", "m": "▓", "o": "█", "p": "▓"}[k], k or "d")
    g.put(X, 10, "█", "o")
    g.put(X + 2, 10, "your new spot", "m")
    g.put(X + 20, 10, "▓", "p")
    g.put(X + 22, 10, "what comes next", "m")
    g.put(X + 42, 10, "░", "m")
    g.put(X + 44, 10, "not fetched yet", "m")
    return g


def draw_seek():
    save(OUT, "seek", 88, 13, 100, 10, seek, "When you jump, that part of the video is fetched first, then what comes next.", 92)


def engine(f):
    g = Grid(88, 23)

    def bx(x, y, w, t, ls, k="d", tk="o"):
        g.box(x, y, w, len(ls) + 2, t, k, tk)
        for i, l in enumerate(ls):
            g.put(x + (w - len(l)) // 2, y + 1 + i, l, "m" if k == "d" else "i")

    def flow(path, k, off=0):
        for i, (x, y, ch) in enumerate(path):
            on = (i - f + off) % 8 == 0
            g.put(x, y, "●" if on else ch, k if on else "d")

    bx(29, 0, 30, "android app", ["Kotlin, Jetpack Compose"])
    bx(0, 9, 24, "swarm", ["", "TCP uTP WebRTC", "DHT PEX LSD", "BitTorrent v1 + v2", ""])
    bx(33, 8, 25, "rust engine", ["", "playhead first", "", "checks every piece", "", "punches through NAT", ""], "g", "p")
    bx(67, 4, 21, "your player", ["built-in mpv", "or VLC, Just Player"])
    bx(67, 17, 21, "storage", ["your folder, or", "a bounded RAM cache"])
    flow([(x, 12, "─") for x in range(25, 32)], "o")
    flow([(44, y, "│") for y in range(3, 8)], "p")
    g.put(46, 5, "JNI", "m")
    flow([(x, 10, "─") for x in range(59, 77)] + [(77, 10, "╯")] + [(77, y, "│") for y in range(9, 7, -1)], "o")
    flow([(x, 14, "─") for x in range(59, 77)] + [(77, 14, "╮")] + [(77, y, "│") for y in range(15, 17)], "p", 3)
    return g


def draw_engine():
    save(
        OUT,
        "engine",
        88,
        21,
        8,
        1.0,
        engine,
        "The swarm feeds the Rust engine, which streams to your player and writes to storage or RAM. The Android app controls the engine over JNI.",
        0,
    )


# ----------------------------------------------------------------------- tour

SCENES = [  # capture, headline, detail
    ("1", "Your library.", "Real frames on every card. Pick up where you left off."),
    ("2", "Paste. Pick. Play.", "Preview a magnet, then save it or watch it now."),
    ("3", "Watch while it downloads.", "Subtitles, gestures and picture-in-picture, built in."),
    ("4", "See the whole swarm.", "Every peer and every piece, live."),
    ("6", "Your player. Your way.", "Built-in, VLC, mpv or any other video app."),
]


FPS = 20
ease = lambda t: t * t * (3 - 2 * t)


def write_gif(name, frames, quality):
    """frames: (image, how many ticks it stays). gifski merges the repeats."""
    with tempfile.TemporaryDirectory() as tmp:
        paths = []
        for im, ticks in frames:
            path = f"{tmp}/{len(paths):05}.png"
            im.save(path, compress_level=1)
            paths.append(path)
            for _ in range(ticks - 1):
                link = f"{tmp}/{len(paths):05}.png"
                os.link(path, link)
                paths.append(link)
        subprocess.run(["gifski", "--quiet", "--fps", str(FPS), "--quality", str(quality), "-o", str(OUT / name), *paths], check=True)
    print(f"{name}: {len(paths) / FPS:.1f} s, {(OUT / name).stat().st_size / 1024:.0f} KB")


def closeups():
    """Rounded windows that pan down one real capture and back."""
    w, h, r = 400, 500, 26
    for name, n, top, bottom in (("add", "2", 90, 1050), ("swarm", "4", 230, 1010), ("peers", "5", 230, 1010)):
        shot = Image.open(ROOT / f"docs/store-raw/{n}.png").convert("RGB")
        k = w / shot.width
        shot = shot.resize((w, round(shot.height * k)), Image.LANCZOS)
        y0, y1 = round(top * k), min(round(bottom * k), shot.height - h)
        mask = Image.new("L", (w * 2, h * 2))
        ImageDraw.Draw(mask).rounded_rectangle((0, 0, w * 2 - 1, h * 2 - 1), r * 2, fill=255)
        mask = mask.resize((w, h), Image.LANCZOS)

        def view(t):
            y = round(y0 + (y1 - y0) * ease(t))
            f = Image.new("RGBA", (w, h))
            f.paste(shot.crop((0, y, w, y + h)), (0, 0), mask)
            ImageDraw.Draw(f).rounded_rectangle((0, 0, w - 1, h - 1), r, outline=(48, 54, 61, 255), width=2)
            return f

        steps = 32
        down = [(view(i / steps), 1) for i in range(1, steps)]
        write_gif(f"{name}.gif", [(view(0), 45), *down, (view(1), 50), *reversed(down)], 85)


def tour():
    """The captures as a line of phones that glides past, one headline each."""
    w, h, pw, bezel, radius, top, spacing = 960, 760, 330, 10, 40, 216, 440

    phones = []
    for n, *_ in SCENES:
        shot = Image.open(ROOT / f"docs/store-raw/{n}.png").convert("RGB")
        ph = round(pw * shot.height / shot.width)
        fw, fh = (pw + 2 * bezel) * 2, (ph + 2 * bezel) * 2
        frame = Image.new("RGB", (fw, fh))
        d = ImageDraw.Draw(frame)
        # Brushed metal rim, dark bezel, then the screen.
        d.rounded_rectangle((0, 0, fw - 1, fh - 1), radius * 2, fill=(142, 142, 147))
        d.rounded_rectangle((3, 3, fw - 4, fh - 4), radius * 2 - 3, fill=(58, 58, 60))
        d.rounded_rectangle((7, 7, fw - 8, fh - 8), radius * 2 - 7, fill=(0, 0, 0))
        mask = Image.new("L", (pw * 2, ph * 2))
        ImageDraw.Draw(mask).rounded_rectangle((0, 0, pw * 2 - 1, ph * 2 - 1), (radius - bezel) * 2, fill=255)
        frame.paste(shot.resize((pw * 2, ph * 2), Image.LANCZOS), (bezel * 2, bezel * 2), mask)
        phones.append(frame.resize((fw // 2, fh // 2), Image.LANCZOS).crop((0, 0, fw // 2, h - top)))

    # A field of characters, brightest behind the phone in front.
    bg, rnd, small_type = Image.new("RGB", (w, h), "#0d1117"), random.Random(3), ImageFont.truetype(FONT, 15)
    d = ImageDraw.Draw(bg)
    for y in range(0, h, 20):
        for x in range(0, w, 12):
            v = max(0, 1 - (((x - w / 2) ** 2 + (y - 470) ** 2) / 330**2) ** 0.5)
            if rnd.random() < 0.25 + v:
                c = ".,-~:;=!*#$@"[min(11, int((v * 1.5 + rnd.random() * 0.12) * 11))]
                d.text((x, y), c, font=small_type, fill=tuple(int(13 + k * (0.16 + 0.55 * v)) for k in (120, 158, 214)))
    outline = Image.new("L", (phones[0].width * 2, 1600))
    ImageDraw.Draw(outline).rounded_rectangle((0, 0, outline.width - 1, 1599), radius * 2, fill=255)
    outline = outline.resize((phones[0].width, 800), Image.LANCZOS).crop((0, 0, phones[0].width, phones[0].height))

    big, small = ImageFont.truetype(FONT, 50), ImageFont.truetype(FONT, 20)

    def view(pos, words, strength=1.0):
        f = bg.copy()
        for k in range(-1, len(SCENES) + 2):
            away = min(1.0, abs(k - pos))
            x = round(w / 2 + (k - pos) * spacing - phones[0].width / 2)
            if -phones[0].width < x < w:
                im = phones[k % len(SCENES)]
                f.paste(Image.blend(im, Image.new("RGB", im.size, "#0d1117"), 0.72 * away), (x, top), outline)
        d = ImageDraw.Draw(layer := Image.new("RGBA", (w, h)))
        shade = lambda c: (*c, round(255 * strength))
        d.text((w / 2, 96), SCENES[words][1], font=big, fill=shade((240, 176, 58)), anchor="ms")
        d.text((w / 2, 146), SCENES[words][2], font=small, fill=shade((139, 148, 158)), anchor="ms")
        f.paste(layer, (0, 0), layer)
        return f

    frames, steps = [], 15
    for s in range(len(SCENES)):
        frames.append((view(s, s), 46))
        for k in range(1, steps):
            t = k / steps
            words, strength = (s, max(0, 1 - t * 3)) if t < 0.5 else ((s + 1) % len(SCENES), max(0, t * 3 - 2))
            frames.append((view(s + ease(t), words, strength), 1))
    OUT.mkdir(parents=True, exist_ok=True)
    write_gif("tour.gif", frames, 60)
    view(2, 2).save(OUT / "tour.png", optimize=True)


if __name__ == "__main__":
    jobs = {"specs": draw_specs, "seek": draw_seek, "engine": draw_engine, "tour": tour, "closeups": closeups}
    for name in sys.argv[1:] or jobs:
        jobs[name]()
