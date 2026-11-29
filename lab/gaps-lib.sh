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
