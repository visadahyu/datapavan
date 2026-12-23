// SPDX-License-Identifier: Apache-2.0
//! Runs a plan of tests from its standard input and writes what came of each, one JSON line a try, then one a pair of
//! arms. The lab's way to the library; `test_client.py` writes the plans.
//!
//! ```text
//! network-check < PLAN
//! ```
//!
//! A plan has one thing a line, its fields apart by tabs, each `key=value`:
//!
//! ```text
//! settings  seed= tries= spacing_ms= at_once= silence_ms= second_answer_ms= longest_try_ms= [arms_share_servers=true]
//!           caps=metered | unmetered | BYTES/SECONDS,... (the five tiers and the whole)
//! around    [captive_portal=] [validated=] [another_vpn=] [metered=] [roaming=] [private_dns=] [ipv4=] [ipv6=]
//! arm       label= tier= remote=ADDRESS:PORT kind= [control=LABEL] [follow=LABEL follow_ms=MS,...] [only_after=true]
//!           and what its kind needs: name= type= resolver= bytes= late_seconds= pause_ms= shares= cut= ech_grease=
//!           preface=
//! ```
//!
//! Every number must be there: none has a value of its own here. `LAB_CERTIFICATE` names the server's certificate, whose
//! key alone is trusted, `LAB_CA` the authorities for the encrypted resolver.

use std::collections::BTreeMap;
use std::fmt::{Display, Write as _};
use std::io::Read;
use std::process::ExitCode;
use std::str::FromStr;
use std::sync::Mutex;
use std::sync::atomic::AtomicBool;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use datapavan_network_check::around::Around;
use datapavan_network_check::dns::{Answer, Kind, NAT64_NAME, nat64_prefix};
use datapavan_network_check::path::Direct;
use datapavan_network_check::plan::{
    Arm, Ask, Cap, Caps, Cut, Follow, Hello, Settings, TIERS, What,
};
use datapavan_network_check::run::{Summary, run, summary};
use datapavan_network_check::tls::{Shares, key_of};
use datapavan_network_check::tries::Try;
use rustls::pki_types::CertificateDer;
use rustls::pki_types::pem::PemObject;

type Failure = Box<dyn std::error::Error + Send + Sync>;

/// One line of the plan, whose every field must be asked for.
struct Fields {
    what: String,
    left: BTreeMap<String, String>,
}

impl Fields {
    fn new(what: &str, fields: &[&str]) -> Result<Self, Failure> {
        let mut left = BTreeMap::new();
        for field in fields {
            let (key, value) = field
                .split_once('=')
                .ok_or_else(|| format!("{what}: {field:?} is no key=value"))?;
            if left.insert(key.to_owned(), value.to_owned()).is_some() {
                return Err(format!("{what}: {key} twice").into());
            }
        }
        Ok(Self {
            what: what.into(),
            left,
        })
    }

    fn maybe(&mut self, key: &str) -> Option<String> {
        self.left.remove(key)
    }

    fn text(&mut self, key: &str) -> Result<String, Failure> {
        self.maybe(key)
            .ok_or_else(|| format!("{}: no {key}", self.what).into())
    }

    fn read<T: FromStr>(&self, key: &str, value: &str) -> Result<T, Failure> {
        value
            .parse()
            .map_err(|_| format!("{}: {key}={value} cannot be read", self.what).into())
    }

    fn number<T: FromStr>(&mut self, key: &str) -> Result<T, Failure> {
        let value = self.text(key)?;
        self.read(key, &value)
    }

    fn milliseconds(&mut self, key: &str) -> Result<Duration, Failure> {
        Ok(Duration::from_millis(self.number(key)?))
    }

    fn flag(&mut self, key: &str) -> Result<Option<bool>, Failure> {
        self.maybe(key)
            .map(|value| self.read(key, &value))
            .transpose()
    }

    /// One of a few words, the first when there is none.
    fn word<T: Copy>(&mut self, key: &str, words: &[(&str, T)]) -> Result<T, Failure> {
        let value = self.maybe(key).unwrap_or_else(|| words[0].0.to_owned());
        let found = words.iter().find(|(word, _)| *word == value);
        found
            .map(|(_, meant)| *meant)
            .ok_or_else(|| format!("{}: unknown {key} {value}", self.what).into())
    }

    fn end(self) -> Result<(), Failure> {
        match self.left.keys().next() {
            Some(key) => Err(format!("{}: unknown {key}", self.what).into()),
            None => Ok(()),
        }
    }
}

const KINDS: [(&str, Kind); 2] = [("A", Kind::A), ("AAAA", Kind::Aaaa)];
const TIER_NAMES: [&str; 5] = ["dns", "name", "address", "udp", "transfer"];

fn caps(text: &str) -> Result<Caps, Failure> {
    match text {
        "metered" => return Ok(Caps::METERED),
        "unmetered" => return Ok(Caps::UNMETERED),
        _ => {}
    }
    let cap = |pair: &str| {
        let (bytes, seconds) = pair.split_once('/')?;
        Some(Cap {
            bytes: bytes.parse().ok()?,
            time: Duration::from_secs(seconds.parse().ok()?),
        })
    };
    let all: Option<Vec<Cap>> = text.split(',').map(cap).collect();
    let all: [Cap; 6] = all
        .unwrap_or_default()
        .try_into()
        .map_err(|_| "caps: six pairs of bytes/seconds")?;
    let [dns, name, address, udp, transfer, whole] = all;
    Ok(Caps {
        tiers: [dns, name, address, udp, transfer],
        whole,
    })
}

fn hello(words: &mut Fields) -> Result<Hello, Failure> {
    Ok(Hello {
        shares: words.word(
            "shares",
            &[("small", Shares::Small), ("large", Shares::Large)],
        )?,
        cut: words.word(
            "cut",
            &[
                ("whole", Cut::Whole),
                ("inside-name", Cut::InsideName),
                ("after-name", Cut::AfterName),
                ("records", Cut::Records),
            ],
        )?,
        ech_grease: words.flag("ech_grease")?.unwrap_or(false),
        preface: words
            .maybe("preface")
            .map_or(Ok(0), |size| words.read("preface", &size))?,
    })
}

fn what(words: &mut Fields, authorities: &[CertificateDer<'static>]) -> Result<What, Failure> {
    let kind = words.text("kind")?;
    Ok(match kind.as_str() {
        "dns" | "dns-tcp" => What::Dns {
            name: words.text("name")?,
            kind: words.word("type", &KINDS)?,
            tcp: kind == "dns-tcp",
        },
        "doh" => What::Doh {
            resolver: words.text("resolver")?,
            hello: hello(words)?,
            authorities: authorities.to_vec(),
            name: words.text("name")?,
            kind: words.word("type", &KINDS)?,
        },
        "tls" => What::Tls {
            name: words.text("name")?,
            hello: hello(words)?,
            ask: Ask::Short,
        },
        "down" => What::Tls {
            name: words.text("name")?,
            hello: hello(words)?,
            ask: Ask::Down(words.number("bytes")?),
        },
        "up" => What::Tls {
            name: words.text("name")?,
            hello: hello(words)?,
            ask: Ask::Up(words.number("bytes")?),
        },
        "http" => What::Http {
            host: words.text("name")?,
        },
        "quic" => What::Quic {
            name: words.text("name")?,
            bytes: words
                .maybe("bytes")
                .map(|bytes| words.read("bytes", &bytes))
                .transpose()?,
        },
        "datagram" => What::Datagram {
            size: words.number("bytes")?,
            late: Duration::from_secs(words.number("late_seconds")?),
        },
        "lines" => What::Lines {
            pause: words.milliseconds("pause_ms")?,
        },
        "ping" => What::Ping,
        other => return Err(format!("{}: unknown kind {other}", words.what).into()),
    })
}

fn arm(mut words: Fields, authorities: &[CertificateDer<'static>]) -> Result<Arm, Failure> {
    let label = words.text("label")?;
    words.what.clone_from(&label);
    let tier = words.text("tier")?;
    let tier = TIER_NAMES
        .iter()
        .zip(TIERS)
        .find_map(|(name, meant)| (*name == tier).then_some(meant))
        .ok_or_else(|| format!("{label}: unknown tier {tier}"))?;
    let follow = match words.maybe("follow") {
        None => None,
        Some(arm) => {
            let delays = words.text("follow_ms")?;
            let delays: Result<Vec<u64>, _> = delays
                .split(',')
                .map(|delay| words.read("follow_ms", delay))
                .collect();
            Some(Follow {
                arm,
                delays: delays?.into_iter().map(Duration::from_millis).collect(),
            })
        }
    };
    let arm = Arm {
        tier,
        remote: words.number("remote")?,
        control: words.maybe("control"),
        follow,
        only_after: words.flag("only_after")?.unwrap_or(false),
        what: what(&mut words, authorities)?,
        label,
    };
    words.end()?;
    Ok(arm)
}

fn around(mut words: Fields) -> Result<Around, Failure> {
    let around = Around {
        captive_portal: words.flag("captive_portal")?,
        validated: words.flag("validated")?,
        another_vpn: words.flag("another_vpn")?,
        metered: words.flag("metered")?,
        roaming: words.flag("roaming")?,
        private_dns: words.flag("private_dns")?,
        nat64: None,
        ipv4: words.flag("ipv4")?,
        ipv6: words.flag("ipv6")?,
    };
    words.end()?;
    Ok(around)
}

/// One JSON object, written as it is built.
struct Object(String);

impl Object {
    fn new() -> Self {
        Self("{".into())
    }

    /// A value that is JSON as it stands: a number, `true`, `null`, or what another of these wrote.
    fn plain(mut self, key: &str, value: impl Display) -> Self {
        let comma = if self.0.len() > 1 { ", " } else { "" };
        let _ = write!(self.0, "{comma}{}: {value}", quoted(key));
        self
    }

    fn text(self, key: &str, value: &str) -> Self {
        self.plain(key, quoted(value))
    }

    fn maybe<T>(
        self,
        key: &str,
        value: Option<T>,
        put: impl FnOnce(Self, &str, T) -> Self,
    ) -> Self {
        match value {
            Some(value) => put(self, key, value),
            None => self,
        }
    }

    fn or_null(self, key: &str, value: Option<impl Display>) -> Self {
        match value {
            Some(value) => self.plain(key, value),
            None => self.plain(key, "null"),
        }
    }

    fn end(mut self) -> String {
        self.0.push('}');
        self.0
    }
}

/// A JSON string: whatever a stranger wrote stays inside it.
fn quoted(text: &str) -> String {
    let mut out = String::with_capacity(text.len() + 2);
    out.push('"');
    for sign in text.chars() {
        match sign {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            sign if sign.is_control() || matches!(sign, '\u{2028}' | '\u{2029}') => {
                let _ = write!(out, "\\u{:04x}", u32::from(sign));
            }
            sign => out.push(sign),
        }
    }
    out.push('"');
    out
}

fn list(items: impl Iterator<Item = String>) -> String {
    format!("[{}]", items.collect::<Vec<_>>().join(", "))
}

fn ms(time: Duration) -> String {
    let tenths = (time.as_micros() + 50) / 100;
    format!("{}.{}", tenths / 10, tenths % 10)
}

fn answer(line: Object, answer: &Answer) -> Object {
    line.plain("rcode", answer.rcode).plain(
        "addresses",
        list(
            answer
                .addresses
                .iter()
                .map(|address| quoted(&address.to_string())),
        ),
    )
}

fn try_line(went: &Try, arms: &[Arm]) -> String {
    let line = Object::new()
        .text("try", &went.label)
        .plain("round", went.round)
        .plain("at_ms", ms(went.at))
        .text("how", &went.how);
    let Some(arm) = arms.iter().find(|arm| arm.label == went.label) else {
        return line.end();
    };
    let line = line
        .plain("family", if arm.remote.is_ipv4() { 4 } else { 6 })
        .maybe("after", went.after.as_deref(), Object::text);
    if let Some(why) = went.not_run {
        return line.text("why", why).end();
    }
    let mut line = line
        .plain("ms", ms(went.took))
        .text("stage", went.stage)
        .plain("cport", went.port)
        .plain("sent", went.sent)
        .plain("wire", went.received);
    if !matches!(arm.what, What::Dns { .. } | What::Doh { .. }) {
        line = line.plain("bytes", went.bytes);
    }
    if went.hello > 0 {
        line = line
            .plain("hello", went.hello)
            .or_null("name_ends", went.name_ends);
    }
    line = line.maybe("status", went.status, Object::plain).maybe(
        "said",
        went.said.as_deref(),
        Object::text,
    );
    if let Some(found) = &went.answer {
        line = answer(line, found);
        if let What::Dns { name, .. } | What::Doh { name, .. } = &arm.what
            && name == NAT64_NAME
        {
            let prefix = nat64_prefix(&found.addresses)
                .map(|(at, length)| quoted(&format!("{at}/{length}")));
            line = line.or_null("nat64", prefix);
        }
    }
    if let Some(second) = &went.second {
        line = line.plain("late", answer(Object::new(), second).end());
    }
    if went.garbled > 0 {
        line = line.plain("garbled", went.garbled);
    }
    if !went.curve.is_empty() {
        line = line.plain(
            "curve",
            list(
                went.curve
                    .iter()
                    .map(|(at, bytes)| format!("[{}, {bytes}]", ms(*at))),
            ),
        );
    }
    line.end()
}

fn summary_line(found: &Summary) -> String {
    let ended = found
        .ended
        .iter()
        .fold(Object::new(), |line, (how, count)| line.plain(how, count));
    Object::new()
        .text("label", &found.label)
        .plain("tries", found.tries)
        .plain("done", found.done)
        .plain("not_run", found.not_run)
        .plain("ended", ended.end())
        .or_null("first_ms", found.first.map(ms))
        .or_null("last_ms", found.last.map(ms))
        .end()
}

fn head(settings: &Settings, around: &Around) -> String {
    let facts = [
        ("captive_portal", around.captive_portal),
        ("validated", around.validated),
        ("another_vpn", around.another_vpn),
        ("metered", around.metered),
        ("roaming", around.roaming),
        ("private_dns", around.private_dns),
        ("ipv4", around.ipv4),
        ("ipv6", around.ipv6),
    ];
    let known = facts
        .iter()
        .fold(Object::new(), |line, (key, fact)| line.or_null(key, *fact));
    let now = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default();
    let run = Object::new()
        // The tries' times count from here.
        .plain("unix_ms", now.as_millis())
        .plain("seed", settings.seed)
        .plain("tries", settings.tries)
        .plain("spacing_ms", ms(settings.spacing))
        .plain("at_once", settings.at_once)
        .plain("silence_ms", ms(settings.silence))
        .plain("longest_try_ms", ms(settings.longest_try))
        .or_null("forbidden", around.forbids().map(quoted))
        .plain("around", known.end());
    Object::new().plain("run", run.end()).end()
}

fn go() -> Result<(), Failure> {
    let mut text = String::new();
    std::io::stdin().read_to_string(&mut text)?;
    let certificate = CertificateDer::from_pem_file(std::env::var("LAB_CERTIFICATE")?)?;
    let authorities =
        CertificateDer::pem_file_iter(std::env::var("LAB_CA")?)?.collect::<Result<Vec<_>, _>>()?;
    let (mut settings, mut facts, mut arms) = (None, Around::default(), Vec::new());
    for line in text.lines().filter(|line| !line.is_empty()) {
        let mut parts = line.split('\t');
        let what = parts.next().unwrap_or_default();
        let mut words = Fields::new(what, &parts.collect::<Vec<_>>())?;
        match what {
            "settings" => {
                settings = Some(Settings {
                    seed: words.number("seed")?,
                    tries: words.number("tries")?,
                    spacing: words.milliseconds("spacing_ms")?,
                    at_once: words.number("at_once")?,
                    silence: words.milliseconds("silence_ms")?,
                    longest_try: words.milliseconds("longest_try_ms")?,
                    second_answer: words.milliseconds("second_answer_ms")?,
                    caps: caps(&words.text("caps")?)?,
                    key: key_of(&certificate)?,
                    arms_share_servers: words.flag("arms_share_servers")?.unwrap_or(false),
                });
                words.end()?;
            }
            "around" => facts = around(words)?,
            "arm" => arms.push(arm(words, &authorities)?),
            other => return Err(format!("unknown line {other}").into()),
        }
    }
    let settings = settings.ok_or("no settings")?;

    println!("{}", head(&settings, &facts));
    if facts.forbids().is_some() {
        return Ok(());
    }
    let tries = Mutex::new(Vec::new());
    let spent = run(
        &arms,
        &settings,
        &facts,
        &Direct,
        &AtomicBool::new(false),
        &|went| {
            println!("{}", try_line(&went, &arms));
            if let Ok(mut tries) = tries.lock() {
                tries.push(went);
            }
        },
    )?;
    let tries = tries.into_inner()?;
    for arm in arms.iter().filter(|arm| !arm.only_after) {
        let of = |label: &str, after| summary_line(&summary(label, after, &tries));
        let line = Object::new()
            .plain("summary", of(&arm.label, None))
            .maybe("control", arm.control.as_deref(), |line, key, label| {
                line.plain(key, of(label, None))
            })
            .maybe("after", arm.follow.as_ref(), |line, key, follow| {
                line.plain(key, of(&follow.arm, Some(&arm.label)))
            });
        println!("{}", line.end());
    }
    let of_tiers = TIER_NAMES
        .iter()
        .zip(TIERS)
        .fold(Object::new(), |line, (name, tier)| {
            let (bytes, time) = (spent.bytes[tier as usize], spent.time[tier as usize]);
            line.plain(
                name,
                Object::new()
                    .plain("bytes", bytes)
                    .plain("ms", ms(time))
                    .end(),
            )
        });
    println!("{}", Object::new().plain("spent", of_tiers.end()).end());
    Ok(())
}

fn main() -> ExitCode {
    match go() {
        Ok(()) => ExitCode::SUCCESS,
        Err(error) => {
            eprintln!("network-check: {error}");
            ExitCode::FAILURE
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_strangers_words_stay_inside_their_string() {
        assert_eq!(
            quoted("a\"b\\c\nd\u{2028}\u{e9}"),
            "\"a\\\"b\\\\c\\u000ad\\u2028\u{e9}\""
        );
        let line = Object::new()
            .text("said", "\", \"how\": \"done")
            .plain("n", 1)
            .or_null("x", None::<u8>)
            .end();
        assert_eq!(
            line,
            r#"{"said": "\", \"how\": \"done", "n": 1, "x": null}"#
        );
        assert_eq!(ms(Duration::from_micros(12_345)), "12.3");
        assert_eq!(ms(Duration::from_micros(50)), "0.1");
    }
}
