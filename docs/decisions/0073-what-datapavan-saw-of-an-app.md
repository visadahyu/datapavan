# 0073. "This app does not work" says what Datapavan saw

- Status: Accepted (by the maintainer on 2027-01-02: «بله، قدم اول», "yes, the first step", to the release after 0.3.0 with what is built and this step alone of
  the check of the user's own network; no packet is sent for it). For the release after 0.3.0. Not built yet.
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

## What it costs

The account can be up to two minutes behind for a server that says nothing, and through WireGuard such a server may not show at all. A silent place is no sign of harm. Names that fail for one app alone are not told apart.
Datapavan's own refusals under Android 17's rule for the local network count as silence, since they have no outcome of their own yet.

## Proof before it ships

- Tests of each sentence for each state, with mutants.
- In the lab, a server that refuses, one that is silent, one that closes after the first message and one that answers; directly, through a tool and through WireGuard; a network without IPv6; names down; the VPN on for one minute; a
  clear while a record is on its way; Android 10 after its stop.
- Ordinary apps that work, looked at by hand, before the words are final. Then the words with people who did not build it, TalkBack, and eight languages.
