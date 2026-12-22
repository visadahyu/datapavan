#!/usr/bin/env bash
# A fake phone behind a fake adb, for lab/gaps-tools/test-phone.sh and test-attended.sh, which copy it. Its state is files
# under $FAKE_PHONE, which a test sets before a run, or from "hook", a script read before each call with the call's words in
# $CALL. A command it does not know is written into "unknown", which fails the test. What lab/run-phone-attended.sh runs on the phone as a
# script of its own is run here by a shell, with the phone's commands from $FAKE_PHONE/bin in its path.
#
# It is no kinder than Android 11: its words are those of dumps kept from the lab's emulator of Android 11 where there is one (dumpsys
# package, dumpsys notification, cmd appops, a screen's descriptions, the probe's own log), and else the text of Android 11's source.
P=${FAKE_PHONE:?}
serial=R00FAKE0XYZ
[ "${1:-}" = -s ] || { echo "no serial named: $*" >>"$P/unnamed"; exit 1; }
[ "$2" = "$(cat "$P/serial")" ] || { echo "another serial" >>"$P/unnamed"; exit 1; }
shift 2
CALL="$*"
echo "$CALL" >>"$P/adb.log"
# The first call starts adb's server, which outlives it and keeps what descriptors it was given.
if [ ! -e "$P/adb-server" ]; then
    /usr/bin/sleep 900 >/dev/null 2>&1 </dev/null &
    echo $! >"$P/adb-server"
fi
# shellcheck disable=SC1091
[ ! -f "$P/hook" ] || . "$P/hook"
if [ -f "$P/gone" ]; then
    left=$(cat "$P/gone")
    if [ "$left" = 0 ]; then rm -f "${P:?}/gone"; else
        [ "$left" = ever ] || echo $((left - 1)) >"$P/gone"
        echo "error: device '$serial' not found" >&2
        exit 1
    fi
fi
now_ms() { date +%s%3N; }
# The time of a whole call, read once: a step writes many lines.
said() { NOW=${NOW:-$(date +%s.%3N)}; echo "         $NOW  4242  $((RANDOM + 1)) I GapsProbe: $1" >>"$P/logcat"; }
setting() { cat "$P/settings/$1" 2>/dev/null || echo null; }
uid_of() { case $1 in *gapsprobe) echo 10310 ;; *peer) echo 10311 ;; *gapsfixture) echo 10313 ;; *) echo 10312 ;; esac; }
flow() { FIRST=${FIRST:-$(now_ms)}; echo "    flow $1 10.222.0.1:$2 $3 $4 seen first=$FIRST ask_us=$((300 + RANDOM % 50)) packets=1 - $5 -" >>"$P/flows"; }
down() { rm -f "${P:?}/vpn"; }
# The end of an app's process, by "am force-stop" or its removal: the fixture's screen, or its reads and its microphone, are gone.
app_ends() {
    [ "$1" = org.visadahyu.lab.gapsfixture ] || return 0
    rm -f "${P:?}/fixture-waits" "${P:?}/reading"
    [ ! -f "$P/fixture-pid" ] || { kill "$(cat "$P/fixture-pid")" 2>/dev/null; rm -f "${P:?}/fixture-pid"; }
}
# What each app asks for, as "requested permissions" lists it: a restricted permission has more on its line.
asked_by() {
    case $1 in
        *gapsfixture) printf 'READ_CONTACTS\nREAD_EXTERNAL_STORAGE: restricted=true\nRECORD_AUDIO\n' ;;
        *gapsprobe) printf 'INTERNET\nACCESS_NETWORK_STATE\nFOREGROUND_SERVICE\nRECORD_AUDIO\nGET_APP_OPS_STATS\n' ;;
        *) printf 'INTERNET\n' ;;
    esac
}
asks_for() { grep -qxF "$1" "$P/packages" && asked_by "$1" | grep -qE "^${2#android.permission.}(:|$)"; }
holds() { grep -qxF "$1 android.permission.$2" "$P/grants" 2>/dev/null; }
# "dumpsys package" of an app of the lab's, in the shape of the dump kept from Android 11 (M3's run 20261217T112123Z, boot 1).
package_dump() {
    local name flags="USER_SENSITIVE_WHEN_GRANTED|USER_SENSITIVE_WHEN_DENIED"
    printf 'Key Set Manager:\n  [%s]\n      Signing KeySets: 38\n\nPackages:\n  Package [%s] (da2fd67):\n    userId=%s\n    pkg=Package{c457714 %s}\n    versionCode=1 minSdk=29 targetSdk=37\n' "$1" "$1" "$(uid_of "$1")" "$1"
    printf '    requested permissions:\n'
    asked_by "$1" | sed 's/^/      android.permission./'
    # A permission given at the install, or for development, is here once it is granted, and never as "granted=false".
    printf '    install permissions:\n'
    ! asks_for "$1" INTERNET || printf '      android.permission.INTERNET: granted=true\n'
    ! holds "$1" GET_APP_OPS_STATS || printf '      android.permission.GET_APP_OPS_STATS: granted=true\n'
    printf '    User 0: ceDataInode=132438 installed=true hidden=false suspended=false distractionFlags=0 stopped=false notLaunched=false enabled=0 instant=false virtual=false\n      runtime permissions:\n'
    for name in READ_EXTERNAL_STORAGE RECORD_AUDIO READ_CONTACTS; do
        asks_for "$1" "$name" || continue
        printf '        android.permission.%s: granted=%s, flags=[ %s%s]\n' "$name" "$(holds "$1" "$name" && echo true || echo false)" "$flags" "$([ "$name" != READ_EXTERNAL_STORAGE ] || echo "|RESTRICTION_INSTALLER_EXEMPT")"
    done
    printf '\nQueries:\n  system apps queryable: false\n  queries via package name:\n    org.visadahyu.lab.gapsprobe:\n      org.visadahyu.lab.gapsfixture\n\nPackage Changes:\n  Sequence number=373\n    seq=0, package=com.example.chat\n'
}
case ${1:-} in
    get-state) echo device; exit 0 ;;
    get-serialno) cat "$P/serial"; exit 0 ;;
    reconnect) exit 0 ;;
    emu) cat "$P/avd" 2>/dev/null; echo OK; exit 0 ;;
    install)
        if [ -f "$P/play-protect" ]; then echo com.android.vending >"$P/top"; exec /usr/bin/sleep 20; fi
        [ ! -f "$P/slow-install" ] || { echo $$ >"$P/install-pid"; exec /usr/bin/sleep 27.5; }
        if [ -f "$P/install-refused" ]; then echo "adb: failed to install x.apk: Failure [INSTALL_FAILED_VERIFICATION_FAILURE: $serial]"; exit 1; fi
        [ "$2 $3 $4" = "--no-incremental --user 0" ] || exit 1
        case $5 in *fixture*) app=org.visadahyu.lab.gapsfixture ;; *peer.apk) app=org.visadahyu.lab.gapsprobe.peer ;; *probe.apk) app=org.visadahyu.lab.gapsprobe ;; *) app=org.visadahyu.lab.gapsobserver ;; esac
        echo "$app" >>"$P/packages"
        echo Success
        exit 0 ;;
    logcat)
        # From the time asked for ("-v epoch -T <seconds>.000"), as the phone's own log gives it, and on.
        touch "$P/logcat"
        exec tail -n "+$(awk -v since="$5" '$1 + 0 >= since + 0 { exit } { n = NR } END { print n + 1 }' "$P/logcat")" -F "$P/logcat" 2>/dev/null ;;
    shell) shift ;;
    *) exit 1 ;;
esac
case "$*" in
    "getprop "*) sed -n "s/^$2=//p" "$P/props" ;;
    "date +%s") date +%s ;;
    "pm list packages") sed 's/^/package:/' "$P/packages" ;;
    "pm list packages --apex-only --show-versioncode") echo "package:com.google.android.resolv versionCode:300900700" ;;
    "pm list packages "*) grep -F "$4" "$P/packages" | sed 's/^/package:/'; true ;;
    "cmd package list packages -U org.visadahyu.lab") grep -F org.visadahyu.lab "$P/packages" | while read -r app; do echo "package:$app uid:$(uid_of "$app")"; done ;;
    "pm uninstall "*)
        grep -qxF "$3" "$P/packages" || { echo "Failure [DELETE_FAILED_INTERNAL_ERROR]"; exit 1; }
        [ ! -f "$P/stuck" ] || { echo Failure; exit 1; }
        grep -vxF "$3" "$P/packages" >"$P/packages.new"; mv "$P/packages.new" "$P/packages"
        [ ! -f "$P/grants" ] || { grep -vF "$3 " "$P/grants" >"$P/grants.new"; mv "$P/grants.new" "$P/grants"; }
        [ "$3" != org.visadahyu.lab.gapsobserver ] || { down; : >"$P/consents"; }
        [ "$3" != org.visadahyu.lab.gapsprobe ] || rm -f "${P:?}/icon" "${P:?}/toast-until"
        app_ends "$3"
        echo Success ;;
    "cmd appops query-op --user 0 ACTIVATE_VPN allow") echo com.example.work.vpn; cat "$P/consents" ;;
    "appops set --user 0 org.visadahyu.lab.gapsobserver ACTIVATE_VPN allow") echo org.visadahyu.lab.gapsobserver >"$P/consents" ;;
    "appops get --user 0 org.visadahyu.lab.gapsobserver ACTIVATE_VPN") [ -s "$P/consents" ] && echo "ACTIVATE_VPN: allow" || echo "No operations." ;;
    "settings get "*) setting "$4" ;;
    "dumpsys connectivity")
        echo "Active default network: 100"
        echo '  NetworkAgentInfo{ ni{[type: WIFI[], state: CONNECTED/CONNECTED, extra: ]}  network{100}  lp{{InterfaceName: wlan0 LinkAddresses: [ fe80::1234:56ff:fe78:9abc/64,192.168.7.23/24 ]}} nc{[ Transports: WIFI Capabilities: INTERNET&NOT_VPN SSID: "HomeWifi" ]}}'
        [ ! -s "$P/other-vpn" ] || echo '  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTED/CONNECTED, extra: VPN:com.example.work.vpn]}  network{105}  nc{[ Transports: WIFI|VPN OwnerUid: 10199 ]}}'
        late=$(cat "$P/late" 2>/dev/null || echo 0)
        [ ! -s "$P/vpn" ] || [ "$late" = 0 ] || echo $((late - 1)) >"$P/late"
        [ ! -s "$P/vpn" ] || [ "$late" = 0 ] || { echo '  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTING/CONNECTING, extra: ]}  network{101}  lp{{InterfaceName: tun0 }} nc{[ Transports: WIFI|VPN OwnerUid: 10312 ]}}'; exit 0; }
        [ ! -s "$P/vpn" ] || echo '  NetworkAgentInfo{ ni{[type: VPN[], state: CONNECTED/CONNECTED, extra: ]}  network{101}  lp{{InterfaceName: tun0 LinkAddresses: [ 10.222.0.1/32 ]}} nc{[ Transports: WIFI|VPN OwnerUid: 10312 ]}}' ;;
    "dumpsys window policy") printf '    KeyguardServiceDelegate\n      showing=%s\n' "$([ "$(cat "$P/keyguard")" = off ] && echo false || echo true)" ;;
    "dumpsys activity activities") printf '    mResumedActivity: ActivityRecord{1b7 u0 %s/.Main t8}\n    mKeyguardShowing=%s\n' "$(cat "$P/top")" "$([ "$(cat "$P/keyguard")" = off ] && echo false || echo true)" ;;
    "dumpsys window") echo "  mCurrentFocus=Window{c4d u0 $(cat "$P/top")/$(cat "$P/top").Main}" ;;
    "dumpsys power") echo "  mWakefulness=Awake" ;;
    "dumpsys battery") printf '  level: %s\n  scale: 100\n  temperature: 284\n' "$(cat "$P/battery")" ;;
    "dumpsys thermalservice") echo "Thermal Status: 0" ;;
    "dumpsys package com.google.android.modulemetadata") echo "    versionName=2023-01-01" ;;
    "cat /proc/loadavg") echo "20.31 19.00 18.00 3/3000 4242" ;;
    "ip -4 route show table all")
        cat "$P/routes"
        # The routes of the observer's tunnel, as Android lists them while it is up.
        if [ -s "$P/vpn" ]; then
            printf '10.0.2.2 dev tun0 table 1040 proto static scope link\n10.222.0.53 dev tun0 table 1040 proto static scope link\nlocal 10.222.0.1 dev tun0 table local proto kernel scope host src 10.222.0.1\n'
            [ "$(cut -d' ' -f1 "$P/vpn")" != all ] || echo "default dev tun0 table 1040 proto static scope link"
        fi ;;
    "echo @audio; "*) printf '@audio\n  mModeOwnerPid: %s\n@policy\n Phone state: %s\n@telephony\n    mCallState=%s\n' $(cat "$P/call") ;;
    "input keyevent KEYCODE_WAKEUP") ;;
    # A tap of the dry run's own, on an emulator: the fixture's button, where its screen has it.
    "input tap 540 772") [ "$(cat "$P/serial")" != "$serial" ] || exit 1; "$P/bin/tap-confirm" >/dev/null 2>&1 7>&- & ;;
    "wm dismiss-keyguard") [ "$(cat "$P/keyguard")" != swipe ] || echo off >"$P/keyguard" ;;
    "am force-stop org.visadahyu.lab.gapsobserver") down ;;
    "am force-stop "*) app_ends "$3" ;;
    *"GapsObserver --es action stop") down ;;
    *"GapsObserver --es routes "*)
        [ -s "$P/consents" ] && [ ! -f "$P/no-tunnel" ] || exit 0
        [ -s "$P/vpn" ] || { echo "$7 ${10} $(now_ms) ${13:-}${16:-none}" >"$P/vpn"; : >"$P/flows"; } ;;
    "dumpsys activity service org.visadahyu.lab.gapsobserver/"*)
        [ -s "$P/vpn" ] || { echo "No services match"; exit 0; }
        read -r routes apps since limit <"$P/vpn"
        printf '    running true\n    observer routes=%s apps=%s mode=extras ttl=300 since=%s list=%s\n' "$routes" "$apps" "$since" \
            "$(cat "$P/list" 2>/dev/null || { [ "$apps" = peer ] && echo org.visadahyu.lab.gapsprobe.peer || echo org.visadahyu.lab.gapsprobe,org.visadahyu.lab.gapsprobe.peer,org.visadahyu.lab.gapsfixture; })"
        printf '    tunnel state=up fd_open=true since=%s starts=1\n' "$since"
        [ "$limit" != "true600" ] || [ -f "$P/endless" ] || printf '    phone lifetime_s=600 left_s=%s\n' "$(cat "$P/left" 2>/dev/null || echo 580)"
        echo "    flows kept=1 max=4096 overflow=0"
        cat "$P/flows" ;;
    # --- what the sessions with a person beside the phone ask (lab/run-phone-attended.sh) ---
    "pm grant --user 0 "*)
        asks_for "$5" "$6" || { echo "Exception occurred while executing 'grant':"; echo "java.lang.SecurityException: Package $5 has not requested permission $6"; exit 255; }
        { [ -f "$P/no-grant" ] && [[ $6 == *GET_APP_OPS_STATS ]]; } || echo "$5 $6" >>"$P/grants" ;;
    "pm revoke --user 0 "*) [ -f "$P/no-revoke" ] || { grep -vxF "$5 $6" "$P/grants" >"$P/grants.new"; mv "$P/grants.new" "$P/grants"; } ;;
    "dumpsys package org.visadahyu.lab."*)
        if [ $# -eq 1 ]; then PATH="$P/bin:$PATH" exec bash -O xpg_echo -c "$1"
        elif grep -qxF "$3" "$P/packages"; then package_dump "$3"; else echo "Unable to find package: $3"; fi ;;
    "cmd appops get --user 0 "*)
        # One operation: its mode for the UID where that is not the default, then the app's own; and both words where Android has neither.
        if grep -qxF "$6 $7" "$P/used" 2>/dev/null; then
            case $7 in RECORD_AUDIO) echo "$7: allow; time=+21s339ms ago; duration=+1s25ms" ;; *) echo "$7: allow; time=+21s377ms ago" ;; esac
        elif asks_for "$6" "$7" && ! holds "$6" "$7"; then echo "Uid mode: $7: ignore"
        else printf 'No operations.\nDefault mode: allow\n'; fi ;;
    *"PhoneFixture --es reads "*)
        grep -qxF org.visadahyu.lab.gapsfixture "$P/packages" || { echo "Error type 3"; echo "Error: Activity class {$5} does not exist."; exit 1; }
        a=("$@"); reads="" t0=0
        for i in "${!a[@]}"; do case ${a[$i]} in reads) reads=${a[$((i + 1))]} ;; t0) t0=${a[$((i + 1))]} ;; esac; done
        echo org.visadahyu.lab.gapsfixture >"$P/top"
        echo "$reads $t0" >"$P/fixture-waits"
        echo "         $(date +%s.%3N)  4243  4243 I GapsFixture: fixture waiting confirm" >>"$P/logcat" ;;
    "am instrument -w --user 0 -e step history-instrumented -e phone true "*)
        said "appops-closed history-instrumented instrumented uid=10310"
        if grep -q GET_APP_OPS_STATS "$P/grants"; then
            said "appops-closed history-instrumented scope=fixture answer=opened uids=$(cat "$P/uids-named" 2>/dev/null || echo 1) sought=present"
        else said "appops-closed history-instrumented scope=fixture answer=refused stage=call error=SecurityException"; fi
        said "appops-closed history-instrumented done" ;;
    "uiautomator dump /data/local/tmp/dry-tap.xml "* | "content "* | "(echo "* | "pgrep "* | "for p in "* | "e="* | "a="* | "echo "*"| content write "*)
        # A script of the runner's on the phone: its folders are this test's, and its echo reads backslashes, as Android's shell's does.
        mkdir -p "$P/tmp" "$P/sdcard/Pictures"
        text=${*//\/data\/local\/tmp\//$P/tmp/}
        text=${text//\/sdcard\//$P/sdcard/}
        export PATH="$P/bin:$PATH"
        # A cable cut, or this adb ended, does not end what runs on the phone: a loop there goes on until it sees that nobody takes its words
        # (whether a broken pipe ends it there is adbd's to say, and is not relied on: it does not here).
        # shellcheck disable=SC2016
        case $text in "e="*) exec cat < <(exec /usr/bin/setsid bash -c 'trap "" PIPE; echo $$ >>"$1/loops"; exec bash -O xpg_echo -c "$2"' loop "$P" "$text") ;;
            # Nor does the end of the computer's terminal reach it.
            "(echo "*) exec /usr/bin/setsid -w bash -O xpg_echo -c "$text" ;;
            *) exec bash -O xpg_echo -c "$text" ;; esac ;;
    *"--ez phone true --ez attended true"*)
        a=("$@") b="" s="" as=""
        for i in "${!a[@]}"; do case ${a[$i]} in behaviour) b=${a[$((i + 1))]} ;; step) s=${a[$((i + 1))]} ;; as) as=${a[$((i + 1))]} ;; esac; done
        echo org.visadahyu.lab.gapsprobe >"$P/top"
        case "$b $s" in
            "loopback listen") said "loopback listen ready" ;;
            "loopback connect")
                for v in v4 v6; do said "loopback connect $v answer=match"; said "loopback listen $v accepted=yes ask=match"; done
                said "loopback listen done"; said "loopback connect done" ;;
            "appops-closed watch") said "appops-closed watch done"; said "appops-closed watch ready" ;;
            "appops-closed self-mic")
                holds org.visadahyu.lab.gapsprobe RECORD_AUDIO || { said "appops-closed self-mic error SecurityException"; said "appops-closed self-mic done"; exit 0; }
                said "appops-closed watch callback op=android:record_audio who=own active=true"
                said "appops-closed watch callback op=android:record_audio who=own active=false"
                echo 1 >>"$P/sound"
                said "appops-closed self-mic recorded bytes=32000"; said "appops-closed self-mic done"
                echo "org.visadahyu.lab.gapsprobe RECORD_AUDIO" >>"$P/used"
                # The watcher's minute ends a moment later.
                (/usr/bin/sleep 1.5; unset NOW; said "appops-closed watch end own=2 fixture=$(cat "$P/told-fixture" 2>/dev/null || echo 0) other=0"; said "appops-closed watch done") >/dev/null 2>&1 7>&- & ;;
            "appops-closed history-"*)
                said "appops-closed $s scope=fixture answer=empty stage=result"
                [ "$s" != history-default ] || for scope in own own-later; do said "appops-closed $s scope=$scope answer=empty stage=result"; done
                said "appops-closed $s done" ;;
            "appops-closed self-instrument")
                # The probe's own word of its start is in no log of the emulator's: Android ends its process to start the instrumented one.
                if [ -f "$P/self-refused" ]; then said "appops-closed self-instrument as=$as answer=refused error=SecurityException"; exit 0; fi
                said "appops-closed $as instrumented uid=10310"
                if grep -q GET_APP_OPS_STATS "$P/grants"; then said "appops-closed $as scope=fixture answer=opened uids=1 sought=present"
                else said "appops-closed $as scope=fixture answer=refused stage=call error=SecurityException"; fi
                said "appops-closed $as done" ;;
            "indicators control-end") rm -f "${P:?}/icon"; said "indicators $s notification=cancelled"; said "indicators $s done" ;;
            "indicators control-"*)
                touch "$P/icon"
                [ -f "$P/no-toast" ] || echo $(($(date +%s%3N) + 1500)) >"$P/toast-until"
                said "indicators $s toast=shown"; said "indicators $s done" ;;
            *) echo "unknown step: $b $s" >>"$P/unknown" ;;
        esac ;;
    *"GapsProbe --es behaviour "*)
        a=("$@")
        for i in "${!a[@]}"; do case ${a[$i]} in behaviour) b=${a[$((i + 1))]} ;; step) s=${a[$((i + 1))]} ;; trials) t=${a[$((i + 1))]} ;; esac; done
        [[ " $* " == *" --ez phone true "* ]] || { said "$b $s error no phone"; exit 0; }
        echo org.visadahyu.lab.gapsprobe >"$P/top"
        [ ! -f "$P/silent" ] || exit 0
        [ ! -f "$P/leaks" ] || said "$b $s network transports=wifi addresses=192.168.7.23/24 dns=192.168.7.1"
        case $b in
            proc-net) for f in tcp tcp6 udp udp6 unix route; do said "proc-net once file=$f answer=refused error=EACCES"; done ;;
            loopback)
                if [ "$s" = listen ]; then said "loopback listen ready"; exit 0; fi
                for v in v4 v6; do said "loopback connect $v answer=match"; said "loopback listen $v accepted=yes ask=match"; done
                said "loopback listen done" ;;
            vpn-seen)
                tun="transports=vpn,wifi not_vpn=false iface=tun0 addresses=10.222.0.1/32 routes=2 dns=10.222.0.53"
                wifi="transports=wifi not_vpn=true iface=other v4=1 v6=1 routes=3 dns_servers=1"
                said "vpn-seen $s active $([ "$s" = inside ] && echo "$tun" || echo "$wifi")"
                said "vpn-seen $s network $wifi"
                [ "$s" = none ] || { said "vpn-seen $s network $tun"; said "vpn-seen $s interface name=tun0 up=true addresses=10.222.0.1/32"; }
                said "vpn-seen $s interface other count=9 v4=2 v6=4" ;;
            *)
                echo "    flow tcp 10.222.0.1:55 10.11.12.13:443 10199 seen first=1 ask_us=1 packets=1 - - -" >>"$P/flows"
                n=$(cat "$P/port")
                echo $((n + t)) >"$P/port"
                for ((i = 0; i < t; i++)); do
                    if [ -f "$P/broken" ] && [ "$i" -ge 5 ]; then said "$b $s error it_broke"; break; fi
                    if [ -f "$P/fewer" ] && [ "$i" = 7 ]; then n=$((n + 1)); continue; fi
                    if [ -f "$P/outside" ] && [ "$i" -ge 5 ]; then said "$b $s stopped trial=$i vpn=no"; break; fi
                    n=$((n + 1))
                    case $s in
                        resolve-opportunistic) flow udp "$n" 10.222.0.53:53 10310 "t$i-ab1.gaps.example"; said "$b $s trial=$i name=t$i-ab1.gaps.example answer=none" ;;
                        *)
                            owner=10310
                            [[ $s != *closed ]] || owner=-
                            [ ! -f "$P/ownerless" ] || [ "$s" != tcp-open ] || [ "$i" != 3 ] || owner=-
                            case $s in udp*) flow udp "$n" 10.0.2.2:8796 "$owner" - ;; *) flow tcp "$n" 10.0.2.2:8792 "$owner" - ;; esac
                            said "$b $s trial=$i local=$n" ;;
                    esac
                done
                [ ! -f "$P/late-error" ] || said "$b $s error it_broke" ;;
        esac
        said "$b $s done" ;;
    *) echo "unknown: $*" >>"$P/unknown"; exit 1 ;;
esac
