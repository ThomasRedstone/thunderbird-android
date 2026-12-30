#!/bin/bash
# Times the PC build of the Ubuntu Touch app with and without C1-only compilation (-XX:TieredStopAtLevel=1), in test
# mode against a throwaway GreenMail, on Xvfb. Reuses the run-through's server, launch and X driver (see ../runthrough).
#   timing.sh snapshot            create the account once (through the UI) and keep its data as the starting store
#   timing.sh run [N]             N interleaved rounds (default 5) of: c1 and full; one results line per run
#   timing.sh summary             median and range per configuration and metric, from results.tsv
# Metrics (ms): start = process start to first frame (the app's MAIL_STARTUP_TRACE), sync = the engine's own
# "end step=sync ... ms=" for the Inbox (100 new messages), open = a click on a ~1.5 MB HTML newsletter until the
# reader stops changing (screen hash), so it includes the body download, MIME parse and drawing.
# Must run with HOME pointing at a scratch directory (the app and tools write under it). The ports are the run-through's.
set -u
SELF=$(cd "$(dirname "$0")" && pwd)
RTH=$SELF/../runthrough
WORK=${TIMING_DIR:-$HOME/scratch/2026-12-30-startup-timing}
BUILD=${RT_BUILD:-$HOME/build/ut-startup-timing}
APP_BIN=${RT_APP_BIN:-$SELF/../../build/install/app-ubuntu-touch/bin/app-ubuntu-touch}
XDISPLAY=${TIMING_DISPLAY:-:98}
IMAPS_PORT=${RT_IMAPS_PORT:-3994}
SMTPS_PORT=${RT_SMTPS_PORT:-3466}
SYNC_COUNT=${TIMING_SYNC_COUNT:-99}    # with the newsletter already held, the app's newest-100 window is then exactly these plus the newsletter
SYNC_MIN_LOCAL=${TIMING_SYNC_MIN_LOCAL:-90}   # a sync that ends with at least this many messages held counts (snapshot-time lines hold fewer)
HTML_KB=${TIMING_HTML_KB:-1000}
TARGET=xvfb
VERSION=timing
export PATH=$PATH:/usr/local/go/bin
mkdir -p "$WORK" "$BUILD"
RUN=$WORK/run
XROOT=$RUN/rt-mail
SRV=$RUN/srv
LOG=$WORK/timing.log
SERVER_IP=127.0.0.1

RESULTS=$WORK/results.tsv

# lib.sh and scenario.sh expect these names; HERE must be the run-through directory for test-mode.env
HERE=$RTH
# shellcheck source=../runthrough/lib.sh
. "$RTH/lib.sh"
# shellcheck source=../runthrough/scenario.sh
. "$RTH/scenario.sh"
SELF=$(cd "$(dirname "$0")" && pwd)

fail_with() { echo "$*"; return 1; }
APP_PID=0; SRV_PID=; XVFB_PID=
cleanup() {
  [ "$APP_PID" != 0 ] && stop_app KILL
  [ -n "$SRV_PID" ] && grep -q RunthroughServer "/proc/$SRV_PID/cmdline" 2>/dev/null && kill "$SRV_PID"
  [ -n "$XVFB_PID" ] && grep -q Xvfb "/proc/$XVFB_PID/cmdline" 2>/dev/null && kill "$XVFB_PID"
}
trap cleanup EXIT
die() { say "error: $1"; exit 3; }

build_tools() {
  if [ ! -x "$BUILD/xdrive-amd64" ] || [ "$RTH/../../tools/xdrive/main.go" -nt "$BUILD/xdrive-amd64" ]; then
    ( cd "$RTH/../../tools/xdrive" && go build -o "$BUILD/xdrive-amd64" . ) >>"$LOG" 2>&1 || die "cannot build xdrive"
  fi
  XDRIVE_BIN=$BUILD/xdrive-amd64
  SERVER_CP=${RT_SERVER_CP:?set RT_SERVER_CP to the greenmail and jakarta.mail jars}
  if [ ! -f "$BUILD/server/RunthroughServer.class" ] || [ "$RTH/server/RunthroughServer.java" -nt "$BUILD/server/RunthroughServer.class" ]; then
    mkdir -p "$BUILD/server"
    javac -cp "$SERVER_CP" -d "$BUILD/server" "$RTH/server/RunthroughServer.java" >>"$LOG" 2>&1 || die "cannot compile the test server"
  fi
}

# One certificate for every run, so the snapshot's trust and server settings stay valid.
make_keys() {
  [ -f "$WORK/keys/trust.p12" ] && return 0
  mkdir -p "$WORK/keys"
  ( cd "$WORK/keys" &&
    keytool -genkeypair -alias rt -keyalg RSA -keysize 2048 -validity 30 -dname CN=runthrough -ext "SAN=ip:127.0.0.1,dns:localhost" \
      -storetype PKCS12 -keystore gm.p12 -storepass rtpass1 -keypass rtpass1 &&
    keytool -exportcert -alias rt -keystore gm.p12 -storepass rtpass1 -rfc -file gm.crt &&
    keytool -importcert -noprompt -alias rt -file gm.crt -storetype PKCS12 -keystore trust.p12 -storepass rtpass1 ) >>"$LOG" 2>&1 || die "keytool failed"
}

start_xvfb() {
  if ! DISPLAY=$XDISPLAY xdpyinfo >/dev/null 2>&1; then
    Xvfb "$XDISPLAY" -screen 0 1280x1024x24 >/dev/null 2>&1 &
    XVFB_PID=$!
    sleep 2
  fi
}

start_server() {
  # The run-through uses fixed ports and another job may hold them: wait and retry, never kill the holder.
  local try
  for try in $(seq 1 40); do
    rm -rf "$SRV"; mkdir -p "$SRV"
    java -Djava.awt.headless=true -cp "$BUILD/server:$SERVER_CP" RunthroughServer 127.0.0.1 "$WORK/keys/gm.p12" "$SRV" "$IMAPS_PORT" "$SMTPS_PORT" >"$RUN/server.log" 2>&1 &
    SRV_PID=$!
    wait_for 20 test -f "$SRV/ready" && { wait_for 10 test -s "$SRV/state.txt"; return 0; }
    stop_server
    say "ports busy or server failed (try $try); waiting"
    sleep 15
  done
  die "test mail server did not start (see $RUN/server.log)"
}
stop_server() {
  [ -n "$SRV_PID" ] && grep -q RunthroughServer "/proc/$SRV_PID/cmdline" 2>/dev/null && kill "$SRV_PID"
  [ -n "$SRV_PID" ] && wait "$SRV_PID" 2>/dev/null; SRV_PID=
}

prepare() {
  mkdir -p "$RUN"
  : >>"$LOG"
  build_tools; make_keys; start_xvfb
}

# The app trusts the run's certificate through JAVA_TOOL_OPTIONS in launch_app, which reads $RUN/trust.p12.
use_keys() { cp "$WORK/keys/trust.p12" "$RUN/trust.p12"; }

cmd_snapshot() {
  prepare; use_keys
  rm -rf "$XROOT"
  start_server
  # the newsletter is part of the starting store (a cached preview), as an old message would be
  srv_cmd "deliverhtml $HTML_KB Newsletter"
  wait_for 30 eq "st_count INBOX" 9 || die "newsletter not delivered"
  launch_app || die "app did not start"
  s_account_setup || die "account setup failed: $(cat "$RUN/why.txt" 2>/dev/null)"
  s_open_inbox 9 || die "inbox did not open"
  stop_app TERM; APP_PID=0
  stop_server
  tar czf "$WORK/snapshot-data.tgz" -C "$XROOT" data && say "snapshot written: $WORK/snapshot-data.tgz"
}

# not_busy: the reader's "Working..." line (left aligned at y 245-258) is not on screen. One X driver call, many pixels.
not_busy() {
  local bg x lines=() out
  bg=$(xd1 pixel 385 251)
  for x in $(seq 18 4 90); do lines+=("pixel $x 249" "pixel $x 253"); done
  out=$(xd "${lines[@]}") || return 1
  ! grep -qv "^$bg\$" <<<"$out"
}

# open_newsletter: from the hub, open the Inbox and the newest message (the HTML newsletter); prints the milliseconds from the
# click until the reader stopped changing. Returns nothing when it could not get there.
open_newsletter() {
  wait_for 60 hub_ready || return 1
  settle_fast; local h0
  xd "click 196 268" >/dev/null || return 1
  settle_fast
  wait_for 30 on_message_list || return 1
  settle_fast
  [ -n "${TIMING_SHOTS:-}" ] && shot list
  :
  local t0 t1 i
  xd "click ${ROW_X:-150} ${ROW_Y:-625}" >/dev/null || return 1
  # the reader opens on a cached preview; wait for it to be up and the busy line to be gone
  sleep 1; settle_fast
  wait_for 60 not_busy || return 1
  [ -n "${TIMING_SHOTS:-}" ] && shot reader
  # "Download complete message" fetches the whole 1.5 MB message, parses it and draws it. Done = the "Working..." line
  # has shown and gone again (twice in a row), and the picture has stopped changing.
  t0=$(ms_now)
  xd "click 130 345" >/dev/null || return 1
  for i in $(seq 1 300); do not_busy || break; sleep 0.1; done
  for i in $(seq 1 1800); do not_busy && not_busy && break; sleep 0.1; done
  t1=$(ms_now)
  xd "settle 60000" >/dev/null
  [ -n "${TIMING_SHOTS:-}" ] && shot full
  echo $((t1 - t0))
}

ms_now() { date +%s%3N; }
mark_ms() { awk -v n="$2" '$2==n {print $1; exit}' "$1"; }

# measure CONFIG JAVA_FLAGS: one run; appends one line to results.tsv
measure() {
  local cfg=$1 flags=$2 t0 trace diag sync_ms ok=1
  prepare; use_keys
  rm -rf "$XROOT"; mkdir -p "$XROOT"
  tar xzf "$WORK/snapshot-data.tgz" -C "$XROOT" || die "no snapshot; run: timing.sh snapshot"
  start_server
  # same delivery order as the snapshot (8 seed messages, the newsletter), then the messages the app has to sync
  srv_cmd "deliverhtml $HTML_KB Newsletter"
  wait_for 30 eq "st_count INBOX" 9 || die "newsletter not delivered"
  srv_cmd "deliver $SYNC_COUNT Sync message"
  local want=$((9 + SYNC_COUNT))
  wait_for 60 eq "st_count INBOX" "$want" || die "server never held $want messages"
  trace=$RUN/trace.txt; rm -f "$trace"
  export MAIL_STARTUP_TRACE=$trace RT_JAVA_OPTS="$flags"
  local load; load=$(cut -d' ' -f1 /proc/loadavg)
  t0=$(ms_now)
  launch_app || { say "launch failed"; stop_app KILL; APP_PID=0; stop_server; return 1; }
  local ff main app flags eng
  ff=$(mark_ms "$trace" first-frame); main=$(mark_ms "$trace" main); app=$(mark_ms "$trace" application-entered)
  flags=$(mark_ms "$trace" flags-ready); eng=$(mark_ms "$trace" engine-built)
  # sync: wait until the app holds everything, then read the engine's timing for the step that brought it in
  diag=$XROOT/data/mail-demo.thomasredstone/sync-diagnostics.log
  sync_done() { sync_ms=$(awk '/end step=sync folder=inbox/ { for (i = 1; i <= NF; i++) { if ($i ~ /^local=/) l = substr($i, 7); if ($i ~ /^ms=/) m = substr($i, 4) } if (l + 0 >= '"$SYNC_MIN_LOCAL"') r = m } END { if (r != "") print r }' "$diag" 2>/dev/null); [ -n "$sync_ms" ]; }
  wait_for 150 sync_done || ok=0
  open_ms=$(open_newsletter)
  [ -n "$open_ms" ] || ok=0
  tr "\0" " " <"/proc/$APP_PID/cmdline" | grep -o -e "-XX:[^ ]*" | tr "\n" " " >"$RUN/flags.txt"
  log "jvm flags: $(cat "$RUN/flags.txt")"
  say "run $ROUND $cfg: start=$((ff - t0)) main=$((main - t0)) sync=${sync_ms:-NA} open=${open_ms:-NA} ok=$ok load=$load"
  printf "%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n" "$ROUND" "$cfg" "$((ff - t0))" "$((main - t0))" "$((app - t0))" "$((flags - t0))" "$((eng - t0))" "${sync_ms:-NA}" "${open_ms:-NA}" "$ok" "$load" >>"$RESULTS"
  stop_app TERM; APP_PID=0
  stop_server
}

ROUND=0
FLAGS_COMMON="-XX:+UseSerialGC"
FLAGS_C1="$FLAGS_COMMON -XX:TieredStopAtLevel=1"

# N rounds; each round runs both configurations once, in alternating order, so drift in machine load hits both alike.
cmd_run() {
  local n=${1:-5} r first
  [ -f "$RESULTS" ] || printf 'round\tconfig\tstart\tmain\tapp\tflags\tengine\tsync\topen\tok\tload\n' >"$RESULTS"
  prepare
  for r in $(seq 1 "$n"); do
    ROUND=$r
    if [ $((r % 2)) = 1 ]; then first="c1 full"; else first="full c1"; fi
    for cfg in $first; do
      if [ "$cfg" = c1 ]; then measure c1 "$FLAGS_C1"; else measure full "$FLAGS_COMMON"; fi
    done
  done
}

# median, min and max per configuration and column, over the runs where everything worked (ok=1)
cmd_summary() {
  local col name
  for cfg in c1 full; do
    for col in 3:start 4:main 5:app 6:flags 7:engine 8:sync 9:open; do
      name=${col#*:}; col=${col%%:*}
      awk -F'\t' -v c="$cfg" -v k="$col" -v name="$name" 'NR>1 && $2==c && $10==1 && $k!="NA" {print $k}' "$RESULTS" | sort -n |
        awk -v c="$cfg" -v name="$name" '{a[NR]=$1} END {if (!NR) {print c, name, "n=0"; exit} m=(NR%2)?a[(NR+1)/2]:(a[NR/2]+a[NR/2+1])/2; printf "%-5s %-7s median %6d  min %6d  max %6d  n=%d\n", c, name, m, a[1], a[NR], NR}'
    done
  done
  echo "load (1 min, at launch): $(awk -F'\t' 'NR>1 {print $11}' "$RESULTS" | sort -n | awk '{a[NR]=$1} END {print "min", a[1], "median", a[int((NR+1)/2)], "max", a[NR]}')"
}

case ${1:-} in
  snapshot) cmd_snapshot ;;
  run) cmd_run "${2:-5}" ;;
  summary) cmd_summary ;;
  *) echo "usage: $0 snapshot|run [N]|summary" >&2; exit 3 ;;
esac
