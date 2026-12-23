// SPDX-License-Identifier: Apache-2.0
//! The way a test's sockets leave the phone.

use std::io;
use std::net::{Ipv4Addr, Ipv6Addr, SocketAddr};

use socket2::{Domain, Protocol, SockAddr, Socket, Type};

/// What the caller does to each socket before it is used: on a phone, keeps it out of any VPN and binds it to the
/// network being tested. A socket it refuses sends nothing.
pub trait Path: Sync {
    /// Prepares one socket.
    ///
    /// # Errors
    /// When the socket cannot be kept to the network: the test is then not run.
    fn prepare(&self, socket: &Socket) -> io::Result<()>;

    /// All bytes this app has put on the network and taken from it so far, as the system counts them: with headers and
    /// with what it sent again, which no socket tells (on Android, `TrafficStats.getUidTxBytes` and `getUidRxBytes`).
    /// The caps are held by the larger of this count and the run's own. `None`: not known.
    fn crossed(&self) -> Option<u64> {
        None
    }
}

/// Why a try could not begin, for a reason that is this phone's and not the network's.
#[derive(Debug)]
pub enum NotKept {
    /// The socket could not be made, bound or kept to the network.
    Socket(io::Error),
    /// The phone itself has no route to the address: no IPv6 on this network, for one.
    NoWay,
}

impl From<io::Error> for NotKept {
    fn from(error: io::Error) -> Self {
        Self::Socket(error)
    }
}

/// The machine's own way: nothing is done to a socket. In the lab, where the namespace is the network.
#[derive(Clone, Copy, Debug)]
pub struct Direct;

impl Path for Direct {
    fn prepare(&self, _: &Socket) -> io::Result<()> {
        Ok(())
    }

    /// Every interface but the loopback, which in the lab is the client's one link.
    fn crossed(&self) -> Option<u64> {
        let table = std::fs::read_to_string("/proc/net/dev").ok()?;
        let mut bytes = 0;
        for line in table.lines().skip(2) {
            let (name, counts) = line.split_once(':')?;
            if name.trim() != "lo" {
                let counts: Vec<u64> = counts
                    .split_whitespace()
                    .filter_map(|count| count.parse().ok())
                    .collect();
                bytes += counts.first()? + counts.get(8)?;
            }
        }
        Some(bytes)
    }
}

/// A prepared socket for `remote`, not yet connected, and the port it goes out from.
///
/// # Errors
/// When this phone cannot make it, or has no route: nothing was sent.
pub fn socket(
    path: &dyn Path,
    remote: SocketAddr,
    kind: Type,
    protocol: Option<Protocol>,
) -> Result<(Socket, u16), NotKept> {
    // Connecting a UDP socket sends nothing: it fails only where the phone has no route itself.
    let way = Socket::new(Domain::for_address(remote), Type::DGRAM, None)?;
    path.prepare(&way)?;
    let mut towards = remote;
    towards.set_port(remote.port().max(1));
    if let Err(error) = way.connect(&towards.into()) {
        return Err(match error.kind() {
            io::ErrorKind::NetworkUnreachable | io::ErrorKind::HostUnreachable => NotKept::NoWay,
            _ => NotKept::Socket(error),
        });
    }
    let socket = Socket::new(Domain::for_address(remote), kind, protocol)?;
    path.prepare(&socket)?;
    let any = if remote.is_ipv4() {
        SocketAddr::from((Ipv4Addr::UNSPECIFIED, 0))
    } else {
        SocketAddr::from((Ipv6Addr::UNSPECIFIED, 0))
    };
    socket.bind(&SockAddr::from(any))?;
    let port = socket
        .local_addr()?
        .as_socket()
        .map_or(0, |address| address.port());
    Ok((socket, port))
}
