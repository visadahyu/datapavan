# The pure helpers of lab/run.sh and lab/run-phone.sh (ADR 0048; M1's pre-registration), which lab/gaps-tools/test-shell.sh tests apart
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

# --- facts read of a device ------------------------------------------------------------------------------------------------
# Each reads one answer of the device on stdin and prints one fact of it: its value; "unread" when what the fact stands in is
# missing or of another shape; and "none" only when the list was read and holds no such entry. A caller whose read failed
# passes nothing on, which reads as unread. Since 2026-12-22: before, a line that was not found gave none, off or 0.

# A property ($1: the extended regular expression of its whole value).
fact_word() {
    local value
    IFS= read -r value || true
    value=${value%$'\r'}
    if [[ $value =~ ^($1)$ ]]; then echo "$value"; else echo unread; fi
}
# The packages whose name is $1 (an extended regular expression, its dots in brackets) and their version codes, "name@code" a line in the list's
# order, from "pm list packages --show-versioncode". Of a list of the APEX packages alone, $2 is ro.apex.updatable: a device
# that says "false" has none, and its list is empty; any other empty list was not read.
fact_packages() {
    awk -v want="^($1)\$" -v updatable="${2:--}" '
        { sub(/\r$/, "") }
        /^[ \t]*$/ { next }
        !/^package:[A-Za-z0-9_.]+ versionCode:[0-9]+$/ { strange = 1; next }
        {
            listed = 1
            name = substr($1, 9)
            if (name ~ want) { found = 1; print name "@" substr($2, 13) }
        }
        END { if (!found) print (strange || !listed && updatable != "false" ? "unread" : "none") }'
}
# The Google Play system update's month, from "dumpsys package com.google.android.modulemetadata": none on a device without that
# package, which Android says in words.
fact_play_update() {
    awk '
        { sub(/\r$/, "") }
        month == "" && /^ *versionName=[0-9][0-9][0-9][0-9]-[0-9][0-9]([^0-9]|$)/ { month = substr($0, index($0, "=") + 1, 7) }
        /^ *Unable to find package: com\.google\.android\.modulemetadata *$/ { absent = 1 }
        END { print (month != "" ? month : absent ? "none" : "unread") }'
}
# The one-minute load, from /proc/loadavg.
fact_load() {
    awk 'NR == 1 && $1 ~ /^[0-9]+\.[0-9]+$/ && $2 ~ /^[0-9]+\.[0-9]+$/ { load = $1 } END { print (load == "" ? "unread" : load) }'
}
# The battery's level in percent and its temperature in degrees, "<level> <temperature>", from "dumpsys battery".
fact_battery() {
    awk '
        { sub(/\r$/, "") }
        level == "" && /^ *level: *[0-9]+ *$/ && $2 <= 100 { level = $2 }
        warmth == "" && /^ *temperature: *-?[0-9]+ *$/ { warmth = $2 / 10 }
        END { print (level == "" ? "unread" : level), (warmth == "" ? "unread" : warmth) }'
}
# Whether the screen is on, from "dumpsys power": Android writes "mWakefulness=Awake", One UI "getWakefulnessLocked()=Awake". Unread
# where neither stands, holds a word that is not Android's, or the two disagree.
fact_screen() {
    awk '
        { sub(/\r$/, "") }
        /^ *(mWakefulness|getWakefulnessLocked\(\))=/ {
            word = $0
            sub(/^[^=]*=/, "", word)
            sub(/ .*/, "", word)
            state = word == "Awake" ? "on" : word ~ /^(Asleep|Dozing|Dreaming)$/ ? "off" : "unread"
            if (screen == "") screen = state; else if (screen != state) screen = "unread"
        }
        END { print (screen == "" ? "unread" : screen) }'
}
# The thermal status, 0 to 6, from "dumpsys thermalservice".
fact_thermal() {
    awk '{ sub(/\r$/, "") } status == "" && /^ *Thermal Status: *[0-6] *$/ { status = $NF } END { print (status == "" ? "unread" : status) }'
}
# One UI's version, from ro.build.version.oneui ($1) or, where the phone does not name it, ro.build.version.sep ($2), its platform's,
# which is 90000 above. A property that is not set answers nothing, as a read that failed does: so none is said only where the
# phone's maker, a property that every phone has ($3, as fact_word gave it), was read by the same way, and neither names a
# version (a platform of 90000 is older than One UI). A caller whose read of a property failed gives "unread" in its place.
fact_one_ui() {
    local v patch
    if [[ $1 =~ ^[0-9]{5,6}$ ]]; then
        v=$((10#$1))
    elif [ -n "$1" ]; then
        echo unread
        return 0
    elif [[ $2 =~ ^[0-9]{5,6}$ ]]; then
        v=$((10#$2 - 90000))
    elif [ -z "$2" ] && [ "$3" != unread ]; then
        v=0
    else
        echo unread
        return 0
    fi
    if [ "$v" -le 0 ]; then echo none; return 0; fi
    if [ "$v" -lt 10000 ]; then echo unread; return 0; fi
    patch=$((v % 100))
    echo "One UI $((v / 10000)).$((v / 100 % 100))$([ "$patch" -eq 0 ] || echo ".$patch")"
}
FINGERPRINT_SHAPE='[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+:[a-z]+/[a-z,-]+'
DATE_SHAPE='[0-9]{4}-[0-9]{2}-[0-9]{2}'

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

# True when the quiet gate's reading $1 is within its threshold (M1's pre-registration, corrected 2026-12-21): its
# "cores=<p>%", the use of every process but the emulator on the emulator's CPUs since the gate's last check, as a
# share of one thread, at most 100 %. A reading without that number (none yet, "-", or "none") is never within it.
QUIET_CORES_MAX=100
quiet_within() {
    awk -v sample="$1" -v max="$QUIET_CORES_MAX" 'BEGIN {
        n = split(sample, f, / +/)
        for (i = 1; i <= n; i++) if (f[i] ~ /^cores=[0-9]+(\.[0-9]+)?%$/) { v = f[i]; sub(/^cores=/, "", v); sub(/%$/, "", v); found = 1 }
        exit !(found && v + 0 <= max + 0) }'
}

# The gate's reading of the others on the emulator's CPUs: the CPUs of the list $2 ("8-11,20-23"), every column of
# their use in /proc/stat (user, nice, system, irq, softirq, steal; guest time is inside user), less the use of the
# emulator's own cgroup $1 (its cpu.stat usage_usec, every thread of the scope, which runs on those CPUs alone), from
# the last reading, which the state file $3 keeps, to this one, over the time between them. It prints
# "cores=<p>% span=<s>s": the others' use as a share of one thread (never below 0), and the seconds read; "cores=-
# span=-" at the first reading (no state yet); "cores=none" when the cgroup or /proc/stat cannot be read or no time
# passed. The tests give their own /proc (GAPS_QUIET_PROC) and clock (GAPS_QUIET_NOW, seconds).
quiet_others_of() {
    python3 -I - "$1" "$2" "$3" <<'PY'
import os, sys, time
scope, cpus, state = sys.argv[1], sys.argv[2], sys.argv[3]
proc = os.environ.get("GAPS_QUIET_PROC", "/proc")
now_s = float(os.environ.get("GAPS_QUIET_NOW") or time.monotonic())
def expand(text):
    out = set()
    for part in text.strip().split(","):
        if part:
            a, _, b = part.partition("-")
            out.update(range(int(a), int(b or a) + 1))
    return out
want = expand(cpus)
ticks = os.sysconf("SC_CLK_TCK")
try:
    busy = 0
    seen = set()
    with open(f"{proc}/stat") as f:
        for line in f:
            k = line.split()
            if k[0].startswith("cpu") and k[0] != "cpu" and int(k[0][3:]) in want:
                v = [int(x) for x in k[1:9]]
                busy += v[0] + v[1] + v[2] + v[5] + v[6] + v[7]
                seen.add(int(k[0][3:]))
    if not want or seen != want:
        raise ValueError("a CPU of the list is not in /proc/stat")
    with open(f"{scope}/cpu.stat") as f:
        own = next(int(l.split()[1]) for l in f if l.startswith("usage_usec "))
except (OSError, ValueError, StopIteration, IndexError):
    print("cores=none")
    sys.exit(0)
busy_us = busy * 1_000_000 // ticks
try:
    with open(state) as f:
        last_s, last_busy, last_own = f.read().split()
    last = (float(last_s), int(last_busy), int(last_own))
except (OSError, ValueError):
    last = None
with open(state, "w") as f:
    f.write(f"{now_s} {busy_us} {own}\n")
if last is None:
    print("cores=- span=-")
    sys.exit(0)
span = now_s - last[0]
if span <= 0:
    print("cores=none")
    sys.exit(0)
others = max(0, (busy_us - last[1]) - (own - last[2]))
print(f"cores={100 * others / 1e6 / span:.1f}% span={span:.1f}s")
PY
}

# A reading recorded beside the gate: the emulator's threads, those of the cgroup $1 (its scope; its cgroup.threads),
# each thread's time on a CPU and time runnable but waiting for one (the kernel's /proc/<tid>/schedstat), from the last
# reading, which the state file $2 keeps, to this one: a thread new since then counts from its start, a thread whose
# counters went down (its number used again) is left out, and a thread gone since then is lost. It prints
# "wait=<p>% run=<s>s threads=<n>": the waiting share of that runnable time, the runnable time in seconds, and the
# threads counted; "wait=- ..." at the first reading (no state yet); "wait=none" when the cgroup has no thread or
# cannot be read, when no thread counts, or when no runnable time passed. The tests give their own /proc
# (GAPS_QUIET_PROC).
quiet_wait_of() {
    python3 -I - "$1" "$2" <<'PY'
import os, sys
scope, state = sys.argv[1], sys.argv[2]
proc = os.environ.get("GAPS_QUIET_PROC", "/proc")
try:
    with open(f"{scope}/cgroup.threads") as f:
        tids = [int(x) for x in f.read().split()]
except (OSError, ValueError):
    tids = []
now = {}
for tid in tids:
    try:
        with open(f"{proc}/{tid}/schedstat") as f:
            on_cpu, waiting = (int(x) for x in f.read().split()[:2])
    except (OSError, ValueError):
        continue
    now[tid] = (on_cpu, waiting)
if not now:
    print("wait=none")
    sys.exit(0)
last = {}
try:
    with open(state) as f:
        for line in f:
            tid, on_cpu, waiting = (int(x) for x in line.split())
            last[tid] = (on_cpu, waiting)
    first = False
except OSError:
    first = True
with open(state, "w") as f:
    for tid, (on_cpu, waiting) in sorted(now.items()):
        f.write(f"{tid} {on_cpu} {waiting}\n")
if first:
    print(f"wait=- run=- threads={len(now)}")
    sys.exit(0)
deltas = []
for t, (c, w) in now.items():
    c0, w0 = last.get(t, (0, 0))
    if c >= c0 and w >= w0:
        deltas.append((c - c0, w - w0))
on_cpu = sum(d[0] for d in deltas)
waiting = sum(d[1] for d in deltas)
runnable = on_cpu + waiting
if not deltas or runnable <= 0:
    print("wait=none")
    sys.exit(0)
print(f"wait={100 * waiting / runnable:.1f}% run={runnable / 1e9:.1f}s threads={len(deltas)}")
PY
}

# The computer's use beside the emulator, recorded with every reading of the gate and never judged: the one-minute
# load, the CPU of the processes other than the run's own over the whole machine (the gate before 2026-12-21), and the
# use of the emulator's threads' SMT siblings $1 (quiet_siblings's list), whoever ran there: one second, from /proc.
# The run's own processes are the trees under the PIDs $2...; the tests give two trees for /proc, the first and the
# second read (GAPS_QUIET_PROC, GAPS_QUIET_PROC_AFTER).
quiet_sample_of() {
    python3 -I - "$@" <<'PY'
import os, sys, time
def expand(text):
    out = set()
    for part in text.strip().split(","):
        if part:
            a, _, b = part.partition("-")
            out.update(range(int(a), int(b or a) + 1))
    return out
siblings = expand(sys.argv[1])
roots = {int(a) for a in sys.argv[2:] if a.isdigit() and int(a) > 0}
def processes(root):
    out = {}
    for name in os.listdir(root):
        if not name.isdigit():
            continue
        try:
            with open(f"{root}/{name}/stat") as f:
                text = f.read()
        except OSError:
            continue
        rest = text[text.rindex(")") + 2:].split()
        out[int(name)] = (int(rest[1]), int(rest[11]) + int(rest[12]))
    return out
def threads(root):
    # Per thread, every column of use: user, nice, system, irq, softirq, steal (guest time is inside user).
    out = {}
    with open(f"{root}/stat") as f:
        for line in f:
            k = line.split()
            if k[0].startswith("cpu") and k[0] != "cpu":
                v = [int(x) for x in k[1:9]]
                out[int(k[0][3:])] = v[0] + v[1] + v[2] + v[5] + v[6] + v[7]
    return out
first = os.environ.get("GAPS_QUIET_PROC", "/proc")
second = os.environ.get("GAPS_QUIET_PROC_AFTER", first)
before, cpu_before = processes(first), threads(first)
time.sleep(1)
after, cpu_after = processes(second), threads(second)
parents = {pid: value[0] for pid, value in after.items()}
def ours(pid):
    seen = set()
    while pid > 1 and pid not in seen:
        if pid in roots:
            return True
        seen.add(pid)
        pid = parents.get(pid, 0)
    return False
ticks = os.sysconf("SC_CLK_TCK")
other = sum(after[p][1] - before[p][1] for p in after if p in before and not ours(p))
used = sum(cpu_after[c] - cpu_before[c] for c in siblings if c in cpu_after and c in cpu_before)
print(f"load={open(f'{second}/loadavg').read().split()[0]} other={round(other * 100 / ticks)}% siblings={round(used * 100 / ticks)}%")
PY
}

# The SMT siblings of the threads in the list $1 ("16-23", "0,2-3") that are not in it, as the kernel's topology under
# $2 (default /sys/devices/system/cpu) gives them, sorted and comma-separated; empty when there are none.
quiet_siblings() {
    python3 -I - "$1" "${2:-/sys/devices/system/cpu}" <<'PY'
import sys
def expand(text):
    out = set()
    for part in text.strip().split(","):
        if part:
            a, _, b = part.partition("-")
            out.update(range(int(a), int(b or a) + 1))
    return out
threads = expand(sys.argv[1])
siblings = set()
for t in threads:
    try:
        with open(f"{sys.argv[2]}/cpu{t}/topology/thread_siblings_list") as f:
            siblings |= expand(f.read())
    except OSError:
        pass
print(",".join(str(c) for c in sorted(siblings - threads)))
PY
}

# The command $2... in a transient scope of its own with the CPU weight $1 (cgroup v2's cpu.weight, 1 to 10000, 100 by
# default), under the user's service manager; the command keeps this process (systemd-run --scope runs it in place),
# so "$!" is its PID when it is started with "&". The weight ranks the scope only among its siblings, the user's other
# app units; against the system's services (containers among them) the slices above decide.
in_scope() {
    local weight=$1
    shift
    exec systemd-run --user --scope --quiet --collect -p "CPUWeight=$weight" -- "$@"
}

# The cgroup of the process $1, as a directory under $2 (default /sys/fs/cgroup), from /proc/<pid>/cgroup (v2's
# single line); empty when it cannot be read.
cgroup_dir() {
    local path
    path=$(sed -n 's/^0:://p' "/proc/$1/cgroup" 2>/dev/null || true)
    if [ -n "$path" ]; then echo "${2:-/sys/fs/cgroup}$path"; fi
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

# --- adb-trace (M3, ADR 0048's amendment of 2026-12-12) -------------------------------------------------------------

# The way of each boot, comma-separated, for adb-trace's parts $1 and $2 boots: the four changes in the order shell, user,
# user, shell, ... (M3's plan, "Boots per image"), so that neither the order nor an image's first boot falls on one
# way; the part advanced makes the shell's changes in every boot.
way_plan() {
    local i way out=""
    for i in $(seq 1 "$2"); do
        if [ "$1" = advanced ]; then
            way=shell
        else
            case $(((i - 1) % 4)) in 0 | 3) way=shell ;; *) way=user ;; esac
        fi
        out="${out:+$out,}$way"
    done
    echo "$out"
}

# What adb-trace taps and reads on Android's own screens and dialogs, in the uiautomator dump $2 (the screen's texts
# compared as Android shows them, case aside where said):
#   click TEXT      the element a tap on the text TEXT (exactly, case aside) reaches: the node with that text if it is
#                   clickable, or else its smallest clickable ancestor; prints "x y enabled". Fails when no node or more
#                   than one has the text, or when the clickable element would hold two preferences' titles
#                   (android:id/title): a tap never lands outside the row or the button it was meant for
#   dialog          a dialog on the screen: prints "title<TAB>message<TAB>buttons<TAB>texts", "-" for one not there,
#                   the buttons' texts joined by "|", and every text of the dialog's window, in order, joined by "|"
#                   (the smoke runs of 2026-12-13: a dialog's words are not always in its title and message). A dialog is
#                   an AlertDialog (a title by the resource-id's own part ":id/alertTitle", or the buttons
#                   android:id/button1, button2 and button3), or a dialog of its own layout: a window that does not start
#                   at the screen's corner, with a clickable element whose class is a push button's (not a radio
#                   button's, a toggle's or an image's). Its title: the text of ":id/alertTitle", else its first text
#                   that is not a button's (Settings' "admin_support_dialog_title" and "title", PermissionController's
#                   "enhanced_confirmation_dialog_title" in the smoke runs); its message: the text of ":id/message", else
#                   the next text after the title that is not a button's. Its buttons: android:id/button1, button2 and button3 in that order, or, without them, the
#                   push buttons. Fails otherwise: a page's own buttons, or a permission page's radio buttons, make no
#                   dialog
#   positive        the positive button of the dialog on the screen (ask "dialog" first): android:id/button1, else an
#                   element whose resource-id's own part is "allow_button" (Settings' notification-access confirmation),
#                   else the one clickable element whose own text is "Allow", case aside; prints "x y <which>", which
#                   being button1, allow_button or Allow. Fails when there is none
#   buttons         every clickable element's words (its texts and those inside it, or else its content description),
#                   joined by "|", in order
#   known TEXT...   the screen's control: "package=<the package of the dump's first element> known=<the first TEXT
#                   that an element's text or content description is, exactly; or 'id:<resource-id>' for an element
#                   with that resource-id; 'none' when none is>"
ui_trace() {
    python3 -I - "$@" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
what, path = sys.argv[1], sys.argv[2]
args = sys.argv[3:]
try:
    root = ET.parse(path).getroot()
except (ET.ParseError, OSError):
    sys.exit(1)
parent = {child: node for node in root.iter() for child in node}
nodes = list(root.iter("node"))
def centre(node):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if not m:
        return None
    l, t, r, b = map(int, m.groups())
    return f"{(l + r) // 2} {(t + b) // 2}"
def words(text):
    # The typographic apostrophe as the plain one: "Don’t send" is "Don't send".
    return " ".join((text or "").replace("\u2019", "'").split())
def own_text(node):
    text = words(node.get("text"))
    if text:
        return text
    texts = [words(n.get("text")) for n in node.iter("node") if words(n.get("text"))]
    return texts[0] if len(texts) == 1 else ""
if what == "click":
    want = words(args[0]).casefold()
    found = [n for n in nodes if words(n.get("text")).casefold() == want]
    if len(found) != 1:
        sys.exit(1)
    target = found[0]
    while target.get("clickable") != "true" and target in parent and parent[target].tag == "node":
        target = parent[target]
    if target.get("clickable") != "true":
        sys.exit(1)
    if sum(1 for n in target.iter("node") if n.get("resource-id") == "android:id/title") > 1:
        sys.exit(1)
    if centre(target) is None:
        sys.exit(1)
    print(centre(target), target.get("enabled", "true"))
elif what == "dialog":
    def by_id(own):
        node = next((n for n in nodes if n.get("resource-id", "").endswith(own) and words(n.get("text"))), None)
        return words(node.get("text")) if node is not None else ""
    title, message = by_id(":id/alertTitle"), by_id(":id/message")
    buttons = [words(n.get("text")) for i in (1, 2, 3) for n in nodes
               if n.get("resource-id") == f"android:id/button{i}" and words(n.get("text"))]
    # A push button's class (android.widget.Button, a support library's ...Button), not a radio button, a toggle or an
    # image: a permission page's options are radio buttons, and make no dialog.
    def push(node):
        cls = node.get("class", "")
        return cls.endswith("Button") and not cls.endswith(("RadioButton", "ImageButton", "ToggleButton", "CompoundButton"))
    classed = [own_text(n) for n in nodes if n.get("clickable") == "true" and push(n) and own_text(n)]
    if not title and not buttons:
        corner = re.match(r"\[0,0\]", nodes[0].get("bounds", "")) if nodes else True
        if corner or not classed:
            sys.exit(1)
    if not buttons:
        buttons = classed
    # Every text of the dialog's window, in order; the title and the message among those that are not a button's.
    texts = [words(n.get("text")) for n in nodes if words(n.get("text"))]
    plain = [n for n in nodes if words(n.get("text")) and words(n.get("text")) not in buttons]
    if not title:
        title = words(plain[0].get("text")) if plain else ""
    if not message:
        rest = [words(n.get("text")) for n in plain]
        after = rest[rest.index(title) + 1:] if title in rest else rest
        message = after[0] if after else ""
    print((title or "-") + "\t" + (message or "-") + "\t" + ("|".join(buttons) or "-") + "\t" + ("|".join(texts) or "-"))
elif what == "positive":
    def pick():
        for n in nodes:
            if n.get("resource-id") == "android:id/button1":
                return n, "button1"
        for n in nodes:
            if n.get("resource-id", "").split(":id/")[-1] == "allow_button" and n.get("clickable") == "true":
                return n, "allow_button"
        found = [n for n in nodes if n.get("clickable") == "true" and own_text(n).casefold() == "allow"]
        return (found[0], "Allow") if len(found) == 1 else (None, "")
    node, which = pick()
    if node is None or centre(node) is None:
        sys.exit(1)
    print(centre(node), which)
elif what == "buttons":
    def label(node):
        texts = [words(n.get("text")) for n in node.iter("node") if words(n.get("text"))]
        return " ".join(texts) or words(node.get("content-desc"))
    print("|".join(t for t in (label(n) for n in nodes if n.get("clickable") == "true") if t))
elif what == "known":
    package = nodes[0].get("package", "-") if nodes else "-"
    known = "none"
    for want in args:
        if want.startswith("id:"):
            hit = any(n.get("resource-id") == want[3:] for n in nodes)
        else:
            hit = any(words(n.get("text")) == want or words(n.get("content-desc")) == want for n in nodes)
        if hit:
            known = want
            break
    print("package=" + (package or "-") + " known=" + known.replace(" ", "_"))
else:
    sys.exit(2)
PY
}

# How adb-trace judges a dialog of Android's own screens at its step $1 (M3's review, minor 9; the smoke runs of
# 2026-12-13), from ui_trace dialog's line on stdin, every text of the dialog's window included, case aside:
#   restricted   a text names a restricted setting (DIALOG_RESTRICTED_WORDS): the user's own screen refusing the switch
#                first (decision 4), but at the step allow-restricted, whose own words those are
#   expected     a text holds the fixture's or the installee's label, or the step's own words (dialog_expected): Android's
#                confirmation of the change the step makes
#   unexpected   any other dialog
# Settings' own "Restricted setting" dialog (Android 13 and 14: "Restricted setting", "For your security, this setting
# is currently unavailable") and PermissionController's enhanced confirmation (Android 17: "App was denied access",
# "... without this restricted permission").
DIALOG_RESTRICTED_WORDS='restricted setting|restricted permission|was denied access'
dialog_expected() {
    local words
    case $1 in
        listener) words="notification access|notifications" ;;
        usage-access) words="usage" ;;
        install-access) words="unknown apps|this source" ;;
        allow-restricted) words="restricted" ;;
        allow) words="contacts" ;;
        *) words="" ;;
    esac
    echo "Gaps fixture .lab.|Gaps installee .lab.${words:+|$words}"
}
dialog_verdict() {
    local line
    line=$(cat)
    if [ "$1" != allow-restricted ] && grep -qiE "$DIALOG_RESTRICTED_WORDS" <<<"$line"; then
        echo restricted
    elif grep -qiE "$(dialog_expected "$1")" <<<"$line"; then
        echo expected
    else
        echo unexpected
    fi
}

# Enhanced confirmation's record of the package $1 (M3, Android 15 and later), from the service $2's three reads in the
# files $3 ("service check"), $4 ("dumpsys") and $5 ("cmd ... help"), on one line: "pkg=<$1> answer=<read|empty|no-service>
# service=<found|not-found|unread> printed=<the dump's lines> named=<those naming $1> text=<them, as one word> cmd=<the
# shell command's first line, as one word>". answer: "no-service" when dumpsys cannot find the service, "empty" when it
# prints nothing, "read" otherwise; each text at most 200 characters, spaces as "_", "-" for none.
ecm_record() {
    python3 -I - "$@" <<'PY'
import re, sys
pkg, name, check, dump, cmd = sys.argv[1:6]
def read(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            return f.read().replace("\r", "")
    except OSError:
        return ""
def word(text):
    w = "_".join(text.split())[:200]
    return w or "-"
c, d, h = read(check), read(dump), read(cmd)
service = "found" if re.search(r":\s*found\b", c) else "not-found" if re.search(r"not found", c) else "unread"
lines = [l for l in d.split("\n") if l.strip()]
answer = "no-service" if re.search(r"can't find service", d, re.I) else "empty" if not lines else "read"
named = [l.strip() for l in lines if pkg in l] if answer == "read" else []
first = next((l.strip() for l in h.split("\n") if l.strip()), "")
print("pkg=%s answer=%s service=%s printed=%d named=%d text=%s cmd=%s" % (pkg, answer, service, len(lines) if answer == "read" else 0,
      len(named), word(" ".join(named[:5])), word(first)))
PY
}

# What the screens' texts alone lose (M3's review, M-1): the state of each checkable element and the section each
# list's row sits under, from the uiautomator dumps given (one screen dumped page by page), once each, in order:
#   check checked=<true|false> enabled=<true|false> <title>   each checkable element (a switch, a check box, a radio
#            button, Compose's checkable View): its title is the first text of the smallest element around it that holds
#            no other checkable, a checkable's own text ("ON", "OFF") aside; else its own text; else its content
#            description; else "-"
#   row <heading> | <text> | <text>...   each row (the smallest clickable element that holds a text) with its texts in
#            order, and the heading it sits under: the last row of its list (a RecyclerView or ListView) before it that
#            is not clickable, holds no checkable and has exactly one text ("Allowed", "Not allowed", "ALLOWED",
#            "DENIED"), carried from one dump to the next as the list scrolls; "-" when there is none. A row read
#            again in a later dump (the half screen two dumps share) keeps the heading of its first reading
ui_state() {
    python3 -I - "$@" <<'PY'
import sys
import xml.etree.ElementTree as ET
def words(text):
    return " ".join((text or "").replace("\n", " ").split())
seen, out, carried, rows_seen = set(), [], {}, set()
def emit(line):
    if line not in seen:
        seen.add(line)
        out.append(line)
for path in sys.argv[1:]:
    try:
        root = ET.parse(path).getroot()
    except (ET.ParseError, OSError):
        continue
    parent = {child: node for node in root.iter() for child in node}
    nodes = list(root.iter("node"))
    def checkable(n):
        return n.get("checkable") == "true"
    def texts(n, skip_checkable_text=False):
        out = []
        for m in n.iter("node"):
            if skip_checkable_text and checkable(m):
                continue
            t = words(m.get("text"))
            if t and t not in out:
                out.append(t)
        return out
    def list_of(n):
        while n in parent:
            n = parent[n]
            if n.get("class", "").endswith(("RecyclerView", "ListView")):
                return n
        return None
    def heading(n):
        return n.get("clickable") != "true" and not any(checkable(m) for m in n.iter("node")) \
            and not any(m.get("clickable") == "true" for m in n.iter("node")) and len(texts(n)) == 1
    # Each list's headings, in order, carried from the dump before (the same list's class and resource-id).
    current = {}
    for n in nodes:
        if checkable(n):
            title = ""
            up = n
            while up in parent and parent[up].tag == "node":
                up = parent[up]
                if sum(1 for m in up.iter("node") if checkable(m)) > 1:
                    break
                found = texts(up, skip_checkable_text=True)
                if found:
                    title = found[0]
                    break
            title = title or words(n.get("text")) or words(n.get("content-desc")) or "-"
            emit("check checked=%s enabled=%s %s" % (n.get("checked", "false"), n.get("enabled", "true"), title))
    for lst in [n for n in nodes if n.get("class", "").endswith(("RecyclerView", "ListView"))]:
        key = (lst.get("class", ""), lst.get("resource-id", ""))
        last = carried.get(key, "-")
        for child in lst:
            if child.tag != "node":
                continue
            if heading(child):
                last = texts(child)[0]
            for m in child.iter("node"):
                current[m] = last
        carried[key] = last
    for n in nodes:
        if n.get("clickable") != "true":
            continue
        own = texts(n)
        if not own:
            continue
        if any(m is not n and m.get("clickable") == "true" and texts(m) for m in n.iter("node")):
            continue
        # A row read again in the next dump keeps the heading it was first read under.
        if tuple(own) in rows_seen:
            continue
        rows_seen.add(tuple(own))
        emit("row %s | %s" % (current.get(n, "-"), " | ".join(own)))
print("\n".join(out))
PY
}

# The record `dumpsys package` (on stdin) keeps of the package $1, from its own block ("Package [<package>]") only,
# one line per fact:
#   install <key>=<value>   each field of the block that names where the package came from, as Android prints it,
#            once each, in order: installer* (installerPackageName, installerPackageUid, installerAttributionTag),
#            initiating* and originating* (Android 14 prints initiatingPackageName, originatingPackageName; others
#            may prefix them with "install"), installReason, installSource*, packageSource, updateOwner*; "install
#            fields=none" when the block holds none (Android 10 prints no installer field for an app installed over adb)
#   permission kind=<install|runtime> name=<permission> granted=<true|false> flags=<FLAG|FLAG...|->   each permission
#            line of the block's "install permissions:" and "runtime permissions:" lists, with its flags as printed
#            (the restricted permissions' allowlists among them: RESTRICTION_INSTALLER_EXEMPT, ...)
# Prints "absent" when the dump has no such block.
package_record() {
    python3 -I -c '
import re, sys
want = sys.argv[1]
lines = sys.stdin.read().replace("\r", "").split("\n")
start = next((i for i, l in enumerate(lines) if re.match(r"^\s*Package \[" + re.escape(want) + r"\] ", l)), None)
if start is None:
    print("absent")
    sys.exit(0)
indent = len(lines[start]) - len(lines[start].lstrip())
seen, section = set(), ""
for line in lines[start + 1:]:
    if line.strip() and len(line) - len(line.lstrip()) <= indent:
        break
    text = line.strip()
    if text.endswith(":") and re.match(r"^[a-z ]+permissions:$", text):
        section = text.split()[0]
        continue
    m = re.match(r"^([\w.$]+): granted=(true|false)(?:, flags=\[\s*([^\]]*?)\s*\])?", text)
    if m and section in ("install", "runtime"):
        print("permission kind=%s name=%s granted=%s flags=%s" % (section, m.group(1), m.group(2), (m.group(3) or "").replace(" ", "") or "-"))
        continue
    if m:
        continue
    for token in text.split():
        k = re.match(r"^(installer\w*|(?:install)?[Ii]nitiating\w*|(?:install)?[Oo]riginating\w*|installReason|installSource\w*|packageSource|updateOwner\w*)=(\S*)$", token)
        if k and k.group(1) not in seen:
            seen.add(k.group(1))
            print("install %s=%s" % (k.group(1), k.group(2).rstrip(",") or "-"))
if not seen:
    print("install fields=none")
' "$1"
}

# The modes of `appops get <package> <op>` (on stdin), the mode only, never a time (M3's audit, minor 5): "op=<OP>
# mode=<mode> scope=<package|uid>" for each line ("Uid mode: <OP>: <mode>" is the UID's), or "answer=<the first line's
# words>" when it lists none (an op Android does not know, "No operations."). Ask one op at a time: a listing of all of
# a package's ops prints the UID's modes after "Uid mode: " one per line, the second on with no mark of their own, and
# they would read as the package's.
appops_modes() {
    python3 -I -c '
import re, sys
out = []
lines = [l.strip() for l in sys.stdin.read().replace("\r", "").split("\n") if l.strip()]
for line in lines:
    m = re.match(r"^(Uid mode: )?([A-Z][A-Z0-9_]+): ([a-z]+)\b", line)
    if m:
        out.append("op=%s mode=%s scope=%s" % (m.group(2), m.group(3), "uid" if m.group(1) else "package"))
if out:
    print("\n".join(out))
else:
    print("answer=" + ("_".join(lines[0].split())[:160] if lines else "none"))
'
}

# The section "Notification listeners:" of `dumpsys notification` (on stdin), each of its lines trimmed, up to the next
# section at its own depth: the listeners Android holds as allowed, and those it has bound. Nothing when there is none.
listener_section() {
    awk '
        !inside && /^ *Notification listeners:/ { inside = 1; depth = match($0, /[^ ]/); next }
        inside {
            if ($0 ~ /[^ ]/ && match($0, /[^ ]/) <= depth) exit
            line = $0
            sub(/^ +/, "", line)
            sub(/ +$/, "", line)
            if (line != "") print line
        }'
}
