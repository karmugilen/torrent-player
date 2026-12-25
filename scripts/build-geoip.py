#!/usr/bin/env python3
"""Pack a DB-IP country MMDB into the small table the engine reads.

    pip install maxminddb
    scripts/build-geoip.py dbip-country-lite-2026-10.mmdb \
        android/app/src/main/assets/geoip-country-2026-10.dat

Same countries as the source: IPv4 to the single address, IPv6 to the /64 (the
smallest network a provider hands out). The few /64s split between countries, links
between routers, get the country with the biggest share. Neighbouring ranges of one
country are joined. Every range edge is checked against the source before the file
is kept.

Layout: b"WTG2", country count (u8), that many 2-byte ISO codes; then twice, for
IPv4 (u32 keys) and IPv6 (u64 keys, the top half of the address): range count
(u32 big-endian), one LEB128 per range with the distance from the previous range's
start, then one byte per range: 0 for no country, else 1 + index of the code.
A range runs up to the next one's start.
"""
import bisect
import ipaddress
import sys
from collections import Counter, defaultdict

import maxminddb


def varint(n):
    out = bytearray()
    while n > 127:
        out.append(n & 127 | 128)
        n >>= 7
    out.append(n)
    return out


def merged(rows):
    """[(first, last, country)] -> [(start, country)], gaps as no country."""
    out, following = [(0, "")], 0
    for first, last, country in sorted(rows):
        if first > following and out[-1][1]:
            out.append((following, ""))
        if out[-1][1] != country:
            if out[-1][0] == first:
                out.pop()
            out.append((first, country))
        following = last + 1
    if out[-1][1]:
        out.append((following, ""))
    return out


def main(source, target):
    db = maxminddb.open_database(source)
    v4, v6, split = [], [], defaultdict(Counter)
    for net, record in db:
        country = (record.get("country") or {}).get("iso_code") or ""
        first, last = int(net.network_address), int(net.broadcast_address)
        if last < 1 << 32:
            v4.append((first, last, country))
        elif net.prefixlen > 64:
            split[first >> 64][country] += net.num_addresses
        else:
            v6.append((first >> 64, last >> 64, country))
    v6 += [(key, key, shares.most_common(1)[0][0]) for key, shares in split.items()]
    tables = [merged(v4), merged(v6)]
    limits = [1 << 32, 1 << 64]
    tables = [[row for row in t if row[0] < limit] for t, limit in zip(tables, limits)]
    codes = sorted({c for t in tables for _, c in t if c})
    assert len(codes) < 256 and all(len(c) == 2 and c.isascii() for c in codes)
    index = {"": 0, **{c: i + 1 for i, c in enumerate(codes)}}

    out = bytearray(b"WTG2") + bytes([len(codes)]) + "".join(codes).encode()
    for table in tables:
        out += len(table).to_bytes(4, "big")
        previous = 0
        for start, _ in table:
            out += varint(start - previous)
            previous = start
        out += bytes(index[c] for _, c in table)

    wrong = checked = 0
    for table, address, shift in ((tables[0], ipaddress.IPv4Address, 0), (tables[1], ipaddress.IPv6Address, 64)):
        starts = [a for a, _ in table]
        limit = 32 if shift == 0 else 64
        for key in {k for a in starts for k in (a - 1, a, a + 1) if 0 <= k < 1 << limit}:
            if shift and key < 1 << 32:
                continue  # ::/32 holds the IPv4 table inside an MMDB.
            # Inside a /64, look where phones pick their address: anywhere but the first few.
            host = 0xA5A5_A5A5_A5A5_A5A5 if shift else 0
            real = ((db.get(address(key << shift | host)) or {}).get("country") or {}).get("iso_code") or ""
            checked += 1
            wrong += table[bisect.bisect_right(starts, key) - 1][1] != real
    print(f"{len(tables[0])} IPv4 and {len(tables[1])} IPv6 ranges, {len(codes)} countries, {len(out)} bytes")
    print(f"checked {checked} addresses against the source, {wrong} differ")
    if wrong > checked // 1000:
        sys.exit("too many differences; not written")
    with open(target, "wb") as f:
        f.write(out)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
