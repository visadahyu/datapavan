# Android's platform gaps: a guide to the dataset

This page is for someone who has the dataset and nothing else. It says what the files hold, what each column and each result word means,
how to check the numbers, and how to repeat a row. The [README](README.md) has the method in full, and the results as tables.

## What was measured

Stock Android, without root, leaves a privacy tool blind to some of what apps do, and exposes the tool to them. Each **behaviour** is one
such limit, stated as a public source states it. A small app of the project's own, the probe, checks it on each version of Android.

| `behaviour` | The question |
|---|---|
| `vpn-seen` | Can an app tell that a VPN is on, also when the VPN leaves that app out? |
| `appops-closed` | Can an app read what other apps did with their permissions? |
| `proc-net` | Can an app list the phone's connections? |
| `loopback` | Does traffic between two apps on the phone pass a VPN? |
| `indicators` | What does Android show when an app reads contacts, messages, pictures or the clipboard, or records sound? |
| `carried-by-system` | When a system service fetches something for an app, whose traffic does it look like? |
| `short-lived` | Can a VPN learn whose a connection was, when the app closed it at once? |
| `webview` | Whose traffic is a web page shown inside an app? |
| `one-vpn` | What happens to one VPN when another starts, and who can learn which app holds it? |
| `adb-trace` | Can a change made over adb be told from the same change made by the user? |
| `lockdown` | With "Block connections without VPN" on, what still leaves outside the VPN? |

## The files

| File | What it holds |
|---|---|
| `results.csv` | The dataset: one row for one behaviour (or one `part` of it) on one version |
| `ledger.csv` | One line for each event of an attempt since 2026-11-29: done, refused, failed, promoted into `runs/` and so on |
| `runs/` | The raw output of every published run, a directory each. Those of 2026-11-14 came before the registrations; the rows still taken from them are the `push` rows, which were not run |
| `M1-` to `M6-PREREGISTRATION.md` | What the runs were expected to show, and which would count, written before them. Later changes are dated in the text |
| `M3-CODE-PREDICTIONS.md`, `M4-CODE-PREDICTIONS.md` | What was predicted from Android's code before M3's and M4's runs, apart from their registrations |
| `m1-build.txt`, `m2-build.txt` | Which build of Datapavan Advanced, the VPN under test, observed the runs |
| `snapshots/` | The SHA-256 of `results.csv` and of every raw file, for each tagged version |

`results.csv` and `ledger.csv` are UTF-8, separated by commas, with double quotes around a value that needs them (RFC 4180). `-` means "does
not apply" or "none was taken"; no cell is empty.

## The columns of `results.csv`

| Columns | Meaning |
|---|---|
| `behaviour`, `part` | What was measured; `part` is `-` for a behaviour in one piece |
| `android`, `api` | Android's version, and its API level |
| `device`, `maker`, `maker_version` | `emulator`, or the phone's model, its maker and the maker's version of Android |
| `image`, `image_revision`, `archive_sha1`, `image_files_sha256`, `emulator` | Which system image ran, and in which version of the emulator |
| `fingerprint`, `security_patch`, `play_update`, `resolver` | The build of Android: its fingerprint, its security patch, its Google Play system update, its DNS resolver module |
| `result` | One of the words below |
| `measured` | The values, in words. Read it before you cite a row: it holds the controls and the exceptions |
| `trials`, `events`, `rate` | For a behaviour that depends on timing: how many trials, in how many the event came (`measured` names the event), and the one divided by the other. `trials` is `1` for the others |
| `ci95` | Wilson's 95 % interval of the rate, as if every trial were independent |
| `ci95_boots` | A wider 95 % interval, which allows for trials of one start of the emulator being alike. Prefer this one |
| `boots` | Each start of the emulator (or session on the phone), who observed it, and its own counts or result |
| `observers` | Whether the project's two VPNs, Datapavan Advanced and a minimal one, saw the same; or why only one ran |
| `source`, `source_read` | The public source, and when it was read |
| `advanced` | What Datapavan Advanced does about it, and tells its user |
| `probe_commit`, `date`, `run`, `capture_sha256` | The commit of the lab's code, the day, the raw output's directory, and the SHA-256 of the network capture (not published) |
| `repeated` | A later run of the row by the project itself |
| `replicated` | A run by someone else: `not yet`, or who, when, and the SHA-256 of what they sent |

## The result words

| `result` | Meaning |
|---|---|
| `held` | Android did what the source says. **This is not "safe":** most sources state a limit, so `held` mostly means that the limit is there |
| `not held` | Android did something else. `measured` says what |
| `in part` | Some of it held, or a control failed, so that the run cannot say more |
| `measured` | No public source makes a claim that could hold or not; the row gives the values |
| `not run` | Not measured; `measured` gives the reason |

A registered row that is missing has no published result.

## Check the numbers

With Python 3 and nothing else, from the unpacked bundle or from a clone of the repository:

```
python3 -I lab/gaps-tools/check-dataset.py docs/platform-gaps
```

It shares no code with the tools that made the rows. It computes every rate and interval again, counts the timing rows again from their raw
flows, and compares each row with its run and with the README's tables. To see that no file changed, from `docs/platform-gaps`:

```
sha256sum --quiet -c snapshots/platform-gaps-<date>.sha256
```

## Repeat a row

The easiest row is `proc-net`: no VPN and no build of Datapavan. You need Linux on x86_64 with KVM, 24 threads (or name your own with
`--cores`), 14 GB of free memory, a JDK, Python 3, and Android's SDK with its emulator, `platform-tools`, `cmdline-tools`,
`build-tools;37.0.0`, `platforms;android-37.0` and the row's image. The script downloads nothing: it names what is missing.

```
git clone --branch platform-gaps-<date> https://github.com/visadahyu/datapavan.git && cd datapavan
sdkmanager "system-images;android-35;google_apis;x86_64"
lab/run.sh proc-net 35
```

The last line starts two fresh emulators, one after the other, prints the row, and leaves the raw output in `build/gaps-out/`. Compare its
`result` and `measured` with the row of `results.csv`. Any other row is `lab/run.sh <behaviour> <api>`; one that Datapavan Advanced observes
needs its debug build first (`lab/build-advanced.sh`), and a timing row needs a computer with nothing else to do. Run it from the clone, not
from the bundle: a run records the commit it was made from. Google may offer a newer revision of an image than a row's; say which you had.

**You are invited.** No one outside the project has repeated a row yet, and a dataset that only its makers have checked deserves less trust.
Open an [issue](https://github.com/visadahyu/datapavan/issues) with the row, the command, and the directory from `build/gaps-out/` as an
archive with its SHA-256. A result that differs is as welcome as one that matches. Look through the files before you send them: they are
made to hold nothing of your computer or network but its load, its free memory and what kinds of process ran beside, and
`scripts/check-lab-privacy.py` checks the published ones. If what you find looks like a weakness that no public source describes, report
it privately instead, as [SECURITY.md](https://github.com/visadahyu/datapavan/blob/main/SECURITY.md) says. A row says `replicated` with your name, or the
name you choose, only when your raw output matches.

## Limits

- **Emulators, not phones.** Google's x86_64 images, most of them debuggable builds. Phone makers change Android. The rows of one Samsung
  Galaxy A40 with Android 11 speak of that phone alone, and rest on less: no capture, and no restart between sessions.
- **No Android 13,** and one revision of each image.
- **One team.** Both observers, the scripts and the computer are the project's. A `repeated` row is not a replication.
- **What is possible, not how common.** No row says how many apps use a route.
- **The registrations' dates** are those of the project's own signed commits. GitHub received the rules of M1, M3, M4 and M6 before their
  first counted runs; those of M2, M1's two corrections of 2026-12-21, and M6's change of 2026-12-23, only after the runs they govern.
- **The captures are not published,** since they also hold the system's own traffic. The rows can be checked against their summaries only.
- **Rates near 0 or 1** have an interval, never a certainty: 100 of 100 still allows about 7 in 100 the other way (`ci95_boots`).

## Licence and citation

The data (`results.csv`, `ledger.csv` and `runs/`) is under [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/): use it as you like. The
lab's code and these documents are under the Apache License 2.0. Words and screens of Android and its apps, as the runs recorded them, remain
their owners'. Please cite the version you used: [CITATION.cff](CITATION.cff). To dispute a row, open an issue with the row and your evidence.
