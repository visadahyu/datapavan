//! Proofs that a file is in the public record of releases (ADR 0062).
//!
//! The project enters each file it publishes in a Sigsum log, and a small text file proves it with no network: the
//! project's submit key signed the file's checksum, a known log holds that entry, and enough witnesses that others run
//! saw the log as it stood then. This module reads such a proof ([`verify`]), the policy that says which logs and
//! witnesses count ([`Policy`]), and the list of proofs that a data pack carries ([`List`]); [`answer`] is what the app
//! asks of them.
//!
//! All of it is untrusted: a proof is read before anything about it is known, in the app's isolated process. The forms
//! are those of Sigsum's proof version 2 (`doc/sigsum-proof.md`), its policy file (`doc/policy.md`) and its log
//! (`log.md`, v1). The vectors in `testdata/transparency` hold this reading to two others.

mod lines;
mod list;
mod merkle;
mod policy;
mod proof;
mod question;

pub use list::{List, ListError, MAX_LIST_BYTES, MAX_RECORDS, Record, Version};
pub use policy::{MAX_POLICY_BYTES, Policy, PolicyError};
pub use proof::{Error, Held, MAX_PROOF_BYTES, Proof, Seen, SubmitKey, verify};
pub use question::{Question, answer};

use sha2::{Digest, Sha256};

/// A SHA-256.
pub type Hash = [u8; 32];

/// SHA-256 over `parts`, one after the other.
fn sha256(parts: &[&[u8]]) -> Hash {
    let mut hasher = Sha256::new();
    for part in parts {
        hasher.update(part);
    }
    hasher.finalize().into()
}

/// An Ed25519 key, refused unless it is a point in its one canonical form that does not have a small order: anyone can
/// sign for a key that has one.
fn usable_key(raw: &[u8; 32]) -> Option<ed25519_compact::PublicKey> {
    let key = ed25519_compact::PublicKey::new(*raw);
    key.validate().ok().map(|()| key)
}

/// Whether `key` made `signature` over `message`.
///
/// The crate multiplies by the cofactor, so it also takes a signature whose R was moved by a point of small order, which
/// Go's library refuses. Only the holder of the private key can make one (`testdata/transparency`, "moved").
fn signed(key: &ed25519_compact::PublicKey, message: &[u8], signature: &[u8; 64]) -> bool {
    key.verify(message, &ed25519_compact::Signature::new(*signature))
        .is_ok()
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::panic)]
mod tests;
