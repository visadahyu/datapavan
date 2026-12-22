// SPDX-License-Identifier: Apache-2.0
//! The network-check lab's QUIC side, in the lab's namespaces alone (`lab.sh`):
//!
//! ```text
//! lab-peer serve CERTIFICATE KEY READY ADDRESS...   a QUIC server on UDP port 443 of each address: "hello" gives the
//!                                                   address, "bytes N" that many bytes. A datagram that is no QUIC is
//!                                                   sent back as it came.
//! lab-peer ask quic|ech ADDRESS NAME AUTHORITY WHAT MS
//!                                                   the lab's probe (probes.py): "hello" or "bytes N" over QUIC, or
//!                                                   over TLS with a GREASE ECH extension; one JSON line
//! ```

use std::collections::HashMap;
use std::io::{Read, Write};
use std::net::{IpAddr, SocketAddr, TcpStream, UdpSocket};
use std::process::ExitCode;
use std::sync::Arc;
use std::time::{Duration, Instant};

use bytes::BytesMut;
use datapavan_network_check::path::{self, Direct};
use datapavan_network_check::quic::{self, ALPN, Limits};
use datapavan_network_check::tls::{Shares, Trust, client_config};
use quinn_proto::crypto::rustls::QuicServerConfig;
use quinn_proto::{
    Connection, ConnectionHandle, DatagramEvent, Dir, Endpoint, EndpointConfig, Event, ReadError,
    ServerConfig, StreamEvent, StreamId,
};
use rustls::pki_types::pem::PemObject;
use rustls::pki_types::{CertificateDer, PrivateKeyDer, ServerName};
use socket2::Type;

const PORT: u16 = 443;
const LIMIT: usize = 64 << 20;

type Failure = Box<dyn std::error::Error + Send + Sync>;

/// One client's connection: its question so far and what is left of the answer.
struct Client {
    connection: Connection,
    question: Vec<u8>,
    answer: Option<(StreamId, Vec<u8>, usize)>,
}

struct Server {
    socket: UdpSocket,
    address: IpAddr,
    endpoint: Endpoint,
    clients: HashMap<ConnectionHandle, Client>,
}

impl Server {
    fn run(&mut self) -> Result<(), Failure> {
        let mut data = vec![0; 65535];
        loop {
            let next = self
                .clients
                .values_mut()
                .filter_map(|client| client.connection.poll_timeout())
                .min();
            let wait = next.map(|at| {
                at.saturating_duration_since(Instant::now())
                    .max(Duration::from_millis(1))
            });
            self.socket.set_read_timeout(wait)?;
            // A client that is gone answers with an ICMP error: its connection times out by itself.
            if let Ok((size, remote)) = self.socket.recv_from(&mut data) {
                self.datagram(&data[..size], remote);
            }
            let now = Instant::now();
            for client in self.clients.values_mut() {
                if client.connection.poll_timeout().is_some_and(|at| at <= now) {
                    client.connection.handle_timeout(now);
                }
            }
            self.serve();
        }
    }

    fn datagram(&mut self, data: &[u8], remote: SocketAddr) {
        // Every QUIC packet has the bit after the first set (RFC 9000, 17), as this server does not offer to forgo it
        // (RFC 9287, `serve`); the lab's own datagrams do not.
        if data.first().is_none_or(|first| first & 0x40 == 0) {
            let _ = self.socket.send_to(data, remote);
            return;
        }
        let mut out = Vec::new();
        let now = Instant::now();
        match self
            .endpoint
            .handle(now, remote, None, None, BytesMut::from(data), &mut out)
        {
            Some(DatagramEvent::NewConnection(incoming)) => {
                match self.endpoint.accept(incoming, now, &mut out, None) {
                    Ok((handle, connection)) => {
                        self.clients.insert(
                            handle,
                            Client {
                                connection,
                                question: Vec::new(),
                                answer: None,
                            },
                        );
                    }
                    Err(refused) => {
                        if let Some(transmit) = refused.response {
                            let _ = self
                                .socket
                                .send_to(&out[..transmit.size], transmit.destination);
                        }
                    }
                }
            }
            Some(DatagramEvent::ConnectionEvent(handle, event)) => {
                if let Some(client) = self.clients.get_mut(&handle) {
                    client.connection.handle_event(event);
                }
            }
            Some(DatagramEvent::Response(transmit)) => {
                let _ = self
                    .socket
                    .send_to(&out[..transmit.size], transmit.destination);
            }
            None => {}
        }
    }

    fn serve(&mut self) {
        let mut gone = Vec::new();
        for (&handle, client) in &mut self.clients {
            client.answer(self.address);
            let mut out = Vec::new();
            while let Some(transmit) = client.connection.poll_transmit(Instant::now(), 1, &mut out)
            {
                let _ = self
                    .socket
                    .send_to(&out[..transmit.size], transmit.destination);
                out.clear();
            }
            while let Some(event) = client.connection.poll_endpoint_events() {
                if let Some(event) = self.endpoint.handle_event(handle, event) {
                    client.connection.handle_event(event);
                }
            }
            if client.connection.is_drained() {
                gone.push(handle);
            }
        }
        for handle in gone {
            self.clients.remove(&handle);
        }
    }
}

impl Client {
    fn answer(&mut self, address: IpAddr) {
        while let Some(event) = self.connection.poll() {
            if let Event::Stream(
                StreamEvent::Opened { dir: Dir::Bi } | StreamEvent::Readable { .. },
            ) = event
            {
                self.read(address);
            }
        }
        if let Some((stream, answer, sent)) = &mut self.answer {
            let mut sending = self.connection.send_stream(*stream);
            while *sent < answer.len() {
                match sending.write(&answer[*sent..]) {
                    Ok(size) => *sent += size,
                    Err(_) => return,
                }
            }
            let _ = sending.finish();
            self.answer = None;
        }
    }

    fn read(&mut self, address: IpAddr) {
        // One stream a connection, the client's first.
        let _ = self.connection.streams().accept(Dir::Bi);
        let stream = StreamId::new(quinn_proto::Side::Client, Dir::Bi, 0);
        let mut receiving = self.connection.recv_stream(stream);
        let Ok(mut chunks) = receiving.read(true) else {
            return;
        };
        let whole = loop {
            match chunks.next(1024) {
                Ok(Some(chunk)) => self.question.extend_from_slice(&chunk.bytes),
                Ok(None) => break true,
                Err(ReadError::Blocked | ReadError::Reset(_)) => break false,
            }
        };
        let _ = chunks.finalize();
        if whole {
            let question = String::from_utf8_lossy(&self.question);
            let size = question
                .strip_prefix("bytes ")
                .and_then(|size| size.trim().parse().ok());
            let answer = match size {
                Some(size) if size <= LIMIT => vec![0; size],
                _ => format!("answered by {address}\n").into_bytes(),
            };
            self.answer = Some((stream, answer, 0));
        }
    }
}

fn serve(arguments: &[String]) -> Result<(), Failure> {
    let [certificate, key, ready, addresses @ ..] = arguments else {
        return Err("not enough arguments".into());
    };
    let chain = CertificateDer::pem_file_iter(certificate)?.collect::<Result<Vec<_>, _>>()?;
    let mut tls = rustls::ServerConfig::builder_with_provider(Arc::new(
        rustls::crypto::aws_lc_rs::default_provider(),
    ))
    .with_protocol_versions(&[&rustls::version::TLS13])?
    .with_no_client_auth()
    .with_single_cert(chain, PrivateKeyDer::from_pem_file(key)?)?;
    tls.alpn_protocols = vec![ALPN.to_vec()];
    let config = Arc::new(ServerConfig::with_crypto(Arc::new(
        QuicServerConfig::try_from(tls)?,
    )));
    let mut endpoint = EndpointConfig::default();
    endpoint.grease_quic_bit(false);
    let endpoint = Arc::new(endpoint);
    let mut running = Vec::new();
    for address in addresses {
        let address: IpAddr = address.parse()?;
        let mut server = Server {
            socket: UdpSocket::bind((address, PORT))?,
            address,
            endpoint: Endpoint::new(
                Arc::clone(&endpoint),
                Some(Arc::clone(&config)),
                false,
                None,
            ),
            clients: HashMap::new(),
        };
        running.push(std::thread::spawn(move || server.run()));
    }
    std::fs::write(ready, "")?;
    for server in running {
        server.join().map_err(|_| "a server ended")??;
    }
    Ok(())
}

/// One short answer over TLS: how far it came, how it ended and the answer's body.
fn ask_tls(
    mut socket: TcpStream,
    config: rustls::ClientConfig,
    name: &str,
    bound: Duration,
) -> Result<(&'static str, String, Vec<u8>), Failure> {
    socket.set_nodelay(true)?;
    socket.set_read_timeout(Some(bound))?;
    let name_shown = ServerName::try_from(name.to_owned())?;
    let mut session = rustls::ClientConnection::new(Arc::new(config), name_shown)?;
    if let Err(error) = session.complete_io(&mut socket) {
        return Ok(("handshake", quic::ended(&error), Vec::new()));
    }
    let mut stream = rustls::Stream::new(&mut session, &mut socket);
    let mut answer = Vec::new();
    let asked = format!("GET /hello HTTP/1.1\r\nHost: {name}\r\nConnection: close\r\n\r\n");
    let how = match stream
        .write_all(asked.as_bytes())
        .and_then(|()| stream.read_to_end(&mut answer))
    {
        Ok(_) => "done".into(),
        Err(error) => quic::ended(&error),
    };
    let head = answer.windows(4).position(|four| four == b"\r\n\r\n");
    Ok((
        "answer",
        how,
        answer.split_off(head.map_or(answer.len(), |at| at + 4)),
    ))
}

/// One probe's line, with the words of probes.py.
fn ask(arguments: &[String]) -> Result<(), Failure> {
    let [kind, address, name, authority, what, bound] = arguments else {
        return Err("not enough arguments".into());
    };
    let trust = Trust::Authorities(vec![CertificateDer::from_pem_file(authority)?]);
    let remote = SocketAddr::new(address.parse()?, PORT);
    let bound = Duration::from_millis(bound.parse()?);
    let config = client_config(&trust, Shares::Small, kind == "ech", &Arc::default())?;
    let kind_of = if kind == "quic" {
        Type::DGRAM
    } else {
        Type::STREAM
    };
    let (socket, port) =
        path::socket(&Direct, remote, kind_of, None).map_err(|error| format!("{error:?}"))?;
    let (stage, how, bytes, answer) =
        if let Err(error) = socket.connect_timeout(&remote.into(), bound) {
            ("connect", quic::ended(&error), 0, Vec::new())
        } else if kind == "quic" {
            let until = Instant::now() + Duration::from_secs(60);
            let limits = Limits {
                silence: bound,
                until,
                bytes: 1 << 26,
                reads: 1 << 20,
                answer: 1 << 26,
            };
            let went = quic::ask(&socket.into(), config, name, what.as_bytes(), &limits);
            (
                if went.handshake {
                    "answer"
                } else {
                    "handshake"
                },
                went.how,
                went.answer,
                went.beginning,
            )
        } else {
            let (stage, how, answer) = ask_tls(socket.into(), config, name, bound)?;
            (stage, how, answer.len() as u64, answer)
        };
    let said = if bytes < 100 {
        String::from_utf8_lossy(&answer).trim().to_owned()
    } else {
        String::new()
    };
    println!(
        r#"{{"cport": {port}, "stage": "{stage}", "how": "{}", "bytes": {}, "said": "{said}"}}"#,
        how.replace(['"', '\\'], "'"),
        bytes
    );
    Ok(())
}

fn main() -> ExitCode {
    let arguments: Vec<String> = std::env::args().skip(1).collect();
    let done = match arguments.split_first() {
        Some((what, rest)) if what == "serve" => serve(rest),
        Some((what, rest)) if what == "ask" => ask(rest),
        _ => {
            Err("lab-peer serve CERTIFICATE KEY READY ADDRESS... | ask quic|ech ADDRESS NAME AUTHORITY WHAT MS".into())
        }
    };
    match done {
        Ok(()) => ExitCode::SUCCESS,
        Err(error) => {
            eprintln!("lab-peer: {error}");
            ExitCode::FAILURE
        }
    }
}
