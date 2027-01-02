//! Direct Play: startup pieces, verified stream reads and preview files.

use super::piece::dispatch_stream_callback;
use super::*;

/// Sliding forward window of startup episodes: the open one and the next two.
const MAX_DIRECT_STARTUP_EPISODES: usize = 3;
/// Cap how much head+tail disk a season pack may pin for that window.
const DIRECT_STARTUP_PACK_BUDGET: i64 = 64 << 20;

impl DocumentTorrentStorage {
    /// Selected videos whose startup pieces are kept: `first_file` then the next
    /// ones in torrent order only (never wrap to episode 0 from the pack end).
    fn startup_files_locked(&self, inner: &StorageInner, first_file: Option<usize>) -> Vec<usize> {
        let mut files = inner.direct_selected.clone();
        files.sort_unstable();

        let Some(info) = inner.info.as_ref() else {
            return Vec::new();
        };
        files.retain(|&i| {
            if i >= inner.files.len() {
                return false;
            }
            // A single-file torrent stores an empty path; its name is the torrent's.
            let name = if inner.files[i].path.is_empty() && inner.files.len() == 1 {
                &info.name
            } else {
                &inner.files[i].path
            };
            // A file with a thumbnail keyframe was already read as a video.
            Some(i) == first_file || is_video_file_name(name) || inner.thumb_pieces.contains_key(&i)
        });
        if let Some(first) = first_file {
            if let Some(pos) = files.iter().position(|&x| x == first) {
                files = files[pos..].to_vec();
            } else {
                files.clear();
            }
        }
        files.truncate(MAX_DIRECT_STARTUP_EPISODES);
        files
    }

    pub(super) fn startup_plan_locked(&self, inner: &StorageInner, first_file: Option<usize>) -> Vec<usize> {
        let mut seen = HashSet::new();
        let mut order = Vec::new();
        let mut budget = 0i64;
        let info = match inner.info.as_ref() {
            Some(i) => i,
            None => return order,
        };
        let budget_cap = DIRECT_STARTUP_TOTAL_BUDGET.min(DIRECT_STARTUP_PACK_BUDGET);

        for i in self.startup_files_locked(inner, first_file) {
            let thumb = inner.thumb_pieces.get(&i).cloned().unwrap_or_default();
            for p in startup_file_pieces(&inner.files[i], inner.chunk_length).into_iter().chain(thumb) {
                if seen.insert(p) {
                    let piece_len = info.piece(p as u32).length;
                    if budget + piece_len > budget_cap {
                        return order;
                    }
                    budget += piece_len;
                    order.push(p);
                }
            }
        }
        order
    }

    pub(super) fn startup_file_on_disk_locked(&self, inner: &StorageInner, index: usize) -> bool {
        let path = self.startup_piece_path(index);
        let expected = inner
            .info
            .as_ref()
            .map(|i| i.piece(index as u32).length + 32)
            .unwrap_or(0);
        fs::metadata(path)
            .map(|m| m.len() as i64 == expected)
            .unwrap_or(false)
    }

    pub fn startup_piece_path(&self, index: usize) -> PathBuf {
        self.base_dir
            .join(".startup")
            .join(self.info_hash.to_hex())
            .join(format!("{}.piece", index))
    }

    pub(super) fn validate_startup_pieces_locked(&self, inner: &mut StorageInner, planned: &HashSet<usize>) {
        let mut valid = Vec::new();
        for &p in planned {
            if let Ok(data) = self.read_startup_piece_locked(inner, p) {
                if self.valid_startup_piece_locked(inner, p, &data) {
                    valid.push(p);
                } else {
                    let _ = fs::remove_file(self.startup_piece_path(p));
                }
            }
        }
        for &p in planned {
            inner.startup_on_disk.remove(&p);
        }
        for p in valid {
            inner.cache.remove(&p);
            inner.stream_ranges.remove(&p);
            inner.stream_whole.remove(&p);
            inner.stream_lost.remove(&p);
            inner.startup_saved.insert(p, true);
            inner.completed.insert(p, true);
        }
        inner.stream_ready.notify();
    }

    pub(super) fn read_startup_piece_locked(
        &self,
        inner: &StorageInner,
        index: usize,
    ) -> StorageResult<Vec<u8>> {
        let path = self.startup_piece_path(index);
        let mut file = File::open(path)?;
        let expected = inner
            .info
            .as_ref()
            .ok_or_else(|| StorageError::Other("missing info".into()))?
            .piece(index as u32)
            .length
            + 32;
        let meta = file.metadata()?;
        if meta.len() as i64 != expected {
            return Err(StorageError::Other("invalid startup piece length".into()));
        }
        let mut data = Vec::with_capacity(expected as usize);
        file.read_to_end(&mut data)?;
        Ok(data)
    }

    pub(super) fn valid_startup_piece_locked(&self, inner: &StorageInner, index: usize, data: &[u8]) -> bool {
        let info = match inner.info.as_ref() {
            Some(i) => i,
            None => return false,
        };
        let expected_len = (info.piece(index as u32).length + 32) as usize;
        if data.len() != expected_len {
            return false;
        }
        let payload = &data[32..];
        let mut sha2 = Sha256::new();
        sha2.update(payload);
        let sum2 = sha2.finalize();
        if sum2.as_slice() != &data[..32] {
            return false;
        }
        if let Some(expected_v1) = info.piece_hash_v1(index as u32) {
            if PieceSha1::digest(payload).as_slice() != expected_v1 {
                return false;
            }
        }
        true
    }

    pub fn set_startup_file(&self, index: usize) {
        let mut inner = self.inner.lock();
        if !inner.stream || inner.closed || index >= inner.files.len() {
            return;
        }
        if inner.startup_planned && inner.startup_file == index {
            return;
        }
        inner.startup_file = index;
        inner.startup_planned = true;
        inner.startup_order = self.startup_plan_locked(&inner, Some(index));

        let mut next = HashSet::new();
        for &p in &inner.startup_order {
            next.insert(p);
        }
        if let Some(preload) = &inner.preload_pieces {
            for &p in preload.keys() {
                next.insert(p);
            }
        }
        let to_remove: Vec<usize> = inner
            .startup_pieces
            .keys()
            .filter(|p| !next.contains(p))
            .copied()
            .collect();
        for p in to_remove {
            inner.startup_saved.remove(&p);
            inner.startup_on_disk.remove(&p);
            let _ = fs::remove_file(self.startup_piece_path(p));
            if !inner.cache.contains_key(&p) {
                inner.completed.remove(&p);
            }
        }
        inner.startup_pieces = next.iter().map(|&p| (p, true)).collect();

        let mut missing = HashSet::new();
        for p in startup_file_pieces(&inner.files[index], inner.chunk_length) {
            if next.contains(&p)
                && !inner.startup_saved.contains_key(&p)
                && !inner.completed.contains_key(&p)
            {
                missing.insert(p);
            }
        }
        if !missing.is_empty() {
            self.validate_startup_pieces_locked(&mut inner, &missing);
        }
    }

    pub fn set_preload_file(&self, index: usize) -> HashMap<usize, bool> {
        let mut inner = self.inner.lock();
        inner.preload_pieces = None;
        if !inner.stream || inner.closed || inner.preview_temp || index >= inner.files.len() {
            return HashMap::new();
        }
        let f = &inner.files[index];
        let mut planned = HashMap::new();
        let mut budget = 0i64;
        let pieces = startup_file_pieces(f, inner.chunk_length);
        let info = inner.info.as_ref().unwrap().clone();
        for p in pieces {
            if planned.contains_key(&p) {
                continue;
            }
            if !inner.startup_pieces.contains_key(&p) {
                let p_len = info.piece(p as u32).length;
                if budget + p_len > DIRECT_PRELOAD_BUDGET {
                    continue;
                }
                budget += p_len;
            }
            planned.insert(p, true);
        }

        inner.preload_file = index;
        inner.preload_pieces = Some(planned.clone());

        let mut missing = HashSet::new();
        for &p in planned.keys() {
            inner.startup_pieces.insert(p, true);
            if !inner.startup_saved.contains_key(&p) && !inner.completed.contains_key(&p) {
                missing.insert(p);
            }
        }
        if !missing.is_empty() {
            self.validate_startup_pieces_locked(&mut inner, &missing);
        }
        planned
    }

    /// Keep `pieces` (a thumbnail keyframe of video `file`) in the startup
    /// cache: fetched with the other startup pieces, saved to disk, read by
    /// cached-only previews. Pieces already on disk are loaded now.
    pub fn set_thumb_pieces(&self, file: usize, pieces: Vec<usize>) {
        let mut inner = self.inner.lock();
        if !inner.stream || inner.closed || file >= inner.files.len()
            || inner.thumb_pieces.get(&file) == Some(&pieces)
        {
            return;
        }
        inner.thumb_pieces.insert(file, pieces);
        let first = inner.startup_planned.then_some(inner.startup_file);
        inner.startup_order = self.startup_plan_locked(&inner, first);
        let order = inner.startup_order.clone();
        let mut load = HashSet::new();
        for p in order {
            if inner.startup_pieces.insert(p, true).is_none() && self.startup_file_on_disk_locked(&inner, p) {
                load.insert(p);
            }
        }
        if !load.is_empty() {
            self.validate_startup_pieces_locked(&mut inner, &load);
        }
        // Pieces already read (the index the planner just parsed) completed
        // before they joined the cache: save them now, not on a later download.
        let ready: Vec<usize> = inner.startup_order.iter().copied()
            .filter(|p| inner.completed.contains_key(p) && !inner.startup_saved.contains_key(p))
            .collect();
        for p in ready {
            self.save_startup_piece_locked(&mut inner, p);
        }
    }

    /// Load saved startup-cache pieces covering bytes `start..end` (torrent
    /// offsets) that are on disk but not loaded. After a restart the planner
    /// does not yet know which pieces hold the index, so it asks by range.
    /// Returns whether any piece was loaded.
    pub fn load_saved_range(&self, start: i64, end: i64) -> bool {
        let mut inner = self.inner.lock();
        if !inner.stream || inner.closed || inner.chunk_length <= 0 || end <= start {
            return false;
        }
        let first = (start / inner.chunk_length) as usize;
        let last = ((end - 1) / inner.chunk_length) as usize;
        let load: HashSet<usize> = (first..=last)
            .filter(|p| !inner.completed.contains_key(p) && self.startup_file_on_disk_locked(&inner, *p))
            .collect();
        if load.is_empty() {
            return false;
        }
        self.validate_startup_pieces_locked(&mut inner, &load);
        load.iter().any(|p| inner.completed.contains_key(p))
    }

    /// Load the startup-cache pieces of `file` (head, tail, thumbnail) that
    /// are saved on disk but not loaded yet, so previews and index reads
    /// see them without the network.
    pub fn load_startup_file(&self, file: usize) {
        let mut inner = self.inner.lock();
        if !inner.stream || inner.closed || file >= inner.files.len() {
            return;
        }
        let thumb = inner.thumb_pieces.get(&file).cloned().unwrap_or_default();
        let load: HashSet<usize> = startup_file_pieces(&inner.files[file], inner.chunk_length)
            .into_iter()
            .chain(thumb)
            .filter(|p| {
                inner.startup_pieces.contains_key(p)
                    && !inner.completed.contains_key(p)
                    && inner.startup_on_disk.get(p).copied().unwrap_or(false)
            })
            .collect();
        if !load.is_empty() {
            self.validate_startup_pieces_locked(&mut inner, &load);
        }
    }

    /// Pieces that playback leaves room to fetch. The plan is already a forward
    /// window of at most [`MAX_DIRECT_STARTUP_EPISODES`], so this returns `None`
    /// and the fetch path uses the whole plan.
    fn playing_startup_pieces_locked(&self, inner: &StorageInner) -> Option<HashSet<usize>> {
        let _ = inner;
        None
    }

    /// Startup pieces to fetch next. Beside a player the batch never exceeds
    /// its budget, even by a first piece: with 16 MiB pieces that one piece
    /// would push playback out of a small cache. Idle, one piece always fits.
    pub fn startup_fetch_pieces(&self, playing: bool) -> Vec<usize> {
        let inner = self.inner.lock();
        if !inner.stream || inner.closed || inner.preview_temp {
            return Vec::new();
        }
        let limit = if playing {
            inner.max_cache_bytes / 20
        } else {
            inner.max_cache_bytes / 4
        };
        let mut used = 0i64;
        let info = match inner.info.as_ref() {
            Some(i) => i,
            None => return Vec::new(),
        };

        for &p in &inner.startup_order {
            if inner.completed.get(&p).copied().unwrap_or(false)
                && !inner.startup_saved.get(&p).copied().unwrap_or(false)
                && inner.cache.contains_key(&p)
            {
                used += info.piece(p as u32).length;
            }
        }
        let near = playing.then(|| self.playing_startup_pieces_locked(&inner)).flatten();
        let mut out = Vec::new();
        for &p in &inner.startup_order {
            if near.as_ref().is_some_and(|near| !near.contains(&p)) {
                continue;
            }
            if inner.completed.get(&p).copied().unwrap_or(false)
                || inner.startup_saved.get(&p).copied().unwrap_or(false)
                || inner.startup_on_disk.get(&p).copied().unwrap_or(false)
            {
                continue;
            }
            let n = info.piece(p as u32).length;
            if (playing || !out.is_empty() || used > 0) && used + n > limit {
                break;
            }
            out.push(p);
            used += n;
        }
        out
    }

    pub fn read_verified_stream(
        &self,
        buf: &mut [u8],
        abs: i64,
    ) -> (usize, Option<StreamReady>, StorageResult<()>) {
        let mut inner = self.inner.lock();
        if inner.closed || !inner.stream || !inner.attached {
            return (0, None, Err(StorageError::Closed));
        }
        if inner.chunk_length <= 0 {
            return (
                0,
                None,
                Err(StorageError::Other("chunk length zero".into())),
            );
        }
        let index = (abs / inner.chunk_length) as usize;
        let is_comp = inner.completed.get(&index).copied().unwrap_or(false);

        let chunk_off = abs % inner.chunk_length;
        if !is_comp {
            if let Some(n) = self.read_received_locked(&mut inner, buf, index, chunk_off) {
                if n > 0 {
                    return (n, None, Ok(()));
                }
            }
            inner.stream_watch.insert(index, true);
            let ready = inner.stream_ready.clone();
            return (0, Some(ready), Ok(()));
        }

        let chunk_len = inner.chunk_length;
        let piece = inner.info.as_ref().unwrap().piece(index as u32);
        match self.read_piece_data_unlocked(inner, piece, buf, abs % chunk_len) {
            Ok(n) => (n, None, Ok(())),
            Err(e) if stream_bytes_missing(&e) => self.recover_missing_stream_piece(index),
            Err(e) => (0, None, Err(e)),
        }
    }

    /// A completed piece whose bytes are gone (evicted, or its startup file was
    /// deleted) is fetched again, and the reader waits for it like any other
    /// missing piece. An error here would end the player's stream.
    fn recover_missing_stream_piece(
        &self,
        index: usize,
    ) -> (usize, Option<StreamReady>, StorageResult<()>) {
        let mut inner = self.inner.lock();
        if inner.closed || !inner.stream || !inner.attached {
            return (0, None, Err(StorageError::Closed));
        }
        inner.stream_watch.insert(index, true);
        let ready = inner.stream_ready.clone();
        // The failed read ran unlocked: the piece may be back, or another
        // reader may have reset it already. The caller's next read finds out.
        let lost = inner.stream_lost.get(&index).copied().unwrap_or(false);
        let readable = !lost
            && (inner.cache.contains_key(&index)
                || inner.startup_saved.get(&index).copied().unwrap_or(false)
                    && self.startup_file_on_disk_locked(&inner, index));
        if readable || !inner.completed.get(&index).copied().unwrap_or(false) {
            return (0, Some(ready), Ok(()));
        }
        inner.completed.remove(&index);
        inner.startup_saved.remove(&index);
        inner.startup_on_disk.remove(&index);
        inner.stream_lost.remove(&index);
        inner.stream_ranges.remove(&index);
        inner.stream_whole.remove(&index);
        self.drop_cache_locked(&mut inner, index);
        inner.stream_revision += 1;
        let callback = inner.on_stream_evict.clone();
        drop(inner);
        if let Some(cb) = callback {
            dispatch_stream_callback(move || cb(index));
        }
        (0, Some(ready), Ok(()))
    }

    pub(super) fn read_received_locked(
        &self,
        inner: &mut StorageInner,
        buf: &mut [u8],
        index: usize,
        off: i64,
    ) -> Option<usize> {
        // Like Go `readReceivedLocked`: the start and end of each video, where
        // players read the index, are served verified only. A bad index can
        // crash a player; a bad mid-file block is a brief glitch.
        if inner.stream_lost.get(&index).copied().unwrap_or(false)
            || inner.startup_pieces.get(&index).copied().unwrap_or(false)
            || inner
                .preload_pieces
                .as_ref()
                .is_some_and(|p| p.get(&index).copied().unwrap_or(false))
        {
            return None;
        }
        let data = inner.cache.get(&index)?;
        let ranges = inner.stream_ranges.get(&index)?;
        for r in ranges {
            if r.start <= off && off < r.end {
                let n = (r.end - off).min(buf.len() as i64) as usize;
                buf[..n].copy_from_slice(&data[off as usize..off as usize + n]);
                inner.cache_order.touch(index as i32);
                return Some(n);
            }
        }
        None
    }

    pub fn inject_verified_bytes(&self, abs: i64, data: &[u8]) -> bool {
        let mut inner = self.inner.lock();
        if inner.closed
            || !inner.attached
            || !inner.stream
            || inner.chunk_length <= 0
            || data.is_empty()
        {
            return false;
        }
        let info = match inner.info.clone() {
            Some(i) => i,
            None => return false,
        };
        if abs < 0 || abs + data.len() as i64 > info.total_length() {
            return false;
        }

        let end = abs + data.len() as i64;
        let begin = (abs / inner.chunk_length) as usize;
        let last = ((end - 1) / inner.chunk_length) as usize;
        let mut installed = false;
        let mut pending_refresh = Vec::new();

        for index in begin..=last {
            let piece = info.piece(index as u32);
            let piece_start = (index as i64) * inner.chunk_length;
            let piece_end = piece_start + piece.length;
            if abs > piece_start || end < piece_end {
                continue;
            }
            if inner.completed.get(&index).copied().unwrap_or(false)
                && inner.cache.get(&index).map(|d| d.len() as i64) == Some(piece.length)
            {
                continue;
            }
            let off = (piece_start - abs) as usize;
            let buf = &data[off..off + piece.length as usize];
            if let Some(exp_v1) = info.piece_hash_v1(index as u32) {
                if PieceSha1::digest(buf).as_slice() != exp_v1 {
                    continue;
                }
            }

            let Ok((_created, refresh)) =
                self.ensure_stream_slot_locked(&mut inner, index, piece.length)
            else {
                continue;
            };
            pending_refresh.extend(refresh);
            if let Some(cache_slot) = inner.cache.get_mut(&index) {
                Arc::make_mut(cache_slot).copy_from_slice(buf);
            }
            inner.cache_dirty.insert(index, false);
            inner.partial_slots.remove(&index);
            inner.completed.insert(index, true);
            inner.stream_lost.remove(&index);
            inner.stream_whole.insert(index, true);
            inner.stream_ranges.insert(
                index,
                vec![ByteRange {
                    start: 0,
                    end: piece.length,
                }],
            );
            inner.cache_order.touch(index as i32);
            installed = true;
        }

        if installed {
            inner.stream_ready.notify();
        }
        let callback = inner.on_stream_evict.clone();
        drop(inner);
        if let Some(cb) = callback.filter(|_| !pending_refresh.is_empty()) {
            std::thread::spawn(move || {
                for v in pending_refresh {
                    cb(v);
                }
            });
        }
        installed
    }

    pub fn copy_verified_range(&self, abs: i64, length: i64) -> Option<Vec<u8>> {
        if length <= 0 || length > RESUME_WINDOW_MAX_BYTES {
            return None;
        }
        if !self.range_complete(abs, length) {
            return None;
        }
        let mut buf = vec![0u8; length as usize];
        if let Some(spans) = self.byte_spans(abs, length) {
            if let Ok(n) = pread_extents(&spans, &mut buf) {
                if n as i64 == length {
                    return Some(buf);
                }
            }
        }

        // Verified bytes live in RAM, in the on-disk startup cache (Direct
        // Play after a restart), or in the files: read each piece from where it is.
        let mut n = 0usize;
        while n < buf.len() {
            let inner = self.inner.lock();
            let info = inner.info.as_ref()?.clone();
            let cur_abs = abs + n as i64;
            let index = (cur_abs / inner.chunk_length) as usize;
            if !inner.completed.get(&index).copied().unwrap_or(false) {
                return None;
            }
            let piece_off = cur_abs % inner.chunk_length;
            let piece = info.piece(index as u32);
            let want = (buf.len() - n).min((piece.length - piece_off) as usize);
            let got = self.read_piece_data_unlocked(inner, piece, &mut buf[n..n + want], piece_off).ok()?;
            if got != want {
                return None;
            }
            n += want;
        }
        Some(buf)
    }

    pub fn set_stream_demand(&self, demand: HashMap<usize, bool>) {
        let mut inner = self.inner.lock();
        if inner.stream {
            if inner.stream_demand != demand {
                inner.stream_revision += 1;
            }
            inner.stream_demand = demand;
            if inner.cache_bytes > inner.max_cache_bytes {
                self.trim_stream(inner);
            }
        }
    }

    /// After the RAM limit was lowered: free what playback does not want now.
    pub fn trim_stream_cache(&self) {
        self.trim_stream(self.inner.lock());
    }

    /// Free RAM holding video outside the pieces `keep` that playback does not want.
    /// `keep_extra` holds active next-episode preload pieces that may sit outside
    /// the current file's piece range (out-of-order packs, resting buffer).
    pub fn drop_stream_outside(&self, keep: std::ops::Range<usize>, keep_extra: &HashSet<usize>) {
        let mut inner = self.inner.lock();
        let refresh = self.drop_stream_outside_locked(&mut inner, keep, keep_extra);
        Self::refresh_evicted(inner, refresh);
    }

    fn trim_stream(&self, mut inner: parking_lot::MutexGuard<'_, StorageInner>) {
        let refresh = self.trim_stream_locked(&mut inner);
        Self::refresh_evicted(inner, refresh);
    }

    fn refresh_evicted(inner: parking_lot::MutexGuard<'_, StorageInner>, refresh: Vec<usize>) {
        let callback = inner.on_stream_evict.clone();
        drop(inner);
        if let Some(cb) = callback.filter(|_| !refresh.is_empty()) {
            super::piece::dispatch_stream_callback(move || refresh.into_iter().for_each(|p| cb(p)));
        }
    }

    // --- Preview

    pub fn attach_preview_temp(&self, file_index: usize) -> StorageResult<()> {
        let mut inner = self.inner.lock();
        if inner.closed {
            return Err(StorageError::Closed);
        }
        if inner.info.is_none() {
            return Err(StorageError::Other("metadata not ready".into()));
        }
        if inner.attached {
            return Ok(());
        }
        if file_index >= inner.files.len() {
            return Err(StorageError::Other("invalid preview file index".into()));
        }

        let dir = self.base_dir.join(".preview").join(self.info_hash.to_hex());
        fs::create_dir_all(&dir)?;

        inner.stream = true;
        inner.attached = true;
        inner.preview_temp = true;
        inner.max_cache_bytes = PREVIEW_CACHE_BYTES;
        inner.startup_pieces.clear();
        inner.startup_saved.clear();
        inner.stream_demand.clear();
        inner.stream_lost.clear();
        inner.stream_whole.clear();
        inner.stream_ranges.clear();

        let f = &inner.files[file_index];
        let mut budget = 0i64;
        let pieces = startup_file_pieces(f, inner.chunk_length);
        let info = inner.info.as_ref().unwrap().clone();
        for p in pieces {
            let n = info.piece(p as u32).length;
            if budget + n > PREVIEW_BUDGET_BYTES {
                break;
            }
            inner.startup_pieces.insert(p, true);
            budget += n;
        }
        Ok(())
    }

    pub fn release_preview_temp(&self) {
        let mut inner = self.inner.lock();
        self.release_preview_temp_locked(&mut inner);
    }

    pub(super) fn release_preview_temp_locked(&self, inner: &mut StorageInner) {
        if !inner.preview_temp {
            return;
        }
        inner.preview_temp = false;
        inner.max_cache_bytes = inner.download_max_bytes;
        inner.attached = false;
        inner.stream = false;
        inner.cache.clear();
        inner.cache_dirty.clear();
        inner.cache_bytes = 0;
        inner.dirty_spans.clear();
        inner.flush_new.clear();
        inner.partial_slots.clear();
        inner.saved_partial.clear();
        inner.cache_order.reset();
        inner.completed.clear();
        inner.startup_pieces.clear();
        inner.startup_saved.clear();
        inner.stream_demand.clear();
        inner.stream_lost.clear();
        inner.stream_whole.clear();
        inner.stream_ranges.clear();
        inner.stream_ready.notify();
        let dir = self.base_dir.join(".preview").join(self.info_hash.to_hex());
        let _ = fs::remove_dir_all(dir);
    }

    pub fn read_verified_preview(&self, buf: &mut [u8], abs: i64) -> (usize, bool) {
        let inner = self.inner.lock();
        if inner.closed || !inner.attached || inner.chunk_length <= 0 || buf.is_empty() {
            return (0, false);
        }
        let index = (abs / inner.chunk_length) as usize;
        if !inner.completed.get(&index).copied().unwrap_or(false) {
            return (0, false);
        }
        let chunk_len = inner.chunk_length;
        let piece = inner.info.as_ref().unwrap().piece(index as u32);
        match self.read_piece_data_unlocked(inner, piece, buf, abs % chunk_len) {
            Ok(n) => (n, true),
            Err(_) => (0, false),
        }
    }

    // --- Write-back Cache & I/O

    pub(super) fn save_startup_piece_locked(&self, inner: &mut StorageInner, index: usize) {
        if !inner.startup_pieces.get(&index).copied().unwrap_or(false)
            || inner.startup_saved.get(&index).copied().unwrap_or(false)
            || inner.startup_pending.contains_key(&index)
            || inner.startup_in_flight == Some(index)
        {
            return;
        }
        let Some(data) = inner.cache.get(&index).cloned() else {
            return;
        };
        let length = inner
            .info
            .as_ref()
            .map(|i| i.piece(index as u32).length)
            .unwrap_or(0);
        // Bounded queue, but one piece always fits: pieces over 16 MiB are saved too.
        if data.len() as i64 != length
            || (inner.startup_pending_bytes > 0
                && inner.startup_pending_bytes + data.len()
                    > (DIRECT_STARTUP_BUDGET + DIRECT_PRELOAD_BUDGET) as usize)
        {
            return;
        }
        inner.startup_pending_bytes += data.len();
        inner.startup_pending.insert(index, data);
        if !inner.startup_writing {
            inner.startup_writing = true;
            let storage = self.weak_self.lock().upgrade().expect("storage dropped");
            std::thread::spawn(move || storage.drain_startup_pieces());
        }
    }

    pub(super) fn drain_startup_pieces(&self) {
        loop {
            let (index, data) = {
                let mut inner = self.inner.lock();
                let Some(index) = inner.startup_pending.keys().next().copied() else {
                    inner.startup_writing = false;
                    self.startup_drained.notify_all();
                    return;
                };
                inner.startup_in_flight = Some(index);
                (index, inner.startup_pending.remove(&index).unwrap())
            };
            #[cfg(test)]
            if let Some(hook) = self.startup_save_hook.lock().clone() {
                hook();
            }
            let path = self.startup_piece_path(index);
            let tmp = path.with_extension("tmp");
            let written = (|| -> std::io::Result<()> {
                let sum = Sha256::digest(data.as_slice());
                if let Some(parent) = path.parent() {
                    fs::create_dir_all(parent)?;
                }
                let mut f = OpenOptions::new()
                    .create(true)
                    .truncate(true)
                    .write(true)
                    .open(&tmp)?;
                f.write_all(&sum)?;
                f.write_all(&data)?;
                // No fsync: a copy damaged by power loss fails its checksums
                // on load and is fetched again.
                Ok(())
            })();
            let mut inner = self.inner.lock();
            inner.startup_pending_bytes -= data.len();
            inner.startup_in_flight = None;
            let committed = written.is_ok()
                && !inner.closed
                && inner.startup_pieces.get(&index).copied().unwrap_or(false)
                && fs::rename(&tmp, &path).is_ok();
            if committed {
                if !inner.cache.get(&index).is_some_and(|slot| Arc::ptr_eq(slot, &data)) {
                    self.drop_cache_locked(&mut inner, index);
                    inner.stream_ranges.remove(&index);
                    inner.stream_whole.remove(&index);
                }
                inner.stream_lost.remove(&index);
                inner.startup_saved.insert(index, true);
                inner.completed.insert(index, true);
                inner.stream_ready.notify();
                // Retry verified startup pieces skipped while the bounded queue was full.
                let candidates: Vec<usize> = inner
                    .startup_pieces
                    .keys()
                    .copied()
                    .filter(|p| inner.completed.get(p).copied().unwrap_or(false))
                    .collect();
                for p in candidates {
                    self.save_startup_piece_locked(&mut inner, p);
                }
            } else {
                let _ = fs::remove_file(&tmp);
            }
        }
    }
}

/// Whether a stream read failed because the piece's bytes are no longer there.
/// A truncated startup file ends early instead of being absent.
fn stream_bytes_missing(e: &StorageError) -> bool {
    match e {
        StorageError::Unavailable => true,
        StorageError::Io(e) => matches!(
            e.kind(),
            std::io::ErrorKind::NotFound | std::io::ErrorKind::UnexpectedEof
        ),
        _ => false,
    }
}
