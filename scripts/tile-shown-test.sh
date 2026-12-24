#!/usr/bin/env bash
# The test of verify-onboarding.sh's panel_shows_tile, which opens Android's panel until SystemUI shows the "Datapavan"
# tile as its service drew it: no device, the panel's looks stubbed. On CI run 51376831548 the first look after a boot
# found no tile, and the click went out while SystemUI showed the tile "Unavailable".
#
#   scripts/tile-shown-test.sh [path/to/verify-onboarding.sh]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
own=$(sed -n '/^panel_shows_tile() {$/,/^}$/p' "${1:-$ROOT/scripts/verify-onboarding.sh}")
[ -n "$own" ] || { echo "tile-shown-test.sh: no panel_shows_tile to test" >&2; exit 1; }
eval "$own"

looks=0
openings=0
answers=()
panel() { openings=$((openings + 1)); }
sleep() { :; }
adb() { :; }
# What tile_in_panel says at each look, in order: 0 its state, 1 "Unavailable", 2 no such node; the last one from then on.
tile_in_panel() {
    local at=$looks
    [ "$at" -lt "${#answers[@]}" ] || at=$((${#answers[@]} - 1))
    looks=$((looks + 1))
    return "${answers[$at]}"
}

failed=0
# $1 the case, $2 the status wanted, $3 the looks, $4 the openings, then the answers.
try() {
    local name=$1 want="$2 $3 $4" status=0
    shift 4
    answers=("$@") looks=0 openings=0
    panel_shows_tile 2>/dev/null || status=$?
    [ "$status $looks $openings" = "$want" ] && return
    echo "tile-shown-test.sh: $name: status, looks and openings $status $looks $openings (wanted $want)" >&2
    failed=1
}
try "the tile shown at once" 0 1 1 0
try "the panel not drawn at the first look, then the tile Unavailable for a moment" 0 5 1 2 1 1 1 0
try "Unavailable for a whole opening, shown at the next" 0 12 2 1 1 1 1 1 1 1 1 1 1 2 0
try "Unavailable at each opening" 1 30 3 1
try "never found: another page, or another name" 0 10 1 2
try "Unavailable once among looks that found nothing, shown at the next opening" 0 11 2 2 2 2 1 2 2 2 2 2 2 0
[ "$failed" = 0 ] || { echo "tile-shown-test.sh: FAILED" >&2; exit 1; }
echo "tile-shown-test.sh: passed"
