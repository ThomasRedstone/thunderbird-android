#!/bin/bash
# Proves the test mail server keeps an idle IMAP connection open as a real server would. GreenMail's default drops a
# client after 30 s without a command; a loaded PC can take that long between two commands of one sync (it is still
# storing the previous FETCH), and the next command then reads end-of-stream. RFC 3501 5.4 asks for at least 30 minutes.
# Needs RT_SERVER_CP (see ../README.md). Takes about RT_IDLE_TEST_SECS (default 35) seconds.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
CP=${RT_SERVER_CP:?set RT_SERVER_CP to the greenmail and jakarta.mail jars}
IDLE=${RT_IDLE_TEST_SECS:-35}
W=$(mktemp -d "${TMPDIR:-/tmp}/rt-server-idle.XXXXXX")
SRV_PID=
cleanup() {
  [ -n "$SRV_PID" ] && grep -q RunthroughServer "/proc/$SRV_PID/cmdline" 2>/dev/null && kill "$SRV_PID"
  rm -rf "$W"
}
trap cleanup EXIT
fail() { echo "FAIL  $*"; exit 1; }

mkdir -p "$W/classes" "$W/srv"
javac -cp "$CP" -d "$W/classes" "$HERE/../server/RunthroughServer.java" >"$W/javac.log" 2>&1 || fail "javac: $(cat "$W/javac.log")"
keytool -genkeypair -alias rt -keyalg RSA -keysize 2048 -validity 1 -dname CN=runthrough -ext "SAN=ip:127.0.0.1" \
  -storetype PKCS12 -keystore "$W/gm.p12" -storepass rtpass1 -keypass rtpass1 >/dev/null 2>&1 || fail "keytool"
port() { # a port nobody listens on
  local p
  while :; do p=$((20000 + RANDOM % 20000)); ss -ltn | grep -q ":$p " || { echo "$p"; return; }; done
}
IMAPS=$(port); SMTPS=$(port)
java -Djava.awt.headless=true -cp "$W/classes:$CP" RunthroughServer 127.0.0.1 "$W/gm.p12" "$W/srv" "$IMAPS" "$SMTPS" >"$W/server.log" 2>&1 &
SRV_PID=$!
for _ in $(seq 1 60); do [ -f "$W/srv/ready" ] && break; sleep 1; done
[ -f "$W/srv/ready" ] || fail "server did not start: $(tail -3 "$W/server.log")"

# One IMAP session: log in, stay silent for IDLE seconds, then NOOP and LOGOUT.
out=$( { echo "a1 LOGIN test rt-password-1"; sleep "$IDLE"; echo "a2 NOOP"; sleep 2; echo "a3 LOGOUT"; sleep 2; } |
  timeout $((IDLE + 30)) openssl s_client -quiet -connect "127.0.0.1:$IMAPS" 2>/dev/null | tr -d '\r')
grep -q "^a1 OK" <<<"$out" || fail "login: $out"
grep -q "^a2 OK" <<<"$out" || fail "the server dropped a connection idle for ${IDLE}s: $out"
echo "ok    idle connection kept for ${IDLE}s"
