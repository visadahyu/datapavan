#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Shows that each rule of the study on the phone is held by a test: takes the rules of without.tsv out of a copy, one at a time, and asks the test named beside each, which must fail.
#
#   lab/shapes/phone/test-without.sh [WORDS]      all, or those whose line has these words; JOBS (3) side by side
#
# The same copy with nothing taken out is asked first, and must pass: a rule is not held by a copy that cannot run.
#
# In a line of without.tsv four blanks or more after a word stand for a line's end and the next one's indent. What the test said is printed, so that a person can see that it failed for the
# rule and not for something else.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export ROOT="$(cd "$HERE/../../.." && pwd)"
one() {
    local line=$1 T said status=0 rule test
    T=$(mktemp -d)
    trap 'rm -rf "${T:?}"' RETURN
    mkdir -p "$T/lab" "$T/scripts/real-apps"
    cp -r "$ROOT/lab/shapes" "$ROOT/lab/sensor-log" "$ROOT/lab/phone-lib.sh" "$ROOT/lab/phone-checks.py" "$T/lab/"
    cp "$ROOT/scripts/check-lab-privacy.py" "$T/scripts/"; cp "$ROOT/scripts/real-apps/device.py" "$T/scripts/real-apps/"
    git -C "$T" init -q && git -C "$T" add -A && git -C "$T" -c user.name=lab -c user.email=lab@example.invalid -c commit.gpgsign=false commit -qm "a copy"
    test=$(python3 -I - "$T/lab/shapes/phone" "$line" <<'E'
import os
import re
import sys

rule, name, old, new, test = sys.argv[2].split("\t")
if not old:
    print(test)
    sys.exit()
path = os.path.join(sys.argv[1], name)
with open(path, encoding="utf-8") as f:
    text = f.read()
# A blank stretch of four or more after a word stands for a line's end and the next one's indent.
found = list(re.finditer(re.sub(r"(?<=\S)(?:\\ ){4,}", lambda _: r"\n +", re.escape(old)), text))
if len(found) != 1:
    sys.exit(f"{rule}: {len(found)} places in {name}")
new = re.sub(r"(?<=\S)( {4,})", r"\n\1", new)
with open(path, "w", encoding="utf-8") as f:
    f.write(text[: found[0].start()] + new + text[found[0].end() :])
print(test)
E
    ) || return 1
    rule=${line%%$'\t'*}
    case $test in
        *.py\ *) said=$(cd "$T/lab/shapes/phone" && python3 -I -B -m unittest discover -s . -p "${test% *}" -k "${test#* }" 2>&1) || status=$? ;;
        *) said=$("$T/lab/shapes/phone/test-run.sh" "$test" 2>&1) || status=$? ;;
    esac
    if [ "$rule" = nothing ]; then
        [ "$status" = 0 ] || { echo "$test does not pass on a copy with nothing taken out: $(tail -5 <<<"$said")"; return 1; }
        return
    fi
    if [ "$status" = 0 ]; then echo "NOT HELD: $rule: $test passes without it: $(tail -1 <<<"$said")"; return 1; fi
    echo "held: $rule: $test: $(grep -E '^FAILED: |^(AssertionError|[a-zA-Z.]*Error)' <<<"$said" | head -1 | cut -c1-170)"
}
export -f one
for test in "test_order.py test" "test_study_phone.py test" check whole; do one "$(printf 'nothing\t\t\t\t%s' "$test")"; done
status=0
grep -v '^#' "$HERE/without.tsv" | grep -F -- "${1:-}" | tr '\n' '\0' | xargs -0 -P "${JOBS:-3}" -I '{}' bash -euo pipefail -c 'one "$1"' sh '{}' || status=1
[ "$status" = 0 ] && echo "each of the rules is held: $(grep -v '^#' "$HERE/without.tsv" | grep -cF -- "${1:-}")"
exit "$status"
