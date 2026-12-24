# The network check's rule on a real phone: the registration of a third route (2026-12-23)

`REGISTRATION.md` (commit c81261ff84e1fffc85d95d8f3c61dc05b9d2b86a) fixed the rule, the held-out networks, two routes (Linux, an Android emulator) and the analysis, and left the lab's phone out. This page adds
that route: which networks, how many runs, what makes a run void there, what is reported and what is foreseen. **It is registered as it stands at the commit with which it was first made public;** the commits before that one are drafts. What it does not name stands as `REGISTRATION.md` has it.

**When it was written, and what that is worth.** Written and committed before the held-out set was opened (planned for 2026-12-23, 19:30 UTC); its author had seen none of it. **The phone's runs come after the
opening,** and most likely after the other two routes are scored. So:

- What this page fixes cannot have been fitted to a result. That others can check this rests on the time at which the commit was made public, not on the date it carries. If it was made public only after the opening,
  the report says so, and this page is then a plan and not a registration made before the opening.
- Whoever runs the phone may know by then how the rule does on these networks. The program picks nothing by it: networks, seeds and order follow from a hash, a void run from the list of section 4.
- The phone's figures are no second, independent error of the rule. They say what the route does to its words.
- Between now and the runs the route's own program is finished and tried (section 3). The rule, its constants, the table of words and the analysis are not touched, whatever the other routes show.

**If the closed Wi-Fi cannot be made, or the trial of section 3 does not pass, the route is reported as not run, with the reason.** No other phone, network or way takes its place under this page.

## 1. The question

On a real maker's Android and over a real Wi-Fi radio, does the registered rule say the same of a network as on Linux and on the emulator, and where not, which words change?

## 2. The networks and the runs

- **The same 60 networks as the emulator's:** the first 12 of each family by SHA-256 of `<text>:<name>`, where the text is the full hash of the first registration's commit, above. `heldout.py`'s own function draws them. Nobody can choose, and nothing new is drawn.
- **Why not 60 others.** A word that differs on the phone can come from Android or from the radio and this maker's system. Only where the emulator ran the same network can the two be told apart. Other networks would not make the
  rule's error better known: all 202 are run on Linux, and all are open by then.
- **One run each, 60 in all,** one at a time, as on the emulator. A run's seed is the first 7 hexadecimal digits of SHA-256 of `<text>:<name>:phone:1`; the runs stand in the order of those hashes. So the order of the tries is another than on
  the other routes, and a stop leaves a fair part of each family.
- The plan, its parts and the box's policies are those of the other routes, from the list that `heldout.py` wrote for them.

## 3. The route

- **The phone:** one Samsung Galaxy A40 with Android 11, a lab phone. The client is the registered one, built for its processor from the same source
  (SHA-256 `bdbd6a148bb0c7f6a3c2911738895eb5fa35d2bdc604aa2b9d94a29d6c6c7b6f`), started over USB from `adb shell`. It is not installed, and runs as the shell's user, as on the emulator.
- **The network:** a Wi-Fi with a password that only this phone joins, made by a radio of the lab's computer (`air.sh`). It leads to the lab's access router and nowhere else. The phone gets its address by DHCP and by router
  advertisement. Its own packets cross the access router, the box and the witnesses, as the emulator's do.
- **One channel for all 60:** 36 if the radio's rules allow it to begin there, else 11, settled in the trial and reported.
- **The phone's state, the same for every run:** flight mode with Wi-Fi switched on by itself (if the phone does not let the program switch Wi-Fi in that mode: no flight mode, mobile data off; which it was is reported); no VPN; on USB power, the screen on, battery
  saver off; Android's test for a way to the internet off (`captive_portal_mode 0`), as on the emulator, since this network has none; the Wi-Fi address that Android makes up, Private DNS and all else as they were. The client asks its resolvers by address, so Private DNS does not touch
  it. What was changed is put back.
- **Each network is joined anew:** Wi-Fi goes off, the lab comes up with the network, Wi-Fi goes on. So no address, route or packet size learnt in one network is carried into the next. What the kernel keeps of a server's round trip may be; only root could clear it.
- **The trial, before anything is counted:** the development networks `pass` and `combined`, by the whole route. It passes when neither is void. Only the route's own program may change after it, and then it is made again. What the rule says there is reported and changes nothing. How the phone's honest tries compare
  with the limits of `REGISTRATION.md`, section 10 (1 s, 0.5 s, 4 s), is reported, and changes nothing either.
- **After the first counted run** the route's program changes only for a fault that stops it. The change is named, and the runs made before it stay.

## 4. Void

All of `REGISTRATION.md`, section 6, holds: three times in all with the same seed, each kept; a network still void after that is in no share; no early stop for a result; nothing scored before all runs are done. On the phone a run is void besides when

- the proof of the way fails: before the plan, a datagram of each IP family must reach the access router from an address of the phone's on the lab's link; or one family did not come;
- before or after the run, an interface of the phone other than its loopback and its Wi-Fi has an address that is not link-local (a link-local one, as Android's own `dummy0` has on many builds, leads nowhere), or a VPN is up;
- the phone left the Wi-Fi during the run, or an address it had on it at the start was gone at the end (Android may add a temporary IPv6 address meanwhile);
- a try that got an answer over TCP or UDP is not among what the client-side witness saw. The witness stands before the access router, so before anything the lab does to a packet;
- a frame was lost between the radio and the lab inside the computer during the run (the counters of the TAP device and of `airlink.py`, before and after);
- the screen was off at the end, the phone was gone from USB, or its clock was more than 5 s behind the computer's at the start (the lab's certificate would not be valid yet).

**A loss on the air does not make a run void.** It is what this route is for. How many tries left no trace at the client-side witness is reported for every run.

If more than 3 of the 60 networks are void, the route's result is not read until the reason is known. If the runs stop for good before the sixtieth, what was done is reported as so many networks of 60 in the list's order, and a prediction with fewer
than nine tenths of its networks is not judged.

## 5. What is reported

- By `score.py`, as registered, each family by itself: the same matrix, shares and intervals as for the emulator. **The families are small:** with none wrong of 12 the true share is under 26.5 % (95 %, Clopper and Pearson), with 1 wrong under 38.5 %. No
  claim about the rule's error rests on them.
- By the registered comparison (`predict.py`, its functions `words` and `beside`), kind by kind: the phone beside Linux's worse run, and beside the emulator's run. For each word that differs: whether the emulator had it too (Android's), or only the phone (the radio's or
  this maker's).
- Every void run with its reason, the tries lost on the air, the channel, the signal's strength at each run's start and end, the client's SHA-256, and everything that was run, also the trial.

## 6. Predictions

What they rest on: the development set alone (`REGISTRATION.md`, section 9), read again for this page. It has 109 pairs of a network alone and the same beside a confounder (delay, loss, a slow link or a splitting proxy), and 21 confounders alone that were run twice. **In none of these 130 pairs did a
question go from "seen" to "not seen" or back.** What changed was to or from "could not tell", and with 3 % loss or more nearly always the question whether the resolver leaves the tested name without an answer (12 of 14 networks beside `radio`): it rests on 64 datagrams that nobody sends again.

1. **No kind has another word on the phone than on Linux in more than 10 of the 60 networks** (Linux's word is the worse of its two runs, as in the first registration; the emulator's bound there is 6). The most likely kind is `dns-no-answer`. (Wi-Fi sends a lost
   frame again by itself. If 1 datagram in 1,000 is lost all the same, one of the 64 is missing in 6 % of runs, and more than 10 come once in 950 times; at 2 in 1,000 in 12 % of runs, and more than 10 once in 10; at 3 in 1,000 every second time. So a failure says that the radio
   loses more than about 2 in 1,000.)
2. **A question goes from "seen" on Linux to "not seen" on the phone, or back, in at most 2 of the 60 networks.** (None of 130 pairs: the share is under 2.8 %. At 1 % three or more would come once in 45 times. Networks that block by chance are where it could.)
3. **Confounders alone: a false finding in at most 1 of 12 networks.** (At the 3 % of the first registration, which is for two runs, two or more would come once in 20 times.)
4. **"Could not tell" is a larger share of the questions on the phone than on the emulator, over the networks that both have.** (Beside `radio` it was 25 % of the questions, and 14 % for the same modes alone.) If it is not, the radio at this distance adds nothing that the rule notices.
5. **At most 3 of the 60 networks are void.** Nothing measured stands behind this one: nobody has run the route.

## 7. What this route adds, and what it does not

**Adds:** a Wi-Fi radio with its own repeats, delays and power saving; one real maker's Android with its own network system, on its own processor; other programs of the phone asking for the internet meanwhile, through the same box.

**Does not add:** mobile data, an operator's network, its proxies and its translation; a home's or a café's Wi-Fi with others on it, distance or walls (phone and computer stand in one room); another phone, maker or Android version; the app's own way (its sockets bound to a network, beside a VPN), since the client
runs from the shell; a sleeping phone, since the screen is on; how Android treats a network without internet, since its test is off. "A real phone" in any text about this route means this one phone on this one Wi-Fi.
