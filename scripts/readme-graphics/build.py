#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.11"
# dependencies = ["fonttools", "pillow"]
# ///
"""Builds the README graphics in docs/images/readme/.

  hero.svg    animated title card: a sunset whose horizon is the seek bar
  specs.svg   the numbers, as tiles
  seek.svg    animated explainer: jump, and that spot is fetched first
  engine.svg  animated diagram of swarm -> engine -> player
  tour.gif    animated tour made from the real captures in docs/store-raw/
  tour.png    still of the tour, for readers who prefer reduced motion
  add.gif, swarm.gif, peers.gif   close-ups that pan over one capture each

The star chart is separate: see stars.py. "glyphs" writes the letters it uses.

Run: uv run scripts/readme-graphics/build.py [hero specs seek engine tour closeups glyphs]

SVG text is drawn as paths, so it looks the same on every system and does not
depend on GitHub loading fonts. Needs gifski, and Adwaita Sans (Inter) or README_FONT.
"""
import json
import math
import os
import random
import subprocess
import sys
import tempfile
from pathlib import Path

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "docs/images/readme"
FONT = os.environ.get("README_FONT", "/usr/share/fonts/Adwaita/AdwaitaSans-Regular.ttf")

# One dusk palette everywhere. ROSE always means "where you are in the video".
INK, MUTED, ROSE, LINE, CARD = "#FFF7F0", "#AFA3C7", "#FF6F91", "#43335F", "#1A122E"
BASE, AMBER, PLUM, EMPTY = "#0D0819", "#FFC68A", "#8C5BA8", "#2A1F42"

# ---------------------------------------------------------------- SVG helpers

_fonts = {}


def font(weight):
    if weight not in _fonts:
        f = instantiateVariableFont(TTFont(FONT), {"wght": weight, "opsz": 28})
        _fonts[weight] = (f, f.getGlyphSet(), f.getBestCmap(), f["head"].unitsPerEm)
    return _fonts[weight]


def text(s, x, y, size, fill=INK, weight=500, anchor="start", track=0.0, extra=""):
    """One line of text as a single path; y is the baseline."""
    _, glyphs, cmap, upm = font(weight)
    k = size / upm
    names = [cmap[ord(c)] for c in s]
    width = sum(glyphs[n].width * k + track for n in names) - track
    x -= {"start": 0, "middle": width / 2, "end": width}[anchor]
    pen = SVGPathPen(glyphs, ntos=lambda v: f"{v:.1f}".rstrip("0").rstrip("."))
    for n in names:
        glyphs[n].draw(TransformPen(pen, (k, 0, 0, -k, x, y)))
        x += glyphs[n].width * k + track
    return f'<path fill="{fill}" {extra} d="{pen.getCommands()}"/>'


# -------------------------------------------------------------------- scenery

GEM = (  # same geometry as scripts/store-graphics/icon.svg
    '<path d="M34 28V80L82 54Z" fill="url(#gold)" stroke="#3B1A33" stroke-width="2" stroke-linejoin="round"/>'
    '<path d="M38 36V72L72 54Z" fill="url(#facet)" stroke="#7A4A1E" stroke-opacity=".55" stroke-width=".8" stroke-linejoin="round"/>'
    '<path d="M38 36L72 54L50 40Z" fill="#FFF8DE" fill-opacity=".6"/>'
)
SKY_DEFS = """<linearGradient id="sky" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#120B2B"/><stop offset=".3" stop-color="#33195C"/><stop offset=".58" stop-color="#7E2F7F"/><stop offset=".8" stop-color="#DE5C7E"/><stop offset="1" stop-color="#FFB07A"/></linearGradient>
<linearGradient id="sun" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFF3CF"/><stop offset=".6" stop-color="#FFD592"/><stop offset="1" stop-color="#FF9F78"/></linearGradient>
<radialGradient id="halo"><stop offset=".35" stop-color="#FFC68A" stop-opacity=".6"/><stop offset=".65" stop-color="#FF8A86" stop-opacity=".2"/><stop offset="1" stop-color="#FF8A86" stop-opacity="0"/></radialGradient>
<linearGradient id="cloudA" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFD9BE"/><stop offset=".55" stop-color="#FF9A9A"/><stop offset="1" stop-color="#C9558A"/></linearGradient>
<linearGradient id="cloudB" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#D86C98"/><stop offset="1" stop-color="#8E3A86"/></linearGradient>
<linearGradient id="facet" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#FFF6D2" stop-opacity=".95"/><stop offset="1" stop-color="#C49222" stop-opacity=".15"/></linearGradient>"""


WARM = f'<linearGradient id="warm" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="{AMBER}"/><stop offset="1" stop-color="{ROSE}"/></linearGradient>'


def cloud(x, y, k, back=False, cls="drift"):
    """One outline, so the gradient runs across the whole cloud."""
    d = "M-30 26C-58 26 -58 -12 -26 -12C-26 -42 14 -52 28 -30C40 -72 104 -74 114 -34C134 -52 170 -40 166 -10C196 -12 198 26 168 26Z"
    return f'<g transform="translate({x} {y}) scale({k})"><path class="{cls}" d="{d}" fill="url(#cloud{"B" if back else "A"})"/></g>'


def skyline(w, ground, tall, color, seed, windows=0.0):
    """A row of buildings, lower towards the middle so the sun stays clear."""
    rnd, x, walls, lights = random.Random(seed), -8, [], []
    while x < w:
        bw = rnd.randint(20, 46)
        side = 0.3 + 0.7 * min(1, abs(x + bw / 2 - w / 2) / (w * 0.42))
        bh = tall * side * rnd.uniform(0.45, 1)
        walls.append(f"M{x} {ground}V{ground - bh:.0f}H{x + bw}V{ground}Z")
        if rnd.random() < 0.18:
            walls.append(f"M{x + bw // 2} {ground - bh:.0f}v-14h2v14Z")
        for wy in range(int(ground - bh) + 7, ground - 6, 9):
            for wx in range(x + 5, x + bw - 6, 8):
                if rnd.random() < windows:
                    lights.append(f"M{wx} {wy}h3v4h-3Z")
        x += bw + rnd.choice((0, 0, 0, 5))
    return f'<path d="{"".join(walls)}" fill="{color}"/>' + (f'<path d="{"".join(lights)}" fill="#FFD592"/>' if lights else "")


def svg(name, w, h, title, body, css="", defs=""):
    doc = f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" role="img" aria-label="{title}">
<title>{title}</title>
<defs>
<linearGradient id="gold" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#F6E3A6"/><stop offset=".45" stop-color="#E2B84A"/><stop offset="1" stop-color="#B07A18"/></linearGradient>
<linearGradient id="fade" x1="0" y1="0" x2="0" y2="1"><stop offset=".2" stop-color="#FFF7F0"/><stop offset="1" stop-color="#FFB59A"/></linearGradient>
<clipPath id="card"><rect width="{w}" height="{h}" rx="24"/></clipPath>
{defs}
</defs>
<style>
{css}
@media (prefers-reduced-motion:reduce){{*{{animation:none!important}}}}
</style>
<rect width="{w}" height="{h}" rx="24" fill="{BASE}"/>
<g clip-path="url(#card)">
{body}
</g>
</svg>
"""
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / name).write_text(doc)
    print(f"{name}: {len(doc) / 1024:.0f} KB")


# ----------------------------------------------------------------------- hero


def hero():
    w, h, cx, sy, sr, sea = 960, 700, 480, 214, 140, 384
    dur = 14
    css = [
        ".drift{animation:drift 16s ease-in-out infinite alternate}.drift.b{animation-duration:24s;animation-direction:alternate-reverse}",
        "@keyframes drift{from{transform:translateX(-14px)}to{transform:translateX(18px)}}",
        ".star{animation:twinkle 3.4s ease-in-out infinite}@keyframes twinkle{0%,100%{opacity:.25}50%{opacity:1}}",
        f".gem{{transform-origin:{cx}px {sy}px;animation:beat 3s ease-in-out infinite}}@keyframes beat{{0%,100%{{transform:scale(1)}}50%{{transform:scale(1.035)}}}}",
        f".halo{{transform-origin:{cx}px {sy}px;animation:halo 3s ease-in-out infinite}}@keyframes halo{{0%,100%{{transform:scale(.96)}}50%{{transform:scale(1.06)}}}}",
        f".glint{{transform-origin:{cx}px 0;animation:glint 2.6s ease-in-out infinite alternate}}@keyframes glint{{from{{transform:scaleX(.55);opacity:.35}}to{{transform:scaleX(1.12);opacity:1}}}}",
        ".fly{opacity:0;animation:6s cubic-bezier(.45,0,.8,.6) infinite}",
        ".petal{opacity:0;animation:petal linear infinite}",
        "@keyframes petal{0%{transform:translate(0,0) rotate(0);opacity:0}10%,70%{opacity:.9}100%{transform:translate(-460px,400px) rotate(560deg);opacity:0}}",
        ".rise{animation:rise 1.2s cubic-bezier(.2,.7,.2,1) both}@keyframes rise{from{opacity:0;transform:translateY(24px)}to{opacity:1;transform:none}}",
        f".played{{transform-origin:0 0;transform:scaleX(.62);animation:played {dur}s linear infinite}}@keyframes played{{0%{{transform:scaleX(0)}}95%,100%{{transform:scaleX(1)}}}}",
        f".buffer{{transform-origin:0 0;transform:scaleX(.8);animation:buffer {dur}s linear infinite}}@keyframes buffer{{0%{{transform:scaleX(.05)}}18%{{transform:scaleX(.36)}}32%{{transform:scaleX(.48)}}54%{{transform:scaleX(.84)}}72%,100%{{transform:scaleX(1)}}}}",
        f".knob{{transform:translateX(595px);animation:knob {dur}s linear infinite}}@keyframes knob{{0%{{transform:translateX(0)}}95%,100%{{transform:translateX({w}px)}}}}",
        f".loop{{animation:loop {dur}s linear infinite}}@keyframes loop{{0%{{opacity:0}}3%,95%{{opacity:1}}99%,100%{{opacity:0}}}}",
    ]
    rnd = random.Random(11)
    b = [f'<rect width="{w}" height="{sea}" fill="url(#sky)"/>']
    for _ in range(46):
        b.append(f'<circle class="star" style="animation-delay:-{rnd.uniform(0, 3.4):.1f}s" cx="{rnd.randint(0, w)}" cy="{rnd.triangular(4, 190, 10):.0f}" r="{rnd.choice((.8, 1.1, 1.7))}" fill="#FFF3D6"/>')
    b += [
        cloud(40, 268, 1.15, True, "drift b"), cloud(706, 236, 1.25, True, "drift b"),
        f'<circle class="halo" cx="{cx}" cy="{sy}" r="{sr * 2}" fill="url(#halo)"/>',
        f'<circle cx="{cx}" cy="{sy}" r="{sr}" fill="url(#sun)"/>',
        f'<g class="gem"><g transform="translate({cx - 184} {sy - 184}) scale(3.4)">{GEM}</g></g>',
        cloud(196, 322, 1.05), cloud(590, 306, 1.2, False, "drift b"),
        skyline(w, sea, 92, "#8C3A7E", 5), skyline(w, sea, 58, "#2B1546", 8, 0.22),
    ]
    # Pieces of the video arrive as shooting stars.
    for i, (x, y) in enumerate(((180, 34), (800, 24), (90, 140), (880, 150), (340, 8))):
        dx, dy = (cx - x) * 0.78, (sy - y) * 0.78
        ang = math.degrees(math.atan2(dy, dx))
        css.append(f"@keyframes f{i}{{0%{{transform:translate(0,0) scale(.5);opacity:0}}8%{{opacity:1}}34%{{transform:translate({dx:.0f}px,{dy:.0f}px) scale(1);opacity:1}}39%,100%{{transform:translate({dx:.0f}px,{dy:.0f}px) scale(.3);opacity:0}}}}")
        b.append(
            f'<g transform="translate({x} {y})"><g class="fly" style="animation-name:f{i};animation-delay:{i * 1.2:.1f}s"><g transform="rotate({ang:.0f})">'
            '<path d="M-96 0L0 -3.5V3.5Z" fill="url(#trail)"/><rect x="-6" y="-6" width="12" height="12" rx="3.5" fill="#FFF7F0"/></g></g></g>'
        )
    # Water: the sun breaks into glints that thin out before the title.
    b.append(f'<rect y="{sea}" width="{w}" height="{h - sea}" fill="url(#water)"/>')
    for i in range(9):
        y, half = sea + 9 + i * 9, (150 - i * 13) * rnd.uniform(0.75, 1.1)
        b.append(f'<rect class="glint" style="animation-delay:-{rnd.uniform(0, 2.6):.1f}s" x="{cx - half + rnd.uniform(-14, 14):.0f}" y="{y}" width="{half * 2:.0f}" height="{4 - i * .28:.1f}" rx="2" fill="{AMBER}" fill-opacity="{.85 - i * .085:.2f}"/>')
    # The horizon is the seek bar.
    b.append(
        f'<rect y="{sea - 2}" width="{w}" height="5" fill="#2B1546"/><g class="loop"><rect class="buffer" y="{sea - 2}" width="{w}" height="5" fill="#C98BB4"/>'
        f'<rect class="played" y="{sea - 2}" width="{w}" height="5" fill="{ROSE}"/><g class="knob"><circle cy="{sea}" r="26" fill="url(#halo)"/><circle cy="{sea}" r="10" fill="#FFF"/></g></g>'
    )
    for i in range(10):
        t = rnd.uniform(9, 15)
        b.append(
            f'<g transform="translate({rnd.uniform(150, 1320):.0f} -20) scale({rnd.uniform(.55, 1.15):.2f})"><path class="petal" style="animation-duration:{t:.1f}s;animation-delay:-{rnd.uniform(0, t):.1f}s" '
            f'd="M0 0C7 -10 18 -7 18 2C14 1 14 4 17 6C10 13 1 9 0 0Z" fill="{rnd.choice(("#FFC2D4", "#FF9DBB", "#FFE0E8"))}"/></g>'
        )
    b += [
        f'<g class="rise">{text("Torrent Player", cx, 580, 122, "url(#fade)", 700, "middle", -5.2)}</g>',
        f'<g class="rise" style="animation-delay:.18s">{text("Press play. It’s already streaming.", cx, 648, 31, "#CFC2E3", 500, "middle", -0.5)}</g>',
    ]
    defs = SKY_DEFS + (
        f'<linearGradient id="water" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#9A3F78"/><stop offset=".12" stop-color="#5A2766"/><stop offset=".34" stop-color="#22123F"/><stop offset=".7" stop-color="{BASE}"/></linearGradient>'
        '<linearGradient id="trail"><stop offset="0" stop-color="#FFF3D6" stop-opacity="0"/><stop offset="1" stop-color="#FFF3D6" stop-opacity=".9"/></linearGradient>'
    )
    svg("hero.svg", w, h, "Torrent Player. Press play. It’s already streaming.", "\n".join(b), "\n".join(css), defs)


# ---------------------------------------------------------------------- specs


def specs():
    """Bento tiles. Every number here is also stated in the README text."""
    w, h, g = 960, 560, 16
    col = (w - 2 * g) / 3
    css = [
        ".eq{transform-origin:0 236px;animation:eq 1.4s ease-in-out infinite alternate}",
        "@keyframes eq{from{transform:scaleY(.35)}to{transform:scaleY(1)}}",
    ]
    b = []

    def tile(c, row, span, big, line1, line2="", size=84):
        x, y, tw, th = c * (col + g), row * (272 + g), col * span + g * (span - 1), 272
        b.append(f'<rect x="{x:.0f}" y="{y}" width="{tw:.0f}" height="{th}" rx="28" fill="{CARD}"/>')
        b.append(text(big, x + 30, y + 118, size, "url(#fade)", 700, track=-size * 0.04))
        b.append(text(line1, x + 32, y + 196, 25, INK, 600, track=-0.3))
        if line2:
            b.append(text(line2, x + 32, y + 230, 21, MUTED, 500))

    tile(0, 0, 1, "0", "Ads. Zero tracking.", "No account needed.", 112)
    tile(1, 0, 2, "1 GiB", "Direct Play plays from memory.", "RAM cache up to 1 GiB. Your storage stays free.", 112)
    tile(0, 1, 2, "v1 + v2", "BitTorrent, old and new.", "Plus WebTorrent peers and IPv6 hole punching.", 112)
    tile(2, 1, 1, "4×", "Hold. Slide. Faster.", "From 0.25× to 4×.", 112)
    # A small level meter: data arriving in memory.
    for i in range(9):
        b.append(f'<rect class="eq" style="animation-delay:-{(i * 0.37) % 1.4:.2f}s;animation-duration:{1.1 + (i % 4) * .22:.2f}s" x="{770 + i * 17}" y="{118 - 78}" width="8" height="78" rx="4" fill="{"url(#warm)" if i < 6 else EMPTY}"/>')
    css[0] = css[0].replace("236px", "118px")
    svg("specs.svg", w, h, "Zero ads, accounts or telemetry. RAM cache up to 1 GiB. BitTorrent v1 and v2. Playback speed from 0.25 to 4 times.", "\n".join(b), "\n".join(css), WARM)


# ----------------------------------------------------------------------- seek


def seek():
    w, h, dur = 960, 400, 10.0
    cols, x0, step, size, y = 40, 60, 21, 17, 206
    jump_from, jump_to, t_jump = 9, 24, 36.0  # pieces, and % of the loop
    fill_at = {i: 2 + i * 3.0 for i in range(12)}
    fill_at |= {jump_to + i: t_jump + 5 + i * 1.6 for i in range(4)}  # urgent
    fill_at |= {jump_to + 4 + i: t_jump + 14 + i * 3.6 for i in range(12)}  # readahead
    css = [f".a{{animation:{dur}s linear infinite both}}"]
    b = [
        text("Jump anywhere.", 58, 92, 62, "url(#fade)", 700, track=-2.4),
    ]

    def fade(name, t0, t1):
        css.append(
            f"@keyframes {name}{{0%,{t0:.1f}%{{opacity:0}}{t0 + 1.5:.1f}%,{t1:.1f}%{{opacity:1}}{min(t1 + 2, 100):.1f}%,100%{{opacity:0}}}}"
        )

    fade("s1", 0.1, t_jump - 3)
    fade("s2", t_jump, 96)
    # Without animation only the final caption shows.
    b.append(text("Playing. The next pieces arrive in order.", 60, 142, 25, MUTED, 500, extra='class="a" opacity="0" style="animation-name:s1"'))
    b.append(text("You jump. That part comes first.", 60, 142, 25, INK, 600, extra='class="a" style="animation-name:s2"'))
    for i in range(cols):
        x = x0 + i * step
        b.append(f'<rect x="{x}" y="{y}" width="{size}" height="44" rx="5" fill="#2A1F42"/>')
        if i in fill_at:
            t = fill_at[i]
            hot = jump_to <= i < jump_to + 4
            css.append(
                f"@keyframes p{i}{{0%,{t:.1f}%{{opacity:0;transform:translateY(-22px)}}{t + 2.5:.1f}%,96%{{opacity:1;transform:none}}99%,100%{{opacity:0;transform:none}}}}"
            )
            b.append(f'<rect class="a" style="animation-name:p{i}" x="{x}" y="{y}" width="{size}" height="44" rx="4" fill="{AMBER if hot else PLUM}"/>')
    # The playhead rests at the new spot; keyframes start it further left.
    end = jump_to + 7
    px = lambda i: (i - end) * step
    css.append(
        f"@keyframes play{{0%,4%{{transform:translateX({px(0)}px);animation-timing-function:linear}}"
        f"{t_jump}%{{transform:translateX({px(jump_from)}px);animation-timing-function:cubic-bezier(.3,0,.1,1)}}"
        f"{t_jump + 4}%,{t_jump + 9}%{{transform:translateX({px(jump_to)}px);animation-timing-function:linear}}"
        f"96%,100%{{transform:translateX(0)}}}}"
    )
    hx = x0 + end * step + 8
    b.append(f'<g class="a" style="animation-name:play"><rect x="{hx - 2}" y="{y - 12}" width="4" height="68" rx="2" fill="#FFF"/><circle cx="{hx}" cy="{y + 60}" r="9" fill="#FFF"/></g>')
    ly = 346
    for x, color, label in ((60, AMBER, "Your new spot"), (270, PLUM, "What comes next"), (504, "#2A1F42", "Not fetched yet")):
        b.append(f'<rect x="{x}" y="{ly - 15}" width="18" height="18" rx="4" fill="{color}"{" stroke=" + chr(34) + "#5A4780" + chr(34) if color == "#2A1F42" else ""}/>')
        b.append(text(label, x + 28, ly, 20, MUTED, 500))
    svg("seek.svg", w, h, "Jump anywhere in a video and that part is fetched first, then the pieces after it.", "\n".join(b), "\n".join(css))


# --------------------------------------------------------------------- engine


def engine():
    w, h = 960, 480
    css = [
        ".flow{stroke-dasharray:1 27;animation:run 1.2s linear infinite}",
        "@keyframes run{to{stroke-dashoffset:-28}}",
    ]
    b = []

    def link(d, color=AMBER):
        b.append(f'<path d="{d}" fill="none" stroke="{LINE}" stroke-width="2"/>')
        b.append(f'<path class="flow" d="{d}" fill="none" stroke="{color}" stroke-width="6" stroke-linecap="round"/>')

    def box(x, y, bw, bh, title, lines, hot=False):
        b.append(f'<rect x="{x}" y="{y}" width="{bw}" height="{bh}" rx="26" fill="{"url(#warm)" if hot else CARD}"/>')
        top = y + bh / 2 - (len(lines) * 27) / 2 + 9
        b.append(text(title, x + bw / 2, top, 27, "#24102B" if hot else INK, 700, "middle", -0.7))
        for i, line in enumerate(lines):
            b.append(text(line, x + bw / 2, top + 31 + i * 26, 18, "#4A1F3A" if hot else MUTED, 500, "middle"))

    link("M250 310H350")
    link("M610 282C660 282 660 220 710 220", ROSE)
    link("M610 338C660 338 660 390 710 390")
    link("M480 144V230")
    box(340, 34, 280, 110, "Android app", ["Kotlin · Jetpack Compose"])
    box(40, 230, 210, 160, "Swarm", ["TCP · uTP · WebRTC", "DHT · PEX · LSD", "BitTorrent v1 + v2"])
    box(350, 230, 260, 160, "Rust engine", ["Playhead first", "Checks every piece", "Punches through NAT"], True)
    box(710, 156, 210, 128, "Your player", ["Built-in mpv", "or VLC, Just Player…"])
    box(710, 326, 210, 128, "Storage", ["Your folder, or", "a bounded RAM cache"])
    b.append(text("JNI", 498, 194, 18, MUTED, 600))
    svg("engine.svg", w, h, "The swarm feeds the Rust engine, which streams to your player and writes to storage or RAM. The Android app controls it over JNI.", "\n".join(b), "\n".join(css), WARM)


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
            ImageDraw.Draw(f).rounded_rectangle((0, 0, w - 1, h - 1), r, outline=(90, 71, 128, 255), width=2)
            return f

        steps = 32
        down = [(view(i / steps), 1) for i in range(1, steps)]
        write_gif(f"{name}.gif", [(view(0), 45), *down, (view(1), 50), *reversed(down)], 85)


def tour():
    """The captures as a line of phones that glides past, one headline each."""
    w, h, pw, bezel, radius, top, spacing = 960, 760, 330, 10, 40, 216, 440

    def pil_font(size, weight):
        f = ImageFont.truetype(FONT, size)
        f.set_variation_by_axes([min(32, max(14, size)), weight])
        return f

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

    # The banner's sunset again: the sun sits behind the phone in front.
    back = (
        f'<rect width="{w}" height="{h}" fill="url(#sky)"/><circle cx="{w / 2}" cy="430" r="430" fill="url(#halo)"/><circle cx="{w / 2}" cy="430" r="236" fill="url(#sun)"/>'
        + cloud(20, 560, 1.5, True) + cloud(690, 520, 1.6, True) + cloud(90, 650, 1.6) + cloud(640, 640, 1.7)
        + skyline(w, h, 130, "#8C3A7E", 5) + skyline(w, h, 84, "#2B1546", 8, 0.22)
    )
    with tempfile.TemporaryDirectory() as tmp:
        Path(tmp, "bg.svg").write_text(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}"><defs>{SKY_DEFS}</defs>{back}</svg>')
        subprocess.run(["rsvg-convert", "-w", str(w), "-h", str(h), "-o", f"{tmp}/bg.png", f"{tmp}/bg.svg"], check=True)
        bg = Image.open(f"{tmp}/bg.png").convert("RGB")
    outline = Image.new("L", (phones[0].width * 2, 1600))
    ImageDraw.Draw(outline).rounded_rectangle((0, 0, outline.width - 1, 1599), radius * 2, fill=255)
    outline = outline.resize((phones[0].width, 800), Image.LANCZOS).crop((0, 0, phones[0].width, phones[0].height))

    big, small = pil_font(62, 700), pil_font(25, 500)

    def view(pos, words, strength=1.0):
        f = bg.copy()
        for k in range(-1, len(SCENES) + 2):
            away = min(1.0, abs(k - pos))
            x = round(w / 2 + (k - pos) * spacing - phones[0].width / 2)
            if -phones[0].width < x < w:
                im = phones[k % len(SCENES)]
                f.paste(Image.blend(im, Image.new("RGB", im.size, "#2B1546"), 0.72 * away), (x, top), outline)
        d = ImageDraw.Draw(layer := Image.new("RGBA", (w, h)))
        shade = lambda c: (*c, round(255 * strength))
        d.text((w / 2, 96), SCENES[words][1], font=big, fill=shade((255, 247, 240)), anchor="ms")
        d.text((w / 2, 146), SCENES[words][2], font=small, fill=shade((222, 208, 240)), anchor="ms")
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


def glyph_table():
    """Letter shapes for stars.py, which runs on GitHub without fonts."""
    table = {}
    for weight in (500, 700):
        _, glyphs, cmap, table["upm"] = font(weight)
        table[weight] = {}
        for c in map(chr, range(32, 127)):
            pen = SVGPathPen(glyphs, ntos=lambda v: str(round(v)))
            glyphs[cmap[ord(c)]].draw(pen)
            table[weight][c] = [round(glyphs[cmap[ord(c)]].width), pen.getCommands()]
    out = Path(__file__).with_name("glyphs.json")
    out.write_text(json.dumps(table, separators=(",", ":")) + "\n")
    print(f"{out.name}: {out.stat().st_size / 1024:.0f} KB")


if __name__ == "__main__":
    jobs = {"hero": hero, "specs": specs, "seek": seek, "engine": engine, "tour": tour, "closeups": closeups, "glyphs": glyph_table}
    for name in sys.argv[1:] or jobs:
        jobs[name]()
