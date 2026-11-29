# Handoff: Torrent Player 2.7.0 (111)

**Date:** 2026-11-28 (ship) / 2026-11-29 (desktop complete)  
**Version:** `2.7.0` · `versionCode` **111**  
**Release:** https://github.com/karmugilen/torrent-player/releases/tag/v2.7.0  
**Branch tip:** `karmugilen/rust-engine` (worktree: `settings-material-redesign`)  
**Release commit:** `5b35719` — *Release 2.7.0 (111)*  
**Post-release tip:** `e7cc096` (README) after `2085882` (Qt 6.8 CI fix)

Use this page to update the project wiki. Everything below is **done** unless marked **pending**.

---

## One-line summary

Shipped **2.7.0** for Android + all desktop platforms: Material Settings redesign, seeding defaults / unlimited upload, and a desktop touchpad scroll rewrite. GitHub release, F-Droid tag, Play closed-alpha upload, and full desktop assets are live.

---

## Completed — distribution

| Channel | Status | Notes |
| --- | --- | --- |
| **GitHub release `v2.7.0`** | Done | Latest; long notes + APK SHA-256 |
| **Android APK** | Done | F-Droid-reproducible, release-key, 16 KB pages |
| **Google Play (closed alpha)** | Done — **in review** | Bundle `111 (2.7.0)` uploaded; track **alpha**; awaiting Google review |
| **F-Droid** | Done (tag side) | Recipe **unchanged** → `checkupdates` picks `v2.7.0`; no fdroiddata MR |
| **Desktop Linux AppImage** | Done | `TorrentPlayer-2.7.0-linux-x86_64.AppImage` |
| **Desktop Arch package** | Done | `torrentplayer-2.7.0-1-x86_64.pkg.tar.zst` |
| **Desktop Windows** | Done | setup `.exe` + portable `.zip` |
| **Desktop macOS** | Done | arm64 + x64 `.dmg` |
| **Desktop checksums** | Done | `SHA256SUMS-desktop.txt` |
| **README What’s new** | Done | 2.7.0 + 2.6.0 (+ 2.5.x) documented; Features seeding/Settings refreshed |

### Release assets (complete set)

- `torrent-player-2.7.0.apk` (~26.4 MiB) — SHA-256 `896eaeb75f0c170f89e9fd4897d819f9f2caf373d3c26ec907a52a2deacce43b`
- `torrentplayer-2.7.0-1-x86_64.pkg.tar.zst`
- `TorrentPlayer-2.7.0-linux-x86_64.AppImage`
- `TorrentPlayer-2.7.0-windows-x64-setup.exe`
- `TorrentPlayer-2.7.0-windows-x64-portable.zip`
- `TorrentPlayer-2.7.0-macos-arm64.dmg`
- `TorrentPlayer-2.7.0-macos-x64.dmg`
- `SHA256SUMS-desktop.txt`

Play AAB (local artifact, not on GitHub):  
`artifacts/torrent-player-2.7.0.aab` — SHA-256 `06939aee21ae6138631d0293741df6c44a66b7b48acab4df39c61c770e7ba834`

---

## Completed — product work in this release

### Android Settings / UX
- Hub → subpages (system Settings style); Maintenance split into routine vs danger.
- Grouped cards: Playback, Appearance, Storage, Seeding.
- Home: Big / Small layout; clearer selected library cards (fill + border).
- Details: Delete near the player (theme colours, not error-red); tap video row to play.

### Seeding / upload policy (new installs)
- Default seed ratio **2×** (`seedRatioMilli` 2000), seed time **3 hours** (`seedTimeMinutes` 180).
- Options include **∞** ratio and **Forever** time.
- Wi‑Fi-only seeding defaults **off**.
- Upload while downloading stays on and is **unlimited**; seed upload speed cap UI removed (`uploadRateBytesSec` always 0 when seeding).

### Desktop (Linux / Windows / macOS)
- **Touchpad scroll rewrite** (`WheelScroll`): Wayland/Hyprland sparse `angleDelta` notches caused jump→freeze; 8 ms velocity integrator fills gaps and coasts after lift; notch→Chrome-sized step; `pixelScale` 1.6.
- Wired Help / Add / Delete / quit dialogs with the same scroller.
- Earlier tip pile also in 2.7.0: swarm map, library filters/sort, Settings alignment, PiP, piece/world map idle paint cuts, engine auto-restart, download-finished notifications, etc.
- **CI fix:** `LibraryProxy` uses `invalidateFilter()` on Qt &lt; 6.10 (`beginFilterChange` is 6.10+); unblocks Linux/Windows/macOS CI on Qt 6.8.3.

### Docs / ship hygiene
- Short Play/F-Droid notes: `fastlane/metadata/android/en-US/changelogs/111.txt` (419 chars).
- Long GitHub notes: `fastlane/metadata/android/en-US/changelogs/111.md`.
- README Features + What’s new updated for 2.6 / 2.7.

---

## Key commits (for wiki changelog)

| Commit | What |
| --- | --- |
| `e7cc096` | README: 2.7.0 / 2.6.0 What’s new + Features refresh |
| `2085882` | Desktop: `invalidateFilter` for Qt &lt; 6.10 (CI) |
| `5b35719` | **Release 2.7.0 (111)** |
| `01a08dc` | Merge desktop WheelScroll into Android tip |
| `8f214ef` | WheelScroll velocity integrator (notch gaps + coast) |
| `6e04936` | WheelScroll rewrite (drop broken custom coast handoff) |
| `a506f90` | Unlimited upload while DL; drop seed speed cap UI |
| `8fc78bd` | Settings groups + seeding 2× / 3h / ∞ / Wi‑Fi off |
| `3f8e88c` / `2c86cc3` | Settings hub + Delete theme colours (earlier on branch) |

---

## What 2.6.0 already shipped (context for wiki)

Keep in the version list; do not re-claim as new in 2.7.0:

- Home cards: **3 real keyframe pictures** (swipe / tap), fetched before full download.
- Direct Play **pauses when the player closes**.
- Player: subtitles render, seek off thin bar, buffer on small player, Fit → Best fit.
- Engine: video index + picture pieces survive restart; force-stop subtitle crash fixed.

---

## Pending / follow-ups (not blockers for “shipped”)

| Item | Owner / action |
| --- | --- |
| **Play Console review** | Wait for Google to approve closed alpha `111`; then promote to open testing / production when ready ([PLAY_STORE.md](PLAY_STORE.md)). |
| **F-Droid site listing** | Automatic via `checkupdates` on tag `v2.7.0`. May take until the next F-Droid cycle (often weekend). Watch [f-droid.org/packages/webtor.app](https://f-droid.org/packages/webtor.app/). |
| **AUR `torrentplayer-bin`** | Arch package is on the GitHub release; confirm AUR pkgbuild/version bump if the auto-updater did not run or needs a manual bump ([desktop/aur/README.md](../desktop/aur/README.md)). |
| **Human feel check (desktop scroll)** | User confirmed scroll “now works” before ship; optional re-check on AppImage / Arch package from the release. |
| **Local `/usr/bin/torrentplayer`** | Tip binary was installed as 2.7.0 during ship; prefer `pacman -U` the release `.pkg.tar.zst` for a package-matched install. |

---

## How we shipped (for operators)

1. Merged desktop scroll tip into Android tip branch (`settings-material-redesign`).
2. Wrote `111.txt` / `111.md` changelogs.
3. Ran `scripts/ship.sh 2.7.0` (tests → AAB → push `karmugilen/rust-engine` → F-Droid reproducible APK → GitHub release).
4. Transient GitHub upload SHA check flake; APK on release verified matching `896eae…`.
5. Play upload: `play-upload.py` → closed **alpha**, version **111 (2.7.0)**.
6. First `desktop.yml` failed (Qt 6.10 APIs on 6.8 CI) → fixed `libraryproxy.cpp` → re-ran `platforms=linux,windows,macos` → **success**.
7. README What’s new pushed.

Canonical docs: [DESKTOP_RELEASE.md](DESKTOP_RELEASE.md), [FDROID_SUBMISSION.md](FDROID_SUBMISSION.md), [PLAY_STORE.md](PLAY_STORE.md).

---

## Verify quickly

```bash
# Release + assets
gh release view v2.7.0 -R karmugilen/torrent-player

# APK hash
curl -fsSL -o /tmp/tp-2.7.0.apk \
  https://github.com/karmugilen/torrent-player/releases/download/v2.7.0/torrent-player-2.7.0.apk
sha256sum /tmp/tp-2.7.0.apk
# expect: 896eaeb75f0c170f89e9fd4897d819f9f2caf373d3c26ec907a52a2deacce43b

# Desktop CI
gh run list -R karmugilen/torrent-player --workflow desktop.yml -L 1
```

---

## Wiki blurb (paste-ready)

> **Torrent Player 2.7.0 (111)** is released on GitHub for Android and desktop (Linux AppImage + Arch package, Windows setup/portable, macOS arm64 + Intel). Android gets a Material Settings hub with grouped Playback / Appearance / Storage / Seeding, new-install seed defaults of 2× for 3 hours (∞ / Forever available), unlimited upload while downloading, and details/library polish. Desktop gets smooth touchpad scrolling on Wayland and the accumulated desktop tip (swarm map, filters, PiP, etc.). Google Play closed-alpha build 111 is uploaded and in review; F-Droid will pick up tag `v2.7.0` via checkupdates (recipe unchanged).

---

## Out of scope (not done in this ship)

- Desktop store listings beyond GitHub/AUR path.
- New engine protocol features beyond unlimited-seed markers already in tip.
- Production Play track promotion (alpha only).
- Changing the F-Droid recipe / opening an fdroiddata MR (not required).
