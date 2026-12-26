#!/usr/bin/env bash
# The rehearsal of a signing key's rotation (ADR 0049, decision 3), a gate of Datapavan 0.2.0 and of every release after
# a change to the procedure, run as `scripts/release-rehearsal.sh --rotate`. Every key in it is a throwaway, made in its
# work folder and deleted with it; nothing it makes may be published.
#
# On the host, once: a clone of the commit, in which the data trusts a throwaway data key and records the throwaway
# keys of the editions, at three states of data/app-signers: D1, keys A and B recorded; D2, A alone (data older than
# the rotation); D3, A marked compromised and B recorded. Both editions are built at their version N, N+1 and N+2 with
# the data each step needs, and signed as the offline system would: N with A (v2 and v3, as releases are now); N+1
# with B over a lineage A to B made with decision 3's flags, --rotation-min-sdk-version 29 and no v2; N+2 with A alone,
# and with a third key C over a lineage A to C (a forged lineage); and N+1 with the default targeting (v2 and v3.0 by
# A, v3.1 by B). The release notes of N, and of N+1 with its "Rotated from:" lines, are written as
# scripts/release-notes.sh writes them, filled in as the offline boots fill them, signed with throwaway notes and
# data keys, and checked with scripts/verify-signed.py --keys. Last on the host, step 7: a throwaway keystore's
# bundle is split with scripts/key-shares.mjs, each pair of shares recovers it, and it signs an APK with its
# certificate.
#
# Then, on each emulator in turn (booted read-only on a free port by this script, and stopped by it), for each
# edition, decision 3's steps 1 to 6. Each fresh install the rehearsal opens is first answered by taps (first_start),
# as a user who answers "No" does: Basic's first start asks ADR 0047's question and Advanced's runs its onboarding,
# since the rebase onto main's first start. The updates keep the app's data, the answer included.
#   1. N, signed with A, installed, with data of its own (an audit run);
#   2. N+1 over it: `adb install -r` keeps the app (the same first install time) and its data, and Android reports B
#      as the signer with A in its past signers, A holding the installed-data capability alone;
#   3. N+2 signed with A alone: refused;
#   4. N+2 over the lineage A to C: refused over N+1, accepted over N (the race after a compromise, shown on purpose);
#   5. the self-check on N+1: with A and B in the data, genuine; with A alone, genuine, "only an older key"; with A
#      marked, N not confirmed and C's copy not genuine by its own check; and for Advanced, Basic with A marked (the
#      data D3) judges C's copy of Advanced modified, as another app sees it during the race;
#   6. the default targeting: it installs over N too, and what Android reports as the signer is recorded.
# Every step must pass. On 2026-11-30 Android refused step 2 and the default targeting on every emulator while the
# editions defined a permission of their own (INSTALL_FAILED_DUPLICATE_PERMISSION), which decision 3's flags take from
# A; the maintainer then decided that the editions define none (ADR 0049's record).
# With --signed-check AVD, the signed release of N of each edition also goes through scripts/verify-signed-release.sh
# on that emulator (CI's image, dp-api35-ci, whose file picker the data pack's import needs); --avds "" runs only that.
#
#   scripts/release-rehearsal.sh --rotate [--avds AVD,AVD...] [--editions basic,advanced] [--work DIRECTORY]
#                                         [--prepare-only] [--signed-check AVD]
#
# The default emulators are Android 10 (dp-api29), 12 (dp-api31), 14 (dp-api34) and 17 (dp-api37-16k); ADR 0049
# names Android 13, whose image this computer lacked on 2026-11-30, so 14 stands in for it until it is fetched.
# --work keeps the clone, the keys and the APKs in DIRECTORY, and a later run with the same DIRECTORY reuses them, so
# that two runs can take two emulators each. The result's lines go to DIRECTORY/result.txt, for RELEASE.md's record.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
AVDS=dp-api29,dp-api31,dp-api34,dp-api37-16k
EDITIONS=basic,advanced
WORK=""
PREPARE_ONLY=""
SIGNED_CHECK=""
while [ $# -gt 0 ]; do
    case $1 in
        --rotate) ;;
        --avds) AVDS=${2?}; shift ;;
        --editions) EDITIONS=${2:?}; shift ;;
        --work) WORK=${2:?}; shift ;;
        --prepare-only) PREPARE_ONLY=1 ;;
        --signed-check) SIGNED_CHECK=${2:?}; shift ;;
        *) echo "usage: scripts/release-rehearsal.sh --rotate [--avds A,B] [--editions basic,advanced] [--work DIR] [--prepare-only] [--signed-check AVD]" >&2; exit 2 ;;
    esac
    shift
done
SDK=$(sed -n 's/^sdk.dir=//p' "$ROOT/android/local.properties" 2>/dev/null || true)
SDK=${ANDROID_HOME:-${SDK:-$HOME/Android/Sdk}}
export ANDROID_HOME=$SDK
TOOLS="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
EMULATOR="$SDK/emulator/emulator"
LEAKED=2026-12-01
TEMPORARY=""
if [ -z "$WORK" ]; then
    WORK=$(mktemp -d)
    TEMPORARY=1
fi
STARTED_PID=""
cleanup() {
    stop_emulator
    [ -z "$TEMPORARY" ] || rm -rf "$WORK"
}
trap cleanup EXIT
mkdir -p "$WORK"
WORK=$(cd "$WORK" && pwd)
RESULT="$WORK/result.txt"

fail() { echo "ROTATION REHEARSAL FAILED: $*" | tee -a "$RESULT" >&2; exit 1; }
say() { echo "$*" | tee -a "$RESULT"; }
apksigner() { "$TOOLS/apksigner" "$@" 2> >(grep -v -e '^WARNING: ' >&2); }
package_of() { case $1 in basic) echo org.visadahyu.datapavan ;; advanced) echo org.visadahyu.datapavan.advanced ;; esac; }

# ---------------------------------------------------------------------------------------------------------------------
# On the host: keys, builds, signatures, notes, shares.

# The throwaway keys' one password, kept in the work folder so that a later run there can use its keys.
[ -f "$WORK/pass" ] || echo "rehearsal-only-$(openssl rand -hex 8)" >"$WORK/pass"
PASS=$(cat "$WORK/pass")

make_key() { # $1: keystore file, $2: its name
    keytool -genkeypair -keystore "$1" -storetype PKCS12 -alias key -keyalg RSA -keysize 4096 -validity 18250 \
        -dname "CN=Datapavan rotation rehearsal $2, O=Visadahyu" -storepass "$PASS" -keypass "$PASS" >/dev/null 2>&1
    keytool -exportcert -rfc -keystore "$1" -alias key -storepass "$PASS" >"${1%.p12}.pem" 2>/dev/null
}
digest_of() { openssl x509 -in "$1" -outform DER | sha256sum | cut -d' ' -f1; }

# The signify-format helper: throwaway Ed25519 keys and embedded signatures, as scripts/release-rehearsal.sh makes them.
signify() {
    python3 -I - "$@" <<'PY'
import base64, os, pathlib, subprocess, sys
def openssl(*args):
    return subprocess.run(["openssl", *map(str, args)], check=True, capture_output=True).stdout
command, *args = sys.argv[1:]
if command == "keygen":  # secret DER file, public signify file, comment
    secret, public, comment = pathlib.Path(args[0]), pathlib.Path(args[1]), args[2]
    openssl("genpkey", "-algorithm", "ed25519", "-outform", "DER", "-out", secret)
    raw = openssl("pkey", "-inform", "DER", "-in", secret, "-pubout", "-outform", "DER")[-32:]
    number = os.urandom(8)
    secret.with_suffix(".number").write_bytes(number)
    public.write_text(f"untrusted comment: {comment} public key\n" + base64.b64encode(b"Ed" + number + raw).decode() + "\n")
elif command == "sign":  # secret DER file, message file, output file
    secret, message, out = map(pathlib.Path, args)
    number = secret.with_suffix(".number").read_bytes()
    signature = openssl("pkeyutl", "-sign", "-rawin", "-keyform", "DER", "-inkey", secret, "-in", message)
    out.write_bytes(b"untrusted comment: verify with the rehearsal's public key\n"
                    + base64.b64encode(b"Ed" + number + signature) + b"\n" + message.read_bytes())
PY
}

prepare() {
    if [ -f "$WORK/built" ]; then
        # shellcheck disable=SC1091
        . "$WORK/versions"
        say "== reusing the clone, keys and builds in $WORK"
    else
        build_all
        touch "$WORK/built"
    fi
    for edition in basic advanced; do sign_edition "$edition"; done
    notes_check n-d1 n-A "" keys-n
    notes_check n1-d1 n1-B rotated keys-n1
    shares_check
    touch "$WORK/prepared"
}

build_all() {
    local commit src="$WORK/src"
    commit=$(git -C "$ROOT" rev-parse HEAD)
    say "== Rotation rehearsal of $commit, $(date -u +%Y-%m-%d)"
    if [ -d "$src/.git" ]; then
        # A clone left by a run that stopped: the commit again, its build folders kept for speed.
        git -C "$src" fetch -q origin
        git -C "$src" checkout -q -f "$commit"
    else
        git clone -q --no-local "$ROOT" "$src"
        git -C "$src" checkout -q "$commit"
    fi
    # The organisation table's submodule (ADR 0036), which Advanced's release build carries, from this checkout's own copy:
    # no network, and the commit the tree pins (a clone has none of it, and the build stopped there on 2026-12-10).
    git -C "$src" config submodule.data/asn-table.url "$ROOT/data/asn-table"
    git -C "$src" -c protocol.file.allow=always submodule update -q --init data/asn-table
    [ ! -f "$ROOT/android/local.properties" ] || cp "$ROOT/android/local.properties" "$src/android/"
    mkdir -p "$WORK/keys" "$WORK/unsigned" "$WORK/signed"

    # The throwaway keys: A, B and C for each edition, and the data and notes keys.
    for edition in basic advanced; do
        for k in A B C; do make_key "$WORK/keys/$edition-$k.p12" "$edition $k"; done
    done
    signify keygen "$WORK/keys/data.der" "$WORK/keys/data.pub" "Datapavan rotation rehearsal data"
    signify keygen "$WORK/keys/notes.der" "$WORK/keys/notes.pub" "Datapavan rotation rehearsal notes"

    # The clone: the data trusts the throwaway data key only, is dated today so that its payload may be published, and
    # Basic's versionName is Advanced's, as in the release commit of 0.2.0.
    local gradle="$src/android/app/build.gradle.kts" pack="$src/data/PACK"
    sed -i "/^key /d; /^revoked /d; s/^date .*/date $(date -u +%Y-%m-%d)/" "$pack"
    echo "key $(sed -n 2p "$WORK/keys/data.pub")" >>"$pack"
    BASIC_N=$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' "$gradle")
    ADVANCED_N=$(sed -n 's/^ *if (advanced) { versionCode = \([0-9]*\); versionName = ".*" }$/\1/p' "$gradle")
    VERSION=$(sed -n 's/^ *if (advanced) { versionCode = [0-9]*; versionName = "\(.*\)" }$/\1/p' "$gradle")
    sed -i "s/^\( *versionName = \)\".*\"$/\1\"$VERSION\"/" "$gradle"
    echo "BASIC_N=$BASIC_N ADVANCED_N=$ADVANCED_N VERSION=$VERSION" >"$WORK/versions"
    grep -q "^org.visadahyu.datapavan.advanced	" "$src/data/app-signers/apps.tsv" ||
        printf 'org.visadahyu.datapavan.advanced\tDatapavan Advanced\tyes\tThe rotation rehearsal\n' >>"$src/data/app-signers/apps.tsv"
    # Advanced's changelog of this versionCode: the release's own where it is written (0.2.0's, since 32c710af), else a
    # line of the rehearsal's, committed apart, as a new file. Overwritten, the release's own went into the first commit
    # and left the second nothing to commit, which stopped the rehearsal (2026-12-10).
    mkdir -p "$src/docs/changelogs/advanced"
    [ -f "$src/docs/changelogs/advanced/$ADVANCED_N.txt" ] ||
        echo "The rotation rehearsal's changelog of Datapavan Advanced." >"$src/docs/changelogs/advanced/$ADVANCED_N.txt"
    git -C "$src" -c user.name=rehearsal -c user.email=rehearsal@invalid commit -q --no-gpg-sign -am "Rotation rehearsal: throwaway keys"
    git -C "$src" add docs/changelogs
    git -C "$src" diff --cached --quiet ||
        git -C "$src" -c user.name=rehearsal -c user.email=rehearsal@invalid commit -q --no-gpg-sign -m "Rotation rehearsal: Advanced's changelog"

    # The builds: (step, version offset, data state).
    for state in "n-d1 0 D1" "n1-d1 1 D1" "n1-d2 1 D2" "n-d3 0 D3" "n2-d3 2 D3"; do
        set -- $state
        variant "$src" "$2" "$3"
        git -C "$src" -c user.name=rehearsal -c user.email=rehearsal@invalid commit -q --no-gpg-sign --allow-empty -am "Rotation rehearsal: $1"
        git -C "$src" rev-parse HEAD >"$WORK/commit-$1"
        for edition in basic advanced; do
            say "== building $edition at $1"
            if [ "$edition" = basic ]; then
                (cd "$src/android" && ./gradlew -q --no-daemon -Pdatapavan.edition=basic :app:assembleRelease)
                cp "$src/android/app/build/outputs/apk/release/app-release-unsigned.apk" "$WORK/unsigned/$edition-$1.apk"
            else
                (cd "$src/android" && ./gradlew -q --no-daemon -Pdatapavan.edition=advanced --project-cache-dir .gradle-advanced :app:assembleRelease)
                cp "$src/android/app/build-advanced/outputs/apk/release/app-release-unsigned.apk" "$WORK/unsigned/$edition-$1.apk"
            fi
        done
        if [ "$1" = n-d1 ] || [ "$1" = n1-d1 ]; then
            (cd "$src/android" && ./gradlew -q --no-daemon :app:dataPayload)
            cp "$src/android/app/build/datapack/data/bundled.payload" "$WORK/payload-$1"
        fi
    done
}

# Sets the clone's versions to N plus $2 and its data/app-signers to the state $3.
variant() {
    local src=$1 offset=$2 state=$3 gradle="$1/android/app/build.gradle.kts" signers="$1/data/app-signers/signers.tsv"
    sed -i "s/^\( *versionCode = \)[0-9]*$/\1$((BASIC_N + offset))/" "$gradle"
    sed -i "s/^\( *if (advanced) { versionCode = \)[0-9]*;/\1$((ADVANCED_N + offset));/" "$gradle"
    grep -v -e "^org.visadahyu.datapavan	" -e "^org.visadahyu.datapavan.advanced	" "$signers" >"$signers.new"
    for edition in basic advanced; do
        local package a b mark=-
        package=$(package_of "$edition")
        a=$(digest_of "$WORK/keys/$edition-A.pem")
        b=$(digest_of "$WORK/keys/$edition-B.pem")
        [ "$state" != D3 ] || mark=$LEAKED
        printf '%s\t%s\t1\tdeveloper\tgithub\tno\t2026-11-30\thttps://example.invalid/rehearsal\t%s\n' "$package" "$a" "$mark" >>"$signers.new"
        [ "$state" = D2 ] || printf '%s\t%s\t1\tdeveloper\tgithub\tno\t2026-11-30\thttps://example.invalid/rehearsal\t-\n' "$package" "$b" >>"$signers.new"
    done
    mv "$signers.new" "$signers"
}

ks() { echo --ks "$WORK/keys/$1.p12" --ks-key-alias key --ks-pass "pass:$PASS"; }

sign_edition() {
    local e=$1 u="$WORK/unsigned/$1" s="$WORK/signed/$1"
    # shellcheck disable=SC2046
    {
        # Decision 3's lineages: the old key's capabilities, each named.
        apksigner rotate --out "$WORK/keys/$e-lineage-AB.bin" --old-signer $(ks "$e-A") --set-installed-data true \
            --set-shared-uid false --set-permission false --set-rollback false --set-auth false --new-signer $(ks "$e-B")
        # Whoever holds A forges a lineage with apksigner's defaults, every capability on.
        apksigner rotate --out "$WORK/keys/$e-lineage-AC.bin" --old-signer $(ks "$e-A") --new-signer $(ks "$e-C")
        # As releases are signed now.
        for step in n-d1:n-A n-d3:n-d3-A n2-d3:n2-A; do
            apksigner sign $(ks "$e-A") --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
                --v4-signing-enabled false --out "$s-${step#*:}.apk" "$u-${step%%:*}.apk"
        done
        # Decision 3's rotated release, and the forged one.
        for step in n1-d1:n1-B:B:AB n1-d2:n1-B-d2:B:AB n2-d3:n2-C:C:AC; do
            IFS=: read -r from to key lineage <<<"$step"
            apksigner sign $(ks "$e-$key") --lineage "$WORK/keys/$e-lineage-$lineage.bin" --rotation-min-sdk-version 29 \
                --v1-signing-enabled false --v2-signing-enabled false --v3-signing-enabled true --v4-signing-enabled false \
                --out "$s-$to.apk" "$u-$from.apk"
        done
        # The default targeting: v2 and v3.0 by the oldest key, v3.1 (Android 13 and later) by B.
        apksigner sign $(ks "$e-A") --next-signer $(ks "$e-B") --lineage "$WORK/keys/$e-lineage-AB.bin" \
            --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
            --out "$s-n1-default.apk" "$u-n1-d1.apk"
    }
    rm -f "$WORK/signed/"*.idsig
    local a b c lineage
    a=$(digest_of "$WORK/keys/$e-A.pem")
    b=$(digest_of "$WORK/keys/$e-B.pem")
    c=$(digest_of "$WORK/keys/$e-C.pem")
    verified=$(apksigner verify --verbose --print-certs "$s-n1-B.apk") || fail "$e: apksigner rejects the rotated N+1"
    grep -q "^Verified using v3 scheme (APK Signature Scheme v3): true$" <<<"$verified" || fail "$e: the rotated N+1 is not v3"
    grep -q "^Verified using v2 scheme (APK Signature Scheme v2): true$" <<<"$verified" && fail "$e: the rotated N+1 has v2"
    lineage=$(apksigner lineage --in "$s-n1-B.apk" --print-certs | sed -n 's/.*SHA-256 digest: //p' | tr '\n' ' ')
    [ "$lineage" = "$a $b " ] || fail "$e: the rotated N+1's lineage is not A, then B ($lineage)"
    lineage=$(apksigner lineage --in "$s-n2-C.apk" --print-certs | sed -n 's/.*SHA-256 digest: //p' | tr '\n' ' ')
    [ "$lineage" = "$a $c " ] || fail "$e: the forged N+2's lineage is not A, then C ($lineage)"
    say "ok: $e: N signed with A; N+1 signed with B over the lineage A, B (v3 alone, from API 29); N+2 with A alone and over A, C"
}

# Writes the signed notes, the pack and SHA256SUMS of step $1's release (APKs $2), as the offline boots would, and
# checks them with verify-signed.py from keys/ of this run.
notes_check() {
    local step=$1 apks=$2 rotated=$3 keys="$WORK/$4" out="$WORK/release-$1" commit sequence fingerprint src="$WORK/src"
    commit=$(cat "$WORK/commit-$step")
    mkdir -p "$out" "$keys"
    sequence=$(sed -n 's/^sequence //p' "$src/data/PACK")
    fingerprint=$(sha256sum "$WORK/payload-$step" | cut -d' ' -f1)
    # shellcheck source=scripts/release-notes.sh
    . "$ROOT/scripts/release-notes.sh"
    local basic_code advanced_code
    basic_code=$(git -C "$src" show "$commit:android/app/build.gradle.kts" | sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p')
    advanced_code=$(git -C "$src" show "$commit:android/app/build.gradle.kts" | sed -n 's/^ *if (advanced) { versionCode = \([0-9]*\);.*/\1/p')
    local basic_changes="$src/fastlane/metadata/android/en-US/changelogs/$basic_code.txt"
    [ -f "$basic_changes" ] || basic_changes="$src/fastlane/metadata/android/en-US/changelogs/$BASIC_N.txt"
    local advanced_changes="$src/docs/changelogs/advanced/$ADVANCED_N.txt"
    # The release's own statement, where the commit has one for this version, as scripts/prepare-signing.sh puts it in.
    local statement="$src/docs/changelogs/notes/$VERSION.txt"
    [ -f "$statement" ] || statement=""
    release_notes "Datapavan Basic and Datapavan Advanced $VERSION" "$commit" "$sequence" "$fingerprint" "$VERSION" \
        "basic advanced" "$basic_changes" "$advanced_changes" "$statement" >"$out/notes.txt"
    signify sign "$WORK/keys/data.der" "$WORK/payload-$step" "$out/datapavan-data-$sequence.pack"
    for edition in basic advanced; do
        local upper apk signer
        upper=$(tr 'a-z' 'A-Z' <<<"$edition")
        apk="datapavan-$edition-$VERSION.apk"
        cp "$WORK/signed/$edition-$apks.apk" "$out/$apk"
        if [ -n "$rotated" ]; then signer=B; else signer=A; fi
        cp "$WORK/keys/$edition-$signer.pem" "$keys/$([ "$edition" = basic ] && echo datapavan-release.pem || echo datapavan-advanced-release.pem)"
        sed -i "s/@@${upper}_APK_SHA256@@/$(sha256sum "$out/$apk" | cut -d' ' -f1)/; s/@@${upper}_FINGERPRINT@@/$(digest_of "$WORK/keys/$edition-$signer.pem")/" "$out/notes.txt"
        if [ -n "$rotated" ]; then
            # The offline step's line after a rotation (decision 3, step 5), below the block's certificate.
            sed -i "/^APK: $apk\$/,/^\$/ s/^\(Signing certificate SHA-256: .*\)\$/\1\nRotated from: $(digest_of "$WORK/keys/$edition-A.pem")/" "$out/notes.txt"
        fi
    done
    signify sign "$WORK/keys/notes.der" "$out/notes.txt" "$out/notes.txt.sig"
    cp "$WORK/keys/data.pub" "$keys/datapavan-data-9.pub"
    cp "$WORK/keys/notes.pub" "$keys/datapavan-notes-9.pub"
    (cd "$out" && sha256sum -- datapavan-*.apk "datapavan-data-$sequence.pack" notes.txt notes.txt.sig >SHA256SUMS)
    python3 -I "$src/scripts/verify-signed.py" "$out" "$commit" --keys "$keys" >"$WORK/verify-signed-$step.log" 2>&1 ||
        { cat "$WORK/verify-signed-$step.log" >&2; fail "verify-signed.py refuses the rehearsal's release at $step"; }
    say "ok: verify-signed.py checks the notes, pack, both APKs and SHA256SUMS of $step$([ -z "$rotated" ] || echo ", with its \"Rotated from:\" lines")"
    # A changed SHA256SUMS must be refused.
    cp -r "$out" "$out-bad"
    sed -i '1s/^./0/' "$out-bad/SHA256SUMS"
    if python3 -I "$src/scripts/verify-signed.py" "$out-bad" "$commit" --keys "$keys" >/dev/null 2>&1; then
        fail "verify-signed.py takes a SHA256SUMS that does not match"
    fi
    rm -rf "$out-bad"
}

# Step 7: a throwaway keystore's bundle split and recovered from each pair of shares, and its key signs.
shares_check() {
    # The bundle and what is recovered from the shares stay in memory, as key-shares.mjs requires (decision 4, K-9);
    # the shares go to three folders on the disk, as to three media.
    local dir="$WORK/shares" memory bundle
    rm -rf "$dir"
    mkdir -p "$dir/one" "$dir/two" "$dir/three"
    memory=$(mktemp -d /dev/shm/dp-rotation-shares.XXXXXX)
    mkdir -p "$memory/bundle"
    make_key "$memory/bundle/datapavan-rehearsal.p12" "shares"
    echo "$PASS" >"$memory/bundle/passphrase.txt"
    echo "Restore: keytool -list -keystore datapavan-rehearsal.p12" >"$memory/bundle/RESTORE.txt"
    bundle="$memory/bundle.tar"
    tar -C "$memory/bundle" -cf "$bundle" .
    node "$ROOT/scripts/key-shares.mjs" split "$bundle" --key datapavan-rehearsal --out "$dir/one" >/dev/null
    mv "$dir/one/datapavan-rehearsal-share-2-of-3.txt" "$dir/two/"
    mv "$dir/one/datapavan-rehearsal-share-3-of-3.txt" "$dir/three/"
    local shares=("$dir/one/datapavan-rehearsal-share-1-of-3.txt" "$dir/two/datapavan-rehearsal-share-2-of-3.txt" "$dir/three/datapavan-rehearsal-share-3-of-3.txt")
    for pair in 0:1 0:2 1:2; do
        local out="$memory/recovered-${pair/:/-}"
        node "$ROOT/scripts/key-shares.mjs" combine "${shares[${pair%:*}]}" "${shares[${pair#*:}]}" --out "$out.tar" >/dev/null
        mkdir -p "$out"
        tar -C "$out" -xf "$out.tar"
        # shellcheck disable=SC2046
        apksigner sign --ks "$out/datapavan-rehearsal.p12" --ks-key-alias key --ks-pass "pass:$(cat "$out/passphrase.txt")" \
            --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
            --out "$dir/recovered-${pair/:/-}.apk" "$WORK/unsigned/basic-n-d1.apk"
        local printed
        printed=$(apksigner verify --print-certs "$dir/recovered-${pair/:/-}.apk" | sed -n 's/^.*Signer.*certificate SHA-256 digest: //p' | sort -u)
        [ "$printed" = "$(digest_of "$memory/bundle/datapavan-rehearsal.pem")" ] ||
            { rm -rf "$memory"; fail "the key recovered from shares $pair signs with another certificate"; }
    done
    rm -rf "$memory"
    say "ok: step 7: a throwaway keystore split 2-of-3 with key-shares.mjs; each pair recovers it, and it signs with its certificate"
}

# ---------------------------------------------------------------------------------------------------------------------
# On an emulator.

stop_emulator() {
    [ -n "$STARTED_PID" ] || return 0
    adb -s "$ANDROID_SERIAL" emu kill >/dev/null 2>&1 || true
    for _ in $(seq 60); do kill -0 "$STARTED_PID" 2>/dev/null || break; sleep 1; done
    kill -9 "$STARTED_PID" 2>/dev/null || true
    STARTED_PID=""
}

boot() {
    local avd=$1 port
    for port in $(seq 5700 2 5798); do
        adb devices | grep_whole -q "^emulator-$port[[:space:]]" && continue
        ss -ltn 2>/dev/null | grep_whole -qE "[:.]($port|$((port + 1)))[[:space:]]" && continue
        break
    done
    export ANDROID_SERIAL=emulator-$port
    "$EMULATOR" -avd "$avd" -read-only -port "$port" -no-window -gpu swiftshader_indirect -noaudio -no-boot-anim \
        -camera-back none -no-snapshot -no-metrics -skin 1080x2400 >"$WORK/emulator-$avd.log" 2>&1 &
    STARTED_PID=$!
    timeout 300 adb wait-for-device || fail "$avd did not come up"
    for _ in $(seq 1 150); do
        [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
        sleep 2
    done
    [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] || fail "$avd did not boot"
    # As scripts/emulator-shards.sh leaves its emulators, and CI's: a phone's size, so that the checks' screens fit
    # (the AVDs without CI's pixel_7 profile; on dp-api35-ci, which has it since 2026-12-02, this changes nothing).
    adb shell wm size 1080x2400
    adb shell wm density 420
    adb shell settings put global window_animation_scale 0 >/dev/null
    adb shell settings put global transition_animation_scale 0 >/dev/null
    adb shell settings put global animator_duration_scale 0 >/dev/null
    adb shell input keyevent KEYCODE_WAKEUP >/dev/null
    adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
}

# Android's own record of the package's signers: "<current hashes>|<past hash:flags ...>", hashes as Java's
# Signature.hashCode() prints them in dumpsys.
signers_on_device() {
    adb shell dumpsys package "$1" | tr -d '\r' | python3 -I -c '
import re, sys
text = sys.stdin.read()
m = re.search(r"signatures=PackageSignatures\{[0-9a-f]+ version:\d+, signatures:\[([^\]]*)\], past signatures:\[([^\]]*)\]\}", text)
if not m:
    sys.exit("no signatures line")
print(m.group(1).replace(" ", "") + "|" + ",".join(p.strip().replace(" flags: ", ":") for p in m.group(2).split(",") if p.strip()))'
}

# Java's Arrays.hashCode of a certificate's DER bytes, as dumpsys prints a Signature, in hex.
java_hash() {
    openssl x509 -in "$1" -outform DER | python3 -I -c '
import sys
h = 1
for b in sys.stdin.buffer.read():
    h = (31 * h + (b - 256 if b > 127 else b)) & 0xFFFFFFFF
print(format(h, "x"))'
}

first_install() { adb shell dumpsys package "$1" | tr -d '\r' | sed -n 's/^ *firstInstallTime=//p' | head -1; }

# Android's last word on an install, "Success" or the failure; a refusal is an answer here, not an error of the script.
install_apk() { { adb install "$@" 2>&1 || true; } | tr -d '\r' | grep -v '^[[:space:]]*$' | tail -1; }
# Installs, and on a refusal prints Android's answer before failing.
installs() {
    LAST_ANSWER=$(install_apk "$@")
    [ "$LAST_ANSWER" = Success ] && return 0
    echo "  Android answered: $LAST_ANSWER" | tee -a "$RESULT" >&2
    return 1
}

own_copy_says() { # $1: package, $2: the text the self-check must show
    start_audit "$1" || fail "$1: no overview"
    tap_id settings || fail "$1: no settings"
    within 15 tap_text "Is this copy genuine?" || fail "$1: no self-check entry"
    sleep 1
    scroll_to "$2" || fail "$1: the self-check does not say \"$2\""
}

# A fresh install of a build from 0.2.0 on asks first (W9: ADR 0047's question in Basic, onboarding in Advanced): it is
# answered by taps as a user who answers "No" does, as scripts/smoke.sh and scripts/verify-network-release.sh do.
first_start() { # $1: package
    if [ "$1" = "$(package_of advanced)" ]; then
        profile_off_by_taps "$1"
        return
    fi
    adb shell input keyevent KEYCODE_WAKEUP </dev/null
    adb shell wm dismiss-keyguard </dev/null >/dev/null 2>&1 || true
    adb shell cmd locale set-app-locales "$1" --locales en </dev/null >/dev/null 2>&1 || true
    adb shell am start -n "$1/org.visadahyu.datapavan.MainActivity" </dev/null >/dev/null
    within 30 has_id profile-question || return 1
    choose_answer no || return 1
    tap_last_id profile-question-continue || return 1
    within 60 has_id nav-summary
}

device_steps() {
    local e=$1 avd=$2 pkg s="$WORK/signed/$1" api a b
    pkg=$(package_of "$e")
    api=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
    a=$(java_hash "$WORK/keys/$e-A.pem")
    b=$(java_hash "$WORK/keys/$e-B.pem")
    local where="$e on $avd (API $api)"
    adb uninstall "$pkg" >/dev/null 2>&1 || true

    # 1. N with A, and data of its own.
    installs "$s-n-A.apk" || fail "$where: N does not install"
    first_start "$pkg" || fail "$where: N's first start could not be answered by taps"
    start_audit "$pkg" || fail "$where: N shows no overview"
    local first files_before
    first=$(first_install "$pkg")
    files_before=$(adb shell "su 0 ls /data/data/$pkg/files /data/data/$pkg/shared_prefs" 2>/dev/null | tr -d '\r' | sort || true)
    [ "$(signers_on_device "$pkg")" = "$a|" ] || fail "$where: N's signer is not A: $(signers_on_device "$pkg")"

    # 2. The rotation: N+1 over N keeps the app and its data; Android reports B, with A in the past signers holding the
    # installed-data capability alone (1). An app that defined a permission of its own was refused here on 2026-11-30
    # (INSTALL_FAILED_DUPLICATE_PERMISSION), since A could no longer redefine it; the editions now define none.
    installs -r "$s-n1-B.apk" || fail "$where: N+1 over the lineage A, B with ADR 0049's flags is refused"
    [ "$(first_install "$pkg")" = "$first" ] || fail "$where: the update reinstalled the app"
    if [ -n "$files_before" ]; then
        local files_after
        files_after=$(adb shell "su 0 ls /data/data/$pkg/files /data/data/$pkg/shared_prefs" 2>/dev/null | tr -d '\r' | sort || true)
        [ "$files_after" = "$files_before" ] || fail "$where: the app's files changed with the update"
        data_note="its files kept"
    else
        data_note="its files not readable here (no root), the first install time kept"
    fi
    local signers
    signers=$(signers_on_device "$pkg")
    [[ $signers == "$b|$a:1,$b:"* ]] || fail "$where: after N+1 Android reports $signers, not B with A (capability 1) before it"
    say "ok: $where: 2. N+1 updates N, $data_note; the signer is B, past signers A (capabilities 1: installed data alone) then B"

    # 3. The old key alone.
    local answer
    answer=$(install_apk -r "$s-n2-A.apk")
    [[ $answer == *INSTALL_FAILED_UPDATE_INCOMPATIBLE* ]] || fail "$where: N+2 signed with A alone is not refused: $answer"
    # 4. The forged lineage, over N+1 and over N.
    answer=$(install_apk -r "$s-n2-C.apk")
    [[ $answer == *INSTALL_FAILED_UPDATE_INCOMPATIBLE* ]] || fail "$where: N+2 over A, C is not refused over N+1: $answer"
    say "ok: $where: 3. N+2 signed with A alone is refused; 4. N+2 over a lineage A, C is refused over N+1"

    # 5. The self-check on N+1: A and B recorded.
    own_copy_says "$pkg" "It matches Datapavan"
    screen_has "Only an earlier key" && fail "$where: N+1 with A and B in its data says only an older key matched"
    # A alone: N+1 with the data D2, as an update of the same version.
    installs -r "$s-n1-B-d2.apk" || fail "$where: N+1 with data D2 does not install over N+1"
    own_copy_says "$pkg" "It matches Datapavan"
    scroll_to "Only an earlier key of Datapavan matched" || fail "$where: with A alone, the self-check does not say only an older key matched"
    say "ok: $where: 5. the self-check of N+1: genuine with A and B in the data; genuine, \"only an earlier key\", with A alone"

    # A marked compromised: N (D3, signed with A) not confirmed; C's copy (over N) modified.
    adb uninstall "$pkg" >/dev/null
    installs "$s-n-d3-A.apk" || fail "$where: N with data D3 does not install"
    first_start "$pkg" || fail "$where: N with D3's first start could not be answered by taps"
    own_copy_says "$pkg" "It matches an official key of Datapavan, which Datapavan reported as leaked from $LEAKED"
    answer=$(install_apk -r "$s-n2-C.apk")
    [ "$answer" = Success ] || fail "$where: N+2 over A, C is refused over N: $answer"
    say "!! $where: 4. N+2 over a forged lineage A, C IS accepted over N, which has not updated: the race after a compromise"
    [[ $(signers_on_device "$pkg") == "$(java_hash "$WORK/keys/$e-C.pem")|$a:"* ]] || fail "$where: C's copy is not signed by C over A"
    own_copy_says "$pkg" "It does not match Datapavan"
    say "ok: $where: 5. with A marked compromised, N is not confirmed (\"reported as leaked from $LEAKED\") and C's copy is not genuine"
    if [ "$e" = advanced ]; then
        # C's copy judging itself is the attacker's code. What counts in the race is another app's view: Basic, with
        # the data D3, must judge Advanced's copy over the lineage A to C modified, not of an unknown key (K-6).
        local basic
        basic=$(package_of basic)
        adb uninstall "$basic" >/dev/null 2>&1 || true
        installs "$WORK/signed/basic-n-d3-A.apk" || fail "$where: Basic with data D3 does not install"
        first_start "$basic" || fail "$where: Basic's first start could not be answered by taps"
        start_audit "$basic" || fail "$where: Basic shows no overview"
        open_tab apps || fail "$where: Basic has no apps destination"
        tap_text "Datapavan Advanced" || fail "$where: Basic does not list Datapavan Advanced"
        within 15 screen_has "In plain words" || fail "$where: Advanced's page in Basic did not open within 15 s"
        open_sections
        scroll_to "This copy of Datapavan Advanced is not signed by its developer." ||
            fail "$where: Basic with A marked does not judge C's copy of Advanced modified"
        scroll_to "Modified copy" || fail "$where: Basic with A marked shows no \"Modified copy\" finding for C's copy of Advanced"
        say "ok: $where: 5. Basic with A marked judges Advanced's copy over the lineage A, C modified (\"Modified copy\")"
        adb uninstall "$basic" >/dev/null
    fi

    # 6. The default targeting must install too; what Android then reports as the signer is recorded: A through v3.0
    # below Android 13, B through v3.1 from 13 on.
    adb uninstall "$pkg" >/dev/null
    installs "$s-n-A.apk" || fail "$where: N does not install again"
    installs -r "$s-n1-default.apk" || fail "$where: N+1 with the default targeting is refused over N"
    signers=$(signers_on_device "$pkg")
    case ${signers%%|*} in
        "$a") seen="A, the old key (v3.0)" ;;
        "$b") seen="B, the new key (v3.1)" ;;
        *) fail "$where: with the default targeting Android reports neither A nor B ($signers)" ;;
    esac
    say "ok: $where: 6. the default targeting installs over N; Android reports $seen as the signer"
    adb uninstall "$pkg" >/dev/null 2>&1 || true
}

run_avd() {
    local avd=$1
    boot "$avd"
    # shellcheck source=scripts/adb-ui.sh
    . "$ROOT/scripts/adb-ui.sh"
    is_emulator || fail "$ANDROID_SERIAL is not an emulator"
    say "== $avd: Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $(adb shell getprop ro.build.version.sdk | tr -d '\r')), $ANDROID_SERIAL"
    for edition in ${EDITIONS//,/ }; do device_steps "$edition" "$avd"; done
    stop_emulator
}

signed_check() {
    local avd=$1
    boot "$avd"
    for edition in ${EDITIONS//,/ }; do
        # Advanced's memory is compared with the unsigned APK its signed N was made from (W9 part 4).
        unsigned=()
        [ "$edition" != advanced ] || unsigned=("$WORK/unsigned/advanced-n-d1.apk")
        "$WORK/src/scripts/verify-signed-release.sh" "$WORK/release-n-d1" "$edition" "${unsigned[@]}" \
            >"$WORK/signed-check-$edition.log" 2>&1 ||
            { tail -30 "$WORK/signed-check-$edition.log" >&2; fail "verify-signed-release.sh $edition on $avd"; }
        say "ok: $edition on $avd: verify-signed-release.sh passes on the rehearsal's signed N ($(tail -1 "$WORK/signed-check-$edition.log"))"
    done
    stop_emulator
}

if [ ! -f "$WORK/prepared" ]; then
    prepare
else
    # shellcheck disable=SC1091
    . "$WORK/versions"
    say "== reusing the keys and APKs in $WORK"
fi
[ -z "$PREPARE_ONLY" ] || { say "== prepared in $WORK"; exit 0; }
for avd in ${AVDS//,/ }; do run_avd "$avd"; done
[ -z "$SIGNED_CHECK" ] || signed_check "$SIGNED_CHECK"
say "PASS: the rotation rehearsal, $(date -u +%Y-%m-%d), emulators: ${AVDS//,/, }; nothing from this run may be published"
