<!-- SPDX-License-Identifier: Apache-2.0 -->
# shamir-secret-sharing 0.0.4, vendored

Privy's [shamir-secret-sharing](https://github.com/privy-io/shamir-secret-sharing), Apache License 2.0 (its text is
[LICENSE](LICENSE)), which `scripts/key-shares.mjs` uses to split a signing key's bundle into shares (ADR 0049,
decision 4). These are the files of the npm package that run under Node, unchanged, from the tarball whose npm
integrity is `sha512-ui8u/cIg2j16b9on/LH3V/glL6wHdwiTo/Iajzqx0STniBvuOzl6VYUxhrow3waF0dggovJfYiBZSWfTAN4XLQ==`,
fetched on 2026-11-30 with the maintainer's word: `package.json`, whose name and exports resolve the library's random
source, `index.js` (the CommonJS build), `csprng.node.js` (Node's `crypto.randomBytes`) and `LICENSE`.
`key-shares.mjs` pins each file's SHA-256 and refuses to load a changed one. This README is the project's, not
Privy's. What was read of the library, and of its diff from the code Cure53 audited, is in ADR 0049's record.
