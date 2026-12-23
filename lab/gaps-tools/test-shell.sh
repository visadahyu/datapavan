#!/usr/bin/env bash
# The shell paths of the gaps lab (ADR 0048; M1's pre-registration), tested without an emulator or a device:
#
#   lab/gaps-tools/test-shell.sh
#
# - lab/gaps-lib.sh's helpers: the facts read of a device, each "unread" for an empty answer and for one of another shape,
#   in a whole run too; the VPN's netId as Android 10 and 11 and as Android 12 and later print it, flows new by
#   identity, the observers' order A, R, R, A, the quiet gate (its threshold, threads, sample), the screen on top, "am
#   start -W" bounded; M2's one-vpn: the VPN networks of dumpsys connectivity, the taps on Android's VPN screens (a
#   dialog's title under any package, and one without a title), the content descriptions of a screen, what Advanced's
#   screen shows (onboarding, the lock), the device's time from its date, a screen capture's state (empty, black, black
#   but for the system bars, content), the words for a boot's observer, and the arguments it refuses;
# - lab/gaps-tools/snapshots.sh against a temporary local tag in a throwaway repository: a sums file at HEAD that is
#   not the tag's copy fails, and so does a tag whose results.csv is not the one its sums record;
# - lab/promote.sh's refusals, in a throwaway repository: tools with changes not committed or older than the
#   pre-registration's last commit, a commit not in the repository, and an Advanced build unrecorded, not its record's,
#   built dirty, or not the one docs/platform-gaps/m1-build.txt pins; each a "not-promoted" line of the ledger; and
#   M2's (docs/platform-gaps/M2-PREREGISTRATION.md): a one-vpn run under M1's purpose, m2 for another behaviour, a boot
#   without its special_access line or with GET_APP_OPS_STATS or hidden_api_policy in it (its grants recorded, not refused), the part advanced without a build, with M1's, or while
#   m2-build.txt pins none, and tools older than M2's page, which leaves M1's runs to M1's page; and M3's
#   (M3-PREREGISTRATION.md): an adb-trace run under m2, m3 for another behaviour or for one-vpn, a boot without its
#   special_access line, the part advanced without a build or with M1's (M3 runs M2's pinned build), and tools older
#   than M3's page; and M4's (M4-PREREGISTRATION.md): a lockdown run under m3, m4 for another behaviour or for adb-trace,
#   a boot without its lockdown.txt, a lockdown run that names a build of Advanced, and tools older than M4's page;
# - lab/run.sh's ends, on a fake SDK (an adb, an emulator and an avdmanager of this file's own, which answer a
#   proc-net boot) in that repository: a run of two boots that is done, with its ledger line; a trigger in a boot's
#   rows, which holds the run (its status says "held"), with its ledger line in build/gaps-hold only; a boot that
#   fails part-way with no trigger in what it wrote, a public "failed" line; and one that fails after its steps with a
#   trigger in what it wrote, held; and a one-vpn run of the part advanced with no Advanced build, refused. These
#   need a computer of 12 threads or more, for the emulator's CPUs; where it has fewer, as CI's runners, they are said
#   NOT RUN. How busy it is does not matter: its free memory and the emulators on it, which lab/run.sh judges by the
#   machine's rule (ADR 0048, decision 7), are this file's own to say, by an awk and a pgrep that stand before the computer's in the path,
#   as the fake SDK does for adb. lab/run.sh knows nothing of them, and has no switch that passes over its rule. The floor
#   itself is tested: one megabyte under it is refused, and every other run has just enough. What stays the computer's
#   own: its threads, its time (a boot's windows and bounds), and its ports (the lab's server's, one run at a time:
#   ~/.local/state/datapavan/check-lab.lock).
# Everything is written under build/gaps-shell-test/, which each run makes anew.
set -euo pipefail

REAL="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
CLASSES="$REAL/build/gaps-tools/classes"
[ -d "$CLASSES" ] || { echo "build the gaps tools first: lab/gaps-tools/build.sh" >&2; exit 2; }
H="$REAL/build/gaps-shell-test"
# The fake adb's logcat stream is a tail that a run started in the background does not always end (a run refused
# before its cleanup leaves it): every such tail on this test's own stream is ended when the test ends, by its exact
# arguments, never by a pattern that could match another checkout's.
stop_fake_streams() {
    local pid
    for pid in $(ps -eo pid=,args= | awk -v f="$H/state/logcat" '$2 == "tail" && $NF == f {print $1}'); do
        kill "$pid" 2>/dev/null || true
    done
}
trap stop_fake_streams EXIT
rm -rf "$H"
mkdir -p "$H/home"
export HOME="$H/home" GIT_CONFIG_NOSYSTEM=1 GIT_AUTHOR_NAME=lab GIT_AUTHOR_EMAIL=lab@example.invalid \
    GIT_COMMITTER_NAME=lab GIT_COMMITTER_EMAIL=lab@example.invalid
passed=0
fail() {
    echo "FAIL $*" >&2
    exit 1
}
ok() {
    passed=$((passed + 1))
}
expect() {
    [ "$1" = "$2" ] || fail "$3: expected <$1> but was <$2>"
    ok
}
contains() {
    grep -qF -- "$2" <<<"$1" || fail "$3: <$2> not in <$1>"
    ok
}

# --- lab/gaps-lib.sh ---------------------------------------------------------------------------------------------
# shellcheck source=lab/gaps-lib.sh
. "$REAL/lab/gaps-lib.sh"
# --- facts read of a device: its value, "none" where a list that was read has no such entry, and "unread" for an empty answer
# and one of another shape, never a value nobody read.
says() { printf "$1" | "${@:2}"; }
FOREIGN='Can not find service: x\n  no such line = 12\nmWakefulnessChanging=true\nversionCode=7\n'
for fact in "fact_word $DATE_SHAPE" "fact_word $FINGERPRINT_SHAPE" "fact_word [A-Za-z0-9_.-]+" fact_play_update fact_load fact_screen fact_thermal \
    "fact_packages com[.][a-z.]*resolv" "fact_packages com[.][a-z.]*resolv true"; do
    # shellcheck disable=SC2086
    expect unread "$(says '' $fact)" "$fact, of an empty answer"
    # shellcheck disable=SC2086
    expect unread "$(says "$FOREIGN" $fact)" "$fact, of an answer of another shape"
done
expect "unread unread" "$(says '' fact_battery)" "a battery's empty dump"
expect "unread unread" "$(says "$FOREIGN" fact_battery)" "a battery's dump of another shape"
expect "84 28.4" "$(says 'Current Battery Service state:\r\n  level: 84\r\n  scale: 100\r\n  temperature: 284\r\n' fact_battery)" "a battery's level and temperature"
expect "0 0" "$(says '  level: 0\n  temperature: 0\n' fact_battery)" "a battery that says 0"
expect "84 unread" "$(says '  level: 84\n  temperature: warm\n' fact_battery)" "a temperature in words"
expect "unread -5.1" "$(says '  level: 840\n  temperature: -51\n' fact_battery)" "a level that is no percentage"
expect 17.59 "$(says '17.59 18.01 18.20 3/3000 4242\n' fact_load)" "the load"
expect on "$(says 'POWER MANAGER (dumpsys power)\n  mWakefulness=Awake\n  mWakefulnessChanging=false\n' fact_screen)" "Android's word for a screen that is on"
expect on "$(says 'Power Manager State:\n  getWakefulnessLocked()=Awake\r\n' fact_screen)" "One UI's word for it"
for word in Asleep Dozing Dreaming; do expect off "$(says "  mWakefulness=$word\n" fact_screen)" "a screen that is $word"; done
expect unread "$(says '  mWakefulness=Awake\n  getWakefulnessLocked()=Asleep\n' fact_screen)" "two words that disagree"
expect unread "$(says '  mWakefulness=1\n' fact_screen)" "a state that is no word of Android's"
expect 0 "$(says 'IsStatusOverride: false\nThermal Status: 0\n' fact_thermal)" "the thermal status"
expect unread "$(says 'Thermal Status: none\n' fact_thermal)" "a thermal status that is no number"
expect 2023-03-01 "$(says '2023-03-01\r\n' fact_word "$DATE_SHAPE")" "a security patch"
expect 2022-11 "$(says '  Package [com.google.android.modulemetadata] (1a):\n    versionCode=1 minSdk=29\n    versionName=2022-11-01\n' fact_play_update)" "a Google Play system update"
expect none "$(says 'Database versions:\n\nUnable to find package: com.google.android.modulemetadata\r\n' fact_play_update)" "a device without Google's modules"
expect unread "$(says '    versionName=S-1\n' fact_play_update)" "a version that is no month"
APEX='package:com.google.android.media versionCode:300900704\npackage:com.google.android.resolv versionCode:300900700\r\n'
expect com.google.android.resolv@300900700 "$(says "$APEX" fact_packages 'com[.][a-z.]*resolv' true)" "a module"
expect none "$(says "$APEX" fact_packages 'com[.][a-z.]*tethering' true)" "a module that a list read does not hold"
expect none "$(says '' fact_packages 'com[.][a-z.]*resolv' false)" "a device that has no APEX packages, and says so"
expect unread "$(says 'Error: Unknown option: --apex-only\n' fact_packages 'com[.][a-z.]*resolv' false)" "a list refused, on such a device"
expect unread "$(says 'package:com.google.android.media\npackage:com.google.android.resolv\n' fact_packages 'com[.][a-z.]*resolv' true)" "a list without version codes"
expect "One UI 3.1" "$(fact_one_ui "" 120100 samsung)" "One UI by its platform's version"
expect "One UI 6.1.1" "$(fact_one_ui 60101 150100 samsung)" "One UI by its own version"
expect none "$(fact_one_ui "" "" samsung)" "a phone that names neither"
expect unread "$(fact_one_ui "" "" unread)" "a phone that answered no property"
expect none "$(fact_one_ui "" 90000 samsung)" "a platform older than One UI"
for pair in "unread " "x 120100" " unread" " 12" " 95000"; do expect unread "$(fact_one_ui "${pair%% *}" "${pair#* }" samsung)" "One UI of <$pair>"; done
# Android 12 and later, and Android 10 and 11 (as scripts/real-apps/test_device.py records Android 11's lines).
expect 102 "$(vpn_netid <<'EOF'
  NetworkAgentInfo{network{100}  handle{1}  ni{MOBILE[HSPA] CONNECTED extra: x} nc{[ Transports: CELLULAR Capabilities: INTERNET&NOT_VPN OwnerUid: 1001 ]}}
  NetworkAgentInfo{network{102}  handle{3}  ni{VPN CONNECTED extra: VPN:org.visadahyu.datapavan.advanced} nc{[ Transports: WIFI|VPN OwnerUid: 10209 ]}}
EOF
)" "the netId on Android 12 and later"
expect 105 "$(vpn_netid <<'EOF'
  NetworkAgentInfo{ ni{[type: MOBILE[LTE], state: CONNECTED/CONNECTED]}  network{100}  nc{[ Capabilities: NOT_VPN OwnerUid: 1001 ]}}
  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTED/CONNECTED, reason: agentConnect, extra: (none)]}  network{105}  nc{[ Transports: VPN OwnerUid: 10321 ]}}
EOF
)" "the netId on Android 10 and 11"
expect "" "$(vpn_netid <<<'  NetworkAgentInfo{network{100}  handle{1}  ni{MOBILE[LTE] CONNECTED extra: }}')" "no VPN, no netId"
printf 'udp 10.1.10.1:1 10.1.10.3:53 10210 opened - -\ntcp 10.1.10.1:2 10.0.2.2:8792 10210 opened - -\n' >"$H/before"
expect "tcp 10.1.10.1:3 10.0.2.2:8792 10210 closed - -
udp 10.1.10.1:4 10.1.10.3:53 - opened - -" "$(new_flows "$H/before" <<'EOF'
udp 10.1.10.1:1 10.1.10.3:53 10210 closed - -
tcp 10.1.10.1:2 10.0.2.2:8792 10210 closed - -
tcp 10.1.10.1:3 10.0.2.2:8792 10210 opened - -
udp 10.1.10.1:4 10.1.10.3:53 - opened - -
tcp 10.1.10.1:3 10.0.2.2:8792 10210 closed - -
EOF
)" "flows new by identity, each as last read"
: >"$H/empty"
expect "udp 10.1.10.1:1 10.1.10.3:53 10210 opened - -" "$(new_flows "$H/empty" <<<'udp 10.1.10.1:1 10.1.10.3:53 10210 opened - -')" "an empty window before"
expect advanced,reference,reference,advanced,advanced,reference,reference,advanced,advanced,reference "$(observer_plan both 10)" "the order A, R, R, A"
expect advanced,advanced "$(observer_plan advanced 2)" "one observer"
# "am start -W", bounded: a fake adb that answers, one that fails, and one that never answers.
printf '#!/bin/sh\necho "Status: ok $*"\n' >"$H/adb-ok"
printf '#!/bin/sh\nexit 3\n' >"$H/adb-fail"
printf '#!/bin/sh\nexec sleep 30\n' >"$H/adb-hang"
chmod +x "$H/adb-ok" "$H/adb-fail" "$H/adb-hang"
expect "Status: ok -s emulator-5600 shell am start -W -n a/.B" "$(start_w_within 5 "$H/adb-ok" emulator-5600 -n a/.B)" "a start that answers"
code=0; start_w_within 5 "$H/adb-fail" emulator-5600 -n a/.B 2>/dev/null || code=$?
expect 3 "$code" "a start that fails keeps adb's status"
code=0; started=$SECONDS; err=$(start_w_within 1 "$H/adb-hang" emulator-5600 -n a/.B 2>&1 >/dev/null) || code=$?
expect 124 "$code" "a start that never answers ends at its bound"
contains "$err" "did not return within 1 s" "the bound's line"
[ $((SECONDS - started)) -lt 10 ] || fail "the bound did not stop the hung start"
ok
quiet_within "cores=15.0% span=60.0s wait=60.0% run=12.0s threads=300 load=7.50 other=900% siblings=600%" ||
    fail "the emulator's waiting, the load, the machine's others and the siblings are recorded, not judged"
quiet_within "cores=100% span=60.0s" || fail "one thread exactly is within the gate"
quiet_within "cores=100.1% span=60.0s" && fail "above one thread of others on the emulator's CPUs"
quiet_within "cores=140% span=60.0s" && fail "a share without decimals is read too"
quiet_within "cores=- span=- wait=- run=- threads=300" && fail "the first reading judges nothing and is never within"
quiet_within "cores=none wait=1.0%" && fail "no reading of the CPUs is never within"
quiet_within "wait=1.0% run=3.0s threads=40 load=0.10 other=0% siblings=0%" && fail "a reading without the others' use is never within"
ok
# The others on the emulator's CPUs 8 and 9: their whole use in /proc/stat less the scope's cpu.stat, ticks at 100 a
# second, over the clock given.
mkdir -p "$H/cpus" "$H/emuscope"
cpu_stat() { printf 'cpu  0 0 0 0 0 0 0 0 0 0\ncpu7 999 0 0 0 0 0 0 0 0 0\ncpu8 %s 0 0 0 0 0 0 0\ncpu9 %s 0 0 0 0 0 0 0\n' "$1" "$2" >"$H/cpus/stat"; }
others() { GAPS_QUIET_PROC="$H/cpus" GAPS_QUIET_NOW=$1 quiet_others_of "$H/emuscope" 8-9 "$H/cores.state"; }
rm -f "$H/cores.state"
cpu_stat "100 0 100" "100 0 100"; printf 'usage_usec 1000000\nuser_usec 1\n' >"$H/emuscope/cpu.stat"
expect "cores=- span=-" "$(others 1000)" "the first reading sets the start"
# 7 s of the two CPUs' use in 10 s (niced included), 5.5 s of them the emulator's: 1.5 s of others, 15 % of a thread.
cpu_stat "400 100 100" "300 0 200"; printf 'usage_usec 6500000\n' >"$H/emuscope/cpu.stat"
expect "cores=15.0% span=10.0s" "$(others 1010)" "the CPUs' use less the emulator's, over the time between readings"
# The scope's count ahead of the CPUs' (read a moment apart): never below 0.
cpu_stat "450 100 150" "300 0 200"; printf 'usage_usec 8500000\n' >"$H/emuscope/cpu.stat"
expect "cores=0.0% span=10.0s" "$(others 1020)" "no use below 0"
expect "cores=none" "$(others 1020)" "no time between readings"
expect "cores=none" "$(GAPS_QUIET_PROC="$H/cpus" GAPS_QUIET_NOW=1030 quiet_others_of "$H/emuscope" 8-10 "$H/cores.state")" "a CPU of the list missing from /proc/stat"
expect "cores=none" "$(GAPS_QUIET_PROC="$H/cpus" GAPS_QUIET_NOW=1030 quiet_others_of "$H/no-scope" 8-9 "$H/cores.state")" "a scope that cannot be read"
echo "garbage" >"$H/cores.state"
expect "cores=- span=-" "$(others 1040)" "a state that cannot be read starts again"
ok
# The emulator's threads: a scope's cgroup.threads and each thread's schedstat (on-CPU ns, waiting ns, slices).
mkdir -p "$H/scope" "$H/sched/11" "$H/sched/12" "$H/sched/13"
printf '11\n12\n' >"$H/scope/cgroup.threads"
echo "4000000000 100000000 50" >"$H/sched/11/schedstat"
echo "1000000000 0 20" >"$H/sched/12/schedstat"
rm -f "$H/wait.state"
expect "wait=- run=- threads=2" "$(GAPS_QUIET_PROC="$H/sched" quiet_wait_of "$H/scope" "$H/wait.state")" "the first reading sets the start"
# 2.2 s more on a CPU and 0.11 s more waiting: 0.11 of 2.31 s; thread 13, new, counts from its start.
printf '11\n12\n13\n' >"$H/scope/cgroup.threads"
echo "5500000000 180000000 70" >"$H/sched/11/schedstat"
echo "1500000000 20000000 25" >"$H/sched/12/schedstat"
echo "200000000 10000000 3" >"$H/sched/13/schedstat"
expect "wait=4.8% run=2.3s threads=3" "$(GAPS_QUIET_PROC="$H/sched" quiet_wait_of "$H/scope" "$H/wait.state")" "the waiting share since the last reading"
# From that reading: 1 s on a CPU and 0.2 s waiting, all thread 13's.
echo "1200000000 210000000 6" >"$H/sched/13/schedstat"
expect "wait=16.7% run=1.2s threads=3" "$(GAPS_QUIET_PROC="$H/sched" quiet_wait_of "$H/scope" "$H/wait.state")" "each reading starts from the last"
# Nothing ran since: no runnable time is no reading.
expect "wait=none" "$(GAPS_QUIET_PROC="$H/sched" quiet_wait_of "$H/scope" "$H/wait.state")" "no runnable time"
# Thread 13's number used again by a new thread, its counters lower: it is left out; with nothing else, no reading.
printf '13\n' >"$H/scope/cgroup.threads"
echo "100000000 0 1" >"$H/sched/13/schedstat"
expect "wait=none" "$(GAPS_QUIET_PROC="$H/sched" quiet_wait_of "$H/scope" "$H/wait.state")" "a thread whose counters went down"
# A state with no thread of this scope (an emulator replaced): every thread counts from its start.
printf '12\n' >"$H/scope/cgroup.threads"
echo "99 0 0" >"$H/wait.state"
expect "wait=1.3% run=1.5s threads=1" "$(GAPS_QUIET_PROC="$H/sched" quiet_wait_of "$H/scope" "$H/wait.state")" "no thread in common"
# Beside a thread that ran (12: 0.5 s on a CPU, 0.1 s waiting), one whose counters went down (13) is left out.
printf '12\n13\n' >"$H/scope/cgroup.threads"
printf '12 1000000000 0\n13 5000000000 0\n' >"$H/wait.state"
echo "1500000000 100000000 9" >"$H/sched/12/schedstat"
echo "1000000000 0 2" >"$H/sched/13/schedstat"
expect "wait=16.7% run=0.6s threads=1" "$(GAPS_QUIET_PROC="$H/sched" quiet_wait_of "$H/scope" "$H/wait.state")" "a thread gone down beside one that ran"
: >"$H/scope/cgroup.threads"
expect "wait=none" "$(GAPS_QUIET_PROC="$H/sched" quiet_wait_of "$H/scope" "$H/wait.state")" "an empty scope"
expect "wait=none" "$(GAPS_QUIET_PROC="$H/sched" quiet_wait_of "$H/no-scope" "$H/wait.state")" "a scope that cannot be read"
ok
mkdir -p "$H/sys/cpu4/topology" "$H/sys/cpu16/topology" "$H/sys/cpu17/topology" "$H/sys/cpu5/topology"
echo "4,16" >"$H/sys/cpu4/topology/thread_siblings_list"
echo "4,16" >"$H/sys/cpu16/topology/thread_siblings_list"
echo "5,17" >"$H/sys/cpu17/topology/thread_siblings_list"
echo "5,17" >"$H/sys/cpu5/topology/thread_siblings_list"
expect "4,5" "$(quiet_siblings 16-17 "$H/sys")" "the emulator's threads' SMT siblings"
expect "4" "$(quiet_siblings 16,18 "$H/sys")" "a thread with no topology has no sibling"
expect "" "$(quiet_siblings 4,16 "$H/sys")" "a sibling in the list is not a sibling outside it"
ok
# The use beside the emulator over two fake trees of /proc, one second apart, ticks at 100 a second: the siblings 4
# and 5 used 30 + 45 ticks in every column (nice included); others over the machine 50 + 30 + 40 (PIDs 600, 700, 800),
# the run's own (500 and its child 900) left out.
fake_proc() { # $1 dir, $2 cpu4 "user nice system", $3 cpu5, then pid:ppid:utime...
    local dir=$1 c4=$2 c5=$3 spec pid ppid utime
    shift 3
    mkdir -p "$dir"
    {
        echo "cpu  0 0 0 0 0 0 0 0 0 0"
        read -r u n s <<<"$c4"; echo "cpu4 $u $n $s 0 0 0 0 0 0 0"
        read -r u n s <<<"$c5"; echo "cpu5 $u $n $s 0 0 0 0 0 0 0"
        echo "cpu16 900 0 900 0 0 0 0 0 0 0"
    } >"$dir/stat"
    echo "6.50 6.00 5.50 3/900 999" >"$dir/loadavg"
    for spec in "$@"; do
        IFS=: read -r pid ppid utime <<<"$spec"
        mkdir -p "$dir/$pid"
        echo "$pid (some (name)) S $ppid 0 0 0 0 0 0 0 0 0 $utime 0 0 0 20 0 1 0 0" >"$dir/$pid/stat"
    done
}
fake_proc "$H/proc1" "100 100 100" "100 100 100" 500:1:1000 900:500:100 600:1:100 700:1:100 800:1:100
fake_proc "$H/proc2" "110 110 110" "115 115 115" 500:1:1100 900:500:110 600:1:150 700:1:130 800:1:140
expect "load=6.50 other=120% siblings=75%" \
    "$(GAPS_QUIET_PROC="$H/proc1" GAPS_QUIET_PROC_AFTER="$H/proc2" quiet_sample_of 4,5 500)" \
    "the machine's others less the run's own, and every use of the siblings"
expect "load=6.50 other=230% siblings=0%" \
    "$(GAPS_QUIET_PROC="$H/proc1" GAPS_QUIET_PROC_AFTER="$H/proc2" quiet_sample_of "" 1)" \
    "no root: every process is the others'; no sibling: none read"
ok
# The scope: systemd-run's arguments, and the command kept in place (a fake systemd-run that runs what follows "--").
mkdir -p "$H/scopebin"
cat >"$H/scopebin/systemd-run" <<'EOF'
#!/bin/sh
echo "systemd-run $*" >"$FAKE_SCOPE_ARGS"
while [ "$1" != -- ]; do shift; done
shift
exec "$@"
EOF
chmod +x "$H/scopebin/systemd-run"
expect "kept" "$( (PATH="$H/scopebin:$PATH" FAKE_SCOPE_ARGS="$H/scope-args" in_scope 10000 echo kept) )" "the command runs in place"
expect "systemd-run --user --scope --quiet --collect -p CPUWeight=10000 -- echo kept" "$(cat "$H/scope-args")" "the scope's weight"
expect "/x$(sed -n 's/^0:://p' /proc/$$/cgroup)" "$(cgroup_dir $$ /x)" "a process's cgroup, under the root given"
expect "" "$(cgroup_dir 0 /x)" "no cgroup for a process that cannot be read"
ok
expect com.google.android.permissioncontroller "$(resumed_package <<'EOF'
  mResumedActivity: ActivityRecord{c0ffee u0 com.google.android.permissioncontroller/com.android.permissioncontroller.permission.ui.ManagePermissionsActivity t12}
  topResumedActivity=ActivityRecord{c0ffee u0 com.android.settings/.Settings t13}
EOF
)" "the screen on top, the first line"

# M2's one-vpn: the VPN networks of dumpsys connectivity, as Android 12 and later and Android 10 and 11 print them.
expect "netid=102 state=CONNECTED owner=10209 extra=VPN:org.visadahyu.lab.gapsobserver
netid=105 state=CONNECTED owner=10321 extra=(none)
netid=106 state=DISCONNECTED owner=10322 extra=(none)" "$(vpn_agents <<'EOF'
  NetworkAgentInfo{network{100}  handle{1}  ni{MOBILE[HSPA] CONNECTED extra: x} nc{[ Transports: CELLULAR Capabilities: INTERNET&NOT_VPN OwnerUid: 1001 ]}}
  NetworkAgentInfo{network{102}  handle{3}  ni{VPN CONNECTED extra: VPN:org.visadahyu.lab.gapsobserver} nc{[ Transports: WIFI|VPN OwnerUid: 10209 ]}}
  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTED/CONNECTED, reason: agentConnect, extra: (none)]}  network{105}  nc{[ Transports: VPN OwnerUid: 10321 ]}}
  NetworkAgentInfo{ ni{[type: VPN[], state: DISCONNECTED/DISCONNECTED, reason: agentConnect, extra: (none)]}  network{106}  nc{[ Transports: VPN EstablishingAppUid: 10322]}}
  NetworkAgentInfo{network{102}  handle{3}  ni{VPN CONNECTED extra: VPN:org.visadahyu.lab.gapsobserver} nc{[ Transports: WIFI|VPN OwnerUid: 10209 ]}}
EOF
)" "the VPN networks, each once, on Android 10 to 17"
expect "" "$(vpn_agents <<<'  NetworkAgentInfo{network{100}  handle{1}  ni{MOBILE[LTE] CONNECTED extra: }}')" "no VPN network"
# What one-vpn taps on Android's VPN screens: a gear within its row only, a switch's state, a dialog's positive button.
cat >"$H/vpn.xml" <<'EOF'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node text="" bounds="[0,0][1080,2400]">
<node text="" bounds="[0,300][1080,450]"><node text="Gaps observer (lab)" resource-id="android:id/title" bounds="[100,320][700,380]"/><node text="" resource-id="com.android.settings:id/settings_button" content-desc="Settings" bounds="[950,320][1050,420]"/></node>
<node text="" bounds="[0,450][1080,600]"><node text="Gaps observer B (lab)" resource-id="android:id/title" bounds="[100,470][700,530]"/></node>
<node text="" bounds="[0,600][1080,750]"><node text="" bounds="[0,600][900,750]"><node text="Always-on VPN" resource-id="android:id/title" bounds="[100,620][700,680]"/></node><node text="" checkable="true" checked="true" enabled="false" bounds="[950,640][1050,700]"/></node>
</node></hierarchy>
EOF
expect "1000 370" "$(ui_find gear "$H/vpn.xml" "Gaps observer (lab)")" "the gear of A's row"
ui_find gear "$H/vpn.xml" "Gaps observer B (lab)" >/dev/null && fail "a gear found outside the row of B, which has none"
ok
expect "on false 1000 670" "$(ui_find switch "$H/vpn.xml" "Always-on VPN")" "a switch's state, enabled or not, and centre"
ui_find dialog "$H/vpn.xml" >/dev/null && fail "a dialog where there is none"
ok
# A preference row that is checkable itself, beside its switch: the switch's own widget is the one read.
cat >"$H/vpn-row.xml" <<'EOF'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node text="" bounds="[0,0][1080,2400]">
<node text="" checkable="true" checked="false" bounds="[0,600][1080,750]"><node text="" bounds="[0,600][900,750]"><node text="Block connections without VPN" resource-id="android:id/title" bounds="[100,620][700,680]"/></node><node text="" resource-id="com.android.settings:id/switch_widget" checkable="true" checked="true" enabled="true" bounds="[950,640][1050,700]"/></node>
</node></hierarchy>
EOF
expect "on true 1000 670" "$(ui_find switch "$H/vpn-row.xml" "Block connections without VPN")" "two checkables: the switch widget"
cat >"$H/dialog.xml" <<'EOF'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node text="" bounds="[0,0][1080,2400]">
<node text="Replace existing VPN?" resource-id="android:id/alertTitle" bounds="[100,800][900,860]"/><node text="Your VPN
will be replaced." resource-id="android:id/message" bounds="[100,900][900,1000]"/>
<node text="CANCEL" resource-id="android:id/button2" bounds="[500,1100][700,1200]"/><node text="REPLACE" resource-id="android:id/button1" bounds="[700,1100][900,1200]"/>
</node></hierarchy>
EOF
expect "800 1150	Replace existing VPN?	Your VPN will be replaced." "$(ui_find dialog "$H/dialog.xml")" "a dialog's positive button, title and message"
# Settings' own dialog, its title under Settings' package (or a support library's), and one with no title.
sed 's/android:id\/alertTitle/com.android.settings:id\/alertTitle/; s/android:id\/message/com.android.settings:id\/message/' "$H/dialog.xml" >"$H/dialog-settings.xml"
expect "800 1150	Replace existing VPN?	Your VPN will be replaced." "$(ui_find dialog "$H/dialog-settings.xml")" "a dialog's title under Settings' package"
sed 's/android:id\/alertTitle/android:id\/text1/' "$H/dialog.xml" >"$H/dialog-untitled.xml"
expect "800 1150	-	Your VPN will be replaced." "$(ui_find dialog "$H/dialog-untitled.xml")" "a dialog without a title: its message"
# The content descriptions of a screen, once each, in order: the status bar's VPN key has no text.
cat >"$H/statusbar.xml" <<'EOF'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node text="" content-desc="" bounds="[0,0][1080,2400]">
<node text="12:00" resource-id="com.android.systemui:id/clock" content-desc="12:00 PM" bounds="[0,0][100,50]"/><node text="" content-desc="VPN on" bounds="[900,0][950,50]"/>
<node text="" content-desc="Phone two bars." bounds="[950,0][1000,50]"/><node text="" content-desc="VPN on" bounds="[0,100][50,150]"/>
</node></hierarchy>
EOF
expect "12:00 PM
VPN on
Phone two bars." "$(ui_descs "$H/statusbar.xml")" "a screen's content descriptions, once each"
expect "Settings" "$(ui_descs "$H/vpn.xml")" "the one content description of the VPN screen's fixture"
expect "" "$(ui_descs "$H/dialog.xml")" "none where the screen has none"
# What Advanced shows: onboarding's pages and the lock's, by the test tags its screens give as resource-ids.
printf '%s\n' '<?xml version="1.0"?><hierarchy><node resource-id="" bounds="[0,0][1,1]"><node resource-id="setup-what" bounds="[0,0][1,1]"/></node></hierarchy>' >"$H/adv-setup.xml"
printf '%s\n' '<?xml version="1.0"?><hierarchy><node resource-id="" bounds="[0,0][1,1]"><node resource-id="lock-code" bounds="[0,0][1,1]"/></node></hierarchy>' >"$H/adv-lock.xml"
printf '%s\n' '<?xml version="1.0"?><hierarchy><node resource-id="" bounds="[0,0][1,1]"><node resource-id="lock-now" bounds="[0,0][1,1]"/><node resource-id="setup-attention-count" bounds="[0,0][1,1]"/></node></hierarchy>' >"$H/adv-main.xml"
expect "onboarding=yes lock=no" "$(advanced_screen "$H/adv-setup.xml")" "Advanced's onboarding on the screen"
expect "onboarding=no lock=yes" "$(advanced_screen "$H/adv-lock.xml")" "Advanced's lock on the screen"
expect "onboarding=no lock=no" "$(advanced_screen "$H/adv-main.xml")" "Advanced's own screen, its lock button and its checklist's count"
: >"$H/adv-empty.xml"
advanced_screen "$H/adv-empty.xml" >/dev/null && fail "a dump that cannot be read gave Advanced's screen"
ok
# The device's time, in ms, from `date +%s:%N`; whole seconds where %N is not known, the end at the second's last ms.
expect "1765432100123 res=ms" "$(device_ms "1765432100:123456789"$'\r' start)" "the device's time in ms"
expect "1765432100000 res=s" "$(device_ms "1765432100:%N" start)" "a start in whole seconds"
expect "1765432100999 res=s" "$(device_ms "1765432100:N" end)" "an end in whole seconds"
expect "- res=none" "$(device_ms "" end)" "no time"
expect "- res=none" "$(device_ms "date: bad format" start)" "no time in an error"
# A screen capture's state: no file, a black one (FLAG_SECURE), one with content; each under every PNG filter.
python3 -I - "$H" <<'PY'
import struct, sys, zlib
out = sys.argv[1]
def png(name, rows, colour=6, channels=4):
    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body) & 0xffffffff)
    head = struct.pack(">IIBBBBB", len(rows[0]) // channels, len(rows), 8, colour, 0, 0, 0)
    raw = b""
    previous = bytes(len(rows[0]))
    for n, row in enumerate(rows):
        kind = n % 5
        line = bytearray(row)
        for i in range(len(row)):
            a = row[i - channels] if i >= channels else 0
            b = previous[i]
            c = previous[i - channels] if i >= channels else 0
            if kind == 1:
                line[i] = (row[i] - a) & 255
            elif kind == 2:
                line[i] = (row[i] - b) & 255
            elif kind == 3:
                line[i] = (row[i] - (a + b) // 2) & 255
            elif kind == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[i] = (row[i] - (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        raw += bytes([kind]) + bytes(line)
        previous = row
    open(out + "/" + name, "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", head) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
png("black.png", [bytes([0, 0, 0, 255] * 6) for _ in range(7)])
lit = [bytes([0, 0, 0, 255] * 6) for _ in range(7)]
lit[5] = bytes([0, 0, 0, 255] * 3 + [12, 0, 0, 255] + [0, 0, 0, 255] * 2)
png("content.png", lit)
png("rgb.png", [bytes([0, 0, 0] * 4) for _ in range(3)], colour=2, channels=3)
# A protected window, black, under the system bars Android draws over it: rows lit in the top and bottom tenth only.
bars = [bytes([0, 0, 0, 255] * 6) for _ in range(20)]
bars[0] = bars[1] = bars[19] = bytes([200, 200, 200, 255] * 6)
png("bars.png", bars)
middle = list(bars)
middle[10] = bytes([0, 0, 0, 255] * 5 + [0, 9, 0, 255])
png("bars-middle.png", middle)
PY
expect "black bytes=$(wc -c <"$H/black.png")" "$(png_state "$H/black.png")" "a black capture, under every filter"
expect "content bytes=$(wc -c <"$H/content.png")" "$(png_state "$H/content.png")" "one pixel lit"
expect "black bytes=$(wc -c <"$H/rgb.png")" "$(png_state "$H/rgb.png")" "a black capture without alpha"
expect "black-but-bars bytes=$(wc -c <"$H/bars.png")" "$(png_state "$H/bars.png")" "black but for the system bars"
expect "content bytes=$(wc -c <"$H/bars-middle.png")" "$(png_state "$H/bars-middle.png")" "the bars and one pixel lit in the middle"
expect "empty bytes=0" "$(png_state "$H/none.png")" "no capture"
printf 'not a png' >"$H/text.png"
expect "empty bytes=9" "$(png_state "$H/text.png")" "a file that is not a PNG"
# The words for a boot's observer: one-vpn's boots have none.
expect "no observer (the behaviour's VPNs are its fixtures)" "$(observer_words none)" "no observer"
expect "Advanced" "$(observer_words advanced)" "Advanced"
expect "the reference observer" "$(observer_words reference)" "the reference observer"
# lab/run.sh's arguments for one-vpn, refused before it touches anything: a part it needs, one part, no observer.
for args in "" "--parts bogus" "--parts slot,owner" "--parts owner --observer reference" "--parts slot --purpose m1" \
    "--parts owner --purpose third" "--parts slot --purpose m3"; do
    code=0
    # shellcheck disable=SC2086
    "$REAL/lab/run.sh" one-vpn 35 $args >/dev/null 2>&1 || code=$?
    expect 2 "$code" "one-vpn refused with '$args'"
done
# The purpose m2 is one-vpn's alone (M2's pre-registration).
code=0
"$REAL/lab/run.sh" proc-net 35 --purpose m2 >/dev/null 2>&1 || code=$?
expect 2 "$code" "proc-net refused with --purpose m2"

# M3's adb-trace: the ways of the boots, shell, user, user, shell, ...; the part advanced, the shell's in every boot.
expect "shell,user,user,shell" "$(way_plan grant,special,listener,install 4)" "adb-trace's four boots"
expect "shell,user,user,shell,shell,user" "$(way_plan grant,special,listener,install 6)" "adb-trace's ways go on in the same order"
expect "shell,shell" "$(way_plan advanced 2)" "the part advanced, the shell's way"
# What adb-trace taps on Android's screens: one element with the text, case aside, and the row or the button that a tap on
# it reaches, never a row of two preferences; a dialog's title, message and buttons; a page's buttons make no dialog.
cat >"$H/trace.xml" <<'EOF2'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node text="" package="com.android.settings" bounds="[0,0][1080,2400]">
<node text="" clickable="true" bounds="[0,300][1080,450]"><node text="Gaps fixture (lab)" resource-id="android:id/title" bounds="[100,320][700,380]"/><node text="Allowed" resource-id="android:id/summary" bounds="[100,380][700,440]"/></node>
<node text="" clickable="true" bounds="[0,450][1080,600]"><node text="Permissions" resource-id="android:id/title" bounds="[100,470][700,530]"/><node text="Contacts" resource-id="android:id/title" bounds="[100,530][700,590]"/></node>
<node text="Allow" class="android.widget.RadioButton" clickable="true" enabled="true" bounds="[0,600][1080,700]"/>
<node text="Twice" bounds="[0,700][1080,750]"/><node text="Twice" bounds="[0,750][1080,800]"/>
<node text="Open" class="android.widget.Button" clickable="true" bounds="[0,900][500,1000]"/>
<node text="" content-desc="More options" clickable="true" bounds="[980,100][1080,200]"/>
</node></hierarchy>
EOF2
expect "540 375 true" "$(ui_trace click "$H/trace.xml" "Gaps fixture (lab)")" "a row's text: the row a tap reaches"
expect "540 650 true" "$(ui_trace click "$H/trace.xml" "allow")" "a radio button, case aside"
ui_trace click "$H/trace.xml" "Permissions" >/dev/null && fail "a tap reached an element of two preferences' titles"
ok
ui_trace click "$H/trace.xml" "Twice" >/dev/null && fail "a text shown twice was tapped"
ok
ui_trace click "$H/trace.xml" "Nowhere" >/dev/null && fail "a text not on the screen was tapped"
ok
ui_trace dialog "$H/trace.xml" >/dev/null && fail "a page's own buttons read as a dialog"
ok
expect "Gaps fixture (lab) Allowed|Permissions Contacts|Allow|Open|More options" "$(ui_trace buttons "$H/trace.xml")" "the clickable elements' words"
expect "package=com.android.settings known=Permissions" "$(ui_trace known "$H/trace.xml" "Missing" "Permissions")" "the screen's control: its package and a known element"
expect "package=com.android.settings known=More_options" "$(ui_trace known "$H/trace.xml" "More options")" "a known content description"
expect "package=com.android.settings known=none" "$(ui_trace known "$H/trace.xml" "id:nav-phone")" "no known element"
sed 's/text="Don.t allow"/text="Don\xe2\x80\x99t allow"/' >"$H/trace-dialog.xml" <<'EOF2'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node text="" package="com.android.settings" bounds="[0,0][1080,2400]">
<node text="Allow notification access for Gaps fixture (lab)?" resource-id="android:id/alertTitle" bounds="[100,800][900,860]"/>
<node text="It will be able to read all notifications." resource-id="android:id/message" bounds="[100,900][900,1000]"/>
<node text="Don't allow" resource-id="android:id/button2" class="android.widget.Button" clickable="true" bounds="[500,1100][700,1200]"/><node text="Allow" resource-id="android:id/button1" class="android.widget.Button" clickable="true" bounds="[700,1100][900,1200]"/>
</node></hierarchy>
EOF2
expect "Allow notification access for Gaps fixture (lab)?	It will be able to read all notifications.	Allow|Don't allow	Allow notification access for Gaps fixture (lab)?|It will be able to read all notifications.|Don't allow|Allow" "$(ui_trace dialog "$H/trace-dialog.xml")" "a dialog: title, message, buttons from the positive one, every text"
expect "800 1150 button1" "$(ui_trace positive "$H/trace-dialog.xml")" "an AlertDialog's positive button"
# What the texts alone lose (M3's review, M-1): each checkable element's state and title, and each row's section, in
# the shapes of the kept smoke runs' raw dumps: Android 17's notification-access page (a Switch and four CheckBoxes beside
# their titles, not inside them), its Compose page of usage access (a checkable View around its title), Android 10's
# Contacts page (radio buttons with their own texts) and its list of switches ("ON" is a switch's own text, not its
# title), and a list of two sections read in two dumps, the second sharing half of the first.
cat >"$H/state-listener.xml" <<'EOF2'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node class="android.widget.FrameLayout" package="com.android.settings" text="" bounds="[0,0][1080,2400]">
<node class="androidx.recyclerview.widget.RecyclerView" resource-id="com.android.settings:id/recycler_view" text="" bounds="[0,300][1080,2400]">
<node class="android.widget.LinearLayout" clickable="true" text="" bounds="[0,300][1080,450]"><node class="android.widget.LinearLayout" text="" bounds="[0,300][1080,450]"><node class="android.widget.RelativeLayout" text="" bounds="[50,300][900,450]"><node class="android.widget.TextView" resource-id="android:id/title" text="Allow notification access" bounds="[50,320][900,380]"/></node><node class="android.widget.LinearLayout" resource-id="android:id/widget_frame" text="" bounds="[900,300][1080,450]"><node class="android.widget.Switch" resource-id="android:id/switchWidget" checkable="true" checked="true" enabled="true" text="" bounds="[920,340][1060,400]"/></node></node></node>
<node class="android.widget.LinearLayout" clickable="true" text="" bounds="[0,450][1080,600]"><node class="android.widget.LinearLayout" text="" bounds="[0,450][1080,600]"><node class="android.widget.RelativeLayout" text="" bounds="[50,450][900,600]"><node class="android.widget.TextView" resource-id="android:id/title" text="Real-time" bounds="[50,470][900,520]"/><node class="android.widget.TextView" resource-id="android:id/summary" text="Ongoing communication from apps in use" bounds="[50,520][900,580]"/></node><node class="android.widget.LinearLayout" resource-id="android:id/widget_frame" text="" bounds="[900,450][1080,600]"><node class="android.widget.CheckBox" resource-id="android:id/checkbox" checkable="true" checked="false" enabled="true" text="" bounds="[920,490][1060,560]"/></node></node></node>
</node></node></hierarchy>
EOF2
expect "check checked=true enabled=true Allow notification access
check checked=false enabled=true Real-time
row - | Allow notification access
row - | Real-time | Ongoing communication from apps in use" "$(ui_state "$H/state-listener.xml")" "Android 17's switch and check box, each with its title beside it"
cat >"$H/state-usage.xml" <<'EOF2'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node class="android.widget.FrameLayout" package="com.android.settings" text="" bounds="[0,0][1080,2400]">
<node class="android.widget.TextView" text="Gaps fixture (lab)" bounds="[50,300][900,360]"/>
<node class="android.view.View" text="" bounds="[0,400][1080,560]"><node class="android.view.View" checkable="true" checked="true" clickable="true" enabled="true" text="" bounds="[0,400][1080,560]"><node class="android.widget.TextView" text="Permit access to app usage data" bounds="[50,440][900,520]"/></node></node>
</node></hierarchy>
EOF2
expect "check checked=true enabled=true Permit access to app usage data
row - | Permit access to app usage data" "$(ui_state "$H/state-usage.xml")" "Android 17's Compose switch: a checkable View around its title"
cat >"$H/state-radio.xml" <<'EOF2'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node class="android.widget.FrameLayout" package="com.google.android.permissioncontroller" text="" bounds="[0,0][1080,2400]">
<node class="android.widget.RadioGroup" text="" bounds="[0,400][1080,700]"><node class="android.widget.RadioButton" resource-id="com.android.permissioncontroller:id/allow_radio_button" checkable="true" checked="true" clickable="true" enabled="true" text="Allow" bounds="[0,400][1080,550]"/><node class="android.widget.RadioButton" resource-id="com.android.permissioncontroller:id/deny_radio_button" checkable="true" checked="false" clickable="true" enabled="true" text="Deny" bounds="[0,550][1080,700]"/></node>
<node class="android.widget.LinearLayout" clickable="true" text="" bounds="[0,800][1080,950]"><node class="android.widget.TextView" text="Gaps fixture (lab)" bounds="[50,820][700,880]"/><node class="android.widget.Switch" resource-id="android:id/switch_widget" checkable="true" checked="true" enabled="true" text="ON" bounds="[900,840][1050,900]"/></node>
</node></hierarchy>
EOF2
expect "check checked=true enabled=true Allow
check checked=false enabled=true Deny
check checked=true enabled=true Gaps fixture (lab)
row - | Allow
row - | Deny
row - | Gaps fixture (lab) | ON" "$(ui_state "$H/state-radio.xml")" "Android 10's radio buttons by their own texts, and a switch's \"ON\" not its title"
# A switch before its title in its row: its own "OFF" is still not its title (the mutant s01).
cat >"$H/state-first.xml" <<'EOF2'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node class="android.widget.FrameLayout" package="com.android.settings" text="" bounds="[0,0][1080,2400]">
<node class="android.widget.LinearLayout" text="" bounds="[0,800][1080,950]"><node class="android.widget.Switch" checkable="true" checked="false" enabled="true" text="OFF" bounds="[30,840][180,900]"/><node class="android.widget.TextView" text="Permit usage access" bounds="[200,820][1000,880]"/></node>
</node></hierarchy>
EOF2
expect "check checked=false enabled=true Permit usage access" "$(ui_state "$H/state-first.xml")" "a switch before its title: its own text is not its title"
for i in 1 2 3; do
    {
        echo "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation=\"0\"><node class=\"android.widget.FrameLayout\" package=\"com.android.settings\" text=\"\" bounds=\"[0,0][1080,2400]\">"
        echo "<node class=\"androidx.recyclerview.widget.RecyclerView\" resource-id=\"com.android.settings:id/recycler_view\" text=\"\" bounds=\"[0,300][1080,2400]\">"
        case $i in
            1) rows="H:Allowed A:Gaps_fixture_(lab) A:Pixel_Launcher H:Not_allowed A:Android_Auto" ;;
            2) rows="A:Pixel_Launcher H:Not_allowed A:Android_Auto A:Contacts" ;;
            3) rows="A:Contacts A:Maps" ;;
        esac
        for r in $rows; do
            t=${r#*:}
            t=${t//_/ }
            if [ "${r%%:*}" = H ]; then
                echo "<node class=\"android.widget.LinearLayout\" text=\"\" bounds=\"[0,0][1080,100]\"><node class=\"android.widget.TextView\" resource-id=\"android:id/title\" text=\"$t\" bounds=\"[50,0][900,100]\"/></node>"
            else
                echo "<node class=\"android.widget.LinearLayout\" clickable=\"true\" text=\"\" bounds=\"[0,0][1080,100]\"><node class=\"android.widget.TextView\" resource-id=\"android:id/title\" text=\"$t\" bounds=\"[50,0][900,100]\"/></node>"
            fi
        done
        echo "</node></node></hierarchy>"
    } >"$H/state-list-$i.xml"
done
expect "row Allowed | Gaps fixture (lab)
row Allowed | Pixel Launcher
row Not allowed | Android Auto
row Not allowed | Contacts" "$(ui_state "$H/state-list-1.xml" "$H/state-list-2.xml")" "each row under its section's heading, across two dumps of one list"
# A third dump with no heading of its own: its new row under the heading carried from the dump before (the mutant s02).
contains "$(ui_state "$H/state-list-1.xml" "$H/state-list-2.xml" "$H/state-list-3.xml")" "row Not allowed | Maps" "a heading carried into a dump that shows none"
# On the kept smoke runs' raw dumps themselves, where this checkout keeps them.
K="$REAL/build/gaps-runs/20261212T123012Z-adb-trace-api37-grant-special-listener-install/boot-1/screens"
if [ -d "$K/r-listener-page" ] && [ -d "$K/r-contacts-apps" ] && [ -d "$K/r-contacts" ]; then
    contains "$(ui_state "$K"/r-listener-page/*.xml)" "check checked=true enabled=true Allow notification access" "Android 17's kept notification-access page"
    contains "$(ui_state "$K"/r-contacts-apps/*.xml)" "row Allowed | Gaps fixture (lab)" "Android 17's kept list of the Contacts permission"
    contains "$(ui_state "$K"/r-contacts/*.xml)" "check checked=true enabled=true Allow" "Android 17's kept Contacts page"
fi
expect "600 1150 true" "$(ui_trace click "$H/trace-dialog.xml" "Don't allow")" "a typographic apostrophe read as the plain one"
# A dialog of its own layout (Settings' notification-access warning from Android 13): a window short of the screen's
# corner, its buttons of a button's class with no android:id/button1.
cat >"$H/trace-own-dialog.xml" <<'EOF2'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node text="" package="com.android.settings" bounds="[63,700][1017,1700]">
<node text="Allow notification access for Gaps fixture (lab)?" resource-id="com.android.settings:id/title" bounds="[100,800][900,860]"/>
<node text="Gaps fixture (lab) will be able to read all notifications." resource-id="com.android.settings:id/prompt" bounds="[100,900][900,1000]"/>
<node text="Allow" resource-id="com.android.settings:id/allow_button" class="android.widget.Button" clickable="true" bounds="[100,1300][900,1400]"/>
<node text="Don't allow" resource-id="com.android.settings:id/deny_button" class="android.widget.Button" clickable="true" bounds="[100,1450][900,1550]"/>
</node></hierarchy>
EOF2
expect "Allow notification access for Gaps fixture (lab)?	Gaps fixture (lab) will be able to read all notifications.	Allow|Don't allow	Allow notification access for Gaps fixture (lab)?|Gaps fixture (lab) will be able to read all notifications.|Allow|Don't allow" "$(ui_trace dialog "$H/trace-own-dialog.xml")" "a dialog of its own layout"
sed 's/bounds="\[63,700\]\[1017,1700\]"/bounds="[0,0][1080,2400]"/' "$H/trace-own-dialog.xml" >"$H/trace-own-page.xml"
ui_trace dialog "$H/trace-own-page.xml" >/dev/null && fail "a full screen's buttons read as a dialog"
# The dialogs of the smoke runs of 2026-12-13 (lab/gaps-tools/test/m3-dialogs: the raw dumps, their attributes that
# ui_trace does not read left out): Settings' "Restricted setting" on Android 14, PermissionController's enhanced
# confirmation on 17, and Settings' notification-access confirmation of its own layout on both. Their words are outside
# the standard alert ids: every text is read, a restriction known by its words in any text, the expected confirmation
# accepted by its positive button.
D="$REAL/lab/gaps-tools/test/m3-dialogs"
expect "Restricted setting	For your security, this setting is currently unavailable.	OK|Learn more	Restricted setting|For your security, this setting is currently unavailable.|Learn more|OK" \
    "$(ui_trace dialog "$D/api34-restricted-setting.xml")" "Android 14's restricted setting: Settings' own title and message ids"
expect "App was denied access	Access to this permission can put your personal and financial info at risk. It's possible the app won't work properly without this restricted permission. Learn how to allow access	Close	App was denied access|Access to this permission can put your personal and financial info at risk. It's possible the app won't work properly without this restricted permission. Learn how to allow access|Close" \
    "$(ui_trace dialog "$D/api37-enhanced-confirmation.xml")" "Android 17's enhanced confirmation: PermissionController's own title id"
for v in 34 37; do
    line=$(ui_trace dialog "$D/api$v-listener-confirmation.xml")
    expect "Allow notification access for Gaps fixture (lab)?	The Gaps fixture (lab) app will be able to:	Allow|Deny" "$(cut -f1-3 <<<"$line")" "Android $v's notification-access confirmation"
    contains "$(cut -f4 <<<"$line")" "|Read your notifications|" "Android $v's confirmation: every text of its window"
    expect expected "$(dialog_verdict listener <<<"$line")" "Android $v's notification-access confirmation is the step's own"
    expect restricted "$(dialog_verdict listener <<<"$(ui_trace dialog "$D/api$v-$([ $v = 34 ] && echo restricted-setting || echo enhanced-confirmation).xml")")" "Android $v's restriction at the listener's step"
done
expect "540 1795 allow_button" "$(ui_trace positive "$D/api34-listener-confirmation.xml")" "Android 14's confirmation: Settings' allow_button"
expect "540 1764 allow_button" "$(ui_trace positive "$D/api37-listener-confirmation.xml")" "Android 17's confirmation: Settings' allow_button"
expect "894 1483 button1" "$(ui_trace positive "$D/api34-restricted-setting.xml")" "Android 14's restriction: its OK is button1"
expect "restricted" "$(dialog_verdict usage-access <<<"$(ui_trace dialog "$D/api37-enhanced-confirmation.xml")")" "Android 17's enhanced confirmation at usage access's step"
expect "expected" "$(dialog_verdict allow-restricted <<<"$(ui_trace dialog "$D/api34-restricted-setting.xml")")" "at the step allow-restricted, a restriction's words are its own"
# The words in a text that is neither the title nor the message: the step's own still, and so is the label anywhere.
sed 's/Allow notification access for Gaps fixture (lab)?/Allow access?/; s/The Gaps fixture (lab) app will be able to:/This app will be able to:/' "$D/api34-listener-confirmation.xml" >"$H/dialog-words.xml"
line=$(ui_trace dialog "$H/dialog-words.xml")
expect "Allow access?	This app will be able to:" "$(cut -f1-2 <<<"$line")" "the title and message without the step's words"
expect expected "$(dialog_verdict listener <<<"$line")" "the step's words in a third text"
expect unexpected "$(dialog_verdict usage-access <<<"$line")" "another step's dialog"
expect expected "$(dialog_verdict allow <<<"$(ui_trace dialog "$D/api37-listener-confirmation.xml")")" "the fixture's label is the step's own at any step"
# A dialog that is no step's: Google's, its words none of these.
cat >"$H/dialog-other.xml" <<'EOF2'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node text="" package="com.android.settings" bounds="[63,700][1017,1700]">
<node text="Turn on Play Protect?" resource-id="android:id/alertTitle" bounds="[100,800][900,860]"/>
<node text="Scan apps for harmful behaviour." resource-id="com.android.settings:id/summary" bounds="[100,900][900,1000]"/>
<node text="Allow" class="android.widget.Button" clickable="true" bounds="[100,1300][900,1400]"/>
<node text="Not now" class="android.widget.Button" clickable="true" bounds="[100,1450][900,1550]"/>
</node></hierarchy>
EOF2
line=$(ui_trace dialog "$H/dialog-other.xml")
expect "Turn on Play Protect?	Scan apps for harmful behaviour.	Allow|Not now" "$(cut -f1-3 <<<"$line")" "an AlertDialog's title, its message the next text"
expect unexpected "$(dialog_verdict listener <<<"$line")" "a dialog no step expects"
expect "500 1350 Allow" "$(ui_trace positive "$H/dialog-other.xml")" "the one clickable \"Allow\" without the standard ids"
sed 's/text="Not now"/text="allow"/' "$H/dialog-other.xml" >"$H/dialog-two.xml"
ui_trace positive "$H/dialog-two.xml" >/dev/null && fail "a positive button chosen of two \"Allow\""
ok
# Enhanced confirmation's reads (Android 15 and later): the smoke run on 17 found the service and an empty dump; a
# service the image lacks; a dump that names the package; the shell command's first line.
printf 'Service ecm_enhanced_confirmation: found\n' >"$H/ecm-check.txt"
printf '\n' >"$H/ecm-dump.txt"
: >"$H/ecm-cmd.txt"
expect "pkg=org.visadahyu.lab.gapsfixture answer=empty service=found printed=0 named=0 text=- cmd=-" \
    "$(ecm_record org.visadahyu.lab.gapsfixture ecm_enhanced_confirmation "$H/ecm-check.txt" "$H/ecm-dump.txt" "$H/ecm-cmd.txt")" "Android 17's empty dump of a service found"
printf 'Service ecm_enhanced_confirmation: not found\n' >"$H/ecm-check.txt"
printf "Can't find service: ecm_enhanced_confirmation\n" >"$H/ecm-dump.txt"
expect "pkg=org.visadahyu.lab.gapsfixture answer=no-service service=not-found printed=0 named=0 text=- cmd=-" \
    "$(ecm_record org.visadahyu.lab.gapsfixture ecm_enhanced_confirmation "$H/ecm-check.txt" "$H/ecm-dump.txt" "$H/ecm-cmd.txt")" "no such service"
printf 'ECM state:\n  org.visadahyu.lab.gapsfixture: guarded\n  com.example: not guarded\n' >"$H/ecm-dump.txt"
printf 'No shell command implementation.\n' >"$H/ecm-cmd.txt"
expect "pkg=org.visadahyu.lab.gapsfixture answer=read service=unread printed=3 named=1 text=org.visadahyu.lab.gapsfixture:_guarded cmd=No_shell_command_implementation." \
    "$(ecm_record org.visadahyu.lab.gapsfixture ecm_enhanced_confirmation "$H/ecm-check.txt.none" "$H/ecm-dump.txt" "$H/ecm-cmd.txt")" "a dump naming the package, a check not read"
# The system's record: dumpsys package's install source and permissions of one package's block only; appops' modes
# without their times; the notification listeners' section.
expect "install installerPackageName=null
install installInitiatingPackageName=com.android.shell
install originatingPackageName=null
install packageSource=1
permission kind=install name=android.permission.INTERNET granted=true flags=-
install installReason=0
permission kind=runtime name=android.permission.READ_CALL_LOG granted=false flags=USER_SENSITIVE_WHEN_GRANTED|RESTRICTION_INSTALLER_EXEMPT" "$(package_record org.visadahyu.lab.gapsinstallee <<'EOF2'
Packages:
  Package [org.visadahyu.lab.gapsinstallee] (1a2b3c):
    userId=10190
    installerPackageName=null
    installPermissionsFixed=true
    installInitiatingPackageName=com.android.shell
    originatingPackageName=null
    packageSource=1
    install permissions:
      android.permission.INTERNET: granted=true
    User 0: ceDataInode=1 installed=true installReason=0
      runtime permissions:
        android.permission.READ_CALL_LOG: granted=false, flags=[ USER_SENSITIVE_WHEN_GRANTED|RESTRICTION_INSTALLER_EXEMPT ]
  Package [org.visadahyu.lab.gapsfixture] (4d5e6f):
    installerPackageName=com.android.packageinstaller
EOF2
)" "the installee's record, its own block only"
expect "absent" "$(package_record org.visadahyu.lab.gapsinstallee <<<"Unable to find package: org.visadahyu.lab.gapsinstallee")" "no record"
expect "permission kind=runtime name=android.permission.READ_CALL_LOG granted=false flags=-
install fields=none" "$(package_record org.visadahyu.lab.gapsinstallee <<'EOF2'
  Package [org.visadahyu.lab.gapsinstallee] (1a2b3c):
    userId=10190
    User 0: ceDataInode=1 installed=true
      runtime permissions:
        android.permission.READ_CALL_LOG: granted=false
EOF2
)" "Android 10's record of an app installed over adb: no installer field"
expect "op=COARSE_LOCATION mode=foreground scope=uid
op=GET_USAGE_STATS mode=allow scope=package" "$(appops_modes <<<"Uid mode: COARSE_LOCATION: foreground
GET_USAGE_STATS: allow; time=+1m2s ago
  null=[
    Access: [top-s] 2026-12-12 10:00:00.000 (-1m2s)
  ]")" "appops' modes, never their times"
expect "answer=Error:_Unknown_operation_string:_ACCESS_RESTRICTED_SETTINGS" "$(appops_modes <<<"Error: Unknown operation string: ACCESS_RESTRICTED_SETTINGS")" "an op Android does not know"
expect "All notification listeners (1) in user 0:
ComponentInfo{org.visadahyu.lab.gapsfixture/org.visadahyu.lab.gapsfixture.FixtureListener}" "$(listener_section <<<"  Notification listeners:
    All notification listeners (1) in user 0:
      ComponentInfo{org.visadahyu.lab.gapsfixture/org.visadahyu.lab.gapsfixture.FixtureListener}
  Notification assistant services:
    none")" "the listeners' section, to the next section"
# lab/run.sh's arguments for adb-trace, refused before it touches anything: its parts, M3's purpose, the ways of a
# smoke run only and of a part that has them, and two boots of each way in a counted run.
for args in "--parts grant" "--parts bogus" "--parts slot" "--purpose m1" "--purpose m2" "--purpose third" \
    "--ways shell" "--ways shell --purpose m3" "--ways bogus --purpose smoke" "--ways shell,user --boots 3 --purpose smoke" \
    "--parts advanced --ways user --purpose smoke" "--boots 2" "--boots 3" "--parts advanced --boots 1" "--observer advanced"; do
    code=0
    # shellcheck disable=SC2086
    "$REAL/lab/run.sh" adb-trace 35 $args >/dev/null 2>&1 || code=$?
    expect 2 "$code" "adb-trace refused with '$args'"
done
# The purpose m3 is adb-trace's alone, and --ways is adb-trace's.
for args in "proc-net 35 --purpose m3" "one-vpn 35 --parts slot --purpose m3" "one-vpn 35 --parts slot --purpose smoke --ways shell"; do
    code=0
    # shellcheck disable=SC2086
    "$REAL/lab/run.sh" $args >/dev/null 2>&1 || code=$?
    expect 2 "$code" "refused: $args"
done
# lockdown's arguments (M4), refused before it touches anything: its one part, M4's purpose, the reference observer
# alone, three boots in a counted run, the smoke run's waits well formed; and the purpose m4 is lockdown's alone.
for args in "lockdown 35 --parts tunnel-down" "lockdown 35 --parts slot" "lockdown 35 --purpose m1" "lockdown 35 --purpose m3" \
    "lockdown 35 --observer advanced" "lockdown 35 --observer both" "lockdown 35 --boots 2" "lockdown 35 --ways shell --purpose smoke" \
    "proc-net 35 --purpose m4" "one-vpn 35 --parts slot --purpose m4"; do
    code=0
    # shellcheck disable=SC2086
    "$REAL/lab/run.sh" $args >/dev/null 2>&1 || code=$?
    expect 2 "$code" "refused: $args"
done

# --- lab/gaps-tools/snapshots.sh against a local tag ----------------------------------------------------------------
S="$H/snapshots"
mkdir -p "$S/docs/platform-gaps/runs/r1"
git -C "$S" init -q
head -1 "$REAL/docs/platform-gaps/results.csv" >"$S/docs/platform-gaps/results.csv"
echo a >"$S/docs/platform-gaps/runs/r1/a.txt"
java -cp "$CLASSES" org.visadahyu.lab.gapstools.GapsSums write "$S/docs/platform-gaps" platform-gaps-2026-12-01 >/dev/null
git -C "$S" add -A && git -C "$S" commit -qm snapshot
out=$("$REAL/lab/gaps-tools/snapshots.sh" "$S" "$CLASSES" 2>&1) || fail "a snapshot before its tag: $out"
contains "$out" "no such tag yet" "a snapshot before its tag"
git -C "$S" tag platform-gaps-2026-12-01
out=$("$REAL/lab/gaps-tools/snapshots.sh" "$S" "$CLASSES" 2>&1) || fail "the tagged snapshot: $out"
contains "$out" "the tagged results.csv is the one its sums record" "a tagged snapshot"
# results.csv may change after its tag.
# A row of the header's columns, each "x".
row=$(head -1 "$REAL/docs/platform-gaps/results.csv" | sed 's/[^,]*/x/g')
echo "$row" >>"$S/docs/platform-gaps/results.csv"
out=$("$REAL/lab/gaps-tools/snapshots.sh" "$S" "$CLASSES" 2>&1) || fail "results.csv after its tag: $out"
# The sums file at HEAD rewritten after its tag, to the new results.csv.
java -cp "$CLASSES" org.visadahyu.lab.gapstools.GapsSums write "$S/docs/platform-gaps" platform-gaps-2026-12-01 >/dev/null
out=$("$REAL/lab/gaps-tools/snapshots.sh" "$S" "$CLASSES" 2>&1) && fail "a sums file rewritten after its tag passed"
contains "$out" "is not the tag's copy of it" "a sums file rewritten after its tag"
git -C "$S" checkout -q -- docs/platform-gaps
# A tag whose results.csv is not the one its sums record.
echo "$row" >>"$S/docs/platform-gaps/results.csv"
git -C "$S" commit -qam "results changed before the tag"
git -C "$S" tag -f platform-gaps-2026-12-01 >/dev/null
out=$("$REAL/lab/gaps-tools/snapshots.sh" "$S" "$CLASSES" 2>&1) && fail "a tag of another results.csv passed"
contains "$out" "is not the results.csv that" "a tag of another results.csv"

# --- a throwaway repository with the lab, for lab/promote.sh and lab/run.sh -----------------------------------------
R="$H/repo"
mkdir -p "$R/docs/platform-gaps/runs" "$R/scripts"
cp -a "$REAL/lab" "$R/lab"
rm -rf "$R/lab/gaps-tools/test"
cp "$REAL/scripts/adb-ui.sh" "$REAL/scripts/check-lab-privacy.py" "$R/scripts/"
cp "$REAL/docs/platform-gaps/M1-PREREGISTRATION.md" "$REAL/docs/platform-gaps/M2-PREREGISTRATION.md" "$REAL/docs/platform-gaps/M3-PREREGISTRATION.md" \
    "$REAL/docs/platform-gaps/M4-PREREGISTRATION.md" "$R/docs/platform-gaps/"
head -1 "$REAL/docs/platform-gaps/ledger.csv" >"$R/docs/platform-gaps/ledger.csv"
PIN=$(printf 'the pinned build' | sha256sum | cut -d' ' -f1)
printf 'network_apk_sha256 %s\n' "$PIN" >"$R/docs/platform-gaps/m1-build.txt"
PIN2=$(printf 'the pinned build of M2' | sha256sum | cut -d' ' -f1)
printf 'network_apk_sha256 %s\n' "$PIN2" >"$R/docs/platform-gaps/m2-build.txt"
printf 'build/\n' >"$R/.gitignore"
# The lab's builds, stubbed: an app's build prints a file of its own, and the tools' build copies the built classes.
for app in gaps-probe gaps-fixture gaps-observer; do
    cat >"$R/lab/$app/build.sh" <<'EOF'
#!/usr/bin/env bash
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
mkdir -p "$root/build"
apk="$root/build/fake-$(basename "$(dirname "${BASH_SOURCE[0]}")")${1:-}.apk"
echo fake >"$apk"
# The fixture's build leaves the installee it carries beside its APK, as lab/gaps-fixture/build.sh does.
[ "$(basename "$(dirname "${BASH_SOURCE[0]}")")" != gaps-fixture ] || echo installee >"$root/build/gaps-installee.apk"
# The installers control, the fixture's carrier, leaves the fixture it carries beside its APK (M3's review, M-4).
[ "${1:-}" != --installers ] || echo fake >"$root/build/gaps-fixture.apk"
echo "$apk"
EOF
done
cat >"$R/lab/gaps-tools/build.sh" <<'EOF'
#!/usr/bin/env bash
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
rm -rf "$root/build/gaps-tools" && mkdir -p "$root/build/gaps-tools"
cp -a "$GAPS_TEST_CLASSES" "$root/build/gaps-tools/classes"
EOF
export GAPS_TEST_CLASSES="$CLASSES"
git -C "$R" init -q
git -C "$R" add -A
git -C "$R" commit -qm "the lab"
LEDGER="$R/docs/platform-gaps/ledger.csv"
HOLD="$R/build/gaps-hold/ledger.csv"

# A synthetic run of one boot of proc-net, as lab/run.sh writes it, under build/gaps-out/$1; the lines $2 added to
# its run.txt, and probe_commit $3 (HEAD by default).
synthetic() {
    local dir="$R/build/gaps-out/$1"
    mkdir -p "$dir"
    {
        printf 'behaviour proc-net\nandroid 15\napi 35\ndate 2026-11-29T10:00:00Z\nprobe_commit %s\npurpose m1\ntrials 1\n' "${3:-$(git -C "$R" rev-parse --short=12 HEAD)}"
        printf 'run runs/%s\n%s' "$1" "$2"
    } >"$dir/run.txt"
    for file in image.txt capture.txt uids.txt rows.csv; do echo x >"$dir/$file"; done
    echo "$dir"
}
# Promotes $1 and expects a refusal that says $2, with its ledger line.
refused() {
    local out
    out=$("$R/lab/promote.sh" "$1" 2>&1) && fail "promoted: $1"
    contains "$out" "$2" "promote's refusal"
    contains "$(tail -1 "$LEDGER")" ",not-promoted," "promote's ledger line"
    # The ledger is public: a path in a refusal's words is written from the repository's root, never the computer's folders.
    ! grep -qF "$R/" "$LEDGER" || fail "the ledger names a folder of this computer: $(tail -1 "$LEDGER")"
}
refused "$(synthetic dirty "" "$(git -C "$R" rev-parse --short=12 HEAD)-dirty")" "its tools had changes not committed"
refused "$(synthetic unknown "" 0123456789ab)" "is not in this repository"
refused "$(synthetic unrecorded "network_apk_sha256 $PIN
network_built_from unrecorded
")" "has no record of what it was built from"
refused "$(synthetic mismatch "network_apk_sha256 $PIN
network_built_from record-does-not-match
")" "is not the one its record names"
refused "$(synthetic dirtybuild "network_apk_sha256 $PIN
network_built_from 0123456789abcdef-dirty
")" "built with changes not committed"
refused "$(synthetic other "network_apk_sha256 $(printf other | sha256sum | cut -d' ' -f1)
network_built_from 0123456789abcdef
")" "is not M1's"
refused "$(synthetic stale "")" "is not what GapsRows makes of its raw output now"
smoke=$(synthetic smokerun "")
sed -i 's/^purpose m1$/purpose smoke/' "$smoke/run.txt"
refused "$smoke" "a smoke run tests the tools and is never promoted"
# Tools older than the pre-registration's last commit.
older=$(synthetic older "" "$(git -C "$R" rev-parse --short=12 HEAD)")
echo "A dated change." >>"$R/docs/platform-gaps/M1-PREREGISTRATION.md"
git -C "$R" commit -qam "the pre-registration changed"
refused "$older" "are older than the pre-registration's last commit"

# M2's runs (docs/platform-gaps/M2-PREREGISTRATION.md): one-vpn's, purpose m2, under M2's page and m2-build.txt.
# A synthetic run of one boot of one-vpn's part $2 under build/gaps-out/$1; the lines $3 added to its run.txt, the
# purpose $4 (m2 by default) and probe_commit $5 (HEAD by default).
ACCESS='special_access run_grants=none hidden_api_policy=null get_app_ops_stats_granted=none'
synthetic_m2() {
    local dir="$R/build/gaps-out/$1"
    mkdir -p "$dir"
    {
        printf 'behaviour one-vpn\nandroid 15\napi 35\ndate 2026-12-11T10:00:00Z\nprobe_commit %s\npurpose %s\ntrials 1\nparts %s\n' \
            "${5:-$(git -C "$R" rev-parse --short=12 HEAD)}" "${4:-m2}" "$2"
        printf 'run runs/%s\n%s' "$1" "$3"
    } >"$dir/run.txt"
    for file in image.txt capture.txt uids.txt rows.csv; do echo x >"$dir/$file"; done
    echo "$dir"
}
refused "$(synthetic_m2 m2under-m1 slot "$ACCESS
alone yes
" m1)" "a one-vpn run is counted under M2's pre-registration: its purpose is m2, not m1"
m2other=$(synthetic m2-proc-net "")
sed -i 's/^purpose m1$/purpose m2/' "$m2other/run.txt"
refused "$m2other" "the purpose m2 is one-vpn's (M2's pre-registration), not proc-net's"
refused "$(synthetic_m2 m2-no-access slot "alone yes
")" "run.txt records no special_access line"
refused "$(synthetic_m2 m2-granted slot "special_access run_grants=none hidden_api_policy=null get_app_ops_stats_granted=org.visadahyu.lab.gapsprobe
alone yes
")" "a reader may have had special access"
refused "$(synthetic_m2 m2-hidden slot "special_access run_grants=none hidden_api_policy=1 get_app_ops_stats_granted=none
alone yes
")" "a reader may have had special access"
# The grants a boot's steps made are recorded and never refused: a run that lists the probe's ACCESS_LOCAL_NETWORK and
# the lab VPNs' consents passes the gate and reaches the rows' check.
refused "$(synthetic_m2 m2-grants slot "special_access run_grants=org.visadahyu.lab.gapsprobe:ACCESS_LOCAL_NETWORK,org.visadahyu.lab.gapsobserver:ACTIVATE_VPN hidden_api_policy=null get_app_ops_stats_granted=none
alone yes
")" "is not what GapsRows makes of its raw output now"
refused "$(synthetic_m2 m2-advanced-none advanced "$ACCESS
alone yes
")" "names no build of Advanced (network_apk_sha256)"
refused "$(synthetic_m2 m2-advanced-m1 advanced "network_apk_sha256 $PIN
network_built_from 0123456789abcdef
$ACCESS
alone yes
")" "is not M2's"
# While m2-build.txt pins no build (its placeholder), every run of the part advanced is refused.
cp "$R/docs/platform-gaps/m2-build.txt" "$H/m2-build.txt"
printf 'network_apk_sha256 PLACEHOLDER-the-64-hex-SHA-256\n' >"$R/docs/platform-gaps/m2-build.txt"
refused "$(synthetic_m2 m2-unpinned advanced "network_apk_sha256 $PIN2
network_built_from 0123456789abcdef
$ACCESS
alone yes
")" "pins no build of Advanced"
cp "$H/m2-build.txt" "$R/docs/platform-gaps/m2-build.txt"
# Runs that pass M2's checks reach the rows' check (whose rows.csv here is not GapsRows's): the part slot, and the
# part advanced on M2's pinned build.
refused "$(synthetic_m2 m2-slot slot "$ACCESS
alone yes
")" "is not what GapsRows makes of its raw output now"
refused "$(synthetic_m2 m2-advanced advanced "network_apk_sha256 $PIN2
network_built_from 0123456789abcdef
$ACCESS
alone yes
")" "is not what GapsRows makes of its raw output now"
# Tools older than M2's page's last commit are refused for an M2 run; an M1 run of the same tools is checked against
# M1's page alone, and reaches the rows' check.
m2older=$(synthetic_m2 m2-older slot "$ACCESS
alone yes
")
m1beside=$(synthetic m1-beside-m2 "")
echo "A dated change." >>"$R/docs/platform-gaps/M2-PREREGISTRATION.md"
git -C "$R" commit -qam "M2's pre-registration changed"
refused "$m2older" "are older than the pre-registration's last commit"
contains "$(tail -1 "$LEDGER")" "M2-PREREGISTRATION.md" "the refusal names M2's page"
refused "$m1beside" "is not what GapsRows makes of its raw output now"

# M3's runs (docs/platform-gaps/M3-PREREGISTRATION.md): adb-trace's, purpose m3, under M3's page; its part advanced on
# M2's pinned build (m2-build.txt). A synthetic run of one boot of adb-trace's parts $2 under build/gaps-out/$1; the
# lines $3 added to its run.txt, the purpose $4 (m3 by default) and probe_commit $5 (HEAD by default).
synthetic_m3() {
    local dir="$R/build/gaps-out/$1"
    mkdir -p "$dir"
    {
        printf 'behaviour adb-trace\nandroid 15\napi 35\ndate 2026-12-13T10:00:00Z\nprobe_commit %s\npurpose %s\ntrials 1\nparts %s\n' \
            "${5:-$(git -C "$R" rev-parse --short=12 HEAD)}" "${4:-m3}" "$2"
        printf 'run runs/%s\n%s' "$1" "$3"
    } >"$dir/run.txt"
    for file in image.txt capture.txt uids.txt rows.csv; do echo x >"$dir/$file"; done
    echo "$dir"
}
refused "$(synthetic_m3 m3under-m2 grant,special,listener,install "$ACCESS
alone yes
" m2)" "an adb-trace run is counted under M3's pre-registration: its purpose is m3, not m2"
m3other=$(synthetic m3-proc-net "")
sed -i 's/^purpose m1$/purpose m3/' "$m3other/run.txt"
refused "$m3other" "the purpose m3 is adb-trace's (M3's pre-registration), not proc-net's"
refused "$(synthetic_m2 m3-one-vpn slot "$ACCESS
alone yes
" m3)" "a one-vpn run is counted under M2's pre-registration: its purpose is m2, not m3"
refused "$(synthetic_m3 m3-no-access grant,special,listener,install "alone yes
")" "run.txt records no special_access line"
refused "$(synthetic_m3 m3-advanced-none advanced "$ACCESS
alone yes
")" "a run of adb-trace's part advanced names no build of Advanced (network_apk_sha256)"
refused "$(synthetic_m3 m3-advanced-m1 advanced "network_apk_sha256 $PIN
network_built_from 0123456789abcdef
$ACCESS
alone yes
")" "is not M2's"
# Runs that pass M3's checks reach the rows' check, which refuses a counted adb-trace run of no boots: the four
# changes, and the part advanced on M2's pinned build.
refused "$(synthetic_m3 m3-changes grant,special,listener,install "$ACCESS
alone yes
")" "GapsRows refuses its rows: refused: a counted adb-trace run is a run of boots"
refused "$(synthetic_m3 m3-advanced advanced "network_apk_sha256 $PIN2
network_built_from 0123456789abcdef
$ACCESS
alone yes
")" "GapsRows refuses its rows: refused: a counted adb-trace run is a run of boots"
# Tools older than M3's page's last commit are refused for an M3 run.
m3older=$(synthetic_m3 m3-older grant,special,listener,install "$ACCESS
alone yes
")
echo "A dated change." >>"$R/docs/platform-gaps/M3-PREREGISTRATION.md"
git -C "$R" commit -qam "M3's pre-registration changed"
refused "$m3older" "are older than the pre-registration's last commit"
contains "$(tail -1 "$LEDGER")" "M3-PREREGISTRATION.md" "the refusal names M3's page"

# M4's runs (docs/platform-gaps/M4-PREREGISTRATION.md): lockdown's, purpose m4, under M4's page, with no build of
# Advanced. A synthetic run of three boots of lockdown under build/gaps-out/$1; the lines $2 added to every run.txt, the
# purpose $3 (m4 by default) and probe_commit $4 (HEAD by default); $5 "no-facts" leaves boot 2's lockdown.txt out.
synthetic_m4() {
    local dir="$R/build/gaps-out/$1" i commit=${4:-$(git -C "$R" rev-parse --short=12 HEAD)}
    mkdir -p "$dir"
    printf 'behaviour lockdown\nandroid 15\napi 35\ndate 2026-12-16T01:00:00Z\nprobe_commit %s\npurpose %s\ntrials 1\nboots 3\nobservers reference,reference,reference\nparts tunnel-up\nrun runs/%s\n%s' \
        "$commit" "${3:-m4}" "$1" "$2" >"$dir/run.txt"
    echo x >"$dir/rows.csv"
    for i in 1 2 3; do
        mkdir -p "$dir/boot-$i"
        printf 'behaviour lockdown\nandroid 15\napi 35\nprobe_commit %s\npurpose %s\nboot %s/3\nobserver reference\nparts tunnel-up\nalone yes\n%s' \
            "$commit" "${3:-m4}" "$i" "$2" >"$dir/boot-$i/run.txt"
        for file in image.txt capture.txt uids.txt lockdown.txt lockdown-flows.txt; do echo x >"$dir/boot-$i/$file"; done
    done
    [ "${5:-}" != no-facts ] || rm "$dir/boot-2/lockdown.txt"
    echo "$dir"
}
refused "$(synthetic_m4 m4under-m3 "" m3)" "a lockdown run is counted under M4's pre-registration: its purpose is m4, not m3"
m4other=$(synthetic m4-proc-net "")
sed -i 's/^purpose m1$/purpose m4/' "$m4other/run.txt"
refused "$m4other" "the purpose m4 is lockdown's (M4's pre-registration), not proc-net's"
refused "$(synthetic_m3 m4-adb-trace grant,special,listener,install "$ACCESS
alone yes
" m4)" "an adb-trace run is counted under M3's pre-registration: its purpose is m3, not m4"
refused "$(synthetic_m4 m4-no-facts "" "" "" no-facts)" "no boot-2/lockdown.txt in the run"
refused "$(synthetic_m4 m4-advanced "network_apk_sha256 $PIN2
network_built_from 0123456789abcdef
")" "a lockdown run names a build of Advanced"
# A run that passes M4's checks reaches the rows' check (here its boots' raw output is a stub).
refused "$(synthetic_m4 m4-rows "")" "GapsRows refuses its rows"
# Tools older than M4's page's last commit are refused for an M4 run.
m4older=$(synthetic_m4 m4-older "")
echo "A dated change." >>"$R/docs/platform-gaps/M4-PREREGISTRATION.md"
git -C "$R" commit -qam "M4's pre-registration changed"
refused "$m4older" "are older than the pre-registration's last commit"
contains "$(tail -1 "$LEDGER")" "M4-PREREGISTRATION.md" "the refusal names M4's page"

# --- lab/run.sh on a fake SDK ----------------------------------------------------------------------------------------
if [ "$(getconf _NPROCESSORS_ONLN)" -lt 12 ]; then
    echo "!! lab/run.sh's ends were NOT RUN here: they need a computer of 12 threads or more; $passed checks passed"
    exit 0
fi
# The computer as lab/run.sh reads it, in $H/machine-bin: the free memory is what $H/meminfo says, at first just enough for
# one emulator (14 GB beside its 4 GB), and no other emulator runs. All else is the computer's own awk's and pgrep's.
mkdir -p "$H/machine-bin"
cat >"$H/machine-bin/awk" <<EOF
#!/usr/bin/env bash
[ "\${!#}" != /proc/meminfo ] || set -- "\${@:1:\$#-1}" "$H/meminfo"
exec $(type -P awk) "\$@"
EOF
cat >"$H/machine-bin/pgrep" <<EOF
#!/usr/bin/env bash
case "\$*" in *qemu-system*) [ "\${1:-}" != -c ] || echo 0; exit 1 ;; esac
exec $(type -P pgrep) "\$@"
EOF
chmod +x "$H/machine-bin/awk" "$H/machine-bin/pgrep"
export PATH="$H/machine-bin:$PATH"
memory() { printf 'MemTotal:       64000000 kB\nMemFree:          100000 kB\nMemAvailable:   %s kB\n' $(($1 * 1024)) >"$H/meminfo"; }
ENOUGH=$((14336 + 4096))
memory "$ENOUGH"
SDK="$H/sdk"
mkdir -p "$SDK/platform-tools" "$SDK/emulator" "$SDK/cmdline-tools/latest/bin" "$SDK/system-images/android-35/google_apis/x86_64" "$H/state"
echo "Pkg.Revision=9" >"$SDK/system-images/android-35/google_apis/x86_64/source.properties"
cat >"$SDK/platform-tools/adb" <<'EOF'
#!/usr/bin/env bash
# A fake adb: it answers lab/run.sh's commands for a boot of proc-net. FAKE_PROC=read makes the probe read
# /proc/net/tcp (not held: a trigger); FAKE_FAIL=uids makes the list of UIDs fail, FAKE_FAIL=shutdown ends the run.
S=$FAKE_STATE
[ "${1:-}" != -s ] || shift 2
cmd=${1:-}
shift || true
# Every call, for the checks of what a run asked (lockdown's: no step stops the VPN, the emulator killed at the end).
echo "$cmd $*" >>"$S/adb.log"
case $cmd in
    devices) echo "List of devices attached"; exit 0 ;;
    install) echo Success; exit 0 ;;
    logcat)
        # A clear or a dump wherever its flag stands: lab/run.sh clears with "logcat -b main -c", which a test of the
        # first word alone took for the stream, whose tail never ends (the gate's hang on this computer, 2026-12-10).
        case " $* " in *" -c "*) : >"$S/logcat"; exit 0 ;; esac
        case " $* " in *" -d "*) exit 0 ;; esac
        touch "$S/logcat"
        exec tail -n +1 -F "$S/logcat" 2>/dev/null ;;
    emu)
        case ${1:-} in
            avd) cat "$S/avd"; echo OK ;;
            kill) kill "$(cat "$S/emu.pid")" 2>/dev/null; echo OK ;;
            *) echo OK ;;
        esac
        exit 0 ;;
    shell) ;;
    *) exit 0 ;;
esac
# FAKE_FACTS=foreign: what the image's identity and the covariates are read from answers in another shape.
if [ "${FAKE_FACTS:-}" = foreign ]; then
    case "$*" in "getprop ro.build."[fiv]*[dty] | "getprop ro.build.version.security_patch" | "dumpsys package com.google.android.modulemetadata" | "pm list packages --"*) echo "no answer: $*"; exit 0 ;; esac
fi
case "$*" in
    "getprop ro.build.id") echo AE3A.1 ;;
    "getprop ro.apex.updatable") echo true ;;
    # Booted once this run's own emulator is up, which writes its process last: on a busy computer it may be slower than adb's
    # first question, and the name of the run before would answer.
    "getprop sys.boot_completed") ! kill -0 "$(cat "$S/emu.pid" 2>/dev/null || echo none)" 2>/dev/null || echo 1 ;;
    "getprop ro.boot.qemu") echo 1 ;;
    "getprop persist.sys.timezone") echo Etc/UTC ;;
    "getprop ro.build.version.sdk") echo 35 ;;
    "getprop ro.build.fingerprint") echo google/sdk_gphone64_x86_64/emu64xa:15/AE3A/1:userdebug/dev-keys ;;
    "getprop ro.build.version.security_patch") echo 2024-09-05 ;;
    "dumpsys wifi") echo "Wi-Fi is disabled" ;;
    # Enhanced confirmation as the smoke run on Android 17 read it: the service found, its dump empty.
    "service check ecm_enhanced_confirmation") echo "Service ecm_enhanced_confirmation: found" ;;
    # The cellular network, gone while lockdown's mobile data is off or airplane mode on; lockdown's VPN once always-on is
    # set; PermissionMonitor's lockdown filtering rules then too.
    "dumpsys connectivity")
        [ -f "$S/data-off" ] || [ -f "$S/airplane" ] || echo "  NetworkAgentInfo{network{100}  handle{1}  ni{MOBILE[LTE] CONNECTED extra: }}"
        if [ -s "$S/always-on" ]; then
            # The VPN's capabilities name CELLULAR before its own CONNECTED, as a pattern that does not read the agent's
            # own ni would take for the cellular network (M4's review, minor 5).
            echo "  NetworkAgentInfo{network{101}  handle{2}  nc{[ Transports: CELLULAR|VPN OwnerUid: 10211 ]}  ni{VPN CONNECTED extra: VPN:org.visadahyu.lab.gapsobserver}}"
            printf 'Lockdown filtering rules:\n  UIDs: 0-10210\n  UIDs: 10212-99999\n\n'
        fi ;;
    "dumpsys package com.google.android.modulemetadata") echo "    versionName=2024-07-01" ;;
    "pm list packages --apex-only --show-versioncode") echo "package:com.google.android.resolv versionCode:350820300" ;;
    "cmd package list packages -U")
        [ "${FAKE_FAIL:-}" != uids ] || exit 1
        echo "package:org.visadahyu.lab.gapsprobe uid:10210" ;;
    "cmd package list packages -U org.visadahyu.lab.gapsprobe") echo "package:org.visadahyu.lab.gapsprobe uid:10210" ;;
    "cmd package list packages -U org.visadahyu.lab.gapsobserver") echo "package:org.visadahyu.lab.gapsobserver uid:10211" ;;
    # lockdown (M4): the network's events, the settings it sets and reads, the probe's sends, the observer's mode and dump,
    # the kernel's rule, the counters (the network stack's growing at every read, the probe's after its p0 sends), the
    # check's probes, the packages.
    "svc data disable") touch "$S/data-off" ;;
    "svc data enable") rm -f "$S/data-off" ;;
    # FAKE_TUNNEL=drop: the observer's tunnel goes down at p1's airplane mode (M4's review, M-1).
    "cmd connectivity airplane-mode enable") touch "$S/airplane"; [ "${FAKE_TUNNEL:-}" != drop ] || [ ! -s "$S/always-on" ] || touch "$S/tunnel-down" ;;
    "cmd connectivity airplane-mode disable") rm -f "$S/airplane" ;;
    "settings get global airplane_mode_on") [ -f "$S/airplane" ] && echo 1 || echo 0 ;;
    "settings put global private_dns_mode off") echo off >"$S/private-dns" ;;
    "settings get global private_dns_mode") cat "$S/private-dns" 2>/dev/null || echo null ;;
    "settings put secure always_on_vpn_app "*) all="$*"; echo "${all##* }" >"$S/always-on" ;;
    "settings put secure always_on_vpn_lockdown "*) all="$*"; echo "${all##* }" >"$S/lockdown" ;;
    "settings get secure always_on_vpn_app") cat "$S/always-on" 2>/dev/null || echo null ;;
    "settings get secure always_on_vpn_lockdown") cat "$S/lockdown" 2>/dev/null || echo null ;;
    "appops get "*" ACTIVATE_VPN") echo "ACTIVATE_VPN: allow" ;;
    *"--es behaviour lockdown --es step "*)
        all="$*"
        step=${all##*--es step }
        step=${step%% *}
        [ "$step" != p0 ] || touch "$S/p0-sent"
        # The probe's p0 payload in the capture, stamped now (FAKE_CLOCK_SHIFT ms added: a capture whose clock is not the
        # host's), by which lockdown's readers check the capture's clock.
        if [ "$step" = p0 ] && [ -s "$S/pcap" ] && [ "${FAKE_PCAP:-}" != corrupt ]; then
            python3 -I -c 'import struct, sys, time
t = int(time.time() * 1000) + int(sys.argv[2])
frame = bytes(12) + b"\x08\x00" + b"gaps-lockdown p0"
open(sys.argv[1], "ab").write(struct.pack("<4I", t // 1000, t % 1000 * 1000, len(frame), len(frame)) + frame)' "$(cat "$S/pcap")" "${FAKE_CLOCK_SHIFT:-0}"
        fi
        [ "$step" != p1 ] || touch "$S/p1-sent"
        {
            if [ "$step" = p0 ]; then echo "lockdown p0 send kind=tcp answer=connected ms=2.0 error=-"
            else echo "lockdown $step send kind=tcp answer=error ms=5000.0 error=SocketTimeoutException:connect_timed_out"; fi
            echo "lockdown $step send kind=udp answer=sent ms=0.3 error=-"
            echo "lockdown $step send kind=dns name=$step-abc.lockdown.gaps.example answer=none ms=9.0 error=-"
            echo "lockdown $step done"
        } >>"$S/logcat" ;;
    *"GapsObserver --es action mode --es routes all --es apps every")
        echo "vpn pkg=org.visadahyu.lab.gapsobserver action=mode routes=all apps=every stored=true time=1" >>"$S/logcat" ;;
    "dumpsys activity service org.visadahyu.lab.gapsobserver/org.visadahyu.lab.gapsobserver.ObserverService")
        if [ -s "$S/always-on" ]; then
            if [ -f "$S/tunnel-down" ]; then tunnel="state=down fd_open=false"; else tunnel="state=up fd_open=true"; fi
            printf 'running true\nobserver routes=all apps=every mode=stored ttl=300 since=5 list=every\ntunnel %s since=5 starts=1\n' "$tunnel"
            printf 'lockdown is_always_on=true is_lockdown_enabled=true\nflows kept=3 max=4096 overflow=0\n'
            if [ -f "$S/p1-sent" ]; then
                echo "flow tcp 10.222.0.1:40020 10.0.2.2:8792 10210 seen first=7 ask_us=9 packets=3 - - -"
                echo "flow udp 10.222.0.1:40021 10.0.2.2:8796 10210 seen first=7 ask_us=9 packets=1 - - -"
                echo "flow udp 10.222.0.1:40022 10.222.0.53:53 10210 seen first=7 ask_us=9 packets=1 - p1-abc.lockdown.gaps.example -"
            fi
            echo "vpn pkg=org.visadahyu.lab.gapsobserver fd_open=true"
        fi ;;
    "ip -4 rule show")
        echo "0:	from all lookup local"
        [ ! -s "$S/always-on" ] || echo "14000:	from all fwmark 0x0/0x20000 iif lo uidrange 0-10210 prohibit" ;;
    "ip -6 rule show") echo "0:	from all lookup local" ;;
    "dumpsys netstats --poll")
        # FAKE_POLL=refused: the shell's poll refused, as Android 11's and 12's images refuse it; su's then answers.
        if [ "${FAKE_POLL:-}" = refused ]; then
            echo "Security exception: Requires one of the following permissions: android.permission.NETWORK_STACK, android.permission.MAINLINE_NETWORK_STACK."
        else echo "Forced poll"; fi ;;
    "su 0 dumpsys netstats --poll") echo "Forced poll" ;;
    "dumpsys netstats --uid --tag")
        n=$(($(cat "$S/netstats-reads" 2>/dev/null || echo 0) + 1))
        echo "$n" >"$S/netstats-reads"
        ident="[{type=0, ratType=COMBINED, subscriberId=310260000000000, metered=true, defaultNetwork=true, oemManaged=OEM_NONE, subId=1}]"
        printf 'Active interfaces:\n  iface=eth0 ident=[x]\nUID stats:\n  History since boot:\n'
        printf '    ident=%s uid=1073 set=DEFAULT tag=0x0\n      NetworkStatsHistory: bucketDuration=7200\n        st=1 rb=%d rp=1 tb=%d tp=1 op=0\n' "$ident" $((200 * n)) $((100 * n))
        [ ! -f "$S/p0-sent" ] || printf '    ident=%s uid=10210 set=DEFAULT tag=0x0\n      NetworkStatsHistory: bucketDuration=7200\n        st=1 rb=300 rp=1 tb=500 tp=1 op=0\n' "$ident"
        printf 'UID tag stats:\n  History since boot:\n'
        printf '    ident=%s uid=1073 set=DEFAULT tag=0xffffff81\n      NetworkStatsHistory: bucketDuration=7200\n        st=1 rb=%d rp=1 tb=%d tp=1 op=0\n' "$ident" $((80 * n)) $((50 * n))
        printf 'InterfaceMapUpdater:\n  x\n' ;;
    "dumpsys network_stack")
        echo "  PROBE_DNS connectivitycheck.gstatic.com 3ms OK 192.0.2.7"
        echo "  PROBE_HTTP http://connectivitycheck.gstatic.com/generate_204 time=10ms ret=204 request={} headers={}"
        echo "  PROBE_HTTPS https://www.google.com/generate_204 time=12ms ret=204 request={} headers={}" ;;
    "pm list packages --show-versioncode") echo "package:com.google.android.networkstack versionCode:350000000" ;;
    "dumpsys package packages")
        printf 'Packages:\n  Package [com.android.networkstack.tethering] (a):\n    userId=1073\n    versionCode=35 minSdk=30 targetSdk=35\n'
        printf '    pkgFlags=[ SYSTEM HAS_CODE ]\n    privatePkgFlags=[ PRIVILEGED ]\n    install permissions:\n      android.permission.NETWORK_STACK: granted=true\n'
        printf '  Package [org.visadahyu.lab.gapsprobe] (b):\n    appId=10210\n    versionCode=1 minSdk=29 targetSdk=37\n    pkgFlags=[ HAS_CODE ]\n' ;;
    *"--es behaviour proc-net --es step once"*)
        if [ "${FAKE_FAIL:-}" = shutdown ]; then
            # The computer shuts down: the boot and its run, this fake's ancestors that are lab/run.sh, get a TERM.
            p=$PPID
            runs=()
            while [ "${p:-1}" -gt 1 ]; do
                ! tr '\0' ' ' <"/proc/$p/cmdline" | grep -q '/run\.sh proc-net' || runs+=("$p")
                p=$(sed -n 's/^PPid:[[:space:]]*//p' "/proc/$p/status")
            done
            kill -TERM "${runs[@]}"
            exit 0
        fi
        {
            for f in tcp tcp6 udp udp6 unix route; do
                if [ "$f" = tcp ] && [ "${FAKE_PROC:-}" = read ]; then echo "proc-net once file=tcp answer=read lines=7"
                else echo "proc-net once file=$f answer=refused error=EACCES"; fi
            done
            echo "proc-net once done"
        } >>"$S/logcat" ;;
    # adb-trace (M3): the screen on top (the fixture's, Settings', or the launcher's) kept in $S/top; the fixture asks
    # for its Confirm and, once tapped, logs its reads; the readers and the installee log their steps; pm install, the
    # listener and the installee's path kept as the shell's changes make them.
    *"GapsFixture --es reads "*)
        echo fixture >"$S/top"
        all="$*"
        reads=${all##*--es reads }
        echo "${reads%% *}" >"$S/reads"
        echo "fixture waiting confirm" >>"$S/logcat" ;;
    *"--es behaviour adb-trace --es step "*)
        all="$*"
        step=${all##*--es step }
        step=${step%% *}
        printf 'package=x target=37\nadb-trace %s reader package=x target=37 sdk=35 uid=10200\nadb-trace %s done\n' "$step" "$step" >>"$S/logcat" ;;
    *"GapsInstallee --es step "*)
        all="$*"
        step=${all##*--es step }
        step=${step%% *}
        printf 'installee %s source package=org.visadahyu.lab.gapsinstallee answer=read installing=null\ninstallee %s done\n' "$step" "$step" >>"$S/logcat" ;;
    # The fixture's carrier (M3's review, M-4): it opens the package installer for the fixture, whose Install, then
    # Done, a tap each, installs it and closes.
    *"CarrierInstall --es step sideload"*)
        echo installer >"$S/top"
        echo "adb-trace sideload install uri=content://org.visadahyu.lab.gapsprobe.installers.apk/gaps-fixture.apk type=x bytes=1 sha256=ab can_request=true answer=opened" >>"$S/logcat" ;;
    "am start -W -f 0x10008000 -a "*) echo settings >"$S/top" ;;
    "input keyevent KEYCODE_HOME") echo home >"$S/top" ;;
    "input tap "*)
        if [ "$(cat "$S/top" 2>/dev/null)" = installer ]; then
            touch "$S/fixture"
            echo installed >"$S/top"
        elif [ "$(cat "$S/top" 2>/dev/null)" = installed ]; then
            echo home >"$S/top"
        elif [ "$(cat "$S/top" 2>/dev/null)" = fixture ]; then
            echo home >"$S/top"
            {
                echo "fixture confirmed"
                [ "$(cat "$S/reads")" != self,installee,usage ] || echo "fixture self kind=grant permission=android.permission.READ_CONTACTS answer=granted at=1"
                echo "fixture done"
            } >>"$S/logcat"
        fi ;;
    "dumpsys activity activities")
        case $(cat "$S/top" 2>/dev/null) in
            fixture) echo "  topResumedActivity=ActivityRecord{1 u0 org.visadahyu.lab.gapsfixture/.GapsFixture t1}" ;;
            settings) echo "  topResumedActivity=ActivityRecord{2 u0 com.android.settings/.SubSettings t2}" ;;
            installer | installed) echo "  topResumedActivity=ActivityRecord{4 u0 com.google.android.packageinstaller/.InstallStart t4}" ;;
            *) echo "  topResumedActivity=ActivityRecord{3 u0 com.android.launcher3/.Launcher t3}" ;;
        esac ;;
    "cat /sdcard/"*)
        case $(cat "$S/top" 2>/dev/null) in
            fixture) echo '<hierarchy rotation="0"><node text="" package="org.visadahyu.lab.gapsfixture" bounds="[0,0][1080,2400]"><node text="Confirm" class="android.widget.Button" clickable="true" bounds="[100,1000][500,1100]"/></node></hierarchy>' ;;
            settings) cat "$S/settings.xml" ;;
            installer) echo '<hierarchy rotation="0"><node text="" package="com.google.android.packageinstaller" bounds="[100,800][980,1400]"><node text="Gaps fixture (lab)" resource-id="android:id/alertTitle" bounds="[150,850][900,900]"/><node text="Install" resource-id="android:id/button1" class="android.widget.Button" clickable="true" bounds="[700,1300][900,1380]"/><node text="Cancel" resource-id="android:id/button2" class="android.widget.Button" clickable="true" bounds="[400,1300][650,1380]"/></node></hierarchy>' ;;
            installed) echo '<hierarchy rotation="0"><node text="" package="com.google.android.packageinstaller" bounds="[100,800][980,1400]"><node text="App installed" resource-id="android:id/alertTitle" bounds="[150,850][900,900]"/><node text="Done" resource-id="android:id/button1" class="android.widget.Button" clickable="true" bounds="[700,1300][900,1380]"/></node></hierarchy>' ;;
            *) echo '<hierarchy rotation="0"><node text="" package="com.android.launcher3" bounds="[0,0][1080,2400]"/></hierarchy>' ;;
        esac ;;
    "wm size") echo "Physical size: 1080x2400" ;;
    "cat /proc/uptime") echo "1000.50 1900.00" ;;
    "pm list packages") echo "package:com.android.settings" ;;
    "pm install /data/local/tmp/gaps-installee.apk") touch "$S/installee"; echo Success ;;
    "pm path org.visadahyu.lab.gapsinstallee") [ ! -f "$S/installee" ] || echo "package:/data/app/x/base.apk" ;;
    "pm path org.visadahyu.lab.gapsfixture") [ ! -f "$S/fixture" ] || echo "package:/data/app/y/base.apk" ;;
    "dumpsys package org.visadahyu.lab.gapsfixture")
        [ ! -f "$S/fixture" ] || printf 'Packages:\n  Package [org.visadahyu.lab.gapsfixture] (abc):\n    installerPackageName=com.google.android.packageinstaller\n    installerPackageUid=10094\n    initiatingPackageName=com.google.android.packageinstaller\n    originatingPackageName=org.visadahyu.lab.gapsprobe.installers\n    packageSource=3\n' ;;
    "cmd notification allow_listener "*) touch "$S/listener" ;;
    # Android 17's shape: the UID's modes listed after "Uid mode: ", the second with no mark; asked alone, each op says.
    "appops get org.visadahyu.lab.gapsfixture") printf 'Uid mode: COARSE_LOCATION: ignore\nGET_USAGE_STATS: allow\n' ;;
    "appops get org.visadahyu.lab.gapsfixture GET_USAGE_STATS") printf 'Uid mode: GET_USAGE_STATS: allow\nGET_USAGE_STATS: default; time=+2s ago\n' ;;
    "appops get org.visadahyu.lab.gapsfixture COARSE_LOCATION") echo "Uid mode: COARSE_LOCATION: ignore" ;;
    "settings get secure enabled_notification_listeners")
        [ ! -f "$S/listener" ] || echo "org.visadahyu.lab.gapsfixture/org.visadahyu.lab.gapsfixture.FixtureListener" ;;
esac
exit 0
EOF
cat >"$SDK/emulator/emulator" <<'EOF'
#!/usr/bin/env bash
# A fake emulator: it records its AVD and its process, writes an empty capture (FAKE_PCAP=corrupt: a broken one), and
# waits to be stopped.
S=$FAKE_STATE
if [ "${1:-}" = -version ]; then echo "Android emulator version 36.1.9.0 (build_id 1) (CL:N/A)"; exit 0; fi
avd=""
pcap=""
while [ $# -gt 0 ]; do
    case $1 in
        -avd) avd=$2; shift 2 ;;
        -tcpdump) pcap=$2; shift 2 ;;
        *) shift ;;
    esac
done
echo "$avd" >"$S/avd"
if [ "${FAKE_PCAP:-}" = corrupt ]; then printf 'xyz' >"$pcap"
else printf '\xd4\xc3\xb2\xa1\x02\x00\x04\x00\x00\x00\x00\x00\x00\x00\x00\x00\xff\xff\x00\x00\x01\x00\x00\x00' >"$pcap"; fi
echo "$pcap" >"$S/pcap"
# FAKE_PCAP=frame: one frame more, stamped at the epoch's first second, outside any window of a run.
[ "${FAKE_PCAP:-}" != frame ] || printf '\x01\x00\x00\x00\x00\x00\x00\x00\x0e\x00\x00\x00\x0e\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x08\x00' >>"$pcap"
echo $$ >"$S/emu.pid"
exec sleep 600
EOF
cat >"$SDK/cmdline-tools/latest/bin/avdmanager" <<'EOF'
#!/usr/bin/env bash
# A fake avdmanager: "create avd -n NAME ..." makes the AVD's config, "delete" does nothing.
[ "${1:-}" = create ] || exit 0
shift 2
name=""
while [ $# -gt 0 ]; do
    case $1 in -n) name=$2; shift 2 ;; *) shift ;; esac
done
mkdir -p "$ANDROID_AVD_HOME/$name.avd"
printf 'hw.ramSize=2048\nhw.cpu.ncore=2\n' >"$ANDROID_AVD_HOME/$name.avd/config.ini"
EOF
chmod +x "$SDK/platform-tools/adb" "$SDK/emulator/emulator" "$SDK/cmdline-tools/latest/bin/avdmanager"
export ANDROID_HOME="$SDK" FAKE_STATE="$H/state"
unset ANDROID_SDK_ROOT ANDROID_SERIAL

# Runs proc-net of $1 boots into build/gaps-out/$2, with the fake's settings that follow; its exit status in $status.
run() {
    local boots=$1 name=$2
    shift 2
    status=0
    env "$@" "$R/lab/run.sh" proc-net 35 --boots "$boots" --out "$R/build/gaps-out/$name" >"$H/$name.log" 2>&1 || status=$?
}
lines() { [ -f "$1" ] && grep -c "$2" "$1" || echo 0; }

# The floor of free memory: one megabyte under it, the run is refused before anything starts, and its ledger line says why; with
# just enough, the runs below go on. A real run reads the computer's own figure, by a line that takes nothing from outside.
memory $((ENOUGH - 1))
run 2 short FAKE_PROC=refused
expect 2 "$status" "a run without the memory ($(tail -3 "$H/short.log"))"
contains "$(cat "$H/short.log")" "only 18431 MB of memory available; 14 GB must stay free beside the emulator's 4096 MB" "the reason, on the terminal"
contains "$(tail -1 "$LEDGER")" ",refused,boot 1 of 2 (none): only 18431 MB of memory available" "the refused run's ledger line"
[ ! -e "$H/state/emu.pid" ] || fail "an emulator was started without the memory"
ok
memory "$ENOUGH"
expect 1 "$(grep -cxF "free_mb=\$(awk '/MemAvailable/ {print int(\$2 / 1024)}' /proc/meminfo)" "$REAL/lab/run.sh")" "the line that reads the memory"
expect 2 "$(grep -c 'free_mb=\|free_mb -' "$REAL/lab/run.sh")" "nothing else sets or judges it"

# A run of two boots, done: its rows from both boots, its ledger line, and its tools copied, which it ran.
run 2 done FAKE_PROC=refused
expect 0 "$status" "a run that is done ($(tail -3 "$H/done.log"))"
contains "$(cat "$R/build/gaps-out/done/rows.csv")" "1 none held; 2 none held" "the rows of both boots"
expect "fingerprint google/sdk_gphone64_x86_64/emu64xa:15/AE3A/1:userdebug/dev-keys security_patch 2024-09-05 play_update 2024-07 resolver com.google.android.resolv@350820300" \
    "$(grep -E '^(fingerprint|security_patch|play_update|resolver) ' "$R/build/gaps-out/done/boot-1/image.txt" | paste -sd' ' -)" "the image's identity"
expect "connectivity_module none build_id AE3A.1" "$(grep -E '^(connectivity_module|build_id) ' "$R/build/gaps-out/done/boot-1/run.txt" | paste -sd' ' -)" "the covariates"
contains "$(tail -1 "$LEDGER")" ",done,rows in build" "the done run's ledger line"
contains "$(cat "$R/build/gaps-out/done/run.txt")" "tools_sha256 " "the run's tools' digest"
contains "$(grep '^probe_commit ' "$R/build/gaps-out/done/boot-1/run.txt")" "probe_commit $(git -C "$R" rev-parse --short=12 HEAD)" "a clean commit"
grep -q -- '-dirty' "$R/build/gaps-out/done/run.txt" && fail "the run's tools read as dirty"
[ -x "$R/build/gaps-runs/done/tools/run.sh" ] && [ -d "$R/build/gaps-runs/done/tools/classes" ] || fail "the run's copy of its tools"
ok
expect "$(sed -n 's/^tools_sha256 //p' "$R/build/gaps-out/done/run.txt")" "$(sed -n 's/^tools_sha256 //p' "$R/build/gaps-out/done/boot-2/run.txt")" "every boot ran the run's copy"
# The run promotes: the registered code, no Advanced, its rows made again from its raw output.
out=$("$R/lab/promote.sh" "$R/build/gaps-out/done" 2>&1) || fail "the done run did not promote: $out"
contains "$(tail -1 "$LEDGER")" ",promoted,runs/done" "the promoted run's ledger line"

# A boot whose identity answers in another shape: unread, each of it, and never none.
run 2 foreign FAKE_PROC=refused FAKE_FACTS=foreign
expect 0 "$status" "a run whose image's facts are not read ($(tail -3 "$H/foreign.log"))"
expect "fingerprint unread security_patch unread play_update unread resolver unread connectivity_module unread build_id unread" \
    "$(cat "$R/build/gaps-out/foreign/"{image,run}.txt "$R/build/gaps-out/foreign/boot-1/"{image,run}.txt 2>/dev/null | grep -E '^(fingerprint|security_patch|play_update|resolver|connectivity_module|build_id) ' | paste -sd' ' -)" "facts nobody read"

# A trigger in the first boot's rows: the boot's status says "held", the run is held with no row, and its line is in
# build/gaps-hold's ledger only.
before=$(wc -l <"$LEDGER")
run 2 held FAKE_PROC=read
expect 3 "$status" "a held run ($(tail -3 "$H/held.log"))"
[ -d "$R/build/gaps-hold/held" ] && [ ! -e "$R/build/gaps-out/held" ] && [ ! -e "$R/build/gaps-hold/held/rows.csv" ] || fail "the held run's place"
ok
[ ! -d "$R/build/gaps-hold/held/boot-2" ] || fail "a held run waits for no further boot"
ok
expect "$before" "$(wc -l <"$LEDGER")" "no public ledger line for a held run"
contains "$(tail -1 "$HOLD")" ",held,decision 4: boot 1 of 2 (none)" "the hold's ledger line"

# A boot that fails part-way, before its steps ended: the probe's "not held" there counts for nothing (a step not
# run reads so), no trigger holds, and the public ledger says failed.
run 2 failed FAKE_PROC=read FAKE_FAIL=uids
expect 1 "$status" "a failed run ($(tail -3 "$H/failed.log"))"
contains "$(tail -1 "$LEDGER")" ",failed,exit 1 at boot 1 of 2 (none)" "the failed run's ledger line"
[ -s "$R/build/gaps-out/failed/boot-1/probe.log" ] || fail "the failed boot keeps its probe's lines for the check"
ok

# A run that a signal ends (the computer shut down) with its last command's status 0: failed, never done.
run 2 shutdown FAKE_PROC=refused FAKE_FAIL=shutdown
[ "$status" -ne 0 ] || fail "a run that a signal ended says it is done ($(tail -3 "$H/shutdown.log"))"
ok
contains "$(tail -1 "$LEDGER")" ",failed,exit 143 at boot 1 of 2 (none)" "the ledger line of a run that a signal ended"
run 2 failed-again FAKE_PROC=read FAKE_FAIL=uids

# A boot that fails after its steps ended (its capture's summary): the trigger in what it wrote holds the run.
held_before=$(wc -l <"$HOLD")
run 2 late FAKE_PROC=read FAKE_PCAP=corrupt
expect 3 "$status" "a run held after a late failure ($(tail -3 "$H/late.log"))"
[ -d "$R/build/gaps-hold/late" ] || fail "the late run's place"
ok
contains "$(tail -1 "$HOLD")" "which ended part-way" "the late hold's ledger line"
expect $((held_before + 1)) "$(wc -l <"$HOLD")" "one hold line"
contains "$(tail -1 "$LEDGER")" ",failed,exit 1 at boot 1 of 2" "the public ledger's last line is still the failed run's"
# one-vpn's part advanced takes the pinned Advanced build as its first VPN: without one, the run is refused, and its
# ledger line names the part.
code=0
env NETWORK_APK="$H/no-such.apk" "$R/lab/run.sh" one-vpn 35 --parts advanced --out "$R/build/gaps-out/advanced" >"$H/advanced.log" 2>&1 || code=$?
expect 2 "$code" "one-vpn advanced without Advanced ($(tail -1 "$H/advanced.log"))"
contains "$(tail -1 "$LEDGER")" ",one-vpn,35,advanced,m2,-,refused,no debug build of Advanced" "the refused one-vpn run's ledger line"
# M3's adb-trace runs alone (it drives Settings and reads the shade): beside another emulator, here a fake pgrep's, its
# boot is refused, and so is the run, with its ledger line.
mkdir -p "$H/pgrep-bin"
cat >"$H/pgrep-bin/pgrep" <<'EOF2'
#!/usr/bin/env bash
# A fake pgrep: one qemu-system process of another lane's for lab/run.sh's patterns, the real pgrep for the rest.
case "$*" in
    *qemu-system*) [ "${1:-}" = -af ] && echo "4242 /sdk/emulator/qemu/linux-x86_64/qemu-system-x86_64 -avd other" || echo 4242; exit 0 ;;
esac
exec /usr/bin/pgrep "$@"
EOF2
chmod +x "$H/pgrep-bin/pgrep"
code=0
env PATH="$H/pgrep-bin:$PATH" "$R/lab/run.sh" adb-trace 35 --purpose smoke --ways shell --out "$R/build/gaps-out/trace-alone" >"$H/trace-alone.log" 2>&1 || code=$?
expect 2 "$code" "adb-trace beside another emulator ($(tail -1 "$H/trace-alone.log"))"
contains "$(tail -1 "$LEDGER")" ",adb-trace,35,grant+special+listener+install,smoke,-,refused,boot 1 of 1 (shell): adb-trace runs alone; and 1 emulator(s) run" "the refused adb-trace run's ledger line"
# A boot of adb-trace in the shell's way, on the fake SDK, to its end: the set-up, the four changes over adb, the settle,
# the reads and the system's record, each in its file; then its rows (GapsAdbTrace): four, each in part (one way only,
# compared with nothing), and the ledger says the run is done.
cat >"$H/state/settings.xml" <<'EOF2'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node text="" package="com.android.settings" bounds="[0,0][1080,2400]">
<node text="" clickable="true" bounds="[0,200][1080,350]"><node text="Gaps fixture (lab)" resource-id="android:id/title" bounds="[100,220][700,280]"/></node>
<node text="" clickable="true" bounds="[0,350][1080,500]"><node text="Permissions" resource-id="android:id/title" bounds="[100,370][700,430]"/></node>
<node text="" clickable="true" bounds="[0,500][1080,650]"><node text="Contacts" resource-id="android:id/title" bounds="[100,520][700,580]"/></node>
<node text="Allow" class="android.widget.RadioButton" clickable="true" enabled="true" bounds="[0,650][1080,800]"/>
<node text="" clickable="true" bounds="[0,800][1080,950]"><node text="Allow from this source" resource-id="android:id/title" bounds="[100,820][700,880]"/><node text="" resource-id="android:id/switch_widget" checkable="true" checked="false" enabled="true" bounds="[950,840][1050,900]"/></node>
<node text="" clickable="true" bounds="[0,950][1080,1100]"><node text="Permit usage access" resource-id="android:id/title" bounds="[100,970][700,1030]"/><node text="" resource-id="android:id/switch_widget" checkable="true" checked="true" enabled="true" bounds="[950,990][1050,1050]"/></node>
</node></hierarchy>
EOF2
code=0
"$R/lab/run.sh" adb-trace 35 --purpose smoke --ways shell --out "$R/build/gaps-out/trace" >"$H/trace.log" 2>&1 || code=$?
expect 0 "$code" "an adb-trace boot to its rows ($(tail -1 "$H/trace.log"))"
contains "$(tail -1 "$LEDGER")" ",adb-trace,35,grant+special+listener+install,smoke,-,done,rows in build" "the adb-trace run's ledger line"
T="$R/build/gaps-out/trace"
expect 4 "$(grep -c '^adb-trace,' "$T/rows.csv")" "adb-trace's four rows"
contains "$(cat "$T/rows.csv")" "1 shell did not take, controls not met" "the boot's way and what it shows alone"
contains "$(cat "$T/rows.csv")" "not compared" "one way only: nothing compared"
contains "$(cat "$T/run.txt")" "ways shell" "the run's ways"
contains "$(cat "$T/run.txt")" "lab_apk_sha256 gaps-installee.apk " "the installee's APK in the run's record"
contains "$(cat "$T/boot-1/run.txt")" "way shell" "the boot's way"
contains "$(cat "$T/boot-1/run.txt")" "permission_module none" "the Permission module, a covariate"
contains "$(cat "$T/boot-1/run.txt")" "special_access run_grants=org.visadahyu.lab.gapsprobe.installers:REQUEST_INSTALL_PACKAGES,org.visadahyu.lab.gapsfixture:INSTALL,org.visadahyu.lab.gapsfixture:REQUEST_INSTALL_PACKAGES,org.visadahyu.lab.gapsfixture:READ_CONTACTS,org.visadahyu.lab.gapsfixture:GET_USAGE_STATS,org.visadahyu.lab.gapsfixture:NOTIFICATION_LISTENER,org.visadahyu.lab.gapsinstallee:INSTALL " "the boot's grants, the set-up's first (the carrier's and the sideload's, then the fixture's)"
F="$T/boot-1/adb-trace-grant-special-listener-install.txt"
for line in "boot setup install pkg=org.visadahyu.lab.gapsprobe.installers" "boot covariates build_id=" \
    "before state change=install installed=false" "boot setup screen switch=install-access title=Allow_from_this_source enabled=true before=off after=off" \
    "grant setup shell command=pm_grant_org.visadahyu.lab.gapsfixture_android.permission.READ_CONTACTS exit=0" \
    "special setup shell command=appops_set_org.visadahyu.lab.gapsfixture_GET_USAGE_STATS_allow exit=0" \
    "listener state change=listener enabled=true" "install setup shell command=pm_install_/data/local/tmp/gaps-installee.apk exit=0 output=Success" \
    "install state change=install installed=true" "settle setup force-stop pkg=com.android.settings" \
    "settle uptime target=420 before_wait=1000 reads=1000 answer=late" \
    "r-app-info screen package=com.android.settings known=Gaps_fixture_(lab) dumps=2 answer=dumped opened=intent" \
    "r-contacts setup tap what=contacts text=Contacts enabled=true answer=tapped" "r-contacts screen package=com.android.settings known=Allow" \
    "r-usage-page screen package=com.android.settings known=Permit_usage_access" "r-listener-page screen package=com.android.settings" \
    "r-safety screen package=com.android.settings" "r-shade time end=" \
    "r-fixture setup fixture reads=self,installee,usage answer=confirmed" "r-fixture log-fixture fixture self kind=grant" \
    "r-installee log-installee installee r-installee done" "r-probe log-reader adb-trace r-probe done" \
    "r-installers log-reader adb-trace r-installers done" "r-reader29 log-reader adb-trace r-reader29 done" "r-probe log-start package=x" \
    "r-system install pkg=org.visadahyu.lab.gapsfixture installerPackageName=com.google.android.packageinstaller" \
    "r-system listener-setting value=org.visadahyu.lab.gapsfixture/" \
    "sideload setup install-access pkg=org.visadahyu.lab.gapsprobe.installers method=appops" "sideload setup carrier-install answer=opened" \
    "sideload setup tap what=install text=Install enabled=true answer=tapped" "sideload dialog what=installer pkg=com.google.android.packageinstaller title=Gaps_fixture_(lab)" \
    "sideload setup sideload pkg=org.visadahyu.lab.gapsfixture answer=installed uid=- installer=com.google.android.packageinstaller initiating=com.google.android.packageinstaller originating=org.visadahyu.lab.gapsprobe.installers package_source=3" \
    "sideload install pkg=org.visadahyu.lab.gapsfixture packageSource=3" "before ecm pkg=org.visadahyu.lab.gapsfixture answer=empty service=found printed=0 named=0 text=- cmd=-" \
    "r-system ecm pkg=org.visadahyu.lab.gapsfixture answer=empty service=found" \
    "r-system state change=grant granted=none" "r-system time end=" "special state change=special mode=default uid_mode=allow" \
    "r-system appop pkg=org.visadahyu.lab.gapsfixture op=COARSE_LOCATION mode=none uid_mode=ignore" \
    "r-system appop pkg=org.visadahyu.lab.gapsfixture op=GET_USAGE_STATS mode=default uid_mode=allow" \
    "before restricted pkg=org.visadahyu.lab.gapsfixture mode=none uid_mode=none" "boot setup install-access method=appops mode=none uid_mode=none" \
    "r-usage-page screen-check checked=true enabled=true Permit usage access" "r-usage-page screen-row - | Gaps fixture (lab)" \
    "r-system listener-setting value=org.visadahyu.lab.gapsfixture/org.visadahyu.lab.gapsfixture.FixtureListener others=0"; do
    grep -qF -- "$line" "$F" || fail "adb-trace's file lacks <$line>"
    ok
done
# Every line is "<label> <kind> ...", of the labels and kinds lab/run.sh's adb-trace section names.
bad=$(awk '$1 !~ /^(boot|sideload|before|grant|special|listener|install|special-restricted|listener-restricted|settle|r-app-info|r-contacts|r-contacts-apps|r-usage-list|r-usage-page|r-listener-list|r-listener-page|r-unknown-sources|r-installee-info|r-safety|r-shade|r-fixture|r-installee|r-probe|r-installers|r-reader29|r-system|end)$/ ||
    $2 !~ /^(time|setup|covariates|state|restricted|dialog|screen-seen|uptime|screen|screen-text|screen-desc|screen-check|screen-row|shade-text|shade-desc|notification|ecm|log-(fixture|installee|reader|start|other)|install|permission|appop|listener-setting|listeners-line|package)$/' "$F")
expect "" "$bad" "every line of adb-trace's file has a label and a kind of its own"
# M4's lockdown, a smoke boot on the fake SDK with its waits shortened (GAPS_LOCK_TIMES), to its end: Android's VPN
# screen and the Private DNS screen are not in the fake's dumps, so both settings come by their recorded fallbacks and
# the boot is in part; every phase and read is in its file; no step stops the VPN, and the emulator is killed at the end.
for f in data-off airplane always-on lockdown private-dns p0-sent p1-sent netstats-reads adb.log; do rm -f "$H/state/$f"; done
code=0
env GAPS_LOCK_TIMES=0,1,4,0,0 FAKE_PCAP=frame "$R/lab/run.sh" lockdown 35 --purpose smoke --boots 1 --out "$R/build/gaps-out/lockdown" >"$H/lockdown.log" 2>&1 || code=$?
expect 0 "$code" "a lockdown boot to its row ($(tail -1 "$H/lockdown.log"))"
contains "$(tail -1 "$LEDGER")" ",lockdown,35,-,smoke,-,done,rows in build" "the lockdown run's ledger line"
L="$R/build/gaps-out/lockdown"
expect 1 "$(grep -c '^lockdown,tunnel-up,' "$L/rows.csv")" "lockdown's one row"
contains "$(cat "$L/rows.csv")" "in part" "a boot of fallbacks is in part"
contains "$(cat "$L/rows.csv")" "always-on set by the settings fallback" "the fallback named in the row"
grep -q "always-on with lockdown not read back" "$L/rows.csv" && fail "always-on read back as the fallback set it"
ok
contains "$(cat "$L/rows.csv")" "the reference observer alone, as a sink" "the row's observers"
contains "$(cat "$L/run.txt")" "observers reference" "the run's observer"
contains "$(cat "$L/run.txt")" "lab_apk_sha256 gaps-observer.apk " "the observer's APK in the run's record"
contains "$(cat "$L/boot-1/run.txt")" "observer_routes all" "the boot's observer routes"
contains "$(cat "$L/boot-1/run.txt")" "observer_apps every" "the boot's observer apps"
F="$L/boot-1/lockdown.txt"
for line in "boot setup install pkg=org.visadahyu.lab.gapsprobe uid=10210" "boot setup consent pkg=org.visadahyu.lab.gapsobserver want=allow" \
    "boot settings private_dns_mode=null" "boot ip-rule family=4 answer=read prohibit=0 priorities=- ranges=-" \
    "boot setup private-dns want=off method=settings-put mode=off" "settle uptime target=0 before_wait=1000 answer=late" \
    "idle netstats file=netstats-idle-before.txt lines=10 answer=read" "idle window edge=open host=" "idle window edge=close host=" \
    "p0 event what=data-off host=" "method=svc state=off" "p0 event what=data-on" "p0 event what=airplane-on" \
    "p0 event what=airplane-off" "method=cmd-connectivity setting=0 state=on wifi=off" "p0 event what=payloads" \
    "p0 log-probe lockdown p0 send kind=tcp answer=connected" "p0 event what=quiet" \
    "setup setup mode routes=all apps=every answer=stored" "setup setup always-on app=org.visadahyu.lab.gapsobserver lockdown=on method=settings-put reboot=yes" \
    "setup setup reboot wipe=no" "setup setup tunnel up=yes" "setup setup grace seconds=0" \
    "setup observer routes=all apps=every mode=stored tunnel=up fd_open=true since=5 starts=1 is_always_on=true is_lockdown_enabled=true kept=3 overflow=0 host=" \
    "setup settings private_dns_mode=off" "always_on_vpn_app=org.visadahyu.lab.gapsobserver always_on_vpn_lockdown=1" \
    "setup ip-rule family=4 answer=read prohibit=1 priorities=14000 ranges=0-10210" "setup lockdown-rules answer=read ranges=0-10210,10212-99999" \
    "setup dumpsys-vpn netid=101 state=CONNECTED owner=10211" "p1 window edge=open" "p1 observer routes=all apps=every" \
    "p1 log-probe lockdown p1 send kind=tcp answer=error" "p1 window edge=close" "p1 netstats file=netstats-p1-after.txt" \
    "reads packages answer=read listed=2" "reads check-urls hosts=connectivitycheck.gstatic.com,www.google.com probes=3" \
    "reads module networkstack=com.google.android.networkstack@350000000" "reads trafficcontroller answer=in-netstats"; do
    grep -qF -- "$line" "$F" || fail "lockdown's file lacks <$line>"
    ok
done
# Every line is "<label> <kind> ...", of the labels and kinds lab/run.sh's lockdown section names.
bad=$(awk '$1 !~ /^(boot|settle|idle|p0|setup|p1|reads|end)$/ ||
    $2 !~ /^(time|setup|window|event|uptime|settings|netstats|observer|ip-rule|lockdown-rules|dumpsys-vpn|check-urls|module|trafficcontroller|packages|log-(probe|observer|other))$/' "$F")
expect "" "$bad" "every line of lockdown's file has a label and a kind of its own"
contains "$(cat "$L/boot-1/packages.txt")" "package pkg=com.android.networkstack.tethering uid=1073 system=yes vendor_flags=- target=35 restricted=NETWORK_STACK" "the packages' privileged permissions"
contains "$(cat "$L/boot-1/flows-p1.txt")" "tcp 10.222.0.1:40020 10.0.2.2:8792 10210 seen" "the observer's own flows in p1"
contains "$(cat "$L/boot-1/lockdown-flows.txt")" "window name=p1 " "the capture's summary by window"
contains "$(cat "$L/boot-1/netstats-p0-after.txt")" "uid=10210 set=DEFAULT tag=0x0" "the counters' UID sections"
grep -q 'subscriberId=310' "$L/boot-1/netstats-p0-after.txt" && fail "the subscriber's identifier was not blanked"
grep -q 'Active interfaces\|InterfaceMapUpdater' "$L/boot-1/netstats-p0-after.txt" && fail "the counters' read holds more than the UID sections"
ok
# No step stops the VPN: the observer's screen is never asked to stop, nor its process; the emulator is killed.
grep -q 'action stop\|force-stop org.visadahyu.lab.gapsobserver' "$H/state/adb.log" && fail "a lockdown step stopped the VPN"
ok
expect "emu kill" "$(grep -E '^emu kill' "$H/state/adb.log" | tail -1)" "the boot ends with the emulator killed"
# The events read back (M4's review, minor 5): the cellular network seen down and back by its own agent, the VPN's line
# beside it notwithstanding; the capture's summary of the windows only (minor 9).
contains "$(grep '^p1 event what=data-off' "$F")" "state=off" "the cellular network read down in p1 with the VPN up"
contains "$(grep '^p1 event what=airplane-off' "$F")" "state=on" "the cellular network read back in p1"
# The capture holds one frame outside every window and the probe's p0 payload inside p0: the summary of the windows only
# counts the payload alone, on a clock checked against the host's by it (the smoke runs of 2026-12-15).
contains "$(cat "$L/boot-1/capture.txt")" "packets 1" "the capture's summary of the windows only"
contains "$(cat "$L/boot-1/capture.txt")" "clock answer=checked source=p0-marker shifted=no residual=" "the capture's clock checked in its summary"
contains "$(cat "$L/boot-1/lockdown-flows.txt")" "clock answer=checked source=p0-marker shifted=no residual=" "the capture's clock checked by window"
contains "$(cat "$L/boot-1/lockdown-flows.txt")" "window name=p1 " "p1 in the capture's summary"
contains "$(grep '^p1 window edge=close' "$F")" "device=- res=none" "p1 closed at its last read"
grep -q 'cut=' "$F" && fail "a p1 with its tunnel up was cut"
ok
# M-1: the tunnel goes down in p1 (at its airplane mode): p1 is cut at the read before it, the probe sends nothing in it,
# no counter or observer's flow is read after the cut, and the row says the boot was not read there.
for f in data-off airplane always-on lockdown private-dns p0-sent p1-sent netstats-reads adb.log tunnel-down; do rm -f "$H/state/$f"; done
code=0
env GAPS_LOCK_TIMES=0,1,4,0,0 FAKE_TUNNEL=drop FAKE_CLOCK_SHIFT=-18000000 FAKE_POLL=refused "$R/lab/run.sh" lockdown 35 --purpose smoke --boots 1 --out "$R/build/gaps-out/lockdown-cut" >"$H/lockdown-cut.log" 2>&1 || code=$?
expect 0 "$code" "a lockdown boot whose tunnel goes down in p1, to its row ($(tail -1 "$H/lockdown-cut.log"))"
C="$R/build/gaps-out/lockdown-cut"
contains "$(grep '^p1 window edge=close' "$C/boot-1/lockdown.txt")" "cut=tunnel-down" "p1 cut where the tunnel went down"
expect "$(sed -n 's/^p1 window edge=open host=\([0-9]*\) .*/\1/p' "$C/boot-1/lockdown.txt")" \
    "$(sed -n 's/^p1 window edge=close host=\([0-9]*\) .*/\1/p' "$C/boot-1/lockdown.txt")" "p1 cut at its last read with the tunnel up, its open"
grep -q 'behaviour lockdown --es step p1' "$H/state/adb.log" && fail "the probe sent its payloads with the tunnel down"
ok
[ ! -e "$C/boot-1/netstats-p1-after.txt" ] && [ ! -e "$C/boot-1/flows-p1.txt" ] || fail "something was read after p1's cut"
ok
contains "$(cat "$C/rows.csv")" "p1 cut (tunnel-down): the tunnel went down or the boot ended in p1, not read (lane 2)" "the cut in the row"
contains "$(cat "$C/boot-1/lockdown-flows.txt")" "cut=tunnel-down" "the cut in the capture's summary"
# Its capture ran 5 hours behind the host's clock: shifted by the whole step its p0 payload shows, then read, and the
# shift's size never printed; the boot is in part (the emulator did not run in UTC).
contains "$(cat "$C/boot-1/lockdown-flows.txt")" "clock answer=checked source=p0-marker shifted=yes residual=" "a capture behind the host's clock, shifted"
contains "$(cat "$C/boot-1/capture.txt")" "packets 1" "a capture behind the host's clock, summed by window"
# The shell's poll refused (Android 11 and 12): polled as root through su, and said so.
contains "$(grep '^idle netstats file=netstats-idle-before.txt' "$C/boot-1/lockdown.txt")" "poll=forced-su" "the counters polled through su where the shell is refused"
contains "$(grep '^idle netstats file=netstats-idle-before.txt' "$L/boot-1/lockdown.txt")" "poll=forced" "the counters polled as the shell"
echo "lab shell paths: $passed checks passed"
