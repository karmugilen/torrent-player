#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.11"
# dependencies = ["pillow"]
# ///
"""Builds the README graphics in docs/images/readme/, in the style of an 8-bit console game.

  hero.svg    animated title screen: the play button runs and collects pieces
  specs.svg   the numbers, in game text boxes
  seek.svg    animated explainer: jump, and that spot is fetched first
  engine.svg  animated diagram of swarm -> engine -> player
  tour.gif    animated tour made from the real captures in docs/store-raw/
  tour.png    still of the tour, for readers who prefer reduced motion
  add.gif, swarm.gif, peers.gif   close-ups that pan over one capture each

The star chart is separate: see stars.py. Letters, colors and sprites are in nes.py.

Run: uv run scripts/readme-graphics/build.py [hero specs seek engine tour closeups]
Needs gifski and rsvg-convert for the GIFs.
"""
import os
import random
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw

import nes
from nes import (BLACK, BLUE, BROWN, CYAN, DARK, EMPTY, GOLD, GREEN, GREY, HERO, LIME, MAGENTA, NAVY, ORANGE, PIECE,
                 PIECE_COLORS, PURPLE, RED, RUST, SKY, STEP_CSS, WHITE, YELLOW, disc, dither, sprite, text, window)

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "docs/images/readme"


def save(name, *args):
    OUT.mkdir(parents=True, exist_ok=True)
    doc = nes.svg(*args)
    (OUT / name).write_text(doc)
    print(f"{name}: {len(doc) / 1024:.0f} KB")


# -------------------------------------------------------------------- scenery

BANDS = ((0, NAVY), (.34, PURPLE), (.58, MAGENTA), (.76, RED), (.9, ORANGE))


def sky(w, h, u=4):
    b = []
    for i, (at, color) in enumerate(BANDS):
        y = round(h * at / u) * u
        b.append(f'<rect y="{y}" width="{w}" height="{h - y}" fill="{color}"/>')
        if i:
            b.append(dither(y, w, u, BANDS[i - 1][1]))
    return "".join(b)


def cloud(x, y, u=4, cls=""):
    n, m = 32, 12
    puffs = ((8, 8, 4.6), (15, 6, 6), (23, 7.5, 5))
    top = [[r < 11 and (any((c + .5 - a) ** 2 + (r + .5 - q) ** 2 <= k * k for a, q, k in puffs) or (r >= 8 and 3 <= c < 29)) for c in range(n)] for r in range(m)]
    low = [[top[r][c] and (r >= 9 or not top[r + 1][c]) for c in range(n)] for r in range(m - 1)]
    return f'<g transform="translate({x} {y})"><g class="{cls}"><path fill="{WHITE}" d="{nes.runs(top, 0, 0, u)}"/><path fill="{CYAN}" d="{nes.runs(low, 0, 0, u)}"/></g></g>'


def skyline(w, ground, tall, color, seed, lit=0.0, u=4):
    """Buildings, lower towards the middle so the sun stays clear."""
    rnd, x, walls, lights = random.Random(seed), 0, [], []
    while x < w:
        bw = rnd.randrange(6, 14) * u
        side = .35 + .65 * min(1, abs(x + bw / 2 - w / 2) / (w * .42))
        bh = round(tall * side * rnd.uniform(.5, 1) / u) * u
        walls.append(f"M{x} {ground}v{-bh}h{bw}v{bh}z")
        for wy in range(ground - bh + 2 * u, ground - 2 * u, 4 * u):
            for wx in range(x + 2 * u, x + bw - 2 * u, 3 * u):
                if rnd.random() < lit:
                    lights.append(f"M{wx} {wy}h{u}v{2 * u}h{-u}z")
        x += bw
    return f'<path d="{"".join(walls)}" fill="{color}"/>' + (f'<path d="{"".join(lights)}" fill="{YELLOW}"/>' if lights else "")


def ground(w, y, h, u=4):
    """Paving stones with a strip of grass."""
    b = [f'<rect y="{y}" width="{w}" height="{h}" fill="{RUST}"/>']
    light, dark, s = [], [], 12 * u
    for r, ty in enumerate(range(y + 2 * u, y + h, s // 2)):
        dark.append(f"M0 {ty + s // 2 - u}h{w}v{u}h{-w}z")
        for x in range(-(s // 2) * (r % 2), w, s):
            dark.append(f"M{x} {ty}h{u}v{s // 2}h{-u}z")
            light.append(f"M{x + u} {ty}h{s - 2 * u}v{u}h{-(s - 2 * u)}z")
    b += [f'<path fill="{ORANGE}" d="{"".join(light)}"/>', f'<path fill="{BROWN}" d="{"".join(dark)}"/>']
    b.append(f'<rect y="{y}" width="{w}" height="{3 * u}" fill="{GREEN}"/><rect y="{y}" width="{w}" height="{u}" fill="{LIME}"/>')
    b.append(f'<path fill="{GREEN}" d="{"".join(f"M{x} {y + 3 * u}h{2 * u}v{u}h{-2 * u}z" for x in range(0, w, 6 * u))}"/>')
    return "".join(b)


def sun(cx, cy, r, u=8):
    return disc(cx, cy, r, u, YELLOW) + disc(cx, cy, r - 2 * u, u, WHITE)


def play_mark(cx, cy, u):
    """The app icon's triangle."""
    n = 11
    tri = lambda k: [[c // 2 <= min(r, 2 * n - 2 - r) - k and c >= k for c in range(2 * n)] for r in range(2 * n - 1)]
    x, y = cx - 8 * u, cy - (2 * n - 1) * u / 2
    return "".join(f'<path fill="{c}" d="{nes.runs(tri(k), x, y, u)}"/>' for k, c in ((0, BLACK), (1, RUST), (2, GOLD), (4, YELLOW)))


# ----------------------------------------------------------------------- hero


def hero():
    w, h, floor, dur, u = 960, 600, 504, 12, 4
    hu, first, gap, count = 5, 168, 88, 8  # runner size; where the pieces wait
    start, end = -96, w + 16
    css = [
        STEP_CSS,
        ".star{animation:star 2.4s step-end infinite}@keyframes star{0%{opacity:1}60%{opacity:.25}80%,100%{opacity:1}}",
        ".drift{animation:drift 18s steps(12,end) infinite alternate}.drift.b{animation-duration:26s;animation-direction:alternate-reverse}@keyframes drift{to{transform:translateX(48px)}}",
        ".gem{animation:bob 1.6s step-end infinite}@keyframes bob{0%{transform:none}50%,100%{transform:translateY(-8px)}}",
        ".press{animation:press 1.2s step-end infinite}@keyframes press{0%{opacity:1}70%,100%{opacity:0}}",
        f".run{{transform:translateX(424px);animation:run {dur}s steps({(end - start) // 8},end) infinite}}@keyframes run{{from{{transform:translateX({start}px)}}to{{transform:translateX({end}px)}}}}",
        ".hop{animation:hop .6s step-end infinite}@keyframes hop{0%{transform:none}50%{transform:translateY(-8px)}100%{transform:none}}",
    ]
    rnd = random.Random(4)
    b = [sky(w, floor)]
    for _ in range(40):
        s = rnd.choice((4, 4, 4, 8))
        b.append(f'<rect class="star" style="animation-delay:-{rnd.uniform(0, 2.4):.1f}s" x="{rnd.randrange(0, 240) * 4}" y="{rnd.randrange(12, 62) * 4}" width="{s}" height="{s}" fill="{WHITE}"/>')
    b += [
        sun(480, 348, 128), skyline(w, floor, 176, PURPLE, 5), skyline(w, floor, 104, NAVY, 8, .3),
        cloud(56, 268, 4, "drift"), cloud(760, 248, 4, "drift b"), cloud(668, 340, 3, "drift"),
        f'<g class="gem">{play_mark(480, 348, 8)}</g>',
        ground(w, floor, h - floor),
    ]
    # Score line. The bar fills as the pieces are collected.
    b.append(f'<rect width="{w}" height="40" fill="{BLACK}"/>')
    b += [text("ADS 0", 24, 12), text("TRACKERS WATCHING YOU 0", 480, 12, anchor="middle"), text("PIECES", 748, 12, fill=GOLD)]
    pace = lambda x: (x - start) / (end - start) * 100
    for i in range(count):
        x = first + i * gap
        t = pace(x - 60)
        css.append(f"@keyframes g{i}{{0%{{opacity:1}}{t:.1f}%,100%{{opacity:0}}}}@keyframes s{i}{{0%{{opacity:0}}{t:.1f}%,100%{{opacity:1}}}}")
        still = ' opacity="0"' if x < 500 else ""  # without animation the runner stands in the middle
        b.append(f'<g{still} style="animation:g{i} {dur}s step-end infinite"><g class="gem" style="animation-delay:-{i * .2:.1f}s">{sprite(PIECE, PIECE_COLORS, x, floor - 64, 4)}</g></g>')
        bx = 856 + i * 11
        b.append(f'<rect x="{bx}" y="12" width="8" height="14" fill="{EMPTY}"/><rect{"" if x < 500 else " opacity=" + chr(34) + "0" + chr(34)} style="animation:s{i} {dur}s step-end infinite" x="{bx}" y="12" width="8" height="14" fill="{GOLD}"/>')
    b.append(f'<g class="run"><g class="hop"><g transform="translate(0 {floor - 16 * hu})">{nes.runner(hu)}</g></g></g>')
    b += [
        text("TORRENT PLAYER", 480, 76, 8, GOLD, "middle", RED),
        f'<g class="press">{text("PRESS PLAY", 480, 160, 4, WHITE, "middle", BLACK)}</g>',
        text("IT’S ALREADY STREAMING.", 480, 560, 3, WHITE, "middle", BLACK),
    ]
    save("hero.svg", w, h, "Torrent Player. Press play. It’s already streaming.", "\n".join(b), "\n".join(css))


# ---------------------------------------------------------------------- specs


def specs():
    """Text boxes. Every number here is also stated in the README text."""
    w, h, g = 960, 560, 16
    css = [
        STEP_CSS,
        ".eq{animation:eq 2.4s step-end infinite}@keyframes eq{0%{opacity:0}25%,100%{opacity:1}}",
        ".cur{animation:cur 1s step-end infinite}@keyframes cur{0%{opacity:1}50%,100%{opacity:0}}",
    ]
    b = [f'<rect width="{w}" height="{h}" fill="{NAVY}"/>']

    def tile(x, y, tw, big, color, shade, lines, edge=WHITE):
        b.append(window(x, y, tw, 256, edge))
        b.append(text(big, x + 32, y + 40, 9, color, shadow=shade))
        b.append(text(lines[0], x + 32, y + 144, 2, WHITE))
        for i, line in enumerate(lines[1:]):
            b.append(text(line, x + 32, y + 176 + i * 28, 2, GREY))

    a, z = 336, w - 2 * 16 - g - 336
    tile(16, 16, a, "0", GOLD, RED, ["ADS. TRACKING: 0.", "NO ACCOUNT", "NEEDED."])
    tile(16 + a + g, 16, z, "1 GIB", SKY, BLUE, ["DIRECT PLAY RUNS FROM MEMORY.", "RAM CACHE UP TO 1 GIB.", "YOUR STORAGE STAYS FREE."])
    tile(16, 288, z, "V1+V2", LIME, GREEN, ["BITTORRENT, OLD AND NEW.", "PLUS WEBTORRENT PEERS", "AND IPV6 HOLE PUNCHING."])
    tile(16 + z + g, 288, a, "4X", ORANGE, RED, ["HOLD AND SLIDE.", "SPEED FROM", "0.25X TO 4X."])
    # Energy bar: the cache filling up.
    for i in range(8):
        y = 122 - i * 12
        b.append(f'<rect x="884" y="{y}" width="28" height="8" fill="{EMPTY}"/><rect class="eq" style="animation-delay:{i * .25 - 2.4:.2f}s" x="884" y="{y}" width="28" height="8" fill="{SKY if i < 6 else GOLD}"/>')
    b.append(f'<g transform="translate(200 56)">{nes.runner(6)}</g>')
    b.append(f'<g class="cur"><path fill="{WHITE}" d="M{16 + z - 44} 508h20v4h-4v4h-4v4h-4v-4h-4v-4h-4z"/></g>')
    save("specs.svg", w, h, "Zero ads, accounts or telemetry. RAM cache up to 1 GiB. BitTorrent v1 and v2. Playback speed from 0.25 to 4 times.", "\n".join(b), "\n".join(css))


# ----------------------------------------------------------------------- seek


def seek():
    w, h, dur = 960, 432, 10.0
    cols, x0, step, size, y = 35, 60, 24, 20, 264
    jump_from, jump_to, t_jump = 8, 21, 36.0  # pieces, and % of the loop
    fill_at = {i: 2 + i * 3.0 for i in range(11)}
    fill_at |= {jump_to + i: t_jump + 5 + i * 1.6 for i in range(4)}  # urgent
    fill_at |= {jump_to + 4 + i: t_jump + 14 + i * 3.6 for i in range(11)}  # readahead
    css = [STEP_CSS, f".a{{animation:{dur}s step-end infinite both}}"]
    b = [
        f'<rect width="{w}" height="{h}" fill="{NAVY}"/>', window(16, 16, w - 32, h - 32),
        text("JUMP ANYWHERE.", 48, 56, 7, GOLD, shadow=RED),
    ]
    css.append(f"@keyframes s1{{0%{{opacity:1}}{t_jump}%,100%{{opacity:0}}}}@keyframes s2{{0%{{opacity:0}}{t_jump}%,100%{{opacity:1}}}}")
    # Without animation only the final caption shows.
    b.append(text("PLAYING. THE NEXT PIECES ARRIVE IN ORDER.", 48, 136, 2, GREY, extra='class="a" opacity="0" style="animation-name:s1"'))
    b.append(text("YOU JUMP. THAT PART COMES FIRST.", 48, 136, 2, WHITE, extra='class="a" style="animation-name:s2"'))

    def block(x, face, light, dark):
        return (f'<path fill="{face}" d="M{x} {y}h{size}v40h{-size}z"/><path fill="{light}" d="M{x} {y}h{size}v4h{-(size - 4)}v36h-4z"/>'
                f'<path fill="{dark}" d="M{x + size - 4} {y + 4}h4v36h{-size}v-4h{size - 4}z"/>')

    for i in range(cols):
        x = x0 + i * step
        b.append(block(x, EMPTY, "#404078", BLACK))
        if i in fill_at:
            t = fill_at[i]
            hot = jump_to <= i < jump_to + 4
            css.append(f"@keyframes p{i}{{0%{{opacity:0;transform:none}}{t:.1f}%{{opacity:1;transform:translateY(-16px)}}{t + 1:.1f}%{{opacity:1;transform:translateY(-8px)}}{t + 2:.1f}%,98%{{opacity:1;transform:none}}100%{{opacity:0}}}}")
            b.append(f'<g class="a" style="animation-name:p{i}">{block(x, *((GOLD, YELLOW, RUST) if hot else (BLUE, SKY, NAVY)))}</g>')
    # The runner is the playhead. It rests at the new spot; keyframes start it further left.
    rest = jump_to + 7
    px = lambda i: (i - rest) * step
    leap = [(0, 0), (.8, -24), (1.6, -36), (2.4, -40), (3.2, -28), (4, 0)]
    frames = [f"0%{{transform:translate({px(0)}px,0)}}"]
    frames += [f"{3 + k * (t_jump - 3) / jump_from:.1f}%{{transform:translate({px(k)}px,0)}}" for k in range(1, jump_from)]
    frames += [f"{t_jump + dt:.1f}%{{transform:translate({round((px(jump_from) + (px(jump_to) - px(jump_from)) * dt / 4) / 4) * 4}px,{dy}px)}}" for dt, dy in leap]
    frames += [f"{t_jump + 9 + k * (96 - t_jump - 9) / 7:.1f}%{{transform:translate({px(jump_to + k)}px,0)}}" for k in range(1, 8)]
    css.append("@keyframes play{" + "".join(frames) + "100%{transform:translate(0,0)}}")
    b.append(f'<g class="a" style="animation-name:play"><g transform="translate({x0 + rest * step - 20} {y - 64})">{nes.runner(4)}</g></g>')
    for x, color, label in ((48, GOLD, "YOUR NEW SPOT"), (328, BLUE, "WHAT COMES NEXT"), (640, EMPTY, "NOT YET")):
        b.append(f'<rect x="{x}" y="348" width="16" height="16" fill="{color}"/>' + text(label, x + 28, 348, 2, GREY))
    save("seek.svg", w, h, "Jump anywhere in a video and that part is fetched first, then the pieces after it.", "\n".join(b), "\n".join(css))


# --------------------------------------------------------------------- engine


def engine():
    w, h = 960, 560
    css = [STEP_CSS, ".flow{stroke-dasharray:8 24;animation:flow 1.6s steps(8,end) infinite}@keyframes flow{to{stroke-dashoffset:-64}}"]
    b = [f'<rect width="{w}" height="{h}" fill="{NAVY}"/>']

    def link(d, color=GOLD):
        b.append(f'<path d="{d}" fill="none" stroke="{BLACK}" stroke-width="16"/><path class="flow" d="{d}" fill="none" stroke="{color}" stroke-width="8"/>')

    def box(x, y, bw, bh, title, lines, hot=False):
        b.append(window(x, y, bw, bh, GOLD if hot else WHITE, "#7C0800" if hot else BLACK))
        top = y + (bh - 24 - len(lines) * 28) / 2 + (32 if hot else 0)
        b.append(text(title, x + bw / 2, top, 2, YELLOW if hot else SKY, "middle"))
        for i, line in enumerate(lines):
            b.append(text(line, x + bw / 2, top + 36 + i * 28, 2, WHITE if hot else GREY, "middle"))

    link("M250 368H350")
    link("M640 320H668V228H704", RED)
    link("M640 416H668V464H704", SKY)
    link("M488 136V248", LIME)
    box(328, 24, 320, 112, "ANDROID APP", ["KOTLIN · COMPOSE"])
    box(16, 280, 248, 176, "SWARM", ["TCP UTP", "WEBRTC DHT", "PEX LSD"])
    box(336, 240, 304, 240, "RUST ENGINE", ["PLAYHEAD FIRST", "CHECKS PIECES", "PUNCHES NAT"], True)
    box(696, 152, 248, 152, "PLAYER", ["BUILT-IN MPV", "OR YOUR OWN"])
    box(696, 392, 248, 144, "STORAGE", ["YOUR FOLDER", "OR RAM"])
    b.append(f'<g transform="translate(456 264)">{nes.runner(4)}</g>')
    b.append(text("JNI", 508, 184, 2, LIME))
    save("engine.svg", w, h, "The swarm feeds the Rust engine, which streams to your player and writes to storage or RAM. The Android app controls it over JNI.", "\n".join(b), "\n".join(css))


# ----------------------------------------------------------------------- tour

SCENES = [  # capture, headline, detail
    ("1", "YOUR LIBRARY.", "REAL FRAMES. PICK UP WHERE YOU LEFT OFF."),
    ("2", "PASTE. PICK. PLAY.", "PREVIEW A MAGNET, THEN SAVE OR WATCH."),
    ("3", "WATCH WHILE IT LOADS.", "SUBTITLES, GESTURES AND PIP, BUILT IN."),
    ("4", "SEE THE WHOLE SWARM.", "EVERY PEER AND EVERY PIECE, LIVE."),
    ("6", "YOUR PLAYER. YOUR WAY.", "BUILT-IN, VLC, MPV OR ANY OTHER APP."),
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
                again = f"{tmp}/{len(paths):05}.png"
                os.link(path, again)
                paths.append(again)
        subprocess.run(["gifski", "--quiet", "--fps", str(FPS), "--quality", str(quality), "-o", str(OUT / name), *paths], check=True)
    print(f"{name}: {len(paths) / FPS:.1f} s, {(OUT / name).stat().st_size / 1024:.0f} KB")


def frame(im, u=4, edge=WHITE):
    """Two lines around a picture, with clipped corners."""
    w, h = im.size
    f = Image.new("RGBA", (w + 8 * u, h + 8 * u), BLACK)
    d = ImageDraw.Draw(f)
    for inset, color in ((u, edge), (2 * u, BLACK), (3 * u, edge), (4 * u, BLACK)):
        d.rectangle((inset, inset, f.width - inset - 1, f.height - inset - 1), fill=color)
        for x in (inset, f.width - inset - u):
            for y in (inset, f.height - inset - u):
                d.rectangle((x, y, x + u - 1, y + u - 1), fill=BLACK)
    f.paste(im, (4 * u, 4 * u))
    for x in (0, f.width - u):
        for y in (0, f.height - u):
            f.paste((0, 0, 0, 0), (x, y, x + u, y + u))
    return f


def closeups():
    """Game screens that pan down one real capture and back."""
    w, h, u = 368, 468, 4
    for name, n, top, bottom in (("add", "2", 90, 1050), ("swarm", "4", 230, 1010), ("peers", "5", 230, 1010)):
        shot = Image.open(ROOT / f"docs/store-raw/{n}.png").convert("RGB")
        k = w / shot.width
        shot = shot.resize((w, round(shot.height * k)), Image.LANCZOS)
        y0, y1 = round(top * k), min(round(bottom * k), shot.height - h)

        def view(t):
            y = round((y0 + (y1 - y0) * ease(t)) / u) * u
            return frame(shot.crop((0, y, w, y + h)), u)

        steps = 32
        down = [(view(i / steps), 1) for i in range(1, steps)]
        write_gif(f"{name}.gif", [(view(0), 45), *down, (view(1), 50), *reversed(down)], 85)


def rasterize(body, w, h):
    with tempfile.TemporaryDirectory() as tmp:
        Path(tmp, "a.svg").write_text(nes.svg(w, h, "", body))
        subprocess.run(["rsvg-convert", "-w", str(w), "-h", str(h), "-o", f"{tmp}/a.png", f"{tmp}/a.svg"], check=True)
        return Image.open(f"{tmp}/a.png").convert("RGBA")


def tour():
    """The captures as a line of phones that scrolls past, one headline each."""
    w, h, pw, top, spacing, u = 960, 760, 320, 200, 440, 4
    floor = 696
    phones = []
    for n, *_ in SCENES:
        shot = Image.open(ROOT / f"docs/store-raw/{n}.png").convert("RGB")
        phones.append(frame(shot.resize((pw, round(pw * shot.height / shot.width)), Image.LANCZOS).crop((0, 0, pw, floor - top - 32)), u))
    rnd = random.Random(4)
    stars = "".join(f'<rect x="{rnd.randrange(0, 240) * 4}" y="{rnd.randrange(0, 90) * 4}" width="4" height="4" fill="{WHITE}"/>' for _ in range(50))
    bg = rasterize(
        sky(w, floor) + stars + sun(480, 456, 248) + skyline(w, floor, 260, PURPLE, 5) + skyline(w, floor, 150, NAVY, 8, .3)
        + cloud(24, 420, 5) + cloud(776, 388, 5) + ground(w, floor, h - floor), w, h)
    words = [rasterize(text(big, 480, 56, 5, GOLD, "middle", RED) + text(small, 480, 128, 2, WHITE, "middle", BLACK), w, 200) for _, big, small in SCENES]
    legs = [rasterize(sprite(nes.BODY, HERO, 0, 0, 4) + sprite(l, HERO, 0, 52, 4), 64, 64) for l in nes.LEGS]

    def view(pos, line, tick=0):
        f = bg.copy()
        for k in range(-1, len(SCENES) + 2):
            x = round((w / 2 + (k - pos) * spacing - phones[0].width / 2) / u) * u
            if -phones[0].width < x < w:
                im = phones[k % len(SCENES)]
                dim = Image.blend(im, Image.new("RGBA", im.size, NAVY), .68 if abs(k - pos) > .5 else 0)
                f.paste(dim, (x, top), im)
        if line is not None:
            f.alpha_composite(words[line])
        # The runner crosses the ground once per loop.
        f.alpha_composite(legs[tick % 2], (round((48 + pos % len(SCENES) * 172) / u) * u, floor - 60))
        return f.convert("RGB")

    frames, steps = [], 14
    for s in range(len(SCENES)):
        frames.append((view(s, s), 48))
        for k in range(1, steps):
            t = k / steps
            frames.append((view(s + ease(t), s if t < .25 else (s + 1) % len(SCENES) if t > .75 else None, k // 2), 1))
    OUT.mkdir(parents=True, exist_ok=True)
    write_gif("tour.gif", frames, 70)
    view(2, 2).save(OUT / "tour.png", optimize=True)


if __name__ == "__main__":
    jobs = {"hero": hero, "specs": specs, "seek": seek, "engine": engine, "tour": tour, "closeups": closeups}
    for name in sys.argv[1:] or jobs:
        jobs[name]()
