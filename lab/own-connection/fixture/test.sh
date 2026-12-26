#!/usr/bin/env bash
# The connection fixture's roles (ConnLink.java, ConnRole.java) on this computer against the real server, for some seconds: each
# keeps, drops, polls or leaves idle its connection as its role says, by its own log and by the server's
# (fixture/test/ConnRolesTest.java). What needs Android (ConnWork.java) is not in it.
#
#   lab/own-connection/fixture/test.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK=$(mktemp -d)
SERVER=""
trap '[ -z "$SERVER" ] || kill "$SERVER" 2>/dev/null || true; rm -rf "${WORK:?}"' EXIT
fail() { echo "lab/own-connection/fixture/test.sh: $1" >&2; cat "$WORK/said.txt" >&2; exit 1; }

for name in server stranger; do
    openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -nodes -days 1 -subj "/CN=a lab test ($name)" \
        -keyout "$WORK/$name.key" -out "$WORK/$name.crt" 2>/dev/null
done
cat "$WORK/server.key" "$WORK/server.crt" >"$WORK/server.pem"
src=$HERE/src/org/visadahyu/lab/connfixture
# -XDsuppressNotes: the JDK's own socket options are named by the test alone.
javac -XDsuppressNotes -nowarn -d "$WORK/classes" "$src/ConnLink.java" "$src/ConnRole.java" "$HERE/test/ConnRolesTest.java"
python3 -I "$HERE/../server.py" --port 0 --pem "$WORK/server.pem" --log "$WORK/server.jsonl" >"$WORK/said.txt" 2>&1 &
SERVER=$!
port=""
for _ in $(seq 1 600); do
    port=$(sed -n 's/^the connection server listens on port \([0-9]*\)$/\1/p' "$WORK/said.txt")
    [ -z "$port" ] || break
    sleep 0.1
done
[ -n "$port" ] || fail "the server did not start"
timeout 200 java -cp "$WORK/classes" org.visadahyu.lab.connfixture.ConnRolesTest "127.0.0.1:$port" "$WORK/server.crt" "$WORK/stranger.crt" \
    >>"$WORK/said.txt" 2>&1 || fail "a role did not do what it says"
kill "$SERVER"
wait "$SERVER" 2>/dev/null || true
SERVER=""
seen() { grep -c "\"role\": \"$1\".*\"what\": \"$2\"" "$WORK/server.jsonl" || true; }
[ "$(seen ping beat)" -ge 7 ] && [ "$(seen message open)" -ge 2 ] && [ "$(seen stack open)" = 1 ] && [ "$(seen stack beat)" = 0 ] &&
    [ "$(seen poll open)" -ge 2 ] && [ "$(seen kept open)" = 1 ] && [ "$(seen pool open)" -ge 2 ] && [ "$(seen stranger open)" = 0 ] &&
    [ "$(seen ticks beat)" = 0 ] && [ "$(seen pinged beat)" -ge 3 ] && [ "$(seen talks beat)" = 3 ] && [ "$(seen late asked)" = 1 ] ||
    { cat "$WORK/server.jsonl" >>"$WORK/said.txt"; fail "the server saw other than what the roles say"; }
echo "== lab/own-connection/fixture/test.sh passed: each role against the lab's server"
