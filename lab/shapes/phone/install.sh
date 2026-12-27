#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Installs the three apps of the study on the lab's one phone, from a set's own copies. **It is the maintainer's to run, by hand, in a terminal of theirs,** with the phone in sight; no
# runner, test or program calls it, and it refuses to run where its words go anywhere but to a terminal.
#
#   lab/shapes/phone/install.sh SET
#
# A dialog that comes up on the phone meanwhile, Android's or Play Protect's, is the maintainer's to answer. It grants nothing and starts nothing: that is `run.sh prepare`'s. At its end it
# says which files the phone holds, by the first digits of their SHA-256, held against the set's. The phone's serial is never printed, nor what adb says of it.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
refuse() { echo "refused: $*" >&2; exit 2; }
[ $# -eq 1 ] || { echo "usage: $0 SET" >&2; exit 2; }
[ -t 0 ] && [ -t 1 ] || refuse "this is run by hand, in a terminal"
SET=$(realpath -- "$1") && [ -f "$SET/frozen/SUMS" ] || refuse "$1 is no set with its copies (order.py freeze)"
TOP=$SET/frozen
wrong=$(python3 -I -B "$HERE/order.py" whole "$SET") || refuse "$wrong"
ROOT=$SET TOOLS=$TOP RUNNER=install.sh
. "$HERE/apps.sh"

name_device
lock_phone || exit 2
trap 'rm -f "$STATE/holder"' EXIT
echo "the shapes lab's installs on the phone, process $$" >"$STATE/holder"
identify || exit 2
[ "$(prop ro.build.version.sdk)" = "$API" ] || refuse "not Android 11"
for app in "${LAB_APPS[@]}"; do
    there=$(there_sum "$app") || there=""
    if [ "$there" = "$(frozen_sum "$app")" ]; then
        echo "$(name_of "$app"): there already"
    elif [ -n "$there" ]; then
        echo "$(name_of "$app"): another build of it is there: lab/shapes/phone/run.sh restore SET takes it off" >&2
    else
        echo "$(name_of "$app"): installing; look at the phone"
        # Its words are "Success" or Android's own code, and nothing else that adb said.
        said=$(GAPS_ADB=$ADB GAPS_SERIAL=$SERIAL checks install "$SET/frozen/$(file_of "$app")" "$INSTALL_S") || true
        [ "$said" = Success ] || echo "$(name_of "$app"): not installed: ${said:-no answer}" >&2
    fi
done
echo "on the phone now:"
sums_there || { echo "not all three are there as the set has them" >&2; exit 1; }
echo "next: lab/shapes/phone/run.sh check SET, then prepare"
