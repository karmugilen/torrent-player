//! Optional tracker-only DNS. System is the default. No silent fallback for a
//! selected custom resolver. Existing pooled connections and UDP tracker
//! addresses are retained; reopen the torrent/app to use a newly selected mode.
use std::collections::HashMap;
use std::io;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::LazyLock;
use std::time::{Duration, Instant};
use parking_lot::RwLock;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use url::Url;

const DNS_CACHE_TTL: Duration = Duration::from_secs(60);
const DNS_CACHE_MAX_ENTRIES: usize = 256;
const AAAA_GRACE: Duration = Duration::from_millis(200);

static DNS_CACHE: LazyLock<RwLock<HashMap<String, (Instant, Vec<IpAddr>)>>> =
    LazyLock::new(|| RwLock::new(HashMap::new()));
static CONFIG_GEN: AtomicU64 = AtomicU64::new(0);

#[derive(Clone)]
enum Resolver {
    System,
    Plain(SocketAddr),
    Https(reqwest::Client, Url),
}

struct Configuration {
    mode: String,
    custom: String,
    resolver: Resolver,
}

static CONFIG: LazyLock<RwLock<Configuration>> = LazyLock::new(|| {
    RwLock::new(Configuration {
        mode: "system".into(),
        custom: String::new(),
        resolver: Resolver::System,
    })
});

pub fn configuration() -> (String, String) {
    let c = CONFIG.read();
    (c.mode.clone(), c.custom.clone())
}

pub fn configure(mode: &str, custom: &str) -> Result<(), String> {
    let custom = custom.trim();
    if custom.len() > 1024 {
        return Err("DNS address too long".into());
    }
    let resolver = match mode {
        "system" => Resolver::System,
        "custom-dns" => {
            let addr = custom
                .parse::<SocketAddr>()
                .or_else(|_| custom.parse::<IpAddr>().map(|ip| SocketAddr::new(ip, 53)))
                .map_err(|_| "Enter a DNS server IP or IP:port")?;
            if addr.port() == 0 || addr.ip().is_unspecified() || addr.ip().is_multicast() {
                return Err("Invalid DNS server".into());
            }
            Resolver::Plain(addr)
        }
        "cloudflare" | "google" | "quad9" | "adguard" | "custom-doh" => {
            let (endpoint, bootstrap): (&str, Option<&str>) = match mode {
                "cloudflare" => ("https://cloudflare-dns.com/dns-query", Some("1.1.1.1:443")),
                "google" => ("https://dns.google/dns-query", Some("8.8.8.8:443")),
                "quad9" => ("https://dns.quad9.net/dns-query", Some("9.9.9.9:443")),
                "adguard" => ("https://dns.adguard-dns.com/dns-query", Some("94.140.14.14:443")),
                _ => (custom, None),
            };
            let url = Url::parse(endpoint).map_err(|_| "Invalid DoH URL")?;
            if url.scheme() != "https"
                || url.host_str().is_none()
                || !url.username().is_empty()
                || url.password().is_some()
                || url.fragment().is_some()
            {
                return Err(
                    "Use an HTTPS DNS-over-HTTPS endpoint without credentials or fragments".into(),
                );
            }
            crate::ensure_rustls_provider();
            let mut builder = reqwest::Client::builder()
                .use_rustls_tls()
                .timeout(Duration::from_secs(5))
                .redirect(reqwest::redirect::Policy::none());
            if let Some(ip) = bootstrap {
                builder = builder.resolve(url.host_str().unwrap(), ip.parse().unwrap());
            }
            Resolver::Https(
                builder
                    .build()
                    .map_err(|_| "Could not initialize HTTPS resolver")?,
                url,
            )
        }
        _ => return Err("Unknown DNS mode".into()),
    };
    *CONFIG.write() = Configuration {
        mode: mode.into(),
        custom: if mode.starts_with("custom-") {
            custom.into()
        } else {
            String::new()
        },
        resolver,
    };
    CONFIG_GEN.fetch_add(1, Ordering::SeqCst);
    DNS_CACHE.write().clear();
    Ok(())
}

fn invalid() -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, "Invalid DNS response")
}

fn missing() -> io::Error {
    io::Error::new(io::ErrorKind::NotFound, "Tracker hostname has no DNS address")
}

fn u16_at(b: &[u8], n: usize) -> io::Result<u16> {
    let bytes = b.get(n..n + 2).ok_or_else(invalid)?;
    Ok(u16::from_be_bytes([bytes[0], bytes[1]]))
}

fn query(host: &str, kind: u16, id: u16) -> io::Result<Vec<u8>> {
    let host = host.trim_end_matches('.');
    if host.is_empty() || host.len() > 253 || !host.is_ascii() {
        return Err(invalid());
    }
    let mut q = Vec::with_capacity(host.len() + 18);
    q.extend_from_slice(&id.to_be_bytes());
    q.extend_from_slice(&[1, 0, 0, 1, 0, 0, 0, 0, 0, 0]);
    for label in host.split('.') {
        if label.is_empty()
            || label.len() > 63
            || !label
                .bytes()
                .all(|c| c.is_ascii_alphanumeric() || c == b'-' || c == b'_')
        {
            return Err(invalid());
        }
        q.push(label.len() as u8);
        q.extend_from_slice(label.as_bytes());
    }
    q.push(0);
    q.extend_from_slice(&kind.to_be_bytes());
    q.extend_from_slice(&[0, 1]);
    Ok(q)
}

// Bounded DNS name decoding, including compressed owner/CNAME pointers.
fn name(b: &[u8], cursor: &mut usize) -> io::Result<String> {
    let mut p = *cursor;
    let mut jumped = false;
    let mut labels = Vec::new();
    let mut size = 0usize;
    for _ in 0..128 {
        let n = *b.get(p).ok_or_else(invalid)?;
        if n == 0 {
            if !jumped {
                *cursor = p + 1;
            }
            return Ok(labels.join("."));
        }
        if n & 0xc0 == 0xc0 {
            let ptr = (((n & 0x3f) as usize) << 8) | *b.get(p + 1).ok_or_else(invalid)? as usize;
            if ptr >= p {
                return Err(invalid());
            }
            if !jumped {
                *cursor = p + 2;
                jumped = true;
            }
            p = ptr;
            continue;
        }
        if n > 63 {
            return Err(invalid());
        }
        p += 1;
        let label = b.get(p..p + n as usize).ok_or_else(invalid)?;
        if !label.is_ascii() {
            return Err(invalid());
        }
        size += n as usize + 1;
        if size > 254 {
            return Err(invalid());
        }
        labels.push(String::from_utf8_lossy(label).to_ascii_lowercase());
        p += n as usize;
    }
    Err(invalid())
}

fn parse(b: &[u8], host: &str, kind: u16, id: u16) -> io::Result<Vec<IpAddr>> {
    if b.len() < 12 || u16_at(b, 0)? != id || u16_at(b, 4)? != 1 {
        return Err(invalid());
    }
    let flags = u16_at(b, 2)?;
    if flags & 0xfa00 != 0x8000 {
        return Err(invalid()); // response, standard opcode, not truncated
    }
    if flags & 0x000f != 0 {
        return Err(missing());
    }
    let mut p = 12;
    let expected = host.trim_end_matches('.').to_ascii_lowercase();
    if name(b, &mut p)? != expected || u16_at(b, p)? != kind || u16_at(b, p + 2)? != 1 {
        return Err(invalid());
    }
    p += 4;
    let mut aliases = Vec::new();
    let mut ips = Vec::new();
    for _ in 0..u16_at(b, 6)?.min(512) {
        let owner = name(b, &mut p)?;
        let typ = u16_at(b, p)?;
        let class = u16_at(b, p + 2)?;
        let len = u16_at(b, p + 8)? as usize;
        p += 10;
        let data = b.get(p..p + len).ok_or_else(invalid)?;
        if class == 1 {
            match (typ, len) {
                (5, _) => {
                    let mut cp = p;
                    let target = name(b, &mut cp)?;
                    if cp != p + len {
                        return Err(invalid());
                    }
                    aliases.push((owner, target));
                }
                (1, 4) if kind == 1 => ips.push((
                    owner,
                    IpAddr::V4(Ipv4Addr::new(data[0], data[1], data[2], data[3])),
                )),
                (28, 16) if kind == 28 => {
                    let octets: [u8; 16] = data.try_into().map_err(|_| invalid())?;
                    ips.push((owner, IpAddr::V6(Ipv6Addr::from(octets))));
                }
                _ => {}
            }
        }
        p += len;
    }
    let mut accepted = vec![expected];
    for _ in 0..8 {
        let Some(target) = aliases
            .iter()
            .find(|(a, _)| Some(a) == accepted.last())
            .map(|(_, b)| b.clone())
        else {
            break;
        };
        if accepted.contains(&target) {
            break;
        }
        accepted.push(target);
    }
    Ok(ips
        .into_iter()
        .filter_map(|(owner, ip)| accepted.contains(&owner).then_some(ip))
        .collect())
}

async fn plain_request(addr: SocketAddr, q: &[u8]) -> io::Result<Vec<u8>> {
    let bind = if addr.is_ipv4() {
        "0.0.0.0:0"
    } else {
        "[::]:0"
    };
    let sock = tokio::net::UdpSocket::bind(bind).await?;
    sock.connect(addr).await?;
    sock.send(q).await?;
    let mut buf = vec![0; 65535];
    let len = sock.recv(&mut buf).await?;
    buf.truncate(len);
    if u16_at(&buf, 0)? != u16_at(q, 0)? {
        return Err(invalid());
    }
    if u16_at(&buf, 2)? & 0x0200 != 0 {
        let mut tcp = tokio::net::TcpStream::connect(addr).await?;
        tcp.write_all(&(q.len() as u16).to_be_bytes()).await?;
        tcp.write_all(q).await?;
        let len = tcp.read_u16().await? as usize;
        buf.resize(len, 0);
        tcp.read_exact(&mut buf).await?;
    }
    Ok(buf)
}

async fn lookup_kind(resolver: Resolver, host: &str, kind: u16) -> io::Result<Vec<IpAddr>> {
    let id = if matches!(&resolver, Resolver::Https(..)) {
        0
    } else {
        rand::random::<u16>()
    };
    let q = query(host, kind, id)?;
    let response = match resolver {
        Resolver::Plain(addr) => tokio::time::timeout(Duration::from_secs(5), plain_request(addr, &q))
            .await
            .map_err(|_| io::Error::new(io::ErrorKind::TimedOut, "DNS timeout"))??,
        Resolver::Https(client, endpoint) => {
            let mut res = client
                .post(endpoint)
                .header("Accept", "application/dns-message")
                .header("Content-Type", "application/dns-message")
                .body(q)
                .send()
                .await
                .map_err(|_| io::Error::other("DoH connection failed"))?;
            if !res.status().is_success() {
                return Err(io::Error::other("DoH server returned an error"));
            }
            let mut bytes = Vec::new();
            while let Some(chunk) = res.chunk().await.map_err(|_| invalid())? {
                if bytes.len() + chunk.len() > 65535 {
                    return Err(invalid());
                }
                bytes.extend_from_slice(&chunk);
            }
            bytes
        }
        Resolver::System => return Err(invalid()),
    };
    parse(&response, host, kind, id)
}

pub async fn resolve_host(host: &str, port: u16) -> io::Result<Vec<SocketAddr>> {
    if let Ok(ip) = host.trim_matches(['[', ']']).parse::<IpAddr>() {
        return Ok(vec![SocketAddr::new(ip, port)]);
    }
    let config_gen = CONFIG_GEN.load(Ordering::SeqCst);
    let resolver = CONFIG.read().resolver.clone();
    if matches!(&resolver, Resolver::System) || host.eq_ignore_ascii_case("localhost") {
        return Ok(tokio::net::lookup_host((host, port)).await?.collect());
    }
    let key = host.trim_end_matches('.').to_ascii_lowercase();
    let now = Instant::now();
    if let Some((expires, ips)) = DNS_CACHE.read().get(&key) {
        if *expires > now && !ips.is_empty() {
            return Ok(ips.iter().map(|&ip| SocketAddr::new(ip, port)).collect());
        }
    }

    let a_fut = lookup_kind(resolver.clone(), host, 1);
    let aaaa_fut = lookup_kind(resolver, host, 28);
    tokio::pin!(a_fut);
    tokio::pin!(aaaa_fut);

    let (a_ips, aaaa_ips) = tokio::select! {
        a_res = &mut a_fut => {
            let a = a_res.unwrap_or_default();
            let aaaa = if !a.is_empty() {
                tokio::time::timeout(AAAA_GRACE, &mut aaaa_fut)
                    .await
                    .ok()
                    .and_then(|r| r.ok())
                    .unwrap_or_default()
            } else {
                (&mut aaaa_fut).await.unwrap_or_default()
            };
            (a, aaaa)
        }
        aaaa_res = &mut aaaa_fut => {
            let aaaa = aaaa_res.unwrap_or_default();
            let a = if !aaaa.is_empty() {
                tokio::time::timeout(AAAA_GRACE, &mut a_fut)
                    .await
                    .ok()
                    .and_then(|r| r.ok())
                    .unwrap_or_default()
            } else {
                (&mut a_fut).await.unwrap_or_default()
            };
            (a, aaaa)
        }
    };

    let mut addrs = a_ips;
    addrs.extend(aaaa_ips);
    if addrs.is_empty() {
        return Err(missing());
    }
    if CONFIG_GEN.load(Ordering::SeqCst) == config_gen {
        let mut cache = DNS_CACHE.write();
        if CONFIG_GEN.load(Ordering::SeqCst) == config_gen {
            if cache.len() >= DNS_CACHE_MAX_ENTRIES {
                let now = Instant::now();
                cache.retain(|_, (exp, _)| *exp > now);
                if cache.len() >= DNS_CACHE_MAX_ENTRIES {
                    cache.clear();
                }
            }
            cache.insert(key, (Instant::now() + DNS_CACHE_TTL, addrs.clone()));
        }
    }
    Ok(addrs
        .into_iter()
        .map(|ip| SocketAddr::new(ip, port))
        .collect())
}

pub async fn resolve_tracker_endpoint(endpoint: &str) -> io::Result<Vec<SocketAddr>> {
    if let Ok(addr) = endpoint.parse::<SocketAddr>() {
        return Ok(vec![addr]);
    }
    if matches!(&CONFIG.read().resolver, Resolver::System) {
        return Ok(tokio::net::lookup_host(endpoint).await?.collect());
    }
    let (host, port) = endpoint.rsplit_once(':').ok_or_else(invalid)?;
    resolve_host(host.trim_matches(['[', ']']), port.parse().map_err(|_| invalid())?).await
}

pub struct TrackerResolver;

impl reqwest::dns::Resolve for TrackerResolver {
    fn resolve(&self, name: reqwest::dns::Name) -> reqwest::dns::Resolving {
        let host = name.as_str().to_owned();
        Box::pin(async move {
            let addresses = resolve_host(&host, 0).await?;
            Ok(Box::new(addresses.into_iter()) as reqwest::dns::Addrs)
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_matching_address_and_rejects_unrelated_or_truncated() {
        let mut b = query("example.org", 1, 123).unwrap();
        b[2] = 0x81;
        b[3] = 0x80;
        b[7] = 1;
        b.extend_from_slice(&[0xc0, 0x0c, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 192, 0, 2, 1]);
        assert_eq!(
            parse(&b, "example.org", 1, 123).unwrap(),
            vec![IpAddr::V4(Ipv4Addr::new(192, 0, 2, 1))]
        );
        assert!(parse(&b, "other.org", 1, 123).is_err());
        b[2] |= 2;
        assert!(parse(&b, "example.org", 1, 123).is_err());
    }
}
