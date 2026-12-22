//! The shapes lab's packet trace read back (`lab/shapes/tracefile.py` has the format), and a packet as the tunnel carried
//! it, read with etherparse and not with the engine's own code: for the tests that hold the one against the other.
#![allow(dead_code)]

use datapavan_net::engine::packettrace::{DOWN, HEADER, RECORD};
use etherparse::{SlicedPacket, TransportSlice};

/// What a packet is: whether the app received it, its protocol, its payload's bytes and its own.
pub type What = (bool, u8, usize, usize);

/// A record of a trace's file.
#[derive(Clone, Copy, Debug)]
pub struct Row {
    pub us: u64,
    pub wall_ms: u64,
    pub flow: u64,
    pub uid: u32,
    pub payload: u16,
    pub wire: u16,
    pub bits: u8,
    pub protocol: u8,
}

impl Row {
    pub fn what(&self) -> What {
        (
            self.bits & DOWN != 0,
            self.protocol,
            usize::from(self.payload),
            usize::from(self.wire),
        )
    }
}

fn number(bytes: &[u8]) -> u64 {
    bytes
        .iter()
        .rev()
        .fold(0, |sum, &byte| sum << 8 | u64::from(byte))
}

/// What a file's header says: whether the trace went on, the records dropped, the file's number; and the file's records.
pub fn read(file: &[u8]) -> ((bool, u64, u64), Vec<Row>) {
    assert_eq!(&file[..6], b"DPSH\x01\0");
    let count = usize::try_from(number(&file[28..32])).unwrap_or(0);
    assert_eq!(file.len(), HEADER + RECORD * count);
    let rows = file[HEADER..]
        .as_chunks::<RECORD>()
        .0
        .iter()
        .map(|r| Row {
            us: number(&r[..8]),
            wall_ms: number(&r[8..16]),
            flow: number(&r[16..24]),
            uid: u32::from_le_bytes([r[24], r[25], r[26], r[27]]),
            payload: u16::from_le_bytes([r[28], r[29]]),
            wire: u16::from_le_bytes([r[30], r[31]]),
            bits: r[32],
            protocol: r[33],
        })
        .collect();
    let says = (file[6] == 2, number(&file[24..28]), number(&file[32..36]));
    (says, rows)
}

/// What `packet`, whole, is; none for one that is not TCP, UDP or ICMP.
pub fn what(packet: &[u8], down: bool) -> Option<What> {
    let (protocol, payload) = match SlicedPacket::from_ip(packet).ok()?.transport? {
        TransportSlice::Tcp(tcp) => (6, tcp.payload().len()),
        TransportSlice::Udp(udp) => (17, udp.payload().len()),
        TransportSlice::Icmpv4(_) => (1, 0),
        TransportSlice::Icmpv6(_) => (58, 0),
        TransportSlice::Igmp(_) => return None,
    };
    Some((down, protocol, payload, packet.len()))
}
