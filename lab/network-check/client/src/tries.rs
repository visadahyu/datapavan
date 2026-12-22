// SPDX-License-Identifier: Apache-2.0
//! One try of one arm: what was sent, how far it came and how it ended. It says nothing about why.

use std::io::{self, Read, Write};
use std::net::{IpAddr, SocketAddr, TcpStream, UdpSocket};
use std::sync::Arc;
use std::time::{Duration, Instant};

use rustls::pki_types::ServerName;
use rustls::{CertificateError, ClientConnection, Error};
use socket2::{Protocol, SockRef, Socket, Type};

use crate::dns::{self, Answer, Kind};
use crate::path::{self, Path};
use crate::plan::{Arm, Ask, Cut, Hello, SINK_STEP, Settings, What};
use crate::quic::{self, ended};
use crate::tls::{Shares, Trust, client_config};

/// How long the first half of a cut message is alone on the way.
const CUT_PAUSE: Duration = Duration::from_millis(50);
/// The points of a transfer's curve are at least this far apart.
const CURVE_STEP: Duration = Duration::from_millis(10);
/// An answer longer than this is counted, not kept.
const KEPT: usize = 200;

/// What came of a try.
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Try {
    /// The arm.
    pub label: String,
    /// Which of the arm's tries it is, from 0.
    pub round: u32,
    /// The arm whose failure called for it.
    pub after: Option<String>,
    /// When it began, from the run's start, and how long it took to its answer or its end.
    pub at: Duration,
    /// See `at`.
    pub took: Duration,
    /// The port it went out from.
    pub port: u16,
    /// How far it came: "connect", "handshake" or "answer".
    pub stage: &'static str,
    /// How it ended: "done", "timeout", "reset", "refused", "closed", "unreachable", "other key", the error's own
    /// words, or "not run".
    pub how: String,
    /// Why it was not run: the cap in the way ("bytes", "time") or "stopped".
    pub not_run: Option<&'static str>,
    /// Bytes its socket took and gave: for TLS, the records, handshake included.
    pub sent: u64,
    /// See `sent`.
    pub received: u64,
    /// Its datagrams, both ways, when it had any.
    pub datagrams: u64,
    /// Bytes of the answer, or of the upload the server says it has.
    pub bytes: u64,
    /// The size of its `ClientHello`.
    pub hello: usize,
    /// Where in it the server name ends: past the first segment, some boxes do not see it.
    pub name_ends: Option<usize>,
    /// An HTTP answer's status.
    pub status: Option<u16>,
    /// A short answer's words.
    pub said: Option<String>,
    /// A resolver's answer, and a second one that came after it.
    pub answer: Option<Answer>,
    /// See `answer`.
    pub second: Option<Answer>,
    /// A transfer's bytes so far, at times from the try's start.
    pub curve: Vec<(Duration, u64)>,
}

/// A try's end that is not an answer.
struct End(String);

impl From<io::Error> for End {
    fn from(error: io::Error) -> Self {
        Self(ended(&error))
    }
}

impl From<Error> for End {
    fn from(error: Error) -> Self {
        Self(match error {
            Error::InvalidCertificate(CertificateError::ApplicationVerificationFailure) => {
                "other key".into()
            }
            other => other.to_string(),
        })
    }
}

impl From<String> for End {
    fn from(words: String) -> Self {
        Self(words)
    }
}

fn closed() -> End {
    End("closed".into())
}

/// The one try under way.
struct Trying<'a> {
    path: &'a dyn Path,
    settings: &'a Settings,
    remote: SocketAddr,
    began: Instant,
    until: Instant,
    went: Try,
    curve: Curve,
    /// The last point of the curve, whether it was kept or not.
    heard: Option<(Duration, u64)>,
}

/// Which bytes a transfer's curve counts.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
enum Curve {
    /// None: the try is no transfer.
    None,
    /// Those the socket gave.
    Down,
    /// Those the server says it has, of so many.
    Up(u32),
}

/// Tries `arm` once; nothing is waited for past `until`.
pub(crate) fn run(arm: &Arm, settings: &Settings, path: &dyn Path, until: Instant) -> Try {
    let mut trying = Trying {
        path,
        settings,
        remote: arm.remote,
        began: Instant::now(),
        until,
        went: Try {
            label: arm.label.clone(),
            stage: "connect",
            ..Try::default()
        },
        curve: Curve::None,
        heard: None,
    };
    let end = match &arm.what {
        What::Dns {
            name,
            kind,
            tcp: false,
        } => trying.dns(name, *kind),
        What::Dns {
            name,
            kind,
            tcp: true,
        } => trying.dns_tcp(name, *kind),
        What::Doh {
            resolver,
            authorities,
            name,
            kind,
        } => trying.doh(
            resolver,
            &Trust::Authorities(authorities.clone()),
            name,
            *kind,
        ),
        What::Tls { name, hello, ask } => trying.tls(name, *hello, *ask),
        What::Http { host } => trying.http(host),
        What::Quic { name, bytes } => trying.quic(name, *bytes),
        What::Datagram { size, late } => trying.datagram(usize::from(*size), *late),
        What::Lines { pause } => trying.lines(*pause),
        What::Ping => trying.ping(),
    };
    let mut went = trying.went;
    if let Some(last) = trying.heard.filter(|last| went.curve.last() != Some(last)) {
        went.curve.push(last);
    }
    went.how = end.err().map_or_else(|| "done".into(), |End(how)| how);
    if went.took.is_zero() {
        went.took = trying.began.elapsed();
    }
    went
}

impl Trying<'_> {
    /// How long the next answer is waited for.
    fn patience(&self, longer: Duration) -> Result<Duration, End> {
        let left = self.until.saturating_duration_since(Instant::now());
        if left.is_zero() {
            Err(End("timeout".into()))
        } else {
            Ok(left.min(self.settings.silence + longer))
        }
    }

    fn socket(&mut self, kind: Type, protocol: Option<Protocol>) -> Result<Socket, End> {
        let (socket, port) = path::socket(self.path, self.remote, kind, protocol)?;
        self.went.port = port;
        socket.connect_timeout(&self.remote.into(), self.patience(Duration::ZERO)?)?;
        socket.set_read_timeout(Some(self.settings.silence))?;
        socket.set_write_timeout(Some(self.settings.silence))?;
        self.went.stage = "answer";
        Ok(socket)
    }

    fn tcp(&mut self) -> Result<Tcp, End> {
        let socket = self.socket(Type::STREAM, None)?;
        // Otherwise a request waits a round trip for the end of the handshake to be acknowledged.
        socket.set_tcp_nodelay(true)?;
        // Closed at once, whatever was still to be sent: the system does not go on sending after a failed try's end.
        // `Tcp::finish` puts the ordinary end back once the answer is here.
        socket.set_linger(Some(Duration::ZERO))?;
        Ok(Tcp(socket.into()))
    }

    fn send(&mut self, tcp: &mut Tcp, data: &[u8]) -> Result<(), End> {
        self.went.sent += data.len() as u64;
        Ok(tcp.0.write_all(data)?)
    }

    /// The next bytes, or none at the connection's end.
    fn receive(
        &mut self,
        tcp: &mut Tcp,
        buffer: &mut [u8],
        longer: Duration,
    ) -> Result<usize, End> {
        tcp.0.set_read_timeout(Some(self.patience(longer)?))?;
        let size = tcp.0.read(buffer)?;
        self.went.received += size as u64;
        if self.curve == Curve::Down {
            self.point(self.went.received);
        }
        Ok(size)
    }

    /// A point of the curve, unless the last one is too near.
    fn point(&mut self, bytes: u64) {
        let now = self.began.elapsed();
        self.heard = Some((now, bytes));
        if self
            .went
            .curve
            .last()
            .is_none_or(|(at, _)| now.saturating_sub(*at) >= CURVE_STEP)
        {
            self.went.curve.push((now, bytes));
        }
    }

    fn dns(&mut self, name: &str, kind: Kind) -> Result<(), End> {
        let question =
            dns::question(name, kind).ok_or_else(|| "a name that cannot be asked".to_owned())?;
        let socket: UdpSocket = self.socket(Type::DGRAM, None)?.into();
        self.exchange(&socket, &question)?;
        let mut data = [0; 1500];
        loop {
            socket.set_read_timeout(Some(self.patience(Duration::ZERO)?))?;
            let size = self.datagram_in(&socket, &mut data)?;
            if let Some(answer) = dns::answer(&question, &data[..size]) {
                self.went.answer = Some(answer);
                self.went.took = self.began.elapsed();
                break;
            }
        }
        let second = Instant::now() + self.settings.second_answer;
        while let Some(left) = second
            .checked_duration_since(Instant::now())
            .filter(|left| !left.is_zero())
        {
            socket.set_read_timeout(Some(left))?;
            let Ok(size) = self.datagram_in(&socket, &mut data) else {
                break;
            };
            self.went.second = dns::answer(&question, &data[..size]);
            if self.went.second.is_some() {
                break;
            }
        }
        Ok(())
    }

    fn exchange(&mut self, socket: &UdpSocket, data: &[u8]) -> Result<(), End> {
        self.went.sent += socket.send(data)? as u64;
        self.went.datagrams += 1;
        Ok(())
    }

    fn datagram_in(&mut self, socket: &UdpSocket, buffer: &mut [u8]) -> io::Result<usize> {
        let size = socket.recv(buffer)?;
        self.went.received += size as u64;
        self.went.datagrams += 1;
        Ok(size)
    }

    fn dns_tcp(&mut self, name: &str, kind: Kind) -> Result<(), End> {
        let question =
            dns::question(name, kind).ok_or_else(|| "a name that cannot be asked".to_owned())?;
        let mut tcp = self.tcp()?;
        let size = u16::try_from(question.len()).map_err(|error| error.to_string())?;
        self.send(
            &mut tcp,
            &[&size.to_be_bytes(), question.as_slice()].concat(),
        )?;
        let mut data = Vec::new();
        let mut buffer = [0; 4096];
        loop {
            if let Some((size, rest)) = data.split_first_chunk::<2>()
                && let Some(message) = rest.get(..usize::from(u16::from_be_bytes(*size)))
            {
                self.went.answer = dns::answer(&question, message);
                tcp.finish()?;
                return if self.went.answer.is_some() {
                    Ok(())
                } else {
                    Err("no answer".to_owned().into())
                };
            }
            match self.receive(&mut tcp, &mut buffer, Duration::ZERO)? {
                0 => return Err(closed()),
                size => data.extend_from_slice(&buffer[..size]),
            }
        }
    }

    fn doh(&mut self, resolver: &str, trust: &Trust, name: &str, kind: Kind) -> Result<(), End> {
        let question =
            dns::question(name, kind).ok_or_else(|| "a name that cannot be asked".to_owned())?;
        let hello = Hello {
            shares: Shares::Stock,
            cut: Cut::Whole,
            ech_grease: false,
            preface: 0,
        };
        let mut secure = self.secure(resolver, hello, trust)?;
        let head = format!(
            "POST /dns-query HTTP/1.1\r\nHost: {resolver}\r\nContent-Type: application/dns-message\r\n\
             Accept: application/dns-message\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
            question.len()
        );
        self.say(&mut secure, &[head.as_bytes(), &question].concat())?;
        let body = self.http_answer(&mut Reader::Tls(&mut secure), 1 << 16)?;
        self.went.answer = dns::answer(&question, &body);
        if self.went.answer.is_some() {
            Ok(())
        } else {
            Err("no answer".to_owned().into())
        }
    }

    fn http(&mut self, host: &str) -> Result<(), End> {
        let mut tcp = self.tcp()?;
        self.send(&mut tcp, request("GET /hello", host, "").as_bytes())?;
        self.http_answer(&mut Reader::Tcp(&mut tcp), 0).map(drop)
    }

    fn tls(&mut self, name: &str, hello: Hello, ask: Ask) -> Result<(), End> {
        let mut secure = self.secure(name, hello, &Trust::Key(self.settings.key.clone()))?;
        match ask {
            Ask::Short => self.say(&mut secure, request("GET /hello", name, "").as_bytes())?,
            Ask::Down(bytes) => {
                self.curve = Curve::Down;
                self.say(
                    &mut secure,
                    request(&format!("GET /bytes/{bytes}"), name, "").as_bytes(),
                )?;
            }
            Ask::Up(bytes) => return self.upload(secure, name, bytes),
        }
        self.http_answer(&mut Reader::Tls(&mut secure), 0).map(drop)
    }

    /// Sends the bytes beside reading the server's word of how many it has.
    fn upload(&mut self, mut secure: Secure, name: &str, bytes: u32) -> Result<(), End> {
        self.curve = Curve::Up(bytes);
        secure.session.set_buffer_limit(None);
        let length = format!("Content-Length: {bytes}\r\n");
        secure
            .session
            .writer()
            .write_all(request("POST /sink", name, &length).as_bytes())?;
        secure
            .session
            .writer()
            .write_all(&vec![0; bytes as usize])?;
        let data = secure.outgoing()?;
        self.went.sent += data.len() as u64;
        let mut sending = secure.tcp.0.try_clone()?;
        std::thread::scope(|scope| {
            scope.spawn(move || sending.write_all(&data));
            let answered = self.http_answer(&mut Reader::Tls(&mut secure), 0).map(drop);
            // Wakes the sender when the answer ended first.
            let _ = secure.tcp.0.shutdown(std::net::Shutdown::Both);
            answered
        })?;
        Ok(())
    }

    /// A TLS connection whose handshake is done.
    fn secure(&mut self, name: &str, hello: Hello, trust: &Trust) -> Result<Secure, End> {
        let mut tcp = self.tcp()?;
        self.went.stage = "handshake";
        if hello.preface >= 8 {
            let mut preface = format!("PAD {:03}\n", hello.preface).into_bytes();
            preface.resize(usize::from(hello.preface), 0);
            self.send(&mut tcp, &preface)?;
            std::thread::sleep(CUT_PAUSE);
        }
        let config = client_config(trust, hello.shares, hello.ech_grease)?;
        let shown = ServerName::try_from(name.to_owned()).map_err(|error| error.to_string())?;
        let config = Arc::new(config);
        // The library puts a hello's extensions in a new order each time. One whose name is its very last word cannot
        // be cut after it, and is made again.
        let (session, first, end) = loop {
            let mut session = ClientConnection::new(Arc::clone(&config), shown.clone())?;
            let mut first = Vec::new();
            while session.wants_write() {
                session.write_tls(&mut first)?;
            }
            let end = place(&first, name).map(|at| at + name.len());
            if hello.cut != Cut::AfterName || end != Some(first.len()) {
                break (session, first, end);
            }
        };
        let mut secure = Secure {
            session,
            tcp,
            plain: Vec::new(),
            ended: false,
        };
        self.went.hello = first.len();
        self.went.name_ends = end;
        for (number, part) in cut(&first, name, hello.cut).iter().enumerate() {
            if number > 0 {
                std::thread::sleep(CUT_PAUSE);
            }
            self.send(&mut secure.tcp, part)?;
        }
        while secure.session.is_handshaking() {
            if !self.more(&mut secure)? {
                return Err(closed());
            }
        }
        self.went.stage = "answer";
        Ok(secure)
    }

    fn say(&mut self, secure: &mut Secure, data: &[u8]) -> Result<(), End> {
        secure.session.writer().write_all(data)?;
        let data = secure.outgoing()?;
        self.send(&mut secure.tcp, &data)
    }

    /// Takes in what comes next and answers it; false at the connection's end.
    fn more(&mut self, secure: &mut Secure) -> Result<bool, End> {
        let mut buffer = vec![0; 1 << 16];
        let size = self.receive(&mut secure.tcp, &mut buffer, Duration::ZERO)?;
        if size == 0 {
            return Ok(false);
        }
        let mut data = &buffer[..size];
        while !data.is_empty() {
            secure.session.read_tls(&mut data)?;
            let state = secure.session.process_new_packets()?;
            secure.ended |= state.peer_has_closed();
            let from = secure.plain.len();
            secure
                .plain
                .resize(from + state.plaintext_bytes_to_read(), 0);
            secure
                .session
                .reader()
                .read_exact(&mut secure.plain[from..])?;
        }
        let answer = secure.outgoing()?;
        if !answer.is_empty() {
            self.send(&mut secure.tcp, &answer)?;
        }
        Ok(true)
    }

    /// Reads an HTTP answer whose length its head says, noting its bytes as they come; its body is given back when it
    /// is no longer than `keep`.
    fn http_answer(&mut self, from: &mut Reader<'_>, keep: usize) -> Result<Vec<u8>, End> {
        let mut head = Vec::new();
        let start = loop {
            if let Some(at) = head.windows(4).position(|four| four == b"\r\n\r\n") {
                break at + 4;
            }
            if !from.read(self, &mut head)? {
                return Err(closed());
            }
        };
        let mut body = head.split_off(start);
        let head = String::from_utf8_lossy(&head).to_ascii_lowercase();
        self.went.status = head
            .split(' ')
            .nth(1)
            .and_then(|status| status.parse().ok());
        let length: u64 = head
            .lines()
            .find_map(|line| line.strip_prefix("content-length:"))
            .and_then(|length| length.trim().parse().ok())
            .ok_or_else(|| "an answer without its length".to_owned())?;
        let keep = keep.max(KEPT);
        let mut have = body.len() as u64;
        loop {
            self.went.bytes = have;
            if let Curve::Up(asked) = self.curve {
                self.went.bytes = (have * u64::from(SINK_STEP)).min(asked.into());
                self.point(self.went.bytes);
            }
            if have >= length {
                break;
            }
            let mut next = Vec::new();
            if !from.read(self, &mut next)? {
                return Err(closed());
            }
            have += next.len() as u64;
            if body.len() <= keep {
                body.extend_from_slice(&next);
            }
        }
        from.tcp().finish()?;
        if body.len() <= KEPT && !body.contains(&0) {
            self.went.said = Some(String::from_utf8_lossy(&body).trim().to_owned())
                .filter(|said| !said.is_empty());
        }
        Ok(body)
    }

    fn quic(&mut self, name: &str, bytes: Option<u32>) -> Result<(), End> {
        let config = client_config(&Trust::Key(self.settings.key.clone()), Shares::Small, false)?;
        let socket: UdpSocket = self.socket(Type::DGRAM, None)?.into();
        self.went.stage = "handshake";
        let question = bytes.map_or_else(|| "hello".into(), |bytes| format!("bytes {bytes}"));
        let went = quic::ask(
            &socket,
            config,
            name,
            question.as_bytes(),
            self.settings.silence,
            self.until,
        );
        self.went.sent = went.sent as u64;
        self.went.received = went.received as u64;
        self.went.datagrams = went.datagrams;
        self.went.bytes = went.answer.len() as u64;
        if went.handshake {
            self.went.stage = "answer";
        }
        if went.how != "done" {
            return Err(went.how.into());
        }
        if bytes.is_none() {
            self.went.said = Some(String::from_utf8_lossy(&went.answer).trim().to_owned());
        }
        Ok(())
    }

    fn datagram(&mut self, size: usize, late: Duration) -> Result<(), End> {
        let socket: UdpSocket = self.socket(Type::DGRAM, None)?.into();
        // A first byte that no QUIC packet has, and a mark of this try's own.
        let mut data = if late.is_zero() {
            Vec::new()
        } else {
            format!("LATE {} ", late.as_secs()).into_bytes()
        };
        data.extend_from_slice(self.went.port.to_string().as_bytes());
        data.resize(size.max(data.len()), 0);
        self.exchange(&socket, &data)?;
        let mut buffer = vec![0; 1 << 16];
        socket.set_read_timeout(Some(self.patience(late)?))?;
        let size = self.datagram_in(&socket, &mut buffer)?;
        self.went.bytes = size as u64;
        if buffer[..size] == data {
            Ok(())
        } else {
            Err("not an echo".to_owned().into())
        }
    }

    fn lines(&mut self, pause: Duration) -> Result<(), End> {
        let mut tcp = self.tcp()?;
        for number in 0..3 {
            if number == 2 {
                std::thread::sleep(pause.min(self.until.saturating_duration_since(Instant::now())));
            }
            let line = format!("ECHO {number}\n");
            self.send(&mut tcp, line.as_bytes())?;
            let mut have = 0;
            let mut buffer = [0; 100];
            while have < line.len() {
                match self.receive(&mut tcp, &mut buffer, Duration::ZERO)? {
                    0 => return Err(closed()),
                    size => have += size,
                }
            }
            self.went.bytes += have as u64;
        }
        tcp.finish()?;
        Ok(())
    }

    fn ping(&mut self) -> Result<(), End> {
        let (protocol, first) = match self.remote.ip() {
            IpAddr::V4(_) => (Protocol::ICMPV4, 8),
            IpAddr::V6(_) => (Protocol::ICMPV6, 128),
        };
        self.remote.set_port(0);
        // A ping socket (every app may have one): the system fills in the identifier and the checksum.
        let socket: UdpSocket = self.socket(Type::DGRAM, Some(protocol))?.into();
        let mut message = [0; 40];
        message[0] = first;
        message[7] = 1;
        self.exchange(&socket, &message)?;
        socket.set_read_timeout(Some(self.patience(Duration::ZERO)?))?;
        let mut buffer = [0; 100];
        self.went.bytes = (self.datagram_in(&socket, &mut buffer)? as u64).saturating_sub(8);
        Ok(())
    }
}

struct Tcp(TcpStream);

impl Tcp {
    /// The answer is here: the connection ends as any other does.
    fn finish(&self) -> io::Result<()> {
        SockRef::from(&self.0).set_linger(None)
    }
}

struct Secure {
    session: ClientConnection,
    tcp: Tcp,
    /// What the peer said and nobody read yet.
    plain: Vec<u8>,
    /// The peer said that it ends.
    ended: bool,
}

impl Secure {
    /// The records the session wants sent.
    fn outgoing(&mut self) -> Result<Vec<u8>, End> {
        let mut data = Vec::new();
        while self.session.wants_write() {
            self.session.write_tls(&mut data)?;
        }
        Ok(data)
    }
}

/// Where an HTTP answer comes from.
enum Reader<'a> {
    Tcp(&'a mut Tcp),
    Tls(&'a mut Secure),
}

impl Reader<'_> {
    fn tcp(&self) -> &Tcp {
        match self {
            Self::Tcp(tcp) => tcp,
            Self::Tls(secure) => &secure.tcp,
        }
    }

    /// Adds what comes next to `into`; false at the end.
    fn read(&mut self, trying: &mut Trying<'_>, into: &mut Vec<u8>) -> Result<bool, End> {
        match self {
            Self::Tcp(tcp) => {
                let mut buffer = vec![0; 1 << 16];
                let size = trying.receive(tcp, &mut buffer, Duration::ZERO)?;
                into.extend_from_slice(&buffer[..size]);
                Ok(size > 0)
            }
            Self::Tls(secure) => {
                while secure.plain.is_empty() {
                    if secure.ended || !trying.more(secure)? {
                        return Ok(false);
                    }
                }
                into.append(&mut secure.plain);
                Ok(true)
            }
        }
    }
}

fn request(what: &str, host: &str, more: &str) -> String {
    format!("{what} HTTP/1.1\r\nHost: {host}\r\n{more}Connection: close\r\n\r\n")
}

/// Where a name stands in a message.
fn place(message: &[u8], name: &str) -> Option<usize> {
    message
        .windows(name.len())
        .position(|part| part.eq_ignore_ascii_case(name.as_bytes()))
}

/// The segments a first message goes out in.
fn cut(message: &[u8], name: &str, how: Cut) -> Vec<Vec<u8>> {
    let Some(at) = place(message, name) else {
        return vec![message.to_vec()];
    };
    let at = if how == Cut::AfterName {
        at + name.len()
    } else {
        at + name.len() / 2
    };
    match how {
        Cut::Whole => vec![message.to_vec()],
        Cut::InsideName | Cut::AfterName => vec![message[..at].to_vec(), message[at..].to_vec()],
        Cut::Records => {
            let mut records = Vec::with_capacity(message.len() + 5);
            for part in [&message[5..at], &message[at..]] {
                records.extend_from_slice(&message[..3]);
                records.extend_from_slice(&u16::try_from(part.len()).unwrap_or(0).to_be_bytes());
                records.extend_from_slice(part);
            }
            vec![records]
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_message_is_cut_where_it_is_told() {
        let message = b"\x16\x03\x01\x00\x0b..a.test....";
        let whole = |how| cut(message, "a.test", how);
        assert_eq!(whole(Cut::Whole), [message.to_vec()]);
        assert_eq!(
            whole(Cut::InsideName),
            [message[..10].to_vec(), message[10..].to_vec()]
        );
        assert_eq!(
            whole(Cut::AfterName),
            [message[..13].to_vec(), message[13..].to_vec()]
        );
        assert_eq!(
            whole(Cut::Records),
            [b"\x16\x03\x01\x00\x05..a.t\x16\x03\x01\x00\x07est....".to_vec()]
        );
        assert_eq!(cut(message, "b.test", Cut::Records), [message.to_vec()]);
    }
}
