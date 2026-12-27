# Distribution channels

Status: Datapavan Basic and Datapavan Advanced 0.2.2, tagged on 2026-12-26, are out on GitHub Releases and the website since 2026-12-27, both as previews, after 0.2.1 on 2026-12-13; Datapavan Basic 0.1.2, the first release for everyone, came out on 2026-11-07, after the pre-releases 0.1.0 and 0.1.1. F-Droid is asked after about 2027-01-28; IzzyOnDroid is not asked (below). [RELEASE.md](RELEASE.md) says how a
release is made and signed; this file says where it goes and what each channel needs. From 0.2.0 a release holds two
editions, Datapavan Basic and Datapavan Advanced, under one tag, each signed with an offline key of its own (ADR 0049).
Every channel but Google Play carries the same APK of an edition, signed with that edition's key, so a user can move between them and
every copy can be checked against its edition's one published fingerprint (ADR 0024). Google Play carries Basic alone,
signed by Google (ADR 0031). From 0.2.1 both editions are published as previews, with no GitHub pre-release flag, so
that Obtainium's default still finds them (the maintainer, 2026-11-30).

## Order

1. **GitHub Releases**, the source of every other channel: each edition's signed APK, `SHA256SUMS`, the release
   notes and their signify signature (RELEASE.md, steps 5 to 7).
2. **The website**, `datapavan.org/download/`: the same signed files from a server that keeps no access log.
3. **F-Droid**, which builds from source and needs a reviewed merge request. Its inclusion policy
   asks for at least three months of active development (Quality, point 6); Datapavan's began on
   2026-10-28, so the request goes in after about 2027-01-28, with the recipe at the release of that
   time. Decided by the maintainer on 2026-11-08.
4. **Obtainium**, which needs nothing from the project: users add the repository's URL and get the
   releases from GitHub. The README says how.

Accrescent comes later, once it accepts new developers again. Google Play has Datapavan Basic under a package
of its own, `org.visadahyu.datapavan.lite`, signed by Google ([ADR 0031](decisions/0031-datapavan-basic-on-google-play.md),
[ADR 0045](decisions/0045-three-editions-of-one-app.md)), in a closed test since 2026-11-30: 0.1.3-ct1 first, then
0.2.0-ct2 on 2026-12-09. Basic 0.2.2, out on the channels above, comes to Google Play later (0.2.0 was tagged and never released).

## GitHub Releases

- Tag `v<version>`, not signed: the signed `notes.txt` names its commit ([RELEASE.md](RELEASE.md)). From 0.2.0 the
  release holds both editions' APKs, the data pack, `notes.txt`, `notes.txt.sig`, `SHA256SUMS` and each edition's
  SBOM, and the README and website carry each edition's certificate's fingerprint. Its text is the notes' text, with
  the preview and the release gates not met named (ADR 0039).
- The APK's file name carries the edition (ADR 0045; the maintainer, 2026-11-14): `datapavan-basic-<version>.apk`
  and, from 0.2.0, `datapavan-advanced-<version>.apk`, built from the same commit at the same version. The
  published 0.1.2 keeps `datapavan-0.1.2.apk`, which its signed notes and `SHA256SUMS` name.
- The names are fixed, since F-Droid's `Binaries` line and Obtainium find the APK by name: the recipe's
  `Binaries` names Basic's APK, and its 0.1.2 build names `datapavan-0.1.2.apk` in a `binary` line of its own.

## IzzyOnDroid

Not asked for now. Its App Inclusion Policy (read on 2026-11-08) sets rules on how an app's code is
written that Datapavan does not meet, so a request would be refused. IzzyOnDroid has also moved its
requests from GitLab to Codeberg.

## F-Droid

- **Recipe:** [fdroid/org.visadahyu.datapavan.yml](fdroid/org.visadahyu.datapavan.yml), for `fdroiddata`,
  in the form `fdroid rewritemeta` writes, which keeps no comments; the reasons are here. The commit in
  angle brackets exists only after the release.
  - **`sudo`:** `build-essential`, since F-Droid's build server has no C compiler, and installing
    cargo-ndk builds crates whose build scripts need one. It needs no JDK step: the build server runs
    Debian 13, whose default JDK is 21, as Gradle's daemon criteria require (ADR 0009).
  - **`srclibs` and `prebuild`:** rustup comes from F-Droid's pinned source library. rustup 1.28 no
    longer installs a project's toolchain on first use, so `rustup toolchain install` installs the
    one in `rust-toolchain.toml`. cargo-ndk is pinned as in CI.
  - **`scandelete`:** F-Droid's scanner refuses binary files in the source, the fuzzing seeds and a
    test DEX file, and a `package.json` without a lock file: the Shamir library vendored for the offline
    key ceremony (`scripts/vendor`, found by the image build on 2026-12-03). None is needed to build the
    app, so they are deleted from the build tree.
  - **`Binaries` and `AllowedAPKSigningKeys`:** F-Droid publishes the project's own signed APK when
    its build matches the one on GitHub Releases, so both channels carry the same key (ADR 0024).
    `Binaries` names `datapavan-basic-%v.apk`; the 0.1.2 build's `binary` line names the file published
    before the editions. Advanced gets a recipe of its own (ADR 0045).
  - **No submodule:** Basic does not carry the organisation table, so its recipe does not take the submodule
    `data/asn-table`; Advanced's does.
- **Advanced's recipe:** [fdroid/org.visadahyu.datapavan.advanced.yml](fdroid/org.visadahyu.datapavan.advanced.yml)
  (ADR 0049), from the same tag. Before it is filed, `scripts/fdroid-image-build.sh` builds Advanced from it, as the
  commit holds it, in F-Droid's image beside CI's and the local builds (ADR 0043); filed after about 2027-01-28, with Basic's.
  - **`submodules` and `scanignore`:** Advanced's organisation table comes from its own data repository,
    pinned as the submodule `data/asn-table` (ADR 0036); the build holds it to the SHA-256 in
    `data/dbip-asn/SOURCE`, and a release build without it stops. The table is binary data, not code, made by
    `data/dbip-asn/update.py` from DB-IP's public file, so the scanner is told to pass it rather than delete it:
    Advanced needs it.
  - **`gradle`, `gradleprops` and `output`:** Advanced keeps a Gradle task history of its own in `.gradle-advanced`,
    and `android/app/build.gradle.kts` refuses an Advanced build whose project cache directory is another. The first
    `prebuild` line sets it in `android/gradle.properties` (`org.gradle.projectcachedir`, which Gradle reads as it
    reads `--project-cache-dir`), `gradleprops` gives the edition, and `output` names the APK, which Advanced writes
    under `build-advanced/`. This form built Advanced in F-Droid's image on 2026-11-30 (below), from a recipe the image
    build then made from Basic's. Advanced's own recipe now has the same lines, and has not yet been built as filed.
  - **`AllowedAPKSigningKeys`:** Advanced's own certificate (ADR 0049, decision 1), added in the commit that
    publishes it; `scripts/check-keys.py` refuses a key here before `keys/datapavan-advanced-release.pem` exists.
  - **Its store texts:** none in `fastlane/` yet. Its changelog is `docs/changelogs/advanced/<versionCode>.txt`,
    in the release notes and the GitHub release only, until reading how fdroidserver takes a second app's texts from
    one repository decides their place.
- **Checked on 2026-11-05:** `main` (`121ca38`) was built with this recipe and `fdroid build
  --on-server` in F-Droid's build server image (`registry.gitlab.com/fdroid/fdroidserver:buildserver`,
  Debian 13). Its unsigned APK was identical to `scripts/reproducible.sh`'s two builds on the
  development computer, SHA-256 `88470c1e47359056a180143a76df6bfd7b751cd5561f321ba2a942a125f0a163`.
  The NDK, the same revision, was mounted from the development computer, and everything else was
  fetched fresh. `fdroid lint` raised nothing that applies outside the test setup.
- **Checked on 2026-11-30, before the rebase onto `6004490f`:** `130bd39`, a commit never published and on no
  branch now, both editions, with that day's `scripts/fdroid-image-build.sh` in the same image (created
  2026-10-21), fdroidserver at a pinned commit and the pinned NDK r30 zip, each edition in a container of its own,
  none of the development computer's toolchains mounted, on the development computer's Docker. Basic `89630df8…` and
  Advanced `3878f09c…`, with its organisation table, were identical to `scripts/reproducible.sh`'s builds and to
  `scripts/release-build.sh`'s in a clean clone with the submodule (`scripts/compare-hashes.py`). To run again on the
  release commit, where the script now uses the image by its digest, reads each edition's recipe from the commit
  (Basic's without the submodule), and writes BUILDINFO.
- **How to repeat it:** clone `fdroidserver`, put the recipe (with `Repo:` pointing at a checkout and
  a real `commit:`) and fdroiddata's `srclibs/rustup.yml` in a directory with `config.yml`, and run in
  the image: `fdroid fetch_srclibs <appid>:<code>`, then `fdroid build --on-server --no-tarball
  <appid>:<code>`.
- **Anti-features:** none expected for Basic, which has no network access, no tracking and no non-free
  dependencies. Advanced's are read with its recipe before it is filed.

## Obtainium

Nothing to submit. The README's section on checking a copy names the repository's URL and the
fingerprint to compare after the first install, since Obtainium checks updates against the installed
key. From 0.2.0 a release holds two APKs, so the README and the website give each edition's APK filter:
`datapavan-basic-.*\.apk` for Basic and `datapavan-advanced-.*\.apk` for Advanced. What Obtainium does for someone who
added the repository for 0.1.2, whose APK was `datapavan-0.1.2.apk`, has not been tried yet.

## The website

datapavan.org is plain files in `docs/site`, built with a pinned Hugo from `site/` ([site/README.md](../site/README.md)):
the main page, news and privacy policy in every language. `scripts/check.sh` fails if the
two differ, if a page has a script or loads anything from another server, or if a first load is over about 200 KB.
For search engines it has `robots.txt`, one sitemap, a canonical address on every page and an IndexNow key; Google
Search Console and Bing Webmaster Tools hold the domain ([site/README.md](../site/README.md), "Search engines").

## Store texts and images

`fastlane/metadata/android/<locale>/` holds, for en-US, fr-FR, de-DE, es-ES, ru-RU, zh-CN, ar and fa-IR:

- `title.txt` and `short_description.txt` (80 characters at most);
- `full_description.txt`;
- `changelogs/<versionCode>.txt` (500 characters at most);
- `images/phoneScreenshots/1.png` to `6.png`, taken on an emulator with apps of our own (`scripts/store-scene.sh`, then
  `scripts/smoke.sh` and `scripts/store-images.sh`), so that they name no one else's app. The website uses three of them.

`en-US/images/icon.png` serves every language. `scripts/store-images.sh` makes the images again.
