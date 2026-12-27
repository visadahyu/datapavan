# SPDX-License-Identifier: Apache-2.0
"""Two ways to say of an upload that it is one of small packets, beside R1's (rules.py): "even" and "kept up". Research only.

- **P**, R1 with the words that the product has today: at least 10 packets a second, 3 in 4 of at most 300 bytes, evenly: their number a
  second has a deviation under a quarter of its mean.
- **K, kept up:** at least so many packets a second on average, at least 2 packets in so many of every 10 seconds, 3 in 4 of at most so many
  bytes, no fewer bytes a packet than so many on average, and no more bits a second than so many. It asks for no evenness, since
  speech with its silences left out has none.
- **L**, the loosest corner of the grid that K's numbers came from: what stays of the idea when every bound is as wide as anybody proposed.

K's numbers are a convention and no result: each test of it only takes windows away, so no share of senders found can argue for one, and only a
cost that somebody sets could. They come from what senders' own code and published measurements say: packets of 120 ms are 8.3 a second and about 5
with silences left out; Opus in a silence sends 2 or 3 a second; 638 bytes is the largest voice packet found; a download's acknowledgements are
of 35 to 47 bytes.

A window is read as R1's is: whole seconds of the wall clock, packets with payload, whole numbers.
"""
from dataclasses import dataclass

import rules
from counters import PAYLOAD, Run


@dataclass(frozen=True)
class KeptUp:
    """K's constants; None where there is no such bound."""

    window_s: int = 30
    min_per_s: int = 5
    in_ten_s: int = 8  # of every ten seconds of the window, those with at least 2 packets
    small_max: int = 700
    small_share_pm: int = 750
    least_mean: int | None = 50  # bytes of payload a packet
    most_kbit: int | None = 128
    hold_s: int = 0
    counting: str = PAYLOAD

    SOURCE = dict.fromkeys(("window_s", "min_per_s", "in_ten_s", "small_max", "small_share_pm", "least_mean", "most_kbit", "hold_s", "counting"), "convention")
    LEAST = 2

    def __post_init__(self):
        rules.R1(window_s=self.window_s, small_max=self.small_max, small_share_pm=self.small_share_pm, min_per_s=self.min_per_s, hold_s=self.hold_s)
        if not 0 <= self.in_ten_s <= 10 or any(v is not None and v < 1 for v in (self.least_mean, self.most_kbit)):
            raise ValueError("a bound out of its range")

    def holds(self, window):
        """Whether the rule holds over `window`, one counters.Second for each of its seconds."""
        n, packets, sent = len(window), sum(s.up for s in window), sum(s.up_bytes for s in window)
        return (
            packets >= self.min_per_s * n
            and 10 * sum(1 for s in window if s.up >= self.LEAST) >= self.in_ten_s * n
            and sum(s.small for s in window) * 1000 >= self.small_share_pm * packets
            and (self.least_mean is None or sent >= self.least_mean * packets)
            and (self.most_kbit is None or sent * 8 <= self.most_kbit * 1000 * n)
        )

    # The same windows, runs and statements as R1's: both only say of a window whether they hold.
    said = rules.R1.said


P = rules.R1(small_max=300, small_share_pm=750, spread=rules.DEVIATION, spread_pm=250, min_per_s=10)
K = KeptUp()
L = KeptUp(min_per_s=3, in_ten_s=7, least_mean=None, most_kbit=None)


@dataclass(frozen=True)
class Engine(KeptUp):
    """The product's own rule (core/net/src/engine/sending.rs; ADR 0061, decision 3), written here a second time from the ADR and not
    from that file: K with 57 bytes a packet, half way between a game's and the quietest half minute of the one real call counted;
    windows that touch are one statement; and no window with a second of so many packets that the engine's mark counts no more. P, K
    and L above are the study's and stay as they were registered. sending_cases.py holds the two to each other."""

    least_mean: int | None = 57
    hold_s: int = 29  # rules.spans: a window that begins where the last one that held ends, or sooner, goes on with it
    full: int = 4095

    SOURCE = {**KeptUp.SOURCE, "full": "convention"}

    def holds(self, window):
        return all(s.up < self.full for s in window) and super().holds(window)


E = Engine()


@dataclass(frozen=True)
class Told:
    """What the product tells of a statement: from its first second with a packet to its last, `last`; and in how many of them the app
    was in the background, and its notification could show, a quiet second being of the state on both sides of it or of none."""

    last: int
    seconds: int
    packets: int
    bytes: int
    background: int
    notification: int


def told(seconds, states, until, rule=E):
    """The product's statements about an app of these `seconds`, a counters.Second by its number, and `states`, "b" in the
    background and "n" with its notification, once every second before `until` was counted, in the order of time."""
    run, out = Run({0: seconds}, min(seconds) - rule.window_s, until - 1), []
    for statement in rules.statements(run, rule):
        sent = [s for s in range(statement.first, statement.end) if s in seconds and seconds[s].up]
        span = range(sent[0], sent[-1] + 1)
        # Each second's state: its own, or where nothing was sent that of the ones before and after it, if they are alike.
        before = {s: states.get(max(x for x in sent if x <= s)) for s in span}
        after = {s: states.get(min(x for x in sent if x >= s)) for s in span}
        stood = [before[s] if before[s] == after[s] else None for s in span]
        held = [seconds[s] for s in span if s in seconds]
        out.append(Told(sent[-1], len(span), sum(s.up for s in held), sum(s.up_bytes for s in held), stood.count("b"), stood.count("n")))
    return out
