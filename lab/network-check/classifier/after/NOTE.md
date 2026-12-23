# Between the registration and the opening (2026-12-23, 06:54 UTC)

The network check's rule, its runs and the way they are counted were registered on 2026-12-23 at 03:34 UTC (`../REGISTRATION.md`, commit c81261ff). The test set is
opened the same day at 19:30 UTC. This page and the two programs beside it were written between the two. Nobody who wrote them had seen the test set or a run of it.

**The registered count stands, whatever these programs show.** No registered file was changed. What is here is after the fact; that it was fixed before the opening is all it has over a
later repair.

## What was found, by reading the registration against the code and by made-up truths

1. **Two acts can be counted as one.** An author's word may stand for several of the rule's kinds, any of which is a right answer: a server refused over TCP is `address`, `port` or `encrypted-dns`. If the
   network has another act whose word stands for one of these alone, such as a port refused, `truth.py` drops the wider act. Nothing then asks whether it was named, and if the rule names it as `address`, that
   counts as a false finding. The error goes both ways: a miss is not seen, and a right finding is counted as wrong. Only networks with more than one act can be touched. The code says that two words for one kind are one act; the
   registration does not say what becomes of the wider one.
2. **One finding can answer several acts.** The registered count takes "a port" as the answer to a refused port and to a refused server at once.
3. **An act that no client could notice, alone in its network,** is told in a sentence, and `truth.py` cannot read its kinds. A finding of that act is then a false one, though section 8 of the registration says that
   to name it is not wrong.
4. **"Not seen" has a fourth exception,** besides the three in section 2: `cut-everywhere` is "not seen" once a cut by name or by path was found.
5. **More findings rest on no test of chance** than the DNS questions that section 2 names: also `dns-intercepted`, `http-any-host` and `cut-everywhere`.
6. **"Could not tell"** is the mean of a network's two runs, where all else takes the worse one. Prediction 7 holds the emulator's one run against the worse of two, which makes it harder to meet.
7. **The networks under confounders** are, by their author's description, networks of the first two families behind a bad line. They are not a separate sample.
8. **Predictions 4 and 6** compare two shares with no margin. That they hold says little.
9. **The two routes run at the same time** on separate processors of one computer. The registration does not say so.
10. **The client's binaries** were not in the registration, only their source. Their SHA-256:
    - Linux: `70ae7472dfb17d1526df3b692b6a68c556ee0c07a77df8eccf262e486767ebbf`
    - Android (x86_64): `92e2a99414dc332cb5f7e70863414804dffcf21adfa33ed8e1b2c8366f878d9e`

Points 4 to 10 change no count and are only said here.

## The two programs

**`both-acts.py`: do points 1 to 3 matter to the result?** It counts the same runs again, with every act kept and that sentence's kinds set aside, and prints three columns beside the registered one: one finding may answer
several acts; one finding answers one act, shared out as is best for the rule; and as is worst. It names every network that is counted otherwise, with the reason. If the columns agree, the points did not matter. If they do not, the
result is to be read with the whole range. It does not tell which column is the true one, and it gives no new error of the rule.

**`baselines.py`: what do the many tries and the word "could not tell" buy?** It asks five simpler rules the same 26 questions on the same saved lines, and counts them as the rule is counted: "not seen" to everything;
"could not tell" to everything; any failed try is a finding; one try and one control; a majority. None needs a new run, and none was chosen by a result. Their one number, a transfer slower by 20 %, is that of Glasnost (Dischinger et al., NSDI 2010,
5.2). They are our own plain rules. They say nothing of any other project's probe, and they had the advantage of this plan's controls and order.

Both were tried on made-up truths and runs (`test_after.py`), and on the development set's runs only to see that they work.

```sh
python3 -I both-acts.py ../heldout-words.json TRUTH.jsonl LIST.jsonl RUNS      # the author's truth, and the list of one route
python3 -I baselines.py TURNED.jsonl RUNS                                      # the truth as ../truth.py wrote it
python3 -I test_after.py
```
