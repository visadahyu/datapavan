# Roadmap

Datapavan grows in three stages. Each stage stands on its own and makes the next one possible.
Technical details for stage 1 are in [docs/DESIGN.md](docs/DESIGN.md).

| Stage | What | Who it serves | Control over the phone |
|---|---|---|---|
| 1 | Layer app for stock Android, no root | Individuals | What a normal app may do |
| 2 | Datapavan Enterprise, for organisations (its path is reviewed afresh when stage 2 begins) | Organisations | Fleet policies, system apps disabled, VPN enforced |
| 3 | Hardened Android-based OS on partner hardware | High-security organisations and users | The whole software stack |

Status legend: ✅ done · 🔄 in progress · ⏳ planned.

**Three editions of one app** ([ADR 0045](docs/decisions/0045-three-editions-of-one-app.md), the maintainer,
2026-11-13), so that each person installs one app:
- **Datapavan Basic:** the audit, with no internet, ever. It is today's app, and gains every later feature that needs
  no network.
- **Datapavan Advanced:** all that stage 1 adds, with internet only for the user's own traffic: the network part's local VPN (v0.2),
  blocking (v0.3), reports (v0.4) and the expert tool.
- **Datapavan Enterprise:** stage 2.

Basic and Advanced are free for everyone. A person at risk can keep Basic alone, or beside Advanced, which Basic
checks from outside. The two share one version line (the maintainer, 2026-11-14): the first release of Advanced is
Datapavan Advanced 0.2.1, built from the same commit as Datapavan Basic 0.2.1 and published with it on 2026-12-13
(0.2.0 was tagged and never released: [CHANGELOG.md](CHANGELOG.md)). The milestones keep their numbers: v0.1, the audit, is Basic; v0.2's network part, v0.3's
blocking and v0.4's reports land in Advanced, and what of them needs no network comes to Basic as well. A milestone's
number is not a release's: the release 0.3.0, "behaviour", belongs to the milestone v0.2, and v0.3's blocking is not in it.

---

## Stage 1: the layer app

**Release gates** ([ADR 0039](docs/decisions/0039-release-gates.md), decided on 2026-11-12 after a re-audit of
the project against the field's best). Every release passes:
- a truth check of the public documents against the code;
- matching builds from CI and from F-Droid's build image before signing ([ADR 0043](docs/decisions/0043-release-integrity-and-repository-controls.md));
- a green CI matrix from Android 10 up;
- native review of care and safety texts;
- licence statements and an SBOM that match what ships.

Datapavan Advanced's first release, 0.2.1, adds its own gates:
- saying what other apps see of it, and leaving an app out of the tunnel ([ADR 0041](docs/decisions/0041-visibility-and-coexistence.md));
- the local-network rule;
- the forwarding path's known gaps closed;
- tools whose proxy takes no password, or whose UDP relay accepts other apps, handled as ADR 0041 says;
- its own safety ([ADR 0040](docs/decisions/0040-own-safety-in-an-untrusted-environment.md));
- a compatibility matrix kept current;
- four things the user meets directly: a page that says what Advanced cannot see, a speed and battery budget
  measured per release, wording tested with people who are not experts, and a way for the user to flag a finding
  they think is wrong;
- a second way to get the apps;
- accessibility: Advanced's screens pass every check that [ACCESSIBILITY.md](docs/ACCESSIBILITY.md) lists, a
  TalkBack walk of every screen in English, Persian and Arabic among them, with nothing left unlabelled, and the test
  with real users includes at least one person who uses a screen reader every day, and one who uses large text or
  magnification.

Until an independent security review, both editions are published as previews and say so in words; for 0.2.0, now
0.2.1, the maintainer decided this on 2026-11-30, in place of keeping Advanced to identified testers (ADR 0039, as amended), and
its notes name each gate it does not meet. 1.0 is reached by the gates, not by a count of features.

### v0.1 "Audit", Datapavan Basic: no VPN, no INTERNET permission

The app cannot open a network connection. That is the strongest trust signal we can give.

| Milestone | Content | Status |
|---|---|---|
| M1 | Skeleton: Android app, Rust core, JNI bridge, i18n and RTL, quality gates, CI, brand | ✅ |
| M2 | App inventory and permission audit, including special access (accessibility, notification listener, device admin, overlay, usage access, VPN, install unknown apps, battery-optimisation exemptions), plus risk checks for VPN users: VPN apps with remote-control access, user-installed certificate authorities, enabled debugging; device integrity from hardware key attestation. Preinstalled system apps from data-collecting companies (for example Meta's services that device makers ship), with their state and a guide to disable or remove them reversibly. Apps that hold microphone, camera or location access, with a link to the system's privacy dashboard | ✅ |
| M3 | Tracker SDK scanner: a DEX parser in the Rust engine, matched against a tracker-signature database and Datapavan's own list of traffic-sharing, remote-support and screen-recording SDKs ([ADR 0019](docs/decisions/0019-traffic-sharing-remote-support-sdks.md)); installed VPN, proxy and circumvention apps checked against their developers' official signing certificates, Google Play copies included ([ADR 0018](docs/decisions/0018-app-signing-certificates.md)); datasets shipped as signed data packs that the user can also import as files, without network access ([DATA-PACKS.md](docs/DATA-PACKS.md)); each entry that names a company records its evidence, with a public way to dispute it (ADR 0015). Done on 2026-10-30: the scan finds every tracker of the εxodus reports for 22 apps of the same version ([spike](docs/spikes/2026-10-m3-exodus-comparison.md)), and a re-signed copy of a known app is reported as modified | ✅ |
| M4 | Network usage per app, from `NetworkStatsManager`; unused apps from usage access, for the remediation plan ([ADR 0022](docs/decisions/0022-network-use-and-unused-apps.md)). Done on 2026-10-31: every app's size matched Settings on an Android 17 emulator, and the A40's ten largest Wi-Fi rows within 0.07 % ([spike](docs/spikes/2026-10-m4-network-use.md)) | ✅ |
| M5 | The app's structure and settings ([ADR 0027](docs/decisions/0027-app-structure-and-settings.md)), with the plain-language card per app: built on 2026-11-03. Release steps prepared on 2026-11-03 ([docs/RELEASE.md](docs/RELEASE.md)); a reproducible release build (`scripts/reproducible.sh`). Plain-language UI, brand theme (built on 2026-11-03, contrast checked by `ThemeTest`), first release on GitHub, submission to F-Droid. The data-signing key, made offline before the release ([docs/DATA-PACKS.md](docs/DATA-PACKS.md#keys)). Defences against fake copies of Datapavan, with fingerprints published in at least two places before the release ([ADR 0024](docs/decisions/0024-fake-copies-of-datapavan.md)); the in-app self-check and the sentence to teach were built on 2026-11-03, the keys were made offline on 2026-11-06 ([keys/](keys/README.md)), and Datapavan's own row is in `data/app-signers`. The remediation plan ([docs/REMEDIATION.md](docs/REMEDIATION.md)): three levels, a short queue of actions ordered by impact, each confirmed in one tap, a journal with undo, and a safety floor that no level can lower. The guided check of one activity in an app, and two facts about traffic that need no comparison ([ADR 0025](docs/decisions/0025-guided-check-and-traffic-facts.md), [spike](docs/spikes/2026-11-guided-check.md)): built on 2026-11-02 and checked end to end on the emulator (`scripts/traffic-lab/verify-check.sh`). The remediation plan's part for v0.1 ([ADR 0026](docs/decisions/0026-remediation-plan-v0.1.md)): built on 2026-11-03 and checked end to end on Android 11, 15 and 17 emulators (`scripts/verify-plan.sh`, also in CI) | 🔄 |

The data behind M3 keeps growing next to the later milestones:

- SDKs known only from research (IPIDEA's, PROXYLIB and others) join the list once samples are read
  offline; Bright SDK, Massive, Honeygain and Repocket once an official app or artefact is read.
- Keys of Google Play copies for older Android versions, from Play emulators with Android 11 to 13.
- A second official channel for keys read only once, and the first hybrid (v3.2) signatures.
- An informational note for apps that use the name or icon of a listed app (ADR 0018, decision 8).
- Apps named in reports on networks that relay traffic, matched by package and certificate
  (ADR 0019).
- Trackers from the app's own company group ([ADR 0020](docs/decisions/0020-same-company-trackers.md)):
  the rule and the first owners are done; more owners and publishers follow, among them the makers'
  own keys from their Digital Asset Links files.
- The phone maker's software and system keys that cannot be trusted
  ([ADR 0023](docs/decisions/0023-maker-software-and-system-keys.md)): the system key is read on the
  phone and checked against AOSP's public test keys, Google's development keys and the platform keys
  Google listed as leaked in 2022; further leaks join `data/system-keys` as they are published.
- Tracker capabilities that need a service the phone lacks
  ([ADR 0021](docs/decisions/0021-service-dependent-capabilities.md)): the service check and seven
  capabilities are done; more follow as their vendors' artefacts are read, and the check still needs
  a device matrix. The scan's lower memory and parallelism by memory are done.

Also for v0.1: shortcuts on the launcher icon (a long press opens the plan, the apps or network use
directly), built on 2026-11-05 and checked by `scripts/verify-shortcuts.sh`, also in CI. They need no
background work and put nothing new on the home screen. Their labels follow the phone's language, also
when another language is chosen in Datapavan's settings: Android reads a static shortcut's labels in
the system's language (seen on Android 15). A home-screen widget
does not come with v0.1: it would show the counts and warning colours that ADR 0025 and ADR 0026 rule
out, tell anyone who looks at the phone more than the icon does, and need the background queries that
disturb the guided check.

Also for v0.1, since 0.1.1 (built on 2026-11-07): a way to learn of a newer version, for copies
installed by hand. Datapavan has no internet access, so it cannot ask whether a newer version exists,
and someone who installed it from a file, not through F-Droid, Obtainium or Google Play,
heard of an update only by chance: the first testers of 0.1.0 had no way to learn of 0.1.1.

- **Newer versions, in Settings' About page:** the release's date, and a sentence that Datapavan cannot
  check for a newer version itself. The website's and GitHub's addresses as text that can be copied, so
  that someone on a watched network can open them in a browser of their choice, such as Tor Browser;
  GitHub's for networks where the website does not load. A button opens the website's download section
  in the user's language in the browser: the app itself still connects to nothing.
- **A reminder of the version's age:** about four months after the release, by the phone's clock, the
  overview says so in one calm line, as it does for old data, and leads to About. The date is set with
  the version in the build file, so reproducible builds still agree, and nothing is sent.
- **On the website:** the download section shows what changed in the current version, from the store
  changelog that is translated and reviewed in eight languages.

Datapavan Basic on Google Play will leave out the reminder and the button, since Play updates it.

Checks left from M4 (ADR 0022):

- How Android counts traffic through a VPN service and through a local proxy app.
- Whether Android 13 to 16 also lock usage access for apps installed from a file. Android 17 does, on the
  emulator and on a Galaxy A56, and the allowance survives an update installed the same way.
- The units of other vendors' data-usage screens, Android 10, and mobile data on a Samsung phone.

### v0.2, the network part, in Datapavan Advanced: local VPN, observing, with tracker blocking

A **local** VPN: no server is involved and the user's IP address does not change. It is the network part of
Datapavan Advanced, while Datapavan Basic keeps the audit with no internet
([ADR 0045](docs/decisions/0045-three-editions-of-one-app.md)), and its first release names flows by the QUIC server
name and recognises apps' own encrypted DNS (ADR 0045, decision 11). Before this version
starts, a spike picked the packet engine on 2026-11-07: Android's own TCP stack reached through rewritten addresses, in Rust ([ADR 0012](docs/decisions/0012-packet-engine.md)). Design: [docs/VPN.md](docs/VPN.md).

Several releases, each of use on its own (the maintainer, 2026-11-09, then of two: a release with the connection log alone
would leave out everyone who already runs a VPN or a circumvention tool, since Android allows one VPN at a
time, and every release costs an offline signing session and texts reviewed in eight languages):

1. **Datapavan Advanced 0.2.0, the connection log, next to circumvention tools:** the local VPN service with its packet engine. It keeps
   a connection log per app: domain, IP, organisation, bytes, time, foreground or background. Names
   come from DNS, the TLS and QUIC server names, and apps' own encrypted DNS is recognised. The audit
   reads the log inside Advanced (ADR 0045).
   Advanced works beside every tool the user has, as far as Android allows (one VPN at a time), since the tools themselves can take
   people's data ([RESTRICTED-REGIONS.md](docs/RESTRICTED-REGIONS.md)). It brings SOCKS5 chaining
   with UDP, a WireGuard upstream for VPN providers that offer one (Proton VPN, Mullvad and others),
   the user's tool and its proxy port found by Advanced itself (asking Android who owns the port worked
   on 2026-11-08, [spike](docs/spikes/2026-11-packet-engine.md)), a password for the tool's proxy
   where the tool allows one, apps' own built-in proxies named (Telegram's, for example), per-tool
   guides, a DNS resolver of the user's choice with a strict setting, and blocking of tracker domains,
   off until the user turns it on and undone in one tap. Fuller blocking stays in v0.3. Proxy-like
   behaviour flagged (W8's part 2b) is not in 0.2.0: its thresholds need sessions of real apps on the
   A40 and the maintainer's word.
   A public transparency log of the releases (Sigsum, [ADR 0043](docs/decisions/0043-release-integrity-and-repository-controls.md))
   is not in 0.2.0 either: it comes with 0.3.0, under an ADR that adds checking its proofs in the app and a monitor of
   the log (the maintainer's decision D3 of W9's part 4, 2026-11-30).
2. **Datapavan Basic and Advanced 0.2.2, a small update** (the maintainer, 2026-12-23), published on 2026-12-27,
   whose changes [CHANGELOG.md](CHANGELOG.md) lists. It repairs five weaknesses of Advanced 0.2.1. In Advanced, the tunnel also comes
   back after its process died or after an update, an update's fault of Android's is passed by, Android 10's lost
   descriptors are counted ([ADR 0066](docs/decisions/0066-android-10s-lost-descriptors.md)), a clear forgets the names it
   left, and names are answered faster where a way of encrypted DNS is down; in both editions, what the phone's own
   software installed, the SIM's operator and the page "Your number and your SIM" (see "Mobile operators and SIM cards"
   below).
3. **Datapavan Advanced 0.3.0, behaviour** (called 0.2.2 until 2026-12-23): the sensor log, the cross-checks and the learned traffic shapes, planned in
   [DESIGN.md §13.3](docs/DESIGN.md#133-v030-behaviour) (2026-12-13); what of them needs no network comes to Datapavan Basic 0.3.0 as well. Their
   feasibility spikes come first, so 0.2.0 does not wait for their results. They were planned as 0.2.1, a number that
   went to the release of 0.2.0's fix (2026-12-11).
4. **After 0.3.0, a provider's WireGuard configuration with fewer steps, and the downloaded copy deleted** (proposed on 2026-12-15; [ADR
   0072](docs/decisions/0072-a-providers-wireguard-file.md), accepted on 2027-01-02). Today the user makes the file on the provider's account
   page, downloads it and imports it into Advanced, and the file stays in Downloads with its private key in clear. What comes:
   - once the tunnel answered, a button that deletes the downloaded file, where that is safe;
   - the provider's own page opened in the user's browser from Advanced, where the user signs in, and the file chosen from Downloads after it.

   Not built, and why, in the record: the downloaded file does not open straight in Advanced, and no provider's interface is called. A key
   pair made on the phone, for whoever runs a server, would be a record of its own.

   Never: storing a provider's password or account number, driving its sign-in page, or solving its CAPTCHAs.
5. **The release after 0.3.0: a check of the user's own network** (proposed on 2026-12-15; made that release's main subject by
   the maintainer on 2026-12-27; research and an ADR come first). In Advanced, it says whether the network the phone is on
   blocks or tampers with connections, and how: names changed in DNS, server names refused in TLS, addresses blocked, QUIC
   or other UDP refused, transfers cut or slowed after a few kilobytes. From that it says which kinds of tunnel are likely
   to pass, matches them against the table of tools, and adds what is known about each way still open: whether it is
   encrypted end to end, and the flaws on record for the tools that use it. Once the user turned a tool on, it checks
   whether that tool passes. It has three layers:
   - what the engine sees of the person's own traffic while the VPN is on, with nothing sent for it: how connections end,
     and whether the same name passes by another way or on another network;
   - published measurements of the user's network from OONI's open data, which send no test over the network;
   - tests of its own, run only when the user asks and after a plain statement that the network's operator can see
     them, and that the law of some places punishes such tools; never in the background, and with no list of forbidden sites.

   Every finding carries how sure it is and its date, stays on the phone, and is said as likely, never as a promise that a
   tool will pass. The methods are published so that anyone can repeat them. Open questions for the research first: how
   reliably a phone can tell kinds of blocking apart, and from ordinary congestion or a server that refuses by itself; how
   findings map to the tools that work, against measured ground truth; and how the risk of a way left open is stated. If the
   telling proves weak, the first layer alone is built. OONI's own engine is GPL-3.0, so whether any of it can be reused is
   part of the ADR.

The milestones of 0.2.0, W1 to W9, with what each must show before it counts as done, are in
[DESIGN.md §13.2](docs/DESIGN.md#132-v020-datapavan-advanced-the-connection-log-next-to-circumvention-tools).

Where it stands on 2026-12-31: the four items before W1 are drafted (ADRs
[0034](docs/decisions/0034-network-permissions.md), [0035](docs/decisions/0035-wireguard-upstream.md) and
[0036](docs/decisions/0036-ip-to-organisation-dataset.md), accepted; the table of tools in `data/tools/`). W1, the
network part's skeleton, and W2, the packet engine in the product, are in `main`: every app's traffic passes through
the network part on the Android 11, 15 and 17 emulators and the A40, each flow with its app, at less CPU than the
spike's engine. W3, a name for every flow, and W4, the connection log ([ADR
0037](docs/decisions/0037-connection-log-storage.md)), are in `main` too, but for W3's ten-app comparison, which needs
a test account, and W4's runs on the A40 and an Android 10 emulator. W6, chaining through the user's tool ([ADR
0038](docs/decisions/0038-dns-of-chained-apps.md)), was accepted and merged on 2026-11-11. W5, and W7's parts so far,
are in `main` too. W8 is in `main` but for part 2b: encrypted DNS for apps that go directly ([ADR
0042](docs/decisions/0042-dns-of-apps-that-go-directly.md)), apps' built-in proxies named ([ADR
0052](docs/decisions/0052-apps-built-in-proxies.md), accepted 2026-11-25 with the proxy record's unit C, which lets
the user log one app's proxy from its row or its page), tracker blocking ([ADR
0053](docs/decisions/0053-tracker-blocking.md)) and the per-tool guides, translated; an ODoH relay of the project's
own is proposed in [ADR 0055](docs/decisions/0055-an-odoh-relay-of-the-projects-own.md); Android's own labels, read
from the phone in both editions ([ADR 0054](docs/decisions/0054-android-labels-read-from-the-phone.md), accepted
2026-11-21), are in `main`; and so are W9's parts 1 to 3b: part 1, the profile's core of [ADR
0047](docs/decisions/0047-profile-for-phones-that-may-be-searched.md) with its wipes, the PanicKit responder and
Advanced's own lock (`w9-profile`, 2026-11-29; ADR 0047's decision 7 amended that day at the maintainer's word); part
2, Advanced's onboarding, its setup checklist, the summary notification and two Quick Settings tiles (`w9-onboarding`,
2026-11-30); part 3, the profile's reach into apps' own proxies, tracker blocking, the one-app and one-tool choice and
the tools' own connections, with Basic's own question (2026-11-30); and part 3b, which seals the network part's small
settings under key A (`network.SealedSettings`, `w9-wrap`, 2026-11-30). W9's threat model's fixes are in `main` too
(`w9-threat-b`, `w9-threat-fa`, `w9-threat-fb`, 2026-12-01). W9's part 4, the release's own work, brought the
translation of every waiting string into the seven other languages (2026-12-03), the TalkBack walk of 81 screens
(2026-12-05), the network part's memory budget and the release workflow's dry runs; on 2026-12-09 the version was set
to 0.2.0 for both editions, the release candidate, on `gate2`, and v0.2.0 was tagged on 2026-12-10. Its signing was
held on 2026-12-11, at the maintainer's word, for a flaw found by measurements of ADR 0058's option B: Advanced's
encrypted DNS counted no failure on any network Android had not validated, not only behind a captive portal ([ADR
0042](docs/decisions/0042-dns-of-apps-that-go-directly.md), point 6). 0.2.0 is never released; 0.2.1, with the fix,
was tagged on 2026-12-11, signed offline on 2026-12-12 and published on 2026-12-13, both editions as previews. Its
battery test on the Galaxy A56 ran one window of the four, which the maintainer accepted as passed ([DESIGN.md
§13.2](docs/DESIGN.md#132-v020-datapavan-advanced-the-connection-log-next-to-circumvention-tools) has the result). How
W5's per-app view is met, live, with which apps sent while the user was not using them, is decided in [ADR
0046](docs/decisions/0046-live-activity.md) (2026-11-14), and a profile for people whose phone may be searched, which
keeps nothing of use, in [ADR 0047](docs/decisions/0047-profile-for-phones-that-may-be-searched.md). The probe app
that ADR 0041 promised, which measures where stock Android leaves privacy tools blind or exposed on the Android 10 to
17 emulators, is decided in [ADR 0048](docs/decisions/0048-lab-probe-of-android-gaps.md); its amendment of 2026-11-29,
accepted the same day, adds several boots per row, a reference observer of the lab's own beside Advanced and the
shared DNS cache's parts, for the lab's step M1 ([the pre-registration](docs/platform-gaps/M1-PREREGISTRATION.md));
its amendments of 2026-12-11 and 2026-12-12, accepted those days, add the behaviours one-vpn and, for the lab's step
M3, adb-trace ([its pre-registration](docs/platform-gaps/M3-PREREGISTRATION.md)). Its amendments of 2026-12-21 and
2026-12-22, accepted those days, let the lab's own phone, a Galaxy A40 with Android 11, give rows too, the first from
a maker's build ([the results](docs/platform-gaps/README.md)). Datapavan Advanced's own offline signing key, a
rehearsed key rotation for both editions and encrypted backup sticks of every key (a 2-of-3 split until 2026-12-05),
all needed before 0.2.0, are decided in [ADR 0049](docs/decisions/0049-signing-keys-of-the-editions.md), whose build
in the product is in `main`. Advanced's key was made offline on 2026-12-08 and its certificate published; the first
backup stick was made on 2027-01-01 and read again, every file by its hash, after a whole loss of power; 0.2.1 and 0.2.2
were signed before it, at the maintainer's word of 2026-12-11 and 2026-12-26. Code transparency for Basic on Google Play ships in 0.2.1 ([ADR
0057](docs/decisions/0057-code-transparency-on-google-play.md), accepted by the maintainer on 2026-12-09): its key was
made offline on 2026-12-08, and its certificate is published. Datapavan Basic has been on Google Play's closed test
since 2026-11-30, 0.1.3-ct1 first and 0.2.0-ct2 from 2026-12-09, whose bundle carries the code transparency file;
Basic 0.2.2, out on the open channels, comes to Google Play later ([CHANNELS.md](docs/CHANNELS.md)). What the phone's own
software installed, what the SIM and the operator can do, and guidance on SMS login codes, planned for Basic and
Advanced 0.2.0 and 0.2.1 but not in either, are decided in [ADR 0050](docs/decisions/0050-operators-and-sim-cards.md)
(see "Mobile operators and SIM cards" below). Where the work on suspect apps runs: normal work stays on the
maintainer's workstation, and analysis of apps suspected of being hostile runs only in an isolated analysis machine
with its network closed, decided in [ADR 0051](docs/decisions/0051-two-lanes-and-an-analysis-machine.md). What the
audit of both editions can say, offline and with no new permission, about a phone whose identity was changed after it
left the factory (the maker and model as the secure hardware confirms them, three contradictions where the hardware
says the boot is open, developer options, and a page on the phone's identity; the TAC check left open) is decided in
[ADR 0056](docs/decisions/0056-the-phones-identity-in-the-audit.md) (by the maintainer on 2026-11-26 and 2026-11-28,
and accepted on 2026-12-09) and ships in 0.2.1, in both editions. Two gaps found by F.2's emulator matrix on
2026-12-09 are closed before 0.2.0: lookups Android names no app for, on Android 10 and under strict Private DNS,
which the network part refused once any app was routed ([ADR
0058](docs/decisions/0058-lookups-android-names-no-app-for.md), accepted on 2026-12-10, its decision A by the
maintainer on 2026-12-09), and the special access Android 10 does not let the audit read, which it took as not granted
([ADR 0059](docs/decisions/0059-special-access-android-10-cannot-read.md), accepted by the maintainer on 2026-12-10).
Their later steps, B and a watcher of the ops, are studied in the maintainer's notes of 2026-12-10; B's prototype is
built on the branch `next`, to be decided with 0.3.0 (its milestone BH8). The four records that 0.3.0's BH2 waited for
were accepted by the maintainer on 2026-12-15, after their audit: the sensor log and the grant over USB ([ADR
0060](docs/decisions/0060-sensor-log-and-the-usb-grant.md)), traffic shapes and the destination split ([ADR
0061](docs/decisions/0061-traffic-shapes-and-the-destination-split.md)), ranges for kinds of app from the lab ([ADR
0028](docs/decisions/0028-ranges-for-kinds-of-app-from-the-lab.md)) and the transparency log ([ADR
0062](docs/decisions/0062-transparency-log-of-releases.md)). On 2026-12-22 the maintainer accepted amendments to two
records: ADR 0060, 0.3.0's, on silence, calls and the grant's reach, and [ADR
0050](docs/decisions/0050-operators-and-sim-cards.md), 0.2.2's, on when an app is said to be installed by the phone's
own software. That finding is built, its rule held against what Android 10 to 16 record of 19 kinds of install ([the
record](docs/spikes/2026-12-bh10-install-sources.md)); the SIM's operator, the page "Your number and your SIM" and
Advanced's marks are built too. All of it is in 0.2.2, whose version was set on 2026-12-24 and which was published
on 2026-12-27, both editions as previews. On 2026-12-23 the maintainer accepted [ADR
0066](docs/decisions/0066-android-10s-lost-descriptors.md), on what is still asked of an Android 10 that loses
descriptors.

On 2026-12-23 the maintainer accepted an amendment of
[ADR 0061](docs/decisions/0061-traffic-shapes-and-the-destination-split.md): when a change in what an app sends is marked, an
upload that is "kept up" in place of a steady rhythm, and no sentence that joins the microphone to what an app sent. Its
amounts stay open until a phone in daily use and real calls are measured. It is in 0.3.0.

The items, in order:

- A connection log per app: domain, IP, organisation, bytes, time, foreground or background.
- Chaining through a local SOCKS5 proxy, so Advanced can run next to circumvention tools (see
  [docs/RESTRICTED-REGIONS.md](docs/RESTRICTED-REGIONS.md)). The tool becomes a pipe, not the owner of
  the phone's network: no inbound access from the VPN provider's network, and proxy-like behaviour,
  including the tool's own, is flagged. Per-tool guides for proxy mode.
- Apps that bypass Datapavan's resolver are flagged. Naming the client library by its TLS fingerprint is planned.
- A sensor activity log: when the microphone recorded or the camera was on, and whether the screen was off. Outside the app only counts appear: the summary notification's minutes of use while the screen was off, and an opt-in notice that names no app (ADR 0025's list of what may show outside the app, amended for 0.3.0). Android hides which app records, so the app is inferred from what was on screen and which services ran. A feasibility spike comes first.
- Apps that keep their own always-on connection instead of the system push service are flagged.
- An optional advanced mode, granted once over USB, reads Android's own record of each app's last use of the microphone and cameras, and of each app's last read of the clipboard (its time, never what it held; the amendment of 2026-12-19), and names the app where that record rules out every other; Android's history of that use, which the same permission can open on Android 11 to 16 to an app built for it, is not read, and the build refuses the means (the amendment of 2026-12-22) ([ADR 0060](docs/decisions/0060-sensor-log-and-the-usb-grant.md)).
- Cross-checks report contradictions: our sensor log against Android's record, and Android's per-app data accounting against what the VPN saw.
- Changes in behaviour: what each app sends is compared with its own past on the device, and what differs is stated as a fact on its page, never as a warning; an upload that is kept up is stated by its rate and size, for example about 8 small packets a second for some minutes, never by what it may carry nor beside the microphone's use. Because a learned baseline only detects change, uploads are also split by destination (analytics, advertising and the other kinds of tracker, the app's own company, and other destinations, not on the tracker list; [ADR 0061](docs/decisions/0061-traffic-shapes-and-the-destination-split.md)) and, in the guided check only, compared with lab reference measurements. Ranges for kinds of app come from the project's lab ([docs/LAB.md](docs/LAB.md)): measured on its own phones, published with every run, and compared with a user's guided check, which can be repeated; their ADR ([ADR 0028](docs/decisions/0028-ranges-for-kinds-of-app-from-the-lab.md), accepted 2026-12-15) ships no range until the lab's phones, its pilot and its legal review exist, and leaves reports from users to ADR 0016's own procedure.

- A Quick Settings tile that turns the local VPN on and off, and an optional widget that shows its
  state, how many apps you were not using sent data and how much, with no app's name.

### v0.3 "Guard", in Datapavan Advanced: blocking

- 🔄 Internet per app: allowed, only while you use it, or not at all, and not on Wi-Fi or on mobile data ([ADR 0067](docs/decisions/0067-internet-per-app.md), accepted on 2026-12-30), for a release after 0.3.0. The same choice for apps installed from now on is next ([ADR 0070](docs/decisions/0070-apps-installed-from-now-on.md), accepted on 2026-12-31). Tracker-domain blocking with per-app exceptions came with 0.2.1 (ADR 0053).
- Blocking of proxy-like behaviour flagged in v0.2.
- "Notifications yes, hidden uploads no": per app, network access only while the app is on screen. Push notifications still arrive through the system's push service. Some messengers then fetch the message text themselves, so their notifications may arrive without text or late; the choice is per app.
- Safe defaults, one-tap undo, and a "this app broke" path.

### v0.4 "Report", in Datapavan Advanced

- 🔄 The last seven days in plain words, a page of the app ([ADR 0069](docs/decisions/0069-the-last-seven-days.md), accepted on 2026-12-30), for a release after 0.3.0. A file of it later, HTML before JSON.
- 🔄 A GDPR Article 15 helper: a request to an app's maker that names the trackers Datapavan saw the app contact ([ADR 0068](docs/decisions/0068-asking-an-apps-maker-what-was-sent.md), accepted on 2026-12-30), for a release after 0.3.0.
- 🔄 What the maker says on Google Play ("Data safety"), as a question for the letter and no verdict ([ADR 0068](docs/decisions/0068-asking-an-apps-maker-what-was-sent.md), decision 5; decided on 2026-12-30). A real comparison of the label with what an app sends is the measurement lab's work and not the app's: it needs the contents of the project's own test traffic, and labels read by hand (ADR 0015).

### The Verifier, the check from a second phone, in Datapavan Basic

🔄 In progress, for a release after 0.3.0 ([ADR 0071](docs/decisions/0071-the-verifier.md), accepted on 2026-12-31); decided on 2026-11-12 ([ADR 0040](docs/decisions/0040-own-safety-in-an-untrusted-environment.md)), and a
mode of Datapavan Basic since [ADR 0045](docs/decisions/0045-three-editions-of-one-app.md). It checks a phone's
hardware attestation from a second phone by QR codes, as GrapheneOS's Auditor does: first by typed digits and
photographed codes, then with a live camera, then with a memory that shows a change. Only this mode uses the camera, so Datapavan Advanced never asks for it. A copy of Datapavan cannot prove its own environment from inside (ADR 0024);
this is the check from outside.

### The expert tool, for preinstalled apps

⏳ Planned, agreed with the maintainer on 2026-11-07; design in [ADR 0032](docs/decisions/0032-expert-tool-for-preinstalled-apps.md)
(proposed).

Android's Settings cannot turn off many preinstalled apps, and the tools that can (debloaters that work
through ADB or Shizuku) are made for experts and rank apps by the risk of breaking the phone, not by
what they send. Datapavan builds its own expert tool rather than sending people to them, as a part of
Datapavan Advanced (ADR 0045) that turns system apps off through Android's own wireless
debugging on the phone, records every change in a journal with undo, and ranks apps by what the lab
and Advanced's network part measured them sending. The audit app leads to it only for the apps that Settings cannot
handle, after what Settings can do (permissions, background data, special access) and, from v0.3,
Advanced's blocking.

### Known stalkerware, in the audit app

⏳ Planned, agreed with the maintainer on 2026-11-07, beside Advanced's releases.

The audit's check of special access already finds an unknown spyware app by what it holds. Known
stalkerware adds a name: a separate data pack built from published indicators (package names and
signing certificates, for example Echap's list under CC BY 4.0, kept apart from Datapavan's CC0 data),
matched as the audit already matches keys. The finding is shown only inside the app, in calm words,
with no notification: stalkerware often sees the screen, and an alert can warn the abuser. The advice
comes before any removal, since removing it at once can put the person at risk, and points to human
helplines. No record of the finding stays on the phone. Experts in this field review the wording
before release. Spyware sold to governments (Pegasus and the like) is out of reach of an app and is
referred to helplines that do forensic checks.

### Mobile operators and SIM cards, in Datapavan Basic and Advanced

🔄 In part in 0.2.2: the maintainer made operators' and SIMs' risks part of the plan on 2026-11-14; the design is in
[ADR 0050](docs/decisions/0050-operators-and-sim-cards.md) (accepted on 2026-11-15).

The SIM runs the operator's software, and the phone obeys it: by the standard, and in Android's own code, it can make
the phone send messages, open data connections and web pages, and report its location and IMEI, mostly without the
user seeing it. A SIM can also switch on preinstalled carrier apps, which Android gives phone, background-location
and SMS permissions without asking, and makers and operators can install apps in the background. Whoever controls a
phone number receives its SMS login codes. No app without system privileges can see a SIM's applets or what it
does, and Datapavan says so.

The first two items below were planned for 0.2.0 and are not in it; they came with 0.2.2.

- **Datapavan Basic 0.2.2:** the apps installed by the phone's own software, with the installer, the package that
  actually ran the install and the date, as their own finding, in place of "Not from a known app store",
  which until then wrongly suggested a modified copy for them; the SIM's operator, read when its card is shown; and a page, "Your
  number and your SIM", in the app and on the website: passkeys, authenticator apps and each messenger's own second
  step rather than SMS codes, a SIM PIN, and what a SIM and an operator can and cannot do. No new permission.
- **Datapavan Advanced 0.2.2:** the same, and operator and maker apps' traffic shown like any app's, marked by how the app came.
- **Datapavan Basic and Advanced, in a release not yet set** (neither 0.2.2 nor 0.3.0's plan): the SIM Toolkit, with the name the SIM gave it, and the carrier apps a SIM
  switched on, in plain words with their limits, once the lab has measured them.
- **The lab:** with a lab SIM only, never a personal one, on lab phones under consent for each device and session:
  install sources with and without a SIM, the carrier apps a SIM enables, the SIM Toolkit's label, type-0 messages
  and, with a programmable SIM, which SIM commands run without a prompt on which Android versions. Results publish
  under ADR 0048's rules.


### Other devices

One app and one code base, never a separate product: the Rust engine, the audit, the rules, the plan
and the data packs do not depend on the kind of device, and a second product would mean a second
code base to keep safe.

- **Tablets, foldables and Chromebooks:** the same screens in a wider layout, with the navigation at the
  side on wide screens.
- **Android TV and TV boxes:** the same app with a layout and words for the remote control and a
  television, from the TV launcher. Cheap TV boxes are where the audit matters most: public reports in
  2024 and 2025 (the Vo1d and BADBOX 2.0 botnets) found millions of boxes shipped with residential-proxy
  code, many with system images signed by AOSP's public test keys, which Datapavan already reports (ADR
  0019, ADR 0023). After v0.1, a spike on two or three devices (a cheap AOSP box, a Google TV device and,
  if possible, a Fire TV) checks Settings' screens, usage access and the network counts there; then the
  TV layout gets its own ADR, and the boxes join the lab's phones. A first run on 2026-12-06, on a Google
  TV box with a 32-bit processor (Android 11): Datapavan Advanced's set-up, its VPN and Now worked,
  driven by taps over adb, and a video app played through the VPN. Three things are missing for a
  television: the app is not on the TV launcher, nothing was tried with the remote control, and its texts
  say "phone". The layout for a television comes after 0.2.0.
- **Watches and cars:** not planned; their systems give an app little to audit.

---

## Stage 2: organisations

First, the audit app beside the device-management suite an organisation already runs: policy in
through managed configurations, verdicts out to the suite's agent, and the phone's network log read
on the phone, all without the INTERNET permission; the organisation receives verdicts, never the
phone's contents ([ADR 0033](docs/decisions/0033-organisational-edition-beside-a-suite.md), accepted on 2026-11-08;
[spike](docs/spikes/2026-11-enterprise-channels.md)). A complete edition that manages phones itself
comes later and gets its own ADR.

- **Device Owner flavour.** Disables system apps, enforces always-on VPN in lockdown mode, controls installs and permissions on stock devices, with no root and no bootloader unlocking.
- **Circumvention policy** for organisations in filtered networks: only approved, signature-verified tools; no user-installed certificate authorities; no debugging; Datapavan always in front of the tool.
- **Work-profile isolation.** Puts high-tracking apps (for example Meta's) in a separate profile that cannot see the rest of the phone, and pauses the whole profile when those apps are not in use. Possible without a factory reset.
- **Enforced permissions.** Microphone, camera and location stay denied for every app outside an allow-list, and new requests are denied automatically: the strict sensor mode that stage 1 can only guide.
- **AI-data guard.** Watches apps and system AI services that can read the screen, notifications or keyboard input.
- **Compliance reporting** for the GDPR and comparable laws (for example the UK GDPR, Switzerland's FADP, Brazil's LGPD and Turkey's KVKK).

## Stage 3: our own OS

- A hardened, Android-based OS on partner hardware, where the stage 1 and 2 layers become part of the system.
- The same Rust engine runs as a system service. It sees which app uses which sensor, live, and can ask the user before each use.
- Partner hardware should offer sensor kill switches, or an indicator light wired to the sensor's power, so that software cannot hide sensor use.
- Requires hardware that lets the bootloader be relocked with our own keys, so this stage depends on partnerships with device makers.
- A certification programme lets device makers have their devices reviewed and carry the "compatible and secure" label.

---

## Work outside the code

| Track | Status |
|---|---|
| Name and brand (see [docs/NAMES.md](docs/NAMES.md), [brand/](brand/README.md)) | ✅ |
| Foundation charter (see [docs/FOUNDATION.md](docs/FOUNDATION.md)) | 🔄 principles written; legal entity planned |
| Domains | ✅ `datapavan.org`, with the website |
| EU trademark registration | ⏳ |
| Private vulnerability reporting on GitHub | ✅ |
| Security e-mail with an OpenPGP key | ⏳ for 1.0 |
| Hosting: GitHub as the only home (ADR 0013); a self-hosted EU forge reconsidered later | ✅ |
| Make the repository public | ✅ on 2026-11-06 |
| F-Droid submission | ⏳ after about 2027-01-28: F-Droid asks for three months of development ([CHANNELS.md](docs/CHANNELS.md)) |
| Measurement lab: reference measurements on the project's own phones, public reports, and evidence for data-protection authorities and civil-society organisations (legal advice first) | ⏳ from v0.2 |
