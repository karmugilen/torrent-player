//! Seeding account tracking and torrent-level Seed policy.
//!
//! Port of `engine-go/seeding.go`. Peer-level choke stays in `wt-core` `seed_policy`.

use parking_lot::Mutex;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};

#[derive(Clone, Copy, Debug, Default, Serialize, Deserialize, PartialEq, Eq)]
pub struct SeedAccount {
    pub uploaded: i64,
    pub downloaded: i64,
    pub seconds: i64,
}

/// Engine-wide limits the app posts via `/settings` (atomics on EngineServer).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct SeedLimits {
    pub seeding_enabled: bool,
    pub seeding_allowed: bool,
    /// 0 = unlimited ratio.
    pub seed_ratio_milli: i64,
    /// 0 = unlimited time.
    pub seed_time_minutes: i64,
}

/// Facts about one torrent for torrent-level Seed policy (no HTTP / no peer choke).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct SeedPolicyInput {
    /// Payload transfers allowed, configured, not paused/checking/closed/errored.
    pub active: bool,
    pub direct_play: bool,
    pub has_info: bool,
    pub selected_empty: bool,
    pub complete: bool,
    pub selected_size: i64,
    pub account: SeedAccount,
}

/// Decision for the server seam to apply to the torrent record.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct SeedPolicyDecision {
    pub seeding: bool,
    pub allow_upload: bool,
    pub increment_seed_seconds: bool,
}

/// Pure torrent-level Seed policy. Peer upload choke is a separate seam.
pub struct SeedPolicy;

impl SeedPolicy {
    pub fn evaluate(limits: SeedLimits, input: SeedPolicyInput, tick: bool) -> SeedPolicyDecision {
        if !input.active || input.direct_play || !input.has_info || input.selected_empty {
            return SeedPolicyDecision {
                seeding: false,
                allow_upload: false,
                increment_seed_seconds: false,
            };
        }
        if !input.complete {
            return SeedPolicyDecision {
                seeding: false,
                allow_upload: true,
                increment_seed_seconds: false,
            };
        }
        let size = input.selected_size;
        let account = input.account;
        let ratio = account.uploaded as f64 / size.max(account.downloaded).max(1) as f64;
        let under_ratio =
            limits.seed_ratio_milli == 0 || ratio < limits.seed_ratio_milli as f64 / 1000.0;
        let under_time = limits.seed_time_minutes == 0
            || account.seconds < limits.seed_time_minutes.saturating_mul(60);
        let allowed =
            limits.seeding_enabled && limits.seeding_allowed && under_ratio && under_time;
        if allowed {
            SeedPolicyDecision {
                seeding: true,
                allow_upload: true,
                increment_seed_seconds: tick,
            }
        } else {
            SeedPolicyDecision {
                seeding: false,
                allow_upload: false,
                increment_seed_seconds: false,
            }
        }
    }
}

pub struct SeedingManager {
    accounts: Mutex<HashMap<String, SeedAccount>>,
    save_lock: Mutex<()>,
    path: PathBuf,
}

impl SeedingManager {
    pub fn new(download_dir: impl AsRef<Path>) -> Self {
        let path = download_dir.as_ref().join(".seed-accounts.json");
        let mut map = HashMap::new();
        if let Ok(data) = fs::read(&path) {
            if let Ok(loaded) = serde_json::from_slice::<HashMap<String, SeedAccount>>(&data) {
                map = loaded;
            }
        }
        Self {
            accounts: Mutex::new(map),
            save_lock: Mutex::new(()),
            path,
        }
    }

    pub fn get_account(&self, hash: &str) -> SeedAccount {
        self.accounts.lock().get(hash).copied().unwrap_or_default()
    }

    pub fn update_account(&self, hash: &str, account: SeedAccount) {
        self.accounts.lock().insert(hash.to_string(), account);
    }

    pub fn save(&self) {
        use std::io::Write;
        let _serial = self.save_lock.lock();
        let bytes = serde_json::to_vec(&*self.accounts.lock());
        if let Ok(bytes) = bytes {
            let tmp = self.path.with_extension("tmp");
            let result = (|| -> std::io::Result<()> {
                let mut opts = fs::OpenOptions::new();
                opts.create(true).truncate(true).write(true);
                #[cfg(unix)]
                {
                    use std::os::unix::fs::OpenOptionsExt;
                    opts.mode(0o600);
                }
                let mut file = opts.open(&tmp)?;
                file.write_all(&bytes)?;
                fs::rename(&tmp, &self.path)
            })();
            if result.is_err() {
                let _ = fs::remove_file(tmp);
            }
        }
    }
}

/// Lifetime totals include the previous engine session's persisted account.
pub fn seed_totals(rec: &crate::server::TorrentRecord) -> SeedAccount {
    let stats = rec.torrent.stats().conn_stats;
    SeedAccount {
        uploaded: rec.seed_base.uploaded + stats.bytes_written_data,
        downloaded: rec.seed_base.downloaded + stats.bytes_read_data,
        seconds: rec.seed_base.seconds,
    }
}

impl crate::server::EngineServer {
    pub(crate) fn apply_seeding_policy(&self, rec: &mut crate::server::TorrentRecord, tick: bool) {
        use std::sync::atomic::Ordering;
        let was = rec.seeding;
        let active = self.payload_transfers_allowed.load(Ordering::SeqCst)
            && rec.configured
            && !rec.paused
            && !rec.checking
            && !rec.torrent.closed()
            && rec.error.is_none();

        let (complete, selected_size, has_info) = if rec.torrent.info().is_some() {
            let files = rec.torrent.files();
            let selected: Vec<_> = rec.selected.iter().filter_map(|i| files.get(*i)).collect();
            let size: i64 = selected.iter().map(|f| f.length()).sum();
            let complete = selected.len() == rec.selected.len()
                && size > 0
                && selected.iter().all(|f| f.bytes_completed() >= f.length());
            (complete, size, true)
        } else {
            (false, 0, false)
        };

        let limits = SeedLimits {
            seeding_enabled: self.seeding_enabled.load(Ordering::SeqCst),
            seeding_allowed: self.seeding_allowed.load(Ordering::SeqCst),
            seed_ratio_milli: self.seed_ratio_milli.load(Ordering::SeqCst),
            seed_time_minutes: self.seed_time_minutes.load(Ordering::SeqCst),
        };
        let input = SeedPolicyInput {
            active,
            direct_play: rec.direct_play,
            has_info,
            selected_empty: rec.selected.is_empty(),
            complete,
            selected_size,
            account: seed_totals(rec),
        };
        let decision = SeedPolicy::evaluate(limits, input, tick);

        // Inactive / Direct Play / no metadata: clear seeding flag only; leave upload bit alone.
        if !active || rec.direct_play || !has_info || rec.selected.is_empty() {
            rec.seeding = false;
            if was {
                self.notify_change();
            }
            return;
        }

        if decision.allow_upload {
            rec.torrent.allow_data_upload();
        } else {
            rec.torrent.disallow_data_upload();
        }
        rec.seeding = decision.seeding;
        if decision.increment_seed_seconds {
            rec.seed_base.seconds += 1;
        }
        if was != rec.seeding {
            self.notify_change();
        }
    }

    pub fn seed_tick(&self) {
        let records: Vec<_> = self.records.read().values().cloned().collect();
        for record in records {
            let mut rec = record.write();
            self.apply_seeding_policy(&mut rec, true);
            self.seeding
                .update_account(&rec.info_hash, seed_totals(&rec));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn limits(enabled: bool, allowed: bool, ratio_milli: i64, minutes: i64) -> SeedLimits {
        SeedLimits {
            seeding_enabled: enabled,
            seeding_allowed: allowed,
            seed_ratio_milli: ratio_milli,
            seed_time_minutes: minutes,
        }
    }

    fn complete_input(account: SeedAccount) -> SeedPolicyInput {
        SeedPolicyInput {
            active: true,
            direct_play: false,
            has_info: true,
            selected_empty: false,
            complete: true,
            selected_size: 1_000,
            account,
        }
    }

    #[test]
    fn incomplete_allows_upload_without_seeding_flag() {
        let d = SeedPolicy::evaluate(
            limits(true, true, 2000, 180),
            SeedPolicyInput {
                active: true,
                direct_play: false,
                has_info: true,
                selected_empty: false,
                complete: false,
                selected_size: 500,
                account: SeedAccount::default(),
            },
            true,
        );
        assert!(!d.seeding);
        assert!(d.allow_upload);
        assert!(!d.increment_seed_seconds);
    }

    #[test]
    fn complete_under_limits_seeds_and_ticks() {
        let d = SeedPolicy::evaluate(
            limits(true, true, 2000, 180),
            complete_input(SeedAccount {
                uploaded: 500,
                downloaded: 1000,
                seconds: 10,
            }),
            true,
        );
        assert!(d.seeding);
        assert!(d.allow_upload);
        assert!(d.increment_seed_seconds);
    }

    #[test]
    fn ratio_zero_is_unlimited() {
        let d = SeedPolicy::evaluate(
            limits(true, true, 0, 180),
            complete_input(SeedAccount {
                uploaded: 50_000,
                downloaded: 1_000,
                seconds: 10,
            }),
            false,
        );
        assert!(d.seeding);
    }

    #[test]
    fn over_ratio_disallows() {
        let d = SeedPolicy::evaluate(
            limits(true, true, 1000, 0),
            complete_input(SeedAccount {
                uploaded: 2_000,
                downloaded: 1_000,
                seconds: 0,
            }),
            true,
        );
        assert!(!d.seeding);
        assert!(!d.allow_upload);
    }

    #[test]
    fn device_gate_off_stops_seed() {
        let d = SeedPolicy::evaluate(
            limits(true, false, 2000, 180),
            complete_input(SeedAccount::default()),
            true,
        );
        assert!(!d.seeding);
        assert!(!d.allow_upload);
    }

    #[test]
    fn inactive_or_direct_play_clears_seed() {
        let mut input = complete_input(SeedAccount::default());
        input.direct_play = true;
        let d = SeedPolicy::evaluate(limits(true, true, 2000, 180), input, true);
        assert!(!d.seeding);
        assert!(!d.allow_upload);
    }
}
