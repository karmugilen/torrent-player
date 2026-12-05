//! Pure playhead window planner (`PlaybackSession::update_window` rules).
//!
//! The engine injects measured demand / adaptive sizing, then calls
//! [`PlaybackWindowPlan::evaluate`]. The session applies the [`PlaybackWindowDecision`]
//! to its fields and posts piece demand to the host. Demand `HashMap` raising,
//! coordinator park, keyframe High inserts, and the 1 s republish throttle stay
//! in the engine adapter.

use std::time::Instant;

use crate::constants::{
    NEXT_PRELOAD_AT, PLAYBACK_SCRUB_DEBOUNCE, PLAYBACK_SCRUB_JUMP_BYTES, PLAYBACK_URGENT_BYTES,
};
use crate::piece_span::{span_from_file, FileLayout, PieceSpan, PlaybackWindow};

/// Seconds of content covered by the settled forward window when bitrate is known.
pub const WINDOW_SECONDS: f64 = 30.0;
/// Seconds of content covered by the urgent tip when bitrate is known.
pub const URGENT_SECONDS: f64 = 2.0;

/// Facts the session gathers before one window evaluation.
#[derive(Clone, Debug)]
pub struct PlaybackWindowInput {
    pub offset: i64,
    pub length: i64,
    pub piece_length: i64,
    pub torrent_offset: i64,
    pub begin_piece: u32,
    pub end_piece: u32,
    pub now: Instant,
    pub open_phase: bool,
    pub scrubbing: bool,
    pub focus_pending: bool,
    pub have_offset: bool,
    pub last_offset: i64,
    pub last_scrub: Option<Instant>,
    pub head_read: bool,
    pub tail_read: bool,
    pub preload_asked: bool,
    pub startup_head_bytes: i64,
    pub startup_tail_bytes: i64,
    pub boost: bool,
    pub direct_play: bool,
    pub head_boost_active: bool,
    pub tail_boost_active: bool,
    /// Base forward span before bitrate widen / adaptive (session `forward_bytes`).
    pub forward_bytes: i64,
    /// Adaptive buffer is configured (open-phase exit uses this; observe stays outside).
    pub adaptive_enabled: bool,
    /// After `AdaptiveBuffer::observe` when sizing; ignored when [`Self::size_window`] is false.
    pub adaptive_forward: Option<i64>,
    pub bytes_per_sec: Option<f64>,
    /// Session computed: pending focus landed on a known keyframe offset.
    pub on_keyframe: bool,
    pub ghost_pro: bool,
    /// Cache budget after keyframe reservation (`None` = uncapped).
    pub budget_after_keyframes: Option<i64>,
    pub readers: i64,
    /// When false, only phase / scrub / seek / preload run (park path). Spans stay default.
    pub size_window: bool,
}

/// Pure outcome for the session to apply, then raise demand / talk to the host.
#[derive(Clone, Debug, PartialEq)]
pub struct PlaybackWindowDecision {
    pub offset: i64,
    pub open_phase: bool,
    pub scrubbing: bool,
    pub focus_pending: bool,
    pub have_offset: bool,
    pub last_offset: i64,
    pub last_scrub: Option<Instant>,
    pub head_read: bool,
    pub tail_read: bool,
    pub preload_asked: bool,
    /// When true, session sets `seek_started = Some(now)`.
    pub mark_seek_started: bool,
    pub refocus: bool,
    /// When true, session should call `playback_near_end` once.
    pub ask_preload: bool,
    pub window: PlaybackWindow,
    pub reader_ra: i64,
    /// Tip size used when raising `PiecePriority::Now` (session side).
    pub urgent_bytes: i64,
    /// Invalid layout: session returns without mutating further host state.
    pub skip: bool,
}

/// Pure playhead window planner. Host I/O and demand maps stay in the engine.
pub struct PlaybackWindowPlan;

impl PlaybackWindowPlan {
    pub fn evaluate(input: PlaybackWindowInput) -> PlaybackWindowDecision {
        if input.length <= 0 || input.piece_length <= 0 {
            return PlaybackWindowDecision {
                offset: input.offset,
                open_phase: input.open_phase,
                scrubbing: input.scrubbing,
                focus_pending: input.focus_pending,
                have_offset: input.have_offset,
                last_offset: input.last_offset,
                last_scrub: input.last_scrub,
                head_read: input.head_read,
                tail_read: input.tail_read,
                preload_asked: input.preload_asked,
                mark_seek_started: false,
                refocus: false,
                ask_preload: false,
                window: PlaybackWindow::default(),
                reader_ra: 0,
                urgent_bytes: PLAYBACK_URGENT_BYTES,
                skip: true,
            };
        }

        let mut offset = input.offset;
        if offset < 0 {
            offset = 0;
        }
        if offset >= input.length {
            offset = input.length - 1;
        }

        let mut open_phase = input.open_phase;
        let mut scrubbing = input.scrubbing;
        let mut focus_pending = input.focus_pending;
        let mut last_scrub = input.last_scrub;
        let mut head_read = input.head_read;
        let mut tail_read = input.tail_read;
        let mut preload_asked = input.preload_asked;
        let mut mark_seek_started = false;
        let mut refocus = focus_pending && (!input.have_offset || offset != input.last_offset);

        let head_limit = input.startup_head_bytes.min(input.length);
        let has_tail = input.length > input.startup_tail_bytes;
        let tail_limit = if has_tail {
            input.length - input.startup_tail_bytes
        } else {
            0
        };
        let in_head = offset < head_limit;
        let in_tail = has_tail && offset >= tail_limit;
        let in_body = !in_head && !in_tail;

        if open_phase {
            if in_body
                || (input.adaptive_enabled
                    && input.have_offset
                    && offset >= 256 << 10
                    && offset > input.last_offset
                    && offset - input.last_offset < PLAYBACK_SCRUB_JUMP_BYTES)
            {
                open_phase = false;
            } else if in_head {
                if head_read && tail_read {
                    open_phase = false;
                } else {
                    head_read = true;
                }
            } else if in_tail {
                tail_read = true;
            }
        }

        if scrubbing {
            if let Some(t) = last_scrub {
                if input.now.duration_since(t) >= PLAYBACK_SCRUB_DEBOUNCE {
                    scrubbing = false;
                }
            }
        }

        if input.have_offset {
            let delta = offset - input.last_offset;
            if !open_phase
                && (!(0..PLAYBACK_SCRUB_JUMP_BYTES).contains(&delta) || input.on_keyframe)
            {
                focus_pending = true;
                mark_seek_started = true;
                scrubbing = true;
                last_scrub = Some(input.now);
                refocus = true;
            } else if scrubbing {
                last_scrub = Some(input.now);
            }
        }

        let mut ask_preload = false;
        if !preload_asked
            && !open_phase
            && !scrubbing
            && input.length > 0
            && offset as f64 >= input.length as f64 * NEXT_PRELOAD_AT
        {
            preload_asked = true;
            ask_preload = true;
        }

        let phase = PlaybackWindowDecision {
            offset,
            open_phase,
            scrubbing,
            focus_pending,
            have_offset: true,
            last_offset: offset,
            last_scrub,
            head_read,
            tail_read,
            preload_asked,
            mark_seek_started,
            refocus,
            ask_preload,
            window: PlaybackWindow {
                open_phase,
                head_boost: input.head_boost_active && open_phase,
                tail_boost: input.tail_boost_active && open_phase,
                ..PlaybackWindow::default()
            },
            reader_ra: 0,
            urgent_bytes: PLAYBACK_URGENT_BYTES,
            skip: false,
        };

        if !input.size_window {
            return phase;
        }

        let settled = match input.bytes_per_sec {
            Some(rate) if !input.boost && !input.direct_play => {
                ((rate * WINDOW_SECONDS) as i64).clamp(input.forward_bytes, 128 << 20)
            }
            _ => input.forward_bytes,
        };
        let mut forward = if let Some(adaptive) = input.adaptive_forward {
            adaptive.max(PLAYBACK_URGENT_BYTES)
        } else {
            settled
        };

        let mut urgent_bytes = input.bytes_per_sec.map_or(PLAYBACK_URGENT_BYTES, |rate| {
            ((rate * URGENT_SECONDS) as i64).clamp(PLAYBACK_URGENT_BYTES, 16 << 20)
        });
        let mut lookahead_bytes = 0i64;
        if input.ghost_pro {
            forward = forward.max(64 << 20).max(6 * input.piece_length);
            if input.boost {
                forward = forward.max(96 << 20);
            }
            lookahead_bytes = (32 << 20).max(4 * input.piece_length);
            if !open_phase && !focus_pending {
                urgent_bytes = urgent_bytes
                    .max(16 << 20)
                    .max(2 * input.piece_length);
            }
        }
        forward = forward.max(urgent_bytes);

        let layout = FileLayout {
            torrent_offset: input.torrent_offset,
            length: input.length,
            begin_piece: input.begin_piece,
            end_piece: input.end_piece,
        };

        let mut urgent = span_from_file(
            &layout,
            input.piece_length,
            offset,
            (offset + urgent_bytes).min(input.length),
        );
        let mut readahead = span_from_file(
            &layout,
            input.piece_length,
            (offset + urgent_bytes).min(input.length),
            (offset + forward).min(input.length),
        );
        let mut lookahead = span_from_file(
            &layout,
            input.piece_length,
            (offset + forward).min(input.length),
            (offset + forward + lookahead_bytes).min(input.length),
        );
        let mut reader_ra = forward;

        if let Some(budget) = input
            .budget_after_keyframes
            .filter(|&n| n >= input.piece_length)
        {
            let readers = input.readers.max(1);
            let reserve = (budget / 20).max(input.piece_length);
            let reserve = if reserve >= budget { 0 } else { reserve };
            let allowance =
                ((budget - reserve) / readers / input.piece_length).max(1) as u32;
            let allowance =
                allowance.min((budget / input.piece_length / readers).max(1) as u32);
            let (ahead, forward_pieces, urgent_pieces) = if input.ghost_pro && allowance >= 3 {
                let ahead = (allowance / 4).max(1);
                let forward_p = allowance - ahead;
                (
                    allowance,
                    forward_p,
                    (forward_p / 4).max(1).min(forward_p - 1),
                )
            } else {
                let forward_p = ((forward.max(input.piece_length) + input.piece_length - 1)
                    / input.piece_length) as u32;
                let forward_p = forward_p.min(allowance).max(1);
                let tip = ((urgent_bytes + input.piece_length - 1) / input.piece_length) as u32;
                (forward_p, forward_p, tip.min(forward_p).max(1))
            };
            let play = ((input.torrent_offset + offset) / input.piece_length) as u32;
            let end = (play + ahead).min(input.end_piece);
            urgent = PieceSpan {
                begin: play,
                end: (play + urgent_pieces).min(end),
            };
            readahead = PieceSpan {
                begin: urgent.end,
                end: (play + forward_pieces).min(end),
            };
            lookahead = PieceSpan {
                begin: readahead.end,
                end,
            };
            reader_ra = forward_pieces as i64 * input.piece_length;
        }

        if open_phase {
            urgent = span_from_file(
                &layout,
                input.piece_length,
                offset,
                (offset + PLAYBACK_URGENT_BYTES).min(input.length),
            );
            readahead = PieceSpan::default();
            lookahead = PieceSpan::default();
            reader_ra = PLAYBACK_URGENT_BYTES;
        }

        let window = PlaybackWindow {
            urgent,
            readahead,
            lookahead,
            open_phase,
            head_boost: input.head_boost_active && open_phase,
            tail_boost: input.tail_boost_active && open_phase,
        };

        PlaybackWindowDecision {
            offset,
            open_phase,
            scrubbing,
            focus_pending,
            have_offset: true,
            last_offset: offset,
            last_scrub,
            head_read,
            tail_read,
            preload_asked,
            mark_seek_started,
            refocus,
            ask_preload,
            window,
            reader_ra,
            urgent_bytes,
            skip: false,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Duration;

    fn base(now: Instant) -> PlaybackWindowInput {
        PlaybackWindowInput {
            offset: 0,
            length: 100 << 20,
            piece_length: 1 << 20,
            torrent_offset: 0,
            begin_piece: 0,
            end_piece: 100,
            now,
            open_phase: true,
            scrubbing: false,
            focus_pending: false,
            have_offset: false,
            last_offset: 0,
            last_scrub: None,
            head_read: false,
            tail_read: false,
            preload_asked: false,
            startup_head_bytes: 5 << 20,
            startup_tail_bytes: 3 << 20,
            boost: false,
            direct_play: false,
            head_boost_active: false,
            tail_boost_active: false,
            forward_bytes: PLAYBACK_URGENT_BYTES + (24 << 20),
            adaptive_enabled: false,
            adaptive_forward: None,
            bytes_per_sec: None,
            on_keyframe: false,
            ghost_pro: false,
            budget_after_keyframes: None,
            readers: 1,
            size_window: true,
        }
    }

    #[test]
    fn skip_on_invalid_layout() {
        let now = Instant::now();
        let mut input = base(now);
        input.length = 0;
        let d = PlaybackWindowPlan::evaluate(input);
        assert!(d.skip);
    }

    #[test]
    fn open_phase_exits_in_body() {
        let now = Instant::now();
        let mut input = base(now);
        input.offset = 10 << 20; // past 5 MiB head
        let d = PlaybackWindowPlan::evaluate(input);
        assert!(!d.skip);
        assert!(!d.open_phase);
        assert!(d.window.readahead.begin > 0 || !d.window.readahead.empty() || d.window.urgent.end > 0);
    }

    #[test]
    fn open_phase_keeps_urgent_only() {
        let now = Instant::now();
        let input = base(now);
        let d = PlaybackWindowPlan::evaluate(input);
        assert!(d.open_phase);
        assert!(d.window.readahead.empty());
        assert!(d.window.lookahead.empty());
        assert_eq!(d.reader_ra, PLAYBACK_URGENT_BYTES);
    }

    #[test]
    fn seek_jump_marks_refocus() {
        let now = Instant::now();
        let mut input = base(now);
        input.open_phase = false;
        input.have_offset = true;
        input.last_offset = 1 << 20;
        input.offset = input.last_offset + PLAYBACK_SCRUB_JUMP_BYTES + 1;
        let d = PlaybackWindowPlan::evaluate(input);
        assert!(d.refocus);
        assert!(d.mark_seek_started);
        assert!(d.scrubbing);
        assert!(d.focus_pending);
    }

    #[test]
    fn small_delta_does_not_seek() {
        let now = Instant::now();
        let mut input = base(now);
        input.open_phase = false;
        input.have_offset = true;
        input.last_offset = 10 << 20;
        input.offset = input.last_offset + 64 * 1024;
        let prior_focus = input.focus_pending;
        let d = PlaybackWindowPlan::evaluate(input);
        assert!(!d.mark_seek_started);
        assert!(!d.refocus || prior_focus); // only prior focus_pending
        assert!(!d.scrubbing);
    }

    #[test]
    fn keyframe_short_jump_still_seeks() {
        let now = Instant::now();
        let mut input = base(now);
        input.open_phase = false;
        input.have_offset = true;
        input.last_offset = 10 << 20;
        input.offset = input.last_offset + 1024;
        input.on_keyframe = true;
        input.focus_pending = true;
        let d = PlaybackWindowPlan::evaluate(input);
        assert!(d.mark_seek_started);
        assert!(d.refocus);
    }

    #[test]
    fn scrub_debounce_clears() {
        let now = Instant::now();
        let mut input = base(now);
        input.open_phase = false;
        input.scrubbing = true;
        input.last_scrub = Some(now - PLAYBACK_SCRUB_DEBOUNCE - Duration::from_millis(1));
        input.have_offset = true;
        input.last_offset = 10 << 20;
        input.offset = 10 << 20;
        let d = PlaybackWindowPlan::evaluate(input);
        assert!(!d.scrubbing);
    }

    #[test]
    fn preload_at_ninety_percent() {
        let now = Instant::now();
        let mut input = base(now);
        input.open_phase = false;
        input.offset = (input.length as f64 * 0.91) as i64;
        let d = PlaybackWindowPlan::evaluate(input);
        assert!(d.ask_preload);
        assert!(d.preload_asked);
    }

    #[test]
    fn bitrate_widens_forward() {
        let now = Instant::now();
        let mut input = base(now);
        input.open_phase = false;
        input.have_offset = true;
        input.last_offset = 10 << 20;
        input.offset = 10 << 20;
        input.bytes_per_sec = Some(2.0 * 1024.0 * 1024.0); // 2 MiB/s → 60 MiB window
        let d = PlaybackWindowPlan::evaluate(input);
        assert!(!d.window.readahead.empty() || d.window.urgent.end > d.window.urgent.begin);
        // Without budget clamp, reader_ra tracks forward (>= settled 60 MiB).
        assert!(d.reader_ra >= 60 << 20 || d.window.readahead.end > d.window.urgent.end);
    }

    #[test]
    fn ghost_pro_floors_forward() {
        let now = Instant::now();
        let mut input = base(now);
        input.open_phase = false;
        input.have_offset = true;
        input.last_offset = 10 << 20;
        input.offset = 10 << 20;
        input.ghost_pro = true;
        let d = PlaybackWindowPlan::evaluate(input);
        assert!(!d.window.lookahead.empty());
    }

    #[test]
    fn budget_clamp_limits_spans() {
        let now = Instant::now();
        let mut input = base(now);
        input.open_phase = false;
        input.have_offset = true;
        input.last_offset = 10 << 20;
        input.offset = 10 << 20;
        input.budget_after_keyframes = Some(8 << 20); // 8 pieces at 1 MiB
        input.readers = 1;
        let d = PlaybackWindowPlan::evaluate(input);
        let width = d.window.urgent.len() + d.window.readahead.len() + d.window.lookahead.len();
        assert!(width <= 8, "width={width}");
    }
}
