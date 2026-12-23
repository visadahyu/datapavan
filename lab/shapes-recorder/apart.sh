#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Refuses the recorder's compiled classes in the folder $1 where what records and what sends are not apart: every class that the class of the
# microphone names must be on the short list below, and no other class may name what Android has for recording.
set -euo pipefail
cd "$1"
MAY='android/media/(AudioRecord|AudioRecordingConfiguration|AudioFormat|MediaRecorder(\$AudioSource)?)|android/os/SystemClock'
MAY+='|org/visadahyu/lab/shapesapp/ShapesLabBeside|org/visadahyu/lab/shapesmic/[A-Za-z$0-9]+|java/util/Arrays'
MAY+='|java/lang/(Object|String|StringBuilder|Thread|Runnable|Math|Class|RuntimeException|InterruptedException|Throwable|Integer|Long)|java/lang/invoke/[A-Za-z$]+|B'
# The classes that a class file's constants refer to; and forName, by which one could be had without being named.
named() { javap -v -p "$1" | sed -nE 's|^ *#[0-9]+ = Class +#[0-9]+ +// +"?\[*L?([^";]+);?"?$|\1|p; s|^ *#[0-9]+ = Utf8 +(forName)$|\1|p' | sort -u; }
status=0 mic=0
while read -r class; do
    case $class in
        ./org/visadahyu/lab/shapesmic/*)
            mic=$((mic + 1))
            other=$(named "$class" | grep -vxE "$MAY" || true)
            [ -z "$other" ] || { echo "$class, which records, names: $(paste -sd' ' <<<"$other")" >&2; status=1; }
            ;;
        *)
            other=$(named "$class" | grep -E '^android/media/|^android/speech/' || true)
            [ -z "$other" ] || { echo "$class, which does not record, names: $(paste -sd' ' <<<"$other")" >&2; status=1; }
            ;;
    esac
done < <(find . -name '*.class' | sort)
[ "$mic" -gt 0 ] || { echo "no class that records in $1" >&2; status=1; }
exit "$status"
