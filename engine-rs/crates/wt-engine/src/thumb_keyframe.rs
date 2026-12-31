//! Three-keyframe thumbnails, for every torrent from the moment metadata arrives.
//!
//! ```text
//!  metadata -> fetch container index (head/tail, moov/cues)
//!           -> pick 3 keyframes (seek_index::thumb_keyframe_set):
//!              small pieces: 27%, 50%, 73%; big pieces: all inside one piece
//!           -> fetch only those keyframes' piece(s)
//!           -> publish their times on /preview-state (keyframesUs)
//! ```
//!
//! The app decodes exactly that time, so the decoder only reads bytes that are
//! already here. Before configure the bytes sit in the preview RAM cache; in
//! Direct Play the keyframe piece also joins the on-disk startup cache.

use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::sync::atomic::Ordering;
use std::time::Duration;

use wt_core::PiecePriority;

use crate::playback::PlaybackHost;
use crate::seek_index::{thumb_keyframe_set, video_index, KEYFRAME_FETCH_BYTES, SPREAD_PIECE_MAX};
use crate::server::{EngineServer, TorrentRecord};

const POLL: Duration = Duration::from_millis(300);
/// Someone is looking at an empty card: look often until the first frame, for a while.
const POLL_FIRST: Duration = Duration::from_millis(100);
const POLL_FIRST_FOR: Duration = Duration::from_secs(60);
/// Give up after this long without a new index or frame. Paused time does
/// not count: a pause ends the planner and resume starts it again.
const MAX_IDLE: Duration = Duration::from_secs(15 * 60);
const WAKE_EVERY: Duration = Duration::from_secs(2);
/// While a video plays, the thumbnail can wait.
const POLL_PLAYING: Duration = Duration::from_secs(1);
/// Search an index again without the piece it was stuck on having arrived,
/// in case its bytes came from somewhere else (the startup cache on disk).
const INDEX_RETRY: Duration = Duration::from_secs(5);
/// Both ends of the file, where a player reads first: fetched on the Add screen
/// after the pictures, so Play starts sooner.
const HEAD_BYTES: i64 = 2 << 20;
const TAIL_BYTES: i64 = 4 << 20;
/// The part of the head asked for first: it says where the index is, or holds it.
const HEAD_FIRST_BYTES: i64 = 1 << 20;

/// Pieces of a torrent a decoder reads to show the keyframe at `abs`: from
/// `read_from` (its Matroska cluster start, else `abs`) to the frame's end.
pub fn thumb_pieces(read_from: i64, abs: i64, piece_length: i64, file_start: i64, file_end: i64) -> Vec<usize> {
    if piece_length <= 0 || abs < file_start || abs >= file_end {
        return Vec::new();
    }
    let start = read_from.clamp(file_start, abs);
    let end = (abs + KEYFRAME_FETCH_BYTES).min(file_end);
    ((start / piece_length) as usize..=((end - 1) / piece_length) as usize).collect()
}

/// Pieces covering torrent bytes `[start, end)`.
fn span_pieces(start: i64, end: i64, piece_length: i64) -> impl Iterator<Item = u32> {
    let (first, last) = if piece_length <= 0 || end <= start {
        (1, 0)
    } else {
        (start / piece_length, (end - 1) / piece_length)
    };
    (first..=last).map(|p| p as u32)
}

/// What to fetch, as a range in the file, when the index search is stuck at `(at, len)`.
/// Near the start it is the head, which says where the index is or holds it. Near the
/// end it is everything to the end: an index there runs to about the last byte.
fn index_wanted((at, len): (i64, i64), length: i64) -> (i64, i64) {
    let end = (at + len).min(length);
    if at < HEAD_FIRST_BYTES {
        (0, end.max(HEAD_FIRST_BYTES).min(length))
    } else if length - at <= TAIL_BYTES {
        (at, length)
    } else {
        (at, end)
    }
}

/// The missing pieces of each frame, with the frame that needs the fewest first:
/// one picture early beats three together later.
fn frame_demand(missing: &[Vec<usize>], first: PiecePriority, rest: PiecePriority) -> HashMap<u32, PiecePriority> {
    let mut out: HashMap<u32, PiecePriority> =
        missing.iter().flatten().map(|&p| (p as u32, rest)).collect();
    if let Some(nearest) = missing.iter().filter(|m| !m.is_empty()).min_by_key(|m| m.len()) {
        out.extend(nearest.iter().map(|&p| (p as u32, first)));
    }
    out
}

/// The one video to plan, as for a single-video torrent: the first episode
/// in name order (samples and trailers last), whatever is playing. Once
/// configured, only selected videos count. The app shows the same video
/// (`firstPreviewVideo`).
pub fn thumb_targets(files: &[(usize, String, i64)], selected: &[usize], configured: bool) -> Vec<usize> {
    let videos: Vec<&(usize, String, i64)> = files.iter()
        .filter(|(i, name, len)| *len > 0 && wt_storage::is_video_file_name(name) && (!configured || selected.contains(i)))
        .collect();
    videos.iter()
        .min_by_key(|(_, path, _)| (is_extra_video(path), natural_key(path)))
        .map(|v| vec![v.0])
        .unwrap_or_default()
}

/// Samples, trailers and extras (same words as the app's `isExtraVideo`).
fn is_extra_video(path: &str) -> bool {
    let words: Vec<String> = path.to_lowercase()
        .split(|c: char| !c.is_ascii_alphabetic())
        .filter(|w| !w.is_empty())
        .map(str::to_string)
        .collect();
    let single = ["sample", "trailer", "teaser", "featurette", "featurettes", "extras", "bonus", "interview", "interviews"];
    let pairs = [("behind", "the"), ("deleted", "scene"), ("deleted", "scenes"), ("making", "of")];
    words.iter().any(|w| single.contains(&w.as_str()))
        || words.windows(2).any(|w| pairs.contains(&(w[0].as_str(), w[1].as_str())))
}

/// Lowercase path with numbers zero-padded, so "Ep2" sorts before "Ep10".
fn natural_key(path: &str) -> String {
    let mut out = String::new();
    let mut digits = String::new();
    let flush = |digits: &mut String, out: &mut String| {
        if !digits.is_empty() {
            let trimmed = digits.trim_start_matches('0');
            let n = if trimmed.is_empty() { "0" } else { trimmed };
            out.push_str(&format!("{n:0>20}"));
            digits.clear();
        }
    };
    for c in path.to_lowercase().chars() {
        if c.is_ascii_digit() {
            digits.push(c);
        } else {
            flush(&mut digits, &mut out);
            out.push(c);
        }
    }
    flush(&mut digits, &mut out);
    out
}

fn file_list(rec: &TorrentRecord) -> Vec<(usize, String, i64)> {
    rec.torrent.files().into_iter().map(|f| (f.index(), f.path(), f.length())).collect()
}

#[derive(Default)]
struct FilePlan {
    /// (read start, keyframe offset, seconds) of the chosen keyframes, offsets
    /// in the file, in time order.
    found: Option<Vec<(i64, i64, f64)>>,
    unindexed: bool,
    /// Storage mode the startup cache was told about, `(configured, direct_play)`.
    cached_for: Option<(bool, bool)>,
    /// Pieces holding the container index (MP4 moov, MKV head + Cues): what
    /// a player reads before it knows the video's times. Kept with the thumbnail.
    index_pieces: Vec<usize>,
    /// Pieces of the file head a decoder reads on open (Matroska first cluster).
    head_pieces: Vec<usize>,
    /// A frame was published.
    shown: bool,
    /// Where the index search is stuck, `(at, len)` in the file, when it was
    /// last tried, and in which storage mode. Each try re-reads the head.
    stuck: Option<((i64, i64), std::time::Instant, (bool, bool))>,
    /// Those bytes were already here at that try, so their arrival is no news.
    stuck_complete: bool,
}

impl EngineServer {
    /// Start the thumbnail planner of a torrent, unless it already runs.
    pub(crate) fn spawn_thumb_keyframes(&self, id: String) {
        let Some(record) = self.record_by_id(&id) else { return };
        let flag = record.read().thumb_planner.clone();
        if flag.swap(true, Ordering::SeqCst) {
            return; // running; it notices configure changes itself
        }
        let weak = self.self_ref.get().cloned().unwrap_or_default();
        let thread_flag = flag.clone();
        let spawned = std::thread::Builder::new().name("wt-thumb-keyframe".into()).spawn(move || {
            let mut plans: HashMap<usize, FilePlan> = HashMap::new();
            let mut last_progress = std::time::Instant::now();
            let mut gave_up = false;
            let started = std::time::Instant::now();
            let mut last_wake = started;
            while let Some((done, progressed)) = plan_once(&weak, &id, &mut plans, &mut last_wake) {
                if progressed {
                    last_progress = std::time::Instant::now();
                }
                if done {
                    break;
                }
                if last_progress.elapsed() > MAX_IDLE {
                    gave_up = true;
                    break;
                }
                let empty = !plans.values().any(|p| p.shown || p.unindexed);
                let playing = weak.upgrade().is_some_and(|server| server.open_reader_count(&id) > 0);
                std::thread::sleep(if playing { POLL_PLAYING } else if empty && started.elapsed() < POLL_FIRST_FOR { POLL_FIRST } else { POLL });
            }
            if let Some(server) = weak.upgrade() {
                if let Some(record) = server.record_by_id(&id) {
                    let coordinator = record.read().playback_coordinator.clone();
                    if coordinator.set_thumb_demand(HashMap::new()) {
                        server.publish_demand(&id, &coordinator.effective());
                    }
                }
            }
            thread_flag.store(false, Ordering::SeqCst);
            // A configure that landed while this thread was ending found it running.
            if let Some(server) = weak.upgrade() {
                if let Some(record) = server.record_by_id(&id) {
                    let pending = {
                        let r = record.read();
                        !r.torrent.closed() && r.torrent.info().is_some() && !r.paused
                            && thumb_targets(&file_list(&r), &r.selected, r.configured).iter()
                                .any(|i| !r.thumb_keyframes.contains_key(i) && !r.thumb_unindexed.contains(i))
                    };
                    if pending && !gave_up {
                        server.spawn_thumb_keyframes(id);
                    }
                }
            }
        });
        if spawned.is_err() {
            flag.store(false, Ordering::SeqCst);
        }
    }
}

/// Ask for the bytes the index search is stuck on.
fn want_index(
    demand: &mut HashMap<u32, PiecePriority>,
    storage: &wt_storage::DocumentTorrentStorage,
    at_len: (i64, i64),
    offset: i64,
    length: i64,
    piece_length: i64,
    priority: PiecePriority,
) {
    let (start, end) = index_wanted(at_len, length);
    for p in span_pieces(offset + start, offset + end, piece_length) {
        if !storage.piece_complete(p as usize) {
            demand.insert(p, priority);
        }
    }
}

/// One planning pass. `None` ends the planner (torrent gone or paused; resume
/// starts it again); else (every target has its keyframes or has none to find,
/// this pass found a new index or frame).
fn plan_once(
    weak: &std::sync::Weak<EngineServer>,
    id: &str,
    plans: &mut HashMap<usize, FilePlan>,
    last_wake: &mut std::time::Instant,
) -> Option<(bool, bool)> {
    let server = weak.upgrade()?;
    let record = server.record_by_id(id)?;
    // Counted before the record lock (see `open_reader_count` callers).
    let playing = server.open_reader_count(id) > 0;
    let (files, targets, mode, piece_length, hash, coordinator, paused) = {
        let rec = record.read();
        if rec.torrent.closed() {
            return None;
        }
        // Not configured and not a draft: a restore or seed whose configure is
        // moments away. Wait for it rather than borrow preview storage.
        if !rec.configured && !rec.prepared {
            return Some((false, false));
        }
        // Paused: one pass over what is saved (no download), then end;
        // resume starts the planner again.
        if rec.paused && (!rec.configured || rec.torrent.info().is_none() || rec.checking) {
            return None;
        }
        if rec.torrent.info().is_none() || rec.checking {
            return Some((false, false));
        }
        let files: HashMap<usize, (i64, i64)> = rec.torrent.files().into_iter()
            .map(|f| (f.index(), (f.offset(), f.length()))).collect();
        let targets = thumb_targets(&file_list(&rec), &rec.selected, rec.configured);
        // The record's piece_length is only filled at configure; a magnet draft has metadata already.
        let piece_length = rec.torrent.info().map(|i| i.piece_length).unwrap_or(rec.piece_length);
        (files, targets, (rec.configured, rec.direct_play), piece_length,
            rec.info_hash.clone(), rec.playback_coordinator.clone(), rec.paused)
    };
    if playing && !paused && coordinator.is_seeking() {
        // The seek gets every peer; look again once it has settled.
        if coordinator.set_thumb_demand(HashMap::new()) {
            server.publish_demand(id, &coordinator.effective());
        }
        return Some((false, false));
    }
    let (configured, direct_play) = mode;
    if targets.is_empty() {
        return Some((true, false));
    }
    let storage = server.storage.get_storage(&hash)?;
    if !configured {
        // Draft (Add screen): fetch into the preview RAM cache.
        if storage.attach_preview_temp(targets[0]).is_err() {
            return Some((false, false));
        }
        if server.payload_transfers_allowed.load(Ordering::SeqCst) {
            record.read().torrent.allow_data_download();
        }
    }
    // Never outrank a playing video.
    let priority = if playing { PiecePriority::High } else { PiecePriority::Now };
    let mut demand: HashMap<u32, PiecePriority> = HashMap::new();
    let mut ready = Vec::new();
    let mut all_done = true;
    let mut progressed = false;
    for &index in &targets {
        let Some(&(offset, length)) = files.get(&index) else { continue };
        let plan = plans.entry(index).or_default();
        if configured && direct_play {
            storage.load_startup_file(index);
        }
        if plan.found.is_none() && !plan.unindexed {
            let retry = match plan.stuck {
                Some(((at, len), tried, tried_mode)) => {
                    let arrived = span_pieces(offset + at, offset + (at + len).min(length), piece_length)
                        .all(|p| storage.piece_complete(p as usize));
                    // Just tried with those pieces here: something else is wrong, do not spin.
                    let spinning = arrived && plan.stuck_complete;
                    tried_mode != mode || (arrived && !spinning) || tried.elapsed() >= INDEX_RETRY
                }
                None => true,
            };
            if !retry {
                all_done = false;
                if let Some((at_len, ..)) = plan.stuck {
                    want_index(&mut demand, &storage, at_len, offset, length, piece_length, priority);
                }
                continue;
            }
            let miss = Cell::new(None);
            let reads = RefCell::new(Vec::new());
            let read = |abs: i64, len: i64| {
                let mut got = storage.copy_verified_range(offset + abs, len);
                // After a restart the index may be in the startup cache on disk.
                if got.is_none() && configured && direct_play
                    && storage.load_saved_range(offset + abs, offset + abs + len)
                {
                    got = storage.copy_verified_range(offset + abs, len);
                }
                if got.is_some() {
                    reads.borrow_mut().push((offset + abs, offset + abs + len));
                } else if miss.get().is_none() {
                    miss.set(Some((abs, len)));
                }
                got
            };
            match video_index(&read, length) {
                Some(found) => {
                    let mut index_pieces: Vec<usize> = reads.borrow().iter()
                        .flat_map(|&(start, end)| span_pieces(start, end, piece_length))
                        .map(|p| p as usize)
                        .collect();
                    index_pieces.sort_unstable();
                    index_pieces.dedup();
                    plan.index_pieces = index_pieces;
                    plan.head_pieces = span_pieces(offset, offset + found.open_bytes().min(length), piece_length)
                        .map(|p| p as usize).collect();
                    progressed = true;
                    let set = thumb_keyframe_set(&found, offset, length, piece_length);
                    if !set.is_empty() {
                        record.write().thumb_planned.insert(index, set.len());
                    }
                    if set.is_empty() { plan.unindexed = true } else { plan.found = Some(set) }
                }
                None => {
                    all_done = false;
                    // Ask only for what the search is stuck on: anything else fills the peers'
                    // queues and the picture waits behind it.
                    let at_len = miss.get().unwrap_or((0, 0));
                    plan.stuck_complete = span_pieces(offset + at_len.0, offset + (at_len.0 + at_len.1).min(length), piece_length)
                        .all(|p| storage.piece_complete(p as usize));
                    plan.stuck = Some((at_len, std::time::Instant::now(), mode));
                    want_index(&mut demand, &storage, at_len, offset, length, piece_length, priority);
                    continue;
                }
            }
        }
        if plan.unindexed {
            if configured && direct_play && plan.cached_for != Some(mode) {
                storage.set_thumb_pieces(index, plan.index_pieces.clone());
                plan.cached_for = Some(mode);
            }
            ready.push((index, None));
            continue;
        }
        let Some(found) = plan.found.clone() else { continue };
        let per_frame: Vec<Vec<usize>> = found.iter()
            .map(|&(from, at, _)| {
                let mut need = thumb_pieces(offset + from, offset + at, piece_length, offset, offset + length);
                need.extend(plan.head_pieces.iter().copied());
                need
            })
            .collect();
        let mut pieces: Vec<usize> = per_frame.iter().flatten().copied().collect();
        pieces.sort_unstable();
        pieces.dedup();
        if plan.cached_for != Some(mode) {
            wt_types::events::record("thumb_keyframe", format!(
                "file={index} frames={found:?} pieces={pieces:?} index={:?} configured={configured} dp={direct_play}",
                plan.index_pieces));
            if configured && direct_play {
                let mut keep = plan.index_pieces.clone();
                keep.extend(pieces.iter().copied());
                keep.sort_unstable();
                keep.dedup();
                storage.set_thumb_pieces(index, keep);
            }
            plan.cached_for = Some(mode);
        }
        // Publish each frame as soon as its bytes are here; the first shows early.
        let have: Vec<f64> = found.iter().zip(&per_frame)
            .filter(|(_, ps)| ps.iter().all(|&p| storage.piece_complete(p)))
            .map(|(&(_, _, secs), _)| secs)
            .collect();
        let missing: Vec<Vec<usize>> = per_frame.iter()
            .map(|ps| ps.iter().copied().filter(|&p| !storage.piece_complete(p)).collect())
            .collect();
        if missing.iter().any(|m| !m.is_empty()) {
            all_done = false;
            let rest = if playing { PiecePriority::Normal } else { PiecePriority::High };
            demand.extend(frame_demand(&missing, priority, rest));
        } else if !configured && piece_length <= SPREAD_PIECE_MAX {
            for (start, end) in [
                (offset, offset + HEAD_BYTES.min(length)),
                (offset + (length - TAIL_BYTES).max(0), offset + length),
            ] {
                for p in span_pieces(start, end, piece_length) {
                    if !storage.piece_complete(p as usize) {
                        demand.insert(p, PiecePriority::High);
                        all_done = false;
                    }
                }
            }
        }
        if !have.is_empty() {
            plan.shown = true;
            ready.push((index, Some(have)));
        }
    }
    if paused {
        demand.clear();
    }
    let waiting = !demand.is_empty();
    let changed = coordinator.set_thumb_demand(demand);
    let wake = waiting && last_wake.elapsed() >= WAKE_EVERY;
    if changed || wake {
        server.publish_demand(id, &coordinator.effective());
    }
    // Unchanged priorities wake nobody: after a configure an idle peer can sit
    // unasked forever. Wake peers now and then while the thumbnail waits.
    if wake {
        *last_wake = std::time::Instant::now();
        record.read().torrent.bump_change();
    }
    if !ready.is_empty() {
        let mut rec = record.write();
        // A configure during this pass replaced the storage: check again next pass.
        if (rec.configured, rec.direct_play) == mode {
            let mut changed = false;
            for (index, secs) in ready {
                changed |= match secs {
                    Some(secs) => rec.thumb_keyframes.insert(index, secs.clone()).as_ref() != Some(&secs),
                    None => rec.thumb_unindexed.insert(index),
                };
            }
            if changed {
                progressed = true;
                rec.torrent.update_all_piece_completion();
                if configured && direct_play {
                    server.refresh_startup_hints(&mut rec);
                }
                drop(rec);
                server.notify_change();
            }
        } else {
            all_done = false;
        }
    }
    if all_done && !configured && server.preview_active.lock().is_none() {
        record.read().torrent.disallow_data_download();
    }
    if paused {
        return None;
    }
    Some((all_done, progressed))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keyframe_pieces_stay_inside_the_file() {
        let mib = 1 << 20;
        // 512 KiB from 1.75 MiB crosses into piece 2.
        assert_eq!(thumb_pieces(7 * mib / 4, 7 * mib / 4, mib, 0, 10 * mib), vec![1, 2]);
        // A Matroska keyframe 3 MiB into its cluster: read from the cluster start.
        assert_eq!(thumb_pieces(2 * mib, 5 * mib, mib, 0, 10 * mib), vec![2, 3, 4, 5]);
        assert_eq!(thumb_pieces(-mib, mib, mib, 0, 10 * mib), vec![0, 1]);
        // Near the file end it stops at the last piece of the file.
        assert_eq!(thumb_pieces(10 * mib - 10, 10 * mib - 10, mib, 0, 10 * mib), vec![9]);
        assert!(thumb_pieces(-1, -1, mib, 0, 10 * mib).is_empty());
        assert!(thumb_pieces(5, 5, 0, 0, 10).is_empty());
    }

    #[test]
    fn the_index_search_asks_for_no_more_than_it_needs() {
        let mib = 1 << 20;
        assert_eq!(index_wanted((0, 12), 900 * mib), (0, mib));
        assert_eq!(index_wanted((40, 3 * mib), 900 * mib), (0, 3 * mib + 40)); // moov at the front
        assert_eq!(index_wanted((898 * mib, 16), 900 * mib), (898 * mib, 900 * mib)); // moov at the end
        assert_eq!(index_wanted((500 * mib, 16), 900 * mib), (500 * mib, 500 * mib + 16));
        assert_eq!(index_wanted((0, 12), 1000), (0, 1000));
    }

    #[test]
    fn the_nearest_frame_is_fetched_first() {
        use PiecePriority::{High, Now};
        // The shared head piece (0) belongs to the first frame too.
        let got = frame_demand(&[vec![0, 5, 6], vec![0, 9], vec![0, 12, 13]], Now, High);
        assert_eq!(got, HashMap::from([(0, Now), (9, Now), (5, High), (6, High), (12, High), (13, High)]));
        // A frame that is here does not count as the nearest.
        assert_eq!(frame_demand(&[vec![], vec![7]], Now, High), HashMap::from([(7, Now)]));
        assert!(frame_demand(&[vec![], vec![]], Now, High).is_empty());
    }

    #[test]
    fn plans_the_first_video_skipping_samples() {
        let files = vec![
            (0, "a/sample.mkv".to_string(), 10),
            (1, "a/movie.mp4".to_string(), 900),
            (2, "a/subs.srt".to_string(), 5000),
            (3, "a/other.mkv".to_string(), 50),
        ];
        assert_eq!(thumb_targets(&files, &[], false), vec![1]);
        assert_eq!(thumb_targets(&files, &[0, 2, 3], true), vec![3]);
        // Only the sample selected: show the sample.
        assert_eq!(thumb_targets(&files, &[0, 2], true), vec![0]);
        assert!(thumb_targets(&files, &[], true).is_empty());
    }

    #[test]
    fn packs_plan_the_first_episode_not_the_sample() {
        let files = vec![
            (0, "Show/Sample/show.s01e01.sample.mkv".to_string(), 50),
            (1, "Show/Show.S01E10.mkv".to_string(), 900),
            (2, "Show/Show.S01E2.mkv".to_string(), 800),
        ];
        assert_eq!(thumb_targets(&files, &[], false), vec![2]);
        assert_eq!(thumb_targets(&files, &[0, 1, 2], true), vec![2]);
    }

    #[test]
    fn span_pieces_cover_the_range() {
        assert_eq!(span_pieces(5, 25, 10).collect::<Vec<_>>(), vec![0, 1, 2]);
        assert_eq!(span_pieces(10, 20, 10).collect::<Vec<_>>(), vec![1]);
        assert!(span_pieces(5, 5, 10).next().is_none());
    }
}
