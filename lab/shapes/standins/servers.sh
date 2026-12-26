# SPDX-License-Identifier: Apache-2.0
# Files in the place of the study's programs and their servers, for a runner's test (test-study.sh): `programs FOLDER TSV` makes them into FOLDER and their list into TSV, as
# programs.tsv has the real ones. The two APKs are words; the servers are packages of a script each, which binds the port its settings name and says in
# its log what the real one says when somebody is in.
programs() {
    local at=$1 tsv=$2 made
    made=$(mktemp -d "$T/debs.XXXXXX")
    mkdir -p "$at/mumla" "$at/luanti" "$at/servers" "$made/DEBIAN" "$made/usr/bin" "$made/usr/libexec/luanti" "$made/usr/share"
    echo mumla >"$at/mumla/mumla.apk"; echo luanti >"$at/luanti/luanti.apk"
    cat >"$made/usr/bin/mumble-server" <<'P'
#!/usr/bin/env python3
import re, socket, sys
path = sys.argv[sys.argv.index("-ini" if "-ini" in sys.argv else "--config") + 1]
port = int(re.search(r"^port ?= ?(\d+)", open(path).read(), re.MULTILINE)[1])
s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
s.bind(("127.0.0.1", port))
said = "<W>2027-01-01 00:00:00.000 1 => <1:lab(-1)> Authenticated" if "-ini" in sys.argv else "2027-01-01 00:00:00: ACTION[Server]: lab [127.0.0.1] joins game. List of players: lab"
while True:
    if s.recv(2000) == b"join":
        print(said, file=sys.stderr, flush=True)
P
    cp "$made/usr/bin/mumble-server" "$made/usr/libexec/luanti/luantiserver"; chmod +x "$made/usr/bin/mumble-server" "$made/usr/libexec/luanti/luantiserver"
    printf '%s\n' "Package: standin" "Version: 1" "Architecture: all" "Maintainer: nobody <nobody@localhost>" "Description: a stand-in" >"$made/DEBIAN/control"
    dpkg-deb --root-owner-group -b "$made" "$at/servers/both.deb" >/dev/null && rm -rf "$made"
    (cd "$at" && for name in mumla/mumla.apk luanti/luanti.apk servers/both.deb; do printf '%s\t%s\n' "$(sha256sum "$name" | cut -d' ' -f1)" "$name"; done) >"$tsv"
}
