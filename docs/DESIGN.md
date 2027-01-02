# Datapavan — Design Document

| | |
|---|---|
| Version | 0.2 (draft, revised 2027-01-02: what is done about the WireGuard file a provider's website gives, accepted in ADR 0072, and what "This app does not work" says that Datapavan saw, accepted in ADR 0073; revised 2026-12-31: a choice for apps installed from now on accepted in ADR 0070; revised 2026-12-30: internet per app, the first part of the milestone Guard, accepted in ADR 0067, carried into §5; revised 2026-12-23: the flags made exact, an upload that is "kept up" in place of a steady rhythm, and no sentence that joins the microphone to what an app sent, ADR 0061's amendment of that day, carried into §5, §8.1 and §13.3; revised 2026-12-26: 0.3.0's units in one tree, with what Advanced says of traffic outside its tunnel, in three parts, ADRs 0046, 0047 and 0060's amendments of that day, carried into §13.3's BH4; revised 2026-12-25: what "Now" says of a connection that an app keeps open, ADRs 0046 and 0047's amendments of that day, carried into §13.3's BH7; what the sensor log's history holds and promises about calls, ADR 0060's amendments of 2026-12-23 and 2026-12-25, carried into §13.3's BH2, and what of the log shows outside the app, its second amendment of 2026-12-25, carried into §13.3; revised 2026-12-24: 0.2.2's repairs of 0.2.1, ADRs 0038, 0042, 0044 and 0053's amendments, carried into §8.2 and §13.3; revised 2026-12-23: the releases' numbers, 0.2.2 a small update that comes first and behaviour, called 0.2.2 until then, 0.3.0 (§13.3); ADR 0066 accepted, when the SIM is read (ADR 0050), and what BH7 keeps of a night and says of the server's part; revised 2026-12-22: when a connection of an app's own is stated, BH7's row after its spike; silence left out of the summary's minutes and no time for a recording that a call touches, ADR 0060's second amendment of that day; when the optional mode names a session's app, what its page may say, and what the grant can open beyond what Datapavan reads, ADR 0060's amendment of that day after BH3's spike, carried into the optional mode's bullet, §8.2 and §13.3; revised 2026-12-21: the website's news, a page for each item, seven categories of the project's own and a search of the news lists, ADR 0063's amendment of that day, and what the sensor log counts as a call, the phone's own call only, ADR 0060's amendment of that day after BH2's spike, carried into §13.3's BH2; revised 2026-12-19: the website's news and findings in other makers' apps, ADRs 0063 and 0064, accepted that day, and ADR 0060's amendment of that day, each app's last read of the clipboard with the grant over USB, carried into §8 and §13.3; revised 2026-12-15: the four ADRs before 0.3.0's BH2, ADRs 0028, 0060, 0061 and 0062, accepted that day and carried into §8 and §13.3; 0.3.0's plan, §13.3, 2026-12-13; three editions, ADR 0045; what apps sent while not in use, shown live, ADR 0046, accepted 2026-11-15; a profile for phones that may be searched, ADR 0047, accepted 2026-11-15; a lab probe of where stock Android leaves privacy tools blind or exposed, ADR 0048, accepted 2026-11-15; the editions' names and one version line, the maintainer, 2026-11-14; a signing key for each edition, ready to rotate, backed up in shares, ADR 0049, accepted 2026-11-15; mobile operators and SIM cards, ADR 0050, accepted 2026-11-15; two lanes of work and an isolated machine for suspect apps, ADR 0051, accepted 2026-11-15; apps' built-in proxies named, ADR 0052, proposed 2026-11-20, its fix round 2026-11-21, accepted 2026-11-25 with the proxy record's unit C; tracker blocking with a one-tap undo, ADR 0053, proposed 2026-11-21, accepted 2026-12-09; an ODoH relay of the project's own, ADR 0055, proposed 2026-11-22; Android's own labels read from the phone, ADR 0054, accepted 2026-11-21; the phone's identity in the audit, ADR 0056, proposed 2026-11-28, accepted 2026-12-09; the lab probe's amendment for M1, ADR 0048, accepted 2026-11-29; its disclosure deadline of 45 days, ADR 0048, accepted 2026-12-11; its behaviour one-vpn, ADR 0048, accepted 2026-12-11; its behaviour adb-trace, ADR 0048, accepted 2026-12-12; code transparency for Basic on Google Play, ADR 0057, proposed 2026-11-30, accepted 2026-12-09) |
| Date | 2026-10-28 |
| Scope | Stage 1: the layer app for stock Android, with no root |
| Status | The whole design, much of it not built yet. The [README](../README.md) says what exists today |
| Maintainer (planned) | Visadahyu Foundation |

Items marked **TBV** (to be verified) still need checking against a primary source before we rely on them.

---

## 1. Purpose

Datapavan shows and controls what data each app on an Android phone sends, and to whom. It works on the
device, without root and without any cloud service.

**Target outcome:** no data leaves the device except what the user knowingly gives to a service. The user
can see what left, where it went, and when.

## 2. What we can and cannot protect

An app on a stock phone has hard limits. We state them openly, because overclaiming would destroy trust.

| Datapavan **can** | Datapavan **cannot** |
|---|---|
| Show which apps contain tracking SDKs | See or stop what the user types or posts *inside* a service (e.g. an Instagram post) |
| Show which domains and companies each app contacts, and how much data it sends | Read the content of encrypted traffic |
| Block tracker domains for every app | Remove or modify the maker's system apps (that needs ADB or stage 2) |
| Cut network access per app (Wi-Fi / mobile / background) | Control firmware, the modem or the bootloader (stage 3) |
| Flag apps that hold high-risk permissions or special access | Guarantee that every system component goes through the VPN |
| Flag VPN apps that could control the phone, and modified copies of known circumvention tools | Clean a phone that is already compromised |
| Show when the microphone or camera was used, including with the screen off, and which app used it: exactly with an optional one-time grant over USB, otherwise inferred | Watch every app's sensor use live: Android hides other apps' activity from apps, which protects users from spying apps; stage 3 does it natively |

Each limit is a reason for the next stage. Where each one is addressed:

| Limit in stage 1 | Stage 1 | Stage 2 (Device Owner) | Stage 3 (own OS) |
|---|---|---|---|
| A phone that is already compromised | Finds the risk and guides removal: revoke device-admin or accessibility access first, and use Android's safe mode for apps that resist. A hardware-attested check of the bootloader and verified-boot state, verified against Google's attestation roots and revocation list; stronger when made from a second phone, because a compromised system can tamper with a check on itself | Provisioning starts from a factory reset; policies then allow only approved accessibility services and keyboards, and forbid unknown sources, debugging and user-installed certificate authorities | Verified boot with our own keys on trusted hardware |
| Content of encrypted traffic | **Never decrypted, by design.** Intercepting TLS would make Datapavan the threat it warns about. Instead: apps that bypass our resolver (their own encrypted DNS, hard-coded IPs) are flagged, client libraries are recognised by their TLS fingerprint, and volume and timing are used. Encrypted Client Hello will hide more server names over time, which shifts the weight to DNS and the IP-to-organisation data | Same | Same |
| A circumvention tool running in VPN mode | Per-tool guides, in every UI language, for switching to proxy mode. The VPN-free checks still apply: genuine signature, risky access, hidden SDKs | Proxy mode enforced by policy | Per-app routing in the system |
| System traffic that bypasses the VPN | Onboarding recommends *Always-on VPN* with *Block connections without VPN* | Lockdown enforced | Full control of the network stack |
| Which app is using the microphone or camera | Inferred from the foreground app; exact history with an optional one-time grant over USB | Same | Live, per-use consent in the system; partner hardware with sensor kill switches or an indicator light wired to the sensor's power |
| Firmware, modem and bootloader | Not possible | Not possible | Partner hardware with a bootloader relockable with our keys |

## 3. Principles (non-negotiable)

1. **Local-first.** All analysis happens on the device. No Datapavan server ever receives user data.
2. **Zero telemetry.** No data leaves the phone unless the user sends it ([ADR 0016](decisions/0016-no-user-data.md)). No analytics or crash-reporting SDKs. Crash reports stay local and are shared only by explicit user action.
3. **No Google Play Services dependency.** The app must work on de-Googled devices.
4. **Least privilege.** Each feature asks only for the permission it needs, and explains why before asking.
5. **Plain language.** Every finding has a short, non-technical explanation. Every English string of twelve words or more reaches a Flesch-Kincaid grade of 10 or lower, which `scripts/plain-language.py` checks in `scripts/check.sh`; the median is about 6. Licence notices, which must name the licence, are exempt.
6. **Hands off other apps.** No patching, injection or repackaging of third-party apps. We work only at the system and network level.
7. **Verifiable.** Open source, reproducible builds, signed releases, pinned dependencies.
8. **Clean revenue.** We follow the foundation charter: no ads, no data sales, and no money from parties whose data collection we restrict.

## 4. Users and test devices

- **Stage 1 users:** individual Android users on Android 10 (API 29) or newer.
- **Later:** organisations (stage 2, Device Owner mode).

| Device | Role | Android |
|---|---|---|
| Emulator (KVM, x86_64) | Daily development loop; Play images for real-world apps | 11 (API 30), and 17 (API 37) with 16 KB pages |
| Samsung Galaxy A40 | Lab device: old, low-end, resettable. **Keep the bootloader locked** (unlocking permanently trips Knox, and stage 2 tests need Knox) | 11 |
| Samsung Galaxy A56 | Real-world validation on a maintainer's personal phone, from later milestones (ADR 0011). Stable builds only; never unlocked | 17 |
| More vendors (needed) | Datapavan targets every Android vendor, and both phones above are Samsung. The lab needs at least a Pixel (Android's reference behaviour), a Xiaomi or Redmi phone and a low-cost Tecno or Infinix phone; the remediation evidence is kept per vendor, model and build | Various |

## 5. Roadmap for stage 1

Each release can ship on its own and is useful by itself. v0.1 is Datapavan Basic, released as Datapavan Basic
0.1.2. v0.2's network part, v0.3's blocking and v0.4's reports land in Datapavan Advanced, and what of them
needs no network comes to Basic as well ([ADR 0045](decisions/0045-three-editions-of-one-app.md)). The two editions
share one version line: Datapavan Advanced 0.2.1, its first release, is built from the same commit as Datapavan
Basic 0.2.1 (the maintainer, 2026-11-14; 0.2.0 was tagged and never released, [CHANGELOG.md](../CHANGELOG.md)).

### v0.1 "Audit", Datapavan Basic: no VPN, **no INTERNET permission**

Shipping without network permission at all is a strong trust signal: the app *cannot* open a network connection.

- **App inventory:** all installed apps (user and system), installer source, and first-install and last-update dates.
- **Permission audit:** granted dangerous permissions, plus special access: accessibility, device admin, notification listener, usage access, VPN, overlay, install unknown apps, and battery-optimisation exemptions. Caveat: Android 10 lets no ordinary app read another app's display over other apps, usage access, install unknown apps or VPN permission (AppOpsService refuses the check). There the audit says, on each app's page, its plain card, the unused apps' section and the plan's cards, which of these an app asks for and that they cannot be read on this phone, never "none", with a button to Android's own page for each; the phone's page counts the apps that ask for each kind, with Android's own list of it. An app the phone records as the installer of installed apps is still a finding, with a plan card of its own, without the grant being read ([ADR 0059](decisions/0059-special-access-android-10-cannot-read.md)).
- **Risk checks for VPN users:** VPN apps that also hold remote-control access (accessibility, overlay, device admin, notification listener), user-installed certificate authorities, and enabled USB or wireless debugging (see [RESTRICTED-REGIONS.md](RESTRICTED-REGIONS.md)).
- **Device integrity:** bootloader lock and verified-boot state from hardware key attestation, with the certificate chain checked against Google's attestation root keys and revocation list (a chain to another root, a broken or forged chain, a revoked key, a software answer on a phone that declares secure hardware for keys or runs Android 12 or later, a software answer under AOSP's software root or Google's test root on a device that reports itself as Android's emulator, a check under the test root Google gives unregistered devices, a check that fails or leaves the bootloader state out, and a system locked with its owner's key are reported; the revocation list is the data pack's, as of the day it was fetched; ADR 0040), with guided removal of risky apps (including Android's safe mode). From Android 12, the maker and model as the secure hardware confirms them; where the hardware says the bootloader is unlocked or the boot not verified, the system's maker and model, security patch and build against the hardware's and the vendor part's; developer options; and a page on the phone's identity, which says what Datapavan cannot see of a changed IMEI. Basic never reads the IMEI or the serial number, and keeps none of it (ADR 0056).
- **Preinstalled data collectors:** system apps from data-collecting companies that the device maker ships (for example Meta's app manager and services on Samsung phones), with their state, their traffic (from M4) and a guide to disable them or remove them reversibly for the user.
- **The phone maker's software and its system key** (ADR 0023): the key that signs the package `android` is read on the phone, and each app's page says, as separate facts, whether the app is signed with it (the maker shipped or approved it with system rights, which does not mean the maker wrote it), whether it runs as the system user, and whether it came with the system image, as a later update or as a later install. A system key that is one of AOSP's public test keys, or one of the platform keys Google listed in 2022 as having signed malware, is a phone-wide finding (`data/system-keys`); so is Google's development key, as a note. An app signed with such a key that was installed later, or updated, from anywhere but Google Play, the maker's own store or the phone's own setup is a high finding; from those, a note. Nothing is called safe or unneeded, and nothing of the maker's is offered for removal by default.
- **Sensor access:** apps that hold microphone, camera or location access, especially where the app's purpose does not need it; a link to the system's privacy dashboard (Android 12+), which shows when each app used them; and advice to prefer one-time grants.
- **Strict sensor mode (guided):** Android does not let one app change another app's permissions, so stage 1 walks the user through every app with microphone, camera or location access, opens each app's permission page, recommends *Ask every time* or *Don't allow*, and warns when an app gains the access again. Voice assistants' wake-word listening ("Hey Google", Bixby) is named, with the setting that turns it off. Stage 2 enforces the same policy without the user's clicks.
- **Tracker SDK detection:** scan each app's DEX class names on the device, in the base APK and every split, against a bundled tracker-signature database, and, in the same pass, against Datapavan's own list of traffic-sharing (proxy), remote-support and screen-recording SDKs (`data/sdks`, ADR 0019), whose findings state what was found, what the code does when it is on and what could not be checked, never intent or consent. Trackers whose code the app contains are shown apart from those it only refers to. The first scan reads every app's code (about 90 seconds for 436 apps on the A40); results are cached per app version and signature data. DEX files that an APK stores uncompressed, most of them, are mapped from the APK as Android itself does, so only the pages the parser needs are read; compressed ones are read into memory, and those over 48 MB are reported as unreadable instead. Each class name is matched once, without building lists of names, and the number of apps scanned at once follows the phone's memory. Where an SDK capability needs a system service that the phone lacks in the current profile, such as Google Play services for reading Google's advertising ID, the app's page says so for that capability only, with the time of the check (ADR 0021); Google Play services, the Play Store and HMS Core are each judged genuine, a substitute such as microG, or absent. Installed VPN, proxy and circumvention apps are also checked against their developers' official signing certificates (`data/app-signers`, ADR 0018): a copy is called modified only on positive evidence (every official key known and the data fresh, or a debug key the developer never uses), a key not known yet is shown as a fact with its fingerprint, and a genuine build disguised under another name keeps its disguise behind a tap. Datasets ship as signed data packs ([DATA-PACKS.md](DATA-PACKS.md), ADR 0017): the APK carries the current one, and a newer pack can be imported through the system file picker, without network access. The signature (Ed25519, in signify's format) is checked before anything is read, and a pack is never replaced by an older one. A *Data sources* screen shows each dataset's date and licence notice and the pack's fingerprint, and the overview warns when the data is more than six months old. Every entry that names a company records its evidence and can be disputed publicly (ADR 0015).
- **Network usage per app** (ADR 0022): bytes received and sent, for mobile data (all SIMs together) and Wi-Fi, with the part Android counted as background, over the last 30 or 7 days, read from `NetworkStatsManager`. It needs the *Usage access* special permission, which the app explains and asks for but never requires. The audit reads only totals for the period, never which app was opened when, and keeps nothing; in Datapavan Advanced, the network part also reads which app was on screen and when, and keeps the states it derives only in memory for "Now" and in the connection log the user chooses to keep (for Advanced, ADR 0046). Android counts per user ID, so apps that share one are shown together and never split; traffic routed through a local proxy app counts under that app; tethering, removed apps and the system get lines of their own. Sizes use the step of the phone's own data-usage screen, so that the two can be compared: 1,024 in AOSP, 1,000 on Samsung phones, measured per vendor. The overview lists the apps that used the most.
- **Apps not opened for a long time** (ADR 0022): the last time each app was visible or ran a foreground service, from `UsageStatsManager`. Apps not opened for 90 days that still hold a sensitive permission, special access, VPN permission or background data use are listed for the remediation plan, with a link to Android's own page of unused apps; "not opened" is stated as a fact, and apps that work without being opened, such as keyboards and VPNs, say that it means little.
- **The guided check** (ADR 0025): on an app's page, the user names one activity, Datapavan reads the app's counts, opens the app, and reads again when the user returns, at least 15 seconds later and with no query in between, checking against the phone's live totals that Android's count is up to date. It shows received and sent bytes per minute and the background share; for activities that only receive, sent bytes as a share of received ones next to what acknowledgements and requests alone take (about 0.5 to 3 %). Two facts need no comparison: an app installed and never opened that used data, and background sending by keyboards, live wallpapers and home screens. Nothing is an alert, nothing is kept, and no string judges an app.
- **Plain-language card per app:** what it can access, what trackers it carries, how much it sends, and what the user can do about it, at the top of the app's page (ADR 0027).
- **Structure** ([ADR 0027](decisions/0027-app-structure-and-settings.md)): four destinations in a navigation bar (summary, apps, phone, data use); the app list with search, filters and orders; sections on an app's page that open and close; settings for appearance and language on every supported Android version, and the pages about the app itself.
- **Remediation plan:** findings become a short queue of actions ordered by how much risk each removes, at a light, medium or strict level, each previewed and confirmed in one tap, recorded in a journal and reversible. A safety floor protects the phone's core functions at every level. In v0.1 an action opens the right system screen; the Device Owner edition applies the same plan by itself. Design: [REMEDIATION.md](REMEDIATION.md). v0.1's part ([ADR 0026](decisions/0026-remediation-plan-v0.1.md)): items from the phone's debugging and certificate authorities, apps with access that can control the phone, doubtful copies, apps that install apps or contain a traffic-sharing SDK, apps not opened for 90 days that still hold something, and, at the strict level only, preinstalled apps; in three classes by what the action removes, then trackers' purpose, time not opened and name, with no score; sessions of five cards; a care step before control access and before preinstalled apps; a safety floor computed on the phone (default apps, keyboards, screen readers, device owners and preinstalled admins, the installer and permission controller) plus `data/remediation/floor.tsv` by function; and a journal that reads each item again when the user comes back, records what actually changed, says what has come back since, offers undo through the same screen and asks once, three days later, whether everything still works.

### v0.2, the network part, in Datapavan Advanced: local VPN, observe only

- Connection log per app: destination domain, IP, organisation (from an offline IP-to-ASN database), bytes, time, and foreground/background state.
- A timeline answering "who did this app talk to?", with tracker destinations flagged.
- Chained mode closes inbound access from the VPN provider's network; flagging proxy-like behaviour, including the
  circumvention tool's own connections, is planned (see [VPN.md](VPN.md)).
- Apps that bypass Datapavan's resolver (their own encrypted DNS, hard-coded IPs) are flagged. Naming the client library behind a connection by its TLS fingerprint is planned.
- **Sensor activity log:** recording sessions of the microphone (`AudioManager` recording callbacks) and camera availability changes, with time and screen state, and an alert when either is used while the screen is off. Android redacts the recording app's identity for other apps, so it is inferred from the foreground app and running services, and the UI says so. A feasibility spike comes first.
- **Advanced mode (optional):** `GET_APP_OPS_STATS` and `DUMP` are development permissions, so the user can grant them once over USB (`adb shell pm grant`). Granting `GET_APP_OPS_STATS` does not open Android's per-app history of microphone and camera use, the record behind the privacy indicator and dashboard: on the Android 11, 15 and 17 emulators, `getHistoricalOps` gave an app holding it an empty answer for other apps' history ([platform gaps](platform-gaps/README.md), `appops-closed`, 2026-11-14). AOSP's `AppOpsService` answers that history only to the system, an instrumented caller, the permission controller or a holder of `GET_HISTORICAL_APP_OPS_STATS`; so an app that holds the grant and instruments itself did read it on Android 11 to 16, and was refused on 17 (the same rows, 2026-11-29). Datapavan does not do this, and the build refuses it (ADR 0060, amended 2026-12-22). How advanced mode reads which app used the microphone or the camera, from that history or from the audio and camera services' logs through `DUMP` (not measured yet), is open until a design decides; the aim stays to name the app exactly, including wake-word listening by voice assistants. A guide turns USB debugging on for the grant and off again, and the app checks that it is off. This needs its own ADR before it ships.
- **Cross-checks:** Datapavan reports contradictions between two independent records. Sensors: its own log against Android's app-op history (advanced mode). Network: Android's per-app accounting (`NetworkStatsManager`) against the bytes the VPN saw; a surplus on Android's side is traffic that went around the VPN (what of it is shown: BH4, below). Both records come from the same operating system, so a compromised system can falsify both; only hardware can be fully independent (stage 3).
- **Changes in behaviour** ([ADR 0061](decisions/0061-traffic-shapes-and-the-destination-split.md)): what each app sends in the background is compared with its own past on this device, by the log kept for 30 days or by a few numbers kept only if the user chooses, and what differs is stated as a fact, never as a warning. Encrypted traffic still has a shape: an upload that is kept up is stated by its rate and size, never by what it may carry, and no line joins it, or any other bytes of an app, to the microphone's use (amended 2026-12-23). A spike with the project's own lab apps measures which uploads are stated and which are missed before it ships. A baseline learned on the device only detects change, so destination categories, lab reference measurements and the developer's declared data-safety label cover leaks that are present from the first day (see [VPN.md](VPN.md)).
- Apps that keep their own always-on connection instead of the system push service are flagged.
- Nothing is blocked by default. Blocking of tracker domains comes in 0.2.0 only when the user turns it on, undone in one tap, and fuller blocking waits for v0.3 ([ROADMAP.md](../ROADMAP.md)). This lets us check accuracy and battery cost before we take control.

### v0.3 "Guard", in Datapavan Advanced: blocking

- Network access per app: allowed, only while the user uses it, or not at all, and separately for Wi-Fi and mobile data ([ADR 0067](decisions/0067-internet-per-app.md), accepted and built, not in 0.3.0).
- Tracker-domain blocking: global, with per-app exceptions.
- Safe defaults, one-tap undo, and a "this app broke" path that guides the user to the rule responsible.
- **"Notifications yes, hidden uploads no":** per app, network access only while the app is on screen. Push notifications arrive through the system's push service, which holds one connection for all apps and wakes an app briefly; in that window the app cannot use the microphone or camera, and with this rule it cannot upload either. Messengers that fetch the message text themselves may show notifications without text, or late, so the rule is chosen per app.

### v0.4 "Report", in Datapavan Advanced

- **The last seven days:** a page in plain words, which says first for how many hours Datapavan saw anything ([ADR 0069](decisions/0069-the-last-seven-days.md)). No file and no notice at first.
- **GDPR helper:** a GDPR Article 15 request to an app's maker, naming the trackers that Datapavan saw the app contact, which the user sends ([ADR 0068](decisions/0068-asking-an-apps-maker-what-was-sent.md)). None to the tracking companies: such a letter needs the phone's advertising ID, and ties it to a mailbox for good.

### Later (stage 2 preview; full plan in [ROADMAP.md](../ROADMAP.md))

- **Enterprise flavour in Device Owner mode:** disable system apps, enforce always-on VPN, and apply policies at fleet scale.
- **Work-profile isolation helper:** put Meta and other high-tracking apps in a separate profile without a factory reset, and pause the profile when they are not in use.
- **Enforced permissions:** microphone, camera and location stay denied for chosen apps.
- **AI-data guard:** watch apps and system AI services that can read the screen, notifications or keyboard input.

## 6. Architecture

```
+-------------------------------- Android app (Kotlin) --------------------------------+
|  UI (Jetpack Compose) · onboarding & permissions · reports · rules editor             |
|---------------------------------------------------------------------------------------|
|  Audit module            : PackageManager, DEX scanner, NetworkStatsManager           |
|  VPN host (VpnService)   : tunnel lifecycle, socket protect(), owner-UID lookup       |
|  Local store             : SQLite, encrypted; key held in Android Keystore            |
|------------------------------  JNI (jni crate, no JNA)  ------------------------------|
|  Rust core  (libdatapavan)                                                            |
|   packet parser · flow table · DNS & TLS-SNI extraction · rule engine · statistics    |
|   TCP/UDP forwarder through Android's own TCP stack (ADR 0012)                        |
+---------------------------------------------------------------------------------------+
```

The picture shows the parts, not the packages. The VPN host and the forwarder live in the `:network` library,
which only Datapavan Advanced includes ([ADR 0045](decisions/0045-three-editions-of-one-app.md)): Advanced
holds `INTERNET` and reads its own log, and Datapavan Basic never holds `INTERNET`.

### 6.1 Why a Rust core

- **Memory safety where it matters most.** The core parses untrusted bytes from every app and every server. A parser bug in C or C++ here becomes a security hole on the user's phone.
- **One engine for all three stages.** The same library runs inside the VpnService app (stage 1), the Device Owner flavour (stage 2), and later as a system daemon in our own hardened OS (stage 3). Platform code stays thin.
- **Plan B:** the Go gVisor netstack approach used by existing open-source Android firewalls. The spike of November 2026 chose the Rust system stack and kept gVisor as the fallback (ADR 0012).

### 6.2 Attributing traffic to apps

- **Which app?** On Android 10+, the active VPN app may call `ConnectivityManager.getConnectionOwnerUid()` for each new TCP/UDP flow. This is a Java API, so the Rust engine makes one JNI upcall per new flow and caches the answer for the flow's lifetime. The returned UID maps to a package.
- **Which destination?**
  1. DNS answers seen inside the tunnel fill an IP → hostname cache.
  2. The TLS ClientHello SNI of each new connection gives the hostname directly.
  3. QUIC Initial packets carry SNI too, but parsing them is harder (later).
  4. If no hostname is known, an offline IP-to-ASN lookup gives at least the organisation.

  The connection's own server name, TLS or QUIC, comes first, then the DNS answer, whose name is kept beside it
  where the two differ, then the organisation. A DNS answer is tied to a flow by its address alone, and either name
  can be wrong ([ADR 0044](decisions/0044-udp-mapping-and-budgets.md), decision 4).
- **Shrinking visibility:** Encrypted Client Hello (ECH), apps with their own DNS-over-HTTPS, and Android Private DNS all hide hostnames. Step 4 is the fallback, and the UI must show plainly when a destination is "unknown".

### 6.3 DNS handling

The VPN advertises its own DNS address inside the tunnel. The core answers queries and resolves them upstream: for
apps that go directly by Oblivious DoH by default, or a DoH or DoT resolver the user chose, in an order of privacy
that ends at the network's resolver only outside the strict setting ([ADR
0042](decisions/0042-dns-of-apps-that-go-directly.md), W8's part 1). The engine seals ODoH and keeps the policy and
the caches; the network part's Kotlin side carries the exchanges on Android's own TLS. Blocked tracker domains get an
empty answer. If the user has Android Private DNS on, onboarding must detect it and explain the trade-off.

### 6.4 Storage and retention

- App-private SQLite whose records are sealed one by one under a key for their day; the keys live in the Android Keystore ([ADR 0037](decisions/0037-connection-log-storage.md)).
- No default retention: the user chooses at onboarding between none, 1, 7 and 30 days, and until onboarding exists the log keeps none ([ADR 0040](decisions/0040-own-safety-in-an-untrusted-environment.md)). "Delete everything now" is one tap away.
- With ADR 0047's profile, "Keep nothing on this phone", the log keeps nothing whatever the retention says, the audit's journal, review and scan results live in memory alone, and a wipe deletes every store against a registry of them all (`android/shared/.../safety/Stores.kt`), crash-safe ([ADR 0047](decisions/0047-profile-for-phones-that-may-be-searched.md), "How it is built (W9, part 1)"). Under it, in Advanced, the apps and tools chosen one by one live in the network process's memory until the screen turns off, tracker blocking keeps a copy of the audit's scan in that memory alone, for the apps installed now, and "Log where apps connect through your tool, WireGuard or a proxy" is off whatever is stored (W9, part 3). The network part's small settings (the chain, the apps left out, tracker blocking, the choices for a network's own proxy, how apps look up names, and the apps and tools chosen one by one) are sealed under key A, as the WireGuard configurations' routes are, against an extraction after the first unlock (W9, part 3b; `network.SealedSettings`; ADR 0047, "How it is built (W9, part 3)").
- Nothing is ever written to shared storage, except exports the user starts.

## 7. Platform constraints and risks

| Risk | Effect | Mitigation |
|---|---|---|
| Android allows only one active VPN | Users with a commercial VPN cannot run both | Explain in onboarding; later, chain to an upstream WireGuard server |
| Private DNS, in-app DoH, ECH | Hostnames hidden | IP → ASN fallback; honest "unknown" in the UI |
| Some system traffic may bypass the VPN | Incomplete view | Say so in the UI; stage 2/3 close the gap |
| Samsung battery management kills background services | VPN stops silently | Onboarding: exempt from battery optimisation, enable Always-on VPN, show a health check |
| Battery and CPU overhead | Users uninstall | Target ≤ 3 % extra battery per day (measure on the A40); keep the hot path in Rust |
| Google Play policy: VPN apps may not manipulate ads; `QUERY_ALL_PACKAGES` is restricted | Play rejection | Ship via F-Droid, our own site and Obtainium first; consider an "Audit-only" Play flavour later |
| Google developer verification (since 2026-09-30 for participating stores in four countries; direct installs are not checked yet; global in 2027) | Apps from unverified developers cannot be installed on certified devices; registering requires sharing the developer's identity with Google | Register the maintainer's identity before v0.1; transfer to the foundation later |
| Copyright status of AI-assisted code is uncertain | Weaker licence enforcement and ownership proof | Decisions made and approved by the maintainer; all agent output reviewed before commit; AI assistance disclosed (`Assisted-by:` trailers, README); agent session logs kept privately, never committed |

## 8. Threat model

This section covers Datapavan Basic and Datapavan Advanced 0.2.0 on stock Android 10 to 17 without root (stage 1):
what the apps hold, who may want it, what protects it and where that is in the code, and what nothing protects. §2
lists what an app on a stock phone cannot do at all. It follows the review of 2026-11-30 and W9's threat model's
fixes, which built what the review found missing, with the fix round of their own review (2026-12-01). A11's and A12's
comparison of the release with CI's and F-Droid's image's builds is in RELEASE.md's step 5 and its scripts; it first
ran on a release for 0.2.1, on 2026-12-11, and the three agreed. What the rows and assets credit to ADRs 0060, 0061
and 0062 is 0.3.0's work, accepted on 2026-12-15 and not built yet (§13.3).

### 8.1 Assets

| Asset | Edition | Where | Protection |
|---|---|---|---|
| The connection log: which app spoke to whom, when, how much | Advanced | App-private SQLite, each record sealed under its day's key; the day keys wrapped under a Keystore key pair (`network-log`), which needs an unlocked phone where the phone enforces it; the keys that open the days' sums, and nothing else of a day, a second time under one key wrapped the same way (ADR 0037; `log/ConnectionLog.kt`, `log/LogKeys.kt`, `log/Sealer.kt`, `log/SumsKeys.kt`) | No retention until the user chooses; none under ADR 0047's profile. Destinations of chained and tunnelled apps not recorded unless the user turns that on, never under the profile (`ChainSettings.logDestinationsInEffect`) |
| The sensor log: when the microphone and cameras were in use, the screen, the call state and the inferred candidates | Advanced | "Now" in memory; with the retention, sealed records under the day keys, sessions during calls only as one day record written after the day's end (ADR 0060, ADR 0037 decision 7) | Under the profile, memory for the screen-on session only, sessions while the screen is off not recorded |
| Android's record of every app's last use of every operation, readable by whoever runs as an edition holding `GET_APP_OPS_STATS` | Both (not Basic on Play) | Android's own store, not Datapavan's | Datapavan reads one operation per call, the microphone's and cameras' only and, on each app's page in the audit, the clipboard's (the time of its last read, never what it held; none under the profile); the grant is the user's, given over USB (ADR 0060, amended 2026-12-19) |
| ADR 0046's minimal baseline: for each app its most sent in the background in a day, in all and to each kind of destination, for each of two stretches of 30 days, today's so far, and what it may have sent today besides (at most ten numbers each), how many of today's hours count, and while a hold lasts the counted days left of it; for the phone, those dates and the days learned | Advanced | App-private, sealed under a Keystore key that needs an unlocked phone (ADR 0046 decision 4, ADR 0061, amended 2026-12-23) | Off by default; never under the profile; wiped with the log |
| The days on which an app had a mark that the opt-in notice counts: at most four an app and six for the phone, the days learned (to 30) and the last day looked at | Advanced | App-private, sealed under a Keystore key of its own that needs an unlocked phone (ADR 0046 decision 4, amended 2026-12-27) | Off by default; 28 days; never under the profile; wiped with the log |
| The live view and the engine's memory: flows, destinations, the first hops of apps' own proxies, the tool's servers and bridges, the resolver's answers (up to 24 hours outside the profile), counters, among them each app's packets and bytes by kind of destination and each connection's hello hash (ADR 0061) | Advanced | Memory of the `:network` process | "Now" behind Advanced's code; while a wipe's frozen copy runs, every network screen says only "Turn the VPN off to see its settings." beside the stop switch (`Frozen.on`). Under the profile the live view, blocking's tallies, the counters of kinds of app behaviour, the two DNS caches, the resolver's name-holding parts and every stand-in without an open flow are cleared at each screen-off and screen-on (`Engine.nativeClearActivity`, `NetworkProcess.clearScreen`); open flows and their stand-ins (a hidden chained flow's kept beside it in the live view, never logged), the map of addresses to names (`Names`: up to 8,192 addresses with their last names, each kept at least an hour and up to a day on a clock that stops while the phone sleeps), the substitution's memory and counters 0 to 60 are not |
| The network part's small settings: the chain (on, its apps, its tool, host and port outside the profile, UDP, the generated SOCKS user name and password), the apps left out, blocking's settings and allowances, a network proxy chosen, the names' settings with a resolver of the user's own, the apps and tools chosen one by one, and the network state (Android's VPN settings as last read, and whether another VPN or the user took the slot) | Advanced | One file, `noBackupFilesDir/network-settings`, AES-256-GCM under key A (`network-tunnels`), which opens at any time, in seven sections (`SealedSettings.kt`, W9 part 3b and the threat model's fixes) | Behind Advanced's code on screen; wiped by a wipe; the tool and the one-by-one choices kept in memory only under the profile; the slot read as taken while the file cannot be opened |
| The WireGuard configurations: each provider's server and the account's private key | Advanced | `noBackupFilesDir/tunnels`, AES-256-GCM under key A, or under key B (`network-tunnels-unlocked`, needs an unlocked phone from Android 12) under the profile; the routes under key A (`tunnel/TunnelStore.kt`, `tunnel/Wrap.kt`) | Never shown or logged; wiped with both keys |
| Advanced's own code | Advanced | `noBackupFilesDir/lock`: a salt, a PBKDF2 count and the last of four HMACs under `network-lock` (StrongBox first, unlocked phone required), never the code; the count of wrong codes (`lock/AppLock.kt`) | No guess can run off the phone; five free tries, then waits up to 30 minutes a try |
| The PanicKit pin: the trigger app's package and signer | Both | `noBackupFilesDir/panic`, plain (`safety/Panic.kt`) | Kept by the button's and the panic's wipes, so that the connected trigger still wipes |
| Small plain records: the profile switch, onboarding's state, "Now"'s own flag, appearance, language, imported data packs | Both | `profile`, `setup`, `now_screen`, `settings`, `datapack/` | Say little alone; listed in `safety/Stores.kt`, each with its fate |
| The audit's results: the plan's journal, the sensor review, the tracker scan's results; findings that can name stalkerware | Both | Plain files without the profile; memory only with it (`audit/SessionMemory.kt`) | Computed again from the phone each time |
| Signs about Datapavan's own copy: a debugger, an app cloner, hooks, screenshots and recordings Android reported | Both | Memory of each process (`safety/HostCheck.kt`, `safety/ScreenWatch.kt`) | Read again each time its page opens; never on disk, never sent |
| Keys the user pinned or confirmed | Both | Not kept under the profile | Wiped by every wipe |
| The user's address, the names their apps look up, the tool they use | Advanced | On the network, at the resolvers, at the tool | 8.2, actors A7 to A9 |
| A circumvention tool's servers, bridges and relays (a third party's asset) | Advanced | "Now", for ten minutes after each connection ends | Behind Advanced's code; logged only by the user's choice, never under the profile |
| The release keys: Basic's and Advanced's APK signing keys and their v3 lineage; Google's key for Basic on Google Play and its upload key; Basic's code transparency key on Google Play (ADR 0057); the data-signing key; the release-notes key; the Sigsum submit key, pinned in both editions' code (ADR 0062) | Project | Offline media: each edition's key stick, and encrypted backup sticks of every key, one now (made before the submit key, which has one copy until the stick is written again after 0.3.0's publication) and a second once both editions are stable, checked yearly (ADR 0049, decision 4, since 2026-12-05; DATA-PACKS.md, RELEASE.md); Google holds Basic's Play key, and the upload key is on Basic's key stick, opened read-only at each signing (ADR 0031) | Never on an online computer, never touched by CI or AI assistants; the code transparency key is never the upload key, so Google never holds it |
| The channels: the repository and its CI, GitHub Releases, the website and its server, F-Droid's recipe, the Play listing | Project | GitHub; the project's server | Pinned CI actions, signed notes naming the commit, fingerprints published in several places (`scripts/check-keys.py`); from 0.3.0, each published file's Sigsum proof beside it, the list of published files and a daily monitor of the logs (ADR 0062) |

### 8.2 Actors and threats

| Actor | Threat | Mitigation, and where | Limit |
|---|---|---|---|
| A1. Someone who looks at the phone: a partner, a relative, an employer | Sees notifications, Recents, the screens of an unlocked phone handed over | Every screen `FLAG_SECURE` (`safety/ScreenProtection.kt`). Under the profile: no summary notification; the ongoing one says only "On", hidden on the lock screen; the apps' tasks out of Recents; memory cleared at screen-off; Advanced's screens behind its code | The icons, Settings' list of apps, Android's key icon and VPN settings, screen time, battery and data use show both apps. A Quick Settings tile the user added shows "Datapavan" and whether its VPN is on, also on the lock screen. Basic has no lock: what it shows is computed from the phone. From Android 14 on, an audit process that Android holds in the background clears its memory and ends its screens of before when the app next comes to the front, not at the screen-off, and a screen of before brought back may draw before it ends (ADR 0047, decision 3's note, 2026-12-13) |
| A2. A searcher with the unlocked phone (a border, a checkpoint; the unlock code demanded) | Opens the apps, Settings and the network part; demands Advanced's code; turns on USB debugging | Advanced's code (required under the profile; locks at screen-off and as its screens leave; `lock/LockGate.kt`); nothing of history kept under the profile; "Delete everything now" and the connected PanicKit trigger (`safety/Wipe.kt`, `panic/PanicActivity.kt`); after any wipe while the tunnel runs, every network screen says only "Turn the VPN off to see its settings.", with the stop switch (`Frozen.on`); release builds' service dump says no more than whether the tunnel runs | The code is a gate, not encryption. A network screen that says only that is neutral in words, yet to someone who knows Advanced it is a sign that something was erased while the VPN ran (a wipe, or "Forgot the code"), until the VPN stops (ADR 0047 decision 7). Whoever gets it sees "Now" for this screen-on session, including the tool's servers and bridges, and the chain's settings. "Forgot the code" deletes everything the profile does not keep, then lets anyone set a new code; once the frozen copy has ended (a stop and a start), "Now" shows the tool's servers and bridges again under the new code. The switch "Keep nothing on this phone" shows in Settings. With USB debugging, `dumpsys connectivity` shows the VPN's UID ranges, which reveal the apps left out. Whoever gets Advanced's code also sees this screen-on session's sensor sessions with their candidates and, with the grant on Android 12 and later, Android's record of the past 24 hours; Basic, which has no lock, shows each app's last microphone and camera use to anyone who opens it, within the same window under the profile, which Android's own dashboard shows too, and, outside the profile only, each app's last read of the clipboard, its time and never what it held (ADR 0060, amended 2026-12-19) |
| A3. A forensic extraction before the first unlock | Copies storage | Datapavan writes only credential-encrypted storage (no direct-boot component); its Keystore keys are bound to the phone | Android's own device-encrypted records (the list of packages, the always-on VPN setting) are outside Datapavan |
| A4. A forensic extraction after the first unlock | (a) Copies app-private files | The log, the configurations and the small settings sealed under Keystore keys; nothing in backups or device transfer (`allowBackup=false`, data extraction rules) | Plain files show that the profile is on, that a code is set, which PanicKit app is connected, that onboarding ran, and the imported data packs; without the profile, the journal, the sensor review and the scan's results. The sealed file's presence and length show that some setting is kept |
| | (b) Runs code as Datapavan (a root exploit) | Key B and the log's keys need an unlocked phone where the phone enforces it (Android 12 and later) | Key A opens at any time: which apps go through the tool or a configuration, the apps left out, blocking's allowances, a resolver of the user's own, a network proxy chosen, the network state; without the profile also the configurations and the tool. With the grant over USB (ADR 0060), the code also reads every app's last access to every operation (location, contacts, SMS, the call log, the clipboard, the cameras), but not their history, which on Android 11 to 16 opens only to an app that declares an instrumentation of itself: neither edition does, and the build refuses one (ADR 0060, amended 2026-12-22) |
| | (c) Reads the memory of the running `:network` process | Under the profile, the live view, the two DNS caches and the resolver's name-holding parts cleared at each screen-off and screen-on, and every stand-in without an open flow dropped | The configurations the engine set, the chain, open flows (a Tor guard's address) and their stand-ins, a hidden chained flow's kept beside it, the map of addresses to the names they were answered for (`Names`: up to 8,192 addresses with their last names, each kept at least an hour and up to a day on a clock that stops while the phone sleeps, so a day's names can outlast many clears; it decides flows to addresses learned before the clear: the network proxy's rule by name, the hidden-name guard, the messengers' facts), the substitution's memory, counters 0 to 60, and whatever the JVM has not yet reused. From Android 14 on, the audit's process held in the background keeps the profile's memory of before (the journal, the sensor review, the scan's results) until the app next comes to the front or Android ends the process, not only to the screen-off (ADR 0047, decision 3's note, 2026-12-13). The cost of the clear: one lookup per name after it, a chained app's next connection to a stand-in it kept in its own cache refused until it looks the name up again, and under "strict" no stale answer to serve while the resolvers cannot be reached (RFC 8767's window). Outside the profile, the sensor sessions of this run and the day's counts of sessions during calls; under it, this screen-on session's sessions only (ADR 0060) |
| A5. An app on the phone: a tracker SDK, stalkerware, a malicious app | Reads Datapavan's files | App sandbox; no exported provider; `ScanService` answers Datapavan's own UID only; no backups | — |
| | Reads Datapavan's screens | `FLAG_SECURE`; other apps' overlays hidden from Android 12 (`HIDE_OVERLAY_WINDOWS`); under the profile, touches ignored under another app's window on 10 and 11; screenshots (Android 14) and screen recording (Android 15) noticed and said (ADR 0040 decision 1; `safety/ScreenWatch.kt`) | An accessibility service can read every screen (ADR 0040). The audit names apps that hold that access |
| | Sends intents | Exported only: the launcher (reads its action); the PanicKit responder (reads the action, the sender and whether it was passed on; deletes only for the trigger app the user connected, pinned by package and signing certificate; any other trigger only locks Advanced; a CONNECT asks the user behind the lock; ADR 0047 decision 7); the two tiles (only SystemUI binds them; they read no intent); the tiles' long-press activity (reads nothing; opens "Now" after the phone's unlock, behind Advanced's code where one is set); AndroidX's `ProfileInstallReceiver` (system-only `DUMP`). The build fails on any other exported component (`app/build.gradle.kts`) | Any app can lock Advanced, and under the profile end its screens, with a PanicKit trigger. With no code set (outside the profile), any app in the foreground can bring up "Now" |
| | Uses the tool's open proxy | "Now" and the network screen say what an open proxy lets other apps do; a generated user name and password where the tool takes them; the chained apps' UDP through the tool only once the user turns it on (ADR 0041 decision 5) | Loopback between apps never enters the tunnel; a password does not cover a tool's UDP relay |
| | Takes the tool's port while the tool is not listening, to receive the chained apps' traffic and the password | Before each SOCKS session, in the engine's three paths (`connect_proxy`, `core/net/src/engine/chain.rs`) and in Kotlin's `dns/ToolSocket.kt` for the names and ODoH carried through the tool, Advanced asks Android who owns the other end of its connection, and sends nothing, the handshake and the password included, unless it is the tool's UID; an owner read as UID 0 is asked again within a short bound, then refused. The engine's refusals are counted, an unknown owner apart from another UID, and each wakes a search for the tool, in release builds too, which keep the callbacks the engine calls by name (`network/proguard-rules.pro`), the release build's check reading every callback's name and signature from the engine's source and finding each in the APK (`verifyApkRelease`); Kotlin's closes the connection and throws, uncounted, waking no search. A search's result is used only with its owner confirmed while the VPN is up (`ToolFinder`, which, while the VPN is up, also waits for the owner before its own greeting); until one confirms the remembered tool at a start, the chained apps are held and the tool's own traffic goes its own way (its UID handed with the held chain and no credentials). Once another app's UID was refused, the chain section says so in one calm line. A tool left out of the VPN can never be confirmed: while apps go through a tool, the network screen does not let it be left out, nor, where the chain's tool is not known (under the profile), any installed proxy-mode tool of the tools table, and one left out before holds the chain with a line saying to take it back in | A tool on the phone only: a proxy on another device can never be confirmed, so it holds the chain (VPN.md). The stranger still sees the TCP connection, with no byte sent on it |
| | Learns which names the other apps sent through the tool look up | Each app is told only the names it looked up itself (ADR 0038, amended 2026-12-24) | It can count how many names the others look up. On an Android 10 that is no longer asked (ADR 0066) it can learn those looked up from then on. 0.2.1 has no such rule |
| | Has its connection taken for another app's, or another's for its own | Android is asked whose each new TCP connection is, and again and again whose a UDP flow is, on every way (ADR 0044, amended 2026-12-23) | Over UDP, for thirty seconds at most, what an app sends to a server that another app just used can go that app's way and stand under its name. 0.2.1 has the rule for UDP only, and not whole through WireGuard |
| | Reaches the local network through Advanced on Android 17 without its own grant | Where Android 17's `ACCESS_LOCAL_NETWORK` resolves, Advanced forwards to Android's own local set (the network's on-link prefixes of any width and its directly connected routes, by `isPrefixLocal`'s rule, IPv6 link-local, multicast and broadcast; DNS to the network's own servers exempt; nothing on a network with an HTTP proxy) only for an app whose packages hold it (`checkPermission`, a cache of seconds, cleared on a package change), on every route from the tunnel's start (until the network beneath is known, private, CGNAT, link-local and unique-local addresses count as local), a chained app's too, whose tool would otherwise reach the address under its own grant; a UID with no answer and SDK Runtime UIDs are refused; refusals are counted and shown per app in "Now" (ADR 0034 point 5, ADR 0041 decision 4) | A refused TCP connection gets a reset and a UDP flow an ICMP "unreachable" at once, where Android's own rule lets a TCP connect time out (ADR 0034 point 5). Shown on the lab's Android 17 image only, the release build once; CI runs Android 15 |
| | Connects to the engine's listener or the tunnel's DNS address directly | The listener drops connections not from the rewritten address (`core/net/src/engine/tcp.rs`); the DNS address answers as any resolver | Answers are cached for all direct apps, as Android's own cache is |
| | Learns that Datapavan is installed and a VPN runs, and tells its servers | The tunnel uses the privacy firewalls' common addresses (ADR 0041 decision 3) | Package visibility shows both apps; every app sees that a VPN runs; some report it. The tunnel's DNS address and MTU are Datapavan's own |
| A6. A hostile host for Datapavan's own code: an app cloner, a hooking framework, a debugger, a modified system | Runs Datapavan's code under another UID, reads it, or forges what it sees | Hardware key attestation checked against Google's roots and revocation list (ADR 0040 decision 5; `audit/AttestationChain.kt`); parsers in isolated processes; on the page "Is this copy genuine?", calm signals for a debugger, an app cloner, hooks, and screenshots and screen recording, each in words as a sign, never as proof, with nothing locked or sent, each process reading its own (ADR 0040 decisions 1 and 4; `safety/HostReaders.kt`, `safety/HostCheck.kt`, `safety/ScreenWatch.kt`); an Android profile told as a plain fact, not a signal (ADR 0047 decision 8) | A cloner or a hook runs as Datapavan and reads all it holds, and a hook already in the process, or a modified system, can hide every signal. A hooked keystore can forge the on-phone check with a leaked attestation key or another phone's answer. The check from a second phone (the Verifier, ADR 0040 decision 6) is not built |
| A7. The network beneath: a Wi-Fi operator, a mobile operator, a state that watches or filters, an on-path attacker | Tampers with what Advanced fetches | DoH, ODoH and DoT on Android's own TLS, Android's system roots only, pins where an operator publishes them (`dns/SystemTrust.kt`, `dns/Exchanger.kt`); servers at the signed pack's addresses, never looked up; ODoH sealed in the engine (`core/net/src/odoh.rs`); no data pack or update is fetched over the network (packs come in the APK or as files) | — |
| | Reads or answers DNS | Encrypted ways first (ADR 0042, `core/net/src/ladder.rs`); "strict" never uses the network's resolver; a network's search domain cannot pull names of the internet (ADR 0042, fix S-C1); chained apps' names go to the tool, tunnelled apps' to the configuration's server | Outside strict, when no encrypted way answers, the network's resolver sees and can answer the names, and the network screen says so. Local names always go to it |
| | Sees that the phone runs Datapavan Advanced, and so marks its user | The tunnel's own addresses are common ones | Advanced's own traffic marks its users to an observer of the network: TLS connections to the default ODoH relays (Numa's; crypto.sx's on Fastly), whose names go in the clear and which few other clients use; a target's key, fetched at each start, directly where the user's tool does not bring it; DoH to the targets' operators when ODoH fails; WireGuard handshakes to the user's provider. Downloads from the website or GitHub show too. Getting Datapavan, and running these lookups, through the user's tool hides them from this network. ADR 0055's next revision weighs the relays' names in the clear |
| | Sends direct apps through a proxy it names | Used only as Android itself would, by address first, never for chained or tunnelled apps (ADR 0052 decision 11) | A proxy saved for a Wi-Fi network by whoever had the phone is used like the network's own |
| A8. The circumvention tool on the phone and its operator; a WireGuard provider | Sees and changes chained or tunnelled traffic; reaches into the phone | No inbound path: SOCKS5 `CONNECT` only, `BIND` never, replies only from addresses an app sent to (ADR 0044); a tunnel passes only replies inside `AllowedIPs` to flows a local app started; UDP through the tool only when the user turns it on; the tool's genuine signature checked by the audit (ADR 0018); the tool's own connections attributed and shown; a SOCKS user name of its own for each install, made with the password, kept beside it and shown with it (`chain/ChainSettings.kt`; Hiddify keeps the name `hiddify` it sets itself) | The tool sees every chained destination, and its operator whatever the tool sends; a WireGuard provider sees every tunnelled app's traffic and holds the account's key. The tool's own settings keep the user name and password Advanced generated, which no Datapavan wipe reaches; where a password was made before the user name was (an install from before 0.2.0), the name stays `datapavan`, which names Datapavan there (ADR 0047 decision 8). ODoH through the tool shows its operator that Datapavan resolves names |
| A9. DNS operators: ODoH relays and targets, DoH and DoT services, a resolver of the user's own | Links who asks to what | ODoH pairs from different operators, people, jurisdictions and networks (`core/net/src/catalogue.rs`); queries padded, no client subnet, ID 0 (`hygiene.rs`) | A relay and a target that collude, or a target that gives each user a key of its own, link them: keys are not checked for consistency. Where the user's tool does not bring its key, the first pair's target sees the phone's address at each start, and names from the relay moments later, which it can guess belong together where few people are behind that relay (ADR 0042, point 5). The second pair, asked after 400 ms, also sees the name. Where ODoH does not answer, also through the tool, the targets' own operators and then the presets that filter nothing are asked directly, in strict too, and each sees the address and the names; the network screen names the one in use. A resolver the user chose sees both as well |
| A10. Whoever holds the data-signing key, or a channel that serves a pack or an APK | Signs a pack that changes what the apps trust; serves a changed or fake APK | A pack's Ed25519 signature checked before anything is read, older packs refused, the key pinned in the app and revoked by app updates (DATA-PACKS.md; `core/engine/src/datapack.rs`, `datapack/DataPack.kt`); packs reach a phone only in the APK or when the user imports a file; an imported pack that changes the ODoH files or the DNS presets (Advanced), the attestation roots, takes serials off the revocation list or keys off the leaked and public system keys, or makes a new data-signing key trusted says so, change by change, before it is taken, and the user may keep the data in use (`datapack/TrustChanges.kt`); the hardware check and the warning read the roots one way, plain certificate blocks only, and a file in any other form is a change and trusts no root (`datapack/AttestationRoots.kt`). A separate offline key for each edition, fingerprints published in several places, Android's refusal of an update under another key, the v3 rotation rehearsed, release notes signed offline, each edition knowing the other's certificate, the sentence taught against fake copies (ADR 0024, 0045, 0049); from 0.3.0, a proof of each published file in a public Sigsum log, which each edition checks with no network for the other edition's installed APK and the packs it imports, a monitor that reads the logs four times a day, and the computer route on the website (ADR 0062) | A user who takes such a pack anyway trusts its signer. Every other dataset changes without a warning (DATA-PACKS.md lists them): among them the official signers of apps and tools, the tools' ports, the blocking grades, the trackers and SDKs the audit names, and the apps the plan never touches. A compromised data key is revoked only by an app update. Basic on Google Play is signed by Google, which could ship a changed build. A first install trusts the channel it came from. A copy's check of its own proof is a sign only, since the copy checks itself; a copy checked before its proof arrives is only as good as its channel; Basic on Play's own APK is not checked. One key stick holds Basic's APK key, the data key and the Sigsum submit key: whoever takes it can sign and log a Basic, which only the monitor catches (ADR 0062) |
| A11. A compromised dependency or build tool | Ships code into the APK | Pinned dependencies with SHA-256 verification (`android/gradle/verification-metadata.xml`), exclusive repository content (`android/settings.gradle.kts`), cargo-deny advisories (`core/deny.toml`, CI), CI actions pinned by commit, every build checked for the permissions and exported components each edition allows; the release's unsigned files built by three builders that must agree before signing: CI on GitHub's hosted runner, the development computer twice, and F-Droid's build-server image pinned by digest (`scripts/compare-hashes.py --release`, RELEASE.md step 5); CI's run on the release tag attests its files and each file's SBOM, which lists the libraries, crates, toolchain and bundled data with their pinned hashes or versions (`scripts/sbom.py`, `docs/PROVENANCE.md`) | A dependency compromised at its source is the same for every builder, and its pinned hash then pins the compromised one. The toolchains (Rust, the NDK, the JDK, Gradle) are pinned by version or hash, not rebuilt. An SBOM says what is in a build, not that it is good. Two of the three builders share one computer. Not yet run on a release |
| A12. A compromised development computer, its AI agents included | Changes the code, the unsigned APK, the data pack's payload, the website or the fingerprints it shows, before the offline signing | The signing keys never touch it (ADR 0049); release notes signed offline name the commit; agents' output is reviewed before commit, and text from the analysis machine is data; the release tag is pushed before signing, and an unsigned APK or bundle is kept for signing only if CI's run on that tag, on GitHub's hosted runner, built the same bytes under the same name (`scripts/prepare-signing.sh`, `scripts/compare-hashes.py --release`, RELEASE.md step 5); that run's attestation names the tag and its commit, and is checked before publishing (step 8) | Two of the three builders share this computer: F-Droid's image runs on its Docker, so CI is the only builder it cannot reach. A change made to the source before the tag is built alike by every builder; one maintainer reviews. The data pack's payload is built here alone and signed as handed. The comparison has not yet run on a release. From 0.3.0, a build made for a few people and signed would have no proof unless it is logged, where the monitor sees it (ADR 0062) |
| A13. Advanced itself, with no adversary | Sends an app out directly that the user meant to protect | Chained and tunnelled apps wait, never direct, when the tool or a server stops; the VPN slot is never taken behind the user's back (`TunnelState.otherVpnUp`; `prepare` only after a second tap), and whether another VPN or the user took it is kept in the sealed settings, read as taken while they cannot be opened; a wipe while the tunnel runs keeps the chain in memory until the tunnel stops, also through a death of its process (`Frozen.kt`, ADR 0047, decision 7); a start Android makes before onboarding is passed holds every app (`HeldStart.kt`); settings that cannot be opened, or a lost key A, hold every app (`SealedSettings.kt`); under Always-on with "Block connections without VPN", an engine crash stops traffic rather than letting it bypass; after its process died or an update of Advanced, the network part starts the tunnel again by itself where it was meant to run, three times in a row at the most, and then a notification says that it is off (`Return.kt`, ADR 0034 as amended on 2026-12-22) | Without "Block connections without VPN", for the seconds until the tunnel is back after the `:network` process died or Advanced was updated, for a moment each time it is set up again (ADR 0044 as amended on 2026-12-22; what the apps are sent is held back for that moment, as amended on 2026-12-27), while it stays off after three returns in a row, or once another VPN or the user took the slot, every app, the chained ones included, goes out directly from the user's address. Around an update of Advanced, below Android 17, Android's filter on what comes in from the network beneath is off for the apps in the VPN, for some minutes and an hour at the worst on either side, so that one that listens can be reached and answers past the tunnel (ADR 0034). Android's connectivity checks and the apps left out always go around the tunnel; under the block, the apps left out have no internet at all |
| A14. Malformed or hostile input: packets, other apps' DEX files, attestation certificates, data packs, WireGuard files, QR pictures, Sigsum proofs | Crashes or takes over a parser | Rust with `unsafe` forbidden outside the two JNI crates (`core/Cargo.toml`); 24 fuzz targets for the engine's and the audit's Rust parsers (`core/fuzz/`, weekly in CI); the audit's parsers and the QR decoder (ZXing in Java, not fuzzed by the project) in isolated processes with no permissions; signatures checked before a pack is parsed | A crash of the engine without the block above is A13's limit. With the grant over USB, a parser taken over in `:network` runs in a process that holds every app's last use of every operation, not the history of them (A4 (b)), and the internet; the audit's parsers, Sigsum proofs among them (ADR 0062), run isolated and hold neither (ADR 0060) |
| A15. Whoever holds a leaked APK signing key of an edition | Signs updates that Android installs over that edition, alone or over a lineage from the leaked key to a key of their own | Each edition's key offline, with encrypted backups (the first not yet made on 2026-12-26, planned once a new stick for it is there); a rotation to a new key that takes from the old one every capability but installed data, on each phone that installs the rotated release, which then refuses the old key alone and any lineage through it (ADR 0049, decision 3, rehearsed on emulators); `verify-signed.py` checks a rotated release's lineage and the old key's capabilities; the leaked certificate marked in `data/app-signers` on every row that holds it, so that the audit, the network part's tools and the self-check call no copy genuine that is signed with it or whose lineage's newest recorded key it is (`audit/AppSigners.kt`); a public notice in the README, on the website and in the notes | A phone not yet updated still accepts an update signed with the leaked key, or over a forged lineage from it: the race, shown on purpose by the rehearsal's step 4. The mark reaches either edition only in an app update or a data pack the user imports; until then a copy over a forged lineage reads as genuine, "only an earlier key matched". Android's own check has no revocation |
| A16. A computer used for the grant over USB (ADR 0060) | For that one command it holds full adb over the phone, and the phone keeps its authorisation | The guide asks for a computer the user trusts, ends with "Revoke USB debugging authorisations", then checks that debugging and developer options are off, on Android 10 to 16; Android 17 tells no app, so there the guide always ends with how to turn them off | A computer the user does not control could act on the phone while debugging is on |

### 8.3 Limits, stated plainly

- Datapavan cannot hide that it is installed, that Advanced is the VPN, or that the profile is on.
- Advanced's code keeps people from its screens; it is not encryption, and "Forgot the code" opens a way to a new code
  after a wipe.
- The profile keeps no history on disk. The running network part holds in memory what it needs to carry traffic and
  to name it: open flows and their stand-ins, the map of addresses to the names they were answered for (up to 8,192,
  each at least an hour and up to a day of the phone's waking time, also under the profile), and outside the profile
  the resolver's answers of the last day.
- An extraction after the first unlock that runs code as Datapavan reads what key A seals.
- Advanced's own lookups, and its WireGuard sessions, can tell a network that it runs, and so mark its users.
- A circumvention tool and a VPN provider see what they carry.
- Datapavan's signs about its own copy are signs: what runs inside its process can hide them.
- The release is as sound as the computer that builds it and the people who hold its keys.

### 8.4 Beyond its own assets

Datapavan protects the user from untrusted VPN apps: remote control, modified copies of known tools, hidden proxy
SDKs, inbound access from the VPN network, and interception through user-installed certificate authorities. See
[RESTRICTED-REGIONS.md](RESTRICTED-REGIONS.md).

## 9. Data sources

The enterprise flavour will be commercial, so every dataset must allow commercial use. Licences were
checked against each source on 2026-10-29; the details and obligations are in
[ADR 0015](decisions/0015-dataset-licences.md).

| Need | Source | Licence and use |
|---|---|---|
| Attestation trust anchors and revoked keys | Google's root certificates (Android Developers documentation) and attestation revocation list | Roots: Apache-2.0, as the documentation states. Revocation list: no licence stated; facts published for verifiers; bundled since M2's hardening, released only if the legal review agrees |
| Tracker SDK signatures | εxodus tracker database | ODbL 1.0; bundled in `data/exodus` as a derivative database, with the ODbL notice in the app |
| Tracker domains | EasyPrivacy; εxodus network signatures | EasyPrivacy under CC BY-SA 3.0 or later (v0.2). HaGeZi (GPL-3.0) only after its upstream sources are checked. **Excluded as non-commercial:** Disconnect and DuckDuckGo Tracker Radar (both CC BY-NC-SA 4.0) |
| IP → ASN / organisation | DB-IP Lite, checked against IPtoASN, which is the fallback ([ADR 0036](decisions/0036-ip-to-organisation-dataset.md)); our own CC0 map from AS numbers to companies in `data/owners` | CC BY 4.0 with attribution; PDDL 1.0 (v0.2) |
| Official signing certificates of VPN, proxy and circumvention apps | Fingerprints the developers publish, F-Droid's reviewed metadata, signed repository indexes, and APKs from official channels, read by `data/app-signers/update.py` | Our list, CC0 1.0, in the signed data pack; each certificate records its source, date and evidence grade (ADR 0018) |
| Traffic-sharing (proxy), remote-support and screen-recording SDK identifiers | The vendors' own published SDKs, read by `data/sdks/update.py`; SDKs known only from platform or security research once Datapavan has read them in samples (εxodus has none) | Our list, CC0 1.0, in the signed data pack; each identifier records its artefact's SHA-256, evidence grade and date, and only grades 1 to 3 ship (ADR 0019) |
| Reference traffic measurements | The project's own lab phones | Our data; published with the reports |
| Declared data-safety labels | Google Play listings | Not collected automatically (Play terms and robots.txt). The app links to the listing; the lab cites labels by hand; at scale, DSA Article 40(12) or Google's permission |
| TLS client fingerprints | JA3 and JA4, computed by our own code | BSD-3-Clause (v0.2). **Excluded:** JA4+ (FoxIO License, no commercial use without an OEM licence) |

## 10. Tech stack

- **Android:** Kotlin, Jetpack Compose (the only UI dependency), minSdk 29, compileSdk and targetSdk 37, Gradle version catalog, no Google Play Services. Application ID `org.visadahyu.datapavan` (permanent). ABIs: `arm64-v8a` (phones), `armeabi-v7a` (phones whose Android is 32-bit, common among low-cost models) and `x86_64` (emulator).
- **Core:** Rust pinned in `rust-toolchain.toml`, built with `cargo-ndk` and NDK r30. Libraries are 16 KB page-aligned, which devices with 16 KB memory pages (supported since Android 15) need and Google Play requires. Two crates: `datapavan-engine` (all logic; `unsafe` forbidden by the compiler) and `datapavan-jni` (the only place `unsafe` is allowed; one small function per export).
- **Bridge:** direct JNI through the `jni` crate. We chose it over UniFFI because UniFFI's Kotlin bindings depend on JNA (about 1.5 MB, and reflection-based), while our JNI surface stays tiny: a version call today, and start/stop/query for the engine later. Netstack candidates to evaluate in the spike: `smoltcp`, `ipstack`.
- **Supply chain:** Google's artifact groups may come only from Google's repository and everything else only from Maven Central (`exclusiveContent`); Gradle dependency verification (SHA-256 of every artifact, generated from an empty Gradle home); the Gradle distribution is pinned by checksum and the wrapper jar is validated in CI; native libraries are built with remapped paths and a controlled cargo environment; `Cargo.lock` is committed and every build uses `--locked`; `cargo deny` checks licences, sources and advisories.
- **Quality gates:** `scripts/check.sh` runs everything that CI runs. That covers rustfmt; Clippy (pedantic, warnings as errors) for the host and both Android targets; Rust tests; cargo-deny; Android Lint for debug and release (warnings as errors); unit tests; APK and bundle builds; the forbidden-permission guard, wired into the manifest pipeline so no build path can skip it; and a check that every APK carries the Rust library with its JNI export.
- **CI:** GitHub Actions (actions pinned by commit SHA), calling the same `scripts/check.sh` as local builds, then, on an Android 15 emulator, `scripts/smoke.sh` (the audit overview appears, the app holds no INTERNET permission, and it does not crash) and `scripts/verify-audit.sh`, which installs a test fixture app built from `scripts/fixture-app` with the SDK's tools only, gives it and the device risky access over adb (an enabled accessibility service on a VPN app, the right to install apps, sensors, a user-installed certificate authority) and checks that the audit reports each one; and `scripts/verify-datapack.sh`, which imports test packs through the system file picker (a damaged one, a newer one, the same one again) and checks that the imported pack is still used after a restart. Both need only adb, so they add no test dependencies; the smoke test also runs against a phone. Then `scripts/screenshots.sh` takes screenshots of the overview in every UI language and both pseudo-locales, kept as a build artifact, and checks each screen's accessibility (every tappable element has a label for screen readers and is at least 48 dp; every text stands at least 4.5:1 and every icon 3:1 against its background, measured on the captured frame as Google's Accessibility Test Framework measures it; at Android's largest text and display size every text grows; and, on the summary and the settings, a keyboard's Tab reaches every button in reading order), as [ACCESSIBILITY.md](ACCESSIBILITY.md) describes. A separate workflow fuzzes every Rust parser (`scripts/fuzz.sh`, cargo fuzz on a pinned nightly): for eight minutes in all when a working branch changes the engine, and for forty minutes every week on `main`, shared evenly among the targets, with a corpus that grows from run to run. CI skips pushes that change only documentation, and a fast-forward of `main` to a commit that already passed on its working branch. The WireGuard checks (W7) run against the runner's own kernel and wireguard-go where the WireGuard code or its checks changed, and every week whatever changed.
- **Quality:** Kotlin and Rust unit tests, parser fuzzing, the emulator smoke test, and a manual test matrix on the A40 and A56.
- **Release:** reproducible builds (`scripts/reproducible.sh` builds a commit twice from fresh clones in different directories and compares the APKs), F-Droid store texts in `fastlane/`, and APKs signed offline ([RELEASE.md](RELEASE.md)).
- **JDK:** Gradle runs on JDK 21, pinned through Gradle's daemon JVM criteria.

## 11. Internationalisation

Adding a language must be a mechanical step: add translations, with no code changes. Right-to-left (RTL)
support is built in from the first commit, because retrofitting it later touches every screen.

**Launch languages** (ADR 0030): English (source), French, German, Spanish, Russian, Simplified Chinese,
Arabic and Persian. Persian is the RTL reference language, reviewed by a native speaker. The others are reviewed
by independent AI models, and corrections from native speakers are welcome.

**Rules for code**
- All user-visible text lives in string resources. Lint fails on hard-coded text in XML; Compose text literals are caught in review (a custom Lint rule may follow).
- Plurals and variables use ICU/Android plurals, never string concatenation. Arabic, for example, has six plural forms.
- Layout uses start/end, never left/right. Directional icons are auto-mirrored. Logos and brand marks are not.
- **Bidi isolation for technical tokens.** Datapavan constantly shows domains, IP addresses, package names and byte counts inside translated sentences. Every such left-to-right token is wrapped in a Unicode left-to-right isolate (LRI … PDI, via `isolateLtr()`) so that it cannot scramble an RTL sentence.
- IP addresses, domains and package names are tokens, not numbers. They are never localised, and keep Latin digits in every locale.
- Numbers, dates and byte sizes use the locale's formatters.
- Layouts must survive about 30–40 % text growth (German is typically the longest).

**Testing**
- Debug builds enable the Android pseudo-locales `en-XA` (accented, longer text) and `ar-XB` (RTL). This tests layout before any translation exists.
- CI takes screenshots of the audit overview in every language, `en-XA` and `ar-XB`, with an accessibility check of each screen: labels, touch size, contrast, large text and the keyboard (`scripts/screenshots.sh`; app-specific languages need Android 13, so it runs on the Android 15 emulator). What TalkBack says is walked locally (`scripts/talkback-walk.sh`), since only Google Play images carry TalkBack; see [ACCESSIBILITY.md](ACCESSIBILITY.md).

**Language selection:** per-app language through the system setting on Android 13+, generated by
`locales_config`, plus an in-app picker on older versions.

**Translation workflow:** a Weblate instance (e.g. Hosted Weblate's free plan for libre projects), with English as the source. Machine
translation (e.g. DeepL) may only appear as a suggestion, marked "needs review". Each language keeps a
short glossary of key terms (tracker, permission, background, and so on), so the plain-language promise
holds in every language.

## 12. Repository layout

```
datapavan/
  README.md, ROADMAP.md, CHANGELOG.md, SECURITY.md, PRIVACY.md, CONTRIBUTING.md, CODE_OF_CONDUCT.md
  docs/
    DESIGN.md          this document
    VPN.md             local VPN design (v0.2, v0.3)
    REMEDIATION.md     the remediation plan: levels, actions, safety floor, evidence
    DATA-PACKS.md      signed data packs: format, checks, keys, publishing
    RESTRICTED-REGIONS.md
    FOUNDATION.md      foundation charter principles
    NAMES.md           history and meaning of the names
    decisions/         architecture decision records (ADRs)
    spikes/            feasibility spikes and their findings
  android/             Android app (Kotlin); Gradle project root
  core/                Rust workspace: engine/ (no unsafe) and jni/ (bridge); fuzz/ (cargo fuzz targets, nightly, not in the workspace)
  brand/               logo SVGs and brand guide
  scripts/check.sh     all quality gates; CI calls it
  scripts/smoke.sh     smoke test on an emulator or phone over adb; CI calls it
  scripts/verify-audit.sh   end-to-end check of the audit's findings on an emulator; CI calls it
  scripts/verify-datapack.sh   end-to-end check of data pack imports through the file picker; CI calls it
  scripts/verify-labels.sh     Android's own labels read from the phone against AOSP's text, and the screens that quote them (ADR 0054); CI calls it
  scripts/android-labels.py    the data check of data/android-labels and the android_label_* fallbacks; --fetch reads AOSP's text
  scripts/datapack-test.py  signs test packs with the public test key in scripts/testdata (debug builds only)
  scripts/fixture-app/ test app with risky access, built without Gradle, for verify-audit.sh
  scripts/screenshots.sh    screenshots in every language with an accessibility check (a11y-check.py); CI calls it
  scripts/talkback-walk.sh  what TalkBack says on Advanced's screens, on an emulator with TalkBack (ACCESSIBILITY.md)
  scripts/a11y-site.sh      the website's accessibility audit, locally (site/README.md)
  scripts/fuzz.sh      runs every fuzz target; CI calls it
  scripts/compare-dex.sh    compares the DEX parser with the SDK's dexdump on real APKs
  scripts/compare-exodus.sh compares the tracker scan with εxodus reports for the same app versions
  data/                bundled dataset snapshots, each with LICENSE, SOURCE and its converter (ADR 0015): attestation/ (Google's attestation roots and revocation list), exodus/ (tracker signatures), app-signers/ (official signing certificates of VPN, proxy and circumvention apps), sdks/ (traffic-sharing, remote-support and screen-recording SDKs), sdk-needs/ (SDK capabilities that need a system service, and the certificates of those services), owners/ (who runs SDK services, who controls which company, who publishes which app), system-keys/ (system signing keys that cannot be trusted: AOSP's public test keys, Google's development keys and the platform keys Google listed as leaked); CORRECTIONS.md says how to dispute an entry; PACK holds the data pack's sequence, date and keys
```

## 13. Milestones

### 13.1 v0.1 "Audit"

| # | Milestone | Done when |
|---|---|---|
| M1 | Skeleton | Android app and Rust core build together; CI green; app opens on the emulator and the A40 (A56 testing deferred, ADR 0011); string resources, RTL support and pseudo-locales in place from the start; brand marks and app icon |
| M2 | App inventory and permission audit | Matches what system Settings shows, checked on the A40 and the emulator; the VPN risk checks fire for a test app that holds remote-control access, a user-installed certificate authority, and enabled debugging; the integrity check reports the A40's locked bootloader and verified boot; the preinstalled Meta system apps on the A40 are listed with their state |
| M3 | Tracker SDK scanner | For 20 popular apps whose installed version has a published εxodus report, every tracker in the report is found (embedded or referenced), and every other difference is explained (APK splits, see the [comparison spike](spikes/2026-10-m3-exodus-comparison.md)); a re-signed copy of a known circumvention tool is reported as not genuine |
| M4 | Network usage per app | Byte counts within 5 % of the Settings data-usage screen |
| M5 | Plain-language UI and first release | v0.1 published on GitHub in eight languages, and submitted to F-Droid; manifest has **no INTERNET permission**; build is reproducible |

### 13.2 v0.2.0, Datapavan Advanced: the connection log, next to circumvention tools

v0.2's work comes in several releases ([ROADMAP.md](../ROADMAP.md)). This plan covers the first: Datapavan
Advanced 0.2.0, with its network part and packet engine (a library that only Advanced carries,
[ADR 0045](decisions/0045-three-editions-of-one-app.md)), a connection log per
app that the audit reads, and the ways Advanced works beside the user's VPN or circumvention tool ([RESTRICTED-REGIONS.md](RESTRICTED-REGIONS.md)). 0.3.0 (behaviour) has its own
section, [§13.3](#133-v030-behaviour), which also says what 0.2.2, the small update before it, holds. The milestones
are named W1 to W9, so that they are not confused with v0.1's M1 to M5, which the ADRs cite.

**Before W1:**

- **The network part's permissions,** in an ADR of their own, as ADR 0014 did for v0.1: each permission,
  why, and what fails without it, read for every Android version from 10 to 17. The network part needs
  `INTERNET` and, on Android 17, `ACCESS_LOCAL_NETWORK` (spike, finding 7). The log records the app's UID
  only, and the audit, which already holds package visibility and usage access (ADR 0014), turns UIDs
  into apps and flow times into foreground or background. The network part's own screens name only the
  user's tool and the apps the user picks for the chain; the ADR settles whether `<queries>` entries are
  enough for that or the network part needs package visibility, since a `<queries>` entry once missed a
  VPN app (spike, "Who owns a local proxy port").
- **The IP-to-organisation dataset,** under ADR 0015: candidates (among them iptoasn.com's table, DB-IP's
  IP to ASN Lite, and tables built from RIPE RIS or RouteViews data) are compared for licence,
  coverage and freshness before one is chosen. It ships like the other datasets, with LICENSE, SOURCE
  and a converter, and is updated through data packs (ADR 0017).
- **The table of tools:** each known tool's modes, default ports, password options and UDP support,
  signed and shipped beside `data/app-signers` (RESTRICTED-REGIONS.md), from the research of November
  2026 and the tools' own sources.
- **WireGuard,** in an ADR: an implementation in Rust inside the engine (Cloudflare's BoringTun and
  its maintained forks are the candidates) against Go's wireguard-go, which would bring back the Go
  toolchain ADR 0012 kept out. Licence, upkeep and audit history decide.

Status of the items before W1, 2026-11-09: the network part's permissions in [ADR
0034](decisions/0034-network-permissions.md), WireGuard in [ADR 0035](decisions/0035-wireguard-upstream.md) and the
dataset in [ADR 0036](decisions/0036-ip-to-organisation-dataset.md), all three accepted by the maintainer on
2026-11-09; the table of tools in `data/tools/` ([notes](spikes/2026-11-table-of-tools.md)). Before W6, one question
needs a closer look: Android keeps one DNS cache for all apps of a VPN network, so an app sent through the tool or
WireGuard may be given an answer the network's resolver gave another app, possibly a censored one (ADR 0035, open
question 4). A spike on 2026-11-11 settled it on the emulators with Android 11, 15 and 17
([notes](spikes/2026-11-shared-dns-cache.md)): the cache is shared, for answers and negative answers alike; Android
names the app that asked as the owner of each lookup; and an answer whose time to live the engine sets to 0 is not
kept. While any app is chained, the engine therefore gives the apps every answer with a time to live of 0, answers
each lookup from the app's own route, and keeps a cache of its own per route.

Status of W1 and W2, 2026-11-09, on the branches `watch-w1` and `watch-w2`. W1 is built: its CI run
passed. W2 is built and passes `scripts/smoke-network.sh` and `scripts/verify-network.sh` on the emulators
with Android 11, 15 and 17 and on the A40 (Android 11), where the engine's CPU for the spike's workload
was 37.8 and 38.8 s against the spike's 42.4 and 41.4 s, back to back (`scripts/network-lab/measure.sh`).
The release library is 533 KB on arm64. Still open for W2: the emulators with Android 10, 12, 13, 14
and 16, and IPv6 end to end on a network that has it (this one has none). Known for W4: the byte
counters count a connection only when it ends cleanly, and the network part's memory (96 MB PSS with its
screen, against the spike's 29 MB) needs a look.

W3, on `watch-w3`, 2026-11-09: flows are named from the TLS server name of the app's first bytes, from the DNS answers
the engine passes on (the name the app asked for, through CNAME chains), kept beside the server name where the two
differ, and last from the organisation table of [ADR 0036](decisions/0036-ip-to-organisation-dataset.md), 2.71 MB in
compressed blocks, read in place; each name says where it came from (the order is W5 part 1's, below). When Private
DNS is on "automatic" and the network's resolver speaks DNS over TLS, the engine refuses port 853 at its DNS address,
so Android's lookups come to port 53, where they are named and encrypted upstream (W8, part 1, below).
`scripts/verify-network.sh` checks all three ways a flow is named. Decided on 2026-11-09: the QUIC server name is read
in versions 1 and 2 from a `ClientHello` put together across packets and out-of-order CRYPTO frames (Chrome's
post-quantum `ClientHello` spans two packets, and Chrome scatters its frames on purpose), checked against the RFCs'
sample packets; a name that is only a provider's public name under Encrypted Client Hello is never shown as the
destination; the monthly table goes in a data repository of its own (ADR 0036); and the ten-app comparison is measured
against a record independent of both tools (row W3). The apps come from the Play Store on an emulator image with Play,
signed in by the maintainer with an account kept for tests; such images have no root, so the same APKs are installed
on an image with root for the owner check.

The QUIC server name is built the same evening. The engine reads versions 1 and 2, puts the `ClientHello`
together by offset across up to eight datagrams, and does not check the AEAD tag, since anyone can
compute the Initial keys; the keys and payloads match RFC 9001's and RFC 9369's samples, and
`scripts/verify-network.sh` sends a two-datagram `ClientHello` with its frames out of order, protected
with Python's HMAC and OpenSSL's AES rather than the engine's code. The DNS answers' HTTPS records give the
public names of ECH configurations, and a hello that offers ECH under one of them leaves the flow's name
as it was and marks it hidden; a hello that offers ECH under any other name names the flow and is
marked as offering ECH, since a real ECH and GREASE cannot be told apart when the app looked its names
up past the tunnel's resolver (ADR 0036 records that limit). Two crates came in for it, `aes` and `sha2` from RustCrypto (MIT or Apache-2.0),
about 27 KB per ABI. Counters without destinations, readable on any phone, count the names read from
TLS and QUIC, the QUIC flows whose name could not be read, and the hellos that offered ECH or hid the
name. On the Android 17 emulator, Chrome opening Google over QUIC gave six QUIC names and no QUIC flow
left unread, every hello offering ECH as Chrome's GREASE does.

Private DNS, the same evening. On the Android 17 emulator, Android applies strict Private DNS to the VPN's
network as to any other: the resolver (UID 1051) sends every app's lookups to the provider over DNS over
TLS, through the tunnel but past the tunnel's resolver, and Advanced names those connections only by the
provider. The network part reads the setting from Android itself (`PrivateDnsSetting.kt`; until 2027-01-02 from its own
network's link properties alone, which from Android 16 on may never name a provider whose own name gets no answer) and, while it is on,
says on the network screen what this hides and what it still names; it does not ask the user to turn Private DNS off,
since that would show the lookups to the network as well (W9's onboarding guides the choice). The note
also covers "automatic" on a network whose DNS server encrypts, which the emulator cannot show: its
network's server has no DNS over TLS. The four strings were translated into the seven languages with
Android's own names for the setting, read from the emulator's Settings app, and reviewed by two other
models; one finding was settled. `scripts/verify-network.sh` turns strict mode on and off on the emulator
and checks that the network part reads both.

An app's own DNS, the same evening (ADR 0045, decision 11). A flow is marked as the app's own DNS when it is plain
DNS on port 53 to another server than the tunnel's, DNS over TLS or QUIC on port 853, or DNS over HTTPS on
port 443 to a known resolver's address or host name (from DNS, TLS or QUIC). The known resolvers are a
new CC0 table, `data/resolvers`, every host and address from its operator's own page, compiled into the
engine, which Basic does not carry: 60 services of 18 operators, from Google, Cloudflare and Quad9
to Alibaba, Tencent's DNSPod, Yandex and Shecan, each checked again by two other models; Mullvad's was
left out, since its page says it closed on 2026-11-02. The answers an app gets from a resolver of its
own name that app's later flows, and only that app's: the app chose that resolver and must not rename
other apps' connections through it. ECH public names come only from Android's resolver. Two counters
without destinations count the app's own plain and encrypted DNS.

Networks named after their companies, the same evening (ADR 0036, decision 4). `data/owners/asns.tsv`
maps 39 AS numbers to 17 companies of `entities.tsv`, which grew by eleven, each AS from its registry's
RDAP record and linked to its company by the company's own page or the record's contacts; one model
compiled it, two others checked it alone. A network is marked as hosting other companies' servers
unless a page of the company names it as its own: only Meta's two and Netflix's main AS are marked as
their own, and Advanced names the others "a server on <company>'s network". Twitter's three AS numbers
were left out: only one contact's e-mail address linked them to X Corp. A flow named by its network
now carries the AS number and that mark, and shows Meta Platforms, Inc., not the registry's "Facebook,
Inc.". Still to build: the ten-app comparison. One run of
`scripts/verify-network.sh` saw the network part still read strict Private DNS 20 s after the setting was restored,
right after a network switch; three tries could not repeat it, so the check now waits 60 s and, if it
fails, prints what Android itself reports for each network.

W4, on `watch-w4`, 2026-11-09: the connection log as [ADR 0037](decisions/0037-connection-log-storage.md)
decides. The engine counts each flow's bytes as they pass and hands the log a record when a flow ends,
a segment of every open flow at each quarter hour, each app's lookups to the tunnel's DNS address, and
what is open when the tunnel stops; the network part seals each record under its day's key in SQLite. The screen
offers retention of none, 1, 7 or 30 days and deletes the log in one tap, in eight languages, reviewed
by two models and settled by a third. `scripts/verify-log.sh` passes on the Android 17 emulator: flows
with their bytes, no destination in the files or in the network part's logcat, an earlier day shut while the screen
is locked and open once it is unlocked, and a wipe that leaves no file and no key. How Android counts
traffic through a VPN, the open check of ADR 0022: it keeps each app's traffic on the VPN's network
under that network, with its own entry per app (type 17, transport VPN, in `dumpsys netstats`), counted
as IP packets on the tunnel, headers included, while the log counts what the apps sent and received.
So the engine now also counts each flow's IP packets as the tunnel carries them, and each app's lookups
to the tunnel's DNS address with their answers. Over a scripted session (6 MB down, 1 MB up, small UDP
flows, lookups) the shell's bytes in the log and Android's own count were 0.02 % and 0.00 % apart on
Android 15, 0.03 % and 0.00 % on Android 17, and 0.03 % and 0.00 % on Android 11, against M4's 5 %;
`scripts/verify-log.sh` checks it, and passes in full on all three. Android 11 prints that network as
"type=VPN" and also repeats the same traffic under the network beneath, so summing every network counts
it twice. An open check for ADR 0022 and W5: the audit asks Android for Wi-Fi and mobile traffic
only, so with Advanced's tunnel on, an app's traffic may be missing from those totals from Android 12, and
present before; the audit must say so or read the VPN's network too. Still to do in W4: the log on the A40
(verify-log.sh sets a PIN, so it runs on emulators only) and on an Android 10 emulator, whose system
image is not on this computer; the network part's memory (96 MB PSS with its screen).

W4, 2026-11-10: expiry does not wait for traffic. Run only when a record was written or retention changed, it left a
log kept for 7 days by someone who then turned the tunnel off with its old days in the file for as long as the tunnel
stayed off. So it also runs when the network part's process (`:network`) starts, when the tunnel starts, when the
screen opens, before every read and count, and from a job about every six hours, and a day past retention is never
read back or written, even before expiry has run. Android limits the job: it decides when the job runs, and the job
does not survive a restart of the phone, since that would need the permission to start at boot, which ADR 0034 does
not give the network part; the next start of its process then expires the log. Three more defects of the same store
are fixed. A batch that failed after its day key was made left that key's number in memory without its row, so the
rest of the day failed to write. A failure on the log's thread could end the network part's process, and the tunnel
with it; each one is now counted, without any destination. And yesterday's key stayed in memory until the next write,
not only until midnight. A model-based test (`LogModel`, debug builds) runs inside the network part on the emulator,
against Android's own SQLite and the Keystore. It draws random sequences of writes, reads, the clock moving on and
back, time zones, restarts, locking, changes of retention, wipes, the expiry job, a full or failing database and a
failing Keystore, and after each step checks what must and must not be read back; `scripts/verify-log.sh` runs 300
steps of it, with a fresh seed that it prints. On the code as it is, 50 seeds of 1500 steps each pass on Android 15;
with each of the four defects above put back in turn, it fails for 20, 18, 20 and 20 of 20 seeds. It also found a
fifth defect: with retention none and a failing Keystore, a read answered "cannot be opened" instead of "nothing".
While checking this, verify-log.sh's byte comparison failed on Android 15 (8.9 % apart). The engine wrote a TCP flow's
last segment as soon as its relay ended, but Android's stack still sends what it holds for the app through the tunnel
in the 30 s the rewriting stays, and those packets were counted after that segment: 10 of 20 downloads of 2 MB lost 5
to 26 % of their packets in the log. The last segment is now written when the rewriting goes, and ends at the flow's
last packet. All 20 downloads then carry 1.037 times their payload on the tunnel, and over the scripted session the
log and Android's count match to the byte. The 0.03 % of the day before came from runs in which that loss did not
happen; verify-log.sh now checks each download on its own. Both scripts pass in full on Android 11, 15 and 17; the log
and Android's count were 0.05 % and 0.01 % apart on Android 11, and equal to the byte on 15 and 17. On the first run
after a fresh boot of the Android 17 emulator, verify-network.sh once found the engine started over, with no crash
logged; two runs after it passed, and both scripts now print how the network part's process last ended when they fail.

The engine, the same day: its listener, on the tunnel's own address, took any connection that reached it and
matched it to a waiting upstream connection by the source port alone. Any app can reach that address
directly and pick its port, so one that hit the next fake port in the few milliseconds before the real
connection arrived would have taken another app's connection, with its bytes in the log under that app; once
the engine blocks or routes by app (W6 to W8), it would have been a way around the rule. Now the listener takes
only a connection from the fake address the engine rewrites the apps' connections to come from, which no app
can bind; anything else is closed at once and counted (a 19th counter). Fake ports are drawn at random
instead of in order, and a freed port waits 60 s before it is handed out again, so that a new SYN does not
meet the old connection in Android's TIME_WAIT. A connection whose rewriting was forgotten before Android
handed it over now ends its flow in the log at once. A unit test plays both connections on the loopback, and
`scripts/verify-network.sh` connects the shell straight to the listener, found in `/proc/net/tcp`, and sees it
closed and counted. Both scripts pass in full with it on Android 11, 15 and 17.
The network screen, the same day, says of earlier days only what holds on the phone. It said always that they
open only while the phone is unlocked, which is false on a phone with no screen lock, and on one that
refused a key tied to the lock. Now it says that once the log's key pair exists, tied to the lock, on a
phone with a screen lock; on a phone with none, that they can be opened at any time and would open only
while it is unlocked with one; where the phone refused, that they can be opened at any time; before the key
pair exists, nothing; and with retention none, only that Datapavan keeps no record. The screen lock is read each
time the screen opens; adding one later also shuts records already kept, which verify-log.sh shows on
Android 11, 15 and 17. "Screen lock" is Android's own term in each language, from the Settings app of the
Android 17 emulator. The three new sentences were translated into seven languages, reviewed alone by two
models and settled by a third. `scripts/verify-log.sh` reads the screen: without a PIN it must not say "only
while the phone is unlocked", and with one it must.
The network part's memory, the same day. The 96 MB of W2 was the debug build with its screen: its code is not shrunk,
its Rust library not optimised, and it runs under the JIT. On the Android 15 emulator the debug build used
69 to 70 MB PSS, and the release build 23 MB, with its screen open and with the service alone (24 and 22 MB
on Android 17, 30 and 28 MB on Android 11); the emulator draws in software, so a phone adds its screen's
buffers while the screen is open. After 500 TCP connections through the release build, with 510 records in
the log, its native heap had not grown (8.7 MB before, 5.1 MB after). Measuring the release build found that
it did not work at all: R8 had renamed the three methods the Rust library calls back by name (to protect a
socket, to ask a flow's app, to hand the log its records), so no connection passed, no flow had its app, and
the log stayed empty. Every check until then ran the debug build, and none ran the release build.
`proguard-rules.pro` now keeps them, the build fails if the APK's code lacks any of them (verifyApkRelease),
and `scripts/verify-network-release.sh`, in CI, signs the release build with a key made for the run, turns
the tunnel on from the network screen, and checks traffic, each flow's app, the log and a memory budget of 48 MB; it
passes on Android 11, 15 and 17. Still to do: the release build's memory on the A40, with a real screen.

Before W6, 2026-11-10, after W3 and W4 were merged into `main`: each new UDP flow, so each lookup, was
opened inside the engine's packet loop, which waited for Android to name the flow's app and for the
protected socket, about 3 ms in the day and 11 ms in deep idle by the spike's numbers; meanwhile no packet
of any app moved. A new UDP flow is now opened in a task of its own, as TCP's are: its first datagrams wait
in its entry of the table, at most 32, and leave in the order the app sent them once the socket is there, so
the app is still known before the first one leaves, as the rules of W6 to W8 need. A test plays two flows
through a fake tunnel while Android takes 600 ms to name one: the other flow's answer comes back at once,
and the slow flow's two datagrams then leave in order. Before the change the same test failed, the answer of
the other flow coming only after the slow flow's. verify-network.sh, verify-log.sh and verify-network-release.sh
pass with it on Android 11, 15 and 17.
The same day: the engine forgot a TCP connection after 600 s without a packet, open or not, while its relay
lived on, so the next line from the server was dropped and the app's own was answered with a reset. Apps
keep push connections open with heartbeats many minutes apart, and RFC 5382 asks a NAT to keep an
established connection at least 2 h 4 min. Seen on the A40 on 2026-11-09: a line after 684 silent seconds
never arrived. Now a connection that Android's stack handed to the relay is forgotten only by the relay,
when the connection ends; the sweep keeps to those never handed over. Since Android's stack answers the
app's own keepalives inside the phone, the upstream socket has the kernel's keepalive on, so that a server
gone without a word still ends the connection (after about 2 h 11 min by Linux's defaults). The same run on
the Android 15 emulator after the change: the line after 690 silent seconds arrived, the app's own line
reached the server, and the server held nothing unacknowledged. Unit tests check that a relayed connection
outlives three hours of silence while one never relayed is forgotten.
Also before W6: `core/net/src/engine.rs`, 2,285 lines, is split by moves only into `engine.rs` (the public
types, `Engine`, `Config`, `Platform`, `Counters`, the packet loop and the tests) and five modules beside
it: `naming` (what names a flow), `logbook` (each flow's bytes, the segments and the logger), `tcp` and
`udp` (the two paths), and `upstream` (the engine's own connections, the one place W6 and W7 extend). A
line-by-line comparison of the code before and after finds only imports, visibility within the engine and
line wrapping changed.
The end-to-end check after a network switch failed on CI in four runs of five that day, and the reasons lay
in the check, not in the engine. CI's emulator has Wi-Fi as its default network and brought mobile data up
only once Wi-Fi was gone, at times not within 40 s, so Android had no network ("Active default network:
none") and nothing could pass, with the tunnel or without; the emulators on this computer had no Wi-Fi at all, so
their switch had changed nothing. And seven checks ran `flows | grep -qE` under `pipefail`: a `grep -q` that
found its line early stopped reading, the command before it failed on SIGPIPE, and a flow in the list looked
missing. `scripts/verify-network.sh` now keeps mobile data up beside Wi-Fi during the switch, as most phones
do, waits for Android to have another default network, prints Android's networks before and after, and reads
lists whole before searching them, again for a few seconds while Android names a flow's app. On this
computer's Android 15 emulator with Wi-Fi as its default, the switch now really happens, and the check
passes in full.

W6, on `watch-w6`, 2026-11-11, after the maintainer kept 0.2.0's whole scope (W5 to W9). First the DNS
spike above: the apps' shared cache is kept out of the way with answers whose time to live is 0. Then the
SOCKS5 client, `core/net/src/socks5.rs` (RFC 1928, with RFC 1929's password): `CONNECT` to an address or a
name, which the tool then resolves, and `UDP ASSOCIATE` with its datagrams; `BIND` has no command at all.
The client offers the password method only when it has credentials, so a tool that takes no password still
answers, and a password never shows in a `Debug` output. The parsers take any bytes and are fuzzed (target
`socks5`); `core/net/tests/socks5.rs` runs the client against a small proxy in the same process, whose
bytes are written by hand from the RFCs, for an address, a name, the password asked for, refused or not
offered, the proxy's failures, something that is not a proxy, and a UDP relay, announced or as 0.0.0.0.
How chained apps' lookups are answered is
[ADR 0038](decisions/0038-dns-of-chained-apps.md), accepted the same day: stand-in addresses from
198.18.0.0/15 for A questions, the name sent to the tool, no stand-in for AAAA, other record types through
the tool to Quad9 without blocking, ECH kept.

W6's routing by app, the same day, in the engine (`core/net/src/engine/chain.rs`, `lookups.rs`, `udp.rs`,
`tcp.rs`): `Engine::chain` turns a chain on with the tool's proxy, its password, its UID and the chained
apps (or every app but the tool), and off. While it is on, a flow's route waits for Android to name its app,
so that a chained app's connection never starts directly. Chained apps' TCP goes through `CONNECT`, their
UDP through a `UDP ASSOCIATE` whose connection stays open for the flow, by the name behind a stand-in
(`core/net/src/standins.rs`) or by address; a tool without UDP sends their UDP nowhere. Their lookups are
answered by the engine (`core/net/src/answers.rs`): a stand-in for A, no data for AAAA, the name for a reverse
lookup of a stand-in, and any other question from Quad9 through the tool, rebuilt without address hints.
The tool's own traffic and the other apps' go directly; while the chain sends any app, a flow whose app
Android cannot name goes nowhere, since it could be either, but for an Android 10 that is no longer asked, where
it goes through the tool ([ADR 0066](decisions/0066-android-10s-lost-descriptors.md)). A stopped tool gets the app an ICMP error, and nothing leaves directly. Chained
flows reach the log with their app and bytes but no destination, unless the user asks for them. Every
answer has a time to live of 0 while a chain is on, and direct apps' repeated lookups are answered from
the engine's own cache (`core/net/src/dnscache.rs`), so the network's resolver is asked no more often than
before. `core/net/tests/chain.rs` runs the whole engine on a pair of datagram sockets with an in-process
proxy for UDP and lookups; TCP through the tool needs Android's stack and is checked on the emulator
(W6's CI test, below).

W6's side in the network part, the same day (`android/network/.../chain/`, `ui/ChainSection.kt`). The build copies the
table of tools into the network part's assets, and Advanced declares the one launcher `<queries>` entry of ADR 0034.
The network part looks for the installed tools of the table that have a proxy mode, greets only their known SOCKS5
ports (also shifted by the Android user's number), and asks Android who owns each answering port; a port another app
holds is not the tool's. The network screen says which tool it found and on which port, or that none is installed, or
that the tools installed have their proxy off; it has the switch that sends every app, or the apps the user picks,
through the tool; a user name and a password Datapavan made for the tool's proxy, kept encrypted under a Keystore key
and copied as sensitive, so that other apps on the phone cannot use the proxy; notes when the tool carries no UDP or
strict Private DNS sends lookups past the tunnel's resolver; and the switch for chained destinations in the log, off
by default. With the chain on and the tool silent, it says the apps wait and nothing of theirs goes out directly. The
service hands the chain to the engine before any traffic, from the proxy where the tool last answered, then looks
again in the background. The 18 strings are in eight languages, with Android's own terms from the Settings app,
reviewed under ADR 0030's process. Checked by hand on the Android 15 emulator with `scripts/network-lab/socks5.py` on
this computer standing in for the tool: TCP by address and by stand-in name, UDP through the relay, and a stopped
proxy.

W6's check in CI, the same day: `scripts/verify-chain.sh` with a test tool on the phone (`scripts/test-tool`,
a SOCKS5 proxy with a password on the loopback, in a foreground service), which debug builds of the network
part know from `src/debug/assets/tools-test.tsv`. Advanced must find it by itself, with Android naming it as the port's
owner and the password it wants; with adb's shell chained through it, TCP reaches the test server by address
and by a name only the tool resolves, through a stand-in, UDP goes through its relay, the tool's own
connections go directly under its own UID, and a wrong password is refused. Then the tool stops: the shell's
TCP and UDP fail, and a sentinel on the computer, outside Android, sees none of them, while it does see a
control connection from Advanced's own UID, which goes directly. The emulator's own capture (`network capture`
in its console) was the first idea, but it does not see what goes over the emulator's Wi-Fi. Passes on the
emulators with Android 11, 15 and 17. Two faults the test found: Android's loopback address of choice is
`::1`, so a tool listening "on the loopback" in Java may not be on 127.0.0.1 where the table says; and a
proxy that refuses the network part's greeting closes the connection before Android can name its owner, so the owner is
now asked as soon as the connection is made.

W6's real tools, the same day, on the emulator with Android 15 ([notes](spikes/2026-11-real-tools.md)): v2rayNG
2.3.15, NekoBox 1.4.2 and Orbot 17.9.7, each from its developer's release and signed with the key in
`data/app-signers`, in proxy mode. Advanced found each by itself, with Android naming it as the owner of its port,
and the chain was turned on from the network screen with no port typed; TCP went through each, UDP through v2rayNG and
NekoBox and nowhere with Orbot, which carries none; a lookup through Orbot got a stand-in and Tor resolved the name.
The log kept the chained flows without destination. Found on the way: v2rayNG's sniffing and its direct route for
private addresses, and NekoBox dropping an answer after the app's half-close. Hiddify 5.5.5 did not start its
core on the emulator, before Advanced was involved. On the A40 (Android 11), with only the test apps inside the
tunnel, Advanced found the test tool, Orbot, v2rayNG and NekoBox, each with its owner confirmed, and the shell
reached Android's own check address through each by a stand-in name, and Quad9 over UDP through v2rayNG and
NekoBox. NekoBox's own lookups went to Alibaba's public DNS over HTTPS, shown under its UID. ADR 0038's lab, the same day
([notes](spikes/2026-11-chain-lab.md)): a stand-in answers in about 10 ms; other questions through the tool take about 10 ms after the first, from
the cache the ADR promises for the tool's route (half a second each without it), and a new name costs about 60 to
90 ms, since the engine keeps a connection to each resolver open through the tool.
Questions share it without waiting for earlier answers, each under an ID of the connection's own, and each
answer is matched by ID and by the question it repeats (RFC 7766). It closes after 10 s with no question, when
the resolver or the tool ends it, or when the chain changes. So the resolver can tie together chained apps'
questions within those seconds, as it already could by the tool's exit address. Also in the lab:
strict Private DNS sends chained apps' lookups to the provider directly, encrypted, while their traffic still goes
through the tool; Chrome loaded a page with resources from other hosts through the tool with no Local Network
Access prompt; the HTTPS record a chained app gets keeps its ECH key. On the emulators with Android 11 and 17,
v2rayNG, NekoBox and Orbot were each found and chained as on the A40. On Android 17, v2rayNG asked for
`ACCESS_LOCAL_NETWORK`; it was refused, and the chain still worked, since a proxy on loopback does not need it.
Android named no owner of NekoBox's port once, at the first search after the tunnel started, and named NekoBox at
every later search. Hiddify 5.5.5 was found and chained on Android 17, also with its password, which takes the user
`hiddify`, and on the A40. On the x86_64 emulators with Android 11 and 15, the emulator itself stopped at Hiddify's
first connection. So each of the four tools has been found and chained without a port typed, on the A40 and on an
emulator. Still to come: ECH in a browser that offers it, and the ten apps of W3. W6's "done when", clause
by clause: [acceptance](spikes/2026-11-w6-acceptance.md). W6 was accepted by the maintainer on 2026-11-11 and
merged into `main`.

Gate 2 of 0.2.0, the review's findings 18 to 21 (D25), began on 2026-11-12 with the small parts:
- **Counters, appended after the nineteen before them:**
  - IP fragments, now counted apart from the other skipped packets;
  - hellos read on flows a DNS answer had named, and of those, how many named another server. A day on the phone
    tells how much finding 20 matters.
- **The lock:** `nativeStop` and `nativeStart` take the engine out of its lock before joining its thread.
- **Protect:** `protect()` hands Kotlin an owned duplicate of the socket's descriptor, so a caller that times out
  cannot leave a number the kernel gives to another socket.

The engine's limits moved into `Config` (`Limits`), so tests can drive time in seconds. ADR 0044 was accepted the
same day.

The engine's network lab, the same day (`core/net/tests/netlab.rs`, `scripts/netlab-enter.py`). Each test re-runs
itself inside an unprivileged user and network namespace, where a real tun0 holds the tunnel's common addresses.
Test apps bind the tunnel's address and a routing rule sends them into tun0, while the engine's own sockets take
the ordinary routes, as protected sockets do. So Linux's own TCP stack terminates connections at the engine's
listener as Android's does, in an ordinary `cargo test`, without an emulator. The first tests:
- TCP and UDP pass;
- a stranger at the listener is turned away and counted (finding 15);
- a relayed connection silent past the sweep's limit still gets its late answer (finding 16).

`scripts/check.sh rust` runs them, and fails with the reason where no namespace can be made. `NETLAB=skip` says
plainly that they did not run. CI lifts Ubuntu's AppArmor restriction on such namespaces for its runner.

Resets, the same day (finding 21). A relayed connection whose one direction fails, as when the server or the app
resets it, ends both sides with a reset, and is counted, so that the app can tell a cut-off answer from a
finished one. A clean close still closes with a FIN, direction by direction. Three lab tests
cover it: the server's reset, the app's reset, and a clean close.

The waiting cap, the same day (finding 18, first step). At most so many TCP connections wait for their servers at
once, for every app together: an eighth of what the process may open after a reserve for the network part, at most
4,096 (112 for a process limited to 1,024 files). A SYN beyond the cap is dropped, as by a full queue, and counted.
Its port is freed at once, as is the port of a connection that failed, since neither reached Android's stack. A lab
test sends six connections to a server that never answers, with a cap of four: two are dropped while four wait, all
fail, and another app's connection then opens at once.

The mapping, the same day (findings 18 and 19), built by a fresh agent from a written brief and reviewed before it
was committed.
- **The direct path:** an app's UDP socket now leaves through one protected, unconnected socket, whatever the
  destination. Each destination is a peer with its own flow, name, bytes and QUIC reading. Answers come in only
  from addresses the app sent to; another port of such an address becomes a peer of its own.
- **Lifetime:** a mapping ends after two minutes with no datagram either way.
- **ICMP errors:** they come back through `IP_RECVERR`, read with nix's safe functions.
- **Lookups:** a lookup to the tunnel's DNS address ends with its last answer.
- **Memory:** one 64 KiB buffer per engine thread replaces one per flow.
- **Found on the way:** tokio wakes a reader only for readable data, not for an error. So the connected sockets'
  "port unreachable" fired only when a later datagram came. Both kinds of socket now also wake on errors.
- **Tests:** six lab tests cover it:
  - a STUN-like check that two servers see the same port;
  - the filter;
  - ICMP "refused";
  - a 4,000-byte answer;
  - a lookup that ends;
  - a mapping kept open by sending alone.

  Each was made to fail by breaking the code it guards.

The chain's mappings, 2026-11-13 (finding 19, ADR 0044 decision 2), built by a fresh agent from a written brief.
A chained app's UDP socket sends to every destination over one `UDP ASSOCIATE`, each datagram with a header
naming its destination. Each answer goes to the destination its header names, with the direct path's filter, not
as if from the flow's destination whatever the tool's relay sent. A stand-in is bound to the first answer from the
port the app asked. A mapping also ends when the chain is set again and sends its app another way. An independent
review the same day found five faults, fixed
before the merge: a second name at a bound address answered as the first; any sender on the port could take a
waiting stand-in; forged headers could grow a mapping without end; a datagram sent just as the chain took its app
could leave directly; and a relay elsewhere than on the phone was used. A second review found five more, also
fixed: one name asked on two ports got no answer on the second; a newly chained app's lookups could still reach the
network's resolver; a port Android handed to a chained app could leave the old app's direct way, and an unnamed
app's way was guessed; a flow that came in from a port 53 could teach the engine names; and a relay at the phone's own
Wi-Fi address was refused. A third found the lookups to the tunnel's DNS address still kept a port's old app,
directly or through the chain, and a reused port was logged under its old app without a chain; Android is now asked
again for both, with or without a chain, and an app it cannot name is never guessed. A fourth found that a flow
that came in by name could be taken as a stand-in, that one unanswered name could cut a bound one for minutes,
that a pause cost one question to Android for each destination, and that a repeated answer could end a flow of
lookups early; each is fixed. A fifth found that a datagram to a new destination, or a lookup, could take the
answer to a question about its socket asked before it came, which could name the port's previous app; only a
destination the socket already knows shares a question now. It also found that a reply to a flow shown as a
stand-in went to the tool by address, not by the stand-in's name, and that a stand-in answered by name kept its
queries; both are fixed, and the tests it found racy or too lenient now fail when what they guard changes. A
sixth found that datagrams held behind another, or joining a question, could take an answer asked well before
they came, and that a slow answer widened the window by its own latency; an answer now holds only for what came
less than `udp_reask` after it was asked. It also found that a lookup's answer naming a new app left the old
app's mapping in place, that a port that came in counted as a destination the app knew, that an app answering
every sender lifted the cap of 64, and that a live stand-in whose name left the map became unreachable at its
next pause; each is fixed. A seventh found that an answer naming the new app was forgotten when no way of the
socket was open yet, so that a way opened afterwards on the old app's older answer; the table now keeps the
newest answer about each socket, for as long as it has a way, and opens no way on an older one that names
another app. It also found that each answer scanned the whole table, that the windows were tested from one
side only, and that a live stand-in's way could pass to another app; each is fixed. An eighth found that the
seventh's fix sent an old app's datagrams under the new app's answer, since it took an answer to hold for what
came before its question; a chained app's datagrams could so leave directly. The decision whose a datagram is
now lives in one function every path asks: answers less than `udp_reask` from a datagram that disagree drop it,
and a model drives that rule through 10,000 random schedules of handovers. It also found that an answer still
looked at every flow of lookups of its socket, a lookup flow's window that no test pinned, and a destination
that took on another app's tool failure; each is fixed. A ninth found that only the first datagram waiting for a
way asked Android, so that a retry behind a slow handshake was dropped as ambiguous: each datagram now asks as it
comes and keeps whose it was taken for, and drops are counted as ambiguous or late apart. It also found that what
only comes in to a mapping kept the old app's way without asking, that the model checked no liveness and left
out the chain, failing ways and the record's end, and that a peer's way was looked up before the cap of 64;
each is fixed, and the stream's window and the cost of lookups are stated. A tenth found nothing critical or
major: a waiting datagram taken for one app as it came could leave under another that an answer near it named,
where the rule's own principle says a handover fell near it; it is now dropped as ambiguous. Four paths it found
untested and two window edges are now pinned, and the model also walks every schedule within small bounds. An
eleventh, of that fix only, found no fault in safety, and one in the counter's words, now corrected. How it is
built: [ADR 0044](decisions/0044-udp-mapping-and-budgets.md), "How it is built".

Shares for each app, 2026-11-14 (finding 18, ADR 0044 decision 3), built by a fresh agent from a written brief.
Each app may now hold a quarter of what the engine allows, at least 32 connections waiting for their servers and 64
UDP ways, and the apps Android cannot name share one share: one app that sends to tens of thousands of ports, or to
addresses that never answer, uses up its own share, and four must do so before any other app is touched, or fewer
where a floor lifts a share above a quarter of its cap, as at a limit of 1,024 files, and for TCP two and a half
there, where Android answers late and connections already on their way lift an app up to twice its share. A UDP way
holds its place for as long as it holds a socket: a mapping until it ends, a lookup to the tunnel's DNS address
until its answer. At the cap or an app's share, a mapping ends to make room: an answered lookup first, as an app's
own resolver leaves one behind each query; then the app's own least recently active mapping quiet for five seconds;
then any app's. A mapping with traffic in the last five seconds never ends so, and a call is never cut; if none may
end, the new way's datagrams are dropped, as by a full queue. Each refusal and each mapping ended is counted, with
no destination. Whose a datagram is stays decided by the one rule: a way refused fails at once, and a mapping ended
to make room asks Android again at its app's next datagram; the model drives both. An independent review found no
fault in UDP and one in TCP: a connection dropped for its app's share once its SYN had left the phone was never
logged. Android is now asked first wherever the share could refuse a connection, and one begun beside Android is
never dropped. How it is built: [ADR 0044](decisions/0044-udp-mapping-and-budgets.md), "How it is built".

Ping, 2026-11-15 (finding 21b, ADR 0044 decision 5), built by a fresh agent from a written brief. An app's ping now
passes the tunnel through a ping socket of the network part's own, at most 32, each ending after ten idle seconds,
when the network moves or when a chain comes on; the reply comes back with the app's own id. While any app is chained,
every ping is refused at once with "administratively prohibited", since Android cannot say whose a ping is. Where
Android gives the network part no ping socket, echo is dropped and counted. An independent review found no fault in
safety and two majors, fixed: requests that waited for a new socket could leave after a chain came on, and the claims
that matter most had no test; a narrow review of the fixes found none left. On the Android 15 emulator the shell's
ping passed through the network part's own socket and its replies came back. How it is built: [ADR
0044](decisions/0044-udp-mapping-and-budgets.md), "How it is built".

Fragments and the MTU, 2026-11-15 (finding 21b, ADR 0044, the proposal for decision 5), built by a fresh agent from a written brief.
The engine puts the apps' IPv4 and IPv6 fragments together again, within bounds of 64 datagrams, 1 MiB and five
seconds that every app shares, where the datagram heard from longest ago gives way; it drops a datagram whose
fragments overlap, and its later ones, or whose first fragment lacks its header. The network part reads the first hop's
MTU from the phone's kernel, through a socket bound to the network beneath, and takes the smaller of IPv4's and IPv6's
within 1,280 and 1,500. Each app's own kernel then meets that hop as without Advanced, fragmenting a datagram or refusing
it by its socket's setting; Android gives a tunnel one MTU, so where IPv4's and IPv6's hops differ, the wider version
meets the narrower MTU. Since 2026-12-22 (ADR 0044's amendment of that day) the tunnel starts with that value or the
narrowest met in its latest two runs, and is never set up again for another. **A tunnel set up again has a moment in which
apps inside go out directly,** which this document denied: it is established while the old engine still runs, and Android
hands over with a gap all the same, 57 to 309 ms where the list of apps left out changes and up to 94 ms where it stays
(BH4's run 51009439922, on Android 10 to 13, 15 and 16). An app sent through a tool or a WireGuard configuration then
connects from the phone's own address. "Block connections without VPN" stops the apps' TCP and UDP in it, at the price of
no network for that moment and none at all for the apps left out. It is no complete guard: Mullvad reported in 2024 that
lookups can leave outside a VPN that is set up again with that switch on ([its
post](https://mullvad.net/en/blog/dns-traffic-can-leak-outside-the-vpn-tunnel-on-android)), and AOSP's netd marks its
resolver's sockets as ones a VPN's rules do not hold. So the tunnel is set up again only for another list of apps left out, all changes at once and at a quiet moment, for a network that uses its
addresses, whose common set then comes back at the next start alone (ADR 0041's amendment of that day), at the end of
a hold, and below Android 17 twice around an update of Advanced, whose routes are then in halves for some minutes (ADR 0034's amendment
of that day). Each can cut apps' open connections as well, so the ones that can wait do so for a moment in which no app moves
anything (ADRs 0034 and 0041, amended on 2026-12-23). Where such an update left Android's filter on Advanced all the same, which cuts
every app off, a test on the phone itself, by datagrams that never leave it, says so, and one notification asks for a restart
(ADR 0034, amended that day). And the old engine hands the new one its chain, resolver, stand-ins, names and
counters before the new one reads a packet, so that a chained app's traffic goes its way again from the new tunnel's first
packet. What routers beyond it answer, "fragmentation needed" or "packet
too big", reaches the app with their MTU. The engine does not answer "too large" itself: an independent review found
that it would cost a connected default socket a datagram, and an IPv6 socket set to ignore path MTU every one. On the
Android 15 emulator the tunnel's MTU and a ping larger than it passed, before two later rounds of review brought the
make-before-break setup with the chain carried over among it; phones in unit 11b. How it is built: [ADR
0044](decisions/0044-udp-mapping-and-budgets.md), "How it is built".

The tunnel set up again keeps the flows, 2026-11-16 (unit 12b, ADR 0044), built by a fresh agent from a written brief.
Since 2026-12-22 no MTU sets the tunnel up again: what takes this way is the setup of the routes around an update of Advanced (ADR 0034),
and the debug builds' check.
When the network part sets its tunnel up again for a new MTU, Android keeps the VPN network, and the network part
hands the new tunnel to the running engine, which goes on with it and keeps everything: every app's TCP connections
and UDP mappings, the ping sockets, the chain, names, stand-ins and counters. The engine first handles what was still
queued on the old tunnel, then closes it, and what it writes in the moment between Android's reset of the old
interface and the swap waits up to 200 ms for the new tunnel rather than being lost. Android keeps the network only
when the apps it is handed are the same ordered list as before, so the network part hands them in sorted order. When
they differ, as when the apps left out change, Android brings up a new network, whose connections the old network's
marks would leave routing nowhere, and when the addresses differ, for a network that clashes with them (ADR 0041), the
apps' connections are bound to the old ones: in both cases, and when a swap fails, a new engine starts, which goes on
with the old one's chain, names and counters while the connections start anew. An independent review found that case,
and the emulator showed it. At its first start the network part sets the chain before the tunnel and the engine, so
that a chained app's first packet goes through the tool. In the network lab, a second tun device and Android's
in-place update played with `ip` show a TCP connection, IPv4 and IPv6, a mapping's port and peers, a ping's socket and
a chained app's way through the tool going on across the swap, and a model of Android's network marks shows why a new
network takes a new engine; on the Android 15 emulator, a connection kept open passed a setup with nothing changed,
and the whole network check passed. How it is built: [ADR 0044](decisions/0044-udp-mapping-and-budgets.md), "How it is
built".

When netd destroys the sockets on the tunnel's address, 2026-11-16 (unit 12b, ADR 0044). On the Android 15 emulator,
after the tunnel had been set up again with the same addresses seven times, Android's netd destroyed every TCP socket
on the tunnel's address, as it does for an address it believes was removed: its bookkeeping of which interfaces hold
the address raced the in-place update. It was the engine that took the address away, by closing the old tunnel at once:
since 2026-12-23 it does so a second later (ADR 0044, "What netd does"). The connections through the tunnel ended with them,
and so did the engine's listener, whose accept loop ended at its first error: every connection after was refused. The
loop never ends: a listener that no longer listens is bound anew on a new port, which the engine then rewrites new
connections to; one that still listens accepts again, at once after an error of one connection, and after a pause of
10 ms to a second after a moment without descriptors or memory. Any app may bind a port no listener holds, so only the
connections the relay already holds go on through an old listener's port: one not yet handed over is reset rather than
rewritten there again, and while no listener can be bound a new connection is refused (the review's second round). An
upstream connection whose connection Android's stack reset before the listener handed it over is reset too, rather
than held for ten minutes. In the network lab, `ss -K` destroys the sockets as netd does, IPv4 and IPv6, another app
takes the old port the moment the listener stops, and a test runs the engine out of descriptors; `verify-network.sh`
tells a destroy by netd, from Android's log, from a stall, requires a new connection to pass either way, and a destroy
to come with the running engine having taken the tunnel. On the Android 15 emulator, in 40 swaps, netd destroyed the
sockets in 11, and a new connection passed after each. How it is built: [ADR
0044](decisions/0044-udp-mapping-and-budgets.md), "How it is built".

Traceroute through Advanced, 2026-11-16 (unit 11b, ADR 0044 decision 5), built by a fresh agent from a written brief.
Advanced is not a hop: an app's ping, and its UDP datagram on the direct path, leave with the app's own time to
live or hop limit, what comes back reaches the app with the one it arrived with, and the errors the path sends, a
router's "time exceeded" and "destination unreachable" with its code among them, reach the app from the router or
host that sent them. So `ping -t` and a traceroute through Advanced see the path, not the destination at every
hop, and a ping that meets an error does not wait for its timeout. A ping's error quotes the app's own request, by
which its kernel and `ping` match it. At most one error passes for each request or datagram the app sent, so that one
forged for a destination never sent to is dropped and counted; an error the phone's own kernel sends from its address
still comes as if from the destination, which the app's kernel takes. Echo's bytes are in the engine's byte
counters. In the network lab, a router's errors are injected from an address the namespace does not hold, and the
hop limits read on both sides, IPv4 and IPv6; the emulator check pings with a time to live of 1 and reports a network
that sends no such error. On the Galaxy A40 the first router's "time exceeded" reached the shell as without Advanced,
and an independent review's lab with a real router showed `ping -t` and Linux traceroute in its three modes, IPv4 and
IPv6, matching what they show without Advanced. Its second and third rounds: one-shot pings, which Android's traceroute
apps run for each probe, now make room at the cap of 32 ping sockets, by ending first a socket whose requests have
all been answered and that has stopped, then one that has waited two seconds for an answer that has not come, so that
a ping that runs keeps its socket; a UDP datagram that finds its socket's buffer, or the network's queue, full is
dropped rather than holding the event loop, which an ICMP error had turned into a spin, or being told as unreachable;
an error quotes the app's packet as it sent it; and the emulator check fails on a phone whose TTL-1 ping gets a
reply. How it is built: [ADR 0044](decisions/0044-udp-mapping-and-budgets.md), "How it is built".

A stand-in's answers told apart by the protocol's own identifier, 2026-11-17 (unit 9b, ADR 0044 decision 2), built
by a fresh agent from a written brief, before Advanced's first release as the maintainer decided on 2026-11-13. The
tool's relay answers a stand-in from the address it reached, which the app never saw, so unit 9 could tell its
answers only by the port: on ports other than 53, whoever reached the relay first took a waiting stand-in, two
stand-ins asked at once on one port got no answer, and a second name cut a bound one's answers for five seconds.
The engine reads what the app's own datagram asked the answer to carry, by a strict parse: a STUN request's
transaction ID, a QUIC Initial's connection IDs and the keys that derive from them, a DNS query's ID and question on
any port whose answers repeat it (not the NetBIOS name service on 137, nor Multicast DNS from port 5353 to 5353, whose
responses hold no question), an NTP request's timestamp on port 123. A stand-in that sent one is bound only by an answer that carries
it, several on one port each take their own, and the bound one's address goes on answering the first name while the
second waits. For QUIC, the server's first answer is opened with the keys of the app's connection ID, its AES-GCM
tag checked, which rules out a chance match, not a sender who saw the app's packet: by RustCrypto's aes-gcm, its
keys derived by RustCrypto's hkdf. A stand-in that sends nothing of the kind, beside another waiting on its port, leaves by a
`UDP ASSOCIATE` of its own, at most 8 for each app and 32 for the engine, each a place in its app's share;
beyond them the stand-in waits beside the other and what could be either's is dropped and counted. Where two names
reach one address and port, each STUN response, QUIC packet to a client's own connection ID of 4 bytes or more, DNS
answer or NTP reply reaches its own name, and what carries none goes to the first, as before. An association of its
own separates stand-ins from each other, not from a stranger who learns the relay's port, which no relay read
filters; for a protocol with no identifier that risk stays as unit 9 states it. Four counters are appended. The
emulator check now sends STUN requests to two names on one port at once through the test tool and requires both
answers; it passed on Android 15's emulator after each round from the second to the fifth. Two independent reviews and the emulator's first run found more, all fixed in a first
round: a stand-in's datagrams left by the mapping's association after Android was asked again; a relay that labels
every answer from its first destination's address with that name gave another stand-in's answers to it, so
identifiers now outrank the label; identical identifiers of two stand-ins left both unanswered and now get an
association of their own; the tool closing an idle association ended a live one beside it; QUIC answers cost tens of
milliseconds under the engine's lock and now cost microseconds; compatible version negotiation was not understood;
the fuzz target's missing seeds kept seven targets from
CI's fuzzing; and the emulator step passed without reaching the new code, which it now must. Two fresh reviews of
that round found more, fixed in a second: a server known by its address, or a resolver already answered, sent the
same NTP timestamp or DNS query as a new name could have its answer moved to that name, so every peer through the
tool now keeps the fingerprints of the last 64 identifiers the app sent it (in the order last sent), and an identifier two peers were sent
moves no answer from where either answers; a name bound beside another's label now gets what comes under it once
the other ends (a hint resolved among the live peers, so that the label is the other's again when the app asks it
again); an association of a stand-in's own no longer needs the
mapping's reopened after a pause, outlives its
stand-in while a flow that came in through it lives, and fails nothing that became a peer meanwhile; the packets an
answer may open are shared among the stand-ins round by round, so that a newer one is not starved; a QUIC Retry in
another version than the app's, and what a client discards or treats as a connection error (reserved bits set, no
frame, a server's Initial with a token, a Retry without one or from the client's own ID, a Version Negotiation listing
the client's version), binds nothing, an Initial or a Retry being opened whatever the client's
source ID; the hello's reader
reads no further than 16 packets of a datagram; the fuzz target asserts what must not carry; two network lab
tests that misread Linux's ping table when other tests ran beside them were made to read it as the kernel lists
it; and the emulator step sends its STUN
requests again
as clients do and tells an engine started afresh from a result. A fourth round reads a name a
relay puts on an answer as what it is, the address that name
resolved to at the answer's port, by the rules an address is read by, so that a name's answers stay with the stand-in
bound beside it on that port while the name's own peer is gone, and go back to that peer when the app asks it again;
it also keeps the hello's reader to one key set for each QUIC version, and fuzzes
what every datagram through the tool is now read with. A fifth round found no major fault in that reading: it finds
the one peer an identifier was sent without a walk of every peer, holds a label its own stand-in holds under the same
five-second contest as an address, spares what the holder itself was sent, gives each app a quarter of the tool's
relays of a stand-in's own, reads a STUN message larger than 1,500 bytes (its attributes walked over 1,500), and
keeps the hello's reader's keys off every peer that sends no QUIC. A sixth and last round, again with no major fault,
spares in the contest a holder's QUIC answers by its client's source ID, which they carry in the clear, ends many
stand-ins' records without a walk for each, keeps a model check of the fingerprint index as a test, and gathers the
accepted limits into one list. How it is built: [ADR
0044](decisions/0044-udp-mapping-and-budgets.md), "How it is built".

W5, part 1, on `watch-w5a`, 2026-11-18, before anything reads the log: the two fixes an independent review of
2026-11-09 asked for first (findings 4 and 20). The log's quarter hours followed a timer that stands still while the
phone sleeps, so a connection open across a night became one segment from the evening, filed under its day. The
engine reads the wall clock, through a clock it is handed and tests move, before it counts any byte or lookup,
opens a flow or ends one, and first cuts every open segment at the quarter hours passed, either way: no byte is in
another quarter hour, and no record spans a change of the local date, since in every zone every such change has
fallen on a quarter hour of UTC since 2011, by the zone's offsets and by the instants it changes them alike; the
end-to-end test's flush is made on the engine's thread, so no race is left. A first fix round, after two
independent reviews the same day, made a scoped ECH public name from an app's own resolver hide names in that app's
flows, set a DNS name beside the connection's own only while the answer is held in real time, let the mark of an
app's own DNS follow the flow's name, and cut before a flow's outcome or name changes. A second, after two fresh
reviews, gave each scope of names a table of its own, so that an app's own resolver pushes out only its names;
carried the hold of the answer that named a flow from its start to its hello; made the test of the flush asked from
another thread deterministic; let the debug flush wait for nothing when no logger runs; and read the coarse wall
clock, measured at a third of the fine one's cost. A third let a flush asked as the engine stops go only after its
last records, bounded the apps' own tables of names, and made the emulator checks find the ports of this computer
their test servers take free before they start (`scripts/host-ports.sh`), after a program on 127.0.0.1:8791 made
verify-network.sh's "refused" step fail as if Advanced were at fault. A fourth made the test server hold every one of
those ports from before the check starts to its end, the refused one bound but not listening, so that no other
program can take one in between; stopped a phone's check rather than move it to ports the computer's firewall was
not opened for; and gave the memory of the names' tables with names at their longest. The caches of
DNS answers kept while a chain is on run on the time since the phone started, sleep included, and ADR 0044 lists
every clock the engine reads, with what a sleep or a jump of the clock does to each. A flow is named by the
server name its connection sent, before the DNS answer, whose name stays beside it where the two differ; the log's
records are version 2, with that name and whether a flow came in, and the network part's Kotlin side reads them from
a fixture the engine writes, so that the two cannot drift apart. ADR 0037, 0036, 0044 and 0046 state what it
builds for each. The emulator's checks run after the review.

W5, part 2, on `watch-w5b`, 2026-11-18: the data the view "Now" and each app's history read (ADR 0046, decision 1 and
decision 2 (d)). The engine holds each flow's bytes second by second, a mark at the first count of each second, until
the network part's Kotlin side tells it the apps' states from Android's usage events: in use while an activity of the
app, or of a package sharing its UID, is resumed or visible, or the user interacted with it, and for 30 seconds after;
with its notification while a foreground service runs; in the background otherwise; or no state, with why, without
usage access or before the first unlock. Each second is placed in its app's state, a flow's log segment is cut where
the state changes, back in time for as long as the seconds are held (120 for each flow), and the log's records carry
the state (format version 3). The live counters keep each app's bytes by state over the last 10 minutes, the last hour
and since the screen came on, and the destinations it reached, a chained app's only when the user logs them, in memory
and bounded; one JNI call hands them to the screens as a versioned snapshot. The tracker reads incrementally, when a
flow opens or bytes wait, at most every 5 seconds with the screen on and once a minute with it off, an ask that comes
sooner waiting for its turn; once when the screen turns off; and at once when the screen comes on, the clock is set,
and the network part starts and stops, so such a reading can come within 5 seconds of the one before. No alarm wakes
the phone. A count costs no more than before within a second; the emulator's `network` shard checks an app's
background bytes within 5 % of what it sent, the app on screen in use, a foreground service with its notification, a
chained app's destinations kept out, and no state without usage access. How it is built: ADR 0046, "How it is built";
ADR 0037 and 0044 state what it changes for each.

W5, part 2, fix round 1, 2026-11-18, after two reviews: turning "Log where these apps connect" off drops the chained
apps' destinations from "Now" at once; each app has a share of the seconds and segments that wait for their states,
so that one app's flood never pushes another's out; segments are cut where the timeline's state changed; "Now" keeps
every byte counted after a placing in its second or after a clock set back (a set back still forgets the minutes
later than the new clock's, with their bytes), and looks organisations up out of the engine's locks; a second
instance of one screen, or Back to the first, keeps its app in use; before the first unlock the tracker says so
rather than "in the background"; a reading that leaves seconds waiting asks for the next. Datapavan Advanced's own
texts say that it reads which app was on screen and when (ADR 0022 and ADR 0046). A model test checks every byte's
state against a true timeline in `cargo test`.

W5, part 2, fix round 2, 2026-11-18, after two more reviews: past its share an app gives up only its oldest
seconds, so a busy app with the screen off keeps most of its states; a lone burst asks for a reading; a direct
connection from before a chain is not marked through the tool; a segment quiet after a change ends with a part in
its end's state; an app that dies after a pause and resume of its screen is no longer kept in use; a first reading
reads back to the phone's start, so a foreground service started earlier is seen; a clock set back keeps the grace
of an app just left. Datapavan Advanced's "Is this copy genuine?" page and About say what ADR 0045 decision 4 sets
for it. The model test now checks where segments are cut, in tenths of a second, with a reading without access.

W5, part 3, on `watch-w5c`, 2026-11-19: the screens on that data (ADR 0046, decisions 2 (d), 3 and 5). "Now"
shows one row per app that used the network in the last 10 minutes, the last hour or since the screen came on,
named from its UID with every package that shares it, its state now, its bytes sent and received in each state,
why bytes have no state, and its destinations as W3 names them, with the DNS name beside the connection's own and
trackers marked from the εxodus network signatures; apps in the background first, rows that keep their place while
the view is open, and at the end what the view cannot see. A tap opens the app's history from the log, a day at a
time, with each lock state said plainly. The audit's page of an app opens "Now" for that app in Advanced. The engine
adds the window while the screen was off, which W9's summary reads, bytes in no state by why for each app, and a call
that clears the live view's memory for ADR 0047's profile; the snapshot and the readings are version 2. The data
pack's code is in `android/shared`, so that the network part reads the table of trackers from the pack the audit verifies.
The activity check, reading "Now" from the screen too, passed on the emulators of Android 10, 11, 15 and 17, and the
`network` shard whole on Android 15; the new screens passed the accessibility check in English and both pseudo-locales,
and wait for their translations. How it is built: ADR 0046, "How it is built".

W5, part 3, fix round, 2026-11-19, after two reviews and the maintainer's decisions of that day: an app's group in
"Now" is decided by the bytes it sent in each state, above a floor the lab run sets (0 until then), and apps that only
received come last; a destination whose tracker belongs to the app's own company group (ADR 0020) is told as the same
company, not as a tracker, and several trackers of one company that one broad signature names make one mark; the
user's tool shows its servers, in "Now", the history and the log, only while "Log where these apps connect" is on.
"Now" keeps its window, order and scroll across an app's history and a rotation; a chained app's history says where it
connected was not logged, not "0.0.0.0"; on some phones the feed left of the home screen may count in the background,
measured in use on one launcher ([spike](spikes/2026-11-feed-left-of-home.md)). The engine keeps counting after a
clear and a clock set back, and the model test now covers the screen, a clear and runs past the hour. The network part
reads the data pack without ever deleting it. A release of an edition is refused while one of its modules has strings
waiting for their translations.

W7, part 1, on `watch-w7a`, 2026-11-19: WireGuard in the engine and its JNI bridge (ADR 0035, "How it is
built"). GotaTun 0.10.3 with `aws-lc-rs` sits behind a trait of its own in `core/net/src/wireguard/core.rs`; the
licences it brings are in `core/deny.toml` and `NOTICE`, the texts of every native crate in `licences/` and in
every APK, and the network part's library is 1.60 MiB on arm64, within the 2 MB gate. A `wg-quick` parser, fuzzed, takes one interface and one peer with a DNS server the tunnel reaches and
refuses anything else with a reason the screens can show, its keys zeroed on drop and never shown. Several
configurations run at once, each app routed directly, through the tool or through one of them, decided where W6
decides; flows of no app and every echo take the first set while any app goes through one. A chosen app's own
packets go into the session with the configuration's address, checksums updated incrementally, and back only
from inside `AllowedIPs` on a flow an app started; ICMP errors are swapped, lookups go to the configuration's
DNS server with a time to live of 0, IPv6 without an IPv6 address and destinations outside `AllowedIPs` are
refused at once, never sent directly, and the MSS is clamped to the configuration's MTU. Each tunnel's timers
tick only while a session or a handshake lives; a tunnel that does not answer holds its apps and says so; a
network change makes its socket anew and tells the server at once; a route to a tunnel whose configuration is
not set holds its apps too. The log's record (version 4) and "Now"'s snapshot (version 3) say each flow's route;
"Now"'s screen shows it in part 2. The bridge sets, routes and reads the tunnels, and debug builds'
dump sets one from a file in the network part's private storage. Checked through the whole engine against GotaTun's own
core, against the Linux kernel's WireGuard through the engine itself (`scripts/check.sh wglab`, two peers,
both IP versions, a preshared key, the MTU's clamp and errors), and on the emulator (`scripts/verify-wireguard.sh`,
in the `wireguard` shard). A fix round after two reviews (ADR 0035, "Fix round of part 1") closed eight majors: the
route to a tunnel not set, a name asked per packet, a lock order that could freeze the engine, two emulator steps
that could not fail, the licence texts, and the MTU's evidence.
W7, part 2, on `watch-w7b`, 2026-11-20: the way in (ADR 0035, "How it is built (W7, part 2)"). A configuration
comes from a file on Android's documents screen or a QR code, in a photo the phone's own camera takes for Datapavan or
a picked picture, read with ZXing's core in an isolated process (`:qr`) within bounds; Advanced never holds `CAMERA`,
and the camera's photo is deleted once read. The confirmation shows what the configuration does, never a key, and
the apps a file names as a proposed choice; a refusal says why in plain words, every code held by a test. At most
eight configurations, each one's text and name wrapped with AES-256-GCM under a Keystore key in
`noBackupFilesDir`, the routes beside them in plain text so that a configuration that cannot be opened still holds
its apps. Each app's way is chosen in one place; removal asks whether the apps wait. The service hands the
configurations to the engine before any traffic at every start, each opened only to be set and zeroed. States
while the screen shows, the configurations' names in "Now" and the history, and the licence screen read from the
same files as `licences/`, with Cloudflare's own text from GotaTun's tag. Checked on the emulator by
`scripts/verify-wireguard-import.sh` (the documents screen, the photo picker, the camera, a restart, removal,
the files) against the lab's peers. Its fix round (ADR 0035, "Fix round of part 2") hands every route to the engine
again when an app is installed, replaced or removed and when the apps left out change, puts an app's new route in
before its old one goes, makes the store's changes all or nothing with every failure said on the screen, keeps the
confirmation across the screen's recreation, and lists the apps a file proposes first, each with its way now; by
the maintainer's decision during it, the routes are wrapped under a key that opens while the phone is locked, and
the configurations, under ADR 0047's profile, under a second key that needs an unlocked phone, their apps held with
one notification until the unlock. The check gains a reinstall with a new UID, the confirmation through a rotation,
dark mode and a larger font, and a locked phone under the second key.
W7, part 3a, on `watch-w7c`, 2026-11-20: the WireGuard checks on CI (ADR 0035, "How it is built (W7, part 3a)"),
which CI had skipped for want of the module. The cargo lab runs against two references, the Linux kernel's WireGuard
(on CI the runner's own) and wireguard-go, from one image built from pinned sources, and gains a server at an IPv6
address and no session for a wrong preshared key or a wrong key for the peer; a weekly run adds a rekey at 120 s,
keepalives both ways and a cookie reply under a flood of initiations, all through the engine. wireguard-go at its last
commit answered IPv6 handshakes at a wrong address once it had sent over IPv4; the lab builds it with the fix open
upstream. The emulator checks run in a `wireguard` shard; CI runs both where the WireGuard code or its checks
changed and every week, and fails a check that cannot find its peer (`WGLAB_REQUIRED=1`). Part 3b brings the A40's
measurements and the check from outside with a provider.
W8, part 3a, on `watch-w8c`, 2026-11-21: tracker blocking with a one-tap undo ([ADR 0053](decisions/0053-tracker-blocking.md),
proposed), off until the user turns it on. Only hosts of Datapavan's own graded table (`data/blocking`, CC0, in the
signed pack) are blocked: each graded by what it does, from the SDK's own documentation or open code at a pinned
commit, Tweasel's CC0 wiki or the vendor's firewall list, never from a blocklist; `graph.facebook.com` by the app's
own code, from the audit's scan; hosts known only from closed SDK binaries wait for lane 2. The same rows are blocked
in every app, the tracker's own company's included. The decision sits before part 1's cache, for every record type: a
blocked name gets "no data" with an SOA kept for no time, every answer for a name a row may block goes with a time to
live of 0 (Android's one cache per network), and each name of a CNAME chain is matched. A connection's first bytes
are held while they read as an unfinished TLS or QUIC hello or HTTP request head, and a blocked one is reset (QUIC:
port unreachable) before a byte of its payload leaves; a chained app's stand-in is refused before the tool is asked;
an address is blocked by itself only where an answer tied it to blocked names alone, outside clouds and CDNs; a flow
blocked again is reset at its next byte. Browsers are left out unless included; the connections of the user's tool, and
since 2026-12-24 of every tool known by its signing key, are never blocked, the user's tool's lookups by an option. Since
2026-12-23 connections Android names no app for are covered too, as one app. One tap in "Now" and the history allows an
app for an hour, one blocks it again, each row has its own allow, and a ten-minute pause sits on the network screen (the
tile is W9's). Checked by unit tests, fuzzing,
hand mutants and the emulator's `blocking` shard (`scripts/verify-blocking.sh`, the lab `scripts/blocklab.py` as the
witness), which CI runs with `BLOCKING_REQUIRED=1`. Breakage on real apps, the error of code-dependent grades and the
words with real users wait for the maintainer.

W8, part 3b, on `watch-w8d`, 2026-11-21: the per-tool guides for proxy mode ([ADR 0041](decisions/0041-visibility-and-coexistence.md),
"How the per-tool guides are built"). Every tool of the table with a VPN or proxy mode has a page: 21 with steps read
from the tool's source at a release tag, each step, label, listener and password setting with its line of code
(`data/tools/guides.tsv`, `guide-steps.tsv`, `guide-labels.tsv`); 4 pointing to W7's import, where the provider
issues WireGuard files or WireGuard's own app holds one; 10 for tools that run only as a VPN; 14 waiting for a check on
a phone, where the code is closed or the source does not settle the mode. The chain section links the guide of every
installed tool of the table, since Android hides which one runs as the VPN; the guide's screen (`GuideActivity`) quotes
the tool's labels from the installed tool's own resources, by name, in the phone's language and Datapavan's. Clash
Meta for Android and sing-box, whose profile sets the listener, get a port from their guide (7890 and 2080), which the
finder greets. The website has the same pages under `docs/site/guides/`, written by `scripts/guides.py` from the same
data and words. Checked by the data check (`scripts/guides.py`, with its self-test, and once against clones of every
source: 532 lines found), the site's link check, the plain-language gate, JVM tests and the `chain` shard, where the
test tool's guide quotes the label read from the installed tool. The 88 strings are in English until the
translations unit, with parts 1, 2a and 3a's; every tool but the four tried on 2026-11-11 waits for a device check.

W8, part 2a, on `watch-w8b`, 2026-11-20: apps' built-in proxies named ([ADR 0052](decisions/0052-apps-built-in-proxies.md),
accepted 2026-11-25 with the proxy record's unit C). A SOCKS5, SOCKS4 or HTTP proxy an app set itself is read from the connection's first bytes, and the flow is
named by the destination asked for, the inner hello read after the handshake; the proxy's place is "an address in the
network of X; who runs it is not known", or on the local network, never "the operator"; Android's proxy setting is
told apart, and a password sent unencrypted is said, never kept: the bytes it passed through are zeroed. Telegram's
MTProto (its obfuscated start or a fake-TLS hello outside its published ranges, `data/messengers`) and WhatsApp's
proxies are inferred, each only while the app reaches its maker's own network in no other way, and a cover never
names the flow; Signal's proxy is decided by names, which tell its own fronting and its captcha apart. The tool's own
flows and chained or tunnelled apps are not read. Its place and destination follow "Log where these apps connect".
Checked by unit tests, fuzzing, two network-lab tests through the whole engine, the proxy lab (`scripts/proxylab.sh`:
microsocks, tinyproxy and mtg on a network with no way out) and the emulator's `proxies` shard, which CI runs with
`PROXYLAB_REQUIRED=1`. The proxy-like behaviour flags are part 2b: their thresholds need sessions of real apps on the
A40 and the maintainer's word. The proxy record's unit A, on `proxy-record`, 2026-11-24 (ADR 0052, decision 8, as the
maintainer decided on 2026-11-22): with the switch off, "Now" shows where an app's own proxy is while the connection
is open and for ten minutes after it ends, on the time since the phone started, and the log keeps its kind, the
trackers' marks and the facts that name nothing, while where the app asked it to go is neither shown nor logged (a
plain request to an HTTP proxy that is not Android's setting keeps its server's address). Unit B, on
`proxy-record-b`, 2026-11-25 (R4 and R7): Android's setting matched never by an app's own resolver's answer, "On your
local network" decided once by the network beneath's on-link prefixes and kept in the log's version 7, the mark of a
flow the engine took back or never named for substitution, a plain request to Android's setting left out as a
confirmed proxy's, Android's PAC handler and the user's tool, by its signing key, said on their rows, and Android's
own setting shown in "Now". Unit U, on `proxy-record-u`, 2026-11-25: SOCKS5's `UDP ASSOCIATE` read, its `DST` naming
nothing, and the reply's relay read whole; while its control flow is open, the app's direct UDP to that flow's own
server at the reply's port is the app's own proxy's first hop, never at an address the reply names (its plan audit's
C1), at most 16 associations for each app and 256 in all; on a flow the app began, the first datagram's header gives
the trackers' marks and, with the switch on, where it asked to go, and no hello names a relay's flow. Checked by the engine's tests with hand mutants, fuzzing, and a network-lab
test through the whole engine with a relay that answers; microsocks carries no UDP, so the emulator has no check of
it. Unit C, on `proxy-record-c`, 2026-11-25 (R3): the user's choice for one app, "Log where APP connects through a
proxy", on its page and its rows, keeps that app's own proxy's first hop and destination as the switch on does,
decided per flow in the engine, not for a flow it reads as through Android's setting or a local proxy, nor a tool's or
Android's PAC proxy (a PAC file's proxies, and the setting given by name, are limits of ADR 0052), an SDK Runtime UID
following its app; kept by package and first install time, never by UID, so a reinstall or a package that joins its
UID ends it; memory only under the profile; the count of apps chosen under the switch. Checked by the engine's tests
with hand mutants, vectors the network part's JVM tests read too, and the emulator's `proxies` shard at a TEST-NET
address that a rooted emulator sends to the proxy lab, so that the first hop is not local. After its review round:
under strict Private DNS the setting's addresses go with its names, and no chosen app is handed before they are known;
the engine reads the setting and the local facts again for a chosen app's open flows when either changes; a reinstall
the network part follows says so too; the rows say why a choice is not offered. Unit S2, on `proxy-s2`, 2026-11-27
(ADR 0052, decision 11, under the maintainer's decisions of 2026-11-26): a direct app's TCP that cannot connect directly
goes through the network beneath's own proxy by `CONNECT`, by address and only then by the flow's own name, directly
first and the proxy first only after three distinct servers failed directly; one settle for the resolver and the
engine; the switch "Send apps through this proxy" in "Now"; route 3 in the log's version 8. Checked by the engine's
tests with hand mutants, a fuzz target, nine network-lab tests on a network that lets out only its proxy, tinyproxy
against the engine's own bytes, and the `proxies` shard's row 7. Plain HTTP through a proxy that refuses `CONNECT` to
port 80 waits for the forwarder, a condition of release 0.2.0.

Its fix round, on `watch-w8b-fix`, 2026-11-21, after one review round of two reviewers, with the coordinator's
decisions written into ADR 0052: a SOCKS or `CONNECT` proxy is named only once the server's reply confirms it, and a
plain request keeps its own names; the trackers' marks are taken in the engine from every name before anything is
left out; a name taken back is taken back whole, in the log too; a hello is tied from the name's side, and counts only
where the engine sees the app's lookups; Signal's fronting counts as direct and its third parties are listed from its
source; the screens say how Datapavan knows whatever the switch says, and the one switch, "Log where apps connect
through your tool, WireGuard or a proxy", is drawn wherever a row points to it.

W8, part 1, on `watch-w8a`, 2026-11-20 ([ADR 0042](decisions/0042-dns-of-apps-that-go-directly.md), "How it is
built"): direct apps' names go by Oblivious DoH by default, sealed in the engine (its own HPKE and framing, over the
crates the library already held) and carried by the network part's Kotlin side over Android's own TLS (OkHttp 5 for
DoH and ODoH, DoT on Android's sockets), through two default pairs of different operators, jurisdictions and networks
(Numa to Cloudflare, crypto.sx on Fastly to dnscry.pt), hedged after 400 ms; the user's own DoH or DoT resolver or a
preset instead, each preset with its card; an order of privacy down to the network's resolver, which only answers
outside the strict setting and is shown while it does; holds of 5 to 60 s after a timeout, 360 s after a reset and
until a new key after a 401 (since 2026-12-23 a missing key holds nothing, and names wait for it: ADR 0042, point 5), none
behind a captive portal, all cleared on a change of network; local names to the
network's resolver in either setting, and a name under the network's own search domain only when the internet does not
know it; queries padded and without the apps' client subnet; port 853 at the tunnel's DNS address refused and DNS over
TCP the same way; chained apps' other record types and W7's endpoint names by the encrypted ways. Refusing port 853
brings Android's lookups to port 53, where the engine encrypts them upstream: there is nothing to gain by encrypting
the hop inside the phone. Checked by unit tests, RFC 9180's vectors, an ODoH oracle of its own and `odoh-rs`, three
fuzz targets, hand mutants, the DNS lab (`scripts/dnslab.sh`) and `scripts/verify-dns.sh`, which CI runs in a shard of
its own with the lab. The native library is within its 2 MB gate on every ABI, x86_64 by 164 KB, since the data packs'
Ed25519 check is built for size (ADR 0042, "The fix round").

W9, part 1, on `w9-profile`, 2026-11-29 ([ADR 0047](decisions/0047-profile-for-phones-that-may-be-searched.md), "How it
is built (W9, part 1)"): the profile's core, the PanicKit responder and Advanced's own lock, which the onboarding (part
2) and the tiles need. "Keep nothing on this phone" is one file of its own, read from the disk at each read across both
processes; "Yes" and "I'm not sure" store the same `on`; unasked, Advanced reads it as on and Basic as off. Under it the
journal, the sensor review and the scan's results live in memory and are cleared at screen-off, the log keeps nothing,
the tool is found again at each start with the chosen apps held until then, the apps' proxies chosen live in memory, the
configurations go under key B, the live view is cleared at each screen-off and screen-on, the apps leave Recents, the
keyboard is asked not to learn, and copies are marked sensitive. The wipes go store by store, then sweep against a
registry of every store (`Stores.kt`, held to the sources by a JVM test) and every Keystore alias, crash-safe by
markers; at the maintainer's word of 2026-11-29 the button's and the panic's wipes keep the code and the PanicKit pin. A
wipe while the tunnel runs freezes its chain and routes until it stops. The responder is built from PanicKit's source
(aa55a38): only the connected app, pinned by package and signer, can make it wipe; a stranger, an impostor, a plain start
or a trigger passed on with `FLAG_ACTIVITY_FORWARD_RESULT` only locks Advanced. The lock is a code of its own, checked
through PBKDF2 interleaved with a Keystore HMAC, five tries free then growing waits, no biometric, at the root of every
network screen. Checked by JVM tests, ADR 0037's model-based test and the emulator's `profile` shard
(`scripts/verify-profile.sh`, with the project's PanicKit fixture). The checks of ordinary use written before it turn
the switch off first. The strings are in English until part 4's translations.

W9, part 2, on `w9-onboarding`, 2026-11-30 ([VPN.md](VPN.md), "Onboarding, the checklist and the tiles"): Advanced's
onboarding asks what its first start must (what Advanced does and what other apps see, ADR 0047's question in one screen
both editions compose, with ADR 0046 (a)'s summary below it, the retention, the tool found with its guides) and starts the
network part, never taking another VPN's slot behind the user's back: `VpnService.prepare` itself tears that VPN down for
an app that holds consent, so it is called only after the other VPN is named and the user taps again. A setup checklist
follows, from Settings and the network screen too, each item read from the phone: notifications, the summary,
Android 17's local network, Private DNS by mode, always-on with lockdown (read by the running tunnel, which Android
answers only to the VPN's own app), the battery manager with "Pause app activity if unused", which exempts no VPN app
(PermissionController's `HibernationPolicy`, and the hibernation job run by hand on the emulator), the makers' own steps
(`data/battery`, each with its source, dontkillmyapp.com under CC BY 4.0 only where no maker's page gives one) and the
tiles. The summary notification is posted hidden on the lock screen, local only, counts and sizes only. Two Quick
Settings tiles, "Datapavan" and "Pause blocking", not active tiles, so that SystemUI draws them fresh each time and keeps
no count; counts only unlocked and never under the profile; starts, stops and pauses after the phone's unlock; under
lockdown the Off confirms first, since Android does not start an always-on VPN its own app stopped (AOSP's `Vpn`, and
the emulator). Checked by JVM tests, `scripts/battery-guides.py` and `scripts/verify-onboarding.sh` in the onboarding
shard (CI runs it on the Android 15 emulator; before a push, `scripts/emulator-shards.sh` on 11 and 17 too), a TalkBack walk and the screens in Persian. The strings are in English until
part 4's translations; the summary's floor and its battery cost wait for ADR 0046's lab run.

W9, part 3, on `w9-reach`, 2026-11-30 ([ADR 0047](decisions/0047-profile-for-phones-that-may-be-searched.md), "How it
is built (W9, part 3)"): the profile reaches the rest. Basic asks ADR 0047's question first, in both its flavours, while
the switch was never answered, and runs no audit before the answer; the question's and the switch's screens give
decision 8's costs and limits, corrected for private space (Basic there checks only the space's apps) and for what
uninstalling each edition loses. Under the profile, at each screen-off the audit's receiver clears its memory and ends
every task of the app, and its saved screen state is kept under this process's session, so that nothing restored
after the process ended shows an app looked at before. In Advanced, the apps and tools chosen one by one go at each
screen-off, handed to the running engine by a direct call on the main thread before the engine's clear, and "Now"
opens only while the phone is interactive and this screen-on's clear has run; the choice is named for what it does
there, records nothing, and its list ("See them") sits behind Advanced's lock with a "Stop" for each. The clear sets
the counters that tell a kind of app behaviour (the proxies', blocking's, unit U's and the network proxy's, 61 to 85)
back to nought, also during an engine swap, and keeps the substitution's memory, since forgetting it would label a
messenger's ordinary flow "through a proxy" for up to ten minutes after each screen-on and none of it is shown (the
coordinator's decision, confirmed by the maintainer on 2026-11-30 with the counters' reset). "Log where apps connect through your tool, WireGuard or a
proxy" is off under the profile whatever is stored, handed to the running engine as off at once, never through a
chain turned off. Tracker blocking keeps the audit's scan in a memory copy of its own, for installed apps only, and
says when its code-dependent grades wait. A PanicKit `CONNECT` asks for Advanced's code first. A start the user did not
make before onboarding has run to its end, as Android's always-on VPN after a wipe, holds every app but Advanced's own,
none sent directly, until onboarding's start step is passed, which the network screen and onboarding say in their first
line behind the code (N5, the maintainer's decision of 2026-11-30; ADR 0047, decision 7). Checked by Rust and JVM
tests, and on the emulators in the `profile`, `proxies`, `blocking`, `network` and `onboarding` shards: N5 by
`scripts/verify-held-start.sh`; decision 8's words as Android shows them, Basic in an Android 15 private space seeing
only the space's apps (`scripts/verify-private-space.sh`) and Android's VPN settings naming Advanced while it is off;
and a value copied from a field cleared by a wipe (part 1's review C3). The network part's small settings are sealed
under key A (W9, part 3b; `network.SealedSettings`), checked by `scripts/verify-sealed-settings.sh` in the `profile`
shard; the strings are in English until part 4's translations.

| # | Milestone | Done when |
|---|---|---|
| W1 | The network part's skeleton | A second Gradle module, `:network` (`android/network`, package `org.visadahyu.datapavan.network`), a library that only Datapavan Advanced includes (ADR 0045, decision 10); Advanced is built from `:app` with `-Pdatapavan.edition=advanced`, as `org.visadahyu.datapavan.advanced`, and signed with its edition's key (ADR 0049). Both editions' APKs come from one build, CI is green, and each is reproducible on its own. The build fails if Basic gains `INTERNET`, as now, or if Advanced's manifest holds anything outside its permissions ADR (ADR 0034; one allowlist per edition, ADR 0045, decision 9). The network screen opens on the emulator and the A40 with strings in all eight languages, RTL and pseudo-locales from the start, and an icon from the brand marks. Its tunnel starts and stops. |
| W2 | The packet engine in the product | The system-stack forwarder moves from the spike into `core/`, with `unsafe` forbidden (ADR 0006) and every parser fuzzed in CI. It holds each app's SYN until the owner lookup and the protected upstream connection are done; UDP goes through a NAT table with idle timeouts; a segment of an unknown connection gets a reset; unreachable destinations get ICMP and ICMPv6 answers; a network switch re-binds the upstream sockets without dropping the tunnel. An end-to-end test in CI, grown from the spike's workload app, carries TCP and UDP through the tunnel and finds the owner of every flow, connect-and-close and refused connections included. It passes on emulators with Android 10 and 12 to 17 and on the A40, and IPv6 is checked end to end on a network that has it. The engine adds at most 1 MB per ABI ([VPN.md](VPN.md)). On the A40, its CPU time for the spike's download stays at or below the spike's system engine, so that a regression shows while the work goes on, not at the battery test. |
| W3 | A name for every flow | The network part's resolver answers inside the tunnel and asks upstream through a protected socket, in the order of [ADR 0042](decisions/0042-dns-of-apps-that-go-directly.md) (W8), where the network's resolver is only the fallback. Advanced never lowers what the phone had: where Android spoke DNS over TLS to the network's resolver (Private DNS on "automatic"), Advanced's upstream is encrypted too, and strict Private DNS is detected and explained. Each flow is named, in this order, from the TLS or QUIC server name the connection itself sent (the QUIC Initial server name in QUIC versions 1 and 2, the `ClientHello` put together from several packets and from CRYPTO frames out of order), then from the DNS answer Advanced served, whose name is kept beside it where the two differ, then from the organisation in the offline dataset, and otherwise shown as "unknown"; a DNS answer is tied to a flow by its address alone, and either name can be wrong (ADR 0044, decision 4). A server name that is only a provider's public name under Encrypted Client Hello is never shown as the destination when Advanced saw that name in an ECH configuration of a DNS answer: Advanced says the real name is hidden. When the app looked its names up elsewhere, a real ECH and Chrome's GREASE look the same by design, and the name is shown with a note that ECH was offered. Apps' own encrypted DNS to known resolvers, and plain DNS sent past the network's resolver, are recognised and named (ADR 0045, decision 11). On the emulator, a fixture app's flows are named by each of the four routes. A scripted session of ten popular apps on an emulator, from their first start without signing in, runs three times under Advanced and three times under PCAPdroid, the usual tool for logging connections without root. Both are measured against a record independent of either: the emulator's own capture of what leaves it, for destinations and names, and, on an image with root, the kernel's owner of each socket, since both tools ask Android the same question for owners. Advanced names at least as large a share of flows correctly as PCAPdroid, and gives every flow the owner the kernel recorded. Sessions after signing in follow once test accounts exist. |
| W4 | The connection log | Each flow is stored with the app's UID, the name and where it came from (with the DNS name beside the connection's own where they differ: ADR 0037), IP and port, protocol, organisation, bytes each way, and start and end time. Flows chained through a tool are counted, but their destinations are recorded only if the user turns that on ([VPN.md](VPN.md)). The store is app-private SQLite whose records are sealed one by one under a key for their day, held in the Android Keystore ([ADR 0037](decisions/0037-connection-log-storage.md)). Retention is none, 1, 7 or 30 days (no default: chosen at onboarding, none until then; §6.4 and ADR 0040), with a one-tap wipe. Tests show that the database cannot be read without the key, that no destination reaches logcat, and that the wipe leaves nothing behind. Over a scripted emulator session, each app's bytes in the log are within 5 % of Android's own count for that app, the bar of M4, once ADR 0022's open check says how Android counts traffic that passes a VPN. |
| W5 | Advanced reads its own log | Advanced reads its own connection log (ADR 0045, decision 10). It names the apps behind the UIDs, where a flow older than the app that now holds its UID belongs to "an app since removed", and marks each flow foreground or background from usage access when it has it. Each app's page answers "who did this app talk to?" as a timeline, with tracker destinations flagged from the εxodus network signatures. The new screens pass the accessibility check in all eight languages (`scripts/screenshots.sh`). How the gate is met, with a live view of what apps sent while the user was not using them, is decided in [ADR 0046](decisions/0046-live-activity.md) (accepted 2026-11-15). Its data is built: each flow's bytes held second by second until its app's state is told, from Android's usage events read by the network part, the log's segments cut where the state changes and carrying it, and the live counters of "Now" in memory, read in one call (W5's second part). Its screens are built (W5's third part): "Now", one row per app with its state, its bytes by state, why bytes have no state, and its destinations with tracker destinations marked from the εxodus network signatures of the pack the audit verifies, apps in the background first; each app's history from the log, a day at a time, where a record older than the app that now holds its UID belongs to "an app since removed"; ways in from the network screen and the audit's page of an app; the strings in English until ADR 0030's translations. The summary, the tile and Advanced's own lock come with W9. |
| W6 | Chaining through the tool's proxy | Advanced finds the user's tool by itself: the installed tools from the signed list and table, a SOCKS5 greeting on their known ports only, and the port's owner asked from Android. Chained apps' TCP goes through SOCKS5 `CONNECT` and their UDP through `UDP ASSOCIATE`, or not at all; their DNS goes to the tool, never to the network. When the tool stops, chained apps wait and Advanced says so; nothing goes out directly. The tool's own traffic is forwarded directly and attributed to it, and its servers are shown live for ten minutes after each connection ends, logged only by the user's choice, its connections to trackers kept in full (ADR 0046 decision 3, the tool's own row; the proxy record's unit D); nothing comes in from an address a local app did not send to, or, for a name the tool resolves, from any but the first address that answers at the port the app asked with what the app's own datagram asked it to carry, where the protocol carries it (a DNS query's ID and question on port 53 and elsewhere, a STUN transaction ID, a QUIC connection ID or Initial keys, an NTP timestamp; ADR 0044, unit 9b), and `BIND` is never used. Advanced offers a generated password where the tool supports one, opens no port of its own, and never logs SOCKS credentials. The user chooses which apps go through the tool. In CI, a test proxy with `UDP ASSOCIATE` and a password carries a workload app's TCP, UDP and DNS; with the proxy stopped, a capture on the emulator's host shows no packet of a chained app leaving directly; checks that the chain works use only the address Android itself checks connectivity with. On the A40 and the emulators, v2rayNG, NekoBox, Hiddify and Orbot in proxy mode are each found and chained without the user typing a port. |
| W7 | A WireGuard upstream | A provider's WireGuard configuration, from a file or a QR code, becomes Advanced's upstream for the apps the user picks, so one VPN does both; several configurations run at once, each app routed directly, through the tool or through one of them (ADR 0035, routes). Its private key is encrypted with a Keystore key and never logged. With a Proton VPN free configuration, every chosen app's traffic leaves through the tunnel, IPv4, IPv6 and DNS, as a check from outside shows; a dropped tunnel holds the chosen apps back instead of sending them directly; the extra battery and CPU against W2's engine alone are measured on the A40. |
| W8 | DNS of the user's choice, flags and guides | Oblivious DoH by default for apps that go directly, with relays and targets in several jurisdictions, and the network's resolver only as a fallback outside the strict setting ([ADR 0042](decisions/0042-dns-of-apps-that-go-directly.md)). A DoH or DoT resolver of the user's choice, and a strict setting that never falls back to the network's resolver (VPN.md; recommended in restricted regions). Apps' built-in proxies are named, with the network each is in and, where Datapavan can tell, that the network is not the app maker's (who runs a proxy is never said), Telegram's MTProto and SOCKS5 proxies first. Proxy-like behaviour (many destinations in a short time, sustained upload, activity with the screen off) is flagged as what was seen, with thresholds from a lab run recorded in `docs/spikes/`, counted in memory so that chained destinations stay unrecorded. Tracker blocking stays off until the user turns it on, and is undone in one tap. Per-tool guides for proxy mode. Tests: strict DNS sends nothing to the network's resolver while the chosen one is down; a fixture app with a Telegram-style proxy setting is named; every flag on W3's ten-app session is explained in the lab notes; blocking and its undo work. The guides are translated and reviewed in eight languages (ADR 0030). |
| W9 | Onboarding and the 0.2.0 release | Part 1, the profile's core (ADR 0047), the PanicKit responder and Advanced's own lock (ADR 0040, decision 3), is done (`w9-profile`, 2026-11-29; the record above); part 2, onboarding, the setup checklist, the summary notification and two Quick Settings tiles, is done (`w9-onboarding`, 2026-11-30; the record above); part 3, the profile's reach into apps' own proxies, tracker blocking, the one-app and one-tool choice and the tools' own connections, with Basic's own question, is done (`w9-reach`, 2026-11-30; the record above); part 3b, the Keystore wrap of the network part's small settings (one file sealed under key A, with the lost-key path of the configurations' store and a migration from the plain files; ADR 0047, "How it is built (W9, part 3)"), is built (`w9-wrap`, 2026-11-30); part 4 is not. Onboarding covers the VPN consent, Android 17's local-network permission, strict Private DNS, the always-on VPN with "block connections without VPN" ([VPN.md](VPN.md)), the kind of tool Advanced found and the next step for it, with the guide of each tool installed (W8, part 3b: `GuideActivity.intent`), and battery managers, Samsung's first, with guides for other vendors. A Quick Settings tile turns Advanced's tunnel on and off (two tiles as built: "Datapavan", and "Pause blocking" for the pause, part 2). Battery is tested on the Galaxy A56 with the signed release candidate (ADR 0011 allows only stable builds on it), in windows of six to seven hours of ordinary use at similar times of day: one without Advanced or any VPN, one with Advanced alone, one with Advanced carrying a Proton VPN free configuration, and one with Proton VPN's own app alone. Each window is read over adb from Android's battery statistics: Advanced's own share, and the total drain per hour with the screen on and off, scaled to 24 hours. Only Advanced's line and the totals are read; no other app's name is recorded. Advanced alone costs at most 3 % of a day's battery over the window without a VPN, and Advanced with Proton's configuration at most 3 % over Proton's own app. If the candidate passes, the same APK is published. The sentence of ADR 0045, decision 4, is taught in the self-check, the store texts, RELEASE.md and the website. Store texts and changelog are translated and reviewed in eight languages (ADR 0030); both editions are in `data/app-signers` with their fingerprints; a review against the threat model (§8) covers what Advanced adds. 0.2.1 is published on GitHub with both APKs, on the website and through Obtainium (0.2.0, tagged on 2026-12-10, was held before its signing for the flaw of ADR 0042's point 6 and never released). F-Droid follows [CHANNELS.md](CHANNELS.md); Google Play gets only Basic (ADR 0031; ADR 0045, decision 12). Before 0.2.0 ships, Basic's page "Is this copy genuine?" and its store text take ADR 0045 decision 4's two-edition sentence (the maintainer, 2026-11-18): the string `own_teach` in the eight languages, and line 17 of `fastlane/metadata/android/*/full_description.txt` in the eight languages, which carry the old one; Basic's check line `own_internet_none` stays. With it, Basic's page may take the comparison with its allowlist that Advanced's has (`own_permissions_extra`, W5's second part, fix round 3). The profile for phones that may be searched (ADR 0047) reaches apps' own proxies (ADR 0052, decision 8), a must: under the profile, no proxy kind, flag or counter is recorded; "Now" shows a proxy's first hop (its address, name and network) within the screen-on session only, behind Advanced's lock; and the screen-off clear also resets the counters that `LogSwitch.proxiesSeen` reads (built in part 3, with every counter that tells a kind of app behaviour, 61 to 85). The substitution's memory is kept, amended on 2026-11-30 (W9, part 3, the coordinator's decision, confirmed by the maintainer the same day): resetting it would label a messenger's ordinary flow "through a proxy" for up to ten minutes after each screen-on (ADR 0052, decision 5), a false fact on screen, while none of it is shown and its entries expire by themselves. It reaches tracker blocking too (ADR 0053, decision 8), a must: under the profile nothing of blocking is recorded (no blocked flow in the log, which does not run; its counts in memory only, cleared with the live view's), and its allowances are kept behind Advanced's lock and wiped by a wipe (`BlockingSettings.wipe`), as the apps left out of the tunnel are. The tile carries blocking's ten-minute pause, naming no app (ADR 0053, decision 6). It reaches the user's choice for one app's proxy too (ADR 0052, decision 8, R3; the proxy record's unit C), a must: the profile's switch calls `LoggedApps.setProfile`, the screen-off `LoggedApps.clearSession` and the wipe `LoggedApps.wipe`, each in the network process (`:network`, from the receiver and the screen watch declared there, the running service handed each change by a direct call on the main thread, never by `startService`, which Android may refuse from the background: the session's lines live there, and `LoggedApps.of` refuses any other process), each of which has the running network part hand the choice to the engine again; at each start the store's own flag (`LoggedApps.memoryOnly`) is checked against the profile's switch; under the profile "Now" shows a chosen app's destinations within the session too, behind Advanced's lock; every string of the choice that says "log" or "logged" (the `proxy_app_*` strings, `now_proxy_app_logged`, `now_proxy_live_only`, `now_proxy_past`, `now_proxy_past_chosen`, `now_proxy_asked_earlier`, `log_switch_note_chosen`, the sentence of `log_switch_note_proxies` on the choice, and unit D's `tool_log*` strings, `tool_stopped`, `now_tool_live_only`, `now_tool_proxy_past`, `log_switch_note_tools` and `chain_proxy_open_unlogged`) gets words of its own under the profile, saying that the choice only changes what "Now" shows until the screen turns off, and records nothing (`proxy_app_log_switch_on` and `tool_log_switch_on` are not shown under the profile, where the switch is off); the store's screens sit behind Advanced's lock, as `BlockingSettings`'s do, and the file that holds the choice is sealed under key A with the network part's other small settings (part 3b); and the list of the apps chosen is shown behind that lock, under the profile only that session's (the maintainer, 2026-11-25), unit D's tools chosen in the same list. The clear at each screen-off and screen-on takes the circumvention tools' places, the table of their connections' ends and their marks (ADR 0047, decision 6); the tools chosen follow the same store; and the profile's screen says that a tool's servers and bridges show in "Now" within the screen-on session, behind Advanced's lock (ADR 0047, decision 8). |

Besides each milestone's "done when", Datapavan Advanced's first release, 0.2.1, passes the release gates of [ADR
0039](decisions/0039-release-gates.md), among them what other apps see of Datapavan Advanced and the compatibility
matrix ([ADR 0041](decisions/0041-visibility-and-coexistence.md)) and Datapavan's own safety ([ADR
0040](decisions/0040-own-safety-in-an-untrusted-environment.md)). Before an independent review, Datapavan Advanced is
published only as a preview that says so, as Basic is, and its notes name each gate not met (ADR 0039, as amended on
2026-11-30).

**0.2.1's battery test,** the result its signed notes point to. Of W9's four windows, one ran: on the Galaxy A56
(Android 17), with 0.2.1's signed Datapavan Advanced, window 2 (Advanced alone, its VPN on) from 15:09 on 2026-12-12 to
09:35 the next morning, 18.45 hours instead of the six to seven planned. The battery went from 93 to 13 %, 4,035 mAh in
all, with the screen on for 8.3 hours; Advanced's own share, as estimated by Android, was 72.8 mAh, about 1.9 % of a
full battery per day, and its VPN was still up at the end. Windows 1, 3 and 4 were not run, so the pass rule's two
pairs, which measure what the whole phone spends, were not measured, and Android's estimate leaves out what Advanced's
VPN costs the phone in other apps' rows and the device's own ([battery-windows.md](battery-windows.md)). On 2026-12-13
the maintainer, who had kept Advanced's VPN on nearly throughout and noticed no extra drain, and who reads most of
Advanced's share as time spent in its own screens, accepted the test as passed on this window, and 0.2.1 was published.
It is one phone's single window: 0.3.0's test runs the pairs (§13.3, BH11). Beside it, the lab's Galaxy A40 (Android 11) ran a
standby pair, unused with the screen off, six hours each, with 0.2.1's signed Datapavan Advanced: without a VPN on
2026-12-12 and with Advanced's tunnel on, on 2026-12-13, each from 100 to 92 % and 220 mAh, about 0.4 points of a full
battery a day apart, and Advanced's own share, as estimated by Android, about 1 mAh, 0.13 % a day. It is supplementary:
one old battery, standby only, a level read in whole percent, one window each.

The order: W1 and W2 first. W3, W4 and W6 then run side by side, since each needs only the engine;
W5 follows W4, W7 follows W6, and W8 follows W3 and W6. W9 comes last. Tests on the A40 use the
workload and fixture apps, the circumvention tools and the engine's CPU checks; the battery test runs
on the A56 with the release candidate (W9); sessions with popular
apps run on emulators with test accounts, so that no one's personal data enters a test log. Phones
from other vendors are still missing: until one is found, the device tests cover Samsung and the
emulators only, and the release notes say so.

**Not in 0.2.0 nor 0.2.1:** the sensor log, the cross-checks, learned traffic shapes and apps that keep their own
push connection (0.3.0, after their feasibility spikes); TLS fingerprints of client libraries (later
in v0.2); fuller blocking (v0.3).

### 13.3 v0.3.0: behaviour

**Two releases, and their numbers** (the maintainer, 2026-12-23). The release this section plans was called 0.2.2 until
that day and is **0.3.0**; records, notes and commits from before it say 0.2.2 and mean this one. **0.2.2** is a small
update that came first, published on 2026-12-27, whose changes [CHANGELOG.md](../CHANGELOG.md) lists. It holds the tunnel's return after its
process died and after an update; the routes in two halves after an update, ended at a quiet moment, and a word where Android's fault comes all the same; Android 10's stages ([ADR
0066](decisions/0066-android-10s-lost-descriptors.md)); the names a clear left in memory; a faster answer where a way of
encrypted DNS is down; five repairs that ask for the update, of names one app could learn of another's
([ADR 0038](decisions/0038-dns-of-chained-apps.md)), of a connection taken for another app's
([ADR 0044](decisions/0044-udp-mapping-and-budgets.md)), and of names that went past Oblivious DoH after a start, with the
user's tool on, or after one name that no server answers ([ADR 0042](decisions/0042-dns-of-apps-that-go-directly.md)); tracker blocking and the summary for what
Android names no app for (ADRs [0053](decisions/0053-tracker-blocking.md) and [0046](decisions/0046-live-activity.md)); and,
of the milestones below, BH1's repairs and BH10's three units. Everything
else below is 0.3.0's. 0.3.0 is a release's number, not the milestone v0.3 "Guard" (§5), whose blocking is not in it.

0.3.0 ([ROADMAP.md](../ROADMAP.md)) adds what apps do beside where they connect: when the
microphone recorded or a camera was in use and whether the screen was off, an optional mode that names the app from
Android's own record, a check of Android's own count of each app's traffic against what Datapavan Advanced carried, the
apps that keep a connection of their own open, and each app's traffic compared with its own past and split by the kind
of destination. What of it needs no network comes to Datapavan Basic 0.3.0 as well. It also carries the work 0.2.1 left:
a public transparency log of the releases, Android 10's later steps and the battery test's pairs; the two fixes found by
CI (BH1) went out before it, in 0.2.2. The milestones are named BH1 to BH11, so that they are not confused with v0.1's
M1 to M5, the platform gaps lab's steps M1 to M6, 0.2.0's W1 to W9, the gaps register's rows, or the D numbers of the
project's audits.

**What holds throughout,** from earlier decisions:

- **Facts, never alerts** ([ADR 0025](decisions/0025-guided-check-and-traffic-facts.md), decision 1). Nothing about an
  app becomes a notification, a badge, a colour, a score or a rank. What 0.3.0 finds is shown as facts on the app's
  page, in "Now" and in the history. Outside the app only counts appear, never an app's name or a destination
  ([ADR 0046](decisions/0046-live-activity.md), decision 3). ADR 0046's summary may carry one line, after a yes of its own: up to
  how long the microphone and the cameras were in use while the screen was off, in steps, for example "Before you last unlocked the
  phone, its screen was off for 8 h 5 min. In that time the microphone was in use for up to 8 h." An opt-in notice,
  off by default and never under the profile, may say "1 event to look at. Tap to see it." for the uses of the microphone and the cameras while
  the screen was off, and, by a yes of its own, for ADR 0046's new flags (its decision 4, amended 2026-12-27). Neither says anything of a phone call: a use that a call began or cut is in neither at
  the unlock after it, and the line says so in the same words, call or not (ADR 0060, decision 3, amended 2026-12-25). ADR 0025's list of what may show outside the app
  gains these two, and nothing else. Another app that holds notification access can read and dismiss either, so they
  are a convenience, never a guarantee: "Now" holds the facts. Where ROADMAP says "alert" and "deviations reported",
  this is what it means. The words follow ADR 0025's list in every language: "compared with what this app sent on the
  other days Datapavan keeps", never "unusual", "normal" or "expected"; and nothing names what an upload carried.
- **Inferred is said as inferred.** Android hides which app records from every installed app on every version
  Datapavan supports: its list of recordings names no app unless the caller holds a permission only the system can hold
  (AOSP's `RecordingActivityMonitor`, Android 10 to 17). So, without the optional mode, the app is inferred and the
  screen says so, with every candidate. What Android estimates is "estimated by Android".
- **The monitoring floor and the profile** ([ADR 0047](decisions/0047-profile-for-phones-that-may-be-searched.md)).
  Nothing escapes "Now". Under the profile nothing is recorded: the sensor log lives in memory for the screen-on
  session and is cleared with the live view, no baseline is kept, so no comparison with an app's own past runs, and
  each milestone below says what it keeps and shows under it.
- **Every vendor.** Device tests run on Samsung phones and the emulators until phones of other makers are in the lab,
  and the release notes say so. What differs by vendor is named where it is known.
- **The platform's own limits are stated, not worked around.** Android's history of permission use, and Android's
  watchers of other apps' use, stay closed to an installed app's plain call even with a permission granted over USB
  ([platform gaps](platform-gaps/README.md), `appops-closed`, Android 12 to 17, and in part on 10 and 11). On Android 11
  to 16 an app that holds that permission and instruments itself did read the history (the same rows); Datapavan does
  not do this, and the build refuses it (ADR 0060, amended 2026-12-22). What Datapavan reads with the grant is each app's
  last use of a few operations, when it asks (BH3), never the history; ADR 0046's "What this view cannot see" says so.

**Before BH2:** the four records below were accepted by the maintainer on 2026-12-15 («Yes, accept all»), after their
audit: [ADR 0060](decisions/0060-sensor-log-and-the-usb-grant.md), the sensor log and the grant over USB; [ADR
0061](decisions/0061-traffic-shapes-and-the-destination-split.md), traffic shapes and the destination split; [ADR
0028](decisions/0028-ranges-for-kinds-of-app-from-the-lab.md), ranges for kinds of app; and [ADR
0062](decisions/0062-transparency-log-of-releases.md), the transparency log. What each was asked to settle:

- **The sensor log and its optional mode,** in an ADR of their own: what the network part observes (the recording
  callbacks and the cameras' availability, which need no permission; the call state; the screen; usage events), how the
  app is inferred and how candidates are shown, what the optional mode reads, its one permission, how it is granted and
  checked and what it can read (the last use of every permission of every app, whoever holds it, though Datapavan asks
  only for the microphone's and the cameras'), what is kept, what may show outside the app, and the profile. It amends:
  ADR 0034 and ADR 0014 by one permission each, `GET_APP_OPS_STATS`, which Android grants only over USB and which does
  nothing until then; [ADR 0045](decisions/0045-three-editions-of-one-app.md), decision 9's allowlists and decision 2's
  check of Advanced's permissions by Basic; ADR 0046's surfaces table, its notice's inputs and decision 5's "What this
  view cannot see"; ADR 0025 decision 1's list of what may show outside the app; [ADR
  0037](decisions/0037-connection-log-storage.md), for the sensor rows in the history; ADR 0047 decision 8's limits,
  its decision 6 unchanged; §8's assets
  and its rows A4 and A14; and [PRIVACY.md](../PRIVACY.md).
- **Traffic shapes and the destination split,** in an ADR that extends ADR 0046's two flags: the few numbers kept per
  app, no time of day and no destination among them; the shape facts that need no history, stated by rate and size
  only; the split by kind of destination; the words; the engine's memory and CPU budgets.
- **Ranges for kinds of app** (ADR 0025, point 5) get their ADR drafted for 0.3.0, with the lab plan of
  [LAB.md](LAB.md); the ranges themselves wait for the lab's equipment and its legal review, and are not in 0.3.0.
- **The transparency log,** in an ADR that amends [ADR 0043](decisions/0043-release-integrity-and-repository-controls.md),
  and ADR 0017 if proofs ride in the data pack: the Sigsum log and its witnesses, who holds the key that submits to it,
  how a release's proofs reach the phone apart from the files they prove, how both editions check them with no network,
  and the monitor of the log.

| # | Milestone | Done when |
|---|---|---|
| BH1 | 0.2.1's leftovers in CI | Went out in 0.2.2. Under the profile, a screen-off that Android delivered late to the audit's process, after the screen came on again, clears the process's memory without ending a screen opened since, Advanced's network screen among them; the profile's check lets deferred broadcasts land before it opens a screen; both shown by a test that holds the broadcast, as CI's freezer did on 2026-12-12 ([ci-flakes.md](ci-flakes.md)). The network part's memory gate reads "at open" only once the heap has settled after the screen's start, by a bounded wait that names what it waited for, and the allocation behind the bursts of 2026-12-13 is found and named; the budget does not rise. CI runs its emulator checks on Android 10, 12 and 14 besides 15 (ADR 0039, gate 3); 11, 13, 16 and 17 stay outside CI, so gate 3 stays partly unmet and the notes say so. Android 17 was in the plan and left it on 2026-12-17 (the maintainer's decision after one trial): on CI's pinned google_apis 37 image its emulator's graphics aborted SurfaceFlinger and took the package service with it in every shard, under `swiftshader_indirect` and `swangle_indirect` alike; a newer emulator build for it alone, another GPU mode, or an image that does not abort brings it back ([ci-flakes.md](ci-flakes.md)). A named follow-up, not built in BH1: whether the audit's screen of before draws a frame when its task comes back after a held screen-off, measured by its first draw after a rest against the receiver's line on the profile check's step 3b set-up, with its gate, so that if one draws the audit's start after a rest does the screen-off's work before its first frame. |
| BH2 | The sensor log | A feasibility spike, recorded in `docs/spikes/`, runs first: a lab app of the project's records and opens a camera on command, in an activity, from a foreground service started while visible and from one started in the background, alone and two at once, on the Android 10, 11, 12, 14, 15, 16 and 17 emulators and the A40, with the screen on and off and with a call between the project's own ends. Then Advanced's network process, while its tunnel runs, records each recording session (start, end, audio source, whether Android gave it silence, whether a call was up) and each time a camera was in use, with the screen's state and the lock. Each session shows its candidates, inferred, from usage events: the app in use, the apps running a foreground service, the assistant, apps with an accessibility service on, the keyboard in use; ranked, never one named as known. A call is the phone's own call: from Android's report of the phone's call mode (`MODE_IN_CALL`, `MODE_CALL_SCREENING`, `MODE_CALL_REDIRECT`) to the next normal mode, whatever modes come between; a session under `MODE_IN_COMMUNICATION`, which any app can set, is a session with no call, a call through WhatsApp or the like among them, kept with its times and candidates; no traffic is looked at (ADR 0060, decision 1, amended 2026-12-21 after the spike's real calls on the Galaxy A56). Rows appear in "Now" and, with the user's retention, in the history (ADR 0037), sealed as the log is: a use that no call touches with its times, source and candidates, the pieces of one recorder as one use; and all else of a day in one record with no time in it, written once the day is over, only where the log ran six hours or more of it, and always as long: how many uses ran under the phone's own call mode and for how many minutes; the apps that may have made those a call touched, with their minutes in steps, and of each app only whether it was an accessibility service, the assistant or the keyboard; and what still ran as the day ended. What this promises is the sensor log's alone: it never tells when a call of the phone was, but for the gap that a recorder which pauses between its pieces leaves where one was. That there was a call on a day it can tell; and the connection log, where the user keeps one, can tell when, since the phone app or Google's services may connect as the phone calls or is called, and an app in a day's list may have been in use only once that day. The minutes with the screen off that "Now" tells within the hour take a call as over at its first sign (ADR 0060, decisions 3 and 8, amended 2026-12-22, 2026-12-23 and 2026-12-25). Outside the app only the summary's line and the opt-in notice (above), each off until turned on, and neither saying anything of a phone call. In the spike, every scripted session is recorded within one second of its start and end, the lab app is among the candidates every time and first wherever it was the only one, and no call is recorded as use while the screen was off without a call. Under the profile nothing is recorded: the log is memory for the screen-on session, behind Advanced's lock, cleared with the live view at each screen-off and screen-on (ADR 0047, decision 6). Datapavan keeps nothing of the screen-off window across the clear (the maintainer's decision of 2026-12-13): on Android 12 and later "Now" points to Android's own privacy dashboard and, with the optional mode (BH3), shows Android's own record of that window, no more than Android's own screens show; on Android 10 and 11, or without the grant, it shows none of it, and the profile's limits say so. The view's "What this view cannot see" adds: which app records is inferred, unless the optional mode names it from Android's record; wake-word listening and the system's own recordings are not seen; on some phones face unlock and the torch use a camera. |
| BH3 | The optional mode, granted once over USB | A spike first, after BH2's, whose lab app it uses, on the Android 10 to 17 emulators and the A40: with `GET_APP_OPS_STATS` granted by `adb shell pm grant`, Android's own record of the microphone's and cameras' last use per app (`getPackagesForOps`: last access in the foreground and the background, last duration, whether in use now; from Android 12 also calls and wake-word use) answers with every app's entries on every version. Without the grant it gives an exception on 10 and 11 and only Datapavan's own entries on 12 to 17: so the app decides from whether it holds the permission (`checkSelfPermission`), never from what the call returns, and never shows an answer read without the grant as a result. The spike also shows that the record names BH2's lab app for each of its sessions, that the grant survives an update and a reboot, and what Android's reset of unused apps' permissions and app hibernation do to the grant of an app opened rarely. Then Advanced, and Basic from GitHub, F-Droid and Obtainium (not Basic on Google Play), offer the mode: a guide turns USB debugging on for one command, and the app checks that USB debugging and developer options are off again (on Android 17, which can keep it from apps, the guide says how to look). The app asks one permission's record per call, only the microphone's, the cameras', and from Android 12 the call and wake-word ones, and, for the audit's page only, the clipboard's (ADR 0060, amended 2026-12-19), never every one, held by a test and a lint rule. In Advanced, at each start and end of a session in BH2's log, and about a second after a camera opens, the network part reads that record, names the app only where the record rules out every other, from Android 12 by the session's stretches with sound, says so where it leaves several, names none for a session Android silenced throughout, and keeps the inferred candidates beside it (ADR 0060, amended 2026-12-22 after the spike, [its record](spikes/2026-12-bh3-ops-record.md)); the screen gives, on the user's own phone, how often the inferred first candidate was the app Android recorded (the cross-check of the sensor log against Android's record). In Basic, with no service running, the audit's page shows each app's last microphone and camera use from Android's record, kept by Android and not by Datapavan, with when it began (on Android 10, when it ended), at least how long it lasted, and that it was in the background where Android recorded so, never that it was in the foreground (ADR 0060, amended 2026-12-22). The audit's page in both editions also shows when Android last recorded each app reading the clipboard (on Android 10, asking for it) or being told that it changed (`OP_READ_CLIPBOARD`), the time only, never what the clipboard holds, which Datapavan never reads: "Last read of the clipboard, or notice that it changed, as Android recorded it" on Android 11 to 17, and on Android 10, which notes every ask before deciding it, "Last ask for the clipboard, or notice that it changed, as Android recorded it"; the spike checks, on each version, the entries left by a read in front, a read refused in the background, a check whether there is a clip, a change of the clip with a listener registered, and the keyboard's after a copy (ADR 0060, amended 2026-12-19). Under the profile the mode shows no more than Android's own screens show to anyone who unlocks the phone: Basic's page shows only uses inside the window Android's own privacy screens show (the past 24 hours on Android 12 and later on the images measured; none on 10 and 11, where Android shows none), and Advanced's "Now" shows from it the same window, read at each screen-on and kept by Android, not by Datapavan (ADR 0047, decision 3; BH2); the clipboard's line is not shown at all, since no screen of Android's shows a record of clipboard reads. The guide names the vendors' extra switches (Xiaomi's "USB debugging (Security options)", OPPO's and OnePlus's "Disable permission monitoring", Meizu's "Flyme payment protection", from Shizuku's setup guide, not the makers' own documents, which the guide says), tested where the lab has the phone; it asks for a computer the user trusts and ends with revoking USB debugging authorisations. The same grant serves ADR 0059's later step (BH8). Nothing beyond `GET_APP_OPS_STATS` is asked: never `DUMP`. **As built (2026-12-27, ADR 0060's amendments of 2026-12-26 and 2026-12-27, which decide where this row says otherwise):** a yes in the app after the grant, and a way to stop without a computer; on Android 10 an app is named only once its recording is over, by Android's record alone, since its list leaves out a recording that joins a running one; the calls' and the wake word's records are never read; Android's list of the past 24 hours is not shown under the profile yet. Run on the Android 10 to 16 emulators, reviewed, and run on the A40 (Android 11, 2026-12-28: none of 29 uses told as another app's); and on an emulator with Android 17 (2026-12-29); not yet on a phone with Android 17, on one whose two cameras run at once, or on another maker's phone with Android 12 or later. |
| BH4 | Android's count against the tunnel | What went outside the tunnel, in three parts, each as sure as it is (the maintainer, 2026-12-22 and 2026-12-23; [the spike's record](spikes/2026-12-bh4-byte-count.md), on the Android 10 to 16 emulators). **1. The apps the user left out** (ADR 0041): what each sent and received while the tunnel ran, as Android counted it, less what the tunnel carried for it, and from when to when; on every version, in the spike within 2.1 % of the server's count. **2. The stretches without the tunnel:** how long, always; and the least that all the apps the tunnel carries moved in it together, with no app named, where Android's count was read at both ends, as at a stop and a start by the user; after the network process died or Advanced was updated, the length alone. **3. While the tunnel runs, from Android 12 on:** "at least N of this app's traffic went around", built as a count in the engine alone and shown nowhere until its rule has held on a phone with Android 12 or later; until then, and on 10 and 11 for good, the view says that it does not tell this. No part says that nothing went around. Other users and profiles, and Android's own parts, are in no amount. On an old kernel that counts sent bytes high, part 1 says "about" and part 2 what was received alone. The engine counts, for each app, the least and the most that Android can have counted of every packet it read and gave to a flow. Android is asked at a start, a stop and a change of the apps left out, and once a minute while "Now" is open and an app is left out; never by a timer, and nothing wakes the phone. Under the profile, the readings and the amounts live in memory for the screen-on session. Done when the product's own statements hold against the server on the Android 10 to 16 emulators (`bytes-spike.yml`, its run of the product), and its strings are translated. |
| BH5 | ADR 0046's lab run and its flags | The lab run that ADR 0046 decision 4 set out, recorded in `docs/spikes/`: W3's ten-app session and an idle night on the A40 and the emulators, which set the "in use" grace, the floor of what counts as sending in "Now" and the summary, and the summary's window. Then the two flags of decision 4, by the rules of ADR 0061 decision 4 (amended 2026-12-23): every size on the app's page, and a mark from amounts the view gives, which start as choices and are fixed by weeks on a phone in daily use, the research lane's; each sentence naming the state it counts; the count of days with six hours or more and usage access; the minimal baseline of two stretches of 30 days, off by default; the opt-in flag notice, which counts the largest flags alone, each phone limiting itself (the maintainer, 2026-12-27, ADR 0046, decision 4); and the widget (decision 2 (b)), with their tests of ADR 0046 decision 6. Every flag on the lab run is explained in the notes. Under the profile the flags do not run, and the baseline, the flag notice and the widget are off (ADR 0046, decision 3; ADR 0047, decision 3). **As built (2026-12-27):** the marks, the baseline, the notice's count and the widget, with their tests. Not yet: the lab run on the A40 with its ten apps and its idle night, the battery of the widget and of the log's 30 days read again, and weeks on a phone in daily use. **Amended 2027-01-01:** 0.3.0 ships the grace of 30 seconds, the floor of 0 and the window of ten minutes as they started, chosen and not measured (ADR 0046, decision 4); the ten-app session comes before its tag, the idle night and the values after it. |
| BH6 | Traffic shapes and the destination split | A spike first, on the emulators and the A40, with lab apps of the project's: one that records and uploads voice frames over UDP and over TLS, one that uploads a photo-sized file, one that streams video and only acknowledges, one that sends small telemetry every second, and since 2026-12-23 a voice sender that falls silent, one of packets of 120 ms and a long download over QUIC. Then, per app and state, in memory: bytes and packets each way per second and their sizes; uploads split by kind of destination (analytics, advertising, profiling and the other εxodus categories of the tracker data, the app's own company by ADR 0020, no name seen, and "other destinations, not on the tracker list"); an upload that is kept up, stated by its rate and size only, for example "It kept sending for 6 min, mostly in small packets: about 8 a second, 24 kbit/s", never by what it may carry nor beside the microphone's use (ADR 0061, amended 2026-12-23; its constants stay open until real calls are measured). Which uploads are stated, and which are missed, is measured on the project's own lab apps only; how often it is wrong on real phones is not known until a research track measures it, and the release notes say so. The share of sent to received bytes stays in the guided check, where the user said the activity only receives (ADR 0025, decision 2). Against the app's own past, BH5's flags by kind of destination, with the numbers the ADR allows. In the spike, the statement comes for every voice session of the lab app within its window and five seconds more, and for none of the telemetry, video, download and idle sessions over a night, and every statement on W3's session and the A40's is explained. The added counters keep the network part within its memory budget and W2's CPU budget, measured on the A40. Under the profile nothing is kept: no comparison with the past; the statements that need no history show within the screen-on session and are cleared with it. **As built (2026-12-27; ADR 0061, "As built in 0.3.0", decides where this row says otherwise):** the bytes by place and state, the split read from them in "Now" and in an app's history, "it kept sending" with its line of limits, and the count for proxy-like behaviour with a code of each first hello, which nothing in a release reads. Not yet: the runs on the A40, the memory and CPU bars there, real calls, and the night of idle sessions. |
| BH7 | Apps that keep their own connection | A spike first, on the Android 10, 12, 15 and 16 emulators (17's image does not hold up on GitHub's runners, [ci-flakes.md](ci-flakes.md)) through a forced Doze night, with a lab app that keeps a WebSocket open and one that relies on the system's push service. Then "Now" states, as facts, that the app kept a connection open while it was not in use, with its destination, how long and until when, its rhythm and whose it is or, where it has none, that the server began some of its exchanges (never how many: on a messenger that is close to the number of messages that came in; the maintainer, 2026-12-23), and its bytes, kept in memory alone, what ended while the screen was off until the screen next goes off (the same day), stated after ten unbroken minutes, the time ending at the last exchange ([the spike's record](spikes/2026-12-bh7-own-connection.md)). "While you were not using the app" is said only where its notification could not show and it ran no foreground service, since a player, a map or a call may have been in use; that it ran one is said where it may not show notifications. An app's connections whose destinations are left out are followed each alone, and the longest of each route is told; the user's circumvention tool's are never. Google Play services and HMS Core are named as push services by their signature, and an app that says it can be one (UnifiedPush) as saying so. An app's page of the audit says, in both editions, which push services it is built for (read from its manifest) and whether its battery use is unrestricted. The words never judge it: messengers without Google's services and push services of the user's choice do this on purpose. In the spike, the lab app with its own connection is stated with its rhythm and the other is not. Basic shows the parts that need no network: built for the system's push service, and exempt from battery optimisation. Under the profile nothing is recorded: the fact shows in "Now" for this screen-on session only, behind Advanced's lock, its duration and keep-alives counted from the last clear and never from the connection's start; Basic's two facts are read from the phone each time. |
| BH8 | Android 10's later steps | ADR 0058's B, a stand-in address per lookup Android names no app for, decided in its own ADR from its prototype's runs on the Android 10 emulator and the A40's own runs (`auto` and `forced-all`), with the map's cap and its gate per lookup set from those runs, the network part's memory budget and W2's CPU budget checked by their gates on both; whether the network part restarts itself after its process dies is decided apart. ADR 0059's later step, the watcher of the ops, with the guided check and BH3's grant as the opt-in path. Both pass the checks of their ADRs on the Android 10 emulator, and the A40 where it applies. |
| BH9 | The transparency log | 0.3.0's APKs and data pack are logged to Sigsum before they are published, and each one's proof is published beside it as a file of its own. A proof cannot travel inside the file it proves, so it reaches the phone apart from it, as the transparency ADR decides: the file published beside each APK and pack, which the user can import on the page "Is this copy genuine?", or a later data pack that carries the proofs of the releases before it. Each edition checks, with no network, a proof it is given against the checksum of the other edition's installed APK, where it is installed, and of the pack it imports, against the submit key pinned in its code and a quorum of the witnesses of the policy the proof names, and says the result; its check of its own APK is shown as a sign (ADR 0040), since a copy checks itself; until a proof has arrived, it says that none has. Basic on Google Play is signed by Google, so its own bytes are not the ones logged: its page says so and points to its code transparency (ADR 0057), and it checks Advanced's. The website says, step by step, how to check an APK pulled from the phone with `sigsum-verify`, and names the Verifier's second phone among the checks that hold against changed code (ADR 0062). A monitor, outside the app, reads the logs four times a day for every submit key the app has pinned and opens an issue for any entry not in the project's list of published files. A proof altered by one byte, one from another key, one for other bytes, one with one witness only and one whose inclusion path is cut fail in a test, every verdict compared with `sigsum-verify`'s, and a proof for the other edition's bytes fails against a changed copy of it. |
| BH10 | The phone's own software and the operator, in both editions | Went out in 0.2.2, in three units; what waits for the lab comes after it. [ADR 0050](decisions/0050-operators-and-sim-cards.md), decisions 1, 3 and 4: the apps installed by the phone's own software, with the installer, the package that ran the install and the date, as their own finding in place of "Not from a known app store"; the SIM's operator, read when its card is shown; the page "Your number and your SIM", in the app and on the website; and in Advanced, operator and maker apps' traffic marked by how the app came, with a line over the history of an app that came with the phone. No new permission. Decision 1 ships only once the lab's rows of ADR 0050's item 1 exist: those for a store, the package installer and adb come first, on the emulators and the A40, and the rule is fixed against them only; the rows for an agent's installs with a lab SIM and after a factory reset wait for both, and the release notes say so. Checked on the emulators and the A40. The SIM Toolkit's name and the carrier apps a SIM switched on wait for the lab's measurements with a lab SIM. |
| BH11 | The 0.3.0 release | The battery test runs W9's four windows on the Galaxy A56 with the signed release candidate, and its two pairs are read as W9 set them; the new work's own cost is measured on the A40, the same workload with BH2, BH6 and BH7 off and on, below a tenth of the network part's own share. A way in the app to say that a finding is wrong (ADR 0039, gate 7), on every fact 0.3.0 adds: built on 2026-12-28 as one line on the pages that say what Datapavan found, in both editions, and one page that says what to write, where, and from which phone not to; Datapavan itself writes, opens and copies nothing. Its checks ran on the emulators of every version from 28 December on, and its words of care wait for native readers (gate 4). The TalkBack walk of every screen (gate 9). The strings are translated and reviewed in eight languages (ADR 0030), held to ADR 0025's list; the sensor log's strings, which tell people someone may be recording them, are care and safety texts under gate 4, which stays unmet in each language without a native reader. Before the release, a small comprehension check of the sensor and shape strings with about five people, run as ADR 0046 decision 6 item 11 sets out (consent, no personal data, a test phone of the project's), changes the English where people misread them or were afraid; the full test of March 2027 stays (the maintainer, 2026-12-15). The release notes name each gate not met, with its plan, gates 3, 4 and 8 among them. |

The order: BH1 first, and the four ADRs above. The spikes of BH2, BH4 and BH7 run side by side, since each needs only
the emulators, the A40 and the project's own lab apps; BH5's lab run comes with them. BH3's spike follows BH2's, whose
lab app it uses; BH6 follows BH2 and BH5; BH8, BH9 and BH10 run beside them, since none needs the others. BH11 comes
last. Sessions with popular apps run on emulators with test accounts, and on the A40 under its lab's rules, so that no
one's personal data enters a test log.

**One switch beside the milestones: "Only Oblivious DoH"** (the maintainer, 2026-12-24; built on 2026-12-26). Off by default.
While it is on, the names that Datapavan looks up, for apps that go directly and for itself, go by Oblivious DoH alone, directly
or through the user's tool, and never by a way whose operator sees both the phone's address and the names. The names of the
tool's and of WireGuard configurations' servers are no exception, and on Android 10 every app's lookups go so, also beside a
tunnel ([ADR 0058](decisions/0058-lookups-android-names-no-app-for.md), decision 3). Its cost stands beside it: on a network that
lets no relay through, those apps get no names, so most of them do not work there, nor does a tool or a tunnel that knows its
server only by name. The way back is a pause of an hour at most, which the user taps where names have no answer, and which ends
sooner once Oblivious DoH answers or the network changes. [ADR 0042](decisions/0042-dns-of-apps-that-go-directly.md), "Only
Oblivious DoH", says who sees what of each lookup, and how it is held. Done when its emulator check
(`scripts/verify-dns.sh`, step 5b) has passed on each Android version of the dns shard, and its strings are translated.

Besides each milestone's "done when", 0.3.0 passes the release gates of [ADR
0039](decisions/0039-release-gates.md). Both editions stay previews until an independent review and the test with real
users, and the notes name each gate not met. The comprehension test of ADR 0046 (decision 6, item 11) covers 0.3.0's
words on sensors, shapes and connections with the test of March 2027; before 0.3.0's release a small check with about
five people comes first (BH11), and the strings change again after the full test.

**Not in 0.3.0:**

- **Ranges for kinds of app from the lab,** and comparing a user's numbers with them: their ADR is drafted, and they
  wait for the lab's phones that count with eBPF, its capture point, the legal review and the makers' comments
  ([LAB.md](LAB.md)).
- **Naming what an upload carries,** voice or anything else: the shapes are stated by rate and size, and any label
  of kind waits for a research track that measures its error.
- **Proxy-like behaviour flagged** (W8, part 2b): its counting comes with BH6, and its flag waits for the thresholds
  from labelled sessions of ordinary apps on the A40 and of proxy SDKs, and for the maintainer's word.
- **TLS fingerprints of client libraries** as something the user sees: the engine may compute a fingerprint of each
  connection's first TLS message for the lab and for other features, and naming a library to the user waits for a
  research track.
- **The SIM Toolkit and the carrier apps a SIM switches on** (ADR 0050, decision 2): after the lab's measurements with a
  lab SIM.
- **A sensor log in Basic that runs while Basic is closed:** Basic keeps no long-running service; it shows what is in use
  while it is open, and, with the optional mode, Android's record of each app's last use.
- **Android's history of microphone and camera use:** closed to an installed app's plain call; the one way in the
  register's rows found, an app that holds the grant and instruments itself on Android 11 to 16, is not used, and the
  build refuses it (ADR 0060, amended 2026-12-22). A proposed fix for Android is the register's, not this release's.
- **Fuller blocking** (the milestone v0.3, "Guard").

## 14. Decisions

Each decision is recorded in full, with context and consequences, as an ADR in
[decisions/](decisions/README.md). This table is the summary.

| ADR | Decision | Status |
|---|---|---|
| [0001](decisions/0001-apache-2-licence.md) | Apache-2.0 licence | Accepted |
| 0002 | Not used | – |
| [0003](decisions/0003-minimum-android-10.md) | Minimum Android version 10 (API 29) | Accepted |
| [0004](decisions/0004-ui-languages-and-rtl.md) | UI languages, eight with ADR 0030; RTL from the first commit | Accepted |
| [0005](decisions/0005-english-documentation.md) | Documentation in English only | Accepted |
| [0006](decisions/0006-rust-engine-unsafe-forbidden.md) | Rust engine with `unsafe` forbidden; separate JNI crate | Accepted |
| [0007](decisions/0007-direct-jni-over-uniffi.md) | Direct JNI instead of UniFFI | Accepted |
| [0008](decisions/0008-gradle-dependency-verification.md) | Gradle dependency verification, generated from an empty Gradle home | Accepted |
| [0009](decisions/0009-no-automatic-jdk-download.md) | Gradle daemon pinned to JDK 21, no automatic JDK download | Accepted |
| [0010](decisions/0010-cuneiform-brand-marks.md) | Old Persian cuneiform signs as brand marks | Accepted |
| [0011](decisions/0011-m1-test-devices.md) | M1 tested on emulators and the Galaxy A40 only | Accepted |
| [0012](decisions/0012-packet-engine.md) | Packet engine for the local VPN: Android's own TCP stack through rewritten addresses, in Rust | Accepted |
| [0013](decisions/0013-github-as-home.md) | GitHub as the only home, not Codeberg | Accepted |
| [0014](decisions/0014-v0.1-permissions.md) | Permissions for v0.1 "Audit" | Accepted |
| [0015](decisions/0015-dataset-licences.md) | Licences of bundled datasets | Accepted |
| [0016](decisions/0016-no-user-data.md) | No data from users; learning happens in the lab | Accepted |
| [0017](decisions/0017-data-pack-format.md) | Data packs in signify's format, checked with ed25519-compact | Accepted |
| [0018](decisions/0018-app-signing-certificates.md) | Official signing certificates of VPN, proxy and circumvention apps | Accepted |
| [0019](decisions/0019-traffic-sharing-remote-support-sdks.md) | Traffic-sharing, remote-support and screen-recording SDKs | Accepted |
| [0020](decisions/0020-same-company-trackers.md) | Trackers from the app's own company group | Accepted |
| [0021](decisions/0021-service-dependent-capabilities.md) | Tracker capabilities that need a service the phone lacks | Accepted |
| [0022](decisions/0022-network-use-and-unused-apps.md) | Network use per app and apps not opened, from Android's own records | Accepted |
| [0023](decisions/0023-maker-software-and-system-keys.md) | The phone maker's software and leaked system keys | Accepted |
| [0024](decisions/0024-fake-copies-of-datapavan.md) | Fake copies of Datapavan | Accepted |
| [0025](decisions/0025-guided-check-and-traffic-facts.md) | The guided check of one activity, and two traffic facts that need no comparison | Accepted |
| [0026](decisions/0026-remediation-plan-v0.1.md) | The remediation plan's part for v0.1 | Accepted |
| [0027](decisions/0027-app-structure-and-settings.md) | The app's structure and settings | Accepted |
| [0028](decisions/0028-ranges-for-kinds-of-app-from-the-lab.md) | Ranges for kinds of app, from the project's lab | Accepted |
| 0029 | Not used | – |
| [0030](decisions/0030-more-languages-reviewed-by-independent-models.md) | Spanish, Russian, Chinese and Arabic at launch, reviewed by independent models | Accepted |
| [0031](decisions/0031-datapavan-basic-on-google-play.md) | Datapavan Basic on Google Play: its own package and key | Accepted, being built |
| [0032](decisions/0032-expert-tool-for-preinstalled-apps.md) | An expert tool of Datapavan's own for preinstalled apps | Proposed |
| [0033](decisions/0033-organisational-edition-beside-a-suite.md) | The organisational edition beside a device-management suite | Accepted, not built yet |
| [0034](decisions/0034-network-permissions.md) | Permissions for Advanced's network part: seven, one only on Android 10 and 11, one only on 17 and one granted only over USB, and the build's allowlist | Accepted |
| [0035](decisions/0035-wireguard-upstream.md) | WireGuard upstream: GotaTun's protocol core in the engine, raw packets forwarded | Accepted |
| [0036](decisions/0036-ip-to-organisation-dataset.md) | The IP-to-organisation dataset: DB-IP Lite, checked against iptoasn | Accepted |
| [0037](decisions/0037-connection-log-storage.md) | The connection log: records sealed one by one, a key for each day, readable only on an unlocked phone | Accepted |
| [0038](decisions/0038-dns-of-chained-apps.md) | DNS of chained apps: stand-in addresses, names to the tool | Accepted |
| [0039](decisions/0039-release-gates.md) | Release gates, previews before an independent review, and what 1.0 means | Accepted |
| [0040](decisions/0040-own-safety-in-an-untrusted-environment.md) | Datapavan's own safety in an untrusted environment | Accepted |
| [0041](decisions/0041-visibility-and-coexistence.md) | What other apps see of Datapavan Advanced, and working beside every app | Accepted |
| [0042](decisions/0042-dns-of-apps-that-go-directly.md) | DNS of apps that go directly: Oblivious DoH, several jurisdictions | Accepted, with open questions |
| [0043](decisions/0043-release-integrity-and-repository-controls.md) | Release integrity, repository controls and continuous fuzzing | Accepted |
| [0044](decisions/0044-udp-mapping-and-budgets.md) | UDP mapping, budgets for each app, and the engine's smaller gaps | Accepted |
| [0045](decisions/0045-three-editions-of-one-app.md) | Three editions of one app: Basic, Advanced and Enterprise | Accepted |
| [0046](decisions/0046-live-activity.md) | What apps sent while the user was not using them, shown live | Accepted |
| [0047](decisions/0047-profile-for-phones-that-may-be-searched.md) | A profile for phones that may be searched: nothing of use kept | Accepted |
| [0048](decisions/0048-lab-probe-of-android-gaps.md) | A lab probe of where stock Android leaves privacy tools blind or exposed | Accepted |
| [0049](decisions/0049-signing-keys-of-the-editions.md) | A signing key for each edition, ready to rotate, backed up on encrypted sticks | Accepted |
| [0050](decisions/0050-operators-and-sim-cards.md) | Mobile operators and SIM cards: what the phone installed, what the SIM can do, what to tell users | Accepted |
| [0051](decisions/0051-two-lanes-and-an-analysis-machine.md) | Two lanes of work, and an isolated machine for suspect apps | Accepted |
| [0052](decisions/0052-apps-built-in-proxies.md) | Apps' built-in proxies named: read from the connection, or inferred with substitution | Accepted |
| [0053](decisions/0053-tracker-blocking.md) | Tracker blocking: hosts graded by what they do, the same in every app, refused before a byte leaves, undone in one tap | Accepted |
| [0054](decisions/0054-android-labels-read-from-the-phone.md) | Android's own labels, read from the phone | Accepted |
| [0055](decisions/0055-an-odoh-relay-of-the-projects-own.md) | An Oblivious DoH relay of the project's own, and a bounded exception to ADR 0016 | Proposed |
| [0056](decisions/0056-the-phones-identity-in-the-audit.md) | The phone's identity in the audit | Accepted |
| [0057](decisions/0057-code-transparency-on-google-play.md) | Code transparency for Datapavan Basic on Google Play | Accepted |
| [0058](decisions/0058-lookups-android-names-no-app-for.md) | Lookups Android names no app for | Accepted |
| [0059](decisions/0059-special-access-android-10-cannot-read.md) | Special access Android 10 does not let the audit read | Accepted |
| [0060](decisions/0060-sensor-log-and-the-usb-grant.md) | The sensor log, and Android's record of each app's last use through a grant made once over USB | Accepted |
| [0061](decisions/0061-traffic-shapes-and-the-destination-split.md) | Traffic shapes and the split by kind of destination | Accepted |
| [0062](decisions/0062-transparency-log-of-releases.md) | The transparency log of releases: Sigsum, proofs delivered apart, checked on the phone with no network | Accepted |
| [0063](decisions/0063-the-websites-news.md) | The website's news: what becomes an item, how often, how it is corrected, and how it is shown | Accepted |
| [0064](decisions/0064-findings-in-other-makers-apps.md) | Findings in other makers' apps: who is told, and when they are published | Accepted |
| [0065](decisions/0065-stand-ins-for-lookups-android-names-no-app-for.md) | A stand-in address for each lookup Android names no app for | Proposed |
| [0066](decisions/0066-android-10s-lost-descriptors.md) | Android 10's lost descriptors: what is still asked of it, and until when | Accepted |
| [0067](decisions/0067-internet-per-app.md) | Internet per app: allowed, only while you use it, or not at all, refused before a byte leaves | Accepted |
| [0068](decisions/0068-asking-an-apps-maker-what-was-sent.md) | Asking an app's maker what was sent: one letter, which the user sends | Accepted |
| [0069](decisions/0069-the-last-seven-days.md) | The last seven days: a page that says first what it did not see | Accepted |
| [0070](decisions/0070-apps-installed-from-now-on.md) | Apps installed from now on: the user's choice of internet holds from an app's first packet | Accepted |
| [0071](decisions/0071-the-verifier.md) | The Verifier: a second phone checks what this phone's hardware says | Accepted |
| [0072](decisions/0072-a-providers-wireguard-file.md) | A provider's WireGuard file: a shorter way in, and the copy left behind | Accepted |
| [0073](decisions/0073-what-datapavan-saw-of-an-app.md) | "This app does not work" says what Datapavan saw: whether data came back, and never why not | Accepted |

## 15. Names

- **Datapavan:** Old Persian *dāta* "law" + *pāvan* "protector" (as in *xšaçapāvan*, "protector of the realm"; the Median form of that title, *\*xšaθrapāvan-*, gave Greek *satrápēs* and English *satrap*). The compound is coined from two attested elements: "protector of the law" in Old Persian, and "data protector" when read in English.
- **Visadahyu:** "of all nations", from Xerxes' inscription on the Gate of All Nations at Persepolis (XPa: *duvarθim visadahyum*).
