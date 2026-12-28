# SPDX-License-Identifier: Apache-2.0
# The one phone of this study, its three apps and the files they come from: what run.sh and install.sh share. Sourced by them, never run by itself, with SET,
# the study's set, and TOP, the folder that holds phone-lib.sh, set before.
MODEL=SM-A405FN TEST=""
RECORDER_A=org.visadahyu.lab.recorder.a RECORDER_B=org.visadahyu.lab.recorder.b ADVANCED=org.visadahyu.datapavan.advanced.lab
# In the order they are stopped and removed in: what sends before what carries it.
LAB_APPS=("$RECORDER_A" "$RECORDER_B" "$ADVANCED")
. "$TOP/phone-lib.sh"

file_of() { case $1 in "$RECORDER_A") echo recorder-a.apk ;; "$RECORDER_B") echo recorder-b.apk ;; *) echo advanced.apk ;; esac; }
name_of() { case $1 in "$RECORDER_A") echo "the recorder A" ;; "$RECORDER_B") echo "the recorder B" ;; *) echo "Advanced's lab build" ;; esac; }
frozen_sum() { sed -n "s/^\([0-9a-f]\{64\}\)  $(file_of "$1")$/\1/p" "$SET/frozen/SUMS"; }
# The SHA-256 of the app $1 as the phone holds it, or nothing. The folder it is in has a name of Android's making, which is not said.
there_sum() {
    local path
    path=$(a shell pm path "$1" | tr -d '\r' | sed -n 's|^package:\(/data/app/[A-Za-z0-9/._~=-]*/base\.apk\)$|\1|p') || return 1
    [ -n "$path" ] || return 1
    path=$(a shell sha256sum "${path%%$'\n'*}" | tr -d '\r' | sed -nE 's/^([0-9a-f]{64}) .*/\1/p') || return 1
    echo "${path%%$'\n'*}"
}
# A line on each of the three, whether it is there and is the set's own; false where one is not.
sums_there() {
    local app sum all=0
    for app in "${LAB_APPS[@]}"; do
        sum=$(there_sum "$app") || sum=""
        if [ -z "$sum" ]; then echo "$(name_of "$app"): not there"; all=1
        elif [ "$sum" = "$(frozen_sum "$app")" ]; then echo "$(name_of "$app"): ${sum:0:16}, the set's own"
        else echo "$(name_of "$app"): ${sum:0:16}, ANOTHER than the set's"; all=1; fi
    done
    return "$all"
}
