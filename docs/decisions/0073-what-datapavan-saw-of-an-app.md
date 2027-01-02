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

**3. Then what Datapavan itself refused this app in these minutes,** with its undo. What blocking or a limit stops at a name's lookup leaves a count without a time: of blocking it is said so, with no time, and of a limit where the
app has no internet at all. A setting that stands is listed in any case (decision 7).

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

**6. Beneath it, always:** "The network, the app's server, a tool or the app itself can be the cause. Datapavan cannot tell which." Where settings of the user's stand below it, they are in that sentence too, and where Datapavan
refused something, it begins with "What Datapavan refused can be the cause." Only where the cause is known it is not said: where Android holds Datapavan's own packets back, and where the user gave the app no internet
at all and something of it was refused.

**7. Then the user's other settings that may be the cause,** as before, and what helps to find out, only what fits: another network; for an app that goes directly, the user's tool where one is set up, with what its operator then sees.

**Turning the VPN off is advised only where no app goes through a tool or a WireGuard configuration, no app is limited, and "Only Oblivious DoH" is off.** Otherwise it would take every app's way, and what the user chose to hide, with
it, of all apps at once. Until now the page gave that advice for an app that goes directly while others do not. It uncovers something in any case, and the page says so: while the VPN is off, the network can see the names that apps look
up, which go by Oblivious DoH unless the user chose otherwise, and trackers blocked in other apps are let go.

**8. Never:** "blocked", "filtered" or "censored" of anybody but Datapavan itself; "refused by the other side"; a culprit, a percentage, a colour, a notice, a mark in "Now", or the name of a place.

**9. Where Datapavan cannot see, it says so in place of an account:** on an Android 10 where it no longer asks whose a connection is (ADR 0066), and that one account stands for all apps that share a number in Android. A
datagram without an answer is never counted against a place, since not every one expects an answer.

**10. Kept in memory alone, for ten minutes at most:** for a try that never opened, or that Datapavan refused, its app, its place and its minute, beside what "Now" holds. It goes with the live view: as the VPN stops and, under "Keep nothing on this
phone", at the screen's turning off. Nothing is written, and the connection log does not change.

**11. The account stands still while it is read.** It is made as the page opens and at a tap on "Look again", so that a screen reader does not read it aloud again and again.

## As built (2 January 2027)

The rule is `ui/AppAccount.kt`, without Android: it takes the live view, what is held of the tries, the phone's state and the app's way, and gives the sentences as values.
`ui/AccountWords.kt` has their words, `ui/NotWorking.kt` draws. `activity/AccountReader.kt` reads what the rule needs, at the page's opening and at "Look again";
`activity/TriedPlaces.kt` holds the tries. The engine is as it was. A second reader reviewed the build against the code (no critical finding, 7 major, 13 minor); what
follows is the form after it. Where a decision could not be built truly as it is written, this was built in its place:

- **The words.** A "place" is called "address on the internet", or "address" where one of them is in the user's own network. "Data came back" is said as "at some time in
  these minutes, data came back", for the app and for the others: the live view has no time for each place, and a network that stopped a few minutes ago would else read as
  one that stops this app alone. What is not counted is said only where no data came back.
- **The first sentence of decision 4 is off** (`AppAccount.SILENT_SAID`) until ordinary apps that work were looked at. Off, the page says "At some time in these minutes,
  data came back for this app. That does not mean that it works now." wherever data came from any place, also where it came from each: a sentence that stood only where no
  place was silent would give the others away. That none came back from any place is said in both cases, with its number.
- **"Datapavan has seen nothing of this app" would not be true** of one whose lookups it saw, or that opened a connection and sent nothing on it. The page says: "Datapavan looked back to
  14:02 and saw no data arrive for this app in that time. Open the app, try again, then look again." Where the app has no internet at all by the user's choice, that is said and nothing of trying again.
- **A connection that opened and carried nothing is not counted.** Its record cannot be told from the idle end of an older connection.
- **Nor is one that answered within the hour and in these minutes only sent,** where no try failed since: an app that closes an idle connection sends some bytes and waits
  for none.
- **An app's traffic to Datapavan itself,** to the address that answers its lookups, is no place: the engine neither records it as a connection nor counts it in "Now", so
  that nothing of it comes this far.
- **What Datapavan refused** is not in the number. It is known by the records of these minutes, and in three cases by what the engine counts. "No internet" refuses most at
  the lookup, which leaves no record: where it stands and has refused something since the live view was last cleared, it is said first. A limit that holds only at times is
  said by a record of these minutes alone, since its count tells nothing of now. Blocking that gave the app no address for some tracker is said without a time, and its undo
  stays with the settings below, so that nobody is led to undo first what may have nothing to do with it. And a tracker refused at its first bytes looks silent until its
  record comes, up to a minute later: the count of blocking stands in for it. A place that the app tried again after Datapavan's last refusal, and that failed, is counted:
  the user has let it through since.
- **No number where not every place is known:** where the destinations are not kept, where there were more than are held, 128 for an app in the live view and among the
  tries and 2,048 tries in all, and for ten minutes after the phone's clock was set. The page then says whether any data came back.
- **The other apps** are ordinary apps: not a circumvention tool or Android's PAC proxy, whose connections are other apps' traffic, and not Android's own parts. For an app
  that goes directly, nothing of the user's own network counts: a television answers though the internet is gone.
- **Names without an answer** are known only where the user allows no other way for them: else the network's resolver is asked, and nothing tells how it does. They are said
  of every app that goes directly, and of every app only under Private DNS with a provider, since the tool and a WireGuard configuration look names up themselves. So that
  line stands on no other app's page.
- **Android's word of the network** is said once it has stood for ten seconds, since Android asks on every new network. Where the user set a Private DNS provider in
  Android, Android confirms no network on which that provider does not answer: the page then says that Android could not confirm it, and names that setting. That the phone
  has no network at all is said as well, and a WireGuard server is not blamed then, nor where Android holds Datapavan's own packets back.
- **The time.** The ten minutes are those of "Now": this minute and the nine before it. The page names the moment of the look, since the account stands still: "Datapavan
  saw this in the ten minutes before 14:12", or "from 14:08 to 14:12", or that it began to watch less than a minute ago. An app that was taken back into the VPN is watched
  since then.
- **That a try nobody answers shows late** is said where no data came back; where some did, it changes nothing in what is said. Through WireGuard it may never show, and
  that is said in every case.
- **The VPN off** is advised where decision 7 allows it and where no setting of the user's is left to change first, as before, with what the network can then see. In its
  place, for an app that goes directly: to leave this one app out for a moment, with what the network then sees. Neither where Android blocks connections without a VPN, or
  did not say: no app, or not this one, would have internet, and the trial would tell a falsehood. An app whose internet is limited, and the tool itself, are never told to
  go out.
- **Another network, and the tool,** are advised where they can tell something: not while a limit keeps the app off some network or off all, nor while Android holds
  Datapavan's own packets back.
- **Android 10:** by whether Android is asked now (`Owners.asks`), which ends at the first stage for a user without rules, not by the stop alone.
- **The code that Android's SDK Runtime runs for an app** has a number of its own, and is counted with the app.
- **The settings and their undo** are drawn whether what was seen is there or not. After "Look again" a screen reader says by itself what changed of the phone's state, of
  what was refused, of the app's first sentence and of the time.
- **In memory:** of each try the app, the place, whether it is in the user's own network, the way, whether it got no answer, was a datagram, or was refused for the limit or
  as a tracker, and the minute. It goes when its ten minutes are over, whether anybody looks or not, by a timer that wakes no phone: while the phone sleeps, it goes as the
  phone wakes. It goes with the engine's live view in one place (`NetworkProcess.forgetLive`). A record of before the last clear is dropped.

What cannot be helped without the engine, and is not said on the page:
- A record's time is that at which its try failed. One that began before a clear and failed after it is counted, as "Now" goes on showing a connection that is open over a
  clear.
- A connection that failed is named as it fails, up to a minute after the try, by the last name that any app was given for its address. On an address that serves many
  names, another name can stand for it: the number can be off by that place.
- Under Private DNS with a provider, and where an app looks names up by itself, a try that never opened has an address and no name. One server that has six addresses and
  does not answer is then six addresses on the page.
- Where the user changed the app's way within the ten minutes, the account is of both ways.

**Checked by** JVM tests: `AppAccountTest` holds each sentence, in English, in each state, `TriedPlacesTest` what is held and what takes it away, and `AppAccountWiringTest`
reads in the sources that the service, the clears and the page are tied to them, that nothing of a try is in a file, a saved state, the log or the dump, and that nothing
that runs each second changes the account. Mutants of the rule, of the words and of the ties, each failed by a test. On an emulator, `scripts/app-account.sh`. In the shard
`chain-off`: an app tries a server on this computer that answers, one that refuses and one that closes after the first message; the VPN off and on again, and the last two
alone; then one that says nothing beside them; and an app through the tool, after which the page of another no longer advises turning the VPN off. One look each in the
shards `wireguard`, while the peers do not answer, and `dns`, while names have no answer; there it is also measured what Android says of a network on which a Private DNS
provider does not answer. *This form has not run there yet.* Not looked at on an emulator: a network without IPv6, a clear while a record is on its way, and Android 10
after its stop, which the JVM tests alone hold.

## What it costs

The account can be up to two minutes behind for a server that says nothing, and through WireGuard such a server may not show at all. A silent place is no sign of harm. Names that fail for one app alone are not told apart.
Datapavan's own refusals under Android 17's rule for the local network count as silence, since they have no outcome of their own yet.

## Proof before it ships

- Tests of each sentence for each state, with mutants.
- In the lab, a server that refuses, one that is silent, one that closes after the first message and one that answers; directly, through a tool and through WireGuard; a network without IPv6; names down; the VPN on for one minute; a
  clear while a record is on its way; Android 10 after its stop.
- Ordinary apps that work, looked at by hand, before the words are final. Then the words with people who did not build it, TalkBack, and eight languages.
