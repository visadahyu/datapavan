#!/usr/bin/env bash
# The release of the platform gaps' results (ADR 0048, decision 2): the dataset and the lab's code, never a build of the lab's apps.
#
#   lab/gaps-tools/release.sh prepare YYYY-MM-DD     in the working tree, before the commit that will be tagged: writes the sums
#                                                    (GapsSums: snapshots/platform-gaps-<date>.sha256 and .runs), and puts the date and
#                                                    the sums in README's "Snapshots", CITATION.cff and .zenodo.json
#   lab/gaps-tools/release.sh bundle REF OUT_DIR     from a commit or a tag, never from the working tree: writes into OUT_DIR, new or
#                                                    empty, <name>.tar.gz, the files a reader opens first, and SHA256SUMS
#
# The bundle is the same byte for byte from the same commit: `git archive` gives every file the commit's own time and the list its
# own order, the modes are set here whatever the computer's umask, and gzip writes no name and no time. (Another version of gzip may
# pack otherwise: SHA256SUMS also gives the sum of the tar inside.)
#
# What it refuses, for any REF: a file that is a build (an APK, a dex, a class, a jar, a native library, a key store) or a capture.
# For a tag platform-gaps-<date>, also: a tag without a signature; blanks not filled; sums that are not the files'; and any problem
# that check-dataset.py finds. For a commit without a tag the bundle is a draft, says so in its name, and those problems are told
# and stop nothing. It tags nothing, pushes nothing and sends nothing.
set -euo pipefail
export LC_ALL=C

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="${GAPS_RELEASE_ROOT:-"$(cd "$HERE/../.." && pwd)"}"
DATA=docs/platform-gaps
# The dataset with its registrations and its decision, and the code that made it: the lab's apps' sources, the runs' scripts, the tools.
PATHS=("$DATA" docs/decisions/0048-lab-probe-of-android-gaps.md docs/decisions/0051-two-lanes-and-an-analysis-machine.md
    docs/decisions/0059-special-access-android-10-cannot-read.md
    lab/build-advanced.sh lab/capture-summary.py lab/gaps-fixture lab/gaps-installee lab/gaps-lib.sh lab/gaps-observer lab/gaps-probe
    lab/gaps-tools lab/lockdown-flows.py lab/phone-checks.py lab/phone-lib.sh lab/promote.sh lab/redact-flows.awk lab/redact-phone.awk
    lab/run-phone-attended.sh lab/run-phone.sh lab/run.sh lab/server.py
    scripts/adb-ui.sh scripts/check-lab-classes.py scripts/check-lab-offload.py scripts/check-lab-privacy.py LICENSE NOTICE)

fail() {
    echo "release.sh: $*" >&2
    exit 1
}

prepare() {
    local date=$1 tag="platform-gaps-$1" said
    [[ $date =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}$ ]] && [ "$(date -u -d "$date" +%F 2>/dev/null)" = "$date" ] || fail "not a date: $date"
    ! git -C "$ROOT" rev-parse -q --verify "refs/tags/$tag" >/dev/null || fail "$tag is a tag already: a snapshot's record never changes"
    [ -d "$ROOT/build/gaps-tools/classes" ] || fail "build the tools first: lab/gaps-tools/build.sh"
    said=$(java -cp "$ROOT/build/gaps-tools/classes" org.visadahyu.lab.gapstools.GapsSums write "$ROOT/$DATA" "$tag")
    echo "$said"
    python3 -I - "$ROOT/$DATA" "$date" "$said" <<'PY'
import csv, json, pathlib, re, sys
root, date, said = pathlib.Path(sys.argv[1]), sys.argv[2], sys.argv[3]
tag = f"platform-gaps-{date}"
results = re.search(r"^results\.csv ([0-9a-f]{64})$", said, re.M)[1]
sums = re.search(r"^sums ([0-9a-f]{64}) ", said, re.M)[1]
runs = re.search(r"^runs (\d+)$", said, re.M)[1]
row = f"| `{tag}` | {date} | `{results}` | `{sums}` | {runs} |"

readme = root / "README.md"
text = readme.read_text(encoding="utf-8")
blank = re.compile(r"^\| `platform-gaps-(?:YYYY-MM-DD|" + re.escape(date) + r")` \|.*\|$", re.M)
if blank.search(text):
    text = blank.sub(row, text, count=1)
else:
    last = list(re.finditer(r"^\| `platform-gaps-\d{4}-\d\d-\d\d` \|.*\|$", text, re.M))
    if not last:
        sys.exit("README.md has no table of snapshots")
    text = text[:last[-1].end()] + "\n" + row + text[last[-1].end():]
readme.write_text(text, encoding="utf-8")

day = r"(?:YYYY-MM-DD|\d{4}-\d\d-\d\d)"
cff = root / "CITATION.cff"
text = cff.read_text(encoding="utf-8")
for pattern, new in ((rf"^version: .*$", f'version: "{date}"'), (rf"^date-released: .*$", f'date-released: "{date}"'),
                     (rf"platform-gaps-{day}", tag)):
    text, n = re.subn(pattern, new, text, flags=re.M)
    if not n:
        sys.exit(f"CITATION.cff has no {pattern}")
cff.write_text(text, encoding="utf-8")

with open(root / "results.csv", newline="", encoding="utf-8") as f:
    days = sorted(r["date"] for r in csv.DictReader(f) if r["result"] != "not run")
path = root / ".zenodo.json"
meta = json.loads(re.sub(rf"platform-gaps-{day}", tag, path.read_text(encoding="utf-8")))
meta["version"], meta["publication_date"] = date, date
meta["dates"] = [{"type": "Collected", "start": days[0], "end": days[-1], "description": "The first and the last day of the rows' runs"}]
path.write_text(json.dumps(meta, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
PY
    echo "written: read the changes, commit them, and tag that commit's merge $tag"
}

bundle() {
    local ref=$1 out=$2 commit name tagged=no tmp problems=0
    commit=$(git -C "$ROOT" rev-parse -q --verify "$ref^{commit}") || fail "no such commit or tag: $ref"
    name="platform-gaps-draft-${commit:0:12}"
    if [[ $ref =~ ^platform-gaps-[0-9]{4}-[0-9]{2}-[0-9]{2}$ ]]; then
        git -C "$ROOT" rev-parse -q --verify "refs/tags/$ref" >/dev/null || fail "$ref is not a tag"
        name=$ref
        tagged=yes
        # The signature itself is checked by `git tag -v`, against the key the reader trusts.
        git -C "$ROOT" cat-file tag "refs/tags/$ref" 2>/dev/null | grep -q '^-----BEGIN \(SSH\|PGP\) SIGNATURE-----$' || fail "$ref is not a signed tag"
    fi
    mkdir -p "$out"
    [ -z "$(ls -A "$out")" ] || fail "$out is not empty"
    tmp=$(mktemp -d)
    # shellcheck disable=SC2064
    trap "rm -rf '$tmp'" EXIT
    git -C "$ROOT" -c tar.umask=0022 archive --format=tar --prefix="$name/" "$commit" -- "${PATHS[@]}" >"$tmp/$name.tar"
    mkdir "$tmp/x"
    tar -C "$tmp/x" -xf "$tmp/$name.tar"
    python3 -I - "$tmp/x/$name" <<'PY'
import pathlib, sys
MAGIC = {b"PK\x03\x04": "a zip, as an APK or a jar is", b"dex\n": "a dex", b"\x7fELF": "a native build", b"\xca\xfe\xba\xbe": "a class",
         b"\xd4\xc3\xb2\xa1": "a capture", b"\xa1\xb2\xc3\xd4": "a capture", b"\x0a\x0d\x0d\x0a": "a capture"}
NAMES = {".apk", ".aab", ".dex", ".jar", ".class", ".so", ".jks", ".keystore", ".p12", ".idsig", ".pcap", ".pcapng"}
root, bad = pathlib.Path(sys.argv[1]), []
for p in sorted(root.rglob("*")):
    if p.is_symlink():
        bad.append(f"{p.relative_to(root)}: a link")
    elif p.is_file():
        with open(p, "rb") as f:
            what = MAGIC.get(f.read(4))
        if what or p.suffix.lower() in NAMES:
            bad.append(f"{p.relative_to(root)}: {what or 'a build or a capture by its name'}")
if bad:
    sys.exit("release.sh: the bundle would hold what a snapshot never does:\n  " + "\n  ".join(bad))
PY
    local data="$tmp/x/$name/$DATA"
    if ! python3 -I "$data/../../lab/gaps-tools/check-dataset.py" "$data" >"$tmp/check.txt" 2>&1; then
        grep -v '^note: ' "$tmp/check.txt" >&2 || true
        problems=1
    fi
    if grep -qs 'YYYY-MM-DD' "$data/CITATION.cff" "$data/.zenodo.json" || grep -q '^| `platform-gaps-YYYY-MM-DD` |' "$data/README.md"; then
        echo "blanks not filled: lab/gaps-tools/release.sh prepare" >&2
        problems=1
    fi
    if [ "$tagged" = yes ]; then
        [ -f "$data/snapshots/$name.sha256" ] || fail "$ref holds no snapshots/$name.sha256: prepare it, commit, and tag that commit"
        (cd "$data" && sha256sum --quiet --strict -c "snapshots/$name.sha256") || fail "the files are not what snapshots/$name.sha256 records"
        grep -q "^| \`$name\` | .* \`$(sha256sum "$data/results.csv" | cut -d' ' -f1)\` | \`$(sha256sum "$data/snapshots/$name.sha256" | cut -d' ' -f1)\` |" \
            "$data/README.md" || fail "README's Snapshots does not give this snapshot's sums"
        [ "$problems" = 0 ] || fail "$ref is not ready to be released (above)"
    fi
    gzip -n -9 <"$tmp/$name.tar" >"$out/$name.tar.gz"
    cp "$data/DATASET.md" "$data/results.csv" "$data/ledger.csv" "$data/CITATION.cff" "$out/"
    [ "$tagged" = no ] || cp "$data/snapshots/$name.sha256" "$out/"
    chmod 0644 "$out"/*
    (cd "$out" && find . -maxdepth 1 -type f ! -name SHA256SUMS -printf '%f\n' | sort | xargs -d '\n' sha256sum >"$tmp/SHA256SUMS")
    {
        cat "$tmp/SHA256SUMS"
        echo "# commit $commit"
        echo "# $name.tar, unpacked from its .gz: $(sha256sum <"$tmp/$name.tar" | cut -d' ' -f1)"
    } >"$out/SHA256SUMS"
    [ "$tagged" = yes ] || echo "a draft, not a release: $name"
    cat "$out/SHA256SUMS"
}

case "${1:-}" in
    prepare) [ $# -eq 2 ] || fail "usage: release.sh prepare YYYY-MM-DD"; prepare "$2" ;;
    bundle) [ $# -eq 3 ] || fail "usage: release.sh bundle REF OUT_DIR"; bundle "$2" "$3" ;;
    *) sed -n '2,20p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2 ;;
esac
