# Public keys

The public halves of Datapavan's keys. The maintainer made the first three on 2026-11-06 on a live
system with networking off, and Datapavan Advanced's APK signing key the same way on 2026-12-08 (ADR 0049: one key
for each edition). The secret halves stay on encrypted offline media: they are never in this
repository, on an online computer or in CI ([docs/RELEASE.md](../docs/RELEASE.md), ADR 0024). The keys
are separate, so that a leak of one cannot forge what the others sign.

Before 0.2.0 one more is made the same way and published here: the code transparency certificate of Datapavan Basic
on Google Play, `datapavan-play-transparency.pem` (ADR 0057). From 0.2.0 the two editions are released together: one
tag holds both APKs, each signed with its own edition's key, and one notes file names each APK's SHA-256 and each
edition's certificate.

## The APK signing certificates

### Datapavan Basic

[datapavan-release.pem](datapavan-release.pem): RSA 4096, `CN=Datapavan, O=Visadahyu`, valid until 2076.
Every genuine copy of Datapavan Basic outside Google Play is signed with this key (Basic on Google Play, once there, is
signed by Google, ADR 0031). The SHA-256 fingerprint of the certificate is:

```
FA:6A:24:04:2A:BC:AC:8B:
D0:09:01:10:F7:04:FF:EF:
E7:DA:D3:AD:F5:DB:38:FB:
07:38:90:AB:4C:B1:FA:84
```

To read it from this file:

```sh
openssl x509 -in keys/datapavan-release.pem -noout -fingerprint -sha256
```

### Datapavan Advanced

[datapavan-advanced-release.pem](datapavan-advanced-release.pem): RSA 4096, `CN=Datapavan Advanced, O=Visadahyu`,
valid until 2076. Every genuine copy of Datapavan Advanced is signed with this key, from its first release, 0.2.0. The
SHA-256 fingerprint of the certificate is:

```
73:D9:D0:8A:38:26:3D:DC:
0A:9C:7C:B2:F1:13:BD:28:
F7:4B:E2:F1:14:76:BE:BC:
58:E4:CC:51:F2:BA:94:03
```

```sh
openssl x509 -in keys/datapavan-advanced-release.pem -noout -fingerprint -sha256
```

## The data-signing key

[datapavan-data-1.pub](datapavan-data-1.pub) signs data packs, and `data/PACK` pins it
([docs/DATA-PACKS.md](../docs/DATA-PACKS.md#keys)):

```
RWSw7mCAus7/cGyV88xK46P7J51/oMhXNl/V6+25UHD888smCReEQdRB
```

```sh
signify-openbsd -V -e -p keys/datapavan-data-1.pub -x datapavan-data-N.pack -m /dev/null
```

## The release notes key

[datapavan-notes-1.pub](datapavan-notes-1.pub) signs each release's notes, which name the commit and, for each
edition, its APK's SHA-256 and its certificate's fingerprint:

```
RWQ/vFWwVJPevJW9d5d398A2Pp/MTT0TkpvR+7gsVitHUETHkb92YCvk
```

```sh
signify-openbsd -V -e -p keys/datapavan-notes-1.pub -x notes.txt.sig -m /dev/null
```

A first set, made on 2026-11-05, was lost before anything was signed with it, because its backup was never written. Its public
keys remain in this repository's history. Nobody holds their secret halves, so a copy signed with them is not genuine.

`scripts/check-keys.py`, part of `scripts/check.sh`, fails if the fingerprint or a key in the README, the
website, the F-Droid recipe, `data/PACK` or `data/app-signers` differs from these files.
