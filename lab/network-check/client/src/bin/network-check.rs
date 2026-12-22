// SPDX-License-Identifier: Apache-2.0
//! Runs a plan of tests from its standard input and writes what came of each, one JSON line a try, then one a pair of
//! arms. The lab's way to the library; `test_client.py` writes the plans.
//!
//! ```text
//! network-check < PLAN
//! ```
//!
//! A plan: `settings` (seed, tries, `spacing_ms`, `at_once`, `silence_ms`, `second_answer_ms`, `arms_share_servers`,
//! `caps`: "metered", "unmetered" or a list of five and the whole, each `[bytes, seconds]`), `around` and `arms`. Every
//! number must be there: none has a value of its own here. `LAB_CERTIFICATE` names the server's certificate, whose key
//! alone is trusted, `LAB_CA` the authorities for the encrypted resolver.

use std::io::Read;
use std::process::ExitCode;
use std::sync::Mutex;
use std::sync::atomic::AtomicBool;
use std::time::Duration;

use datapavan_network_check::around::Around;
use datapavan_network_check::dns::{Kind, NAT64_NAME, nat64_prefix};
use datapavan_network_check::path::Direct;
use datapavan_network_check::plan::{
    Arm, Ask, Cap, Caps, Cut, Follow, Hello, Settings, TIERS, Tier, What,
};
use datapavan_network_check::run::{Summary, run, summary};
use datapavan_network_check::tls::{Shares, key_of};
use datapavan_network_check::tries::Try;
use rustls::pki_types::CertificateDer;
use rustls::pki_types::pem::PemObject;
use serde_json::{Map, Value, json};

type Failure = Box<dyn std::error::Error + Send + Sync>;

/// One object of the plan, whose every key must be asked for.
struct Object {
    what: String,
    fields: Map<String, Value>,
}

impl Object {
    fn new(what: &str, value: Value) -> Result<Self, Failure> {
        match value {
            Value::Object(fields) => Ok(Self {
                what: what.into(),
                fields,
            }),
            _ => Err(format!("{what} is no object").into()),
        }
    }

    fn take(&mut self, key: &str) -> Result<Value, Failure> {
        self.fields
            .remove(key)
            .ok_or_else(|| format!("{}: no {key}", self.what).into())
    }

    fn number(&mut self, key: &str) -> Result<u64, Failure> {
        self.take(key)?
            .as_u64()
            .ok_or_else(|| format!("{}: {key} is no number", self.what).into())
    }

    fn text(&mut self, key: &str) -> Result<String, Failure> {
        match self.take(key)? {
            Value::String(text) => Ok(text),
            _ => Err(format!("{}: {key} is no text", self.what).into()),
        }
    }

    fn text_or(&mut self, key: &str, or: &str) -> Result<String, Failure> {
        if self.fields.contains_key(key) {
            self.text(key)
        } else {
            Ok(or.into())
        }
    }

    fn flag(&mut self, key: &str) -> Result<Option<bool>, Failure> {
        match self.fields.remove(key) {
            None | Some(Value::Null) => Ok(None),
            Some(Value::Bool(flag)) => Ok(Some(flag)),
            Some(_) => Err(format!("{}: {key} is neither true nor false", self.what).into()),
        }
    }

    fn end(self) -> Result<(), Failure> {
        match self.fields.keys().next() {
            Some(key) => Err(format!("{}: unknown {key}", self.what).into()),
            None => Ok(()),
        }
    }
}

fn milliseconds(count: u64) -> Duration {
    Duration::from_millis(count)
}

fn cap(value: &Value) -> Option<Cap> {
    let [bytes, seconds] = value.as_array()?.as_slice() else {
        return None;
    };
    Some(Cap {
        bytes: bytes.as_u64()?,
        time: Duration::from_secs(seconds.as_u64()?),
    })
}

fn caps(value: &Value) -> Result<Caps, Failure> {
    match value.as_str() {
        Some("metered") => return Ok(Caps::METERED),
        Some("unmetered") => return Ok(Caps::UNMETERED),
        _ => {}
    }
    let all: Option<Vec<Cap>> = value
        .as_array()
        .and_then(|all| all.iter().map(cap).collect());
    let all: [Cap; 6] = all
        .unwrap_or_default()
        .try_into()
        .map_err(|_| "caps: six pairs of bytes and seconds")?;
    let [dns, name, address, udp, transfer, whole] = all;
    Ok(Caps {
        tiers: [dns, name, address, udp, transfer],
        whole,
    })
}

fn kind(words: &mut Object) -> Result<Kind, Failure> {
    match words.text("type")?.as_str() {
        "A" => Ok(Kind::A),
        "AAAA" => Ok(Kind::Aaaa),
        other => Err(format!("{}: unknown type {other}", words.what).into()),
    }
}

fn size(words: &mut Object, key: &str) -> Result<u32, Failure> {
    Ok(u32::try_from(words.number(key)?)?)
}

fn hello(words: &mut Object) -> Result<Hello, Failure> {
    let shares = match words.text_or("shares", "small")?.as_str() {
        "small" => Shares::Small,
        "large" => Shares::Large,
        other => return Err(format!("{}: unknown shares {other}", words.what).into()),
    };
    let cut = match words.text_or("cut", "whole")?.as_str() {
        "whole" => Cut::Whole,
        "inside-name" => Cut::InsideName,
        "after-name" => Cut::AfterName,
        "records" => Cut::Records,
        other => return Err(format!("{}: unknown cut {other}", words.what).into()),
    };
    let preface = if words.fields.contains_key("preface") {
        size(words, "preface")?
    } else {
        0
    };
    let ech_grease = words.flag("ech_grease")?.unwrap_or(false);
    Ok(Hello {
        shares,
        cut,
        ech_grease,
        preface: u16::try_from(preface)?,
    })
}

fn what(words: &mut Object, authorities: &[CertificateDer<'static>]) -> Result<What, Failure> {
    Ok(match words.text("kind")?.as_str() {
        "dns" => What::Dns {
            name: words.text("name")?,
            kind: kind(words)?,
            tcp: false,
        },
        "dns-tcp" => What::Dns {
            name: words.text("name")?,
            kind: kind(words)?,
            tcp: true,
        },
        "doh" => What::Doh {
            resolver: words.text("resolver")?,
            hello: hello(words)?,
            authorities: authorities.to_vec(),
            name: words.text("name")?,
            kind: kind(words)?,
        },
        "tls" => What::Tls {
            name: words.text("name")?,
            hello: hello(words)?,
            ask: Ask::Short,
        },
        "down" => What::Tls {
            name: words.text("name")?,
            hello: hello(words)?,
            ask: Ask::Down(size(words, "bytes")?),
        },
        "up" => What::Tls {
            name: words.text("name")?,
            hello: hello(words)?,
            ask: Ask::Up(size(words, "bytes")?),
        },
        "http" => What::Http {
            host: words.text("name")?,
        },
        "quic" => What::Quic {
            name: words.text("name")?,
            bytes: if words.fields.contains_key("bytes") {
                Some(size(words, "bytes")?)
            } else {
                None
            },
        },
        "datagram" => What::Datagram {
            size: u16::try_from(size(words, "bytes")?)?,
            late: Duration::from_secs(words.number("late_seconds")?),
        },
        "lines" => What::Lines {
            pause: milliseconds(words.number("pause_ms")?),
        },
        "ping" => What::Ping,
        other => return Err(format!("{}: unknown kind {other}", words.what).into()),
    })
}

fn arm(value: Value, authorities: &[CertificateDer<'static>]) -> Result<Arm, Failure> {
    let mut words = Object::new("an arm", value)?;
    let label = words.text("label")?;
    words.what.clone_from(&label);
    let tier = match words.text("tier")?.as_str() {
        "dns" => Tier::Dns,
        "name" => Tier::Name,
        "address" => Tier::Address,
        "udp" => Tier::Udp,
        "transfer" => Tier::Transfer,
        other => return Err(format!("{label}: unknown tier {other}").into()),
    };
    let follow = match words.fields.remove("follow") {
        None => None,
        Some(value) => {
            let mut follow = Object::new("follow", value)?;
            let delays = follow.take("delays_ms")?;
            let delays: Option<Vec<u64>> = delays
                .as_array()
                .and_then(|all| all.iter().map(Value::as_u64).collect());
            let arm = follow.text("arm")?;
            follow.end()?;
            Some(Follow {
                arm,
                delays: delays
                    .ok_or("follow: delays_ms is no list")?
                    .into_iter()
                    .map(milliseconds)
                    .collect(),
            })
        }
    };
    let control = if words.fields.contains_key("control") {
        Some(words.text("control")?)
    } else {
        None
    };
    let arm = Arm {
        tier,
        remote: words.text("remote")?.parse()?,
        control,
        follow,
        only_after: words.flag("only_after")?.unwrap_or(false),
        what: what(&mut words, authorities)?,
        label,
    };
    words.end()?;
    Ok(arm)
}

fn around(value: Option<Value>) -> Result<Around, Failure> {
    let mut words = Object::new("around", value.unwrap_or_else(|| json!({})))?;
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

fn ms(time: Duration) -> f64 {
    (time.as_secs_f64() * 10000.0).round() / 10.0
}

fn try_line(went: &Try, arms: &[Arm]) -> Value {
    let mut line = json!({
        "try": went.label, "round": went.round, "at_ms": ms(went.at), "how": went.how,
    });
    let Some(arm) = arms.iter().find(|arm| arm.label == went.label) else {
        return line;
    };
    line["family"] = json!(if arm.remote.is_ipv4() { 4 } else { 6 });
    if let Some(after) = &went.after {
        line["after"] = json!(after);
    }
    if let Some(why) = went.not_run {
        line["why"] = json!(why);
        return line;
    }
    line["ms"] = json!(ms(went.took));
    line["stage"] = json!(went.stage);
    line["cport"] = json!(went.port);
    line["sent"] = json!(went.sent);
    line["wire"] = json!(went.received);
    if let What::Tls { .. }
    | What::Http { .. }
    | What::Quic { .. }
    | What::Datagram { .. }
    | What::Lines { .. }
    | What::Ping = arm.what
    {
        line["bytes"] = json!(went.bytes);
    }
    if went.hello > 0 {
        line["hello"] = json!(went.hello);
        line["name_ends"] = json!(went.name_ends);
    }
    if let Some(status) = went.status {
        line["status"] = json!(status);
    }
    if let Some(said) = &went.said {
        line["said"] = json!(said);
    }
    if let Some(answer) = &went.answer {
        line["rcode"] = json!(answer.rcode);
        line["addresses"] = json!(answer.addresses);
        if let What::Dns { name, .. } | What::Doh { name, .. } = &arm.what
            && name == NAT64_NAME
        {
            let prefix = nat64_prefix(&answer.addresses);
            line["nat64"] = json!(prefix.map(|(at, length)| format!("{at}/{length}")));
        }
    }
    if let Some(second) = &went.second {
        line["late"] = json!({"rcode": second.rcode, "addresses": second.addresses});
    }
    if !went.curve.is_empty() {
        line["curve"] = went
            .curve
            .iter()
            .map(|(at, bytes)| json!([ms(*at), bytes]))
            .collect();
    }
    line
}

fn summary_line(found: &Summary) -> Value {
    json!({
        "label": found.label, "tries": found.tries, "done": found.done, "not_run": found.not_run,
        "ended": found.ended.iter().map(|(how, count)| (how.clone(), json!(count))).collect::<Map<_, _>>(),
        "first_ms": found.first.map(ms), "last_ms": found.last.map(ms),
    })
}

fn go() -> Result<(), Failure> {
    let mut text = String::new();
    std::io::stdin().read_to_string(&mut text)?;
    let mut plan = Object::new("the plan", serde_json::from_str(&text)?)?;
    let certificate = CertificateDer::from_pem_file(std::env::var("LAB_CERTIFICATE")?)?;
    let authorities = std::env::var("LAB_CA")?;
    let authorities = CertificateDer::pem_file_iter(authorities)?.collect::<Result<Vec<_>, _>>()?;
    let around = around(plan.fields.remove("around"))?;
    let mut words = Object::new("settings", plan.take("settings")?)?;
    let settings = Settings {
        seed: words.number("seed")?,
        tries: size(&mut words, "tries")?,
        spacing: milliseconds(words.number("spacing_ms")?),
        at_once: usize::try_from(words.number("at_once")?)?,
        silence: milliseconds(words.number("silence_ms")?),
        second_answer: milliseconds(words.number("second_answer_ms")?),
        caps: caps(&words.take("caps")?)?,
        key: key_of(&certificate)?,
        arms_share_servers: words.flag("arms_share_servers")?.unwrap_or(false),
    };
    words.end()?;
    let arms = plan.take("arms")?;
    let arms = arms.as_array().ok_or("arms is no list")?;
    let arms = arms
        .iter()
        .map(|value| arm(value.clone(), &authorities))
        .collect::<Result<Vec<_>, _>>()?;
    plan.end()?;

    println!(
        "{}",
        json!({"run": {
            "seed": settings.seed, "tries": settings.tries, "spacing_ms": ms(settings.spacing),
            "at_once": settings.at_once, "silence_ms": ms(settings.silence), "forbidden": around.forbids(),
            "around": {
                "captive_portal": around.captive_portal, "validated": around.validated,
                "another_vpn": around.another_vpn, "metered": around.metered, "roaming": around.roaming,
                "private_dns": around.private_dns, "ipv4": around.ipv4, "ipv6": around.ipv6,
            },
        }})
    );
    if around.forbids().is_some() {
        return Ok(());
    }
    let tries = Mutex::new(Vec::new());
    let spent = run(
        &arms,
        &settings,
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
    for arm in &arms {
        if !arm.only_after {
            let mut line = json!({"summary": summary_line(&summary(&arm.label, None, &tries))});
            if let Some(control) = &arm.control {
                line["control"] = summary_line(&summary(control, None, &tries));
            }
            if let Some(follow) = &arm.follow {
                line["after"] = summary_line(&summary(&follow.arm, Some(&arm.label), &tries));
            }
            println!("{line}");
        }
    }
    let tiers = ["dns", "name", "address", "udp", "transfer"];
    let spent: Map<_, _> = tiers
        .iter()
        .zip(TIERS)
        .map(|(name, tier)| {
            let (bytes, time) = (spent.bytes[tier as usize], spent.time[tier as usize]);
            ((*name).to_owned(), json!({"bytes": bytes, "ms": ms(time)}))
        })
        .collect();
    println!("{}", json!({"spent": spent}));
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
