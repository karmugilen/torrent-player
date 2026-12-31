//! Ghost dial feedback and Ghost Pro bitfield-aware peer recycling.
use std::collections::HashMap;
use std::sync::{atomic::Ordering, Arc};
use std::time::{Duration, Instant};

use parking_lot::Mutex;
use wt_policy::ghost_mode::{GhostDialController, GhostObservation};
use wt_policy::ghost_pro::{
    compute_wanted_pieces, contiguous_wanted_pieces, peer_overlap, GhostProPeerObservation,
    GhostProSwarm, WantedContext, WantedFile,
};
use wt_policy::piece_span::FileLayout;

use crate::peer_exploration::{eligible, live_peers, peer_identity, release_unchanged};
use crate::server::EngineServer;

/// Handshakes save their peers together, at most this long after the first.
const PEER_HINT_FLUSH: Duration = Duration::from_secs(4);

#[derive(Default)]
pub struct GhostState {
    pub(crate) inner: Mutex<GhostInner>,
}
#[derive(Default)]
pub(crate) struct GhostInner {
    generation: u64,
    dial: GhostDialController,
    pro_dial: GhostDialController,
    swarms: HashMap<String, GhostProSwarm>,
}

impl EngineServer {
    /// Invalidates any observation collected before a settings/route change.
    pub fn reset_ghost(&self) {
        let mut state = self.ghost_state.inner.lock();
        state.generation = state.generation.wrapping_add(1);
        state.dial = GhostDialController::default();
        state.pro_dial = GhostDialController::default();
        state.swarms.clear();
        let base = self.dial_rate_per_sec.load(Ordering::SeqCst);
        self.client.inner.dial_limiter.set_limit(base as f64);
        self.client.inner.dial_limiter.set_burst(base);
    }

    pub fn ghost_mode_tick(&self, now: Instant) {
        self.sample_ghost(now, false);
    }
    pub fn ghost_pro_mode_tick(&self, now: Instant) {
        self.sample_ghost(now, true);
    }

    /// Feed an explicit sample through the same controller and limiter as the sampler.
    /// Useful for deterministic clocks, diagnostics and policy replay.
    pub fn sample_ghost_observation(&self, now: Instant, mut observation: GhostObservation) -> i32 {
        let mut state = self.ghost_state.inner.lock();
        let pro = self.ghost_pro_mode.load(Ordering::SeqCst);
        if !pro && !self.ghost_mode.load(Ordering::SeqCst) {
            return self.dial_rate_per_sec.load(Ordering::SeqCst) as i32;
        }
        observation.opportunity &= self.payload_transfers_allowed.load(Ordering::SeqCst);
        self.apply_ghost_observation(&mut state, now, observation, pro)
    }

    fn apply_ghost_observation(
        &self,
        state: &mut GhostInner,
        now: Instant,
        observation: GhostObservation,
        pro: bool,
    ) -> i32 {
        let base = self.dial_rate_per_sec.load(Ordering::SeqCst) as i32;
        let controller = if pro {
            &mut state.pro_dial
        } else {
            &mut state.dial
        };
        let rate = controller.observe(now, observation, base);
        self.client.inner.dial_limiter.set_limit(rate as f64);
        self.client.inner.dial_limiter.set_burst(rate as usize);
        rate
    }

    fn sample_ghost(&self, now: Instant, pro: bool) {
        let enabled = || {
            if pro {
                self.ghost_pro_mode.load(Ordering::SeqCst)
            } else {
                self.ghost_mode.load(Ordering::SeqCst)
            }
        };
        if !enabled() {
            return;
        }
        let generation = self.ghost_state.inner.lock().generation;
        let capacity = self.max_peers.load(Ordering::SeqCst);
        let records: Vec<_> = self.records.read().values().cloned().collect();
        let mut observation = GhostObservation::default();
        let mut cohort = Vec::new();
        for record in &records {
            let rec = record.read();
            if !eligible(self, &rec) {
                if pro {
                    self.ghost_state.inner.lock().swarms.remove(&rec.id);
                }
                continue;
            }
            let stats = rec.current_stats();
            if stats.pieces_complete < rec.torrent.num_pieces() as usize {
                cohort.push(format!("{}:{:?}", rec.id, rec.selected));
                observation.useful_bytes += stats.conn_stats.bytes_read_useful_data;
                observation.opportunity |= stats.pending_peers > 0 && stats.active_peers < capacity;
            }
            if !pro {
                continue;
            }
            // Overlap with the wanted pieces only decides which long-idle peer
            // to release, so it is counted for those peers, when one may go.
            let peers = live_peers(&rec.torrent);
            let identities: Vec<u64> = peers.iter()
                .map(|peer| peer_identity(&rec.torrent, peer.remote_addr)).collect();
            let candidates: Vec<bool> = {
                let mut state = self.ghost_state.inner.lock();
                if generation != state.generation || !enabled() {
                    return;
                }
                let swarm = state.swarms.entry(rec.id.clone()).or_default();
                if !swarm.sample_due(now) {
                    continue;
                }
                let releasing = swarm.may_release(now, peers.len(), capacity, stats.pending_peers);
                peers.iter().zip(&identities).map(|(peer, &id)| {
                    releasing && peer.peer_completion < 1.0 && swarm.idle_candidate(
                        id, peer.conn_stats.bytes_read_useful_data, peer.conn_stats.bytes_written_data, now)
                }).collect()
            };
            let files = rec
                .torrent
                .files()
                .into_iter()
                .map(|f| WantedFile {
                    index: f.index(),
                    selected: rec.selected.contains(&f.index()),
                    layout: FileLayout::for_file(f.offset(), f.length(), rec.piece_length),
                })
                .collect::<Vec<_>>();
            let releasing = candidates.contains(&true);
            let wanted = if releasing { compute_wanted_pieces(
                &files,
                &WantedContext {
                    direct_play: rec.direct_play,
                    file_only: rec.file_only,
                    focused_file: rec.focused_file,
                    piece_length: rec.piece_length,
                    num_pieces: rec.torrent.num_pieces(),
                },
                |p| rec.torrent.piece_complete(p),
            ) } else { Default::default() };
            if releasing && wanted.is_empty() {
                continue;
            }
            let windows = self.playback_windows(&rec.id);
            let contiguous = contiguous_wanted_pieces(&windows, &wanted);
            let observations = peers
                .iter()
                .zip(identities.iter().zip(&candidates))
                .map(|(peer, (&identity, &candidate))| {
                    let key = wt_core::torrent_impls::peer_key_from_addr(peer.remote_addr);
                    let candidate = candidate && rec.torrent.inner.peer_piece_count(key) > 0;
                    let has = |p| rec.torrent.inner.peer_has_piece(key, p);
                    let overlap = |pieces| if candidate { peer_overlap(pieces, has) } else { 0 };
                    GhostProPeerObservation {
                        peer: identity,
                        useful: peer.conn_stats.bytes_read_useful_data,
                        uploaded: peer.conn_stats.bytes_written_data,
                        overlap_pieces: overlap(&wanted),
                        contiguous_overlap: overlap(&contiguous),
                        is_seeder: peer.peer_completion >= 1.0,
                    }
                })
                .collect::<Vec<_>>();
            let mut state = self.ghost_state.inner.lock();
            if generation != state.generation || !enabled() {
                return;
            }
            let victim = state
                .swarms
                .entry(rec.id.clone())
                .or_default()
                .choose_victim(
                    now,
                    &observations,
                    capacity,
                    stats.pending_peers,
                    !contiguous.is_empty(),
                );
            if let Some(victim) = victim {
                if enabled() && eligible(self, &rec) {
                    if let Some(peer) = peers
                        .iter()
                        .zip(&observations)
                        .find_map(|(p, o)| (o.peer == victim).then_some(p))
                    {
                        if release_unchanged(&rec.torrent, peer, victim, true) {
                            self.notify_change();
                        }
                    }
                }
            }
        }
        cohort.sort();
        observation.cohort = cohort.join(",");
        observation.download_limit = self.download_rate_limit.load(Ordering::SeqCst);
        let mut state = self.ghost_state.inner.lock();
        if generation != state.generation || !enabled() {
            return;
        }
        observation.opportunity &= self.payload_transfers_allowed.load(Ordering::SeqCst);

        self.apply_ghost_observation(&mut state, now, observation, pro);
    }

    /// One weakly-owned task shares the existing one-second telemetry clock.
    pub(crate) fn start_policy_sampler(server: &Arc<Self>) {
        let weak = Arc::downgrade(server);
        let wake = Arc::clone(&server.policy_wake);
        server.client.inner.tokio_handle.spawn(async move {
            let mut previous = None;
            let mut next_sleep = Duration::from_secs(1);
            loop {
                if next_sleep > Duration::from_secs(1) {
                    let notified = wake.notified();
                    tokio::pin!(notified);
                    tokio::select! {
                        _ = tokio::time::sleep(next_sleep) => {}
                        _ = &mut notified => {}
                    }
                } else {
                    tokio::time::sleep(next_sleep).await;
                }
                let Some(server) = weak.upgrade() else {
                    break;
                };
                if server.shutting_down.load(Ordering::SeqCst) {
                    break;
                }
                if server.peer_hints.lock().is_dirty() {
                    let saver = server.clone();
                    server.client.inner.tokio_handle.spawn_blocking(move || {
                        saver.peer_hints.lock()
                            .flush_due(&saver.download_dir, Instant::now(), PEER_HINT_FLUSH);
                    });
                }
                let (empty, all_paused, all_inactive) = {
                    let records = server.records.read();
                    if records.is_empty() {
                        (true, true, true)
                    } else {
                        let mut paused = true;
                        let mut inactive = true;
                        for r in records.values() {
                            let rec = r.read();
                            if !rec.paused {
                                paused = false;
                            }
                            if !rec.paused && !rec.resting {
                                inactive = false;
                            }
                        }
                        (false, paused, inactive)
                    }
                };
                let has_readers = !server.playback_readers.lock().is_empty();
                let speeds_nonzero = server.download_speed.load(Ordering::Relaxed) != 0
                    || server.upload_speed.load(Ordering::Relaxed) != 0;

                if empty && !has_readers {
                    if speeds_nonzero {
                        server.download_speed.store(0, Ordering::SeqCst);
                        server.upload_speed.store(0, Ordering::SeqCst);
                    }
                    let fingerprint = server.status_fingerprint();
                    if previous.is_some_and(|last| last != fingerprint) {
                        server.notify_change();
                    }
                    previous = Some(fingerprint);
                    next_sleep = Duration::from_secs(30);
                    continue;
                }

                if all_paused && !has_readers && !speeds_nonzero {
                    let fingerprint = server.status_fingerprint();
                    if previous.is_some_and(|last| last != fingerprint) {
                        server.notify_change();
                    }
                    previous = Some(fingerprint);
                    next_sleep = Duration::from_secs(10);
                    continue;
                }

                let now = Instant::now();
                server.sample_transfer_rates(now);
                if !all_inactive {
                    server.ghost_mode_tick(now);
                    server.ghost_pro_mode_tick(now);
                    server.peer_exploration_tick(now);
                    server.seed_tick();
                }
                server.direct_play_idle_tick(now);
                if has_readers {
                    server.park_idle_readers();
                }
                // Go `dropChokersLoop`: free slots held by peers that keep us
                // choked while we are interested.
                if !all_inactive && server.drop_chokers.load(Ordering::SeqCst) {
                    let after = wt_policy::choke_timeout();
                    for rec in server.records.read().values() {
                        let rec = rec.read();
                        if !rec.resting && !rec.paused {
                            let _ = rec.torrent.drop_chokers(after);
                        }
                    }
                }
                if !all_inactive {
                    server.refresh_torrent_trackers();
                }
                let fingerprint = server.status_fingerprint();
                if previous.is_some_and(|last| last != fingerprint) {
                    server.notify_change();
                }
                previous = Some(fingerprint);
                server.end_stats_tick();
                next_sleep = if all_inactive && !has_readers {
                    Duration::from_secs(5)
                } else {
                    Duration::from_secs(1)
                };
            }
        });
    }
}
