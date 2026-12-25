"""Pictures made of text, for build.py and stars.py.

A picture is a function: frame number -> Grid of colored characters. save() turns
it into animated SVGs, NAME-dark.svg and NAME-light.svg, for GitHub's two themes.
Only parts that change are animated, so the files stay small. Only the standard
library, because stars.py runs on GitHub.

Blocks, bars and box lines are drawn as shapes, not letters: fonts give those
characters different heights, which leaves gaps between the rows.
"""

import html
import json
from pathlib import Path

LETTERS = json.loads(Path(__file__).with_name("letters.json").read_text())["letters"]
CW, RH = 10, 20  # one character, in SVG units
# The colors of night.gif: moon white and sea blue, with amber for what matters.
# i text, m quiet text, d lines, o amber, p blue, g the blue to white fade.
INK = {
    "dark": dict(i="#e6edf3", m="#8b949e", d="#30363d", o="#f0b03a", p="#7ea6dc", g="url(#g)"),
    "light": dict(i="#1f2328", m="#59636e", d="#d1d9e0", o="#9a6700", p="#3f6fae", g="url(#g)"),
}
FADE = {"dark": ("#6f97cf", "#eef3f7"), "light": ("#1f3b66", "#6f97cf")}


SHADE = {"█": "", "▓": " b3", "▒": " b2", "░": " b1", "▌": ""}
BARS = "▁▂▃▄▅▆▇"
# Box lines: which ways each goes from the middle of its cell.
LINES = {"─": "lr", "│": "ud"}
ROUND = {"╭": (1, 1), "╮": (-1, 1), "╰": (1, -1), "╯": (-1, -1)}
DOUBLE = {"═": "lr", "║": "ud", "╔": "rd", "╗": "ld", "╚": "ru", "╝": "lu"}


def rect(x0, y0, x1, y1):
    return f"M{x0:g} {y0:g}H{x1:g}V{y1:g}H{x0:g}z"


def shapes(t, x, y):
    """Splits a row of characters into its letters and {style: path} for the rest."""
    letters, paths = [], {}
    top = y * RH
    for i, ch in enumerate(t):
        x0, cx, cy = (x + i) * CW, (x + i) * CW + CW / 2, top + RH / 2
        style, d = "", ""
        if ch in SHADE:
            style = SHADE[ch] + " b"
            if ch != "▌" and i and t[i - 1] == ch:  # longer, not a new block
                letters.append(" ")
                continue
            run = len(t[i:]) - len(t[i:].lstrip(ch))
            d = rect(x0, top, x0 + (CW / 2 if ch == "▌" else run * CW), top + RH)
        elif ch in BARS:
            style, d = " b", rect(x0, top + RH - (BARS.index(ch) + 1) * RH / 8, x0 + CW, top + RH)
        elif ch in LINES:
            # A little longer than the cell, so neighbours meet without a gap.
            h = 0.7
            d = rect(x0 - 0.3, cy - h, x0 + CW + 0.3, cy + h) if ch == "─" else rect(cx - h, top - 0.3, cx + h, top + RH + 0.3)
        elif ch in ROUND:
            sx, sy = ROUND[ch]
            turn = int(sx * sy < 0)
            d = (
                f"M{cx + sx * 5:g} {cy - sy * 0.7:g}A5.7 5.7 0 0 {turn} {cx - sx * 0.7:g} {cy + sy * 5:g}V{cy + sy * 10:g}"
                f"H{cx + sx * 0.7:g}V{cy + sy * 5:g}A4.3 4.3 0 0 {1 - turn} {cx + sx * 5:g} {cy + sy * 0.7:g}z"
            )
        elif ch in DOUBLE:
            ways, h, gap = DOUBLE[ch], 0.5, 1.8
            for o in (-gap, gap):
                # On a corner the outer line of one side meets the outer line of the other.
                oy = o if ways in ("lr", "ud") else o * (1 if ("r" in ways) == ("d" in ways) else -1)
                if "l" in ways or "r" in ways:
                    a = x0 - 0.3 if "l" in ways else cx + o - h
                    b = x0 + CW + 0.3 if "r" in ways else cx + o + h
                    d += rect(a, cy + oy - h, b, cy + oy + h)
                if "u" in ways or "d" in ways:
                    a = top - 0.3 if "u" in ways else cy + oy - h
                    b = top + RH + 0.3 if "d" in ways else cy + oy + h
                    d += rect(cx + o - h, a, cx + o + h, b)
        else:
            letters.append(ch)
            continue
        letters.append(" ")
        paths[style] = paths.get(style, "") + d
    return "".join(letters), paths


class Grid:
    def __init__(s, c, r):
        s.c, s.r = c, r
        s.t = [[" "] * c for _ in range(r)]
        s.k = [["i"] * c for _ in range(r)]

    def put(s, x, y, txt, k="i"):
        for j, ch in enumerate(txt):
            if 0 <= x + j < s.c and 0 <= y < s.r:
                s.t[y][x + j] = ch
                s.k[y][x + j] = k

    def art(s, x, y, rows, k="g", glint=None):
        for r, row in enumerate(rows):
            for c, ch in enumerate(row):
                if ch == " ":
                    continue
                hot = glint is not None and ch == "▓" and 0 <= (c + r) - glint < 4
                s.put(x + c, y + r, "█" if hot else ch, k if ch == "▓" else "m")

    def box(s, x, y, w, h, title="", k="d", tk="o"):
        s.put(x, y, "╭" + "─" * (w - 2) + "╮", k)
        s.put(x, y + h - 1, "╰" + "─" * (w - 2) + "╯", k)
        for r in range(y + 1, y + h - 1):
            s.put(x, r, "│", k)
            s.put(x + w - 1, r, "│", k)
        if title:
            s.put(x + 2, y, f" {title} ", tk)


def big(t):
    """Block letters: a whole entry of letters.json, or a number built from digits."""
    if t in LETTERS:
        return LETTERS[t]
    return [" ".join(LETTERS[c][r].ljust(7) for c in t).rstrip() for r in range(6)]


def save(out, name, cols, rows, n, dur, draw, label, still=None):
    """still: the frame shown to readers who prefer reduced motion."""
    still = n - 1 if still is None else still
    rowsets = {}
    for f in range(n):
        g = draw(f)
        for y in range(rows):
            parts = {}
            for x in range(cols):
                if g.t[y][x] != " ":
                    parts.setdefault(g.k[y][x], []).append(x)
            for k, xs in parts.items():
                a, b = xs[0], xs[-1]
                own = set(xs)
                rowsets.setdefault((y, k, a, "".join(g.t[y][x] if x in own else " " for x in range(a, b + 1))), []).append(f)
    body, kf = [], {}
    for (y, k, x, t), fs in sorted(rowsets.items(), key=lambda e: (e[0][0], e[1][0])):
        runs = []
        st = fs[0]
        pv = st
        for f in fs[1:] + [None]:
            if f is None or f != pv + 1:
                runs.append((st, pv + 1))
                st = f
            pv = f
        for a, b in runs:
            cl = k
            if (a, b) != (0, n):
                kf[(a, b)] = 1
                cl += f" f k{a}-{b}" + (" s" if a <= still < b else "")
            letters, paths = shapes(t, x, y)
            body += [f'<path class="{cl}{style}" d="{d}"/>' for style, d in paths.items()]
            if word := letters.strip():
                at = x + len(letters) - len(letters.lstrip())
                body.append(
                    f'<text class="{cl}" x="{at * CW}" y="{y * RH + RH / 2:g}"'
                    + (f' textLength="{len(word) * CW}"' if len(word) > 1 else "")
                    + f">{html.escape(word)}</text>"
                )
    pc = lambda v: f"{v / n * 100:.3f}".rstrip("0").rstrip(".")
    css = "".join(
        f"@keyframes k{a}-{b}{{0%{{opacity:{int(a == 0)}}}"
        + (f"{pc(a)}%{{opacity:1}}" if a else "")
        + (f"{pc(b)}%,100%{{opacity:0}}" if b < n else "100%{opacity:1}")
        + f"}}.k{a}-{b}{{animation-name:k{a}-{b}}}"
        for a, b in kf
    )
    W, H = cols * CW, rows * RH
    for th, c in INK.items():
        fills = "".join(f".{k}{{fill:{v}}}" for k, v in c.items())
        s = (
            f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" role="img" aria-label="{html.escape(label)}" xml:space="preserve"><title>{html.escape(label)}</title>
<defs><linearGradient id="g" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="{W}" y2="0"><stop offset="0" stop-color="{FADE[th][0]}"/><stop offset="1" stop-color="{FADE[th][1]}"/></linearGradient></defs>
<style>text{{font:16.67px ui-monospace,SFMono-Regular,Menlo,Consolas,"Liberation Mono",monospace;white-space:pre;dominant-baseline:central}}.b{{shape-rendering:crispEdges}}.b3{{fill-opacity:.8}}.b2{{fill-opacity:.55}}.b1{{fill-opacity:.35}}{fills}.f{{opacity:0;animation:{dur}s step-end infinite}}{css}@media (prefers-reduced-motion:reduce){{.f{{animation:none}}.s{{opacity:1}}}}</style>
'''
            + "\n".join(body)
            + "\n</svg>\n"
        )
        (Path(out) / f"{name}-{th}.svg").write_text(s)
    print(name, round(len(s) / 1024), "KB")
