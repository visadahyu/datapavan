//! Whether Android's filter for the apps inside a VPN holds the network part itself (ADR 0034, amended on 2026-12-23).
//!
//! Android lets the apps inside a VPN receive nothing but what comes in by the tunnel's interface, and leaves the VPN's own
//! app out. Told of that app's own install while its tunnel is up, it puts the app under the filter too (issue 441315112,
//! Android 10 to 16): everything the network part sends leaves, and no answer reaches it, until the phone restarts. From the
//! outside that looks like any network without an answer. This asks the phone alone:
//!
//! - **a datagram that leaves no phone** goes to the all-hosts group on the network beneath, with a time to live of 0. The
//!   kernel hands a copy back to the group's members on the phone, by the network's own interface, and frees the datagram
//!   before it reaches the device (`ip_mc_output`: "Multicasts with ttl 0 must not go beyond the host"; `ip6_finish_output2`
//!   likewise, for the interface-local group `ff01::1`, whose scope is the interface; read in Linux 4.9 and 6.12);
//! - **the copy comes back to this socket,** or the filter drops it there, by its interface alone, since it knows no
//!   exception for multicast (`bpf_owner_match`, read in Android 10, 13, 14 and 16). A drop by a filter raises the socket's
//!   own count of drops (`udp_queue_rcv_skb`);
//! - **a second datagram by the loopback,** which the filter always lets through, brings that count along (`SO_RXQ_OVFL`),
//!   and shows that the socket works. An app that Android keeps off the network for another reason, as in Doze, gets neither.
//!
//! So it needs no server, no answer and no working network, only an interface with an address: Wi-Fi that keeps its clients
//! apart, or that has no internet, says the same.

use nix::poll::{PollFd, PollFlags, PollTimeout, poll};
use nix::sys::socket::{
    ControlMessageOwned, MsgFlags, SockaddrStorage, recvmsg, setsockopt, sockopt,
};
use socket2::{SockAddr, SockRef};
use std::io::{self, IoSliceMut};
use std::net::{Ipv4Addr, Ipv6Addr, SocketAddr};
use std::os::fd::AsFd;
use std::time::{Duration, Instant};

/// What each datagram of the test begins with: `lab/handover` looks for it in what left the virtual phone.
pub const MARK: &[u8; 20] = b"datapavan own filter";
/// How many datagrams are sent to the group. All of them must be counted as dropped before the filter is named.
const SENT: u32 = 3;
/// The copies come back on another processor's turn, maybe later than what is sent after them by the loopback.
const SETTLE: Duration = Duration::from_millis(50);
/// How long the loopback's datagram is waited for.
const WAIT: Duration = Duration::from_millis(500);
const RANDOM: usize = 8;
const SIZE: usize = MARK.len() + RANDOM + 1;

/// What came of one asking.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
struct Seen {
    /// The copies that came back by the network's interface.
    came: u32,
    /// Whether the loopback's datagram came.
    control: bool,
    /// The socket's count of drops, as the loopback's datagram brought it.
    dropped: u32,
}

/// `Some(true)` where the filter holds the network part, `Some(false)` where it does not, `None` where this cannot say.
///
/// `socket` is a new UDP socket, IPv4 where `v4`, bound to the network beneath and to no address yet; `interface` is that
/// network's interface, which IPv6 needs. It takes half a second at the most, and leaves the socket of no further use.
#[must_use]
pub fn holds(socket: &impl AsFd, v4: bool, interface: u32) -> Option<bool> {
    ask(socket, v4, interface).ok().and_then(judge)
}

/// One wrong "yes" costs the user a restart for nothing, and a wrong "no" leaves them as they were: so only every datagram
/// missing and counted as dropped, on a socket that works, is a yes.
fn judge(seen: Seen) -> Option<bool> {
    if !seen.control {
        return None;
    }
    if seen.came > 0 {
        return Some(false);
    }
    (seen.dropped >= SENT).then_some(true)
}

fn ask(socket: &impl AsFd, v4: bool, interface: u32) -> io::Result<Seen> {
    let of = SockRef::from(socket);
    let (any, group, back): (SocketAddr, SocketAddr, SocketAddr) = if v4 {
        of.set_multicast_ttl_v4(0)?;
        of.set_multicast_loop_v4(true)?;
        (
            (Ipv4Addr::UNSPECIFIED, 0).into(),
            (Ipv4Addr::new(224, 0, 0, 1), 0).into(),
            (Ipv4Addr::LOCALHOST, 0).into(),
        )
    } else {
        of.set_only_v6(true)?;
        of.set_multicast_hops_v6(0)?;
        of.set_multicast_loop_v6(true)?;
        of.set_multicast_if_v6(interface)?;
        (
            (Ipv6Addr::UNSPECIFIED, 0).into(),
            (Ipv6Addr::new(0xff01, 0, 0, 0, 0, 0, 0, 1), 0).into(),
            (Ipv6Addr::LOCALHOST, 0).into(),
        )
    };
    of.bind(&SockAddr::from(any))?;
    setsockopt(socket, sockopt::RxqOvfl, &1)?;
    let port = of
        .local_addr()?
        .as_socket()
        .map(|bound| bound.port())
        .ok_or(io::ErrorKind::AddrNotAvailable)?;
    let to = |mut address: SocketAddr| {
        address.set_port(port);
        SockAddr::from(address)
    };

    // Drawn anew each time, so that a datagram of anyone else's at this port is not taken for one of these.
    let mut datagram = [0; SIZE];
    datagram[..MARK.len()].copy_from_slice(MARK);
    getrandom::fill(&mut datagram[MARK.len()..SIZE - 1]).map_err(|_| io::ErrorKind::Other)?;
    for _ in 0..SENT {
        of.send_to(&datagram, &to(group))?;
    }
    std::thread::sleep(SETTLE);
    let mut control = datagram;
    control[SIZE - 1] = 1;
    of.send_to(&control, &to(back))?;

    let mut seen = Seen::default();
    let until = Instant::now() + WAIT;
    while let Some(left) = until.checked_duration_since(Instant::now()) {
        let Some((got, dropped)) = next(socket, left)? else {
            break;
        };
        seen.dropped = seen.dropped.max(dropped);
        if got == datagram {
            seen.came += 1;
        } else if got == control {
            seen.control = true;
            break;
        }
    }
    Ok(seen)
}

/// The next datagram within `left`, and the count of drops it brings; `None` where none comes. One of another size is
/// returned as nothing of the test's.
fn next(socket: &impl AsFd, left: Duration) -> io::Result<Option<([u8; SIZE], u32)>> {
    let mut ready = [PollFd::new(socket.as_fd(), PollFlags::POLLIN)];
    let wait =
        PollTimeout::try_from(left.max(Duration::from_millis(1))).unwrap_or(PollTimeout::MAX);
    if poll(&mut ready, wait)? == 0 {
        return Ok(None);
    }
    // One byte more than the test's, so that a longer one is not taken for one of them.
    let mut buffer = [0; SIZE + 1];
    let mut control = nix::cmsg_space!(u32);
    let (length, dropped) = {
        let mut into = [IoSliceMut::new(&mut buffer)];
        let message = recvmsg::<SockaddrStorage>(
            std::os::fd::AsRawFd::as_raw_fd(&socket.as_fd()),
            &mut into,
            Some(&mut control),
            MsgFlags::MSG_DONTWAIT,
        )?;
        let dropped = message
            .cmsgs()?
            .find_map(|one| match one {
                ControlMessageOwned::RxqOvfl(count) => Some(count),
                _ => None,
            })
            // The kernel says nothing while it is 0.
            .unwrap_or(0);
        (message.bytes, dropped)
    };
    let mut got = [0; SIZE];
    if length == SIZE {
        got.copy_from_slice(&buffer[..SIZE]);
    }
    Ok(Some((got, dropped)))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_every_datagram_counted_as_dropped_names_the_filter() {
        let seen = |came, control, dropped| {
            judge(Seen {
                came,
                control,
                dropped,
            })
        };
        assert_eq!(seen(0, true, SENT), Some(true));
        assert_eq!(
            seen(0, true, SENT + 1),
            Some(true),
            "a stranger's was dropped too"
        );
        assert_eq!(seen(SENT, true, 0), Some(false));
        assert_eq!(
            seen(1, true, SENT - 1),
            Some(false),
            "one that came is enough"
        );
        assert_eq!(
            seen(0, true, SENT - 1),
            None,
            "one is missing with no word of why"
        );
        assert_eq!(
            seen(0, true, 0),
            None,
            "missing, not dropped: as a phone whose firewall takes multicast"
        );
        assert_eq!(
            seen(0, false, SENT),
            None,
            "nor does the loopback's come: another reason, as Doze"
        );
        assert_eq!(seen(SENT, false, 0), None);
    }
}
