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
      JAVA_OPTS="-Djava.io.tmpdir=$R/cache/tmp" \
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
