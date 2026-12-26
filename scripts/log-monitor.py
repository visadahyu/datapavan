#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Watches the public logs for entries under the project's name that the project did not make (ADR 0062, decision 7).

For each log of each policy the app was ever given, it reads the log's signed tree and every entry since its last place,
and works the tree's root out of them. Where that root is the signed one, it has seen every entry, in order, and nothing
before its place was changed. Each entry under a submit key of the project's, whether or not its signature is valid, must
be of a file in transparency/published.tsv as main has it after the entries were read.

    scripts/log-monitor.py                      reads the logs and prints what it finds; ends with 1 if it finds anything
    scripts/log-monitor.py --from-zero          the same from each log's first entry, and transparency/watch.tsv with it
    scripts/log-monitor.py --write-place        moves transparency/watch.tsv to the logs' end, with a release; refused while
                                                there is a finding, unless --with-strangers keeps the entries not ours
    scripts/log-monitor.py --issues OWNER/REPO  what it finds becomes issues, and a whole run is noted (the workflow;
                                                GITHUB_TOKEN)
    scripts/log-monitor.py --alive OWNER/REPO   fails if the last whole run is older than three days (CI's weekly run)
    scripts/log-monitor.py --self-test          against logs of its own that lie in each way (check.sh data)

It needs Python and OpenSSL alone, so that anyone can run it: the keys, the policies and the list are public.
"""
import argparse
import base64
import datetime
import hashlib
import http.client
import http.server
import importlib.util
import json
import os
import pathlib
import re
import subprocess
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts"))
import sigsum_ref as ref  # noqa: E402

WATCH, TABLE, POLICIES = "transparency/watch.tsv", "transparency/published.tsv", "data/transparency/policies.tsv"
BATCH, MAX_ANSWER, MAX_NEW = 4096, 4 << 20, 2_000_000
# The seconds one attempt may take: a log that answers a byte at a time must not keep what another log showed from being told.
ATTEMPT = 480
DAY = 86400
BOT = "github-actions[bot]"
SHOWN = 20
KINDS = {
    "entry": "An entry in the public record that is not in the project's list",
    "log": "A public log does not hold to what it signed",
    "unread": "A public log was not read for a day",
    "missing": "A published file is not in the public record",
    "place": "The monitor's own place does not agree with the logs",
}


class LogError(Exception):
    """The log answered, and its answer is wrong: a finding."""


class NoAnswer(Exception):
    """The log did not answer, or not with its form: tried again."""


class Edge:
    """The right edge of a tree: the roots of its full subtrees, which is all that adding an entry needs (RFC 9162)."""

    def __init__(self, size=0, hashes=()):
        self.size, self.hashes = size, list(hashes)

    def add(self, leaf):
        size = self.size
        while size & 1:
            leaf, size = ref.node_hash(self.hashes.pop(), leaf), size >> 1
        self.hashes.append(leaf)
        self.size += 1

    def root(self):
        if not self.hashes:
            return hashlib.sha256(b"").digest()
        root = self.hashes[-1]
        for left in reversed(self.hashes[:-1]):
            root = ref.node_hash(left, root)
        return root


class Place:
    """Where the monitor stands in one log: the edge of the tree up to there, and the project's entries before it."""

    def __init__(self, edge=None, entries=None):
        self.edge, self.entries = edge or Edge(), dict(entries or {})


def read_places(text):
    """watch.tsv: `log KEYHASH SIZE EDGE` and, for each entry under a key of ours before it, `entry KEYHASH INDEX
    CHECKSUM known|stranger`."""
    places = {}
    for line in text.splitlines():
        if not line or line.startswith("#"):
            continue
        fields = line.split("\t")
        if fields[0] == "log" and len(fields) == 4 and fields[1] not in places:
            hashes = [bytes.fromhex(part) for part in fields[3].split(",") if part != "-"]
            size = int(fields[2])
            if size.bit_count() != len(hashes) or any(len(part) != 32 for part in hashes):
                sys.exit(f"{WATCH}: {len(hashes)} hashes for a tree of {size}")
            places[fields[1]] = Place(Edge(size, hashes))
        elif fields[0] == "entry" and len(fields) == 5 and fields[1] in places and fields[4] in ("known", "stranger"):
            index, place = int(fields[2]), places[fields[1]]
            if not 0 <= index < place.edge.size:
                # A stranger's row for an entry still to come would step over it, from the place and from zero.
                sys.exit(f"{WATCH}: entry {index} of a tree of {place.edge.size}")
            place.entries[index] = (bytes.fromhex(fields[3]), fields[4])
        else:
            sys.exit(f"{WATCH}: not a row: {line[:80]}")
    return places


PLACES_HEAD = """# SPDX-License-Identifier: CC0-1.0
# Where the monitor of the public record starts (scripts/log-monitor.py --write-place, with each release): for each log its
# key hash, the size of its tree and the tree's right edge; and each entry under the project's submit keys up to there, its
# place, its checksum and whether it is the project's own. Anyone can work it out again with --from-zero.
"""


def write_places(places):
    text = PLACES_HEAD
    for log, place in sorted(places.items()):
        edge = ",".join(part.hex() for part in place.edge.hashes) or "-"
        text += f"log\t{log}\t{place.edge.size}\t{edge}\n"
        for index, (checksum, whose) in sorted(place.entries.items()):
            text += f"entry\t{log}\t{index}\t{checksum.hex()}\t{whose}\n"
    return text


def fetch(url, until):
    """What [url] answers, whole before [until] (time.monotonic)."""
    body = b""
    try:
        request = urllib.request.Request(url, headers={"User-Agent": "sigsum-monitor"})
        with urllib.request.urlopen(request, timeout=30) as answer:
            while len(body) <= MAX_ANSWER and (part := answer.read1(1 << 16)):
                body += part
                if time.monotonic() > until:
                    raise NoAnswer("too slow")
    except (OSError, urllib.error.URLError, http.client.HTTPException, ValueError) as error:
        raise NoAnswer(f"{type(error).__name__}") from None
    if len(body) > MAX_ANSWER:
        raise NoAnswer("an answer too long")
    return body


HEAD = re.compile(rb"size=" + ref.NUMBER + rb"\nroot_hash=" + ref.HASH + rb"\nsignature=" + ref.SIGNATURE + rb"\n((?:cosignature=[^\n]*\n)*)")
LEAF = re.compile(rb"leaf=" + ref.HASH + rb" " + ref.SIGNATURE + rb" " + ref.HASH)


def tree_head(url, key, policies, now, until):
    """(size, root, when enough witnesses had seen it) of the log's own signed tree."""
    found = HEAD.fullmatch(fetch(f"{url}/get-tree-head", until))
    if not found:
        raise NoAnswer("a tree head in another form")
    size, root, signature = int(found[1]), bytes.fromhex(found[2].decode()), bytes.fromhex(found[3].decode())
    log = ref.sha256(key)
    head = ref.tree_head(log, size, root)
    if not ref.OPENSSL.verify(key, head, signature):
        raise LogError("its signature on its tree is not valid")
    cosignatures = {}
    for line in found[4].splitlines():
        one = ref.COSIGNATURE.fullmatch(line)
        if not one:
            raise NoAnswer("a cosignature in another form")
        cosignatures[bytes.fromhex(one[1].decode())] = (int(one[2]), bytes.fromhex(one[3].decode()))
    times = []
    for policy in policies:
        seen = set()
        for when, witness, by in sorted((when, witness, by) for witness, (when, by) in cosignatures.items()):
            if witness in policy.witnesses and ref.OPENSSL.verify(policy.witnesses[witness], ref.cosigned(when, head), by):
                seen.add(witness)
                if policy.met(policy.quorum, seen):
                    times.append(when)
                    break
    if not times:
        raise LogError(f"too few witnesses have seen its tree of {size}")
    if not now - DAY <= max(times) <= now + 3600:
        raise LogError(f"its tree of {size} was seen last on {day_of(max(times))}")
    return size, root


def day_of(when):
    return datetime.datetime.fromtimestamp(min(when, ref.LAST_TIME), datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")


def read_log(url, key, policies, place, ours, now, mark=0):
    """The edge at the log's end, the entries under a key of [ours] since [place] ({index: (checksum, valid)}), and the
    edge's hashes as they were at the size [mark]."""
    until = time.monotonic() + ATTEMPT
    size, root = tree_head(url, key, policies, now, until)
    edge, entries, marked = Edge(place.edge.size, place.edge.hashes), {}, []
    if size < edge.size:
        raise LogError(f"it had {edge.size} entries and shows {size}")
    if size - edge.size > MAX_NEW:
        raise NoAnswer(f"{size - edge.size} new entries, more than one run reads")
    while edge.size < size:
        end = min(size, edge.size + BATCH)
        lines = fetch(f"{url}/get-leaves/{edge.size}/{end}", until).split(b"\n")
        if lines.pop() != b"" or not 0 < len(lines) <= end - edge.size:
            raise NoAnswer("entries in another form")
        for line in lines:
            found = LEAF.fullmatch(line)
            if not found:
                raise NoAnswer("an entry in another form")
            checksum, signature, submitter = (bytes.fromhex(part.decode()) for part in found.groups())
            if submitter in ours:
                valid = ref.OPENSSL.verify(ours[submitter], ref.LEAF_NAMESPACE + checksum, signature)
                entries[edge.size] = (checksum, valid)
            edge.add(ref.sha256(b"\0", checksum, signature, submitter))
            if edge.size == mark:
                marked = list(edge.hashes)
    if edge.root() != root:
        raise LogError(f"its entries up to {size} do not make the tree that it signed")
    return edge, entries, marked


def published(root, remote):
    """The rows of published.tsv as `main` of [remote] has them now, or this tree's own."""
    text = (root / TABLE).read_text()
    if remote:
        subprocess.run(["git", "-C", str(root), "fetch", "--quiet", "--depth=1", remote, "main"], check=True)
        text = subprocess.run(["git", "-C", str(root), "show", f"FETCH_HEAD:{TABLE}"], check=True, capture_output=True, text=True).stdout
    return check_published().read_rows(text)


def check_published():
    spec = importlib.util.spec_from_file_location("check_published", ROOT / "scripts/check-published.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def run(root, remote, now, from_zero=False, pause=600):
    """(findings, the places at the logs' ends, the logs' sizes by name). A finding: (kind, key, text)."""
    check = check_published()
    ours = {ref.sha256(key): key for key in check.submit_keys(root)}
    logs = {}
    for policy, _ in check.read_policies(root).values():
        for line in policy_logs(root, policy):
            logs.setdefault(line[0], (line[1], []))[1].append(policy)
    known = read_places((root / WATCH).read_text())
    findings, places, sizes, seen = [], {}, {}, {}
    for key, (url, policies) in logs.items():
        name, log = url.split("//")[-1], ref.sha256(key).hex()
        old = known.get(log, Place())
        read = None
        for attempt in range(3):
            try:
                read = read_log(url, key, policies, Place() if from_zero else old, ours, now, old.edge.size)
                break
            except LogError as wrong:
                # Told once for each kind of fault: its numbers change from run to run.
                findings.append(("log", f"{name}: {re.sub('[0-9]+', '', str(wrong))}", f"{name}: {wrong}"))
                break
            except NoAnswer as none:
                print(f"{name}: no answer, attempt {attempt + 1} of 3: {none}", file=sys.stderr)
                if attempt < 2:
                    time.sleep(pause)
                else:
                    findings.append(("unread", name, f"{name}: no answer in three attempts"))
        if not read:
            continue
        edge, entries, marked = read
        sizes[name], places[log], seen[log] = edge.size, (Place(edge), name), dict(entries)
        if from_zero:
            findings += compare_place(name, old, entries, marked)
        else:
            seen[log] |= {index: (checksum, True) for index, (checksum, _) in old.entries.items()}
    # The list is read after the entries: the project's own row of the day is on main before its entry is made.
    rows = published(root, remote)
    listed = {ref.checksum(bytes.fromhex(row.sha256)): row for row in rows if row.state != "unsent"}
    counts, kept = {}, 0
    for log, entries in seen.items():
        place, name = places[log]
        for index, (checksum, valid) in sorted(entries.items()):
            whose = "known" if checksum in listed else "stranger"
            place.entries[index] = (checksum, whose)
            told = known.get(log, Place()).entries.get(index)
            if whose == "known":
                counts[checksum] = counts.get(checksum, 0) + 1
            elif told and told[1] == "stranger":
                kept += 1
            else:
                word = "signature valid" if valid else "signature not valid by OpenSSL"
                findings.append(("entry", (name, index), f"{name}, entry {index}: checksum {checksum.hex()}, {word}"))
    whole = len(places) == len(logs)
    if whole:
        for checksum, row in listed.items():
            if row.is_out and checksum not in counts and now - DAY > datetime.datetime.combine(row.day, datetime.time(), datetime.timezone.utc).timestamp():
                findings.append(("missing", row.listed, f"{row.listed} ({row.date}) is in no log"))
    dates = sorted({listed[checksum].date for checksum in counts})
    # Entries that the place holds as not ours are told no more, so their number stands where the maintainer looks: a row added
    # to watch.tsv by another hand is seen there.
    note = f"known entries: {len(counts)}" + (f", the last on {dates[-1]}" if dates else "") + (f"; not ours, told before: {kept}" if kept else "")
    return findings, {log: place for log, (place, _) in places.items()}, sizes, note if whole else None


def compare_place(name, old, entries, marked):
    """What is wrong with watch.tsv's place in a log, by a reading from the log's first entry: [marked] is the edge at the
    same size. A row left out there would step over an entry for ever."""
    texts = []
    if marked != old.edge.hashes:
        texts.append(f"{WATCH} has another tree of {old.edge.size} for {name}")
    for index in sorted(set(entries) | set(old.entries)):
        if index < old.edge.size and entries.get(index, (None,))[0] != old.entries.get(index, (None,))[0]:
            texts.append(f"{WATCH} does not have entry {index} of {name} as the log does")
    return [("place", text, text) for text in texts]


def policy_logs(root, policy):
    """(key, address) of each log of [policy]. An address is the policy file's own third word."""
    for path in (root / POLICIES).parent.glob("policy-*.txt"):
        for line in path.read_bytes().splitlines():
            words = line.split()
            if len(words) == 3 and words[0] == b"log" and ref.sha256(bytes.fromhex(words[1].decode())) in policy.logs:
                yield bytes.fromhex(words[1].decode()), words[2].decode().rstrip("/")


# --- Issues ------------------------------------------------------------------------------------------------------------

class GitHub:
    """What the monitor asks of GitHub's issues. Only an issue or a comment by the workflow's own account counts as told:
    anyone can open an issue with any title, and close their own."""

    def __init__(self, repository, token, api="https://api.github.com"):
        self.base, self.token = f"{api}/repos/{repository}", token

    def ask(self, method, path, body=None):
        request = urllib.request.Request(self.base + path, method=method, data=None if body is None else json.dumps(body).encode(), headers={
            "Authorization": f"Bearer {self.token}", "Accept": "application/vnd.github+json", "User-Agent": "sigsum-monitor"})
        with urllib.request.urlopen(request, timeout=30) as answer:
            return json.load(answer)

    def pages(self, path):
        for page in range(1, 11):
            found = self.ask("GET", f"{path}{'&' if '?' in path else '?'}per_page=100&page={page}")
            for one in found:
                # An account that was deleted since may be none at all.
                who = one["user"] or {}
                if who.get("login") == BOT and who.get("type") == "Bot":
                    yield one
            if len(found) < 100:
                return

    def ours(self, kind):
        """The bot's issues of one kind, the newest first: (number, open, what was told in it so far)."""
        marks = re.compile(rf"<!-- monitor:{kind} (\{{.*?\}}) -->")
        for issue in self.pages("/issues?state=all&creator=github-actions%5Bbot%5D"):
            told = marks.findall(issue["body"] or "")
            if told and "pull_request" not in issue:
                told += [mark for comment in self.pages(f"/issues/{issue['number']}/comments") for mark in marks.findall(comment["body"] or "")]
                yield issue["number"], issue["state"] == "open", [json.loads(mark) for mark in told]


def tell(github, findings, notify):
    """One issue for a kind of finding, with the first of them and how many more. A run that finds nothing new says nothing;
    one that does adds a comment to the bot's open issue, or opens a new one where that was closed."""
    for kind, title in KINDS.items():
        found = [(key, text) for of, key, text in findings if of == kind]
        if not found:
            continue
        issues = list(github.ours(kind))
        told = [mark for _, _, marks in issues for mark in marks]
        if kind == "entry":
            # The highest entry of each log told so far: a thief may make hundreds, and a list of them all has no room.
            top = {}
            for mark in told:
                for log, index in mark.items():
                    top[log] = max(top.get(log, -1), index)
            new = [(key, text) for key, text in found if key[1] > top.get(key[0], -1)]
            mark = {}
            for (log, index), _ in new:
                mark[log] = max(mark.get(log, -1), index)
        else:
            # Told once while an issue of it is open; again after it was closed, since it is still so.
            was = {one for _, is_open, marks in issues if is_open for mark in marks for one in mark["told"]}
            digest = {hashlib.sha256(str(key).encode()).hexdigest()[:16]: (key, text) for key, text in found}
            new = [pair for name, pair in digest.items() if name not in was]
            mark = {"told": sorted(digest)[:200]}
        if not new:
            continue
        lines = [f"- `{text}`" for _, text in new[:SHOWN]] + ([f"- and {len(new) - SHOWN} more"] if len(new) > SHOWN else [])
        body = f"{ADVICE[kind]}\n\n" + "\n".join(lines) + f"\n\n{notify}\n\n<!-- monitor:{kind} {json.dumps(mark, sort_keys=True)} -->"
        at = next((number for number, is_open, _ in issues if is_open), None)
        if at:
            github.ask("POST", f"/issues/{at}/comments", {"body": body})
        else:
            github.ask("POST", "/issues", {"title": title, "body": body})


ADVICE = {
    "entry": "Entries under the project's submit key that `transparency/published.tsv` does not have. *Signature valid*: the key "
             "was used, which is ADR 0049's suspected compromise. *Signature not valid by OpenSSL*: a log at fault, or the one case "
             "a phone may still take (ADR 0062); to be looked at the same day, with no public notice before that.",
    "log": "What the log answers does not fit what it signed, or too few witnesses have seen it lately. The log's own operator is asked first.",
    "unread": "Until it is read again, an entry made there is not seen.",
    "missing": "The row is older than a day, and no log shows its entry.",
    "place": "`transparency/watch.tsv` was changed, or was written wrongly: `scripts/log-monitor.py --from-zero` is what counts.",
}
STATUS = re.compile(r"<!-- monitor:status (\{.*?\}) -->")


def status_of(github):
    for number, _, marks in github.ours("status"):
        return number, marks[0]
    return None, None


def note_run(github, sizes, note, now):
    """Rewrites the one line of the monitor's own issue: read to the end, when, how far, and how many entries are known."""
    number, _ = status_of(github)
    where = ", ".join(f"{name} {size}" for name, size in sorted(sizes.items()))
    body = (f"Read to the end: **{day_of(now)}** · {where} · **{note}**.\n\nThe monitor of the public record of releases rewrites this at each "
            "whole run (`scripts/log-monitor.py`, ADR 0062). The known entries are the project's own: whoever holds the key knows on which days "
            f"it was used.\n\n<!-- monitor:status {json.dumps({'at': int(now)})} -->")
    if number:
        github.ask("PATCH", f"/issues/{number}", {"body": body})
    else:
        github.ask("POST", "/issues", {"title": "The public record's monitor: its last whole run", "body": body})


def overdue(github, findings, now):
    """The findings without the logs that were read within a day: one run with no answer is no finding yet."""
    _, last = status_of(github)
    return [finding for finding in findings if finding[0] != "unread" or not last or now - last["at"] > DAY]


# --- The self-test ------------------------------------------------------------------------------------------------------

class Lab:
    """Two logs, GitHub's issues and a repository of the test's own, on this computer alone."""

    def __init__(self, folder):
        self.made, self.root, self.now = ref.Made(), pathlib.Path(folder), float(ref.T3)
        self.leaves = {"log": [], "other-log": []}
        self.lie, self.issues, self.batch, self.asked = {}, [], 7, 0
        lab = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def do(self):
                length = int(self.headers.get("Content-Length") or 0)
                status, body = lab.answer(self.command, self.path, json.loads(self.rfile.read(length) or b"null"))
                if status is None:
                    self.wfile.write(body)
                    self.close_connection = True
                    return
                self.send_response(status)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            do_GET = do_POST = do_PATCH = do

            def log_message(self, *_):
                pass

        self.server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.address = f"http://127.0.0.1:{self.server.server_port}"
        key = lambda name: self.made.keys[name][1].hex()
        policy = (f"log {key('log')} {self.address}/log\nlog {key('other-log')} {self.address}/other-log\n"
                  + "".join(f"witness {name} {key(name)}\n" for name in ("w1", "w2", "w3")) + "group g 2 w1 w2 w3\nquorum g\n").encode()
        self.write("keys/datapavan-record-1.pub", "x\n" + base64.b64encode(b"Ed12345678" + self.made.keys["submit"][1]).decode() + "\n")
        self.write("data/transparency/policy-test.txt", policy)
        self.write(POLICIES, f"test\t{ref.sha256(policy).hex()}\t-\n")
        self.write(WATCH, PLACES_HEAD)
        self.rows = []
        self.table()
        for at in range(30):
            self.enter("log", ref.sha256(b"someone's %d" % at), "stranger1")
            self.enter("other-log", ref.sha256(b"another's %d" % at), "stranger2")

    def write(self, path, text):
        (self.root / path).parent.mkdir(parents=True, exist_ok=True)
        (self.root / path).write_bytes(text if isinstance(text, bytes) else text.encode())

    def table(self):
        self.write(TABLE, "# a list\n" + "".join("\t".join(row) + "\n" for row in self.rows))

    def row(self, name, release, state="published", day="2026-12-23"):
        file_hash = ref.sha256(f"{name} {release} {len(self.rows)}".encode())
        self.rows.append([name, file_hash.hex(), release, day, "test", state])
        self.table()
        return file_hash

    def enter(self, log, file_hash, submit="submit", valid=True):
        signature = self.made.sign(submit, ref.leaf_message(file_hash))
        if not valid:
            signature = signature[:-1] + bytes([signature[-1] ^ 1])
        self.leaves[log].append((ref.checksum(file_hash), signature, self.made.key_hash(submit)))

    def answer(self, method, path, body):
        """(status, body); a status of None sends the body alone, which is then no answer in HTTP."""
        if path.startswith("/repos/"):
            return self.github(method, path, body)
        self.asked += 1
        _, log, what, *numbers = path.split("/")
        lie, leaves = self.lie.get(log), list(self.leaves[log])
        if lie == "silent":
            return 503, b"no"
        if lie == "not HTTP":
            return None, b"no\r\n\r\n"
        if lie == "cut":
            return None, b"HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nff\r\nsize=1"
        if lie == "silent once":
            self.lie = {}
            return 503, b"no"
        if what == "get-tree-head":
            signed = [*leaves, leaves[0]] if lie == "another tree" else leaves[:-9] if lie == "shrank" else leaves
            hashes = [ref.sha256(b"\0", *leaf) for leaf in signed]
            head = ref.tree_head(self.made.key_hash(log), len(leaves) if lie == "another tree" else len(hashes), ref.tree_root(hashes))
            text = head.decode().split("\n")
            when = int(self.now) - (2 * DAY if lie == "old" else 60)
            seen = ("w1",) if lie == "one witness" else ("w1", "stranger1") if lie == "strangers" else ("w1", "w3")
            signer = "stranger2" if lie == "another signer" else log
            body = f"size={text[1]}\nroot_hash={base64.b64decode(text[2]).hex()}\nsignature={self.made.sign(signer, head).hex()}\n"
            for name in seen:
                body += f"cosignature={self.made.key_hash(name).hex()} {when} {self.made.sign(name, ref.cosigned(when, head)).hex()}\n"
            return 200, (body + ("more\n" if lie == "another form" else "")).encode()
        start, end = map(int, numbers)
        if lie == "changed entry" and start <= 20:
            leaves[20] = (ref.checksum(b"x" * 32), *leaves[20][1:])
        if lie == "no entries":
            return 200, b""
        return 200, "".join(f"leaf={c.hex()} {s.hex()} {k.hex()}\n" for c, s, k in leaves[start:min(end, start + self.batch)]).encode()

    def github(self, method, path, body, who=None):
        path = path.split("/", 4)[4]
        who = who or {"login": BOT, "type": "Bot"}
        if method == "GET" and path.startswith("issues?"):
            page = int(re.search(r"[?&]page=(\d+)", path)[1])
            found = [issue for issue in reversed(self.issues)][(page - 1) * 100:page * 100]
            return 200, json.dumps([{key: value for key, value in issue.items() if key != "comments"} for issue in found]).encode()
        number = re.match(r"issues/(\d+)", path)
        issue = self.issues[int(number[1]) - 1] if number else None
        if method == "GET":
            return 200, json.dumps(issue["comments"]).encode()
        if method == "PATCH":
            issue.update(body)
        elif issue:
            issue["comments"].append({"user": who, "body": body["body"]})
        else:
            self.issues.append({"number": len(self.issues) + 1, "state": "open", "user": who, "comments": [], **body})
        return 200, b"{}"

    def run(self, **how):
        return run(self.root, None, self.now, pause=0, **how)

    def kinds(self, **how):
        return sorted({finding[0] for finding in self.run(**how)[0]})


def self_test():
    failures = []

    def expect(what, wanted, got):
        if wanted != got:
            failures.append(f"{what}: expected {wanted}, got {got}")

    edge, leaves = Edge(), []
    for at in range(70):
        leaves.append(ref.sha256(b"%d" % at))
        edge.add(leaves[-1])
        expect(f"the edge of {at + 1}", ref.tree_root(leaves), edge.root())

    with tempfile.TemporaryDirectory() as folder:
        lab = Lab(folder)
        sys.stderr, stderr = open(os.devnull, "w"), sys.stderr
        try:
            expect("honest logs without an entry of ours", ([], {f"{lab.address[7:]}/log": 30, f"{lab.address[7:]}/other-log": 30}), lab.run()[::2])
            basic = lab.row("datapavan-basic-0.3.0.apk", "0.3.0", day="2026-12-21")
            expect("a row that no log shows", ["missing"], lab.kinds())
            lab.rows[-1][3] = "2026-12-24"
            lab.table()
            lab.now = datetime.datetime(2026, 12, 24, 20, tzinfo=datetime.timezone.utc).timestamp()
            expect("a row of the day", [], lab.kinds())
            lab.enter("log", basic)
            lab.enter("other-log", basic)
            expect("our entry in both logs", ([], "known entries: 1, the last on 2026-12-24"), (lab.run()[0], lab.run()[3]))

            for lie, kind in (("another tree", "log"), ("changed entry", "log"), ("old", "log"), ("one witness", "log"), ("strangers", "log"),
                              ("another signer", "log"), ("silent", "unread"), ("another form", "unread"), ("no entries", "unread"),
                              ("not HTTP", "unread"), ("cut", "unread")):
                lab.lie = {"other-log": lie}
                expect(f"a log that lies: {lie}", [kind], lab.kinds())
                expect(f"a log that lies: {lie}: no whole run", None, lab.run()[3])
            lab.lie = {"log": "silent once"}
            expect("a log that answers when asked again", [], lab.kinds())
            lab.lie = {}

            # The place moves, and the runs start from it.
            _, places, _, _ = lab.run()
            lab.write(WATCH, write_places(places))
            expect("the place is read as it was written", write_places(places), write_places(read_places((lab.root / WATCH).read_text())))
            lab.asked = 0
            expect("a run from the place", [], lab.kinds())
            expect("asks for the heads alone", 2, lab.asked)
            for at in range(12):
                lab.enter("log", ref.sha256(b"later %d" % at), "stranger1")
            expect("entries after the place", [], lab.kinds())
            expect("the same from zero", [], lab.kinds(from_zero=True))
            lab.lie = {"log": "changed entry"}
            expect("an entry before the place changed: from the place, the tree is still what was signed", [], lab.kinds())
            expect("and from zero it is seen", ["log"], lab.kinds(from_zero=True))
            lab.lie = {"other-log": "shrank"}
            expect("a log that shrank", ["it had 31 entries and shows 22"], [text.split(": ", 1)[1] for _, _, text in lab.run()[0]])
            lab.lie = {}

            # A place that steps over an entry, by hand.
            text = (lab.root / WATCH).read_text()
            lab.write(WATCH, "\n".join(line for line in text.split("\n") if not line.startswith("entry")))
            expect("a place that lost an entry", ["place"], lab.kinds(from_zero=True))
            lab.write(WATCH, text.replace("\t30\t", "\t29\t", 1))
            expect("a place that names another entry", ["place"], lab.kinds(from_zero=True))
            first = re.search(r"^log\t\S+\t\d+\t([0-9a-f])", text, re.M)
            lab.write(WATCH, text[:first.start(1)] + ("0" if first[1] != "0" else "1") + text[first.end(1):])
            expect("a place with another edge", ["log"], lab.kinds())
            expect("and from zero it is the place's fault", ["place"], lab.kinds(from_zero=True))
            lab.write(WATCH, text)
            to_come = f"entry\t{next(iter(places))}\t{{}}\t{'0' * 64}\tstranger\n"
            expect("a row within the tree is read", 2, len(read_places(text)))
            for wrong in (text.replace("\t31\t", "\t32\t"), text + "log\tx\n", text + "entry\tx\t1\t00\tknown\n",
                          text + to_come.format(31), text + to_come.format(10 ** 6), text + to_come.format(-1)):
                try:
                    read_places(wrong)
                    failures.append("a place that is none is read")
                except SystemExit:
                    pass
            most, globals()["MAX_NEW"] = MAX_NEW, 11
            expect("more new entries than one run reads", ["unread"], lab.kinds())
            globals()["MAX_NEW"] = most
            limit, globals()["ATTEMPT"] = ATTEMPT, 0
            expect("a log that takes too long", ["unread"], lab.kinds())
            globals()["ATTEMPT"] = limit

            # Entries that are not ours.
            unsent = lab.row("datapavan-basic-0.3.1.apk", "0.3.1", "unsent", "2026-12-24")
            lab.enter("log", unsent)
            expect("an entry for a file never sent", ["entry"], lab.kinds())
            lab.rows[-1][5] = "unpublished"
            lab.table()
            expect("an entry for a file entered and not published", [], lab.kinds())
            lab.row("datapavan-basic-0.3.2.apk", "0.3.2", "unpublished", "2026-12-24")
            lab.now += 2 * DAY
            expect("a file not published that no log shows, days later", [], lab.kinds())
            lab.now -= 2 * DAY
            lab.enter("log", ref.sha256(b"a thief's"))
            lab.enter("other-log", ref.sha256(b"not signed"), valid=False)
            texts = [text for _, _, text in lab.run()[0]]
            expect("whether the key was used is told", ["signature valid", "signature not valid by OpenSSL"], [text.split(", ")[-1] for text in texts])

            # Issues: a stranger's say nothing for the bot.
            github = GitHub("a/b", "token", lab.address)
            someone = {"login": "github-actions", "type": "User"}
            fake = json.dumps({f"{lab.address[7:]}/{log}": 10 ** 9 for log in lab.leaves})
            for state in ("open", "closed"):
                lab.issues.append({"number": len(lab.issues) + 1, "state": state, "user": someone, "comments": [],
                                   "title": KINDS["entry"], "body": f"<!-- monitor:entry {fake} -->"})
            told = lambda: tell(github, lab.run()[0], "@someone")
            told()
            expect("a new finding opens one issue", (3, KINDS["entry"]), (len(lab.issues), lab.issues[-1].get("title")))
            expect("which says who is to look", True, "@someone" in lab.issues[-1]["body"])
            told()
            expect("and says it once", (3, 0), (len(lab.issues), len(lab.issues[-1]["comments"])))
            lab.issues[-1]["comments"].append({"user": someone, "body": f"<!-- monitor:entry {fake} -->"})
            # An account deleted since it wrote is none at all in GitHub's answer.
            lab.issues[-1]["comments"].append({"user": None, "body": "gone"})
            for at in range(288):
                lab.enter("log", ref.sha256(b"flood %d" % at))
            told()
            expect("288 more make one comment", (3, 3), (len(lab.issues), len(lab.issues[-1]["comments"])))
            expect("with twenty of them and the number of the rest", (21, True), (lab.issues[-1]["comments"][-1]["body"].count("\n- "), "and 268 more" in lab.issues[-1]["comments"][-1]["body"]))
            lab.issues[-1]["state"] = "closed"
            told()
            expect("closed, and nothing new", 3, len(lab.issues))
            lab.enter("other-log", ref.sha256(b"one more"))
            told()
            expect("closed, and a new entry", (4, 1), (len(lab.issues), lab.issues[-1]["body"].count("\n- ")))

            # Strangers kept with the place are not told again, and stay in the count of nothing.
            _, places, _, note = lab.run()
            lab.write(WATCH, write_places(places))
            expect("strangers kept with the place, and counted", ([], "known entries: 2, the last on 2026-12-24; not ours, told before: 291"), (lab.run()[0], lab.run()[3]))
            expect("from zero too", [], lab.kinds(from_zero=True))

            # Its own silence.
            note_run(github, {"log": 1}, note, lab.now)
            note_run(github, {"log": 2}, note, lab.now + 60)
            expect("one issue holds the last whole run", (5, int(lab.now) + 60), (len(lab.issues), status_of(github)[1]["at"]))
            silent = [("unread", "log", "no answer")]
            expect("no answer within a day is no finding", [], overdue(github, silent, lab.now + DAY))
            expect("after a day it is", silent, overdue(github, silent, lab.now + DAY + 61))
            tell(github, silent, "@someone")
            tell(github, silent, "@someone")
            expect("told once", (6, 0), (len(lab.issues), len(lab.issues[-1]["comments"])))
            lab.lie = {"other-log": "old"}
            told()
            lab.now += DAY
            told()
            expect("a log's tree grown old is told once, whatever its day", (7, 0), (len(lab.issues), len(lab.issues[-1]["comments"])))
            lab.issues[-1]["state"] = "closed"
            told()
            expect("closed, and still so", 8, len(lab.issues))
        finally:
            sys.stderr = stderr
            lab.server.shutdown()
    for failure in failures:
        print(f"log-monitor.py: {failure}", file=sys.stderr)
    if failures:
        sys.exit(1)
    print("ok: the monitor sees each way a log can lie, tells each finding once, and a stranger's issue does not silence it")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--from-zero", action="store_true")
    parser.add_argument("--write-place", action="store_true")
    parser.add_argument("--with-strangers", action="store_true")
    parser.add_argument("--issues", metavar="OWNER/REPO")
    parser.add_argument("--notify", default="", help="whom an issue names, as @login")
    parser.add_argument("--alive", metavar="OWNER/REPO")
    parser.add_argument("--remote", help="read published.tsv from main of this git remote")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        return self_test()
    now, token = time.time(), os.environ.get("GITHUB_TOKEN", "")
    has_key = any((ROOT / "keys").glob("datapavan-record-*.pub"))
    if args.alive:
        if not has_key:
            print("ok: no submit key yet, so nothing is watched")
            return
        _, last = status_of(GitHub(args.alive, token))
        if not last or now - last["at"] > 3 * DAY:
            sys.exit(f"log-monitor.py: the last whole run was {day_of(last['at']) if last else 'never'}")
        print(f"ok: the last whole run was {day_of(last['at'])}")
        return
    findings, places, sizes, note = run(ROOT, args.remote, now, args.from_zero)
    for name, size in sorted(sizes.items()):
        print(f"{name}: read to {size}")
    for kind, _, text in findings:
        print(f"FOUND ({kind}): {text}")
    print(f"a whole run: {note}" if note else "not a whole run")
    if args.issues and has_key:
        github = GitHub(args.issues, token)
        tell(github, overdue(github, findings, now), args.notify)
        if note:
            note_run(github, sizes, note, now)
        return
    if args.write_place:
        if not note or any(kind != "entry" or not args.with_strangers for kind, _, _ in findings):
            sys.exit("log-monitor.py: the place is not moved over a finding")
        (ROOT / WATCH).write_text(write_places(places))
    if findings:
        sys.exit(1)


if __name__ == "__main__":
    main()
