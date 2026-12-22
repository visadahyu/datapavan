// SPDX-License-Identifier: Apache-2.0
//! One QUIC connection of a test: a handshake with a server name, one question on one stream, its answer.

use std::io::ErrorKind;
use std::net::UdpSocket;
use std::sync::Arc;
use std::time::{Duration, Instant};

use bytes::BytesMut;
use quinn_proto::crypto::rustls::QuicClientConfig;
use quinn_proto::{
    ClientConfig, Connection, ConnectionError, ConnectionHandle, DatagramEvent, Dir, Endpoint,
    EndpointConfig, Event, ReadError, StreamEvent, StreamId, VarInt,
};

/// The protocol name the lab's QUIC server speaks: a line in, bytes out.
pub const ALPN: &[u8] = b"lab";
const LARGEST_DATAGRAM: usize = 1500;
const LARGEST_RECEIVED: usize = 65535;

/// How a connection went.
#[derive(Clone, Debug, Default, Eq, PartialEq)]
pub struct Outcome {
    /// Whether the handshake was completed.
    pub handshake: bool,
    /// How it ended: "done", "timeout", "refused", "closed", or the error's own words.
    pub how: String,
    /// The answer.
    pub answer: Vec<u8>,
    /// Bytes of all datagrams sent and received, without their headers.
    pub sent: usize,
    /// The same, received.
    pub received: usize,
    /// Those datagrams.
    pub datagrams: u64,
}

/// Asks `question` of the server `socket` is connected to, naming it `name`.
///
/// `silence` is the longest wait for the next datagram, `until` the end whatever comes.
#[must_use]
pub fn ask(
    socket: &UdpSocket,
    tls: rustls::ClientConfig,
    name: &str,
    question: &[u8],
    silence: Duration,
    until: Instant,
) -> Outcome {
    let mut outcome = Outcome::default();
    outcome.how = match Asking::new(socket, tls, name) {
        Ok(mut asking) => asking.run(question, silence, until, &mut outcome),
        Err(error) => error,
    };
    outcome
}

struct Asking<'a> {
    socket: &'a UdpSocket,
    endpoint: Endpoint,
    handle: ConnectionHandle,
    connection: Connection,
    stream: Option<StreamId>,
}

impl<'a> Asking<'a> {
    fn new(
        socket: &'a UdpSocket,
        mut tls: rustls::ClientConfig,
        name: &str,
    ) -> Result<Self, String> {
        tls.alpn_protocols = vec![ALPN.to_vec()];
        let crypto = QuicClientConfig::try_from(tls).map_err(|error| error.to_string())?;
        let mut endpoint = Endpoint::new(Arc::new(EndpointConfig::default()), None, false, None);
        let remote = socket.peer_addr().map_err(|error| error.to_string())?;
        let (handle, connection) = endpoint
            .connect(
                Instant::now(),
                ClientConfig::new(Arc::new(crypto)),
                remote,
                name,
            )
            .map_err(|error| error.to_string())?;
        Ok(Self {
            socket,
            endpoint,
            handle,
            connection,
            stream: None,
        })
    }

    fn run(
        &mut self,
        question: &[u8],
        silence: Duration,
        until: Instant,
        outcome: &mut Outcome,
    ) -> String {
        let mut heard = Instant::now();
        let how = loop {
            if let Err(how) = self.send(outcome) {
                break how;
            }
            match self.events(question, outcome) {
                Ok(false) => {}
                Ok(true) => break "done".into(),
                Err(how) => break how,
            }
            if let Err(how) = self.send(outcome) {
                break how;
            }
            let end = until.min(heard + silence);
            let now = Instant::now();
            if now >= end {
                break "timeout".into();
            }
            let wake = self
                .connection
                .poll_timeout()
                .map_or(end, |timer| timer.min(end));
            match self.receive(wake.saturating_duration_since(now), outcome) {
                Ok(true) => heard = Instant::now(),
                Ok(false) => self.connection.handle_timeout(Instant::now()),
                Err(how) => break how,
            }
        };
        // The server is told, so that it does not go on sending.
        self.connection
            .close(Instant::now(), VarInt::from_u32(0), bytes::Bytes::new());
        let _ = self.send(outcome);
        how
    }

    fn send(&mut self, outcome: &mut Outcome) -> Result<(), String> {
        let mut buffer = Vec::with_capacity(LARGEST_DATAGRAM);
        while let Some(transmit) = self
            .connection
            .poll_transmit(Instant::now(), 1, &mut buffer)
        {
            match self.socket.send(&buffer[..transmit.size]) {
                Ok(size) => {
                    outcome.sent += size;
                    outcome.datagrams += 1;
                }
                Err(error) => return Err(ended(&error)),
            }
            buffer.clear();
        }
        Ok(())
    }

    /// Whether a datagram came within `wait`.
    fn receive(&mut self, wait: Duration, outcome: &mut Outcome) -> Result<bool, String> {
        let mut data = vec![0; LARGEST_RECEIVED];
        self.socket
            .set_read_timeout(Some(wait.max(Duration::from_millis(1))))
            .map_err(|error| ended(&error))?;
        let size = match self.socket.recv(&mut data) {
            Ok(size) => size,
            Err(error) if matches!(error.kind(), ErrorKind::WouldBlock | ErrorKind::TimedOut) => {
                return Ok(false);
            }
            Err(error) => return Err(ended(&error)),
        };
        outcome.received += size;
        outcome.datagrams += 1;
        let remote = self.socket.peer_addr().map_err(|error| ended(&error))?;
        let mut answer = Vec::new();
        let event = self.endpoint.handle(
            Instant::now(),
            remote,
            None,
            None,
            BytesMut::from(&data[..size]),
            &mut answer,
        );
        if let Some(DatagramEvent::ConnectionEvent(_, event)) = event {
            self.connection.handle_event(event);
        }
        Ok(true)
    }

    /// Whether the whole answer is here.
    fn events(&mut self, question: &[u8], outcome: &mut Outcome) -> Result<bool, String> {
        while let Some(event) = self.connection.poll_endpoint_events() {
            if let Some(event) = self.endpoint.handle_event(self.handle, event) {
                self.connection.handle_event(event);
            }
        }
        while let Some(event) = self.connection.poll() {
            match event {
                Event::Connected => {
                    outcome.handshake = true;
                    let stream = self.connection.streams().open(Dir::Bi).ok_or("no stream")?;
                    let mut sending = self.connection.send_stream(stream);
                    sending.write(question).map_err(|error| error.to_string())?;
                    sending.finish().map_err(|error| error.to_string())?;
                    self.stream = Some(stream);
                }
                Event::ConnectionLost { reason } => {
                    return Err(match reason {
                        ConnectionError::TimedOut => "timeout".into(),
                        ConnectionError::ConnectionClosed(_)
                        | ConnectionError::ApplicationClosed(_) => "closed".into(),
                        ConnectionError::Reset => "reset".into(),
                        other => other.to_string(),
                    });
                }
                Event::Stream(StreamEvent::Readable { id }) if Some(id) == self.stream => {
                    return self.read(id, outcome);
                }
                _ => {}
            }
        }
        Ok(false)
    }

    fn read(&mut self, stream: StreamId, outcome: &mut Outcome) -> Result<bool, String> {
        let mut receiving = self.connection.recv_stream(stream);
        let mut chunks = receiving.read(true).map_err(|error| error.to_string())?;
        let finished = loop {
            match chunks.next(usize::MAX) {
                Ok(Some(chunk)) => outcome.answer.extend_from_slice(&chunk.bytes),
                Ok(None) => break Ok(true),
                Err(ReadError::Blocked) => break Ok(false),
                Err(error) => break Err(error.to_string()),
            }
        };
        let _ = chunks.finalize();
        finished
    }
}

/// How a socket's error is said, in the words of every test.
#[must_use]
pub fn ended(error: &std::io::Error) -> String {
    match error.kind() {
        ErrorKind::ConnectionReset | ErrorKind::BrokenPipe | ErrorKind::ConnectionAborted => {
            "reset".into()
        }
        ErrorKind::ConnectionRefused => "refused".into(),
        ErrorKind::HostUnreachable | ErrorKind::NetworkUnreachable => "unreachable".into(),
        ErrorKind::TimedOut | ErrorKind::WouldBlock => "timeout".into(),
        _ => error.to_string(),
    }
}
