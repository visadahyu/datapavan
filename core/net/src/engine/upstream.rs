//! The engine's own connections to where the apps' traffic goes: the target of a destination, the
//! owner lookup and the protection that keep them out of the tunnel. W6 and W7 extend this, to go
//! through a tool's proxy or a `WireGuard` upstream.

use super::tunnels::ASK_BOUND;
use super::{Shared, lock};
use crate::packet;
use std::io;
use std::net::SocketAddr;
use std::os::fd::{AsFd, AsRawFd, BorrowedFd};
use std::sync::Arc;
use std::time::Instant;
use tokio::net::{TcpSocket, TcpStream, UdpSocket};

impl Shared {
    /// Where a flow to `destination` really goes: the network's DNS server for the tunnel's own DNS
    /// address, else the destination itself.
    pub(super) fn target(&self, destination: SocketAddr) -> Option<SocketAddr> {
        if self.is_tunnel_dns(destination.ip()) {
            return lock(&self.upstream_dns).map(|dns| SocketAddr::new(dns, destination.port()));
        }
        Some(destination)
    }

    /// Whether a flow to `destination` is to Android 17's local network while the rule holds (W9, the threat model's
    /// fixes, M1; [`crate::local::android_local`]): one load where it does not, as below Android 17.
    pub(super) fn to_local_network(&self, destination: SocketAddr) -> bool {
        if !self.local_rule.load(std::sync::atomic::Ordering::Acquire) {
            return false;
        }
        let proxies = lock(&self.proxies);
        let setting = proxies.setting();
        setting.local_rule
            && crate::local::android_local(&setting.on_link, destination, &setting.local_dns)
    }
}

/// Whether Android 17's local-network rule refuses the flow of the app `uid` to `destination`, which goes out through
/// the engine's own socket (W9, the threat model's fixes, M1; ADR 0034, point 5): only to the local network while the
/// rule holds, and then unless the network part says, within [`ASK_BOUND`], that the app holds `ACCESS_LOCAL_NETWORK`
/// itself; an app Android did not name, or no answer, is refused. Counted, and the flow goes on as refused: a TCP
/// connection gets a reset and a UDP datagram an ICMP "unreachable", which tell the app at once where Android itself
/// lets a TCP connect time out and fails a UDP send with `EPERM`. Asked off the event loop.
pub(super) async fn local_refused(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    destination: SocketAddr,
) -> bool {
    if !shared.to_local_network(destination) {
        return false;
    }
    let allowed = match uid {
        None => false,
        Some(uid) => {
            let platform = Arc::clone(&shared.platform);
            let asked = super::on_pool(move || platform.local_allowed(uid));
            matches!(
                tokio::time::timeout(ASK_BOUND, asked).await,
                Ok(Some(Some(true)))
            )
        }
    };
    if !allowed {
        super::Counters::add(&shared.counters.beneath.local_refused, 1);
    }
    !allowed
}

/// Asks Android whose a flow is, off the event loop: the answer comes over Binder. An app the network part did not name
/// when it last handed its routes over is asked of the network part too, before the flow's route is decided
/// ([`where_to`]); never for a lookup Android names no app for, which the engine decides itself (ADR 0058, decision 1),
/// and for which the network part, finding no package, could say nothing.
pub(super) async fn owner(
    shared: &Arc<Shared>,
    protocol: u8,
    local: SocketAddr,
    remote: SocketAddr,
) -> Option<u32> {
    let mut again = super::cut::FIRST_NAME_TRIES;
    let uid = loop {
        let platform = Arc::clone(&shared.platform);
        let uid = super::on_pool(move || platform.owner(protocol, local, remote))
            .await
            .flatten();
        if again == 0 || !shared.asks_again(uid) {
            break uid;
        }
        again -= 1;
        tokio::time::sleep(super::cut::FIRST_NAME_PAUSE).await;
    };
    if let Some(uid) = uid
        && !shared.is_unnamed(Some(uid), protocol, remote)
    {
        where_to(shared, uid).await;
    }
    // An app that its time in use alone lets through is asked about here, before its way is chosen (ADR 0067, decision 3).
    if uid.is_some() && shared.asks_first() {
        shared.passes(uid).await;
    }
    uid
}

/// Asks the network part where the app `uid` goes, when the network part did not name it at its last hand-over and has
/// not answered yet (the maintainer, 2026-11-20): on a thread of its own, never the event loop's, while the flow that
/// asked waits, at most [`ASK_BOUND`]; past it the flow is refused ([`Shared::app_route`]), and an answer that comes
/// later serves the app's next flows. The answer is kept by UID until the network part's next hand-over names the app.
async fn where_to(shared: &Arc<Shared>, uid: u32) {
    if !shared.tunnels.must_ask(uid, Instant::now()) {
        return;
    }
    let platform = Arc::clone(&shared.platform);
    let keeper = Arc::clone(shared);
    let asked = super::spawn_task(async move {
        let answer = super::on_pool(move || platform.route_of_app(uid))
            .await
            .flatten();
        keeper.tunnels.answered(uid, answer, Instant::now());
    });
    if tokio::time::timeout(ASK_BOUND, asked).await.is_err() {
        shared.tunnels.answered(uid, None, Instant::now());
    }
}

/// Protects a socket of the engine's own, off the event loop: the answer comes over Binder. The
/// blocking task gets a duplicate of the descriptor, which it owns: a caller that gives up waiting (a
/// timeout around it) and drops its socket must not leave a bare number that the kernel could hand to
/// another socket before Kotlin protects it. Protecting the duplicate protects the socket itself.
pub(super) async fn protect(shared: &Arc<Shared>, fd: BorrowedFd<'_>) -> io::Result<()> {
    let platform = Arc::clone(&shared.platform);
    let owned = fd.try_clone_to_owned()?;
    if super::on_pool(move || platform.protect(owned.as_raw_fd()))
        .await
        .unwrap_or(false)
    {
        Ok(())
    } else {
        Err(io::Error::other("protect() refused"))
    }
}

/// Protects a socket to the network beneath's own proxy and binds it to that network, whose handle is `network`
/// (the proxy record's unit S2; [`super::Platform::protect_on`]): refused once the network beneath is another, so that
/// nothing reaches whatever holds the old proxy's address there. Through a duplicate, as [`protect`]; a function of its
/// own, so that `protect`'s callers keep their code.
pub(super) async fn protect_on(
    shared: &Arc<Shared>,
    fd: BorrowedFd<'_>,
    network: i64,
) -> io::Result<()> {
    let platform = Arc::clone(&shared.platform);
    let owned = fd.try_clone_to_owned()?;
    if super::on_pool(move || platform.protect_on(owned.as_raw_fd(), network))
        .await
        .unwrap_or(false)
    {
        Ok(())
    } else {
        Err(io::Error::other("protect_on() refused"))
    }
}

/// Protects a direct socket of the app `uid`, off the event loop, as [`protect`]; and binds it to the network the app is
/// judged for here, where the user cut the app on another kind of network ([`Shared::cut_network`]): refused once the
/// network beneath is another, as [`protect_on`] is, so that Android's change to it in between does not carry the flow over.
/// Gives the handle of that network, 0 for a socket that is not bound.
pub(super) async fn protect_app(
    shared: &Arc<Shared>,
    fd: BorrowedFd<'_>,
    uid: Option<u32>,
) -> io::Result<i64> {
    let network = shared.cut_network(uid)?;
    match network {
        0 => protect(shared, fd).await?,
        network => protect_on(shared, fd, network).await?,
    }
    Ok(network)
}

/// A direct connection of the app `uid` to `target`; `None` too while Android is still asked whose it is, which no
/// connection is dialled beside while any app is cut ([`Shared::asks_first`]).
pub(super) async fn connect_tcp(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    target: SocketAddr,
) -> io::Result<TcpStream> {
    let socket = if target.is_ipv4() {
        TcpSocket::new_v4()?
    } else {
        TcpSocket::new_v6()?
    };
    protect_app(shared, socket.as_fd(), uid).await?;
    // Android's stack answers the app's own keepalives inside the phone, so through the network part an app cannot
    // tell that the server is gone: the kernel's keepalive on the upstream socket does (after about two
    // hours and eleven minutes by Linux's defaults, beyond RFC 5382's two hours and four), and the relay
    // ends both sides.
    socket.set_keepalive(true)?;
    match tokio::time::timeout(shared.limits.connect_timeout, socket.connect(target)).await {
        Ok(connected) => connected,
        Err(_) => Err(io::ErrorKind::TimedOut.into()),
    }
}

pub(super) async fn connect_udp(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    target: SocketAddr,
) -> io::Result<UdpSocket> {
    let socket = UdpSocket::bind(packet::unspecified_like(&target)).await?;
    protect_app(shared, socket.as_fd(), uid).await?;
    socket.connect(target).await?;
    Ok(socket)
}

#[cfg(test)]
mod tests {
    use super::super::tests::shared_with;
    use super::super::{Platform, ProxySetting};
    use super::*;
    use crate::local::{OnLink, Transport};
    use std::net::IpAddr;
    use std::os::fd::RawFd;
    use std::sync::atomic::{AtomicUsize, Ordering};

    /// Android's answer for each app's grant, and how often it was asked.
    struct Grants {
        allowed: Option<bool>,
        asked: AtomicUsize,
    }

    impl Platform for Grants {
        fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
            None
        }

        fn protect(&self, _: RawFd) -> bool {
            true
        }

        fn log(&self, _: &[u8]) {}

        fn local_allowed(&self, _: u32) -> Option<bool> {
            self.asked.fetch_add(1, Ordering::SeqCst);
            self.allowed
        }
    }

    fn engine(allowed: Option<bool>, rule: bool) -> (Arc<Shared>, Arc<Grants>) {
        let grants = Arc::new(Grants {
            allowed,
            asked: AtomicUsize::new(0),
        });
        let shared = Arc::new(shared_with(Arc::clone(&grants) as Arc<dyn Platform>));
        shared.apply_proxies(ProxySetting {
            on_link: OnLink::new([(IpAddr::from([10, 0, 2, 0]), 24)], Transport::Wifi),
            local_rule: rule,
            local_dns: vec![IpAddr::from([10, 0, 2, 3])],
            ..ProxySetting::default()
        });
        (shared, grants)
    }

    fn refusals(shared: &Shared) -> u64 {
        shared.counters.snapshot()[super::super::TOOL_PORT_STRANGER + 2]
    }

    const APP: Option<u32> = Some(10_500);

    /// M1 (W9, the threat model's fixes; ADR 0034, point 5): on Android 17, a flow to the local network leaves through
    /// the engine's socket only for an app that holds the grant itself; one without it, one Android did not name, and
    /// one whose answer did not come are refused and counted. Elsewhere nothing is asked.
    #[tokio::test]
    async fn the_local_network_only_for_an_app_with_its_own_grant() {
        let printer = SocketAddr::from(([10, 0, 2, 2], 631));
        let (shared, grants) = engine(Some(false), true);
        assert!(
            local_refused(&shared, APP, printer).await,
            "an app without the grant"
        );
        assert!(
            local_refused(&shared, None, printer).await,
            "an app Android did not name"
        );
        assert!(
            local_refused(&shared, APP, SocketAddr::from(([224, 0, 0, 251], 5353))).await,
            "multicast"
        );
        assert!(
            !local_refused(&shared, APP, SocketAddr::from(([10, 0, 2, 3], 53))).await,
            "the network's DNS at 53"
        );
        assert!(
            !local_refused(&shared, APP, SocketAddr::from(([192, 168, 77, 1], 9))).await,
            "another private subnet"
        );
        assert_eq!(refusals(&shared), 3);
        assert_eq!(
            grants.asked.load(Ordering::SeqCst),
            2,
            "asked only for a named app's local flows"
        );
        let (shared, _) = engine(Some(true), true);
        assert!(
            !local_refused(&shared, APP, printer).await,
            "an app with the grant"
        );
        let (shared, _) = engine(None, true);
        assert!(
            local_refused(&shared, APP, printer).await,
            "no answer is a refusal"
        );
        let (shared, grants) = engine(Some(false), false);
        assert!(
            !local_refused(&shared, APP, printer).await,
            "below Android 17, or under a proxy of Android's setting"
        );
        assert_eq!(grants.asked.load(Ordering::SeqCst), 0);
        assert_eq!(refusals(&shared), 0);
    }
}
