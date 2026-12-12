# The pure helpers of lab/run.sh (ADR 0048; M1's pre-registration), which lab/gaps-tools/test-shell.sh tests apart
# from any emulator. Sourced, not executed; lab/run.sh copies it with itself into the run's tools.

# The boots' observers, comma-separated, for the plan $1 (advanced, reference, both or none) and $2 boots. "both"
# follows the order A, R, R, A, A, R, R, A, ... (Advanced first), so that a drift over the run's hours (the
# computer's warmth, its other load) weighs on both observers alike, which A, R, A, R would not.
observer_plan() {
    local plan=$1 boots=$2 i who out=""
    for i in $(seq 1 "$boots"); do
        case $plan in
            both) case $(((i - 1) % 4)) in 0 | 3) who=advanced ;; *) who=reference ;; esac ;;
            *) who=$plan ;;
        esac
        out="${out:+$out,}$who"
    done
    echo "$out"
}

# The network of the connected VPN, its netId, from `dumpsys connectivity` on stdin: the number in "network{N}" on the
# line of a NetworkAgentInfo whose ni is a VPN's. Android 12 and later print "NetworkAgentInfo{network{N}  handle{..}
# ni{VPN CONNECTED ...}", Android 10 and 11 "NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTED/CONNECTED]}
# network{N} ...": "network{N}" is matched anywhere on that line, the first one. Nothing when no VPN is listed.
vpn_netid() {
    awk '/NetworkAgentInfo/ && /ni *\{ *(VPN |\[type: VPN)/ {
        if (match($0, /network *\{ *[0-9]+ *\}/)) {
            s = substr($0, RSTART, RLENGTH)
            gsub(/[^0-9]/, "", s)
            print s
            exit
        }
    }'
}

# The flows on stdin (the observer's dump lines: protocol app destination uid ...), read once or several times over a
# window, that are new against the file $1 (the flows listed before the window): those whose identity, the protocol,
# app address and destination, $1 does not list, each once, as the latest read lists it. A flow whose outcome or count
# changed over the window is the same flow, not a new one. Sorted, so that two windows compare line by line.
new_flows() {
    # By the file's name, not NR == FNR, which an empty first file would make true for every line of the second.
    awk 'FILENAME == ARGV[1] { if (NF >= 3) old[$1 " " $2 " " $3] = 1; next }
        NF >= 3 && !(($1 " " $2 " " $3) in old) { last[$1 " " $2 " " $3] = $0 }
        END { for (id in last) print last[id] }' "$1" - | LC_ALL=C sort
}

# True when the quiet gate's sample $1 ("load=<l> other=<p>%") is within its thresholds: the one-minute load at most
# 2.0, which counts only when $2 is "load", and the others' use at most 100 % of one thread.
quiet_within() {
    awk -v sample="$1" -v with="$2" 'BEGIN {
        split(sample, f, /[ =%]+/); load = f[2] + 0; other = f[4] + 0
        exit !((with != "load" || load <= 2.0) && other <= 100) }'
}

# The package of the activity on top of the screen, from `dumpsys activity activities` on stdin: topResumedActivity
# from Android 12, mResumedActivity before; the first such line. It stops reading there: give it the dump read whole
# (a here-string), never a pipe from adb, which pipefail would then fail.
resumed_package() {
    sed -n '/.*\(topResumedActivity=\|mResumedActivity: \)ActivityRecord{[^ ]* [^ ]* \([^ /]*\)\/.*/{s//\2/p;q}'
}

# "am start -W" through the adb $2 on the serial $3, with the rest of the arguments, bounded at $1 seconds. When the
# started screen's process ends before the screen is drawn, Android never answers and "am start -W" waits for ever
# (Android 10 on 2026-11-29: the probe instrumenting itself stopped its own process, and M1's queue waited 3 h 45 min).
# Its status is adb's, or 124 past the bound, with a line on stderr. adb reads /dev/null: under timeout it is not in
# the terminal's foreground group, and a read of the terminal would stop it; and a KILL follows 5 s after a TERM
# that adb ignores.
start_w_within() {
    local within=$1 adb=$2 serial=$3 code=0
    shift 3
    timeout -k 5 "$within" "$adb" -s "$serial" shell am start -W "$@" </dev/null || code=$?
    [ "$code" -ne 124 ] || echo "am start -W $* did not return within $within s" >&2
    return "$code"
}

# The VPN networks of `dumpsys connectivity` on stdin (M2's one-vpn): one line "netid=<n> state=<s> owner=<uid|->
# extra=<word|->" for each NetworkAgentInfo line whose ni is a VPN's, as Android 12 and later ("ni{VPN CONNECTED extra:
# ...}") and Android 10 and 11 ("ni{[type: VPN[], state: CONNECTED/CONNECTED, ... extra: ...]}") print it; the state is
# the first word of either; the owner is the capabilities' "OwnerUid: N", or Android 10's "EstablishingAppUid: N". A
# line listed twice in the dump is printed once. Nothing when no VPN is listed.
vpn_agents() {
    awk '/NetworkAgentInfo/ && /ni *\{ *(VPN |\[type: VPN)/ {
        netid = "-"; state = "-"; owner = "-"; extra = "-"
        if (match($0, /network *\{ *[0-9]+ *\}/)) { s = substr($0, RSTART, RLENGTH); gsub(/[^0-9]/, "", s); netid = s }
        if (match($0, /ni *\{ *VPN [A-Z_]+/)) { s = substr($0, RSTART, RLENGTH); sub(/.* /, "", s); state = s }
        else if (match($0, /state: *[A-Z_]+/)) { s = substr($0, RSTART, RLENGTH); sub(/state: */, "", s); state = s }
        if (match($0, /(OwnerUid|EstablishingAppUid): *[0-9]+/)) { s = substr($0, RSTART, RLENGTH); sub(/^[A-Za-z]*: */, "", s); owner = s }
        if (match($0, /extra: *[^ },]+/)) { s = substr($0, RSTART, RLENGTH); sub(/extra: */, "", s); sub(/\]+$/, "", s); if (s != "") extra = s }
        line = "netid=" netid " state=" state " owner=" owner " extra=" extra
        if (!(line in seen)) { seen[line] = 1; print line }
    }'
}

# Finds, in the uiautomator dump $2, what M2's one-vpn taps on Android's own VPN screens, and prints where:
#   gear LABEL      the gear of the row whose text is exactly LABEL (a VPN app's row on the VPN screen): the element
#                   whose resource-id ends in ":id/settings_button", or whose content-desc is "Settings", inside the
#                   smallest element that holds both it and the row's text; prints "x y", its centre
#   switch TITLE    the switch of the preference whose text is exactly TITLE: the checkable element inside the smallest
#                   element that holds both, or, where that element holds two checkables (the row and its switch),
#                   the one whose resource-id ends in ":id/switch_widget"; prints "<on|off> <enabled true|false> x y"
#   dialog          an AlertDialog's positive button (resource-id android:id/button1); prints "x y<TAB>title<TAB>message",
#                   the title and message as one line each ("-" for one not there), each found by its resource-id's
#                   own part, ":id/alertTitle" and ":id/message", whatever package it is under (Android's, Settings' or
#                   a support library's)
# Fails (status 1) when nothing is found, or when the element found would hold two preferences' titles
# (android:id/title) or two such targets: a tap never lands outside the row it was meant for.
ui_find() {
    python3 -I - "$@" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
what, path = sys.argv[1], sys.argv[2]
arg = sys.argv[3] if len(sys.argv) > 3 else ""
try:
    root = ET.parse(path).getroot()
except (ET.ParseError, OSError):
    sys.exit(1)
parent = {child: node for node in root.iter() for child in node}
def centre(node):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if not m:
        return None
    l, t, r, b = map(int, m.groups())
    return f"{(l + r) // 2} {(t + b) // 2}"
def ancestors(node):
    while node in parent:
        node = parent[node]
        yield node
def within(text, wanted):
    for node in root.iter("node"):
        if node.get("text") != text:
            continue
        for up in ancestors(node):
            # Past the row: an element that holds the titles of two preferences holds two rows.
            if sum(1 for n in up.iter("node") if n.get("resource-id") == "android:id/title") > 1:
                return None
            found = [n for n in up.iter("node") if wanted(n)]
            if len(found) == 1:
                return found[0]
            if found:
                # Two checkables, the row and its switch: the switch's own widget, if exactly one.
                widgets = [n for n in found if n.get("resource-id", "").endswith(":id/switch_widget")]
                return widgets[0] if len(found) == 2 and len(widgets) == 1 else None
    return None
if what == "gear":
    gear = within(arg, lambda n: n.get("resource-id", "").endswith(":id/settings_button") or n.get("content-desc") == "Settings")
    if gear is None or centre(gear) is None:
        sys.exit(1)
    print(centre(gear))
elif what == "switch":
    switch = within(arg, lambda n: n.get("checkable") == "true")
    if switch is None or centre(switch) is None:
        sys.exit(1)
    print(("on" if switch.get("checked") == "true" else "off"), switch.get("enabled", "true"), centre(switch))
elif what == "dialog":
    button = next((n for n in root.iter("node") if n.get("resource-id") == "android:id/button1"), None)
    if button is None or centre(button) is None:
        sys.exit(1)
    def text(own):
        node = next((n for n in root.iter("node") if n.get("resource-id", "").endswith(own) and (n.get("text") or "").strip()), None)
        return " ".join((node.get("text") or "").split()) if node is not None else ""
    print(centre(button) + "\t" + (text(":id/alertTitle") or "-") + "\t" + (text(":id/message") or "-"))
else:
    sys.exit(2)
PY
}

# Every content description of the screen, in order and once each, from the XML dumps given (M2's one-vpn): the icons
# that carry no text, as the status bar's VPN key and the shade's, which a screen reader reads by them.
ui_descs() {
    python3 -I - "$@" <<'PY'
import re, sys, html
seen = []
for name in sys.argv[1:]:
    for t in re.findall(r'content-desc="([^"]*)"', open(name, encoding="utf-8").read()):
        t = html.unescape(t).replace("\n", " ").strip()
        if t and t not in seen:
            seen.append(t)
if seen:
    print("\n".join(seen))
PY
}

# What Datapavan Advanced shows in the uiautomator dump $1 (M2's one-vpn, the part advanced), by the test tags its
# screens give as resource-ids: "onboarding=<yes|no> lock=<yes|no>", onboarding when one of its steps' pages is on the
# screen (setup-what, setup-profile, setup-retention, setup-tool, setup-start, setup-checklist), the lock when its gate
# asks for a code or to set one (lock-code, lock-open, lock-set-code, lock-set-again, lock-set-save, frozen). Fails
# (status 1) when the dump cannot be read.
advanced_screen() {
    python3 -I - "$@" <<'PY'
import sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except (ET.ParseError, OSError):
    sys.exit(1)
ids = {n.get("resource-id", "") for n in root.iter("node")}
onboarding = {"setup-what", "setup-profile", "setup-retention", "setup-tool", "setup-start", "setup-checklist"}
lock = {"lock-code", "lock-open", "lock-set-code", "lock-set-again", "lock-set-save", "frozen"}
print("onboarding=" + ("yes" if ids & onboarding else "no") + " lock=" + ("yes" if ids & lock else "no"))
PY
}

# The device's time in milliseconds of the UTC epoch, the clock of the apps' own "time=" (System.currentTimeMillis),
# from what `date +%s:%N` printed on the device ($1), as the start ($2 = start) or the end (end) of a step (M2's
# one-vpn): "<ms> res=ms"; where the device's date has no %N, whole seconds, the start at the second's first
# millisecond and the end at its last, "<ms> res=s"; "- res=none" when $1 holds no time.
device_ms() {
    local raw=${1//$'\r'/} s rest
    s=${raw%%:*}
    rest=${raw#*:}
    [[ $s =~ ^[0-9]{9,11}$ ]] || { echo "- res=none"; return 0; }
    if [[ $raw == *:* ]] && [[ $rest =~ ^[0-9]{9}$ ]]; then echo "$s${rest:0:3} res=ms"; return 0; fi
    [ "$2" = end ] && echo "${s}999 res=s" || echo "${s}000 res=s"
}

# The state of the screen capture $1, a PNG of `screencap -p` (M2's one-vpn): "empty" (no file, no bytes, or not a PNG
# that can be read), "black" (every pixel's colour 0, as Android gives a capture of a window that FLAG_SECURE protects,
# whatever its alpha), "black-but-bars" (black but for rows in the top and bottom tenth of the screen, where Android
# may draw its own status and navigation bars over that window), or "content"; and its size, "<state> bytes=<n>".
png_state() {
    python3 -I - "$1" <<'PY'
import struct, sys, zlib
path = sys.argv[1]
try:
    data = open(path, "rb").read()
except OSError:
    data = b""
def done(state):
    print(state + " bytes=" + str(len(data)))
    sys.exit(0)
if len(data) < 8 or data[:8] != b"\x89PNG\r\n\x1a\n":
    done("empty")
try:
    pos, idat, head = 8, b"", None
    while pos + 8 <= len(data):
        length, kind = struct.unpack(">I4s", data[pos:pos + 8])
        body = data[pos + 8:pos + 8 + length]
        if kind == b"IHDR":
            head = struct.unpack(">IIBBBBB", body)
        elif kind == b"IDAT":
            idat += body
        elif kind == b"IEND":
            break
        pos += 12 + length
    width, height, depth, colour, _, _, interlace = head
    channels = {0: 1, 2: 3, 4: 2, 6: 4}[colour]
    if depth != 8 or interlace != 0:
        done("content")
    raw = zlib.decompress(idat)
    stride = width * channels
    previous = bytearray(stride)
    pos = 0
    lit = []
    colours = channels if colour in (0, 2) else channels - 1
    for row in range(height):
        kind = raw[pos]
        line = bytearray(raw[pos + 1:pos + 1 + stride])
        pos += 1 + stride
        for i in range(stride if kind else 0):
            a = line[i - channels] if i >= channels else 0
            b = previous[i]
            c = previous[i - channels] if i >= channels else 0
            if kind == 1:
                line[i] = (line[i] + a) & 255
            elif kind == 2:
                line[i] = (line[i] + b) & 255
            elif kind == 3:
                line[i] = (line[i] + (a + b) // 2) & 255
            elif kind == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[i] = (line[i] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        if any(any(line[i:i + colours]) for i in range(0, stride, channels)):
            # A pixel of colour in the middle of the screen: the window's own content.
            if height * 0.1 <= row < height * 0.9:
                done("content")
            lit.append(row)
        previous = line
    done("black" if not lit else "black-but-bars")
except Exception:
    done("empty")
PY
}

# How the run's lines name a boot's observer (lab/run.sh's "== boot i of n, observed by ..."): Advanced, the reference
# observer, or for one-vpn's boots, which have none, "no observer".
observer_words() {
    case $1 in
        advanced) echo Advanced ;;
        reference) echo "the reference observer" ;;
        *) echo "no observer (the behaviour's VPNs are its fixtures)" ;;
    esac
}
