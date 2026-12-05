//! Debounced peer-hint writes and single-write DHT contact snapshots.

mod support;

use std::time::{Duration, Instant};

use wt_storage::{
    dht_contacts_path, peer_hints_path, DhtContactStore, PeerHintStore,
    DHT_CONTACT_MAX_PER_FAMILY, PEER_HINT_FLUSH_DELAY,
};

use support::{peer_info_tcp, test_temp_dir};

const HASH: &str = "0123456789abcdef0123456789abcdef01234567";

#[test]
fn deferred_peer_hints_coalesce_into_one_write() {
    let dir = test_temp_dir("hint_debounce");
    let base = dir.path();
    let mut store = PeerHintStore::new();
    let start = Instant::now();
    for i in 1..=20 {
        assert!(store.remember_peer_hint_deferred(
            HASH,
            &peer_info_tcp(&format!("9.9.9.{i}:6881")),
            false
        ));
    }
    assert!(store.is_dirty());
    assert_eq!(store.write_count(), 0, "handshakes must not write the file");
    assert!(!peer_hints_path(base).exists());

    assert!(!store.flush_due(base, start, PEER_HINT_FLUSH_DELAY), "too early");
    assert!(store.flush_due(base, start + PEER_HINT_FLUSH_DELAY + Duration::from_millis(1), PEER_HINT_FLUSH_DELAY));
    assert_eq!(store.write_count(), 1);
    assert!(!store.is_dirty());
    assert!(!store.flush_if_dirty(base), "nothing left to write");
    assert_eq!(store.write_count(), 1);

    let mut loaded = PeerHintStore::new();
    loaded.load(base);
    assert_eq!(loaded.get_hints(HASH).len(), 20);
}

#[test]
fn deferred_peer_hints_never_store_private_torrents() {
    let dir = test_temp_dir("hint_private");
    let base = dir.path();
    let mut store = PeerHintStore::new();
    assert!(!store.remember_peer_hint_deferred(HASH, &peer_info_tcp("9.9.9.9:6881"), true));
    assert!(!store.is_dirty());
    assert!(store.get_hints(HASH).is_empty());
    assert!(!store.flush_if_dirty(base));
    assert!(!peer_hints_path(base).exists());
}

#[test]
fn shutdown_flush_writes_pending_hints() {
    let dir = test_temp_dir("hint_close");
    let base = dir.path();
    let mut store = PeerHintStore::new();
    store.remember_peer_hint_deferred(HASH, &peer_info_tcp("8.8.4.4:6881"), false);
    assert!(store.flush_if_dirty(base));
    let mut loaded = PeerHintStore::new();
    loaded.load(base);
    assert_eq!(loaded.get_hints(HASH)[0].addr, "8.8.4.4:6881");
}

#[test]
fn dht_batch_writes_once_and_prefers_live_nodes() {
    let dir = test_temp_dir("dht_batch");
    let base = dir.path();
    let mut store = DhtContactStore::new();
    for i in 0..DHT_CONTACT_MAX_PER_FAMILY {
        store.remember_dht_contact(base, &format!("10.0.0.{}:6881", i + 1), None);
    }
    let before = store.write_count();

    let live: Vec<String> = (0..8)
        .map(|i| format!("10.1.0.{}:6881", i + 1))
        .chain(["bogus".to_string(), "127.0.0.1:6881".to_string()])
        .chain(["[2001:db8::1]:6881".to_string()])
        .collect();
    assert_eq!(store.remember_dht_contacts_batch(base, &live), 9);
    assert_eq!(store.write_count(), before + 1, "one snapshot, one write");

    let contacts = store.contacts();
    let v4: Vec<_> = contacts.iter().filter(|c| c.family == "ipv4").collect();
    assert_eq!(v4.len(), DHT_CONTACT_MAX_PER_FAMILY);
    for i in 0..8 {
        let addr = format!("10.1.0.{}:6881", i + 1);
        assert!(v4.iter().any(|c| c.addr == addr), "live node {addr} kept");
    }
    assert!(contacts.iter().all(|c| c.last_good.is_empty()), "never invents lastGood");
    assert!(contacts.iter().any(|c| c.family == "ipv6"));

    let mut loaded = DhtContactStore::new();
    loaded.load(base);
    assert_eq!(loaded.contacts().len(), contacts.len());
    assert!(dht_contacts_path(base).exists());

    let writes = store.write_count();
    assert_eq!(store.remember_dht_contacts_batch(base, Vec::<String>::new()), 0);
    assert_eq!(store.write_count(), writes, "empty snapshot writes nothing");
}
