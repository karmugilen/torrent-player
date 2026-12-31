//! No work without a change, and the played episode first.

use std::sync::atomic::Ordering;
use std::sync::Arc;
use std::time::{Duration, Instant};

use wt_types::{FileInfo, Info, InfoHash, PieceIndex, PiecePriority, BLOCK_SIZE};

use crate::peer_conn::PeerTorrent;
use crate::sched::{PeerLive, PickPeer, Take};
use crate::torrent::TorrentInner;
use crate::{MemoryClientStorage, Torrent};

const BLOCKS: u32 = 4;
const PIECE: i64 = BLOCKS as i64 * BLOCK_SIZE as i64;

fn torrent(pieces: u32) -> Torrent {
    let inner = Arc::new(TorrentInner::new(
        InfoHash([3; 20]), None, "season".into(), Arc::new(MemoryClientStorage::new())));
    inner.set_info(Arc::new(Info {
        name: "season".into(),
        piece_length: PIECE,
        pieces: vec![0; 20 * pieces as usize],
        files: vec![FileInfo {
            path: vec!["season.mkv".into()],
            length: PIECE * i64::from(pieces),
            torrent_offset: 0,
            attr: String::new(),
            pieces_root: None,
        }],
        single_file: true,
        private: None,
        source: String::new(),
        meta_version: 1,
        file_tree_raw: None,
    })).unwrap();
    Torrent { inner }
}

fn version(t: &Torrent) -> u64 {
    t.inner.change_version.load(Ordering::SeqCst)
}

fn order(t: &Torrent) -> Vec<PieceIndex> {
    t.inner.wanted_pieces().candidates.iter().map(|c| c.0).collect()
}

fn want(t: &Torrent, pieces: impl IntoIterator<Item = PieceIndex>, p: PiecePriority) {
    t.set_piece_priorities(pieces.into_iter().map(|i| (i, p)));
}

#[test]
fn repeated_upload_policy_does_not_wake_the_swarm() {
    let t = torrent(2);
    let start = version(&t);
    t.allow_data_upload();
    assert_eq!(version(&t), start, "a new torrent already allows upload");
    t.disallow_data_upload();
    let off = version(&t);
    assert!(off > start);
    t.disallow_data_upload();
    assert_eq!(version(&t), off);
    t.allow_data_upload();
    let on = version(&t);
    assert!(on > off);
    t.allow_data_upload();
    assert_eq!(version(&t), on);
}

#[test]
fn repeated_download_policy_wakes_only_on_change_and_still_bursts_first() {
    let t = torrent(2);
    // Allowed from the start, yet the first call begins the peer burst.
    t.inner.max_established_conns.store(10, Ordering::Relaxed);
    want(&t, 0..2, PiecePriority::Normal);
    t.allow_data_download();
    assert!(t.inner.bursting());
    let start = version(&t);
    t.allow_data_download();
    assert_eq!(version(&t), start);
    t.disallow_data_download();
    let off = version(&t);
    assert!(off > start);
    t.disallow_data_download();
    assert_eq!(version(&t), off);
    t.allow_data_download();
    assert!(version(&t) > off);
}

#[test]
fn republishing_the_same_window_keeps_the_shared_scan() {
    let t = torrent(6);
    want(&t, 1..4, PiecePriority::Now);
    let before = (t.inner.wanted_pieces().generation, version(&t));
    want(&t, 1..4, PiecePriority::Now);
    assert_eq!((t.inner.wanted_pieces().generation, version(&t)), before);
    want(&t, 1..5, PiecePriority::Now);
    assert!(t.inner.wanted_pieces().generation > before.0);
    assert!(version(&t) > before.1);
    assert_eq!(order(&t), [1, 2, 3, 4]);
}

#[test]
fn seeding_answer_follows_piece_changes() {
    let t = torrent(2);
    assert!(!t.inner.is_seeding());
    for p in t.inner.pieces_mut().iter_mut() {
        p.complete = true;
    }
    assert!(t.inner.is_seeding());
    assert!(t.inner.is_seeding());
    t.inner.pieces_mut()[1].complete = false;
    assert!(!t.inner.is_seeding());
}

#[test]
fn equal_priority_prefers_the_played_episode_nearest_the_playhead() {
    let t = torrent(30);
    want(&t, [2, 3, 10, 11, 14, 15, 16, 19, 25], PiecePriority::Now);
    want(&t, [12], PiecePriority::High);
    assert_eq!(order(&t), [2, 3, 10, 11, 14, 15, 16, 19, 25, 12], "file order without playback");

    // Episode two is pieces 10..20, and it plays from piece 15.
    t.set_playback_interest(10, 20);
    t.set_request_focus(15 * PIECE);
    assert_eq!(order(&t), [15, 16, 14, 19, 11, 10, 25, 3, 2, 12]);
    // Moving on reorders without any piece changing.
    t.set_request_focus(19 * PIECE);
    assert_eq!(order(&t)[..3], [19, 16, 15]);
    // A focus still in the last episode counts as the start of this one.
    t.set_request_focus(2 * PIECE);
    assert_eq!(order(&t)[..3], [10, 11, 14]);
    // Priority still comes before all of that.
    want(&t, [12], PiecePriority::Now);
    want(&t, [10], PiecePriority::Normal);
    assert_eq!(*order(&t).last().unwrap(), 10);

    t.set_playback_interest(0, 0);
    assert_eq!(order(&t)[..3], [2, 3, 11]);
}

#[test]
fn background_pieces_of_the_played_episode_come_first() {
    let t = torrent(8);
    want(&t, 0..8, PiecePriority::Normal);
    t.set_playback_interest(4, 6);
    assert_eq!(order(&t)[..2], [4, 5]);
}

#[test]
fn playback_covers_only_its_own_pieces() {
    let t = torrent(8);
    assert!(!t.inner.outside_playback(0));
    t.set_playback_interest(4, 6);
    let outside: Vec<_> = (0..8).filter(|&p| t.inner.outside_playback(p)).collect();
    assert_eq!(outside, [0, 1, 2, 3, 6, 7]);
}

/// A block stuck with a dead holder is rescued even when hundreds of other
/// wanted pieces are queued before it.
#[test]
fn stalled_block_at_the_playhead_is_rescued_past_a_long_queue() {
    let t = torrent(700);
    want(&t, 0..600, PiecePriority::High);
    want(&t, 600..700, PiecePriority::Normal);
    t.set_playback_interest(600, 700);
    t.set_request_focus(600 * PIECE);

    let (holder, me) = (1, 2);
    t.inner.register_live(Arc::new(PeerLive::new(holder)));
    // Everything is taken; only one block near the playhead is old.
    let old = Instant::now().checked_sub(Duration::from_secs(60)).unwrap();
    let stuck = 610 * BLOCKS;
    for req in 0..700 * BLOCKS {
        let since = if req == stuck { old } else { Instant::now() };
        assert!(t.inner.blocks.claim(req, holder, since));
    }
    let (pieces, none) = (Default::default(), Default::default());
    let no_requests = Default::default();
    let pick = t.inner.pick_blocks(
        &PickPeer {
            key: me,
            have_all: true,
            pieces: &pieces,
            allowed_fast: &none,
            choking: false,
            outstanding: &no_requests,
            cancelled: &no_requests,
            starving: true,
            rate: 1e6,
            rtt: Duration::from_millis(20),
            last_useful: Some(Instant::now()),
        },
        64,
    );
    assert!(
        pick.blocks.iter().any(|&(req, take)| req == stuck && matches!(take, Take::From(h) if h == holder)),
        "{:?}", pick.blocks
    );
}
