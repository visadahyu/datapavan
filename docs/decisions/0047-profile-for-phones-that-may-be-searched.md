# 0047. A profile for phones that may be searched: nothing of use kept

- Status: Accepted (by the maintainer on 2026-11-15)
- Amended by the maintainer on 2026-11-24: decision 7, a PanicKit trigger from an app the user has not connected only
  locks («تایید شد», "approved", to the proxy record's plan).
- Amended by the maintainer on 2026-11-29: decision 7, the button's and the panic's wipes keep Advanced's own code (its
  verifier and its count of wrong codes) and the PanicKit pin; the forgotten-code wipe still deletes the code
  («بله، نگه دار», "yes, keep them", to W9 part 1's brief).
- Amended by the maintainer on 2026-11-30: decision 7, a start of the tunnel the user did not make before onboarding
  has run to its end, as Android's always-on VPN after a wipe, holds every app until onboarding's start step is passed
  (W9 part 1's review, N5), and the forgotten-code wipe keeps the PanicKit pin, as built («بله، بساز», "yes, build it",
  as the coordinator relayed it).
- Amended on 2026-12-15 by [ADR 0060](0060-sensor-log-and-the-usb-grant.md) (decision 3's rows on the sensor log and
  Android's record, its "Now" row, decision 8's limit; decision 6 unchanged) and [ADR
  0061](0061-traffic-shapes-and-the-destination-split.md) (the baseline's row, decision 11's checks), both accepted by
  the maintainer that day, after the plan's decision 2 of 2026-12-13 (option D).
- Amended on 2026-12-19 by ADR 0060's amendment of that day, by the maintainer («بله، اضافه کن», "yes, add it"):
  decision 3's row on Android's record gains each app's last read of the clipboard, never shown under the profile, and
  decision 8's limit on screen-off use says so.
- Amended by the maintainer on 2026-12-22: decision 7, after a wipe while the tunnel runs, a tunnel whose process dies goes on
  as it was, with the wipe's copy from Android's own memory, and holds every app where that copy is not there («بله، راه
  تازه», "yes, the new way", to the coordinator's proposal).
- Amended on 2026-12-23 by ADR 0061's amendment of that day, by the maintainer: decision 3's row on the baseline (its
  numbers); still never kept under the profile.
- Amended on 2026-12-25 with DESIGN §13.3's BH7: decision 3 gains the row on connections that an app keeps open, decision 6
  what the clear forgets of them, decision 11 their check. That they are kept in memory alone, and what ended while the
  screen was off until it next goes off: by the maintainer on 2026-12-23.
- Amended on 2026-12-26, as 0.3.0's units came into one tree: decision 3 gains the row on what went outside the tunnel (DESIGN
  §13.3's BH4), the switch "Only Oblivious DoH" in the names' row and the sensor log's 24 hours in its own; decision 6, what the
  clear forgets of the first; decision 8, what Android 10 and 11 show of the sensors (the maintainer, 2026-12-23).
- Amended on 2026-12-28 with DESIGN §13.3's BH11: decision 3 gains the row on the page "If Datapavan is wrong" (ADR 0039, gate
  7), and decision 11 its check.
- Amended on 2027-01-01 by [ADR 0071](0071-the-verifier.md), decision 8 (accepted by the maintainer on 2026-12-31), as its unit 3a was built: decision 3 gains the
  two rows on a check from a second phone, the phones that Basic remembers and the lasting keys by which others recognise this one, and decision 11 their check.
- Amended by the maintainer on 2027-01-01 («بله، قفل بماند», "yes, the lock stays"): decision 3's row on Advanced's own lock.
  While Datapavan itself has asked Android for a file, a picture or a photo, the lock closes as at every leave and the app's
  tasks do not end, until the answer comes or the screen turns off; decision 5, what that shows, and "How a file is added under
  the profile" below.
- Date: 2026-11-14

## Context

On 2026-11-14 the maintainer asked for a setting for two kinds of users. Some people's phones may be searched;
most people's will not be. For the first, the apps should leave nothing of use to whoever searches the phone.
For the second, nothing needs to change.

[ADR 0040](0040-own-safety-in-an-untrusted-environment.md) already gives every user:
- FLAG_SECURE on every screen, which also blanks the apps' cards in Recents;
- no connection log until the user chooses a retention;
- Advanced's own lock, and an answer to PanicKit triggers;
- nothing in backups.

What it does not give is one choice that turns all of it to the safe side, and the rest of what the apps keep.

**What the apps keep today.** This list is read from the code on `main`. [PRIVACY.md](../../PRIVACY.md) lists
Basic's items; it does not list Advanced's yet, since Advanced is not released.

| Edition | What is kept | Where | What a searcher learns from it |
|---|---|---|---|
| Basic | The plan's journal: each change made through the plan, with the app, the time and what it held before and after | `journal.txt` in app-private files | Which apps the user changed and when. Where a partner or relative installed stalkerware, that the user found it and acted |
| Basic | The strict sensor review: which access each app had when the user reviewed it | `sensor_review` preferences | Which apps the user looked at closely |
| Basic | The tracker scan's results for each app and version | `tracker-scan.tsv` | Between two audits, an app that was installed and has since been removed |
| Basic | Data packs the user imported | `datapack/` | That a newer list was imported. The lists are public and signed |
| Basic | The appearance, and before Android 13 the language | `settings` preferences | Nothing of use |
| Advanced | All of Basic's, plus the connection log ([ADR 0037](0037-connection-log-storage.md)): the database, each day's wrapped keys and the Keystore key pair | App-private database and preferences | Which app spoke to whom, for as long as the retention keeps it |
| Advanced | The chain's settings: on or off, all apps or a list of apps, whether chained destinations are logged, the tool, its host and port, UDP, and the generated proxy password under a Keystore key | `chain`, a section of `noBackupFilesDir/network-settings`, sealed under key A (W9, part 3b) | Nothing readable without the phone's Keystore. With it, by code run as Datapavan: the user's circumvention tool, even after it was uninstalled before the search, and which apps the user sends through it |
| Advanced | The apps whose own proxies the user chose to log ([ADR 0052](0052-apps-built-in-proxies.md), decision 8, R3): each app's packages, each with its first install time, never a UID | `logged_proxies`, a section of the same sealed file | Nothing readable without the phone's Keystore. With it, by code run as Datapavan: that the user wanted to see where those apps connect through a proxy, and when each was installed; an app removed while the tunnel was off, until the network part runs again. The file is written beside the old one and renamed into place, and flash keeps old blocks until they are reused, as for every store here |
| Advanced | The apps left out of the tunnel ([ADR 0041](0041-visibility-and-coexistence.md)) | `left_out`, a section of the same sealed file | Little, and nothing readable without the phone's Keystore: apps that do not work with a VPN |
| Advanced | Android's VPN settings as the tunnel last read them (always-on, lockdown, the boot it ran in), whether another VPN or the user took its slot, the tiles added (W9, part 2), and the narrowest MTU of a network met in the tunnel's latest two runs, two numbers alone, with no network named and no time ([ADR 0044](0044-udp-mapping-and-budgets.md), amended on 2026-12-22); how many times in a row the tunnel started again by itself, one number, and whether Android took the running tunnel's job ([ADR 0034](0034-network-permissions.md), amended on 2026-12-22); on Android 10, how many questions Android was asked since its last start, when that began and until when it was counted, for how long nobody counted, how many this phone asks in a day, when the phone started, what the user was told of it, and what the phone's own code says ([ADR 0066](0066-android-10s-lost-descriptors.md)) | `network_state`, the seventh section of the same sealed file since W9's threat model's fixes (m2; the audit's J10), before a plain preference file | Nothing readable without the phone's Keystore. With it, by code run as Datapavan: that the slot was taken, as by a tool running as a VPN |
| Advanced | The WireGuard configurations ([ADR 0035](0035-wireguard-upstream.md), W7): each one's text, with its private key and its server, and its name, wrapped with AES-256-GCM under key B (`network-tunnels-unlocked`, which needs an unlocked phone) while the profile is on, under key A (`network-tunnels`, which opens at any time) otherwise; and what decides the routes, under key A always: which apps go through each, how many there are, the order and the default, "Local network directly", and whether the profile is on | `noBackupFilesDir/tunnels` (no backup, no device transfer), and the two non-exportable Keystore keys | Nothing without the phone's Keystore. With it, by code run as Datapavan or above: under key A, which apps the user sends through a VPN provider's configuration, at any time after the first unlock; the provider, its server and the account's key under key A without the profile, and under key B with it only while the phone is unlocked (from Android 12), not from a locked phone after its first unlock; and from a dump of the running `:network` process's memory, the configurations the engine set, which no app can prevent |
| Advanced | While the tunnel runs, a job in Android's own memory, always of 64 KB: after a wipe it holds the running tunnel's frozen copy, the tool's user name and password among it, never a WireGuard configuration (decision 7, amended on 2026-12-22); before one, nothing | The memory of Android's system process; never a file | That Advanced's VPN runs, which Android says itself. The copy only to who can read that process's memory, or run code as Datapavan |
| Advanced | Each stretch in which apps were without the tunnel, for "Now": when it began, how long it was and why, the latest twenty, with no app named ([ADR 0044](0044-udp-mapping-and-budgets.md), amended on 2026-12-22) | Memory; under this profile the ones before a screen-off go with it | When the VPN was off since the network part's process began, and whether the user turned it off |
| Advanced | The flows of this run, in memory, for the network screen | Memory | What apps did since the network part started, to anyone who opens the network screen |

ADR 0046 adds a live view of what apps the user did not open sent: an ongoing
notification's summary, an optional widget on the home screen, a Quick Settings tile and an in-app "Now" view.
Each shows activity to anyone who looks at the phone, some of them on the lock screen.

**What a search is.** Three kinds matter, from the least to the most thorough:
1. **A glance.** A relative, a partner or an employer looks at the home screen, the notifications and Recents,
   and opens a few apps.
2. **A manual search of an unlocked phone,** at a border or a checkpoint. The searcher demands the unlock code,
   scrolls through the apps, opens them and opens Settings.
3. **An extraction.** A forensic tool copies the unlocked phone's data, app-private files included.

The profile aims at all three for what Datapavan itself keeps. It cannot hide what Android shows.

## Decision

### 1. The question, not a country

The first run of each edition asks the user about their own situation, never about their location:

> Could someone else look through this phone? For example at a border or a checkpoint, or someone in your
> family, your partner or your employer.
>
> - Yes, it could happen
> - No
> - I'm not sure

"Yes" and "I'm not sure" turn the profile on; "No" leaves it off. "I'm not sure" turns it on because that is the
safer error (the maintainer, 2026-11-14): leaving it off by mistake leaves evidence on the phone, while turning it
on by mistake costs conveniences. After "I'm not sure" the app says plainly what that costs: no history, so no undo
across sessions and no flags that need history; ADR 0046's summary and widget off. It says how to turn the profile
off: one switch in Settings. The screen says, before the answer, what
the profile changes and what it costs (decision 8). The answer can be changed at any time in Settings. No
screen, store text or document about the profile names a country or a region, and the apps never read the
phone's location, SIM country or language to guess the answer.

In Advanced the question comes in W9's onboarding before the retention choice. It comes together with ADR 0046's
question about its summary notification, which is off under the profile. With the profile on, the retention choice
is not shown: the log keeps nothing.

In Basic, in both its flavours (`basic` and `play`), the question is the first screen (W9, part 3): while the switch
was never answered it is shown in place of everything else, and no audit starts before the answer, so that no scan's
file is written for a user about to answer "Yes". Back leaves the app with the question unanswered, and it comes
again at the next open. A phone that 0.1.x left with a journal, a sensor review or the scan's file has its switch
unasked too: there an answer that turns the profile on first says what it deletes, as decision 4's confirmation does.
Advanced's audit never shows Basic's question; Advanced asks it in its onboarding.

### 2. One switch, named for what it does

The profile is one switch in each edition's Settings, labelled for what it does, not for who the user is:
**"Keep nothing on this phone"**. The switch is a file of its own, `noBackupFilesDir/profile`, holding only `unasked`,
`on` or `off`, not one of the app's settings: Advanced's two processes read it from the disk at each read, and
Android's preferences are not safe across processes (W9, part 1). A searcher who opens Settings can see that it is
on. The label says only that the app keeps nothing, which many people choose for ordinary
privacy; it does not say that the user expects a search.

While it is on, the settings it sets are shown with their value and greyed out, with one line saying that the
profile sets them. A person at risk should not have to understand ten switches. The separate settings stay as
they are for everyone else.

Basic and Advanced may be installed together. They share no data and no UID (ADR 0045, decision 9), so each
asks the question and keeps its own switch; each says that the other edition has its own.

### 3. What the profile turns on

| Item | Ordinary users (unchanged) | With the profile |
|---|---|---|
| The connection log (Advanced) | Retention chosen at W9: none, 1, 7 or 30 days (ADR 0040) | Retention none: nothing is written (ADR 0037, decision 3) |
| Chained flows' destinations (Advanced) | Not recorded unless the user turns that on | Never recorded, and never shown under the chained app's row: Advanced's screens show a chained flow's app and bytes, and "through your tool". So "Log where apps connect through your tool, WireGuard or a proxy" is off whatever is stored: drawn off and greyed with the line that the profile sets it, handed to the engine as off, and its stored value set off when the profile turns on, which turning it off does not restore (W9, part 3). What the tool sends directly by its own rules for a chained app shows under the tool's row within the screen-on session (the row below). Proxy-like behaviour is still counted in memory (VPN.md) |
| The circumvention tools' own connections (Advanced, ADR 0046 decision 3, the tool's own row) | Shown in "Now" in full while each is open and for ten minutes after it ends, whatever the switch. Logged with their addresses only with "Log where apps connect through your tool, WireGuard or a proxy", or for a tool the user chose to log one by one; otherwise the history keeps their app, bytes, times and state. A tool's connection to a tracker is kept in full | Nothing is recorded. Shown within the screen-on session only, behind Advanced's lock. The screen-off clear takes the tools' places, the table of their connections' ends and their marks (ADR 0052, decision 8, R10; wired in W9's part 1); a tool chosen one by one is shown with no window until the screen turns off, and the choice is gone then (the row on the chosen apps and tools) |
| This run's flows in memory (Advanced) | Shown until the network part stops | Cleared also when the screen turns off, so a phone handed over after it was locked shows nothing earlier |
| The tool, its host and port (Advanced) | Kept, to start faster | Not kept: Advanced finds the tool again at each start, as it already can (RESTRICTED-REGIONS.md). An uninstalled tool leaves no trace in Advanced |
| The chosen apps, the UDP choice and the proxy password (Advanced) | Kept | Kept, since the chain cannot work without them. Behind Advanced's lock, and wiped by a wipe. "All apps through the tool" keeps no list |
| The apps left out of the tunnel (Advanced) | Kept | Kept, and wiped by a wipe |
| The user name offered with the proxy password (Advanced; W9, the threat model's fixes, M11, the audit's J9) | Made with the password, 12 random letters and digits, and kept beside it in the chain's sealed section; a password made before that keeps `datapavan`, which the user typed in the tool; Hiddify keeps its own `hiddify` | The same, read only while the sealed settings are open and never made anew while they are not; carried by a wipe's frozen copy until the tunnel stops, and wiped with the password. The tool's own settings keep the name and the password the user typed there, which no Datapavan wipe reaches; where the old name stays, they name Datapavan |
| Android's VPN settings as last read, the slot taken from Advanced, the tiles (Advanced, `network_state`; W9, the threat model's fixes, m2, the audit's J10) | Kept, in the seventh section of the sealed file | Kept, sealed, and wiped by a wipe; not in memory only, since `:network` ends after the tunnel stops and a later tap of the tile must still see that a VPN-mode tool took the slot. While the sealed settings cannot be opened, the slot reads as taken, so the tile opens the screen rather than start |
| The engine's answers and the chained apps' names (Advanced, in the `:network` process's memory; W9, the threat model's fixes, M5, the audit's J8) | Kept while the tunnel runs: the answers for their time to live, the encrypted resolver's with RFC 8767's stale window of a day, and up to 16,384 names given stand-in addresses | Cleared with the live view at each screen-off and screen-on: the caches of answers (the direct apps', the tool's and, since 2026-12-23, each WireGuard tunnel's own, which a clear had left until then), the encrypted resolver's answers and the questions it renews, and every stand-in but those of the flows still open, one used in the session just ended too (the fix round's K J-1), a hidden chained flow's stand-in read from beside its stripped record, never logged (E3; under the profile every chained flow is hidden) (`Engine.nativeClearActivity`). The cost: one lookup per name after each clear, and no stale answer after one, which matters under "strict"; a chained app that reuses a stand-in from its own cache with no flow open to it is refused, and looks the name up again. What stays, a stated limit: the resolver's ladder, the targets' keys and the bound on fetching a key again (E8), which name nothing; the names given to addresses, up to 8,192, each at least an hour and up to a day, on a clock that stops while the phone sleeps, which the network's proxy's rule by name, the guard of names ECH hides and the messengers' facts decide by, so that a flow to an address learned before the clear is decided as before; tracker blocking's ties; and the substitution's memory (the row on apps' own proxies) |
| Tracker blocking's settings and allowances (Advanced, ADR 0053) | Kept | Kept, behind Advanced's lock, and wiped by a wipe (`BlockingSettings.wipe`); nothing of blocking is recorded: its counts are in memory, cleared with the live view's, its four counters with them (W9, part 3). The grades that depend on an app's code read a copy of the audit's scan that the network part keeps in its own memory (the row on the scan's results); while it holds none, blocking's section and an app's blocking lines say that those trackers wait for the next check of the apps (`blocking_grades_wait`) |
| The list by which a new app is known: each app's name and the time it was installed, and which of the new ones were not looked at yet (Advanced, ADR 0070) | Kept, sealed, while a setting for new apps stands; gone once it is turned off | In memory only: turning the profile on takes it off the disk. What is installed while Datapavan is off is then not new |
| The choice "Send apps through this proxy" for a network's own proxy (Advanced, ADR 0052, decision 11; the `network_proxy` section of the settings sealed under key A, W9, part 3b): the proxy's host and port, and the day each was last seen | Kept | Kept, behind Advanced's lock, and wiped by a wipe |
| The names' settings (Advanced, ADR 0042; the `network-dns` section of the sealed settings): the way chosen, a resolver of the user's own included, strict, "only this resolver", "Only Oblivious DoH", the notice | Kept; the pause of "Only Oblivious DoH" in memory only, an hour at most | Kept, behind Advanced's lock, and wiped by a wipe: a resolver of the user's own names a server they chose. The pause ends at each screen-off, since it would tell what was tapped before, and no notification speaks of it; a wipe leaves it to its end, since one cut at that moment would be a sign |
| "Now"'s own preferences (Advanced, ADR 0046; `now_screen`): whether Android was asked once for the local-network grant | Kept | Kept, and wiped by a wipe |
| The WireGuard configurations (Advanced) | Kept, wrapped under key A, which opens at any time | Kept, since the apps sent through them cannot work without them, and wrapped again under key B, which needs an unlocked phone (the maintainer, 2026-11-20; ADR 0035): the network part started again while the phone is locked holds their apps until the unlock and says so in one notification that names no provider or configuration. What decides the routes stays under key A, so the apps are held, never sent directly. A wipe deletes all of `noBackupFilesDir/tunnels` and both Keystore keys, which leaves any copy of the wraps unreadable; the user adds the configurations again afterwards. W9 wires the switch to the store's call (`TunnelStore.setProfile`) |
| ADR 0046's widget | Offered, once the question was answered No | Its provider is disabled, so it cannot be added. One already placed shows only the app's mark, and the switch's screen asks the user to remove it, since no app can remove a widget from a launcher |
| ADR 0046's summary notification | Asked at onboarding, with this profile's question | Off. If Advanced still posts an ongoing notification, its text is a neutral "On": no count, no app, no tool and no word for VPN; hidden on the lock screen (`VISIBILITY_SECRET`); silent |
| ADR 0046's Quick Settings tile | Its state and summary | On and off only, no count. Opening the "Now" view from it asks for the phone's unlock first (`unlockAndRun`) |
| ADR 0046's "Now" view | As ADR 0046 decides | Shows only this screen-on session, behind Advanced's lock, and only while the phone is interactive and this screen-on's clear has run, checked at every drawing and not only at its first open (W9, part 3, review N6 of part 1); and, with the optional mode on Android 12 and later, Android's own record of the microphone's and cameras' use within Android's own window (ADR 0060) |
| The sensor log (Advanced, ADR 0060) | In "Now" for 24 hours, what a call touched with its times for one hour after the call; and with the retention in the history: sessions with no call with their times and candidates, sessions during calls as a day's count only | Memory for this screen-on session only, behind Advanced's lock, cleared with the live view; sessions while the screen is off not recorded; nothing in the history. "Now" points to Android's privacy dashboard on Android 12 and later |
| Connections that an app kept open while it was not in use (Advanced, DESIGN §13.3's BH7) | In memory only: beside the destination for as long as it is in "Now"; what ended while the screen was off, until the screen next goes off | Memory for this screen-on session only, behind Advanced's lock, their time counted from the last clear and never from the connection's start; cleared at each screen-off and screen-on with the live view |
| What went outside the tunnel, as Android counted it (Advanced, DESIGN §13.3's BH4) | In memory only: Android's last answers and what the tunnel carried for each app, to compare them; each app left out with what it moved, until the tunnel stops; and one sum of all the apps the tunnel carries for each stretch without it, until the process ends | Memory for this screen-on session only, behind Advanced's lock: the answers and every amount go at each screen-off and screen-on with the live view. A stretch without the tunnel while the screen was off stays, with its length and no amount |
| Android's record of each app's last use of the microphone and cameras, and of its last read of the clipboard (both editions, with the grant over USB; ADR 0060, the clipboard amended 2026-12-19) | As Android keeps it, read when shown, never kept by Datapavan; the clipboard's as a time only, never what it held | Only within the window Android's own privacy screens show: the past 24 hours on Android 12 and later, nothing on 10 and 11; in Basic, which has no lock, likewise. The clipboard's never, on any version: no screen of Android's shows a record of clipboard reads |
| Apps' own proxies (Advanced, ADR 0052) | Where the proxy is (its address, name and network, and a messenger's cover name) is shown in "Now" while the connection is open and for ten minutes after it ends. It is logged, with where the app asked it to go, only with "Log where apps connect through your tool, WireGuard or a proxy", or for an app the user chose to log one by one (the row below). The history keeps the kind and the facts that name nothing | Nothing is recorded. The proxy's address, name and network are shown within the screen-on session only, behind Advanced's lock, for R2's window: the switch is off (the row on chained flows). The screen-off clear takes it with the table of the connections' ends, and sets back to nought every counter that tells a kind of app behaviour, the proxies' among them (ADR 0052, decision 8, R9; W9, part 3). It keeps the substitution's memory, the coordinator's decision of 2026-11-30, confirmed by the maintainer that day: forgetting it would name a messenger's next ordinary flow "through a proxy" for up to ten minutes after each screen-on, a false fact on screen, while none of it is shown and its entries expire by themselves |
| The apps whose own proxies the user chose to log (Advanced, ADR 0052, decision 8, R3), and the tools whose own connections the user chose to log (R10) | Kept, by package and first install time, behind Advanced's lock (W9, part 1), listed one by one behind it with a "Stop" for each (W9, part 3), and wiped by a wipe (`LoggedApps.wipe`) | In memory only (`LoggedApps.setProfile`), cleared when the screen turns off (`LoggedApps.clearSession`, the running engine handed the choice without them before the live view is cleared) and by a wipe. Since nothing is recorded, a choice only changes what "Now" shows, a chosen app's destinations included, and a chosen tool's servers with no window, within the screen-on session, and is named for that: "Show in full where APP connects through a proxy", "Show where TOOL connects for itself" (W9, part 3). The list shows only this session's, and says it empties when the screen turns off. Turning the profile off writes nothing of them |
| ADR 0046's opt-in flag notice | Kept, if the user opted in | Never kept |
| The days on which an app had a flag that this notice counts, for 28 days (ADR 0046, decision 4, amended 2026-12-27) | Kept, if the user let the notice count them | Never kept |
| ADR 0046's optional baseline for each app: the most it sent in the background in a day, in all and to each kind of destination, for each of two stretches of 30 days, today's so far, and what it may have sent today besides, at most ten numbers per app each (ADR 0061, amended 2026-12-23), with what the log keeps beside its records for it (which days count, the apps that came back into the tunnel, and the sums of the days that are over) | Kept, if the user turned it on | Never kept, so flags that need it are not raised |
| Advanced's own lock (ADR 0040) | Offered, off | On, with a code of its own, so that a forced unlock of the phone does not open it; it locks as soon as the last of the network part's screens leaves the screen, or the screen turns off. Going back from them into the audit ends only the network part's own screens and keeps the audit's task; leaving the app, the screen turning off, a wipe and a PanicKit lock end every task of the app (W9, part 1, review N3), but for one leave, for the screen of Android's on which the user chooses a file, a picture or a photo that the page asked for: there the lock closes and the tasks stay (amended 2027-01-01, "How a file is added under the profile"); a screen-off Android hands over once the screen is on again ends every task of before, never a screen opened since (BH1, the note below) |
| The plan's journal (Basic, and the audit in Advanced) | Kept on disk | Held in memory only, and cleared when the screen turns off or the app's process ends. Leaving the app to make a change in Settings keeps it, so the plan still works within a session |
| The strict sensor review | Kept on disk | In memory only, cleared in the same way |
| The tracker scan's results | Kept on disk | In memory only: each audit scans every app again. In Advanced the network part keeps a copy in its own memory for tracker blocking's grades, never on disk, behind Advanced's lock, for the apps installed now at the version they were scanned at, wiped by a wipe (W9, part 3): it outlives the audit's screen-off clear, so that a screen-off does not quietly weaken blocking, and it names only installed apps, which the phone shows anyway, while this row's reason for keeping nothing is an app since removed |
| Data packs, appearance, language | Kept | Kept: they say nothing about the user. This includes the signed public list of keys that ships with the app |
| The other phones that this one remembers from a check from a second phone (Basic, ADR 0071, decision 7): of each the lasting key's public half and its certificates' serial numbers, what its hardware said at the last check, its model where confirmed, the first and the last day, five digits, and a name if the user gave one. A searcher would learn whose phones its owner looked after, and when | Kept, each after a yes: one file, `noBackupFilesDir/remembered-phones`, sealed under a Keystore key of its own that works only while the phone is unlocked, but not on Android 12 to 14: there a searcher who can run code as Datapavan can open the file on the locked phone too (ADR 0071, "As built", has the reason). There only while one is remembered, and "Forget" takes one or all | In memory only, until the screen turns off. Turning the profile on deletes the file and its key; a wipe does too |
| The lasting keys by which another phone recognises this one (both editions, ADR 0071, decision 5), one for each pair of phones. A searcher who can run code as Datapavan would learn how often its owner let another phone do so, and on which days. One who has the phone open would learn how many there are and the last two digits of each (more where two end the same); and the day of one, by typing a question for it, if they know its five digits from elsewhere, as from the other phone's question, or try all that end so | Kept in the phone's Keystore, each after a yes, and nothing beside them: a key's name there holds five digits, and its day is the Keystore's own. Listed without dates or names, by their last digits, with "Forget" for each and for all | Never made: this phone answers for now only. The page that two people look at does not tell: the button for the other choice is there as ever, and the page behind it says that there is none, with this profile's name behind a tap on "Why?" alone (ADR 0071, decision 8). Whoever insists on the button still learns that something stands in the way. Turning the profile on deletes them; a wipe does too |
| Keys specific to the user: those the user pinned or confirmed, such as a tool's key the user confirmed; the Verifier's have the two rows above | Kept | Not kept, since they show which tools and phones the user has. Wiped by the panic answer and the in-app wipe (the maintainer, 2026-11-14) |
| Recents | The app's card shows, blank (FLAG_SECURE) | The app's tasks are excluded from Recents (decision 5) |
| Text fields | As the keyboard decides | `IME_FLAG_NO_PERSONALIZED_LEARNING` on every field, as Signal's "Incognito keyboard" does; keyboards may ignore it, and the apps say so |
| Copying a value (a fingerprint, a password) | Plain copy | Marked sensitive (`ClipDescription.EXTRA_IS_SENSITIVE`, Android 13 and later), so the clipboard's preview does not show it |
| Exports the user starts (v0.4) | A file in shared storage | Allowed, after a line saying that the file lives outside the app and outside the profile's reach |
| The page "If Datapavan is wrong" and the line that leads to it (both editions, ADR 0039, gate 7) | On the pages that say what Datapavan found | The same. It keeps nothing, copies nothing, opens no other app and says nothing of where it was opened from, so there is nothing to take away; and whoever answered "I'm not sure" has this profile too, and needs the way as much. In Advanced's network part it stands behind Advanced's own lock, as the pages that lead to it do. Above any address it says not to write from a phone that someone may be watching |
| PanicKit | Answered at the user's choice (ADR 0040) | The wipe is the chosen answer (decision 7) |
| Backups | None | None (already so) |

Basic keeps no lock of its own, with the profile or without it. With the profile on, Basic keeps nothing the phone
does not show by itself: its audit is computed again from the phone each time. A lock would then protect nothing,
and would only draw the question of what is behind it.

Basic on Google Play (ADR 0031) has the same profile as Basic.

**The limit of Android 14 and later: a screen-off held (BH1, 2026-12-13).** From Android 14 on, Android holds the
screen-off broadcast for a process it keeps cached in the background, until a screen of the app comes to the front or
Android ends the process (its power manager sends the screen's broadcasts with `DEFERRAL_POLICY_UNTIL_ACTIVE`). The rows
above that act "when the screen turns off" (the journal, the sensor review and the scan's results cleared, every task
ended) then act only when it lands: until then the audit's process keeps that memory and its stopped screens, for hours
on a phone with free memory, and a screen of before that its icon brings back may draw before its process ends it. A
screen-off that lands once the screen is on again clears the memory as before, and ends every task of before, of either
process, never a screen opened since: in the task in front, only the receiving process's own screens of before end, so
that a network screen Android put on the audit's task of before stays (`ScreenProtection.finishTasksAtScreenOff`). One
that lands while the screen in front was not yet stopped, the screen turned off and on within moments while its process
was in front so that nothing was held, keeps that screen. Whether a frame of before draws is BH1's follow-up
(DESIGN §13.3). Seen on 2026-12-12 in CI and reproduced on 2026-12-13 (docs/ci-flakes.md). Since 2027-01-02 the switch's own
page says it too, from Android 14 on (`profile_costs_late`), beside the lines that say "until the screen turns off".

### 4. Turning it on and off

Turning the profile on wipes at once, after one confirmation, everything it would not have kept: the log and its
keys (as "Delete everything now" does, ADR 0037), the journal, the sensor review, the scan's results, and the
tool, host and port; the apps whose own proxies the user chose to log leave the disk and stay in memory alone; and,
in Advanced, "Log where apps connect through your tool, WireGuard or a proxy" is stored off, as the retention is
stored as none (W9, part 3). Nothing is kept "for later". Turning it off restores nothing: the user chooses a retention again, the journal starts empty, and the
choices of apps' proxies made under the profile are gone, never written (ADR 0052, decision 8, R3), so that a choice
made while nothing was recorded never starts a record.

### 5. Recents

FLAG_SECURE already blanks the card's thumbnail. The card itself still shows the app's name and icon, which says
that the app was used recently. With the profile on, each app marks its tasks excluded from Recents at runtime
(`ActivityManager.AppTask.setExcludeFromRecents(true)`). Once the user leaves the app, its card is gone from
Recents.

What it costs:
- the user cannot come back through Recents, only through the app's icon, which opens the same task where it was;
- on some launchers the card stays until another app is opened;
- while a screen of Android's stands on the app's task, for a file, a picture or a photo that Datapavan asked for, that task is the one in front, and
  Android lists the task in front also where it is marked as left out. So the list of recent apps can show Datapavan, and whoever takes the unlocked
  phone then sees that a file is being chosen for it (the maintainer, 2027-01-01). The mark stands all the while, and after Home Android no longer lists the
  task (seen on Android 12 and 15, CI run 53191442940; a maker's own launcher was not looked at). Its card is then not blank: FLAG_SECURE is each window's own, and the one on top is Android's, so that the card can
  show the folder's file names or the camera's picture of the code. Android also keeps such a picture on its own disk until the task ends (from memory of its
  code, not seen on a phone);
- the round trip of the plan (the app opens a Settings screen, the user comes back with Back) has to keep
  working: tested on each Android version (decision 11).

Set aside:
- `android:excludeFromRecents` in the manifest would apply to every user, not only those who choose the profile;
- `finishAndRemoveTask()` on leaving would remove the card only when the user leaves with Back, not with Home;
- `setRecentsScreenshotEnabled(false)` (Android 13 and later) only removes the thumbnail, which FLAG_SECURE
  already blanks.

Android's own records still count the use: Digital Wellbeing's screen time, and Settings' list of recently opened
apps on phones that have one (decision 8).

### 6. The live view of ADR 0046

ADR 0046's views exist to show activity at a glance, which is what a searcher looks for. With the profile on, they
show nothing of use (decision 3). ADR 0046 decides their shape; this ADR decides only what the profile turns off
in them, and the profile's tests check them (decision 11).

The engine has the call the profile's switch needs at each screen-off, `Engine::clear_activity`
(`Engine.nativeClearActivity`), built and tested; W9 wires it to the switch. It
forgets every app's bytes in every window of "Now", their destinations, the window while the screen was off,
the organisations looked up, what the rule of connections kept open knows, when each app was last in use among it, and what the tunnel carried for each app, with Android's answers that it is compared with; it keeps only the moment the screen came on, and keeps out of the view every second
before it that is placed later. It cannot clear the flows still open, which the engine needs to carry them, nor
what waits for the log, which retention "none" under the profile already keeps from being written. What it cannot
reach holds an app's own proxy's first hop, its address, name and network (ADR 0052, decision 8): the open flows
while they are open, the segments that wait for their apps' states until a sweep strips them, at the next reading
of the states after their ten minutes, at most a minute later with the screen off, and after a sleep at the first
reading once the phone wakes, and the records a messenger's proxy holds back that were made while the switch was on,
until they go on to the log's next batch. An open flow's bytes after the clear show its first hop again, as this screen-on
session's. The same holds for a circumvention tool's own connections (ADR 0046, decision 3, the tool's own row): the
clear takes their places, their ends and the mark that some were no longer shown, but not the open ones. Orbot's or
Tor Browser's connection to its guard stays open for hours, so its address shows again at each screen-on, from its
bytes after the clear. The engine's ten seconds of what the chain asked the tool for are never shown and are not
cleared: a clear would only make the next such connection read as the tool's own. W9 calls it at
each screen-off **and at each screen-on**, before the view can open (review c1 of W5's third part, engine,
finding 7): a clear at the screen-off alone leaves the window while the screen was off,
which opens after it and fills while the phone lies locked, to show its line at the next screen-on, and this
decision promises that a phone handed over after it was locked shows nothing earlier. "Now" keeps no copy of its
own that the call cannot reach: it drops its snapshot, its trackers and an opened day of the history when it stops
(ADR 0046, "How it is built", W5's third part and its fix round).

**The limit of Android 14 and later (BH1, 2026-12-13).** While the tunnel runs, the network process is never cached, and
Android hands it each screen-off and screen-on at once. With the tunnel off, Android holds both for the cached network
process until a screen of the app comes to the front (decision 3's note); the engine then holds no live view, and "Now"
opens only once the screen-on's clear has run and the phone is interactive, as before.

### 7. Wiping: a panic trigger and a button

- **In the app.** With the profile on, "Delete everything now" is in each app's main menu and on Advanced's lock
  screen, one tap and one confirmation. It deletes everything the app keeps but the profile's switch, the
  appearance, the language and the data packs, with the public list of keys in them, and, at the maintainer's word
  of 2026-11-29, Advanced's own code (its verifier, its key and its count of wrong codes) and the PanicKit app the
  user connected (its pin): whoever holds the phone after a wipe must not be able to set a new code and watch "Now",
  which a wipe that took the code would let them do, and a second trigger of the connected app still wipes. They show
  no more than the switch and the installed apps do. "Forgot the code" on Advanced's lock screen deletes the code with
  the rest (W9, part 1), and keeps the PanicKit pin, as the button's and the panic's wipes do: the maintainer's decision
  of 2026-11-30 («بله، بساز»), beside the word of 2026-11-29 for those two, so that the connected app's next trigger
  still wipes after a code was forgotten. Keys the user pinned or confirmed are wiped. In Advanced it covers the WireGuard configurations (W7): the folder
  `noBackupFilesDir/tunnels`, the configurations' wraps and the routes' alike, and both Keystore keys,
  `network-tunnels` and `network-tunnels-unlocked`, deleted with it so that no copy of a wrap made before can be
  opened (the security review of W7's part 2, m6); and the apps whose own proxies the user chose to log, on disk and
  in memory (`LoggedApps.wipe`, ADR 0052, decision 8, R3), which the running tunnel stops logging at once.
- **PanicKit.** Both editions answer [PanicKit](https://guardianproject.info/code/panickit/) triggers, as ADR
  0040 decided for Advanced. PanicKit's rules hold: a trigger app may make an app destroy data only once the user
  has connected the two, and the connection is never made automatically. With the profile on:
  - from the connected trigger app, the answer is the wipe above;
  - from any other app, the connected app's package under another signing key, a trigger with no sender (a plain
    `startActivity`), or one another app passed on with `FLAG_ACTIVITY_FORWARD_RESULT`, the answer is only to lock
    Advanced, and it clears nothing, the flows in memory included; Basic, which has no lock, does nothing.
    Clearing memory stays with the connected trigger, the screen-off and the wipe. So an app that sends the trigger
    on its own cannot make Datapavan delete anything, nor take its own proxy's address out of "Now" (ADR 0052,
    decision 8, R8: no app makes Datapavan keep less).

  This answer to a trigger that is not connected is proposal 3 of the proxy record's plan, approved by the maintainer
  on 2026-11-24 («تایید شد», "approved"); before it, this decision also cleared the flows in memory. It follows PanicKit's own
  guidance, checked at [its source](https://guardianproject.info/code/panickit/) that day: "default responses should
  be non-destructive", and a destructive response comes only from a trigger app the user connected. Locking destroys
  nothing.

  The responder is a small exported activity with no screen. It is added to each edition's allowlist of exported
  components (ADR 0045, decision 9). The protocol is a few intents; the project implements it itself rather than
  take its library (`info.guardianproject.panic:panic:1.0`), as ADR 0037 kept to Android's own cryptography. The connected trigger app is pinned by
  its package and signing certificate when the user connects it; the library pins by package alone. A connection is
  never replaced from outside: while one app is connected, another's CONNECT is refused until the user disconnects in
  Settings, and the connected app's own DISCONNECT is confirmed by the user behind the lock. Onboarding names Ripple,
  the trigger app the responder was tested with, without installing anything. Wasted is a responder, not a trigger:
  PanicKit can start it from the same Ripple trigger beside Datapavan, and it offers a tile, a shortcut and a wipe
  after the phone stays locked too long.
- **The tunnel after a wipe.** A wipe while Advanced's tunnel runs keeps the chain only in memory until the tunnel
  stops, so the chosen apps never go out directly (VPN.md: "Advanced must not become the leak").
  **The next start, the maintainer's decision of 2026-11-30** (W9 part 1's review, N5; «بله، بساز», "yes, build it"):
  a start the user did not make, Android's always-on VPN at a boot or once the network process ended, while onboarding
  has not run to its end, holds every app but Advanced's own until onboarding's start step is passed. Every wipe's
  share in the network part takes that step back before any store goes (W9 parts 3 and 3b's review, E2): the forgotten
  code without the profile included, whose wipe neither sweeps nor deletes onboarding's file, and a whole wipe cut short
  before its sweep, which deletes the file after. A fresh install has no always-on VPN unless the user set one, so no
  marker of a wipe is written anywhere: on disk the absent or unfinished file is the only sign, and a new user's phone
  has it too. "Set up again" replays the steps apart from those passed, so that onboarding stays done and holds nothing. Held
  is the chain's held way, the one the profile's start uses while its tool is not found (no tool's UID, a port nothing
  answers on), over every installed app; no WireGuard configuration's route is handed meanwhile, so that a tunnelled
  app falls to it too, an app installed meanwhile is answered the same way, and no app is left out of the tunnel, so
  that every flow is refused and none goes directly. The user's own start, from onboarding's start step, the network
  screen's switch or the tile after the phone's unlock, goes the normal way, with nothing chained after a wipe until
  the user chooses again. While the process that ran the wipe still runs its tunnel, its frozen copy keeps working and
  nothing changes. Meanwhile every network screen says only "Turn the VPN off to see its settings." beside the switch
  that stops it (`Frozen`): neutral words, yet a network screen that shows nothing else is itself a sign, to someone
  who knows Advanced, that something was erased while the VPN ran (a wipe, or "Forgot the code"), until the VPN stops.
  A stated limit (DESIGN §8, A2; W9's threat model's fixes, the claims review's J-2).
  **If that process dies** (amended by the maintainer on 2026-12-22, «بله، راه تازه», "yes, the new way"; drafted with AI help),
  the tunnel comes back by itself ([ADR 0034](0034-network-permissions.md), amended the same day) and goes on as it was: the
  same tool, the same apps through it, the same apps left out, the same resolver. Holding every app instead, as after a restart
  of the phone, would cut the phone's internet at the worst moment and is itself a sign; leaving the tunnel off would send the
  chained apps out directly.
  - **Where the copy is:** while the tunnel runs, a job of the network part's own is scheduled with Android, and its transient extras
    hold the copy (`Carried`). It runs only where nothing made it anew, in a process of its own (ADR 0034, amended the same day),
    which hands the copy back to Android unopened. Android keeps such a job in its own memory, writes only persisted
    jobs to a file, gives a job back to its own app alone, and prints the size of its extras in `dumpsys` and a bug report,
    never their content (AOSP, Android 10, 14 and 16 by the parts read). It outlives the app's process; a "Force stop", an
    uninstall and a restart of the phone take it.
  - **No sign of a wipe:** the job is there for every user whenever the tunnel runs, with nothing in it before a wipe, always 64
    KB, and is made anew at times drawn at random, five minutes in the mean, since Android also prints how long ago a job
    was made. Nothing of a run after a wipe is written to the disk: not the tunnel's state, nor how often it came back, which is
    counted in the same job.
  - **What is in it:** the chain, its apps, its tool with host and port, and the user name and password of the tool's proxy; the
    apps left out; the choice of a network's proxy; blocking's settings and, where they fit, the audit's scans; the setting for
    names; and which app goes to which WireGuard configuration, by number. **Never a configuration:** no key, server or name, so
    that after a return its apps wait, and never go directly.
  - **Its end:** it goes when the tunnel stops. Where Android gives the app up and starts it no more, it runs out after twenty
    minutes at the least, and later where Android holds jobs back, as on a phone that idles, and is then what brings the tunnel back ([ADR 0034](0034-network-permissions.md), amended the same day). Its bytes
    then stay in the memory of Android's system process until that is used again, as those of the frozen copy do
    in the network part's: only who can read that process's memory finds either.
  - **With no copy** (a maker's Android that keeps none, or one larger than the job): the tunnel comes back and holds every app,
    as above. Android's own start of the service alone says that a tunnel ran. After an update of Advanced it stays off.
  - **The check:** `scripts/verify-held-start.sh` and `lab/handover`: a wipe, a death, the same way out through the tool and no
    flow outside; the job's size before and after; no file; and the same with the job taken away. *Not run yet.* No phone of a
    maker's is tried yet, and a Samsung is to be before 0.2.2.

  Onboarding's start step, by "Start" or "Not now", releases the hold: the routes are handed from the
  stores as at a normal start, and the apps left out are left out again. The network screen and onboarding say so in
  their first line, behind the code, with the way to release it; the ongoing notification stays as it is, under the
  profile the neutral "On". The other choice, a start with nothing chained, kept every app working and sent the
  formerly chained apps out directly from the user's own address, which the network beneath sees, until the user chose
  them again; holding costs every app its connectivity until the user opens Advanced instead.

### 8. Honest limits, told when the user chooses

The question's screen, the switch's screen and the website say, in plain words (as built in W9's part 3: both screens
compose the same costs, `ProfileCosts`, and limits, `ProfileLimits`, in each edition, and the website's guide for
phones that may be searched, `site/content/phone-search/`, says them in English until part 4's translations):
- **The apps can be found.** Without root an installed app cannot hide itself. Settings' list of apps shows both
  editions. While Advanced runs, Android shows its key icon; and once the user has let Advanced set up its VPN,
  Android's VPN settings name it, even while it is off (W9 part 3's audit, minor 3). Android's own records
  can show that the apps were used: screen time, battery and data use, and the list of recently opened apps. A
  searcher who has the unlocked phone can see that the apps exist.
- **The aim is that nothing useful is found, not that nothing is found.** What a searcher can learn from the apps
  is what the phone already shows: which apps are installed. The apps keep no history of what the user did or
  what other apps did.
- **The switch itself shows.** Settings shows that "Keep nothing on this phone" is on.
- **Where your circumvention tool connects shows in "Now".** While it runs, and for ten minutes after each of its
  connections ends, its servers, bridges and relays, and the sites it reaches directly for the apps you send through
  it, are in "Now" within this screen-on session, behind Advanced's own code. Someone who gets that code sees them,
  and can have a bridge or a server blocked for everyone who uses it. Said in Advanced only (`profile_tool_servers`).
- **Screen-off use of the microphone and cameras.** Datapavan does not show what used the microphone or a camera while
  the screen was off. On Android 12 and later Android's privacy dashboard does, and with the grant over USB "Now" shows
  Android's own record of it; on Android 10 and 11 Android itself shows none of it, and a phone's maker may have added a list of
  its own (ADR 0060). Nor does Datapavan show which app last read
  the clipboard, which Android records but shows on none of its screens (ADR 0060, amended 2026-12-19).
- **Some things are lost.** The plan's undo and its check that a change came back work only until the screen
  turns off; each audit scans every app again; a wipe means choosing the chained apps again.
- **To leave no trace of the apps at all,** uninstall them before the search and install them again afterwards
  from a source you trust. An APK file left in Downloads would be found too. What uninstalling loses is said for
  each edition (W9 part 3's audit, major 7, which found "almost nothing is lost" too much for Advanced): Basic loses
  its settings, and with this setting off also the plan's journal and the sensor review; Advanced loses its own
  code, the WireGuard configurations, the chain's apps and the trackers allowed too, all of which the user sets
  again. Google Play keeps Basic in the Google account's list of the user's apps after it is removed.
- **Android's private space** (Android 15 and later, where the maker offers it) hides the apps installed in it
  from the launcher, Recents, notifications and Settings while it is locked
  ([AOSP](https://source.android.com/docs/security/features/private-space)). Basic can go there, but then it checks
  only the space's own apps and their use, not the rest of the phone (W9 part 3's audit, major 6, which amended
  "It suits Basic": a profile's apps see only that profile's). It does not suit Advanced: the space's apps are
  stopped while it is locked, and a VPN covers only the apps of its own profile. A searcher may also demand that the
  space be opened. The page about the app's own copy ("Is this copy genuine?") says so as a plain fact wherever the app
  runs for an Android user other than the phone's first (a private space, a work profile, a clone or dual-app profile,
  another user): that Android keeps each space's apps apart, so Datapavan sees and checks only the apps in its space.
  It is Android's own separation, never one of [ADR 0040](0040-own-safety-in-an-untrusted-environment.md) decision
  4's signals, which name only app cloners that run Datapavan inside another app (W9's threat model's fixes, M8; the
  audit's J12).

Two more limits of W9's threat model's fixes are stated in DESIGN §8 (the first also in decision 3's table), not on
these screens (the claims review's m-6):
- **Your tool keeps the name and password Advanced made.** The user name and password Advanced generated for the
  tool's proxy stay in the tool's own settings, which no Datapavan wipe reaches; where the password was made before
  0.2.0, before the user name was, the name is `datapavan`, which names Datapavan there (M11; §8, A8).
- **A tile you added shows on the lock screen.** The Quick Settings tile "Datapavan" shows its name and whether its
  VPN is on, also while the phone is locked (m4; §8, A1).

### 9. No disguised icon or name

An activity-alias can give an app another icon and another name in the launcher.

**What the field does:**
- **Signal** lets users change its icon on Android, and from version 6.21.3 (May 2023) the name under it too
  ([AlternativeTo](https://alternativeto.net/news/2023/5/you-can-now-change-signal-s-icon-and-name-to-make-it-look-like-another-app)).
- **Proton VPN**, on Google Play, offers a disguised icon and name, for phones that soldiers and police inspect.
  Its page says that Android's "VPN connected" notification cannot be hidden, and advises disconnecting before
  a search ([Proton](https://protonvpn.com/support/disguise-app-icon)).
- **Tella** changes its name and icon, or hides behind a working calculator. Its page says that its name and
  icon "will remain visible in the Android settings", and that camouflage will not stop someone who is actively
  searching the phone ([Tella](https://tella.app/features)). Tella is on Google Play and F-Droid
  ([README](https://github.com/Horizontal-org/Tella-Android)).

**Google Play.** Play's Misrepresentation policy forbids apps that "misrepresent or conceal their ownership or
primary purpose" ([Google](https://support.google.com/googleplay/android-developer/answer/9888689)). It names the
store listing's title and icon, not an icon the user chooses inside the app, and Signal, Proton VPN and Tella ship
in-app disguises on Play. So Play's policy does not settle the question; a reviewer could still read "conceal"
against it.

**Weighed:**
- **It hides less than it seems to.** It changes the launcher and nothing else: Settings' app list, the battery
  and data use screens and notifications keep the real name. For Advanced, the VPN gives it away each time: the
  key icon, the VPN page and the consent dialog all name Advanced.
- **At a serious search, a disguise found is worse than an app in plain sight.** Datapavan is a security audit, a
  lawful and ordinary kind of app. A "Weather" app that turns out to be Datapavan reads as concealment, and invites
  the question of what else is hidden.
- **It works against what the project teaches.** ADR 0024 teaches users to trust Datapavan by its name and its
  signing key, and to distrust copies that pose as something else. ADR 0045 keeps the full names under the icons.
  An official Datapavan that poses as another app blurs both lessons.
- **The glance has a better answer.** For a relative or a partner who looks at the home screen, Android's private
  space hides Basic completely where the phone has one (though Basic then checks only the space's own apps, decision
  8), and uninstalling hides both editions. A disguise covers the
  launcher only, and may fail at the worst moment.

**Decided:** no disguise is offered. This is below the field on the glance case, on purpose. The condition for
reopening it (the maintainer, 2026-11-14): tests with real users, people at risk among them, such as the redesign's
tests (ADR 0045, decision 8). Until then it stays closed. If those tests show that the glance is common where private
space is missing, a later ADR could offer a neutral icon and name, for Basic only, that imitate no real app. It
would be off by default, outside the first run, with the risk stated beside it. Google Play's policy would not be
the reason either way, as said above.

### 10. No duress code and no decoy

A duress code is a second unlock code that wipes; a decoy is a second code that shows an empty app.

**What the field does:**
- **GrapheneOS** offers a duress PIN and password for the whole phone. Entered anywhere the phone asks for its
  credentials, it irreversibly wipes the phone and its eSIMs; the wipe "cannot be interrupted"
  ([GrapheneOS](https://grapheneos.org/features)).
- **Tella** offers deletion after 5, 10 or 20 failed unlocks, off by default ([Tella](https://tella.app/features)).
- **Wasted** locks or wipes the phone on triggers, among them a duress password through a companion app
  ([Wasted](https://github.com/x13a/Wasted)).

**Weighed:**
- **Android's limits.** Without root, no app sees the phone's unlock code. A duress code for the phone exists only
  in the operating system. Apps that try from outside watch the lock screen through an accessibility service,
  which is the access Datapavan's audit warns about; Datapavan never holds it.
- **A duress code in Advanced's own lock** would wipe only what the profile already does not keep: the chosen apps
  and the password. The gain is close to none.
- **A decoy adds deception, not protection.** With the profile on, the apps already show what a decoy would: an
  app with nothing in it, honestly. A decoy would need the real data kept somewhere to show it to the right code,
  which is the opposite of keeping nothing; and found by someone who knows the app, or in an extraction, it is
  worse than having nothing.
- **Wiping in front of a searcher can itself be charged.** In 2025 a traveller whose phone was said to have been
  wiped by a duress code during a border search was charged under a law against destroying property to prevent
  its seizure, and pleaded not guilty ([Freedom of the Press Foundation](https://freedom.press/digisec/blog/protester-targeted-by-doj-over-phone-wiping-duress-passcode/), 2026-07-29).

**Decided:** no duress code, no decoy and no wipe after failed unlocks. The profile's answer is that at the moment
of a search there is nothing left to wipe: nothing is kept, memory clears when the screen turns off, and a wipe,
if the user wants one, happens before, through the button or a panic trigger. The website's guide for people whose
phone may be searched names GrapheneOS's duress code and the case above, so that the user can decide; the apps do
not recommend it.

### 11. Tests, and when it is done

On the Android 10, 15 and 17 emulators and the Galaxy A40, with debug builds where a check needs `run-as`:
- **A scripted session under the profile:** an audit, a change through the plan and back, a sensor review, and in
  Advanced the tunnel with a chain and traffic from several apps. Then the screen is turned off and on again.
  Afterwards:
  - app-private storage holds no journal, no sensor review, no scan results, no log database or write-ahead log,
    no wrapped day key, no log key pair in the Keystore, no tool, host or port, and no key the user pinned or
    confirmed;
  - the network screen and the "Now" view show nothing from before the screen turned off;
  - ADR 0046's flag notice and baseline for each app (with ADR 0061's numbers) left nothing in storage, and the
    sensor log, the counts by kind of destination and the hellos' hashes (ADRs 0060 and 0061) nothing in memory from
    before the screen turned off;
  - a connection kept open before the screen turned off is stated nowhere, and twelve minutes later for no longer than
    since the screen came on (read from the screen by the connections' own lab, `lab/own-connection`, on Android 10, 12, 15
    and 16);
  - no chained destination appears on any screen or in logcat;
  - `dumpsys notification` shows no ongoing notification but the neutral one, hidden on the lock screen;
  - the widget provider is disabled, and a widget placed before shows only the mark;
  - the page "If Datapavan is wrong", opened from "Now" and left by its own way back and by Home, changed no file and nothing on
    the clipboard, and is in no card in Recents (`scripts/verify-profile.sh`, step 3a);
  - `dumpsys activity recents` lists no visible task of either app once the user has left it;
  - the plan's round trip to Settings and back still works.
- **The check from a second phone** (`scripts/verify-second-memory.sh`, by the debug builds' commands and by taps): under the profile a yes makes no lasting key, the page for the digits is the same as without it, and the page behind its button names the profile after a tap on "Why?" alone;
  what is remembered is in no file and is gone once the screen was off; turning the profile on, and a wipe, take the file and the lasting keys.
- **Turning the profile on** deletes, at once, what it would not have kept; **turning it off** restores nothing.
- **PanicKit:** a test trigger app connected to the responder makes it wipe everything decision 7 names; the same
  trigger from an app that is not connected only locks Advanced and clears nothing, the flows in memory included
  (decision 7 as amended on 2026-11-24), and deletes no file. Checked by hand once with Ripple, with Wasted answering
  the same trigger beside Datapavan. The model-based test of ADR 0037 gains the profile and the wipe among its steps.
- **Ordinary use keeps everything:** with the profile off, the journal survives a restart, the log keeps the chosen
  retention, the widget and the summary show, and the app's card stays in Recents, blank.
- **Measured:** the time of a full audit without the scan's results on the A40, which decision 8 states to the user.
- **The lab's record:** what Android's own records show of the apps after a session (screen time, battery and data
  use, recently opened apps, notification history, Recents on each launcher tested), published as the evidence
  behind decision 8's text.
- **Words:** the question, the switch, the limits and the neutral notification text, in the eight languages, made
  and reviewed as ADR 0030 sets out. PRIVACY.md lists what each edition keeps, with and without the profile.

The profile is done when all of the above pass in CI or in the release check (ADR 0039), and the threat model
(DESIGN.md §8) names it in its row on seizure and inspection (since W9's threat model's fixes, the rows A1 to A4, on
someone who looks at the phone, a searcher and an extraction before and after the first unlock).

## Best in class, checked on 2026-11-14

| Tool | What it offers for a searched phone |
|---|---|
| Tella | A lock required at install, locking at once by default; "Quick delete", a slider on its home screen; deletion after failed unlocks, off by default; camouflage ([Tella](https://tella.app/features)) |
| Molly | Its database encrypted under a passphrase, locking by itself under conditions the user sets, and "RAM shredding" ([Molly](https://github.com/mollyim/mollyim-android)) |
| Briar | A lock of its own with a timeout of inactivity ([manual](https://briarproject.org/manual/)); answers PanicKit by signing out, with deleting the account as an opt-in answer ([issue 204](https://code.briarproject.org/briar/briar/issues/204)) |
| Signal | A screen lock of its own ([Signal](https://support.signal.org/hc/en-us/articles/360007059572)), "Incognito keyboard", which Signal says keyboards may ignore ([Signal](https://support.signal.org/hc/articles/360055276112-Incognito-Keyboard)), and a changeable icon, and on Android name ([Signal](https://support.signal.org/hc/en-us/articles/6325632279834-Change-the-Signal-app-icon-on-your-phone)) |
| Guardian Project's PanicKit | Ripple as the trigger; responders such as F-Droid, NewPipe and Zom hide, lock or clear; destructive answers only after the user connects the apps ([PanicKit](https://guardianproject.info/code/panickit/)) |
| Proton VPN | A disguised icon and name; says the VPN notification cannot be hidden ([Proton](https://protonvpn.com/support/disguise-app-icon)) |
| GrapheneOS | A duress code that wipes the whole phone ([GrapheneOS](https://grapheneos.org/features)) |
| Android 15 | Private space, which hides its apps while locked ([AOSP](https://source.android.com/docs/security/features/private-space)) |

**Honestly:**
- **Above the field:**
  - The core: what the apps can compute again is not kept at all. Tella, Molly and Signal must keep messages and
    files, so they encrypt and lock them; Datapavan's data can be recomputed, so it can afford to keep nothing.
  - One question sets everything, where the field offers separate switches.
  - Memory is cleared when the screen turns off.
  - Behind it all, the log's keys are destroyed rather than its rows deleted (ADR 0037).
- **At the field's level:** the lock, the PanicKit answer, screen security and the incognito keyboard flag.
- **Below the field, on purpose:** no disguise (Signal, Proton VPN and Tella offer one) and no wipe after failed
  unlocks (Tella offers one), for the reasons in decisions 9 and 10.
- **Not done:** Molly's overwriting of free memory. The JVM cannot promise that a value is gone, and reading
  another app's memory needs a root exploit, which ADR 0037 already accepts as a limit.

No frontier research is needed. One piece of lab work is: measuring what Android's own records show (decision 11).

## Consequences

- **People at risk answer one question** and get everything this ADR lists. Ordinary users see one question at the
  first run and nothing else changes for them.
- **Costs under the profile:** the plan's undo and its check that a change came back last only one session; each
  audit is a full scan; Recents no longer brings the app back; after a wipe, the chained apps are chosen again;
  each check of a phone through the Verifier starts as a first check once the screen was off.
- **Build:** a PanicKit responder in each edition, added to the allowlists of exported components; the switch read
  by the journal, the review, the scan, the log, the chain, ADR 0046's views and the activities' task setup.
- **Documents to change when it is built:** PRIVACY.md (what each edition keeps, Advanced's items included), DESIGN.md
  §6.4 and §8, W9's onboarding in §13.2, and the website's guide for people whose phone may be searched.
- **RESTRICTED-REGIONS.md's row on phone inspection** points here.
- **Strings in eight languages,** with the closest reading for the question and the limits, which carry real weight.

## How it is built (W9, part 1)

Built on `w9-profile`, 2026-11-29, from the brief of W9's part 1 and its one audit (1 critical, 5 major, 6 minor),
with the maintainer's word on what a wipe keeps.

- **The switch.** `safety/Profile.kt` in `:shared`: the file `noBackupFilesDir/profile`, written whole through
  `AtomicFile`, under a lock file beside it (`profile.lock`), shared for reads and exclusive for writes, with a mutex
  inside each process, since a `FileLock` belongs to the whole JVM (`LockedFile.kt`). It is read from the disk at every
  read. "Yes" and "I'm not sure" store `on`, "No" `off` (`Profile.answer`, the one call part 2's onboarding and part
  3's question make). Unasked, Advanced reads it as on and Basic as off. After a write each process is told by a
  receiver that is not exported (`org.visadahyu.datapavan.ProfileReceiver`; `org.visadahyu.datapavan.network.
  ProfileReceiver` in `:network`), which starts it if needed; and each process brings its stores into line at its start,
  so that a change cut short is finished. The switch is the only source of the profile's flag: the stores' own flags
  (`LoggedApps`'s, `TunnelStore`'s state) are applied again from it, and no store writes where nothing changes.
- **What the profile keeps in memory.** The audit's journal, sensor review and scan results live in `SessionMemory`,
  cleared at screen-off and at the process's end; the plan's trip to Settings keeps them. The log's retention reads 0
  whatever is stored, and turning the profile on stores 0, which turning it off leaves. The tool, its host and port live
  in the network process's memory and are found again at each start; until the tool is found, the chosen apps are
  handed to the engine with no tool's UID and a loopback port no tool uses, so that none goes directly (the audit's
  critical 1). At each screen-off and screen-on the engine's live memory is cleared (`Engine.nativeClearActivity`) and
  "Now" drops its copy; "Now" opens only once the clear of this screen-on has run. Tracker blocking reads the audit's
  scan from the audit's memory through a service that is not exported (`ScanShare`), and keeps every code-dependent row
  without it.
- **Turning it on** deletes, after one confirmation and in Advanced once a code is set, the journal and its backup,
  the review, the scan's file, the log (its database, write-ahead log, day keys and key pair) and the tool, its host
  and port; the apps whose own proxies were chosen leave the disk; the configurations go under key B. Each store is
  cleared through the store, so that no copy in memory writes a deleted file back. Turning it off restores nothing.
- **The wipes** (`Wipe.kt`). Layer 1: each store's own wipe in its own process. Layer 2, the sweep, by the wipe's owner
  (Basic's main process, Advanced's `:network`) once every process's part is done: the whole data folder but `lib`
  (the system's link to the native libraries), every entry under `files`, `no_backup`, `cache`, `databases` and
  `shared_prefs` that the registry does not keep and every other entry whole (`code_cache`, a `getDir` folder), the
  device-protected data folder whole, preferences by `deleteSharedPreferences` and databases by `deleteDatabase`, then
  every alias of the app's AndroidKeyStore but the lock's, after the audit's part, so that its attestation key in use is
  not deleted under it. Crash-safe by markers (`wipe-network`, `wipe-app`, then `wipe-sweep` last, which the sweep
  deletes last; a part that finds its marker without the sweep's writes them all again), each holding the wipe's kind;
  no count or date of wipes is kept. The button and the connected trigger keep the code, its count and the pin (`Wipe.KEEPS_LOCK_AND_PIN`, the
  maintainer's word of 2026-11-29); "Forgot the code" under the profile is the same wipe and takes the code too, and
  without the profile takes the network part's stores and the code, never the audit's journal. A wipe also finishes
  every task of the app, cancels its notifications and clears what it copied. A wipe while the tunnel runs freezes its
  chain, the apps left out, the configurations' routes, the choices to send apps through a network's own proxy and
  blocking's settings in memory (`Frozen.kt`) until it stops: no app sent through the tool, a configuration or the
  user's own network proxy goes out directly, not even one installed after the wipe, and blocking goes on. After it
  stops, the next start finds the stores empty and runs with nothing chained (decision 7, open for the maintainer).
- **The registry** (`safety/Stores.kt`) lists every file, folder, preference file, database and Keystore alias of both
  editions with its process and fate, and patterns for the names built at run time (the hardware check's aliases,
  `AtomicFile`'s `.new` and `.bak`, androidx.profileinstaller's records). A JVM test fails on any call in the sources
  that makes a store (`getSharedPreferences(`, `getDefaultSharedPreferences(`, `File(…Dir`, a folder's `resolve(`, a
  template on one, `createTempFile(`, external and device-protected storage, `KeyGenParameterSpec.Builder(`,
  `KeyProtection`, the Keystore helpers, an alias's constant, `deleteDatabase`, Room, DataStore and the rest) without
  naming its entry on its line, on a comment naming one at a site the test does not list, and on any entry no code
  uses.
- **PanicKit, as read** from Guardian Project's library at aa55a38 (2019-07-05; `Panic.java`, `PanicResponder.java`,
  `PanicTrigger.java`, `PanicUtils.java`, static reading): three actions, `info.guardianproject.panic.action.TRIGGER`,
  `CONNECT` and `DISCONNECT`, each an activity the sender starts for a result, so that the receiver reads the sender
  with `getCallingActivity()` (`PanicUtils.getCallingPackageName`). A trigger app (Ripple) declares a CONNECT activity
  and no TRIGGER one (`PanicResponder.resolveTriggerApps`); its `sendTrigger` starts every enabled responder's TRIGGER
  activity for a result when it runs from an activity, and by a plain `startActivity` otherwise, which no responder can
  trace. A responder connects by sending the trigger app a CONNECT of its own for a result
  (`PanicResponder.setTriggerPackageName`), and keeps the trigger's package name alone. Datapavan's responder
  (`panic/PanicActivity.kt`, in the main process of both editions) is exported with no permission, has no screen and
  finishes at once; it reads only the action, the sender and whether `FLAG_ACTIVITY_FORWARD_RESULT` is set, which
  another responder could set to pass Ripple's launch on with Ripple as its sender (checked on the emulator: the flag
  reaches the responder). The rules are a pure function the JVM tests hold (`PanicDecision`). A connection is confirmed
  on a screen of the responder's own, reached with the trigger's request forwarded, behind Advanced's lock, naming the
  app, its package and its certificate's first bytes and what a trigger will do; the pin (`noBackupFilesDir/panic`)
  holds the package, the signer's SHA-256, checked with `hasSigningCertificate` so that a rotated signer passes through
  its lineage, and the answer while the profile is off: Advanced "Lock" or "Delete everything", Basic "Close the app"
  or "Delete everything".
- **Recents, the keyboard and the clipboard,** with the profile on: every task is marked excluded from Recents at each
  resume and as the switch changes (`ScreenProtection`), and on Android 10 and 11 a window ignores touches while another
  app's covers it; every Compose field asks the keyboard not to learn (`ProtectedContent`, `InterceptPlatformTextInput`,
  Compose fields only, which are all the apps have); every copy goes through `SensitiveCopy`, the only caller of
  `setPrimaryClip` (`scripts/check.sh`), marked sensitive under the profile and for a secret always.
- **Checked by** JVM tests (the answers, the file under two writers, each wipe's survivors against the registry, a wipe
  cut at every step, PanicKit's callers, the lock, the routes before the tool is found and after a wipe, the registry
  over the sources), ADR 0037's model-based test with the switch and the full wipe among its steps, and the emulator's
  `profile` shard (`scripts/verify-profile.sh`, with the project's PanicKit fixture `scripts/panic-fixture`).

## How the question is asked (W9, part 2)

Built on `w9-onboarding`, 2026-11-30. Decision 1's question is one screen of `:shared`, `safety/ProfileQuestion.kt`,
which Advanced's onboarding composes at its second step and Basic's first run will in part 3: the question in decision
1's words, decision 8's costs and limits before the answers, the answer stored through `Profile.answer` once chosen,
"Yes" or "I'm not sure" on a phone whose switch is off now first confirming what turning it on deletes (decision 4), and
part 1's screen after "I'm not sure". In Advanced, "Yes" and "I'm not sure" ask for Advanced's own code first where none
is set (decision 6), and ADR 0046's summary is asked below the question on the same screen, off with the profile. While
the switch is unasked, onboarding's first two steps, the only ones it shows then, are not behind Advanced's lock: nothing
is kept then, and the question comes before any code. Its setup checklist is, as every other network screen is, so that
before the answer it asks for the code first (part 1's review K1). Onboarding's file, `noBackupFilesDir/setup`, is kept
by the profile and deleted by the full wipe, which decision 7 lets keep no more than the switch, the appearance, the
language, the data packs, the code and the pin: after a wipe onboarding runs again, behind the code the wipe keeps.
After a forgotten code without the profile, which keeps the file, onboarding opens again at its start step. With
the profile on, the retention's step is not shown; turned off later, the retention is asked again (on the profile's
screen and the setup checklist) and the summary stays off until its switch is turned on.

## How it is built (W9, part 3)

Built on `w9-reach`, 2026-11-30, from the brief of W9's part 3 and its one audit (1 critical, 9 major, 6 minor), with
the coordinator's answers to its questions. The profile reaches the one-app and one-tool choice (ADR 0052, decision 8,
R3 and R10), apps' own proxies (R9), tracker blocking (ADR 0053, decision 8 (c)), the tools' own connections (ADR
0046, decision 3), and Basic gets its own question (decision 1).

- **Basic's question.** `DatapavanApp` (`app/.../ui/AuditScreens.kt`) reads off the main thread whether to ask
  (`AuditProcess.asks`: not Advanced, and the switch unasked) and composes part 2's `ProfileQuestion` alone
  (`BasicQuestion`) until it is answered; no audit runs before. Back leaves the app with the switch unasked. Where
  0.1.x left the journal or its backup, the sensor review's preferences or the scan's file
  (`AuditProcess.keepsAnything`), an answer that turns the switch on first shows part 2's confirmation naming what goes
  (`confirmsDeletion`). Nothing reads the location, the SIM or the language for it.
- **The costs and limits on both screens.** The switch's screen (`ProfileSection`, both editions) now shows decision
  8's limits (`ProfileLimits`) beside the costs, as the question's screen does. The costs gain, in Advanced, where the
  tool connects (`profile_tool_servers`). The limits are `profile_limit_found` and, in Advanced,
  `profile_limit_found_advanced` (the key icon, and Android's VPN settings, which name the app once it was let set up
  its VPN, even while it is off), `profile_limit_aim`, `profile_limit_uninstall` with what each edition loses
  (`_basic`, `_advanced`) and, in the Google Play edition (`Profile.play`), that Play keeps Basic in the account's list
  of apps (`_play`), and private space for each edition (`profile_limit_private_space_basic`, now saying that Basic
  there checks only the space's apps, and `_advanced`). Part 2's `profile_limit_tool` is gone: its two halves are
  `profile_limit_found_advanced` and `profile_tool_servers`. The full audit's time under the profile (decision 11) is
  not in the words: the coordinator measures it on the A40 before part 4, so that decision 8's cost sentence is
  translated once.
- **The audit at screen-off.** Under the profile the main process's screen-off receiver (`AuditProcess`,
  `audit/SessionMemory.kt`) clears `SessionMemory` and finishes every task of the app, in both editions, with or
  without Advanced's code (part 1's loose end 2), so that the result on screen and an opened app's page go with the
  memory. A screen-off Android held for the process until the screen was on again ends the tasks of before, of either
  process, never a screen opened since (BH1, 2026-12-13; decision 3's note on Android 14 and later). The audit's saved screen state is kept under the memory's session (`SessionMemory.session`: a random id of
  this process, never written, and the count of clears), so that state Android restores after the process ended, or
  after a clear the receiver missed, finds nothing of its own and the audit runs again (the audit's major 4). Leaving
  for Settings keeps all of it, since the screen stays on.
- **The one-app and one-tool choice at screen-off.** `NetworkProcess`'s screen watch (`clearScreen`, in the order
  `clearSequence` holds): on its worker, behind any change of the switch, `LoggedApps.clearSession` drops the session's
  choices of both kinds and why any ended; then, on the main thread, the running service hands the engine the choice
  without them (`NetworkVpnService.handChoice`, through a handle the service sets in `onCreate` and clears in
  `onDestroy`, never `startService`, which Android may refuse from the background); then the engine forgets the live
  view (`Engine.nativeClearActivity`); and only then is `Screen.cleared` raised. A screen-on runs the hand-over, the
  clear and the raise. Every other change of `LoggedApps` is handed the same way. "Now" shows the engine's view only
  while Android says the phone is interactive, the screen-on has reached the process and its clear has run
  (`LockGate.screenCleared`), checked in `Guarded(now = true)` at every drawing and in "Now"'s refresh loop (review N6
  of part 1). `NetworkProcess.ensure` waits, at most 12 seconds, for the start's bringing into line and a pending
  wipe on the worker. The debug command `tunnel-profile` no longer writes `LoggedApps`'s flag: the switch's file is
  its only source. Under the profile every string of the choice's screens that says "log" has a `_profile` form
  (`ui/ProfileWords.kt`): the choice is "Show in full where APP connects through a proxy" and "Show where TOOL
  connects for itself", lasts until the screen turns off and records nothing; `proxy_app_log_switch_on` and
  `tool_log_switch_on` are never shown there, the switch being off.
- **The list of the chosen** (the maintainer's decision of 2026-11-25, unit C's open item). While any app or tool is
  chosen, the switch's note links "See them" to `ChosenActivity` (network process, behind Advanced's own lock, not
  exported): the apps, then the tools, each with its label and a "Stop" (`LoggedApps.stop`, R6 at once). Under the
  profile it says "Only until the screen turns off."
- **The counters.** `Engine::clear_activity` now also sets back to nought every counter from `PROXIES_DECLARED` on
  (`Counters::forget_kinds`, 61 to 85 in `Counters::each`'s order): the proxies' six (declared, passwords, inferred,
  substituted, taken back, covers kept out), tracker blocking's four (`BLOCKED_LOOKUPS`: lookups, connections,
  addresses, holds), unit U's two (`PROXY_ASSOCIATIONS`) and the network's own proxy's thirteen (`BENEATH_TRIES`), each
  of which says that an app used a proxy, met a tracker or went through the network's proxy. The next hand-over carries
  the noughts. Counters 0 to 60 stay: flows, bytes, packets, errors and the tunnels' health, which name no app, host or
  kind of app behaviour, though some of them say that a tunnel or ECH was used at all (the audit's minor 5). The
  switch's row in the network part, which shows that a proxy was seen (`LogSwitch.seen`), restarts from the counters
  at each clear. A clear asked in the moment of an engine swap, with no engine in place, waits under the lock that
  hands the engine its settings and is applied to the next engine before it takes its place (`network-jni`'s
  `clear_running`, `CLEAR_PENDING`, `start_next`; the audit's major 3); the tunnel's stop forgets it.
- **The substitution's memory is kept** (the coordinator's decision of 2026-11-30 on the brief's question 1, against
  DESIGN.md's W9 row as first written, confirmed by the maintainer on 2026-11-30 with the counters' reset, «بله، بساز»;
  the question whether to reverse it for the reset is settled). Forgetting a messenger's last direct connection and the names it looked up would name its next ordinary
  flow "through a proxy" for up to ten minutes after each screen-on (ADR 0052, decision 5; ADR 0025, decision 4), a
  false fact on screen, while keeping them shows nothing earlier: no screen shows why a flow was not named a proxy, and
  the entries expire on their own.
- **The log switch under the profile** (the audit's critical 1). `ChainSettings.logDestinationsInEffect` is off under
  the profile and in a wipe's frozen copy, whatever is stored; the engine's three call sites and every screen read it.
  As the profile turns on, `NetworkProcess.apply` stores the switch off, as it stores retention none, and has the
  running service hand the chain and the tunnels' routes again with only that value changed
  (`NetworkVpnService.handLogSwitch`), never a chain turned off, which would send the chained apps out directly. The
  switch is drawn off and greyed (`LogSwitchRow`), with `profile_sets_this` and `log_switch_note_profile` under it.
- **Blocking's grades.** Under the profile the network part keeps the audit's scan in its own memory
  (`blocking/ScanMemory.kt`), never on disk: only installed packages at the version they were scanned at, merged per
  package from each read, never emptied by a partial or empty read, wiped by a wipe, gone with the process. The audit
  tells the network part once a scan is in its memory (`Profile.ACTION_SCAN`, from `TrackerScanner`), which then reads
  it (`BlockingFacts.readScan`) and hands blocking again. A wipe while the tunnel runs keeps the grades already handed
  until it stops (`Frozen.scans`, as for blocking's settings, review N1). While none is held, the blocking section and
  an app's blocking lines say `blocking_grades_wait`: the `code` rows are not blocked until the next check of the
  apps, so that no host an app's own function needs is blocked on a guess (ADR 0053).
- **PanicKit's CONNECT** locks Advanced first whenever a code is set (`PanicConnectActivity`, at its first start and
  not again after a rotation), so that the connection's screen always asks for the code, even over an open network
  screen: connecting gives another app the power to delete (part 1's loose end 4 (b)).
- **ADR 0037's model-based test** runs the network process's own sequences on its log (`NetworkProcess.logFollows`,
  `NetworkProcess.wipeLog`) and checks the stored retention against its own after each step (review K10 of part 1).
- **The network part's small settings, sealed: built** (W9, part 3b; the coordinator's decision of 2026-11-30 on the
  audit's major 9, confirmed by the maintainer that day). What Advanced keeps on disk under the profile beside the
  configurations was plain preferences of the network process: the chain's settings (`chain`), the apps left out
  (`left_out`), blocking's settings and allowances (`blocking`), the choices for a network's own proxy
  (`network_proxy`) and the names' settings (`network-dns`), and, without the profile, the apps and tools chosen one
  by one (`logged_proxies`). The lock keeps a person from reading them on screen; it does nothing against this ADR's
  third kind of search, a file-system extraction of a phone after its first unlock, which Android's file-based
  encryption does not stop, since its keys stay open from then on. All six are now sections of one file (and since W9's
  threat model's fixes, m2, a seventh, `network_state`, the network part's own state: the table above),
  `noBackupFilesDir/network-settings` (`network.SealedSettings`; `Stores.SEALED_SETTINGS`, whose fate is the sections'
  own), one AES-256-GCM wrap under key A (`network-tunnels`, which opens at any time, as `TunnelStore`'s routes are),
  with a label of its own in the associated data, so that neither store's file opens as the other's. An extraction of
  the files then yields nothing readable unless the extractor runs code as Datapavan with access to its Keystore; the
  file's presence and length still say that some setting is kept, never which. Each section is a `SharedPreferences`,
  so the stores and `Frozen`'s copies read it as they read their preferences; the file is opened once per process, at
  `NetworkProcess.apply` on the worker, and read from memory after, so that the engine's hand-overs never wait for the
  Keystore; `apply` seals the whole file again on a thread of its own, `commit` before it returns, each beside the old
  file and renamed into place, the seal and the flush outside the store's lock, so that a change on the main thread
  never waits for the Keystore (W9 parts 3 and 3b's review, S's minor 2); a store with every section empty keeps no
  file. What the profile keeps in memory alone
  (the chain's tool, the apps and tools chosen one by one) never reaches a section.
  - **Migration.** A plain preference file of a section that an earlier build wrote is read into its section at the
    open, the file is sealed, and only then is the plain file deleted; a seal that fails keeps it for the next write,
    and a delete that fails is tried again (S's minor 5).
    A plain file found beside a sealed one (a crash between the two, or an emulator check's file) replaces its section.
    Flash may keep the old plain file's blocks until they are reused, as for every store here.
  - **Cannot be opened now** (the Keystore busy or restarting): the store reads as empty, refuses every change
    meanwhile, since a change made over the empty view would replace the file's values once it opens (S1), and never
    writes over the file; the chain's password reads as none rather than being made anew. The service holds every app
    as N5's hold does (the held chain over every app but Advanced's own, no route, no app left out), so that no chained
    app is read as unchained, and asks the store to open again after 2, 5, 15, 30 and 60 seconds, then each minute, off
    the main thread alone; the network screen says so and shows none of the six stores' sections meanwhile
    (`settings_closed`). It ends when the store opens: the profile's moves, skipped meanwhile, are made again (S's
    minor 1), and the names' setting and the network's proxy choice are handed before any route (S2).
  - **Lost for good** (key A gone, as after a reset of the phone's Keystore, or the file damaged): `TunnelStore`'s
    path. The settings go (the file is deleted, every section starts empty), the process lives, and the user is told:
    a marker (`network-settings.lost`, its presence alone) stays until the user has read so, one notification
    meanwhile (`lost_title`, which names nothing, with `settings_lost_notice`), and the network screen's first card
    (`settings_lost_*`). Since nothing tells which apps went through the tool or the network's proxy, every app is held
    as above until the card's "Let the apps go their way"; each app then goes its usual way, directly unless a WireGuard
    configuration carries it, until the user sets the chain and the rest again. Where the marker cannot be written, the
    file stays and the store stays closed, every app held, until it can (S's minor 3).
  - **Wipes.** A wipe deletes the file first, with its sections, any plain file left and the marker, before key A goes
    with the configurations, every change refused until key A is gone (S's minor 4), and the sweep deletes whatever is
    left; a wipe's frozen copy keeps the running tunnel's.
  - **Checked** by JVM tests (`SealedSettingsTest`: sealing and opening, reads from memory, the migration and a seal
    that fails during it, a key lost or a file damaged, a store that cannot be opened now and the changes it refuses,
    a read on the main thread, a change during a seal, a loss whose marker cannot be written, a plain file not deleted,
    the wipe and the changes refused until key A is gone, `Frozen`'s copy, the label) and on the emulator (`scripts/verify-sealed-settings.sh`, in the profile shard: the six plain
    files migrated and deleted, no file of the app's showing a value planted in them, the settings kept across the
    network process's end, and with key A deleted the settings gone, one notification naming nothing, adb's shell held
    with no flow direct, and the card's button letting it reach the server again).

  The six are now at par with `TunnelStore`'s routes, above the field's VPN apps (Mullvad's and Proton's split-tunnel
  lists are plain files, part 3's audit).
- **N5, the start without the user after a wipe** (the maintainer's decision of 2026-11-30, decision 7). The rule is
  `HeldStart` (network process), pure functions: a start is the user's only by `NetworkVpnService.ACTION_START`
  (onboarding's start step, the network screen's switch, the tile after the unlock); Android's always-on start comes
  with `android.net.VpnService`. `NetworkVpnService.start` decides `holding` before anything is handed to the engine,
  from that, `Setup.done` and `Frozen.on`. While it holds, `applyChain` hands the held chain (`HELD_PROXY`,
  `HELD_PORT`, `NO_UID`) over every installed app's UID but `Process.myUid()` (`HeldStart.heldUids`), read before the
  stores, so that a wipe during the hold changes nothing; `applyTunnels` opens no configuration, hands no route and
  names every installed app, so that one installed meanwhile is asked, and `routeOfApp` answers it `tool`, the held
  chain; `establish` leaves no app out. `SetupActivity.pass(START)` calls `NetworkVpnService.handSetupDone`, which on
  the main thread (`releaseHold`) ends the hold once `Setup.done` reads true, hands every route again (`applyRoutes`)
  and sets the tunnel up again where apps are left out. `NetworkVpnService.held` draws `held_start` as the first line
  of every onboarding and checklist page (`Page`, through `LocalHeld`, only while `SetupActivity` is guarded, so never
  before the code) and of the network screen; no notification changes. `wipe_body_advanced` now says that a start
  Android makes on its own holds every app until the user chooses them again in setup. Debug builds' dump prints
  `routes-held true|false`. Checked by JVM tests (`HeldStartTest`: who started it, onboarding done or not, frozen or
  not; the release; the held UIDs) and on the emulator by `scripts/verify-held-start.sh` in the profile shard: a wipe
  by "Delete everything now" while the tunnel runs, the network process ended, Android's always-on VPN set through
  secure settings and the emulator restarted; the formerly chained workload app and adb's shell held, none direct,
  a sentinel outside Android seeing nothing of them and Advanced's own control reaching it; onboarding's line behind
  the code; "Start" releasing both.
- **Left open:** the A40's measured audit time (decision 11) is the coordinator's, before part 4.
- **Checked by** the engine's tests (`the_kinds_counters_are_named_by_their_places`,
  `a_clear_forgets_the_kinds_counters_and_the_next_engine_goes_on_from_its_noughts`,
  `the_profiles_clear_keeps_the_substitutions_memory_and_forgets_the_counts`) and network-jni's
  (`a_clear_during_a_swap_is_the_next_engines`), and JVM tests (`ProfileReachTest`: the order of the screen-off's
  clear, "Now"'s wait, the switch's effective value, its row's restart, each `_profile` form, the list, the scan's
  copy, the grades' line; `FirstRunTest`: Basic asks only while unasked, a session is this process's alone;
  `ProfileTest`: the confirmation only where something would go; `LoggedAppsTest`). On the emulators, in the profile
  shard, decision 8's words as Android shows them: in an Android 15 private space made by `pm create-user`, Basic opens
  the page of an app installed in the space and not of one installed only in the main profile, and the main profile's
  Basic none of the space's (`scripts/verify-private-space.sh`, which says NOT RUN before Android 15); Android's VPN
  settings name Datapavan Advanced while it is stopped, once it holds the VPN consent (`verify-profile.sh`, step 8);
  and a value copied from a field of the network screen, by a long press and the keyboard's Copy key, is on the
  clipboard marked sensitive under the profile and gone after the connected app's wipe, as the test tool reads it in
  focus (`verify-profile.sh`, step 4; part 1's review C3).

## How a file is added under the profile (2027-01-01)

**What was wrong.** From 0.2.0 on, no WireGuard configuration could be added from a file with the profile on, nor by a picture or a photo of its QR code
where Android's screen for it covered the network screen whole. Android's documents screen stands in Advanced's own task, the lock closed as the network screen left for it, and the ending of every task that follows took the
documents screen along, some seconds after it had opened (the file: seen on emulators with Android 12 and 15). Nothing leaked and nothing kept
was lost. The way round it is the switch: off, the configuration added, on again.

**As built** (`lock/Asked.kt`, `LockGate.stopped`, the network screen's three ways in):

- **The lock is as it was.** It closes at the same moment, before anything else is looked at. Only the ending of the tasks is put
  off, and for one leave alone: the page asked Android for a file, a picture or a photo and has no answer; a screen of another app
  stands on top of the page's own task; that task is on the screen; and the phone's screen is on. All of it is read from Android at
  the leave, and where one of them does not hold, the tasks end as before. A screen of
  Android's that the page opened and asked nothing of (its settings) is no request.
- **The photo picker's sheet** covers the page in part. The page has not left then, so that the lock stays open beneath it, as before this, until the
  user leaves; what is picked there is taken with no code asked between.
- **One request at a time.** A second tap before Android's screen has come does nothing, since of two answers one would be lost.
- **Put off, not waived.** The ending is due at the next leave of any guarded screen, also where the lock was still closed then, which
  ended nothing before: Home from the code, or "Now" opened by the tile and left, ends everything. Back from the code goes into the
  audit, and ends the network part's own screens, as before.
- **What was chosen waits for the right code,** in memory alone. Before the code the page says nothing of it, and a wrong code neither.
  The camera's leave to write its file ends with its answer, before the code; the photo is read after it and deleted. No lasting
  permission for a document is taken.
- **The screen's turning off ends everything,** with Android's screen on top or with a choice waiting: the request and the choice are
  forgotten first, so that an answer that still comes is refused, then every photo left, also one of a page that Android had ended, then the tasks. A request is
  known by a count of these forgettings beside its process, so that a page made anew since does not take it up. A wipe and a PanicKit lock end every
  task as before. The switch turned on while such a screen stands, asked for before it, ends that screen with its task; where the user
  turns it on above that screen in the same task, the page ends at once and the rest as they leave.
- **A configuration whose reading ends after its page is gone** is zeroed as it comes, instead of lying in the dead page's memory.
- **Home from Android's screen.** No part of the page is on the screen by then, so no leave of its own tells Advanced. The task lies behind,
  the lock closed, until the screen turns off or the user comes back to it; Android itself may end it before, since it drops a hidden task that is left out of Recents
  once another task is added (seen on Android 15). It is not ended sooner, since that would be a guess: Android tells an app nothing when a
  screen of another app is left, and says whether a task is on the screen only when asked, so Advanced would have to stay awake and ask again and
  again; and a task that is not on the screen is also that of a user who answers a call, or looks up in another app which file to take. Android's
  flag that finishes a screen once it is left (`FLAG_ACTIVITY_NO_HISTORY`) would do it in the same cases, and is not used for the same reason.
  One case needs no guess: beneath the photo picker's sheet the page leaves at Home itself, and everything ends then, from Android 12L on. Android 10 to 12 do not say whether a task is on the screen; there it lies behind as well.
- **Android ended the process meanwhile.** The page is made anew and the answer comes to it, but nobody saw whether the screen had turned off in
  between. Of two ways the careful one is taken: under the profile the choice is not kept, and the page says so after the right code
  (`import_not_kept`). A photo's file goes once the network part begins its work again, by a screen, the tunnel or a tile; the camera's writing alone, which also starts
  its process, does not begin it, and then the page made anew lets go of the file. The process is known by a random number of its own in the page's saved state, which
  Android holds in memory with the task. While the VPN runs, Android has little reason to end it. Without the profile the choice waits for the lock, as before.
- **Two limits of the screen's turning off, accepted by the maintainer on 2027-01-01 and told in the changelog.** In both, Android's screen can still stand, with the lock closed, when the phone is unlocked again.
  - On Android 14 and later with the VPN off, Android holds the screen-off for a process it keeps cached (the note under decision 3), as the network part's can be once another
    app's screen has stood on its page for a while. It hands it over once the process is active again, as when the answer comes: the request is then forgotten and the page ends.
    *Seen on CI's Android 14 and 15 (run 53186729560):* right after the leave everything had ended once the phone was unlocked again; with the process frozen, after a look into another app, Android's
    screen still stood, and a file picked there was not taken, no code was asked and every screen ended. *By reading:* the screen-off can take a while to land (on Android 14 some 20 s were seen for the
    audit's process, docs/ci-flakes.md, 2026-12-15), and a right code given before it does would bring what was chosen. A job that keeps the process awake while a request is out would close this for some
    ten minutes, and leave a line in Android's list of jobs: not built, since the limit would have to be told all the same.
  - *By reading:* on every version, where Android has ended both of Advanced's processes meanwhile, nobody hears that the screen turned off. An answer then comes to a new process, and is dropped as above.
  - While the VPN runs, the network part's process is never cached, and everything ends at once.
- **The audit's own two requests,** a data pack and the file for the public record, in both editions, never had the fault, as read in the code: the
  audit's screens are behind no lock, and under the profile only the screen's turning off, a wipe and the connected panic app end their task.
  Where Android ended the audit's process meanwhile, the audit begins anew on its summary, as decision 3 has it, and the file, which is public, is to be picked again.
- **A phone with no screen lock, on Android 12 to 14:** under the profile a configuration is kept under a key that needs an unlocked phone, which those versions do not
  make without a screen lock ([ci-flakes.md](../ci-flakes.md), "Known failures of Android"). The confirmation comes there, and saving it says that the phone needs a screen lock first
  (`tunnels_not_saved_no_lock`), where it said before that the phone's key store did not answer and to try again. It is said only where key B fails while key A wraps and the phone has no screen lock.

- **The file it came from** ([ADR 0072](0072-a-providers-wireguard-file.md), decision 1, 2027-01-02). The page offers to delete the file once the configuration had its first
  handshake, and for that remembers where it is, in its own memory alone. Whatever forgets a request forgets that too: the screen's turning off, a PanicKit lock, the switch turned
  on and the page's end. So under the profile the button comes only where a handshake came while the page was still open. The sentence under the ways to add one stands always.

**Checked by** JVM tests (`AskedTest`: the lock closed by the leave, what ends at each way out, what is due, the code before the choice, the screen's
turning off, another process; 38 mutants of the rule, each failed by a test; `AskedWiringTest`, which reads in the sources that the page, the screen's turning off and the switch
are tied to it) and `scripts/verify-import-locked.sh`, in the `blocking` shard on Android 10, 12, 14 and 15: with the profile on, two of the three ways in,
a file and a picture, since CI's emulators have no camera and the photo is checked only where one has it; Home from Android's screen, the phone turned at the code, a wrong code first, the screen turned off with
Android's screen on top and with a file waiting, Home from the code, the process ended, and the switch turned on meanwhile; and, on Android 14 and 15, the screen turned off with the VPN off, of which it says what it
sees and fails only where a file picked after it is taken. It also prints what `dumpsys activity recents` says of Advanced's task while Android's screen stands on it.
On 2 January 2027 it ran on ready emulators outside CI too: on Android 13 and 17, and on Android 15 with a camera, where the photo was taken, the code asked and the photo read after it. There the sentence on a photo without a readable code
stood far below the top at which the page begins behind the code; the page goes to such a sentence once since then (`TunnelsView.messageNew`). No phone has shown any of it.

## Settled by the maintainer on 2026-11-14

The draft's three open questions were answered:
1. "I'm not sure" turns the profile on, and the app says what that costs and how to turn it off (decision 1).
2. The public list of keys stays, and keys the user pinned or confirmed are not kept and are wiped (decisions 3
   and 7).
3. A disguise is reopened only after tests with real users, people at risk among them (decision 9).
