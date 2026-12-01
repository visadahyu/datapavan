#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Writes the certificates that AttestationRootsTest and TrustChangesTest add to Google's attestation roots, as a pack
# signed with a stolen data key could (the threat model's fixes, review O-C1): a root of the pack's own, the same root
# as a TRUSTED CERTIFICATE (OpenSSL's form, with trust settings after the certificate), and a PKCS#7 bag that holds it
# with Google's roots of data/attestation. Run from anywhere; it needs OpenSSL 3, and the key it makes is thrown away,
# so each run writes new certificates.
#
#   android/shared/src/test/resources/attestation/generate.sh
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
DATA=../../../../../../data/attestation
work=$(mktemp -d "${TMPDIR:-/tmp}/attestation-roots.XXXXXX")
trap 'rm -rf "$work"' EXIT

openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$work/own.key" 2>/dev/null
openssl req -new -x509 -key "$work/own.key" -subj "/CN=A pack's own root" -days 7300 \
    -addext "basicConstraints=critical,CA:TRUE" -addext "keyUsage=critical,keyCertSign" -out own-root.pem
openssl x509 -in own-root.pem -trustout -addtrust anyExtendedKeyUsage -out own-root-trusted.pem
openssl crl2pkcs7 -nocrl -certfile own-root.pem -certfile "$DATA/google-roots.pem" -out own-root-bag.pem
