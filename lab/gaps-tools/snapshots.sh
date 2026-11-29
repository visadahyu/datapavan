#!/usr/bin/env bash
# The signed snapshots of docs/platform-gaps (ADR 0048, decision 2), checked in the repository $1 with the gaps tools
# built in $2 (scripts/check.sh lab; lab/gaps-tools/test-shell.sh runs it on a throwaway repository):
#
#   lab/gaps-tools/snapshots.sh REPO CLASSES
#
# - every run file a snapshot lists is unchanged, since published runs never change (GapsSums check);
# - for each snapshot whose tag exists: the sums file at HEAD is the tag's own copy of it, byte for byte, so that a
#   snapshot's record is never rewritten after its tag; and the results.csv that the tag holds is the one its sums
#   record. results.csv itself may change after a tag (the next step's rows), so it is the tagged blob that is
#   checked, never the file at HEAD.
# Until a tag exists, its check says so and passes. CI checks out the whole history with its tags (fetch-depth: 0).
set -euo pipefail

[ $# -eq 2 ] || { echo "usage: $0 REPO CLASSES" >&2; exit 2; }
REPO=$1
CLASSES=$2
docs="$REPO/docs/platform-gaps"
java -cp "$CLASSES" org.visadahyu.lab.gapstools.GapsSums check "$docs"
blob=$(mktemp)
trap 'rm -f "$blob"' EXIT
for sums in "$docs"/snapshots/platform-gaps-*.sha256; do
    [ -e "$sums" ] || { echo "no snapshot of the platform gaps yet"; exit 0; }
    tag=$(basename "$sums" .sha256)
    if ! git -C "$REPO" rev-parse -q --verify "refs/tags/$tag" >/dev/null; then
        echo "$tag: no such tag yet, so its results.csv is not checked"
        continue
    fi
    if ! git -C "$REPO" show "$tag:docs/platform-gaps/snapshots/$tag.sha256" >"$blob" 2>/dev/null; then
        echo "$tag: the tag holds no snapshots/$tag.sha256" >&2
        exit 1
    fi
    if ! cmp -s "$blob" "$sums"; then
        echo "$tag: snapshots/$tag.sha256 at HEAD is not the tag's copy of it; a snapshot's record never changes" >&2
        exit 1
    fi
    git -C "$REPO" show "$tag:docs/platform-gaps/results.csv" >"$blob"
    java -cp "$CLASSES" org.visadahyu.lab.gapstools.GapsSums results "$sums" "$blob"
done
