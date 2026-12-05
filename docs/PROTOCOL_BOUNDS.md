# Protocol bounds (agent reference)

Facts that stop long product exploration. Read when the idea is discovery, peer catalogs, “what else do they have,” or network search.

## Peer wire = one infohash

A connected peer speaks only about the torrent you already opened with them.

- Bitfield / pieces / PEX → **this** torrent only.
- Peers do **not** send other magnets, other infohashes, or a library catalog.
- **Cannot:** learn unknown torrents from already-connected peers alone.
- **Can:** rank other **files** in the same multi-file torrent from bitfields; rank **library** items that share those peer IPs.

## Name ≠ hash

An infohash has no title. Names need metadata (`ut_metadata`), a `.torrent`, or an external index — each has a cost (dials, files, or policy).

## Intake vs Discover

- **Intake** (new hashes): paste, share sheet, `.torrent`, optional RSS — outside the live peer wire.
- **Discover** (smart for this engine): rank what you already have / other files in the current swarm by live readiness. Not a public torrent search index.

## Play listing

In-app public torrent search stays out of Play/F-Droid builds (`docs/PLAY_STORE.md`). Keep magnets via share/paste.
