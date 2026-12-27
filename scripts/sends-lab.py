#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""What scripts/verify-sends.sh needs on this computer: a server that takes whatever comes, what a connection sends to it, and a
reader of the screen's sentences on it.

    python3 -I scripts/sends-lab.py sink LOG
    python3 -I scripts/sends-lab.py send BYTES NAME|- FILE
    python3 -I scripts/sends-lab.py says STRINGS_DIR STRING_NAME DUMP.xml...
    python3 -I scripts/sends-lab.py --self-test

`sink` listens on a free port of every address, prints "ready PORT", reads each connection to its end and answers nothing; each
is a line of LOG, the bytes that came. `send` writes BYTES bytes into FILE that begin with a TLS hello for NAME, or, for `-`,
hold none, so that the connection says no name; the engine reads the name from the hello, and nothing answers it. `says` finds
the network part's own string STRING_NAME in the texts of the dumps, whatever its amounts, and prints them as numbers, one
sentence a line: sizes in bytes (as Android writes them in English, SI units), counts as they are, "yes" for a sentence without any,
nothing and status 1 where no text of the dumps is that sentence.
"""
import pathlib
import re
import socket
import struct
import sys
import threading
import xml.etree.ElementTree as ET

UNITS = {"B": 1, "kB": 1_000, "MB": 1_000_000, "GB": 1_000_000_000}
SIZE = r"([0-9][0-9.,]*)[ \u00a0](B|kB|MB|GB)"
ISOLATES = dict.fromkeys(map(ord, "\u2066\u2067\u2068\u2069\u200e\u200f"))


def sink(log):
    listener = socket.create_server(("0.0.0.0", 0))
    print("ready", listener.getsockname()[1], flush=True)

    def take(connection):
        came = 0
        with connection:
            while True:
                try:
                    part = connection.recv(1 << 16)
                except OSError:
                    break
                if not part:
                    break
                came += len(part)
        with open(log, "a", encoding="utf-8") as out:
            print(came, file=out)

    while True:
        connection, _ = listener.accept()
        threading.Thread(target=take, args=(connection,), daemon=True).start()


def hello(name):
    """A TLS 1.2 hello whose server name is NAME, with the little else that makes it one."""
    host = name.encode("ascii")
    entry = b"\x00" + struct.pack(">H", len(host)) + host
    names = struct.pack(">H", len(entry)) + entry
    extensions = struct.pack(">HH", 0, len(names)) + names
    body = b"\x03\x03" + bytes(range(32)) + b"\x00" + b"\x00\x02\x13\x01" + b"\x01\x00" + struct.pack(">H", len(extensions)) + extensions
    message = b"\x01" + len(body).to_bytes(3, "big") + body
    return b"\x16\x03\x01" + struct.pack(">H", len(message)) + message


def sending(size, name):
    """SIZE bytes: the hello, then records of made-up data; or, with no name, bytes that no protocol begins with."""
    head = b"" if name == "-" else hello(name)
    if len(head) > size:
        raise SystemExit(f"{size} bytes do not hold the hello for {name}")
    return head + b"\xfe" * (size - len(head))


def words(folder, name):
    """The forms of the string or the plurals NAME in the folder's strings*.xml, as patterns of a whole text."""
    forms = []
    for path in sorted(pathlib.Path(folder).glob("strings*.xml")):
        for element in ET.parse(path).getroot():
            if element.get("name") != name:
                continue
            for text in [element] if element.tag == "string" else list(element):
                forms.append("".join(text.itertext()).replace("\\'", "'").replace('\\"', '"'))
    if not forms:
        raise SystemExit(f"no string {name} in {folder}")
    return [pattern(form) for form in dict.fromkeys(forms)]


def pattern(form):
    """A form as a pattern, its sizes and counts taken, its other values left out."""
    out = ""
    for part in re.split(r"(%[0-9]+\$[sd])", form):
        if re.fullmatch(r"%[0-9]+\$d", part):
            out += r"(?P<n>[0-9]+)" if "(?P<n>" not in out else r"[0-9]+"
        elif re.fullmatch(r"%[0-9]+\$s", part):
            out += r"(?:" + SIZE + r"|.+?)"
        else:
            out += re.escape(part)
    return re.compile(out)


def texts(path):
    found = []
    for node in ET.parse(path).getroot().iter("node"):
        for attribute in ("text", "content-desc"):
            value = (node.get(attribute) or "").translate(ISOLATES)
            if value:
                found.append(value)
    return found


def says(folder, name, paths):
    """Each different sentence of the dumps that is the string NAME, as its numbers."""
    forms = words(folder, name)
    said = []
    for text in dict.fromkeys(text for path in paths for text in texts(path)):
        for form in forms:
            match = form.fullmatch(text)
            if match is None:
                continue
            groups = list(match.groups())
            count = match.groupdict().get("n")
            values = [count] if count else []
            sizes = [g for i, g in enumerate(groups) if count is None or i != form.groupindex["n"] - 1]
            for number, unit in zip(sizes[::2], sizes[1::2]):
                if number:
                    values.append(str(round(float(number.replace(",", "")) * UNITS[unit])))
            said.append(" ".join(values) or "yes")
            break
    return said


def self_test():
    import tempfile

    with tempfile.TemporaryDirectory() as folder:
        folder = pathlib.Path(folder)
        (folder / "strings.xml").write_text(
            '<resources><string name="to">%1$s to analytics trackers</string><string name="today">Sent in the background today: %1$s.</string>'
            '<string name="mark">Marked today</string><string name="own">%1$s to trackers of the app\\\'s own company</string>'
            '<string name="at">The app was updated on %1$s.</string><plurals name="most">'
            '<item quantity="one">On %1$d day, at most %2$s in a day.</item><item quantity="other">On %1$d days, at most %2$s in a day.</item></plurals></resources>',
            encoding="utf-8")
        screen = ["12.00 kB to analytics trackers", "\u206812.00 kB\u2069 to trackers of the app's own company", "Marked today", "On 8 days, at most 1.50 MB in a day.",
                  "Sent in the background today: 1,234 B.", "The app was updated on Dec 27, 2026."]
        nodes = "".join(f'<node text="{t}" content-desc=""/>' for t in screen)
        dump = folder / "dump.xml"
        dump.write_text(f"<hierarchy>{nodes}</hierarchy>", encoding="utf-8")
        for name, want in (("to", ["12000"]), ("own", ["12000"]), ("mark", ["yes"]), ("most", ["8 1500000"]), ("today", ["1234"]), ("at", ["yes"])):
            assert says(folder, name, [dump, dump]) == want, (name, says(folder, name, [dump, dump]))
        dump.write_text('<hierarchy><node text="Marked today and more" content-desc=""/></hierarchy>', encoding="utf-8")
        assert says(folder, "mark", [dump]) == []
    first = sending(500, "api.mixpanel.com")
    assert len(first) == 500 and first[:3] == b"\x16\x03\x01" and b"api.mixpanel.com" in first
    record = struct.unpack(">H", first[3:5])[0]
    assert int.from_bytes(first[6:9], "big") == record - 4 and first[5 + record:] == b"\xfe" * (500 - 5 - record)
    assert sending(7, "-") == b"\xfe" * 7
    print("sends-lab.py: self-test passed")


def main(args):
    if args == ["--self-test"]:
        return self_test()
    if len(args) == 2 and args[0] == "sink":
        return sink(args[1])
    if len(args) == 4 and args[0] == "send":
        return pathlib.Path(args[3]).write_bytes(sending(int(args[1]), args[2])) and None
    if len(args) >= 4 and args[0] == "says":
        said = says(args[1], args[2], args[3:])
        print("\n".join(said))
        return None if said else 1
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
