//! Server policy regressions; no public swarm or peer traffic is needed.
use super::*;

pub(super) fn test_server() -> (tempfile::TempDir, Arc<EngineServer>) {
    let root = "/home/kar/.cache/wt-tmp/codex-engine";
    std::fs::create_dir_all(root).unwrap();
    let dir = tempfile::tempdir_in(root).unwrap();
    let server = EngineServer::new_with_config(0, dir.path(), 55, |config| {
        config.no_dht = true;
        config.disable_utp = true;
        config.disable_webtorrent = true;
        config.dial_for_peer_conns = false;
    })
    .unwrap();
    (dir, server)
}

fn add_torrent(server: &EngineServer) -> Arc<RwLock<TorrentRecord>> {
    let info_bytes = wt_meta::encode_info(&wt_types::Info {
        name: "policy.bin".into(),
        piece_length: 16384,
        pieces: vec![0; 40],
        files: vec![wt_types::FileInfo {
            length: 32768,
            ..Default::default()
        }],
        ..Default::default()
    })
    .unwrap();
    let hash = wt_meta::info_hash_v1(&info_bytes).to_hex();
    let bytes = wt_meta::encode_metainfo(&wt_types::MetaInfo {
        info_bytes,
        ..Default::default()
    })
    .unwrap();
    let data = base64::Engine::encode(&base64::engine::general_purpose::STANDARD, bytes);
    assert_eq!(
        server
            .request(
                "POST",
                "/add",
                &json!({"prepare":true,"torrentData":data}).to_string()
            )
            .0,
        200
    );
    let rec = server.records_by_hash.read().get(&hash).unwrap().clone();
    {
        let mut record = rec.write();
        record.configured = true;
        record.selected = vec![0];
        server.apply_transfer_state(&mut record);
    }
    rec
}

fn settings(server: &EngineServer, body: serde_json::Value) -> serde_json::Value {
    let (status, response) = server.request("POST", "/settings", &body.to_string());
    assert_eq!(status, 200, "{}", String::from_utf8_lossy(&response));
    serde_json::from_slice(&response).unwrap()
}

#[test]
fn connection_defaults_scale_half_open_with_max_peers() {
    let (_dir, server) = test_server();
    let config = &server.client.inner.config;
    assert_eq!(config.established_conns_per_torrent, 55);
    assert_eq!(config.half_open_conns_per_torrent, 55);
    assert_eq!(config.total_half_open_conns, 110);
    assert_eq!(
        server
            .client
            .inner
            .half_open_conns_per_torrent
            .load(Ordering::Relaxed),
        55
    );
    assert_eq!(config.nominal_dial_timeout, Duration::from_secs(8));
    assert_eq!(config.min_dial_timeout, Duration::from_secs(2));
    assert_eq!(config.handshakes_timeout, Duration::from_secs(5));
    assert_eq!(config.dial_rate, 30.0);
    let rec = add_torrent(&server);
    settings(&server, json!({"maxPeers":128}));
    assert_eq!(rec.read().torrent.set_max_established_conns(128), 128);
    assert_eq!(
        server
            .client
            .inner
            .half_open_conns_per_torrent
            .load(Ordering::Relaxed),
        128
    );
    assert_eq!(
        server
            .client
            .inner
            .total_half_open_conns
            .load(Ordering::Relaxed),
        256
    );
    server.close();
}

#[test]
fn rejected_settings_do_not_partially_change_peer_limits() {
    let (_dir, server) = test_server();
    let rec = add_torrent(&server);
    assert_eq!(
        server
            .request("POST", "/settings", r#"{"maxPeers":500,"ramCacheBytes":1}"#)
            .0,
        400
    );
    assert_eq!(server.max_peers.load(Ordering::SeqCst), 55);
    assert_eq!(rec.read().torrent.set_max_established_conns(55), 55);
    server.close();
}

#[test]
fn unrelated_settings_preserve_urgent_piece_demand_and_resting_peer_cap() {
    let (_dir, server) = test_server();
    let rec = add_torrent(&server);
    {
        let mut record = rec.write();
        record
            .torrent
            .set_piece_priority(0, wt_core::PiecePriority::Now);
        record.resting = true;
        record.torrent.set_max_established_conns(0);
    }
    settings(
        &server,
        json!({"maxPeers":88,"dialRatePerSec":40,"ramCacheBytes":33554432}),
    );
    assert_eq!(
        rec.read().torrent.piece_state(0).priority,
        wt_core::PiecePriority::Now
    );
    assert_eq!(rec.read().torrent.set_max_established_conns(0), 0);
    assert_eq!(server.client.inner.dial_limiter.limit(), 40.0);
    assert_eq!(server.client.inner.dial_limiter.burst(), 40);
    server.close();
}

#[test]
fn transfer_settings_ignore_negative_rates_and_keep_go_bursts() {
    let (_dir, server) = test_server();
    settings(
        &server,
        json!({"downloadRateBytesSec":65536,"uploadRateBytesSec":4096}),
    );
    assert_eq!(server.client.inner.download_limiter.burst(), 65536);
    assert_eq!(server.client.inner.upload_limiter.burst(), 4096);
    let reply = settings(
        &server,
        json!({"downloadRateBytesSec":-1,"uploadRateBytesSec":-1}),
    );
    assert_eq!(reply["downloadRateBytesSec"], 65536);
    assert_eq!(reply["uploadRateBytesSec"], 4096);
    settings(
        &server,
        json!({"downloadRateBytesSec":0,"uploadRateBytesSec":0}),
    );
    assert!(server.client.inner.download_limiter.limit().is_infinite());
    assert!(server.client.inner.upload_limiter.limit().is_infinite());
    assert_eq!(server.client.inner.download_limiter.burst(), 65536);
    server.close();
}

#[test]
fn dial_and_seeding_limits_follow_go_bounds() {
    let (_dir, server) = test_server();
    let reply = settings(
        &server,
        json!({"dialRatePerSec":-10,"idleDropMinutes":-1,
        "seedRatioMilli":-1,"seedTimeMinutes":-1}),
    );
    assert_eq!(reply["dialRatePerSec"], 10);
    assert_eq!(reply["idleDropMinutes"], 0);
    // Invalid ratio/time keep engine defaults (2× / 3 hours).
    assert_eq!(reply["seedRatioMilli"], 2000);
    assert_eq!(reply["seedTimeMinutes"], 180);
    let reply = settings(
        &server,
        json!({"dialRatePerSec":999,"idleDropMinutes":999,
        "seedRatioMilli":10000,"seedTimeMinutes":1440}),
    );
    assert_eq!(reply["dialRatePerSec"], 80);
    assert_eq!(reply["idleDropMinutes"], 240);
    assert_eq!(reply["seedRatioMilli"], 10000);
    assert_eq!(reply["seedTimeMinutes"], 1440);
    let reply = settings(
        &server,
        json!({"seedRatioMilli":0,"seedTimeMinutes":0}),
    );
    assert_eq!(reply["seedRatioMilli"], 0);
    assert_eq!(reply["seedTimeMinutes"], 0);
    server.close();
}

#[test]
fn incomplete_selection_keeps_reciprocal_uploads_with_seeding_disabled() {
    let (_dir, server) = test_server();
    let rec = add_torrent(&server);
    settings(
        &server,
        json!({"seedingEnabled":false,"seedingAllowed":false}),
    );
    assert!(!rec
        .read()
        .torrent
        .inner
        .data_upload_disallowed
        .load(Ordering::SeqCst));
    assert!(!rec
        .read()
        .torrent
        .inner
        .data_download_disallowed
        .load(Ordering::SeqCst));
    assert!(!rec.read().seeding);
    settings(&server, json!({"payloadTransfersAllowed":false}));
    assert!(rec
        .read()
        .torrent
        .inner
        .data_upload_disallowed
        .load(Ordering::SeqCst));
    assert!(rec
        .read()
        .torrent
        .inner
        .data_download_disallowed
        .load(Ordering::SeqCst));
    server.close();
}

#[test]
fn checking_selection_never_enables_payload_on_policy_updates() {
    let (_dir, server) = test_server();
    let rec = add_torrent(&server);
    rec.write().checking = true;
    settings(&server, json!({"payloadTransfersAllowed":true}));
    let record = rec.read();
    assert!(record
        .torrent
        .inner
        .data_upload_disallowed
        .load(Ordering::SeqCst));
    assert!(record
        .torrent
        .inner
        .data_download_disallowed
        .load(Ordering::SeqCst));
    assert_eq!(
        record.torrent.piece_state(0).priority,
        wt_core::PiecePriority::None
    );
    drop(record);
    server.close();
}

#[test]
fn control_routes_handle_malformed_and_extreme_inputs_without_panicking() {
    let (_dir, server) = test_server();
    let rec = add_torrent(&server);
    let id = rec.read().id.clone();
    for route in [
        "/add",
        "/play",
        "/file-only",
        "/focus",
        "/configure",
        "/select",
        "/pause",
        "/resume",
        "/remove",
        "/forget-peers",
        "/settings",
        "/network",
        "/bypass",
        "/cache/clear",
    ] {
        for body in [
            "{",
            "null",
            "true",
            "[]",
            "{}",
            r#"{"id":[],"selected":true}"#,
        ] {
            let (code, response) = server.request("POST", route, body);
            assert!((200..500).contains(&code), "{route} {body}: {code}");
            serde_json::from_slice::<serde_json::Value>(&response).unwrap();
        }
    }
    for route in [
        format!("/torrent/{id}"),
        format!("/metadata/{id}"),
        format!("/connections/{id}"),
        format!("/pieces/{id}?maxBuckets=18446744073709551615&begin=18446744073709551615&end=0"),
        format!("/preview-state/{id}?fileIndex=18446744073709551615"),
        "/pieces/missing".into(),
        "/torrent/missing".into(),
        "/not-a-route".into(),
    ] {
        let (code, response) = server.request("GET", &route, "");
        assert!((200..500).contains(&code), "{route}: {code}");
        serde_json::from_slice::<serde_json::Value>(&response).unwrap();
    }
    server.close();
}

#[test]
fn shutdown_closes_preview_without_holding_its_registry_lock() {
    let (_dir, server) = test_server();
    let rec = add_torrent(&server);
    let id = rec.read().id.clone();
    let preview = server.open_preview(&id, 0).unwrap();
    let (done, result) = std::sync::mpsc::channel();
    let worker = server.clone();
    std::thread::spawn(move || { worker.close(); done.send(()).unwrap(); });
    result.recv_timeout(Duration::from_secs(1)).expect("shutdown deadlocked in preview cleanup");
    assert!(preview.is_closed());
}

#[test]
fn direct_play_limits_live_readers_and_releases_closed_slots() {
    let (_dir, server) = test_server();
    let rec = add_torrent(&server);
    rec.write().direct_play = true;
    let id = rec.read().id.clone();
    let mut readers = Vec::new();
    for _ in 0..4 { readers.push(server.open_playback(&id, 0).unwrap()); }
    assert!(server.open_playback(&id, 0).is_err(), "fifth reader must exceed Go's limit");
    readers.pop().unwrap().close();
    server.open_playback(&id, 0).unwrap().close();
    for reader in readers { reader.close(); }
    server.close();
}

/// Answers every HTTP announce with no peers and records its event.
fn event_tracker() -> (String, Arc<Mutex<Vec<String>>>) {
    use std::io::{Read, Write};
    let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let url = format!("http://{}/announce", listener.local_addr().unwrap());
    let events = Arc::new(Mutex::new(Vec::new()));
    let seen = events.clone();
    std::thread::spawn(move || {
        for mut sock in listener.incoming().flatten() {
            let mut buf = [0u8; 4096];
            let n = sock.read(&mut buf).unwrap_or(0);
            let request = String::from_utf8_lossy(&buf[..n]).to_string();
            let event = ["started", "stopped"].into_iter()
                .find(|e| request.contains(&format!("event={e}")))
                .unwrap_or("regular");
            seen.lock().push(event.to_string());
            let body = "d8:intervali1800e5:peers0:e";
            let _ = write!(sock, "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}", body.len());
        }
    });
    (url, events)
}

fn wait_for_event(events: &Mutex<Vec<String>>, event: &str, count: usize) {
    let deadline = Instant::now() + Duration::from_secs(10);
    while events.lock().iter().filter(|e| *e == event).count() < count {
        assert!(Instant::now() < deadline, "wanted {count} {event}: {:?}", events.lock());
        std::thread::sleep(Duration::from_millis(10));
    }
}

/// The control API's whole lifecycle, in both ways the app removes a torrent:
/// Delete (destroyStore) and Drop (kept for the next Play).
#[test]
fn re_added_torrent_announces_again_after_every_kind_of_remove() {
    let (_dir, server) = test_server();
    let (tracker, events) = event_tracker();
    let hash = "c".repeat(40);
    let magnet = format!("magnet:?xt=urn:btih:{hash}&tr={tracker}");
    let add = |magnet: &str| {
        let (code, body) = server.request("POST", "/add", &json!({"torrentId": magnet}).to_string());
        assert_eq!(code, 200);
        serde_json::from_slice::<serde_json::Value>(&body).unwrap()["id"].as_str().unwrap().to_string()
    };

    let mut id = add(&magnet);
    wait_for_event(&events, "started", 1);
    for (round, destroy) in [(2, true), (3, false)] {
        assert_eq!(add(&magnet), id, "adding a live hash keeps its record");
        for (route, paused) in [("/pause", true), ("/resume", false)] {
            assert_eq!(server.request("POST", route, &json!({"id": id}).to_string()).0, 200);
            assert_eq!(server.records_by_hash.read().get(&hash).unwrap().read().paused, paused);
        }
        let body = json!({"id": id, "destroyStore": destroy}).to_string();
        assert_eq!(server.request("POST", "/remove", &body).0, 200);
        assert_eq!(server.request("GET", &format!("/torrent/{id}"), "").0, 404);
        assert_eq!(server.request("POST", "/remove", &body).0, 404);
        wait_for_event(&events, "stopped", round - 1);

        let next = add(&magnet);
        assert_ne!(next, id, "a removed torrent gets a new record");
        id = next;
        assert_eq!(server.request("GET", &format!("/torrent/{id}"), "").0, 200);
        wait_for_event(&events, "started", round);
    }
}

fn add_magnet(server: &EngineServer, magnet: &str) -> Arc<RwLock<TorrentRecord>> {
    let (status, body) = server.request("POST", "/add", &json!({ "torrentId": magnet }).to_string());
    assert_eq!(status, 200, "{}", String::from_utf8_lossy(&body));
    let id = serde_json::from_slice::<serde_json::Value>(&body).unwrap()["id"]
        .as_str()
        .unwrap()
        .to_owned();
    server.record_by_id(&id).unwrap()
}

#[test]
fn trackerless_magnet_gets_public_trackers_before_metadata() {
    let (_dir, server) = test_server();
    server.trackers.set_trackers(vec![
        "udp://public-one.example.com:1337/announce".into(),
        "udp://public-two.example.com:6969/announce".into(),
    ]);
    assert!(!server.trackers.snapshot().is_empty());

    let rec = add_magnet(&server, &format!("magnet:?xt=urn:btih:{}", "1".repeat(40)));
    let rec = rec.read();
    assert!(rec.torrent.info().is_none(), "still waiting for metadata");
    assert!(rec.trackerless);
    assert!(rec.supplemental_trackers > 0);
    let trackers: Vec<String> = rec.torrent.inner.trackers.read().iter().flatten().cloned().collect();
    assert_eq!(trackers.len(), rec.supplemental_trackers, "{trackers:?}");
}

#[test]
fn magnet_with_a_tracker_waits_for_metadata_before_supplementing() {
    let (_dir, server) = test_server();
    server.trackers.set_trackers(vec!["udp://public-one.example.com:1337/announce".into()]);
    // Could be a BEP 27 private torrent: its private flag is in the metadata.
    let magnet = format!(
        "magnet:?xt=urn:btih:{}&tr={}",
        "2".repeat(40),
        "udp%3A%2F%2Fprivate.example.com%3A80%2Fannounce"
    );
    let rec = add_magnet(&server, &magnet);
    // A periodic refresh before metadata must not supplement either.
    server.refresh_torrent_trackers();
    let rec = rec.read();
    assert!(rec.torrent.info().is_none());
    assert!(!rec.trackerless);
    assert_eq!(rec.supplemental_trackers, 0);
    let trackers: Vec<String> = rec.torrent.inner.trackers.read().iter().flatten().cloned().collect();
    assert_eq!(trackers, vec!["udp://private.example.com:80/announce".to_string()]);

    // Even an unusable supplied tracker (dropped by cleaning) means waiting.
    let magnet = format!(
        "magnet:?xt=urn:btih:{}&tr={}",
        "3".repeat(40),
        "udp%3A%2F%2Fuser%3Apass%40private.example.com%3A80%2Fannounce"
    );
    let rec = add_magnet(&server, &magnet);
    let rec = rec.read();
    assert!(rec.original_trackers.is_empty());
    assert!(!rec.trackerless);
    assert_eq!(rec.supplemental_trackers, 0);
}

/// `files` videos of `pieces` 1 MiB pieces each, all selected, with storage in RAM.
fn add_videos(server: &EngineServer, files: usize, pieces: usize) -> Arc<RwLock<TorrentRecord>> {
    let length = (pieces as i64) << 20;
    let info_bytes = wt_meta::encode_info(&wt_types::Info {
        name: "show".into(),
        piece_length: 1 << 20,
        pieces: vec![0; 20 * files * pieces],
        files: (0..files)
            .map(|i| wt_types::FileInfo {
                path: vec![format!("e{i}.mkv")],
                length,
                torrent_offset: i as i64 * length,
                ..Default::default()
            })
            .collect(),
        ..Default::default()
    })
    .unwrap();
    let hash = wt_meta::info_hash_v1(&info_bytes).to_hex();
    let bytes = wt_meta::encode_metainfo(&wt_types::MetaInfo { info_bytes, ..Default::default() }).unwrap();
    let data = base64::Engine::encode(&base64::engine::general_purpose::STANDARD, bytes);
    let body = json!({"prepare":true,"torrentData":data}).to_string();
    assert_eq!(server.request("POST", "/add", &body).0, 200);
    let rec = server.records_by_hash.read().get(&hash).unwrap().clone();
    {
        let mut record = rec.write();
        record.configured = true;
        record.selected = (0..files).collect();
        record.refresh();
        server.apply_transfer_state(&mut record);
    }
    rec
}

fn priority(rec: &RwLock<TorrentRecord>, piece: u32) -> wt_core::PiecePriority {
    rec.read().torrent.piece_state(piece).priority
}

const BLOCKS_PER_PIECE: i64 = 64;

fn focus_piece(rec: &RwLock<TorrentRecord>) -> Option<i64> {
    rec.read().torrent.inner.request_focus_index().map(|block| i64::from(block) / BLOCKS_PER_PIECE)
}

#[test]
fn reapplying_an_open_gate_changes_nothing() {
    let (_dir, server) = test_server();
    let rec = add_videos(&server, 1, 64);
    let id = rec.read().id.clone();
    let _reader = server.open_playback_at(&id, 0, 20 << 20).unwrap();
    assert_eq!(priority(&rec, 20), wt_core::PiecePriority::Now);
    let mut record = rec.write();
    server.apply_transfer_state(&mut record);
    let before = record.torrent.change_version();
    server.apply_transfer_state(&mut record);
    assert_eq!(record.torrent.change_version(), before, "peers must not be woken or re-planned");
    assert_eq!(record.torrent.piece_state(20).priority, wt_core::PiecePriority::Now);
    drop(record);
    server.close();
}

#[test]
fn overlapping_seek_reader_keeps_focus_and_urgency() {
    let (_dir, server) = test_server();
    let rec = add_videos(&server, 1, 64);
    let id = rec.read().id.clone();
    let old = server.open_playback_at(&id, 0, 10 << 20).unwrap();
    assert_eq!(focus_piece(&rec), Some(10));
    let new = server.open_playback_at(&id, 0, 40 << 20).unwrap();
    assert_eq!(focus_piece(&rec), Some(40), "opening refreshes the old reader too");
    old.refresh_window();
    assert_eq!(focus_piece(&rec), Some(40));
    assert_eq!(priority(&rec, 40), wt_core::PiecePriority::Now, "not capped by the old reader");
    assert!(priority(&rec, 10) <= wt_core::PiecePriority::High);
    old.close();
    assert_eq!(focus_piece(&rec), Some(40));
    assert_eq!(priority(&rec, 40), wt_core::PiecePriority::Now);
    new.close();
    assert_eq!(focus_piece(&rec), None);
    server.close();
}

#[test]
fn playing_an_episode_demotes_the_other_heads() {
    let (_dir, server) = test_server();
    let rec = add_videos(&server, 3, 64);
    let id = rec.read().id.clone();
    assert_eq!(priority(&rec, 0), wt_core::PiecePriority::Now);
    assert_eq!(priority(&rec, 128), wt_core::PiecePriority::Now);
    let reader = server.open_playback_at(&id, 1, 0).unwrap();
    assert_eq!(priority(&rec, 64), wt_core::PiecePriority::Now);
    // Forward window only: the next episode stays High; earlier ones are dropped.
    assert!(
        priority(&rec, 0) < wt_core::PiecePriority::High,
        "earlier episodes are outside the forward startup window"
    );
    assert_eq!(priority(&rec, 128), wt_core::PiecePriority::High);
    reader.close();
    server.direct_play_idle_tick(Instant::now());
    assert_eq!(priority(&rec, 128), wt_core::PiecePriority::Now, "nothing plays any more");
    server.close();
}

#[test]
fn pausing_drops_connections_and_resuming_restores_the_limit() {
    let (_dir, server) = test_server();
    let rec = add_torrent(&server);
    let body = json!({"id": rec.read().id}).to_string();
    let limit = || rec.read().torrent.inner.max_established_conns.load(Ordering::Relaxed);
    assert_eq!(limit(), 55);
    assert_eq!(server.request("POST", "/pause", &body).0, 200);
    assert_eq!(limit(), 0);
    settings(&server, json!({"maxPeers":88}));
    assert_eq!(limit(), 0, "a new limit waits for the resume");
    // An idle Direct Play wake must not reconnect a paused torrent.
    server.direct_play_idle_tick(Instant::now());
    assert_eq!(limit(), 0);
    assert_eq!(server.request("POST", "/resume", &body).0, 200);
    assert_eq!(limit(), 88);
    server.close();
}

#[test]
fn paused_magnet_keeps_peers_until_it_has_metadata() {
    let (_dir, server) = test_server();
    let rec = add_magnet(&server, &format!("magnet:?xt=urn:btih:{}", "4".repeat(40)));
    let body = json!({"id": rec.read().id}).to_string();
    assert_eq!(server.request("POST", "/pause", &body).0, 200);
    assert_eq!(rec.read().torrent.inner.max_established_conns.load(Ordering::Relaxed), 55);
    server.close();
}

#[test]
fn prefetch_is_next_and_a_real_seek_replaces_it() {
    let (_dir, server) = test_server();
    let rec = add_videos(&server, 2, 64);
    let id = rec.read().id.clone();
    let prefetch = |offset: i64| {
        let body = json!({"id": id, "fileIndex": 0, "offset": offset, "length": 4 << 20}).to_string();
        assert_eq!(server.request("POST", "/prefetch", &body).0, 200);
    };
    prefetch(30 << 20);
    assert_eq!(priority(&rec, 30), wt_core::PiecePriority::Next);
    assert_eq!(priority(&rec, 33), wt_core::PiecePriority::Next);
    let reader = server.open_playback_at(&id, 0, 50 << 20).unwrap();
    assert_eq!(priority(&rec, 50), wt_core::PiecePriority::Now);
    assert_eq!(priority(&rec, 30), wt_core::PiecePriority::Normal, "stale prefetch dropped");
    reader.close();
    prefetch(20 << 20);
    let body = json!({"id": id, "fileIndex": 1}).to_string();
    assert_eq!(server.request("POST", "/focus", &body).0, 200);
    assert!(!rec.read().playback_coordinator.has_resume_demand(), "nor does it follow to another episode");
    server.close();
}

#[test]
fn seeking_back_from_the_end_stops_the_next_episode_warm_up() {
    let (_dir, server) = test_server();
    let rec = add_videos(&server, 2, 64);
    let id = rec.read().id.clone();
    {
        let mut record = rec.write();
        record.focused_file = Some(0);
        server.set_next_preload(&mut record, 0, Some(1));
    }
    server.start_next_preload(&id, 0);
    assert!(rec.read().preload_plan.is_active());
    assert_eq!(priority(&rec, 64), wt_core::PiecePriority::Now, "nothing plays yet");
    let _reader = server.open_playback_at(&id, 0, 20 << 20).unwrap();
    assert_eq!(priority(&rec, 20), wt_core::PiecePriority::Now);
    assert!(priority(&rec, 64) <= wt_core::PiecePriority::High, "never level with the playhead");
    let deadline = Instant::now() + Duration::from_secs(5);
    while rec.read().preload_plan.is_active() {
        assert!(Instant::now() < deadline, "warm-up still running");
        std::thread::sleep(Duration::from_millis(5));
    }
    assert_eq!(rec.read().preload_plan.planned_next(), Some(1), "it can start again near the end");
    server.close();
}

#[test]
fn direct_play_prefetches_at_most_two_large_pieces() {
    let (_dir, server) = test_server();
    let rec = add_videos(&server, 1, 64);
    let id = rec.read().id.clone();
    let pieces = |direct_play: bool, piece_length: i64| {
        {
            let mut record = rec.write();
            record.direct_play = direct_play;
            record.piece_length = piece_length;
        }
        let body = json!({"id": id, "fileIndex": 0, "offset": 0, "length": 32 << 20}).to_string();
        let (_, reply) = server.request("POST", "/prefetch", &body);
        serde_json::from_slice::<serde_json::Value>(&reply).unwrap()["pieces"].as_i64().unwrap()
    };
    assert_eq!(pieces(true, 8 << 20), 2);
    assert_eq!(pieces(true, 1 << 20), 32, "small pieces do not crowd the cache");
    assert_eq!(pieces(false, 8 << 20), 4, "downloads keep pieces on disk");
    server.close();
}
