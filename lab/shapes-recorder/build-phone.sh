#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Builds the recorder for the lab's one phone, as build.sh builds it for an emulator, into build/shapes-recorder-phone/, with a record beside it of what it was
# built from. It takes no word: the one model that this build runs on stands in phone/org/visadahyu/lab/shapesapp/ShapesRecorderPhoneActivity.java and nowhere
# else, and another is a change of that file.
set -euo pipefail
[ $# -eq 0 ] || { echo "usage: $0 (it takes no word: the phone is named in the source alone)" >&2; exit 2; }
PLACE=phone
. "$(dirname "${BASH_SOURCE[0]}")/build.sh"
commit=$(git -C "$ROOT" rev-parse HEAD 2>/dev/null) || commit=none
dirty=no
[ "$commit" != none ] && [ -z "$(git -C "$ROOT" status --porcelain -- lab/shapes-recorder lab/shapes-app)" ] || dirty=yes
{
    echo "commit $commit"
    echo "dirty $dirty"
    (cd "$OUT" && sha256sum recorder-a.apk recorder-b.apk | sed 's/^\([0-9a-f]*\)  \(.*\)/sha256 \2 \1/')
} >"$OUT/built-from"
