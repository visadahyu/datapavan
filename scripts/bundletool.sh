#!/usr/bin/env bash
# Runs bundletool 1.18.3, the version the Android build already uses, from the jars Gradle keeps, each checked against
# its SHA-256 in android/gradle/verification-metadata.xml before it runs (ADR 0057). Nothing is downloaded: a jar that
# is missing or differs stops it. The jars are bundletool and the libraries its POM names, at the versions the build
# resolved; its Maven jar has no Main-Class, so the class is named.
#
#   scripts/bundletool.sh COMMAND [FLAGS...]          as `bundletool COMMAND`, for example check-transparency
#   scripts/bundletool.sh --copy DIRECTORY            copies the checked jars and a runner, bundletool.sh, into
#                                                     DIRECTORY, for the offline system's stick (ADR 0057)
#
# GRADLE_USER_HOME, if set, is where Gradle keeps them; else ~/.gradle.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
METADATA="$ROOT/android/gradle/verification-metadata.xml"
CACHE="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
# group name version: bundletool, then its POM's dependencies at the versions the build resolves.
JARS=(
    "com.android.tools.build bundletool 1.18.3"
    "com.android.tools.build aapt2-proto 9.5.0-16666295"
    "com.google.auto.value auto-value-annotations 1.6.2"
    "com.google.errorprone error_prone_annotations 2.36.0"
    "com.google.guava guava 33.4.0-jre"
    "com.google.guava failureaccess 1.0.2"
    "com.google.protobuf protobuf-java 3.25.5"
    "com.google.protobuf protobuf-java-util 3.25.5"
    "com.google.code.gson gson 2.11.0"
    "com.google.dagger dagger 2.28.3"
    "javax.inject javax.inject 1"
    "org.bitbucket.b_c jose4j 0.9.5"
    "org.slf4j slf4j-api 1.7.30"
)

fail() { echo "BUNDLETOOL FAILED: $*" >&2; exit 1; }

classpath=()
for spec in "${JARS[@]}"; do
    read -r group name version <<<"$spec"
    jar="$name-$version.jar"
    # The pinned hash: the <sha256> of this artifact in this component of the verification metadata.
    pinned=$(python3 -I - "$METADATA" "$group" "$name" "$version" "$jar" <<'PY'
import sys, xml.etree.ElementTree as ET
path, group, name, version, jar = sys.argv[1:]
ns = {"v": "https://schema.gradle.org/dependency-verification"}
for component in ET.parse(path).getroot().iter("{https://schema.gradle.org/dependency-verification}component"):
    if (component.get("group"), component.get("name"), component.get("version")) == (group, name, version):
        for artifact in component.findall("v:artifact", ns):
            if artifact.get("name") == jar:
                print(artifact.find("v:sha256", ns).get("value"))
PY
)
    [ -n "$pinned" ] || fail "verification-metadata.xml pins no $jar"
    found=""
    for candidate in "$CACHE/$group/$name/$version"/*/"$jar"; do
        [ -f "$candidate" ] && [ "$(sha256sum "$candidate" | cut -d' ' -f1)" = "$pinned" ] && found=$candidate && break
    done
    [ -n "$found" ] || fail "no $jar with the pinned SHA-256 $pinned under $CACHE (build the app once to fetch it)"
    classpath+=("$found")
done

if [ "${1:-}" = --copy ]; then
    out=${2:?usage: scripts/bundletool.sh --copy DIRECTORY}
    mkdir -p "$out/jars"
    for jar in "${classpath[@]}"; do cp "$jar" "$out/jars/"; done
    (cd "$out/jars" && sha256sum -- *.jar >SHA256SUMS)
    # The runner names each jar, and loads those alone, after SHA256SUMS lists exactly them and each matches: a jar
    # added beside them is never loaded (the review of 2026-12-02, K-10).
    {
        echo '#!/usr/bin/env bash'
        echo "# bundletool 1.18.3 from the jars beside it, each named here and checked against SHA256SUMS first (copied by"
        echo "# the product repository's scripts/bundletool.sh --copy, ADR 0057)."
        echo 'set -euo pipefail'
        printf 'JARS=('
        for jar in "${classpath[@]}"; do printf ' %s' "$(basename "$jar")"; done
        printf ' )\n'
        cat <<'RUNNER'
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
listed=$(sed -n 's/^[0-9a-f]\{64\}  //p' "$here/jars/SHA256SUMS" | sort)
[ "$listed" = "$(printf '%s\n' "${JARS[@]}" | sort)" ] || { echo "SHA256SUMS does not list exactly the runner's jars" >&2; exit 1; }
(cd "$here/jars" && sha256sum --quiet --strict -c SHA256SUMS) || { echo "the bundletool jars differ from SHA256SUMS" >&2; exit 1; }
classpath=""
for jar in "${JARS[@]}"; do classpath+="$here/jars/$jar:"; done
exec java -cp "${classpath%:}" com.android.tools.build.bundletool.BundleToolMain "$@"
RUNNER
    } >"$out/bundletool.sh"
    chmod +x "$out/bundletool.sh"
    echo "bundletool 1.18.3 and its ${#classpath[@]} jars copied to $out, with SHA256SUMS"
    exit 0
fi
IFS=:
exec java -cp "${classpath[*]}" com.android.tools.build.bundletool.BundleToolMain "$@"
