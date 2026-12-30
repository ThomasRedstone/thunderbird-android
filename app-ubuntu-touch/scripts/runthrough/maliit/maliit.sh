# A private D-Bus session bus with a fake Maliit server on it, for the xvfb target. Sourced by run.sh.
# shellcheck shell=bash
#
# The app talks to Maliit over D-Bus (see maliit/main.go for the protocol). On the PC there is no Maliit, so the
# run gets its own session bus, and the app is pointed at it with DBUS_SESSION_BUS_ADDRESS. The real session bus
# is never used. Everything lives in a short directory under /tmp (unix socket paths are limited to ~100
# characters) that maliit_stop removes.
#
# Sets: MALIIT_DIR, MALIIT_BIN, MALIIT_CALLS (the app's calls, one per line), MALIIT_ENV_FILE (read by launch_app),
# MALIIT_PROBE (the app's report of the focused field, one line per event).

MALIIT_DIR=
MALIIT_CALLS=
MALIIT_PROBE=
MALIIT_BIN=
MALIIT_BUS_PID=
MALIIT_FAKE_PID=
MALIIT_ENV_FILE=

maliit_start() {
  local src=$HERE/maliit addr i
  MALIIT_BIN=$BUILD/maliitfake
  if [ ! -x "$MALIIT_BIN" ] || [ "$src/main.go" -nt "$MALIIT_BIN" ]; then
    ( cd "$src" && go build -o "$MALIIT_BIN" . ) >>"$LOG" 2>&1 || die "cannot build the fake Maliit server (need go and the godbus module)"
  fi
  command -v dbus-daemon >/dev/null || die "dbus-daemon not found (needed for the fake Maliit bus)"
  MALIIT_DIR=$(mktemp -d /tmp/rt-maliit.XXXXXX)
  MALIIT_CALLS=$RUN/maliit-calls.log
  MALIIT_PROBE=$XROOT/kb-probe.tsv
  cat >"$MALIIT_DIR/bus.conf" <<CONF
<busconfig>
  <type>session</type>
  <listen>unix:path=$MALIIT_DIR/bus</listen>
  <auth>EXTERNAL</auth>
  <policy context="default">
    <allow send_destination="*" eavesdrop="true"/>
    <allow eavesdrop="true"/>
    <allow own="*"/>
  </policy>
</busconfig>
CONF
  dbus-daemon --config-file="$MALIIT_DIR/bus.conf" --nofork --print-address=1 >"$MALIIT_DIR/addr" 2>>"$LOG" &
  MALIIT_BUS_PID=$!
  wait_for 10 test -s "$MALIIT_DIR/addr" || die "the private D-Bus session bus did not start"
  addr=$(head -1 "$MALIIT_DIR/addr")
  case $addr in "unix:path=$MALIIT_DIR/bus"*) ;; *) die "unexpected private bus address: $addr" ;; esac
  "$MALIIT_BIN" serve -bus "$addr" -listen "unix:path=$MALIIT_DIR/maliit.sock" -ctl "$MALIIT_DIR/ctl.sock" \
    -log "$MALIIT_CALLS" >>"$RUN/maliit-fake.log" 2>&1 &
  MALIIT_FAKE_PID=$!
  wait_for 10 grep -q ' ready ' "$MALIIT_CALLS" || die "the fake Maliit server did not start (see $RUN/maliit-fake.log)"
  MALIIT_ENV_FILE=$RUN/maliit.env
  { printf "DBUS_SESSION_BUS_ADDRESS='%s'\n" "$addr"; echo MAIL_TEST_MALIIT=1; echo "MAIL_TEST_KEYBOARD_PROBE=$MALIIT_PROBE"; } >"$MALIIT_ENV_FILE"
  say "fake Maliit on a private session bus (calls: $MALIIT_CALLS)"
}

maliit_stop() {
  [ -s "${MALIIT_PROBE:-}" ] && cp "$MALIIT_PROBE" "$RUN/kb-probe.tsv" 2>/dev/null
  [ -n "$MALIIT_FAKE_PID" ] && kill "$MALIIT_FAKE_PID" 2>/dev/null
  [ -n "$MALIIT_BUS_PID" ] && kill "$MALIIT_BUS_PID" 2>/dev/null
  [ -n "$MALIIT_DIR" ] && rm -rf "$MALIIT_DIR"
  [ -n "$MALIIT_ENV_FILE" ] && rm -f "$MALIIT_ENV_FILE"
  return 0
}

# mk COMMAND [ARGS]: one command to the fake server (preedit TEXT, commit TEXT, backspace, enter, area X Y W H, imhide, wait-connected SECS).
mk() { "$MALIIT_BIN" ctl "$MALIIT_DIR/ctl.sock" "$@" >/dev/null; }
