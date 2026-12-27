//! Fuzzing of the stand-in map (`datapavan_net::standins`, ADR 0038), with option B's prototype's floor and marks
//! where the fuzz crate builds the engine with them (its default `standins-b` feature): any sequence of what the engine
//! does with the map. Its indexes always agree, it holds no more names than it may, in all and of one app's, every address
//! it gives is in 198.18.0.0/15 and names its name back while held, to the app it was given to and to no other; and in the
//! prototype, a name of its room used within the floor is never let go for a new one, a full room whose oldest name is that
//! young takes no new name, a chained app's always gets its stand-in, and a stand-in given to a lookup of Android's
//! resolver, or to an app's own (`forced-all`, the tool's with its UID), keeps its marks, is reached by any app and is told
//! to none; and the one pinned (Android's Private DNS provider's) is let go by no clear, and by a new name only where its
//! room holds no other. The map's addresses come in an order of each run, so the fuzzer names them by the name they were
//! given to last.
#![no_main]

use datapavan_net::standins::{self, StandIns};
use libfuzzer_sys::fuzz_target;
use std::net::{IpAddr, Ipv4Addr};
#[cfg(feature = "standins-b")]
use std::sync::Arc;
#[cfg(feature = "standins-b")]
use std::sync::atomic::{AtomicU64, Ordering};
#[cfg(feature = "standins-b")]
use std::time::Duration;

/// One of 24 names, so that the fuzzer meets the same ones again.
fn name(n: u8) -> String {
    format!("n{}.example", n % 24)
}

/// Who looks a name up, by `n`: a lookup Android names no app for, or one of two apps.
fn asker(n: u8) -> Option<u32> {
    [None, Some(10_300), Some(10_301)][usize::from(n % 3)]
}

fuzz_target!(|data: &[u8]| {
    let Some((&first, ops)) = data.split_first() else {
        return;
    };
    // A small map, so that the fuzzer reaches a full one.
    let capacity = usize::from(first % 8) + 1;
    let mut map = StandIns::with_capacity(capacity);
    // The boot clock the engine gives the map, in seconds the fuzzer moves on.
    #[cfg(feature = "standins-b")]
    let seconds = Arc::new(AtomicU64::new(0));
    #[cfg(feature = "standins-b")]
    {
        let seconds = Arc::clone(&seconds);
        map.set_clock(standins::BootClock::new(move || {
            Duration::from_secs(seconds.load(Ordering::Relaxed))
        }));
    }
    // The name pinned last, while the map must keep it.
    #[cfg(feature = "standins-b")]
    let mut pinned: Option<String> = None;
    // Each name's address given last, held or not, and to whom.
    let mut last = [(Ipv4Addr::new(198, 18, 0, 0), None); 24];
    for op in ops.chunks(2) {
        let (kind, arg) = (op[0], op.get(1).copied().unwrap_or(0));
        match kind % 7 {
            0 => {
                let uid = asker(kind / 7);
                let address = map.address_for(&name(arg), uid);
                last[usize::from(arg % 24)] = (address, uid);
                assert!(standins::is_stand_in(IpAddr::V4(address)));
                assert_eq!(map.name(IpAddr::V4(address)), Some(name(arg)));
            }
            1 => {
                let (address, given) = last[usize::from(arg % 24)];
                let ip = IpAddr::V4(address);
                let held = map.holds(ip).then(|| name(arg));
                for uid in [None, Some(10_300), Some(10_301)] {
                    // A reverse lookup names an app's own alone; a connection reaches those of no app's as well.
                    let own = held.clone().filter(|_| given == uid && uid.is_some());
                    assert_eq!(map.reverse(address, uid), own);
                    let reached = held.clone().filter(|_| given.is_none() || given == uid);
                    assert_eq!(map.name_for(ip, uid), reached);
                }
            }
            2 => map.forget_all_but(|address| address.octets()[3] % 2 == arg % 2),
            #[cfg(feature = "standins-b")]
            3 => {
                let wanted = name(arg);
                let now = Duration::from_secs(seconds.load(Ordering::Relaxed));
                let young: Vec<String> = (0..24)
                    .map(name)
                    .filter(|n| {
                        let given = map.given_name(n);
                        (given.unnamed || given.own)
                            && map
                                .last_use(n)
                                .is_some_and(|at| now.saturating_sub(at) < standins::FLOOR)
                    })
                    .collect();
                // An app's own lookup (`forced-all`) for one name in three, a tool's for one in six.
                let own = arg % 3 == 1;
                let tool = (arg % 6 == 1).then_some(10_200);
                let before = map.given_name(&wanted);
                let given = if own { map.address_own(&wanted, tool) } else { map.address_b(&wanted) };
                match given {
                    Some(address) => {
                        let ip = IpAddr::V4(address);
                        last[usize::from(arg % 24)] = (address, None);
                        assert!(standins::is_stand_in(ip) && map.once_given(ip));
                        let marks = map.given(ip);
                        assert_eq!(map.given_name(&wanted), marks);
                        assert!(own || (map.is_b(ip) && marks.unnamed), "the mark is kept");
                        assert!(!own || (map.is_b(ip) && marks.own), "the app's mark is kept");
                        assert!(tool.is_none() || marks.tool == tool, "the tool's mark is kept");
                        assert!(marks.unnamed >= before.unnamed && marks.own >= before.own, "marks stay");
                        assert!(marks.tool.is_some() || before.tool.is_none(), "a tool's mark stays");
                        assert_eq!(map.is_b(ip), marks.unnamed || marks.own);
                        assert_eq!(map.name(ip), Some(wanted.clone()));
                    }
                    None => assert_eq!(map.b_len(), capacity, "only a full room takes no name"),
                }
                for held in young {
                    assert!(
                        map.last_use(&held).is_some(),
                        "a name used within the floor was let go"
                    );
                }
            }
            #[cfg(feature = "standins-b")]
            4 => {
                seconds.fetch_add(u64::from(arg), Ordering::Relaxed);
            }
            #[cfg(feature = "standins-b")]
            5 => {
                let ip = IpAddr::V4(last[usize::from(arg % 24)].0);
                map.pin(ip);
                if map.is_b(ip) {
                    pinned = map.name(ip);
                }
            }
            _ => {}
        }
        #[cfg(not(feature = "standins-b"))]
        assert!(map.len() <= capacity);
        #[cfg(feature = "standins-b")]
        {
            assert!(map.len() - map.b_len() <= capacity && map.b_len() <= capacity);
            assert!(map.consistent(), "the map's indexes agree");
            // A room of one name gives it up for a new one, pinned or not.
            pinned = pinned.filter(|_| capacity > 1);
            if let Some(name) = &pinned {
                assert!(map.last_use(name).is_some(), "the pinned name was let go");
            }
        }
    }
});
