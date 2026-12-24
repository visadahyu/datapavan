#!/usr/bin/env bash
# Tests of lab/gaps-tools/release.sh and check-dataset.py, on a throwaway clone of this repository under build/ (scripts/check.sh lab):
#
#   lab/gaps-tools/test-release.sh       after lab/gaps-tools/build.sh
#
# - two bundles of one commit are the same byte for byte, made under another umask, locale, time zone and name of the folder;
# - prepare fills every blank, and a second prepare of the same date changes nothing;
# - a signed tag's bundle is made, its SHA256SUMS hold, and it has no build; the key is made here, for this test alone;
# - refused: a tag without a signature, a tag whose commit was not prepared, a tag whose run file changed after its sums, a commit that
#   holds an APK by its name or by its first bytes, a folder that is not empty, a date that is none, a tag's date prepared again;
# - check-dataset.py finds each of these, planted one at a time: a rate, an interval, a boot's count, a word of the result, a
#   captures' digest, a line of README's table, and a folder of a computer in the ledger.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REAL="$(cd "$HERE/../.." && pwd)"
H="$REAL/build/gaps-release-test"
rm -rf "$H"
mkdir -p "$H/tmp"
export TMPDIR="$H/tmp"
trap 'rm -rf "$H"' EXIT
passed=0

fail() {
    echo "test-release.sh: $*" >&2
    exit 1
}
ok() { passed=$((passed + 1)); }
refused() { # WHY WORDS COMMAND...: the command fails, and says WORDS
    local why=$1 words=$2 out
    shift 2
    out=$("$@" 2>&1) && fail "not refused: $why"
    grep -qF -- "$words" <<<"$out" || fail "$why: refused with other words: $(tail -3 <<<"$out")"
    ok
}

# A clone that borrows this repository's objects, with the working tree's own files of the release, committed there.
R="$H/repo"
git clone -q --shared --no-checkout "$REAL" "$R"
git -C "$R" sparse-checkout set --no-cone /docs/platform-gaps/ /docs/decisions/ /lab/ /scripts/ /LICENSE /NOTICE
git -C "$R" checkout -q --detach "$(git -C "$REAL" rev-parse HEAD)"
rm -rf "$R/docs/platform-gaps" "$R/lab/gaps-tools"
cp -a "$REAL/docs/platform-gaps" "$R/docs/"
cp -a "$REAL/lab/gaps-tools" "$R/lab/"
git -C "$R" config user.name test && git -C "$R" config user.email test@example.org
git -C "$R" config commit.gpgsign false && git -C "$R" config tag.gpgsign false
mkdir -p "$R/build/gaps-tools" && ln -s "$REAL/build/gaps-tools/classes" "$R/build/gaps-tools/classes"
# What a release waits for in the real files is not this test's to say: here the ledger names no computer's folder.
sed -i 's#(/home/[^,"]*#(...)#' "$R/docs/platform-gaps/ledger.csv"
commit() { git -C "$R" add -A docs lab scripts && git -C "$R" commit -q --allow-empty -m "$1"; }
release() { GAPS_RELEASE_ROOT="$R" "$R/lab/gaps-tools/release.sh" "$@"; }
D="$R/docs/platform-gaps"
commit base

# --- a draft, twice ---
(umask 022 && release bundle HEAD "$H/a") >"$H/a.txt" 2>&1 || fail "a draft: $(tail -3 "$H/a.txt")"
(umask 077 && TZ=Asia/Tokyo LANG=en_US.UTF-8 release bundle "$(git -C "$R" rev-parse --short HEAD)" "$H/another name") >"$H/b.txt" 2>&1 || fail "a draft again: $(tail -3 "$H/b.txt")"
diff -r "$H/a" "$H/another name" >/dev/null || fail "two bundles of one commit differ"
ok
grep -q '^a draft, not a release: platform-gaps-draft-' "$H/a.txt" && grep -q 'blanks not filled' "$H/a.txt" || fail "a draft does not say what it is"
ok
rm -rf "$H/a" "$H/another name"

# --- prepare, a tag ---
refused "a date that is none" "not a date" release prepare 2026-02-30
release prepare 2030-01-02 >/dev/null || fail "prepare"
grep -q 'YYYY' "$D/CITATION.cff" "$D/.zenodo.json" && fail "prepare left a blank"
python3 -I - "$D/.zenodo.json" <<'PY' || fail "prepare's .zenodo.json"
import json, sys
m = json.load(open(sys.argv[1], encoding="utf-8"))
assert m["version"] == m["publication_date"] == "2030-01-02" and m["related_identifiers"][0]["identifier"].count("platform-gaps-2030-01-02") == 1
assert m["dates"][0]["start"] < m["dates"][0]["end"]
PY
ok
commit prepared
release prepare 2030-01-02 >/dev/null
[ -z "$(git -C "$R" status --porcelain -- docs lab scripts)" ] || fail "a second prepare of the same date changed something"
ok
git -C "$R" tag -a platform-gaps-2030-01-02 -m unsigned
refused "a tag without a signature" "is not a signed tag" release bundle platform-gaps-2030-01-02 "$H/t"
ssh-keygen -q -t ed25519 -N '' -C test -f "$H/key"
sign() { git -C "$R" -c gpg.format=ssh -c user.signingkey="$H/key.pub" tag -f -s "$1" -m "$1" >/dev/null; }
sign platform-gaps-2030-01-02
release bundle platform-gaps-2030-01-02 "$H/t" >"$H/t.txt" 2>&1 || fail "a signed tag's bundle: $(tail -3 "$H/t.txt")"
(cd "$H/t" && sha256sum --quiet --strict -c SHA256SUMS) || fail "the bundle's SHA256SUMS"
mkdir "$H/x" && tar -C "$H/x" -xzf "$H/t/platform-gaps-2030-01-02.tar.gz"
(cd "$H/x/platform-gaps-2030-01-02/docs/platform-gaps" && sha256sum --quiet --strict -c "$H/t/platform-gaps-2030-01-02.sha256") || fail "the snapshot's sums in the bundle"
[ -z "$(find "$H/x" -name '*.apk' -o -name '*.dex' -o -name '*.pcap')" ] || fail "a build in the bundle"
ok
rm -rf "$H/x"
refused "a folder that is not empty" "is not empty" release bundle platform-gaps-2030-01-02 "$H/t"
refused "a tag's date prepared again" "is a tag already" release prepare 2030-01-02
rm -rf "$H/t"
sign platform-gaps-2030-01-03
refused "a tag that was not prepared" "holds no snapshots/platform-gaps-2030-01-03.sha256" release bundle platform-gaps-2030-01-03 "$H/t"
rm -rf "$H/t"
good=$(git -C "$R" rev-parse HEAD)
echo changed >>"$(find "$D/runs" -name server.log | sort | head -1)"
commit "a run file changed"
sign platform-gaps-2030-01-02
refused "a run file changed after its sums" "are not what snapshots/" release bundle platform-gaps-2030-01-02 "$H/t"
rm -rf "$H/t"
git -C "$R" reset -q --hard "$good"

# --- builds ---
echo text >"$R/lab/gaps-probe/probe.apk"
git -C "$R" add -f lab/gaps-probe/probe.apk && commit "a build by its name"
refused "a build by its name" "lab/gaps-probe/probe.apk" release bundle HEAD "$H/t"
git -C "$R" reset -q --hard "$good"
printf 'PK\003\004zip' >"$R/lab/gaps-probe/notes.txt"
commit "a build by its bytes"
refused "a build by its bytes" "as an APK or a jar is" release bundle HEAD "$H/t"
git -C "$R" reset -q --hard "$good"

# --- check-dataset.py ---
check() { python3 -I "$R/lab/gaps-tools/check-dataset.py" "$D"; }
out=$(check 2>&1) || fail "the dataset itself: $(head -5 <<<"$out")"
ok
plant() { # WHAT WORDS FILE PYTHON: one change of FILE, by an expression over its text t, is found with WORDS
    cp "$D/$3" "$H/kept"
    python3 -I - "$D/$3" "$4" <<'PY'
import re, sys
t = open(sys.argv[1], encoding="utf-8", newline="").read()
new = eval(sys.argv[2])
assert new != t, "nothing planted"
open(sys.argv[1], "w", encoding="utf-8", newline="").write(new)
PY
    refused "$1" "$2" check
    cp "$H/kept" "$D/$3"
}
plant "a rate" "rate 0.850" results.csv 't.replace(",0.840,", ",0.850,", 1)'
plant "an interval" "ci95 is '0.756-0.898'" results.csv 't.replace("0.756-0.899", "0.756-0.898", 1)'
plant "a boot's count" "counted again" results.csv 't.replace("9 advanced 8/20", "9 advanced 9/20", 1)'
plant "a result's word" "result 'true'" results.csv 're.sub(r"(,37\.3\.10\.0),held,", r"\1,true,", t, count=1)'
plant "a captures' digest" "capture_sha256 is not its run" results.csv 're.sub(r"(Z-vpn-seen-api29,)[0-9a-f]{64}", r"\g<1>" + "0" * 64, t, count=1)'
plant "a line of README's table" "README's results" README.md 't.replace("| `proc-net` | - | 10 | held |", "| `proc-net` | - | 10 | not held |", 1)'
plant "a computer's folder in the ledger" "names a folder of the computer" ledger.csv 't.replace(",rows in build", ",rows in /home/someone/build", 1)'
echo "the release and the dataset's check: $passed checks passed"
