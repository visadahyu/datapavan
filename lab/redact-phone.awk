# Keeps, of the reference observer's flows read from a phone (lab/run-phone.sh; ADR 0048's amendment of 2026-12-21), only
# what is the lab's, more strictly than lab/redact-flows.awk does for an emulator, since a phone's other traffic is
# somebody's own. It runs on the stream: nothing of the dump is written before it.
#
#   awk -v lab="10310 10311 10312" -f lab/redact-phone.awk <FLOWS >REDACTED      (the UIDs of the lab's apps)
#
# - A flow is kept only between the observer's own tunnel addresses, or loopback, and one of the lab's exact addresses:
#   the lab's server, the observer's DNS address, loopback. No range is allowed: 10/8 is also a home's network.
# - Its UID is kept when it is one of the lab's apps', none ("-"), "error", or one of Android's own fixed ones (below
#   10000). An app's own UID (10000 and above) becomes "app", and only where the flow asks for one of the lab's own names;
#   any other flow of it is counted.
# - Its time (first=) is kept for the lab's own flows and those with no owner; else "first=-".
# - Its name is kept only under .gaps.example, which the probe alone asks for.
# - Every other flow, whoever's, is counted, and the count is the last line, "others <n>": no port, no UID, no time.

function host_of(address) {
    if (substr(address, 1, 1) == "[") return substr(address, 1, index(address, "]"))
    sub(/:[0-9]+$/, "", address)
    return address
}

function source(host) {
    return host == "10.222.0.1" || host == "[fd00:2:fd00:2:fd00:2:fd00:1]" || host == "127.0.0.1" || host == "[::1]"
}

function destination(host) {
    return host == "10.0.2.2" || host == "10.222.0.53" || host == "127.0.0.1" || host == "[::1]"
}

BEGIN {
    n = split(lab, list, " ")
    for (i = 1; i <= n; i++) if (list[i] ~ /^[0-9]+$/) own[list[i]] = 1
    others = 0
}

NF == 0 { next }

NF != 11 || ($1 != "tcp" && $1 != "udp") || $5 != "seen" || $6 !~ /^first=[0-9]+$/ || $7 !~ /^ask_us=[0-9]+$/ || $8 !~ /^packets=[0-9]+$/ ||
        !source(host_of($2)) || !destination(host_of($3)) {
    others++
    next
}

{
    named = $10 ~ /^[a-z0-9-]+(\.[a-z0-9-]+)*\.gaps\.example$/
    name = named ? $10 : "-"
    uid = $4
    first = $6
    if (uid in own || uid == "-") {
        # The lab's own, or nobody's.
    } else if (uid == "error" || (uid ~ /^[0-9]+$/ && uid + 0 < 10000)) {
        first = "first=-"
    } else if (named) {
        uid = "app"
        first = "first=-"
    } else {
        others++
        next
    }
    print $1, $2, $3, uid, "seen", first, $7, $8, "-", name, "-"
}

END { print "others", others }
