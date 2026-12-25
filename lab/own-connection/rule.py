#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""BH7's rule: when an app is said to have kept a connection of its own open while it was not on the screen, for how long, with
what rhythm and how many bytes (docs/spikes/2026-12-bh7-own-connection.md, "The rule as corrected after its audit").

The product's rule is core/net/src/engine/standing.rs. This is the same rule written a second time, for the lab's check
(check.py), which reads it from the engine's trace and holds the product's own statements against it. Both answer the same
fixture, statement for statement (core/net/testdata/standing-cases.txt; `cases.py` writes it, with what each named case must say
set down by hand, and `cargo test` and `cases.py --check` read it).

One [Place] is one app and one destination. It is fed in the order of time, every time in whole seconds since the phone started:
[Place.opened] a connection, [Place.second] a second in which one had bytes or packets, [Place.closed] its end, [Place.used] a
time in which the app was on the screen (ADR 0046's "in use", its grace included) or in which its state was not known,
[Place.noted] a time in which its notification could show. [Place.read] is the statement at a moment, or None.
"""
import collections

GAP = 5  # Seconds: bytes less than this apart are one exchange.
OPENING = 10  # Seconds after a connection's opening in which nothing is a sign of life.
EXCHANGES = 3  # Signs of life a connection needs.
SMALL = 2_048  # Bytes, both ways together, that more than half of a connection's signs of life have at most.
BUSY = 10  # Percent of a connection's time that its signs of life fill at most.
KEPT = 600  # Seconds a stretch lasts at least.
TIMES = 4  # How often a gap must have come to be a rhythm, over a stretch from its beginning;
CHOSEN = 8  # and over the newest part of one, where the rule itself chose where it begins: chance has more tries there.
MOST = 50  # Percent of the gaps between the beats that it is at least.
FILLS = 70  # Percent of the time between the beats that it fills at least;
FEW = 90  # the same while it came fewer than CHOSEN times: few gaps are alike by chance more often than many.
SAME = 10  # Percent of the rhythm's gap that another may be from it; at least a second.
SILENCE = 250  # Percent of the rhythm's gap: a longer silence ends a stretch.
QUIET = 600  # Seconds of silence that end a stretch with no rhythm.
BEGUN = 2  # Exchanges the server must have begun in a stretch with no rhythm.
ACK = 40  # The least a TCP acknowledgement takes in the tunnel.
FULL = 256  # Signs of life a place keeps: half of them last ten minutes at the fastest beat. The older half of a full list is folded.

APP, SERVER, ANSWER = "app", "server", "answer"

Sign = collections.namedtuple("Sign", "at end line up down first shown sent received")
# `shown`: up to when the app's notification could show, as it ended.
# `sent` and `received`: what all the place's connections had carried, the app out of use, when the sign of life ended.
Statement = collections.namedtuple("Statement", "begun until seconds lines signs rhythm by server sent received noted answered near total")
# `lines`: the connections; `rhythm`: in seconds, None for none; `by`: whose beat it is; `server`: how many signs of life the
# server began and the app answered; `sent`, `received`: the bytes of the stretch, all the place's connections together; `noted`:
# whether the app's notification could show at any time of it; `answered`: whether the app sent anything in a sign of it;
# `near`, `total`: the seconds that the rhythm's gaps fill, of those between the beats.


class Line:
    """One connection."""

    def __init__(self, opened, begun, base):
        self.opened, self.begun, self.base = opened, begun, base  # Since when it counts, and what the place had carried then.
        self.start = None  # The exchange that runs: its first and last second, its bytes each way, and who began it.
        self.last = self.up = self.down = 0
        self.first, self.acked, self.spent, self.carried = APP, False, False, base
        self.owed = self.unasked = False  # Whether the app waits for an answer; whether the server began the exchange.
        self.ended = False
        self.before = None  # The end of its last sign of life that a fold took from the list.
        self.restart()

    def restart(self):
        """Its signs of life counted anew: all of them, the small ones, the seconds they fill, and the first's and the last's time."""
        self.count = self.small = self.busy = self.since = self.until = 0
        self.told = None  # What the place had carried at the end of the last of them.

    def kept(self):
        """Whether its signs of life are three or more, small ones, and quiet between them."""
        return self.count >= EXCHANGES and 2 * self.small > self.count and 100 * self.busy <= BUSY * max(self.until - self.since, OPENING)


def near(gap, rhythm):
    return 100 * abs(gap - rhythm) <= max(100, SAME * rhythm)


def longest(rhythm):
    """The longest silence, in hundredths of a second, that a stretch goes on over."""
    return SILENCE * rhythm if rhythm else 100 * QUIET


def latest(sign):
    """What tells the sign of life that ends last; of two that end together, on two connections, the one after which more was carried."""
    return sign.end, sign.sent, sign.received


def median(values):
    ordered = sorted(values)
    return ordered[len(ordered) // 2]


class Place:
    def __init__(self, kept=KEPT, full=FULL):
        self.kept, self.full = kept, full
        self.lines, self.signs = {}, []
        self.head = None  # What the signs folded away came to, where they had a rhythm or were one connection's.
        self.before = None  # The last stretch that ended.
        self.sent = self.received = 0
        self.floor = 0  # Nothing before this counts: the app was in use, or its state was not known.
        self.shown = 0  # Up to when the app's notification could show.
        self.goes = None  # The longest silence, in hundredths of a second, that the signs listed go on over, once it was asked.

    # --- What happens ---------------------------------------------------------------------------------------------------

    def opened(self, line, at):
        self.lines[line] = Line(at, max(at, self.floor), (self.sent, self.received))

    def closed(self, line, at):
        """The connection's first side closed: the exchange that ends with it is no sign of life."""
        one = self.lines.get(line)
        if one is None or one.ended:
            return
        if at - one.last >= GAP:
            self.over(at)
        one.start, one.ended = None, True
        self.forget_ended()

    def used(self, begun, until):
        """The app was in use, or its state not known, from `begun` to `until`: each stretch ends."""
        self.finish_all(lambda one: one.start < begun)
        self.end(until)

    def noted(self, begun, until):
        """The app's notification could show from `begun` to `until`."""
        self.over(begun)
        self.shown = max(self.shown, until)

    def second(self, line, at, up, down, first, last, acked, noted):
        """A second of a connection: the app's bytes each way, who sent the first and the last of them, whether packets of the
        app's went out in it beyond its bytes, and whether the app's notification could show."""
        if noted and self.shown <= at:
            self.noted(at, at + 1)
        one = self.lines.get(line)
        if one is None or one.ended:
            return
        if up + down == 0:
            # Packets alone may acknowledge what the server sent just before; they neither lengthen an exchange nor begin one.
            one.acked |= acked and at - one.last < GAP
            return
        if one.start is not None and at - one.last >= GAP:
            self.over(at)
            one.start = None
        if at >= self.floor:
            self.sent, self.received = self.sent + up, self.received + down
        if one.start is None:
            one.unasked = first == SERVER and not one.owed
            one.start, one.up, one.down, one.acked = at, 0, 0, False
            one.first = APP if first == APP else SERVER if one.unasked else ANSWER
            one.spent = at < max(self.floor, one.opened + OPENING)
        one.last, one.up, one.down, one.carried = at, one.up + up, one.down + down, (self.sent, self.received)
        one.acked |= acked
        # What the app sends to a message nobody asked for is its receipt, which waits for nothing.
        one.owed = last == APP and not one.unasked

    def over(self, now):
        """Every exchange that is over by `now` is taken, before what happens then: one on a connection that is silent since, too, or
        the silence before another's would seem longer than it was."""
        self.finish_all(lambda one: now - one.last >= GAP)

    def finish_all(self, which):
        """The exchanges that run and that `which` names are over, in the order in which they began."""
        for _, line in sorted((one.start, line) for line, one in self.lines.items() if one.start is not None and not one.spent and which(one)):
            self.finish(line, self.lines[line])

    # --- The list -------------------------------------------------------------------------------------------------------

    def finish(self, line, one):
        """The exchange that runs is over: a sign of life, if the app or its network stack had a part in it."""
        if one.start is None or one.spent:
            return
        one.spent = True
        if one.up == 0 and not one.acked:
            return
        silence = one.start - self.signs[-1].end if self.signs else 0
        if self.may_end(silence):
            # Asked once after each sign of life listed: only the silence grows then, though large exchanges go on.
            if self.goes is None:
                found = self.look(self.signs)
                self.goes = longest(found.rhythm) if found else float("inf")
            if 100 * silence > self.goes:
                self.end()
        one.count, one.busy, one.until = one.count + 1, one.busy + one.last - one.start, one.last
        one.since, one.told = one.since if one.count > 1 else one.start, one.carried
        if one.up + one.down > SMALL:
            # Counted alone: a large exchange is no beat, and many would push the beats out of the list.
            return
        one.small += 1
        sign = Sign(one.start, one.last, line, one.up, one.down, one.first, self.shown, *one.carried)
        at = len(self.signs)
        while at and self.signs[at - 1].at > sign.at:
            at -= 1
        self.signs.insert(at, sign)
        self.goes = None
        if len(self.signs) >= self.full:
            self.fold()

    def may_end(self, silence):
        """Whether a stretch can have ended in a silence: it is a long one, or the time before it was filled by gaps of a rhythm
        short enough. It spares the look at every sign of life."""
        if silence > QUIET:
            return True
        short = count = total = 0
        for a, b in zip(self.signs[-2::-1], self.signs[:0:-1]):
            gap = b.at - a.at
            total += gap
            if SILENCE * max(0, gap - 1) <= (100 + SAME) * silence:
                short, count = short + gap, count + 1
            if count >= TIMES and 100 * short >= FILLS * total:
                return True
        return False

    def end(self, until=None):
        """The list's stretch ended, if it had one: the app was in use `until` then, and what follows counts from there; or there was
        a silence, and each connection counts from its last sign of life, as long as the next stretch's rhythm allows."""
        self.before = self.look(self.signs) or self.before
        for one in self.lines.values():
            if until is not None:
                one.begun, one.base = max(one.begun, until), (self.sent, self.received)
            elif one.count:
                one.begun, one.base = one.until, one.told
            one.before = None
            one.restart()
        self.floor = max(self.floor, until or 0)
        self.signs, self.head, self.goes = [], None, None
        self.forget_ended()

    def fold(self):
        """The older half of a full list goes, and what it came to is kept."""
        half = len(self.signs) // 2
        found, last = self.look(self.signs[:half], least=0), max(self.signs[:half], key=latest)
        self.head = found and (found, last)
        for s in self.signs[:half]:
            if s.line in self.lines:
                self.lines[s.line].before = s.end
        self.signs, self.goes = self.signs[half:], None
        self.forget_ended()

    def forget_ended(self):
        listed = {s.line for s in self.signs}
        self.lines = {line: one for line, one in self.lines.items() if not one.ended or line in listed}

    # --- The rule -------------------------------------------------------------------------------------------------------

    def read(self, now):
        """The statement at `now`: of the stretch that the newest sign of life ends, or else of the last one before it."""
        self.over(now)
        return self.look(self.signs) or self.before

    def look(self, listed, least=None):
        """What the signs of life `listed` come to: the app's rhythm, else the server's, else one connection's with none; and whether
        the app's notification could show in that time, which every sign up to its end tells, one that it is not of too."""
        least = self.kept if least is None else least
        for by in (APP, SERVER, None):
            signs = self.chosen(listed, by)
            if not signs:
                continue
            found = self.steady(signs, by, least) if by else self.uneven(signs, least)
            if found:
                return found._replace(noted=any(s.shown > found.begun for s in listed if s.at <= found.until))
        return None

    def chosen(self, listed, by):
        """The small signs of life of the connections that are kept. What the server alone said counts for its own rhythm only."""
        return [s for s in listed if self.lines[s.line].kept() and (s.up > 0 or by == SERVER)]

    def since(self, signs, rhythm):
        """For each sign of life, from when its connection was open to it: from the one before on that connection; for its first,
        from when the connection counts, unless that is a silence too long. And which are such firsts."""
        out, last = [], {}
        for s in signs:
            one, first = self.lines[s.line], False
            before = last.get(s.line, one.before)
            if before is None:
                first = 100 * (s.at - one.begun) <= longest(rhythm)
                before = one.begun if first else s.at
            out.append((before, first))
            last[s.line] = s.end
        return out

    def steady(self, signs, by, least):
        """The stretch with a rhythm, from the newest sign of life backwards: the shortest that has one says which, and it goes
        back as far as that rhythm does. The beats of one side alone make the gaps, so that a message of the other's splits none; one
        that falls together with a beat hides it, so that where fewer gaps than make a rhythm are left before, the stretch begins at
        its beginning."""
        gap, after = {}, {}  # For each beat, the time to the next on its connection.
        for i in range(len(signs) - 1, -1, -1):
            if (signs[i].first == SERVER) == (by == SERVER):
                if signs[i].line in after:
                    gap[i] = after[signs[i].line] - signs[i].at
                after[signs[i].line] = signs[i].at
        if len(gap) < TIMES:
            return None
        gaps, total, silence, rhythm, close, best = [], 0, 0, None, 0, None
        oldest = min(gap)
        first = left = 0  # Where the stretch begins, and how many gaps are left between there and the last one of the rhythm.
        for i in range(len(signs) - 1, -1, -1):
            if i + 1 < len(signs):
                silence = max(silence, signs[i + 1].at - signs[i].end)
            if rhythm and 100 * silence > longest(rhythm):
                first = i + 1
                break
            if i not in gap:
                continue
            new = gap[i]
            total += new
            if rhythm:
                # As far back as the same gap fills enough of the time, and begun by one of them.
                left += 1
                if near(new, rhythm):
                    close += new
                    if 100 * close >= FILLS * total:
                        best, left = (i, close, total), 0
                continue
            mine = [new, new, 1]  # A gap, the sum of those near it, and how many they are.
            for other in gaps:
                if near(new, other[0]):
                    other[1], other[2] = other[1] + new, other[2] + 1
                if near(other[0], new):
                    mine[1], mine[2] = mine[1] + other[0], mine[2] + 1
            gaps.append(mine)
            # The whole of a stretch, or its newest part alone, whose beginning is this rule's own choice.
            before = signs[i].at - signs[i - 1].end if i else 0
            whole = lambda rhythm: i == oldest or 100 * before > longest(rhythm)
            able = [g for g in gaps if (g[2] >= CHOSEN or (g[2] >= TIMES and whole(g[0]))) and 100 * g[2] >= MOST * len(gaps)
                    and 100 * g[1] >= (FILLS if g[2] >= CHOSEN else FEW) * total and 100 * silence <= longest(g[0]) and (near(new, g[0]) or whole(g[0]))]
            if not able:
                continue
            top = max(able, key=lambda g: (g[1], -g[0]))[0]
            start = i
            while whole(top) and start and 100 * (signs[start].at - signs[start - 1].end) <= longest(top):
                start -= 1
            if self.walk(signs, start, top)[1] < least and not (self.head and start == 0):
                continue
            rhythm = median([g[0] for g in gaps if near(g[0], top)])
            close = sum(g[0] for g in gaps if near(g[0], rhythm))
            best = (i, close, total)
        if not best:
            return None
        if left < TIMES and 100 * close >= FILLS * total:
            best = (first, close, total)
        return self.tell(signs, best[0], rhythm, by, best[1], best[2], least, best[0] == 0)

    def uneven(self, signs, least):
        """The stretch with no rhythm: one connection's alone, on which the server began some of the exchanges."""
        found = []
        for line in dict.fromkeys(s.line for s in signs):
            those = [s for s in signs if s.line == line]
            start = len(those) - 1
            while start and 100 * (those[start].at - those[start - 1].end) <= longest(None):
                start -= 1
            found.append(self.tell(those, start, None, None, 0, 0, least, start == 0))
        return max((f for f in found if f), key=lambda f: (f.until, f.seconds), default=None)

    def walk(self, signs, start, rhythm, reached=None):
        """The stretch from the sign `start` on: when it begins, and the seconds in which a connection was open in it, two at once
        counted once; with `reached`, those after it alone."""
        since = self.since(signs, rhythm)
        begun = since[start][0] if since[start][1] else signs[start].at
        seconds, reached = 0, begun if reached is None else reached
        for s, (before, _) in zip(signs[start:], since[start:]):
            seconds += max(0, s.end - max(before, reached))
            reached = max(reached, s.end)
        return begun, seconds

    def tell(self, signs, start, rhythm, by, close, total, least, whole):
        """The statement of the stretch from the sign `start` on, if it lasts and holds what it must; `whole` where the list holds
        nothing of it before, so that it may go on from what was folded away."""
        head = self.goes_on(signs[:start + 1], rhythm, by, close, total) if whole and self.head else None
        if head:
            start = 0
        begun, seconds = self.walk(signs, start, rhythm, head and head.until)
        those, first = signs[start:], signs[start]
        lines, last = {s.line for s in those}, max(those, key=latest)
        base = self.lines[first.line].base if begun < first.at else (first.sent - first.up, first.received - first.down)
        said = Statement(begun, last.end, seconds, len(lines), len(those), rhythm, by, sum(s.first == SERVER and s.up > 0 for s in those),
                         last.sent - base[0], last.received - base[1], False, any(s.up > 0 for s in those), close, total)
        if head:
            end = self.head[1]
            # A connection open across the fold is counted once.
            across = sum(self.lines[line].before is not None for line in lines)
            said = said._replace(begun=head.begun, seconds=head.seconds + seconds, lines=max(1, head.lines + len(lines) - across),
                                 signs=said.signs + head.signs, server=said.server + head.server, sent=head.sent + last.sent - end.sent,
                                 received=head.received + last.received - end.received, 
                                 answered=said.answered or head.answered, near=close + head.near, total=total + head.total)
        if said.seconds < least or (rhythm is None and (said.server < BEGUN or said.signs < EXCHANGES)):
            return None
        return said

    def goes_on(self, signs, rhythm, by, close, total):
        """What was folded away, where the stretch whose first signs of life are `signs` goes on from it: the same side's beat with
        the same rhythm, or the same connection; and no silence too long between."""
        head, end = self.head
        alike = by == head.by and (near(head.rhythm, rhythm) and 100 * (head.near + close) >= FILLS * (head.total + total) if by else end.line == signs[0].line)
        until = [head.until, *(s.end for s in signs)]
        return head if alike and all(100 * (s.at - before) <= longest(rhythm) for before, s in zip(until, signs)) else None
