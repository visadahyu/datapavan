# shellcheck shell=bash
# shellcheck disable=SC2034 # TUNNEL is the caller's too.
# What the runs of BH4's lab do to the emulator, sourced by run.sh and product.sh: adb, the installs, the network part's tunnel and
# the byte fixtures. The caller sets SERIAL, OUT, PORT, RUN, IN, ACT, ADVANCED, NETWORK_SCREEN, NETWORK_SERVICE, INSTALLED, SETTLED, TUNNEL
# and MOVES, and has sourced scripts/emulator-networks.sh.

# A pause of $1 seconds that gives a device time; a tenth of it and less on the made-up one.
pause() { if [ -z "${BYTE_COUNT_QUICK:-}" ]; then sleep "$1"; else sleep "0.$1"; fi; }

# adb with the device's serial, each command bounded at 90 s, its stdin closed.
ad() { timeout -k 5 90 adb -s "$SERIAL" "$@" </dev/null; }
say() { echo "== $*" | tee -a "$OUT/run.log"; }
die() { echo "!! $*" | tee -a "$OUT/run.log" >&2; exit 1; }
note() { echo "$*" >>"$OUT/run.txt"; }

# Installs an APK once Android's package service answers, at most 5 tries 10 s apart, as lab/sensor-log/run.sh does.
install_apk() {
    local apk=$1 out try
    for try in 1 2 3 4 5; do
        if grep -q 'Service package: found' <<<"$(ad shell service check package 2>/dev/null | tr -d '\r')" &&
            out=$(ad install -r "$apk" 2>&1) && grep -q Success <<<"$out"; then
            return 0
        fi
        echo "== install of $(basename "$apk") failed (try $try of 5): $(tr '\n' ' ' <<<"${out:-no package service}" | cut -c1-200)" >>"$OUT/run.log"
        out=""
        sleep 10
    done
    return 1
}
uid_of() { ad shell cmd package list packages -U "$1" | tr -d '\r' | sed -n "s/^package:$1 uid:\([0-9]*\).*$/\1/p"; }

vpns() { ad shell dumpsys connectivity | tr -d '\r' | grep -E 'ni\{(VPN |\[type: VPN)' || true; }
tunnel_up() { vpn_owned_by "$UID_ADVANCED" "$(vpns)"; }
tunnel_down() { ! tunnel_up; }
start_tunnel() {
    [ "$TUNNEL" = 0 ] || return 0
    timeout -k 5 60 adb -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez start true </dev/null >/dev/null || true
    TUNNEL=1
    within 30 tunnel_up || die "the network part's tunnel did not come up"
    note up
}
# A tunnel that starts soon after Advanced's install has its routes in halves, and is set up again some minutes later (ADR
# 0034): the cases that stop it wait that out first.
routes_told() { while [ $((SECONDS - INSTALLED)) -lt "$SETTLED" ]; do sleep 1; done; }
stop_tunnel() {
    [ "$TUNNEL" = 1 ] || return 0
    routes_told
    timeout -k 5 60 adb -s "$SERIAL" shell am start -W -n "$ADVANCED/$NETWORK_SCREEN" --ez stop true </dev/null >/dev/null || true
    within 30 tunnel_down || die "the network part's tunnel did not go down"
    TUNNEL=0
    note down
}
net() { ad shell dumpsys activity service "$NETWORK_SERVICE" "$@" | tr -d '\r' | sed 's/^ *//'; }
takes() { # the network part's debug command $2..., which answers with a line that matches $1
    local answer=$1
    shift
    grep -q "^$answer$" <<<"$(net "$@")" || die "the network part did not take: $*"
}
# How often the network part has set its tunnel up again; $1 "kept" for those the running engine took, on the VPN network
# that Android kept, or "all".
setups() { net | awk -v kept="${1:-all}" '/^setups kept [0-9]+ anew [0-9]+$/ { print kept == "kept" ? $3 : $3 + $5 }'; }
set_up_since() { [ "$(setups "${2:-all}")" -gt "$1" ]; }
# The app $1 left out of the tunnel, or taken back ($2, on or off): the tunnel is set up again for it, and nothing moves
# until the engine has taken the new one. Android gives the apps the new VPN network a moment before that, and a download
# begun 15 ms before the engine had it stood still after 341 kB (Android 10, run 50966200597).
left_out() {
    local before
    before=$(setups)
    [[ $before =~ ^[0-9]+$ ]] || die "the network part did not say how often it set its tunnel up"
    takes "left-out-set $1 $2" left-out-set "$1" "$2"
    within 20 set_up_since "$before" || die "the tunnel was not set up again after $1 was left out, $2"
    note "replaced list"
    pause 2
}
# The tunnel set up again with the same apps and addresses: Android keeps its network (DESIGN, unit 12b).
set_up_again() {
    local before
    before=$(setups kept)
    [[ $before =~ ^[0-9]+$ ]] || die "the network part did not say how often it kept its tunnel's network"
    takes setup-again setup-again
    within 20 set_up_since "$before" kept || die "the tunnel was not set up again on the network it had"
    note "replaced kept"
    pause 2
}
routes_whole() { grep -q '^routes whole$' <<<"$(net)"; }

# The part $1 of a case, as the check's table has it (MOVES): which fixture, on which network, what.
fixture_of() { if [ "$1" = in ]; then echo "$IN"; else echo "$IN.$1"; fi; }
move() {
    local name=$1 who net what
    [ -n "${MOVES[$name]:-}" ] || die "check.py has no part $name"
    read -r who net what <<<"${MOVES[$name]}"
    what=${what/:update/:$(sed -n 's/^update //p' "$OUT/run.txt")}
    shift
    ad shell am start -n "$(fixture_of "$who")/$ACT" --es run "$RUN" --es case "$name" --es server "10.0.2.2:$PORT" --es do "$what" --es net "$net" "$@" >/dev/null
}
halt() {
    local name who
    for name in "$@"; do
        read -r who _ <<<"${MOVES[$name]}"
        ad shell am start -n "$(fixture_of "$who")/$ACT" --es run "$RUN" --es halt "$name" >/dev/null
    done
    for name in "$@"; do finish "$name" 60; done
}
# Waits up to $2 s until the fixture says the part $1 is done; its lines are kept as they are read. One that does not end is
# told, and the check finds it not ended, since bash does not stop inside a case that is called with a fallback.
finish() {
    local deadline=$((SECONDS + $2)) log
    while :; do
        log=$(ad logcat -d -v epoch -s ByteFixture:I 2>/dev/null || true)
        grep " run=$RUN " <<<"$log" >"$OUT/fixture-now.log" || true
        if grep -q " case=$1 .*kind=done" "$OUT/fixture-now.log"; then cat "$OUT/fixture-now.log" >>"$OUT/fixture.log"; return 0; fi
        [ "$SECONDS" -lt "$deadline" ] || break
        sleep 1
    done
    cat "$OUT/fixture-now.log" >>"$OUT/fixture.log"
    say "$1 did not end within $2 s"
    return 1
}
moved() { local name=$1; shift; move "$name" "$@"; finish "$name" 150; }
