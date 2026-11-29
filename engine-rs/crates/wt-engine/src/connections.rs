//! Live peer connection views and coarse IPv4 country resolution.
//!
//! Country codes come from a bundled `/16` majority table
//! (`geoip-country-v4-16.bin`), not a full MMDB. Enough for the peer world
//! map; IPv6 and private addresses stay unlabeled.

use parking_lot::{Mutex, RwLock};
use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

use crate::types::PeerConnectionView;

/// Packed `/16 → ISO country` table written by `scripts/build-geoip-v4-16.py`.
///
/// Layout: magic `WTG1`, version u8, flags u8, country_count u16 BE,
/// `country_count` × 2-byte ASCII ISO codes (1-based index into the 65536
/// byte table; index 0 means unknown).
struct Slash16Table {
    codes: Vec<[u8; 2]>,
    table: [u8; 65536],
}

impl Slash16Table {
    fn load(path: &Path) -> Option<Self> {
        let bytes = std::fs::read(path).ok()?;
        if bytes.len() < 8 || &bytes[0..4] != b"WTG1" {
            return None;
        }
        let version = bytes[4];
        if version != 1 {
            return None;
        }
        let count = u16::from_be_bytes([bytes[6], bytes[7]]) as usize;
        let header = 8 + count * 2;
        if bytes.len() != header + 65536 || count > 255 {
            return None;
        }
        let mut codes = Vec::with_capacity(count);
        for i in 0..count {
            let o = 8 + i * 2;
            codes.push([bytes[o], bytes[o + 1]]);
        }
        let mut table = [0u8; 65536];
        table.copy_from_slice(&bytes[header..]);
        Some(Self { codes, table })
    }

    fn lookup_v4(&self, ip: Ipv4Addr) -> Option<String> {
        let idx = self.table[usize::from(u16::from_be_bytes([ip.octets()[0], ip.octets()[1]]))];
        if idx == 0 {
            return None;
        }
        let code = self.codes.get(usize::from(idx) - 1)?;
        Some(std::str::from_utf8(code).ok()?.to_ascii_uppercase())
    }
}

pub struct GeoIpResolver {
    dir: PathBuf,
    table: RwLock<Option<Slash16Table>>,
    /// Last load attempt. Android copies the database after the engine is
    /// ready, so a missing file is retried rather than cached forever.
    last_attempt: Mutex<Option<Instant>>,
}

const GEOIP_RETRY: Duration = Duration::from_secs(30);

impl GeoIpResolver {
    /// Loading reads the whole table; defer it to the first lookup so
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
        let Ok(entries) = std::fs::read_dir(&self.dir) else {
            return;
        };
        for entry in entries.flatten() {
            let path = entry.path();
            let Some(name) = path.file_name().and_then(|n| n.to_str()) else {
                continue;
            };
            // Prefer the compact /16 table; ignore any leftover full MMDB.
            if name.starts_with("geoip-country") && name.ends_with(".bin") {
                if let Some(table) = Slash16Table::load(&path) {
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

        let ip = host.parse::<IpAddr>().ok()?;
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
                self.ensure_loaded();
                self.table.read().as_ref()?.lookup_v4(v4)
            }
            IpAddr::V6(v6) => {
                // Coarse table is IPv4-only; keep IPv6 unlabeled.
                if v6.is_loopback() || v6.is_multicast() {
                    return None;
                }
                None
            }
        }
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
