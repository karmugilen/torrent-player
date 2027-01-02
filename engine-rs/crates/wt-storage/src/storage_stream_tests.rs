//! Direct Play with season packs: lost pieces, startup batches, eviction.
use super::*;
use std::sync::mpsc;
use wt_types::FileInfo;

/// `episodes` videos of `pieces_each` pieces, all selected for Direct Play.
fn season(
    episodes: usize,
    pieces_each: usize,
    piece_length: i64,
    cache: i64,
) -> (tempfile::TempDir, Arc<DocumentTorrentStorage>) {
    let dir = tempfile::tempdir().unwrap();
    let length = pieces_each as i64 * piece_length;
    let info = Info {
        name: "season".into(),
        piece_length,
        pieces: vec![0; episodes * pieces_each * 20],
        files: (0..episodes)
            .map(|i| FileInfo {
                length,
                path: vec![format!("e{i:02}.mkv")],
                torrent_offset: i as i64 * length,
                attr: String::new(),
                pieces_root: None,
            })
            .collect(),
        single_file: false,
        private: None,
        source: String::new(),
        meta_version: 0,
        file_tree_raw: None,
    };
    let st = DocumentTorrentStorage::new(Some(info), InfoHash([6; 20]), dir.path());
    st.set_cache_limit(cache);
    let selected: Vec<usize> = (0..episodes).collect();
    st.attach_direct_play(&vec![None; episodes], &selected).unwrap();
    (dir, st)
}

fn evictions(st: &DocumentTorrentStorage) -> mpsc::Receiver<usize> {
    let (tx, rx) = mpsc::channel();
    let tx = Mutex::new(tx);
    st.set_on_stream_evict(Some(Arc::new(move |p| {
        let _ = tx.lock().send(p);
    })));
    rx
}

fn put(st: &DocumentTorrentStorage, index: usize, byte: u8) {
    let piece = st.piece_at(index);
    piece.write_at(&vec![byte; piece.piece.length as usize], 0).unwrap();
    piece.mark_complete().unwrap();
}

fn wait_saved(st: &DocumentTorrentStorage) {
    let mut inner = st.inner.lock();
    while inner.startup_writing {
        st.startup_drained.wait(&mut inner);
    }
}

/// The read waits instead of failing, the core is told, and a refetched piece plays.
fn assert_recovers(st: &DocumentTorrentStorage, index: usize) {
    let evicted = evictions(st);
    let mut buf = [0u8; 4];
    let abs = index as i64 * 16;
    let (n, ready, result) = st.read_verified_stream(&mut buf, abs);
    assert!(result.is_ok(), "missing piece ended the stream: {result:?}");
    assert_eq!(n, 0);
    let ready = ready.expect("reader can wait");
    assert_eq!(evicted.recv_timeout(Duration::from_secs(5)), Ok(index));
    assert!(!st.piece_complete(index));
    {
        let inner = st.inner.lock();
        assert!(!inner.startup_saved.contains_key(&index));
        assert!(!inner.startup_on_disk.contains_key(&index));
        assert!(!inner.stream_lost.contains_key(&index));
        assert!(inner.stream_watch[&index]);
    }
    // Waiting again is quiet: the piece is requested once.
    assert!(st.read_verified_stream(&mut buf, abs).2.is_ok());
    assert!(evicted.recv_timeout(Duration::from_millis(50)).is_err());

    let generation = ready.generation();
    put(st, index, 9);
    assert_ne!(ready.generation(), generation, "reader not woken");
    assert_eq!(st.read_verified_stream(&mut buf, abs).0, 4);
    assert_eq!(buf, [9; 4]);
}

#[test]
fn completed_piece_missing_from_ram_is_fetched_again() {
    let (_dir, st) = season(1, 8, 16, 1024);
    st.clear_startup_pieces();
    st.set_piece_complete(3, true);
    assert_recovers(&st, 3);
}

#[test]
fn completed_piece_marked_lost_is_fetched_again() {
    let (_dir, st) = season(1, 8, 16, 1024);
    st.clear_startup_pieces();
    put(&st, 3, 1);
    st.inner.lock().stream_lost.insert(3, true);
    assert_recovers(&st, 3);
}

#[test]
fn deleted_or_truncated_startup_file_is_fetched_again() {
    for truncate in [false, true] {
        let (_dir, st) = season(1, 8, 16, 1024);
        put(&st, 0, 1);
        wait_saved(&st);
        let path = st.startup_piece_path(0);
        assert!(path.exists());
        {
            let mut inner = st.inner.lock();
            st.drop_cache_locked(&mut inner, 0);
        }
        let mut buf = [0u8; 4];
        assert_eq!(st.read_verified_stream(&mut buf, 0).0, 4, "served from disk");
        if truncate {
            OpenOptions::new().write(true).open(&path).unwrap().set_len(33).unwrap();
        } else {
            fs::remove_file(&path).unwrap();
        }
        assert_recovers(&st, 0);
    }
}

#[test]
fn closed_storage_still_fails_stream_reads() {
    let (_dir, st) = season(1, 8, 16, 1024);
    st.set_piece_complete(3, true);
    st.close().unwrap();
    let (_, ready, result) = st.read_verified_stream(&mut [0; 4], 48);
    assert!(ready.is_none());
    assert!(matches!(result, Err(StorageError::Closed)));
}

#[test]
fn playing_startup_batch_stays_within_its_budget() {
    const MIB: i64 = 1 << 20;
    // 5% of 64 MiB is 3.2 MiB: no 16 MiB piece fits beside the player.
    let (_dir, st) = season(2, 4, 16 * MIB, 64 * MIB);
    st.set_startup_file(0);
    assert!(st.startup_fetch_pieces(true).is_empty());
    assert_eq!(st.startup_fetch_pieces(false), vec![0], "idle still progresses");

    let (_dir, st) = season(2, 8, MIB, 64 * MIB);
    st.set_startup_file(0);
    assert_eq!(st.startup_fetch_pieces(true), vec![0, 1, 6]);
}

#[test]
fn playing_fetches_startup_for_nearby_episodes_only() {
    // One piece per episode, and a budget that would hold all of them.
    let (_dir, st) = season(10, 1, 16, 1 << 20);
    st.set_startup_file(4);
    assert_eq!(st.startup_fetch_pieces(true), vec![4, 5, 6]);
    assert_eq!(st.startup_fetch_pieces(false), vec![4, 5, 6], "forward window only");
    st.set_startup_file(9);
    assert_eq!(st.startup_fetch_pieces(true), vec![9], "nothing follows the last episode");
    assert_eq!(st.startup_fetch_pieces(false), vec![9], "no wrap to episode 0");

    let (_dir, st) = season(3, 1, 16, 1 << 20);
    st.set_startup_file(2);
    assert_eq!(st.startup_fetch_pieces(true), vec![2], "no wraparound on a small pack either");
}

#[test]
fn switching_episodes_unpins_old_startup_window() {
    let (_dir, st) = season(10, 1, 16, 1 << 20);
    st.set_startup_file(0);
    put(&st, 0, 1);
    wait_saved(&st);
    assert!(st.startup_piece_path(0).exists());
    st.set_startup_file(5);
    assert!(!st.startup_piece_path(0).exists(), "old window unpinned");
    assert_eq!(st.startup_fetch_pieces(false), vec![5, 6, 7]);
}

#[test]
fn thousand_episode_pack_startup_stays_in_forward_window() {
    let (_dir, st) = season(1000, 1, 16, 64 << 20);
    st.set_startup_file(997);
    let pieces = st.startup_fetch_pieces(false);
    assert_eq!(pieces, vec![997, 998, 999], "watching ep 998 must not pull ep 1");
    assert!(!pieces.contains(&0));
    st.set_startup_file(0);
    assert_eq!(st.startup_fetch_pieces(false), vec![0, 1, 2]);
    let order = st.inner.lock().startup_order.clone();
    assert!(order.len() <= 6, "head+tail of at most three episodes: got {}", order.len());
}

#[test]
fn drop_stream_outside_keeps_out_of_order_next_pieces() {
    let (_dir, st) = season(3, 4, 16, 256);
    st.clear_startup_pieces();
    // Episode 0: 0..4, episode 1: 4..8, episode 2: 8..12 (next out of order).
    for p in [0, 1, 2, 4, 8, 9] {
        put(&st, p, 1);
    }
    let keep_extra: HashSet<usize> = [8usize, 9].into_iter().collect();
    st.drop_stream_outside(0..4, &keep_extra);
    let inner = st.inner.lock();
    assert!(inner.cache.contains_key(&1), "current episode stays");
    assert!(inner.cache.contains_key(&8), "next-episode preload stays");
    assert!(inner.cache.contains_key(&9));
    assert!(!inner.cache.contains_key(&4), "unrelated episode freed");
}

#[test]
fn large_piece_stream_slot_evicts_instead_of_cache_busy() {
    const MIB: i64 = 1 << 20;
    let (_dir, st) = season(2, 4, 16 * MIB, 64 * MIB);
    st.set_startup_file(0);
    // Fill all four 16 MiB slots with the open episode's pieces.
    for p in 0..4 {
        put(&st, p, 1);
    }
    st.set_stream_demand(HashMap::from([(0, true)]));
    let mut inner = st.inner.lock();
    let result = st.ensure_stream_slot_locked(&mut inner, 4, 16 * MIB);
    assert!(result.is_ok(), "expected eviction, got {result:?}");
    assert!(!inner.cache.contains_key(&1) || !inner.cache.contains_key(&2) || !inner.cache.contains_key(&3));
    assert!(inner.cache.contains_key(&4) || result.as_ref().unwrap().0);
}

#[test]
fn other_episodes_startup_is_evicted_before_wanted_playback() {
    let (_dir, st) = season(3, 1, 16, 64);
    // Hold the startup writer so every piece stays unsaved.
    let gate = Arc::new(Mutex::new(()));
    let held = gate.lock();
    let hook = gate.clone();
    *st.startup_save_hook.lock() = Some(Arc::new(move || drop(hook.lock())));
    st.set_startup_file(0);
    // Least recently used first: wanted, the open episode's, another episode's.
    st.inner.lock().max_cache_bytes = 48;
    st.set_stream_demand(HashMap::from([(1, true)]));
    for p in [1, 0, 2] {
        put(&st, p, 1);
    }
    let evict_one = || {
        let mut inner = st.inner.lock();
        let (_, evicted) = st.ensure_stream_slot_locked(&mut inner, 99, 16).unwrap();
        st.drop_cache_locked(&mut inner, 99);
        // Refill the freed room so the next call must evict again.
        inner.max_cache_bytes -= 16;
        evicted
    };
    assert_eq!(evict_one(), vec![2]);
    assert_eq!(evict_one(), vec![0]);
    assert_eq!(evict_one(), vec![1], "a wanted piece goes only when nothing else is left");
    drop(held);
}

#[test]
fn startup_save_shares_the_ram_piece() {
    let (_dir, st) = season(1, 8, 16, 1024);
    let gate = Arc::new(Mutex::new(()));
    let held = gate.lock();
    let hook = gate.clone();
    *st.startup_save_hook.lock() = Some(Arc::new(move || drop(hook.lock())));
    put(&st, 0, 1); // The writer takes one piece and waits; the next stays queued.
    put(&st, 1, 2);
    {
        let inner = st.inner.lock();
        assert!(!inner.startup_pending.is_empty());
        for (p, data) in &inner.startup_pending {
            assert!(Arc::ptr_eq(data, &inner.cache[p]));
        }
    }
    drop(held);
    wait_saved(&st);
    assert!(st.inner.lock().cache.contains_key(&0), "an unchanged piece stays in RAM");
}

#[test]
fn self_hash_of_ram_piece_matches_its_bytes() {
    let (_dir, st) = season(1, 8, 16, 1024);
    let piece = st.piece_at(3);
    piece.write_at(&[7; 16], 0).unwrap();
    assert_eq!(piece.self_hash().unwrap(), PieceSha1::digest(&[7; 16]));
    st.inner.lock().stream_lost.insert(3, true);
    assert!(matches!(piece.self_hash(), Err(StorageError::Unavailable)));
}
