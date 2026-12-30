# Shared helpers for run.sh and scenario.sh. Sourced, not executed.
# shellcheck shell=bash

log() { printf '%s\n' "$*" >>"$LOG"; }
say() { printf '%s\n' "$*"; log "$*"; }

# ---- target plumbing --------------------------------------------------------------------------------------------
# phone: every command goes over ssh, X input goes through the pid-guarded xdrive on the phone.
# xvfb:  the same app, built for the PC, in an Xvfb display; the same guarded xdrive, built for amd64.
ph() { $RT_SSH "$@"; }

# xd "line" "line" ... runs xdrive script lines against the run-through instance only.
xd() {
  local s
  s=$(printf '%s\n' "$@")
  if [ "$TARGET" = phone ]; then
    ph "DISPLAY=:0 $PH_R/xdrive -pid $APP_PID -need rt-mail -scale 2.75 run" <<<"$s"
  else
    DISPLAY=$XDISPLAY "$XDRIVE_BIN" -pid "$APP_PID" -need rt-mail -scale 1 run <<<"$s"
  fi
}

xd1() { # a single xdrive command with its output returned
  if [ "$TARGET" = phone ]; then
    ph "DISPLAY=:0 $PH_R/xdrive -pid $APP_PID -need rt-mail -scale 2.75 $*" 2>&1
  else
    DISPLAY=$XDISPLAY "$XDRIVE_BIN" -pid "$APP_PID" -need rt-mail -scale 1 "$@" 2>&1
  fi
}


# ---- state-checked taps -------------------------------------------------------------------------------------------------
# A blind "click, sleep N" is the harness's weakest link: a tap that lands while a screen is still animating (the drawer
# sliding in) is swallowed and the run carries on against the wrong screen. These helpers only move on once the picture
# has changed and then stopped changing, and say so when it never did.

# settle_fast: wait until the picture stops changing (two equal samples 0.4 s apart), at most ~20 s.
settle_fast() {
  local h1 h2 i
  h1=$(xd1 hash)
  for i in $(seq 1 50); do sleep 0.4; h2=$(xd1 hash); [ "$h2" = "$h1" ] && return 0; h1=$h2; done
  return 1
}

# tap_change X Y [SECONDS]: click, wait up to SECONDS (default 6) for the picture to change, then for it to settle.
# Fails (non-zero) when the click changed nothing, i.e. it was swallowed or hit the wrong place.
tap_change() {
  local h0 h1 i
  h0=$(xd1 hash)
  xd "click $1 $2" || return 1
  for i in $(seq 1 $((${3:-6} * 5))); do
    sleep 0.2
    h1=$(xd1 hash)
    [ "$h1" != "$h0" ] && { settle_fast; return 0; }
  done
  return 1
}

# drawer_is_open: the drawer's scrim darkens the strip to its right (x 360-392); the dark theme's list background is
# 131314 and the scrim makes it 0C0C0D, so a near-black pixel there means the drawer is open. Calibrated for the dark theme.
drawer_is_open() {
  local p
  p=$(xd1 pixel 385 300) || return 1
  [ $((16#${p:0:2} + 16#${p:2:2} + 16#${p:4:2})) -lt 48 ]
}
# require_list: fail with a message naming the cause when the navigation drawer is still open.
require_list() {
  if drawer_is_open; then fail_with "the navigation drawer is still open (an earlier tap was swallowed)"; return 1; fi
}

# open_drawer: tap the hamburger and wait for the drawer to finish sliding in (a tap during the slide is ignored).
# Retries once, since the first tap can also be lost when it arrives while the previous screen is still loading.
open_drawer() {
  tap_change 28 32 || { sleep 1; tap_change 28 32; }
}

tap() { xd "click $1 $2" "sleep ${3:-900}"; }
# fld X Y TEXT: focus a field, replace its content, type TEXT.
fld() { xd "click $1 $2" "sleep 400" "key ctrl+a" "type $3" "sleep 300"; }

# shot NAME: grab the run-through window to $RUN/NAME.png (the caller deletes it unless the step failed).
shot() {
  local out=$RUN/$1.png
  if [ "$TARGET" = phone ]; then
    xd1 shot "$PH_R/s.png" >/dev/null && scp -q $RT_SCP "$RT_PHONE:$PH_R/s.png" "$out"
    ph "rm -f $PH_R/s.png"
  else
    xd1 shot "$out" >/dev/null
  fi
}

app_alive() { # the pid file points at a live process whose command line carries rt-mail
  if [ "$TARGET" = phone ]; then
    ph "P=\$(cat $PH_R/pid 2>/dev/null) && grep -q rt-mail /proc/\$P/cmdline 2>/dev/null"
  else
    grep -q rt-mail "/proc/$APP_PID/cmdline" 2>/dev/null
  fi
}

# stop_app KILL|TERM: stop only the pid we started, and only while its command line still says rt-mail.
stop_app() {
  local sig=${1:-TERM}
  if [ "$TARGET" = phone ]; then
    ph "P=\$(cat $PH_R/pid 2>/dev/null); [ -n \"\$P\" ] && grep -q rt-mail /proc/\$P/cmdline 2>/dev/null && kill -$sig \$P; for i in 1 2 3 4 5 6 7 8 9 10; do [ -d /proc/\$P ] || exit 0; sleep 1; done; grep -q rt-mail /proc/\$P/cmdline 2>/dev/null && kill -KILL \$P; true"
  else
    if grep -q rt-mail "/proc/$APP_PID/cmdline" 2>/dev/null; then
      kill -"$sig" "$APP_PID"
      for _ in 1 2 3 4 5 6 7 8 9 10; do [ -d "/proc/$APP_PID" ] || break; sleep 1; done
      grep -q rt-mail "/proc/$APP_PID/cmdline" 2>/dev/null && kill -KILL "$APP_PID"
    fi
  fi
  return 0
}

launch_app() {
  if [ "$TARGET" = phone ]; then
    ph "sh $PH_R/rt-launch.sh $VERSION" || return 1
    APP_PID=$(ph "cat $PH_R/pid")
  else
    local R=$XROOT
    mkdir -p "$R/data" "$R/cache/tmp" "$R/home"
    sed "s/@HOST@/$SERVER_IP/g" "$HERE/test-mode.env" >"$R/test-mode.env"
    ( set -a; . "$R/test-mode.env"; [ -n "${MALIIT_ENV_FILE:-}" ] && . "$MALIIT_ENV_FILE"; set +a
      DISPLAY=$XDISPLAY HOME=$R/home XDG_DATA_HOME=$R/data XDG_CACHE_HOME=$R/cache \
      JAVA_OPTS="-Djava.io.tmpdir=$R/cache/tmp ${RT_JAVA_OPTS:-}" \
      JAVA_TOOL_OPTIONS="-Djavax.net.ssl.trustStore=$RUN/trust.p12 -Djavax.net.ssl.trustStorePassword=rtpass1 -Djavax.net.ssl.trustStoreType=PKCS12" \
      nohup "$APP_BIN" >>"$R/app.log" 2>&1 &
      echo $! >"$R/pid" )
    APP_PID=$(cat "$R/pid")
  fi
  # the guard needs a window; wait for it, then for it to paint past the splash
  local i
  for i in $(seq 1 60); do xd1 status >/dev/null 2>&1 && break; sleep 2; done
  xd1 status >/dev/null 2>&1 || { log "no window for pid $APP_PID"; return 1; }
  if [ "$TARGET" = xvfb ]; then
    local wid
    wid=$(xd1 status | sed -n 's/.*window=\([0-9]*\).*/\1/p')
    DISPLAY=$XDISPLAY xdotool windowsize "$wid" 392 851 windowmove "$wid" 0 40
    sleep 1
  fi
  for i in $(seq 1 45); do xd1 expect-painted >/dev/null 2>&1 && return 0; sleep 2; done
  return 4
}

# ---- server oracle ----------------------------------------------------------------------------------------------
STATE() { echo "$SRV/state.txt"; }
st_count() { awk -v f="$1" '$1=="folder" && $2==f {print $3}' "$(STATE)" 2>/dev/null; }
st_smtp() { awk '$1=="smtpReceived" {print $2}' "$(STATE)" 2>/dev/null; }
st_has() { grep -qF "  subject $1 | $2" "$(STATE)" 2>/dev/null; }
st_smtp_has() { grep -qF "  smtp | $1 | $2" "$(STATE)" 2>/dev/null; }
srv_cmd() { echo "$1" >>"$SRV/cmd.txt"; }

# wait_for SECONDS cmd...: poll a condition, 1 s apart.
wait_for() {
  local n=$1 i
  shift
  for i in $(seq 1 "$n"); do "$@" && return 0; sleep 1; done
  return 1
}
eq() { [ "$($1)" = "$2" ]; }  # eq 'st_count INBOX' 7

# ---- local database oracle ---------------------------------------------------------------------------------------
# Copies the account database (test data only) to $RUN/db and queries it on the PC.
pull_db() {
  rm -rf "$RUN/db"
  mkdir -p "$RUN/db"
  local d=data/mail-demo.thomasredstone
  if [ "$TARGET" = phone ]; then
    ph "cd $PH_R/$d 2>/dev/null && tar cf - mail.sqlite* thunderbird-store sync-diagnostics.log 2>/dev/null" | tar xf - -C "$RUN/db" 2>/dev/null
  else
    ( cd "$XROOT/$d" 2>/dev/null && tar cf - mail.sqlite* thunderbird-store sync-diagnostics.log 2>/dev/null ) | tar xf - -C "$RUN/db" 2>/dev/null
  fi
  DB=$(ls "$RUN"/db/thunderbird-store/*.db 2>/dev/null | head -1)
  MDB=$RUN/db/mail.sqlite
  [ -n "$DB" ] || [ -f "$MDB" ]
}
db_q() { sqlite3 "$DB" "$1" 2>/dev/null; }
mdb_q() { sqlite3 "$MDB" "$1" 2>/dev/null; }
# loc_count FOLDER: messages the app holds locally in FOLDER (not deleted, not placeholders)
loc_count() { pull_db && db_q "select count(*) from messages m join folders f on f.id=m.folder_id where f.name='$1' and m.deleted=0 and m.empty=0"; }
loc_has() { pull_db && [ "$(db_q "select count(*) from messages m join folders f on f.id=m.folder_id where f.name='$1' and m.deleted=0 and m.empty=0 and m.subject='$2'")" -ge 1 ]; }

# dialog_field_focused: the single-line field of a settings dialog (outlined box x 60-331, y 404-458 at 392x851) has taken focus,
# i.e. its left border is drawn in the blue focus colour instead of grey. Keys sent before this are lost or land elsewhere.
dialog_field_focused() {
  local x y p
  for x in 60 61 62; do
    for y in 420 431 445; do
      p=$(xd1 pixel $x $y) || return 1
      [ $((16#${p:4:2} - 16#${p:0:2})) -ge 64 ] && return 0
    done
  done
  return 1
}
