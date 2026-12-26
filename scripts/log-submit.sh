#!/usr/bin/env bash
# Enters a release's files in the public record (ADR 0062; docs/RELEASE.md, step 8), from the requests that the offline
# system signed. No key of the project's is here: a request is public, and this computer can add nothing to it.
#
#   scripts/log-submit.sh --check SIGNED SIGNED_LOG VERSION
#       offline, right after verify-signed.py: each request in SIGNED_LOG holds the hash of the file beside it in SIGNED and is
#       signed with the project's key in keys/, read by sigsum-submit too, which sends nothing
#   scripts/log-submit.sh --submit SIGNED SIGNED_LOG VERSION OUT --step-7 COMMIT [--token KEY]
#       after every check of step 7 has passed, whose record COMMIT put into docs/network-memory.md on main, and once main has the
#       files' rows in transparency/published.tsv: enters each file, checks each proof by three readings, and writes the
#       proofs as they are published to OUT, with the policy's witnesses alone, and OUT/datapavan-VERSION.proofs; the whole
#       ones go to transparency/proofs. Run again, it goes on where it stopped: a file that has its proof is not entered twice. KEY is the private half of the rate-limit key whose public half is
#       in the TXT record under _sigsum_v1.datapavan.org
#   scripts/log-submit.sh --self-test
#
# A release goes in only after its checks: a log cannot forget, and a file that is entered and never published stays there
# under the project's name for ever.
set -euo pipefail

ROOT="${LOG_SUBMIT_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}"
ENGINE="${ENGINE_PROOF:-$ROOT/core/target/debug/examples/proof}"
DOMAIN=datapavan.org

die() {
    echo "log-submit.sh: $*" >&2
    exit 1
}

# The newest submit key in keys/, in hex: the last 32 bytes of what signify writes.
submit_key() {
    local file
    file=$(find "$ROOT/keys" -name 'datapavan-record-*.pub' | sort -V | tail -1)
    [ -n "$file" ] || die "keys/ holds no datapavan-record-N.pub"
    sed -n 2p "$file" | base64 -d | tail -c 32 | od -An -v -tx1 | tr -d ' \n'
}

# The policy that new proofs are collected under: the last row of the dataset's table that has no end.
policy_name() { awk -F '\t' '!/^#/ && $3 == "-" { name = $1 } END { print name }' "$ROOT/data/transparency/policies.tsv"; }

# The names of the release's files that are entered, from its SHA256SUMS: the APKs, the pack and the notes.
entered() { sed -n 's/^[0-9a-f]\{64\}  //p' "$1/SHA256SUMS" | grep -E '^(datapavan-(basic|advanced)-[0-9.]+\.apk|datapavan-data-[0-9]+\.pack|notes\.txt)$'; }

field() { sed -n "s/^$1=\([0-9a-f]*\)\$/\1/p" "$2"; }

check() {
    local signed=$1 log=$2 version=$3 name request key files
    for file in "$signed" "$log"; do [ -f "$file/SHA256SUMS" ] || die "$file has no SHA256SUMS"; done
    (cd "$signed" && sha256sum --quiet --strict -c SHA256SUMS) || die "the files in $signed are not those of its SHA256SUMS"
    (cd "$log" && sha256sum --quiet --strict -c SHA256SUMS) || die "the requests in $log are not those of its SHA256SUMS"
    key=$(submit_key)
    files=$(entered "$signed")
    [ "$(wc -l <<<"$files")" = 4 ] || die "$signed has not the four files that are entered: $files"
    grep -qx "datapavan-basic-$version.apk" <<<"$files" || die "$signed is not the release $version"
    [ "$(find "$log" -name '*.req' -printf '%f\n' | sort)" = "$(sed 's/$/.req/' <<<"$files" | sort)" ] || die "$log does not hold one request for each of the four files"
    while IFS= read -r name; do
        request=$log/$name.req
        [ "$(wc -l <"$request")" = 3 ] || die "$name.req has not three lines"
        [ "$(field message "$request")" = "$(sha256sum <"$signed/$name" | cut -c1-64)" ] || die "$name.req is for another file"
        [ "$(field public_key "$request")" = "$key" ] || die "$name.req is signed with another key than the one in keys/"
        python3 -I - "$ROOT/scripts" "$request" <<'PY' || die "$name.req: its signature is not valid"
import sys
sys.path.insert(0, sys.argv[1])
import sigsum_ref as ref
fields = {name: bytes.fromhex(value) for name, value in (line.split("=") for line in open(sys.argv[2]).read().splitlines())}
sys.exit(not ref.OPENSSL.verify(fields["public_key"], ref.leaf_message(fields["message"]), fields["signature"]))
PY
        sigsum-submit --leaf-hash <"$request" >/dev/null 2>&1 || die "sigsum-submit does not take $name.req"
        echo "ok: $name.req is this file's, signed with the project's key"
    done <<<"$files"
}

submit() {
    local signed=$1 log=$2 version=$3 out=$4 step=$5 token=$6 policy name listed key hash requests=()
    check "$signed" "$log" "$version"
    [ -x "$ENGINE" ] || die "no $ENGINE: cargo build --locked --manifest-path core/Cargo.toml -p datapavan-engine --example proof"
    git -C "$ROOT" fetch --quiet origin main
    # Step 7's record, which this asks for and cannot judge. (grep reads to the end: with -q it stops at the first line, and
    # under pipefail git's broken pipe would read as "nothing about it".)
    git -C "$ROOT" merge-base --is-ancestor "$step" FETCH_HEAD 2>/dev/null || die "$step is not on main: step 7's record comes first"
    git -C "$ROOT" show --format= "$step" -- docs/network-memory.md | grep "^+.*${version//./\\.}" >/dev/null ||
        die "$step adds nothing about $version to docs/network-memory.md: a release is entered only after every check of step 7"
    # The rows first, or the monitor would take the project's own entry for a stranger's.
    git -C "$ROOT" show FETCH_HEAD:transparency/published.tsv | cmp -s - "$ROOT/transparency/published.tsv" ||
        die "transparency/published.tsv is not main's: the rows go to main before the files are entered"
    python3 -I "$ROOT/scripts/check-published.py" --sums "$signed/SHA256SUMS" "$version" || die "main has not the rows of these files"

    policy=$ROOT/data/transparency/policy-$(policy_name).txt
    mkdir -p "$out/whole"
    while IFS= read -r name; do requests+=("$log/$name.req"); done < <(entered "$signed")
    sigsum-submit -p "$policy" ${token:+-a "$token" -d "$DOMAIN"} -O "$out/whole" "${requests[@]}" ||
        die "not every file has its proof: nothing is published; run this again, and it goes on with what is missing"

    key=$(submit_key)
    { printf 'ssh-ed25519 '; { printf '\0\0\0\x0bssh-ed25519\0\0\0\x20'; printf "$(sed 's/../\\x&/g' <<<"$key")"; } | base64 -w 0; echo " datapavan"; } >"$out/key.pub"
    mkdir -p "$ROOT/transparency/proofs"
    while IFS= read -r name; do
        hash=$(sha256sum <"$signed/$name" | cut -c1-64)
        # A log gives every witness's line, some of witnesses that no policy here names; the readings are of what is published.
        python3 -I "$ROOT/scripts/check-published.py" --short "$(policy_name)" "$out/whole/$name.proof" "$out/$name.proof"
        sigsum-verify -k "$out/key.pub" -p "$policy" "$out/$name.proof" <"$signed/$name" || die "sigsum-verify refuses the proof of $name"
        [[ $("$ENGINE" "$out/$name.proof" "$hash" "$key" "$policy") == "OK 0 0 "[0-9]* ]] || die "the engine refuses the proof of $name"
        python3 -I "$ROOT/scripts/sigsum_ref.py" --verify "$out/$name.proof" --policy "$policy" --key "$key" "$signed/$name" >/dev/null ||
            die "sigsum_ref.py refuses the proof of $name"
        listed=$name
        [ "$name" != notes.txt ] || listed=datapavan-notes-$version.txt
        cp "$out/whole/$name.proof" "$ROOT/transparency/proofs/$listed.proof"
        echo "ok: $name is in the public record, by three readings"
    done < <(entered "$signed")
    rm -f "$out/key.pub"
    python3 -I "$ROOT/scripts/check-published.py" --release "$version" "$out/datapavan-$version.proofs"
    echo "== entered: commit transparency/proofs, then publish the files with their proofs from $out"
}

# A release of made-up files in a repository of the test's own, with stand-ins for the tools: the made-up log's proofs, and
# each refusal by breaking one thing.
self_test() {
    local work repo here
    here=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
    work=$(mktemp -d)
    trap 'rm -rf "$work"' RETURN
    repo=$work/repo
    mkdir -p "$work/bin" "$repo"/{keys,scripts/testdata,data/transparency,transparency,docs} "$work"/{signed,log}
    cp "$here"/scripts/{sigsum_ref.py,check-published.py} "$repo/scripts/"
    cp "$here/scripts/testdata/public-record-test.tsv" "$repo/scripts/testdata/"
    python3 -I - "$work" <<'PY'
import base64, pathlib, sys
work = pathlib.Path(sys.argv[1])
repo = work / "repo"
sys.path.insert(0, str(repo / "scripts"))
import sigsum_ref as ref
made, policy, rows, sums = ref.Made(), ref.policies()["test"], "", ""
(repo / "keys/datapavan-record-1.pub").write_text("x\n" + base64.b64encode(b"Ed12345678" + made.keys["submit"][1]).decode() + "\n")
(repo / "data/transparency/policy-test.txt").write_bytes(policy)
ended = ref.policies()["nested"]
(repo / "data/transparency/policy-ended.txt").write_bytes(ended)
(repo / "data/transparency/policies.tsv").write_text(f"# x\ntest\t{ref.sha256(policy).hex()}\t-\nended\t{ref.sha256(ended).hex()}\t2027-01-01\n")
(repo / "data/PACK").write_text("sequence 4\ndate 2027-01-20\n")
for name in ("datapavan-basic-0.3.0.apk", "datapavan-advanced-0.3.0.apk", "datapavan-data-4.pack", "notes.txt", "notes.txt.sig"):
    content = f"the file {name}\n".encode()
    (work / "signed" / name).write_bytes(content)
    message = ref.sha256(content)
    sums += f"{message.hex()}  {name}\n"
    if name != "notes.txt.sig":
        rows += f"{name}\t{message.hex()}\t0.3.0\t2027-01-20\ttest\tpublished\n"
        (work / "log" / f"{name}.req").write_text(f"message={message.hex()}\nsignature={made.sign('submit', ref.leaf_message(message)).hex()}\npublic_key={made.keys['submit'][1].hex()}\n")
(work / "signed/SHA256SUMS").write_text(sums)
(work / "rows").write_text(rows)
PY
    (cd "$work/log" && sha256sum -- *.req >SHA256SUMS)
    # The stand-ins: a request's proof from the made-up log, and "yes" of the two other readings, each asked for in the log.
    cat >"$work/bin/sigsum-submit" <<PY
#!/usr/bin/env python3
import pathlib, sys
sys.path.insert(0, "$repo/scripts")
import sigsum_ref as ref
if "--leaf-hash" in sys.argv: sys.exit("signature=" not in sys.stdin.read())
if pathlib.Path("$work/log-down").exists(): sys.exit("no log answers")
out = pathlib.Path(sys.argv[sys.argv.index("-O") + 1])
for request in sys.argv[sys.argv.index("-O") + 2:]:
    message = bytes.fromhex(open(request).readline().strip()[len("message="):])
    (out / pathlib.Path(request).name.replace(".req", ".proof")).write_text(ref.Made().proof(message, seen=(("w1", ref.T1), ("stranger1", ref.T1), ("w2", ref.T2))))
PY
    printf '#!/bin/sh\necho sigsum-verify >>"%s/asked"\n' "$work" >"$work/bin/sigsum-verify"
    printf '#!/bin/sh\necho engine >>"%s/asked"; echo "OK 0 0 1798000100 2"\n' "$work" >"$work/bin/engine"
    chmod +x "$work"/bin/*
    local git=(git -C "$repo" -c user.name=x -c user.email=x@example.org -c commit.gpgsign=false)
    git -C "$repo" init -q -b main
    printf '# rows\n' >"$repo/transparency/published.tsv"
    echo "a record" >"$repo/docs/network-memory.md"
    "${git[@]}" add -A && "${git[@]}" commit -q -m first
    # A long record, the release's name in its first line.
    { echo "0.3.0: every check passed"; seq 1 60000; } >>"$repo/docs/network-memory.md"
    "${git[@]}" commit -q -a -m "step 7"
    git -C "$repo" remote add origin "$repo"

    local step
    step=$(git -C "$repo" rev-parse HEAD)
    attempt() {
        PATH="$work/bin:$PATH" LOG_SUBMIT_ROOT=$repo ENGINE_PROOF=$work/bin/engine \
            bash "$here/scripts/log-submit.sh" "$@" >"$work/said" 2>&1
    }
    refused() { # what, the words, the arguments
        local what=$1 words=$2
        shift 2
        ! attempt "$@" || { echo "log-submit.sh --self-test: $what passes" >&2; exit 1; }
        grep -q -- "$words" "$work/said" || { echo "log-submit.sh --self-test: $what is refused for another reason: $(tail -1 "$work/said")" >&2; exit 1; }
    }
    local all=("$work/signed" "$work/log" 0.3.0)
    attempt --check "${all[@]}" || { cat "$work/said" >&2; exit 1; }
    refused "no rows on main" "main has not the rows" --submit "${all[@]}" "$work/out" --step-7 "$step"
    cat "$work/rows" >>"$repo/transparency/published.tsv"
    refused "rows that are not on main" "is not main's" --submit "${all[@]}" "$work/out" --step-7 "$step"
    "${git[@]}" commit -q -a -m rows
    refused "a step 7 of another release" "adds nothing about 0.3.0" --submit "${all[@]}" "$work/out" --step-7 "$(git -C "$repo" rev-parse HEAD)"
    refused "no step 7" "usage" --submit "${all[@]}" "$work/out"
    : >"$work/log-down"
    refused "a log that does not answer" "nothing is published" --submit "${all[@]}" "$work/out" --step-7 "$step"
    rm "$work/log-down"
    attempt --submit "${all[@]}" "$work/out" --step-7 "$step" || { cat "$work/said" >&2; exit 1; }
    [ "$(sort "$work/asked" | uniq -c | tr -s ' ' | paste -sd, -)" = " 4 engine, 4 sigsum-verify" ] || { echo "log-submit.sh --self-test: not every proof was read three times" >&2; exit 1; }
    grep -c '^file ' "$work/out/datapavan-0.3.0.proofs" | grep -qx 4 && [ -f "$repo/transparency/proofs/datapavan-notes-0.3.0.txt.proof" ] ||
        { echo "log-submit.sh --self-test: the proofs were not written" >&2; exit 1; }
    [ "$(grep -c '^cosignature=' "$work/out/notes.txt.proof")" = 2 ] && [ "$(grep -c '^cosignature=' "$repo/transparency/proofs/datapavan-notes-0.3.0.txt.proof")" = 3 ] ||
        { echo "log-submit.sh --self-test: the published proof has not the policy's witnesses alone" >&2; exit 1; }
    # One thing wrong at a time in the requests.
    local request=$work/log/notes.txt.req
    cp "$request" "$work/kept"
    broken() { # what, the words, sed's change
        sed "$3" "$work/kept" >"$request"
        (cd "$work/log" && sha256sum -- *.req >SHA256SUMS)
        refused "$1" "$2" --check "${all[@]}"
        cp "$work/kept" "$request"
    }
    broken "another file's request" "is for another file" "s/^message=../message=00/"
    broken "another key's request" "another key" "s/^public_key=../public_key=00/"
    broken "a signature changed" "signature is not valid" "s/^signature=../signature=00/"
    broken "a line more" "not three lines" '$a more=1'
    refused "a request changed after its sums" "not those of its SHA256SUMS" --check "${all[@]}"
    (cd "$work/log" && rm notes.txt.req && sha256sum -- *.req >SHA256SUMS)
    refused "a request left out" "one request for each" --check "${all[@]}"
    echo "ok: a release is entered once its checks and rows are on main, and each of 11 faults stops it"
}

usage() { die "usage: --check SIGNED SIGNED_LOG VERSION | --submit SIGNED SIGNED_LOG VERSION OUT --step-7 COMMIT [--token KEY] | --self-test"; }

case "${1:-}" in
    --check) [ $# = 4 ] || usage; check "${@:2}" ;;
    --submit)
        [ $# = 7 ] && [ "$6" = --step-7 ] || { [ $# = 9 ] && [ "$6" = --step-7 ] && [ "$8" = --token ]; } || usage
        submit "$2" "$3" "$4" "$5" "$7" "${9:-}"
        ;;
    --self-test) self_test ;;
    *) usage ;;
esac
