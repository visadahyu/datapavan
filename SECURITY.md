# Security policy

Datapavan is a security product. Reports of vulnerabilities are welcome and taken seriously.

> **Releases.** The current release is Datapavan Basic and Datapavan Advanced 0.2.2, tagged on 2026-12-26 and published on 2026-12-27. It
> repairs five weaknesses of 0.2.1 in Datapavan Advanced, the edition with the network part (ADR 0045): if you have that
> version, please update ([CHANGELOG.md](CHANGELOG.md), "Security"). Private reports go through GitHub's private vulnerability reporting, or by
> e-mail to security@datapavan.org. That address has no OpenPGP key, so mail to it is not end-to-end
> encrypted: send a first contact without the details, and we will agree on a private channel.

No one outside the project has reviewed Datapavan's code or its security yet, so from 0.2.1 both editions are published
as previews. To review it, [docs/REVIEW.md](docs/REVIEW.md) says where to start, how to build it and how to check a
released file.

## Reporting a vulnerability

- **Do not** open a public issue for a vulnerability.
- Report privately through [GitHub's private vulnerability
  reporting](https://github.com/visadahyu/datapavan/security/advisories/new), or by e-mail to
  security@datapavan.org (see the note above about encryption).
- Please include the affected version or commit, the device and Android version, steps to reproduce,
  the impact you expect, and whether you want to be credited.

## What happens next

| Step | Target time |
|---|---|
| Acknowledgement of your report | 3 working days |
| First assessment and severity | 10 working days |
| Fix released for critical issues | as fast as possible, normally within 30 days |
| Public disclosure | coordinated with you, at the latest 90 days after the report |

We credit reporters in the release notes, unless they prefer otherwise.

## Scope

In scope: both editions of the Android app (Datapavan Basic and Datapavan Advanced), the Rust engine, the build and release
pipeline, and signed update payloads. Especially interesting: anything that lets another app read
Datapavan's data or change its rules, any way to make either edition send data off the device, traffic that
escapes the user's circumvention tool when Advanced chains through it, parser crashes on crafted packets or
DEX files, and supply-chain weaknesses. Also in scope: what someone holding an unlocked phone can read of
Advanced's connection log or chain settings beyond what [ADR 0037](docs/decisions/0037-connection-log-storage.md) and
[ADR 0040](docs/decisions/0040-own-safety-in-an-untrusted-environment.md) promise, since a phone check is a
threat the design names.

Out of scope: vulnerabilities in Android itself or in device firmware (report those to the vendor), and
findings that need root access.

## Safe harbour

We will not take legal action against research done in good faith that follows this policy, respects
users' privacy and data, and gives us reasonable time to fix the issue before disclosure.

## Flaws we find in other software

Datapavan studies how Android apps behave, so we sometimes find things in other makers' apps, as
[ADR 0064](docs/decisions/0064-findings-in-other-makers-apps.md) sets out:

- **What an app itself collects, sends or checks** we publish directly, whoever makes it.
- **A security flaw that others could use against an app's users** we report privately to its maker first, through
  its security.txt, its `SECURITY.md`, GitHub's private vulnerability reporting or the contact address it publishes,
  naming the version we checked. We publish a short advisory once the maker has answered, or 45 days after our report,
  whichever comes first, and quote the answer. A maker working on a fix can ask for the rest of that time.
- **Apps run by a state or under its control, and the surveillance industry,** are not told in advance; we publish the
  facts and tell the app store where its rules are broken. So do apps whose owner we cannot reach and that seem to
  cause harm on purpose.

We test only on our own phones and accounts, never on other people's devices, accounts or servers, and we never
publish exploit code. With each advisory we publish guidance for the app's users: what the flaw does and does not do,
and what to do now. Questions about a report we sent you: security@datapavan.org. The findings published so far
are in [docs/findings](docs/findings/README.md).

## Supported versions

Before 1.0, only the latest release receives security fixes.
