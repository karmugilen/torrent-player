//! Video startup head/tail hints (`engine-go/video_priority.go`).
//!
//! Call [`video_startup_hints`] after selection/focus changes. Merge the
//! returned demand into the playback coordinator's hint map (engine side).
//! Mid-file pieces stay at Normal so they download concurrently.

use std::collections::{HashMap, HashSet};
use std::path::Path;

use wt_types::{PieceIndex, PiecePriority};

use crate::constants::{
    DIRECT_STARTUP_HEAD, DIRECT_STARTUP_TAIL, PLAYBACK_BOOST_HEAD_BYTES, PLAYBACK_BOOST_TAIL_BYTES,
    VIDEO_STARTUP_HEAD_BYTES, VIDEO_STARTUP_TAIL_BYTES,
};
use crate::mp4_index::Mp4Index;
use crate::piece_span::{raise_span, span_from_file, FileLayout};

/// One selected/candidate file for startup hint calculation.
#[derive(Clone, Debug)]
pub struct VideoFileInput {
    pub index: usize,
    pub display_path: String,
    pub layout: FileLayout,
    /// Exact `moov` range when the stream's first bytes showed it (MP4/MOV);
    /// fetched at Now in place of the guessed tail.
    pub index_span: Option<Mp4Index>,
    /// The player has the length: the index is no longer needed first.
    pub length_known: bool,
}

/// Engine-visible record flags that gate startup hints.
#[derive(Clone, Debug, Default)]
pub struct VideoHintContext {
    pub transfers_allowed: bool,
    pub paused: bool,
    pub configured: bool,
    pub checking: bool,
    pub removed: bool,
    pub has_error: bool,
    pub direct_play: bool,
    pub file_only: bool,
    pub focused_file: Option<usize>,
    /// Files being played now. While there is one, other files' heads and
    /// tails wait at High instead of competing with the playhead at Now.
    pub playing_files: HashSet<usize>,
    pub selected: HashSet<usize>,
    pub piece_length: i64,
    pub ghost_pro: bool,
    /// Extra pieces already planned by next-preload (raised to High if below).
    pub next_preload_pieces: Vec<PieceIndex>,
    /// Direct-play startup cache pieces at Normal (below playback demand).
    pub startup_fetch_pieces: Vec<PieceIndex>,
}

/// True when `name` looks like a video container (mime + torrent-common extras).
pub fn is_video_file_name(name: &str) -> bool {
    let ext = Path::new(name)
        .extension()
        .and_then(|e| e.to_str())
        .unwrap_or("")
        .to_ascii_lowercase();
    if ext.is_empty() {
        return false;
    }
    if mime_is_video(&ext) {
        return true;
    }
    matches!(
        ext.as_str(),
        "mkv" | "ts" | "m2ts" | "mts" | "vob" | "m4v" | "f4v" | "mpg" | "mpeg" | "m2v"
    )
}

fn mime_is_video(ext: &str) -> bool {
    // Subset of Go `mime.TypeByExtension` video/* results we care about.
    matches!(
        ext,
        "mp4"
            | "m4v"
            | "webm"
            | "ogv"
            | "mov"
            | "avi"
            | "3gp"
            | "3g2"
            | "mpeg"
            | "mpg"
            | "mpe"
            | "mpv"
            | "m2v"
    )
}

/// Compute soft Now hints for selected video head/tail pieces.
///
/// Returns an empty map when transfers are gated off (paused, checking, …).
pub fn video_startup_hints(
    files: &[VideoFileInput],
    ctx: &VideoHintContext,
) -> HashMap<PieceIndex, PiecePriority> {
    let mut demand = HashMap::new();
    if !ctx.transfers_allowed
        || ctx.paused
        || !ctx.configured
        || ctx.checking
        || ctx.removed
        || ctx.has_error
        || ctx.piece_length <= 0
    {
        return demand;
    }
    for f in files {
        if !ctx.selected.contains(&f.index) || !is_video_file_name(&f.display_path) {
            continue;
        }
        if (ctx.direct_play || ctx.file_only)
            && ctx.focused_file.map(|i| i != f.index).unwrap_or(true)
        {
            continue;
        }
        let length = f.layout.length;
        if length <= 0 {
            continue;
        }
        let (mut head, mut tail) = if ctx.direct_play {
            (DIRECT_STARTUP_HEAD, DIRECT_STARTUP_TAIL)
        } else {
            (VIDEO_STARTUP_HEAD_BYTES, VIDEO_STARTUP_TAIL_BYTES)
        };
        if ctx.ghost_pro && !ctx.direct_play {
            let piece_len = ctx.piece_length;
            head = head.max(PLAYBACK_BOOST_HEAD_BYTES).max(2 * piece_len);
            tail = tail.max(PLAYBACK_BOOST_TAIL_BYTES).max(2 * piece_len);
        }
        let priority = if ctx.playing_files.is_empty()
            || ctx.playing_files.contains(&f.index)
            || ctx.focused_file == Some(f.index)
        {
            PiecePriority::Now
        } else {
            PiecePriority::High
        };
        let head_span = span_from_file(&f.layout, ctx.piece_length, 0, length.min(head));
        raise_span(&mut demand, head_span, priority);
        // Until the player has the length, the container index comes first:
        // the exact `moov` range when known (whatever its size), else a guessed tail.
        if !f.length_known {
            if let Some(idx) = f.index_span {
                let span = span_from_file(&f.layout, ctx.piece_length, idx.start.max(0), idx.end.min(length));
                raise_span(&mut demand, span, priority);
            } else if length > tail {
                let tail_span = span_from_file(&f.layout, ctx.piece_length, length - tail, length);
                raise_span(&mut demand, tail_span, priority);
            }
        }
    }
    for p in &ctx.startup_fetch_pieces {
        demand
            .entry(*p)
            .and_modify(|cur| {
                if *cur < PiecePriority::Normal {
                    *cur = PiecePriority::Normal;
                }
            })
            .or_insert(PiecePriority::Normal);
    }
    for p in &ctx.next_preload_pieces {
        demand
            .entry(*p)
            .and_modify(|cur| {
                if *cur < PiecePriority::High {
                    *cur = PiecePriority::High;
                }
            })
            .or_insert(PiecePriority::High);
    }
    demand
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_is_video_file_name() {
        let cases = [
            ("clip.mp4", true),
            ("Show.MKV", true),
            ("a/b/c.webm", true),
            ("notes.txt", false),
            ("archive.zip", false),
            ("track.flac", false),
            ("movie", false),
            ("sample.m4v", true),
        ];
        for (name, want) in cases {
            assert_eq!(is_video_file_name(name), want, "{name}");
        }
    }

    fn layout(pieces: u32, piece_len: i64) -> FileLayout {
        FileLayout {
            torrent_offset: 0,
            length: pieces as i64 * piece_len,
            begin_piece: 0,
            end_piece: pieces,
        }
    }

    fn one_mp4(pieces: u32, piece_len: i64, index_span: Option<Mp4Index>, length_known: bool)
        -> ([VideoFileInput; 1], VideoHintContext) {
        let files = [VideoFileInput {
            index: 0,
            display_path: "movie.mp4".into(),
            layout: layout(pieces, piece_len),
            index_span,
            length_known,
        }];
        let ctx = VideoHintContext {
            transfers_allowed: true,
            configured: true,
            selected: [0].into_iter().collect(),
            piece_length: piece_len,
            ..Default::default()
        };
        (files, ctx)
    }

    #[test]
    fn playing_one_episode_keeps_the_others_below_now() {
        let mib = 1i64 << 20;
        let files: Vec<VideoFileInput> = (0..4u32).map(|i| VideoFileInput {
            index: i as usize,
            display_path: format!("e{i}.mkv"),
            layout: FileLayout {
                torrent_offset: i64::from(i) * 100 * mib,
                length: 100 * mib,
                begin_piece: i * 100,
                end_piece: (i + 1) * 100,
            },
            index_span: None,
            length_known: false,
        }).collect();
        let mut ctx = VideoHintContext {
            transfers_allowed: true,
            configured: true,
            selected: (0..4).collect(),
            piece_length: mib,
            ..Default::default()
        };
        let now_files = |ctx: &VideoHintContext| {
            let mut files: Vec<u32> = video_startup_hints(&files, ctx).into_iter()
                .filter(|(_, p)| *p == PiecePriority::Now).map(|(p, _)| p / 100).collect();
            files.sort_unstable();
            files.dedup();
            files
        };
        assert_eq!(now_files(&ctx), [0, 1, 2, 3], "nothing plays: every head is urgent");
        ctx.playing_files = [2].into();
        assert_eq!(now_files(&ctx), [2]);
        ctx.focused_file = Some(2);
        assert_eq!(now_files(&ctx), [2]);
        let demand = video_startup_hints(&files, &ctx);
        assert_eq!(demand.get(&0), Some(&PiecePriority::High), "demoted, not dropped");
        assert_eq!(demand.get(&99), Some(&PiecePriority::High));
    }

    #[test]
    fn whole_moov_at_end_is_now_however_big() {
        let piece_len = 1 << 20;
        let pieces = 200u32;
        // 30 MiB index after the media: far past the guessed 3 MiB tail.
        let idx = Mp4Index { start: 170 * piece_len, end: 200 * piece_len };
        let (files, ctx) = one_mp4(pieces, piece_len, Some(idx), false);
        let demand = video_startup_hints(&files, &ctx);
        for p in 170..200 {
            assert_eq!(demand.get(&p), Some(&PiecePriority::Now), "piece {p}");
        }
        assert_ne!(demand.get(&169), Some(&PiecePriority::Now));
    }

    #[test]
    fn moov_first_extends_the_head_and_skips_the_tail() {
        let piece_len = 1 << 20;
        let pieces = 200u32;
        let idx = Mp4Index { start: 24, end: 12 * piece_len };
        let (files, ctx) = one_mp4(pieces, piece_len, Some(idx), false);
        let demand = video_startup_hints(&files, &ctx);
        assert_eq!(demand.get(&11), Some(&PiecePriority::Now));
        assert_ne!(demand.get(&(pieces - 1)), Some(&PiecePriority::Now));
    }

    #[test]
    fn length_known_drops_the_index_but_keeps_the_head() {
        let piece_len = 1 << 20;
        let pieces = 200u32;
        let idx = Mp4Index { start: 170 * piece_len, end: 200 * piece_len };
        let (files, ctx) = one_mp4(pieces, piece_len, Some(idx), true);
        let demand = video_startup_hints(&files, &ctx);
        assert_eq!(demand.get(&0), Some(&PiecePriority::Now));
        assert_ne!(demand.get(&180), Some(&PiecePriority::Now));
        let (files, ctx) = one_mp4(pieces, piece_len, None, true);
        assert_ne!(video_startup_hints(&files, &ctx).get(&(pieces - 1)), Some(&PiecePriority::Now));
    }

    #[test]
    fn test_video_startup_hints_raise_head_and_tail() {
        let piece_len = 1024 * 1024i64;
        let pieces = 48u32;
        let files = [VideoFileInput {
            index: 0,
            display_path: "movie.mp4".into(),
            layout: layout(pieces, piece_len),
            index_span: None,
            length_known: false,
        }];
        let mut selected = HashSet::new();
        selected.insert(0);
        let ctx = VideoHintContext {
            transfers_allowed: true,
            configured: true,
            selected,
            piece_length: piece_len,
            ..Default::default()
        };
        let demand = video_startup_hints(&files, &ctx);
        let head_end = (VIDEO_STARTUP_HEAD_BYTES / piece_len) as PieceIndex;
        let tail_begin = pieces - (VIDEO_STARTUP_TAIL_BYTES / piece_len) as PieceIndex;
        assert_eq!(demand.get(&0), Some(&PiecePriority::Now));
        assert_eq!(demand.get(&(head_end - 1)), Some(&PiecePriority::Now));
        assert_eq!(demand.get(&tail_begin), Some(&PiecePriority::Now));
        assert_eq!(demand.get(&(pieces - 1)), Some(&PiecePriority::Now));
        let middle = head_end;
        assert_ne!(demand.get(&middle), Some(&PiecePriority::Now));
    }

    #[test]
    fn test_video_startup_hints_skip_non_video_and_paused() {
        let piece_len = 1024 * 1024i64;
        let files = [
            VideoFileInput {
                index: 0,
                display_path: "clip.mp4".into(),
                layout: FileLayout {
                    torrent_offset: 0,
                    length: 20 * piece_len,
                    begin_piece: 0,
                    end_piece: 20,
                },
                index_span: None,
                length_known: false,
            },
            VideoFileInput {
                index: 1,
                display_path: "notes.txt".into(),
                layout: FileLayout {
                    torrent_offset: 20 * piece_len,
                    length: 4 * piece_len,
                    begin_piece: 20,
                    end_piece: 24,
                },
                index_span: None,
                length_known: false,
            },
        ];
        let mut selected = HashSet::new();
        selected.insert(0);
        selected.insert(1);
        let mut ctx = VideoHintContext {
            transfers_allowed: true,
            configured: true,
            selected,
            piece_length: piece_len,
            ..Default::default()
        };
        let demand = video_startup_hints(&files, &ctx);
        assert_eq!(demand.get(&0), Some(&PiecePriority::Now));
        assert!(!demand.contains_key(&22));

        ctx.paused = true;
        assert!(video_startup_hints(&files, &ctx).is_empty());
    }

    #[test]
    fn test_video_startup_hints_playback_coexistence() {
        // Soft hints stay Now while a reader is "open"; mid-file is not Now.
        let piece_len = 1024 * 1024i64;
        let files = [VideoFileInput {
            index: 0,
            display_path: "movie.mp4".into(),
            layout: layout(48, piece_len),
            index_span: None,
            length_known: false,
        }];
        let mut selected = HashSet::new();
        selected.insert(0);
        let ctx = VideoHintContext {
            transfers_allowed: true,
            configured: true,
            selected,
            piece_length: piece_len,
            ..Default::default()
        };
        let before = video_startup_hints(&files, &ctx);
        assert_eq!(before.get(&0), Some(&PiecePriority::Now));
        let during = video_startup_hints(&files, &ctx);
        assert_eq!(during.get(&0), Some(&PiecePriority::Now));
        let middle = (VIDEO_STARTUP_HEAD_BYTES / piece_len) as PieceIndex;
        assert_ne!(during.get(&middle), Some(&PiecePriority::Now));
    }
}
