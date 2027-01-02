#!/usr/bin/env bash
# What "This app does not work" says that Datapavan saw of an app (ADR 0073), read from the page as the person sees it. Sourced, after adb-ui.sh.
# Each step asks the check for PKG, WORKLOAD, WORK, dump (the network part's dump with a debug command) and fail, and ends it through its fail. It
# installs nothing. scripts/app-account-test.sh holds the reading of the page (account_lines) to made-up screens.
#
# scripts/verify-chain-off.sh, which has an app, a tool and the VPN ready for it, after chain-check.sh:
#   account_of_four_servers    the chain off: the workload app tries a server that answers, one that refuses, one that closes after the first message and
#                              one that says nothing (scripts/account-lab.py); its page then; and its page once the VPN has run for a moment only;
#   account_beside_the_tool    the workload app goes through the tool: its page, with no number since its destinations are not kept; and the page of an app that
#                              goes directly (the shell's), which no longer advises turning the VPN off, since that would uncover the other one.
# scripts/verify-wireguard.sh, while its peers do not answer:
#   account_of_a_dead_tunnel   the page of the workload app says first that the configuration's server does not answer, and that a try may not show there.
# scripts/verify-dns.sh, in strict with every encrypted way down:
#   account_without_names      the page of the workload app says first since when names have had no answer.

ACCOUNT_RULE="$ROOT/android/network/src/main/java/org/visadahyu/datapavan/network/ui/AppAccount.kt"
ACCOUNT_LATE="A try that nobody answers shows here only after up to two minutes."
ACCOUNT_CANNOT="The network, the app's server, a tool or the app itself can be the cause. Datapavan cannot tell which."
ACCOUNT_OFF="turn Datapavan's VPN off for a moment"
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

# Opens the page of the app $1 by its row in "Now", and "This app does not work" on it, and reads what it says into $ACCOUNT. $2 names the dumps.
account_of() {
    local step dumps=() last="" keep=${SCREENS:-$WORK}
    network_now "$PKG" "$1" "$keep/account-$2-now.xml" >/dev/null
    tap_holding "$1" || fail "no row of $1 to tap in \"Now\""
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
account_says() { grep -qF -- "$1" <<<"$ACCOUNT" || fail "the page does not say: $1"; }
account_never_says() { ! grep -qF -- "$1" <<<"$ACCOUNT" || fail "the page says: $1"; }
# The page's first words: what a small screen must show.
account_begins() { [[ "$(sed -n 1p <<<"$ACCOUNT")" == $1 ]] || fail "the page does not begin with \"$1\", but: $(sed -n 1p <<<"$ACCOUNT")"; }
# The account's own first sentence.
account_first() { [ "$(sed -n '/^saw-app: /{s///;p;q;}' <<<"$ACCOUNT")" = "$1" ] || fail "the account does not begin with: $1"; }
# What no page may say (ADR 0073, decision 8), where Datapavan refused nothing.
account_blames_nobody() {
    account_says "saw-app: $ACCOUNT_CANNOT"
    ! grep '^saw-' <<<"$ACCOUNT" | grep_whole -iE 'blocked|filter|censor|refuse|account\.home\.arpa' || fail "the page blames somebody, or names a place"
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

account_of_four_servers() {
    local began=$SECONDS
    account_lab_on
    account_lab_names
    account_try answers "$ACCOUNT_ANSWERS" 'pong$'
    account_try refuses "$ACCOUNT_REFUSES" 'failed: .*refused'
    account_try closes "$ACCOUNT_CLOSES" 'no pong$'
    # Last: the engine names a connection that failed by the last name that was given its address, and it is a minute until it has given this one up.
    account_try silent "$ACCOUNT_SILENT" 'failed: .*timeout'
    within 90 account_silent_over || fail "the engine did not give up on a server that says nothing"
    # Else the records wait for the app's state and gather for half a minute.
    dump log-flush >/dev/null
    account_of "$WORKLOAD" four
    # By the constant that waits for the look at ordinary apps (ADR 0073, decision 4).
    if grep -q 'const val SILENT_SAID = true' "$ACCOUNT_RULE"; then
        account_first "This app tried 4 places. From 3 of them no data came back."
    else
        account_first "Data came back for this app. That does not mean that the app works."
        # Not of other apps, of which the page may say that none came back.
        account_never_says "of them no data came back"
    fi
    grep -qE '^saw-app: Datapavan saw this (from .* to .*|in the ten minutes before .*)\.$' <<<"$ACCOUNT" || fail "the page does not say of when it is"
    account_says "saw-app: $ACCOUNT_LATE"
    account_blames_nobody
    account_says "$ACCOUNT_OFF"
    account_never_says "leave this one app out"
    echo "ok: \"This app does not work\" says what was seen of four servers, one that answers, one that refuses, one that closes and one that says nothing, and names none"

    # The VPN off and on again: nothing of before is held, and the page says since when.
    start_w -n "$PKG/$NETWORK_SCREEN" --ez stop true >/dev/null
    within 20 vpn_is_down "$PKG" || fail "the network part's tunnel did not go down: $VPN_READ"
    start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
    within 25 vpn_up || fail "the network part's tunnel did not come up again: $VPN_READ"
    routes_settled "$PKG" || fail "the tunnel's routes were not made whole again"
    account_lab_names
    account_try refuses "$ACCOUNT_REFUSES" 'failed: .*refused'
    account_try closes "$ACCOUNT_CLOSES" 'no pong$'
    dump log-flush >/dev/null
    account_of "$WORKLOAD" short
    account_first "This app tried 2 places. No data came back from any of them."
    account_never_says "ten minutes before"
    # Less than a minute, unless this emulator took longer to get to the page.
    if grep -qx 'saw-app: Datapavan began to watch less than a minute ago.' <<<"$ACCOUNT"; then
        echo "  measure: the page was read within the VPN's first minute"
    else
        grep -qE '^saw-app: Datapavan saw this from .* to .*\.$' <<<"$ACCOUNT" || fail "the page does not say since when Datapavan watches"
        echo "  measure: the page was read after the VPN's first minute"
    fi
    account_blames_nobody
    account_lab_off
    adb shell input keyevent KEYCODE_HOME </dev/null
    echo "ok: after the VPN was off, the page knows nothing of before and says since when it watches ($((SECONDS - began)) s for both)"
}

account_beside_the_tool() {
    local began=$SECONDS
    account_of "$WORKLOAD" chained
    account_first "Data came back for this app. That does not mean that the app works."
    account_says "saw-app: Datapavan does not hold every place that this app tried, so it gives no number."
    account_never_says "$ACCOUNT_OFF"
    account_blames_nobody
    [[ "$(ping_from_shell)" == *pong* ]] || fail "the shell's request did not reach the server"
    account_of com.android.shell direct
    account_never_says "$ACCOUNT_OFF"
    account_says "not-working-says: As far as Datapavan can tell, nothing that you set in it stops this app."
    account_says "leave this one app out of Datapavan's VPN for a moment"
    account_says "You can also send this app through your circumvention tool for a moment."
    account_blames_nobody
    adb shell input keyevent KEYCODE_HOME </dev/null
    echo "ok: with an app going through the tool, no page advises turning the VPN off ($((SECONDS - began)) s)"
}

account_of_a_dead_tunnel() {
    local began=$SECONDS
    account_of "$WORKLOAD" dead
    account_says "saw-phone: This app goes through the WireGuard configuration"
    account_says "saw-phone: The server does not answer. Its apps wait, and nothing of theirs goes out directly."
    account_begins "saw-phone: *"
    account_says "saw-app: Through a WireGuard configuration, a try that nobody answers may not show here."
    account_never_says "$ACCOUNT_LATE"
    account_never_says "$ACCOUNT_OFF"
    account_blames_nobody
    adb shell input keyevent KEYCODE_HOME </dev/null
    echo "ok: with the peers not answering, the app's page says so first, and that a try may not show there ($((SECONDS - began)) s)"
}

# Names had no answer for ten seconds: from then on the page says it.
account_names_out() { [ "$(sed -n 's/^ *dns-way failing \([0-9]*\).*/\1/p' <<<"$(dump)")" -ge 10 ] 2>/dev/null; }
account_without_names() {
    local began=$SECONDS
    # Something of the app's that passes, so that "Now" has a row to open its page by: a connection that needs no name.
    account_lab_on
    start_w -n "$WORKLOAD/.WorkActivity" --es tcp "10.0.2.2:$ACCOUNT_ANSWERS" >/dev/null
    within 20 account_answered || fail "the workload app did not reach the server on this computer"
    kill "$ACCOUNT_LAB" 2>/dev/null || true
    within 30 account_names_out || fail "the network part does not say that names have no answer: $(sed -n 's/^ *dns-way //p' <<<"$(dump)")"
    account_of "$WORKLOAD" names
    grep -qE '^saw-phone: Since .*, names have had no answer, for every app that goes directly\. ' <<<"$ACCOUNT" || fail "the page does not say that names have no answer"
    account_begins "saw-phone: *"
    account_first "Data came back for this app. That does not mean that the app works."
    account_says "saw-app: $ACCOUNT_LATE"
    account_never_says "$ACCOUNT_OFF"
    account_blames_nobody
    adb shell input keyevent KEYCODE_HOME </dev/null
    echo "ok: with no way left for names, the app's page says so first ($((SECONDS - began)) s)"
}
account_answered() { tag_log DatapavanWorkload | grep_whole -qx "tcp 10.0.2.2:$ACCOUNT_ANSWERS pong"; }
