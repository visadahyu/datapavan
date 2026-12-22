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
}

/// The machine's own way: nothing is done to a socket. In the lab, where the namespace is the network.
#[derive(Clone, Copy, Debug)]
pub struct Direct;

impl Path for Direct {
    fn prepare(&self, _: &Socket) -> io::Result<()> {
        Ok(())
    }
}

/// A prepared socket for `remote`, not yet connected, and the port it goes out from.
///
/// # Errors
/// As the system gives them.
pub fn socket(
    path: &dyn Path,
    remote: SocketAddr,
    kind: Type,
    protocol: Option<Protocol>,
) -> io::Result<(Socket, u16)> {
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
