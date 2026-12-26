# SPDX-License-Identifier: Apache-2.0
"""How long the emulator's Wi-Fi stood still while a request ran (scripts/verify-proxies.sh, the row beneath the VPN).

After Wi-Fi goes off and on, Android looks for other networks for some four seconds, and while the emulator's radio
listens on the other channels nothing passes: a connection that begins then loses its first packet, whose next tries
come after one second and then two, past the 3 s that the engine gives the network's proxy (docs/ci-flakes.md, runs
51734694165 and 51799159416). So the check sends an echo request every 200 ms over Wi-Fi itself, beneath the VPN,
while its request runs, and asks here for the longest time without an answer. A request that failed while Wi-Fi carried
everything is the engine's failure; one that failed while Wi-Fi stood still says nothing, and is made again.

    way.py FILE END     FILE: a line "begin <seconds since 1970>", then what `ping -D` wrote, on the device's clock;
                        END: the device's clock when the request had ended.

Prints "<answers> <longest time without one, in ms>". The time before the first answer and after the last one counts
too. With no answer at all it prints "0 -": then the watch itself did not work, and nothing is known of Wi-Fi.
"""
import re
import sys

ANSWER = re.compile(r"^\[(\d+\.\d+)\] \d+ bytes from ")
BEGIN = re.compile(r"^begin (\d+\.\d+)$")


def longest(text, end):
    """The answers up to `end`, and the longest time without one in milliseconds, or None with no answer."""
    begin, answers = None, []
    for line in text.replace("\r", "").splitlines():
        if (found := BEGIN.match(line)) and begin is None:
            begin = float(found.group(1))
        elif found := ANSWER.match(line):
            answers.append(float(found.group(1)))
    answers = sorted(a for a in answers if a <= end and (begin is None or a >= begin))
    if begin is None or not answers:
        return 0, None
    points = [begin, *answers, end]
    return len(answers), round(max(b - a for a, b in zip(points, points[1:])) * 1000)


def said(text, end):
    answers, gap = longest(text, end)
    return f"{answers} {'-' if gap is None else gap}"


def self_test():
    def ping(*times, begin=100.0):
        head = f"begin {begin:.3f}\r\nPING 10.0.2.2 (10.0.2.2) from 10.0.2.16 wlan0: 56(84) bytes of data.\r\n"
        return head + "".join(
            f"[{t:.6f}] 64 bytes from 10.0.2.2: icmp_seq={i + 1} ttl=255 time=0.41 ms\r\n" for i, t in enumerate(times))

    steady = [100.05 + 0.2 * i for i in range(20)]
    cases = [
        ("Wi-Fi carried everything", ping(*steady), 104.0, "20 200"),
        ("it stood still in the middle", ping(100.05, 100.25, 103.75, 103.95), 104.0, "4 3500"),
        ("it stood still from the start", ping(102.6, 102.8), 103.0, "2 2600"),
        ("it stood still at the end", ping(100.05, 100.25), 103.25, "2 3000"),
        ("answers that came in one burst are one end of a gap", ping(100.05, 102.0, 102.001, 102.002), 102.1, "4 1950"),
        ("an answer after the request's end does not count", ping(100.05, 100.25, 109.0), 100.45, "2 200"),
        ("no answer: nothing is known", ping(), 103.0, "0 -"),
        ("ping refused", "begin 100.000\r\nping: Warning: source address might be selected on device other than wlan0.\r\n", 103.0, "0 -"),
        ("no beginning", ping(*steady).split("\r\n", 1)[1], 104.0, "0 -"),
        ("an unreachable host is no answer", "begin 100.0\n[100.5] From 10.0.2.16 icmp_seq=1 Destination Host Unreachable\n", 101.0, "0 -"),
        ("an empty file", "", 1.0, "0 -"),
    ]
    wrong = [f"{name}: {said(text, end)}, not {want}" for name, text, end, want in cases if said(text, end) != want]
    if wrong:
        sys.exit("way.py --self-test FAILED:\n  " + "\n  ".join(wrong))
    print(f"way.py: self-test passed ({len(cases)} cases)")


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    elif len(sys.argv) == 3:
        with open(sys.argv[1], encoding="utf-8", errors="replace") as f:
            print(said(f.read(), float(sys.argv[2])))
    else:
        sys.exit(__doc__)
