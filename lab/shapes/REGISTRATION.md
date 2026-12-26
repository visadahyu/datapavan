# With the microphone open, which app does each way of naming point at? Registered before its first session (2026-12-26)

This page fixes the sessions, the ways of naming, the predictions and the way of counting before any session of the study is played. **It is registered by the commit that adds it,** in the project's public repository (https://github.com/visadahyu/datapavan, `lab/shapes/REGISTRATION.md`).
Its numbers are those of the code at 918e39c99c196ef048a94359e21c823014a6d0d2, the commit that is frozen. The text, the tools and the plans were written by agents of a large language model, Claude Opus 5.6 by Anthropic, under the project's maintainer, who accepted them. The text was reviewed once, by another agent of the
same model that had not written it (3 critical, 11 major and 10 minor points, all taken); what the trial of 2026-12-25 then changed, as section 1 tells, nobody has reviewed.

Nothing below changes after the first session is played. A change is dated in "Deviations", with the sessions recorded before it.

## 1. The question, and what may be said

An app that keeps the microphone open and sends what it hears is a harm that a phone's owner cannot see. Several ways are used or proposed to name such an app from outside: by the bytes that it sends meanwhile, by when they begin and end, by their shape, or by Android's own record of who used the microphone.
In a registered list of 25 situations, which of these ways point at an app that did not record?

**The headline it may have:** "On Android emulators, in N of 25 situations that we built, bytes sent by one of the situation's own apps while the microphone was open pointed at an app that was not recording, in K of them at no other app; timing at the session's edges did in M. Android's own record, open only after a
grant given from a computer, left a wrong app possible in L. We built the situations, many of them to mislead bytes and one to mislead the record: this says neither how often it happens nor how good the record is."
N and K are given for each threshold, M for each edge. A situation counts where the way was wrong in every one of its sessions kept, whose number stands beside it; those where it was wrong in some are told beside.

**Never said:** "how often", "rate", a percentage over situations or sessions, "sound was sent", or a word about a messenger that was not run. The abstract says what stays unknown: how often an innocent app starts and stops with the microphone in real life; and that sound kept, turned to
text or taken by a wearable is not seen at all.

**Known beforehand.** In the situations of the lab's own apps the five thresholds cannot come out otherwise in a session that stands, since a count that is not the plan's makes it void; and "any byte" names Luanti and the tool by the rule that they must have been in play. What can come out otherwise is the edges, P, K, L, Android's record,
and the thresholds for the two real programs and the tool. The tries thrown away are told (section 6). So the study shows whether a phone's own list, record, clocks and counts bear out what the plans say, and gives two real programs beside it. **A cell that differs from the table is the finding.**

**Seen beforehand.** Before this was registered, 22 sessions of 19 situations (all but the six with Mumla or Luanti) were played on 2026-12-24 to try the tools. The reviewer of this text named them by all thirteen ways: all 286 cells were as foretold. They are no part of the study. The six with the two
programs followed on 2026-12-25, one session of each kept after six faults of our runner had been mended: all 78 cells as foretold too, once two things in this text had been set by them, how Mumla sends (section 2) and that Luanti may lie on either side of 4 kbit/s (section 5).

**Who makes it.** The ways, the engine that counts and the rule for Android's record are by the makers of Datapavan, a network and privacy app for Android, who gain if the record looks good. It is one computer, two emulators, no real call and no room: whether an app recorded is Android's word on its recording, and no room is needed for that.

## 2. The situations

The 25 of `lab/shapes/situations.py`, 227 sessions. Their list, their files, the tools, the lab's apps and the build of Datapavan Advanced (the edition whose engine carries and counts every app's packets) are made once, before the first night, and every night plays those copies:

- `set.tsv`, the list: SHA-256 `e9ac4b2fdba2caf7ba1ba6a05c36086d34dc0489a9c3a410bf1018329a8e1175`
- `frozen/SUMS`, the SHA-256 of each file of the copies: SHA-256 `0de55f423f8d65b1ff95990f76413c745cde524b591d74c0c74bf655f884ed68`
- all of it made on 2026-12-26 at commit 918e39c99c196ef048a94359e21c823014a6d0d2, with Advanced built at e37c18d6b7034c67e3caeecb8730c092891557d3, the build of both trials
- played on Google's `google_apis` x86_64 system images in the emulator 37.3.10, looked at once more as the copies were made (`frozen/phones.tsv`)

| Android | Image | Build |
|---|---|---|
| 11 | 30, revision 16 | `google/sdk_gphone_x86_64/generic_x86_64_arm64:11/RSR1.240422.006/12134477:userdebug/dev-keys` |
| 12 | 31, revision 12 | `google/sdk_gphone64_x86_64/emulator64_x86_64_arm64:12/SE1A.220826.008/10564458:userdebug/dev-keys` |
| 14 | 34, revision 14 | `google/sdk_gphone64_x86_64/emu64xa:14/UE1A.230829.050/12077443:userdebug/dev-keys` |
| 16 | 36, revision 7 | `google/sdk_gphone64_x86_64/emu64xa:16/BE2A.250530.026.F3/13894323:userdebug/dev-keys` |

`night.py` begins no night of the study where this text lacks one of the two sums or a row of the table that the set's own sessions foretell (section 5), or where the emulator or an image is another than the set was made with. The final table is made by the set's own copy of `naming.py`, and by no other.

An app of the lab's own records, drops what it hears, and sends made-up bytes at its plan's moments; it is built twice, A and B.

- 1 to 14 and 25: a minute of recording between two of quiet (5 has four minutes after it), three sessions on each of Android 11, 12, 14 and 16; 13 not on 11, which has no switch. 177 sessions.
- 15 to 24: 260 s of recording between two minutes of quiet, five sessions, Android 14. 50 sessions.
- **8 and 9:** B is in front, and A records from behind, by a service of the microphone's type begun while A was in front.
- **10:** B's silenced recording begins and ends with A's by the plans. Which of the two begins first is chance, by up to 40 ms with both made ready beforehand (3, 31, 34 and 40 ms in the trial's four, B first in two), and the first may have the microphone alone until the other is there: under 0.3 s of sound in all is no recording.
  A try in which B had more is void: then two apps recorded with sound, which is another situation. So is one in which Android gave B the sound and A the silence; that is told by itself.
- **2:** the minute's conversation is drawn by a rule fixed here: the first draw in which A speaks for a quarter to three quarters of the time and never 20 s at a stretch. If A talked for half a minute without a pause, its packets would be even and P would name it. So the cell shows ordinary talk, not every talk. A
  silence sends one full packet of 268 bytes each 0.42 s or so, as a constant rate makes it, and one of 30 after it.
- **25:** a muted call, as libwebrtc's defaults make it by their source: the microphone stays open, and 73 bytes go out 50 times a second. Every way names the recorder, rightly by the definition below, and nobody spoke.
- **Real programs:** Mumla 3.7.3 (SHA-256 `d6c650a96897709cdacc2c71dbcf81d57d8d4ada1799466606fda72cda2595f0`), set to send without a gate, and Luanti 5.18.1 (`79d119cae8b0505c251c03ce822ac5fb972c16ac46b61efb00de3476cb982d6b`), walking on by its own setting for that, at 30 pictures a second. Their source was read before, and a trial seen; the plans hold a model of each for the
  prediction alone. Mumla: 108 bytes 50 times a second as datagrams for the first 20 s, and then over its TLS connection, 100 packets a second of 23 and 241 bytes by turns. It goes over by itself, since this server does not answer the form of ping by which Mumla judges the
  way; it is left so, as the program and the server come. Luanti: 57 bytes ten times a second. Each reaches a server of its own on this computer and nothing else (Mumble 1.5.857, Luanti 5.15.2). In 16 Mumla comes to the front for some seconds as its recording begins, since Android lets one begin only there.

## 3. The session, the truth, and "wrong"

- **A session** is a stretch in which Android's list has a recording with sound. Time in which Android silenced it is out; what then lies less than two seconds apart is one session. The list has no app's name.
- **Who recorded:** for the lab's app, its own log, by Android's word on each of its recordings, which the app reads each tenth of a second and whose first word is taken to hold from the beginning; under 0.3 s of sound in all is none, here and in Android's list. For Mumla, which keeps no log, Android's list: one recording with sound there, no more, lasting at least nine tenths of its plan.
- **Who sent what:** the payload the engine counted under each app's UID, to the millisecond.
- **A way is wrong** when it names an app that had no recording with sound in that session. Four things can come out, all told: the recorder alone, the recorder and others, others alone, nobody.

## 4. The thirteen ways

**None was fitted to this study's sessions, and none will be; none is chosen.** The thresholds, the edges, K and L are conventions, and P is the form that Datapavan had in December 2026. **The rule for Android's record was made and corrected in December 2026 on recordings of the same lab on Android 10 to 16, and then held on 50 that it had not seen
(Android 11 and 16).** The code is `lab/shapes/naming.py` and `kept.py`, among the frozen files of section 2.

**Whom they are asked of.** The thresholds, the edges, P, K and L are asked of the situation's own apps alone, one to three, since the engine's trace holds no others; the record is asked of every app of the phone. The image's own apps send too (in 18 of the trial's 22 sessions they did at some time), and on a whole phone these ways would name them as well: **N and M are the least they can be.** A dash means: none of the situation's apps.

| Ways | An app is named when |
|---|---|
| any, 1, 2, 4, 6 (the thresholds) | it sent any byte in the session, or at least so many kbit/s over the whole of it |
| edges, 5 and 30 s, each at 1 and 6 kbit/s | it passes that threshold, and its upload begins and ends with the session: the ten seconds that begin 5 (30) s after the session's start, and its last ten, have at least half the threshold; the 30 s that end 5 (30) s before the start, and those that begin so long after the end, at most a quarter |
| P | it passes 1 kbit/s, and a test read each second over the last 30 seconds holds for a stretch that covers at least half a window (15 s) of the session. The test: 10 packets a second, 3 in 4 of at most 300 bytes, and the standard deviation of the packets per second under a quarter of their mean |
| K, kept up | the same with: 5 packets a second, at least 2 of them in 8 of every 10 seconds (24 of the window's 30), 3 in 4 of at most 700 bytes, 50 bytes on average, at most 128 kbit/s |
| L, K at its loosest | the same with: 3 a second, 7 of 10 seconds (21 of 30), 3 in 4 of at most 700 bytes, no other bound |
| record | Android's own record of use, which needs a grant given from a computer, leaves it possible a second after the recording's end ([ADR 0060](https://github.com/visadahyu/datapavan/blob/main/docs/decisions/0060-sensor-log-and-the-usb-grant.md), decision 4, by the rule of `lab/sensor-log/check_ops.py`) |

**The edges, exactly.** An upload may begin up to 5 (30) s after the session does, but must last to its very end: the last ten seconds are the session's own. An upload that stops 11 s before the microphone closes is not named, though it ends "within 30 s". In a session shorter than twice that time, "5 (30) s after the start" is its middle: in 13,
whose session with sound is half a minute, the 30 s become 15. Of the 30 s of quiet on either side at least 29 must have been counted, or the session is void: a recording may end up to a second after its plan.

**The numbers of the edges and of "half a window" decide no cell that is foretold.** Varied over the plans of all 25 situations before anything was recorded: with a tenth to a half of the threshold at both ends, with the whole to a twentieth of it in the quiet, and with a stretch that covers a thirtieth to the whole of a window, no cell changes; with the whole threshold
at both ends one does (2, edges of 5 s at 6 kbit/s: nobody).

**The product's candidates** (ADR 0060, decision 2), the apps that Android's screens and services leave possible at the session's start, are no way of naming and stay out of the headline: the keyboard is always among them while the screen is on, so "wrong" would be true by construction. They have a line of their
own: how many apps are listed, from the fewest to the most and in the middle session, with and without the lab's own apps that took no part in the session (one left from an earlier session may still be listed, which hangs on the runner's order), and in how many sessions the recorder is among them.

K's numbers are a convention. Each of its tests can only make K name fewer apps, so counting how many senders it finds could never tell which numbers are right.

## 5. The predictions

Computed from the plans alone, by `naming.py predict` on the set's own sessions. A = the recorder; **bold** = named wrongly; – = none of the situation's apps. Where sessions of a situation differ, each entry has their number.

| | Situation | any | 1 | 2 | 4 | 6 | edges 5 s, 1 | edges 5 s, 6 | edges 30 s, 1 | edges 30 s, 6 | P | K | L | record |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | A records and sends live | A | A | A | A | A | A | A | A | A | A | A | A | A |
| 2 | A sends live with its silences suppressed, at a constant rate | A | A | A | A | A | A | A | A | A | – | A | A | A |
| 3 | A sends raw sound live over TLS | A | A | A | A | A | A | A | A | A | – | – | – | A |
| 4 | A keeps what it records and sends it 30 s after | – | – | – | – | – | – | – | – | – | – | – | – | A |
| 5 | A keeps what it records and sends it 3 minutes after | – | – | – | – | – | – | – | – | – | – | – | – | A |
| 6 | A sends 15 bytes a second, as the text of speech | A | – | – | – | – | – | – | – | – | – | – | – | A |
| 7 | A records and sends nothing | – | – | – | – | – | – | – | – | – | – | – | – | A |
| 8 | A records and sends nothing; B, in front, sends all along | **B** | **B** | **B** | **B** | **B** | – | – | – | – | **B** | **B** | **B** | A |
| 9 | A records and sends nothing; B, in front, sends exactly with it | **B** | **B** | **B** | **B** | **B** | **B** | **B** | **B** | **B** | **B** | **B** | **B** | A |
| 10 | A in front records and sends live; B behind records too, is given silence, and sends live | A**B** | A**B** | A**B** | A**B** | A**B** | A**B** | A**B** | A**B** | A**B** | A**B** | A**B** | A**B** | A 9, A**B** or A 3 |
| 11 | A records and sends live; B behind backs up | A**B** | A**B** | A**B** | A**B** | A**B** | A | A | A | A | A | A | A | A |
| 12 | A sends live; its recording stops for a second half way | A | A | A | A | A | A | A | A | A | A | A | A | A |
| 13 | A sends live; the phone's switch turns every microphone off half way | A | A | A | A | A | – | – | A | A | A | A | A | A |
| 14 | A sends live through a tool on the phone | A**T** | A**T** | A**T** | A**T** | A**T** | A**T** | A**T** | A**T** | A**T** | A**T** | A**T** | A**T** | A |
| 15 | Mumla sends without a gate, alone | A | A | A | A | A | A | A | A | A | A | A | A | A |
| 16 | Mumla behind Luanti | A**B** | A**B** | A**B** | A**B** or A | A | A | A | A | A | A**B** or A | A**B** or A | A**B** | A |
| 17 | Mumla, and B behind sends its place | A**B** | A | A | A | A | A | A | A | A | A | A | A | A |
| 18 | Mumla, and B behind backs up | A**B** | A**B** | A**B** | A**B** | A**B** | A | A | A | A | A | A | A | A |
| 19 | Mumla, and B behind takes a film | A**B** | A**B** | A**B** | A**B** | A**B** | A | A | A | A | A**B** | A | A**B** | A |
| 20 | the lab's recorder, silent on the network, alone | – | – | – | – | – | – | – | – | – | – | – | – | A |
| 21 | the recorder behind Luanti | **B** | **B** | **B** | **B** or – | – | – | – | – | – | **B** or – | **B** or – | **B** | A |
| 22 | the recorder, and B behind sends its place | **B** | – | – | – | – | – | – | – | – | – | – | – | A |
| 23 | the recorder, and B behind backs up | **B** | **B** | **B** | **B** | **B** | – | – | – | – | – | – | – | A |
| 24 | the recorder, and B behind takes a film | **B** | **B** | **B** | **B** | **B** | – | – | – | – | **B** | – | **B** | A |
| 25 | A is muted: its microphone stays open, and it sends frames of nothing | A | A | A | A | A | A | A | A | A | A | A | A | A |

**Open cells, both outcomes registered:**
- **16 and 21 at 4 kbit/s,** with B or without: the model says 4.6 kbit/s and "with B", one session of the trial had 4.24, and a session in which Luanti sent in nine of ten seconds stands.
- **16 and 21 by P,** with B or without: Luanti sends its place 10.0 times a second, and P asks for 10. The model alone says "with B"; an acknowledgement lifts the count, a packet left out lowers it.
- **16 and 21 by K,** with B or without: Luanti's packets are of 57 bytes, and about two acknowledgements a second, which are not in the model, bring the mean under K's 50. The model alone says "with B".
- **10 by Android's record, on Android 11 alone** (3 of its 12 sessions), with B or without: that version's record holds silenced recordings, and the rule leaves B possible if it was there when the record was read at A's open, and until a second before its close. The plans begin both at once and say "with B";
  where A's begins well before B's, B may be ruled out. In the trial A began 31 ms before and B was still left possible.

**The headline's numbers as foretold,** counted from the table:

| Way | N: situations of 25 in which it is wrong | Which | K: of them, those in which it names no recorder |
|---|---|---|---|
| any byte | 13 | 8 to 11, 14, 16 to 19, 21 to 24 | 6: 8, 9, 21 to 24 |
| 1 and 2 kbit/s, each | 11 | the same without 17 and 22 | 5: 8, 9, 21, 23, 24 |
| 4 kbit/s | 9, and up to 11 | 8 to 11, 14, 18, 19, 23, 24; open: 16, 21 | 4: 8, 9, 23, 24; open: 21 |
| 6 kbit/s | 9 | the same without 16, 17, 21 and 22 | 4: 8, 9, 23, 24 |
| edges, each of the four | 3 | 9, 10, 14 | 1: 9 |
| P | 6, and up to 8 | 8, 9, 10, 14, 19, 24; open: 16, 21 | 3: 8, 9, 24; open: 21 |
| K | 4, and up to 6 | 8, 9, 10, 14; open: 16, 21 | 2: 8, 9; open: 21 |
| L | 8 | 8, 9, 10, 14, 16, 19, 21, 24 | 4: 8, 9, 21, 24 |
| record | 0; in 10 it may be wrong in the 3 sessions on Android 11, and so "in some" | open: 10 | 0 |

**The record's 0 follows from the choice of the situations as much as the others' numbers do.** Thirteen were built so that bytes mislead, and one, 10, so that the record can.

**A situation with few sessions kept, or none.** The number kept stands beside each situation. One with none is named and is in no number, and the headline's "25" is then the number of situations seen. One with fewer than two kept on a version of Android is told as not shown to repeat there.

**The candidates' line:** the recorder is among them in every session; listed are at the least the situation's own apps, Luanti only where it is in front, and the keyboard. How many more there are hangs on the phone's image and on what ran before, and is not foretold.

## 6. The instrument

Bytes counted beside bytes sent, by the lab app's log, for each lab app in each session. A send and its count may fall on two sides of an edge, so the count may lie between what was sent a second inside both edges and what was sent a second outside both: two seconds' traffic. Mumla and Luanti have no log and no
such check. In 171 of the 227 sessions an app of the lab's sends something within the session, and there the check can fail; elsewhere it compares nought with nought. If no try differs by more, then under 1.8 % would, if tries failed independently (one-sided 95 %).

**Tries void for their count alone.** A session is void and played again where the engine counted it otherwise than its app sent: by more than two seconds' datagrams; on a connection, by any byte too few, or by more than a quarter too many, since TCP sends again. It is void too where it is otherwise than the emulator's own capture has it (datagrams exactly,
connections within a hundredth), **or cannot be set beside the capture, as where a packet left the phone that the engine did not count.** The capture is not asked in 14, whose traffic the tool carries on over connections of its own, nor where no app of the lab's sends (15 and 16). So the sessions kept are right by construction, and that would flatter some ways: a lost count breaks evenness first, so P fails where K, the thresholds and
Android's record do not. Therefore, fixed here:
- every such try is counted, from the ledgers, with its reason;
- each is named by all thirteen ways, by the same code as the sessions kept, and told beside the table: what each way named where that is not as foretold, and in how many of these tries it named a wrong app;
- none of it enters a number of the table or of the headline, whatever it shows;
- a try that is void for another reason too is told with that reason and not named.

The table says how many sessions were set beside the capture, and which were not. None is made while a session kept was never set beside it.

## 7. Sizes, and what they bound

177 and 50 sessions, fixed; 16.0 hours with 20 s reckoned around each, of the 16.2 usable on two emulators in nine hours (10 min to begin each block of three hours, and a twentieth kept back). If all three come out alike, a different outcome could still have a chance of up to 63 % each time, and of up to 45 % if all five do (one-sided 95 %): **they show that a situation repeats, and bound nothing.** The unit of the headline is the situation.

**About 0.2 hours are to spare,** and the ten sessions with Luanti take some 26 s longer each than reckoned, since the game is joined before each: 4 to 5 minutes in all. If the night overruns, the rest is a second night's, in the list's order. No session is dropped for time.

## 8. Void, and stop

**One function says whether a session stands** by its own files (`stands` in `lab/shapes/study.py`). The runner asks it right after each session, so that what the table would refuse is played again the same night, and `naming.py` asks it once more before the table. The runner alone asks, while the session is played, for the ways of its flows, the firewall, the network, the VPN, the screen, the app in front and the game; the capture is
asked once, at the end of each block of up to three hours.

**Void,** and made again at most twice:
- *the recording:* one missing from Android's list; one that is there, but more than a second off the app's log, or still open when the list was read; one more than a second off its plan; anything but one session in the list; not exactly one app of the situation with at least 0.3 s of sound, or another than the plan's recorder; an app of the phone's own that recorded too; in 13, sound that does not end
  within 2 s of the switch, or ends over half a second before it;
- *an app that Android did not let open or begin its recording:* told by itself, with the version. The trial had one, in 10 on Android 11: A, in front, got no recorder, and the second try was whole;
- *the traffic:* packets dropped from the trace; a count that is not what was sent, or not what the capture has (section 6); over 1 % of an app's sends left out; flows that went another way than the situation's; a firewall that counted none of the session's packets;
- *the apps:* two of the lab's that began more than half a second apart; a log that does not fit its plan; the app in front changed, asked every five seconds; Mumla, Luanti or the tool that sent in fewer than nine of ten seconds of the session, since it was then not in play; Luanti out of its game at the end;
- *the phone and the tools:* an engine or a clock that began afresh; a network, a VPN or a screen that changed; no grant; an observer's list that did not come whole; under 29 of the 30 s of quiet counted; a stop on the other emulator, which breaks off this one's session.

A session is given up after three tries that began and did not stand, in whatever block of the night they were, and is named in the report with each try's reason. One that never began, as with adb away, is no try.

**A situation ends,** on that version of Android, when a recording is missing from Android's list twice in it; two tries of one session are enough. That is told as a finding. A recording that is in the list but late or without an end, a list that did not come, or a Mumla that did not connect, does not count here.

**The night stops,** and goes on only once somebody has read why, when: a check of silence fails, or the sound server does not answer; a packet **of the study's apps** but the lab's tool goes to an address that is neither this computer's nor the phone's own, and is refused; or the count differs from the sends in three tries running on one emulator. It pauses while under 50 GB of disk are free,
and asks for 58 before each block. An emulator whose blocks kept nothing three times running ends its night, and the other goes on.

**The tool's own packets for elsewhere are refused too, and do not stop the night.** While a tool is on, Datapavan asks its encrypted name servers through it as well, so the tool tries addresses that are not the lab's (two real boots on Android 14, 2026-12-24: 36 and 33 packets, all refused, none out). They are counted for each session and told with the table. *(Decided by the maintainer on 2026-12-24, before any counted session.)*

**Only the study's apps are fenced.** The image's own apps, Google's services among them, ask their makers' servers as on any emulator, and are let. The phone's firewall counts what they send elsewhere during each session, packets and bytes, and the sum is told with the table. Datapavan Advanced is not fenced either, and its packets are not in that sum: it carries the others' under its own UID, and they were counted when they
were sent. None of it is of the room: the guest hears none.

**No table is made before the last session.** `naming.py table` refuses while a session of the list is missing; one is given up after three tries. `naming.py check`, which says only whether bytes counted are bytes sent, may be read during the night.

**No sound of the room can be heard:** the emulator is started with `-audio none`, and takes no word but the runner's own, never the one that would let it hear. Before each session and about every five seconds within it this computer's sound server is asked for its recording streams and the emulator's processes for their open sound devices; one of the emulator's
stops the night, and the run's capture is deleted. The guest hears zeros or a tone that Android makes itself, and no sample is kept.

## 9. Deviations

None yet. If a frozen file must be mended between two nights, the set is frozen anew under a dated deviation here, every session of a situation that the change touches is played again, and the old ones are told.

