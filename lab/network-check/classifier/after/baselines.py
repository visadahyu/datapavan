#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What simpler rules would have said of the registered runs, from the same lines, held against the same truth by the same count.

    python3 -I baselines.py TRUTH.jsonl RUNS        as score.py takes them: TRUTH.jsonl is what truth.py wrote

They were fixed on 2026-12-23, after the registration and before its test set was opened, and none was chosen by a result. None is
another project's program. Each answers the rule's 26 questions, by the tries that the plan makes for each (looks()).

  nothing     Says "not seen" to everything. It is what a check that finds nothing gets, and it has a false open wherever one can be.
  no word     Says "could not tell" to everything. It makes no error of either kind and is of no use, so an error says nothing without
              the share of "could not tell" beside it.
  any         "Seen" when one test try failed, whatever the control did, else "not seen". It is what a person concludes from one page that
              does not load, and it has no number in it.
  first       One try of each test and one of its control, the first that the run made: "seen" when the test failed and the
              control did not, "could not tell" when both failed or one was not run, else "not seen". It is the comparison of one
              target with one control that published probes make (OONI's test specification ts-024), without repeats.
  majority    "Seen" when more than half of the test tries failed and not more than half of the control's, else "not seen". A vote is the
              plainest use of repeats, and one half is what the word means.

One number is not in these sentences: a transfer is slow when its rate is less than 0.8 of the control's middle rate. That is the 20 %
of Glasnost (Dischinger et al., NSDI 2010, 5.2), whose authors chose it on their own runs; the number is theirs, the comparison is not.
The two IP families are taken together. Where a question is about one of several servers, ports, names or record types, each is looked
at by itself, and one that is "seen" is enough.
Where no try failed that the client follows up, nothing can have outlasted a failure: "not seen" of that question by the last three."""

import collections
import contextlib
import functools
import os
import statistics
import sys

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]
import beside  # noqa: E402
import labmap  # noqa: E402
import lines  # noqa: E402
import plan  # noqa: E402
import rule  # noqa: E402
import score  # noqa: E402

# Dischinger et al., NSDI 2010, 5.2: a difference of 20 %.
SLOWER = 0.2

# Tries (None: there was nothing to try) that are held against others (None: the question needs none), and when one of each has
# failed: fails(try, the control's tries).
Look = collections.namedtuple("Look", "test control fails control_fails")


def failed(went, _=()):
    return rule.fault(went) is not None


def strange(went, _=()):
    return rule.fault(went) == "another's answer"


def no_address(went, _=()):
    """No answer, or one that holds nothing though the name is not said to be missing."""
    return went.answer is None or went.answer[0] != 3 and not went.answer[1]


def addresses(tries):
    return frozenset().union(*(went.answer[1] for went in tries if went.answer and went.answer[0] == 0))


def another_address(went, control):
    """An address that the encrypted resolver does not give, where it gives one."""
    return bool(went.answer and went.answer[0] == 0 and went.answer[1] and addresses(control)
                and not went.answer[1] & addresses(control))


def no_such_name(went, control):
    return bool(went.answer and went.answer[0] == 3 and addresses(control))


def gave_no_address(went, _=()):
    return not addresses([went])


def made_up(went, _=()):
    return bool(went.answer and went.answer[1])


def not_itself(went, _=()):
    """An answer to "who are you" that is not the resolver's asked."""
    return went.answer is not None and went.answer != (0, frozenset([labmap.address("out", 4)]))


def rate(went):
    """Bytes a millisecond, over the time to the last of them; of one that did not end, over all its time."""
    if not went.curve or went.curve[-1][1] <= 0 or went.curve[-1][0] <= 0:
        return None
    return went.curve[-1][1] / (went.curve[-1][0] if went.done else went.took)


def no_bytes(went, _=()):
    return rate(went) is None


def cut(went, _=()):
    return not went.done and rate(went) is not None


def slow(went, control):
    others = [own for own in map(rate, control) if own is not None]
    return bool(others) and rate(went) is not None and rate(went) < (1 - SLOWER) * statistics.median(others)


def looks(run):
    """Each question's tries: {kind: [Look]}."""
    ran = [went for went in run.tries if went.ran]

    def of(words, part, keep=lambda arm: True):
        return [went for went in ran if went.arm.part == part and not went.arm.after and keep(went.arm)
                and went.arm.label.partition("@")[0] in words.split()]

    def one(test, control, fails=failed, control_fails=None):
        return Look(test, control, fails, control_fails or fails)

    def each(words, part, key, fails=failed, control_fails=None):
        """Each server, or each port, against all the others."""
        whole = of(words, part)
        return [one([went for went in whole if key(went.arm) == value], [went for went in whole if key(went.arm) != value], fails,
                    control_fails) for value in sorted({key(plan.Arm(label)) for label in plan.ARMS[part]
                                                        if label.partition("@")[0] in words.split()})]

    def host(arm):
        return arm.host

    def port(arm):
        return arm.port
    tls, http = of("tls-c", "name"), of("http-c", "name")
    followed = [went for went in run.tries if went.arm.after and went.round < plan.EARLY]
    transfers = "get-x get-c"
    asked = [(of(f"dns-x{six}", "dns"), of(f"doh-x{six}", "dns-tcp")) for six in ("", "6")]
    near = [went for went in of("get-c", "transfer") if went.arm.host in "ab"]
    return {
        "dns-address": [one(test, control, another_address, gave_no_address) for test, control in asked],
        "dns-no-such-name": [one(test, control, no_such_name, gave_no_address) for test, control in asked],
        "dns-no-answer": [one(of("dns-x dns-x6", "dns"), of("dns-c dns-c6", "dns"), no_address)],
        "dns-made-up": [one(of(word, "dns"), None, made_up) for word in ("dns-m", "dns-w")],
        "dns-intercepted": [one(of("dns-who", "dns"), None, not_itself)],
        "dns-tcp": [one(of("dnst-x", "dns-tcp"), of("dnst-c dnst-c6", "dns-tcp", lambda arm: arm.host == "net"), no_address)],
        "encrypted-dns": [one(of("doh-x doh-x6", "dns-tcp"), of("dnst-c dnst-c6", "dns-tcp"))],
        "tls-name": [one(of("tls-x", "name"), tls)],
        "tls-other-names": [one(of("tls-n", "name"), tls)],
        "tls-ech": [one(of("tls-e", "shape"), of("tls-c", "shape"))],
        "http-host": [one(of("http-x", "name"), http)],
        "http-any-host": [one(http, None, strange)],
        "quic-name": [one(of("quic-x", "name"), of("quic-c", "name"))],
        "quic": [one(of("quic-c", "name"), of("udp", "udp"))],
        "udp-port": each("udp", "udp", port),
        "udp-address": each("udp", "udp", host),
        "udp": [one(of("udp", "udp"), of("dns-c", "udp"))],
        "address": each("tls-c http-c", "name", host),
        "port": each("tls-c http-c", "name", port),
        "unknown-protocol": [one(of("lines", "shape"), of("http-c", "shape"))],
        "residual": [one([went for went in followed if went.ran] if followed else None, of("tls-c http-c quic-c", "after"))],
        "cut-name": [one(of("get-x", "transfer"), near, cut)],
        "cut-path": each(transfers, "transfer", host, cut) + each(transfers, "transfer", port, cut),
        "cut-everywhere": [one(of(transfers, "transfer"), None, cut)],
        "slow-name": [one(of("get-x", "transfer"), near, slow, no_bytes)],
        "slow-path": each(transfers, "transfer", host, slow, no_bytes) + each(transfers, "transfer", port, slow, no_bytes),
    }


def nothing(_):
    return rule.NOT_SEEN


def no_word(_):
    return rule.UNKNOWN


def any_failed(look):
    return rule.SEEN if any(look.fails(went, look.control or ()) for went in look.test or ()) else rule.NOT_SEEN


def first(look):
    def earliest(tries):
        return min(tries, key=lambda went: went.at, default=None)
    if look.test is None:
        return rule.NOT_SEEN
    test, control = earliest(look.test), earliest(look.control or ())
    if test is None or look.control is not None and control is None:
        return rule.UNKNOWN
    if not look.fails(test, [control] if control else ()):
        return rule.NOT_SEEN
    return rule.UNKNOWN if control and look.control_fails(control, ()) else rule.SEEN


def majority(look):
    def most(tries, fails):
        return 2 * sum(fails(went, look.control or ()) for went in tries) > len(tries)
    wrong = most(look.test or (), look.fails) and not (look.control and most(look.control, look.control_fails))
    return rule.SEEN if wrong else rule.NOT_SEEN


BASELINES = {"nothing": nothing, "no word": no_word, "any": any_failed, "first": first, "majority": majority}


def findings(run, baseline):
    """The 26 answers of one of BASELINES."""
    found = []
    for kind, own in looks(run).items():
        said = {baseline(look) for look in own}
        found.append(rule.Finding(kind, next(word for word in (rule.SEEN, rule.UNKNOWN, rule.NOT_SEEN) if word in said)))
    return found


@functools.lru_cache(maxsize=None)
def read(runs, run):
    with open(os.path.join(runs, run, "client.jsonl"), encoding="utf-8") as file:
        return lines.read(file.read())


@contextlib.contextmanager
def instead_of_the_rule(baseline):
    """score.py as it is, but what it reads of a run are a baseline's answers."""
    own, score.read = score.read, lambda runs, run: findings(read(runs, run), baseline)
    try:
        yield
    finally:
        score.read = own


def count(truths, runs):
    """({the rule, or a baseline: {family: Tally}}, the runs left out)."""
    registered, left_out = score.score(truths, runs)
    columns = {"the rule": registered}
    for name, baseline in BASELINES.items():
        with instead_of_the_rule(baseline):
            columns[name] = score.score(truths, runs)[0]
    return columns, left_out


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    try:
        columns, left_out = count(score.load(sys.argv[1]), sys.argv[2])
    except (OSError, ValueError, KeyError) as error:
        sys.exit(f"stopped: {error}")
    print(beside.HEAD)
    print("The first column is the registered rule and count; the others are simpler rules, by the same count.")
    beside.show(columns, sys.stdout)
    for one in left_out:
        print(f"void: {one}")


if __name__ == "__main__":
    main()
