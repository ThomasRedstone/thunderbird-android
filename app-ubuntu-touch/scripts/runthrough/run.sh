#!/bin/bash
# On-phone run-through of the Ubuntu Touch mail app. See README.md.
#   run.sh <click-version> [--target phone|xvfb] [--steps a,b,c] [--keep-failure-shots]
# Exit 0 = every step passed, 1 = a step failed, 2 = skipped (phone not usable), 3 = harness/setup error.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
TOOLS=$HERE/../../tools/xdrive

VERSION=${1:-}
[ -n "$VERSION" ] && shift
TARGET=phone
ONLY=
while [ $# -gt 0 ]; do
  case $1 in
    --target) TARGET=$2; shift 2 ;;
    --steps) ONLY=$2; shift 2 ;;
    *) echo "unknown option $1" >&2; exit 3 ;;
  esac
done
[ -n "$VERSION" ] || { echo "usage: run.sh <click-version> [--target phone|xvfb] [--steps a,b]" >&2; exit 3; }

# ---- configuration (all overridable from the environment) -----------------------------------------------------------
RT_PHONE=${RT_PHONE:-phablet@100.87.156.48}
RT_PORT=${RT_PORT:-2222}
RT_SSH=${RT_SSH:-"ssh -p $RT_PORT -o ConnectTimeout=40 -o BatchMode=yes $RT_PHONE"}
RT_SCP="-P $RT_PORT"
PH_R=/home/phablet/rt-mail
PH_LOCK=/home/phablet/.ut-phone-test.lock
RT_BACKLIGHT=${RT_BACKLIGHT:-/sys/class/backlight/panel0-backlight/brightness}
RT_IDLE_SECS=${RT_IDLE_SECS:-15}            # seconds of no touch input required before taking over the screen
IMAPS_PORT=${RT_IMAPS_PORT:-3994}
SMTPS_PORT=${RT_SMTPS_PORT:-3466}
BUILD=${RT_BUILD:-$HOME/build/ut-runthrough}
XDISPLAY=${RT_XVFB_DISPLAY:-:95}
XVFB_SCREEN=${RT_XVFB_SCREEN:-1280x1024}     # the Xvfb screen; the design capture makes it the phone's app area
RT_WINDOW=${RT_WINDOW:-392x851}              # xvfb: the app window in pixels (the FP4 in dp at scale 1)
RT_WINDOW_X=${RT_WINDOW_X:-0}
RT_WINDOW_Y=${RT_WINDOW_Y:-40}
XD_SCALE=${RT_XD_SCALE:-1}                   # xvfb: pixels per dp for xdrive's integer coordinates (the phone: 2.5)
RT_SERVER_SEED=${RT_SERVER_SEED:-}           # "design": the server seeds the design comparison's mailbox instead
# RT_PHONE_MODE=1: xvfb: start the app with an APP_ID so it takes its Ubuntu Touch paths (density, window); lib.sh
# RT_ACCOUNT_NAME: the account name account-setup types (default "RT Account"); scenario.sh
APP_BIN=${RT_APP_BIN:-$HERE/../../build/install/app-ubuntu-touch/bin/app-ubuntu-touch}
DAY=$(date +%F)
RUN=${RT_RUN_DIR:-$HOME/scratch/$DAY-runthrough/run-$(date +%H%M%S)}
SRV=$RUN/srv
XROOT=$RUN/rt-mail
LOG=$RUN/run.log
mkdir -p "$SRV" "$BUILD"
: >"$LOG"
export PATH=$PATH:/usr/local/go/bin

# shellcheck source=lib.sh
. "$HERE/lib.sh"
# shellcheck source=maliit/maliit.sh
. "$HERE/maliit/maliit.sh"

APP_PID=0
SRV_PID=
XVFB_PID=
LOCK_PID=
RESULTS=()
FAILED=0
FINISHED=0

cleanup() {
  local rc=$?
  trap - EXIT
  [ "$APP_PID" != 0 ] && [ "$FINISHED" = 0 ] && stop_app KILL
  [ -n "$SRV_PID" ] && kill "$SRV_PID" 2>/dev/null
  [ -n "$XVFB_PID" ] && kill "$XVFB_PID" 2>/dev/null
  maliit_stop
  # release the phone lock: closing the pipe ends the remote holder
  [ -n "$LOCK_PID" ] && kill "$LOCK_PID" 2>/dev/null
  # keep the instance log when something failed: the data dir is deleted below
  { [ "$FAILED" != 0 ] || [ "$rc" != 0 ]; } && [ -f "$XROOT/app.log" ] && cp "$XROOT/app.log" "$RUN/app.log"
  # and the sync diagnostic log, which says when the app went in and out of the foreground and what it checked
  { [ "$FAILED" != 0 ] || [ "$rc" != 0 ]; } && find "$XROOT" -name sync-diagnostics.log -exec cp {} "$RUN/sync-diagnostics.log" \; 2>/dev/null
  rm -f "$RUN/why.txt" "$RUN"/*.p12 "$RUN"/*.crt "$RUN"/lock.*
  rm -rf "$RUN/db" "$RUN/rt-mail" "$SRV"
  exit "$rc"
}
trap cleanup EXIT

skip() { say "skipped: $1"; FINISHED=1; exit 2; }
die() { say "error: $1"; exit 3; }
# Every check reads the app database with sqlite3; without it each check would read nothing and fail for the wrong reason.
for t in sqlite3 java javac go; do command -v "$t" >/dev/null 2>&1 || die "need $t on PATH"; done

# ---- build the two helpers on demand ------------------------------------------------------------------------------
build_tools() {
  if [ ! -x "$BUILD/xdrive-amd64" ] || [ "$TOOLS/main.go" -nt "$BUILD/xdrive-amd64" ]; then
    ( cd "$TOOLS" && go build -o "$BUILD/xdrive-amd64" . && GOOS=linux GOARCH=arm64 CGO_ENABLED=0 go build -o "$BUILD/xdrive-arm64" . ) >>"$LOG" 2>&1 || die "cannot build xdrive (need go)"
  fi
  XDRIVE_BIN=$BUILD/xdrive-amd64
  # Compile for the java that will run the server; a class left by a newer javac fails with UnsupportedClassVersionError.
  JAVA_REL=$(java -XshowSettings:properties -version 2>&1 | awk '/java.specification.version/ {print $3}')
  if [ ! -f "$BUILD/server/RunthroughServer.class" ] || [ "$HERE/server/RunthroughServer.java" -nt "$BUILD/server/RunthroughServer.class" ] \
    || [ "$(cat "$BUILD/server/release" 2>/dev/null)" != "$JAVA_REL" ]; then
    SERVER_CP=${RT_SERVER_CP:-$(find "$HOME/.gradle/caches" -name 'greenmail-2*.jar' -o -name 'jakarta.mail-2*.jar' -o -name 'angus-activation-*.jar' \
      -o -name 'jakarta.activation-api-*.jar' -o -name 'slf4j-api-2*.jar' -o -name 'angus-mail-*.jar' 2>/dev/null | grep -v -e sources -e javadoc | sort -u | tr '\n' ':')}
    mkdir -p "$BUILD/server"
    echo "$SERVER_CP" >"$BUILD/server.cp"
    javac --release "$JAVA_REL" -cp "$SERVER_CP" -d "$BUILD/server" "$HERE/server/RunthroughServer.java" >>"$LOG" 2>&1 || die "cannot compile the test mail server (set RT_SERVER_CP to greenmail + jakarta.mail jars)"
    echo "$JAVA_REL" >"$BUILD/server/release"
  fi
  SERVER_CP=$(cat "$BUILD/server.cp")
}

# ---- phone preflight: every condition that means "do not touch the phone now" ----------------------------------------
phone_preflight() {
  ph true 2>/dev/null || skip "phone unreachable over ssh"

  # Hold the phone-wide test lock for the whole run. The remote holder lives as long as our end of the pipe.
  # (stdin is an empty pipe we keep open; killing the ssh in cleanup ends the remote cat and drops the lock)
  mkfifo "$RUN/lock.fifo"
  $RT_SSH "flock -n $PH_LOCK sh -c 'echo held; cat >/dev/null' || echo busy" >"$RUN/lock.out" 2>/dev/null 0<>"$RUN/lock.fifo" &
  LOCK_PID=$!
  local first=
  for _ in $(seq 1 40); do first=$(head -1 "$RUN/lock.out" 2>/dev/null); [ -n "$first" ] && break; sleep 1; done
  [ "$first" = held ] || skip "phone test lock is held by another run ($PH_LOCK)"

  # 1. Screen off: brightness 0 means nobody is looking and the app would never paint past its splash.
  local b
  b=$(ph "cat $RT_BACKLIGHT" 2>/dev/null)
  [ -n "$b" ] || skip "cannot read the backlight ($RT_BACKLIGHT)"
  [ "$b" != 0 ] || skip "screen is off (backlight 0); not waking the phone"

  # 2. Locked session.
  if ph "for s in \$(loginctl list-sessions --no-legend | awk '{print \$1}'); do loginctl show-session \$s -p LockedHint; done" 2>/dev/null | grep -q 'LockedHint=yes'; then
    skip "phone is locked"
  fi

  # 3. In use: any touch event in the last RT_IDLE_SECS seconds. Reading the touchscreen device is passive.
  local dev
  dev=$(ph "awk '/Name=.*(touch|himax|fts|goodix)/{f=1} f&&/Handlers=/{for(i=1;i<=NF;i++)if(\$i~/^event/){print \$i;exit}}' /proc/bus/input/devices" 2>/dev/null | head -1)
  [ -n "$dev" ] || dev=${RT_TOUCH_DEV:-event2}
  if ph "timeout $RT_IDLE_SECS head -c 1 /dev/input/$dev >/dev/null 2>&1" ; then
    skip "phone is in use (touch input within the last ${RT_IDLE_SECS}s)"
  fi
  say "phone idle: screen on (backlight $b), unlocked, no touch for ${RT_IDLE_SECS}s"
}

# ---- server ------------------------------------------------------------------------------------------------------
start_server() {
  local ip
  if [ "$TARGET" = phone ]; then
    ip=$(tailscale ip -4 2>/dev/null | head -1)
    [ -n "$ip" ] || die "no tailscale address; the phone reaches the PC over the tailnet"
  else
    ip=127.0.0.1
  fi
  SERVER_IP=$ip
  ( cd "$RUN" &&
    keytool -genkeypair -alias rt -keyalg RSA -keysize 2048 -validity 2 -dname CN=runthrough -ext "SAN=ip:$ip,dns:localhost" \
      -storetype PKCS12 -keystore gm.p12 -storepass rtpass1 -keypass rtpass1 &&
    keytool -exportcert -alias rt -keystore gm.p12 -storepass rtpass1 -rfc -file gm.crt &&
    keytool -importcert -noprompt -alias rt -file gm.crt -storetype PKCS12 -keystore trust.p12 -storepass rtpass1 ) >>"$LOG" 2>&1 || die "keytool failed"
  java -cp "$BUILD/server:$SERVER_CP" RunthroughServer "$ip" "$RUN/gm.p12" "$SRV" "$IMAPS_PORT" "$SMTPS_PORT" $RT_SERVER_SEED >"$RUN/server.log" 2>&1 &
  SRV_PID=$!
  wait_for 40 test -f "$SRV/ready" || die "test mail server did not start (see $RUN/server.log)"
  wait_for 10 test -s "$SRV/state.txt"
}

push_phone_files() {
  ph "mkdir -p $PH_R && rm -rf $PH_R/data $PH_R/cache" || die "cannot prepare $PH_R"
  scp -q $RT_SCP "$BUILD/xdrive-arm64" "$RT_PHONE:$PH_R/xdrive" && scp -q $RT_SCP "$RUN/trust.p12" "$RT_PHONE:$PH_R/rt-trust.p12" \
    && sed -e "s/@HOST@/$SERVER_IP/g" -e "s|@ROOT@|$PH_R|g" "$HERE/test-mode.env" >"$RUN/test-mode.env" && scp -q $RT_SCP "$RUN/test-mode.env" "$RT_PHONE:$PH_R/test-mode.env" && scp -q $RT_SCP "$HERE/phone/rt-launch.sh" "$RT_PHONE:$PH_R/rt-launch.sh" || die "scp to the phone failed"
  ph "chmod 700 $PH_R/xdrive"
}

start_xvfb() {
  if ! DISPLAY=$XDISPLAY xdpyinfo >/dev/null 2>&1; then
    Xvfb "$XDISPLAY" -screen 0 "${XVFB_SCREEN}x24" >/dev/null 2>&1 &
    XVFB_PID=$!
    sleep 2
  fi
}

# ---- steps -------------------------------------------------------------------------------------------------------
STEP_N=0
step() { # step NAME function
  local name=$1 fn=$2
  if [ -n "$ONLY" ] && ! printf ',%s,' "$ONLY" | grep -q ",$name,"; then return; fi
  STEP_N=$((STEP_N + 1))
  local t0=$SECONDS why=
  say "--- step $STEP_N: $name"
  if $fn >"$RUN/why.txt" 2>>"$LOG"; then
    RESULTS+=("PASS  $name  ($((SECONDS - t0))s)")
    say "PASS $name"
  else
    FAILED=1
    why=$(tail -1 "$RUN/why.txt")
    RESULTS+=("FAIL  $name  ($((SECONDS - t0))s)  ${why:-}")
    say "FAIL $name ${why:-}"
    app_alive && shot "FAIL-$name" 2>/dev/null
    ps_note
  fi
}
ps_note() { app_alive || log "note: the app instance is not running after this step"; }
fail_with() { echo "$*"; return 1; }

build_tools
[ "$TARGET" = phone ] && phone_preflight
[ "$TARGET" = xvfb ] && start_xvfb
start_server
if [ "$TARGET" = phone ]; then push_phone_files; else rm -rf "$XROOT"; fi
# The xvfb target gets a fake Maliit on a private session bus (RT_MALIIT=0 leaves it out); the phone has the real one.
[ "$TARGET" = xvfb ] && [ "${RT_MALIIT:-1}" != 0 ] && maliit_start

say "run-through of $VERSION on $TARGET; server $SERVER_IP imaps:$IMAPS_PORT smtps:$SMTPS_PORT; log $LOG"
launch_app
rc=$?
if [ $rc = 4 ]; then
  stop_app KILL
  [ "$TARGET" = phone ] && skip "the app window never painted past its splash (screen not really on?)"
  die "the app window never painted"
elif [ $rc != 0 ]; then
  die "app did not start (see $PH_R/app.log or $XROOT/app.log)"
fi

# shellcheck source=scenario.sh
. "${RT_SCENARIO:-$HERE/scenario.sh}"
run_scenario

stop_app TERM
FINISHED=1
say ""
say "=== summary ($VERSION, $TARGET) ==="
for r in "${RESULTS[@]}"; do say "$r"; done
if [ "$FAILED" = 0 ]; then say "RESULT: pass"; exit 0; fi
say "RESULT: fail (log $LOG; failure screenshots, if any, are the FAIL-*.png in $RUN: look at them, then delete them)"
exit 1
