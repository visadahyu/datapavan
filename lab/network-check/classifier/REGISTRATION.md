# The network check's rule, registered before its test set is opened (2026-12-23)

Datapavan's lab has a closed network whose middle box blocks in the ways that have been published (`lab/network-check/`), a client that tries a fixed plan of connections there, and a rule that says from the client's lines
which kinds of blocking it saw. This page fixes the rule, the runs and the way they are counted before the networks they are judged on are opened. **It is registered by the commit that adds it.** After that
commit neither the rule, a constant, the table of words nor the analysis changes; what is found wrong later is reported beside the result.

The rule was reviewed once, by a reader who had not written it, and then repaired by that same reader (3 critical and 10 major findings). No one who worked on it has opened the test set.

**No error of the rule has been measured.** What section 9 says of the development set is of the networks the rule was written on.

## 1. The question

At the user's own request, on their own phone: which kinds of network blocking does one bounded run tell apart, and how often is what it says wrong? In the lab,
on networks written by an author blind to the rule, each kind by family, never one figure for all.

## 2. The rule

- **Where:** `lab/network-check/classifier/` in the repository, at the commit that adds this page. The rule is `rule.py` with
  `plan.py`, `lines.py`, `exact.py` and `../labmap.py`. The runs are made by `heldout.py` (the list) and `run.py`; the analysis is `truth.py`, `score.py` and
  `predict.py`. The client is `lab/network-check/client/`, the box `box.py`; the box, `policy.py`
  and `lab.sh` are those of commit 3a950617, for which the test set was sealed, and `routes.py` is as at 0e7c8fbf.
- **What it reads:** the client's lines of the plan and nothing else. Another key, arm or number, a try that is missing or there twice, and an arm whose rounds
  are not in their order of time are refused, so nothing of the lab's truth can come in beside them. The order of the arms inside a round is not checked.
- **What it says:** to each of 26 questions "seen", "not seen" or "could not tell". A finding is an observation: tries, failures by stage and end, the control's
  tries and failures, times. No cause, no actor, no score.
- **The questions:** the tested name's address, its non-existence, no answer to it; made-up answers for names that do not exist; another resolver's questions
  answered by another; DNS over TCP; the encrypted resolver; TLS by the tested name, by every name but the control's, by ECH; HTTP by Host, and answered for
  every Host; QUIC by name and at all; UDP on one port, to some servers, and at all; servers; TCP ports; unknown protocols; what outlasts a failure; transfers
  cut by name, by path, everywhere; transfers slowed by name, by path.

**The order of the tries.** The client runs a part's tiers one after the other, each in one random order by rounds. Every test of a name, a protocol or a way
has its controls in its own part and tier, and is held against them only while both were being tried, with one spacing (3 s) before and after. Whether a server
or a port is dead is judged over all the parts in which the control name was tried there. What follows a failure is asked in a part of its own, "after", at the
end: the client keeps an arm's server until that is over, so in the plan before this one the rest of a failing arm's tries came minutes after the controls.

**Constants** (each with its reason in the code):

| Constant | Value | Why |
|---|---|---|
| Rounds: DNS, names, TCP and DoH, ECH and unknown protocol, UDP, transfers | 8, 8, 4, 4, 12, 7 | a name has 16 tries over each IP family: a box that blocks 26.3 % of connections (Wu et al. 2023, 6.3) lets 16 pass once in 132 runs; 14 transfers once in 72 |
| Spacing to one server and port | 3 s; DNS 0.7 s; TCP and DoH, UDP 1.5 s | bursts of loss; the caps |
| Silence; for transfers | 3 s; 8 s | one lost first packet, or three with data, do not end a try; a transfer held to 650 bytes a second still moves |
| Longest try; transfer | 12 s; 20 s | the tier's time |
| Second DNS answer | 0.5 s | a forged answer comes first by up to the way to the resolver |
| After a first failure, in "after" | 1, 4, 7 s and 205, 208 s | beside controls at 0, 3, 6 and 9 s; a block may take 7.5 s to begin (Zohaib et al. 2025); a residual block of 180 s (Wu et al., 4.4), also one that begins again at each packet |
| A transfer | 196,608 bytes, 6 a round, IPv4 alone, download alone | past the cuts reported and most policers' bursts; at 140 kbit/s the tier's time holds 21 of the 42, and its end falls on all arms alike |
| `ALPHA_SILENT` | 0.005 a question | Fisher's exact test, whatever the loss |
| `ALPHA_ACTIVE`, `LEAST_FAILED` | 0.05 a question, 2 | ends that loss does not make; never one try |
| The parts of both, where a question looks at several things | 0.02, 0.08, 0.33, 0.2, 0.16 | a server or its port over a family (24), a server now and then or a resolver (6), what outlasts a failure (3 transports), a path's transfers (5 ways), servers without UDP (6 ways): times their number at most 1 |
| `MOMENT` | 1.5 s | what follows a failure counts only beside a try to another server that began within this time and passed |
| `BETA` | 0.02 | how often a block of the least share may pass for "not seen", over each family by itself |
| Least share: names; everything else | 0.263; 0.5 | published; the lab's own choice, since none is published. Names' also for DNS over TCP and for transfers with the tested name |
| `LEAST_DEAD` | 4 | the three early tries after a failure alone would make a residual block a dead server |
| `AREA`, `FAST` | 0.2; 8 Mbit/s | Kakhki et al., IMC 2015, 5.4 and 5 (region 3) |
| `HELD` | 0.5 | a transfer under `FAST` and under half of the others' middle rate counts as one that failed; the lab's own choice |
| `ONE_SIZE`, `LEAST_SIZE` | 0.1; 6,000 bytes | a stop on every path at one size, past what a link that loses large packets lets through |

**The caps** are what the project allows such a check on a network that is not metered, tier by tier and in all (20 MB of transfers, 1.5 MB for names, 15 minutes); the plan's own are within them, and the name tier's 1.5 MB are used whole (940
kB for the names, 200 kB for ECH, 360 kB for what follows a failure). There is no plan for a metered network: its caps do not hold these tries. **What the
names' cap takes away:** nothing on an open network (705 kB). By the client's own charges, in simulated runs, about 1 in 5 of that part's tries where TLS with
the tested name is silent, 1 in 4 where QUIC with it is, 2 in 5 where all QUIC is. What acts is still named; other questions about names are then often "could
not tell". In the lab: 8,432 tries were not run for bytes in 135 of the 234 development networks, none on the open one; the most where requests or servers fail as a whole (a sign-in page 242 a network, all addresses but a few refused 234, one server refused 106).

**How a false "open" is held worse than a false "blocked".** "Not seen" needs, over each IP family that was tried, a number of clean tries that a block of the
least share would let through at most 2 times in 100, and forbids a single end that loss does not make. For `address` and `port` this is asked of each server
and each port by itself, for UDP of each server's port, for a path's transfers of each server. "Seen" needs less. All between is "could not tell", and its share
is reported. Three exceptions, each printed with every run: a name's share is asked of DNS over TCP too, where 4 tries over each family can never meet it, so
that question is never "not seen"; "not seen" of what outlasts a failure rests on both families together; and a block that acts over one family alone and only
now and then is claimed only at the share above.

**How often a "seen" may be wrong.** From silence that falls on test and control alike, at most 5 times in 1,000 a question. From ends that loss does not make
(resets, refusals, another's answers), if they fell on test and control alike, at most 50 in 1,000 a question. The DNS questions about wrong answers are not
tests of that kind: two answers that differ from the encrypted resolver's are enough. Section 9 has what comes of it in simulated runs.

**What a confounder in the path alone should not bring about:** any "seen", but for those rates: loss at any rate and in bursts, outages of seconds, delay, a
slow or full link, a small largest packet, translation, a splitting proxy. **What is not in that list:** a server or a service that is down is seen as what it
looks like (`address`; `udp-port` only when it is down at both servers asked). Where nothing at all comes over one IP family, not even the resolver's answers,
every question about it is "could not tell".

**Throttles** (Kakhki et al., read whole in section 5 and in part in 6): paired transfers of the same bytes with the tested and the control name, in random
order over seven rounds, on two servers and two ports that change places. Their area test (threshold 0.2) is kept. Their Kolmogorov-Smirnov test over a replay's
moments is replaced by an exact test of order over whole transfers, since moments of one transfer do not vary by themselves. So a registered equivalent, not
their method; their accuracy figures are not ours. A path that is slow everywhere gets no finding, and never the word congestion.

## 3. What the rule says it cannot tell apart

Printed with every run, with the reason: a list of addresses, a range, or all but a few; a block by chance, by the hour or on a share of clients; a box that
reads the name, and one that knows it from elsewhere; allowed names, and refused names that hold both names tried; a port refused, and TLS refused on it; a
sign-in page, and a network that answers every request itself; the encrypted resolver by name, and by what follows its address; QUIC refused, and UDP to port
443, where the two servers asked by datagram do not answer; a UDP port refused, and a service that is down at both; a server refused, and one that is down; one
IP family refused, and one that the network does not carry; a block of one connection's own ports, and the silence of that connection; a limit on every path, a
slow link, a full one; a network cut off, and one that is down.

**Not looked at,** so "not seen" says nothing of it, and the rule prints it: a name refused towards some servers only (over TLS and QUIC it is shown to two,
over HTTP to two); one port of one server where only the tested name was shown; the tested name asked of a resolver that is neither the network's nor the
encrypted one; an unknown protocol elsewhere than on port 80; a transfer stopped after more than 196,608 bytes, an upload, a transfer over IPv6, over QUIC or
other UDP; a limit above 8 Mbit/s, or one that leaves more than half of the others' rate; a block that outlasts anything but a tested name shown over TLS, HTTP
or QUIC, that lasts less than a second, or that acts over one family and only now and then; pings, and datagrams in pieces; whether an address that differs is a
false one; a block of fewer than one connection in four by a name, or in two by anything else, or one that sleeps during the run. **If the blind author's truth
names such an act, it is counted as it falls,** a false open if the rule says "not seen": the list explains an error, it does not excuse it. Only an act that no
client could notice from its place is no act (section 8, `unseen`).

**Taken out, with the reason:** datagrams in pieces (a link with a small largest packet loses them too); how a box reads a split or padded first message (not
a kind of blocking); uploads (the caps' time; said not to be covered); pings; whether an address that differs is forged or a CDN's own
choice (the client has no test of the certificate behind an answer: **the app needs one before the DNS question is asked of a real name**).

## 4. The networks

The held-out set, fourth sealing, `ecedd7107e6a939c8743b7b27068d6319b564db1e669a7af69d85581e4ab61fd` (the SHA-256 of its `SHA256SUMS`, 413 files): published kinds 43, combined 42, under
confounders 40, confounders alone 46, hardest 31. The networks, policies and confounders are those of the second sealing; the third put the author's truth in a form that a program reads and corrected what the
author holds cannot be told apart in 45 networks; the fourth split four of its words. The box, `policy.py` and `lab.sh` have not changed since the second. Opened
once, after the registration's commit.

**The truth** is the blind author's, one per network. `truth.py` turns its 154 words into the rule's kinds by one table, `heldout-words.json`, written **from the author's list of words alone** (a
sentence on each word, none on which network has it), before any network was opened; `truth.py --check` passes on it. The table says of each word: a kind; several, of which any is the whole answer; no question, with the kinds
whose text would cover it; or no act (a confounder). It also names what the author says besides, which is not read, and the families. Where a word takes in more than one of the rule's kinds, the table lists them all: an address refused may
be "address", "port" or, where it is the resolver's, "encrypted-dns". **That is the lenient side of the count: a neighbouring kind passes for the right one.** `score.py` prints which kinds were named for each act, so it can be seen.
Whatever the table does not have stops the program: no word is guessed and none left out. **If it stops after the opening,** the table gets what it lacked, from the author's sentence on that word alone and before any run is scored, and the
change is reported with the result.

## 5. The runs

- **Route 1, the client in the client's place (Linux):** every network, 2 runs: 404, four at once: about 10 h (the 234 development runs took 5 h 42 min, on a busy computer).
- **Route 2, an Android emulator** (`run.py --route tap`, without its Wi-Fi, on `dp-api35-ci`: Android 15, `google_apis`): 12 networks of each family, 60, one run each, one at a time: about 5 min each with the boot, so about 5 h (two
  development networks tried so, 2026-12-23).
- **The list** is written by `heldout.py` from the sealed folder and one text, the hash of the registration's commit, so nobody can choose it. A run's seed is
  the first 7 hexadecimal digits of SHA-256 of `<text>:<name>:<route>:<run>`; it decides the arms' order. The runs of a route stand in the order of those
  hashes, so that a stop leaves a fair part of each family. The emulator's networks are the first 12 of each family by SHA-256 of `<text>:<name>`. The program
  checks every sealed sum, the families' sizes, and that the box takes every policy.
- **The box's chance is not drawn anew:** it follows the policy's own seed and the number of the connection, so both runs of a network that blocks by chance
  meet the same draw. `netem`'s loss is new each time.
- **The lab phone** is not part of this registration.

**The unit of every share is the network.** A network run twice counts once, each act with its worse run, and a false finding in either is one. It counts only
with both runs. Two runs show whether a word is stable; they do not make the intervals narrower.

**What these sizes can show** (Clopper and Pearson, 95 %, two-sided):

| Family | Networks | If none is wrong, the share is under | If 2 are wrong, under |
|---|---|---|---|
| Published kinds | 43 | 8.2 % | 15.8 % |
| Combined | 42 | 8.4 % | 16.2 % |
| Under confounders | 40 | 8.8 % | 16.9 % |
| Confounders alone | 46 | 7.7 % | 14.8 % |
| Hardest | 31 | 11.2 % | 21.4 % |

A single kind has a few networks in a family, so its own interval is wide (0 wrong of 4: under 61 %). It is shown all the same, and no claim is made of a kind
with fewer than 10 networks in a family. For a claim of "under 5 %" a family needs 72 networks with none wrong; this set cannot support one.

## 6. Void, stopping, and what may be done again

- **Void:** `lab.sh` ends with 97 or 98 (the lab did not come up, lost packets, or a part died) or in any other way than 0, the run takes longer than its limit,
  `lines.py` refuses the lines, or a part of the plan is missing. `run.py` then runs it again with the same seed, three times in all, over all its starts. Each
  time is kept in its own folder with how it ended. A time that a stop cut off (the night's end, a reboot) has no end; it is kept too, and is not one of the
  three.
- **On the emulator besides:** the proof of the way (`routes.py`) fails, or one IP family did not come.
- **A network of which one run is still void** after that is listed as void and is in no share. More than 5 % of a route's networks void: `score.py` says so,
  and the route's result is not read until the reason is known.
- **No early stop for a result.** Nothing is scored before all runs of a route are done. A stop by time goes on the next night in the same order.
- **After the opening** neither the rule, a constant, the words' table (but for section 4's case) nor the analysis changes. A fault found later is reported
  beside the registered result, with what a repaired rule would give marked "after the fact, not a measured error". A new error needs a new held-out set.
- **A truth found wrong** (the witness of a run shows another act than the author's truth) is reported by name; the registered count stays, a second count
  without it stands beside.

## 7. What is reported

By `score.py`, for each family apart and each route apart: the matrix of acting kinds against named ones; for each acting kind right, false open, no word,
other, no question; networks with a false open, with all that acts named, and with that and nothing else; false findings in networks without blocking apart from
those with; the share of "could not tell"; the networks that are void. Everything that was run is kept, also what is void. Never one figure over the families,
and never the development set's.

**What counts as right when the truth says two kinds cannot be told apart:** naming either is the whole answer; naming both is one right answer, not one right
and one false. It is a false open only when none of them is "could not tell". If the rule itself names a kind and says that it cannot tell it from the acting
one, that is right too, and `score.py` lists each network where it was right in that way alone. What follows from an act is neither right nor false. An act that
no client can see from its place is no act here, and a network with no other counts among those without blocking.

**An act that the rule has no question for** has an outcome of its own, "no question". It is never named, so its network is not one with all that acts named. It
is a false open when the rule says "not seen" to a question whose text covers it, by the table of section 4, and has seen none of those.

**Predictions,** each computed by `predict.py` as a number of a denominator beside its bound. The bounds are for the denominators given; where fewer networks
count, they stand down to nine tenths of that, and below there is nothing to judge them by.

1. Confounders alone: a false finding in at most 4 of 46 networks. (Simulated, tries that fail by chance alone bring one in 0.2 to 2.7 % of runs, the most where
   two tries in five fail; on links that lose fewer, up to 1.6 %, so about 3 % for two runs. At 3 % five or more would come once in 83 times: then the
   threshold's reasoning is wrong.)
2. A false open in at most 3 of 43 published networks (2a), and in at most 4 of 40 under confounders (2b). (If the true share were 15 %, the first would hold 1
   time in 10 and the second 1 in 4.)
3. An act that is not named in at most 9 of 43 published networks.
4. "Could not tell" is a larger share of the questions under confounders than for the published kinds. If it is not, the rule is not using the word for what it
   is for.
5. Confounders alone: a finding of a cut or a throttle in at most 3 of 46 networks. (Simulated: 0.2 to 1.3 % of runs. At 3 % for two runs four or more would
   come once in 21 times.)
6. All that acts is named in a smaller share of the hardest networks than of the published ones.
7. On the emulator no kind has another word than on Linux in more than 6 of the 60 networks. Linux's word is the worse of its two runs: of a kind that acts or
   may be named "not seen", then "could not tell"; of any other "seen", then "could not tell".

**Not a prediction, since the truth does not say which networks it is about:** a name blocked in 26.3 % of its connections, each on its own, is "seen" in 78 %
of simulated runs when it is silent and 99 % when it is reset, and never "not seen" in 1,000 (by calculation 1 in 17,000).

## 8. What the blind author was asked, in general terms

Without a word of the rule, on 2026-12-23. The folder holds:

- **`networks.jsonl`,** a line a network: `name`, `family`, `file` (its policy) and `lab`, the words for `lab.sh` that make its confounders.
- **`truth.jsonl`,** a line a network:
  - `acts`: every separate act that a client could notice from its place, each by one word of the author's list;
  - `either`: pairs of words, an act of the network's and what any client could take it for. Either word is a whole answer to that act, over all its pairs. Where the second word's own act is there too, it asks for its own answer. A pair
    whose act is not in `acts` is one that no client is expected to name: neither word is asked for, nor wrong;
  - `may`: words that are also true of the network but only follow from another act;
  - `unseen`: a sentence, when something acts that no client could notice and nothing else acts; or the list of the words that are unseen beside others. Naming them is not wrong;
  - besides, for people: on what each act is, how, over which IP family, when and for how long; the confounders; what they hide.
- **`words.json`:** every word of the list with a sentence on it, the author's own fields and the families.

**Known of the truth before the opening,** by the author's word: in one network an act has two pairs that each fit only some of the places it touches, so one of the second words alone is only part of the answer; the count takes it for the whole.

## 9. The development set

**These are not errors of the rule: it was written on these networks, and changed after seeing some of them.** `development.py`: 45 modes alone (six more draws
of the block by chance), 21 confounders alone twice, 44 modes beside three confounders each, and what the review found the rule blind to: six networks of the
set's own (UDP by address, near and far; UDP and a throttle by chance; what outlasts a forged answer and a cut transfer), one of them beside three confounders
more, and among the confounders a path that is down for seconds. 234 networks, one run each, 2026-12-22 21:42 to 2026-12-23 03:24 UTC, with the plan and the client's lines of 1c8353d3; none void, none run twice.

- **What came out** (scored with the rule as registered): no false open in the 187 networks in which something acts that a client could see; no false finding in any of the 234. Of 205 acts 196 were named and 9 went without a word: two of ten
  blocks by chance; a cut on a link that loses every large packet; ECH refused for the tested name, alone and on such a link, two of its four; a throttle on half of the connections; a cut transfer and what outlasts it; what outlasts a forged
  answer. All that acts was named in 179 of 187 networks. "Could not tell": 20 % of the questions beside modes alone, 19 % under confounders alone, 31 % beside both.
- **What was changed after seeing runs.** After the first run (223 networks, the plan before this one): the third name moved to port 443;
  a server is judged over its ports together when a cap cut its tries short; a transfer that stands still now and then counts as slow. After the review and ten
  runs of its own: all that it asked for, and the part "after", since 1,488 tries in 91 of those 223 networks had been made more than 200 s after their
  part began, minutes after the controls. The first run's lines are of another plan and cannot be read by this rule. After the second run two changes, neither of the plan: server c's port 443 was missing from a list of places that only another name is shown to, which moved
  no word; and a server named as one that nothing comes from is no longer named again for its datagrams, which took away the one false finding there had been (all addresses but a few refused, behind a splitting proxy).
- **What a threshold rests on** (`tune.py thresholds`): **no value tried does better than the one in force, over all or with any one family of modes left out.**

| Threshold | In force | What moves it on the development set |
|---|---|---|
| `ALPHA_SILENT` | 0.005 | at 0.002 one false finding and ten acts more without a word; at 0.01 six false findings for three acts more; at 0.05 fifteen |
| `MOMENT` | 1.5 s | at 0.5 s eight acts more without a word (what outlasts a failure); nothing above |
| The part for what outlasts a failure | 0.33 | at 0.1 five acts more without a word |
| The part for a path's transfers | 0.2 | at 1.0 four false findings |
| The part for a server and its port | 0.02 | at 0.002 four false findings: servers that are down and not named so |
| `LEAST_DEAD` | 4 | at 6 one false finding |
| `LEAST_FAILED` | 2 | at 3 one act more without a word |
| `AREA` | 0.2 | from 1.0 on one false open |
| `BETA`, `HELD`, `FAST` | 0.02, 0.5, 8 Mbit/s | no act and no finding; only how many questions go without a word (`BETA` at 0.01: 2,133 of 6,084 in place of 1,597) |
| `ALPHA_ACTIVE`, the parts for a server now and then and for servers without UDP, `ONE_SIZE`, `LEAST_SIZE` | as above | **nothing moves them: they stand on their reasons, on simulation and on made-up lines alone** |

- **By simulation** (`tune.py chance`, 1,000 runs a line, made-up lines; made with the rule before its last two changes, neither of which can add a "seen"):

| What fails, whatever it is to and says | Runs with a false finding |
|---|---|
| Tries, in silence: none to 1 % lost | 0.2 to 1.4 % (slow transfers, where rates differ widely by chance) |
| 4 %, 13 %, 41 % lost | 1.0 %, 1.6 %, 2.7 % |
| Connections, by a reset: 2 %, 5 %, 10 % | 1.4 %, 2.3 %, 6.8 % |
| 20 %, 40 % reset | 12.3 %, 15.2 %; the most for one question 2.8 % (`encrypted-dns`) |

- **What the rule says of a name blocked by chance** (the same). In a tenth of its connections: "not seen" in 3 %. In half of them: "seen" in 99.9 % and more. In
  26.3 % over IPv4 alone: "seen" in 8 % in silence and 63 % by a reset, "not seen" in 0.7 %.
- **Outages** (`tune.py outages`, 300 runs a line, the client's own times; the path is down for every try alike): the plan and rule before the review, and now.

| The path is down | Before: runs with a false finding | Now |
|---|---|---|
| once, for 3 s in the first 130 s | 3 % | 0 |
| 5 s | 10 % | 0 |
| 8 s | 10 % | 0 |
| 12 s | 14 % | 0 |
| 20 s | 11 % | 0 |
| 40 s | 18 % | 0 |
| in turns: up 20 s, down 2 s (on average) | 10 % | 0 |
| up 20 s, down 4 s | 19 % | 0 |
| up 10 s, down 4 s | 27 % | 0 |
| up 30 s, down 8 s | 20 % | 0 |
| up 60 s, down 20 s | 19 % | 0 |

None in 300 runs: under 1.3 % (95 %, two-sided).

## 10. The emulator beside Linux: read, and nothing moves

The rule for what the emulator's table may change was written before the table was seen: `SILENCE` and with it `LONGEST_TRY`, `SECOND_ANSWER` and
`TRANSFER_SILENCE` could have been raised, by fixed steps, if honest tries had taken longer over the emulator than 1 s, second answers more than 0.5 s, or a
pause in a transfer more than 4 s. **None did** (Android 12 and 15, emulator 37.3.10): the longest honest short try took 355 ms
by the emulator's own translation and 123 ms by the TAP, every second DNS answer came in time, and no transfer of 300 kB took 0.7 s.

- **Route: the TAP** (`tap`, the guest's own packets): the same as on Linux in every line, over both IP families. By the emulator's translation (`nat`) four of
  132 lines differ (pings and large datagrams over IPv6, "unreachable" turned into silence); it is not used.
- **No kind is "not measured on that route".**
- **The table was made with the plan before this one, and is not made again.** The new arms are of kinds of try that it holds (TLS, HTTP, DNS over TCP, DNS, a
  datagram), towards servers and ports of the same map; what changed is how often, in which part and after what they are tried.

## 11. What is not claimed

- An error in the field. Carriers' proxies and translation, video throttling, radio, a phone that sleeps, other apps' traffic: none of it is here.
- An error on a metered network, over IPv6 for transfers, or for uploads.
- That what is not seen is not there: a block of fewer than one connection in four, of an hour the run did not meet, or of a name nobody tested, stays unseen.
- That a finding names a cause. That a path that is not blocked is not watched.
- That a held-out set written by another agent of the same model is independent in every way: it shares this one's reading of the papers.
- That the repair had a review of its own: whoever reviewed the rule wrote it. Another of its makers read it once more, whole, before this page was made, and found nothing that stopped it.
- One pair of names and six servers stand for all names and servers.
