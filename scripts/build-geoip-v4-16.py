#!/usr/bin/env python3
"""Build android/app/src/main/assets/geoip-country-v4-16.bin from a DB-IP country MMDB.

Requires: pip install maxminddb  (or export CSV via mmdbctl and pass --csv).

Layout (version 1):
  magic WTG1 | version u8 | flags u8 | country_count u16 BE
  country_count × 2-byte ASCII ISO codes (1-based)
  65536 bytes: /16 → country index (0 = unknown)

Each IPv4 /16 keeps the country that covers the most addresses in that block.
"""

from __future__ import annotations

import argparse
import csv
import hashlib
import ipaddress
import json
import struct
import sys
from collections import Counter
from pathlib import Path


def ranges_from_mmdb(path: Path) -> list[tuple[int, int, str]]:
    import maxminddb

    out: list[tuple[int, int, str]] = []
    with maxminddb.open_database(path) as reader:
        for net, data in reader:
            if net.version != 4:
                continue
            iso = None
            if isinstance(data, dict):
                country = data.get("country") or {}
                iso = country.get("iso_code")
            if not iso or len(iso) != 2:
                continue
            out.append(
                (
                    int(net.network_address),
                    int(net.broadcast_address),
                    iso.upper(),
                )
            )
    return out


def ranges_from_csv(path: Path) -> list[tuple[int, int, str]]:
    out: list[tuple[int, int, str]] = []
    with path.open() as f:
        for row in csv.DictReader(f):
            try:
                net = ipaddress.ip_network(row["range"], strict=False)
                iso = json.loads(row["country"]).get("iso_code")
            except Exception:
                continue
            if net.version != 4 or not iso or len(iso) != 2:
                continue
            out.append((int(net.network_address), int(net.broadcast_address), iso.upper()))
    return out


def merge(ranges: list[tuple[int, int, str]]) -> list[tuple[int, int, str]]:
    ranges = sorted(ranges)
    merged: list[tuple[int, int, str]] = []
    for start, end, iso in ranges:
        if merged and merged[-1][2] == iso and start == merged[-1][1] + 1:
            merged[-1] = (merged[-1][0], end, iso)
        else:
            merged.append((start, end, iso))
    return merged


def build_table(merged: list[tuple[int, int, str]]) -> tuple[list[str], bytes]:
    counts = [Counter() for _ in range(65536)]
    for start, end, iso in merged:
        for block in range(start >> 16, (end >> 16) + 1):
            lo = max(start, block << 16)
            hi = min(end, (block << 16) | 0xFFFF)
            counts[block][iso] += hi - lo + 1
    majority = [c.most_common(1)[0][0] if c else None for c in counts]
    codes = sorted({c for c in majority if c})
    if len(codes) > 255:
        raise SystemExit(f"too many countries: {len(codes)}")
    index = {c: i + 1 for i, c in enumerate(codes)}
    table = bytes(index.get(c, 0) if c else 0 for c in majority)
    return codes, table


def pack(codes: list[str], table: bytes) -> bytes:
    header = bytearray(b"WTG1")
    header.append(1)  # version
    header.append(0)  # flags
    header += struct.pack(">H", len(codes))
    for code in codes:
        header += code.encode("ascii")
    return bytes(header) + table


def main() -> int:
    root = Path(__file__).resolve().parents[1]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mmdb", type=Path, help="DB-IP country lite MMDB")
    parser.add_argument("--csv", type=Path, help="mmdbctl export CSV (range,continent,country)")
    parser.add_argument(
        "--out",
        type=Path,
        default=root / "android/app/src/main/assets/geoip-country-v4-16.bin",
    )
    args = parser.parse_args()
    if args.csv:
        ranges = ranges_from_csv(args.csv)
    elif args.mmdb:
        ranges = ranges_from_mmdb(args.mmdb)
    else:
        print("pass --mmdb or --csv", file=sys.stderr)
        return 2
    codes, table = build_table(merge(ranges))
    blob = pack(codes, table)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_bytes(blob)
    digest = hashlib.sha256(blob).hexdigest()
    print(f"wrote {args.out} ({len(blob)} bytes, {len(codes)} countries)")
    print(f"sha256 {digest}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
