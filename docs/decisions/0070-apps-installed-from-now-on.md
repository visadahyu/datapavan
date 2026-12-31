# 0070. Apps installed from now on: the user's choice of internet holds from an app's first packet

- Status: Accepted (by the maintainer on 2026-12-31: «بله، می پذیرم», "yes, I accept", with what it costs put to them: the first opening goes under "only while you use it", a list of names and times is kept, a direct connection of an app not known yet waits some
  milliseconds, and what has no name is refused). For a release after 0.3.0.
- Date: 2026-12-31
- Decided by: drafted with AI help under the maintainer's word of 2026-12-30 to go on with the roadmap's next parts; audited once before the build (20 findings, one critical, all taken in) and reviewed once after it (18 findings, none critical, all mended).
- Builds on: ADR [0067](0067-internet-per-app.md), whose decision 1 (a) left this for later, [0046](0046-live-activity.md), [0047](0047-profile-for-phones-that-may-be-searched.md), [0066](0066-android-10s-lost-descriptors.md).

## Context

By ADR 0067 an app can be limited once it stands in "Now" or in a list, so after it has sent something. Whoever wants a new app to send nothing until they said so has no way to say it.

**What the field does.** RethinkDNS can block new apps until the user allows them. GrapheneOS asks for the network permission as an app is installed, and CalyxOS has a firewall with a default for new apps: both are systems of their own, with no moment without the VPN, which this record has (ADR 0044).
Nowhere did we find "only while you use it" as the start of new apps.

**What was measured** ([lab/new-app](../../lab/new-app/measure.sh), 2026-12-31, emulators of Android 10, 12, 14 and 15, an app installed by adb and never opened): Android keeps such an app still. It was not started by its installation, by an update in place, by the screen, a new time zone, or its own
backup being given back. But it can be woken without being opened: another app that asks its provider wakes it on all four, and on 12 and 14 the first restart of the phone did, by its service for media. From then on it ran at every restart, time change and update.
So an app that nobody opened can send, later and not at once.

## Decision

### 1. One setting, off until it is chosen

"Apps installed from now on", on the network screen above the list of limited apps (ADR 0067, decision 5 (b)): "Internet allowed", as it comes; "Internet only while you use it", named first of the two that limit, since most people want to use what they install; "No internet". Under each stands what it does not hold.
For apps that are there already nothing changes.

### 2. A new app's choice is its own

As if it had been made on the app's page: it stands in the list and on its row, with one tap back and the hour. The list has "Allow all of these" for the new ones.

### 3. What is new

(a) **A package that asks for the internet permission** in its manifest and is not among those kept, or is there with another first install time. Kept are name and time. An update keeps the time, and so does a removal that keeps the app's data (measured); an archived app counts as there, by its name, and comes back as the app it was. An older app whose update asks for the internet for the first time was not among those kept, and is new. Where the setting is on and no list
is kept, the list is taken at that moment and nothing is new: as it is turned on, with the VPN off too, and at a wipe while the VPN runs. Where more than a third of the apps have another time at once, it is Android that wrote its records anew: the list is taken anew too.

(b) **Installed again:** a choice kept from before holds, unless the setting is stricter. One that was allowed and is installed again is new.

(c) **Never new:** Datapavan's own editions, UIDs under 10000, a package that shares its UID with an older app, what came with the phone or with an update of Android (Google Play services among it, on a phone that has them), a circumvention tool known by its signing key, and an app that the user left out of the VPN.

(d) **Came while the VPN was off:** if usage access says that it was opened since, it is not limited, and stands at the top of the list with the choice; else it is new.

### 4. From its first packet

At its start, and as Android says that an app came, went or changed, the network part reads the installed apps once, on one thread, before anything is handed to the engine: it finds the new ones, keeps their choice and then their entry (a process that dies between the two finds them new again), hands over the choices, and names to the engine the UIDs it knows **without the new ones that have not tried yet.** The engine asks about a UID it was not told of before
its first flow goes (ADR 0067, decision 2 (b)), so such an app is asked about, by which its first try is known; and an app that comes between the reading and Android's word of it is refused, and read at once for its try. A part of Android itself, which no package has, goes as ADR 0067 has it. The engine needs no change for it.

### 5. What has no name

Turning the setting on says what ADR 0067, decision 2 (e), costs, and asks there whether traffic that Android names no app for is let through. That holds from then on, and not from the first installation, which would change the whole phone at a moment that nobody chose: beside the apps that are limited, the engine is handed Android's UID "nobody", which no app has, as one that is.

### 6. One notice, under "No internet" alone

At a new app's first try. It names no app, says how many there are, and opens the network screen, where the new apps stand near the top until the user has looked at them; one at a time, once for each new app that tried and not again at a change of network, and over the screen, since whoever opens such an app looks at it at that moment. Under "only while you use it" there is none: whoever opens the app gives it its internet by that.

### 7. An app with no screen

It is never in use, so "only while you use it" is "No internet" for it. The list says so of it. An app that becomes the phone's keyboard is told of there too, since a keyboard is in use whenever the screen is on.

### 8. Android 10

The setting counts as a rule that needs a flow's app (ADR 0066). Past the stop of the questions no new app is recognised, and the screen says so.

### 9. Under "Keep nothing on this phone"

The list of names and times, and which of the new apps were not looked at yet, are held in memory alone. So what came while Datapavan was off is not new there, which the setting says. No notice.

## Consequences

- Under "No internet" a new app sends nothing until the user says so, but in the moments without the VPN (ADR 0044) and through other apps (ADR 0067, decision 6). Under "only while you use it" it sends as it is opened for the first time, and not before.
- One more list of what is installed is kept on the phone, with the choices and sealed as they are.
- With the setting on, every direct connection of an app that the engine was not told of waits for Android's answer, some milliseconds; on a phone it is measured before this goes out.
- Not decided here: by whom an app was installed, as a sign; a notice under "only while you use it".

## Checks

`scripts/verify-new-apps.sh`, on emulators: the fixture installed while the setting is on and opened after Android's word of it was handled, and before; the same with decision 4 taken out must fail; removed, and installed again with the VPN off. **Seen on 31 December** on Android 10, 12, 14 and 15 (run 52924941809), all seven steps; with decision 4 taken out, on Android 14, the lab heard a connection of the new app at the fourth step, as it must (run 52924942310). **Not seen yet:** another signature; a ping, and a datagram from a socket closed at once, before any
choice; a tool with a known key; two apps at once; a process that dies between the installation and the hand-over; Android 10 past its first stage; archived and brought back on Android 15; how long the reading takes on a phone with 400 apps; whether the first install times stay over an update from Android 12 to 13.
