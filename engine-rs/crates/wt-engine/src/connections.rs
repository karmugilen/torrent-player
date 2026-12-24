//! Live peer connection views and GeoIP country resolution.
//!
//! Port of `engine-go/connections.go`.

use parking_lot::{Mutex, RwLock};
use std::net::{IpAddr, SocketAddr};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

use crate::types::PeerConnectionView;

/// Start of each range (sorted, the first is 0) and its country: 0 for none,
/// else 1 + the index into [`CountryTable::codes`]. A range runs up to the next start.
struct Ranges<K> {
    starts: Vec<K>,
    countries: Vec<u8>,
}

impl<K: Ord + Copy + TryFrom<u64>> Ranges<K> {
    /// Takes one table off the front of `bytes`; None when anything is off.
    fn take(bytes: &mut &[u8], codes: usize) -> Option<Self> {
        let count = u32::from_be_bytes(take(bytes, 4)?.try_into().ok()?) as usize;
        // Each range is at least two bytes, so a damaged count cannot ask for much memory.
        if count == 0 || count > bytes.len() / 2 {
            return None;
        }
        let mut starts = Vec::with_capacity(count);
        let mut start = 0u64;
        for i in 0..count {
            let distance = varint(bytes)?;
            if (i == 0) != (distance == 0) {
                return None;
            }
            start = start.checked_add(distance)?;
            starts.push(K::try_from(start).ok()?);
        }
        let countries = take(bytes, count)?.to_vec();
        countries.iter().all(|&c| usize::from(c) <= codes).then_some(Self { starts, countries })
    }

    fn get(&self, key: K) -> u8 {
        self.countries[self.starts.partition_point(|&s| s <= key) - 1]
    }
}

fn take<'a>(bytes: &mut &'a [u8], n: usize) -> Option<&'a [u8]> {
    let (head, tail) = bytes.split_at_checked(n)?;
    *bytes = tail;
    Some(head)
}

/// LEB128, at most 64 bits.
fn varint(bytes: &mut &[u8]) -> Option<u64> {
    let mut value = 0u64;
    for shift in (0..64).step_by(7) {
        let byte = take(bytes, 1)?[0];
        let bits = u64::from(byte & 0x7f);
        if shift == 63 && bits > 1 {
            return None;
        }
        value |= bits << shift;
        if byte & 0x80 == 0 {
            return Some(value);
        }
    }
    None
}

/// Every country range of DB-IP Lite, IPv4 to the address and IPv6 to the /64,
/// as packed by `scripts/build-geoip.py` (the layout is described there).
struct CountryTable {
    codes: Vec<String>,
    v4: Ranges<u32>,
    v6: Ranges<u64>,
}

impl CountryTable {
    fn parse(mut bytes: &[u8]) -> Option<Self> {
        let bytes = &mut bytes;
        if take(bytes, 4)? != b"WTG2" {
            return None;
        }
        let count = usize::from(take(bytes, 1)?[0]);
        let codes = take(bytes, count * 2)?
            .chunks(2)
            .map(|c| std::str::from_utf8(c).ok().map(str::to_string))
            .collect::<Option<Vec<_>>>()?;
        let v4 = Ranges::take(bytes, count)?;
        let v6 = Ranges::take(bytes, count)?;
        bytes.is_empty().then_some(Self { codes, v4, v6 })
    }

    fn country(&self, ip: IpAddr) -> Option<&str> {
        let index = match ip {
            IpAddr::V4(v4) => self.v4.get(v4.into()),
            IpAddr::V6(v6) => self.v6.get((u128::from(v6) >> 64) as u64),
        };
        Some(self.codes[usize::from(index).checked_sub(1)?].as_str())
    }
}

pub struct GeoIpResolver {
    dir: PathBuf,
    table: RwLock<Option<CountryTable>>,
    /// Last load attempt. Android copies the database after the engine is
    /// ready, so a missing file is retried rather than cached forever.
    last_attempt: Mutex<Option<Instant>>,
}

const GEOIP_RETRY: Duration = Duration::from_secs(30);

impl GeoIpResolver {
    /// Loading reads the whole database; defer it to the first lookup so
    /// engine startup does not wait on that file I/O.
    pub fn new(download_dir: impl AsRef<Path>) -> Self {
        Self {
            dir: download_dir.as_ref().to_path_buf(),
            table: RwLock::new(None),
            last_attempt: Mutex::new(None),
        }
    }

    fn ensure_loaded(&self) {
        if self.table.read().is_some() {
            return;
        }
        let mut last = self.last_attempt.lock();
        if self.table.read().is_some() || last.is_some_and(|t| t.elapsed() < GEOIP_RETRY) {
            return;
        }
        *last = Some(Instant::now());
        let Ok(entries) = std::fs::read_dir(&self.dir) else { return; };
        for entry in entries.flatten() {
            let path = entry.path();
            let Some(name) = path.file_name().and_then(|n| n.to_str()) else { continue; };
            if name.starts_with("geoip-country") && name.ends_with(".bin") {
                if let Some(table) = std::fs::read(&path).ok().and_then(|b| CountryTable::parse(&b)) {
                    *self.table.write() = Some(table);
                    return;
                }
            }
        }
    }

    pub fn lookup_country(&self, address: &str) -> Option<String> {
        let (host, _) = if let Ok(sock) = address.parse::<SocketAddr>() {
            (sock.ip().to_string(), sock.port())
        } else if let Some((h, _)) = address.rsplit_once(':') {
            (
                h.trim_start_matches('[').trim_end_matches(']').to_string(),
                0,
            )
        } else {
            return None;
        };

        // A dual-stack socket reports IPv4 peers as ::ffff:a.b.c.d.
        let ip = host.parse::<IpAddr>().ok()?.to_canonical();
        match ip {
            IpAddr::V4(v4) => {
                let octets = v4.octets();
                if v4.is_private()
                    || v4.is_loopback()
                    || v4.is_link_local()
                    || v4.is_broadcast()
                    || v4.is_documentation()
                    || octets[0] == 0
                {
                    return None;
                }
            }
            IpAddr::V6(v6) => {
                if v6.is_loopback() || v6.is_multicast() {
                    return None;
                }
            }
        }

        self.ensure_loaded();
        self.table.read().as_ref()?.country(ip).map(str::to_string)
    }
}

pub fn sort_peer_connections(peers: &mut [PeerConnectionView]) {
    peers.sort_by(|a, b| {
        if a.address == b.address {
            a.transport.cmp(&b.transport)
        } else {
            a.address.cmp(&b.address)
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 0.0.0.0 none, 1.0.0.0 AU, 1.0.1.0 none; :: none, 2001:db8::/32 DE to the end.
    fn sample() -> Vec<u8> {
        let mut b = b"WTG2\x02AUDE".to_vec();
        b.extend([0, 0, 0, 3, 0, 0x80, 0x80, 0x80, 0x08, 0x80, 0x02, 0, 1, 0]);
        b.extend([0, 0, 0, 2, 0]);
        let mut n = 0x2001_0db8_0000_0000u64;
        while n > 127 {
            b.push(n as u8 & 0x7f | 0x80);
            n >>= 7;
        }
        b.extend([n as u8, 0, 2]);
        b
    }

    #[test]
    fn country_ranges_start_and_end_where_they_should() {
        let table = CountryTable::parse(&sample()).unwrap();
        for (ip, country) in [
            ("0.255.255.255", None),
            ("1.0.0.0", Some("AU")),
            ("1.0.0.255", Some("AU")),
            ("1.0.1.0", None),
            ("255.255.255.255", None),
            ("2001:db7:ffff:ffff:ffff:ffff:ffff:ffff", None),
            ("2001:db8::", Some("DE")),
            ("ffff:ffff:ffff:ffff:ffff:ffff:ffff:ffff", Some("DE")),
        ] {
            assert_eq!(table.country(ip.parse().unwrap()), country, "{ip}");
        }
    }

    #[test]
    fn damaged_country_table_is_refused() {
        let good = sample();
        for n in 0..good.len() {
            assert!(CountryTable::parse(&good[..n]).is_none(), "cut at {n}");
        }
        let mut long = good.clone();
        long.push(0);
        assert!(CountryTable::parse(&long).is_none());
        let mut country = good;
        *country.last_mut().unwrap() = 3; // Only two codes.
        assert!(CountryTable::parse(&country).is_none());
    }
}
