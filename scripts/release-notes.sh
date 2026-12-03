# shellcheck shell=bash
# The release notes' text (ADR 0049, decision 6), sourced by scripts/prepare-signing.sh, which writes them with
# placeholders for the offline boots to fill in, and by scripts/rotation-rehearsal.sh, which fills them as the boots
# would, so that the rehearsal checks the very format a release uses. scripts/verify-signed.py reads it.
#
#   release_notes TITLE COMMIT SEQUENCE FINGERPRINT VERSION EDITIONS BASIC_CHANGES ADVANCED_CHANGES [STATEMENT]
#
# TITLE is "Datapavan Basic and Datapavan Advanced <version>", or one edition's name and version for a rehearsal of
# one edition. EDITIONS is "basic advanced", "basic" or "advanced"; the CHANGES are the files of each edition's
# changelog. Each edition's block holds @@<EDITION>_APK_SHA256@@ and @@<EDITION>_FINGERPRINT@@ (EDITION in capitals).
# STATEMENT, where given, is the release's own text, docs/changelogs/notes/<version>.txt: what changed in what it
# teaches, that it is a preview, and each release gate of ADR 0039 it has not met, named ("A gate that cannot be met
# yet is named in the release's notes"). It follows ADR 0045 decision 4's sentence. None of its lines may be an
# edition's name alone, which verify-signed.py reads as an edition's block.

release_edition_name() {
    case $1 in
        basic) echo "Datapavan Basic" ;;
        advanced) echo "Datapavan Advanced" ;;
    esac
}

release_notes() {
    local title=$1 commit=$2 sequence=$3 fingerprint=$4 version=$5 editions=$6 basic_changes=$7 advanced_changes=$8
    local statement=${9:-}
    # The statement may not make a block of its own for verify-signed.py, nor leave a placeholder behind.
    if [ -n "$statement" ] && { grep -qxE 'Datapavan (Basic|Advanced)' "$statement" || grep -qF '@@' "$statement"; }; then
        echo "release_notes: ${statement##*/} has a line that is an edition's name alone, or holds @@" >&2
        return 1
    fi
    local edition upper changes
    printf '%s\n\nCommit: %s\nData pack: datapavan-data-%s.pack\nData pack fingerprint: %s\n' \
        "$title" "$commit" "$sequence" "$fingerprint"
    for edition in $editions; do
        upper=$(tr 'a-z' 'A-Z' <<<"$edition")
        printf '\n%s\nAPK: datapavan-%s-%s.apk\nAPK SHA-256: @@%s_APK_SHA256@@\nSigning certificate SHA-256: @@%s_FINGERPRINT@@\n' \
            "$(release_edition_name "$edition")" "$edition" "$version" "$upper" "$upper"
    done
    for edition in $editions; do
        changes=$basic_changes
        [ "$edition" = basic ] || changes=$advanced_changes
        printf '\nWhat changed in %s %s:\n%s\n' "$(release_edition_name "$edition")" "$version" "$(cat "$changes")"
    done
    printf '\n%s\n' "Genuine Datapavan Basic never has internet access. Genuine Datapavan Advanced uses it only for your apps'
traffic and to look up names. It sends nothing to the project. It never asks for your camera, microphone, location,
contacts, messages or call log. No Datapavan app ever asks you for money. The privacy policy lists each connection:
https://datapavan.org/privacy/#what-datapavan-advanced-connects-to"
    [ -z "$statement" ] || printf '\n%s\n' "$(cat "$statement")"
    printf '\n%s\n' "Build provenance: CI built this release's unsigned files from the commit above, and GitHub's attestation for them is
checked with \"gh attestation verify\". It covers CI's unsigned files only. To tie each signed APK to them, compare it with
CI's unsigned file with \"apksigcopier compare\"; docs/PROVENANCE.md has the steps. CI is the one builder independent of
the developer's computer; nothing here says anyone outside the project has reviewed the code."
}
