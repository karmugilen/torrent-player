#!/usr/bin/env python3
"""Draws the animated star chart shown in the README.

Run: GH_TOKEN=... python3 scripts/readme-graphics/stars.py OUT.svg
     python3 scripts/readme-graphics/stars.py OUT.svg --data data.json

.github/workflows/readme-stats.yml runs this after each new star and once a day,
and publishes the result with GitHub Pages. It uses only the standard library;
letter shapes come from glyphs.json, which build.py writes ("build.py glyphs").
Only star dates are read, never who starred.
"""
import json
import os
import random
import sys
import time
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path

REPO = os.environ.get("GITHUB_REPOSITORY", "karmugilen/torrent-player")
GLYPHS = json.loads(Path(__file__).with_name("glyphs.json").read_text())
INK, MUTED, ROSE, AMBER, BASE, GRID = "#FFF7F0", "#AFA3C7", "#FF6F91", "#FFC68A", "#0D0819", "#2A1F42"
W, H = 960, 540
LEFT, RIGHT, TOP, BOTTOM = 84, 876, 196, 456  # plot area


def api(path):
    """Every item of a paged GitHub list."""
    items, page = [], 1
    while True:
        req = urllib.request.Request(
            f"https://api.github.com/repos/{REPO}/{path}?per_page=100&page={page}",
            headers={"Accept": "application/vnd.github.star+json", "User-Agent": "readme-stats"},
        )
        if os.environ.get("GH_TOKEN"):
            req.add_header("Authorization", "Bearer " + os.environ["GH_TOKEN"])
        for attempt in range(4):
            try:
                with urllib.request.urlopen(req, timeout=30) as res:
                    batch = json.load(res)
                break
            except OSError:
                if attempt == 3:
                    raise
                time.sleep(5 * (attempt + 1))
        items += batch
        if len(batch) < 100:
            return items
        page += 1


def text(s, x, y, size, fill=INK, weight="500", anchor="start", track=0.0):
    face, k = GLYPHS[weight], size / GLYPHS["upm"]
    advance = [face[c][0] * k + track for c in s]
    width = sum(advance) - track
    x -= {"start": 0, "middle": width / 2, "end": width}[anchor]
    out = []
    for c, step in zip(s, advance):
        if face[c][1]:
            out.append(f'<path transform="translate({x:.1f} {y}) scale({k:.5f} {-k:.5f})" d="{face[c][1]}"/>')
        x += step
    return f'<g fill="{fill}">{"".join(out)}</g>', width


def nice_step(top):
    """A round grid step that gives three to five lines."""
    unit = 1
    while True:
        for m in (1, 2, 5):
            if top / (unit * m) <= 5:
                return unit * m
        unit *= 10


def smooth(points):
    """A curve through every point that never dips (monotone cubic)."""
    n = len(points)
    slope = [(points[i + 1][1] - points[i][1]) / (points[i + 1][0] - points[i][0]) for i in range(n - 1)]
    tangent = [slope[0]] + [0 if a * b <= 0 else 2 * a * b / (a + b) for a, b in zip(slope, slope[1:])] + [slope[-1]]
    d = f"M{points[0][0]:.1f} {points[0][1]:.1f}"
    for i in range(n - 1):
        (x0, y0), (x1, y1) = points[i], points[i + 1]
        third = (x1 - x0) / 3
        d += f"C{x0 + third:.1f} {y0 + tangent[i] * third:.1f} {x1 - third:.1f} {y1 - tangent[i + 1] * third:.1f} {x1:.1f} {y1:.1f}"
    return d


def chart(dates, downloads, now):
    dates = sorted(dates)
    total = len(dates)
    start = dates[0] if dates else now - timedelta(days=1)
    span = max((now - start).total_seconds(), 86400)
    step = nice_step(max(total, 4))
    top = max(total * 1.08, step)
    px = lambda t: LEFT + (RIGHT - LEFT) * (t - start).total_seconds() / span
    py = lambda v: BOTTOM - (BOTTOM - TOP) * v / top

    # Enough samples to keep the shape, few enough to look calm.
    count = 26
    points = []
    for i in range(count + 1):
        t = start + timedelta(seconds=span * i / count)
        points.append((px(t), py(0 if i == 0 else sum(d <= t for d in dates))))
    line = smooth(points)
    ex, ey = points[-1]

    rnd = random.Random(3)
    b = [f'<rect width="{W}" height="{H}" fill="url(#night)"/>']
    for _ in range(38):
        b.append(f'<circle class="star" style="animation-delay:-{rnd.uniform(0, 3.4):.1f}s" cx="{rnd.randint(0, W)}" cy="{rnd.randint(6, 300)}" r="{rnd.choice((.8, 1.1, 1.6))}" fill="#FFF3D6"/>')

    big, width = text(f"{total:,}", 58, 122, 92, "url(#title)", "700", track=-3.4)
    b += [big, text("star" if total == 1 else "stars", 58 + width + 16, 122, 34, INK, "700", track=-0.8)[0]]
    b.append(text("Thank you for every one.", 62, 160, 22, MUTED)[0])
    b.append(text(f"{downloads:,}", 902, 100, 46, INK, "700", "end", -1.4)[0])
    b.append(text("downloads on GitHub", 902, 134, 20, MUTED, anchor="end")[0])

    for v in range(0, int(top) + 1, step):
        y = py(v)
        b.append(f'<path d="M{LEFT} {y:.1f}H{RIGHT}" stroke="{GRID}" stroke-width="1.5"/>')
        b.append(text(f"{v:,}", LEFT - 14, round(y + 6, 1), 17, MUTED, anchor="end")[0])
    # Month names; thinned out as the history grows.
    months, m = [], datetime(start.year, start.month, 1, tzinfo=timezone.utc)
    while m <= now:
        months.append(m)
        m = (m + timedelta(days=32)).replace(day=1)
    every = max(1, -(-len(months) // 8))
    for m in months[::-1][::every]:
        x = px(m)
        if LEFT + 24 <= x <= RIGHT - 16:
            label = m.strftime("%b %Y") if every > 1 or m.month == 1 else m.strftime("%B")
            b.append(text(label, x, BOTTOM + 34, 18, MUTED, anchor="middle")[0])

    b.append(f'<g class="loop"><g clip-path="url(#reveal)"><path d="{line}V{BOTTOM}H{LEFT}Z" fill="url(#dusk)"/>')
    b.append(f'<path d="{line}" fill="none" stroke="{ROSE}" stroke-opacity=".28" stroke-width="14" stroke-linecap="round"/>')
    b.append(f'<path d="{line}" fill="none" stroke="url(#warm)" stroke-width="5" stroke-linecap="round"/></g>')
    # The newest star is a small sun.
    tip = "M0 -13L3.8 -4.6L13 -3.6L6.2 2.6L8.1 11.6L0 7L-8.1 11.6L-6.2 2.6L-13 -3.6L-3.8 -4.6Z"
    b.append(
        f'<g transform="translate({ex:.1f} {ey:.1f})"><g class="tip"><circle class="halo" r="58" fill="url(#halo)"/><circle r="21" fill="url(#sun)"/>'
        f'<path d="{tip}" fill="{ROSE}" stroke="{ROSE}" stroke-width="2" stroke-linejoin="round"/></g></g></g>'
    )
    for _ in range(7):
        t = rnd.uniform(9, 15)
        b.append(
            f'<g transform="translate({rnd.uniform(250, 1300):.0f} -20) scale({rnd.uniform(.55, 1.05):.2f})"><path class="petal" style="animation-duration:{t:.1f}s;animation-delay:-{rnd.uniform(0, t):.1f}s" '
            f'd="M0 0C7 -10 18 -7 18 2C14 1 14 4 17 6C10 13 1 9 0 0Z" fill="{rnd.choice(("#FFC2D4", "#FF9DBB", "#FFE0E8"))}"/></g>'
        )
    label = f"{total:,} GitHub stars and {downloads:,} downloads, as of {now:%d %B %Y}"
    body = "\n".join(b)
    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" role="img" aria-label="{label}">
<title>{label}</title>
<defs>
<linearGradient id="night" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#1D1038"/><stop offset="1" stop-color="{BASE}"/></linearGradient>
<linearGradient id="title" x1="0" y1="1" x2="0" y2="0" gradientUnits="objectBoundingBox"><stop offset="0" stop-color="{INK}"/><stop offset="1" stop-color="#FFB59A"/></linearGradient>
<linearGradient id="dusk" gradientUnits="userSpaceOnUse" x1="0" y1="{TOP}" x2="0" y2="{BOTTOM}"><stop offset="0" stop-color="#FF9F78" stop-opacity=".8"/><stop offset=".4" stop-color="#DE5C7E" stop-opacity=".55"/><stop offset="1" stop-color="#5A2766" stop-opacity=".12"/></linearGradient>
<linearGradient id="warm" gradientUnits="userSpaceOnUse" x1="{LEFT}" y1="0" x2="{RIGHT}" y2="0"><stop offset="0" stop-color="#8C5BA8"/><stop offset=".45" stop-color="{ROSE}"/><stop offset="1" stop-color="{AMBER}"/></linearGradient>
<linearGradient id="sun" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFF3CF"/><stop offset="1" stop-color="#FFC07E"/></linearGradient>
<radialGradient id="halo"><stop offset=".3" stop-color="{AMBER}" stop-opacity=".65"/><stop offset="1" stop-color="{ROSE}" stop-opacity="0"/></radialGradient>
<clipPath id="card"><rect width="{W}" height="{H}" rx="24"/></clipPath>
<clipPath id="reveal"><rect class="wipe" x="{LEFT - 10}" y="0" width="{RIGHT - LEFT + 20}" height="{H}"/></clipPath>
</defs>
<style>
.star{{animation:twinkle 3.4s ease-in-out infinite}}@keyframes twinkle{{0%,100%{{opacity:.2}}50%{{opacity:.9}}}}
.wipe{{transform-origin:{LEFT}px 0;animation:wipe 14s cubic-bezier(.4,0,.3,1) infinite}}@keyframes wipe{{0%{{transform:scaleX(0)}}26%,100%{{transform:scaleX(1)}}}}
.tip{{animation:tip 14s cubic-bezier(.2,1.6,.4,1) infinite}}@keyframes tip{{0%,20%{{transform:scale(0);opacity:0}}26%,100%{{transform:scale(1);opacity:1}}}}
.halo{{animation:halo 2.6s ease-in-out infinite}}@keyframes halo{{0%,100%{{transform:scale(.8);opacity:.7}}50%{{transform:scale(1.15);opacity:1}}}}
.loop{{animation:loop 14s linear infinite}}@keyframes loop{{0%,96%{{opacity:1}}99.5%,100%{{opacity:0}}}}
.petal{{opacity:0;animation:petal linear infinite}}@keyframes petal{{0%{{transform:translate(0,0) rotate(0);opacity:0}}10%,75%{{opacity:.75}}100%{{transform:translate(-420px,520px) rotate(560deg);opacity:0}}}}
@media (prefers-reduced-motion:reduce){{*{{animation:none!important}}}}
</style>
<g clip-path="url(#card)">
{body}
</g>
</svg>
"""


def main():
    out = Path(sys.argv[1])
    if "--data" in sys.argv:
        data = json.loads(Path(sys.argv[sys.argv.index("--data") + 1]).read_text())
        stars, downloads = data["stars"], data["downloads"]
    else:
        stars = [s["starred_at"] for s in api("stargazers")]
        downloads = sum(a["download_count"] for r in api("releases") for a in r["assets"])
    dates = [datetime.fromisoformat(s.replace("Z", "+00:00")) for s in stars]
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(chart(dates, downloads, datetime.now(timezone.utc)))
    print(f"{out}: {len(dates)} stars, {downloads} downloads")


if __name__ == "__main__":
    main()
