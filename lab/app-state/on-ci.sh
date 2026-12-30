#!/usr/bin/env bash
# The app-state spike on GitHub's emulator (.github/workflows/state-spike.yml): the lab's two apps put on it, then three runs on one boot, the first
# of them soon after it, on a busy device. On a phone the two are installed by hand and lab/app-state/run.sh is run alone.
#   lab/app-state/on-ci.sh DIRECTORY
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
out=${1:?the directory for the records}
[ "${GITHUB_ACTIONS:-}" = true ] || { echo "on-ci.sh is for GitHub's emulators alone" >&2; exit 2; }
for role in asker asked; do
    adb install -r "$ROOT/build/app-state/app-state-$role.apk"
done
mkdir -p "$out"
for run in 1 2 3; do
    echo "== run $run"
    "$ROOT/lab/app-state/run.sh" "$out/run-$run.txt"
done
