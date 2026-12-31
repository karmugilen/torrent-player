//! Peer connection state machine (`peerconn.go` / `peer.go` / `requesting.go`).
//!
//! Implement [`PeerTorrent`] on `TorrentInner`, construct a [`PeerConnHandler`]
//! and pass it to `conn::spawn_connection_driver`. What to request comes from
//! [`crate::sched`].

#![allow(clippy::too_many_arguments)]

use bytes::Bytes;
use std::collections::{HashMap, HashSet};
use std::net::SocketAddr;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};
use wt_types::{
    PeerId, PeerSource, PieceIndex, PiecePriority, RequestIndex, Transport, BLOCK_SIZE,
};
use wt_wire::ext::{
    ExtendedHandshake, MetadataMsg, MetadataMsgType, PexMsg, EXTENSION_NAME_METADATA,
    EXTENSION_NAME_PEX,
};
use wt_wire::handshake::PeerExtensionBits;
use wt_wire::holepunch::{HolepunchMsg, EXTENSION_NAME_HOLEPUNCH};
use wt_wire::message::Message;

/// Maximum block length accepted from a remote peer Request (128 KiB).
const MAX_INCOMING_REQUEST_LENGTH: u32 = 128 * 1024;

/// Go `PeerMaxRequests` default before the peer's LTEP `reqq` arrives.
pub const DEFAULT_PEER_MAX_REQUESTS: usize = 250;
/// How many requests we advertise we can accept. Each queued answer holds a
/// block in RAM, so a peer past this is rejected.
pub const LOCAL_CLIENT_REQQ: u32 = 512;

use crate::choking::{upload_allowed, ChokeConfig, PeerChokeInput};
use crate::conn::{ConnHandle, ConnHandler};
use crate::metadata::{PeerMetadataState, METADATA_REQUEST_TIMEOUT};
use crate::pex::{PexCursor, PEX_INTERVAL, PEX_RETRY_DELAY};
use crate::piece_state::Bitset;
use crate::picker::{block_coord_from_req_index, req_index_from_piece_and_offset};
use crate::stats::{AtomicConnStats, ExpectingRate, PeerConnInfo, RateEstimator};

/// Go `maxLocalToRemoteRequests`: (writeBufferHighWaterLen -
/// writeBufferLowWaterLen - interestedMsgLen) / requestMsgLen with 1 MiB / 512 KiB
/// buffers, 5-byte interested and 17-byte request messages.
pub(crate) const MAX_LOCAL_TO_REMOTE_REQUESTS: usize = ((1 << 20) - (1 << 19) - 5) / 17;
use crate::sched::{peer_queue_limit, Pick, PeerLive, PickPeer, Take};
use crate::wire::{
    DEFAULT_UT_HOLEPUNCH_ID, DEFAULT_UT_METADATA_ID, DEFAULT_UT_PEX_ID, EXT_HANDSHAKE_ID,
};
use crate::{CoreError, Result};

// ---------------------------------------------------------------- PeerTorrent

/// Opaque peer identity in torrent assignment maps.
pub type PeerKey = u64;

/// Torrent-wide surface the peer state machine needs. Implemented on
/// `TorrentInner` (or a test double).
/// Per-conn facts for an outbound PEX entry.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct PexListing {
    pub encrypted: bool,
    pub utp: bool,
    /// We dialed this peer, so it is reachable (BEP 11 flag 0x10).
    pub outgoing: bool,
}

pub trait PeerTorrent: Send + Sync + 'static {
    fn peer_key(&self, addr: SocketAddr) -> PeerKey;
    fn have_info(&self) -> bool;
    fn num_pieces(&self) -> u32;
    fn piece_length(&self) -> i64;
    fn total_length(&self) -> i64;
    /// Block geometry (per-piece data lengths). The default is uniform v1
    /// geometry from `piece_length` / `total_length`; BEP 52 torrents
    /// override it, since their pieces end at file boundaries.
    fn geometry(&self) -> Arc<crate::picker::Geometry> {
        Arc::new(crate::picker::Geometry::v1(self.piece_length(), self.total_length()))
    }
    fn chunk_size(&self) -> u32 {
        BLOCK_SIZE
    }
    fn info_hash_bytes(&self) -> [u8; 20];
    fn data_download_disallowed(&self) -> bool;
    fn data_upload_disallowed(&self) -> bool;
    fn is_seeding(&self) -> bool;
    fn closed(&self) -> bool;

    fn piece_complete(&self, piece: PieceIndex) -> bool;
    fn piece_hashing(&self, _piece: PieceIndex) -> bool { false }
    fn piece_priority(&self, piece: PieceIndex) -> PiecePriority;
    fn chunk_dirty(&self, req: RequestIndex) -> bool;
    fn mark_chunk_dirty(&self, req: RequestIndex);
    fn piece_all_dirty(&self, piece: PieceIndex) -> bool;
    fn note_availability(&self, piece: PieceIndex, delta: i32);
    /// This peer just claimed a block at the playhead. Peers that refilled
    /// before the claim had nothing to hedge; let them look again.
    fn focus_block_claimed(&self) {}
    /// Playback is on and this torrent may send a warm-up request now.
    fn may_warm(&self) -> bool {
        false
    }
    /// A have-all peer joined (`1`) or left (`-1`).
    fn note_have_all_availability(&self, delta: i32) {
        for piece in 0..self.num_pieces() {
            self.note_availability(piece, delta);
        }
    }
    /// Those of `requests` that neither `peer` nor its hedge holds any more.
    fn displaced_requests(&self, requests: &HashSet<RequestIndex>, peer: PeerKey) -> Vec<RequestIndex> {
        requests
            .iter()
            .copied()
            .filter(|&req| self.requesting_peer(req) != Some(peer) && self.hedge_peer(req) != Some(peer))
            .collect()
    }
    /// Whether any of `requests` is no longer held by `peer` or its hedge.
    fn has_displaced_requests(&self, requests: &HashSet<RequestIndex>, peer: PeerKey) -> bool {
        requests
            .iter()
            .any(|&req| self.requesting_peer(req) != Some(peer) && self.hedge_peer(req) != Some(peer))
    }
    fn peer_closed(&self, _addr: SocketAddr) {}
    fn update_peer_snapshot(&self, _info: PeerConnInfo) {}
    /// Peer delivered useful payload — clear dial fail/backoff for this addr.
    fn note_peer_helpful(&self, _addr: SocketAddr) {}

    fn write_chunk(&self, piece: PieceIndex, begin: u32, data: &[u8]) -> Result<()>;
    /// A saved download with nothing near a playhead wanted.
    fn background_only(&self) -> bool {
        false
    }
    /// The next blocks this peer should fetch; see [`crate::sched`].
    fn pick_blocks(&self, _peer: &PickPeer<'_>, _want: usize) -> Pick {
        Pick::default()
    }
    /// Show this peer to other peers' refills, until it is unregistered.
    fn register_live(&self, _live: Arc<PeerLive>) {}
    fn unregister_live(&self, _live: &Arc<PeerLive>) {}
    /// `read_chunk` when the block is in RAM; `None` when it needs the disk.
    fn read_chunk_in_memory(&self, _piece: PieceIndex, _begin: u32, _length: u32) -> Option<Result<Bytes>> {
        None
    }
    /// `write_chunk` when it only copies into RAM; `None`, having written
    /// nothing, when it would wait on disk (`PieceStorage::write_at_in_memory`).
    fn write_chunk_in_memory(&self, _piece: PieceIndex, _begin: u32, _data: &[u8]) -> Option<Result<()>> {
        None
    }
    /// Go `haveChunk` + `incrementPendingWrites`: atomically reserve a received
    /// block for writing. False when it is already written, another peer is
    /// writing it, or its piece is complete.
    fn begin_chunk_write(&self, req: RequestIndex) -> bool {
        !self.chunk_dirty(req)
    }
    /// End a [`Self::begin_chunk_write`] reservation. Only a successful write
    /// marks the block dirty, so readers never see unwritten data.
    fn finish_chunk_write(&self, req: RequestIndex, written: bool) {
        if written {
            self.mark_chunk_dirty(req);
        }
    }
    /// Something is being played and `piece` is not part of it.
    fn outside_playback(&self, _piece: PieceIndex) -> bool {
        false
    }
    /// Go `peerHasWantedPieces` torrent half: any incomplete piece is wanted.
    fn any_wanted_incomplete(&self) -> bool {
        (0..self.num_pieces()).any(|i| {
            self.piece_priority(i) > PiecePriority::None && !self.piece_complete(i)
        })
    }
    /// Whether any of `pieces` is wanted and incomplete.
    fn any_wanted_among(&self, pieces: &Bitset) -> bool {
        pieces.iter().any(|piece| self.piece_priority(piece) > PiecePriority::None && !self.piece_complete(piece))
    }
    /// Whether `pieces` holds a piece the player needs now (priority Now or
    /// higher) that we do not have yet.
    fn any_urgent_among(&self, pieces: &Bitset) -> bool {
        pieces.iter().any(|piece| self.piece_priority(piece) >= PiecePriority::Now && !self.piece_complete(piece))
    }
    /// Any piece the player needs now that we do not have yet.
    fn any_urgent_incomplete(&self) -> bool {
        (0..self.num_pieces()).any(|p| self.piece_priority(p) >= PiecePriority::Now && !self.piece_complete(p))
    }
    /// Go `Torrent.onWriteChunkErr` — storage/cache write failures while receiving.
    fn report_write_chunk_error(&self, _err: &CoreError) {}
    fn read_chunk(&self, piece: PieceIndex, begin: u32, length: u32) -> Result<Bytes>;
    fn queue_piece_hash(&self, piece: PieceIndex);

    fn requesting_peer(&self, req: RequestIndex) -> Option<PeerKey>;
    fn request_when(&self, req: RequestIndex) -> Option<Instant>;
    fn release_request(&self, req: RequestIndex, peer: PeerKey) {
        if self.requesting_peer(req) == Some(peer) { self.clear_assignment(req); }
    }
    fn clear_assignment(&self, req: RequestIndex);
    /// Becomes the block's owner unless another peer is, or it is done.
    fn claim_request(&self, req: RequestIndex, peer: PeerKey, when: Instant) -> bool;

    fn request_focus_index(&self) -> Option<RequestIndex>;
    /// Spend one of the seek's eager hedges.
    fn take_seek_hedge(&self) -> bool {
        false
    }
    fn refund_seek_hedge(&self) {}
    fn hedge_peer(&self, req: RequestIndex) -> Option<PeerKey>;
    /// Becomes the block's one second copy.
    fn claim_hedge(&self, req: RequestIndex, peer: PeerKey) -> bool;
    fn clear_hedge(&self, req: RequestIndex);
    fn release_hedge(&self, req: RequestIndex, peer: PeerKey) {
        if self.hedge_peer(req) == Some(peer) { self.clear_hedge(req); }
    }
    fn record_rescue(&self) {}
    fn record_hedge(&self) {}

    fn on_metadata_data(&self, piece: u32, total_size: u32, data: Bytes) -> Result<bool>;
    fn metadata_piece(&self, piece: u32) -> Option<(u32, Bytes)>;
    fn metadata_size(&self) -> Option<u32>;
    fn has_metadata(&self) -> bool;
    /// Ensure ut_metadata total size is known before requesting pieces.
    fn ensure_metadata_size(&self, size: u32) -> Result<()> {
        let _ = size;
        Ok(())
    }
    /// Pieces still needed from this peer (excludes peer-local in-flight).
    fn metadata_pieces_to_request(&self, peer: &crate::metadata::PeerMetadataState) -> Vec<u32> {
        let _ = peer;
        Vec::new()
    }
    fn ingest_pex(&self, from: SocketAddr, msg: &PexMsg) -> Result<()>;
    /// Record a live conn for outbound PEX (Go `pex.Add`). `conn` is the
    /// connection's remote address; `advertised` is the dialable address
    /// shared with other peers (Go `dialAddr`).
    fn pex_note_connected(&self, _conn: SocketAddr, _advertised: SocketAddr, _flags: PexListing) {}
    /// Record a disconnect for outbound PEX (Go `pex.Drop`).
    fn pex_note_closed(&self, _conn: SocketAddr, _advertised: SocketAddr, _flags: PexListing) {}
    /// Build next ut_pex payload; updates `cursor`.
    fn pex_genmsg(&self, cursor: &mut Option<crate::pex::PexCursor>) -> Option<PexMsg> {
        let _ = cursor;
        None
    }
    fn add_dht_node(&self, addr: SocketAddr);
    fn on_peer_listen_port(&self, peer_addr: SocketAddr, port: u16);

    fn choke_config(&self) -> ChokeConfig;
    /// Request-scheduler invalidation: wakes every peer, the dialer and readers.
    fn bump_change(&self);
    /// Data/progress changed without creating request work: wakes readers only.
    fn notify_progress(&self) {
        self.bump_change();
    }
    /// Reschedule one other connection (e.g. to cancel a request it no longer owns).
    fn wake_peer(&self, _peer: PeerKey) {}
    fn on_chunk_received(&self, peer: PeerKey, req: RequestIndex, len: usize);

    /// LTEP `v` field (Go `ExtendedHandshakeClientVersion`).
    fn extended_handshake_client_version(&self) -> String {
        "Webtor 2.0".to_string()
    }
    /// LTEP `p` / listen port for incoming peers.
    fn listen_port(&self) -> u16 {
        0
    }
    /// When true, omit `ut_pex` from the LTEP `m` dict.
    fn pex_disabled(&self) -> bool {
        false
    }

    /// BEP 55: offer `ut_holepunch` in the LTEP `m` dict and act on it.
    fn holepunch_enabled(&self) -> bool {
        false
    }
    /// The peer's `ut_holepunch` id from its extended handshake (`None`:
    /// not supported, or the connection closed).
    fn note_holepunch_support(&self, _addr: SocketAddr, _ext_id: Option<u8>) {}
    /// A well-formed `ut_holepunch` message arrived from `from`.
    fn on_holepunch(&self, _from: SocketAddr, _msg: HolepunchMsg) {}
    /// LTEP `reqq` we advertise (Go `localClientReqq` = 1024).
    fn local_reqq(&self) -> u32 {
        LOCAL_CLIENT_REQQ
    }
    /// LTEP `encryption` preference bit.
    fn prefers_encryption(&self) -> bool {
        true
    }
    /// BEP 5 Port message value when both sides support DHT.
    fn dht_port(&self) -> Option<u16> {
        None
    }

    /// True when torrent info is BEP 52 v2/hybrid.
    fn has_v2(&self) -> bool {
        false
    }

    /// Handshake infohash is this torrent's truncated v2 hash (marks a v2 conn).
    fn is_v2_handshake_hash(&self, _ih: &[u8; 20]) -> bool {
        false
    }

    /// Multi-piece v2 files still missing piece-layer hashes.
    fn missing_piece_layer_files(&self) -> Vec<crate::hashing::MissingLayerFile> {
        Vec::new()
    }

    /// Apply inbound `Hashes` after Merkle proof against the file pieces root.
    /// Returns `Ok(true)` when layers were committed and hashing may proceed.
    fn apply_peer_piece_hashes(
        &self,
        _pieces_root: [u8; 32],
        _index: u32,
        _hashes: &[[u8; 32]],
    ) -> Result<bool> {
        Ok(false)
    }

    /// Serve piece-layer hashes for an inbound `HashRequest`, or `Err` to reject.
    fn serve_piece_hashes(
        &self,
        _pieces_root: [u8; 32],
        _index: u32,
        _length: u32,
        _proof_layers: u32,
    ) -> std::result::Result<Vec<[u8; 32]>, String> {
        Err("no v2 piece layers".into())
    }

    /// Re-queue dirty pieces that can now verify after layers arrived.
    fn requeue_dirty_for_v2_hash(&self) {}

    /// The `HashRequest` for `piece`'s 16 KiB leaf hashes, when a reader
    /// wants the piece, block-level verification applies to it, and no other
    /// peer was just asked. Claims the ask.
    fn leaf_hash_request(&self, _piece: PieceIndex) -> Option<crate::hashing::HashRequestKey> {
        None
    }

    /// Apply an inbound `base_layer = 0` `Hashes` span. `Ok(true)` when the
    /// leaves proved against the piece's trusted hash and are now in use.
    fn apply_peer_leaf_hashes(
        &self,
        _pieces_root: [u8; 32],
        _index: u32,
        _hashes: &[[u8; 32]],
    ) -> Result<bool> {
        Ok(false)
    }

    /// Serve the leaf hashes of one complete piece, or `Err` to reject.
    fn serve_leaf_hashes(
        &self,
        _pieces_root: [u8; 32],
        _index: u32,
        _length: u32,
        _proof_layers: u32,
    ) -> std::result::Result<Vec<[u8; 32]>, String> {
        Err("no leaf hashes".into())
    }

    /// Check a received block against its Merkle leaf, before it is written.
    fn check_leaf(&self, _piece: PieceIndex, _begin: u32, _data: &[u8]) -> crate::hashing::LeafCheck {
        crate::hashing::LeafCheck::Unknown
    }

    /// Like [`Self::finish_chunk_write`] for a written block that passed
    /// [`Self::check_leaf`]: readers may be served it before its piece is whole.
    fn finish_verified_chunk_write(&self, req: RequestIndex) {
        self.finish_chunk_write(req, true);
    }
}

// ---------------------------------------------------------------- RTT and peer state

pub struct RttEstimator {
    pub probe: Option<RequestIndex>,
    pub probe_at: Option<Instant>,
    pub estimate: Duration,
    pub probe_queue_wait: Duration,
}

impl Default for RttEstimator {
    fn default() -> Self {
        Self {
            probe_queue_wait: Duration::ZERO,
            probe: None,
            probe_at: None,
            // Go starts at 0: no playback pipeline cap until a real sample.
            estimate: Duration::ZERO,
        }
    }
}

impl RttEstimator {
    pub fn on_request_sent(&mut self, req: RequestIndex) {
        self.on_request_sent_behind(req, Duration::ZERO);
    }

    /// Probe a request queued behind others; `queue_wait` is the time those
    /// are expected to take. A full pipeline never empties, so waiting for an
    /// idle peer would freeze the estimate at its first sample.
    pub fn on_request_sent_behind(&mut self, req: RequestIndex, queue_wait: Duration) {
        if self.probe_at.is_none()
            || self
                .probe_at
                .map(|t| t.elapsed() > Duration::from_secs(10))
                .unwrap_or(false)
        {
            self.probe = Some(req);
            self.probe_at = Some(Instant::now());
            self.probe_queue_wait = queue_wait;
        }
    }

    pub fn on_request_received(&mut self, req: RequestIndex) {
        if let (Some(probe), Some(sent_at)) = (self.probe, self.probe_at) {
            if req == probe {
                let sample = sent_at.elapsed().saturating_sub(self.probe_queue_wait);
                self.probe = None;
                self.probe_at = None;
                if sample.is_zero() {
                    return;
                }
                if self.estimate.is_zero() {
                    self.estimate = sample;
                } else {
                    let diff = (sample.as_secs_f64() - self.estimate.as_secs_f64()) / 8.0;
                    self.estimate =
                        Duration::from_secs_f64((self.estimate.as_secs_f64() + diff).max(0.001));
                }
            }
        }
    }
}

pub struct PeerConnInner {
    pub remote_addr: SocketAddr,
    pub outgoing: bool,
    pub peer_listen_port: u16,
    pub peer_id: Option<PeerId>,
    pub client_name: String,
    pub transport: Transport,
    pub source: PeerSource,
    pub encrypted: bool,
    pub connected_at: Instant,

    pub peer_choking: bool,
    pub am_choking: bool,
    pub peer_interested: bool,
    pub am_interested: bool,

    pub peer_sent_have_all: bool,
    pub peer_allowed_fast: HashSet<PieceIndex>,
    /// Peer's reserved handshake bits (Fast / LTEP / DHT).
    pub peer_extension_bits: [u8; 8],

    pub max_requests: usize,
    /// Go `peakRequests` starts at 0 and ramps via `next_peak_requests`.
    pub peak_requests: usize,
    pub outstanding_requests: HashSet<RequestIndex>,
    pub cancelled_requests: HashSet<RequestIndex>,

    pub rtt: RttEstimator,
    /// Go `downloadRate`: useful bytes / time expecting chunks.
    pub download_rate: ExpectingRate,
    pub upload_rate: RateEstimator,
    pub stats: AtomicConnStats,

    pub last_useful_chunk_received: Option<Instant>,
    pub webtor_unchoked_at: Option<Instant>,
    pub webtor_choked_since: Option<Instant>,
    pub last_became_interested: Option<Instant>,
    pub webtor_pipeline_limit: usize,

    pub peer_ext_ut_metadata: Option<u8>,
    pub peer_ext_ut_pex: Option<u8>,
    /// Peer's BEP 55 `ut_holepunch` id.
    pub peer_ext_ut_holepunch: Option<u8>,
    pub peer_metadata_size: Option<u32>,

    /// Requests we will accept as hedge answers.
    pub valid_receive_chunks: HashMap<RequestIndex, u32>,
    pub is_snubbed: bool,
    pub need_request_update: bool,
}

impl PeerConnInner {
    /// Go `nominalMaxRequests`, including the current playback cap.
    pub(crate) fn nominal_max_requests(&self) -> usize {
        let base = self
            .peak_requests
            .saturating_mul(2)
            .min(self.max_requests)
            .clamp(1, MAX_LOCAL_TO_REMOTE_REQUESTS);
        if self.webtor_pipeline_limit > 0 {
            base.min(self.webtor_pipeline_limit)
        } else {
            base
        }
    }
}


// ---------------------------------------------------------------- ConnHandler

/// Max in-flight ut_metadata piece requests per peer. High enough to fill
/// typical magnet info (~64 KiB pieces) in one burst; timeout retry refills.
const METADATA_OUTSTANDING_PER_PEER: usize = 128;

/// ConnHandler-backed peer state machine.
pub struct PeerConnHandler<T: PeerTorrent> {
    torrent: Arc<T>,
    state: PeerConnInner,
    closed: Arc<AtomicBool>,
    our_ext_metadata: u8,
    our_ext_pex: u8,
    our_ext_holepunch: u8,
    peer_metadata: PeerMetadataState,
    pex_cursor: Option<PexCursor>,
    last_pex_sent: Option<Instant>,
    /// Address this conn was listed under in outbound PEX, so the drop
    /// names the same address as the add.
    pex_listed: Option<SocketAddr>,
    cancelled_at: HashMap<RequestIndex, Instant>,
    live: Arc<PeerLive>,
    wanted_cache: std::cell::Cell<Option<(Instant, bool)>>,
    /// Like `wanted_cache`, for pieces the player needs now.
    urgent_cache: std::cell::Cell<Option<(Instant, bool)>>,
    /// When a refill last found nothing to request.
    idle_refill_at: Option<Instant>,
    last_snapshot: Instant,
    /// Choke state changed since the last snapshot: publish without waiting.
    choke_changed: bool,
    last_warm: Instant,
    /// Block asked of a new peer to measure it, and when.
    speed_probe: Option<(RequestIndex, Instant)>,
    speed_probed: bool,
    /// Connection negotiated on the truncated v2 infohash (Go `PeerConn.v2`).
    v2: bool,
    /// Outbound HashRequest dedup + outstanding cap (Go `sentHashRequests`).
    sent_hash_requests: HashSet<crate::hashing::HashRequestKey>,
    /// Unanswered leaf-hash requests (`base_layer = 0`).
    leaf_hash_requests: HashSet<crate::hashing::HashRequestKey>,
    /// The peer rejected a leaf-hash request: it cannot serve them.
    leaf_hashes_rejected: bool,
    /// Piece of the last block request sent, to ask for leaves once per piece.
    leaf_asked_piece: Option<PieceIndex>,
}

/// Run storage work that may wait on disk (evicting or saving a cache slot
/// through Android's FUSE layer). Go parks only the goroutine of the peer
/// that wrote; on a tokio worker every connection scheduled there would
/// stall, so the worker hands its other tasks to another thread meanwhile.
fn blocking_io<R>(f: impl FnOnce() -> R) -> R {
    match tokio::runtime::Handle::try_current() {
        Ok(h) if h.runtime_flavor() == tokio::runtime::RuntimeFlavor::MultiThread => {
            tokio::task::block_in_place(f)
        }
        _ => f(),
    }
}

/// Cap on unanswered leaf-hash requests per peer.
const MAX_OUTSTANDING_LEAF_REQUESTS: usize = 16;

/// A peer with requests outstanding that delivered nothing for this long
/// releases them (Go relies on balance stealing; this only catches dead peers).
const DEAD_PEER_AFTER: Duration = Duration::from_secs(30);
/// Below this many requests a peer counts as about to run dry.
const STARVING_REQUESTS: usize = 16;

/// Reuse of [`PeerConnHandler::peer_has_wanted_pieces`]; below the 50 ms
/// choke-reconcile wake interval.
const WANTED_PIECES_CACHE: Duration = Duration::from_millis(25);
/// A refill rescans every piece; one that found nothing retries at this pace.
const IDLE_REFILL_EVERY: Duration = Duration::from_millis(250);
/// A peer publishes its listing at this pace; each publish takes a torrent-wide
/// write lock. Scheduling reads [`PeerLive`] instead.
const SNAPSHOT_EVERY: Duration = Duration::from_millis(500);
/// Claims this close to the playhead wake peers that had nothing to copy.
const FOCUS_NUDGE_BLOCKS: u32 = 8;
/// Pieces after the playhead that keep us interested in a peer holding them.
const PLAYING_INTEREST_PIECES: u32 = 64;
/// How long a useful unchoked peer may sit idle during playback before a
/// warm-up request, so a seek can start on a connection already moving data.
const WARM_PEER_IDLE: Duration = Duration::from_secs(30);
/// Least time between warm-up requests in one torrent: at most 8 KiB/s.
pub(crate) const WARM_TORRENT_GAP_MS: u64 = 2_000;
/// Wake interval of a choked peer we have nothing queued with.
const IDLE_CHOKED_WAKE: Duration = Duration::from_secs(1);
/// The same when we want nothing from anyone: paused, or the window is full.
/// Resuming, a new window and every peer message wake the handler themselves.
const PARKED_WAKE: Duration = Duration::from_secs(30);

impl<T: PeerTorrent> PeerConnHandler<T> {
    pub fn new(torrent: Arc<T>, handle: &ConnHandle) -> Self {
        let now = Instant::now();
        let torrent_key = torrent.peer_key(handle.remote_addr());
        // v2 conn: negotiated on truncated SHA-256, or peer advertised v2-upgrade.
        let peer_bits = PeerExtensionBits(handle.peer_extension_bits());
        let v2 = torrent.is_v2_handshake_hash(&handle.info_hash().0)
            || peer_bits.supports_v2_upgrade();
        Self {
            torrent,
            state: PeerConnInner {
                remote_addr: handle.remote_addr(),
                outgoing: handle.is_outgoing(),
                peer_listen_port: 0,
                peer_id: handle.peer_id(),
                client_name: String::new(),
                transport: handle.transport(),
                source: handle.source(),
                encrypted: handle.is_encrypted(),
                connected_at: now,
                peer_choking: true,
                am_choking: true,
                peer_interested: false,
                am_interested: false,
                peer_sent_have_all: false,
                peer_allowed_fast: HashSet::new(),
                peer_extension_bits: handle.peer_extension_bits(),
                max_requests: DEFAULT_PEER_MAX_REQUESTS,
                // Go ramps from an empty queue (nominal capacity starts at one).
                peak_requests: 0,
                outstanding_requests: HashSet::new(),
                cancelled_requests: HashSet::new(),
                rtt: RttEstimator::default(),
                download_rate: ExpectingRate::new(),
                upload_rate: RateEstimator::new(),
                stats: AtomicConnStats::default(),
                last_useful_chunk_received: None,
                webtor_unchoked_at: None,
                webtor_choked_since: Some(now),
                last_became_interested: None,
                webtor_pipeline_limit: 0,
                peer_ext_ut_metadata: None,
                peer_ext_ut_pex: None,
                peer_ext_ut_holepunch: None,
                peer_metadata_size: None,
                valid_receive_chunks: HashMap::new(),
                is_snubbed: false,
                need_request_update: true,
            },
            closed: Arc::new(AtomicBool::new(false)),
            our_ext_metadata: DEFAULT_UT_METADATA_ID,
            our_ext_pex: DEFAULT_UT_PEX_ID,
            our_ext_holepunch: DEFAULT_UT_HOLEPUNCH_ID,
            peer_metadata: PeerMetadataState::new(),
            pex_cursor: None,
            last_pex_sent: None,
            pex_listed: None,
            cancelled_at: HashMap::new(),
            live: Arc::new(PeerLive::new(torrent_key)),
            wanted_cache: std::cell::Cell::new(None),
            urgent_cache: std::cell::Cell::new(None),
            idle_refill_at: None,
            last_snapshot: Instant::now(),
            // The first message publishes, so a new peer is listed at once.
            choke_changed: true,
            last_warm: now,
            speed_probe: None,
            speed_probed: false,
            v2,
            sent_hash_requests: HashSet::new(),
            leaf_hash_requests: HashSet::new(),
            leaf_hashes_rejected: false,
            leaf_asked_piece: None,
        }
    }

    /// Mark this connection as BEP 52 v2 (handshake upgrade or inbound short hash).
    pub fn set_v2(&mut self, v2: bool) {
        self.v2 = v2;
    }

    /// BEP 52: this connection speaks v2. The peer's upgrade bit alone is
    /// not enough: on a v1-only torrent there is no v2 swarm to be in, and
    /// counting such peers as BT2 misreports the swarm.
    fn speaks_v2(&self) -> bool {
        self.v2 && self.torrent.has_v2()
    }

    fn should_request_hashes(&self) -> bool {
        self.torrent.have_info() && self.speaks_v2()
    }

    /// Ask this peer for the leaf hashes of a piece it is about to send blocks
    /// of, so each block can be verified, and read, as it arrives. Sent ahead
    /// of the block request: the hashes come back first.
    fn request_leaf_hashes(&mut self, handle: &ConnHandle, piece: PieceIndex) {
        if self.leaf_asked_piece == Some(piece) {
            return;
        }
        self.leaf_asked_piece = Some(piece);
        if self.leaf_hashes_rejected
            || self.leaf_hash_requests.len() >= MAX_OUTSTANDING_LEAF_REQUESTS
            || !self.should_request_hashes()
        {
            return;
        }
        let Some(key) = self.torrent.leaf_hash_request(piece) else {
            return;
        };
        if handle.send_message(Message::HashRequest {
            pieces_root: key.pieces_root,
            base_layer: key.base_layer,
            index: key.index,
            length: key.length,
            proof_layers: key.proof_layers,
        }) {
            self.leaf_hash_requests.insert(key);
        }
    }

    /// Go `requestMissingHashes`: ask a v2 peer for missing piece layers.
    fn request_missing_hashes(&mut self, handle: &ConnHandle) {
        if !self.should_request_hashes() || handle.is_closed() {
            return;
        }
        let missing = self.torrent.missing_piece_layer_files();
        if missing.is_empty() {
            return;
        }
        let piece_length = self.torrent.piece_length();
        let peer_have_all = self.state.peer_sent_have_all;
        for file in missing {
            // Peer must advertise every piece of the file (Go `continue file`).
            if !peer_have_all {
                let pieces = self.live.pieces.read();
                let mut have_file = true;
                for i in 0..file.num_pieces {
                    if !pieces.contains(file.begin_piece + i) {
                        have_file = false;
                        break;
                    }
                }
                drop(pieces);
                if !have_file {
                    continue;
                }
            }
            for key in crate::hashing::hash_requests_for_file(
                file.pieces_root,
                file.num_pieces,
                piece_length,
            ) {
                if self.sent_hash_requests.contains(&key) {
                    continue;
                }
                if self.sent_hash_requests.len() >= crate::hashing::MAX_OUTSTANDING_HASH_REQUESTS {
                    return;
                }
                self.send(
                    handle,
                    Message::HashRequest {
                        pieces_root: key.pieces_root,
                        base_layer: key.base_layer,
                        index: key.index,
                        length: key.length,
                        proof_layers: key.proof_layers,
                    },
                );
                self.sent_hash_requests.insert(key);
            }
        }
    }

    fn maybe_send_pex(&mut self, handle: &ConnHandle) {
        if self.torrent.pex_disabled() {
            return;
        }
        let Some(pex_id) = self.state.peer_ext_ut_pex else {
            return;
        };
        let now = Instant::now();
        // Go Share: non-empty → sched pexInterval; empty → sched pexRetryDelay.
        // last_pex_sent None allows the first attempt immediately (AfterFunc(0)).
        let wait = if self.pex_cursor.is_some() {
            PEX_INTERVAL
        } else {
            PEX_RETRY_DELAY
        };
        if self
            .last_pex_sent
            .is_some_and(|t| now.saturating_duration_since(t) < wait)
        {
            return;
        }
        let Some(msg) = self.torrent.pex_genmsg(&mut self.pex_cursor) else {
            self.last_pex_sent = Some(now);
            self.pex_cursor = None;
            return;
        };
        if msg.is_empty() {
            self.last_pex_sent = Some(now);
            // Go leaves the cursor unchanged when Len==0 so the next try is still
            // a full snapshot once live conns appear in PexState.
            self.pex_cursor = None;
            return;
        }
        self.send(handle, msg.to_message(pex_id));
        self.last_pex_sent = Some(now);
    }

    /// Request missing ut_metadata pieces with timeout retry (anacrolix-style).
    fn request_metadata_pieces(&mut self, handle: &ConnHandle) {
        if self.torrent.has_metadata() {
            return;
        }
        let Some(m_id) = self.state.peer_ext_ut_metadata else {
            return;
        };
        let size = self.state.peer_metadata_size.unwrap_or(0);
        if size == 0 {
            return;
        }
        if self.torrent.ensure_metadata_size(size).is_err() {
            return;
        }
        let now = Instant::now();
        self.peer_metadata
            .expire_timed_out(now, METADATA_REQUEST_TIMEOUT);
        let slots = METADATA_OUTSTANDING_PER_PEER.saturating_sub(self.peer_metadata.outstanding());
        if slots == 0 {
            return;
        }
        let needed = self.torrent.metadata_pieces_to_request(&self.peer_metadata);
        for piece in needed.into_iter().take(slots) {
            self.peer_metadata.mark_requested_at(piece, now);
            let req = MetadataMsg::request(piece);
            self.send(handle, req.to_message(m_id));
        }
    }

    pub fn key(&self) -> PeerKey {
        self.torrent.peer_key(self.state.remote_addr)
    }

    /// Go `sendInitialMessages` (Transmission order): LTEP, HaveNone/HaveAll/bitfield, optional Port.
    /// Does **not** Unchoke or fill requests — Go leaves that to `upload` / peer-driven
    /// `updateRequests` after the remote's bitfield/unchoke.
    pub fn start(&mut self, handle: &ConnHandle) {
        self.torrent.register_live(self.live.clone());
        let peer_bits = PeerExtensionBits(self.state.peer_extension_bits);
        if peer_bits.supports_extended() {
            let mut ext = ExtendedHandshake::default();
            ext.m
                .insert(EXTENSION_NAME_METADATA.to_string(), self.our_ext_metadata);
            if !self.torrent.pex_disabled() {
                ext.m
                    .insert(EXTENSION_NAME_PEX.to_string(), self.our_ext_pex);
            }
            if self.torrent.holepunch_enabled() {
                ext.m
                    .insert(EXTENSION_NAME_HOLEPUNCH.to_string(), self.our_ext_holepunch);
            }
            ext.v = Some(self.torrent.extended_handshake_client_version());
            // Go `p` has omitempty — never advertise listen port 0.
            let listen = self.torrent.listen_port();
            if listen > 0 {
                ext.p = Some(listen);
            }
            ext.yourip = Some(handle.remote_addr().ip());
            ext.reqq = Some(self.torrent.local_reqq());
            ext.metadata_size = self.torrent.metadata_size();
            // Go ExtendedHandshakeMessage has no upload_only field — omit it.
            ext.encryption = Some(self.torrent.prefers_encryption() || handle.is_encrypted());
            self.send(
                handle,
                Message::Extended {
                    id: EXT_HANDSHAKE_ID,
                    payload: ext.encode(),
                },
            );
        }

        let count = self.torrent.num_pieces();
        let have_all = count > 0 && (0..count).all(|i| self.torrent.piece_complete(i));
        let have_any = (0..count).any(|i| self.torrent.piece_complete(i));
        if peer_bits.supports_fast() {
            if have_all {
                self.send(handle, Message::HaveAll);
            } else if !have_any {
                self.send(handle, Message::HaveNone);
            } else if count > 0 {
                self.send_bitfield(handle, count);
            }
        } else if have_any {
            // Go `postBitfield`: skip when we have nothing (no empty bitfield).
            self.send_bitfield(handle, count);
        }

        if peer_bits.supports_dht() {
            if let Some(port) = self.torrent.dht_port() {
                self.send(handle, Message::Port(port));
            }
        }

        self.torrent.update_peer_snapshot(self.peer_conn_info());
    }

    /// Go `peerHasWantedPieces`: peer holds something in our pending set (tit-for-tat).
    /// Go reads a maintained pending-piece bitmap. This runs on every message
    /// and wake, so the torrent scan is reused for a short interval.
    fn peer_has_wanted_pieces(&self) -> bool {
        if !self.torrent.have_info() {
            return !self.live.pieces.read().is_empty();
        }
        let now = Instant::now();
        if let Some((at, wanted)) = self.wanted_cache.get() {
            if now.saturating_duration_since(at) < WANTED_PIECES_CACHE {
                return wanted;
            }
        }
        let wanted = if self.state.peer_sent_have_all {
            self.torrent.num_pieces() > 0 && self.torrent.any_wanted_incomplete()
        } else {
            self.torrent.any_wanted_among(&self.live.pieces.read())
        };
        self.wanted_cache.set(Some((now, wanted)));
        wanted
    }

    /// Whether the peer has a piece the player needs now.
    fn peer_has_urgent_pieces(&self) -> bool {
        if !self.torrent.have_info() {
            return false;
        }
        let now = Instant::now();
        if let Some((at, urgent)) = self.urgent_cache.get() {
            if now.saturating_duration_since(at) < WANTED_PIECES_CACHE {
                return urgent;
            }
        }
        let urgent = if self.state.peer_sent_have_all {
            self.torrent.any_urgent_incomplete()
        } else {
            self.torrent.any_urgent_among(&self.live.pieces.read())
        };
        self.urgent_cache.set(Some((now, urgent)));
        urgent
    }

    /// Choke config for this peer: a peer holding what the player needs now
    /// gets uploads with no tit-for-tat cap, so we earn its unchoke sooner.
    fn choke_config_for_peer(&self) -> crate::choking::ChokeConfig {
        let mut cfg = self.torrent.choke_config();
        if !cfg.seeding && !cfg.give_back && self.peer_has_urgent_pieces() {
            cfg.give_back = true;
        }
        cfg
    }

    /// Go `upload` choke/unchoke reconciliation via `uploadAllowed`.
    fn reconcile_choke(&mut self, handle: &ConnHandle) {
        let cfg = self.choke_config_for_peer();
        let input = PeerChokeInput {
            id: self.key(),
            interested: self.state.peer_interested,
            currently_choking: self.state.am_choking,
            download_rate: self.state.download_rate.rate(),
            upload_rate: self.state.upload_rate.rate(),
            bytes_downloaded: self.state.stats.snapshot().bytes_read_useful_data,
            bytes_uploaded: self.state.stats.snapshot().bytes_written_data,
            is_snubbed: self.state.is_snubbed,
        };
        let allowed = upload_allowed(&input, &cfg, self.peer_has_wanted_pieces());
        let should_choke = !allowed;
        if self.state.am_choking != should_choke {
            self.state.am_choking = should_choke;
            self.send(
                handle,
                if should_choke {
                    Message::Choke
                } else {
                    Message::Unchoke
                },
            );
        }
    }

    fn send_bitfield(&self, handle: &ConnHandle, count: u32) {
        let mut bits = vec![0u8; (count as usize).div_ceil(8)];
        for piece in 0..count {
            if self.torrent.piece_complete(piece) {
                bits[piece as usize / 8] |= 0x80 >> (piece % 8);
            }
        }
        self.send(handle, Message::Bitfield(Bytes::from(bits)));
    }

    /// Go `dialAddr`: an inbound TCP conn arrives from an ephemeral port, so
    /// share the listen port the peer announced instead. Outbound conns and
    /// uTP (which dials from the listen socket) use the remote address.
    fn pex_advertised_addr(&self) -> SocketAddr {
        let addr = self.state.remote_addr;
        if self.state.outgoing
            || matches!(self.state.transport, Transport::Utp)
            || self.state.peer_listen_port == 0
        {
            addr
        } else {
            SocketAddr::new(addr.ip(), self.state.peer_listen_port)
        }
    }

    fn pex_listing(&self) -> PexListing {
        PexListing {
            encrypted: self.state.encrypted,
            utp: matches!(self.state.transport, Transport::Utp),
            outgoing: self.state.outgoing,
        }
    }

    pub fn peer_conn_info(&self) -> PeerConnInfo {
        PeerConnInfo {
            remote_addr: self.state.remote_addr,
            dial_addr: if self.state.outgoing {
                Some(self.state.remote_addr)
            } else {
                None
            },
            peer_id: self.state.peer_id,
            client_name: self.state.client_name.clone(),
            transport: self.state.transport,
            source: self.state.source,
            v2: self.speaks_v2(),
            encrypted: self.state.encrypted,
            outgoing: self.state.outgoing,
            peer_choking: self.state.peer_choking,
            am_choking: self.state.am_choking,
            peer_interested: self.state.peer_interested,
            am_interested: self.state.am_interested,
            conn_stats: self.state.stats.snapshot(),
            download_rate: self.state.download_rate.rate(),
            upload_rate: self.state.upload_rate.rate(),
            peer_completion: self.peer_completion(),
            pending_requests: self.state.outstanding_requests.len(),
            peer_max_requests: self.state.max_requests,
            peak_requests: self.state.peak_requests,
            pipeline_limit: self.state.webtor_pipeline_limit,
            nominal_max_requests: self.nominal_max(),
            rtt: self.state.rtt.estimate,
            queued: self.state.outstanding_requests.len(),
            cancelled: self.state.cancelled_requests.len(),
            connected_for: self.state.connected_at.elapsed(),
            last_useful_data: self.state.last_useful_chunk_received.map(|t| t.elapsed()),
        }
    }

    fn peer_completion(&self) -> f64 {
        if self.state.peer_sent_have_all {
            return 1.0;
        }
        let n = self.torrent.num_pieces();
        if n == 0 {
            return 0.0;
        }
        self.live.pieces.read().len() as f64 / f64::from(n)
    }

    fn send(&self, handle: &ConnHandle, msg: Message) {
        let _ = handle.send_message(msg);
    }

    /// Cancel the local request without erasing an assignment stolen by another peer.
    fn cancel_outstanding(&mut self, handle: &ConnHandle, req: RequestIndex) {
        if !self.state.outstanding_requests.remove(&req) { return; }
        let coord = block_coord_from_req_index(req, self.torrent.piece_length(), &self.torrent.geometry());
        self.send(handle, Message::Cancel { index: coord.piece, begin: coord.offset, length: coord.length.max(1) });
        let bits = PeerExtensionBits(self.state.peer_extension_bits);
        let rejects_cancels = bits.supports_fast() && self.state.peer_id.is_none_or(|id|
            !id.starts_with(b"-TR") || id[7] != b'-' || id[3] >= b'4');
        if rejects_cancels {
            self.state.cancelled_requests.insert(req);
        }
        self.cancelled_at.insert(req, Instant::now());
        let owner = self.torrent.requesting_peer(req);
        self.torrent.release_hedge(req, self.key());
        if owner == Some(self.key()) {
            self.torrent.release_request(req, self.key());
        }
    }

    /// Drop outstanding requests that have waited too long so the pipeline can refill.
    fn expire_stale_requests(&mut self, handle: &ConnHandle) {
        let now = Instant::now();
        let rtt = self.state.rtt.estimate.max(Duration::from_millis(200));
        let limit = (rtt * 8).max(Duration::from_secs(4));
        // Some Fast peers never reject a Cancel. Non-Fast peers are not
        // required to reply at all. Neither may hold pipeline slots forever.
        let expired: Vec<_> = self.cancelled_at.iter()
            .filter(|(_, when)| now.saturating_duration_since(**when) >= limit)
            .map(|(&req, _)| req).collect();
        for req in expired {
            self.cancelled_at.remove(&req);
            self.state.cancelled_requests.remove(&req);
            if !self.state.outstanding_requests.contains(&req) {
                self.state.valid_receive_chunks.remove(&req);
            }
            self.state.need_request_update = true;
        }
        // Go never cancels outstanding requests on a timer. A deep queue to a
        // peer serving at its own pace legitimately takes longer than any
        // fixed age; cancelling those re-requested blocks that were still on
        // their way, and the late copies were discarded (measured: ~47% of a
        // plain download wasted). Slow holders lose blocks through balance
        // stealing instead. Only a peer that has delivered nothing for
        // DEAD_PEER_AFTER releases its queue.
        let silent = self.state.last_useful_chunk_received
            .is_none_or(|t| now.saturating_duration_since(t) >= DEAD_PEER_AFTER);
        if !silent {
            return;
        }
        let stale: Vec<_> = self
            .state
            .outstanding_requests
            .iter()
            .copied()
            .filter(|r| {
                self.torrent
                    .request_when(*r)
                    .map(|t| now.saturating_duration_since(t) > DEAD_PEER_AFTER)
                    .unwrap_or(false)
            })
            .collect();
        if stale.is_empty() {
            return;
        }
        // Go decrements peak per cancel: a peer that stopped delivering
        // restarts from a small queue.
        self.state.peak_requests = self.state.peak_requests.saturating_sub(stale.len());
        for req in stale {
            self.cancel_outstanding(handle, req);
        }
        self.state.need_request_update = true;
    }

    /// Recompute and apply this peer's requests. Called when its queue runs low
    /// or anything it depends on changed.
    pub fn update_requests(&mut self, handle: &ConnHandle) {
        if self.torrent.closed()
            || self.torrent.data_download_disallowed()
            || !self.torrent.have_info()
            || handle.is_closed()
        {
            return;
        }
        // Go `fillWriteBuffer` asks for missing piece layers before block requests.
        self.request_missing_hashes(handle);
        self.state.need_request_update = false;
        // Peer handlers own their queues, so a block another peer took or
        // finished is cancelled here, on this peer's wake.
        let refocus = handle.take_refocus();
        let mut displaced = self.torrent.displaced_requests(&self.state.outstanding_requests, self.key());
        if refocus {
            let geom = self.torrent.geometry();
            let (plen, total) = (self.torrent.piece_length(), &geom);
            displaced.extend(self.state.outstanding_requests.iter().copied().filter(|&req| {
                let piece = block_coord_from_req_index(req, plen, total).piece;
                // The last episode's playhead blocks may still be Now: they
                // must not hold up the one that was just opened.
                self.torrent.piece_priority(piece) < PiecePriority::Now
                    || self.torrent.outside_playback(piece)
            }));
        }
        for req in displaced { self.cancel_outstanding(handle, req); }

        let num_pieces = self.torrent.num_pieces();
        if self.state.peer_sent_have_all
            && num_pieces > 0
            && self.live.pieces.read().len() < u64::from(num_pieces)
        {
            // HaveAll before info: its availability was counted back then.
            self.live.pieces.write().insert_range(0, num_pieces);
        }

        let saving = self.torrent.background_only();
        let focus = if saving { None } else { self.torrent.request_focus_index() };
        self.state.webtor_pipeline_limit = peer_queue_limit(
            self.state.download_rate.rate(),
            self.state.rtt.estimate,
            focus.is_some(),
        );
        self.publish_live();
        let me = self.key();
        let room = self.nominal_max().saturating_sub(self.state.outstanding_requests.len());
        let live = self.live.clone();
        let pieces = live.pieces.read();
        let pick: Pick = self.torrent.pick_blocks(
            &PickPeer {
                key: me,
                have_all: self.state.peer_sent_have_all,
                pieces: &pieces,
                allowed_fast: &self.state.peer_allowed_fast,
                choking: self.state.peer_choking,
                outstanding: &self.state.outstanding_requests,
                cancelled: &self.state.cancelled_requests,
                starving: self.state.outstanding_requests.len() < STARVING_REQUESTS,
                rate: self.state.download_rate.rate(),
                rtt: self.state.rtt.estimate,
                last_useful: self.state.last_useful_chunk_received,
            },
            room,
        );
        drop(pieces);
        self.update_interest(handle, pick.interested, saving, focus);

        let was_empty = self.state.outstanding_requests.is_empty();
        let mut added = 0u32;
        let mut claimed_focus = false;
        for (req, take) in pick.blocks.into_iter().take(room) {
            if self.state.outstanding_requests.contains(&req) {
                continue;
            }
            let now = Instant::now();
            let claimed = match take {
                Take::Free => self.torrent.claim_request(req, me, now),
                Take::From(holder) => {
                    self.torrent.release_request(req, holder);
                    self.torrent.claim_request(req, me, now)
                }
                Take::Copy { eager } => {
                    if eager && !self.torrent.take_seek_hedge() {
                        false
                    } else if self.torrent.claim_hedge(req, me) {
                        true
                    } else {
                        if eager { self.torrent.refund_seek_hedge(); }
                        false
                    }
                }
            };
            if !claimed {
                continue;
            }
            if !self.send_request(handle, req) {
                match take {
                    Take::Copy { eager } => {
                        self.torrent.clear_hedge(req);
                        if eager { self.torrent.refund_seek_hedge(); }
                    }
                    _ => self.torrent.release_request(req, me),
                }
                break;
            }
            added += 1;
            match take {
                Take::Free => {
                    self.probe_round_trip(req);
                    claimed_focus |= focus.is_some_and(|f| req >= f && req < f + FOCUS_NUDGE_BLOCKS);
                }
                Take::From(holder) => {
                    self.torrent.record_rescue();
                    self.torrent.wake_peer(holder);
                }
                Take::Copy { .. } => self.torrent.record_hedge(),
            }
            self.state.outstanding_requests.insert(req);
        }
        if claimed_focus {
            self.torrent.focus_block_claimed();
        }

        // A choke, seek cancellation or full hash queue must not restart a
        // productive peer's slow start from a single request.
        let after = self.state.outstanding_requests.len();
        self.state.peak_requests = self.state.peak_requests.max(after);
        self.publish_live();
        // A refill that found nothing rests; one with a queue refills as blocks
        // arrive. A stalled download must not poll every peer all night.
        self.idle_refill_at = (added == 0 && (was_empty || !saving)).then(Instant::now);
    }

    /// Send a request this peer has claimed, and expect its answer.
    fn send_request(&mut self, handle: &ConnHandle, req: RequestIndex) -> bool {
        let coord = block_coord_from_req_index(req, self.torrent.piece_length(), &self.torrent.geometry());
        self.request_leaf_hashes(handle, coord.piece);
        if !handle.send_message(Message::Request {
            index: coord.piece,
            begin: coord.offset,
            length: coord.length.max(1),
        }) {
            return false;
        }
        *self.state.valid_receive_chunks.entry(req).or_default() += 1;
        self.state.cancelled_requests.remove(&req);
        self.cancelled_at.remove(&req);
        true
    }

    /// Interest is sticky. qBittorrent punishes NotInterested while we are still
    /// streaming, and dropping it costs our place in a peer's unchoke queue.
    fn update_interest(&mut self, handle: &ConnHandle, wants: bool, saving: bool, focus: Option<RequestIndex>) {
        let mut interested = wants;
        if !interested && self.state.am_interested {
            interested = if self.state.peer_sent_have_all {
                self.torrent.any_wanted_incomplete()
            } else {
                self.torrent.any_wanted_among(&self.live.pieces.read())
            };
            if !interested && !saving {
                let num_pieces = self.torrent.num_pieces();
                let pieces = self.live.pieces.read();
                interested = !(0..num_pieces).all(|p| self.torrent.piece_complete(p))
                    && (self.state.peer_sent_have_all
                        || pieces.is_empty()
                        || !pieces.iter().all(|p| self.torrent.piece_complete(p)));
            }
        }
        if !interested && !self.torrent.data_download_disallowed() {
            // Stay interested while the playhead window needs what this peer has.
            if let Some(focus) = focus {
                let geom = self.torrent.geometry();
                let (plen, total) = (self.torrent.piece_length(), &geom);
                let begin = block_coord_from_req_index(focus, plen, total).piece;
                let end = begin.saturating_add(PLAYING_INTEREST_PIECES).min(self.torrent.num_pieces());
                interested = (begin..end).any(|p| !self.torrent.piece_complete(p)
                    && (self.state.peer_sent_have_all || self.live.pieces.read().contains(p)));
            }
        }
        if interested != self.state.am_interested {
            self.state.am_interested = interested;
            if interested {
                self.state.last_became_interested = Some(Instant::now());
                self.send(handle, Message::Interested);
            } else {
                self.send(handle, Message::NotInterested);
            }
        }
    }

    /// What other peers' refills read about this one.
    fn publish_live(&self) {
        self.live.publish(
            self.state.download_rate.rate(),
            self.state.rtt.estimate,
            self.state.outstanding_requests.len(),
            self.nominal_max(),
            self.state.peer_choking,
            self.state.peer_sent_have_all,
            self.state.last_useful_chunk_received,
        );
    }

    /// Go `PeerConn.expectingChunks` + `Peer.updateExpectingChunks`: the
    /// download rate only counts time with requests outstanding while we are
    /// interested and the peer lets them through.
    fn update_expecting(&mut self) {
        let expecting = !self.state.outstanding_requests.is_empty()
            && self.state.am_interested
            && (!self.state.peer_choking
                || self.state.outstanding_requests.iter().any(|&r| {
                    let piece = block_coord_from_req_index(
                        r,
                        self.torrent.piece_length(),
                        &self.torrent.geometry(),
                    )
                    .piece;
                    self.state.peer_allowed_fast.contains(&piece)
                }));
        self.state.download_rate.set_expecting(expecting);
    }

    fn nominal_max(&self) -> usize {
        self.state.nominal_max_requests()
    }




    /// Ask a newly unchoked peer that got no real work for one block, just to
    /// time it. Peers with no measured speed cannot be ranked, so straight
    /// after opening any of them could end up holding the playhead.
    fn maybe_probe_speed(&mut self, handle: &ConnHandle) {
        if self.speed_probed
            || self.state.peer_choking
            || !self.state.outstanding_requests.is_empty()
            || self.state.last_useful_chunk_received.is_some()
            || self.state.download_rate.rate() > 0.0
            || self.torrent.data_download_disallowed()
            || self.torrent.is_seeding()
        {
            return;
        }
        let geom = self.torrent.geometry();
        let (plen, total) = (self.torrent.piece_length(), &geom);
        let focus_piece = self.torrent.request_focus_index()
            .map(|focus| block_coord_from_req_index(focus, plen, total).piece);
        let piece = if self.state.peer_sent_have_all {
            focus_piece.or(Some(0))
        } else {
            let pieces = self.live.pieces.read();
            focus_piece.filter(|&p| pieces.contains(p)).or_else(|| pieces.iter().next())
        };
        let Some(piece) = piece else { return };
        if piece >= self.torrent.num_pieces() {
            return;
        }
        let req = req_index_from_piece_and_offset(piece, 0, plen);
        let coord = block_coord_from_req_index(req, plen, total);
        if coord.length == 0 {
            return;
        }
        self.speed_probed = true;
        self.speed_probe = Some((req, Instant::now()));
        handle.send_message(Message::Request { index: coord.piece, begin: coord.offset, length: coord.length });
    }

    /// Ask an idle, proven peer for one block near the playhead. Nothing tracks
    /// the request, so the answer is dropped in `handle_piece` as unexpected:
    /// this buys a warm connection, not data.
    fn maybe_warm(&mut self, handle: &ConnHandle) {
        if self.state.peer_choking
            || !self.state.am_interested
            || !self.state.outstanding_requests.is_empty()
            || self.last_warm.elapsed() < WARM_PEER_IDLE
            || self.state.last_useful_chunk_received.is_none_or(|at| at.elapsed() < WARM_PEER_IDLE)
        {
            return;
        }
        // Paused, or the playback window is full: the block would be thrown
        // away, and the radio woken for it, for as long as that lasts.
        if self.torrent.data_download_disallowed() || !self.torrent.any_wanted_incomplete() {
            return;
        }
        let Some(focus) = self.torrent.request_focus_index() else { return };
        let coord = block_coord_from_req_index(focus, self.torrent.piece_length(), &self.torrent.geometry());
        if coord.length == 0
            || !(self.state.peer_sent_have_all || self.live.pieces.read().contains(coord.piece))
            || !self.torrent.may_warm()
        {
            return;
        }
        self.last_warm = Instant::now();
        handle.send_message(Message::Request { index: coord.piece, begin: coord.offset, length: coord.length });
    }

    fn after_message(&mut self, handle: &ConnHandle, is_block: bool) {
        if self.state.need_request_update {
            self.update_requests(handle);
        }
        self.update_expecting();
        self.publish_live();
        if self.last_snapshot.elapsed() >= SNAPSHOT_EVERY || (!is_block && self.choke_changed) {
            self.choke_changed = false;
            self.last_snapshot = Instant::now();
            self.torrent.update_peer_snapshot(self.peer_conn_info());
        }
    }

    /// Go `isLowOnRequests`: normal downloads refill an empty queue;
    /// playback may opt into fractional/half-pipeline refills.
    /// Low on requests, and not just refilled with nothing to request.
    fn wants_refill(&self) -> bool {
        self.is_low_on_requests()
            && self.idle_refill_at.is_none_or(|at| at.elapsed() >= IDLE_REFILL_EVERY)
    }

    fn probe_round_trip(&mut self, req: RequestIndex) {
        let ahead = self.state.outstanding_requests.len();
        if ahead == 0 {
            self.state.rtt.on_request_sent(req);
            return;
        }
        let rate = self.state.download_rate.rate();
        if rate > 0.0 {
            let bytes = ahead as f64 * f64::from(self.torrent.chunk_size());
            self.state.rtt.on_request_sent_behind(req, Duration::from_secs_f64(bytes / rate));
        }
    }


    fn is_low_on_requests(&self) -> bool {
        self.state.outstanding_requests.len() <= self.nominal_max() / 2
    }



    fn handle_choke(&mut self, handle: &ConnHandle) {
        self.state.peer_choking = true;
        self.choke_changed = true;
        self.state.webtor_choked_since = Some(Instant::now());
        // Cancel outstanding except allowed-fast
        let plen = self.torrent.piece_length();
        let geom = self.torrent.geometry();
        let total = &geom;
        let reqs: Vec<_> = self.state.outstanding_requests.iter().copied().collect();
        for r in reqs {
            let piece = block_coord_from_req_index(r, plen, total).piece;
            if self.state.peer_allowed_fast.contains(&piece) {
                continue;
            }
            self.cancel_outstanding(handle, r);
        }
        self.state.need_request_update = true;
        self.torrent.bump_change();
    }

    fn handle_unchoke(&mut self) {
        self.state.peer_choking = false;
        self.choke_changed = true;
        self.state.webtor_unchoked_at = Some(Instant::now());
        self.state.webtor_choked_since = None;
        self.state.need_request_update = true;
    }

    fn handle_have(&mut self, index: u32) {
        if self.live.pieces.write().insert(index) {
            self.torrent.note_availability(index, 1);
            // Go peerSentHave only schedules requests for new wanted pieces.
            // Announcements of completed/unselected pieces change availability,
            // but do not justify rebuilding every candidate block and queue.
            if self.torrent.piece_priority(index) > PiecePriority::None
                && !self.torrent.piece_complete(index)
            {
                self.state.need_request_update = true;
            }
        }
    }

    fn handle_bitfield(&mut self, handle: &ConnHandle, bf: &Bytes) {
        let n = self.torrent.num_pieces();
        // Back to counting this peer piece by piece, as the code below expects.
        if self.state.peer_sent_have_all {
            self.torrent.note_have_all_availability(-1);
            for index in self.live.pieces.read().iter() {
                self.torrent.note_availability(index, 1);
            }
        }
        let mut next = Bitset::new();
        for (byte_idx, &byte) in bf.iter().enumerate() {
            let Some(base) = byte_idx.checked_mul(8) else {
                break;
            };
            if n > 0 && base >= n as usize {
                break;
            }
            if byte == 0 {
                continue;
            }
            for bit in 0..8usize {
                if (byte & (0x80 >> bit)) != 0 {
                    let Some(piece) = base.checked_add(bit).and_then(|v| u32::try_from(v).ok()) else {
                        break;
                    };
                    if n == 0 || piece < n {
                        next.insert(piece);
                    }
                }
            }
        }
        let old = std::mem::replace(&mut *self.live.pieces.write(), next);
        let pieces = self.live.pieces.read();
        let removed: HashSet<_> = old.iter().filter(|&index| !pieces.contains(index)).collect();
        for &index in &removed {
            self.torrent.note_availability(index, -1);
        }
        for index in pieces.iter().filter(|&index| !old.contains(index)) {
            self.torrent.note_availability(index, 1);
            if self.torrent.piece_priority(index) > PiecePriority::None
                && !self.torrent.piece_complete(index)
            {
                self.state.need_request_update = true;
            }
        }
        drop(pieces);
        self.state.peer_sent_have_all = false;
        // A replacement bitfield / HaveNone retracts old availability. Do not
        // keep waiting for blocks the peer no longer claims it can serve.
        let unavailable: Vec<_> = self
            .state
            .outstanding_requests
            .iter()
            .copied()
            .filter(|&req| {
                removed.contains(
                    &block_coord_from_req_index(
                        req,
                        self.torrent.piece_length(),
                        &self.torrent.geometry(),
                    )
                    .piece,
                )
            })
            .collect();
        for req in unavailable {
            self.cancel_outstanding(handle, req);
            self.state.need_request_update = true;
        }
    }

    fn handle_piece(
        &mut self,
        handle: &ConnHandle,
        index: u32,
        begin: u32,
        data: &[u8],
    ) -> Result<()> {
        let plen = self.torrent.piece_length();
        let req = req_index_from_piece_and_offset(index, begin, plen);
        let expected = self.state.outstanding_requests.contains(&req)
            || self
                .state
                .valid_receive_chunks
                .get(&req)
                .copied()
                .unwrap_or(0)
                > 0;
        if let Some((probe, sent)) = self.speed_probe {
            if probe == req {
                self.speed_probe = None;
                self.state.download_rate.seed(data.len(), sent.elapsed());
                if self.state.rtt.estimate.is_zero() {
                    self.state.rtt.estimate = sent.elapsed();
                }
                wt_types::events::record("speed_probe", format!("{}ms", sent.elapsed().as_millis()));
            }
        }
        if !expected {
            return Ok(());
        }
        let me = self.key();
        // Other holders of this block, captured before receipt clears them.
        // Go cancels them synchronously; here they reconcile on their wake.
        let owner = self.torrent.requesting_peer(req);
        let hedge = self.torrent.hedge_peer(req);

        // Drop local outstanding before write so a failed write can be
        // re-requested (Go unpends before WriteAt, then pendRequest on error).
        self.state.outstanding_requests.remove(&req);
        self.state.cancelled_requests.remove(&req);
        self.cancelled_at.remove(&req);
        if hedge == Some(me) {
            self.torrent.clear_hedge(req);
        }
        if let Some(c) = self.state.valid_receive_chunks.get_mut(&req) {
            *c = c.saturating_sub(1);
        }
        if self.state.valid_receive_chunks.get(&req) == Some(&0) {
            self.state.valid_receive_chunks.remove(&req);
        }

        // Go `haveChunk`: a late, cancelled or hedged copy of a block that is
        // written, or being written by another peer, is wasted — never
        // rewritten or counted as useful. The reservation is atomic, so two
        // peers delivering the same block together cannot both write it.
        if !self.torrent.begin_chunk_write(req) {
            self.state.stats.chunks_read_wasted.fetch_add(1, Ordering::Relaxed);
            handle.stats().chunks_read_wasted.fetch_add(1, Ordering::Relaxed);
            // Give up any claim so a failed write by the winner can be retried.
            self.torrent.release_request(req, me);
            self.torrent.release_hedge(req, me);
            if self.wants_refill() {
                self.state.need_request_update = true;
                handle.wake();
            }
            return Ok(());
        }

        // BEP 52: with the piece's leaf hashes in hand a block is judged on
        // its own. A bad one is never written, so no reader sees it and the
        // rest of the piece survives; the sender is provably at fault.
        let leaf = self.torrent.check_leaf(index, begin, data);
        if leaf == crate::hashing::LeafCheck::Bad {
            self.torrent.finish_chunk_write(req, false);
            self.state.stats.chunks_read_wasted.fetch_add(1, Ordering::Relaxed);
            handle.stats().chunks_read_wasted.fetch_add(1, Ordering::Relaxed);
            self.torrent.release_request(req, me);
            self.torrent.release_hedge(req, me);
            // The block is requestable again: any peer may fetch it.
            self.torrent.bump_change();
            wt_types::events::record("leaf_fail", format!("piece={index} begin={begin}"));
            return Err(CoreError::Other(format!(
                "peer sent block failing its merkle leaf: piece={index} begin={begin}"
            )));
        }

        // Almost every block lands in an existing RAM slot. Handing the
        // worker's core to another thread for that copy cost more than the
        // copy, on every 16 KiB block.
        let written = match self.torrent.write_chunk_in_memory(index, begin, data) {
            Some(written) => written,
            None => blocking_io(|| self.torrent.write_chunk(index, begin, data)),
        };
        // Marks the block dirty (readable) only after a successful write.
        if written.is_ok() && leaf == crate::hashing::LeafCheck::Verified {
            self.torrent.finish_verified_chunk_write(req);
        } else {
            self.torrent.finish_chunk_write(req, written.is_ok());
        }
        if let Err(err) = written {
            // Go Peer.receiveChunk: log, pendRequest, onNeedUpdateRequests,
            // onWriteChunkErr; return nil — never kill the peer for a
            // transient storage/cache failure (e.g. stream cache busy).
            tracing::debug!("writing received chunk piece={index} begin={begin}: {err}");
            self.torrent.report_write_chunk_error(&err);
            self.torrent.release_request(req, me);
            self.state.need_request_update = true;
            // The block is requestable again: any peer may fetch it.
            self.torrent.bump_change();
            return Ok(());
        }

        self.state.rtt.on_request_received(req);
        self.state.last_useful_chunk_received = Some(Instant::now());
        self.state.download_rate.add_bytes(data.len());
        self.state.stats.add_bytes_read_useful(data.len() as i64);
        // The I/O driver accounts wire bytes; the handler owns useful bytes.
        handle.stats().bytes_read_useful_data.fetch_add(data.len() as i64, Ordering::Relaxed);
        // First useful chunk forgives prior unhelpful dial penalties so a later
        // normal disconnect can redial without waiting out stale backoff.
        self.torrent.note_peer_helpful(self.state.remote_addr);
        self.torrent.on_chunk_received(me, req, data.len());
        // A displaced owner or hedge cancels its now-redundant request.
        for other in [owner, hedge].into_iter().flatten() {
            if other != me {
                self.torrent.wake_peer(other);
            }
        }

        if self.torrent.piece_all_dirty(index) {
            self.torrent.queue_piece_hash(index);
        }

        if self.wants_refill() {
            self.state.need_request_update = true;
            handle.wake();
        }
        Ok(())
    }

    fn handle_request(
        &mut self,
        handle: &ConnHandle,
        index: u32,
        begin: u32,
        length: u32,
    ) -> Result<()> {
        if length == 0 || length > MAX_INCOMING_REQUEST_LENGTH {
            self.send(
                handle,
                Message::Reject {
                    index,
                    begin,
                    length,
                },
            );
            return Ok(());
        }
        if self.state.am_choking && !self.state.peer_allowed_fast.contains(&index) {
            self.send(
                handle,
                Message::Reject {
                    index,
                    begin,
                    length,
                },
            );
            return Ok(());
        }
        let cfg = self.choke_config_for_peer();
        let input = PeerChokeInput {
            id: self.key(),
            interested: self.state.peer_interested,
            currently_choking: self.state.am_choking,
            download_rate: self.state.download_rate.rate(),
            upload_rate: self.state.upload_rate.rate(),
            bytes_downloaded: self.state.stats.snapshot().bytes_read_useful_data,
            bytes_uploaded: self.state.stats.snapshot().bytes_written_data,
            is_snubbed: self.state.is_snubbed,
        };
        let wanted = true; // peer asked → they want something we have
        if !upload_allowed(&input, &cfg, wanted) {
            self.send(
                handle,
                Message::Reject {
                    index,
                    begin,
                    length,
                },
            );
            return Ok(());
        }
        // A new request supersedes an earlier cancel of the same block.
        handle.clear_peer_cancel(index, begin, length);
        if !handle.reserve_upload(LOCAL_CLIENT_REQQ as usize) {
            self.send(handle, Message::Reject { index, begin, length });
            return Ok(());
        }
        // In RAM it is a copy. On disk it must not hold up this task, which also
        // receives this peer's blocks, nor a runtime worker. Peers may be served
        // out of order, so the block is sent when the read finishes.
        // A block we can no longer read (Direct Play evicted it from RAM, or
        // the disk read failed) is rejected; the peer may still be feeding
        // us, so the connection stays.
        let data = match self.torrent.read_chunk_in_memory(index, begin, length) {
            Some(Ok(data)) => data,
            Some(Err(_)) => {
                handle.release_upload();
                self.send(handle, Message::Reject { index, begin, length });
                return Ok(());
            }
            None => match tokio::runtime::Handle::try_current() {
                Ok(rt) if rt.runtime_flavor() == tokio::runtime::RuntimeFlavor::MultiThread => {
                    let torrent = Arc::clone(&self.torrent);
                    let handle = handle.clone();
                    rt.spawn_blocking(move || match torrent.read_chunk(index, begin, length) {
                        Ok(piece) => {
                            if !handle.send_message(Message::Piece { index, begin, piece }) {
                                handle.release_upload();
                            }
                        }
                        Err(_) => {
                            handle.release_upload();
                            let _ = handle.send_message(Message::Reject { index, begin, length });
                        }
                    });
                    self.state.upload_rate.add_bytes(length as usize);
                    self.state.stats.add_bytes_written(i64::from(length));
                    return Ok(());
                }
                _ => match self.torrent.read_chunk(index, begin, length) {
                    Ok(data) => data,
                    Err(_) => {
                        handle.release_upload();
                        self.send(handle, Message::Reject { index, begin, length });
                        return Ok(());
                    }
                },
            },
        };
        let len = data.len();
        if !handle.send_message(Message::Piece {
            index,
            begin,
            piece: data,
        }) {
            handle.release_upload();
            return Ok(());
        }
        self.state.upload_rate.add_bytes(len);
        self.state.stats.add_bytes_written(len as i64);
        Ok(())
    }

    fn handle_extended(&mut self, handle: &ConnHandle, id: u8, payload: Bytes) -> Result<()> {
        if id == EXT_HANDSHAKE_ID {
            let ext =
                ExtendedHandshake::decode(&payload).map_err(|e| CoreError::Other(e.to_string()))?;
            if let Some(&id) = ext.m.get(EXTENSION_NAME_METADATA) {
                self.state.peer_ext_ut_metadata = (id != 0).then_some(id);
            }
            if let Some(&id) = ext.m.get(EXTENSION_NAME_PEX) {
                self.state.peer_ext_ut_pex = (id != 0).then_some(id);
            }
            if let Some(&id) = ext.m.get(EXTENSION_NAME_HOLEPUNCH) {
                // BEP 10: id 0 in a later handshake disables the extension.
                self.state.peer_ext_ut_holepunch = (id != 0).then_some(id);
                self.torrent
                    .note_holepunch_support(self.state.remote_addr, self.state.peer_ext_ut_holepunch);
            }
            self.state.peer_metadata_size = ext.metadata_size;
            if let Some(name) = ext.v.clone() {
                self.state.client_name = name;
            }
            if let Some(reqq) = ext.reqq {
                if reqq > 0 {
                    self.state.max_requests = (reqq as usize).clamp(1, MAX_LOCAL_TO_REMOTE_REQUESTS);
                }
            }
            if let Some(port) = ext.p {
                if port > 0 {
                    self.state.peer_listen_port = port;
                    self.torrent
                        .on_peer_listen_port(self.state.remote_addr, port);
                }
            }
            // Go: t.pex.Add(c); c.pex.Init(c) once the extended handshake arrives.
            if !self.torrent.pex_disabled() && self.pex_listed.is_none() {
                let advertised = self.pex_advertised_addr();
                self.torrent
                    .pex_note_connected(self.state.remote_addr, advertised, self.pex_listing());
                self.pex_listed = Some(advertised);
            }
            self.request_metadata_pieces(handle);
            self.state.need_request_update = true;
            self.update_requests(handle);
            // Go pex.Init AfterFunc(0) wakes the writer to Share immediately.
            self.maybe_send_pex(handle);
            return Ok(());
        }
        // BEP 10 mappings are directional: our IDs route inbound messages;
        // the remote IDs are used only when sending messages to that peer.
        if id == self.our_ext_metadata {
            // Malformed / non-metadata payloads on this id are common; do not
            // kill the connection (was "missing msg_type" mass disconnect).
            let msg = match MetadataMsg::decode(payload) {
                Ok(m) => m,
                Err(_) => return Ok(()),
            };
            match msg.msg_type {
                MetadataMsgType::Request => {
                    let Some(reply_id) = self.state.peer_ext_ut_metadata else {
                        return Ok(());
                    };
                    if let Some((total, data)) = self.torrent.metadata_piece(msg.piece) {
                        let resp = MetadataMsg::data(msg.piece, total, data);
                        self.send(handle, resp.to_message(reply_id));
                    } else {
                        let rej = MetadataMsg::reject(msg.piece);
                        self.send(handle, rej.to_message(reply_id));
                    }
                }
                MetadataMsgType::Data => {
                    self.peer_metadata.clear_requested(msg.piece);
                    if let Some(data) = msg.data {
                        let total = msg.total_size.unwrap_or(data.len() as u32);
                        let done = self.torrent.on_metadata_data(msg.piece, total, data)?;
                        if done {
                            self.state.need_request_update = true;
                            self.update_requests(handle);
                        } else {
                            self.request_metadata_pieces(handle);
                        }
                    }
                }
                MetadataMsgType::Reject => {
                    self.peer_metadata.clear_requested(msg.piece);
                    self.request_metadata_pieces(handle);
                }
            }
            return Ok(());
        }
        if id == self.our_ext_pex && !self.torrent.pex_disabled() {
            // Soft-discard malformed ut_pex like metadata; do not kill the conn.
            let msg = match PexMsg::decode(&payload) {
                Ok(m) => m,
                Err(_) => return Ok(()),
            };
            self.torrent.ingest_pex(self.state.remote_addr, &msg)?;
            return Ok(());
        }
        if id == self.our_ext_holepunch && self.torrent.holepunch_enabled() {
            // Malformed holepunch messages are dropped, never fatal.
            if let Ok(msg) = HolepunchMsg::decode(&payload) {
                self.torrent.on_holepunch(self.state.remote_addr, msg);
            }
        }
        Ok(())
    }
}

impl<T: PeerTorrent + 'static> ConnHandler for PeerConnHandler<T> {
    fn on_wake(&mut self, handle: &ConnHandle) {
        // Go `fillWriteBuffer` → `upload`: choke/unchoke only via uploadAllowed.
        self.reconcile_choke(handle);
        if self.torrent.data_download_disallowed() {
            let requests: Vec<_> = self.state.outstanding_requests.iter().copied().collect();
            for req in requests {
                self.cancel_outstanding(handle, req);
            }
        } else {
            self.expire_stale_requests(handle);
            let displaced = !self.state.outstanding_requests.is_empty()
                && self
                    .torrent
                    .has_displaced_requests(&self.state.outstanding_requests, self.key());
            // Go NudgeUrgentRequests: only peers with spare request slots.
            let nudged = handle.take_update_request()
                && self.state.outstanding_requests.len() < self.nominal_max();
            // An empty choked queue cannot receive ordinary blocks. Rebuilding
            // the entire request snapshot on each 100 ms idle wake multiplied
            // scheduler CPU by every choked peer. Have/bitfield, allowed-fast,
            // unchoke and explicit request updates still run immediately.
            let can_request = !self.state.peer_choking || !self.state.peer_allowed_fast.is_empty();
            // Selection can become wanted after the peer's bitfield arrived.
            // A choked peer must still learn that interest changed so it can
            // unchoke us; this is a cheap piece query, not a request snapshot.
            let needs_interest = !self.state.am_interested
                && if self.state.peer_sent_have_all {
                    self.torrent.any_wanted_incomplete()
                } else {
                    self.torrent.any_wanted_among(&self.live.pieces.read())
                };
            // Go only runs updateRequests when low on requests / needRequestUpdate /
            // refocus — NOT on every wake merely because request_focus is set.
            // The old `focus.is_some()` bypass refilled every 100ms under PeakWholeQueue
            // and grew pending to 300–500 (Bunny peerfix) while Go stayed ~20.
            if self.state.need_request_update
                || needs_interest
                || (can_request && self.wants_refill())
                || displaced
                || nudged
                || handle.refocus_pending()
            {
                self.update_requests(handle);
            }
        }
        self.maybe_probe_speed(handle);
        self.maybe_warm(handle);
        self.request_metadata_pieces(handle);
        self.maybe_send_pex(handle);
        self.update_expecting();
        if self.last_snapshot.elapsed() >= SNAPSHOT_EVERY {
            self.last_snapshot = Instant::now();
            self.torrent.update_peer_snapshot(self.peer_conn_info());
        }
    }

    fn wake_interval(&self) -> Option<Duration> {
        if !self.torrent.has_metadata() {
            return Some(Duration::from_secs(1));
        }
        // Reconcile choke when seed policy or tit-for-tat gate may have flipped.
        let cfg = self.choke_config_for_peer();
        let input = PeerChokeInput {
            id: self.key(),
            interested: self.state.peer_interested,
            currently_choking: self.state.am_choking,
            download_rate: self.state.download_rate.rate(),
            upload_rate: self.state.upload_rate.rate(),
            bytes_downloaded: self.state.stats.snapshot().bytes_read_useful_data,
            bytes_uploaded: self.state.stats.snapshot().bytes_written_data,
            is_snubbed: self.state.is_snubbed,
        };
        let should_choke = !upload_allowed(&input, &cfg, self.peer_has_wanted_pieces());
        if self.state.am_choking != should_choke {
            return Some(Duration::from_millis(50));
        }
        // Nothing on its way and nothing to ask for. Paused comes first: then
        // `update_requests` does nothing, so its flag stays set.
        let paused = self.torrent.data_download_disallowed();
        if self.state.outstanding_requests.is_empty()
            && input.upload_rate <= 0.0
            && (paused
                || (self.state.cancelled_requests.is_empty()
                    && !self.state.need_request_update
                    && self.state.peer_choking
                    && !self.torrent.any_wanted_incomplete()))
        {
            let pex_soon = self.state.peer_ext_ut_pex.is_some()
                && !self.torrent.pex_disabled()
                && self.pex_cursor.is_none();
            return Some(if pex_soon { PEX_RETRY_DELAY } else { PARKED_WAKE });
        }
        // Nothing to expire or refill until the peer unchokes, and that message
        // refills at once. Selection changes wake us. Polling these at 100 ms
        // cost a global lock per choked peer, ten times a second.
        if self.state.peer_choking
            && self.state.peer_allowed_fast.is_empty()
            && self.state.outstanding_requests.is_empty()
            && self.state.cancelled_requests.is_empty()
            && !self.state.need_request_update
        {
            return Some(IDLE_CHOKED_WAKE);
        }
        if self.state.need_request_update {
            return Some(Duration::from_millis(100));
        }
        // Overdue playhead blocks are only noticed by looking. Outside playback
        // arriving blocks refill the queue and this only catches a stall.
        if !self.state.outstanding_requests.is_empty() {
            return Some(if self.torrent.request_focus_index().is_some() {
                Duration::from_millis(100)
            } else {
                Duration::from_millis(500)
            });
        }
        if self.torrent.any_wanted_incomplete() {
            if self.idle_refill_at.is_some() && self.torrent.background_only() {
                return Some(IDLE_CHOKED_WAKE);
            }
            return Some(Duration::from_millis(100));
        }
        if self.state.peer_ext_ut_pex.is_some() && !self.torrent.pex_disabled() {
            // First / empty snapshot retries at Go pexRetryDelay; steady state at pexInterval.
            if self.pex_cursor.is_none() {
                Some(PEX_RETRY_DELAY)
            } else {
                Some(PEX_INTERVAL)
            }
        } else {
            None
        }
    }

    fn on_message(&mut self, handle: &ConnHandle, msg: Message) -> Result<()> {
        let is_block = matches!(msg, Message::Piece { .. });
        match msg {
            Message::Keepalive => {}
            Message::Choke => self.handle_choke(handle),
            Message::Unchoke => {
                self.handle_unchoke();
                self.update_requests(handle);
                self.maybe_probe_speed(handle);
            }
            Message::Interested => {
                self.state.peer_interested = true;
                handle.wake();
            }
            Message::NotInterested => {
                self.state.peer_interested = false;
                handle.wake();
            }
            Message::Have { index } => {
                self.handle_have(index);
            }
            Message::Bitfield(bf) => {
                self.handle_bitfield(handle, &bf);
            }
            Message::Request {
                index,
                begin,
                length,
            } => self.handle_request(handle, index, begin, length)?,
            Message::Piece {
                index,
                begin,
                piece,
            } => {
                self.handle_piece(handle, index, begin, &piece)?;
            }
            Message::Cancel {
                index,
                begin,
                length,
            } => {
                // Go onPeerSentCancel: drop the block if not yet sent.
                handle.note_peer_cancel(index, begin, length);
            }
            Message::Port(port) => {
                self.state.peer_listen_port = port;
                self.torrent
                    .on_peer_listen_port(self.state.remote_addr, port);
                let addr = SocketAddr::new(self.state.remote_addr.ip(), port);
                self.torrent.add_dht_node(addr);
            }
            Message::Suggest { index } => {
                // Prefer requesting this piece next.
                let _ = index;
                self.state.need_request_update = true;
            }
            Message::HaveAll => {
                if !self.state.peer_sent_have_all {
                    let n = self.torrent.num_pieces();
                    for piece in self.live.pieces.read().iter() {
                        self.torrent.note_availability(piece, -1);
                    }
                    self.torrent.note_have_all_availability(1);
                    self.live.pieces.write().insert_range(0, n);
                    self.state.peer_sent_have_all = true;
                    self.state.need_request_update = true;
                    self.torrent.bump_change();
                    self.update_requests(handle);
                }
            }
            Message::HaveNone => {
                self.handle_bitfield(handle, &Bytes::new());
            }
            Message::Reject {
                index,
                begin,
                length: _,
            } => {
                let plen = self.torrent.piece_length();
                let total = self.torrent.total_length();
                let req = req_index_from_piece_and_offset(index, begin, plen);
                let _ = total;
                // Go remoteRejectedRequest: rejecting a live request (not
                // acknowledging our cancel) shrinks the peer's peak.
                if self.state.outstanding_requests.remove(&req) {
                    self.state.peak_requests = self.state.peak_requests.saturating_sub(1);
                }
                // Go decExpectedChunkReceive.
                if let Some(c) = self.state.valid_receive_chunks.get_mut(&req) {
                    *c = c.saturating_sub(1);
                    if *c == 0 {
                        self.state.valid_receive_chunks.remove(&req);
                    }
                }
                self.state.cancelled_requests.remove(&req);
                self.cancelled_at.remove(&req);
                if self.torrent.requesting_peer(req) == Some(self.key()) {
                    self.torrent.clear_assignment(req);
                }
                if self.torrent.hedge_peer(req) == Some(self.key()) {
                    self.torrent.release_hedge(req, self.key());
                }
                self.state.need_request_update = true;
                self.update_requests(handle);
            }
            Message::AllowedFast { index } => {
                self.state.peer_allowed_fast.insert(index);
                self.state.need_request_update = true;
                self.update_requests(handle);
            }
            Message::Extended { id, payload } => {
                self.handle_extended(handle, id, payload)?;
            }
            Message::HashRequest {
                pieces_root,
                base_layer,
                index,
                length,
                proof_layers,
            } => {
                // Layer 0 is the 16 KiB leaves; hashing a stored piece to
                // answer may wait on disk.
                let served = if base_layer == 0 && self.torrent.piece_length() > i64::from(BLOCK_SIZE) {
                    blocking_io(|| {
                        self.torrent.serve_leaf_hashes(pieces_root, index, length, proof_layers)
                    })
                } else {
                    self.torrent.serve_piece_hashes(pieces_root, index, length, proof_layers)
                };
                match served {
                    Ok(hashes) => {
                        self.send(
                            handle,
                            Message::Hashes {
                                pieces_root,
                                base_layer,
                                index,
                                length,
                                proof_layers,
                                hashes,
                            },
                        );
                    }
                    Err(err) => {
                        tracing::debug!(error = %err, "HashRequest rejected");
                        self.send(
                            handle,
                            Message::HashReject {
                                pieces_root,
                                base_layer,
                                index,
                                length,
                                proof_layers,
                            },
                        );
                    }
                }
            }
            Message::Hashes {
                pieces_root,
                base_layer,
                index,
                length,
                proof_layers,
                hashes,
            } => {
                let key = crate::hashing::HashRequestKey {
                    pieces_root,
                    base_layer,
                    index,
                    length,
                    proof_layers,
                };
                if base_layer == 0 && self.torrent.piece_length() > i64::from(BLOCK_SIZE) {
                    // Only spans we asked for: a peer cannot push leaf work.
                    if self.leaf_hash_requests.remove(&key) {
                        match blocking_io(|| {
                            self.torrent.apply_peer_leaf_hashes(pieces_root, index, &hashes)
                        }) {
                            Ok(true) => {}
                            Ok(false) => tracing::debug!("leaf Hashes did not prove against the piece hash"),
                            Err(e) => tracing::debug!(error = %e, "ignoring bad leaf Hashes"),
                        }
                    }
                    self.after_message(handle, is_block);
                    return Ok(());
                }
                // Only spans we asked for (as for leaves). Recording the
                // peer's key here grew a never-pruned set per unsolicited
                // message and used up our outstanding-request cap.
                if !self.sent_hash_requests.contains(&key) {
                    self.after_message(handle, is_block);
                    return Ok(());
                }
                match self
                    .torrent
                    .apply_peer_piece_hashes(pieces_root, index, &hashes)
                {
                    Ok(true) => {
                        self.torrent.requeue_dirty_for_v2_hash();
                        self.state.need_request_update = true;
                    }
                    Ok(false) => {
                        tracing::debug!("Hashes did not validate against pieces root yet");
                    }
                    Err(e) => {
                        tracing::debug!(error = %e, "ignoring bad Hashes");
                    }
                }
            }
            Message::HashReject {
                pieces_root,
                base_layer,
                index,
                length,
                proof_layers,
            } => {
                // Keep the key in sent_hash_requests so we do not retry forever
                // against a peer that cannot serve this range (Go keeps the map).
                let key = crate::hashing::HashRequestKey {
                    pieces_root,
                    base_layer,
                    index,
                    length,
                    proof_layers,
                };
                if self.leaf_hash_requests.remove(&key) {
                    // Blocks from this peer fall back to whole-piece verify.
                    self.leaf_hashes_rejected = true;
                }
                // A rejected piece-layer span stays in sent_hash_requests (it
                // was put there when sent), so it is not asked again.
            }
        }
        self.after_message(handle, is_block);
        Ok(())
    }

    fn on_piece(&mut self, handle: &ConnHandle, index: u32, begin: u32, data: &[u8]) -> Result<()> {
        self.handle_piece(handle, index, begin, data)?;
        self.after_message(handle, true);
        Ok(())
    }

    fn on_closed(&mut self, _handle: &ConnHandle, _reason: &str) {
        self.closed.store(true, Ordering::Relaxed);
        if let Some(advertised) = self.pex_listed.take() {
            self.torrent
                .pex_note_closed(self.state.remote_addr, advertised, self.pex_listing());
        }
        if self.state.peer_ext_ut_holepunch.take().is_some() {
            self.torrent.note_holepunch_support(self.state.remote_addr, None);
        }
        // Drop availability
        if self.state.peer_sent_have_all {
            self.torrent.note_have_all_availability(-1);
        } else {
            for p in self.live.pieces.read().iter() {
                self.torrent.note_availability(p, -1);
            }
        }
        let reqs: Vec<_> = self.state.outstanding_requests.iter().copied().collect();
        for r in reqs {
            if self.torrent.requesting_peer(r) == Some(self.key()) {
                self.torrent.clear_assignment(r);
            }
        }
        self.torrent.unregister_live(&self.live);
        self.torrent.peer_closed(self.state.remote_addr);
        self.torrent.bump_change();
    }
}

// AtomicConnStats helpers used above — add thin wrappers if missing.
trait ConnStatsExt {
    fn add_bytes_read_useful(&self, n: i64);
    fn add_bytes_written(&self, n: i64);
}

impl ConnStatsExt for AtomicConnStats {
    fn add_bytes_read_useful(&self, n: i64) {
        // Keep bytes_read_data in sync — /connections reports that field.
        self.bytes_read_data.fetch_add(n, Ordering::Relaxed);
        self.bytes_read_useful_data.fetch_add(n, Ordering::Relaxed);
    }
    fn add_bytes_written(&self, n: i64) {
        self.bytes_written_data.fetch_add(n, Ordering::Relaxed);
    }
}

