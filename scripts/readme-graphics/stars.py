#!/usr/bin/env python3
"""Draws the animated star chart shown in the README.

Run: python3 scripts/readme-graphics/stars.py OUTDIR
     python3 scripts/readme-graphics/stars.py OUTDIR --offline   (seed data only)

Writes OUTDIR/stars.svg and OUTDIR/stars.json. .github/workflows/readme-stats.yml
runs this after each new star and once a day, and publishes both with GitHub
Pages. It uses only the standard library; the 8-bit look comes from nes.py.

GitHub gives star dates only to signed-in people, not to a workflow token, so the
history is kept here: stars-seed.json holds the days up to 24 December 2026, and
every run adds today's public total to the stars.json that was published before.
"""
import json
import os
import random
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path

import nes
from nes import BLACK, CYAN, EMPTY, GOLD, GREY, NAVY, RED, STAR, WHITE, YELLOW, text

PUBLISHED = "https://karmugilen.github.io/torrent-player/stars.json"
REPO = os.environ.get("GITHUB_REPOSITORY", "karmugilen/torrent-player")
W, H = 960, 540
LEFT, RIGHT, TOP, BOTTOM = 116, 900, 208, 452  # plot area


def fetch(url):
    headers = {"User-Agent": "readme-stats", "Cache-Control": "no-cache"}
    if url.startswith("https://api.github.com/") and os.environ.get("GH_TOKEN"):
        headers["Authorization"] = "Bearer " + os.environ["GH_TOKEN"]
    for attempt in range(4):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=30) as res:
                return json.load(res)
        except urllib.error.HTTPError as err:
            if err.code < 500 or attempt == 3:
                raise
        except OSError:
            if attempt == 3:
                raise
        time.sleep(5 * (attempt + 1))


def downloads_total():
    total, page = 0, 1
    while batch := fetch(f"https://api.github.com/repos/{REPO}/releases?per_page=100&page={page}"):
        total += sum(a["download_count"] for r in batch for a in r["assets"])
        page += 1
    return total


def history():
    """Star total at the end of each day, as {"2026-12-24": 91}."""
    days = json.loads(Path(__file__).with_name("stars-seed.json").read_text())
    try:
        days |= fetch(PUBLISHED)
    except urllib.error.HTTPError as err:
        # Only "not published yet" is fine. Anything else must stop the run,
        # or it would publish a history with days missing.
        if err.code != 404:
            raise
    return days


def nice_step(top):
    """A round grid step that gives three to five lines."""
    unit = 1
    while True:
        for m in (1, 2, 5):
            if top / (unit * m) <= 5:
                return unit * m
        unit *= 10


def chart(days, downloads, now):
    totals = sorted((datetime.fromisoformat(d).replace(tzinfo=timezone.utc), n) for d, n in days.items())
    total, start = totals[-1][1], totals[0][0]
    span = max((now - start).total_seconds(), 86400)
    step = nice_step(max(total, 4))
    top = max(max(n for _, n in totals) * 1.08, step)
    px = lambda t: LEFT + (RIGHT - LEFT) * (t - start).total_seconds() / span
    py = lambda v: BOTTOM - round((BOTTOM - TOP) * v / top / 4) * 4

    rnd = random.Random(3)
    b = [f'<rect width="{W}" height="{H}" fill="{NAVY}"/>']
    for _ in range(40):
        b.append(f'<rect class="star" style="animation-delay:-{rnd.uniform(0, 2.4):.1f}s" x="{rnd.randrange(0, W // 4) * 4}" y="{rnd.randrange(0, H // 4) * 4}" width="4" height="4" fill="{WHITE}"/>')
    b.append(nes.window(16, 16, W - 32, H - 32))

    big = f"{total:,}"
    b.append(text(big, 48, 56, 9, GOLD, shadow=RED))
    b.append(text("STAR" if total == 1 else "STARS", 48 + nes.width(big, 9) + 28, 100, 3, WHITE))
    b.append(text("THANK YOU FOR EVERY ONE.", 48, 152, 2, GREY))
    b.append(text(f"{downloads:,}", 912, 72, 5, CYAN, "end"))
    b.append(text("DOWNLOADS ON GITHUB", 912, 128, 2, GREY, "end"))

    for v in range(0, int(top) + 1, step):
        y = py(v)
        b.append(f'<path d="M{LEFT} {y}H{RIGHT}" stroke="{EMPTY}" stroke-width="4" stroke-dasharray="4 8"/>')
        b.append(text(f"{v:,}", LEFT - 12, y - 8, 2, GREY, "end"))
    # Month names; thinned out as the history grows.
    months, m = [], datetime(start.year, start.month, 1, tzinfo=timezone.utc)
    while m <= now:
        months.append(m)
        m = (m + timedelta(days=32)).replace(day=1)
    every = max(1, -(-len(months) // 8))
    for m in months[::-1][::every]:
        x = round(px(m) / 4) * 4
        if LEFT + 24 <= x <= RIGHT - 24:
            b.append(text(f"{m:%b}".upper(), x, BOTTOM + 16, 2, GREY, "middle"))

    # One column of blocks per stretch of time; they pop up from left to right.
    count = 32
    wide = (RIGHT - LEFT) / count
    b.append('<g class="loop">')
    for i in range(count):
        t = start + timedelta(seconds=span * (i + 1) / count)
        y = py([n for d, n in totals if d <= t][-1])
        x, last = LEFT + round(i * wide / 4) * 4, i == count - 1
        tall = max(BOTTOM - y, 4)
        blocks = "".join(f"M{x} {BOTTOM - k}h20v{-min(8, tall - k)}h-20z" for k in range(0, tall, 12))
        b.append(f'<g class="col" style="animation-delay:{i * .08:.2f}s"><path fill="{GOLD if last else RED}" d="{blocks}"/><rect x="{x}" y="{BOTTOM - tall}" width="20" height="4" fill="{YELLOW}"/></g>')
    b.append(f'<g class="col" style="animation-delay:{count * .08:.2f}s"><g class="tip">{nes.sprite(STAR, nes.HERO, RIGHT - 38, y - 56, 4)}</g></g></g>')

    label = f"{total:,} GitHub stars and {downloads:,} downloads, as of {now:%d %B %Y}"
    css = """.star{animation:star 2.4s step-end infinite}@keyframes star{0%{opacity:1}60%{opacity:.25}80%,100%{opacity:1}}
.col{animation:col 14s step-end infinite both}@keyframes col{0%{opacity:0}1%,82%{opacity:1}100%{opacity:0}}
.tip{animation:tip 1s step-end infinite}@keyframes tip{0%{transform:none}50%,100%{transform:translateY(-8px)}}"""
    return nes.svg(W, H, label, "\n".join(b), css)


def main():
    out, now = Path(sys.argv[1]), datetime.now(timezone.utc)
    if "--offline" in sys.argv:
        days, downloads = json.loads(Path(__file__).with_name("stars-seed.json").read_text()), 0
    else:
        days, downloads = history(), downloads_total()
        days[f"{now:%Y-%m-%d}"] = fetch(f"https://api.github.com/repos/{REPO}")["stargazers_count"]
    out.mkdir(parents=True, exist_ok=True)
    (out / "stars.json").write_text(json.dumps(dict(sorted(days.items())), indent=0) + "\n")
    (out / "stars.svg").write_text(chart(days, downloads, now))
    print(f"{days[max(days)]} stars, {downloads} downloads, {len(days)} days of history")


if __name__ == "__main__":
    main()
