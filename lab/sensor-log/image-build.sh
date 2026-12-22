#!/usr/bin/env bash
# An image that lab/sensor-log/emulator-images.tsv pins by its revision, archive, SHA-1 and size, but whose build no run
# has reported yet (a `-` for its fingerprint: Android 13's, before BH3's spike first ran on it): the build's fingerprint is
# read from the image sdkmanager installed, once its own record says the pinned revision, and written into the table for
# this run, so that scripts/emulator-image.sh pin and lab/sensor-log/run.sh hold the emulator to it. The run says the
# fingerprint; the table then takes it, and this does nothing for that row again.
#
#   lab/sensor-log/image-build.sh API [TABLE]     after `scripts/emulator-image.sh install API`; TABLE is EMULATOR_IMAGES
#                                                 or lab/sensor-log/emulator-images.tsv
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
[ $# -ge 1 ] || { sed -n '9,10p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }
TABLE=${2:-${EMULATOR_IMAGES:-$HERE/emulator-images.tsv}}
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/sdk}}"
python3 -I - "$1" "$TABLE" "$SDK" <<'PY'
import pathlib, re, sys
import xml.etree.ElementTree as ET

api, table, sdk = sys.argv[1], pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3])
lines = table.read_text(encoding="utf-8").splitlines()
at = next((i for i, l in enumerate(lines) if not l.startswith("#") and l.split("\t")[1:2] == [api]), None)
if at is None:
    sys.exit(f"no image is pinned for the API level {api} in {table}")
row = lines[at].split("\t")
if row[7] != "-":
    print(f"Android {row[0]}'s image is pinned with its build: {row[7]}")
    sys.exit()
image = sdk / "system-images" / row[2] / "google_apis" / "x86_64"
path = f"system-images;{row[2]};google_apis;x86_64"
package = next((p for p in ET.parse(image / "package.xml").getroot().iter() if p.tag.endswith("localPackage") and p.get("path") == path), None)
major = package.findtext("revision/major") if package is not None else None
if major != row[3]:
    sys.exit(f"sdkmanager installed revision {major} of {row[2]}, not the pinned {row[3]}: its build cannot be read for the table")
build = re.search(r"^ro\.system\.build\.fingerprint=(\S+)\s*$", (image / "build.prop").read_text(encoding="utf-8", errors="replace"), re.M)
if not build:
    sys.exit(f"{image}/build.prop names no build")
row[7] = build.group(1)
lines[at] = "\t".join(row)
table.write_text("\n".join(lines) + "\n", encoding="utf-8")
print(f"::notice title=Android {row[0]}'s image::revision {major} is the build {row[7]}: to be pinned in lab/sensor-log/emulator-images.tsv")
PY
