use hex;
use serde::{Deserialize, Serialize};
use sha1::{Digest, Sha1};
use std::collections::HashMap;
use std::fs::{self, File, OpenOptions};
use std::io::{Read, Write};
use std::net::{IpAddr, SocketAddr};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
use wt_types::{PeerInfo, StorageError, StorageResult};

pub const PEER_HINT_TTL: Duration = Duration::from_secs(45 * 60);
pub const PEER_HINT_MAX_PER_TORRENT: usize = 32;
pub const PEER_HINT_MAX_TORRENTS: usize = 64;
pub const DHT_CONTACT_TTL: Duration = Duration::from_secs(24 * 3600);
pub const DHT_CONTACT_MAX_PER_FAMILY: usize = 32;
pub const RESUME_WINDOW_TTL: Duration = Duration::from_secs(2 * 3600);
pub const RESUME_WINDOW_MAX_BYTES: i64 = 4 << 20;
pub const RESUME_WINDOW_TOTAL_MAX: i64 = 16 << 20;
pub const RESUME_WINDOW_VERSION: i32 = 2;
pub const PEER_HINT_MAX_LOAD_BYTES: i64 = 1 << 20;
pub const DHT_CONTACT_MAX_LOAD_BYTES: i64 = 512 << 10;
/// Handshake hints are coalesced in memory and written at most this often.
pub const PEER_HINT_FLUSH_DELAY: Duration = Duration::from_secs(4);

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq, Eq)]
pub struct CacheCategoryView {
    pub id: String,
    pub bytes: i64,
    #[serde(rename = "reclaimableBytes")]
    pub reclaimable_bytes: i64,
}

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq, Eq)]
pub struct CacheStatusResponse {
    pub categories: Vec<CacheCategoryView>,
    #[serde(rename = "memoryBytes")]
    pub memory_bytes: i64,
}

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq, Eq)]
pub struct PeerHint {
    pub addr: String,
    pub source: String,
    pub transport: String,
    #[serde(rename = "lastSuccess")]
    pub last_success: String,
    pub expires: String,
}

#[derive(Clone, Debug, Serialize, Deserialize, Default)]
pub struct PeerHintFile {
    pub torrents: HashMap<String, Vec<PeerHint>>,
}

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq, Eq)]
pub struct DhtContact {
    pub addr: String,
    pub family: String,
    #[serde(rename = "lastGood")]
    pub last_good: String,
    pub expires: String,
}

#[derive(Clone, Debug, Serialize, Deserialize, Default)]
pub struct DhtContactFile {
    pub contacts: Vec<DhtContact>,
}

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct ResumeWindowMeta {
    pub version: i32,
    #[serde(rename = "infoHash")]
    pub info_hash: String,
    #[serde(rename = "fileIndex")]
    pub file_index: usize,
    #[serde(rename = "fileName")]
    pub file_name: String,
    #[serde(rename = "fileLength")]
    pub file_length: i64,
    #[serde(rename = "pieceLength")]
    pub piece_length: i64,
    pub offset: i64,
    pub length: i64,
    pub checksum: String,
    pub generation: u64,
    #[serde(rename = "savedAt")]
    pub saved_at: String,
    pub expires: String,
}

pub fn peer_hints_path(base: &Path) -> PathBuf {
    base.join(".cache").join("peer-hints.json")
}

pub fn dht_contacts_path(base: &Path) -> PathBuf {
    base.join(".cache").join("dht-contacts.json")
}

pub fn resume_window_dir(base: &Path, info_hash: &str) -> PathBuf {
    base.join(".cache").join("resume").join(info_hash)
}

pub fn dir_bytes(path: &Path) -> i64 {
    let mut total = 0i64;
    if let Ok(entries) = fs::read_dir(path) {
        for entry in entries.flatten() {
            let p = entry.path();
            if p.is_dir() {
                total += dir_bytes(&p);
            } else if let Ok(meta) = entry.metadata() {
                total += meta.len() as i64;
            }
        }
    }
    total
}

pub fn file_size(path: &Path) -> i64 {
    fs::metadata(path).map(|m| m.len() as i64).unwrap_or(0)
}

pub fn resume_checksum(data: &[u8]) -> String {
    let mut hasher = Sha1::new();
    hasher.update(data);
    hex::encode(hasher.finalize())
}

pub fn format_time(t: SystemTime) -> String {
    let dur = t.duration_since(UNIX_EPOCH).unwrap_or_default();
    format!("{}.{:09}Z", dur.as_secs(), dur.subsec_nanos())
}

pub fn parse_time(s: &str) -> Option<SystemTime> {
    if s.is_empty() || s == "0001-01-01T00:00:00Z" || s == "0" {
        return Some(UNIX_EPOCH);
    }
    // Attempt standard formats or simple secs.nanos
    if let Some((secs_str, nsecs_str)) = s.trim_end_matches('Z').split_once('.') {
        let secs: u64 = secs_str.parse().ok()?;
        let nsecs: u32 = nsecs_str.parse().ok()?;
        Some(UNIX_EPOCH + Duration::new(secs, nsecs))
    } else if let Ok(secs) = s.trim_end_matches('Z').parse::<u64>() {
        Some(UNIX_EPOCH + Duration::from_secs(secs))
    } else {
        // Fallback: accept as now + 1hr if future or expired
        Some(SystemTime::now())
    }
}

pub fn is_valid_peer_addr(addr_str: &str) -> Option<SocketAddr> {
    let addr: SocketAddr = addr_str.parse().ok()?;
    let ip = addr.ip();
    if addr.port() == 0 || ip.is_unspecified() || ip.is_loopback() || ip.is_multicast() {
        return None;
    }
    Some(addr)
}

/// Write `data` to `path` through a temporary file and rename.
fn write_atomic(path: &Path, data: &[u8]) -> bool {
    if let Some(parent) = path.parent() {
        let _ = fs::create_dir_all(parent);
    }
    let tmp = path.with_extension("tmp");
    fs::write(&tmp, data).is_ok() && fs::rename(tmp, path).is_ok()
}

pub fn is_hex_info_hash(s: &str) -> bool {
    s.len() == 40 && s.chars().all(|c| c.is_ascii_hexdigit())
}

// ---------------------------------------------------------------- peer hints store

#[derive(Default, Debug)]
pub struct PeerHintStore {
    hints: HashMap<String, Vec<PeerHint>>,
    gen: u64,
    /// When the oldest unsaved change was made; `None` when the file is current.
    dirty_since: Option<Instant>,
}

impl PeerHintStore {
    pub fn new() -> Self {
        Self::default()
    }

    /// Remember a hint and write the file at once.
    pub fn remember_peer_hint(
        &mut self,
        base_dir: &Path,
        info_hash: &str,
        peer: &PeerInfo,
        private: bool,
    ) {
        if self.remember_peer_hint_deferred(info_hash, peer, private) {
            self.persist(base_dir);
        }
    }

    /// Remember a hint in memory only; [`Self::flush_due`] or
    /// [`Self::flush_if_dirty`] writes it later. Private torrents are never
    /// remembered. Returns whether the store changed.
    pub fn remember_peer_hint_deferred(
        &mut self,
        info_hash: &str,
        peer: &PeerInfo,
        private: bool,
    ) -> bool {
        if private {
            return false;
        }
        let ip = peer.addr.ip();
        if peer.addr.port() == 0 || ip.is_unspecified() || ip.is_loopback() || ip.is_multicast() {
            return false;
        }
        let transport = "tcp".to_string(); // Default to tcp
        let now = SystemTime::now();
        let expires = now + PEER_HINT_TTL;
        let hint = PeerHint {
            addr: peer.addr.to_string(),
            source: peer.source.code().to_string(),
            transport,
            last_success: format_time(now),
            expires: format_time(expires),
        };

        let list = self.hints.entry(info_hash.to_string()).or_default();
        if let Some(existing) = list
            .iter_mut()
            .find(|h| h.addr == hint.addr && h.transport == hint.transport)
        {
            *existing = hint;
        } else {
            list.push(hint);
        }

        // Keep newest first
        list.sort_by(|a, b| b.last_success.cmp(&a.last_success));
        if list.len() > PEER_HINT_MAX_PER_TORRENT {
            list.truncate(PEER_HINT_MAX_PER_TORRENT);
        }

        while self.hints.len() > PEER_HINT_MAX_TORRENTS {
            // Find oldest torrent
            let mut oldest_hash: Option<String> = None;
            let mut oldest_time = String::new();
            for (h, hs) in &self.hints {
                if h == info_hash || hs.is_empty() {
                    continue;
                }
                if oldest_hash.is_none() || hs[0].last_success < oldest_time {
                    oldest_hash = Some(h.clone());
                    oldest_time = hs[0].last_success.clone();
                }
            }
            if let Some(h) = oldest_hash {
                self.hints.remove(&h);
            } else {
                break;
            }
        }

        self.dirty_since.get_or_insert_with(Instant::now);
        true
    }

    /// Whether some remembered hint is not on disk yet.
    pub fn is_dirty(&self) -> bool {
        self.dirty_since.is_some()
    }

    /// Write the file if an unsaved change is at least `delay` old.
    pub fn flush_due(&mut self, base_dir: &Path, now: Instant, delay: Duration) -> bool {
        match self.dirty_since {
            Some(since) if now.saturating_duration_since(since) >= delay => {
                self.persist(base_dir);
                true
            }
            _ => false,
        }
    }

    /// Write the file now if anything is unsaved (shutdown path).
    pub fn flush_if_dirty(&mut self, base_dir: &Path) -> bool {
        if self.dirty_since.is_none() {
            return false;
        }
        self.persist(base_dir);
        true
    }

    pub fn forget_peer_hints(&mut self, base_dir: &Path, info_hash: &str) {
        if self.hints.remove(info_hash).is_some() {
            self.persist(base_dir);
        }
    }

    pub fn get_hints(&self, info_hash: &str) -> Vec<PeerHint> {
        self.hints.get(info_hash).cloned().unwrap_or_default()
    }

    pub fn hints_mut(&mut self) -> &mut HashMap<String, Vec<PeerHint>> {
        &mut self.hints
    }

    pub fn persist(&mut self, base_dir: &Path) {
        self.gen += 1;
        self.dirty_since = None;
        let file_payload = PeerHintFile {
            torrents: self.hints.clone(),
        };
        let data = match serde_json::to_vec(&file_payload) {
            Ok(d) => d,
            Err(_) => return,
        };
        write_atomic(&peer_hints_path(base_dir), &data);
    }

    /// How many times the file was written (diagnostics and tests).
    pub fn write_count(&self) -> u64 {
        self.gen
    }

    pub fn load(&mut self, base_dir: &Path) {
        let path = peer_hints_path(base_dir);
        let data = match fs::read(&path) {
            Ok(d) => d,
            Err(_) => return,
        };
        if data.len() as i64 > PEER_HINT_MAX_LOAD_BYTES {
            return;
        }
        let file_payload: PeerHintFile = match serde_json::from_slice(&data) {
            Ok(p) => p,
            Err(_) => return,
        };

        let now = SystemTime::now();
        let mut out = HashMap::new();
        let mut count = 0;
        for (hash, hints) in file_payload.torrents {
            if !is_hex_info_hash(&hash) || count >= PEER_HINT_MAX_TORRENTS {
                continue;
            }
            let mut kept = Vec::new();
            for h in hints {
                if is_valid_peer_addr(&h.addr).is_none() {
                    continue;
                }
                if let Some(exp) = parse_time(&h.expires) {
                    if exp > now && kept.len() < PEER_HINT_MAX_PER_TORRENT {
                        kept.push(h);
                    }
                }
            }
            if !kept.is_empty() {
                out.insert(hash, kept);
                count += 1;
            }
        }
        self.hints = out;
    }
}

// ---------------------------------------------------------------- dht contacts store

#[derive(Default, Debug)]
pub struct DhtContactStore {
    contacts: Vec<DhtContact>,
    gen: u64,
}

impl DhtContactStore {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn remember_dht_contact(
        &mut self,
        base_dir: &Path,
        addr_str: &str,
        family_opt: Option<&str>,
    ) {
        if self.upsert_contact(addr_str, family_opt).is_some() {
            self.trim();
            self.persist(base_dir);
        }
    }

    /// Remember a snapshot of live routing-table nodes and write the file
    /// once. Like [`Self::remember_dht_contact`] this never invents
    /// `lastGood`; live nodes are moved ahead of older contacts instead, so
    /// they survive trimming when a family is full. Returns how many
    /// addresses were accepted.
    pub fn remember_dht_contacts_batch<I, S>(&mut self, base_dir: &Path, addrs: I) -> usize
    where
        I: IntoIterator<Item = S>,
        S: AsRef<str>,
    {
        let mut live = Vec::new();
        for addr in addrs {
            let Some(addr) = self.upsert_contact(addr.as_ref(), None) else {
                continue;
            };
            if let Some(pos) = self.contacts.iter().position(|c| c.addr == addr) {
                live.push(self.contacts.remove(pos));
            }
        }
        let accepted = live.len();
        if accepted > 0 {
            live.append(&mut self.contacts);
            self.contacts = live;
            self.trim();
            self.persist(base_dir);
        }
        accepted
    }

    /// Add or refresh one contact; returns its normalized address.
    fn upsert_contact(&mut self, addr_str: &str, family_opt: Option<&str>) -> Option<String> {
        let addr = is_valid_peer_addr(addr_str)?;
        let family = match family_opt {
            Some(f) if !f.is_empty() => f.to_string(),
            _ => match addr.ip() {
                IpAddr::V4(_) => "ipv4".to_string(),
                IpAddr::V6(_) => "ipv6".to_string(),
            },
        };
        let addr = addr.to_string();
        let expires = format_time(SystemTime::now() + DHT_CONTACT_TTL);
        if let Some(existing) = self.contacts.iter_mut().find(|c| c.addr == addr) {
            // A routing-table sighting refreshes expiry but keeps lastGood.
            existing.expires = expires;
        } else {
            self.contacts.push(DhtContact {
                addr: addr.clone(),
                family,
                last_good: String::new(),
                expires,
            });
        }
        Some(addr)
    }

    /// Newest good contacts first, at most [`DHT_CONTACT_MAX_PER_FAMILY`] each.
    fn trim(&mut self) {
        let (mut v4, mut v6): (Vec<DhtContact>, Vec<DhtContact>) = std::mem::take(&mut self.contacts)
            .into_iter()
            .partition(|c| c.family != "ipv6");
        v4.sort_by(|a, b| b.last_good.cmp(&a.last_good));
        v6.sort_by(|a, b| b.last_good.cmp(&a.last_good));
        v4.truncate(DHT_CONTACT_MAX_PER_FAMILY);
        v6.truncate(DHT_CONTACT_MAX_PER_FAMILY);
        v4.extend(v6);
        self.contacts = v4;
    }

    pub fn contacts(&self) -> &[DhtContact] {
        &self.contacts
    }

    pub fn contacts_mut(&mut self) -> &mut Vec<DhtContact> {
        &mut self.contacts
    }

    pub fn persist(&mut self, base_dir: &Path) {
        self.gen += 1;
        let file_payload = DhtContactFile {
            contacts: self.contacts.clone(),
        };
        let data = match serde_json::to_vec(&file_payload) {
            Ok(d) => d,
            Err(_) => return,
        };
        write_atomic(&dht_contacts_path(base_dir), &data);
    }

    /// How many times the file was written (diagnostics and tests).
    pub fn write_count(&self) -> u64 {
        self.gen
    }

    pub fn load(&mut self, base_dir: &Path) {
        let path = dht_contacts_path(base_dir);
        let data = match fs::read(&path) {
            Ok(d) => d,
            Err(_) => return,
        };
        if data.len() as i64 > DHT_CONTACT_MAX_LOAD_BYTES {
            return;
        }
        let file_payload: DhtContactFile = match serde_json::from_slice(&data) {
            Ok(p) => p,
            Err(_) => return,
        };
        let now = SystemTime::now();
        let mut kept = Vec::new();
        for mut c in file_payload.contacts {
            let addr = match is_valid_peer_addr(&c.addr) {
                Some(a) => a,
                None => continue,
            };
            let family = match addr.ip() {
                IpAddr::V4(_) => "ipv4",
                IpAddr::V6(_) => "ipv6",
            };
            let count = kept
                .iter()
                .filter(|x: &&DhtContact| x.family == family)
                .count();
            if count >= DHT_CONTACT_MAX_PER_FAMILY {
                continue;
            }
            c.family = family.to_string();
            if let Some(exp) = parse_time(&c.expires) {
                if exp > now {
                    kept.push(c);
                }
            }
        }
        self.contacts = kept;
    }
}

// ---------------------------------------------------------------- resume window

pub fn save_resume_window(
    base_dir: &Path,
    meta: &ResumeWindowMeta,
    data: &[u8],
) -> StorageResult<()> {
    if meta.length <= 0 || data.len() as i64 != meta.length || meta.length > RESUME_WINDOW_MAX_BYTES
    {
        return Err(StorageError::Other("invalid resume window payload".into()));
    }
    let dir = resume_window_dir(base_dir, &meta.info_hash);
    fs::create_dir_all(&dir)?;

    let raw_meta = serde_json::to_vec(meta)
        .map_err(|e| StorageError::Other(format!("serialize resume meta: {}", e)))?;
    let final_path = dir.join("window.bin");
    let tmp_path = dir.join(format!(".window-tmp-{}", std::process::id()));

    let mut f = OpenOptions::new()
        .create(true)
        .truncate(true)
        .write(true)
        .open(&tmp_path)?;
    let hdr = (raw_meta.len() as u32).to_be_bytes();
    f.write_all(&hdr)?;
    f.write_all(&raw_meta)?;
    f.write_all(data)?;
    f.sync_all()?;
    drop(f);

    fs::rename(tmp_path, final_path)?;
    let _ = fs::remove_file(dir.join("window.json"));
    Ok(())
}

pub fn load_resume_window(
    base_dir: &Path,
    info_hash: &str,
) -> StorageResult<(ResumeWindowMeta, Vec<u8>)> {
    let path = resume_window_dir(base_dir, info_hash).join("window.bin");
    let mut f = File::open(&path)?;
    let mut hdr = [0u8; 4];
    f.read_exact(&mut hdr)?;
    let meta_len = u32::from_be_bytes(hdr) as usize;
    if meta_len == 0 || meta_len > (64 << 10) {
        return Err(StorageError::Other("invalid resume window header".into()));
    }
    let mut raw_meta = vec![0u8; meta_len];
    f.read_exact(&mut raw_meta)?;

    let meta: ResumeWindowMeta = serde_json::from_slice(&raw_meta)
        .map_err(|e| StorageError::Other(format!("invalid resume window json: {}", e)))?;
    if meta.version != RESUME_WINDOW_VERSION
        || meta.info_hash != info_hash
        || meta.length <= 0
        || meta.length > RESUME_WINDOW_MAX_BYTES
        || meta.checksum.len() != 40
    {
        return Err(StorageError::Other("invalid resume window meta".into()));
    }
    if let Some(exp) = parse_time(&meta.expires) {
        if exp <= SystemTime::now() {
            return Err(StorageError::Other("resume window expired".into()));
        }
    }

    let mut data = Vec::with_capacity(meta.length as usize);
    f.read_to_end(&mut data)?;
    if data.len() as i64 != meta.length || resume_checksum(&data) != meta.checksum {
        return Err(StorageError::Other(
            "checksum mismatch in resume window".into(),
        ));
    }
    Ok((meta, data))
}

pub fn delete_resume_window(base_dir: &Path, info_hash: &str) -> StorageResult<()> {
    let dir = resume_window_dir(base_dir, info_hash);
    let _ = fs::remove_dir_all(dir);
    Ok(())
}

pub fn clear_cache_categories(base_dir: &Path, categories: &[String]) -> StorageResult<()> {
    if categories.is_empty() {
        return Err(StorageError::Other("no categories".into()));
    }
    for c in categories {
        match c.as_str() {
            "startup" => {
                let p = base_dir.join(".startup");
                let _ = fs::remove_dir_all(p);
            }
            "resume" => {
                let p = base_dir.join(".cache").join("resume");
                let _ = fs::remove_dir_all(p);
            }
            "peers" => {
                let p = peer_hints_path(base_dir);
                let _ = fs::remove_file(p);
            }
            "dht" => {
                let p = dht_contacts_path(base_dir);
                let _ = fs::remove_file(p);
            }
            other => {
                return Err(StorageError::Other(format!(
                    "invalid cache category \"{}\"",
                    other
                )));
            }
        }
    }
    Ok(())
}
