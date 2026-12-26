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
from counters import PAYLOAD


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
