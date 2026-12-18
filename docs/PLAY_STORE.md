# Google Play release: Torrent Player (`torrentplayer.app`)

The same code goes to Google Play as `torrentplayer.app` and to F-Droid and
GitHub as `webtor.app` ("webtor" is also the name of an unrelated website).
Both are signed with the release key
(SHA-256 `b26e9a22c1a40c5f8bd2bb5ba9e8639f7835c1ca986e9607e240beeddbd9f71f`).
They are separate apps on the phone: a Play install and an F-Droid install can
sit side by side, and moving between them means reinstalling. The package name
comes from the Gradle property `webtor.applicationId` (default `webtor.app`),
which `scripts/play-bundle.sh` sets; the content provider authority follows it.

## What the code already meets (2.3.0, versionCode 99)

- Target API 36 (Android 16), required for new apps and updates since 2026-08-31.
- 64-bit native code with 16 KB page alignment (`engine-rs/build-android.sh` links with
  `-z max-page-size=16384`). Check: `llvm-readelf -lW libengine.so` shows `0x4000`.
- Android 15+ dataSync time limit: `PlayService.onTimeout` stops the service in
  time and posts a notice; opening the app resets the 6-hour budget.
- App Bundle: `scripts/play-bundle.sh` builds `artifacts/torrent-player-<version>.aab`
  signed with the release key.
- Privacy policy: [PRIVACY.md](../PRIVACY.md), linked in Settings, About (Play requires an in-app link), URL
  `https://github.com/karmugilen/torrent-player/blob/v2.4.0/PRIVACY.md`.
- Listing text and graphics: `fastlane/metadata/android/en-US/` (title, short
  description, icon 512 px, feature graphic 1024×500, phone screenshots). Play
  shows HTML lists poorly; paste the plain text below as the full description.
- Graphics are generated: `scripts/store-graphics/render.sh` renders the icon from
  `icon.svg` (vector, so it stays sharp), the feature graphic and the six framed
  phone screenshots (2160x3840). Raw phone captures are in `docs/store-raw/`;
  captions are in `scripts/store-graphics/screens.html`.
- Play title (30 characters max): `Torrent Player - Ad-Free`. F-Droid keeps
  `title.txt` ("Torrent Player"). Play's metadata policy forbids price and
  promotional words in the title; if review rejects "Ad-Free", go back to
  "Torrent Player" and keep "ad-free" in the short description.

## Steps only the account owner can do

1. **Developer account.** Register at <https://play.google.com/console/signup>
   (one-time US$25, identity verification). A personal account created after
   2023-11-13 must run a **closed test with at least 12 testers for 14 days in a
   row** before it can publish to production. Organization accounts (D-U-N-S
   number) skip this.
2. **Create the app.** Name "Torrent Player", default language English (US), App,
   Free, package name `torrentplayer.app` (created 2026-10-26).
3. **App signing: use the existing key.** On the first upload choose
   *Use a different key* → *Export and upload a key from Java keystore*. Play shows
   a PEPK command and an encryption key file. Run it with:
   `--keystore=$HOME/.config/webtor/webtor-release.jks --alias=webtor`
   and upload the zip. Using the existing key keeps one key for every store and
   lets the same key prove ownership for Android developer verification. The
   same key is also used as the upload key.
4. **Closed testing track.** Upload the `.aab`, add the testers' Google accounts
   (or a Google Group), roll out, and keep 12+ testers opted in for 14 days.
5. **Apply for production** in the Console, then promote the release.

## App content answers

- **Privacy policy:** the URL above.
- **Ads:** No ads.
- **App access:** all functionality available without login.
- **Content rating (IARC):** category *Utility, Productivity, Communication or
  Other*. No violence, sexuality, language, drugs or gambling. Users exchange files
  with other users (peer-to-peer): answer Yes to sharing content between users.
  No location sharing, no purchases.
- **Target audience:** 18 and over (not designed for children).
- **News app:** No. **Government app:** No. **Financial features:** None.
  **Health:** None.
- **Data safety:** No data collected, no data shared. The app has no developer
  server, analytics or ads; peer-to-peer transfers happen at the user's request,
  and files and settings stay on the device. Users can delete all data by
  uninstalling.
- **Foreground service permissions:** type *Data sync*. Description: "Keeps
  user-started torrent downloads and seeding running while the app is in the
  background. The ongoing notification shows progress and has a Stop button.
  Without it, downloads stop when the user leaves the app." Play asks for a short
  video: record adding a torrent, leaving the app and the notification
  continuing (upload unlisted to YouTube).
- **Category:** Tools. **Contact email:** a public support address of your choice.

## Policy notes

Torrent clients are allowed on Google Play (several are listed), but the app and
listing must not promote infringement. The app has no built-in torrent search;
keep it that way, and use only legally shareable content (Big Buck Bunny, Sintel)
in screenshots and videos.

## Each later release

One command: write `fastlane/metadata/android/en-US/changelogs/<code>.txt`
(500 characters max; optional long GitHub notes in `<code>.md`), then
`scripts/ship.sh <x.y.z>` (try `--dry-run` first). It bumps the version, runs the
tests (only those in `scripts/known-test-failures.txt` may fail), builds and checks
the Play bundle, pushes, runs `scripts/release.sh --publish` (F-Droid build, GitHub
release) and uploads to the Play closed test with `scripts/play-upload.py`.

**One-time setup for the Play upload** (without it `ship.sh` prints the manual steps):
1. Google Cloud console: create a project (or reuse one), enable
   **Google Play Android Developer API**, create a **service account**, and add a
   **JSON key**. Save it as `~/.config/webtor/play-service-account.json`
   (`chmod 600`; never commit or print it).
2. Play Console, **Users and permissions**: invite the service account's email,
   give it access to Torrent Player with **Release to testing tracks** (and
   production later), and accept.
3. Check: `scripts/ship.sh <next> --dry-run` passes, then the real run uploads.

## Full description (plain text for Play)

```
Torrent Player is a fast, modern torrent downloader and video streaming app built for Android.

Watch videos right away in the built-in player, stream to your favorite external players, or download torrents straight to your device — all powered by a native Rust engine designed for instant playback and fast seeking.

Play Your Way:

• Built-in Video Player: Powered by mpv and FFmpeg for wide format and codec support. Includes gesture controls for brightness, volume, seeking, and playback speed (0.25x–4x), audio and subtitle track switching, aspect ratio modes, rotation lock, Picture-in-Picture, and a seek bar that shows buffered playback.
• External Player Support: Prefer your own media player? Stream growing or finished video files directly to VLC, mpv, Nova Video Player, Just Player, or any other Android player, with playlists and subtitles passed along.
• Direct Play (RAM Streaming): Stream videos from a bounded RAM cache without saving the whole file to storage. Only a small startup cache is kept on disk so episodes reopen quickly.
• Fast Seeking: Jumping anywhere in a video prioritizes the new play position first and shifts slow blocks to faster peers, with nearby MP4/MKV keyframes fetched ahead.
• Continue Watching & Play Next: Automatically resumes every episode where you left off and prepares the opening of the next episode in advance.

Smart Downloads & Storage:

• Direct Local Storage: Save downloads to Downloads/Webtor or any folder you choose, including an SD card — no "All files access" permission required.
• Selective File Downloading: Pick only the files, episodes, or extras you want from multi-file torrents.
• Native Rust Engine: Engineered for smooth performance and low battery use, supporting BitTorrent v2, BEP 55 hole punching (IPv4/IPv6), WebTorrent, DHT, PEX, and LSD.
• Swarm Insight: Explore a live offline Peer Map showing approximate peer countries (bundled DB-IP Lite, CC BY 4.0; no lookup requests leave your device), a real-time piece heat grid, and a protocol breakdown.
• Modern Material 3 Design: Dynamic colors from your wallpaper, light and dark modes, custom themes, and 3-frame video preview cards.

Privacy & Transparency:

• No account required, no analytics, and no telemetry.
• Bring your own magnet links or .torrent files — Torrent Player has no built-in torrent search.
• Network connections: On startup, the engine refreshes a cached public tracker list from https://raw.githubusercontent.com/ngosang/trackerslist/master/trackers_best.txt (once per day when successful; no torrent hashes are sent). Up to 24 additional public trackers are added to non-private torrents to help discover peers (private torrents are excluded). WebRTC peer connections use STUN servers from Google, Twilio, and Cloudflare.
• Seeding: Enabled by default for completed downloads until a 2× share ratio or 3 hours of seeding (∞ and Forever options available), with unlimited upload while downloading and Wi-Fi-only seeding on by default. Adjust limits or turn seeding off anytime in Settings → Seeding.
• Supports arm64-v8a devices.
```
