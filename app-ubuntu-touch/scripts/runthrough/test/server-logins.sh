#!/bin/bash
# Proves the test mail server's password control and login counts, which the wrong-password step relies on: "password NEW"
# in cmd.txt makes the saved password fail, and state.txt counts each accepted and each refused password check.
# Needs RT_SERVER_CP (see ../README.md). Takes about 15 seconds.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
CP=${RT_SERVER_CP:?set RT_SERVER_CP to the greenmail and jakarta.mail jars}
W=$(mktemp -d "${TMPDIR:-/tmp}/rt-server-logins.XXXXXX")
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

login() { # login PASSWORD: the tagged reply to one IMAP LOGIN as user "test"
  { echo "a1 LOGIN test $1"; sleep 1; echo "a2 LOGOUT"; sleep 1; } |
    timeout 20 openssl s_client -quiet -connect "127.0.0.1:$IMAPS" 2>/dev/null | tr -d '\r' | grep '^a1 '
}
counts() { # "ACCEPTED REFUSED" once state.txt has been rewritten after the last login
  sleep 1.5
  awk '$1=="authAccepted" {a=$2} $1=="authRefused" {r=$2} END {print a " " r}' "$W/srv/state.txt"
}

[ "$(counts)" = "0 0" ] || fail "counts before any login: $(counts)"
grep -q "^a1 OK" <<<"$(login rt-password-1)" || fail "the seeded password was refused"
[ "$(counts)" = "1 0" ] || fail "after one good login, counts are $(counts), want 1 0"
grep -q "^a1 NO" <<<"$(login wrong)" || fail "a wrong password was accepted"
[ "$(counts)" = "1 1" ] || fail "after one refused login, counts are $(counts), want 1 1"
echo "ok    logins counted (accepted, refused)"

echo "password rt-password-2" >>"$W/srv/cmd.txt"
sleep 1.5
grep -q "^a1 NO" <<<"$(login rt-password-1)" || fail "the old password still works after \"password rt-password-2\""
grep -q "^a1 OK" <<<"$(login rt-password-2)" || fail "the new password does not work"
[ "$(counts)" = "2 2" ] || fail "after the change, counts are $(counts), want 2 2"
# the user's mail is still there for the new login (the counting stand-in passes the mailbox through)
out=$( { echo "a1 LOGIN test rt-password-2"; sleep 1; echo "a2 SELECT INBOX"; sleep 1; echo "a3 LOGOUT"; sleep 1; } |
  timeout 20 openssl s_client -quiet -connect "127.0.0.1:$IMAPS" 2>/dev/null | tr -d '\r')
grep -q '^\* 8 EXISTS' <<<"$out" || fail "the seeded Inbox is not visible after the password change: $out"
echo "ok    \"password NEW\" refuses the old password and accepts the new one"
