//! Pure playback-open planner (`PlaybackSession::open` gates and initial sizing).
//!
//! The engine gathers host snapshot facts, then calls [`PlaybackOpenPlan::evaluate`].
//! Session adapters open the reader, apply focus, and construct the session from
//! [`PlaybackOpenDecision`]. Host I/O stays outside.

use crate::constants::{
    DIRECT_STARTUP_HEAD, DIRECT_STARTUP_TAIL, PLAYBACK_BOOST_HEAD_BYTES,
    PLAYBACK_BOOST_READAHEAD_BYTES, PLAYBACK_BOOST_TAIL_BYTES, PLAYBACK_READAHEAD_BYTES,
    PLAYBACK_SCRUB_JUMP_BYTES, PLAYBACK_URGENT_BYTES, VIDEO_STARTUP_HEAD_BYTES,
    VIDEO_STARTUP_TAIL_BYTES,
};
use crate::piece_span::{span_from_file, FileLayout, PieceSpan};

/// Settled forward span = urgent tip + readahead (Go `playbackWindowBytes`).
pub const PLAYBACK_WINDOW_BYTES: i64 = PLAYBACK_URGENT_BYTES + PLAYBACK_READAHEAD_BYTES;

/// Direct Play open forward window (urgent tip + early readahead on open).
pub const DIRECT_PLAY_OPEN_FORWARD_BYTES: i64 = 8 << 20;

/// Direct Play simultaneous reader cap (Go: 4). Kept here so gates stay pure.
pub const DIRECT_PLAY_MAX_READERS: usize = 4;

/// Why open was refused. The session maps these to `io::Error`.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum PlaybackOpenDeny {
    NotConfigured,
    InvalidFileIndex,
    PayloadPaused,
    NotSelectedForPlayback,
    TooManyReaders,
}

impl PlaybackOpenDeny {
    pub fn message(self) -> &'static str {
        match self {
            Self::NotConfigured | Self::NotSelectedForPlayback => {
                "file is not configured for playback"
            }
            Self::InvalidFileIndex => "invalid file index",
            Self::PayloadPaused => "payload transfers are paused",
            Self::TooManyReaders => "too many simultaneous playback readers",
        }
    }
}

/// Facts the session gathers before one open evaluation.
#[derive(Clone, Debug)]
pub struct PlaybackOpenInput {
    /// When false (unit-test `open_with_backend`), gates are skipped.
    pub enforce_gates: bool,
    pub configured: bool,
    pub file_index: usize,
    pub file_count: usize,
    pub file_verified: bool,
    pub file_selected: bool,
    pub file_length: i64,
    pub piece_length: i64,
    pub torrent_offset: i64,
    pub begin_piece: u32,
    pub end_piece: u32,
    pub playback_allowed: bool,
    pub direct_play: bool,
    pub open_reader_count: usize,
    pub boost: bool,
    /// Requested start byte; planner clamps to `[0, length)`.
    pub start: i64,
    /// Coordinator preview position; used for open-time scrub detection.
    pub preview_position: i64,
}

/// Pure outcome for the session to apply after host reader open.
#[derive(Clone, Debug, PartialEq)]
pub struct PlaybackOpenDecision {
    pub forward_bytes: i64,
    pub startup_head_bytes: i64,
    pub startup_tail_bytes: i64,
    pub head_span: PieceSpan,
    pub tail_span: PieceSpan,
    pub resume_offset: i64,
    pub scrubbing: bool,
    pub mark_seek_started: bool,
}

/// Pure open planner. Host I/O and session construction stay in the engine.
pub struct PlaybackOpenPlan;

impl PlaybackOpenPlan {
    pub fn evaluate(input: PlaybackOpenInput) -> Result<PlaybackOpenDecision, PlaybackOpenDeny> {
        if input.enforce_gates {
            if !input.configured {
                return Err(PlaybackOpenDeny::NotConfigured);
            }
            if input.file_index >= input.file_count {
                return Err(PlaybackOpenDeny::InvalidFileIndex);
            }
            if !input.playback_allowed && !input.file_verified {
                return Err(PlaybackOpenDeny::PayloadPaused);
            }
            if !input.file_selected && (input.direct_play || !input.file_verified) {
                return Err(PlaybackOpenDeny::NotSelectedForPlayback);
            }
            if input.direct_play && input.open_reader_count >= DIRECT_PLAY_MAX_READERS {
                return Err(PlaybackOpenDeny::TooManyReaders);
            }
        }

        let mut forward = PLAYBACK_WINDOW_BYTES;
        let (mut head_bytes, mut tail_bytes) = (VIDEO_STARTUP_HEAD_BYTES, VIDEO_STARTUP_TAIL_BYTES);
        if input.boost {
            forward = PLAYBACK_URGENT_BYTES + PLAYBACK_BOOST_READAHEAD_BYTES;
            head_bytes = PLAYBACK_BOOST_HEAD_BYTES;
            tail_bytes = PLAYBACK_BOOST_TAIL_BYTES;
        }
        // Stream-mode / completion refresh uses the Direct Play durable windows.
        if input.direct_play && !input.boost {
            forward = DIRECT_PLAY_OPEN_FORWARD_BYTES;
            head_bytes = DIRECT_STARTUP_HEAD;
            tail_bytes = DIRECT_STARTUP_TAIL;
        }

        let layout = FileLayout {
            torrent_offset: input.torrent_offset,
            length: input.file_length,
            begin_piece: input.begin_piece,
            end_piece: input.end_piece,
        };
        let head_span = span_from_file(
            &layout,
            input.piece_length,
            0,
            head_bytes.min(input.file_length),
        );
        let tail_span = if input.file_length > tail_bytes {
            span_from_file(
                &layout,
                input.piece_length,
                input.file_length - tail_bytes,
                input.file_length,
            )
        } else {
            PieceSpan::default()
        };

        let resume_offset = if input.start >= 0 && input.start < input.file_length {
            input.start
        } else {
            0
        };

        // A seek arrives as a new request, so this open is where it is detected:
        // there is no earlier offset for update_window to compare with.
        let open_scrub = !(0..PLAYBACK_SCRUB_JUMP_BYTES)
            .contains(&(resume_offset - input.preview_position))
            && resume_offset >= head_bytes
            && resume_offset < input.file_length.saturating_sub(tail_bytes);

        Ok(PlaybackOpenDecision {
            forward_bytes: forward,
            startup_head_bytes: head_bytes,
            startup_tail_bytes: tail_bytes,
            head_span,
            tail_span,
            resume_offset,
            scrubbing: open_scrub,
            mark_seek_started: open_scrub,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn base(length: i64) -> PlaybackOpenInput {
        let piece = 1 << 20;
        let pieces = ((length + piece - 1) / piece) as u32;
        PlaybackOpenInput {
            enforce_gates: true,
            configured: true,
            file_index: 0,
            file_count: 1,
            file_verified: true,
            file_selected: true,
            file_length: length,
            piece_length: piece,
            torrent_offset: 0,
            begin_piece: 0,
            end_piece: pieces,
            playback_allowed: true,
            direct_play: false,
            open_reader_count: 0,
            boost: false,
            start: 0,
            preview_position: 0,
        }
    }

    #[test]
    fn default_sizing_matches_window_bytes() {
        let d = PlaybackOpenPlan::evaluate(base(64 << 20)).unwrap();
        assert_eq!(d.forward_bytes, PLAYBACK_WINDOW_BYTES);
        assert_eq!(d.startup_head_bytes, VIDEO_STARTUP_HEAD_BYTES);
        assert_eq!(d.startup_tail_bytes, VIDEO_STARTUP_TAIL_BYTES);
        assert!(!d.head_span.empty());
        assert!(!d.tail_span.empty());
        assert!(!d.scrubbing);
    }

    #[test]
    fn boost_widens_forward_and_startup() {
        let mut input = base(128 << 20);
        input.boost = true;
        let d = PlaybackOpenPlan::evaluate(input).unwrap();
        assert_eq!(
            d.forward_bytes,
            PLAYBACK_URGENT_BYTES + PLAYBACK_BOOST_READAHEAD_BYTES
        );
        assert_eq!(d.startup_head_bytes, PLAYBACK_BOOST_HEAD_BYTES);
        assert_eq!(d.startup_tail_bytes, PLAYBACK_BOOST_TAIL_BYTES);
    }

    #[test]
    fn direct_play_uses_durable_startup_when_not_boosted() {
        let mut input = base(64 << 20);
        input.direct_play = true;
        let d = PlaybackOpenPlan::evaluate(input).unwrap();
        assert_eq!(d.forward_bytes, DIRECT_PLAY_OPEN_FORWARD_BYTES);
        assert_eq!(d.startup_head_bytes, DIRECT_STARTUP_HEAD);
        assert_eq!(d.startup_tail_bytes, DIRECT_STARTUP_TAIL);
    }

    #[test]
    fn boost_wins_over_direct_play_sizing() {
        let mut input = base(128 << 20);
        input.direct_play = true;
        input.boost = true;
        let d = PlaybackOpenPlan::evaluate(input).unwrap();
        assert_eq!(d.startup_head_bytes, PLAYBACK_BOOST_HEAD_BYTES);
        assert_eq!(
            d.forward_bytes,
            PLAYBACK_URGENT_BYTES + PLAYBACK_BOOST_READAHEAD_BYTES
        );
    }

    #[test]
    fn gates_reject_unconfigured() {
        let mut input = base(8 << 20);
        input.configured = false;
        assert_eq!(
            PlaybackOpenPlan::evaluate(input).unwrap_err(),
            PlaybackOpenDeny::NotConfigured
        );
    }

    #[test]
    fn gates_reject_payload_paused_unverified() {
        let mut input = base(8 << 20);
        input.playback_allowed = false;
        input.file_verified = false;
        assert_eq!(
            PlaybackOpenPlan::evaluate(input).unwrap_err(),
            PlaybackOpenDeny::PayloadPaused
        );
        assert_eq!(
            PlaybackOpenDeny::PayloadPaused.message(),
            "payload transfers are paused"
        );
    }

    #[test]
    fn gates_allow_verified_when_payload_paused() {
        let mut input = base(8 << 20);
        input.playback_allowed = false;
        input.file_verified = true;
        assert!(PlaybackOpenPlan::evaluate(input).is_ok());
    }

    #[test]
    fn gates_reject_unselected_direct_play() {
        let mut input = base(8 << 20);
        input.file_selected = false;
        input.direct_play = true;
        input.file_verified = true;
        assert_eq!(
            PlaybackOpenPlan::evaluate(input).unwrap_err(),
            PlaybackOpenDeny::NotSelectedForPlayback
        );
    }

    #[test]
    fn gates_reject_too_many_direct_readers() {
        let mut input = base(8 << 20);
        input.direct_play = true;
        input.open_reader_count = DIRECT_PLAY_MAX_READERS;
        assert_eq!(
            PlaybackOpenPlan::evaluate(input).unwrap_err(),
            PlaybackOpenDeny::TooManyReaders
        );
    }

    #[test]
    fn enforce_gates_false_skips_denies() {
        let mut input = base(8 << 20);
        input.enforce_gates = false;
        input.configured = false;
        input.file_index = 99;
        input.direct_play = true;
        input.open_reader_count = 100;
        assert!(PlaybackOpenPlan::evaluate(input).is_ok());
    }

    #[test]
    fn open_scrub_when_resume_far_from_preview() {
        let mut input = base(64 << 20);
        input.start = VIDEO_STARTUP_HEAD_BYTES + PLAYBACK_SCRUB_JUMP_BYTES + 100;
        input.preview_position = 0;
        let d = PlaybackOpenPlan::evaluate(input).unwrap();
        assert!(d.scrubbing);
        assert!(d.mark_seek_started);
        assert_eq!(d.resume_offset, VIDEO_STARTUP_HEAD_BYTES + PLAYBACK_SCRUB_JUMP_BYTES + 100);
    }

    #[test]
    fn no_open_scrub_near_preview() {
        let mut input = base(64 << 20);
        input.start = 1000;
        input.preview_position = 500;
        let d = PlaybackOpenPlan::evaluate(input).unwrap();
        assert!(!d.scrubbing);
    }

    #[test]
    fn short_file_empty_tail_span() {
        let d = PlaybackOpenPlan::evaluate(base(1024)).unwrap();
        assert!(d.tail_span.empty());
        assert!(!d.head_span.empty());
    }
}
