# 0073. "This app does not work" says what Datapavan saw

- Status: Accepted (by the maintainer on 2027-01-02: «بله، قدم اول», "yes, the first step", to the release after 0.3.0 with what is built and this step alone of
  the check of the user's own network; no packet is sent for it). For the release after 0.3.0. Built on 2027-01-02 (["As built"](#as-built-2-january-2027)); not yet seen on an emulator or a phone.
- Date: 2027-01-02
- Decided by: the maintainer, on a draft made with AI help and audited once by another reader against the code before the build (3 critical, 10 major and
  10 minor findings, all taken in; the draft counted connections, which would have said "answered" of a WireGuard tunnel whose server is dead). The maintainer accepted the step;
  the form below is the one after the audit, smaller than the draft.
- Builds on: ADRs [0037](0037-connection-log.md), [0046](0046-live-activity.md), [0047](0047-profile-for-phones-that-may-be-searched.md),
  [0066](0066-android-10s-lost-descriptors.md) and [0067](0067-internet-per-app.md)
- Amends: ADR 0067, decision 5 (c): what the page says before the settings, and when it advises turning the VPN off (decision 7).

## Context

The page "This app does not work" lists the user's own settings that may keep an app from working. Where none does, it says to turn the VPN off for a moment and try. It does
not say what happened to the app's connections, so people are left to guess whether the network, the app's server, their tool or Datapavan is the cause.

**Watching cannot tell why something did not answer.** A dead server, a network, a filter and a tool that stopped look alike from the phone. So the page may say what was seen, and
never why.

**What is known of a connection's end is less than it seems.** Silence and "this network has no such road" end alike. "Refused" can be Datapavan's own refusal, or a tool's word. Through
WireGuard a connection counts as opened before its first packet has left. What is known everywhere, and at once, is whether data came back.

**What others show** (read on 2 January 2027). PCAPdroid goes furthest for one connection: its state, the system's error, and whether any data passed. NetGuard shows what it allowed or
blocked. Rethink has a log for each connection and the state of its own DNS and proxies; its texts were read, not its code. Android says whether the network has internet. None of them was
found to add this up for an app, beside the user's own settings.

## Decisions

**1. No packet is sent for it, and nothing new is asked of anybody.** It is made on the phone from what the network part already holds in memory. The engine is not changed.

**2. First, what holds for the whole phone,** where it does, each with what to do:
- Android says that this network has no internet, or that it wants a sign-in. It is told as Android's word: what Android asks can itself be what a network stops.
- Names have had no answer for some time, for every app.
- Android holds Datapavan's own packets back after an update, until the phone is restarted.
- The WireGuard configuration that this app goes through does not answer, or cannot be used.

**3. Then what Datapavan itself refused this app in these minutes,** with its undo. What blocking stops at a name's lookup leaves no such trace, so a setting that stands is listed in any case (decision 7).

**4. Then one account of the app,** over the last ten minutes, or since Datapavan began to watch where that is less; the page says which. It counts **places,** a name or an address that has none, and never
connections: one dead server can be six failed connections, and one server in use twenty good ones. Of each place it asks one thing, whether any data came back.
- "This app tried 5 places. From 1 of them no data came back."
- "This app tried 4 places. No data came back from any of them."
- "This app tried 5 places, and data came back from each. That does not mean that the app works."
- "Datapavan has seen nothing of this app since 14:02. Open the app, try again, then look again."
- Beneath the last two, and wherever a place stayed silent: "A try that nobody answers shows here only after up to two minutes."
- For an app that goes through a WireGuard configuration, in that sentence's place: "Through a WireGuard configuration, a try that nobody answers may not show here."
- Where the destinations of an app that goes through a tool or WireGuard are not kept, no number: whether any data came back for it by that way.

*The first of these sentences stands only if ordinary apps that work do not show it as a rule.* Some apps send reports to which nobody answers. That is looked at before the words are final; else the page says only
that data came back, or that none did from any place.

**5. Then the other apps,** only where some of them tried: whether data came back for them in the same minutes, by the same way. It parts "this phone" from "this app" and costs no packet.

**6. Beneath it, always:** "The network, the app's server, a tool or the app itself can be the cause. Datapavan cannot tell which."

**7. Then the user's other settings that may be the cause,** as before, and what helps to find out, only what fits: another network; for an app that goes directly, the user's tool where one is set up, with what its operator then sees.

**Turning the VPN off is advised only where no app goes through a tool or a WireGuard configuration, no app is limited, and "Only Oblivious DoH" is off.** Otherwise the network would see what was hidden from
it, of every app at once. Until now the page gave that advice for an app that goes directly while others do not.

**8. Never:** "blocked", "filtered" or "censored" of anybody but Datapavan itself; "refused by the other side"; a culprit, a percentage, a colour, a notice, a mark in "Now", or the name of a place.

**9. Where Datapavan cannot see, it says so in place of an account:** on an Android 10 where it no longer asks whose a connection is (ADR 0066), and that one account stands for all apps that share a number in Android. A
datagram without an answer is never counted against a place, since not every one expects an answer.

**10. Kept in memory alone, for ten minutes at most:** for a try that never opened, or that Datapavan refused, its app, its place and its minute, beside what "Now" holds. It goes with the live view: as the VPN stops and, under "Keep nothing on this
phone", at the screen's turning off. Nothing is written, and the connection log does not change.

**11. The account stands still while it is read.** It is made as the page opens and at a tap on "Look again", so that a screen reader does not read it aloud again and again.

## As built (2 January 2027)

The rule is `ui/AppAccount.kt`, without Android: it takes the live view, what is held of the tries, the phone's state and the app's way, and gives the sentences as values.
`activity/AccountReader.kt` reads what it needs, at the page's opening and at "Look again"; `activity/TriedPlaces.kt` holds the tries; `ui/NotWorking.kt` draws. The engine
is as it was. Where a decision could not be built truly as it is written, this was built in its place:

- **The first sentence of decision 4 is off** (`AppAccount.SILENT_SAID`) until ordinary apps that work were looked at. Off, the page says "Data came back for this app. That
  does not mean that the app works." wherever data came from any place, also where it came from each: a sentence that stood only where no place was silent would give the
  others away. That none came back from any place is said in both cases, with its number.
- **"Datapavan has seen nothing of this app" would not be true** of one whose lookups it saw, or that opened a connection and sent nothing on it. The page says: "Since
  14:02, Datapavan has seen no data pass for this app. Open the app, try again, then look again."
- **A connection that opened and carried nothing is not counted.** Its record cannot be told from the idle end of an older connection.
- **An app's traffic to Datapavan itself,** to the address that answers its lookups, is no place: the engine neither records it as a connection nor counts it in "Now", so
  that nothing of it comes this far.
- **The number leaves out what Datapavan refused, and datagrams that got no answer,** and the page says so of each. A place that the app tried again after Datapavan's last
  refusal, and that failed, is counted: the user has let it through since.
- **What Datapavan refused** is known by the records, and in two cases by what the engine counts. The limit of an app's internet refuses most at the lookup, which leaves no
  record, and writes a refused connection once in ten minutes: a limit that stands and has refused something since the live view was last cleared is said first too. A
  tracker refused at its first bytes looks silent until its record comes, up to a minute later: the count of blocking stands in for it. Then the last sentence of the
  account begins with "Apart from what Datapavan refused".
- **No number either where there were more places than are held:** 128 for an app, in the live view and among the tries, and 2,048 tries in all. The page then says whether
  any data came back, and that it does not hold every place.
- **Names without an answer** are known only where the user allows no other way for them: else the network's resolver is asked, and nothing tells how it does. They are said
  of every app that goes directly, and of every app only under Private DNS with a provider, since the tool and a WireGuard configuration look names up themselves. So that
  line stands on no other app's page. That the phone has no network at all is said as well.
- **The time.** The ten minutes are those of "Now": this minute and the nine before it. The page names the moment of the look, since the account stands still: "Datapavan
  saw this in the ten minutes before 14:12", or "from 14:08 to 14:12", or that it began to watch less than a minute ago. An app that was taken back into the VPN is watched
  since then. Where the phone's clock was set, it begins anew.
- **The VPN off** is advised where decision 7 allows it, where no setting of the user's is left to change first, as before, and not under Android's "Block connections
  without VPN", where no app would have internet and the trial would tell nothing. In its place, for an app that goes directly: to leave this one app out for a moment, with
  what the network then sees. That only where Android says
  that it does not block: with the block the app would have no internet at all, so where Android did not answer, it is not advised. An app whose internet is limited, and the tool itself, are never told to go out.
- **Android 10:** by whether Android is asked now (`Owners.asks`), which ends at the first stage for a user without rules, not by the stop alone.
- **In memory:** of each try the app, the place, the way, whether it got
  no answer, was a datagram, or was refused for the limit or as a tracker, and the minute. It goes when its ten minutes are
  over, whether anybody looks or not, by a timer that wakes no phone: while the phone sleeps, it goes as the phone wakes. It goes with the engine's live view in one place
  (`NetworkProcess.forgetLive`). A record of before the last clear is dropped.

What cannot be helped without the engine, and is not said on the page:
- A record's time is that at which its try failed. One that began before a clear and failed after it is counted, as "Now" goes on showing a connection that is open over a
  clear.
- A connection that failed is named as it fails, up to a minute after the try, by the last name that any app was given for its address. On an address that serves many
  names, another name can stand for it: the number can be off by that place.
- Where the user changed the app's way within the ten minutes, the account is of both ways.

**Checked by** JVM tests: `AppAccountTest` holds each sentence, in English, in each state, `TriedPlacesTest` what is held and what takes it away, and `AppAccountWiringTest`
reads in the sources that the service, the clears and the page are tied to them, that nothing of a try is in a file, a saved state, the log or the dump, and that nothing
that runs each second changes the account. Mutants of the rule and of the ties, each failed by a test. On an emulator, `scripts/app-account.sh`. In the shard `chain-off`: an
app tries four servers on this computer, one that answers, one that refuses, one that closes after the first message and one that says nothing; the VPN off and on again;
and an app through the tool, after which no page advises turning the VPN off. One look each in the shards `wireguard`, while the peers do not answer, and `dns`, while names
have no answer. *Not yet run there.* Not looked at on an emulator: a network without IPv6, a clear while a record is on its way, and Android 10 after its stop, which the JVM
tests alone hold.

## What it costs

The account can be up to two minutes behind for a server that says nothing, and through WireGuard such a server may not show at all. A silent place is no sign of harm. Names that fail for one app alone are not told apart.
Datapavan's own refusals under Android 17's rule for the local network count as silence, since they have no outcome of their own yet.

## Proof before it ships

- Tests of each sentence for each state, with mutants.
- In the lab, a server that refuses, one that is silent, one that closes after the first message and one that answers; directly, through a tool and through WireGuard; a network without IPv6; names down; the VPN on for one minute; a
  clear while a record is on its way; Android 10 after its stop.
- Ordinary apps that work, looked at by hand, before the words are final. Then the words with people who did not build it, TalkBack, and eight languages.
