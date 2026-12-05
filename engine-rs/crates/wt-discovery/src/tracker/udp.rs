//! UDP tracker client (BEP 15) with BEP 41 URL path options and Go-matching timeouts.
//!
//! IO goes through [`DatagramIo`]: standalone `UdpSocket` by default, or a
//! shared socket supplied by core (wt-wire non-uTP demux).

use std::collections::HashMap;
use std::net::SocketAddr;
use std::sync::{Arc, Weak};
use std::time::{Duration, Instant};

use parking_lot::Mutex;
use rand::Rng;
use tokio::net::UdpSocket;
use tokio::sync::oneshot;
use tokio::time::timeout;

use super::{
    AnnounceOpt, AnnounceRequest, AnnounceResponse, Peer, Result, ScrapeItem, ScrapeResponse,
    TrackerError,
};
use crate::datagram::{DatagramIo, StandaloneDatagram};
use crate::tracker::client::ListenPacketHook;

/// Default announce timeout used by Go `DefaultTrackerAnnounceTimeout`.
pub const DEFAULT_TRACKER_ANNOUNCE_TIMEOUT: Duration = Duration::from_secs(15);

const CONNECT_REQUEST_CONNECTION_ID: u64 = 0x0417_2710_1980;
const ACTION_CONNECT: i32 = 0;
const ACTION_ANNOUNCE: i32 = 1;
const ACTION_SCRAPE: i32 = 2;
const ACTION_ERROR: i32 = 3;

const OPTION_TYPE_URL_DATA: u8 = 2;

/// First per-packet wait before a UDP request is re-sent.
pub const UDP_INITIAL_RETRY: Duration = Duration::from_millis(1500);
/// Longest per-packet wait (`UDP_INITIAL_RETRY * 2^4`).
const UDP_MAX_BACKOFF_STEPS: usize = 4;

/// Per-packet wait after `contiguous_timeouts` unanswered sends:
/// 1.5s, 3s, 6s, 12s, then 24s for every later attempt.
///
/// Go waits 15s * 2^n, so one dropped datagram used up the whole 15s
/// announce budget with no retry. Starting at 1.5s re-sends three times
/// (at 1.5s, 4.5s and 10.5s) inside [`DEFAULT_TRACKER_ANNOUNCE_TIMEOUT`].
pub fn udp_timeout(contiguous_timeouts: usize) -> Duration {
    UDP_INITIAL_RETRY * (1u32 << contiguous_timeouts.min(UDP_MAX_BACKOFF_STEPS))
}

/// Replies waiting for a transaction id: the tracker address and where to
/// deliver the whole datagram.
type PendingMap = HashMap<i32, (SocketAddr, oneshot::Sender<Vec<u8>>)>;

/// Routes tracker replies to the request that is waiting for them.
///
/// Every UDP tracker client on a shared [`DatagramIo`] (the uTP socket's
/// non-uTP queue) used to call `recv_from` itself, so whichever client held
/// the queue took the next datagram and dropped it when the transaction id
/// was not its own: the real owner then timed out. One reader per IO now
/// hands each reply to its transaction.
struct UdpMux {
    io: Arc<dyn DatagramIo>,
    pending: Arc<Mutex<PendingMap>>,
    reader: tokio::task::JoinHandle<()>,
}

impl Drop for UdpMux {
    fn drop(&mut self) {
        self.reader.abort();
    }
}

/// One mux per live datagram IO, keyed by the IO's address.
static MUXES: Mutex<Vec<(usize, Weak<UdpMux>)>> = parking_lot::const_mutex(Vec::new());

fn io_key(io: &Arc<dyn DatagramIo>) -> usize {
    Arc::as_ptr(io) as *const () as usize
}

impl UdpMux {
    fn for_io(io: Arc<dyn DatagramIo>) -> Arc<Self> {
        let key = io_key(&io);
        let mut muxes = MUXES.lock();
        muxes.retain(|(_, w)| w.strong_count() > 0);
        if let Some(mux) = muxes
            .iter()
            .find(|(k, _)| *k == key)
            .and_then(|(_, w)| w.upgrade())
        {
            return mux;
        }
        let pending: Arc<Mutex<PendingMap>> = Arc::default();
        let reader = tokio::spawn(read_loop(Arc::clone(&io), Arc::clone(&pending)));
        let mux = Arc::new(Self {
            io,
            pending,
            reader,
        });
        muxes.push((key, Arc::downgrade(&mux)));
        mux
    }

    /// Reserve a transaction id no other request on this IO is using.
    fn register(self: &Arc<Self>, addr: SocketAddr) -> (Waiter, oneshot::Receiver<Vec<u8>>) {
        let (tx, rx) = oneshot::channel();
        let mut pending = self.pending.lock();
        let mut rng = rand::thread_rng();
        let tid = loop {
            let tid = rng.gen::<i32>();
            if let std::collections::hash_map::Entry::Vacant(e) = pending.entry(tid) {
                e.insert((addr, tx));
                break tid;
            }
        };
        (
            Waiter {
                mux: Arc::clone(self),
                tid,
            },
            rx,
        )
    }
}

/// Drops a transaction's registration when its request ends (or is cancelled).
struct Waiter {
    mux: Arc<UdpMux>,
    tid: i32,
}

impl Drop for Waiter {
    fn drop(&mut self) {
        self.mux.pending.lock().remove(&self.tid);
    }
}

fn same_endpoint(a: SocketAddr, b: SocketAddr) -> bool {
    a.port() == b.port() && a.ip().to_canonical() == b.ip().to_canonical()
}

async fn read_loop(io: Arc<dyn DatagramIo>, pending: Arc<Mutex<PendingMap>>) {
    let mut buf = vec![0u8; 2048];
    loop {
        let (n, from) = match io.recv_from(&mut buf).await {
            Ok(got) => got,
            Err(e) => {
                if matches!(
                    e.kind(),
                    std::io::ErrorKind::ConnectionAborted | std::io::ErrorKind::NotConnected
                ) {
                    // Socket closed: dropping the senders fails every waiter.
                    pending.lock().clear();
                    return;
                }
                // ICMP-induced errors and the like are per-datagram.
                tracing::debug!("udp tracker recv: {e}");
                tokio::time::sleep(Duration::from_millis(20)).await;
                continue;
            }
        };
        if n < 8 {
            continue;
        }
        let tid = i32::from_be_bytes(buf[4..8].try_into().unwrap());
        let mut map = pending.lock();
        let ours = map
            .get(&tid)
            .is_some_and(|(addr, _)| same_endpoint(*addr, from));
        if ours {
            if let Some((_, tx)) = map.remove(&tid) {
                let _ = tx.send(buf[..n].to_vec());
            }
        }
    }
}

#[derive(Clone, Default)]
pub struct UdpClientOpts {
    /// Override network: "udp", "udp4", "udp6".
    pub network: String,
    pub listen_packet: Option<ListenPacketHook>,
    /// Shared datagram IO (takes precedence over [`Self::listen_packet`]).
    pub datagram: Option<Arc<dyn DatagramIo>>,
    pub timeout: Option<Duration>,
}

struct ConnState {
    conn_id: u64,
    issued: Option<Instant>,
}

/// UDP tracker client bound to one host (possibly with BEP 41 path).
pub struct UdpClient {
    host: String,
    /// Request URI path+query for BEP 41 (e.g. `/announce?pass=x`).
    request_uri: String,
    mux: Arc<UdpMux>,
    remote: Mutex<Option<SocketAddr>>,
    state: Mutex<ConnState>,
    overall_timeout: Duration,
}

impl UdpClient {
    pub async fn new(host: &str, request_uri: &str, opts: UdpClientOpts) -> Result<Self> {
        let io: Arc<dyn DatagramIo> = if let Some(d) = opts.datagram {
            d
        } else if let Some(hook) = &opts.listen_packet {
            let sock = hook("udp", "0.0.0.0:0")
                .await
                .map_err(|e| TrackerError::Other(e.to_string()))?;
            Arc::new(StandaloneDatagram::new(Arc::new(sock)))
        } else {
            let network = if opts.network.is_empty() {
                "udp"
            } else {
                opts.network.as_str()
            };
            let bind = match network {
                "udp4" => "0.0.0.0:0",
                "udp6" => "[::]:0",
                _ => "0.0.0.0:0",
            };
            let sock = UdpSocket::bind(bind).await.map_err(TrackerError::Io)?;
            Arc::new(StandaloneDatagram::new(Arc::new(sock)))
        };
        Ok(Self {
            host: host.to_string(),
            request_uri: request_uri.to_string(),
            mux: UdpMux::for_io(io),
            remote: Mutex::new(None),
            state: Mutex::new(ConnState {
                conn_id: 0,
                issued: None,
            }),
            overall_timeout: opts.timeout.unwrap_or(DEFAULT_TRACKER_ANNOUNCE_TIMEOUT),
        })
    }

    async fn resolve(&self) -> Result<SocketAddr> {
        if let Some(addr) = *self.remote.lock() {
            return Ok(addr);
        }
        // `self.host` is already `host:port` (or `[v6]:port`) from the URL parser.
        let host = self.host.clone();
        let candidates: Vec<SocketAddr> = tokio::net::lookup_host(&host)
            .await
            .map_err(|e| TrackerError::Other(format!("resolve {host}: {e}")))?
            .collect();
        if candidates.is_empty() {
            return Err(TrackerError::Other(format!("no addresses for {host}")));
        }
        // Shared datagram IO is typically IPv4-only (the first dual-stack uTP
        // socket). Sending to an IPv6 AAAA result yields EAFNOSUPPORT (97).
        let local = self.mux.io.local_addr().map_err(TrackerError::Io)?;
        let addr = select_remote_for_local(local, &candidates).ok_or_else(|| {
            TrackerError::Other(format!(
                "no {} addresses for {host} (local {local})",
                if local.is_ipv6() { "IPv6" } else { "IPv4" }
            ))
        })?;
        *self.remote.lock() = Some(addr);
        Ok(addr)
    }

    fn should_reconnect(&self) -> bool {
        let st = self.state.lock();
        match st.issued {
            None => true,
            Some(t) => t.elapsed() >= Duration::from_secs(60),
        }
    }

    /// Forget the connection id so the next request connects again
    /// (a tracker that stopped answering may have dropped it).
    fn invalidate_connection(&self) {
        self.state.lock().issued = None;
    }

    async fn ensure_connected(&self) -> Result<u64> {
        if !self.should_reconnect() {
            return Ok(self.state.lock().conn_id);
        }
        let body = self
            .round_trip(|tid| {
                let mut req = Vec::with_capacity(16);
                req.extend_from_slice(&CONNECT_REQUEST_CONNECTION_ID.to_be_bytes());
                req.extend_from_slice(&ACTION_CONNECT.to_be_bytes());
                req.extend_from_slice(&tid.to_be_bytes());
                req
            })
            .await?;
        if body.len() < 8 {
            return Err(TrackerError::UdpProtocol("short connect response".into()));
        }
        let conn_id = u64::from_be_bytes(body[0..8].try_into().unwrap());
        let mut st = self.state.lock();
        st.conn_id = conn_id;
        st.issued = Some(Instant::now());
        Ok(conn_id)
    }

    /// Send one request and wait for its reply, re-sending the same datagram
    /// after each [`udp_timeout`] until `overall_timeout` runs out. The
    /// attempt count starts at 0 for every request. `build` receives the
    /// transaction id and returns the datagram.
    async fn round_trip(&self, build: impl FnOnce(i32) -> Vec<u8>) -> Result<Vec<u8>> {
        let addr = self.resolve().await?;
        let deadline = tokio::time::Instant::now() + self.overall_timeout;
        let (waiter, mut reply) = self.mux.register(addr);
        let packet = build(waiter.tid);
        let mut attempt = 0;

        loop {
            let left = deadline.saturating_duration_since(tokio::time::Instant::now());
            if left.is_zero() {
                return Err(TrackerError::Timeout);
            }
            self.mux
                .io
                .send_to(&packet, addr)
                .await
                .map_err(TrackerError::Io)?;

            match timeout(udp_timeout(attempt).min(left), &mut reply).await {
                Ok(Ok(resp)) => {
                    let action = i32::from_be_bytes(resp[0..4].try_into().unwrap());
                    if action == ACTION_ERROR {
                        let msg = String::from_utf8_lossy(&resp[8..]).into_owned();
                        return Err(TrackerError::UdpProtocol(msg));
                    }
                    return Ok(resp[8..].to_vec());
                }
                Ok(Err(_)) => {
                    return Err(TrackerError::Io(std::io::Error::new(
                        std::io::ErrorKind::ConnectionAborted,
                        "udp tracker socket closed",
                    )))
                }
                // No reply yet: send the same datagram again, waiting longer.
                Err(_) => attempt += 1,
            }
        }
    }

    pub async fn announce(
        &self,
        mut req: AnnounceRequest,
        opt: AnnounceOpt,
    ) -> Result<AnnounceResponse> {
        if req.ip_address == 0 {
            if let Some(IpAddr::V4(v4)) = opt.client_ip4 {
                req.ip_address = u32::from_be_bytes(v4.octets());
            }
        }
        let conn_id = self.ensure_connected().await?;
        let body = self
            .round_trip(|tid| {
                let mut packet = Vec::with_capacity(16 + 82 + 64);
                packet.extend_from_slice(&conn_id.to_be_bytes());
                packet.extend_from_slice(&ACTION_ANNOUNCE.to_be_bytes());
                packet.extend_from_slice(&tid.to_be_bytes());
                packet.extend_from_slice(&marshal_announce_request(&req));
                packet.extend_from_slice(&encode_bep41_options(&self.request_uri));
                packet
            })
            .await
            .inspect_err(|_| self.invalidate_connection())?;
        if body.len() < 12 {
            return Err(TrackerError::UdpProtocol("short announce response".into()));
        }
        let interval = i32::from_be_bytes(body[0..4].try_into().unwrap());
        let leechers = i32::from_be_bytes(body[4..8].try_into().unwrap());
        let seeders = i32::from_be_bytes(body[8..12].try_into().unwrap());
        let peers_bytes = &body[12..];

        let remote = self.resolve().await?;
        let peers = if remote.is_ipv6() {
            parse_compact_peers6(peers_bytes)?
        } else {
            parse_compact_peers4(peers_bytes)?
        };

        Ok(AnnounceResponse {
            interval,
            min_interval: None,
            leechers,
            seeders,
            peers,
            warning: None,
            tracker_id: None,
        })
    }

    pub async fn scrape(&self, info_hashes: &[[u8; 20]]) -> Result<ScrapeResponse> {
        let conn_id = self.ensure_connected().await?;
        let body = self
            .round_trip(|tid| {
                let mut packet = Vec::with_capacity(16 + 20 * info_hashes.len());
                packet.extend_from_slice(&conn_id.to_be_bytes());
                packet.extend_from_slice(&ACTION_SCRAPE.to_be_bytes());
                packet.extend_from_slice(&tid.to_be_bytes());
                for ih in info_hashes {
                    packet.extend_from_slice(ih);
                }
                packet
            })
            .await
            .inspect_err(|_| self.invalidate_connection())?;
        if body.len() % 12 != 0 {
            return Err(TrackerError::UdpProtocol("bad scrape body length".into()));
        }
        let mut out = Vec::with_capacity(body.len() / 12);
        for chunk in body.as_chunks::<12>().0 {
            out.push(ScrapeItem {
                complete: i32::from_be_bytes(chunk[0..4].try_into().unwrap()),
                downloaded: i32::from_be_bytes(chunk[4..8].try_into().unwrap()),
                incomplete: i32::from_be_bytes(chunk[8..12].try_into().unwrap()),
            });
        }
        Ok(out)
    }
}

fn marshal_announce_request(r: &AnnounceRequest) -> [u8; 82] {
    let mut buf = [0u8; 82];
    buf[0..20].copy_from_slice(&r.info_hash.0);
    buf[20..40].copy_from_slice(&r.peer_id);
    buf[40..48].copy_from_slice(&r.downloaded.to_be_bytes());
    buf[48..56].copy_from_slice(&r.left.to_be_bytes());
    buf[56..64].copy_from_slice(&r.uploaded.to_be_bytes());
    buf[64..68].copy_from_slice(&(r.event as i32).to_be_bytes());
    buf[68..72].copy_from_slice(&r.ip_address.to_be_bytes());
    buf[72..76].copy_from_slice(&r.key.to_be_bytes());
    buf[76..80].copy_from_slice(&r.num_want.to_be_bytes());
    buf[80..82].copy_from_slice(&r.port.to_be_bytes());
    buf
}

fn encode_bep41_options(request_uri: &str) -> Vec<u8> {
    let mut ret = Vec::new();
    let mut rest = request_uri.as_bytes();
    while !rest.is_empty() {
        let l = rest.len().min(255);
        ret.push(OPTION_TYPE_URL_DATA);
        ret.push(l as u8);
        ret.extend_from_slice(&rest[..l]);
        rest = &rest[l..];
    }
    ret
}

fn parse_compact_peers4(b: &[u8]) -> Result<Vec<Peer>> {
    if !b.len().is_multiple_of(6) {
        return Err(TrackerError::UdpProtocol(format!(
            "peers len {} not multiple of 6",
            b.len()
        )));
    }
    let mut out = Vec::with_capacity(b.len() / 6);
    for chunk in b.as_chunks::<6>().0 {
        let ip = std::net::Ipv4Addr::new(chunk[0], chunk[1], chunk[2], chunk[3]);
        let port = u16::from_be_bytes([chunk[4], chunk[5]]);
        out.push(Peer::new(SocketAddr::new(std::net::IpAddr::V4(ip), port)));
    }
    Ok(out)
}

fn parse_compact_peers6(b: &[u8]) -> Result<Vec<Peer>> {
    if !b.len().is_multiple_of(18) {
        return Err(TrackerError::UdpProtocol(format!(
            "peers6 len {} not multiple of 18",
            b.len()
        )));
    }
    let mut out = Vec::with_capacity(b.len() / 18);
    for chunk in b.as_chunks::<18>().0 {
        let mut o = [0u8; 16];
        o.copy_from_slice(&chunk[..16]);
        let ip = std::net::Ipv6Addr::from(o);
        let port = u16::from_be_bytes([chunk[16], chunk[17]]);
        out.push(Peer::new(SocketAddr::new(std::net::IpAddr::V6(ip), port)));
    }
    Ok(out)
}

use std::net::IpAddr;

/// Prefer a remote address whose family matches the local datagram socket.
///
/// A shared IPv4 uTP socket cannot send to an IPv6 tracker endpoint; picking
/// the first `lookup_host` result (often AAAA) caused mass "Address family
/// not supported" tracker failures and fewer dial candidates.
fn select_remote_for_local(local: SocketAddr, candidates: &[SocketAddr]) -> Option<SocketAddr> {
    let want_v6 = local.is_ipv6();
    candidates
        .iter()
        .copied()
        .find(|addr| addr.is_ipv6() == want_v6)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn timeout_backoff_retries_fast_then_caps() {
        assert_eq!(udp_timeout(0), Duration::from_millis(1500));
        assert_eq!(udp_timeout(1), Duration::from_secs(3));
        assert_eq!(udp_timeout(2), Duration::from_secs(6));
        assert_eq!(udp_timeout(3), Duration::from_secs(12));
        assert_eq!(udp_timeout(4), Duration::from_secs(24));
        assert_eq!(udp_timeout(9), Duration::from_secs(24));
        // Three re-sends fit inside one announce budget.
        let three_retries: Duration = (0..3).map(udp_timeout).sum();
        assert!(three_retries < DEFAULT_TRACKER_ANNOUNCE_TIMEOUT);
    }

    /// Fake BEP 15 tracker on 127.0.0.1. Ignores the first `drop_first`
    /// datagrams, then answers connect and announce (one peer: 1.2.3.4:6881).
    /// Returns its address and a counter of datagrams received.
    async fn spawn_udp_tracker(
        drop_first: usize,
    ) -> (SocketAddr, Arc<std::sync::atomic::AtomicUsize>) {
        use std::sync::atomic::{AtomicUsize, Ordering};
        let sock = UdpSocket::bind("127.0.0.1:0").await.unwrap();
        let addr = sock.local_addr().unwrap();
        let seen = Arc::new(AtomicUsize::new(0));
        let seen_t = Arc::clone(&seen);
        tokio::spawn(async move {
            let mut buf = [0u8; 2048];
            loop {
                let Ok((n, from)) = sock.recv_from(&mut buf).await else {
                    return;
                };
                if seen_t.fetch_add(1, Ordering::SeqCst) < drop_first || n < 16 {
                    continue;
                }
                let action = i32::from_be_bytes(buf[8..12].try_into().unwrap());
                let tid = &buf[12..16];
                let mut out = Vec::new();
                out.extend_from_slice(&action.to_be_bytes());
                out.extend_from_slice(tid);
                match action {
                    ACTION_CONNECT => out.extend_from_slice(&0x1122_3344_5566_7788u64.to_be_bytes()),
                    ACTION_ANNOUNCE => {
                        out.extend_from_slice(&1800i32.to_be_bytes());
                        out.extend_from_slice(&0i32.to_be_bytes());
                        out.extend_from_slice(&1i32.to_be_bytes());
                        out.extend_from_slice(&[1, 2, 3, 4, 0x1a, 0xe1]);
                    }
                    _ => continue,
                }
                let _ = sock.send_to(&out, from).await;
            }
        });
        (addr, seen)
    }

    #[tokio::test]
    async fn dropped_first_packet_is_resent_after_1500ms() {
        let (tracker, seen) = spawn_udp_tracker(1).await;
        let client = UdpClient::new(&tracker.to_string(), "/announce", UdpClientOpts::default())
            .await
            .unwrap();
        let started = tokio::time::Instant::now();
        let resp = client
            .announce(AnnounceRequest::default(), AnnounceOpt::default())
            .await
            .expect("announce must succeed after one re-send");
        let took = started.elapsed();
        assert_eq!(resp.peers.len(), 1);
        assert_eq!(resp.interval, 1800);
        // Dropped connect + re-sent connect + announce.
        assert_eq!(seen.load(std::sync::atomic::Ordering::SeqCst), 3);
        assert!(
            took >= Duration::from_millis(1400) && took < Duration::from_secs(4),
            "one dropped datagram should cost ~1.5s, not the 15s budget; took {took:?}"
        );
    }

    #[tokio::test]
    async fn clients_sharing_one_socket_each_get_their_own_replies() {
        let shared: Arc<dyn DatagramIo> = Arc::new(StandaloneDatagram::new(Arc::new(
            UdpSocket::bind("127.0.0.1:0").await.unwrap(),
        )));
        let mut clients = Vec::new();
        for _ in 0..4 {
            let (tracker, _) = spawn_udp_tracker(0).await;
            let opts = UdpClientOpts {
                datagram: Some(Arc::clone(&shared)),
                ..Default::default()
            };
            clients.push(UdpClient::new(&tracker.to_string(), "/announce", opts).await.unwrap());
        }
        let started = tokio::time::Instant::now();
        let results = futures::future::join_all(
            clients
                .iter()
                .map(|c| c.announce(AnnounceRequest::default(), AnnounceOpt::default())),
        )
        .await;
        for r in results {
            assert_eq!(r.expect("announce").peers.len(), 1);
        }
        // A stolen reply would cost at least one 1.5s re-send.
        assert!(
            started.elapsed() < Duration::from_millis(1000),
            "replies were lost between clients: {:?}",
            started.elapsed()
        );
    }

    #[test]
    fn ipv4_socket_skips_leading_ipv6_tracker_address() {
        let local: SocketAddr = "0.0.0.0:6881".parse().unwrap();
        let v6: SocketAddr = "[2001:db8::1]:6969".parse().unwrap();
        let v4: SocketAddr = "203.0.113.9:6969".parse().unwrap();
        assert_eq!(
            select_remote_for_local(local, &[v6, v4]),
            Some(v4),
            "AAAA-first DNS must not bind an IPv4 shared socket to IPv6"
        );
        assert_eq!(select_remote_for_local(local, &[v6]), None);
    }

    #[test]
    fn ipv6_socket_prefers_ipv6_tracker_address() {
        let local: SocketAddr = "[::]:6881".parse().unwrap();
        let v6: SocketAddr = "[2001:db8::1]:6969".parse().unwrap();
        let v4: SocketAddr = "203.0.113.9:6969".parse().unwrap();
        assert_eq!(select_remote_for_local(local, &[v4, v6]), Some(v6));
    }

    #[test]
    fn announce_request_wire_size() {
        let r = AnnounceRequest::default();
        assert_eq!(marshal_announce_request(&r).len(), 82);
    }

    #[test]
    fn bep41_chunks() {
        let long = "x".repeat(300);
        let enc = encode_bep41_options(&long);
        // two URLData options: 255 + 45
        assert_eq!(enc[0], OPTION_TYPE_URL_DATA);
        assert_eq!(enc[1], 255);
        assert_eq!(enc[2 + 255], OPTION_TYPE_URL_DATA);
        assert_eq!(enc[2 + 255 + 1], 45);
    }
}
