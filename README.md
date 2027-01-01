# Datapavan

Website: <https://datapavan.org>

**Datapavan shows what the apps on your Android phone can reach and how much they send, and guides you
to the Android settings that limit it.** Datapavan Advanced also shows where each app connects, and can block known
trackers; fuller blocking is planned for after 0.3.0. Everything runs on the device. It needs no root and no cloud service of the project's,
and Datapavan Basic does not even have permission to use the internet.

It comes as editions of one app ([ADR 0045](docs/decisions/0045-three-editions-of-one-app.md)): **Datapavan
Basic**, which never has internet access, and **Datapavan Advanced**, whose first release, 0.2.1, adds a local VPN
that shows where each app connects, with tracker blocking and encrypted DNS. Both are free and share one version
line. From 0.2.1 both are published as **previews**: no one outside the project has reviewed their code or their
security yet ([ADR 0039](docs/decisions/0039-release-gates.md)); [docs/REVIEW.md](docs/REVIEW.md) invites a review. **Datapavan Enterprise** is the edition for
organisations (stage 2).

> Status: **pre-alpha.** Milestones M1 (the build skeleton), M2 (the app and permission audit), M3
> (the code scanner and its data) and M4 (network use per app) are complete. M5, the first release, is
> in progress: the guided check, the remediation plan, the app's structure and settings, the brand
> theme, the genuine-copy check and the release steps are built, and the signing keys were made offline
> on 2026-11-06. Datapavan Basic and Datapavan Advanced 0.2.2, tagged on 2026-12-26, are out since 2026-12-27, both as previews; 0.2.1, the
> first release of Datapavan Advanced, came out on 2026-12-13, and Datapavan Basic 0.1.2, the first release for
> everyone, on 2026-11-07. Nothing has been independently audited; the project has one maintainer. It is built for phones with Android 10 or
> newer, 64-bit and, since 0.1.1, 32-bit, and tested from Android 10. See the [roadmap](ROADMAP.md) and <https://datapavan.org>.

## Why

Most people cannot see what their phone does with their data. Tracking SDKs sit inside thousands of apps.
Apps keep talking to third parties in the background, and system components send data to the phone maker
and to the platform owner. Where the internet is filtered, people also install VPN apps from unknown
sources, and such an app sees all of their traffic. Datapavan makes all of this visible and lets the user
control it.

The goal: **no data leaves the device except what the user knowingly gives to a service. The user can
see what left, where it went, and when.**

## What it does today

Built in milestones M2 to M4, in both editions, and what Datapavan Advanced adds in milestones W1 to W9 of 0.2.0
([DESIGN.md §13.2](docs/DESIGN.md#132-v020-datapavan-advanced-the-connection-log-next-to-circumvention-tools)). CI checks it on Android 10, 12, 14 and 15 emulators, on
every change on 15 at least, and it was checked on Android 11 and 17 emulators and on Galaxy A40 and A56 phones. The device tests cover Samsung phones and the
emulators only, until phones of other makers join the lab.

- **App and permission audit.** Every installed app, with its install source, dates, dangerous
  permissions and special access (accessibility, notification listener, device admin, overlay, usage
  access, installing other apps, all-files access, battery exemption). *Why:* the access that lets an
  app read the screen or act for the user is spread over many Settings screens, and few people look.
- **Risk checks for VPN users.** VPN apps that can also control the phone, user-installed certificate
  authorities, and USB or wireless debugging. *Why:* a VPN app sees all traffic. With remote-control
  access it can also read messages and login codes, and an extra certificate authority lets someone read
  encrypted traffic. Setup guides for some tools tell users to turn debugging on.
- **Preinstalled data collectors.** System apps from data-collecting companies that the phone maker
  ships, for example Meta's services on Samsung phones, with their state and a guide to disable them or
  to remove them reversibly from a computer. *Why:* the user never installed them, they have no icon,
  and an app cannot remove them by itself.
- **Strict sensor review.** A guided pass through every app that holds microphone, camera or location
  access, with a recommendation for each (*Ask every time* or *Don't allow*). An app that regains access
  comes back to the list. Voice assistants that listen for a wake word are named, with the setting that
  turns it off. *Why:* Android does not let one app change another app's permissions, so the user makes
  each change, and Datapavan makes it quick and keeps watch. On our lab phone, the Google app kept the
  microphone open for its wake word until that was turned off.
- **Device integrity.** The bootloader lock and verified-boot state from hardware key attestation of a
  key Datapavan generates with a challenge of its own, checked as Google's verifier checks it, against
  Google's attestation root certificates, and decoded by a parser in the Rust engine that takes them only
  from the part the secure hardware enforces itself, against Google's list of revoked keys as of the day it
  was fetched (the dataset's `retrieved:` date, which can be older than the data pack); and the age of the
  security patch. A system that hooks the keystore can still fake the check with an attestation key that leaked
  and is not yet revoked, or by passing it to another phone, and a hook inside Datapavan's own process can
  replay a check captured from any phone; short of faking it, a hook can make the check fail, or answer it in
  ways reported as medium rather than as the unlocked bootloader they could hide: under a root of its own; in
  software under AOSP's published root or Google's test root on Android 12 or later, whether the phone declares
  secure hardware or not; in software on Android 10 and 11, where most phones declare no secure hardware, with
  nothing else to hide; or, with root, claiming to be an emulator. None is reported as low. Only a check from a second phone can rule
  those out (planned). *Why:* on a phone with an unlocked bootloader or a modified system, no app can be
  trusted, Datapavan included.
- **Tracker scan.** The code of every installed app, in its base APK and every split, is read by a DEX
  parser in the Rust engine and matched against the εxodus tracker database. Trackers whose code the app
  contains are shown apart from those it only refers to. *Why:* tracking SDKs collect data inside apps
  that the user chose for other reasons, and only their code shows they are there.
- **Connection sharing, remote support and screen recording.** Datapavan's own list of SDKs that can let
  other people's internet traffic pass through the phone, let a support agent see or control it, or
  record what the user does in an app for its maker. Every identifier is read in the SDK its vendor
  publishes. Findings state what was found, what the code does when it is on, and what Datapavan cannot
  check. *Why:* traffic sent through someone's phone is traced back to that person, and it uses their
  data and battery.
- **Genuine or modified VPN and circumvention apps.** The official signing certificates of 53 apps: VPN,
  proxy and circumvention tools, the messengers often used with them, and Datapavan itself, collected
  from the developers' own channels with a grade for the evidence.
  A copy that someone else signed is called modified only on positive evidence; an unknown key is shown
  with its fingerprint, without a warning. *Why:* a modified VPN app sees all of its user's traffic and
  looks exactly like the real one.
- **Signed data packs.** All of this data comes inside the signed app. Newer data will come in packs signed
  with the project's key, which can be imported as files without any network permission. A *Data sources* screen shows each dataset's
  date, licence and the pack's fingerprint, and the app warns when its data is more than six months old.
  *Why:* data must stay current, and a list without the project's signature is refused.
- **Network use per app.** With usage access, which the user grants and nothing requires: what each app
  received and sent on mobile data and Wi-Fi in the last 30 or 7 days, and how much in the background,
  in the same units as the phone's own Settings. Apps not opened for 90 days that still hold a
  permission, special access or background data are listed. Datapavan Basic reads only totals, never
  which app was opened when, and keeps nothing. Datapavan Advanced also reads which app was on screen and
  when, to tell whether you were using an app when it connected, and keeps what it learns only in memory,
  in the connection log you choose to keep and, from 0.3.0, in the few numbers you let it keep for each app (ADR 0046). *Why:* an app the user forgot can still send
  data, and Android's own clean-up skips some apps and all special access.
- **Checking one activity.** On an app's page, the user names what they will do (watch, scroll,
  download, send), Datapavan reads Android's counts, opens the app, and reads again when the user comes
  back, checking that the count is up to date. For activities that only receive, sent bytes appear as
  a share of received ones, next to what acknowledgements alone take. Facts, never alerts (ADR 0025).
  *Why:* a 30-day total cannot be judged, but one activity can.
- **Remediation plan.** Findings become a short session of cards, those that remove the most risk
  first, at a light, medium or strict level. Each card opens the right screen of Android, where the
  user decides; Datapavan changes nothing itself. A journal on the phone records what actually changed,
  notices when a change comes back, and offers undo; a safety floor leaves alone the apps the phone
  needs (ADR 0026). *Why:* a phone in daily use can have hundreds of apps and dozens of findings, and
  nobody works through that by hand. See [docs/REMEDIATION.md](docs/REMEDIATION.md).
- **Easy to find your way.** A summary, the apps with search, filters and orders, the phone, and network
  use, each one tap away; a plain-language card on each app's page; appearance and language settings on
  every Android version (ADR 0027). A long press on the app's icon goes straight to the plan, the apps
  or network use. *Why:* the findings only help if people can reach them.
- **Screen protection.** Every screen of both editions blocks screenshots and screen recordings, and from
  Android 12 other apps' overlays. To ask for help with a screenshot, the settings allow it for one minute.
  *Why:* what Datapavan shows about a phone should not end up in a gallery, a backup or someone else's
  recording ([ADR 0040](docs/decisions/0040-own-safety-in-an-untrusted-environment.md)).
- **Is this copy genuine?** The app shows its own signing key, checks it against its own list, and says
  plainly that the real check is to compare the key with the one published with each release (ADR
  0024). *Why:* a privacy tool is a tempting thing to fake.
- **What the phone's own software installed, and the SIM's operator** (ADR 0050), from 0.2.2. Which apps the phone's own
  software installed, as makers and operators do, as far as Android records it; the operator of the SIM in the phone, with
  no number read; and a page, "Your number and your SIM", on what a code by SMS proves and what to use in its place.
  *Why:* such apps come without the user's asking, and whoever controls a phone number receives its codes.
- **Android's record of last use** (ADR 0060), from 0.3.0, but not in Basic on Google Play. Android keeps when each app last used the
  microphone or a camera, and last read the clipboard. Datapavan can show it on each app's page after one step with a computer and
  a cable, which a guide in the settings explains, and a yes in the app. *Why:* Android shows apps no such record otherwise.
- **Whether a file was entered in a public record** (ADR 0062), from 0.3.0. The project enters each file it publishes in a record that others watch
  (Sigsum), and "Is this copy genuine?" checks the proofs on the phone, with no connection. *Why:* a copy made for a few people would
  have to be entered in the open too.
- **Keep nothing on this phone** (ADR 0047), in both editions, from 0.2.0. At its first start each edition asks
  whether someone else could look through this phone; with the switch on, Datapavan keeps no record of what other apps
  did and no history of what you did. A panic app you connect, such as Ripple, can make it delete its records. *Why:*
  a phone can be searched at a border, at a checkpoint or at home, and what an app keeps is then found. The website's
  [guide](https://datapavan.org/phone-search/) says what it keeps, what it does not, and what no app can hide.

Datapavan Advanced adds, from 0.2.0:

- **Where each app connects.** A VPN that runs on the phone, with no server of its own, notes each connection with its
  app, name, address, network and bytes. "Now" shows the last minutes, and a connection log keeps days only if you
  choose; it keeps nothing until you do (ADR 0040). *Why:* this is the question users actually ask, and only the
  phone itself can answer it.
- **Beside your circumvention tool** (ADR 0038). Advanced stays the phone's VPN and sends the apps you choose through
  the tool's local proxy, so the tool becomes a pipe, not the owner of the network. It finds the tool by itself, from
  the table of tools, and the website has a guide for each tool with a VPN or proxy mode, 21 of them with the steps of its
  proxy mode. *Why:* Android allows one VPN at a time,
  and people under censorship should not have to choose between access and safety. See
  [docs/RESTRICTED-REGIONS.md](docs/RESTRICTED-REGIONS.md).
- **WireGuard** (ADR 0035). The apps you choose go through WireGuard servers you add, such as your VPN provider's, from configuration files you
  add. *Why:* many VPN services hand out WireGuard files, and Advanced can carry them while it keeps its own view.
- **Encrypted DNS** (ADR 0042). The names that apps going directly look up are sent by Oblivious DoH by default, so
  the relay does not see the name and the resolver does not see the phone's address. Where that does not answer, other
  encrypted resolvers do, each of which sees both, and the network screen names the one in use. *Why:* a network can
  read plain DNS, and change it.
- **Tracker blocking** (ADR 0053), off until you turn it on: the hosts of Datapavan's own table of tracker SDKs, with
  a one-tap undo. *Why:* the user can keep an app and still refuse its trackers' hosts.
- **When the microphone and the cameras were in use** (ADR 0060), from 0.3.0. While the VPN is on, "Now" says how many uses there
  were, and for how long while the screen was off, and the pages "Microphone" and "Cameras" list each use of the last 24 hours with the apps that may have done it, and why each is
  there. *Why:* Android tells other apps that a microphone is in use and never by which app, so without a record nobody can check
  this afterwards. Datapavan names no app as the one that did, but where Android's own record, above, leaves only one.
- **What went outside the VPN** (DESIGN §13.3, BH4), from 0.3.0. Android's own count, set beside what the VPN carried: how much each app that you
  left out sent and received, and how much the others did in a time without the VPN. It needs usage access. *Why:* a view that is
  silent on what it did not see would be taken for a whole one.
- **Which apps keep a connection open while you are not using them** (ADR 0046), from 0.3.0: for how long, with whom and at what rhythm. It is a
  fact and no warning: messengers, players and push services do it.
- **Traffic shapes** (ADR 0061), from 0.3.0. What each app sends in the background, compared with what it sent on the other days Datapavan
  keeps, in all and by kind of destination, and an upload that is kept up, stated by its rate and size only, for example about 8 small packets
  a second for some minutes, never by what it may carry. Datapavan never decrypts what apps send. *Why:* content stays encrypted, but its
  shape does not; and since a baseline learned on the phone only detects change, uploads are also split by kind of destination.
- **A home-screen widget** (ADR 0046), from 0.3.0, if you put it there: whether the VPN is on, how many apps you were not using sent data, and how
  much. It names no app, and there is none with "Keep nothing on this phone".
- **"Only Oblivious DoH"** (ADR 0042), from 0.3.0, off by default: the names of apps that go directly go that way or get no answer. *Why:*
  whoever wants no resolver to see their address with a name should not have to watch which way is in use.
- **What it says it cannot hide** (ADR 0041). Android tells every app that a VPN runs, and Advanced says so; an app
  that refuses a VPN can be left out of it. *Why:* for someone without a circumvention tool, the VPN itself can be the
  signal.

## What comes next

Each item is designed in [docs/DESIGN.md](docs/DESIGN.md) and [docs/VPN.md](docs/VPN.md), but not built
yet. They land in Datapavan Advanced; what needs no network comes to Datapavan Basic as well. What came with 0.3.0 stands
above, marked "from 0.3.0", and in the [changelog](CHANGELOG.md).

- **What an app sends, beside what the lab measured** (ADR 0028). The guided check compares an app with the project's own measurements of
  its kind of app. *Why:* a baseline learned on the phone only detects change, so what an app did from the first day looks usual there.
- **Fuller blocking** (the milestone v0.3, not the release 0.3.0): network access per app, and "notifications yes, hidden uploads no", which allows
  an app the network only while it is on screen. *Why:* notifications arrive through the system's push service,
  so most apps need no connection of their own in the background.
- **Reports** (v0.4): a weekly report, a GDPR Article 15 data-access request for each company whose
  trackers were seen, and each app's declared data practices compared with what was observed. *Why:*
  every observation is a concrete reason to ask a company what it holds.

## What it cannot do

On a stock phone Datapavan has the limits of an app. It never decrypts what apps send. Datapavan Advanced reads only
what a connection's start shows any network: the names in it, as in QUIC's first packets, whose keys are public, and
the request an app sends to a proxy of its own. It also answers the names apps look up, and where it passes an app's
plain HTTP to the network's own proxy, it reads each request's first line and fields in memory. Unencrypted traffic
passes through it as through any network. It cannot remove the maker's system apps without a computer, control firmware or the modem,
or clean a phone that is already compromised; it finds the risk and guides the user. Each limit, and the
stage that addresses it, is listed in [docs/DESIGN.md](docs/DESIGN.md#2-what-we-can-and-cannot-protect).

The tracker scan looks for known names in an app's code, as εxodus does, so an SDK that is renamed,
obfuscated or loaded later is missed. Finding nothing is not proof that nothing is there.

Datapavan Advanced cannot hide that a VPN runs, and it changes no address: it is not a VPN service. It does not see
the traffic of apps left out of it, of another VPN, or of a work profile, a private space or another user. An app that
can list installed apps sees that it is installed, and its VPN's DNS address and packet size are Datapavan's own ([ADR 0041](docs/decisions/0041-visibility-and-coexistence.md)).

## Checking a copy

Datapavan Basic and Datapavan Advanced 0.2.2 are on [GitHub Releases](https://github.com/visadahyu/datapavan/releases/tag/v0.2.2)
and the website ([Basic](https://datapavan.org/download/datapavan-basic-0.2.2.apk),
[Advanced](https://datapavan.org/download/datapavan-advanced-0.2.2.apk)). F-Droid is asked after about 2027-01-28, after the
three months of development its policy asks for. [Obtainium](https://github.com/ImranR98/Obtainium) can follow this repository's URL. Each edition
has a signing key of its own (ADR 0049). From 0.2.0 one tag holds both editions, `datapavan-basic-<version>.apk` and `datapavan-advanced-<version>.apk`,
with one signed notes file that names each APK's hash and each edition's certificate; in Obtainium, the APK filter
`datapavan-basic-.*\.apk` or `datapavan-advanced-.*\.apk` picks the edition. Basic on Google Play, in a closed test since
2026-11-30, is signed by Google (ADR 0031). Every other genuine copy of Datapavan Basic is signed with one key, and the SHA-256
fingerprint of its certificate is:

```
FA:6A:24:04:2A:BC:AC:8B:
D0:09:01:10:F7:04:FF:EF:
E7:DA:D3:AD:F5:DB:38:FB:
07:38:90:AB:4C:B1:FA:84
```

Every genuine copy of Datapavan Advanced, from its first release, 0.2.1, is signed with a key of its own, and the
SHA-256 fingerprint of its certificate is:

```
73:D9:D0:8A:38:26:3D:DC:
0A:9C:7C:B2:F1:13:BD:28:
F7:4B:E2:F1:14:76:BE:BC:
58:E4:CC:51:F2:BA:94:03
```

Compare it at the first install, with a tool other than Datapavan itself, since a fake can show any
text: for example [AppVerifier](https://github.com/soupslurpr/AppVerifier) on the phone, or
`apksigner verify --print-certs` on a computer. After that, Android refuses updates signed with another
key. **Genuine Datapavan Basic never has internet access. Genuine Datapavan Advanced, from 0.2.0, uses it only
for your apps' traffic and to look up names. It sends nothing to the project. It never asks for your camera,
microphone, location, contacts, messages or call log. From 0.3.0, Datapavan asks for only one permission over USB,
and only in its own guide. No Datapavan app ever asks you for money.** The privacy
policy [lists each connection](PRIVACY.md#what-datapavan-advanced-connects-to). Until 0.1.2 the sentence said that
genuine Datapavan has no internet access, which stays true of Basic.

Datapavan Basic on Google Play has a package of its own, `org.visadahyu.datapavan.lite`, and Google signs it with keys
of its own ([ADR 0031](docs/decisions/0031-datapavan-basic-on-google-play.md)). Android 16 and lower see this
certificate:

```
1C:E6:F5:D4:44:D8:27:35:
05:EA:E3:0B:CE:E0:D1:E3:
E5:2A:DC:0F:79:26:23:50:
3A:6D:65:B4:C9:D4:BA:57
```

Android 17 and higher see two others, which Google Play's "quantum-ready" signing pairs: a classical certificate and a
post-quantum (ML-DSA-65) one, the one Android names as the signer:

```
F6:E1:65:E6:E1:3A:11:03:
D8:09:B0:24:0C:DC:9D:80:
05:0A:A1:43:E6:6F:09:7D:
AA:16:EA:B5:16:BD:96:05
```

```
4B:EE:65:B0:72:2C:72:28:
C6:27:7E:EC:9F:38:9D:7C:
00:5E:95:2B:60:54:FC:38:
72:77:4A:DF:9A:BD:00:FC
```

The copies of Datapavan Basic that Google Play serves, from 0.2.0-ct2 of its closed test on, also carry a list of
their code files signed with a key that Google never holds ([ADR
0057](docs/decisions/0057-code-transparency-on-google-play.md)). The SHA-256 fingerprint of its certificate is:

```
09:05:BE:50:54:09:EB:9B:
95:8E:F4:5E:9D:26:FF:FD:
66:2B:65:36:DB:42:82:E1:
E2:1F:86:7E:64:C4:54:4E
```

[keys/](keys/README.md#the-code-transparency-certificate-of-datapavan-basic-on-google-play) says how to check a copy
installed from Google Play against it.

Data packs are signed with the key `RWSw7mCAus7/cGyV88xK46P7J51/oMhXNl/V6+25UHD888smCReEQdRB`, and release notes with
`RWQ/vFWwVJPevJW9d5d398A2Pp/MTT0TkpvR+7gsVitHUETHkb92YCvk`. From 0.3.0, each published file's entry in the public record
(ADR 0062) is signed with `RWT92O+Dyq6s6eikD9x4HyNt7PeNgZY/afYEfHpWNcTXNnhmMJyY5moI`. The files, and the commands that
check with them, are in [keys/](keys/README.md).

## Three stages

1. **A layer app** for individuals on stock Android, without root (this repository today).
2. **Datapavan Enterprise**, the edition for organisations, in Device Owner mode: system apps disabled, the VPN
   enforced, permissions set by policy. Its path is reviewed afresh when stage 2 begins.
3. **A hardened Android-based OS** on partner hardware, for users who need control of the whole stack.

## Principles

- **No internet permission in Datapavan Basic.** The app cannot open a network connection, and the build fails if
  anything adds the permission. Newer data arrives as signed packs that the user imports as files
  ([DATA-PACKS.md](docs/DATA-PACKS.md)), so the app itself contacts no server.
- **Local-first.** All analysis happens on the device. Datapavan has no servers that receive user data; only what you
  write to the project by mail lies on its mail server ([PRIVACY.md](PRIVACY.md)).
- **Zero telemetry.** Datapavan collects nothing about its users and contains no analytics SDKs. It learns
  from its own lab, never from its users' phones ([ADR 0016](docs/decisions/0016-no-user-data.md)).
- **No Google Play Services.** It does not depend on Google's services.
- **Open source.** You can read the code behind these claims. `scripts/reproducible.sh` compares two release
  builds, [docs/CHANNELS.md](docs/CHANNELS.md) records F-Droid's build matching ours on one commit, and
  releases are signed with keys kept offline.
- **Plain language.** Every finding is explained so that anyone can understand it.
- **Hands off other apps.** Datapavan never modifies or injects into other apps. It works only at the system and network level.

## Name

*Datapavan* is built from two Old Persian elements found in Achaemenid inscriptions. *dāta* means "law" and
*pāvan* means "protector", as in *xšaçapāvan*, "protector of the realm". In Old Persian the compound
means "protector of the law". In English it also reads as "data protector".

Datapavan is planned to be maintained by the **Visadahyu Foundation**. *Visadahyu* means "of all nations",
from Xerxes' inscription on the *Gate of All Nations* at Persepolis.

The history and meaning of both names are in [docs/NAMES.md](docs/NAMES.md); logos and colours are in
[brand/](brand/README.md).

## Documentation

| Document | Content |
|---|---|
| [ROADMAP.md](ROADMAP.md) | The three stages, releases and milestones, and their status |
| [docs/DESIGN.md](docs/DESIGN.md) | Stage 1 design: scope, architecture, threat model, internationalisation |
| [docs/VPN.md](docs/VPN.md) | Design of the local VPN (v0.2 and v0.3) |
| [docs/REMEDIATION.md](docs/REMEDIATION.md) | The remediation plan: levels, actions, safety floor, evidence |
| [docs/DATA-PACKS.md](docs/DATA-PACKS.md) | Signed data packs: how data reaches a phone without network access |
| [docs/LAB.md](docs/LAB.md) | The traffic lab: measuring apps on the project's own phones |
| [docs/RELEASE.md](docs/RELEASE.md) | Releasing: the offline keys, the checklist, reproducible builds |
| [docs/CHANNELS.md](docs/CHANNELS.md) | Where releases go: GitHub, the website, F-Droid (from 2027), Obtainium |
| [docs/DEVICES.md](docs/DEVICES.md) | Phones Datapavan has been tried on, and how to add one |
| [keys/](keys/README.md) | The signing certificate and public keys, and how to check with them |
| [docs/RESTRICTED-REGIONS.md](docs/RESTRICTED-REGIONS.md) | Working under censorship and surveillance |
| [docs/FOUNDATION.md](docs/FOUNDATION.md) | Charter principles of the Visadahyu Foundation |
| [docs/decisions/](docs/decisions/README.md) | Architecture decision records, including the licences of every dataset (ADR 0015) |
| [docs/spikes/](docs/spikes/) | Feasibility spikes and what they found on real devices |
| [docs/NAMES.md](docs/NAMES.md), [brand/](brand/README.md) | Names, logos and colours |
| [PRIVACY.md](PRIVACY.md), [SECURITY.md](SECURITY.md) | Privacy policy, vulnerability reporting |
| [docs/REVIEW.md](docs/REVIEW.md) | How to review Datapavan: where to start, how to build and check a release, how to report |
| [CONTRIBUTING.md](CONTRIBUTING.md), [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), [CHANGELOG.md](CHANGELOG.md) | Working on the project |

## How this project is built

Development is **AI-assisted**. Design decisions are made and approved by the maintainer
(mehdashti). Much of the code and documentation is drafted with AI agents (Claude, by Anthropic) and
reviewed by the maintainer before it is committed. Commits made this way carry an `Assisted-by:` trailer.
The rules for contributors are in [CONTRIBUTING.md](CONTRIBUTING.md#ai-assisted-contributions).

**What is public and what is not.** Strategy, funding, legal questions under review and the research
behind them are kept in the maintainer's private repository. Every decision that changes what
the software does, or how it treats its users, is published here with its reasons, as an
[architecture decision record](docs/decisions/README.md), together with the spikes that measure the
software's behaviour.

## Building

Requirements (versions are pinned in the repository; CI installs exactly these):

- JDK 21. The Gradle daemon is pinned to it and never downloads a JDK by itself.
- Android SDK with `platforms/android-37.0`, `build-tools/37.0.0` and `ndk/30.0.16248370`. Set `ANDROID_HOME`, or `sdk.dir` in `android/local.properties`.
- Rust through `rustup`. The exact toolchain and Android targets come from `rust-toolchain.toml`.
- `cargo install cargo-ndk --version 4.1.2 --locked` and `cargo install cargo-deny --version 0.20.2 --locked`.
  Gradle runs cargo from `$CARGO`, else `$CARGO_HOME/bin/cargo` (default `~/.cargo/bin/cargo`), else
  `cargo` on `PATH`. `cargo deny` needs network access to fetch the advisory database.

```sh
scripts/check.sh                          # every quality gate CI runs
scripts/smoke.sh                          # smoke test on a connected emulator or phone
scripts/verify-audit.sh                   # end-to-end check of the audit's findings (emulator only)
scripts/screenshots.sh                    # screenshots in every language, accessibility check (Android 13+)
scripts/emulator-shards.sh                # CI's emulator checks on up to three local emulators at once
scripts/fuzz.sh                           # fuzz every Rust parser (pinned nightly and cargo-fuzz)
cd android && ./gradlew assembleDebug     # debug APK, including the Rust library
```

Every Gradle dependency is checked against `android/gradle/verification-metadata.xml` (SHA-256).
After a deliberate dependency change, regenerate it **from an empty Gradle home** (a warm cache hides
metadata files), check it with a forced refresh, and review the diff:

```sh
cd android
export GRADLE_USER_HOME="$(mktemp -d)"
./gradlew --no-daemon --write-verification-metadata sha256 \
    lintDebug lintRelease testDebugUnitTest assembleDebug assembleRelease bundleRelease
./gradlew --no-daemon --refresh-dependencies \
    lintDebug lintRelease testDebugUnitTest assembleDebug assembleRelease bundleRelease
```

For now the file covers Linux build hosts only.

## Licence

Apache License 2.0. See [LICENSE](LICENSE).
