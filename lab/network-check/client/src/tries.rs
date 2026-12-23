// SPDX-License-Identifier: Apache-2.0
//! One try of one arm: what was sent, how far it came and how it ended. It says nothing about why.
//!
//! Whatever answers may be forged, and may never stop. So every loop that reads ends by three things of the try's own:
//! an instant, a number of bytes, and a silence that only what belongs to the exchange begins anew.

use std::io::{self, Read, Write};
use std::net::{IpAddr, SocketAddr, TcpStream, UdpSocket};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::time::{Duration, Instant};

use rustls::pki_types::ServerName;
use rustls::{ClientConnection, Error};
use socket2::{Protocol, SockRef, Socket, Type};

use crate::dns::{self, Answer, Kind, Reply};
use crate::path::{self, NotKept, Path};
use crate::plan::{Arm, Ask, Cut, Hello, SINK_STEP, Settings, What};
use crate::quic::{self, Limits, ended};
use crate::tls::{Shares, Trust, client_config};

/// How long the first half of a cut message is alone on the way.
const CUT_PAUSE: Duration = Duration::from_millis(50);
/// The points of a transfer's curve are at least this far apart.
const CURVE_STEP: Duration = Duration::from_millis(10);
/// An answer longer than this is counted, not kept.
const KEPT: usize = 200;
/// The longest head of an HTTP answer.
const HEAD: usize = 16 << 10;
/// The longest resolver's answer over HTTPS.
const MESSAGE: usize = 1 << 16;
/// The most read at once.
const BUFFER: usize = 1 << 16;
/// How much a try that asks for nothing long lets the system take in ahead of it: a flood crosses that far.
const AHEAD: usize = 16 << 10;
/// The system's own count is not looked at more often than this.
const LOOK: Duration = Duration::from_millis(20);
/// The longest words kept of an error, which may hold a stranger's.
const WORDS: usize = 120;

/// The end of a try that got more than an honest answer holds.
pub const MORE_THAN_ASKED: &str = "more than asked";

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
    /// How it ended: "done", "timeout", "reset", "refused", "closed", "unreachable", "other key", [`MORE_THAN_ASKED`],
    /// "garbled", the error's own words, or "not run".
    pub how: String,
    /// Why it was not run: the cap in the way ("bytes", "time"), "stopped", or what is the phone's own doing and not
    /// the network's: "socket" (it could not be made or kept to the network) or "no way" (the phone has no route).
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
    /// Datagrams that bore the question's number and could not be read as its answer.
    pub garbled: u32,
    /// A transfer's bytes so far, at times from the try's start.
    pub curve: Vec<(Duration, u64)>,
}

/// A try's end that is not an answer.
#[derive(Debug)]
enum End {
    /// By the network, in these words.
    Network(String),
    /// On this phone, before anything was sent.
    NotRun(&'static str),
}

impl From<io::Error> for End {
    fn from(error: io::Error) -> Self {
        Self::Network(short(&ended(&error)))
    }
}

impl From<NotKept> for End {
    fn from(why: NotKept) -> Self {
        Self::NotRun(match why {
            NotKept::Socket(_) => "socket",
            NotKept::NoWay => "no way",
        })
    }
}

impl From<Error> for End {
    fn from(error: Error) -> Self {
        Self::Network(match error {
            // Its words may be the certificate's, which a stranger wrote.
            Error::InvalidCertificate(_) => "certificate refused".into(),
            other => short(&other.to_string()),
        })
    }
}

fn end(words: &str) -> End {
    End::Network(words.into())
}

/// An error's words, of a length and kind that can be shown.
fn short(words: &str) -> String {
    words
        .chars()
        .filter(|sign| !sign.is_control())
        .take(WORDS)
        .collect()
}

/// Which bytes a transfer's curve counts.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
enum Curve {
    /// None: the try is no transfer.
    None,
    /// Those the socket gave, of an answer of so many.
    Down(u32),
    /// Those the server says it has, of so many.
    Up(u32),
}

/// What a try may take, and may not pass.
pub(crate) struct Bounds<'a> {
    /// Nothing is waited for after this.
    pub until: Instant,
    /// The most its socket may take and give, together.
    pub bytes: u64,
    /// The most reads.
    pub reads: u64,
    /// Whether the tier has passed its cap by the system's own count.
    pub over: &'a dyn Fn() -> bool,
}

/// The one try under way.
struct Trying<'a> {
    path: &'a dyn Path,
    settings: &'a Settings,
    remote: SocketAddr,
    began: Instant,
    bounds: Bounds<'a>,
    went: Try,
    /// Reads so far, and when the system's count was last looked at.
    reads: u64,
    looked: Instant,
    curve: Curve,
    /// The last point of the curve, whether it was kept or not.
    heard: Option<(Duration, u64)>,
    /// Whether the server's key was not the one trusted.
    other_key: Arc<AtomicBool>,
}

/// Tries `arm` once, within `bounds`.
pub(crate) fn run(arm: &Arm, settings: &Settings, path: &dyn Path, bounds: Bounds<'_>) -> Try {
    let mut trying = Trying {
        path,
        settings,
        remote: arm.remote,
        began: Instant::now(),
        bounds,
        went: Try {
            label: arm.label.clone(),
            stage: "connect",
            ..Try::default()
        },
        reads: 0,
        looked: Instant::now(),
        curve: Curve::None,
        heard: None,
        other_key: Arc::default(),
    };
    let ended = match &arm.what {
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
            hello,
            authorities,
            name,
            kind,
        } => trying.doh(
            resolver,
            *hello,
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
    match ended {
        Ok(()) => went.how = "done".into(),
        Err(End::NotRun(why)) => {
            went = Try {
                label: went.label,
                how: "not run".into(),
                not_run: Some(why),
                ..Try::default()
            };
        }
        Err(End::Network(_)) if trying.other_key.load(Ordering::Relaxed) => {
            went.how = "other key".into();
        }
        Err(End::Network(how)) => went.how = how,
    }
    if went.took.is_zero() {
        went.took = trying.began.elapsed();
    }
    went
}

impl Trying<'_> {
    /// How long the next answer is waited for.
    fn patience(&self, longer: Duration) -> Result<Duration, End> {
        let left = self.bounds.until.saturating_duration_since(Instant::now());
        if left.is_zero() {
            Err(end("timeout"))
        } else {
            Ok(left.min(self.settings.silence + longer))
        }
    }

    /// Notes what came, and ends the try when it is more than it may be.
    fn came(&mut self, size: usize) -> Result<(), End> {
        self.went.received += size as u64;
        self.reads += 1;
        if self.went.sent + self.went.received > self.bounds.bytes || self.reads > self.bounds.reads
        {
            return Err(end(MORE_THAN_ASKED));
        }
        // What the system sends again shows in its own count alone.
        if self.looked.elapsed() >= LOOK {
            self.looked = Instant::now();
            if (self.bounds.over)() {
                return Err(end("over the cap"));
            }
        }
        Ok(())
    }

    fn socket(&mut self, kind: Type, protocol: Option<Protocol>) -> Result<Socket, End> {
        let (socket, port) = path::socket(self.path, self.remote, kind, protocol)?;
        self.went.port = port;
        if kind == Type::STREAM && self.bounds.bytes <= 2 * AHEAD as u64 {
            socket.set_recv_buffer_size(AHEAD)?;
        }
        let patience = self.patience(Duration::ZERO)?;
        socket.connect_timeout(&self.remote.into(), patience)?;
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
    fn receive(&mut self, tcp: &mut Tcp, buffer: &mut [u8]) -> Result<usize, End> {
        tcp.0
            .set_read_timeout(Some(self.patience(Duration::ZERO)?))?;
        // No more than one byte past what it may take, which is what ends it.
        let left = self
            .bounds
            .bytes
            .saturating_sub(self.went.sent + self.went.received)
            + 1;
        let room = buffer
            .len()
            .min(usize::try_from(left).unwrap_or(usize::MAX));
        let size = tcp.0.read(&mut buffer[..room])?;
        self.came(size)?;
        if let Curve::Down(_) = self.curve {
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

    fn question(name: &str, kind: Kind) -> Result<Vec<u8>, End> {
        dns::question(name, kind).ok_or(End::NotRun("socket"))
    }

    fn dns(&mut self, name: &str, kind: Kind) -> Result<(), End> {
        let question = Self::question(name, kind)?;
        let socket: UdpSocket = self.socket(Type::DGRAM, None)?.into();
        self.exchange(&socket, &question)?;
        // The silence is the resolver's: a stranger's datagrams do not begin it anew.
        let first = Instant::now() + self.patience(Duration::ZERO)?;
        self.went.answer = self.reply(&socket, &question, first)?;
        if self.went.answer.is_none() {
            return Err(end(if self.went.garbled > 0 {
                "garbled"
            } else {
                "timeout"
            }));
        }
        self.went.took = self.began.elapsed();
        let second = (Instant::now() + self.settings.second_answer).min(self.bounds.until);
        // What ends the wait for a second answer, too much of it included, takes nothing from the first.
        self.went.second = self.reply(&socket, &question, second).ok().flatten();
        Ok(())
    }

    /// The next answer to `question` until `last`.
    fn reply(
        &mut self,
        socket: &UdpSocket,
        question: &[u8],
        last: Instant,
    ) -> Result<Option<Answer>, End> {
        let mut data = [0; 1500];
        loop {
            let left = last.saturating_duration_since(Instant::now());
            if left.is_zero() {
                return Ok(None);
            }
            socket.set_read_timeout(Some(left))?;
            let size = match self.datagram_in(socket, &mut data) {
                Ok(size) => size,
                Err(End::Network(how)) if how == "timeout" => return Ok(None),
                Err(other) => return Err(other),
            };
            match dns::answer(question, &data[..size]) {
                Reply::Answer(answer) => return Ok(Some(answer)),
                Reply::Garbled => self.went.garbled += 1,
                Reply::Another => {}
            }
        }
    }

    fn exchange(&mut self, socket: &UdpSocket, data: &[u8]) -> Result<(), End> {
        self.went.sent += socket.send(data)? as u64;
        self.went.datagrams += 1;
        Ok(())
    }

    fn datagram_in(&mut self, socket: &UdpSocket, buffer: &mut [u8]) -> Result<usize, End> {
        let size = socket.recv(buffer)?;
        self.went.datagrams += 1;
        self.came(size)?;
        Ok(size)
    }

    fn dns_tcp(&mut self, name: &str, kind: Kind) -> Result<(), End> {
        let question = Self::question(name, kind)?;
        let mut tcp = self.tcp()?;
        let size = u16::try_from(question.len()).map_err(|_| End::NotRun("socket"))?;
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
                tcp.finish()?;
                return self.told(&question, message);
            }
            match self.receive(&mut tcp, &mut buffer)? {
                0 => return Err(end("closed")),
                size => data.extend_from_slice(&buffer[..size]),
            }
        }
    }

    /// The one answer of a connection that is the resolver's own.
    fn told(&mut self, question: &[u8], message: &[u8]) -> Result<(), End> {
        match dns::answer(question, message) {
            Reply::Answer(answer) => {
                self.went.answer = Some(answer);
                Ok(())
            }
            Reply::Garbled | Reply::Another => {
                self.went.garbled = 1;
                Err(end("garbled"))
            }
        }
    }

    fn doh(
        &mut self,
        resolver: &str,
        hello: Hello,
        trust: &Trust,
        name: &str,
        kind: Kind,
    ) -> Result<(), End> {
        let question = Self::question(name, kind)?;
        let mut secure = self.secure(resolver, hello, trust)?;
        let head = format!(
            "POST /dns-query HTTP/1.1\r\nHost: {resolver}\r\nContent-Type: application/dns-message\r\n\
             Accept: application/dns-message\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
            question.len()
        );
        self.say(&mut secure, &[head.as_bytes(), &question].concat())?;
        let body = self.http_answer(&mut Reader::Tls(&mut secure), MESSAGE)?;
        self.told(&question, &body)
    }

    fn http(&mut self, host: &str) -> Result<(), End> {
        let mut tcp = self.tcp()?;
        self.send(&mut tcp, request("GET /hello", host, "").as_bytes())?;
        self.http_answer(&mut Reader::Tcp(&mut tcp), KEPT).map(drop)
    }

    fn tls(&mut self, name: &str, hello: Hello, ask: Ask) -> Result<(), End> {
        let trust = Trust::Key(self.settings.key.clone());
        let mut secure = self.secure(name, hello, &trust)?;
        match ask {
            Ask::Short => self.say(&mut secure, request("GET /hello", name, "").as_bytes())?,
            Ask::Down(bytes) => {
                self.curve = Curve::Down(bytes);
                self.say(
                    &mut secure,
                    request(&format!("GET /bytes/{bytes}"), name, "").as_bytes(),
                )?;
            }
            Ask::Up(bytes) => return self.upload(secure, name, bytes),
        }
        self.http_answer(&mut Reader::Tls(&mut secure), KEPT)
            .map(drop)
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
        let mut sending = secure.tcp.0.try_clone()?;
        let sent = AtomicU64::new(0);
        let answered = std::thread::scope(|scope| {
            scope.spawn(|| {
                let mut left = data.as_slice();
                while !left.is_empty() {
                    match sending.write(left) {
                        Ok(size) if size > 0 => {
                            sent.fetch_add(size as u64, Ordering::Relaxed);
                            left = &left[size..];
                        }
                        _ => break,
                    }
                }
            });
            let answered = self
                .http_answer(&mut Reader::Tls(&mut secure), KEPT)
                .map(drop);
            // Wakes the sender when the answer ended first.
            let _ = secure.tcp.0.shutdown(std::net::Shutdown::Both);
            answered
        });
        self.went.sent += sent.into_inner();
        answered
    }

    /// A TLS connection whose handshake is done.
    fn secure(&mut self, name: &str, hello: Hello, trust: &Trust) -> Result<Secure, End> {
        // What this phone cannot make is found before anything is sent.
        let config = Arc::new(
            client_config(trust, hello.shares, hello.ech_grease, &self.other_key)
                .map_err(|_| End::NotRun("socket"))?,
        );
        let shown = ServerName::try_from(name.to_owned()).map_err(|_| End::NotRun("socket"))?;
        // The library puts a hello's extensions in a new order each time. One whose name is its very last word cannot be
        // cut after it, and is made again.
        let (session, first, name_ends) = loop {
            let mut session = ClientConnection::new(Arc::clone(&config), shown.clone())?;
            let mut first = Vec::new();
            while session.wants_write() {
                session.write_tls(&mut first)?;
            }
            let ends = place(&first, name).map(|at| at + name.len());
            if hello.cut != Cut::AfterName || ends != Some(first.len()) {
                break (session, first, ends);
            }
        };
        let mut tcp = self.tcp()?;
        self.went.stage = "handshake";
        self.went.hello = first.len();
        self.went.name_ends = name_ends;
        if hello.preface > 0 {
            let mut preface = format!("PAD {:03}\n", hello.preface).into_bytes();
            preface.resize(usize::from(hello.preface), 0);
            self.send(&mut tcp, &preface)?;
            std::thread::sleep(CUT_PAUSE);
        }
        let mut secure = Secure {
            session,
            tcp,
            plain: Vec::new(),
            ended: false,
        };
        for (number, part) in cut(&first, name, hello.cut).iter().enumerate() {
            if number > 0 {
                std::thread::sleep(CUT_PAUSE);
            }
            self.send(&mut secure.tcp, part)?;
        }
        while secure.session.is_handshaking() {
            if secure.ended || !self.more(&mut secure)? {
                return Err(end("closed"));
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
        let mut buffer = vec![0; BUFFER];
        let size = self.receive(&mut secure.tcp, &mut buffer)?;
        if size == 0 {
            return Ok(false);
        }
        let mut data = &buffer[..size];
        while !data.is_empty() && !secure.ended {
            // After the peer's last word the session takes nothing more, however much comes: it is not looked at.
            secure.ended = secure.session.read_tls(&mut data)? == 0;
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

    /// The length an honest answer to this try has, or the most of one that is of any length.
    fn awaits(&self) -> Result<u64, u64> {
        match self.curve {
            Curve::None => Err(crate::budget::SHORT_ANSWER),
            Curve::Down(bytes) => Ok(bytes.into()),
            Curve::Up(bytes) => Ok(bytes.div_ceil(SINK_STEP).into()),
        }
    }

    /// Reads an HTTP answer whose length its head says, noting its bytes as they come; its body is given back when it
    /// is no longer than `keep`, else its beginning.
    fn http_answer(&mut self, from: &mut Reader<'_>, keep: usize) -> Result<Vec<u8>, End> {
        let mut head = Vec::new();
        let start = loop {
            if let Some(at) = head.windows(4).position(|four| four == b"\r\n\r\n") {
                break at + 4;
            }
            if head.len() > HEAD {
                return Err(end(MORE_THAN_ASKED));
            }
            if !from.read(self, &mut head)? {
                return Err(end("closed"));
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
            .ok_or_else(|| end("an answer without its length"))?;
        match self.awaits() {
            Ok(asked) if length != asked => return Err(end("an answer of another length")),
            Err(most) if length > most => return Err(end(MORE_THAN_ASKED)),
            _ => {}
        }
        let mut have = body.len() as u64;
        body.truncate(keep);
        loop {
            self.went.bytes = have.min(length);
            if let Curve::Up(asked) = self.curve {
                self.went.bytes = (self.went.bytes * u64::from(SINK_STEP)).min(asked.into());
                self.point(self.went.bytes);
            }
            if have >= length {
                break;
            }
            let mut next = Vec::new();
            if !from.read(self, &mut next)? {
                return Err(end("closed"));
            }
            have += next.len() as u64;
            body.extend_from_slice(&next[..next.len().min(keep - body.len())]);
        }
        from.tcp().finish()?;
        if length <= KEPT as u64 && !body.contains(&0) {
            self.went.said = Some(String::from_utf8_lossy(&body).trim().to_owned())
                .filter(|said| !said.is_empty());
        }
        Ok(body)
    }

    fn quic(&mut self, name: &str, bytes: Option<u32>) -> Result<(), End> {
        let trust = Trust::Key(self.settings.key.clone());
        let config = client_config(&trust, Shares::Small, false, &self.other_key)
            .map_err(|_| End::NotRun("socket"))?;
        let socket: UdpSocket = self.socket(Type::DGRAM, None)?.into();
        self.went.stage = "handshake";
        let question = bytes.map_or_else(|| "hello".into(), |bytes| format!("bytes {bytes}"));
        let limits = Limits {
            silence: self.settings.silence,
            until: self.bounds.until,
            bytes: self.bounds.bytes,
            reads: self.bounds.reads,
            answer: bytes.map_or(crate::budget::SHORT_ANSWER, u64::from),
        };
        let went = quic::ask(&socket, config, name, question.as_bytes(), &limits);
        self.went.sent = went.sent;
        self.went.received = went.received;
        self.went.datagrams = went.datagrams;
        self.went.bytes = went.answer;
        if went.handshake {
            self.went.stage = "answer";
        }
        if went.how != "done" {
            return Err(End::Network(short(&went.how)));
        }
        if bytes.is_none() {
            self.went.said = Some(String::from_utf8_lossy(&went.beginning).trim().to_owned());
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
        let mut buffer = vec![0; BUFFER];
        socket.set_read_timeout(Some(self.patience(late)?))?;
        let size = self.datagram_in(&socket, &mut buffer)?;
        self.went.bytes = size as u64;
        if buffer[..size] == data {
            Ok(())
        } else {
            Err(end("not an echo"))
        }
    }

    fn lines(&mut self, pause: Duration) -> Result<(), End> {
        let mut tcp = self.tcp()?;
        for number in 0..3 {
            if number == 2 {
                std::thread::sleep(
                    pause.min(self.bounds.until.saturating_duration_since(Instant::now())),
                );
            }
            let line = format!("ECHO {number}\n");
            self.send(&mut tcp, line.as_bytes())?;
            let mut have = 0;
            let mut buffer = [0; 100];
            while have < line.len() {
                match self.receive(&mut tcp, &mut buffer)? {
                    0 => return Err(end("closed")),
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
        let mut buffer = [0; 100];
        socket.set_read_timeout(Some(self.patience(Duration::ZERO)?))?;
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
                let mut buffer = vec![0; BUFFER];
                let size = trying.receive(tcp, &mut buffer)?;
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

    #[test]
    fn a_strangers_words_are_kept_short() {
        assert_eq!(short(&format!("a\nb{}", "x".repeat(500))).len(), WORDS);
        assert!(!short("a\u{1b}[31mb").contains('\u{1b}'));
    }
}
