# Privacy policy: Torrent Player

Last updated: 2026-12-23

Torrent Player (`torrentplayer.app` on Google Play, `webtor.app` on F-Droid
and GitHub) is a free, open-source BitTorrent client for Android. This policy
explains what the app does with information. The source code is at
<https://github.com/karmugilen/torrent-player>.

## What the developer collects

Nothing. The app has no accounts, advertising, analytics, crash reporting or
telemetry, and it sends nothing to the developer. There is no developer server.

## What stays on your phone

Your torrent list, settings, playback positions, downloaded files, caches
(peer addresses, DHT contacts, video previews) are stored only on your device. Android's backup
covers only the app's settings file. If you enable **No library** in Settings,
the app keeps no saved stream/download history or per-torrent track preferences
on disk. If you use **Export settings**, the app writes your settings (and, when
No library is off, your library magnet links) to a JSON file you choose in
Android's file picker. Uninstalling the app deletes its private data; files you
saved to a shared folder stay where you put them.

## Network connections the app makes

BitTorrent is peer-to-peer. When you add or play a torrent, or seed one:

- **Peers and trackers.** Your IP address and the torrent's info hash are shared
  with the trackers, DHT nodes and peers the app connects to, and the data you
  download and upload is exchanged with those peers. This is how BitTorrent
  works and other people in the swarm can see it.
- **Public tracker list.** Once a day the app downloads a public list of
  trackers from
  `https://raw.githubusercontent.com/ngosang/trackerslist/master/trackers_best.txt`
  (GitHub). The request does not include your torrents. Up to 24 of these
  trackers are added to public torrents (never to private ones).
- **WebRTC.** To connect to browser-based peers, the app asks STUN servers run
  by Google, Twilio and Cloudflare for your public address. They see your IP
  address.
- **Optional Tracker DNS.** By default the app uses your device's system DNS.
  If you choose a custom DNS or DNS-over-HTTPS resolver in Settings, Connections
  (Cloudflare, Google, Quad9, AdGuard, or a custom server), tracker hostnames
  are resolved through that server instead.
- **Desktop updates.** The desktop app asks GitHub (`api.github.com`) for the newest
  version only when you press "Check for updates" in Settings, About, and downloads it
  only when you say so. GitHub sees your IP address. The Android app has no such button.
- **Seeding.** Seeding is on by default: after a download completes, its pieces
  are uploaded to other peers until a share ratio of 2.0 or 3 hours, only on
  Wi-Fi (or Ethernet). You can adjust or turn it off in Settings, Seeding.

Peer country flags and the peer map use an offline database bundled with the
app (DB-IP Lite); no lookups are sent.

## Permissions

- **Internet and network state:** to download and upload torrent data and pause
  transfers on networks you exclude.
- **Notifications and foreground service:** to show transfer progress and keep
  downloads running while the app is in the background.
- **Files:** only folders you pick in Android's file picker.

## Children

The app is not directed at children.

## Your responsibility

Only download and share content you have the right to. The app has no built-in
torrent search.

## Changes and contact

Changes to this policy are published in this file with a new date. Questions:
<https://github.com/karmugilen/torrent-player/issues>.
