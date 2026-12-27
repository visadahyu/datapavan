//! What the live view "Now" draws (ADR 0046, decision 2 (d)), as the engine hands it to the network part's Kotlin
//! side once a second while the view is open: each app's bytes by its state in each window, and the
//! destinations it reached, from memory only. Version 11, little-endian:
//!
//! - version (11), when it was taken (milliseconds since 1970, UTC), what the latest reading of the
//!   states knew (0 none came yet, 1 the states, 2 nothing: the network part has no usage access, 3 nothing: Android
//!   gave no events, as before the first unlock after a restart), the end of what was told, the screen
//!   (0 off, 1 on, 2 not known), when it last came on (0 not known), the window "while the screen was
//!   off": when the screen went off (0 for no window: it has not gone off since the network part started, or the live
//!   memory was cleared since) and came on again (0 while it is still off), then a count (u32) of apps;
//! - each app: its UID (`u32::MAX` for flows Android named no app for), its state now (the code of
//!   [`Placed::code`], or 4 while the last second told does not place it), flags (bit 0: the user's
//!   circumvention tool, which carries the chained apps' traffic; bit 1: it went through the tool, its
//!   destinations not kept), then its bytes up and down for each window (the last 10 minutes, the last
//!   hour, since the screen came on, while the screen was off) and each column (no state, in use, with
//!   its notification, in the background, not told yet, then the bytes in no state by why: no usage
//!   access, no events, told too late, no app, not told): 80 numbers (u64), window by window; then a
//!   count (u16) of destinations;
//! - each destination: protocol, where its name came from, ECH, the app's own DNS, flags (bit 0: it
//!   came in; bit 1: an app's own proxy's first hop, shown here only, for its window, as its app's are not logged),
//!   its address (length 4 or 16, then the bytes) and port, the AS number (0 none) and what its
//!   owner is, then its name, the DNS name beside it where the two differ, the known resolver and the
//!   organisation behind its network, each a length byte and UTF-8, and its bytes up and down for each
//!   window: 6 numbers, and of those sent, the ones sent while the app was in the background and while its notification could
//!   show, for each window: 6 more; then its route, as the log writes it: a byte (0 directly, 1 through the tool, 2
//!   through a `WireGuard` tunnel, 3 through the network's own proxy) and the tunnel's number (u32, 0 for none); then its proxy, as the log writes it
//!   (`log::push_proxy`, a byte 0 for none); then a byte, 1 where the app kept a connection to it open while it was not in
//!   use, and what is said of that ([`Kept`]), else 0;
//! - after each app's destinations, the `WireGuard` tunnel it went through with its destinations left out
//!   ("Log where these apps connect" off), in a window: its number (u32), 0 for none; then a count (u8) of what is said of
//!   connections it kept open with their destinations left out, each a route as above and a [`Kept`]; then what is said of an app
//!   that kept sending, mostly in small packets, for each window that shows destinations: the longest such time that reaches the
//!   window, and the longest of those in which the app was in the background or its notification could show for some of it, each a
//!   byte, 1 where there is one, and then a [`Sending`], else 0;
//! - after the apps, a count (u16) of what is said of connections kept open to places that no window reaches any more, that
//!   ended while the screen was off: the app's UID, the route, the destination's name or address (a length byte and UTF-8,
//!   empty where it was left out), and a [`Kept`];
//! - a [`Kept`]: flags (bit 0: it had a rhythm, else the server began some of its exchanges; bit 1: the rhythm is the
//!   server's; bit 2: the app's notification could show in that time; bit 3: the app sent something in it; bit 4: it ran a
//!   foreground service in it, and may not show notifications), from when and until when, in milliseconds since 1970, the
//!   seconds in which a connection was open, how many connections, the rhythm in seconds (u32 each, 0 for none), and the bytes
//!   sent and received.
//!
//! - a [`Sending`]: its seconds, the packets with a payload that the app sent in it and their bytes, how many of its seconds the
//!   app was in the background, and its notification could show, and how many such times reach the window (u32 each).
//!
//! The windows of 10 minutes and an hour are whole minutes: the current one and the 9, or the 59, before
//! it, so that they reach back at least 9 and 59 minutes and never more than 10 and 60. The window while
//! the screen was off holds no destinations. The codes of where a name came from, ECH, DNS and the owner
//! are the log's (`log.rs`).
//!
//! Version 2 (W5's third part) added the window while the screen was off and the bytes in no state by
//! why; version 3 (W7, part 1) each destination's route and each app's tunnel; version 4 (W8, part 2a, ADR 0052)
//! each destination's proxy; version 5 (the proxy record's unit A, ADR 0052 decision 9) the flag of a first hop
//! shown here only; version 6 (the proxy record's unit B) the proxy block of the log's version 7, with its local flag
//! (its unsure flag is the log's alone: "Now" shows a flow as it is); version 7 (the proxy record's unit S2) the route 3,
//! through the network's own proxy, in the same shape; version 8 (DESIGN §13.3, BH7) the connections kept open while their app
//! was not in use; version 9 (BH6, ADR 0061) what was sent to each destination while its app was not used; version 10 (BH6,
//! ADR 0061 decision 3) the apps that kept sending; version 11 the proxy block of the log's version 9, in the same shape. Both
//! sides ship in one build, so the Kotlin side reads version 11 only.

use crate::engine::{Flow, Network, Via};
use crate::log::{
    dns_code, ech_code, named_by_code, push_address, push_network, push_proxy, push_text, push_via,
};
use crate::states::{Known, Placed, Screen};

/// The version of the snapshot.
pub const VERSION: u8 = 11;

/// Bytes up and down.
pub type Ways = [u64; 2];

/// Bytes sent while the app was not used: in the background, then while its notification could show.
pub type Away = [u64; 2];

/// The windows of an app's bytes: the last 10 minutes, the last hour, since the screen came on, while the
/// screen was off.
pub const WINDOWS: usize = 4;

/// The window while the screen was off.
pub const OFF: usize = 3;

/// The columns of an app's bytes in each window: no state, in use, with its notification, in the
/// background, not told yet, then the bytes in no state by why (no usage access, no events, told too
/// late, no app, not told).
pub const COLUMNS: usize = 10;

/// The live view at one moment.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Snapshot {
    /// When it was taken, in milliseconds since 1970 (UTC).
    pub taken: u64,
    /// What the latest reading of the states knew, if one came.
    pub known: Option<Known>,
    /// The end of what was told of the states.
    pub told_until: u64,
    /// The screen, as last told.
    pub screen: Screen,
    /// When the screen last came on: the start of the window "since the screen came on".
    pub session: Option<u64>,
    /// The window "while the screen was off": when the screen went off, and came on again if it did.
    pub off: Option<(u64, Option<u64>)>,
    /// The apps with bytes in a window, by UID.
    pub apps: Vec<AppNow>,
    /// What apps kept open to places that no window reaches any more, ended while the screen was off.
    pub kept_off: Vec<KeptOff>,
}

/// What is said of an app that kept a connection open while it was not in use (`engine::standing`; DESIGN §13.3, BH7). How many
/// of the exchanges the server began is not in it: on a messenger that is close to the number of messages that came in (the
/// maintainer, 2026-12-23).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Kept {
    /// From when, in milliseconds since 1970.
    pub begun: u64,
    /// Until when: the last exchange.
    pub until: u64,
    /// The seconds in which a connection was open in it.
    pub seconds: u32,
    /// How many connections, one after another or side by side.
    pub lines: u32,
    /// The time between two beats in seconds, and whether they are the server's; none where the server began some of the
    /// exchanges, at uneven times.
    pub rhythm: Option<(u32, bool)>,
    /// The bytes that the app sent on these connections in that time.
    pub sent: u64,
    /// The bytes that it received on them.
    pub received: u64,
    /// Whether the app's notification could show at any time of it.
    pub noted: bool,
    /// Whether the app sent anything in it.
    pub answered: bool,
    /// Whether the app ran a foreground service in it while it may not show notifications.
    pub served: bool,
}

/// What is said of an app that kept sending, mostly in small packets (`engine::sending`; ADR 0061, decision 3): how it sent, never
/// what. No time of day is in it.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Sending {
    /// How long, in seconds, from the first packet to the last.
    pub seconds: u32,
    /// The packets with a payload that it sent in that time, and their bytes.
    pub packets: u32,
    /// See `packets`.
    pub bytes: u32,
    /// For how many of the seconds the app was in the background.
    pub background: u32,
    /// For how many its notification could show.
    pub notification: u32,
    /// How many such times reach the window, this one among them.
    pub times: u32,
}

/// What an app kept open, and is told once its place is gone.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct KeptOff {
    /// The app's UID.
    pub uid: u32,
    /// The route of the connection.
    pub via: Via,
    /// The destination's name, or its address; none where it was left out.
    pub to: Option<String>,
    /// What is said of it.
    pub kept: Kept,
}

/// An app in the live view.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct AppNow {
    /// Its UID, `None` for flows Android named no app for.
    pub uid: Option<u32>,
    /// Its state in the last second told, `None` while that second does not place it.
    pub now: Option<Placed>,
    /// Whether it is the user's circumvention tool, which carries the chained apps' traffic.
    pub tool: bool,
    /// Whether it went through the tool with its destinations left out, in a window.
    pub through_tool: bool,
    /// The `WireGuard` tunnel it went through with its destinations left out, in a window (W7).
    pub through_tunnel: Option<u32>,
    /// Whether it is a circumvention tool, chained or not, with bytes in a window that no place shows: its own
    /// connections' places dropped once their window ended, as they are while "Log where these apps connect" is off
    /// (R10, the proxy record's unit D; ADR 0046, decision 3), so that the view says some of its connections are not
    /// shown rather than guess it from its list.
    pub servers_hidden: bool,
    /// Its bytes up and down, by window ([`WINDOWS`]), then by column ([`COLUMNS`]).
    pub bytes: [[Ways; COLUMNS]; WINDOWS],
    /// The destinations it reached in a window.
    pub places: Vec<PlaceNow>,
    /// What it kept open with the destination left out, by the route: the longest of each.
    pub alone: Vec<(Via, Kept)>,
    /// By each window that shows destinations: the longest time in which it kept sending, and the longest of those in some of which
    /// it was in the background or its notification could show.
    pub sending: [[Option<Sending>; 2]; 3],
}

/// A destination in the live view.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct PlaceNow {
    /// The latest flow to it: protocol, address and port, name, where the name came from, the DNS name
    /// beside it, ECH, the app's own DNS and the known resolver, whether it came in, its network.
    pub flow: Flow,
    /// The network and organisation behind its address, where the organisation table names them.
    pub organisation: Option<(Network, String)>,
    /// Its bytes up and down, by window.
    pub bytes: [Ways; 3],
    /// Of those sent, the ones sent while the app was not used, by window: never more than were sent.
    pub away: [Away; 3],
    /// Whether it is an app's own proxy's first hop that "Now" shows only for its window, its app's first hops not
    /// being logged (ADR 0052, R2): the engine decides it, so that the screens say so without the rule.
    pub shown_only: bool,
    /// What is said of a connection to it that the app kept open.
    pub kept: Option<Kept>,
}

/// The snapshot in its stored form.
#[must_use]
pub fn encode(snapshot: &Snapshot) -> Vec<u8> {
    let mut out = vec![VERSION];
    out.extend_from_slice(&snapshot.taken.to_le_bytes());
    out.push(match snapshot.known {
        None => 0,
        Some(Known::States) => 1,
        Some(Known::NoAccess) => 2,
        Some(Known::Locked) => 3,
    });
    out.extend_from_slice(&snapshot.told_until.to_le_bytes());
    out.push(match snapshot.screen {
        Screen::Off => 0,
        Screen::On(_) => 1,
        Screen::Unknown => 2,
    });
    out.extend_from_slice(&snapshot.session.unwrap_or(0).to_le_bytes());
    let (off, on) = snapshot
        .off
        .map_or((0, 0), |(off, on)| (off, on.unwrap_or(0)));
    out.extend_from_slice(&off.to_le_bytes());
    out.extend_from_slice(&on.to_le_bytes());
    out.extend_from_slice(
        &u32::try_from(snapshot.apps.len())
            .unwrap_or(u32::MAX)
            .to_le_bytes(),
    );
    for app in &snapshot.apps {
        out.extend_from_slice(&app.uid.unwrap_or(u32::MAX).to_le_bytes());
        out.push(app.now.map_or(4, Placed::code));
        out.push(
            u8::from(app.tool)
                | u8::from(app.through_tool) << 1
                | u8::from(app.servers_hidden) << 2,
        );
        for window in &app.bytes {
            for ways in window {
                push_ways(&mut out, *ways);
            }
        }
        let places = app.places.len().min(usize::from(u16::MAX));
        out.extend_from_slice(&u16::try_from(places).unwrap_or(u16::MAX).to_le_bytes());
        for place in &app.places[..places] {
            let flow = &place.flow;
            out.push(flow.protocol);
            out.push(named_by_code(flow.named_by));
            out.push(ech_code(flow.ech));
            out.push(dns_code(flow.dns));
            out.push(u8::from(flow.came_in) | u8::from(place.shown_only) << 1);
            push_address(&mut out, flow.destination);
            let network = place.organisation.as_ref().map(|o| o.0).or(flow.network);
            push_network(&mut out, network);
            push_text(&mut out, flow.name.as_deref());
            push_text(&mut out, flow.dns_name.as_deref());
            push_text(&mut out, flow.resolver.as_deref());
            push_text(&mut out, place.organisation.as_ref().map(|o| o.1.as_str()));
            for ways in place.bytes.into_iter().chain(place.away) {
                push_ways(&mut out, ways);
            }
            push_via(&mut out, flow.via);
            push_proxy(&mut out, flow.proxy.as_deref());
            out.push(u8::from(place.kept.is_some()));
            if let Some(kept) = &place.kept {
                push_kept(&mut out, kept);
            }
        }
        out.extend_from_slice(&app.through_tunnel.unwrap_or(0).to_le_bytes());
        let alone = app.alone.len().min(usize::from(u8::MAX));
        out.push(u8::try_from(alone).unwrap_or(u8::MAX));
        for (via, kept) in &app.alone[..alone] {
            push_via(&mut out, *via);
            push_kept(&mut out, kept);
        }
        for sending in app.sending.iter().flatten() {
            out.push(u8::from(sending.is_some()));
            if let Some(sending) = sending {
                push_sending(&mut out, sending);
            }
        }
    }
    let off = snapshot.kept_off.len().min(usize::from(u16::MAX));
    out.extend_from_slice(&u16::try_from(off).unwrap_or(u16::MAX).to_le_bytes());
    for one in &snapshot.kept_off[..off] {
        out.extend_from_slice(&one.uid.to_le_bytes());
        push_via(&mut out, one.via);
        push_text(&mut out, one.to.as_deref());
        push_kept(&mut out, &one.kept);
    }
    out
}

fn push_kept(out: &mut Vec<u8>, kept: &Kept) {
    let (rhythm, servers) = kept.rhythm.unwrap_or((0, false));
    out.push(
        u8::from(kept.rhythm.is_some())
            | u8::from(servers) << 1
            | u8::from(kept.noted) << 2
            | u8::from(kept.answered) << 3
            | u8::from(kept.served) << 4,
    );
    push_ways(out, [kept.begun, kept.until]);
    for number in [kept.seconds, kept.lines, rhythm] {
        out.extend_from_slice(&number.to_le_bytes());
    }
    push_ways(out, [kept.sent, kept.received]);
}

fn push_sending(out: &mut Vec<u8>, sending: &Sending) {
    for number in [
        sending.seconds,
        sending.packets,
        sending.bytes,
        sending.background,
        sending.notification,
        sending.times,
    ] {
        out.extend_from_slice(&number.to_le_bytes());
    }
}

fn push_ways(out: &mut Vec<u8>, ways: Ways) {
    out.extend_from_slice(&ways[0].to_le_bytes());
    out.extend_from_slice(&ways[1].to_le_bytes());
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::engine::{DnsUse, Ech, NamedBy, Outcome};
    use crate::owners::NetworkKind;
    use crate::states::{State, Unknown};
    use std::net::SocketAddr;

    fn place() -> PlaceNow {
        PlaceNow {
            flow: Flow {
                id: 7,
                protocol: 6,
                app: SocketAddr::from(([10, 1, 10, 1], 40_000)),
                destination: SocketAddr::from(([93, 184, 216, 34], 443)),
                uid: Some(10_123),
                outcome: Outcome::Opened,
                name: Some("other.example".into()),
                named_by: NamedBy::Tls,
                dns_name: Some("www.example.com".into()),
                came_in: true,
                ech: Ech::Offered,
                dns: DnsUse::Encrypted,
                resolver: Some("sample".into()),
                network: None,
                via: crate::engine::Via::Direct,
                proxy: None,
                blocked: None,
            },
            organisation: Some((
                Network {
                    asn: 15_133,
                    kind: NetworkKind::Hosting,
                },
                "Edgecast".into(),
            )),
            bytes: [[1, 2], [3, 4], [5, 6]],
            away: [[1, 0], [2, 1], [0, 4]],
            shown_only: false,
            kept: None,
        }
    }

    fn kept() -> Kept {
        Kept {
            begun: 1_000,
            until: 700_000,
            seconds: 690,
            lines: 2,
            rhythm: Some((30, true)),
            sent: 11,
            received: 12,
            noted: true,
            answered: false,
            served: true,
        }
    }

    /// Field by field, so that the Kotlin side's reader is checked against the same layout.
    #[test]
    fn a_snapshot_is_laid_out_field_by_field() {
        let mut bytes = [[[0; 2]; COLUMNS]; WINDOWS];
        bytes[1][3] = [100, 200];
        bytes[3][7] = [7, 8];
        let snapshot = Snapshot {
            taken: 1_000,
            known: Some(Known::NoAccess),
            told_until: 900,
            screen: Screen::On(Some(500)),
            session: Some(500),
            off: Some((300, Some(500))),
            apps: vec![AppNow {
                uid: Some(10_123),
                now: Some(Placed::Known(State::Background)),
                tool: false,
                through_tool: true,
                through_tunnel: None,
                servers_hidden: false,
                bytes,
                places: vec![place()],
                alone: Vec::new(),
                sending: [[None; 2]; 3],
            }],
            kept_off: Vec::new(),
        };
        let out = encode(&snapshot);
        let mut expected = vec![VERSION];
        expected.extend_from_slice(&1_000u64.to_le_bytes());
        expected.push(2);
        expected.extend_from_slice(&900u64.to_le_bytes());
        expected.push(1);
        for time in [500u64, 300, 500] {
            expected.extend_from_slice(&time.to_le_bytes());
        }
        expected.extend_from_slice(&1u32.to_le_bytes());
        expected.extend_from_slice(&10_123u32.to_le_bytes());
        expected.extend_from_slice(&[3, 0b10]);
        for window in 0..4 {
            for column in 0..10 {
                let ways: [u64; 2] = match (window, column) {
                    (1, 3) => [100, 200],
                    (3, 7) => [7, 8],
                    _ => [0, 0],
                };
                expected.extend_from_slice(&ways[0].to_le_bytes());
                expected.extend_from_slice(&ways[1].to_le_bytes());
            }
        }
        expected.extend_from_slice(&1u16.to_le_bytes());
        expected.extend_from_slice(&[6, 1, 1, 2, 1, 4, 93, 184, 216, 34]);
        expected.extend_from_slice(&443u16.to_le_bytes());
        expected.extend_from_slice(&15_133u32.to_le_bytes());
        expected.push(2);
        for text in ["other.example", "www.example.com", "sample", "Edgecast"] {
            expected.push(u8::try_from(text.len()).unwrap_or(0));
            expected.extend_from_slice(text.as_bytes());
        }
        // Version 9: of what was sent in each window, what was sent in the background, then with the notification.
        for value in [1u64, 2, 3, 4, 5, 6, 1, 0, 2, 1, 0, 4] {
            expected.extend_from_slice(&value.to_le_bytes());
        }
        // Version 3: the destination's route, directly; version 4: its proxy, none; version 8: nothing kept open; then the
        // app's tunnel, none, and nothing kept open with its destination left out; version 10: no time in which it kept sending, in
        // any of the three windows; and nothing that ended before.
        expected.extend_from_slice(&[0, 0, 0, 0, 0]);
        expected.push(0);
        expected.push(0);
        expected.extend_from_slice(&0u32.to_le_bytes());
        expected.push(0);
        expected.extend_from_slice(&[0; 6]);
        expected.extend_from_slice(&[0, 0]);
        assert_eq!(out, expected);
        // Version 5: a first hop shown here only sets the destination's flags' bit 1, beside bit 0, came in.
        let flags = 1 + 8 + 1 + 8 + 1 + 3 * 8 + 4 + 4 + 1 + 1 + 80 * 8 + 2 + 4;
        assert_eq!(out[flags], 0b01);
        let mut shown = snapshot;
        shown.apps[0].places[0].shown_only = true;
        let out = encode(&shown);
        assert_eq!(out[flags], 0b11);
        assert_eq!(out.len(), expected.len());
        // R10 (the proxy record's unit D): bit 2 of the app's flags on a tool that is not chained, with bytes no place
        // shows, beside its place shown here only; the layout is the same.
        let mut tool = shown;
        tool.apps[0].through_tool = false;
        tool.apps[0].servers_hidden = true;
        let out = encode(&tool);
        let app_flags = 1 + 8 + 1 + 8 + 1 + 3 * 8 + 4 + 4 + 1;
        assert_eq!(out[app_flags], 0b100);
        assert_eq!(out[flags], 0b11);
        assert_eq!(out.len(), expected.len());
        // Version 7 (the proxy record's unit S2): a destination through the network's own proxy has the route 3, in
        // the same place, before its proxy's byte and the app's tunnel; the layout is the same.
        let route = expected.len() - 2 - 6 - 1 - 4 - 1 - 1 - 5;
        assert_eq!(out[route..route + 5], [0, 0, 0, 0, 0]);
        let mut proxied = tool;
        proxied.apps[0].places[0].flow.via = crate::engine::Via::NetworkProxy;
        let out = encode(&proxied);
        assert_eq!(out[route..route + 5], [3, 0, 0, 0, 0]);
        assert_eq!((out[0], out.len()), (10, expected.len()));
    }

    /// Version 8 (BH7): what is said of a connection kept open, at each of its three places, field by field.
    #[test]
    fn a_connection_kept_open_is_laid_out_field_by_field() {
        let app = |place: PlaceNow, alone| AppNow {
            uid: Some(10_123),
            now: None,
            tool: false,
            through_tool: false,
            through_tunnel: None,
            servers_hidden: false,
            bytes: [[[0; 2]; COLUMNS]; WINDOWS],
            places: vec![place],
            alone,
            sending: [[None; 2]; 3],
        };
        let snapshot = |place, alone, kept_off| Snapshot {
            taken: 1,
            known: None,
            told_until: 0,
            screen: Screen::Off,
            session: None,
            off: None,
            apps: vec![app(place, alone)],
            kept_off,
        };
        let block = |flags: u8, rhythm: u32| {
            let mut block = vec![flags];
            for time in [1_000u64, 700_000] {
                block.extend_from_slice(&time.to_le_bytes());
            }
            for number in [690u32, 2, rhythm] {
                block.extend_from_slice(&number.to_le_bytes());
            }
            for bytes in [11u64, 12] {
                block.extend_from_slice(&bytes.to_le_bytes());
            }
            block
        };
        let none = encode(&snapshot(place(), Vec::new(), Vec::new()));
        let (before, after) = none.split_at(none.len() - 14);
        assert_eq!(
            after, [0; 14],
            "the place's, the tunnel, the app's, what it kept sending, the ended"
        );
        let told = PlaceNow {
            kept: Some(kept()),
            ..place()
        };
        let uneven = Kept {
            rhythm: None,
            noted: false,
            answered: true,
            served: false,
            ..kept()
        };
        let ended = |via, to: Option<&str>| KeptOff {
            uid: 10_124,
            via,
            to: to.map(Into::into),
            kept: uneven,
        };
        let out = encode(&snapshot(
            told,
            vec![(Via::Tunnel(3), uneven)],
            vec![
                ended(Via::Direct, Some("a.example")),
                ended(Via::Tool, None),
            ],
        ));
        let mut expected = before.to_vec();
        expected.push(1);
        expected.extend_from_slice(&block(0b1_0111, 30));
        expected.extend_from_slice(&[0, 0, 0, 0]);
        expected.extend_from_slice(&[1, 2, 3, 0, 0, 0]);
        expected.extend_from_slice(&block(0b0_1000, 0));
        expected.extend_from_slice(&[0; 6]);
        expected.extend_from_slice(&[2, 0]);
        for (via, to) in [(0, "a.example"), (1, "")] {
            expected.extend_from_slice(&10_124u32.to_le_bytes());
            expected.extend_from_slice(&[via, 0, 0, 0, 0]);
            expected.push(u8::try_from(to.len()).unwrap_or(0));
            expected.extend_from_slice(to.as_bytes());
            expected.extend_from_slice(&block(0b0_1000, 0));
        }
        assert_eq!(out, expected);
        // An app's rhythm, not the server's.
        let apps = Kept {
            rhythm: Some((30, false)),
            ..uneven
        };
        let mut out = Vec::new();
        push_kept(&mut out, &apps);
        assert_eq!(out, block(0b0_1001, 30));
    }

    /// Version 10 (BH6): what is said of an app that kept sending, the longest time and the longest with some of it unused, window by
    /// window, field by field, after what is said of the connections it kept open.
    #[test]
    fn an_app_that_kept_sending_is_laid_out_field_by_field() {
        let snapshot = Snapshot {
            taken: 1,
            known: None,
            told_until: 0,
            screen: Screen::Off,
            session: None,
            off: None,
            apps: vec![AppNow {
                uid: Some(10_123),
                now: None,
                tool: false,
                through_tool: false,
                through_tunnel: None,
                servers_hidden: false,
                bytes: [[[0; 2]; COLUMNS]; WINDOWS],
                places: Vec::new(),
                alone: Vec::new(),
                sending: sending(),
            }],
            kept_off: Vec::new(),
        };
        let out = encode(&snapshot);
        let head = 1 + 8 + 1 + 8 + 1 + 3 * 8 + 4 + 4 + 1 + 1 + 80 * 8 + 2 + 4 + 1;
        let mut expected = Vec::new();
        for numbers in [
            Some([42, 336, 24_000, 0, 0, 2]),
            Some([31, 155, 9_000, 20, 11, 1]),
            Some([600, 4_800, 360_000, 0, 0, 3]),
            Some([31, 155, 9_000, 20, 11, 1]),
            None,
            None,
        ] {
            expected.push(u8::from(numbers.is_some()));
            for number in numbers.iter().flatten() {
                expected.extend_from_slice(&u32::to_le_bytes(*number));
            }
        }
        expected.extend_from_slice(&[0, 0]);
        assert_eq!(out[head..], expected);
    }

    fn sending() -> [[Option<Sending>; 2]; 3] {
        let one = |[seconds, packets, bytes, background, notification, times]: [u32; 6]| {
            Some(Sending {
                seconds,
                packets,
                bytes,
                background,
                notification,
                times,
            })
        };
        let away = one([31, 155, 9_000, 20, 11, 1]);
        [
            [one([42, 336, 24_000, 0, 0, 2]), away],
            [one([600, 4_800, 360_000, 0, 0, 3]), away],
            [None, None],
        ]
    }

    /// Where the network part's Kotlin side reads a snapshot with connections kept open.
    const FIXTURE: &str = concat!(
        env!("CARGO_MANIFEST_DIR"),
        "/../../android/network/src/test/resources/org/visadahyu/datapavan/network/activity/snapshot-kept.hex"
    );

    /// The fixture the Kotlin side reads is what [`encode`] writes, byte for byte, of what the test above lays out.
    #[test]
    fn the_kotlin_sides_kept_fixture_is_what_the_engine_writes() -> std::io::Result<()> {
        let uneven = Kept {
            rhythm: None,
            noted: false,
            answered: true,
            served: false,
            ..kept()
        };
        let ended = |via, to: Option<&str>| KeptOff {
            uid: 10_124,
            via,
            to: to.map(Into::into),
            kept: uneven,
        };
        let snapshot = Snapshot {
            taken: 1_000_000,
            known: Some(Known::States),
            told_until: 999_000,
            screen: Screen::On(Some(900_000)),
            session: Some(900_000),
            off: Some((1_000, Some(900_000))),
            apps: vec![AppNow {
                uid: Some(10_123),
                now: Some(Placed::Known(State::Background)),
                tool: false,
                through_tool: false,
                through_tunnel: Some(3),
                servers_hidden: false,
                bytes: [[[0; 2]; COLUMNS]; WINDOWS],
                places: vec![PlaceNow {
                    kept: Some(kept()),
                    ..place()
                }],
                alone: vec![(Via::Tunnel(3), uneven)],
                sending: sending(),
            }],
            kept_off: vec![
                ended(Via::Direct, Some("a.example")),
                ended(Via::Tool, None),
            ],
        };
        let mut text = String::from(
            "# The network part's live view with connections kept open: a snapshot as the engine writes it\n\
             # (core/net/src/snapshot.rs, version 11), in hex. Written by its test\n\
             # the_kotlin_sides_kept_fixture_is_what_the_engine_writes, which fails when the engine writes otherwise;\n\
             # run it with DATAPAVAN_WRITE_FIXTURE=1 to write it anew. Read by SnapshotTest. Not edited by hand.\n",
        );
        for line in encode(&snapshot).chunks(48) {
            text.extend(line.iter().map(|b| format!("{b:02x}")));
            text.push('\n');
        }
        if std::env::var_os("DATAPAVAN_WRITE_FIXTURE").is_some() {
            std::fs::write(FIXTURE, &text)?;
        }
        assert!(
            std::fs::read_to_string(FIXTURE)? == text,
            "{FIXTURE} is not what the engine writes: run this test with DATAPAVAN_WRITE_FIXTURE=1, then the Kotlin side's \
             SnapshotTest"
        );
        Ok(())
    }

    /// An app with no UID, a state not told yet, the tool, nothing known, the screen off: each in its
    /// own code.
    #[test]
    fn the_codes_of_what_is_not_known() {
        let snapshot = Snapshot {
            taken: 1,
            known: None,
            told_until: 0,
            screen: Screen::Off,
            session: None,
            off: Some((700, None)),
            apps: vec![
                AppNow {
                    uid: None,
                    now: Some(Placed::Unknown(Unknown::NoApp)),
                    tool: false,
                    through_tool: false,
                    through_tunnel: None,
                    servers_hidden: false,
                    bytes: [[[0; 2]; COLUMNS]; WINDOWS],
                    places: Vec::new(),
                    alone: Vec::new(),
                    sending: [[None; 2]; 3],
                },
                AppNow {
                    uid: Some(10_200),
                    now: None,
                    tool: true,
                    through_tool: false,
                    through_tunnel: None,
                    servers_hidden: true,
                    bytes: [[[0; 2]; COLUMNS]; WINDOWS],
                    places: Vec::new(),
                    alone: Vec::new(),
                    sending: [[None; 2]; 3],
                },
            ],
            kept_off: Vec::new(),
        };
        let out = encode(&snapshot);
        assert_eq!(
            (out[9], out[18]),
            (0, 0),
            "nothing told yet, the screen off"
        );
        assert_eq!(
            (&out[19..27], &out[35..43], &out[43..47]),
            (&[0; 8][..], &[0; 8][..], &[2, 0, 0, 0][..]),
            "the screen did not come on, and is still off"
        );
        assert_eq!(&out[27..35], &700u64.to_le_bytes()[..]);
        let first = 1 + 8 + 1 + 8 + 1 + 8 + 8 + 8 + 4;
        // An app of no destinations ends with its tunnel's number, none (version 3), nothing kept open (version 8), and no time in
        // which it kept sending (version 10).
        let app = 4 + 1 + 1 + 80 * 8 + 2 + 4 + 1 + 6;
        assert_eq!(out[first..first + 6], [0xff, 0xff, 0xff, 0xff, 0x40, 0]);
        assert_eq!(
            out[first + app + 4..first + app + 6],
            [4, 0b101],
            "not placed yet; the tool, its servers left out"
        );
        assert_eq!(out.len(), first + 2 * app + 2);
        // No window while the screen was off: both times 0.
        let none = encode(&Snapshot {
            off: None,
            ..snapshot
        });
        assert_eq!(&none[27..43], &[0; 16][..]);
    }
}
