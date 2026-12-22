// SPDX-License-Identifier: Apache-2.0
//! The tests of the user's own network, as the app would run them.
//!
//! Nothing here concludes anything: a test says what it sent, how far it came and how it ended. The crate opens no
//! socket the caller has not seen ([`path::Path`]), keeps nothing and writes no log.

pub mod path;
pub mod quic;
pub mod tls;
