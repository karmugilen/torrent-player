#!/usr/bin/env python3
"""Draws the animated star chart shown in the README.

Run: python3 scripts/readme-graphics/stars.py OUTDIR
     python3 scripts/readme-graphics/stars.py OUTDIR --offline   (seed data only)

Writes stars-dark.svg, stars-light.svg, stars.svg and stars.json to OUTDIR. .github/workflows/readme-stats.yml
runs this after each new star and once a day, and publishes both with GitHub
Pages. It uses only the standard library; textpics.py turns the text into SVG.

GitHub gives star dates only to signed-in people, not to a workflow token, so the
history is kept here: stars-seed.json holds the days up to 24 December 2026, and
every run adds today's public total to the stars.json that was published before.
"""

import json
import os
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path

from textpics import Grid, big, save

PUBLISHED = "https://karmugilen.github.io/torrent-player/stars.json"
REPO = os.environ.get("GITHUB_REPOSITORY", "karmugilen/torrent-player")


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


def scale(total, rows):
    """The grid step and its height in whole rows, so the labels are evenly spaced.

    Picks the tallest chart with three to six grid lines (two when nothing else fits).
    """
    fits = []
    for step in (m * 10**e for e in range(9) for m in (1, 2, 2.5, 5)):
        if step % 1 == 0 and 2 <= total / step <= 6:
            if high := int(rows * step / total):
                fits.append((total / step >= 3, total / step * high, total / step, int(step), high))
    return max(fits)[3:]


def chart(out, days, downloads, now):
    """Draws the chart. It grows from left to right, then the total gets a glint."""
    D = sorted((datetime.fromisoformat(d).replace(tzinfo=timezone.utc), n) for d, n in days.items())
    total, art, DL = D[-1][1], big(str(D[-1][1])), f"{downloads:,}"
    months, m = [], D[0][0].replace(day=1)
    while m <= D[-1][0]:
        months.append(m)
        m = (m + timedelta(days=32)).replace(day=1)
    months = [m for m in months if m > D[0][0]][:: max(1, -(-len(months) // 9))]  # thinned out as the history grows

    def stars(f):
        g = Grid(88, 25)
        g.box(0, 0, 88, 25, "star history")
        g.art(4, 2, art, glint=f - 34 if f >= 34 else None)
        w = max(map(len, art))
        g.put(6 + w, 5, "star" if total == 1 else "stars", "i")
        g.put(6 + w, 6, "thank you for every one", "m")
        g.put(84 - len(DL), 5, DL, "i")
        g.put(84 - 19, 6, "downloads on GitHub", "m")
        n = 74
        most = max(n for _, n in D)
        grid, high = scale(max(most, 4), 11.5)
        span = max((D[-1][0] - D[0][0]).days, 1)
        for v in range(0, total + 1, grid):
            y = 21 - v // grid * high
            g.put(4, y, f"{v:>4}", "m")
            g.put(9, y, "·" * n, "d")
        for i in range(min(n, (f + 1) * 2)):
            d = D[0][0] + timedelta(days=span * i / (n - 1))
            # Half a row more, because a label sits in the middle of its row.
            v = round(([b for a, b in D if a <= d][-1] / grid * high + 0.5) * 8)
            for r in range(13):
                q = int(max(0, min(8, v - r * 8)))
                if q:
                    g.put(9 + i, 21 - r, " ▁▂▃▄▅▆▇█"[q], "g")
        for m in months:
            name = (m.strftime("%b %Y") if m.month == 1 else m.strftime("%b")).lower()
            g.put(min(8 + round((m - D[0][0]).days / span * n), 84 - len(name)), 22, name, "m")
        if f >= 37:
            g.put(9 + n - 1, 20 - int(total / grid * high + 0.5) - 1, "★", "p" if f % 6 < 3 else "o")
        return g

    label = f"{total:,} GitHub stars and {downloads:,} downloads, as of {now:%d %B %Y}"
    save(out, "stars", 88, 25, 100, 10, stars, label)


def main():
    out, now = Path(sys.argv[1]), datetime.now(timezone.utc)
    if "--offline" in sys.argv:
        days, downloads = json.loads(Path(__file__).with_name("stars-seed.json").read_text()), 0
    else:
        days, downloads = history(), downloads_total()
        days[f"{now:%Y-%m-%d}"] = fetch(f"https://api.github.com/repos/{REPO}")["stargazers_count"]
    out.mkdir(parents=True, exist_ok=True)
    (out / "stars.json").write_text(json.dumps(dict(sorted(days.items())), indent=0) + "\n")
    chart(out, days, downloads, now)
    # Older copies of the README ask for stars.svg: the dark one, on its own background.
    dark = (out / "stars-dark.svg").read_text()
    (out / "stars.svg").write_text(dark.replace("</defs>", '</defs><rect width="100%" height="100%" rx="12" fill="#0d1117"/>', 1))
    print(f"{days[max(days)]} stars, {downloads} downloads, {len(days)} days of history")


if __name__ == "__main__":
    main()
