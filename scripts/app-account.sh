#!/usr/bin/env bash
# What "This app does not work" says that Datapavan saw of an app (ADR 0073), read from the page as the person sees it. Sourced, after adb-ui.sh.
# Each step asks the check for PKG, NETWORK_SCREEN, WORKLOAD, WORK, dump (the network part's dump with a debug command) and fail, and ends it through its
# fail. It leaves the network screen on top of its task, behind Home. It installs nothing. scripts/app-account-test.sh holds the reading of the page (account_lines) to made-up screens.
#
# scripts/verify-chain-off.sh, which has an app, a tool and the VPN ready for it, after chain-check.sh:
#   account_of_four_servers    the chain off: the workload app tries a server that answers, one that refuses and one that closes after the first message
#                              (scripts/account-lab.py), and its page says that data came back. Then the VPN off and on again, and the last two alone: two
#                              addresses, and since when it watches. Then one that says nothing beside them: three, once the engine has given it up;
#   account_beside_the_tool    the workload app goes through the tool: its page has no number, since its destinations are not kept; and the page of an app
#                              that goes directly (the shell's) no longer advises turning the VPN off, which would uncover the other one.
# scripts/verify-wireguard.sh, while its peers do not answer:
#   account_of_a_dead_tunnel   the page of the workload app says first that the configuration's server does not answer, and that a try may not show there.
# scripts/verify-dns.sh, in strict with every encrypted way down:
#   account_without_names      the page of the workload app says first since when names have had no answer.

ACCOUNT_RULE="$ROOT/android/network/src/main/java/org/visadahyu/datapavan/network/ui/AppAccount.kt"
ACCOUNT_BELOW="The network, the app's server, a tool, the app itself or one of your settings below can be the cause. Datapavan cannot tell which."
ACCOUNT_BACK="At some time in these minutes, data came back for this app. That does not mean that it works now."
ACCOUNT_LATE="A try that nobody answers shows here only after up to two minutes."
ACCOUNT_CANNOT="The network, the app's server, a tool or the app itself can be the cause. Datapavan cannot tell which."
ACCOUNT_OFF="turn Datapavan's VPN off for a moment"
ACCOUNT_NEAR=" addresses. No data came back from any of them."
ACCOUNT_LAB=""

# The texts of the page's own parts in the dumps $@, in their order, each once: "TAG: TEXT", with no isolates.
account_lines() {
    python3 -I - "$@" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
said = []
for path in sys.argv[1:]:
    try:
        root = ET.parse(path).getroot()
    except (ET.ParseError, OSError):
        continue
    for node in root.iter("node"):
        tag = node.get("resource-id", "").rsplit("/", 1)[-1]
        if not re.fullmatch(r"saw-(phone|refused|app|again)|not-working-(says|help|network)", tag):
            continue
        # A button's text is in the element inside it.
        text = " ".join(filter(None, (part.get("text", "") for part in node.iter("node"))))
        line = tag + ": " + re.sub("[\u2066-\u2069]", "", text)
        if line not in said:
            said.append(line)
print("\n".join(said))
PY
}

account_now() { [ "$(resumed_and_focused | sed -n 1p)" = "$PKG/org.visadahyu.datapavan.network.NowActivity" ]; }
# Opens the page of the app $1 by its row in "Now", and "This app does not work" on it, and reads what it says into $ACCOUNT. $2 names the dumps.
account_of() {
    local step dumps=() last="" keep=${SCREENS:-$WORK}
    # Not by network_now, which waits for the row's bytes: an app to which nothing came back has none, and it went twenty rounds for them, over four minutes a page
    # (CI run 53282446533, Android 12: the first tries were more than ten minutes old as the page was read).
    start_w -n "$PKG/$NETWORK_SCREEN" --activity-clear-top --ez now true --es now_package "$1" >/dev/null
    within 20 account_now || fail "\"Now\" did not open for $1: $(resumed_and_focused | paste -sd ' ' -)"
    within 40 tap_holding "$1" || fail "no row of $1 to tap in \"Now\""
    within 15 screen_has "History of" || fail "the page of $1 did not open"
    # By half screens, which do not fling.
    for _ in $(seq 1 12); do has_id not-working && break; drag_up; done
    tap_whole_id not-working || fail "the page of $1 has no \"This app does not work\""
    for step in $(seq 1 12); do
        sleep 1
        if dump_screen && adb shell cat "$DUMP" </dev/null >"$keep/account-$2.$step.xml" 2>/dev/null; then dumps+=("$keep/account-$2.$step.xml"); fi
        ACCOUNT=$(account_lines "${dumps[@]}")
        # Its last words are the button to the network screen, or what helps, and nothing of it is left once another half screen brings nothing.
        if [ "$step" -gt 3 ] && grep -q '^saw-again' <<<"$ACCOUNT" && [ "$ACCOUNT" = "$last" ]; then break; fi
        last=$ACCOUNT
        drag_up
    done
    sed 's/^/    /' <<<"$ACCOUNT"
    grep -q '^saw-app' <<<"$ACCOUNT" || fail "the page of $1 says nothing that Datapavan saw"
}
# Takes the app's page away, so that the network screen is on top of its task again, as each step found it, and goes Home: the steps after it start that screen with no more than its name.
account_left() { [ "$(resumed_and_focused | sed -n 1p)" = "$PKG/$NETWORK_SCREEN" ]; }
account_leave() {
    start_w -n "$PKG/$NETWORK_SCREEN" --activity-clear-top >/dev/null
    within 15 account_left || fail "the app's page did not make way for the network screen: $(resumed_and_focused | paste -sd ' ' -)"
    adb shell input keyevent KEYCODE_HOME </dev/null
}
account_says() { grep -qF -- "$1" <<<"$ACCOUNT" || fail "the page does not say: $1"; }
account_never_says() { ! grep -qF -- "$1" <<<"$ACCOUNT" || fail "the page says: $1"; }
# The page's first words: what a small screen must show.
account_begins() { [[ "$(sed -n 1p <<<"$ACCOUNT")" == $1 ]] || fail "the page does not begin with \"$1\", but: $(sed -n 1p <<<"$ACCOUNT")"; }
# The account's own first sentence.
account_first() { [ "$(sed -n '/^saw-app: /{s///;p;q;}' <<<"$ACCOUNT")" = "$1" ] || fail "the account does not begin with: $1"; }
# What no page may say (ADR 0073, decision 8), where Datapavan refused nothing; and what each says at its end, with the user's settings below it or without.
account_names_no_place() { ! grep '^saw-' <<<"$ACCOUNT" | grep_whole -iE 'blocked|filter|censor|refuse|account\.home\.arpa' || fail "the page blames somebody, or names a place"; }
account_blames_nobody() {
    grep -qxE "saw-app: ($ACCOUNT_CANNOT|$ACCOUNT_BELOW)" <<<"$ACCOUNT" || fail "the page does not say that it cannot tell the cause"
    account_names_no_place
}

account_lab_on() {
    python3 -I "$ROOT/scripts/account-lab.py" >"$WORK/account-lab.out" 2>"$WORK/account-lab.err" &
    ACCOUNT_LAB=$!
    for _ in $(seq 1 40); do grep -q '^ACCOUNTLAB ' "$WORK/account-lab.out" && break; sleep 0.25; done
    read -r ACCOUNT_DNS ACCOUNT_ANSWERS ACCOUNT_CLOSES ACCOUNT_SILENT ACCOUNT_REFUSES < <(sed -n 's/^ACCOUNTLAB dns=\([0-9]*\) answers=\([0-9]*\) closes=\([0-9]*\) silent=\([0-9]*\) refuses=\([0-9]*\)$/\1 \2 \3 \4 \5/p' "$WORK/account-lab.out")
    [ -n "${ACCOUNT_REFUSES:-}" ] || { cat "$WORK/account-lab.err" >&2; fail "the account's servers did not start"; }
}
account_lab_names() {
    [ "$(sed -n 's/^ *dns-network-resolver-set //p' <<<"$(dump dns-network-resolver "$HOST:$ACCOUNT_DNS")")" = "/$HOST:$ACCOUNT_DNS" ] || fail "the network part did not take the account's servers as the network's resolver"
}
account_lab_off() {
    dump dns-network-resolver android >/dev/null
    kill "$ACCOUNT_LAB" 2>/dev/null || true
    ACCOUNT_LAB=""
}
# The workload app tries the server $1 at the port $2, and what becomes of it is as $3 says.
account_try() {
    local log
    log=$(work --es tcp "$1.account.home.arpa:$2")
    grep -qiE "^tcp $1\.account\.home\.arpa:$2 ($3)" <<<"$log" || fail "the workload app's try of the server \"$1\" ended otherwise than it should: $log"
}
account_silent_over() { flows | awk -v at="$HOST:$ACCOUNT_SILENT" -v uid="$WORKLOAD_UID" '$1 == "tcp" && $3 == at && $4 == uid && $5 == "unreachable" { found = 1 } END { exit !found }'; }

# The VPN off and on again: nothing of before is held, no try and no name.
# The app's page stands on the network screen, in its task: a plain start brings that task forward as it is, and the word to stop reaches nobody (CI run 53266696070).
account_vpn_anew() {
    start_w -n "$PKG/$NETWORK_SCREEN" --activity-clear-top --ez stop true >/dev/null
    within 20 vpn_is_down "$PKG" || fail "the network part's tunnel did not go down: $VPN_READ"
    start_w -n "$PKG/$NETWORK_SCREEN" --activity-clear-top --ez start true >/dev/null
    within 25 vpn_up || fail "the network part's tunnel did not come up again: $VPN_READ"
    routes_settled "$PKG" || fail "the tunnel's routes were not made whole again"
}
account_of_four_servers() {
    local began=$SECONDS
    account_lab_on
    account_lab_names
    account_try answers "$ACCOUNT_ANSWERS" 'pong$'
    account_try refuses "$ACCOUNT_REFUSES" 'failed: .*refused'
    account_try closes "$ACCOUNT_CLOSES" 'no pong$'
    # Else the records wait for the app's state and gather for half a minute.
    dump log-flush >/dev/null
    account_of "$WORKLOAD" answered
    # By the constant that waits for the look at ordinary apps (ADR 0073, decision 4). This computer is on the emulator's own network, so that no address is called one of the
    # internet.
    if grep -q 'const val SILENT_SAID = true' "$ACCOUNT_RULE"; then
        account_first "This app tried 3 addresses. From 2 of them no data came back."
    else
        account_first "$ACCOUNT_BACK"
        # Not of other apps, of which the page may say that none came back.
        account_never_says "of them no data came back"
        account_never_says "$ACCOUNT_LATE"
    fi
    grep -qE '^saw-app: Datapavan (saw this (from .* to .*|in the ten minutes before .*)|began to watch less than a minute ago)\.$' <<<"$ACCOUNT" || fail "the page does not say of when it is"
    account_blames_nobody
    account_says "$ACCOUNT_OFF"
    account_says "the network can see the names that your apps look up"
    account_never_says "leave this one app out"
    echo "ok: one server of three answered, and the page says that data came back for the app, names nobody and no place, and advises turning the VPN off with what that shows"

    # The VPN off and on again: nothing of before is held, and the page says since when.
    account_vpn_anew
    account_lab_names
    account_try refuses "$ACCOUNT_REFUSES" 'failed: .*refused'
    account_try closes "$ACCOUNT_CLOSES" 'no pong$'
    dump log-flush >/dev/null
    account_of "$WORKLOAD" short
    account_first "This app tried 2$ACCOUNT_NEAR"
    account_says "saw-app: $ACCOUNT_LATE"
    account_never_says "ten minutes before"
    # Less than a minute, unless this emulator took longer to get to the page.
    if grep -qx 'saw-app: Datapavan began to watch less than a minute ago.' <<<"$ACCOUNT"; then
        echo "  measure: the page was read within the VPN's first minute"
    else
        grep -qE '^saw-app: Datapavan saw this from .* to .*\.$' <<<"$ACCOUNT" || fail "the page does not say since when Datapavan watches"
        echo "  measure: the page was read after the VPN's first minute"
    fi
    account_blames_nobody
    echo "ok: after the VPN was off, a server that refused and one that closed are two addresses with nothing back, nothing of before is counted, and the page says since when it watches"

    # Last: the engine names a connection that failed by the last name that was given its address, and it is a minute until it has given this one up.
    account_try silent "$ACCOUNT_SILENT" 'failed: .*timeout'
    within 90 account_silent_over || fail "the engine did not give up on a server that says nothing"
    dump log-flush >/dev/null
    account_of "$WORKLOAD" silent
    account_first "This app tried 3$ACCOUNT_NEAR"
    account_blames_nobody
    account_lab_off
    # This computer's address has the servers' names in the engine, and the steps after this one look for it by its number.
    account_vpn_anew
    account_leave
    echo "ok: a server that says nothing is the third ($((SECONDS - began)) s for all three)"
}

account_beside_the_tool() {
    local began=$SECONDS
    account_of "$WORKLOAD" chained
    account_first "$ACCOUNT_BACK"
    account_never_says "This app tried"
    account_blames_nobody
    [[ "$(ping_from_shell "$HOST")" == *pong* ]] || fail "the shell's request did not reach the server"
    account_of com.android.shell direct
    account_never_says "$ACCOUNT_OFF"
    account_says "not-working-says: As far as Datapavan can tell, nothing that you set in it stops this app."
    account_says "leave this one app out of Datapavan's VPN for a moment"
    account_says "You can also send this app through your circumvention tool for a moment."
    account_blames_nobody
    account_leave
    echo "ok: the page of an app that goes through the tool has no number; and beside it, the page of one that goes directly says how to leave that one out, and not to turn the VPN off ($((SECONDS - began)) s)"
}

account_of_a_dead_tunnel() {
    local began=$SECONDS
    # The network has changed in this check, and Android's own word of a new one can take a while: it would stand first. Android's again after.
    dump dns-validated on >/dev/null
    account_of "$WORKLOAD" dead
    dump dns-validated android >/dev/null
    account_begins "saw-phone: This app goes through WireGuard: *."
    [ "$(sed -n 2p <<<"$ACCOUNT")" = "saw-phone: The server does not answer. Its apps wait, and nothing of theirs goes out directly." ] || fail "the page does not say next that the server does not answer: $(sed -n 2p <<<"$ACCOUNT")"
    account_says "saw-app: Through a WireGuard configuration, a try that nobody answers may not show here."
    account_never_says "$ACCOUNT_LATE"
    account_blames_nobody
    account_leave
    echo "ok: with the peers not answering, the app's page says so first, and that a try may not show there ($((SECONDS - began)) s)"
}

# Names had no answer for ten seconds: from then on the page says it.
account_names_out() { [ "$(sed -n 's/^ *dns-way failing \([0-9]*\).*/\1/p' <<<"$(dump)")" -ge 10 ] 2>/dev/null; }
account_without_names() {
    local began=$SECONDS
    # Something of the app's that passes, so that "Now" has a row to open its page by: a connection that needs no name.
    account_lab_on
    # The step before gave up on a lookup that the app can still be waiting for, and its activity then passes a new task by (run 53272331947, Android 10).
    adb shell am force-stop "$WORKLOAD" </dev/null
    start_w -n "$WORKLOAD/.WorkActivity" --es tcp "10.0.2.2:$ACCOUNT_ANSWERS" >/dev/null
    within 20 account_answered || fail "the workload app did not reach the server on this computer"
    kill "$ACCOUNT_LAB" 2>/dev/null || true
    within 30 account_names_out || fail "the network part does not say that names have no answer: $(sed -n 's/^ *dns-way //p' <<<"$(dump)")"
    account_of "$WORKLOAD" names
    account_begins "saw-phone: Since *, names have had no answer, for every app that goes directly. *"
    account_first "$ACCOUNT_BACK"
    account_says "saw-app: $ACCOUNT_BELOW"
    account_never_says "$ACCOUNT_OFF"
    account_blames_nobody
    account_leave
    echo "ok: with no way left for names, the app's page says so first ($((SECONDS - began)) s)"
}
account_answered() { tag_log DatapavanWorkload | grep_whole -qx "tcp 10.0.2.2:$ACCOUNT_ANSWERS pong"; }
