//! The server name an app sends in the first message of a TLS connection, the `ClientHello`'s
//! `server_name` extension (RFC 8446 4.1.2, RFC 6066 3), read from the start of the app's byte stream
//! (W3). Nothing is decrypted: the `ClientHello` is sent in the clear. QUIC carries the same message in
//! its CRYPTO frames ([`crate::quic`]), read here once put together.
//!
//! With Encrypted Client Hello (ECH, the `encrypted_client_hello` extension) the name read is the
//! outer one: a provider's public name if the real name is hidden, or the real name if the extension is
//! only GREASE, as Chrome sends when it has no ECH configuration. The two look the same by design; the
//! engine tells them apart by the public names it saw in DNS answers.
//!
//! And a hello's **code** ([`code`], ADR 0061, decision 5): one number for what the program that made it can do, which every hello
//! of one TLS library in one setting has, whatever its server. An app whose open connections have many codes at one time carries
//! hellos that others made (`engine::passing`). It is the project's own, no published fingerprint's: a hash of the version, the
//! cipher suites in their order, which kinds of extension there are, in any order, and the groups, the signature algorithms and
//! the versions offered; all without GREASE (RFC 8701). **Not in it:** the server's name and whether there is one, the random
//! number, the session's id, keys, tickets, ECH, the application's protocols and the padding: what names a server, a session or
//! a person, and what one library sends on one connection and not on the next.
//!
//! The bytes come from any app, so nothing here may panic or read outside the slice
//! (`fuzz_targets/tls.rs`).

/// The most bytes of a stream looked at before giving up: a `ClientHello` with post-quantum key shares
/// spans more than one TCP segment, but fits in this.
pub const MAX_HELLO: usize = 16 * 1024;

/// The `extension_type` of `encrypted_client_hello`.
const ECH: usize = 0xfe0d;

/// What a `ClientHello` says about its server.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Hello {
    /// The server name, in lower case: with ECH, the outer one.
    pub name: String,
    /// Whether the hello offers ECH: a real one or GREASE.
    pub ech: bool,
}

/// What the start of a stream says about its server name.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum ServerName {
    /// The hello, with its name.
    Found(Hello),
    /// The stream is TLS but names no server, or it is not TLS at all.
    None,
    /// More bytes are needed to tell.
    Incomplete,
}

fn u16_at(bytes: &[u8], at: usize) -> Option<usize> {
    Some(usize::from(u16::from_be_bytes([
        *bytes.get(at)?,
        *bytes.get(at.checked_add(1)?)?,
    ])))
}

/// Reads the server name from the start of a stream, which may still be incomplete.
#[must_use]
pub fn server_name(stream: &[u8]) -> ServerName {
    joined(stream).map_or_else(|not| not, |handshake| from_handshake(&handshake))
}

/// The code of the hello that a stream starts with, once it is whole.
#[must_use]
pub fn code(stream: &[u8]) -> Option<u64> {
    code_of_handshake(&joined(stream).ok()?)
}

/// The start of a stream's handshake, out of its records: as far as the hello, or as far as it came.
fn joined(stream: &[u8]) -> Result<Vec<u8>, ServerName> {
    // A TLS record: handshake (22), a 1.x version, its length.
    match stream {
        [] => return Err(ServerName::Incomplete),
        [22, ..] => {}
        _ => return Err(ServerName::None),
    }
    if stream.len() < 5 {
        return Err(ServerName::Incomplete);
    }
    if stream[1] != 3 {
        return Err(ServerName::None);
    }
    // The handshake message may span several records; join their bodies.
    let mut handshake = Vec::new();
    let mut at = 0;
    while at + 5 <= stream.len() && handshake.len() < MAX_HELLO {
        if stream[at] != 22 || stream[at + 1] != 3 {
            return Err(ServerName::None);
        }
        let length = u16_at(stream, at + 3).unwrap_or(0);
        let end = at + 5 + length;
        let Some(body) = stream.get(at + 5..end.min(stream.len())) else {
            return Err(ServerName::None);
        };
        handshake.extend_from_slice(body);
        if end > stream.len() {
            break;
        }
        at = end;
        if hello_length(&handshake).is_some_and(|needed| handshake.len() >= needed) {
            break;
        }
    }
    Ok(handshake)
}

/// Reads the server name from the start of a stream of handshake messages, which may still be
/// incomplete: TLS's record bodies joined, or QUIC's CRYPTO frames in order.
#[must_use]
pub fn from_handshake(handshake: &[u8]) -> ServerName {
    match hello_length(handshake) {
        _ if handshake.len() < 4 => ServerName::Incomplete,
        None => ServerName::None,
        Some(needed) if handshake.len() < needed => {
            if needed > MAX_HELLO {
                ServerName::None
            } else {
                ServerName::Incomplete
            }
        }
        Some(needed) => {
            client_hello(&handshake[4..needed]).map_or(ServerName::None, ServerName::Found)
        }
    }
}

/// The length of a `ClientHello` handshake message, header included, or `None` if it is another message.
fn hello_length(handshake: &[u8]) -> Option<usize> {
    if handshake.len() < 4 {
        return Some(4);
    }
    if handshake[0] != 1 {
        return None;
    }
    let length = usize::from(handshake[1]) << 16
        | usize::from(handshake[2]) << 8
        | usize::from(handshake[3]);
    Some(4 + length)
}

/// The cipher suites of a `ClientHello` body, and its extensions, each its kind, its length and its data.
fn parts(hello: &[u8]) -> Option<(&[u8], &[u8])> {
    // Version (2) and random (32), then the session id, cipher suites and compression methods.
    let mut at = 34;
    at += 1 + usize::from(*hello.get(at)?);
    let suites = at + 2;
    at += 2 + u16_at(hello, at)?;
    let suites = hello.get(suites..at)?;
    at += 1 + usize::from(*hello.get(at)?);
    let extensions_end = at.checked_add(2 + u16_at(hello, at)?)?;
    Some((suites, hello.get(at + 2..extensions_end)?))
}

/// The code of the `ClientHello` that `handshake`, a stream of handshake messages, starts with, once it is whole.
#[must_use]
pub fn code_of_handshake(handshake: &[u8]) -> Option<u64> {
    let hello = handshake.get(4..hello_length(handshake)?)?;
    let (suites, extensions) = parts(hello)?;
    let mut code = Code(1);
    code.add(u16_at(hello, 0)? as u64);
    code.list(suites);
    // In any order: some libraries send theirs in another one each time.
    let mut kinds = 0u64;
    let mut at = 0;
    while at + 4 <= extensions.len() {
        let kind = u16_at(extensions, at)?;
        let length = u16_at(extensions, at + 2)?;
        let data = extensions.get(at + 4..at + 4 + length)?;
        at += 4 + length;
        if is_grease(kind) || COMES_AND_GOES.contains(&kind) {
            continue;
        }
        let mut one = Code(1);
        one.add(kind as u64);
        match kind {
            // The groups and the signature algorithms, each list after its length in two bytes; the versions after one.
            10 | 13 => one.list(data.get(2..).unwrap_or_default()),
            43 => one.list(data.get(1..).unwrap_or_default()),
            _ => {}
        }
        kinds = kinds.wrapping_add(one.0);
    }
    code.add(kinds);
    Some(code.0)
}

/// A hash of numbers in their order. It has no key, and somebody could make two hellos of one code: who counts them hashes the
/// code with a key, and one who wants to be taken for another program can send its hello.
struct Code(u64);

impl Code {
    fn add(&mut self, number: u64) {
        let stirred = (self.0 ^ number).wrapping_mul(0x9E37_79B9_7F4A_7C15);
        self.0 = stirred ^ stirred >> 32;
    }

    /// Adds a list of numbers of two bytes.
    fn list(&mut self, list: &[u8]) {
        let list = list.as_chunks().0.iter().copied().map(u16::from_be_bytes);
        for number in list.filter(|&number| !is_grease(number.into())) {
            self.add(number.into());
        }
    }
}

/// The kinds of extension that a library sends on one connection and not on the next: the server's name, the application's
/// protocols and their settings (in both numbers that Chrome gave these), the padding, a ticket's key, early data, a cookie, and ECH.
const COMES_AND_GOES: [usize; 9] = [0, 16, 21, 41, 42, 44, 17_513, 17_613, ECH];

/// Whether a number is one of those that mean nothing and change each time (RFC 8701).
fn is_grease(number: usize) -> bool {
    number & 0x0f0f == 0x0a0a && number >> 8 == number & 0xff
}

/// The `host_name` of the `server_name` extension of a `ClientHello` body, and whether it offers ECH.
fn client_hello(hello: &[u8]) -> Option<Hello> {
    let (_, hello) = parts(hello)?;
    let (mut at, extensions_end) = (0, hello.len());
    let mut name = None;
    let mut ech = false;
    while at + 4 <= extensions_end {
        let kind = u16_at(hello, at)?;
        let length = u16_at(hello, at + 2)?;
        let data = hello.get(at + 4..at + 4 + length)?;
        at += 4 + length;
        match kind {
            // server_name: a list, each entry a type (0: host_name) and a name. Only the first counts.
            0 if name.is_none() => {
                let list_end = 2 + u16_at(data, 0)?;
                let mut entry = 2;
                while entry + 3 <= list_end.min(data.len()) {
                    let name_length = u16_at(data, entry + 1)?;
                    let host = data.get(entry + 3..entry + 3 + name_length)?;
                    if data[entry] == 0 {
                        name = Some(valid_name(host)?);
                        break;
                    }
                    entry += 3 + name_length;
                }
            }
            // An outer ECHClientHello starts with type 0; an inner one (1) is never sent in the clear.
            ECH => ech = data.first() == Some(&0),
            _ => {}
        }
    }
    Some(Hello { name: name?, ech })
}

/// A host name of printable ASCII without spaces, in lower case.
pub(crate) fn valid_name(name: &[u8]) -> Option<String> {
    if name.is_empty() || name.len() > 253 || !name.iter().all(u8::is_ascii_graphic) {
        return None;
    }
    Some(
        name.iter()
            .map(|b| char::from(b.to_ascii_lowercase()))
            .collect(),
    )
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;

    /// A minimal `ClientHello` handshake message for `name`, with the extension after another one, and
    /// an outer ECH extension after it if `ech`.
    pub(crate) fn handshake(name: &str, ech: bool) -> Vec<u8> {
        let mut body = vec![3, 3];
        body.extend_from_slice(&[7; 32]);
        body.extend_from_slice(&[0, 0, 2, 0x13, 0x01, 1, 0]);
        let mut extensions = vec![0, 43, 0, 3, 2, 3, 4];
        let entry_length = u16::try_from(name.len()).unwrap_or(0);
        extensions.extend_from_slice(&[0, 0]);
        extensions.extend_from_slice(&(entry_length + 5).to_be_bytes());
        extensions.extend_from_slice(&(entry_length + 3).to_be_bytes());
        extensions.push(0);
        extensions.extend_from_slice(&entry_length.to_be_bytes());
        extensions.extend_from_slice(name.as_bytes());
        if ech {
            // Type outer, a cipher suite, config id, an empty enc and a short payload, as GREASE has.
            extensions.extend_from_slice(&[0xfe, 0x0d, 0, 12, 0, 0, 1, 0, 1, 7, 0, 0, 0, 2, 1, 2]);
        }
        body.extend_from_slice(&u16::try_from(extensions.len()).unwrap_or(0).to_be_bytes());
        body.extend_from_slice(&extensions);
        let mut handshake = vec![1, 0];
        handshake.extend_from_slice(&u16::try_from(body.len()).unwrap_or(0).to_be_bytes());
        handshake.extend_from_slice(&body);
        handshake
    }

    /// [`handshake`] without ECH, split into records of at most `record` bytes.
    pub(crate) fn hello(name: &str, record: usize) -> Vec<u8> {
        records(&handshake(name, false), record)
    }

    /// The stream of `handshake`, in records of at most `record` bytes.
    fn records(handshake: &[u8], record: usize) -> Vec<u8> {
        let mut stream = Vec::new();
        for chunk in handshake.chunks(record) {
            stream.extend_from_slice(&[22, 3, 1]);
            stream.extend_from_slice(&u16::try_from(chunk.len()).unwrap_or(0).to_be_bytes());
            stream.extend_from_slice(chunk);
        }
        stream
    }

    /// A `ClientHello` handshake message with these cipher suites and extensions, each its kind and its data, and what names a
    /// session taken from `session`.
    fn made(session: u8, suites: &[u16], extensions: &[(u16, &[u8])]) -> Vec<u8> {
        let length = |n: usize| u16::try_from(n).unwrap_or(0).to_be_bytes();
        let mut body = vec![3, 3];
        body.extend_from_slice(&[session; 32]);
        body.extend_from_slice(&[2, session, session]);
        body.extend_from_slice(&length(suites.len() * 2));
        body.extend(suites.iter().flat_map(|suite| suite.to_be_bytes()));
        body.extend_from_slice(&[1, 0]);
        let mut all = Vec::new();
        for (kind, data) in extensions {
            all.extend_from_slice(&kind.to_be_bytes());
            all.extend_from_slice(&length(data.len()));
            all.extend_from_slice(data);
        }
        body.extend_from_slice(&length(all.len()));
        body.extend_from_slice(&all);
        let mut handshake = vec![1, 0];
        handshake.extend_from_slice(&length(body.len()));
        handshake.extend_from_slice(&body);
        handshake
    }

    /// A hello of one app's own server and nothing else, whose code is another's than [`handshake`]'s: for the engine's tests.
    pub(crate) fn nameless(record: usize) -> Vec<u8> {
        records(&made(1, &[0x1301, 0x1303], &[(43, &[2, 3, 4])]), record)
    }

    const GROUPS: (u16, &[u8]) = (10, &[0, 4, 0, 29, 0, 23]);
    const SIGNATURES: (u16, &[u8]) = (13, &[0, 4, 4, 3, 8, 4]);
    const VERSIONS: (u16, &[u8]) = (43, &[4, 3, 4, 3, 3]);
    const KEYS: (u16, &[u8]) = (51, &[0, 5, 0, 29, 0, 1, 9]);
    const SUITES: [u16; 3] = [0x1301, 0x1302, 0xc02b];

    /// A hello's code is the program's that made it: the same for another server, another session and another order of the
    /// extensions, with GREASE anywhere, and with what comes and goes; another for any change of what the program can do.
    #[test]
    fn a_hellos_code_is_its_librarys_not_its_servers() {
        let of = |suites: &[u16], extensions: &[(u16, &[u8])]| {
            code_of_handshake(&made(1, suites, extensions))
        };
        let plain = [GROUPS, SIGNATURES, VERSIONS, KEYS];
        let code = of(&SUITES, &plain);
        assert!(code.is_some());
        let name: (u16, &[u8]) = (0, &[0, 6, 0, 0, 3, b'a', b'.', b'b']);
        let another: (u16, &[u8]) = (0, &[0, 7, 0, 0, 4, b'c', b'.', b'd', b'e']);
        let grease: (u16, &[u8]) = (0x4a4a, &[]);
        let keys: (u16, &[u8]) = (51, &[0, 5, 0, 29, 0, 1, 77]);
        for (what, extensions) in [
            (
                "with a server's name",
                vec![name, GROUPS, SIGNATURES, VERSIONS, KEYS],
            ),
            (
                "with another's",
                vec![another, GROUPS, SIGNATURES, VERSIONS, KEYS],
            ),
            ("in another order", vec![KEYS, VERSIONS, GROUPS, SIGNATURES]),
            ("with other keys", vec![GROUPS, SIGNATURES, VERSIONS, keys]),
            (
                "with GREASE",
                vec![grease, GROUPS, SIGNATURES, VERSIONS, KEYS, (0xdada, &[0])],
            ),
            (
                "with GREASE in the lists",
                vec![
                    (10, &[0, 6, 0x1a, 0x1a, 0, 29, 0, 23]),
                    SIGNATURES,
                    (43, &[6, 0xfa, 0xfa, 3, 4, 3, 3]),
                    KEYS,
                ],
            ),
        ] {
            assert_eq!(of(&SUITES, &extensions), code, "{what}");
        }
        for kind in COMES_AND_GOES {
            let kind = u16::try_from(kind).unwrap_or(0);
            let more = [GROUPS, SIGNATURES, VERSIONS, KEYS, (kind, &[1, 2, 3, 4])];
            assert_eq!(of(&SUITES, &more), code, "with the extension {kind}");
        }
        assert_eq!(
            code_of_handshake(&made(2, &SUITES, &plain)),
            code,
            "another session"
        );
        assert_eq!(of(&[0x2a2a, 0x1301, 0x1302, 0xc02b], &plain), code);
        for (what, suites, extensions) in [
            ("a suite fewer", &SUITES[..2], plain.to_vec()),
            (
                "the suites in another order",
                &[0x1302, 0x1301, 0xc02b][..],
                plain.to_vec(),
            ),
            (
                "an extension more",
                &SUITES[..],
                [&plain[..], &[(23, &[])]].concat(),
            ),
            ("one fewer", &SUITES, plain[..3].to_vec()),
            (
                "another group",
                &SUITES,
                vec![(10, &[0, 4, 0, 29, 0, 24]), SIGNATURES, VERSIONS, KEYS],
            ),
            (
                "another signature",
                &SUITES,
                vec![GROUPS, (13, &[0, 4, 4, 3, 8, 5]), VERSIONS, KEYS],
            ),
            (
                "another version",
                &SUITES,
                vec![GROUPS, SIGNATURES, (43, &[2, 3, 4]), KEYS],
            ),
        ] {
            let other = of(suites, &extensions);
            assert!(other.is_some() && other != code, "{what}");
        }
        // Of any two extensions the code is another's.
        let kinds: Vec<u16> = (0..60)
            .filter(|&kind| !COMES_AND_GOES.contains(&kind.into()))
            .collect();
        let mut codes = std::collections::HashSet::new();
        for (i, &one) in kinds.iter().enumerate() {
            for &two in &kinds[..i] {
                let code = of(&SUITES, &[(one, &[]), (two, &[])]);
                assert!(codes.insert(code), "{one} and {two}");
            }
        }
        let mut older = made(1, &SUITES, &plain);
        older[5] = 1;
        assert!(code_of_handshake(&older).is_some_and(|older| Some(older) != code));
    }

    /// Only a whole hello has a code, the same from any records, with a name or none.
    #[test]
    fn a_code_is_of_a_whole_hello() {
        for stream in [hello("network.test", 20), nameless(20)] {
            let whole = code(&stream);
            assert!(whole.is_some());
            for cut in 0..stream.len() {
                assert_eq!(code(&stream[..cut]), None, "cut at {cut}");
            }
        }
        assert_eq!(code(&nameless(1000)), code(&nameless(20)));
        assert_ne!(code(&nameless(1000)), code(&hello("network.test", 1000)));
        assert_eq!(server_name(&nameless(1000)), ServerName::None);
        assert_eq!(code(b"GET / HTTP/1.1\r\n"), None);
        // An extension said to be longer than the hello: no code, as it has no name.
        let mut bad = made(1, &SUITES, &[GROUPS]);
        let at = bad.len() - 7;
        bad[at] = 9;
        assert_eq!(code_of_handshake(&bad), None);
    }

    #[test]
    fn reads_the_name_from_one_record_or_several() {
        let found = ServerName::Found(Hello {
            name: "network.test".into(),
            ech: false,
        });
        assert_eq!(server_name(&hello("Network.Test", 1000)), found);
        assert_eq!(server_name(&hello("network.test", 20)), found);
    }

    #[test]
    fn says_whether_the_hello_offers_ech() {
        assert_eq!(
            from_handshake(&handshake("public.example", true)),
            ServerName::Found(Hello {
                name: "public.example".into(),
                ech: true,
            })
        );
        let mut inner = handshake("public.example", true);
        let at = inner.len() - 12;
        assert_eq!(inner[at], 0, "the ECHClientHello's type");
        inner[at] = 1;
        assert_eq!(
            from_handshake(&inner),
            ServerName::Found(Hello {
                name: "public.example".into(),
                ech: false,
            })
        );
    }

    #[test]
    fn waits_for_more_and_gives_up_on_other_streams() {
        let stream = hello("network.test", 20);
        for cut in 0..stream.len() {
            assert_eq!(
                server_name(&stream[..cut]),
                ServerName::Incomplete,
                "cut at {cut}"
            );
        }
        assert_eq!(server_name(b"GET / HTTP/1.1\r\n"), ServerName::None);
        assert_eq!(server_name(b"SSH-2.0-OpenSSH_9.9\r\n"), ServerName::None);
        let mut bad = hello("network test", 1000);
        assert_eq!(server_name(&bad), ServerName::None);
        bad[0] = 23;
        assert_eq!(server_name(&bad), ServerName::None);
    }
}
