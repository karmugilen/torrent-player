//! Multi-peer swarm playback integration tests ported faithfully from `engine-go/direct_playback_test.go`.
//!
//! Tests Direct Play seeking beyond RAM budget and Claude seek with slow and fast seeds.

mod support;

use std::net::SocketAddr;
use std::os::unix::io::AsRawFd;
use std::time::{Duration, Instant};

use base64::Engine as _;
use serde_json::json;
use support::TestEngine;

/// Helper representing one peer in a local swarm (seed or leech).
struct LocalSwarmPeer {
    engine: TestEngine,
    id: String,
    _data_file: Option<std::fs::File>,
}

impl LocalSwarmPeer {
    fn new(torrent_b64: &str, data: &[u8], seed: bool, stream_cache_bytes: usize) -> Self {
        let engine = TestEngine::new();
        // The policy sampler applies the global RAM setting to stream storage.
        // Set it as well as configure's cache so this actually crosses the RAM bound.
        engine.post_settings(&json!({"ramCacheBytes": stream_cache_bytes}).to_string());

        let (code, raw) = engine.dispatch(
            "POST",
            "/add",
            &json!({"prepare": true, "torrentData": torrent_b64}).to_string(),
        );
        assert_eq!(code, 200, "add: {}", String::from_utf8_lossy(&raw));
        let added: serde_json::Value = serde_json::from_slice(&raw).unwrap();
        let id = added["id"].as_str().unwrap().to_owned();

        let (configure_req, data_file) = if seed {
            let (code, response) = engine.dispatch(
                "POST", "/settings",
                // This fixture must seed across repeated reads and duplicate requests.
                &json!({"seedingEnabled": true, "seedingAllowed": true, "seedRatioMilli": 10000}).to_string(),
            );
            assert_eq!(code, 200, "seed settings: {}", String::from_utf8_lossy(&response));
            let file_path = engine.download_dir.join("seed_payload.dat");
            let f = std::fs::OpenOptions::new()
                .create(true).truncate(true).read(true).write(true)
                .open(&file_path).expect("create seed file");
            let fd = f.as_raw_fd();
            let req = json!({
                "id": id,
                "descriptors": [fd],
                "storageMode": "download",
                "selected": [0],
            });
            (req, Some(f))
        } else {
            let req = json!({
                "id": id,
                "descriptors": [null],
                "storageMode": "stream",
                "streamCacheBytes": stream_cache_bytes,
                "selected": [0],
            });
            (req, None)
        };

        let (code, resp) = engine.dispatch("POST", "/configure", &configure_req.to_string());
        assert_eq!(code, 200, "configure: {}", String::from_utf8_lossy(&resp));

        if seed {
            let num_pieces = {
                let records = engine.server.records.read();
                let rec = records.get(&id).unwrap().read();
                rec.torrent.num_pieces()
            };
            for p in 0..num_pieces {
                support::write_verified_piece(&engine, &id, data, p as usize);
            }
        }

        Self {
            engine,
            id,
            _data_file: data_file,
        }
    }

    fn add_peer(&self, addr: SocketAddr) {
        let records = self.engine.server.records.read();
        let rec = records.get(&self.id).unwrap().read();
        rec.torrent.add_peers(vec![wt_types::PeerInfo {
            id: None,
            addr,
            source: wt_types::PeerSource::Tracker,
            supports_encryption: false,
            pex: wt_types::PexFlags::default(),
            trusted: false,
        }]);
    }

    fn wait_for_peer_connection(&self, timeout: Duration) {
        let start = Instant::now();
        loop {
            let conns = {
                let records = self.engine.server.records.read();
                let rec = records.get(&self.id).unwrap().read();
                rec.torrent.peer_conns()
            };
            if !conns.is_empty() {
                return;
            }
            if start.elapsed() > timeout {
                panic!("timed out waiting for peer connection");
            }
            std::thread::sleep(Duration::from_millis(10));
        }
    }

    fn close(&self) {
        self.engine.close();
    }
}

fn build_40mib_swarm_fixture() -> (Vec<u8>, String) {
    let total = 40 * 1024 * 1024usize;
    let piece_len = 64 * 1024i64;
    let mut data = vec![0u8; total];
    for (i, b) in data.iter_mut().enumerate() {
        *b = (i * 19 + i / (64 << 10)) as u8;
    }
    use sha1::{Digest, Sha1};
    let info = wt_types::Info {
        name: "movie.mp4".into(),
        private: Some(true),
        piece_length: piece_len,
        pieces: data
            .chunks(piece_len as usize)
            .flat_map(|p| Sha1::digest(p).to_vec())
            .collect(),
        files: vec![wt_types::FileInfo {
            length: total as i64,
            ..Default::default()
        }],
        ..Default::default()
    };
    let torrent = wt_meta::encode_metainfo(&wt_types::MetaInfo {
        info_bytes: wt_meta::encode_info(&info).unwrap(),
        ..Default::default()
    })
    .unwrap();
    let encoded = base64::engine::general_purpose::STANDARD.encode(&torrent);
    (data, encoded)
}

#[test]
fn test_direct_play_local_peer_seeks_beyond_ram_budget() {
    // Port of Go `TestDirectPlayLocalPeerSeeksBeyondRAMBudget`.
    let (data, torrent_b64) = build_40mib_swarm_fixture();

    let seed = LocalSwarmPeer::new(&torrent_b64, &data, true, 16 << 20);
    let leech = LocalSwarmPeer::new(&torrent_b64, &data, false, 16 << 20);

    // Verify Direct Play scheduled no full-file download priority
    {
        let records = leech.engine.server.records.read();
        let rec = records.get(&leech.id).unwrap().read();
        let prio = rec.torrent.files()[0].priority();
        assert_eq!(
            prio,
            wt_types::PiecePriority::None,
            "direct play scheduled full file"
        );
    }

    // Connect leech to seed
    for addr in seed.engine.server.client.listen_addrs() {
        leech.add_peer(addr);
    }
    leech.wait_for_peer_connection(Duration::from_secs(5));

    let p = leech
        .engine
        .open_playback(&leech.id, 0)
        .expect("open_playback");

    for offset in [0, 25 << 20, 4 << 20, 32 << 20, 4 << 20] {
        println!("reading Direct Play at {} MiB", offset >> 20);
        let mut got = vec![0u8; 8 << 20];
        let p_clone = p.clone();
        let (tx, rx) = std::sync::mpsc::channel();
        std::thread::spawn(move || {
            let res = p_clone.read_at(&mut got, offset);
            let _ = tx.send((res, got));
        });

        let (res, got) = rx
            .recv_timeout(Duration::from_secs(20))
            .unwrap_or_else(|_| {
                let records = leech.engine.server.records.read();
                let rec = records.get(&leech.id).unwrap().read();
                let storage = leech
                    .engine
                    .server
                    .storage
                    .get_storage(&rec.info_hash)
                    .unwrap();
                eprintln!(
                    "[DEBUG-play] peers={:?} dirty={:?}",
                    rec.torrent.peer_conns(),
                    rec.torrent.inner.dirty_chunks
                );
                panic!(
                    "read stalled at {offset}: stats={:?} cache={} max={} window={:?} pieces={:?}",
                    rec.torrent.stats(),
                    storage.cache_bytes(),
                    storage.max_cache_bytes(),
                    p.window_snapshot(),
                    rec.torrent.piece_state_runs()
                );
            });
        let n = res.expect("read_at");
        assert_eq!(n, got.len(), "short read at offset {offset}");
        assert_eq!(
            &got[..],
            &data[offset as usize..offset as usize + got.len()],
            "incorrect bytes after seek to {offset}"
        );
    }

    p.close();
    leech.close();
    seed.close();
}

#[test]
fn test_claude_seek_with_slow_and_fast_seed() {
    // Port of Go `TestClaudeSeekWithSlowAndFastSeed`.
    let (data, torrent_b64) = build_40mib_swarm_fixture();

    for claude in [false, true] {
        let slow_seed = LocalSwarmPeer::new(&torrent_b64, &data, true, 16 << 20);
        let fast_seed = LocalSwarmPeer::new(&torrent_b64, &data, true, 16 << 20);

        // Throttle slow seed to 48 KiB/s
        let (code, resp) = slow_seed.engine.dispatch(
            "POST",
            "/settings",
            &json!({"uploadRateBytesSec": 48 * 1024}).to_string(),
        );
        assert_eq!(
            code,
            200,
            "slow seed settings: {}",
            String::from_utf8_lossy(&resp)
        );

        let leech = LocalSwarmPeer::new(&torrent_b64, &data, false, 16 << 20);

        if claude {
            let (code, resp) =
                leech
                    .engine
                    .dispatch("POST", "/settings", r#"{"claudeSeekMode":true}"#);
            assert_eq!(
                code,
                200,
                "enable claude seek: {}",
                String::from_utf8_lossy(&resp)
            );
        }

        // Slow seed connects first so it is offered opening requests
        for addr in slow_seed.engine.server.client.listen_addrs() {
            leech.add_peer(addr);
        }
        leech.wait_for_peer_connection(Duration::from_secs(5));

        std::thread::sleep(Duration::from_millis(300));

        // Fast seed connects second
        for addr in fast_seed.engine.server.client.listen_addrs() {
            leech.add_peer(addr);
        }

        let p = leech
            .engine
            .open_playback(&leech.id, 0)
            .expect("open_playback");
        let start = Instant::now();

        for &offset in &[0i64, 20 << 20, 6 << 20, 33 << 20, 12 << 20, 27 << 20] {
            let mut got = vec![0u8; 1 << 20];
            let p_clone = p.clone();
            let (tx, rx) = std::sync::mpsc::channel();
            std::thread::spawn(move || {
                let res = p_clone.read_at(&mut got, offset);
                let _ = tx.send((res, got));
            });

            let (res, got) = rx
                .recv_timeout(Duration::from_secs(60))
                .unwrap_or_else(|_| panic!("read at {offset} stalled"));
            let n = res.expect("read_at");
            assert_eq!(n, got.len(), "read at {offset} returned short");
            assert_eq!(
                &got[..],
                &data[offset as usize..offset as usize + got.len()],
                "incorrect bytes after seek to {offset}"
            );
        }

        println!("claude={claude} total elapsed: {:?}", start.elapsed());

        p.close();
        leech.close();
        fast_seed.close();
        slow_seed.close();
    }
}

/// After Direct Play RAM eviction, dirty chunks for a partial piece must be
/// cleared so the scheduler requests them again (Go errStreamEvicted).
#[test]
fn evicted_partial_stream_piece_becomes_requestable_again() {
    use wt_core::peer_conn::PeerTorrent;
    let (data, torrent_b64) = build_40mib_swarm_fixture();
    let peer = LocalSwarmPeer::new(&torrent_b64, &data, false, 16 << 20);
    let torrent = peer
        .engine
        .server
        .records
        .read()
        .get(&peer.id)
        .unwrap()
        .read()
        .torrent
        .clone();
    let storage = peer
        .engine
        .server
        .storage
        .get_storage(&torrent.info_hash().to_hex())
        .unwrap();
    let chunk = vec![7; 16 << 10];
    PeerTorrent::write_chunk(torrent.inner.as_ref(), 100, 0, &chunk).unwrap();
    PeerTorrent::mark_chunk_dirty(torrent.inner.as_ref(), 400);
    let mut byte = [0];
    assert_eq!(storage.piece_at(100).read_at(&mut byte, 0).unwrap(), 1);
    for piece in 200..500 {
        PeerTorrent::write_chunk(torrent.inner.as_ref(), piece, 0, &chunk).unwrap();
        PeerTorrent::mark_chunk_dirty(torrent.inner.as_ref(), piece * 4);
    }
    assert!(
        storage.piece_at(100).read_at(&mut byte, 0).is_err(),
        "fixture must evict the partial piece"
    );
    torrent.update_piece_completion(100);
    assert!(
        !PeerTorrent::chunk_dirty(torrent.inner.as_ref(), 400),
        "an evicted partial block must be downloaded again rather than waiting forever"
    );
    peer.close();
}

/// Smart buffer: the playing episode loads to its end, spare RAM takes the next
/// one (its subtitles first), nothing is fetched while full, and a lower limit
/// frees RAM at once without touching the playing episode.
#[test]
fn smart_buffer_fills_rests_refills_and_shrinks() {
    const MIB: i64 = 1 << 20;
    let files = [("Ep 1.mkv", 24 * MIB), ("Ep 2.mkv", 60 * MIB), ("Ep 2.en.srt", 200 << 10)];
    let (torrent, data, _) = support::build_multi_file_torrent("Show", 256 << 10, &files);
    // Private: no public trackers or DHT for the fixture.
    let (meta, mut info) = wt_meta::parse_torrent(&torrent).unwrap();
    info.private = Some(true);
    let torrent = wt_meta::encode_metainfo(&wt_types::MetaInfo {
        info_bytes: wt_meta::encode_info(&info).unwrap(),
        ..meta
    }).unwrap();
    let torrent_b64 = base64::engine::general_purpose::STANDARD.encode(&torrent);

    let setup = |seed: bool| {
        let engine = TestEngine::new();
        let (code, raw) = engine.dispatch("POST", "/add",
            &json!({"prepare": true, "torrentData": torrent_b64}).to_string());
        assert_eq!(code, 200, "{}", String::from_utf8_lossy(&raw));
        let id = serde_json::from_slice::<serde_json::Value>(&raw).unwrap()["id"].as_str().unwrap().to_owned();
        let mut keep = Vec::new();
        let mut descriptors = vec![serde_json::Value::Null; files.len()];
        if seed {
            engine.post_settings(&json!({"seedingEnabled": true, "seedingAllowed": true, "seedRatioMilli": 10000}).to_string());
            for (i, d) in descriptors.iter_mut().enumerate() {
                let f = std::fs::OpenOptions::new().create(true).truncate(true).read(true).write(true)
                    .open(engine.download_dir.join(format!("seed{i}"))).unwrap();
                *d = json!(f.as_raw_fd());
                keep.push(f);
            }
        } else {
            engine.post_settings(&json!({"ramCacheBytes": 64 * MIB, "smartBuffer": true}).to_string());
        }
        let (code, raw) = engine.dispatch("POST", "/configure", &json!({
            "id": id, "descriptors": descriptors, "selected": [0, 1, 2],
            "storageMode": if seed { "download" } else { "stream" }, "streamCacheBytes": 64 * MIB,
        }).to_string());
        assert_eq!(code, 200, "{}", String::from_utf8_lossy(&raw));
        if seed {
            let n = engine.server.records.read().get(&id).unwrap().read().torrent.num_pieces();
            for p in 0..n {
                support::write_verified_piece(&engine, &id, &data, p as usize);
            }
        }
        (LocalSwarmPeer { engine, id, _data_file: None }, keep)
    };
    let (seed, _files) = setup(true);
    let (leech, _) = setup(false);
    for addr in seed.engine.server.client.listen_addrs() {
        leech.add_peer(addr);
    }
    leech.wait_for_peer_connection(Duration::from_secs(5));
    let (code, raw) = leech.engine.dispatch("POST", "/play",
        &json!({"id": leech.id, "fileIndex": 0, "nextFileIndex": 1, "boost": true, "adaptiveBuffer": true}).to_string());
    assert_eq!(code, 200, "{}", String::from_utf8_lossy(&raw));

    let p = leech.engine.open_playback(&leech.id, 0).unwrap();
    let view = || -> serde_json::Value {
        let (_, raw) = leech.engine.dispatch("GET", &format!("/torrent/{}", leech.id), "");
        serde_json::from_slice(&raw).unwrap()
    };
    let read = |offset: i64| {
        let mut buf = vec![0u8; 64 << 10];
        let n = p.read_at(&mut buf, offset).unwrap();
        assert_eq!(buf[..n], data[offset as usize..offset as usize + n]);
    };
    // Play slowly through `from..` until `done`.
    let play_until = |from: i64, what: &str, done: &dyn Fn(&serde_json::Value) -> bool| -> (i64, serde_json::Value) {
        let start = Instant::now();
        let mut at = from;
        loop {
            read(at);
            at += 64 << 10;
            let v = view();
            if done(&v) {
                return (at, v);
            }
            assert!(start.elapsed() < Duration::from_secs(40), "{what}: {}", v["buffer"]);
            std::thread::sleep(Duration::from_millis(100));
        }
    };
    for at in (0..8 * MIB).step_by(64 << 10) {
        read(at);
    }
    let (at, v) = play_until(8 * MIB, "fill", &|v| v["buffer"]["resting"] == true);
    let b = &v["buffer"];
    assert_eq!(b["nextFileIndex"], 1);
    assert!(b["aheadBytes"].as_i64().unwrap() >= 24 * MIB - at - 2 * MIB, "current episode is whole: {b}");
    assert!(b["nextBytes"].as_i64().unwrap() > 20 * MIB, "spare RAM holds the next episode: {b}");
    assert!(b["usedBytes"].as_i64().unwrap() <= 64 * MIB, "{b}");
    let complete = |piece: i64| leech.engine.server.records.read().get(&leech.id).unwrap().read()
        .torrent.piece_complete(piece as u32);
    assert!(complete(84 * MIB / (256 << 10)), "next episode's subtitles are ready");

    // Resting: playing on fetches nothing more of the next episode.
    let held = b["nextBytes"].as_i64().unwrap();
    let mut at = at;
    while at < 15 * MIB {
        read(at);
        at += 64 << 10;
    }
    std::thread::sleep(Duration::from_millis(1200));
    read(at);
    let b = view()["buffer"].clone();
    assert_eq!(b["resting"], true, "{b}");
    assert!(b["nextBytes"].as_i64().unwrap() <= held + MIB, "{b} held {held}");

    // Less RAM: freed now, from the next episode, never the playing one.
    leech.engine.post_settings(&json!({"ramCacheBytes": 24 * MIB}).to_string());
    let b = view()["buffer"].clone();
    assert!(b["usedBytes"].as_i64().unwrap() <= 24 * MIB, "{b}");
    assert!(b["aheadBytes"].as_i64().unwrap() >= 24 * MIB - at - 2 * MIB, "{b}");

    // More RAM again, and run down: it refills.
    leech.engine.post_settings(&json!({"ramCacheBytes": 64 * MIB}).to_string());
    let (_, v) = play_until(at, "refill", &|v| v["buffer"]["nextBytes"].as_i64().unwrap() > 25 * MIB);
    assert!(v["buffer"]["usedBytes"].as_i64().unwrap() <= 64 * MIB);
    p.close();

    // The next episode starts from RAM, with nobody connected.
    seed.close();
    leech.engine.dispatch("POST", "/play", &json!({"id": leech.id, "fileIndex": 1, "boost": true}).to_string());
    let next = leech.engine.open_playback(&leech.id, 1).unwrap();
    let start = Instant::now();
    for at in (0..16 * MIB).step_by(1 << 20) {
        let mut buf = vec![0u8; 1 << 20];
        let n = next.read_at(&mut buf, at).unwrap();
        let abs = (24 * MIB + at) as usize;
        assert_eq!(buf[..n], data[abs..abs + n]);
    }
    assert!(start.elapsed() < Duration::from_secs(5));
    next.close();
    leech.close();
}

#[test]
fn next_episode_starter_loads_before_the_current_one_ends() {
    const MIB: i64 = 1 << 20;
    let files = [("Ep 1.mkv", 120 * MIB), ("Ep 2.mkv", 60 * MIB), ("Ep 2.en.srt", 200 << 10)];
    let (torrent, data, _) = support::build_multi_file_torrent("Show", 256 << 10, &files);
    // Private: no public trackers or DHT for the fixture.
    let (meta, mut info) = wt_meta::parse_torrent(&torrent).unwrap();
    info.private = Some(true);
    let torrent = wt_meta::encode_metainfo(&wt_types::MetaInfo {
        info_bytes: wt_meta::encode_info(&info).unwrap(),
        ..meta
    }).unwrap();
    let torrent_b64 = base64::engine::general_purpose::STANDARD.encode(&torrent);

    let setup = |seed: bool| {
        let engine = TestEngine::new();
        let (code, raw) = engine.dispatch("POST", "/add",
            &json!({"prepare": true, "torrentData": torrent_b64}).to_string());
        assert_eq!(code, 200, "{}", String::from_utf8_lossy(&raw));
        let id = serde_json::from_slice::<serde_json::Value>(&raw).unwrap()["id"].as_str().unwrap().to_owned();
        let mut keep = Vec::new();
        let mut descriptors = vec![serde_json::Value::Null; files.len()];
        if seed {
            engine.post_settings(&json!({"seedingEnabled": true, "seedingAllowed": true, "seedRatioMilli": 10000}).to_string());
            for (i, d) in descriptors.iter_mut().enumerate() {
                let f = std::fs::OpenOptions::new().create(true).truncate(true).read(true).write(true)
                    .open(engine.download_dir.join(format!("seed{i}"))).unwrap();
                *d = json!(f.as_raw_fd());
                keep.push(f);
            }
        } else {
            engine.post_settings(&json!({"ramCacheBytes": 64 * MIB, "smartBuffer": true}).to_string());
        }
        let (code, raw) = engine.dispatch("POST", "/configure", &json!({
            "id": id, "descriptors": descriptors, "selected": [0, 1, 2],
            "storageMode": if seed { "download" } else { "stream" }, "streamCacheBytes": 64 * MIB,
        }).to_string());
        assert_eq!(code, 200, "{}", String::from_utf8_lossy(&raw));
        if seed {
            let n = engine.server.records.read().get(&id).unwrap().read().torrent.num_pieces();
            for p in 0..n {
                support::write_verified_piece(&engine, &id, &data, p as usize);
            }
        }
        (LocalSwarmPeer { engine, id, _data_file: None }, keep)
    };
    let (seed, _files) = setup(true);
    let (leech, _) = setup(false);
    for addr in seed.engine.server.client.listen_addrs() {
        leech.add_peer(addr);
    }
    leech.wait_for_peer_connection(Duration::from_secs(5));
    let (code, raw) = leech.engine.dispatch("POST", "/play",
        &json!({"id": leech.id, "fileIndex": 0, "nextFileIndex": 1, "boost": true, "adaptiveBuffer": true}).to_string());
    assert_eq!(code, 200, "{}", String::from_utf8_lossy(&raw));

    let p = leech.engine.open_playback(&leech.id, 0).unwrap();
    let view = || -> serde_json::Value {
        let (_, raw) = leech.engine.dispatch("GET", &format!("/torrent/{}", leech.id), "");
        serde_json::from_slice(&raw).unwrap()
    };
    let read = |offset: i64| {
        let mut buf = vec![0u8; 64 << 10];
        let n = p.read_at(&mut buf, offset).unwrap();
        assert_eq!(buf[..n], data[offset as usize..offset as usize + n]);
    };
    // Play slowly through `from..` until `done`.
    let play_until = |from: i64, what: &str, done: &dyn Fn(&serde_json::Value) -> bool| -> (i64, serde_json::Value) {
        let start = Instant::now();
        let mut at = from;
        loop {
            read(at);
            at += 64 << 10;
            let v = view();
            if done(&v) {
                return (at, v);
            }
            assert!(start.elapsed() < Duration::from_secs(40), "{what}: {}", v["buffer"]);
            std::thread::sleep(Duration::from_millis(100));
        }
    };
    for at in (0..8 * MIB).step_by(64 << 10) {
        read(at);
    }
    let complete = |abs: i64| leech.engine.server.records.read().get(&leech.id).unwrap().read()
        .torrent.piece_complete((abs / (256 << 10)) as u32);
    // Front, back and subtitles of the next episode.
    let starter = [120 * MIB, 123 * MIB, 178 * MIB, 180 * MIB - 1, 180 * MIB];
    let (at, v) = play_until(8 * MIB, "starter", &|v| v["buffer"]["resting"] == true
        && v["buffer"]["aheadBytes"].as_i64().unwrap() > 40 * MIB && starter.iter().all(|&abs| complete(abs)));
    let b = &v["buffer"];
    assert!(at < 40 * MIB, "long before the end: {at}");
    assert_eq!(b["nextFileIndex"], 1);
    assert!(!complete(150 * MIB), "the middle waits for the current episode: {b}");
    let used = b["usedBytes"].as_i64().unwrap();
    assert!(used <= 64 * MIB, "{b}");
    // Nearly all of it is for what comes: the rest of this episode and the next one's start.
    let ahead = b["aheadBytes"].as_i64().unwrap() + b["nextBytes"].as_i64().unwrap();
    assert!(ahead >= 64 * MIB * 85 / 100, "{b}");

    // Next pressed in the middle: it starts from RAM, with nobody connected.
    p.close();
    seed.close();
    leech.engine.dispatch("POST", "/play", &json!({"id": leech.id, "fileIndex": 1, "nextFileIndex": 0, "boost": true, "adaptiveBuffer": true}).to_string());
    let next = leech.engine.open_playback(&leech.id, 1).unwrap();
    let start = Instant::now();
    for at in [0, 58 * MIB].into_iter().chain((0..4 * MIB).step_by(256 << 10)) {
        let mut buf = vec![0u8; 256 << 10];
        let n = next.read_at(&mut buf, at).unwrap();
        let abs = (120 * MIB + at) as usize;
        assert_eq!(buf[..n], data[abs..abs + n]);
    }
    assert!(start.elapsed() < Duration::from_secs(5));

    // Playing on: the previous episode leaves the RAM.
    let start = Instant::now();
    let (mut buf, mut at) = (vec![0u8; 8 << 10], 3 * MIB);
    while view()["buffer"]["usedBytes"].as_i64().unwrap_or(i64::MAX) > 20 * MIB {
        assert!(start.elapsed() < Duration::from_secs(12), "{}", view()["buffer"]);
        next.read_at(&mut buf, at).unwrap();
        at += buf.len() as i64;
        std::thread::sleep(Duration::from_millis(200));
    }
    assert!(complete(123 * MIB), "the playing episode stays");
    next.close();
    leech.close();
}
