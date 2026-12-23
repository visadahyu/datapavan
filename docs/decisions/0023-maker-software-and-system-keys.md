# 0023. The phone maker's software and leaked system keys

- Status: Accepted
- Date: 2026-10-31
- Decided by: mehdashti
- Amended by the maintainer on 2026-12-22, on BH10's measured rows and their review (decision 6, the Consequences and the
  accepted limits; «بله، هر دو», "yes, both", to the coordinator's proposal of the levels; the section "Amended by the
  maintainer on 2026-12-22").

## Context
Every Android phone has a *platform key*: the certificate that signs the package `android`, the
framework itself. Apps signed with the same key receive the framework's signature permissions, and
those that share the user ID `android.uid.system` run as the system. The phone's maker decides which
apps get this key. Datapavan wants to show the maker's software, and to warn where the key itself
cannot be trusted.

A reading of two devices on 2026-10-31, and a review of AOSP, Google's partner disclosures, research
on preinstalled software and the tools that list it, found:
- **The key is easy to read and widely used.** On the A40 (Samsung, Android 11), 254 of 473 system
  packages and 6 apps from Samsung's and Google's stores are signed with the platform key. On the
  Android 17 emulator, 58 of 267 system packages are. Package names and the system flag alone do not
  tell these apart.
- **The key says who shipped an app with system rights, not who wrote it.** Makers sign third-party
  code with it (an update service has been seen under 60 different makers' keys), sign some of their
  own apps with other keys, and on Pixel phones Google's apps use Google's app keys. Certificate
  subjects are self-asserted: "CN=Samsung Cert" names two different keys, and over a hundred
  certificates in one study just say "Android".
- **Some platform keys are public or leaked.** AOSP's test keys, including a platform test key, are
  public; Google's compatibility tests fail a certified device that ships them, but uncertified phones
  and custom systems do, and the build tag `test-keys` is only a hint. In November 2022 Google's
  Android Partner Vulnerability Initiative published ten platform certificates that had signed
  malware, from Samsung, LG, MediaTek and smaller makers. **The A40's platform certificate is one of
  them** (the SHA-256 and the serial number match), and public crowd data shows Samsung still using it
  on phones up to Android 17. The emulator's key is Google's private development key, not a public
  one.
- **What a leaked key allows depends on the Android version.** Up to Android 14, an app installed
  from a file and signed with the phone's leaked key can run as the system and take the framework's
  signature permissions without asking. Android 15 and later block that for apps outside the system
  image, but on every version such an app can pose as an update of a preinstalled app signed with the
  same key and keep that app's rights. Samsung's own store apps still carry the leaked key, so a match
  alone is not malware.
- **No consumer tool checks keys.** Debloaters, App Manager, εxodus and TrackerControl go by package
  name and the system flag; their lists are GPL or AGPL. Google checks partner images and Play Protect
  scans in the cloud. One crowd database groups keys by maker the same way, without a licence.
- **Research on maker software:** system apps of Samsung, Xiaomi, Realme and Huawei send persistent
  identifiers and, for most, the list of installed apps, and declining the options during setup does
  not stop it (Liu, Patras and Leith, 2023). No study tested how people read a label such as "made by
  your phone's maker".

The research behind this record is kept in the maintainer's private repository.

## Decision
1. **The platform key is read on the phone.** Datapavan reads the signing certificate and its history
   of the package `android` and tests every app against it. It ships no list of makers' platform keys
   for this.
2. **Each app gets separate facts, not one verdict:**
   - its signer: this phone's system key, a maker's key recorded in `data/owners` (ADR 0020), another
     recorded company, or not known;
   - its origin: the system image, an updated system app, or installed later, with the installer;
   - whether it runs as the system user;
   - whether it has an icon in the app drawer, or is a part of the system.

   An app signed with the system key says so, and what it means: the phone's maker shipped or
   approved it with system rights, and it may still be another company's code. The words "safe",
   "bloat" and "needed" are not used.
3. **The maker is named from evidence.** A key recorded in `data/owners` names its company, from the
   makers' own Digital Asset Links files at grade 1, as ADR 0020 does for publishers; those apps then
   count for the same-group notes. Otherwise the page says "the phone reports its maker as X"
   (`Build.MANUFACTURER`).
4. **Keys that cannot be trusted are named in `data/system-keys`** (CC0): AOSP's public test keys,
   Google's development keys, and the ten certificates of Google's 2022 disclosure, each with its
   source, the source's SHA-256 and the date. Only fingerprints that a source states or that are read
   from the certificate files are recorded; the files are downloaded with the maintainer's approval.
5. **Phone-wide findings:**
   - the system key is a public test key: high. Anyone can make an app that this phone trusts as part
     of the system;
   - the system key is on the leaked list: medium. The maker kept using a key that has signed malware,
     and the page says what that allows on this Android version and to install apps only from the
     maker's store and Google Play;
   - a Google development key: a note that the system was built for development, as emulators are.
6. **App findings:**
   - an app signed with a leaked or public test key, of this phone or another, that was installed
     later or updated from a source other than the maker's store or Google Play: high;
   - the same from the maker's store or its own installers or Google Play, or put there by the phone's own setup
     (signed with this phone's own system key, with nothing on record of its install, and something that supports the
     setup): a note, because the maker still signs its apps with that key. A store is believed as the app that ran the
     install, where Android names it (Android 11 and later), never as the installer of record, which is only a name
     (amended 2026-12-22);
   - the same where the source is open: Android names no app that ran the install and the record names one of these stores,
     or nothing is on record and nothing supports the setup (amended 2026-12-22). The page says what is recorded and what
     cannot be told, and on Android 11 and later that an update from the store settles it. By whose key it is: medium for a
     public test key or another maker's leaked key, which this phone's store has no reason to carry; low for this phone's
     own leaked key on an app installed later; a note on an update of an app that came with the phone, counted in one line
     on the phone's own finding. None of them makes a card in the plan. Samsung's own installers are its Galaxy Store, its update center
     (`com.samsung.android.app.updatecenter`) and its OMC agent (`com.samsung.android.app.omcagent`), the last two
     added on 2026-12-01 (see Consequences); an app from them is no unknown source either. (The setup case comes from the
     build, which found three such Samsung apps on the A40 on 2026-10-31. Until 2026-12-22 this record said that an app
     installed from a file always has an installer. The lab's rows disprove it: an install over adb leaves none on Android
     10 to 13, and an app whose installer was uninstalled has none on any version.)
   - an app installed later and signed with this phone's system key, which is not leaked: a note.
7. **Nothing of the maker's is to be removed by default.** Where research shows what a maker's
   software sends, the page cites it with the vendor, model and year, and the remediation plan
   prefers the maker's own privacy settings, saying that they reduce collection but may not stop it.

## Consequences
- The Galaxy A56 (Android 16, 2025) carries the same leaked key (same SHA-256 and serial number, read
  on 2026-10-31), so the leak is not limited to old phones.
- On the Galaxy A56 (Android 16), read on 2026-12-01: Bixby and its voice wake-up are updated over the system image,
  and Calendar and Clock installed after it, by Samsung's update center, and Samsung Kids by its OMC agent, all signed
  with the leaked platform key. Basic 0.1.3-ct1, on Google Play's closed test, took neither installer for Samsung's and
  called each "different from the official app" (high), and Calendar and Clock an unknown source; both installers now
  count as Samsung's own, on Samsung phones only.
- On the A40, the overview reports the leaked system key, and Samsung's six store apps signed with it
  get a note, not a warning. The emulator gets the development-key note. (Amended 2026-12-22: a note where Android names the
  store as the app that ran the install; low where it names nobody, as for an app Android 10 installed and no store has
  updated since. Which of the six are so is not read yet.)
- Before it is built:
  - the nine AOSP certificate files (about 2 KB each) and Google's development-key files from the
    compatibility tests (about 1 KB each) are downloaded, with the maintainer's approval;
  - the ten fingerprints are copied from Google's disclosure and checked against the A40.
- The checks are tested on the A40, on the emulator, and with a test app signed with AOSP's public
  test platform key, whose private half is public (its download also needs approval).
- Accepted limits:
  - an ordinary app cannot read privileged status, the partition an app came from, or the factory
    version of an updated app;
  - the installer of record is only a name, which an install over adb sets to any app; the app that ran the install is
    known from Android 11 on, and on Android 10 nothing tells it (amended 2026-12-22);
  - a key match is evidence about the signer, never proof of what the app does.
- Makers' own keys and statements about their software grow in `data/owners` and in later research.

## Amended by the maintainer on 2026-12-22: a store that is only on record does not settle a leaked key

«بله، هر دو» ("yes, both"), to the coordinator's proposal of the levels here and in [ADR
0050](0050-operators-and-sim-cards.md), on BH10's 112 rows of what Android 10 to 16 record of an install
([the spike's record](../spikes/2026-12-bh10-install-sources.md)) and the review of the code built on them. Drafted with AI
help.

- **What the rows showed.** `adb install -i` puts any app's name on record as the installer. Google Play's or the maker's
  store's name there turned this record's high finding into a note, so an app put on the phone over USB and signed with the
  phone's leaked key could silence it. And "no installer" is not the setup's mark: an install over adb leaves none on 10 to
  13, and so does any install whose installer was uninstalled since.
- **What supports the phone's own setup:** the app was never updated, it came within an hour of the first of the phone's
  other apps that are not system apps, and on Android 13 and later no package source is kept for it. An install over adb
  within that hour passes for it. Whether Samsung's own setup leaves this is reasoned from the A40's three apps and not read
  on a phone.
- **What it costs.** Genuine apps of the maker's get a low finding, where 0.2.1 gave a note, on every phone of Android 10
  whose maker's key leaked, and after an update from 10 until a store updates each app. **The limit that stays:** on Android
  10 nothing tells who ran an install, so malware under the phone's own leaked key is low there, not high.
- **Not taken:** medium for all of them, which warns of many genuine apps on every such Samsung phone; a note for all, which
  leaves the disguised install as quiet as before.
- **A condition of the release:** a reading of a Samsung phone of Android 14 or later. If one of the maker's own installers
  that is not listed here ran an install, its app with the leaked key gets the high finding, which says to uninstall it,
  beside "Installed by the phone's own software".
