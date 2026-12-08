# Public keys

The public halves of Datapavan's keys. The maintainer made the first three on 2026-11-06 on a live
system with networking off, and the same way on 2026-12-08 Datapavan Advanced's APK signing key (ADR 0049: one key
for each edition) and the code transparency key of Datapavan Basic on Google Play (ADR 0057). The secret halves stay
on encrypted offline media: they are never in this repository, on an online computer or in CI
([docs/RELEASE.md](../docs/RELEASE.md), ADR 0024). The keys are separate, so that a leak of one cannot forge what the
others sign.

From 0.2.0 the two editions are released together: one tag holds both APKs, each signed with its own edition's key,
and one notes file names each APK's SHA-256 and each edition's certificate.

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

## The code transparency certificate of Datapavan Basic on Google Play

[datapavan-play-transparency.pem](datapavan-play-transparency.pem): RSA 4096,
`CN=Datapavan Play code transparency, O=Visadahyu`, valid until 2076. Google signs the copies of Basic that Play
serves, but this key, which Google never holds, signs the list of their code files that the bundle carries
([ADR 0057](../docs/decisions/0057-code-transparency-on-google-play.md)). The SHA-256 fingerprint of the certificate
is:

```
09:05:BE:50:54:09:EB:9B:
95:8E:F4:5E:9D:26:FF:FD:
66:2B:65:36:DB:42:82:E1:
E2:1F:86:7E:64:C4:54:4E
```

To check a copy installed from Google Play, with the phone connected over adb:

```sh
scripts/play-transparency.sh check-phone
```

Without this repository, `bundletool check-transparency --mode=connected_device
--package-name=org.visadahyu.datapavan.lite` must print "Code transparency signature is valid", then the fingerprint
of the certificate that signed the list, in pairs separated by spaces, which must be the one above, and "Code
transparency verified: code related file contents match the code transparency file." Read those lines, not its exit
status, which is 0 even when the check fails.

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
