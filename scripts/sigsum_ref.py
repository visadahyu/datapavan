#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""A second reading of Sigsum's proofs, and a made-up log to test the first with (ADR 0062).

The reading that ships is the engine's (core/engine/src/transparency). This one is written apart from it, from the
texts alone (Sigsum's proof, log and policy documents, RFC 9162), in another language and with OpenSSL's Ed25519, so
that a slip in one shows against the other. It never ships.

    scripts/sigsum_ref.py --self-test                 what check.sh data runs: the vectors are what this script makes,
                                                      this reading gives expected.tsv's verdict for each, and the way
                                                      up a tree agrees with RFC 9162's own recursive definition
    scripts/sigsum_ref.py --vectors                   writes core/engine/testdata/transparency again (never the .tsv
                                                      files, which are written by hand)
    scripts/sigsum_ref.py --prove FILE [--time N]     a proof for FILE from the made-up log, which debug builds trust
    scripts/sigsum_ref.py --verify PROOF --policy P --key HEX FILE
                                                      this reading of one proof: prints its verdict

The keys of the made-up log are public and thrown away (scripts/testdata/public-record-test.tsv). No release build
trusts them.
"""
import argparse
import base64
import hashlib
import pathlib
import re
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
KEYS = ROOT / "scripts/testdata/public-record-test.tsv"
TEST_POLICY = ROOT / "scripts/testdata/policy-datapavan-test.txt"
VECTORS = ROOT / "core/engine/testdata/transparency"

LEAF_NAMESPACE = b"sigsum.org/v1/tree-leaf\0"
TREE_NAMESPACE = "sigsum.org/v1/tree/"
MAX_PROOF_BYTES, MAX_COSIGNATURES, MAX_PATH = 16384, 64, 63
MAX_POLICY_BYTES, MAX_ENTRIES = 16384, 32
# A day the project can have signed on. Outside it a time counts for the quorum, but is no date to tell.
FIRST_TIME, LAST_TIME = 1767225600, 4102444799


def sha256(*parts):
    return hashlib.sha256(b"".join(parts)).digest()


# --- Ed25519 by OpenSSL ----------------------------------------------------------------------------------------------

class Openssl:
    """OpenSSL's Ed25519, each answer kept: the same signature is asked for by many vectors."""

    def __init__(self):
        self.work = tempfile.TemporaryDirectory()
        self.known = {}

    def ask(self, what, prefix, key, message, signature=None):
        asked = (what, key, message, signature)
        if asked not in self.known:
            base = pathlib.Path(self.work.name)
            (base / "key").write_bytes(bytes.fromhex(prefix) + key)
            (base / "message").write_bytes(message)
            command = ["openssl", "pkeyutl", what, "-rawin", "-keyform", "DER", "-inkey", base / "key", "-in", base / "message"]
            if signature is not None:
                (base / "signature").write_bytes(signature)
                command += ["-pubin", "-sigfile", base / "signature"]
            self.known[asked] = subprocess.run(command, capture_output=True)
        return self.known[asked]

    def sign(self, seed, message):
        done = self.ask("-sign", "302e020100300506032b657004220420", seed, message)
        if done.returncode != 0 or len(done.stdout) != 64:
            sys.exit(f"openssl did not sign: {done.stderr.decode(errors='replace')}")
        return done.stdout

    def verify(self, public, message, signature):
        done = self.ask("-verify", "302a300506032b6570032100", public, message, signature)
        if b"Verified Successfully" in done.stdout + done.stderr:
            return True
        if b"Verification Failure" in done.stdout + done.stderr or b"Signature" in done.stdout + done.stderr:
            return False
        if done.returncode == 0:
            sys.exit("openssl ended well and said nothing")
        return False


OPENSSL = Openssl()


# --- What is hashed and signed (log.md) ------------------------------------------------------------------------------

def checksum(file_hash):
    """The checksum a leaf holds: the message is the file's SHA-256, and the checksum its hash."""
    return sha256(file_hash)


def leaf_message(file_hash):
    return LEAF_NAMESPACE + checksum(file_hash)


def leaf_hash(file_hash, signature, key_hash):
    return sha256(b"\0", checksum(file_hash), signature, key_hash)


def node_hash(left, right):
    return sha256(b"\1", left, right)


def tree_head(log_key_hash, size, root):
    return f"{TREE_NAMESPACE}{log_key_hash.hex()}\n{size}\n{base64.b64encode(root).decode()}\n".encode()


def cosigned(time, head):
    return f"cosignature/v1\ntime {time}\n".encode() + head


# --- The way up a tree (RFC 9162, 2.1.3.2), as recursion from the root down ------------------------------------------

def split(size):
    """The largest power of two smaller than [size]."""
    return 1 << ((size - 1).bit_length() - 1)


def root_from(leaf, index, size, path):
    """The root that [path] leads to, or None where the path has another length. RFC 9162's definition (2.1.3.1) read
    backwards: the last hash is the sibling just under the root. The engine goes from the leaf up instead."""
    if size == 1:
        return leaf if not path and index == 0 else None
    if not path or not 0 <= index < size:
        return None
    half = split(size)
    if index < half:
        below = root_from(leaf, index, half, path[:-1])
        return below and node_hash(below, path[-1])
    below = root_from(leaf, index - half, size - half, path[:-1])
    return below and node_hash(path[-1], below)


def tree_root(leaves):
    if len(leaves) == 1:
        return leaves[0]
    half = split(len(leaves))
    return node_hash(tree_root(leaves[:half]), tree_root(leaves[half:]))


def tree_path(index, leaves):
    if len(leaves) == 1:
        return []
    half = split(len(leaves))
    if index < half:
        return tree_path(index, leaves[:half]) + [tree_root(leaves[half:])]
    return tree_path(index - half, leaves[half:]) + [tree_root(leaves[:half])]


def path_length(index, size):
    if size == 1:
        return 0
    half = split(size)
    return 1 + (path_length(index, half) if index < half else path_length(index - half, size - half))


# --- Reading (proof, policy) -----------------------------------------------------------------------------------------

class Refused(Exception):
    pass


NUMBER = rb"(0|[1-9][0-9]{0,18})"
HASH, SIGNATURE = rb"([0-9A-Fa-f]{64})", rb"([0-9A-Fa-f]{128})"
PROOF = re.compile(
    rb"version=2\nlog=" + HASH + rb"\nleaf=" + HASH + rb" " + SIGNATURE + rb"\n\n"
    rb"size=" + NUMBER + rb"\nroot_hash=" + HASH + rb"\nsignature=" + SIGNATURE + rb"\n"
    rb"((?:cosignature=[^\n]*\n)*)"
    rb"(?:\nleaf_index=" + NUMBER + rb"\n((?:node_hash=[0-9A-Fa-f]{64}\n)+))?")
COSIGNATURE = re.compile(rb"cosignature=" + HASH + rb" " + NUMBER + rb" " + SIGNATURE)
NEWER = re.compile(rb"(?:version=([3-9]|[1-9][0-9]{1,18})|c2sp\.org/tlog-proof@v1)\n")


def number(text):
    value = int(text)
    if value >= 1 << 63:
        raise Refused("DAMAGED")
    return value


def read_proof(text):
    if len(text) > MAX_PROOF_BYTES:
        raise Refused("DAMAGED")
    newer = NEWER.match(text)
    if newer and number(newer[1] or b"0") >= 0:
        raise Refused("NEWER_FORM")
    found = PROOF.fullmatch(text)
    if not found:
        raise Refused("DAMAGED")
    log, key, leaf_signature, size, root, signature, lines, index, nodes = found.groups()
    size, unhex = number(size), lambda digits: bytes.fromhex(digits.decode())
    cosignatures = {}
    for line in lines.splitlines():
        one = COSIGNATURE.fullmatch(line)
        if not one or unhex(one[1]) in cosignatures:
            raise Refused("DAMAGED")
        cosignatures[unhex(one[1])] = (number(one[2]), unhex(one[3]))
    path = [unhex(line[len("node_hash="):]) for line in (nodes or b"").splitlines()]
    if size == 0 or (size == 1) != (index is None) or len(cosignatures) > MAX_COSIGNATURES or len(path) > MAX_PATH:
        raise Refused("DAMAGED")
    return {"log": unhex(log), "key": unhex(key), "leaf_signature": unhex(leaf_signature), "size": size,
            "root": unhex(root), "signature": unhex(signature), "cosignatures": cosignatures,
            "index": number(index) if index is not None else 0, "path": path}


class Policy:
    """A policy file (sigsum-go's doc/policy.md), and the project's own rule that at least two witnesses are needed."""

    def __init__(self, text):
        if len(text) > MAX_POLICY_BYTES or not text.endswith(b"\n") or re.search(rb"[^\t\n\x20-\x7e\x80-\xff]", text):
            raise Refused("size, last line or character")
        self.logs, self.witnesses, self.quorum = {}, {}, None
        # Each name's tree: a key hash for a witness, (k, members) for a group.
        self.names, taken, groups = {b"none": (0, [])}, {b"none"}, 0
        for line in text[:-1].split(b"\n"):
            words = [word for word in re.split(rb"[ \t]+", line) if word]
            if not words or words[0].startswith(b"#"):
                continue
            kind, words = words[0], words[1:]
            if kind == b"log" and len(words) in (1, 2):
                self.entity(self.logs, words[0])
            elif kind == b"witness" and len(words) in (2, 3) and words[0] not in self.names:
                self.names[words[0]] = self.entity(self.witnesses, words[1])
            elif kind == b"group" and len(words) >= 3 and words[0] not in self.names:
                groups, members = groups + 1, words[2:]
                if words[1] not in (b"any", b"all") and not re.fullmatch(rb"[1-9][0-9]?", words[1]):
                    raise Refused("threshold")
                least = {b"any": 1, b"all": len(members)}.get(words[1]) or int(words[1])
                if least > len(members) or groups > MAX_ENTRIES:
                    raise Refused("threshold, or too many groups")
                for member in members:
                    if member in taken or member not in self.names:
                        raise Refused("member")
                    taken.add(member)
                self.names[words[0]] = (least, [self.names[member] for member in members])
            elif kind == b"quorum" and len(words) == 1 and self.quorum is None and words[0] in self.names:
                self.quorum = self.names[words[0]]
            else:
                raise Refused("line")
        if self.quorum is None or self.fewest(self.quorum) < 2:
            raise Refused("quorum")

    @staticmethod
    def entity(known, digits):
        if not re.fullmatch(rb"[0-9A-Fa-f]{64}", digits):
            raise Refused("key")
        key = bytes.fromhex(digits.decode())
        if not usable(key) or sha256(key) in known or len(known) == MAX_ENTRIES:
            raise Refused("key")
        known[sha256(key)] = key
        return sha256(key)

    def fewest(self, tree):
        return 1 if isinstance(tree, bytes) else sum(sorted(map(self.fewest, tree[1]))[:tree[0]])

    def met(self, tree, seen):
        return tree in seen if isinstance(tree, bytes) else sum(self.met(member, seen) for member in tree[1]) >= tree[0]


def verify(text, files, keys, policies):
    """(file, key, policy, time or None, witnesses): which of [files] (their SHA-256) the proof is for, under which of
    [keys], and by which of [policies], (Policy, last second accepted or None) each, tried in their order."""
    proof = read_proof(text)
    hashes = [sha256(key) for key in keys]
    if proof["key"] not in hashes:
        raise Refused("UNKNOWN_KEY")
    key = hashes.index(proof["key"])
    fits = [at for at, file_hash in enumerate(files) if OPENSSL.verify(keys[key], leaf_message(file_hash), proof["leaf_signature"])]
    if not fits:
        raise Refused("OTHER_FILE")
    asked = [(at, policy, until) for at, (policy, until) in enumerate(policies) if proof["log"] in policy.logs]
    if not asked:
        raise Refused("UNKNOWN_RECORD")
    head = tree_head(proof["log"], proof["size"], proof["root"])
    if not OPENSSL.verify(asked[0][1].logs[proof["log"]], head, proof["signature"]):
        raise Refused("BROKEN")
    verdict = "FEW_WITNESSES"
    for at, policy, until in asked:
        seen, quorum = set(), None
        for time, witness, signature in sorted((time, witness, signature) for witness, (time, signature) in proof["cosignatures"].items()):
            if witness in policy.witnesses and OPENSSL.verify(policy.witnesses[witness], cosigned(time, head), signature):
                seen.add(witness)
                if policy.met(policy.quorum, seen):
                    quorum = (time if FIRST_TIME <= time <= LAST_TIME else None, len(seen))
                    break
        if not quorum:
            continue
        if until is not None and (quorum[0] is None or quorum[0] > until):
            verdict = "ENDED_POLICY"
            continue
        leaf = leaf_hash(files[fits[0]], proof["leaf_signature"], proof["key"])
        if not proof["index"] < proof["size"] or root_from(leaf, proof["index"], proof["size"], proof["path"]) != proof["root"]:
            raise Refused("BROKEN")
        return fits[0], key, at, quorum[0], quorum[1]
    raise Refused(verdict)


# --- A little of Ed25519 itself: which keys are usable, and a signature no honest signer makes -------------------------

P = 2 ** 255 - 19
L = 2 ** 252 + 27742317777372353535851937790883648493
D = -121665 * pow(121666, -1, P) % P


def add(one, two):
    (x1, y1, z1, t1), (x2, y2, z2, t2) = one, two
    a, b, c, d = (y1 - x1) * (y2 - x2) % P, (y1 + x1) * (y2 + x2) % P, 2 * t1 * t2 * D % P, 2 * z1 * z2 % P
    e, f, g, h = b - a, d - c, d + c, b + a
    return e * f % P, g * h % P, f * g % P, e * h % P


def times(factor, point):
    total = (0, 1, 1, 0)
    while factor:
        if factor & 1:
            total = add(total, point)
        point, factor = add(point, point), factor >> 1
    return total


def encode(point):
    x, y, z, _ = point
    inverse = pow(z, -1, P)
    x, y = x * inverse % P, y * inverse % P
    return (y | (x & 1) << 255).to_bytes(32, "little")


def decode(raw):
    y = int.from_bytes(raw, "little")
    sign, y = y >> 255, y & (1 << 255) - 1
    if y >= P:
        return None
    square = (y * y - 1) * pow(D * y * y + 1, -1, P) % P
    x = pow(square, (P + 3) // 8, P)
    if x * x % P != square:
        x = x * pow(2, (P - 1) // 4, P) % P
    if x * x % P != square or (x == 0 and sign):
        return None
    if x & 1 != sign:
        x = P - x
    return x, y, 1, x * y % P


def usable(key):
    """Whether [key] is a point in its one canonical form whose order is not small, as the engine asks of every key."""
    point = decode(key)
    return point is not None and encode(times(8, point)) != encode((0, 1, 1, 0))


BASE = decode((4 * pow(5, -1, P) % P).to_bytes(32, "little"))
# The point of order two: (0, -1).
SMALL = (0, P - 1, 1, 0)


def sign_moved(seed, message):
    """A signature whose R is moved by a point of small order. A verifier that multiplies by the cofactor takes it; one
    that compares R's bytes, as Go's and OpenSSL's do, refuses it. Only the key's holder can make one."""
    wide = hashlib.sha512(seed).digest()
    scalar = int.from_bytes(wide[:32], "little") & (1 << 254) - 8 | 1 << 254
    public = encode(times(scalar, BASE))
    nonce = int.from_bytes(hashlib.sha512(wide[32:] + message).digest(), "little") % L
    moved = encode(add(times(nonce, BASE), SMALL))
    challenge = int.from_bytes(hashlib.sha512(moved + public + message).digest(), "little") % L
    return moved + ((nonce + challenge * scalar) % L).to_bytes(32, "little")


# --- The made-up log --------------------------------------------------------------------------------------------------

T1, T2, T3 = 1798000000, 1798000100, 1798000200


def read_keys():
    keys = {}
    for line in KEYS.read_text().splitlines():
        if line and not line.startswith("#"):
            name, seed, public = line.split("\t")
            keys[name] = (bytes.fromhex(seed), bytes.fromhex(public))
    return keys


class Made:
    """The made-up log, its witnesses and its submitters."""

    def __init__(self):
        self.keys = read_keys()

    def key_hash(self, name):
        return sha256(self.keys[name][1])

    def sign(self, name, message):
        return OPENSSL.sign(self.keys[name][0], message)

    def proof(self, file_hash, size=5, index=2, seen=(("w1", T1), ("w2", T2)), submit="submit", log="log", path=None,
              leaf_signature=None, moved=()):
        """The text of a proof. [path] stands for a tree too large to build: the root is what it leads to. [moved] names
        the signers whose signature has its R moved."""
        def sign(name, message):
            return sign_moved(self.keys[name][0], message) if name in moved else self.sign(name, message)
        signature = leaf_signature or sign(submit, leaf_message(file_hash))
        leaf = leaf_hash(file_hash, signature, self.key_hash(submit))
        if path is None:
            leaves = [sha256(b"\0", b"another entry %d" % at) for at in range(size)]
            leaves[index] = leaf
            path, root = tree_path(index, leaves), tree_root(leaves)
        else:
            root = root_from(leaf, index, size, path)
        head = tree_head(self.key_hash(log), size, root)
        text = (f"version=2\nlog={self.key_hash(log).hex()}\nleaf={self.key_hash(submit).hex()} {signature.hex()}\n\n"
                f"size={size}\nroot_hash={root.hex()}\nsignature={sign(log, head).hex()}\n")
        for name, time in seen:
            text += f"cosignature={self.key_hash(name).hex()} {time} {sign(name, cosigned(time, head)).hex()}\n"
        if size > 1:
            text += f"\nleaf_index={index}\n" + "".join(f"node_hash={node.hex()}\n" for node in path)
        return text

def files():
    """The files the vectors are about: this copy, the other edition and a data pack, a line of text each."""
    return {"this.bin": b"this copy\n", "other.bin": b"the other edition\n", "pack.bin": b"a data pack\n"}


def changed(text, start, offset=0):
    """[text] with the hex digit [offset] after the first [start] changed."""
    at = text.index(start) + len(start) + offset
    return text[:at] + ("0" if text[at] != "0" else "1") + text[at + 1:]


def proofs():
    """Each proof by its name. What each is for, and what it must give, expected.tsv says."""
    made, made_files = Made(), files()
    this, other, pack = (sha256(made_files[name]) for name in ("this.bin", "other.bin", "pack.bin"))
    out = {}
    for size in (1, 2, 3, 4, 5, 7, 8, 9, 15, 16, 17, 127, 128, 129):
        for index in sorted({0, size // 2, size - 1}):
            out[f"tree-{size}-{index}"] = made.proof(this, size, index)
    for name, size, index in (("32", 1 << 32, 5), ("62", 1 << 62, (1 << 61) + 3), ("63", (1 << 63) - 1, 0), ("63-last", (1 << 63) - 1, (1 << 63) - 2)):
        path = [sha256(b"a node %d" % at) for at in range(path_length(index, size))]
        out[f"tree-2-to-{name}"] = made.proof(this, size, index, path=path)

    good = made.proof(this)
    lines = good.splitlines()
    lines_of = lambda start: [at for at, line in enumerate(lines) if line.startswith(start)]
    joined = lambda some: "".join(line + "\n" for line in some)
    out["for-other"], out["for-pack"] = made.proof(other), made.proof(pack)

    # The quorum and the time that is told.
    out["seen-three"] = made.proof(this, seen=(("w3", T3), ("w1", T1), ("w2", T2)))
    out["seen-same-time"] = made.proof(this, seen=(("w1", T1), ("w2", T1), ("w3", T1)))
    out["seen-one"] = made.proof(this, seen=(("w1", T1),))
    out["seen-none"] = made.proof(this, seen=())
    out["seen-by-strangers"] = made.proof(this, seen=(("w1", T1), ("stranger1", T1), ("stranger2", T2)))
    out["seen-with-strangers"] = made.proof(this, seen=(("stranger1", T1), ("w1", T2), ("stranger2", T2), ("w2", T3)))
    out["seen-early"] = made.proof(this, seen=(("w1", 0), ("w2", T2)))
    out["seen-no-date"] = made.proof(this, seen=(("w1", 0), ("w2", FIRST_TIME - 1)))
    out["seen-first-second"] = made.proof(this, seen=(("w1", 0), ("w2", FIRST_TIME)))
    out["seen-last-second"] = made.proof(this, seen=(("w1", T1), ("w2", LAST_TIME)))
    out["seen-after-the-last"] = made.proof(this, seen=(("w1", T1), ("w2", LAST_TIME + 1)))
    out["seen-far-off"] = made.proof(this, seen=(("w1", T1), ("w2", (1 << 63) - 1)))
    out["seen-nested"] = made.proof(this, seen=(("w1", T1), ("w4", T1), ("w5", T2), ("w3", T3)))
    out["seen-nested-half"] = made.proof(this, seen=(("w1", T1), ("w2", T1), ("w3", T1)))
    three = out["seen-three"]
    out["seen-one-not-valid"] = changed(three, f"cosignature={made.key_hash('w2').hex()} {T2} ")
    everyone = tuple((f"w{at}", T1) for at in range(1, 6))
    out["seen-by-all"] = made.proof(this, seen=everyone)
    crowd = [f"cosignature={sha256(b'a witness %d' % at).hex()} {T1} {'ab' * 64}" for at in range(63)]
    many = lines[:7] + lines_of_text(good, "cosignature=")
    out["seen-64"] = joined(many + crowd[:62] + lines[lines_of("cosignature=")[-1] + 1:])
    out["seen-65"] = joined(many + crowd[:63] + lines[lines_of("cosignature=")[-1] + 1:])

    # One byte changed in each field.
    out["byte-version"] = good.replace("version=2", "version=1")
    out["byte-log"] = changed(good, "log=")
    out["byte-key"] = changed(good, "leaf=")
    out["byte-leaf-signature"] = changed(good, "leaf=", 65)
    out["byte-size"] = good.replace("size=5", "size=6")
    out["byte-root"] = changed(good, "root_hash=")
    out["byte-signature"] = changed(good, "\nsignature=")
    out["byte-witness"] = changed(good, "cosignature=")
    out["byte-time"] = good.replace(str(T1), str(T1 + 1))
    out["byte-cosignature"] = changed(good, f"{T1} ")
    out["byte-index"] = good.replace("leaf_index=2", "leaf_index=3")
    out["byte-node"] = changed(good, "node_hash=")
    out["byte-last"] = good[:-2] + ("0" if good[-2] != "0" else "1") + "\n"

    # Signed by another key, a log not known, a signature with its R moved.
    out["by-another-key"] = made.proof(this, submit="other-submit")
    out["by-another-key-as-ours"] = made.proof(this, leaf_signature=made.sign("other-submit", leaf_message(this)))
    out["in-another-log"] = made.proof(this, log="other-log")
    out["moved-leaf"] = made.proof(this, moved=("submit",))
    out["moved-log"] = made.proof(this, moved=("log",))
    out["moved-witness"] = made.proof(this, moved=("w2",))

    # The way up the tree.
    out["path-cut"] = joined(lines[:-1])
    out["path-longer"] = good + lines[-1] + "\n"
    out["path-reordered"] = joined(lines[:-2] + [lines[-1], lines[-2]])
    out["path-index-is-size"] = good.replace("leaf_index=2", "leaf_index=5")
    out["path-64"] = joined(lines[:lines_of("node_hash=")[0]] + [lines[-1]] * 64)
    out["path-none"] = joined(lines[:lines_of("node_hash=")[0]])
    one = made.proof(this, 1, 0)
    out["one-with-path"] = one + "\nleaf_index=0\n" + lines[-1] + "\n"
    out["one-with-empty-line"] = one + "\n"
    out["two-without-path"] = made.proof(this, 2, 0).split("\nleaf_index=")[0]
    out["size-0"] = one.replace("size=1\n", "size=0\n")

    # The grammar.
    witness = lines[lines_of("cosignature=")[0]]
    out["upper-hex"] = re.sub(r"[0-9a-f]{64,}", lambda digits: digits[0].upper(), good)
    out["twice-witness"] = good.replace(witness + "\n", witness + "\n" + witness + "\n")
    out["twice-stranger"] = joined(many + [crowd[0], crowd[0]] + lines[lines_of("cosignature=")[-1] + 1:])
    out["twice-leaf"] = good.replace(lines[2] + "\n", lines[2] + "\n" + lines[2] + "\n")
    out["order-of-lines"] = joined(lines[:4] + [lines[5], lines[4]] + lines[6:])
    out["no-leaf"] = joined(lines[:2] + lines[3:])
    out["no-empty-line"] = joined(lines[:3] + lines[4:])
    out["two-empty-lines"] = joined(lines[:4] + [""] + lines[4:])
    out["crlf"] = good.replace("\n", "\r\n")
    out["cr-once"] = good.replace("size=5\n", "size=5\r\n")
    out["no-last-line-end"] = good[:-1]
    out["line-after"] = good + "\n"
    out["text-after"] = good + "more"
    out["mark-before"] = "\ufeff" + good
    out["space-before"] = " " + good
    out["space-after"] = good.replace("size=5\n", "size=5 \n")
    out["space-twice"] = good.replace(f" {T1} ", f"  {T1} ")
    out["tab-between"] = good.replace(f" {T1} ", f"\t{T1} ")
    out["zero-byte"] = good.replace("size=5\n", "size=5\0\n")
    out["number-zero-first"] = good.replace("size=5", "size=05")
    out["number-index-zero-first"] = good.replace("leaf_index=2", "leaf_index=02")
    out["number-time-zero-first"] = good.replace(f" {T1} ", f" 0{T1} ")
    out["number-plus"] = good.replace("size=5", "size=+5")
    out["number-empty"] = good.replace("size=5", "size=")
    out["number-2-to-63"] = good.replace("size=5", f"size={1 << 63}")
    out["number-2-to-64-and-5"] = good.replace("size=5", f"size={(1 << 64) + 5}")
    out["number-time-2-to-63"] = good.replace(f" {T1} ", f" {1 << 63} ")
    out["hex-short"] = good.replace(lines[5], lines[5][:-1])
    out["hex-long"] = good.replace(lines[5], lines[5] + "0")
    out["hex-two-more"] = good.replace(lines[5], lines[5] + "00")
    out["field-more"] = good.replace(lines[2], lines[2] + " 00")
    out["hex-letter"] = good.replace(lines[5], lines[5][:-1] + "g")
    out["hex-short-signature"] = good.replace(lines[6], lines[6][:-2])
    out["empty"] = ""
    out["version-3"] = good.replace("version=2", "version=3")
    out["version-03"] = good.replace("version=2", "version=03")
    out["other-form"] = "c2sp.org/tlog-proof@v1\n" + good
    # Whole by the text, and over the project's own limit of 16,384 bytes.
    long = made.proof(this, 1 << 62, (1 << 61) + 3, path=[sha256(b"a node %d" % at) for at in range(62)]).splitlines()
    end = [at for at, line in enumerate(long) if line.startswith("cosignature=")][-1] + 1
    out["too-long"] = joined(long[:end] + crowd[:62] + long[end:])
    return {name: text.encode() for name, text in out.items()}


def lines_of_text(text, start):
    return [line for line in text.splitlines() if line.startswith(start)]


def policies():
    """Each policy by its name; policies.tsv says what each must give."""
    made = Made()
    key = lambda name: made.keys[name][1].hex()
    log = f"log {key('log')} https://record.example\n"
    witness = {at: f"witness w{at} {key(f'w{at}')}\n" for at in range(1, 6)}
    three = witness[1] + witness[2] + witness[3]
    test = log + three + "group two-of-three 2 w1 w2 w3\nquorum two-of-three\n"
    raw = lambda at: sha256(b"a key %d" % at)
    # Points are half of all numbers: made-up keys that are one.
    points = [raw(at).hex() for at in range(400) if usable(raw(at))]
    out = {
        "nested": log + "".join(witness.values()) + "group a 2 w1 w2 w3\ngroup b any w4 w5\ngroup both all a b\nquorum both\n",
        "all": log + three + "group each all w1 w2 w3\nquorum each\n",
        "written-freely": "# A comment\n \t# another, \u00e9\n\n" + log.replace(" ", " \t ", 1).replace(key("log"), key("log").upper())
        + "\twitness \u212a " + key("w1") + " https://one.example \n" + witness[2] + "group g 2 w2 \u212a\nquorum g\n" + witness[3],
        "no-address": test.replace(" https://record.example", ""),
        "two-logs": test + f"log {key('other-log')}\n",
        "log-is-a-witness": test + f"witness also {key('log')}\n",
        "32-of-each": "".join(f"log {point}\n" for point in points[:31]) + log + three + "".join(f"witness p{at} {points[at]}\n" for at in range(29))
        + "group two-of-three 2 w1 w2 w3\n" + "".join(f"group g{at} any p{at}\n" for at in range(29)) + "group last any g1\ngroup last2 any g2\nquorum two-of-three\n",
        # Refused.
        "33-logs": test + "".join(f"log {point}\n" for point in points[:32]),
        "33-witnesses": test + "".join(f"witness p{at} {points[at]}\n" for at in range(30)),
        "33-groups": test + "".join(f"witness p{at} {points[at]}\n" for at in range(29)) + "".join(f"group g{at} any p{at}\n" for at in range(29)) + "group h any g1\ngroup i any g2\ngroup j any g3\n",
        "too-long": test + "#" + "x" * MAX_POLICY_BYTES + "\n",
        "crlf": test.replace("\n", "\r\n"),
        "no-last-line-end": test[:-1],
        "threshold-02": test.replace(" 2 w1", " 02 w1"),
        "threshold-plus": test.replace(" 2 w1", " +2 w1"),
        "threshold-0": test.replace(" 2 w1", " 0 w1"),
        "threshold-0-inside": log + three + "group nobody 0 w3\ngroup each all nobody w1 w2\nquorum each\n",
        "threshold-4": test.replace(" 2 w1", " 4 w1"),
        "threshold-word": test.replace(" 2 w1", " most w1"),
        "quorum-none": log + three + "quorum none\n",
        "quorum-one": log + three + "quorum w1\n",
        "quorum-any": test.replace(" 2 w1", " any w1"),
        "quorum-one-through-groups": log + "".join(witness.values()) + "group a 2 w1 w2 w3\ngroup b any w4 w5\ngroup one 1 a b\nquorum one\n",
        "no-quorum": test.replace("quorum two-of-three\n", ""),
        "two-quorums": test + "quorum two-of-three\n",
        "quorum-before": log + three + "quorum two-of-three\ngroup two-of-three 2 w1 w2 w3\n",
        "log-twice": test + log,
        "witness-twice": test + witness[1].replace("w1", "again"),
        "name-twice": test + witness[4].replace("w4", "w1"),
        "name-of-group-twice": test.replace("quorum", "group w1 any w2\nquorum"),
        "name-none": test + witness[4].replace("w4", "none"),
        "member-twice": test.replace("2 w1 w2 w3", "2 w1 w2 w2"),
        "member-of-two": test.replace("quorum", "group more any w1\nquorum"),
        "member-unknown": test.replace("w1 w2 w3", "w1 w2 w9"),
        "member-later": log + witness[1] + witness[2] + "group g 2 w1 w2 w3\nquorum g\n" + witness[3],
        "member-none": test.replace("w1 w2 w3", "w1 w2 none"),
        "vkey": log.replace(key("log"), "record.example+0ec7e168+" + base64.b64encode(b"\1" + made.keys["log"][1]).decode()) + test.split("\n", 1)[1],
        "control-character": test.replace("https", "ht\x01tps"),
        "delete-character": test.replace("https", "ht\x7ftps"),
        "word-unknown": test + "monitor w1\n",
        "word-too-many": test.replace("quorum two-of-three", "quorum two-of-three w1"),
        "key-short": test.replace(key("w3"), key("w3")[:-2]),
        "key-small-order": test.replace(key("w3"), "ec" + "ff" * 30 + "7f"),
        "key-not-canonical": test.replace(key("w3"), "f0" + "ff" * 30 + "7f"),
        "empty": "",
    }
    return {name: text.encode() for name, text in out.items()} | {"test": test.encode(), "sigsum-go": (
        "# The log and the witness of sigsum-go's own test proof, and one witness more: the project asks for two.\n"
        "log ac26c0a855ac451a6539478e1a160388f024b385f1363efcda470170076c01e5 https://example.org\n"
        f"witness theirs cbe357e6b464049e703b7be6c89201193acc2a18c095b0691aaf50b9b1e1578a\n{witness[1]}"
        "group both all theirs w1\nquorum both\n").encode()}


def read_table(path, columns):
    rows = []
    for line in path.read_text().splitlines():
        if line and not line.startswith("#"):
            fields = line.split("\t")
            if len(fields) != columns:
                sys.exit(f"{path.name}: {len(fields)} columns for {columns}: {line[:80]}")
            rows.append(fields)
    return rows


def write_vectors():
    for folder, wanted in (("proofs", {f"{name}.proof": text for name, text in proofs().items()}),
                           ("policies", {f"{name}.txt": text for name, text in policies().items()}), ("files", files())):
        (VECTORS / folder).mkdir(parents=True, exist_ok=True)
        for name, content in wanted.items():
            (VECTORS / folder / name).write_bytes(content)
    TEST_POLICY.write_bytes(TEST_POLICY_HEAD + policies()["test"])


TEST_POLICY_HEAD = b"""# SPDX-License-Identifier: CC0-1.0
# The made-up log that debug builds trust, with public, thrown-away keys (scripts/testdata/README.md).
"""


def policy_of(name):
    """A policy a row names: a vector's, sigsum-go's own test's, or the one the app carries."""
    if name == "sigsum-generic-2025-1":
        return (ROOT / "data/transparency/policy-sigsum-generic-2025-1.txt").read_bytes()
    return (VECTORS / "policies" / f"{name}.txt").read_bytes()


def file_hash_of(name):
    return bytes.fromhex(name) if re.fullmatch(r"[0-9a-f]{64}", name) else sha256((VECTORS / "files" / name).read_bytes())


def self_test():
    failures = []

    def expect(what, wanted, got):
        if wanted != got:
            failures.append(f"{what}: expected {wanted}, got {got}")

    # The way up a tree, against the definition, for every entry of every size to 70, and the wrong paths beside each.
    for size in range(1, 71):
        leaves = [sha256(b"\0", bytes([at])) for at in range(size)]
        root = tree_root(leaves)
        for index in range(size):
            path = tree_path(index, leaves)
            expect(f"tree {size}, {index}: length", path_length(index, size), len(path))
            expect(f"tree {size}, {index}", root, root_from(leaves[index], index, size, path))
            for wrong in ([path[:-1]] if path else []) + [path + [root]]:
                expect(f"tree {size}, {index}: a path of {len(wrong)}", False, root_from(leaves[index], index, size, wrong) == root)

    # log.md's own example of an entry: its signature is over the hash of the message.
    message, signature, key = (bytes.fromhex(digits) for digits in (
        "50d858e0985ecc7f60418aaf0cc5ab587f42c2570a884095a9e8ccacd0f6545c",
        "510567c6349bb92984b480c43dd6e818d46578e9f4d6a69d8bac7b209463cc965129ff4776d1dc882e9963087de0d2bc57568a76b7bfe4569fac80512e70bb09",
        "a9e92dedad449c12e59ef2a1fb272efd3e8a9d69e8c632d29f50dff603687925"))
    expect("log.md's example", True, OPENSSL.verify(key, leaf_message(message), signature))

    made = Made()
    for name, (seed, public) in made.keys.items():
        expect(f"the key {name}", True, OPENSSL.verify(public, b"x", OPENSSL.sign(seed, b"x")) and usable(public))

    # The files are what this script makes, and each has its row.
    known = {path.name[:-len(".proof")]: path.read_bytes() for path in (VECTORS / "proofs").glob("*.proof")}
    outside = {"sigsum-go"}
    for name, text in proofs().items():
        expect(f"{name}.proof is as --vectors writes it", True, known.get(name) == text)
    rows = read_table(VECTORS / "expected.tsv", 11)
    expect("each proof has a row, and each row a proof", sorted(known), sorted({row[0] for row in rows}))
    expect("each proof is made here or named as another's", sorted(known), sorted(set(proofs()) | outside))
    known = {path.name[:-len(".txt")]: path.read_bytes() for path in (VECTORS / "policies").glob("*.txt")}
    for name, text in policies().items():
        expect(f"{name}.txt is as --vectors writes it", True, known.get(name) == text)
    expect("the debug builds' policy", TEST_POLICY_HEAD + policies()["test"], TEST_POLICY.read_bytes())
    wanted = read_table(VECTORS / "policies.tsv", 4)
    expect("each policy has a row, and each row a policy", sorted(known), sorted(row[0] for row in wanted))

    # This reading, held to what the tables say.
    for name, verdict, _, _ in wanted:
        try:
            Policy(known[name])
            got = "READ"
        except Refused:
            got = "REFUSED"
        expect(f"policy {name}", verdict, got)
    for row in rows:
        name, asked, keys, about = row[:4]
        held = [(Policy(policy_of(one.split("@")[0])), int(one.split("@")[1]) if "@" in one else None) for one in asked.split(",")]
        keys = [made.keys[one][1] if one in made.keys else bytes.fromhex(one) for one in keys.split(",")]
        try:
            file, _, policy, time, count = verify((VECTORS / "proofs" / f"{name}.proof").read_bytes(), [file_hash_of(one) for one in about.split(",")], keys, held)
            got = ["OK", str(file), str(policy), str(time or "-"), str(count)]
        except Refused as refused:
            got = [str(refused), "-", "-", "-", "-"]
        if row[9] == "moved":
            # OpenSSL, like Go, compares R's bytes: this reading refuses what the engine takes, and that is the difference.
            expect(f"{name} is taken by the engine alone", ("OK", True), (row[4], got[0] != "OK"))
        else:
            expect(f"{name} under {asked}", row[4:9], got)
    for failure in failures:
        print(f"sigsum_ref.py: {failure}", file=sys.stderr)
    if failures:
        sys.exit(1)
    print(f"ok: a second reading of {len(rows)} proofs and {len(wanted)} policies agrees with the tables")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    what = parser.add_mutually_exclusive_group(required=True)
    what.add_argument("--self-test", action="store_true")
    what.add_argument("--vectors", action="store_true")
    what.add_argument("--prove", metavar="FILE")
    what.add_argument("--verify", metavar="PROOF")
    parser.add_argument("--time", type=int, default=T1)
    parser.add_argument("--policy", type=pathlib.Path)
    parser.add_argument("--key", action="append", default=[])
    parser.add_argument("file", nargs="?", type=pathlib.Path)
    args = parser.parse_args()
    if args.self_test:
        self_test()
    elif args.vectors:
        write_vectors()
    elif args.prove:
        file_hash = sha256(pathlib.Path(args.prove).read_bytes())
        sys.stdout.write(Made().proof(file_hash, 9, 4, seen=(("w1", args.time), ("w3", args.time + 60))))
    else:
        if not (args.policy and args.key and args.file):
            parser.error("--verify needs --policy, --key and a file")
        try:
            found = verify(pathlib.Path(args.verify).read_bytes(), [sha256(args.file.read_bytes())],
                           [bytes.fromhex(key) for key in args.key], [(Policy(args.policy.read_bytes()), None)])
        except Refused as refused:
            sys.exit(f"refused: {refused}")
        print(f"ok: seen by {found[4]} witnesses by {found[3] or 'no date'}")


if __name__ == "__main__":
    main()
