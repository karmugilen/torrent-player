"""8-bit drawing shared by build.py and stars.py: colors, letters and sprites.

Only the standard library, because stars.py runs on GitHub. Everything is made of
squares, so it stays sharp at any size and needs no fonts. The art is our own.
"""
import json
import math
from pathlib import Path

ROWS = json.loads(Path(__file__).with_name("glyphs.json").read_text())["rows"]

# Colors the console could show.
BLACK, WHITE, GREY, DARK = "#000000", "#FCFCFC", "#BCBCBC", "#7C7C7C"
NAVY, BLUE, SKY, CYAN = "#00005C", "#0058F8", "#3CBCFC", "#A4E4FC"
PURPLE, MAGENTA, RED, ORANGE = "#4428BC", "#940084", "#F83800", "#FCA044"
GOLD, YELLOW, BROWN, RUST = "#F8B800", "#F8D878", "#503000", "#AC7C00"
GREEN, LIME, EMPTY = "#00A844", "#B8F818", "#282850"


def runs(rows, x, y, u):
    """Path for a grid of truthy cells, one rectangle per horizontal run."""
    d = []
    for r, row in enumerate(rows):
        c = 0
        while c < len(row):
            if row[c]:
                e = c
                while e < len(row) and row[e]:
                    e += 1
                d.append(f"M{x + c * u:g} {y + r * u:g}h{(e - c) * u:g}v{u:g}h{-(e - c) * u:g}z")
                c = e
            else:
                c += 1
    return "".join(d)


def cells(s):
    return [[int(ROWS[c][r * 2:r * 2 + 2], 16) >> (7 - b) & 1 for c in s for b in range(8)] for r in range(8)]


def width(s, u):
    return len(s) * 8 * u - u


def text(s, x, y, u=2, fill=WHITE, anchor="start", shadow=None, extra=""):
    """One line in capitals; y is the top and u the size of one square."""
    x -= {"start": 0, "middle": width(s, u) / 2, "end": width(s, u)}[anchor]
    grid = cells(s)
    back = f'<path fill="{shadow}" d="{runs(grid, x + u, y + u, u)}"/>' if shadow else ""
    body = f'{back}<path fill="{fill}" d="{runs(grid, x, y, u)}"/>'
    return f"<g {extra}>{body}</g>" if extra else body


def sprite(art, colors, x=0, y=0, u=4):
    lines = art.strip("\n").split("\n")
    return "".join(
        f'<path fill="{colors[k]}" d="{runs([[c == k for c in line] for line in lines], x, y, u)}"/>'
        for k in colors if any(k in line for line in lines)
    )


def disc(cx, cy, r, u, fill):
    n = math.ceil(r / u)
    rows = [[(c + .5) ** 2 + (q + .5) ** 2 <= (r / u) ** 2 for c in range(-n, n)] for q in range(-n, n)]
    return f'<path fill="{fill}" d="{runs(rows, cx - n * u, cy - n * u, u)}"/>'


def window(x, y, w, h, edge=WHITE, fill=BLACK, u=4):
    """A game text box: two lines around it and clipped corners."""
    out = ""
    for inset, color in ((0, fill), (u, edge), (2 * u, fill), (3 * u, edge), (4 * u, fill)):
        a, b, p, q = x + inset, y + inset, w - 2 * inset, h - 2 * inset
        out += f'<path fill="{color}" d="M{a + u} {b}h{p - 2 * u}v{u}h{u}v{q - 2 * u}h{-u}v{u}h{-(p - 2 * u)}v{-u}h{-u}v{-(q - 2 * u)}h{u}z"/>'
    return out


# The play button, out for a run.
BODY = """
.KK.............
.KYKK...........
.KYYYKK.........
.KYGGGYKK.......
.KYGGGGGYKK.....
.KYGGWWGGWWKK...
.KYGGWKGGWKGYK..
.KYGGWKGGWKGOK..
.KYGGGGGGGGKK...
.KYGGGGGGKK.....
.KGGGGOKK.......
.KOOOKK.........
.KKKK...........
"""
LEGS = ("""
...WW..WW.......
..WW....WW......
.RRR.....RRR....
""", """
....WWWW........
....WWW.........
....RRRRR.......
""")
HERO = {"K": BLACK, "Y": YELLOW, "G": GOLD, "O": RUST, "W": WHITE, "R": RED}


def runner(u=4):
    """16 x 16 squares, two steps that take turns (see STEP_CSS)."""
    return sprite(BODY, HERO, 0, 0, u) + "".join(f'<g class="leg{i}">{sprite(legs, HERO, 0, 13 * u, u)}</g>' for i, legs in enumerate(LEGS))


STEP_CSS = (
    ".leg0{animation:blink .3s step-end infinite}.leg1{opacity:0;animation:blink .3s step-end -.15s infinite}"
    "@keyframes blink{0%{opacity:1}50%,100%{opacity:0}}"
)

PIECE = """
.KKKKKK.
KWCCCCBK
KCBBBBBK
KCBWWBBK
KCBWWBBK
KCBBBBNK
KBBBBNNK
.KKKKKK.
"""
PIECE_COLORS = {"K": BLACK, "W": WHITE, "C": CYAN, "B": SKY, "N": BLUE}
STAR = """
.....KK.....
....KYYK....
....KYYK....
KKKKYGGYKKKK
KYYYGGGGGGOK
.KGGGGGGGOK.
..KGGGGGOK..
..KGGGGGOK..
.KGGGOOGGOK.
.KGOOKKOOOK.
KOOKK..KKOOK
KKK......KKK
"""


def dither(y, w, u, top):
    """Two rows of loose squares that melt one band of sky into the next."""
    d = "".join(f"M{x} {y}h{u}v{u}h{-u}z" for x in range(0, w, 2 * u)) + "".join(f"M{x} {y + 2 * u}h{u}v{u}h{-u}z" for x in range(u, w, 4 * u))
    return f'<path fill="{top}" d="{d}"/>'


def svg(w, h, title, body, css="", defs=""):
    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" role="img" aria-label="{title}" shape-rendering="crispEdges">
<title>{title}</title>
<defs>{defs}</defs>
<style>
{css}
@media (prefers-reduced-motion:reduce){{*{{animation:none!important}}}}
</style>
{body}
</svg>
"""
