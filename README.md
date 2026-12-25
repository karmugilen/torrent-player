<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/readme/hero-dark.svg" />
    <img src="docs/images/readme/hero-light.svg" alt="Torrent Player. Press play. It’s already streaming." />
  </picture>
</p>

<p align="center">
  <picture>
    <source media="(prefers-reduced-motion: reduce)" srcset="docs/images/readme/night.png" />
    <img src="docs/images/readme/night.gif" width="100%" alt="A night sea drawn in dots. The moon is a play button, and the horizon fills up like a seek bar." />
  </picture>
</p>

<p align="center">
  Stream and download torrents on your phone, tablet, TV or computer.<br>
  Free. Open source. No ads.
</p>

<p align="center">
  <a href="https://f-droid.org/packages/webtor.app/"><img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" height="60" alt="Get it on F-Droid"></a>
  <a href="https://github.com/karmugilen/torrent-player/releases/latest"><img src="https://raw.githubusercontent.com/Kunzisoft/Github-badge/main/get-it-on-github.png" height="60" alt="Get it on GitHub"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/karmugilen/torrent-player"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" height="60" alt="Get it on Obtainium"></a>
</p>

<p align="center">
  <a href="https://github.com/karmugilen/torrent-player/releases"><img src="https://img.shields.io/github/v/release/karmugilen/torrent-player?style=flat-square&labelColor=181717&color=181717" alt="Latest release"></a>
  <a href="https://github.com/karmugilen/torrent-player/releases"><img src="https://img.shields.io/github/downloads/karmugilen/torrent-player/total?style=flat-square&labelColor=181717&color=181717" alt="Downloads"></a>
  <a href="https://github.com/karmugilen/torrent-player/stargazers"><img src="https://img.shields.io/github/stars/karmugilen/torrent-player?style=flat-square&labelColor=181717&color=181717" alt="GitHub stars"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT%20%2B%20MPL--2.0-181717?style=flat-square&labelColor=181717" alt="License: MIT, engine MPL-2.0"></a>
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#installation">Install</a> ·
  <a href="#quick-start">Quick start</a> ·
  <a href="#how-it-compares">How it compares</a> ·
  <a href="#faq">FAQ</a> ·
  <a href="#building-from-source">Build</a>
</p>

<p align="center">
  <picture>
    <source media="(prefers-reduced-motion: reduce)" srcset="docs/images/readme/tour.png" />
    <img src="docs/images/readme/tour.gif" width="100%" alt="Tour of the app: your library, adding a magnet, watching while it downloads, the live swarm and playback settings" />
  </picture>
</p>
<p align="center">
  <sub>Real app screens, shown with open films by the Blender Foundation (&copy; Blender Foundation, CC BY). Peer IP addresses are hidden.</sub>
</p>

---

## Why Torrent Player

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/readme/specs-dark.svg" />
    <img src="docs/images/readme/specs-light.svg" width="100%" alt="Zero ads and zero tracking. RAM cache up to 1 GiB. BitTorrent v1 and v2. Playback speed from 0.25 to 4 times." />
  </picture>
</p>

- **Watch right away.** Open a magnet and play it while it downloads, in the built-in player or in VLC, mpv, Just Player or any other video player.
- **Keep your storage free.** Direct Play streams from a bounded RAM cache, with only a small verified startup cache on disk.
- **Reach more peers.** BitTorrent 2.0, WebTorrent peers, DHT, PEX, LSD and hole punching over IPv4 and IPv6, in one native Rust engine.
- **Use it anywhere.** Phones, tablets and Android TV / Google TV, plus Linux, Windows and Mac computers, on x64 and ARM.
- **Stay private.** No ads, no accounts, no telemetry.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/readme/seek-dark.svg" />
    <img src="docs/images/readme/seek-light.svg" width="100%" alt="Seek bar animation: when you jump, requests for the old spot stop and the new spot is fetched first, then what comes next" />
  </picture>
</p>

---

## Features

<table>
  <tr>
    <td width="33%" align="center"><img src="docs/images/readme/add.gif" width="100%" alt="Adding a magnet: preview, file list, then Download or Direct Play" /></td>
    <td width="33%" align="center"><img src="docs/images/readme/swarm.gif" width="100%" alt="Swarm map of peer countries, hole punching counts and the piece grid" /></td>
    <td width="33%" align="center"><img src="docs/images/readme/peers.gif" width="100%" alt="Connected peers grouped by protocol, with client and country" /></td>
  </tr>
  <tr>
    <td align="center" valign="top"><strong>Only what you want.</strong><br><sub>Preview a magnet, tick files or episodes, then save or watch.</sub></td>
    <td align="center" valign="top"><strong>The swarm, live.</strong><br><sub>Offline world map and a live grid of every piece.</sub></td>
    <td align="center" valign="top"><strong>Every peer.</strong><br><sub>Client, country and transfer for each connection.</sub></td>
  </tr>
</table>

### On your computer

<p align="center">
  <img src="docs/images/readme/desktop-library.png" width="100%" alt="The desktop app on Linux: Continue watching, and downloads as cards with pictures" />
</p>
<p align="center">
  <img src="docs/images/readme/desktop-player.png" width="100%" alt="The desktop app on Linux playing Sintel above its file list" />
</p>
<p align="center"><sub>Torrent Player on Linux. The design is the same on Windows and Mac.</sub></p>

- **Continue watching:** pick up any video where you stopped.
- **Small or full player:** watch above the file list, then expand, go full screen or use picture-in-picture.
- **The same Rust engine and mpv player** as on Android, with hardware decoding.
- **Keyboard friendly:** press `?` in the app for all shortcuts.

Open a section for the full list.

<details>
<summary><strong>Adding torrents</strong></summary>

- Paste a magnet, open a `.torrent` file, share one from another app, or open an `http(s)` link ending in `.torrent`.
- Links are fetched in the background (up to 8 MiB). Plain `http://` links are retried over HTTPS on the same host.
- Choose exactly which files, episodes or extras to download from multi-file torrents.
- Adding a torrent that is already in your library opens that entry instead of creating a duplicate.

</details>

<details>
<summary><strong>Playing</strong></summary>

- **Built-in video player** (since 2.4.4), included in the app:
  - **Seek bar** shows what the player has buffered, with download progress as a number below it. Dragging fetches the new spot from the torrent first, and the pop-up says if it still has to buffer.
  - **Gestures:** swipe left for brightness and right for volume, swipe sideways to seek, double tap to skip, hold for 2x and slide to pick 0.25x–4x.
  - **Top bar:** audio and subtitle tracks, aspect ratio (Fit, Crop, Stretch, 16:9, 4:3), rotation lock, next episode, and downloaded % · peers · speed under the title.
  - **Play on TV:** sends the video to a DLNA TV on the same Wi-Fi, if the TV supports the format.
  - **Also:** playback speed, sleep timer, touch lock, and subtitle size, position and delay.
  - **Picture-in-picture**, library previews from frames you watched, and automatic bookmark saves every 20 seconds (10 seconds in PiP).
  - **Audio focus & media controls:** pauses automatically on calls or unplugged headphones/Bluetooth, responds to headset and lock-screen controls, and matches the display refresh rate seamlessly on Android 11+.
  - A new video waits until its length is known before it starts, so the end time always shows.
  - Built from source on mpv and FFmpeg as LGPL libraries; versions and licenses in [NOTICE.md](NOTICE.md).
- **Or your own player:** choose on the first play, change any time in Settings → Playback → *Video player*.
- **Stream while downloading** to any Android video player, or play finished files at any time.
- **Continue watching:** every episode keeps its position.
- **Play next:** when one video ends the next selected one starts, and its opening is fetched in advance.
- **Playlists and subtitles:** episode lists and matching subtitle files are passed to players that support them.
- **Focus on what you watch:** while a player is open, requests go to that file first.
- **Two delivery modes:** *Stream* (default, fastest seeking) or *File proxy* for players that cannot open a stream.

</details>

<details>
<summary><strong>Downloading and storage</strong></summary>

- Save to `Downloads/Webtor` or any folder you choose, including an SD card. Free space is shown for that volume.
- Pick Download or Direct Play as the default, and choose either one when adding a torrent.
- RAM cache is set automatically (64–512 MiB, based on available memory) or by hand from 16 MiB to 1 GiB.
- Peer connection limit from 8 to 500 (default 55).
- **No library mode** (Settings) to keep no saved history, tombstones, or per-torrent track preferences on disk, plus **JSON export/import** for settings and library magnet links.
- No “All files access” permission is needed.

</details>

<details>
<summary><strong>Sharing back</strong></summary>

- Completed downloads seed by default until a share ratio of **2×** or **3 hours** (new installs). **∞** ratio and **Forever** time are available. Upload while downloading is unlimited; Seeding runs on Wi‑Fi only by default (Ethernet counts as Wi‑Fi). Change any of this in Settings → Seeding.
- While you watch, Direct Play uploads to other peers in the swarm, so clients that reward uploaders send to you sooner.

</details>

<details>
<summary><strong>Battery and background</strong></summary>

- A quiet foreground notification keeps transfers alive and offers **Stop**. During Direct Play it is shown at minimum importance, with no status bar icon.
- Direct Play stops on its own after the player has been closed for a time you set.
- Optional pause on low battery, and a choice of any network, Wi-Fi or unmetered only.
- Background work is sized to your CPU, and the UI updates from engine events instead of polling.

</details>

<details>
<summary><strong>Swarm insight</strong></summary>

- A live world map of approximate peer countries, using a bundled offline DB-IP database (no lookups leave the phone).
- A piece heat grid and a device → protocol → peer diagram.
- Per-torrent counts of BitTorrent v1 and v2 peers, hole-punched peers and BEP 55 activity.

</details>

<details>
<summary><strong>Look and feel</strong></summary>

- Works on phones, tablets (split-screen player) and Android TV / Google TV (Leanback launcher, D-pad navigation, overscan-safe layout).
- Material You colors from your wallpaper on Android 12+, light or dark mode, and four themes: Aero, Antiquity, Retro and Wada.
- Settings uses a **hub → subpages** layout with grouped cards for Playback, Appearance, Storage, Seeding, and Maintenance.

</details>

---

## Installation

### Android and Android TV

| Get it from | Good to know |
| --- | --- |
| [F-Droid](https://f-droid.org/packages/webtor.app/) | Rebuilt from source by F-Droid. New versions can arrive later than on GitHub. |
| [GitHub](https://github.com/karmugilen/torrent-player/releases/latest) | Newest version first. |
| [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/karmugilen/torrent-player) | Automatic updates from GitHub. |

F-Droid and GitHub builds are signed with the same key, so either one updates the other in place. Requires Android 8.0 or newer.

**Which GitHub APK?** If unsure, take `universal`.

| File | For |
| --- | --- |
| `torrent-player-<version>-universal.apk` | Any ARM phone or TV |
| `torrent-player-<version>.apk` | 64-bit (`arm64-v8a`), a smaller download for modern devices |
| `torrent-player-<version>-armeabi-v7a.apk` | 32-bit (`armeabi-v7a`), for older Android 8/9 TV boxes and phones |

### Linux, Windows and Mac

| System | Works on | File |
| --- | --- | --- |
| Linux | x64 | `linux-x86_64.AppImage`, or `.pkg.tar.zst` for Arch |
| Linux | ARM64 (glibc 2.39 or newer) | `linux-aarch64.AppImage` |
| Windows 10 and 11 | x64 | `windows-x64-setup.exe`, or the portable zip |
| Windows 11 | ARM64 | `windows-arm64-setup.exe`, or the portable zip |
| Mac | Apple chip (M1 or newer), macOS 15 or newer | `macos-arm64.dmg` |

**Linux and Mac**, in a terminal:

```sh
curl -fsSL https://raw.githubusercontent.com/karmugilen/torrent-player/karmugilen/rust-engine/scripts/install/install.sh | sh
```

On Arch Linux this installs the package with `pacman -U`. On other Linux systems it installs the AppImage as `~/.local/bin/torrentplayer` with a desktop entry. To uninstall, run the same script with `--uninstall`.

**Windows**, in PowerShell:

```powershell
irm https://raw.githubusercontent.com/karmugilen/torrent-player/karmugilen/rust-engine/scripts/install/install.ps1 | iex
```

This runs the per-user installer silently.

All files are on the [releases page](https://github.com/karmugilen/torrent-player/releases/latest), with checksums in `SHA256SUMS-desktop.txt`. The apps are not signed, so Windows and macOS warn the first time: see [how to open them](docs/DESKTOP_RELEASE.md#first-run-of-the-unsigned-apps). To build the desktop app yourself, see [`desktop/README.md`](desktop/README.md).

---

## Quick start

1. **Add a torrent.** Paste a magnet or link, tap **Open file**, or share a `.torrent` into the app.
2. **Pick files.** Torrent Player loads the file list; tick the files you want. Magnets can be saved before the list arrives.
3. **Choose how to get it.** **Download** saves the files; **Direct Play** streams from RAM.
4. **Press Play.** The first time, pick the built-in player or your own app. Selected subtitle files go along with the video.
5. **Manage it later.** Downloads stay in the library across restarts. **Pause** keeps the files and drops connections; **Delete** asks whether to remove the files too.

---

## How it compares

Torrent Player next to [LibreTorrent](https://github.com/proninyaroslav/libretorrent), [Transmission for Android](https://github.com/AndreyPavlenko/transmissionbtc), [Transdroid](https://github.com/erickok/transdroid), [TorrServe](https://github.com/YouROK/TorrServe) and [Gopeed](https://github.com/GopeedLab/gopeed). Each app was checked against its own code or documentation (November 2026; TorrServe and Gopeed in December 2026). The tables compare the Android apps.

<details>
<summary><strong>Features</strong></summary>

✅ supported &nbsp;·&nbsp; ❌ not supported

| Feature | Torrent Player | LibreTorrent | Transmission | Transdroid | TorrServe | Gopeed |
| --- | :---: | :---: | :---: | :---: | :---: | :---: |
| Runs the swarm on the phone | ✅ | ✅ | ✅ | ❌ | ✅ | ✅ |
| Magnets and `.torrent` files | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Selective file download | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Stream to a player while downloading | ✅ | ✅ | ✅ | ❌ | ✅ | ❌ |
| Built-in video player | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ |
| Seek-first for external players | ✅ | ❌ | ❌ | ❌ | ✅ | ❌ |
| Direct Play (RAM + small disk cache) | ✅ | ❌ | ❌ | ❌ | ✅ | ❌ |
| Continue watching | ✅ | ❌ | ❌ | ❌ | ✅ | ❌ |
| Play next with prefetch | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ |
| Episode playlist + subtitles | ✅ | ❌ | ❌ | ❌ | ✅ | ❌ |
| Offline peer world map | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ |
| Piece heat grid and peer diagram | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ |
| Seeding limits (ratio / time) | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| BitTorrent 2.0 | ✅ | ✅ | ❌ | ❌ | ❌ | ✅ |
| Native Rust engine | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ |
| Create torrents | ❌ | ✅ | ❌ | ❌ | ❌ | ❌ |
| RSS / auto-download | ❌ | ✅ | ❌ | ✅ | ❌ | ❌ |
| Download scheduling | ❌ | ✅ | ❌ | ❌ | ❌ | ❌ |
| IP filtering | ❌ | ✅ | ❌ | ❌ | ✅ | ❌ |
| Tracker / peer proxy | ❌ | ✅ | ✅ | ❌ | ❌ | ✅ |
| Android TV | ✅ | ✅ | ✅ | ✅ | ✅ | ❌ |
| Cast / DLNA / UPnP media server | ✅ | ❌ | ✅ | ❌ | ✅ | ❌ |
| 35+ UI languages | ❌ | ✅ | ❌ | ❌ | ❌ | ❌ |
| Remote control of a PC/NAS client | ❌ | ❌ | ❌ | ✅ | ✅ | ❌ |
| On f-droid.org | ✅ | ✅ | ❌ | ✅ | ✅ | ❌ |
| No ads, no telemetry | ✅ | ✅ | ✅ | ✅ | F-Droid version | ❌ |
| GitHub and F-Droid share a signing key | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ |

</details>

<details>
<summary><strong>Protocols</strong></summary>

| Protocol | Torrent Player | LibreTorrent | Transmission | Transdroid | TorrServe | Gopeed |
| --- | :---: | :---: | :---: | :---: | :---: | :---: |
| HTTP(S) and UDP trackers | ✅ | ✅ | ✅ | ❌ | ✅ | ✅ |
| WebSocket trackers (WebTorrent) | ✅ | ✅ | ❌ | ❌ | ❌ | ✅ |
| DHT | ✅ | ✅ | ✅ | ❌ | ✅ | ✅ |
| PEX (peer exchange) | ✅ | ✅ | ✅ | ❌ | ✅ | ✅ |
| LSD (same Wi-Fi) | ✅ | ✅ | ✅ | ❌ | ✅ | ❌ |
| Cached public tracker list | ✅ | ❌ | ❌ | ❌ | ✅ | ✅ |
| TCP and uTP | ✅ | ✅ | ✅ | ❌ | ✅ | ✅ |
| WebRTC | ✅ | ✅ | ❌ | ❌ | ❌ | ✅ |
| Web seeds (`url-list`) | ✅ | ✅ | ✅ | ❌ | ❌ | ✅ |
| Encryption (MSE/PE) | ✅ | ✅ | ✅ | ❌ | ✅ | ✅ |
| Extension protocol and Fast extension | ✅ | ✅ | ✅ | ❌ | ✅ | ✅ |
| UPnP / NAT-PMP port mapping | ✅ | ✅ | ✅ | ❌ | ✅ | ✅ |
| Hole punching (BEP 55) | ✅ | ✅ | ❌ | ❌ | ❌ | ✅ |

</details>

**Notes**
- Transdroid is a remote control for a client on a PC or NAS and has no torrent engine of its own, so it has no protocol support of its own.
- Transmission for Android is distributed through IzzyOnDroid and GitHub, not f-droid.org.
- TorrServe streams the file you pick to another player and keeps it in a cache, not as a saved download. It downloads its engine, [TorrServer](https://github.com/YouROK/TorrServer), on first use, or connects to one on another device. TorrServer has a proxy option, but the Android app has no setting for it. Continue watching works with the players that report their position. The GitHub version includes Firebase analytics and a promo banner; the F-Droid version has both removed.
- Gopeed is a general download manager that also handles HTTP, FTP, HLS and ed2k, on phones and computers. It opens a file once the download is complete. Its proxy covers HTTP trackers. Its release builds are set up to send anonymous usage statistics, with a switch in settings.
- LibreTorrent, Gopeed and TorrServe (on its web page) also show pieces, in a simpler view.
- *Seek-first* means the swarm fetches the new playhead before anything else. Torrent Player also moves late blocks to faster peers. Plain sequential download is not the same.
- *Seeding limits*: Torrent Player stops seeding by ratio, time or speed. For LibreTorrent, Transdroid and TorrServe the row means speed and related controls.

---

## Under the hood

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/readme/engine-dark.svg" />
    <img src="docs/images/readme/engine-light.svg" width="100%" alt="The swarm feeds the Rust engine, which streams to your player and writes to storage or RAM. The Android app controls the engine over JNI." />
  </picture>
</p>

<details>
<summary><strong>How the app, engine and releases work</strong></summary>

**Android app** (`android/app`, `android/core`)
- Owns the foreground service, notifications, player intents, library and folder storage.
- Talks to the engine in-process over JNI. `.torrent` files are passed as raw bytes; there is no local control server.

**Engine** (`engine-rs`)
- A pure Rust shared library, and the only engine the app ships since 2.4.0.
- Playback scheduling serves the playhead first (about 2 MiB), then readahead (about 24 MiB), lookbehind, and rarest-first in the background.
- Seeks cancel stale requests, hedge stuck playhead blocks to other peers and yield slow peers.
- On BitTorrent 2.0 torrents, 16 KiB leaf hashes let seek data be verified before its whole piece arrives.
- Hole punching runs over uTP on IPv4 and IPv6. Symmetric NATs and carrier-grade NAT (common on mobile data) can still block it.
- Videos reach players through a loopback HTTP stream or, in File proxy mode, a read-only content URI over verified data.

**Reproducible releases**
- Every published APK is built inside F-Droid’s own build image by `scripts/fdroid-release.sh`, signed, and checked with F-Droid’s `verify_apks`.
- F-Droid rebuilds the same tag and publishes only when its build matches the GitHub APK byte for byte (see [`webtor.app.yml`](webtor.app.yml)).

- Package `webtor.app`, targeting Android 16 (API 36) with 16 KB page support on 64-bit.

</details>

More detail: [Direct Play](docs/DIRECT_PLAY.md) · [Signing](docs/SIGNING.md) · [F-Droid submission](docs/FDROID_SUBMISSION.md) · [Privacy](PRIVACY.md)

---

## Building from source

**You need**
- Linux and Git
- Rust **1.99.1** via rustup, with target `aarch64-linux-android` (and optionally `armv7-linux-androideabi` for 32-bit ARM builds) and `~/.cargo/bin` on `PATH`
- Android SDK (platforms 34 and 36, build-tools 34+) and NDK **28.2.13676358**
- Java 21
- For the built-in player: meson, ninja, pkg-config, autoconf, automake and libtool

**Debug build**

```bash
cd android
JAVA_HOME=/usr/lib/jvm/java-21-openjdk \
  ANDROID_HOME=$HOME/Android/Sdk \
  ANDROID_NDK_HOME=$HOME/Android/Sdk/ndk/28.2.13676358 \
  ./gradlew :app:assembleDebug --no-daemon
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Gradle builds the Rust engine (`engine-rs/build-android.sh`) and the player libraries (`android/mpv/build.sh`, about 3 minutes the first time; it clones mpv, FFmpeg and their dependencies at pinned tags) and packages them for you. Pass `-Pwebtor.abis=armeabi-v7a` or `-Pwebtor.abis=arm64-v8a,armeabi-v7a` to build 32-bit ARM or universal APKs. No Go, Node.js or JavaScript toolchain is needed.

**Tests**

```bash
cd android && ./gradlew :app:testDebugUnitTest :core:test --no-daemon -x buildRustEngine
cd engine-rs && cargo test --workspace
```

**Release builds:** a local `assembleRelease` is fine for testing on your own phone. Published GitHub and F-Droid builds must come from `scripts/fdroid-release.sh` so they match F-Droid’s rebuild.

---

## FAQ

<details>
<summary><strong>Which video players work?</strong></summary>

The built-in player works out of the box. Any player that opens Android video links works too: VLC, mpv, Just Player and Nova Player all do, and players that accept playlists, subtitles and resume positions get those too. If a player cannot open the stream, switch Settings → Playback → *How players get the video* to **File proxy**.
</details>

<details>
<summary><strong>Does it use mobile data?</strong></summary>

Downloads run on any network by default; you can limit them to Wi-Fi or unmetered networks in Settings → Network. Seeding finished downloads is Wi-Fi only by default.
</details>

<details>
<summary><strong>Will Direct Play fill up my storage?</strong></summary>

No. Direct Play keeps video in a bounded RAM cache and saves only a small verified startup cache on disk, so you can watch large files on a nearly full phone.
</details>

<details>
<summary><strong>Why do transfers stop in the background after a while?</strong></summary>

Recent Android versions allow apps about 6 hours a day of background data transfer. Torrent Player shows a notification when that happens; opening the app continues the transfers.
</details>

<details>
<summary><strong>Does it collect any data?</strong></summary>

No. There are no ads, accounts, analytics or crash reporters. Peer country lookup uses an offline database inside the app. See the [privacy policy](PRIVACY.md).
</details>

<details>
<summary><strong>Which devices are supported?</strong></summary>

Phones, tablets and Android TV / Google TV devices on Android 8.0 or newer with either a 64-bit (`arm64-v8a`) or 32-bit (`armeabi-v7a`) ARM processor — covering modern phones as well as older Android 8/9 TV boxes. No root needed. Computers: Linux and Windows 10 or newer (x64 and ARM64), and Macs with an Apple chip (M1 or newer) on macOS 15 or newer.
</details>

<details>
<summary><strong>Is it legal?</strong></summary>

BitTorrent is a legal technology used to share Linux distributions, open films, games and datasets. What you download is your responsibility; use Torrent Player only with content you have the right to share.
</details>

---

## Contributing

- **Found a bug or want a feature?** [Open an issue](https://github.com/karmugilen/torrent-player/issues/new). Include your Android version, phone model and, if possible, the magnet of a legal test torrent.
- **Pull requests are welcome.** Run the tests in [Building from source](#building-from-source) first.
- **Like the app?** Star the repo and tell a friend. It helps more people find a private, open source way to stream torrents.

---

## What’s new

Full notes are on [GitHub Releases](https://github.com/karmugilen/torrent-player/releases).

- **2.8.5**: Play on a DLNA TV, speed button, sleep timer, touch lock and subtitle size, position and delay; picture-in-picture size fix; faster previews; dotted world map. Desktop: new design, plus Linux ARM64, Windows ARM64 and Apple silicon Mac builds.
- **2.8.4**: Full 32-bit ARM (`armeabi-v7a`) support for older Android 8/9 TV boxes and devices (NEON-accelerated built-in player + 64-bit file offsets for >2 GB torrents), plus `universal` and `armeabi-v7a` GitHub APKs and dual-ABI Google Play bundles.
- **2.8.3**: Non-blocking player teardown, audio focus / headphone unplug / Bluetooth & lock-screen MediaSession controls, seamless refresh-rate matching (Android 11+), automatic 20-second bookmark saves, No library mode, JSON settings & magnet backup, Thai torrent/file name decoding, and lower battery use.
- **2.8.2**: Re-release of 2.8.1 for F-Droid reproducible build verification.

<details>
<summary><strong>Older versions</strong></summary>

- **2.8.1**: Thai subtitles in the built-in player (bundled Roboto + Noto Sans Thai font, ASS Thai fonts, Windows-874 / TIS-620 conversion). Thanks to attajak.
- **2.8.0**: Android TV / Google TV (Leanback, D-pad, overscan-safe layout), tablet split-screen player, optional Tracker DNS, Wi-Fi-only seeding on by default.
- **2.7.0**: Settings hub → subpages with grouped Playback / Appearance / Storage / Seeding. New installs seed **2× for 3 hours** (∞ and Forever available); Wi‑Fi-only seeding defaults off; unlimited upload while downloading. Details: Delete near the player, tap a video row to play; Big/Small home. **Desktop:** smooth touchpad scrolling, swarm map, library filters, PiP, engine restart and download notifications (Linux / Windows / macOS).
- **2.6.0**: Home cards show **3 real keyframe pictures** (swipe to browse, tap to play) fetched before download. Direct Play **pauses when you close the player**. Player: subtitles you pick show, seek bar keeps seeking off the thin bar, small player shows buffer, Fit renamed Best fit. Engine keeps video index and picture pieces across restarts; force-stop subtitle crash fixed.
- **2.5.1**: AMOLED black theme (default); quieter hold-for-speed pill; Left off follows PiP.
- **2.5.0**: YouTube-like page player with swipe to fullscreen/PiP; series episode names, Previous/Next and Up next; brightness swipe; engine picks a free port when busy.
- **2.4.5**: Player aspect ratio button (Fit, Crop, Stretch, 16:9, 4:3) and rotation lock; video waits until its length is known before playing.
- **2.4.4**: Built-in video player with seek prefetch, gestures, hold-and-slide speed, audio and subtitle tracks, and picture-in-picture. Pick it or your own player on first play.
- **2.4.3**: Hole punching starts right away for peers behind routers and now works over IPv6. Direct Play gives back to the swarm while you watch and serves only verified video headers. Quieter Direct Play notification, and notification permission is asked when the app opens.
- **2.4.2**: BitTorrent 2.0 (hybrid and pure v2), BEP 55 hole punching, BT1/BT2 and hole-punch counts in Connections, and a lighter app ↔ engine link.
- **2.4.1**: `.torrent` files and download links, free space shown per volume (including SD cards), tidier settings.
- **2.4.0**: The Rust engine replaces Go, with faster seek scheduling.

</details>

---

## Star history

<p align="center">
  <a href="https://github.com/karmugilen/torrent-player/stargazers"><picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://karmugilen.github.io/torrent-player/stars-dark.svg" />
    <img src="https://karmugilen.github.io/torrent-player/stars-light.svg" width="100%" alt="Animated chart of GitHub stars over time, with total stars and downloads" />
  </picture></a>
</p>

If Torrent Player is useful to you, a star helps others find it. The chart updates itself.

---

## Legal

Use Torrent Player only with content you have the right to download or share. Screenshots and test fixtures use open Creative Commons films (*Big Buck Bunny*, *Sintel* and *Tears of Steel*, [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/); *Cosmos Laundromat*, [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/); all &copy; Blender Foundation).

## License

The app is released under the [MIT License](LICENSE). The torrent engine in `engine-rs/` is under the [Mozilla Public License 2.0](engine-rs/LICENSE), because it derives from [anacrolix/torrent](https://github.com/anacrolix/torrent); see [engine-rs/NOTICE.md](engine-rs/NOTICE.md).

The built-in player uses mpv and FFmpeg, built from source as LGPL-2.1 shared libraries by [android/mpv/build.sh](android/mpv/build.sh). Versions and licenses are in [NOTICE.md](NOTICE.md).
