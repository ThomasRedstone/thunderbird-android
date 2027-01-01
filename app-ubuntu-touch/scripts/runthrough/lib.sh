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
    ph "DISPLAY=:0 $PH_R/xdrive -pid $APP_PID -need rt-mail -scale 2.5 run" <<<"$s"
  else
    DISPLAY=$XDISPLAY "$XDRIVE_BIN" -pid "$APP_PID" -need rt-mail -scale "$XD_SCALE" run <<<"$s"
  fi
}

xd1() { # a single xdrive command with its output returned
  if [ "$TARGET" = phone ]; then
    ph "DISPLAY=:0 $PH_R/xdrive -pid $APP_PID -need rt-mail -scale 2.5 $*" 2>&1
  else
    DISPLAY=$XDISPLAY "$XDRIVE_BIN" -pid "$APP_PID" -need rt-mail -scale "$XD_SCALE" "$@" 2>&1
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

# tap_change X Y [SECONDS]: click, then wait for the tap's effect: the picture changes and the app answers a semantics dump
# asked for after that change (its UI thread is free again, so the new screen has been composed), then for the picture to
# settle. Sets TAP_CHANGE_MS (click to first change), TAP_MS (click to that answer) and, on failure, TAP_WHY. Returns:
#   0  the screen changed and answered within TAP_SLOW_MS;
#   1  NO-CHANGE: nothing changed within SECONDS (default 6): the tap was swallowed or hit the wrong place;
#   2  SLOW: it changed, but the app answered only after TAP_SLOW_MS (or not within sem_dump's ~10 s): the tap worked, but
#      the window sat unresponsive for seconds (a first open reading its classes from disk, for one).
# Either failure's TAP_WHY ends with the top-layer controls dumped after the wait, not the ones before the tap.
# The limit comes from measured taps on the PC (Xvfb, Jan 2027): of 280 that worked, half answered by 610 ms, 90 % by
# 960 ms, 99 % by 1110 ms and the slowest at 1390 ms. The first-open pauses it is for took 1.9 to 3.1 s here and 2 to 8 s
# when first reported. On the phone the harness adds an ssh round trip to each poll.
TAP_SLOW_MS=${RT_TAP_SLOW_MS:-2000}
# now_ms: milliseconds on a clock that never steps (boot time, 10 ms resolution; the wall clock moved during a tap once).
now_ms() { local up; read -r up _ </proc/uptime; echo $((10#${up/./} * 10)); }
tap_change() {
  local h0 h1 i t0 answered=1
  TAP_CHANGE_MS= TAP_MS= TAP_WHY=
  h0=$(xd1 hash)
  t0=$(now_ms)
  xd "click $1 $2" || { TAP_WHY="the click was not delivered"; return 1; }
  for i in $(seq 1 $((${3:-6} * 10))); do
    sleep 0.1
    h1=$(xd1 hash)
    [ "$h1" != "$h0" ] && { TAP_CHANGE_MS=$(($(now_ms) - t0)); break; }
  done
  if [ -z "$TAP_CHANGE_MS" ]; then
    TAP_WHY="NO-CHANGE: nothing changed within ${3:-6} s of the tap; now on screen: $(sem_brief)"
    return 1
  fi
  sem_dump >/dev/null || answered=0
  TAP_MS=$(($(now_ms) - t0))
  settle_fast
  if [ "$answered" = 0 ] || [ "$TAP_MS" -gt "$TAP_SLOW_MS" ]; then
    TAP_WHY="SLOW: the picture changed ${TAP_CHANGE_MS} ms after the tap, but the app answered only $([ "$answered" = 0 ] && echo "not at all" || echo "after ${TAP_MS} ms") (limit ${TAP_SLOW_MS} ms); now on screen: $(sem_brief)"
    log "tap_change $1 $2: $TAP_WHY"
    return 2
  fi
  log "tap_change $1 $2: changed ${TAP_CHANGE_MS} ms, answered ${TAP_MS} ms"
  return 0
}

# drawer_is_open: the navigation drawer is out: its Settings entry (a Tab) is on screen. Closed, its entries have no box.
drawer_is_open() { sem_find Settings Tab; }
# require_list: fail with a message naming the cause when the navigation drawer is still open.
require_list() {
  if drawer_is_open; then fail_with "the navigation drawer is still open (an earlier tap was swallowed)"; return 1; fi
}

# open_drawer: tap the "Open navigation" button until the drawer is out, then let it finish sliding in (a tap during the
# slide is ignored). The button does nothing while the app is busy ("Working..."), and a tap that arrives while the previous
# screen is still loading is lost, so it is tapped again, for about 40 s in all.
open_drawer() {
  local try
  for try in $(seq 1 8); do
    if drawer_is_open; then settle_fast; return 0; fi
    sem_find "Open navigation" Button && xd "click $SEM_X $SEM_Y" "sleep 300"
    sem_wait 5 Settings Tab && { settle_fast; return 0; }
  done
  fail_with "the navigation drawer did not open (${SEM_WHY:-its Settings entry never showed})"; return 1
}

tap() { xd "click $1 $2" "sleep ${3:-900}"; }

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
    sed -e "s/@HOST@/$SERVER_IP/g" -e "s|@ROOT@|$R|g" "$HERE/test-mode.env" >"$R/test-mode.env"
    # RT_PHONE_MODE=1 (the design capture, design/README.md) starts the PC build as the phone does: with an APP_ID, so the
    # app takes its Ubuntu Touch paths, among them the phone's UI density and a window the size of the (Xvfb) screen.
    ( set -a; . "$R/test-mode.env"; [ -n "${MALIIT_ENV_FILE:-}" ] && . "$MALIIT_ENV_FILE"
      [ "${RT_PHONE_MODE:-0}" = 1 ] && APP_ID=mail-demo.thomasredstone_mail-demo_$VERSION
      set +a
      DISPLAY=$XDISPLAY HOME=$R/home XDG_DATA_HOME=$R/data XDG_CACHE_HOME=$R/cache \
      JAVA_OPTS="-Djava.io.tmpdir=$R/cache/tmp ${RT_JAVA_OPTS:-}" \
      JAVA_TOOL_OPTIONS="-Djavax.net.ssl.trustStore=$RUN/trust.p12 -Djavax.net.ssl.trustStorePassword=rtpass1 -Djavax.net.ssl.trustStoreType=PKCS12" \
      nohup "$APP_BIN" >>"$R/app.log" 2>&1 &
      echo $! >"$R/pid" )
    APP_PID=$(cat "$R/pid")
  fi
  # the guard needs a window; wait for it, then for it to paint past the splash
  local i
  if [ "$TARGET" = xvfb ]; then
    # size and place the window before xdrive looks at it: xdrive reads the window's picture, which fails while part of
    # the window is off the screen (a window as large as the screen, as the design capture's is, opens offset by the WM gap)
    local wid=
    for i in $(seq 1 60); do
      wid=$(DISPLAY=$XDISPLAY xdotool search --onlyvisible --pid "$APP_PID" 2>/dev/null | head -1)
      [ -n "$wid" ] && break; sleep 2
    done
    [ -n "$wid" ] || { log "no window for pid $APP_PID"; return 1; }
    DISPLAY=$XDISPLAY xdotool windowsize "$wid" "${RT_WINDOW%x*}" "${RT_WINDOW#*x}" windowmove "$wid" "$RT_WINDOW_X" "$RT_WINDOW_Y"
    sleep 1
  fi
  for i in $(seq 1 60); do xd1 status >/dev/null 2>&1 && break; sleep 2; done
  xd1 status >/dev/null 2>&1 || { log "no window for pid $APP_PID"; return 1; }
  for i in $(seq 1 45); do xd1 expect-painted >/dev/null 2>&1 && return 0; sleep 2; done
  return 4
}

# ---- server oracle ----------------------------------------------------------------------------------------------
STATE() { echo "$SRV/state.txt"; }
st_count() { awk -v f="$1" '$1=="folder" && $2==f {print $3}' "$(STATE)" 2>/dev/null; }
st_smtp() { awk '$1=="smtpReceived" {print $2}' "$(STATE)" 2>/dev/null; }
# st_auth accepted|refused: password checks of the test user the server has answered so far (IMAP LOGIN/AUTHENTICATE, SMTP AUTH)
st_auth() { awk -v k="auth${1^}" '$1==k {print $2}' "$(STATE)" 2>/dev/null; }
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

# ---- controls by label (the app's semantics dump) ------------------------------------------------------------------------
# In test mode the app writes where its controls are when asked (MAIL_TEST_SEMANTICS in test-mode.env; SemanticsDump.kt):
# the harness writes a fresh token to semantics.tsv.request, the app answers with semantics.tsv whose header carries that
# token. One line per control, tab separated:
#   layer pane role left top right bottom enabled focused actions label selection
# Bounds are window pixels, clipped to what is visible (a control scrolled out of view has an empty box); layer 0 is the
# window, 1.. a dialog or popup over it. Only the labels of controls are written (a node with a role, or a field); plain
# text and role-less rows, where message content shows, are `<text N chars>`; never a field's value or an address.
# selection is empty, all or part for a field (how much of its text is selected, as last composed), - for anything else.
SEM_N=0
# sem_dump: ask for a fresh dump and print it. Fails when the app does not answer within ~10 s.
sem_dump() {
  SEM_N=$((SEM_N + 1))
  local tok="rt-$$-$SEM_N-$RANDOM"
  if [ "$TARGET" = phone ]; then
    ph "F=$PH_R/semantics.tsv; printf '%s\n' $tok >\$F.request.new && mv -f \$F.request.new \$F.request; for i in \$(seq 1 50); do head -1 \$F 2>/dev/null | grep -q 'token=$tok	' && exec cat \$F; sleep 0.2; done; exit 1"
  else
    local f=$XROOT/semantics.tsv i
    printf '%s\n' "$tok" >"$f.request.new" && mv -f "$f.request.new" "$f.request"
    for i in $(seq 1 50); do
      head -1 "$f" 2>/dev/null | grep -q "token=$tok	" && { cat "$f"; return 0; }
      sleep 0.2
    done
    return 1
  fi
}

# sem_find LABEL [ROLE]: find the one visible control labelled exactly LABEL (and of ROLE, e.g. Button, when given) in the
# topmost layer (a dialog covers the window under it). Sets SEM_X SEM_Y (its centre, as fractions of the window, which xdrive
# takes on both targets whatever its dp scale), SEM_LINE (its dump line) and, on failure, SEM_WHY.
sem_find() {
  local label=$1 role=${2:-} dump st wx wy ww wh
  SEM_X= SEM_Y= SEM_LINE= SEM_WHY=
  dump=$(sem_dump) || { SEM_WHY="the app did not answer a semantics dump request (is MAIL_TEST_SEMANTICS set?)"; return 1; }
  st=$(xd1 status) || { SEM_WHY="no window"; return 1; }
  wx=$(sed -n 's/.* x=\(-\{0,1\}[0-9]*\) .*/\1/p' <<<"$st"); wy=$(sed -n 's/.* y=\(-\{0,1\}[0-9]*\) .*/\1/p' <<<"$st")
  ww=$(sed -n 's/.* w=\([0-9]*\) .*/\1/p' <<<"$st"); wh=$(sed -n 's/.* h=\([0-9]*\) .*/\1/p' <<<"$st")
  local out
  out=$(awk -F'\t' -v l="$label" -v r="$role" -v wx="$wx" -v wy="$wy" -v ww="$ww" -v wh="$wh" '
    NR == 1 { pre = l ~ /\*$/; p = substr(l, 1, length(l) - 1)
      for (i = 1; i <= NF; i++) if ($i ~ /^screen=/) { split(substr($i, 8), s, ","); sx = s[1]; sy = s[2] } next }
    { if ($1 > top) top = $1 }
    (pre ? index($11, p) == 1 : $11 == l) && (r == "" || $3 == r) { n++; line[n] = $0; lay[n] = $1; vis[n] = ($6 > $4 && $7 > $5); en[n] = $8
      cx[n] = (($4 + $6) / 2 + sx - wx) / ww; cy[n] = (($5 + $7) / 2 + sy - wy) / wh }
    END {
      if (n == 0) { print "WHY\tno control labelled \"" l "\"" (r == "" ? "" : " with role " r) " on screen"; exit }
      m = 0; for (i = 1; i <= n; i++) if (lay[i] == top) { m++; k = i }
      if (m == 0) { print "WHY\t\"" l "\" is only under the dialog or popup in layer " top; exit }
      v = 0; for (i = 1; i <= n; i++) if (lay[i] == top && vis[i]) { v++; k = i }
      if (v == 0) { print "WHY\t\"" l "\" is there but scrolled out of view"; exit }
      if (v > 1) { msg = ""; for (i = 1; i <= n; i++) if (lay[i] == top && vis[i]) msg = msg " [" line[i] "]"; print "WHY\t" v " controls labelled \"" l "\":" msg; exit }
      if (en[k] != 1) { print "WHY\t\"" l "\" is disabled"; exit }
      printf "OK\t%.6f\t%.6f\t%s\n", cx[k], cy[k], line[k]
    }' <<<"$dump")
  case $out in
    OK*) IFS=$'\t' read -r _ SEM_X SEM_Y SEM_LINE <<<"$out"; return 0 ;;
    *) SEM_WHY=${out#WHY	}; SEM_WHY=${SEM_WHY:-no answer}; return 1 ;;
  esac
}

# sem_brief: the visible labelled controls of the topmost layer, from a fresh dump, as "Label (Role), ..." (at most 15), for
# failure lines that say what the screen shows now.
sem_brief() {
  local dump
  dump=$(sem_dump) || { echo "(the app did not answer a semantics dump)"; return 0; }
  awk -F'\t' 'NR > 1 && $6 > $4 && $7 > $5 && $11 != "" { n++; lay[n] = $1; txt[n] = $11 ($3 == "-" ? "" : " (" $3 ")"); if ($1 > top) top = $1 }
    END { for (i = 1; i <= n; i++) if (lay[i] == top && k < 15) { printf "%s%s", (k ? ", " : ""), txt[i]; k++ }
      if (k == 0) printf "(no labelled control)" }' <<<"$dump"
}

# tap_label LABEL [ROLE]: tap the centre of the control labelled LABEL, checked by tap_change (the picture must change and
# the app answer within TAP_SLOW_MS). Fails, naming why, when the control is absent, hidden, disabled or ambiguous, or the
# tap was NO-CHANGE or SLOW; the failure line gives what was tapped and the screen after the wait.
tap_label() {
  sem_find "$@" || { fail_with "tap_label \"$1\": $SEM_WHY"; return 1; }
  local tapped=$SEM_LINE
  tap_change "$SEM_X" "$SEM_Y" || { fail_with "tap_label \"$1\" (tapped: $tapped): $TAP_WHY"; return 1; }
}

# wait_label SECONDS LABEL [ROLE]: wait until the control labelled LABEL is visible and enabled in the topmost layer.
wait_label() {
  local n=$1 i
  shift
  for i in $(seq 1 "$n"); do sem_find "$@" && return 0; sleep 1; done
  fail_with "wait_label \"$1\" (${n}s): $SEM_WHY"; return 1
}

# sem_wait SECONDS LABEL [ROLE]: wait_label without the failure message, for a caller that tries again or reports itself.
sem_wait() {
  local n=$1 i
  shift
  for i in $(seq 1 "$n"); do sem_find "$@" && return 0; sleep 1; done
  return 1
}
# sem_shown LABEL [ROLE]: the control is on screen in the topmost layer, enabled or not (a page that is busy disables it).
sem_shown() { sem_find "$@" || [ "$SEM_WHY" = "\"$1\" is disabled" ]; }
# app_ready SECONDS: the app's UI thread is serving: it answers a semantics dump (asked for from inside the composition, so
# an answer means a frame was composed after the request) and the picture has settled. A relaunched app is waited on this,
# not on a fixed sleep.
app_ready() {
  local n=$1 i
  for i in $(seq 1 "$n"); do [ -n "$(sem_dump)" ] && { settle_fast; return 0; }; sleep 1; done
  fail_with "the app did not answer a semantics dump within ${n}s of starting"; return 1
}
# label_focused LABEL [ROLE]: the control labelled LABEL has keyboard focus (dump column 9).
label_focused() { sem_find "$@" && [ "$(cut -f9 <<<"$SEM_LINE")" = 1 ]; }
# select_all: ctrl+a in the focused field, then wait until the app has composed the selection (dump column 12 `all`, or
# `empty` for a field with no text). A key typed before that edits the field as it was before the select-all: the text
# field handles each key against the value it was last composed with, so when ctrl+a and the next keys reach the app
# within one frame (a busy UI thread queues them and then handles them together) the typed text went in at the caret,
# next to the old text, instead of replacing it.
select_all() {
  xd "key ctrl+a" || return 1
  wait_for 10 focused_selected_all || { fail_with "ctrl+a did not select the text of the focused field (${SEM_WHY:-no focused field selected all})"; return 1; }
}
focused_selected_all() {
  local dump
  SEM_WHY=
  dump=$(sem_dump) || { SEM_WHY="the app did not answer a semantics dump request"; return 1; }
  awk -F'\t' 'NR > 1 && $9 == 1 && $10 ~ /edit/ && ($12 == "all" || $12 == "empty") { ok = 1 } END { exit !ok }' <<<"$dump"
}
# dialog_field_focused: the text field of a dialog (the account name dialog's has no label) has keyboard focus, by the
# semantics dump. Keys sent before this are lost or land elsewhere.
dialog_field_focused() { label_focused "" TextField && [ "$(cut -f2 <<<"$SEM_LINE")" = dialog ]; }

# field_set LABEL VALUE: tap the text field labelled LABEL, wait until the dump says it has focus, select its text
# (select_all: a value the page prefilled is replaced, not added to), type VALUE, and wait until the dump says the field
# holds text with the caret after it (selection `part`): the keys have reached the app, so the next action cannot overtake
# them. Fails naming the field when it never took focus or the typing never arrived.
field_set() {
  wait_label 20 "$1" TextField || return 1
  xd "click $SEM_X $SEM_Y" || return 1
  wait_for 10 label_focused "$1" TextField || { fail_with "the field \"$1\" did not take focus after a tap (${SEM_WHY:-$SEM_LINE})"; return 1; }
  select_all || return 1
  xd "type $2" || return 1
  wait_for 10 field_typed "$1" || { fail_with "the text typed into \"$1\" did not arrive (${SEM_WHY:-$SEM_LINE})"; return 1; }
}
field_typed() { label_focused "$1" TextField && [ "$(cut -f12 <<<"$SEM_LINE")" = part ]; }

# select_pick LIST ITEM: open the drop-down list labelled LIST (role DropdownList), tap its option labelled ITEM (options
# are buttons; checked to be in the list's popup), then wait until the popup has closed and LIST is in the topmost layer
# again. The picked value itself is not in the dump (a field's text never is).
select_pick() {
  tap_label "$1" DropdownList || return 1
  wait_label 10 "$2" Button || { fail_with "the \"$1\" list did not open with an option \"$2\": $SEM_WHY"; return 1; }
  [ "$(cut -f2 <<<"$SEM_LINE")" = popup ] || { fail_with "\"$2\" is not an option of the \"$1\" list (found instead: $SEM_LINE)"; return 1; }
  tap_label "$2" Button || return 1
  wait_for 10 sem_find "$1" DropdownList || { fail_with "the \"$1\" list did not close after picking \"$2\" ($SEM_WHY)"; return 1; }
}
