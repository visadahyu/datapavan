# The shapes lab

For a research question (F2): can a steady small-packet upload be told from other steady uploads on the phone, without
decrypting, from counts of packets and bytes per second, with a known error? [ADR
0061](../../docs/decisions/0061-traffic-shapes-and-the-destination-split.md), decision 3, describes the statement; it is not
built yet, and its release notes are to say that its error is not known.

**Nothing here has measured an error.** The sessions these tools are tested on are made up by a program
([synthetic.py](synthetic.py)): arithmetic with guessed sizes and pauses, which shows that the tools count and
score as they should, and nothing about how often a rule is right about real traffic. Tables made from them say so in
their first line. An error will be stated only from sessions recorded after the rules and their constants are registered.

## From a trace to a table

```
python3 -I lab/shapes/shapes.py synthetic OUT          made-up sessions of every class
python3 -I lab/shapes/shapes.py counts OUT/voice-20-0/trace-0.bin
python3 -I lab/shapes/shapes.py statements OUT/voice-20-0/trace-0.bin
python3 -I lab/shapes/shapes.py score OUT/*
python3 -I lab/shapes/shapes.py rules                  each constant, and where its value comes from
lab/shapes/test.sh                                     the tools' tests, side by side, two minutes
python3 -I lab/shapes/compare2.py OUT/*                R1 beside R2, a rule on single packets, for research
lab/shapes/test.sh speech                              and every speech table made again, a minute
lab/shapes/test.sh smoke                               and the smoke run's ways and ends, without an emulator, a minute
lab/shapes/test.sh record                              and the record run's, four minutes
lab/shapes/test.sh night                               and the night's driver with two emulators that are none, two minutes
lab/shapes/test.sh study                               and the microphone's study with stand-ins, three minutes
lab/shapes/test.sh engine                              and the engine's own code on the shared vectors, a few minutes
lab/shapes-app/test.sh                                 the sender's tests, and the chain from it to the table, two minutes
```

| File | What it is |
|---|---|
| [tracefile.py](tracefile.py) | The packet trace's format: one record a packet, its time, size, direction, flow and app; no address, name or payload |
| [counters.py](counters.py) | The counts per app and second that ADR 0061 decision 1 describes, derived from a trace |
| [rules.py](rules.py) | R1, a steady small-packet upload (ADR 0061, decision 3), and R0, two-way traffic (ADR 0060, decision 1, as accepted on 2026-12-15) |
| [classes.py](classes.py) | The classes of traffic, each with its two labels: steady and small, and carrying audio |
| [scoring.py](scoring.py) | A session's label and files, and the score table |
| [fit.py](fit.py) | Fixes R1's free constants on the training sessions, and says how far the choice rests on one sender |
| [rule2.py](rule2.py), [fit2.py](fit2.py), [compare2.py](compare2.py) | R2, a research rule on single packets, its fit on the sessions R1's constants came from, and the two rules beside each other |
| [intervals.py](intervals.py) | The table's 95 % intervals |
| [plans.py](plans.py) | What each class sends, by moment and size: a plan the sender and its peer play |
| [peer.py](peer.py) | The sender's other end: gives it the plan, plays its own side, keeps the sender's log |
| [applog.py](applog.py) | The sender's log, its match with the packets of a trace, and the labels made from it |
| [external.py](external.py) | The registered rules on a public dataset of real apps' calls and chats, written with the dataset unopened |
| [capture.py](capture.py) | An emulator's capture turned into a trace, for the first runs |
| [beside.py](beside.py) | The engine's trace of a session beside the emulator's capture of it, second by second |
| [link.py](link.py) | Proposed levels of a worse link, and what makes them on an emulator |
| [sets.py](sets.py) | One list of a whole set of sessions, made before the first; what became of each |
| [night.py](night.py) | A night of recording: several emulators side by side, each taking what the list still lacks |
| [emulator.sh](emulator.sh), [smoke.sh](smoke.sh), [record.sh](record.sh) | An emulator of a run's own; the sender alone on it; the sender inside Advanced's tunnel |
| [../shapes-app/](../shapes-app) | The sender: one Android app for every class |
| [speech/](speech) | The sizes and moments of Opus packets of conversations nobody had: a new one for each session, spoken by a program |

Python with its own library alone, as the repository's other lab tools: the engine does not count packets per second
yet, so there is no code of its to call, only accounting to follow.

## One sender for every class

A rule tried on sessions of several apps could learn the apps. So one app, the [sender](../shapes-app/AndroidManifest.xml), sends
every class: it takes a plan from its peer and sends made-up bytes at the plan's moments, over the same four ports, with
one TLS. It is not told what the plan stands for, and nothing in it depends on the class. `plans --over tls` moves a
class to another transport, so that none is told by that either.

**Some classes are there to be mistaken.** ADR 0061's words for the statement are also the lab's definition of the class it should
be made of, so classes far from its edges would be told apart by any constants. [classes.py](classes.py) has ten that miss it by one word:
too slow, too uneven, too short or too many large packets. The fit names, for each constant, the classes that hold it where it is. For
the classes that no constants could state, the table gives no bound: their zero was never at risk.

**A session's plan says what it is for:** training, held out, or trial, to try the chain. Its label has the same, and held-out plans are
drawn apart from training ones, with other texts and voices.

It talks only to the address it is started with, a literal private or loopback one, and asks for INTERNET, for what a
foreground service needs, and for a wake lock. The lock is a condition of its own: only a start with `--ez awake true` takes it,
as an app in a call would, and the label then says so. Without it a phone that sleeps pauses the sender. It records nothing and keeps nothing on the phone: its log goes to the peer when the session is over.

**The label comes from the log,** from what was sent and when, not from the plan. Sends are timed from the session's start,
so a late one moves none after it. One that is more than 200 ms late, as after a sleep of the phone, is left out and logged so,
and the label is cut there. The session's two marks, datagrams whose sizes come from the plan's hash, find
the session in a trace that holds many; then each datagram in the trace must be one the log says was sent, in order and whole, and
on a connection every byte must be there. How many datagrams the trace lacks is told: the engine counts one sent directly only once
its socket took it.

**A session on an emulator,** from its capture, before the engine writes a trace of its own ([smoke.sh](smoke.sh) does this for
every class):

```
python3 -I lab/shapes/shapes.py plans PLANS voice-20 telemetry --pool trial --seconds 300
python3 -I lab/shapes/peer.py --plans PLANS --out SESSIONS
adb shell am start -n org.visadahyu.lab.shapesapp/.ShapesLabActivity --es peer 10.0.2.2:18850 --es session voice-20-1
python3 -I lab/shapes/shapes.py label SESSIONS/voice-20-1 --capture CAPTURE.pcap
python3 -I lab/shapes/shapes.py score SESSIONS/voice-20-1
```

**A session inside Datapavan Advanced's tunnel,** where the engine counts it ([record.sh](record.sh)):

```
lab/build-advanced.sh --lab-trace                      Advanced's debug build with the lab's traces, some minutes
lab/shapes/record.sh 34 300 voice-20 telemetry         the sender's traffic goes straight on
VIA=wireguard lab/shapes/record.sh 34 300 voice-20     through the project's own WireGuard tunnel, to a peer in Docker
VIA=chain lab/shapes/record.sh 34 300 voice-20         through a tool on the phone, the lab's own
LINK=uplink-500 lab/shapes/record.sh 34 300 voice-20   on an uplink half as fast as the class sends
```

The engine's packet trace is started for each session, of the sender's UID alone, and stopped and drained once after it, so that a packet lost to
a full buffer voids one session and no more. The phone's state and the engine's are read before and after: another network, another
tunnel, an engine that started afresh or flows that went another way, and the session is played again.

**Is what the engine counted what was sent?** The emulator's capture is a second witness, on the other side of the engine.
`beside.tsv` has a line for each session: how many packets each counted, in how many seconds the two differ and by how much, and how much longer than the
soonest the slowest packet took to leave. Directly, each datagram is set beside its own, and connections by their bytes, since the
engine sends those on in packets of its own. In the WireGuard tunnel each packet is a message there, and only its padded length shows. This is
asked before any rule is fitted to the engine's counts. The bytes of a connection may differ by a hundredth either way, since each side sends some
again by itself. Run on 2026-12-22 on emulators of Android 11, 14 and 16: all 44 classes once on 14, some through the tunnel, a tool and worse links. Every
datagram counted was in the capture and the other way round.

## Nights of recording

Training and held-out sessions are recorded from a list of the whole set, made once ([sets.py](sets.py)), and never by a class and a seed typed at night:

```
python3 -I lab/shapes/sets.py sizes training > SIZES.json          the sizes as proposed, to be changed and accepted
python3 -I lab/shapes/sets.py reckon SIZES.json --hours 9 --emulators 4
python3 -I lab/shapes/sets.py make build/shapes-sets/training SIZES.json --pool training --hours 9 --emulators 4
lab/build-advanced.sh --lab-trace                                  from a commit, with nothing changed
python3 -I lab/shapes/night.py freeze build/shapes-sets/training   the set's own copy of the tools and the builds

python3 -I lab/shapes/night.py run build/shapes-sets/training --cores 0-3 --cores 4-7 --cores 12-15 --cores 16-19
```

The last line is a night, and every night's: it takes what is missing, and goes on after a stop, a crash or a loss of power. It is started with `setsid nohup`
where it must outlive its terminal. `night.py stop SET` ends it after the sessions being played; `sets.py status SET` says what is kept, void and
missing, and `night.log` in the set has a line for each session.

- **No plan twice.** Each class counts its own seeds through the whole set, over every condition, and goes on from the sets beside it.
- **A night cut short leaves a fair part of each class.** The sessions of a class are spread evenly over the set and over the emulators.
- **One make.** The tools, the sender and Advanced are copied once for the set; each label names them, and sessions of two makes are not read together unsaid.
- **Nothing is missing unsaid.** Each run's ledger has a line for every session it meant to play. A session that failed is made again twice at the most.
- **The disk.** 50 GB stay free, asked before each session. The emulator's disk goes at each block's end, and the capture once every session agrees with it.

Then `fit.py --set SET --out FILE --least 20`, `fit2.py --set SET --beside FILE --out BOTH` for R2, and for held-out sets, once none is missing, `shapes.py score --set SET --registration FILE`, whose sizes
`sets.py registered SET` gives.

## The microphone's study

A second question, on the same tools: with the microphone open, which app does each way of naming point at? [situations.py](situations.py) holds its 25
situations: who records, who sends, who is in front. **Its head says the form of a session's files,** a `.cell` file and a plan for each app, which the
runner plays and the prediction reads:

```
python3 -I lab/shapes/situations.py list               the 227 sessions
python3 -I lab/shapes/situations.py make OUT --kept    their files, with the kept minute of speech
python3 -I lab/shapes/situations.py show OUT/c10-a34-1.cell
python3 -I lab/shapes/naming.py predict OUT            which app each of thirteen ways would name, from the plans alone
python3 -I lab/shapes/naming.py check SESSION...       bytes counted against bytes sent; it names no app
python3 -I SET/frozen/shapes/naming.py table SET       what each way named, by the set's own copy of the tools; refused before every session is in
```

[naming.py](naming.py) says what the ways are and when one is wrong; [kept.py](kept.py) has the two ways to say that an
upload is one of small packets beside R1. **The table is no rate:** the situations are chosen, and most outcomes follow from their plans.

**The rule that the product has,** of an app that kept sending mostly in small packets (ADR 0061, decision 3), is a third in `kept.py`, `E`, written apart
from the engine's (`core/net/src/engine/sending.rs`) and no part of the study. [sending_cases.py](sending_cases.py) writes the cases that both must answer
alike, `core/net/testdata/sending-cases.txt`: the named ones with the answers set down by hand, and made-up ones.

The app is a second build of the sender's code with a microphone beside it ([../shapes-recorder/](../shapes-recorder)), twice, under two names. What it hears is dropped as
it is read; the class that records can name nothing that sends, stores or prints, and the build reads its compiled code for that. The sender of the
classes stays without a microphone, and refuses a plan that asks for one.

```
POOL=study lab/shapes/record.sh 34 1 c01-a34-1 c10-a34-1                             a session or two, to try
python3 -I lab/shapes/sets.py study build/shapes-sets/study --emulators 2 --hours 9  the list of the whole study: one night
python3 -I lab/shapes/night.py freeze build/shapes-sets/study                        its tools, its apps and its 227 sessions' files, made once
python3 -I lab/shapes/night.py registered build/shapes-sets/study                    what its registration must hold: two sums, and the table foretold; and the phones
lab/shapes/programs-check.sh                                                         whether both programs' servers start here; no device is asked anything
python3 -I lab/shapes/night.py run build/shapes-sets/study --cores 0-3 --cores 4-7 --registration FILE --with-programs
```

**A night is held to its registration,** [REGISTRATION.md](REGISTRATION.md): FILE must have the SHA-256 of the set's `set.tsv` and of its `frozen/SUMS`, and each row of the table that the set's own sessions foretell, all of which `registered`
prints, or the night does not begin. So the sessions that are played are those that were registered, byte for byte. The emulator and the system images must be those the set was made with
(`frozen/phones.tsv`). A trial (`sets.py study ... --trial`) needs none and is no part of the study.

**Whether a session stands** is said by one function, `stands` in [study.py](study.py): the runner asks it after each session, and `naming.py table` before its table. One that does not is played
again, at most twice, whatever block a try was in; so is one whose count the emulator's capture contradicts, or that cannot be set beside it. A try that failed leaves in its run's `logs/` what Android's own log said of the lab's apps meanwhile: started, brought to the front, refused,
killed, crashed; and where another screen was in front of the app, the ledger names it. An app's own log that does not fit its plan stays in the run's `refused/`, and the ledger
has why.

**The emulator hears no room, and the study's apps reach nobody** ([study.sh](study.sh)): its sound is off, no word of anybody's is added to its command, and while it
runs this computer's list of recording streams and the emulator's open sound devices are read every few seconds. The phone's firewall refuses each packet of
the study's apps for any address but this computer's. One sign of either ends the study, until somebody has read why; but for packets of the lab's tool, which Advanced asks its name servers through: refused too, counted for each session and told with the table. **The phone's own apps are not fenced:** Google's services on the
image ask their makers' servers for updates and the like, as on any emulator. What they send elsewhere is counted for each session (`left.txt`) and told with the table. **Who recorded is Android's own word**
for each recording, whether it was given sound or silence, never what the samples hold. Situations 15 to 19 and 21 need two programs of other makers,
[Mumla and Luanti](programs.sh), known by their hash and installed only with the maintainer's word, `--with-programs`; then their files are checked and both servers started once
([programs-check.sh](programs-check.sh)) before a night begins. How they are driven is not tried on Android yet, and one that cannot be played costs its own sessions alone. No session
of the study has been recorded.

**On a phone:** [phone/](phone/README.md) asks the same of one phone of the lab, by 48 sessions of the project's own apps, 39 of them by this study's own plan files for Android 11.

A plan of a situation may have a line `record US FOR`; no other plan may. Of what a recording holds nothing is kept, and nothing of it is sent: what an app
sends is made up, at the plan's moments, whether it records or not.

## Speech with nobody's voice

A sender of voice frames needs the sizes a real encoder gives, frame by frame, with its silences. [speech.py](speech/speech.py)
makes them on the host, with Flite to speak and Opus to encode, in frames of 20, 40 and 60 ms, with and without silence
suppression. Each session has a conversation of its own ([talk.py](speech/talk.py)): sentences filled from lists written for this lab, with
turns, pauses and paces drawn from the session's seed. How long people talk and pause is the lab's choice, not measured. One script,
[script.tsv](speech/script.tsv), is kept with the hashes of its tables and their first minute, which the tests read and which shows
that a computer still makes the same.

These tables may be public because a program spoke a public text. **Tables of a person's speech would never be:** Opus
gives each sound its own size, and the sizes of a call's packets have been shown to tell which phrases were said, through
encryption (Wright et al., "Spot me if you can", IEEE Security and Privacy, 2008). For the same reason the lab records no
person, and no packet trace is published.

## What to know before reading a number

- **The counts are a copy, tied to the engine.** The engine keeps bytes per second today
  ([ADR 0046](../../docs/decisions/0046-live-activity.md)), not packets. `test.sh engine` runs its own code on
  [testdata/engine-seconds.tsv](testdata/engine-seconds.tsv), and the Python tests read the same file: which second a count
  falls in, and what a clock set back does, are the engine's. When it was set back only the engine can say, which reads the clock for
  more than packets, so the counts go by the trace's markers. [test_engine_packets.py](test_engine_packets.py) reads a trace
  file that the engine's own writer makes byte for byte. What counts as a packet has no engine code to be tied to.
  Once ADR 0061 is built, its code replaces this copy, or a test of its own reads the same vectors with packets added.
- **R1's constants are not the product's.** ADR 0061 gives a first window (30 seconds) and a first size (300 bytes). How
  much of it must be small, how much the rate may vary, the least rate and how long a statement outlives a break are
  marked "training" by `shapes.py rules`: the values here only let the tools run. `fit.py` fixes them, on training sessions
  alone, before the registration; it refuses made-up sessions for that.
- **R2 is research only.** It is R1 with steadiness read from the gaps between packets, to say what counts per second lose; no product cites its
  figures. `fit2.py` adds its constants to R1's fit, from the same sessions or not at all, and `compare2.py` scores both by one code. It
  has no term for audio, and could not earn one here: the steady senders with audio and those without never send at the same rate in these classes, and
  the others' sizes are random numbers, so a rule that used either would be right by the choice of the classes.
- **R0 does not ship.** ADR 0060's amendment of 2026-12-21 took the traffic test out of what counts as a call.
- **A session whose class did not happen is void:** one that sent or received too little, where no steady stretch is there to be cut
  short. So is one whose capture has other packets than the engine counted, on a link nobody made worse. Every session planned has a line in the ledger
  beside its folder, and a table lists those it leaves out and the tries that failed.
- **A row is one class, one condition and one family of senders.** The table has no total: a rate over several classes would
  be that of the mix the lab chose.
- **Held-out sessions,** and the external dataset, are read only with a registration's constants (`--registration`), by every command here. One
  recorded before the registration, or one the constants were fitted on, is refused. They are read as whole sets, of the sizes registered, with none missing.
- **The external check is no error.** Nobody of the lab made that traffic, so where it is steady and small is not known: its table says how
  often the rule states anything. `external.py` reads nothing without a registration, writes no file, since the dataset's
  licence lets nobody share what is adapted from it, and stops where a file is not as the public descriptions say.
- **A trace is never published.** The sizes of speech packets can tell what was said; the counts per second may be
  published.
