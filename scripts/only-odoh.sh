# "Only Oblivious DoH" (ADR 0042) as the person sees it, for the emulator checks: what the names' section of the network screen says
# and which of its notifications Android shows, and the three steps that the review of 2026-12-26 found no phone had seen, with a
# fourth of the review of 2027-01-02:
#
#   only_odoh_under_a_provider NAME APP
#                                     Private DNS set to the provider NAME, by the check, whose own name Android looks up through the tunnel: with the
#                                     relay blocked as the VPN is turned on (scripts/verify-private-dns.sh); APP, installed and of no
#                                     other use in it, is left out of the VPN near its end. On Android 12 and 15 it goes on for some four
#                                     minutes more: the relay answers again, and nobody but the engine asks it (asks_a_relay_itself);
#   provider_before_the_network NAME  Private DNS set to the provider NAME first, whose own name has no answer, and the network made anew after it, then the
#                                     VPN: Datapavan reads the provider, from Android's setting, and its end (scripts/verify-private-dns.sh);
#   only_odoh_without_a_network       airplane mode (scripts/verify-dns.sh);
#   only_odoh_with_the_tool_out       Android 10, once the user's tool is left out of the VPN and before the questions to Android stop
#                                     (ADR 0066; scripts/verify-owner-stages.sh).
#
# Sourced, after adb-ui.sh and, for the first three, emulator-networks.sh. A step ends the check through its fail, with what the screen
# said; scripts/only-odoh-test.sh turns each one red with a phone made up for it. Each asks the check for PKG, NETWORK_SCREEN, dump
# (the network part's dump with a debug command), ok and fail; the first three also for LAB, WORK, way and lookup, the last for stage_is.
#
# A reading has three ends, never two: 0 found, 1 read and not there, 2 not read. "Nothing is said" is only what was read whole.

# The names' section, from its heading to the first line under what is said of the names now; and the switch's own row.
NAMES_FROM="How apps that go directly look up names"
NAMES_TO="Where names go:"
ROW_FROM="When an app that goes directly looks up a name, the lookup goes by Oblivious DoH"
ROW_TO="Strict: never the network"
SAYS_APPS='Oblivious DoH does not answer on this network. "Only Oblivious DoH" is on, so apps that go directly cannot look up names'
SAYS_PROVIDER='Oblivious DoH does not answer on this network. "Only Oblivious DoH" is on, so Datapavan cannot look up names'
SAYS_PAUSED='"Only Oblivious DoH" is paused until '
SAYS_ODOH="Names now go by Oblivious DoH"
ROW_HOLDS="This holds for the names of your tool"
ROW_TOOL_OUT="Until this phone restarts, your tool is left out of Datapavan"
TAP_PAUSE="Use other encrypted ways for one hour"
TAP_END="End the pause"
# What a phone without a network must not say: the relays' line, the line of 0.2.2's strict setting, and the button.
ALARMS=("Oblivious DoH does not answer" "No encrypted way answers" "Your resolver does not answer" "cannot look up names" "$TAP_PAUSE")

# The network part's notifications: names in plain, names without an answer, the pause.
NOTICE_PLAIN=7203
NOTICE_NO_ANSWER=7208
NOTICE_PAUSED=7209

# Whether Android shows the notification $1 of the network part's, by its list of the notifications it shows. The match on "id="
# anywhere in the dump still found one a second after it ended on dp-api29 (2026-12-09): a line of another section.
notice_shown() {
    local all
    all=$(adb shell dumpsys notification --noredact </dev/null 2>/dev/null | tr -d '\r') || true
    grep -q '^ *Current Notification Manager state' <<<"$all" || return 2
    awk -v pkg="pkg=$PKG " -v id=" id=$1 " 'index($0, "NotificationRecord(") && index($0, pkg) && index($0, id) { found = 1 } END { exit !found }' <<<"$all"
}
# True where Android's list was read and the notification is not in it.
notice_gone() {
    local status=0
    notice_shown "$1" || status=$?
    [ "$status" = 1 ]
}

# The texts of the last dump of the screen (adb-ui.sh's $DUMP), one a line, in the screen's order.
screen_texts() {
    adb shell cat "$DUMP" </dev/null 2>/dev/null | python3 -I -c '
import sys, xml.etree.ElementTree as tree
for node in tree.fromstring(sys.stdin.buffer.read()).iter("node"):
    text = " ".join(node.get("text", "").split())
    if text:
        print(text)' 2>/dev/null
}
# Reads the texts of the network screen from the one that begins with $1 to before the one that begins with $2 into SAID, one a
# line, over as many half screens as they take: 0 only where both ends were seen, else 2.
SAID=""
read_between() {
    local from=$1 to=$2 now all=""
    SAID=""
    scroll_to "$from" || return 2
    for _ in $(seq 1 14); do
        now=$(screen_texts) || return 2
        [ -n "$all" ] || now=$(awk -v from="$from" 'index($0, from) == 1 { on = 1 } on' <<<"$now")
        [ -n "$now" ] || return 2
        all+=$now$'\n'
        if awk -v to="$to" 'index($0, to) == 1 { found = 1 } END { exit !found }' <<<"$now"; then
            SAID=$(awk -v to="$to" 'index($0, to) == 1 { over = 1 } !over && !seen[$0]++' <<<"$all")
            return 0
        fi
        drag_up
        dump_screen || return 2
    done
    return 2
}
# Whether a line of SAID begins with $1.
said_line() { awk -v line="$1" 'index($0, line) == 1 { found = 1 } END { exit !found }' <<<"$SAID"; }
# SAID on one line, for a failure's words.
told() { [ -n "$SAID" ] && cut -c1-160 <<<"$SAID" | paste -sd '|' - || echo "(not read from its first line to its last)"; }
# Whether the names' section has a line that begins with $1.
names_line() { read_between "$NAMES_FROM" "$NAMES_TO" && said_line "$1"; }
# Whether the names' section was read whole and says nothing of names without an answer.
names_quiet() {
    local alarm
    read_between "$NAMES_FROM" "$NAMES_TO" || return 2
    for alarm in "${ALARMS[@]}"; do
        ! grep -qF -- "$alarm" <<<"$SAID" || return 1
    done
}

# The engine's own line of the switch: on, off, or "paused" and the seconds left.
only_odoh() { sed -n 's/^ *dns-only-odoh //p' <<<"$(dump)"; }
# How many lookups a way below the pairs, or the network's resolver, has answered, of every app: a name of the internet alone,
# since local ones are counted apart.
by_others() { sed -n 's/^ *dns-answers odoh [0-9]* doh \([0-9]*\) dot \([0-9]*\) network \([0-9]*\) .*/\1 \2 \3/p' <<<"$(dump)" | tail -1; }
switch_is_on() { [ "$(only_odoh)" = on ]; }
switch_is_paused() { [[ "$(only_odoh)" == paused* ]]; }

# Asks a new name that every way answers, and sets ASKED to it, GOT to its address and WENT to the way after it. Android may
# change the network beneath between the name and the reading of its way, which the network part then forgets, as it should,
# and says "none" (CI run 51828983498): such a name is asked again under another, three times in all at most, each time with a
# note. A name that got no address has no way to lose: that is told from its address alone.
ask_name() {
    local i
    for i in 1 2 3; do
        ASKED="name-$RANDOM$RANDOM.dnslab.test"
        GOT=$(lookup "$ASKED")
        WENT=$(way)
        [ "$WENT" = none ] && [ "$GOT" != failed ] || return 0
        echo "  note: $ASKED was answered ($GOT), and the network beneath changed before its way was read; asked again ($i)" >&2
    done
}
name_by_odoh() {
    ask_name
    [ "$GOT" != failed ] && [[ "$WENT" == odoh* ]]
}

# The device's clock, in whole seconds.
device_now() {
    local now
    now=$(log_mark) || return 1
    echo "${now%.*}"
}

# ---- Private DNS set to a provider ----
# Android itself says in its log when it looked the provider's name up, on each of its networks ("NetworkMonitor/102: Strict mode hostname
# resolved: ..." or "... resolution failed: ..."). Kept in a file of its own from before the VPN on, since a lookup here clears the log.
ASKS=""
ASKS_PID=""
asks_begin() {
    ASKS="$WORK/provider-asks.txt"
    adb logcat -v epoch -T 1 -e 'Strict mode hostname' </dev/null >"$ASKS" 2>/dev/null &
    ASKS_PID=$!
    CHECK_KEEPS+=("$ASKS")
}
asks_end() {
    [ -z "$ASKS_PID" ] || kill "$ASKS_PID" 2>/dev/null || true
    ASKS_PID=""
}
# When Android asked on its network $1, as "SECONDS resolved" or "SECONDS failed", a line each.
asks_on() {
    sed -n "s/^ *\([0-9]*\)\.[0-9]* .*NetworkMonitor\/$1 *: Strict mode hostname \(resolution \)\{0,1\}\(resolved\|failed\): .*/\1 \3/p" "$ASKS"
}
# The same after the time $2, as "3 s failed, 7 s failed"; nothing where Android's log has none.
asks_after() { asks_on "$1" | awk -v from="$2" '$1 >= from { printf "%s%d s %s", (n++ ? ", " : ""), $1 - from, $2 }'; }
# The id of the VPN's network, by Android's list.
vpn_network() { networks | tr ';' '\n' | awk '$2 ~ /^VPN/ && $3 == "CONNECTED" { print $1 }' | tail -1; }
reads_provider() { grep -q "private-dns strict $1\$" <<<"$(dump)"; }
# Whether the VPN is on a network of Android's other than $1, up.
on_another_network() {
    local now
    now=$(vpn_network)
    [ -n "$now" ] && [ "$now" != "$1" ]
}
tunnel_gone() { vpn_is_down "$PKG"; }
tunnel_up() { vpn_is_up "$PKG"; }
# Looks up a new name that the provider answers, and is true where the app got its address.
name_by_provider() {
    local n=$RANDOM$RANDOM
    ASKED="name-$n.dnslab.test"
    GOT=$(lookup "$ASKED")
    [ "$GOT" = "10.53.0.$((10#$n % 256))" ]
}
no_name() {
    name_by_provider || true
    [ "$GOT" = failed ]
}
# Android's default network the same over three looks, two seconds apart: Private DNS set to a provider that no network's own resolver
# knows takes the validation of all of them, and Android may then prefer another, which would end the pause below.
beneath_settled() {
    local last="" now same=0
    for _ in $(seq 1 20); do
        now=$(default_network)
        if [ -n "$now" ] && [ "$now" != none ] && [ "$now" = "$last" ]; then same=$((same + 1)); else same=0; fi
        [ "$same" -lt 2 ] || return 0
        last=$now
        sleep 2
    done
    return 1
}

# How often the engine has asked a relay of its own accord since it started.
asked_itself() { sed -n 's/^ *dns-asked-itself \([0-9][0-9]*\)$/\1/p' <<<"$(dump)"; }
asked_more_than() {
    local now
    now=$(asked_itself)
    [ -n "$now" ] && [ "$now" -gt "$1" ]
}
screen_is_off() { grep -qE 'mWakefulness=(Asleep|Dozing)' <<<"$(adb shell dumpsys power </dev/null 2>/dev/null)"; }
# Whether Android by itself looks the provider's name up on its network $1 no sooner than $2 s from now: twice as long after its last
# time as that was after the one before.
android_waits() {
    local now
    now=$(device_now) || return 2
    asks_on "$1" | awk -v until=$((now + $2)) '{ gap = $1 - last; last = $1 } END { exit !(NR > 1 && last + 2 * gap >= until) }'
}

# The same where Android's log does not say when it asks (Android 15's: CI run 52122610837), by its rule: it asks as the network comes and
# then after a wait that begins at a second and doubles with each failure, so 127, 255 and 511 s after the network came, and later by what
# its tries took. True where the time from now on for $1 s lies between two of them, with half a minute left for the tries before.
NETWORK_CAME=""
android_waits_by_rule() {
    local now age
    now=$(device_now) || return 2
    age=$((now - NETWORK_CAME))
    { [ "$age" -ge 155 ] && [ $((age + $1)) -le 255 ]; } || { [ "$age" -ge 300 ] && [ $((age + $1)) -le 511 ]; }
}

# The relays answer again on the same network, and nobody but Android would ask: by then its own wait is two minutes and more. The
# engine asks a relay itself, once a minute at the most while the screen is on, and at the answer has Android look: names are back
# within 75 s. First with the screen off, where nothing is asked for longer than a minute; and as it comes on again, one at once. Names
# are out as this begins, the relay reset.
asks_a_relay_itself() {
    local began first before freed vpn asked spent most=75 deadline android
    vpn=$(vpn_network)
    switch_is_on && [[ "$(way)" == failing* ]] || fail "asking a relay itself: names are not out as this begins: the way is '$(way)', the switch $(only_odoh)"
    began=$(device_now) || fail "the device's clock could not be read"
    first=$(asked_itself)
    [ -n "$first" ] || fail "asking a relay itself: the network part's dump does not say how often it did"
    adb shell input keyevent KEYCODE_SLEEP </dev/null
    within 10 screen_is_off || fail "asking a relay itself: the screen did not go off"
    before=$(asked_itself)
    sleep 75
    screen_is_off || fail "asking a relay itself: the screen did not stay off"
    [ "$(asked_itself)" = "$before" ] || fail "the screen off for 75 s, names out: the engine asked a relay itself ($before times before it, now $(asked_itself))"
    adb shell input keyevent KEYCODE_WAKEUP </dev/null
    adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
    within 10 asked_more_than "$before" || fail "the screen on again, names out for more than a minute: the engine did not ask a relay itself within 10 s ($(asked_itself))"
    if [ -n "$(asks_on "$vpn")" ]; then
        within 260 android_waits "$vpn" $((most + 15)) ||
            fail "asking a relay itself: Android's own wait did not grow past $((most + 15)) s, so that nothing could be told from it: it asked, from here on: $(asks_after "$vpn" "$began")"
    else
        within 260 android_waits_by_rule $((most + 15)) ||
            fail "asking a relay itself: Android's log does not say when it asks, and its rule left no $((most + 15)) s without it, $(($(device_now) - NETWORK_CAME)) s after the VPN's network came"
    fi
    before=$(asked_itself)
    freed=$(device_now) || fail "the device's clock could not be read"
    "$LAB" censor relay pass >/dev/null
    deadline=$((SECONDS + most))
    until name_by_provider; do
        [ "$SECONDS" -lt "$deadline" ] ||
            fail "the relay answers again and nobody asks it: names did not come back within $most s: $ASKED got '$GOT'; the way '$(way)'; the engine asked a relay itself $before times before, now $(asked_itself); Android asked since: $(asks_after "$vpn" "$freed")"
    done
    spent=$(($(device_now) - freed))
    asked=$(asked_itself)
    android="Android asked since: $(asks_after "$vpn" "$freed")"
    [ -n "$(asks_on "$vpn")" ] || android="Android's log does not say when it asks; the relay answered $((freed - NETWORK_CAME)) s after the VPN's network came"
    [ "$asked" -gt "$before" ] || fail "names came back within $spent s, and not by the engine: it asked no relay itself ($asked); $android"
    [ $((asked - first)) -le $((($(device_now) - began) / 60 + 1)) ] || fail "the engine asked a relay itself $((asked - first)) times in $(($(device_now) - began)) s, more than once a minute"
    within 10 notice_gone "$NOTICE_NO_ANSWER" || fail "names are back, and the notification that they have no answer stayed, or Android's list was not read"
    ok "under a provider, the relay answers again and nobody asks it: the engine asked it itself, and apps have names within $spent s ($android); none while the screen was off, and $((asked - first)) in $(($(device_now) - began)) s in all"
}

# Android looks the provider's name up through the tunnel once the VPN is up, so by the pairs alone with the switch on. With the relay
# blocked there no app has a name: the section says so in the provider's words, the notification comes, and the button gives names back.
# Android by itself asks for the provider's name again only when its own wait is over, which begins at a second and doubles with each
# failure (NetworkMonitor's EvaluatingPrivateDnsState, up to ten minutes), so that from the tap it took about as long again as names had
# been away (10 to 31 s in CI). Since 2026-12-26 Datapavan tells it at the tap to look at once: 2 to 3 s after it on Android 10, 12, 14
# and 15 (CI run 51979512863), and held to 15 here, less than names had been away. Then the pause's end: Android keeps an address that it has, and apps have names by it
# until Android asks for the provider's name anew. It does on each new network of the VPN's, which another list of the apps left out
# brings (ADR 0044), the engine going on with what it holds; from then on no app has a name again.
only_odoh_under_a_provider() {
    local provider=$1 app=$2 began vpn tapped away most deadline back asked others
    within 10 reads_provider "$provider" || fail "under a provider: Private DNS is not set to it: $(dump | grep private-dns)"
    sdk_below 33 || adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS </dev/null
    dump dns-only-odoh on >/dev/null
    within 10 switch_is_on || fail "under a provider: \"Only Oblivious DoH\" did not come on: $(only_odoh)"
    grep -q 'dns-notify on' <<<"$(dump)" || fail "under a provider: the switch did not turn \"Notify me\" on"
    "$LAB" censor relay reset >/dev/null
    adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez stop true </dev/null >/dev/null
    within 30 tunnel_gone || fail "under a provider: the tunnel did not go down: $VPN_READ"
    asks_begin
    beneath_settled || echo "  note: Android's default network did not settle under Private DNS set to $provider ($(networks))" >&2
    began=$(device_now) || fail "the device's clock could not be read"
    start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
    within 25 tunnel_up || fail "under a provider: the tunnel did not come up: $VPN_READ"
    within 30 reads_provider "$provider" || fail "under a provider: the network part does not read Private DNS: $(dump | grep private-dns)"
    vpn=$(vpn_network)

    within 60 names_line "$SAYS_PROVIDER" ||
        fail "under a provider, the relay blocked: the screen does not say that names have no answer, the way being '$(way)': $(told)"
    said_line "$TAP_PAUSE" || fail "under a provider, the relay blocked: the line is there and its button is not: $(told)"
    within 25 notice_shown "$NOTICE_NO_ANSWER" || fail "under a provider, the relay blocked: the notification that names have no answer is not shown"
    no_name || fail "under a provider, the relay blocked: $ASKED got '$GOT', so the screen said what is not so"
    others=$(by_others)
    [ "$others" = "0 0 0" ] || fail "under a provider, the relay blocked: another way answered a name (DoH DoT network: '$others')"
    ok "under Private DNS set to a provider, the relay blocked as the VPN came up: no app has a name, the screen says so in the provider's words, and the notification shows"

    tap_text "$TAP_PAUSE" || fail "under a provider: the button could not be tapped"
    tapped=$(device_now) || fail "the device's clock could not be read"
    within 10 switch_is_paused || fail "under a provider: the button did not pause it: $(only_odoh)"
    away=$((tapped - began))
    most=15
    [ "$away" -gt "$most" ] || echo "  note: names were away for $away s only, so Android's own wait could have ended within the $most s" >&2
    deadline=$((SECONDS + most))
    until name_by_provider; do
        [ "$SECONDS" -lt "$deadline" ] ||
            fail "under a provider, paused: names did not come back within $most s, having been away for $away s: $ASKED got '$GOT'; the switch $(only_odoh), the way '$(way)'; Android asked for the provider's name, from the VPN on: $(asks_after "$vpn" "$began" || true)"
    done
    back=$(($(device_now) - tapped))
    asked=$(asks_after "$vpn" "$began" || true)
    if [ -n "$asked" ]; then
        echo "  measured: names were away for $away s when the button was tapped, and back within $back s of the tap; Android asked for the provider's name, from the VPN on: $asked"
    else
        echo "NOT RUN: when Android asks for the provider's name again: its log holds no line of it (names were back within $back s of the tap, having been away for $away s)"
    fi
    [ "$(by_others | awk '{ print $3 }')" = 0 ] || fail "under a provider, paused: a name went to the network's resolver in plain ($(by_others))"
    within 10 notice_shown "$NOTICE_PAUSED" || fail "under a provider, paused: the notification of the pause is not shown"
    within 10 notice_gone "$NOTICE_NO_ANSWER" || fail "under a provider, paused: the notification that names have no answer stayed, or Android's list was not read"
    within 30 names_line "$SAYS_PAUSED" || fail "under a provider, paused: the screen does not say until when: $(told)"
    ok "under a provider, paused with the screen's button: apps have names again by the provider, the screen says until when, and the notification changed with it"

    tap_text "$TAP_END" || fail "under a provider: the pause's end could not be tapped"
    within 10 switch_is_on || fail "under a provider: the pause did not end at the tap: $(only_odoh)"
    within 10 notice_gone "$NOTICE_PAUSED" || fail "under a provider: the notification of the pause stayed after its end, or Android's list was not read"
    if name_by_provider; then
        echo "  measured: right after the pause's end apps still have names, by the provider's address that Android keeps"
    else
        echo "  measured: right after the pause's end apps have no names ($ASKED: $GOT)"
    fi
    vpn=$(vpn_network)
    [ -n "$vpn" ] || fail "under a provider, the pause ended: Android's list has no VPN ($(networks))"
    dump left-out-set "$app" on >/dev/null
    within 40 on_another_network "$vpn" || fail "under a provider, the pause ended: with $app left out, the VPN is on the network it was on ($(networks))"
    NETWORK_CAME=$(device_now) || fail "the device's clock could not be read"
    within 60 no_name || fail "under a provider, the pause ended and Android asking anew: $ASKED got '$GOT'"
    within 60 names_line "$SAYS_PROVIDER" || fail "under a provider, the pause ended: the screen does not say again that names have no answer: $(told)"
    within 25 notice_shown "$NOTICE_NO_ANSWER" || fail "under a provider, the pause ended: the notification that names have no answer did not come back"
    ok "under a provider, the pause ended: once Android asks for the provider's name again no app has a name, and the screen and the notification say so"
    if { ! sdk_below 31 && sdk_below 33; } || { ! sdk_below 35 && sdk_below 36; }; then asks_a_relay_itself; fi
    asks_end
}

# ---- Private DNS set to a provider before the network came ----
# Android may write a new network's properties before it has the provider for it, and where the provider's name gets no answer it never writes
# them again: no network names the provider then, neither the one beneath the VPN nor the VPN's own (Android 16; the review of 2027-01-02, major 1).
# Datapavan reads it from Android's setting. So here the provider is set, and no network knows its name, nor has the relay an answer; Wi-Fi
# is made anew, mobile data off meanwhile, so that nothing older is beneath; then the VPN comes up. Which networks name the provider
# is said, since where one does, 0.3.0 would have read it too. Then the setting goes off: a network that never named the provider has nothing to
# tell of it, and only the setting's own change does. Some three minutes at the most; Private DNS is off as it ends.
DATA_OFF=""
data_on() {
    adb shell svc data enable </dev/null >/dev/null 2>&1 || true
    DATA_OFF=""
}
# The id of Wi-Fi's network, by Android's list; nothing where it has none.
wifi_network() { networks | tr ';' '\n' | awk '$2 ~ /^WIFI/ && $3 == "CONNECTED" { print $1 }' | tail -1; }
wifi_is_gone() { [ -z "$(wifi_network)" ]; }
# Whether Wi-Fi is up on another network than $1, with its routes, and Android's default.
wifi_is_new() {
    local now
    now=$(wifi_network)
    [ -n "$now" ] && [ "$now" != "$1" ] && wifi_routed && [ "$(default_network)" = "$now" ]
}
wifi_anew() {
    adb shell svc wifi disable </dev/null
    within 20 wifi_is_gone || { adb shell svc wifi enable </dev/null; return 1; }
    adb shell svc wifi enable </dev/null
    within 15 wifi_is_new "$1" && return 0
    # Android does not join by itself a network it found without internet a moment ago.
    sdk_below 30 || adb shell cmd wifi connect-network AndroidWifi open </dev/null >/dev/null 2>&1 || true
    within 30 wifi_is_new "$1"
}
# What the network part read Private DNS from: "setting WORD networks WHICH".
read_from() { sed -n 's/^ *private-dns-from //p' <<<"$(dump)"; }
reads_plain() { grep -q 'private-dns plain$' <<<"$(dump)"; }
provider_before_the_network() {
    local provider=$1 before from
    within 10 reads_provider "$provider" || fail "a provider before the network: Private DNS is not set to it: $(dump | grep private-dns)"
    dump dns-only-odoh on >/dev/null
    # Whether this Android lets the setting be read at all, also where the step below cannot run, as on Android 10.
    [[ "$(read_from)" == "setting provider "* ]] || fail "a provider before the network: Android's setting was not read: '$(read_from)'"
    within 10 switch_is_on || fail "a provider before the network: \"Only Oblivious DoH\" did not come on: $(only_odoh)"
    "$LAB" censor relay reset >/dev/null
    adb shell am start -n "$PKG/$NETWORK_SCREEN" --ez stop true </dev/null >/dev/null
    within 30 tunnel_gone || fail "a provider before the network: the tunnel did not go down: $VPN_READ"
    before=$(wifi_network)
    DATA_OFF=1
    adb shell svc data disable </dev/null
    if [ -z "$before" ] || ! wifi_anew "$before"; then
        echo "NOT RUN: a provider set before the network came: the emulator's Wi-Fi did not come up anew as Android's default network, with its routes (network ${before:-none} before, now $(networks))"
        data_on
        return 0
    fi
    start_w -n "$PKG/$NETWORK_SCREEN" --ez start true >/dev/null
    within 25 tunnel_up || fail "a provider before the network: the tunnel did not come up: $VPN_READ"
    within 20 reads_provider "$provider" ||
        fail "the provider set, then the network made anew, then the VPN: the network part does not read the provider: $(dump | grep private-dns | paste -sd ';' -)"
    from=$(read_from)
    [[ "$from" == "setting provider networks "* ]] || fail "a provider before the network: it was not read from Android's setting: '$from'"
    # What Android makes of a network where the provider does not answer: the page "This app does not work" says that Android could not confirm it (ADR 0073), and not why.
    echo "  measure: with a provider that does not answer, Android confirms the network beneath (1) or not (0): $(sed -n 's/^ *dns-validated //p' <<<"$(dump)" | grep . || echo "not said")"
    # Where a network names the provider as well, this shows that the setting is read, and not that it was needed.
    case ${from##* } in
        -) ok "the provider set, then the network made anew, then the VPN: no network names the provider, and the network part reads it from Android's setting" ;;
        *) ok "the setting is read, but the networks named the provider too (${from##* }): the provider set, then the network made anew, then the VPN" ;;
    esac

    adb shell settings put global private_dns_mode off </dev/null
    within 20 reads_plain || fail "the setting off again, which no network tells that never named the provider: the network part still reads: $(dump | grep private-dns | paste -sd ';' -)"
    ok "the setting off again: the network part reads it (from: $(read_from))"
    data_on
}

# ---- Airplane mode ----
RADIOS_OFF=""
# Airplane mode; on Android 10, where adb cannot set it, Wi-Fi and mobile data off, which leaves the phone without a network as well.
radios_off() {
    RADIOS_OFF=1
    if sdk_below 30; then
        adb shell "svc wifi disable; svc data disable" </dev/null
    else
        adb shell cmd connectivity airplane-mode enable </dev/null
    fi
}
radios_on() {
    if sdk_below 30; then
        adb shell "svc wifi enable; svc data enable" </dev/null
    else
        adb shell cmd connectivity airplane-mode disable </dev/null
    fi
    RADIOS_OFF=""
}
# True where Android's list was read, with the VPN in it, and holds neither Wi-Fi nor mobile data.
nothing_beneath() {
    local now
    now=$(networks)
    [[ "$now" == *VPN* ]] && ! up WIFI "$now" && ! up MOBILE "$now"
}
apps_have_no_name() {
    ask_name
    [ "$GOT" = failed ] && [[ "$WENT" == failing* ]]
}
# An app looks up names of three domains in turn, as apps do in airplane mode: true once the engine has said for twelve seconds that
# none has an answer, which with a network brings the line at once and the notification after ten.
FAILED_NAMES=0
names_fail_a_while() {
    local domains=(dnslab.test example.com example.org) now
    ASKED="name-$RANDOM$RANDOM.${domains[$((FAILED_NAMES % 3))]}"
    FAILED_NAMES=$((FAILED_NAMES + 1))
    GOT=$(lookup "$ASKED")
    [ "$GOT" = failed ] || fail "without a network, $ASKED got '$GOT'"
    now=$(way)
    [[ "$now" =~ ^failing\ ([0-9]+)$ ]] && [ "${BASH_REMATCH[1]}" -ge 12 ]
}
odoh_on_the_screen() { name_by_odoh && names_line "$SAYS_ODOH"; }

# First with a network and the relay blocked, so that the line and the notification are seen here where they belong. Then without a
# network: both go with it, and while apps look up names in vain the section says nothing of them and no notification comes. Then
# with a network again and the relay open: names go by a pair, and nothing is left standing.
only_odoh_without_a_network() {
    local id
    sdk_below 33 || adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS </dev/null
    dump dns-only-odoh on >/dev/null
    within 10 switch_is_on || fail "before airplane mode: \"Only Oblivious DoH\" did not come on: $(only_odoh)"
    within 40 name_by_odoh || fail "before airplane mode: $ASKED got '$GOT', by '$WENT', not by a pair"
    "$LAB" censor relay reset >/dev/null
    within 40 apps_have_no_name || fail "before airplane mode, the relay reset: $ASKED got '$GOT', the way being '$WENT'"
    start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
    within 40 names_line "$SAYS_APPS" || fail "before airplane mode, the relay reset: the screen does not say that names have no answer: $(told)"
    within 25 notice_shown "$NOTICE_NO_ANSWER" || fail "before airplane mode, the relay reset: the notification that names have no answer is not shown"

    radios_off
    within 40 nothing_beneath || fail "airplane mode: the phone still has a network, or its list was not read ($(networks))"
    within 15 notice_gone "$NOTICE_NO_ANSWER" || fail "airplane mode: the notification that names have no answer stayed, or Android's list was not read"
    within 90 names_fail_a_while || fail "airplane mode: apps' names fail and the engine does not say so for twelve seconds ('$(way)'): this step then asks nothing"
    names_quiet || fail "airplane mode: the names' section says that names have no answer, or was not read: $(told)"
    for id in "$NOTICE_NO_ANSWER" "$NOTICE_PAUSED" "$NOTICE_PLAIN"; do
        notice_gone "$id" || fail "airplane mode: the notification $id is shown while no network is beneath, or Android's list was not read"
    done
    nothing_beneath || fail "airplane mode: a network came back while the screen was read ($(networks))"
    ok "airplane mode: apps' names have no answer ($(way)), and neither the names' section nor a notification says so; what was said on the network before went with it"

    "$LAB" censor relay pass >/dev/null
    radios_on
    within 120 odoh_on_the_screen || fail "after airplane mode: $ASKED got '$GOT', by '$WENT', and the names' section says: $(told)"
    names_quiet || fail "after airplane mode: the names' section still says that names have no answer, or was not read: $(told)"
    for id in "$NOTICE_NO_ANSWER" "$NOTICE_PAUSED" "$NOTICE_PLAIN"; do
        within 10 notice_gone "$id" || fail "after airplane mode: the notification $id is left standing, or Android's list was not read"
    done
    ok "after airplane mode: names go by $WENT, the screen says so, and no notification is left"
    dump dns-only-odoh off >/dev/null
}

# ---- Android 10, the tool left out of the VPN ----
# How many questions Android has taken, as the bounds count them.
questions_taken() { dump | sed -n -e 's/^ *owner-questions since-start \([0-9][0-9]*\) here .*/\1/p' -e 's/^ *owner-questions since-start - here \([0-9]*\)$/\1/p'; }
flood_over() { grep -q '^ *owner-flood .* done true' <<<"$(dump)"; }
tool_is_out() { stage_is tool-out true; }
tool_is_in() { stage_is tool-out false; }
row_says() { read_between "$ROW_FROM" "$ROW_TO" && said_line "$1"; }
# Whether the screen as it stands says of the switch's row that the tool is out, and no longer that the switch holds for its names.
row_says_out() {
    dump_screen || return 2
    SAID=$(screen_texts) || return 2
    said_line "$ROW_TOOL_OUT" || said_line "$ROW_HOLDS" || read_between "$ROW_FROM" "$ROW_TO" || return 2
    said_line "$ROW_TOOL_OUT" && ! said_line "$ROW_HOLDS"
}

# With an app sent through the tool and the switch on, the row says that it holds for the tool's names. The bounds are then lowered so
# that the count stands between the tool's leaving and the stop: the last eighth of the first stage, which is made wide enough by
# four thousand questions put to Android first (each costs an Android 10 one of its system process' 32,768 descriptors). The
# tunnel is set up without the tool at a quiet moment, which spares every app for ten minutes, one second here. The screen stays open,
# and from that set-up on its row says that the tool is out.
only_odoh_with_the_tool_out() {
    local count stop
    # What is said of Android 10 above the names' section takes its later length now, so that the row keeps its place on the screen.
    dump owner-bounds 1 1000000 2000000 0 >/dev/null
    dump dns-only-odoh on quiet-spare 1000 >/dev/null
    within 10 switch_is_on || fail "the tool out: \"Only Oblivious DoH\" did not come on: $(only_odoh)"
    # The screen reads the chain as it comes to the front.
    adb shell input keyevent KEYCODE_HOME </dev/null
    sleep 2
    start_w -n "$PKG/$NETWORK_SCREEN" >/dev/null
    within 60 row_says "$ROW_HOLDS" || fail "the tool in the VPN: the switch's row does not say that it holds for the tool's names: $(told)"
    scroll_to "$ROW_HOLDS" || fail "the tool in the VPN: the switch's row went from the screen"
    dump owner-flood tcp 4000 500 >/dev/null
    within 60 flood_over || fail "the questions put to Android first did not end: $(dump | grep owner-flood)"
    tool_is_in || fail "the tool is out of the VPN before its time: $(dump | grep owner-stage)"
    count=$(questions_taken)
    [[ "$count" =~ ^[0-9]+$ ]] && [ "$count" -ge 4000 ] || fail "the questions that Android took are not counted: $(dump | grep owner-questions)"
    stop=$((count + count / 8))
    dump owner-bounds 1 "$stop" 1000000 0 >/dev/null
    within 90 tool_is_out || fail "the tunnel was not set up without the tool at $count questions, the stop being $stop: $(dump | grep -E 'owner-(stage|questions)|quiet-moment')"
    within 10 row_says_out || fail "the tool is out of the VPN, and the switch's row does not say so ($(dump | grep owner-stage)): $(told)"
    stage_is stage needed || fail "the questions had stopped by the time the row was read, which says something else then: $(dump | grep -E 'owner-(stage|questions)')"
    ok "from the set-up without the tool on, and before the stop ($(questions_taken) questions of $stop), the switch's row says that the tool is out and that the switch does not hold for its names"
    dump owner-bounds off >/dev/null
    within 60 tool_is_in || fail "the tool stayed out of the VPN with the bounds as they were: $(dump | grep owner-stage)"
    dump dns-only-odoh off quiet-spare 600000 >/dev/null
}
