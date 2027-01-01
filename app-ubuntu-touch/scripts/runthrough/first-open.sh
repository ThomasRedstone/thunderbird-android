# First-open loop, a scenario for run.sh (RT_SCENARIO=$PWD/first-open.sh). It runs account-setup and open-inbox once,
# then FO_LOOPS rounds; in each round every screen in FO_SCREENS gets a freshly launched, settled app and one timed tap that
# opens that screen for the first time in the process. One line per tap goes to $RUN/first-open.tsv: the tap_change
# outcome (ok, SLOW, NO-CHANGE), click to first picture change (the press feedback), click to the app answering again,
# click to the screen's control showing, and the app's memory after start-up (RSS, heap used and RSS after a full
# collection, loaded classes and metaspace; needs jcmd).
#
# Env: FO_LOOPS (10); FO_SCREENS (settings; also password, server, account, compose, search, reader, move, setup); FO_SETTLE
# (30 s idle before each tap); FO_LIB, the install's lib directory, whose jars are dropped from the page cache before
# each tap (FO_EVICT=1, the default); FO_CLASSLOG=1 logs class loads, writing <screen>-<n>/loaded-after-tap.txt for
# scripts/first-open-classes.sh; FO_DISKLOAD_FILE, a large file on the jars' disk read (uncached) by FO_DISKLOAD_JOBS
# readers during each tap, for a busy disk. Xvfb only.
# shellcheck shell=bash
. "$HERE/scenario.sh"
FO_LOOPS=${FO_LOOPS:-10}
FO_SCREENS=${FO_SCREENS:-settings}
FO_SETTLE=${FO_SETTLE:-30}
FO_OUT=$RUN/first-open.tsv
JCMD=${FO_JCMD:-jcmd}

fo_note() { printf '%s\n' "$*" >>"$FO_OUT"; }

# fo_mem: resident memory before a collection, then heap used and metaspace used after a full collection (KiB).
FO_MEM=
fo_mem() {
  local rss hi
  rss=$(awk '/^VmRSS:/ {print $2}' "/proc/$APP_PID/status")
  "$JCMD" "$APP_PID" GC.run >/dev/null 2>&1
  hi=$("$JCMD" "$APP_PID" GC.heap_info 2>/dev/null)
  FO_MEM="rss=${rss}K heapUsed=$(sed -n 's/.*committed [0-9]*K, used \([0-9]*\)K.*/\1/p' <<<"$hi" | head -1)K rssAfterGc=$(awk '/^VmRSS:/ {print $2}' "/proc/$APP_PID/status")K classes=$("$JCMD" "$APP_PID" VM.classloader_stats 2>/dev/null | awk '/^Total/ {print $4 " metaBlocks=" int($6 / 1024) "K"}')"
}

# fo_measure X Y DIR LABEL ROLE: evict the app's jars from the page cache (FO_EVICT=1), then tap with the harness's
# tap_change (FO_TAP: ok, SLOW or NO-CHANGE; FO_FB = its TAP_CHANGE_MS, the first picture change, i.e. the tap's feedback;
# FO_RESP = its TAP_MS, the app answering again), then the moment the target control (LABEL, ROLE) is on screen (FO_OPEN).
FO_FB= FO_OPEN= FO_RESP= FO_TAP=
fo_measure() {
  local x=$1 y=$2 d=$3 label=$4 role=$5 t0 el rc
  mkdir -p "$d"
  FO_FB=never FO_OPEN=never FO_RESP=never
  if [ "${FO_EVICT:-1}" = 1 ]; then for j in "$FO_LIB"/*.jar; do dd if="$j" iflag=nocache count=0 status=none; done; fi
  t0=$(now_ms)
  tap_change "$x" "$y"; rc=$?
  case $rc in 0) FO_TAP=ok ;; 1) FO_TAP=NO-CHANGE ;; *) FO_TAP=SLOW ;; esac
  FO_FB=${TAP_CHANGE_MS:-never} FO_RESP=${TAP_MS:-never}
  [ -n "$TAP_WHY" ] && printf '%s\n' "$TAP_WHY" >"$d/tap-why.txt"
  while :; do
    if sem_shown "$label" "$role"; then FO_OPEN=$(($(now_ms) - t0)); break; fi
    el=$(($(now_ms) - t0)); [ $el -gt 40000 ] && break
    sleep 0.1
  done
  [ "$FO_OPEN" != never ]
}

fo_relaunch() {
  stop_app TERM
  check_interval_env "${FO_INTERVAL:-}" || return 1
  if [ "${FO_CLASSLOG:-0}" = 1 ]; then RT_JAVA_OPTS="-Xlog:class+load=info:file=$1"; else RT_JAVA_OPTS=; fi
  export RT_JAVA_OPTS
  launch_app || { fail_with "relaunch failed"; return 1; }
  app_ready 60 || return 1
  goto_inbox_list || return 1
  wait_label 180 "$LIST_SORT" Button || return 1
  sleep "$FO_SETTLE"
  wait_label 60 "$LIST_SORT" Button
}

# per screen: fo_pre_S leaves the app one tap away from the screen and sets SEM_X SEM_Y to that tap; FO_T_LABEL/ROLE name
# a control of the screen
fo_pre_settings() { open_drawer && sem_find Settings Tab && FO_T_LABEL="Theme*" FO_T_ROLE=Button; }
fo_pre_server() {
  open_settings && settings_open_account "$ACCOUNT_NAME" && sem_find "Incoming server" Button && FO_T_LABEL="Password*" FO_T_ROLE=TextField
}
fo_pre_account() { open_settings && for more in 1 2 3 4; do sem_find "$ACCOUNT_NAME" Button && break; xd "scroll 30" "sleep 1000" || return 1; done && sem_find "$ACCOUNT_NAME" Button && FO_T_LABEL="Name, colour and avatar" FO_T_ROLE=Button; }
fo_pre_compose() { sem_find "Write message" Button && FO_T_LABEL=Send FO_T_ROLE=Button; }
fo_pre_search() { sem_find Search Button && FO_T_LABEL=Search FO_T_ROLE=TextField; }
fo_pre_reader() { list_row_find 1 && FO_T_LABEL="Navigate up" FO_T_ROLE=Button; }
fo_pre_move() {
  open_list_row 1 "message 1" && wait_label 20 "Navigate up" Button && settle_fast && tap_label "More options" Button &&
    wait_label 10 "Move message" Button && FO_T_LABEL="Find folder" FO_T_ROLE=TextField
}

fo_iter() {
  local screen=$1 i=$2 d=$RUN/$1-$2 n0 ns outcome jars=-
  if [ "$screen" = password ]; then FO_INTERVAL=5; else FO_INTERVAL=; fi
  mkdir -p "$d"
  fo_relaunch "$d/classload.log" || return 1
  fo_mem
  local mem=$FO_MEM
  sleep 3
  ns=$(wc -l <"$d/classload.log" 2>/dev/null || echo 0)
  "fo_pre_$screen" || { fail_with "could not reach the tap before $screen: ${SEM_WHY:-}"; return 1; }
  settle_fast
  n0=$(wc -l <"$d/classload.log" 2>/dev/null || echo 0)
  fo_diskload_start
  if fo_measure "$SEM_X" "$SEM_Y" "$d" "$FO_T_LABEL" "$FO_T_ROLE"; then outcome=ok; else outcome=NEVER; fi
  fo_diskload_stop
  local post=0
  if [ "$(type -t "fo_post_$screen")" = function ]; then "fo_post_$screen" || post=1; fi
  if [ "${FO_CLASSLOG:-0}" = 1 ]; then
    tail -n +"$((n0 + 1))" "$d/classload.log" | grep -v 'source: shared objects file' >"$d/loaded-after-tap.txt"
    tail -n +"$((ns + 1))" "$d/classload.log" | grep -v "source: shared objects file" >"$d/loaded-after-settle.txt"
    grep -c 'source: jrt:/\|source: file:\|source: jar:' "$d/loaded-after-tap.txt" >"$d/loaded-count.txt"
    jars=$(grep -c 'source: file:.*/lib/[^/]*\.jar$' "$d/loaded-after-tap.txt")  # 0 matches: prints 0
  fi
  fo_note "$screen	$i	$(date +%T)	load=$(cut -d' ' -f1 /proc/loadavg)	outcome=$outcome	tap=$FO_TAP	feedback=${FO_FB}ms	answered=${FO_RESP}ms	open=${FO_OPEN}ms	jarClasses=$jars	$mem"
  [ "$outcome" = ok ] || { fail_with "$screen did not open within 40 s of the tap"; return 1; }
  [ $post = 0 ] || { fail_with "$screen: the step after the tap failed (${SEM_WHY:-see above})"; return 1; }
  # with FO_CLASSLOG=1, the tap must not read more than FO_MAX_JAR_CLASSES (50) classes from the jars: the first-open
  # warm-up should have loaded them (a few of the app's own anonymous classes are left out of the list on purpose)
  if [ "$jars" != - ] && [ "$jars" -gt "${FO_MAX_JAR_CLASSES:-50}" ]; then
    fail_with "$screen: the tap read $jars classes from the jars (limit ${FO_MAX_JAR_CLASSES:-50}; first: $(grep -m3 "source: file:.*/lib/" "$d/loaded-after-tap.txt" | sed "s/.*\] \([^ ]*\) source.*/\1/" | paste -sd" "))"
    return 1
  fi
}

run_scenario() {
  step account-setup s_account_setup
  step open-inbox s_open_inbox
  local i s
  for i in $(seq 1 "$FO_LOOPS"); do
    for s in $FO_SCREENS; do step "$s-$i" "fo_iter $s $i"; done
  done
}

# the "Update password" banner (the server refuses the saved password) opens Settings straight on the incoming server page
fo_pre_password() {
  srv_cmd "password rt-password-fo"
  wait_for 40 prompt_shown || { srv_cmd "password $PW"; SEM_WHY="no Update password prompt within 40 s"; return 1; }
  sleep 2
  prompt_shown && FO_T_LABEL="Password*" FO_T_ROLE=TextField
}
fo_post_password() { srv_cmd "password $PW"; }
# the account setup wizard from "Set up account" on the Mailboxes page, once Remove account has taken the only account (as
# a full run reaches maliit-typing); the post step goes through the wizard again, so the next round starts with an account
fo_pre_setup() {
  s_remove_account "$ACCOUNT_NAME" && sem_find "Set up account" Button && FO_T_LABEL="Email address" FO_T_ROLE=TextField
}
fo_post_setup() { account_wizard; }
# fo_diskload_start / _stop: with FO_DISKLOAD_FILE set, FO_DISKLOAD_JOBS (1) readers keep the disk busy with direct
# (uncached) random reads of it during the timed tap, as other builds did when the freeze was seen.
FO_DL_PID=
fo_diskload_start() {
  [ -n "${FO_DISKLOAD_FILE:-}" ] || return 0
  local k
  FO_DL_PID=
  for k in $(seq 1 "${FO_DISKLOAD_JOBS:-1}"); do
    FILE=$FO_DISKLOAD_FILE bash -c 'while :; do dd if="$FILE" of=/dev/null bs=64k count=4 skip=$(((RANDOM * 32768 + RANDOM) % 60000)) iflag=direct status=none; done' &
    FO_DL_PID="$FO_DL_PID $!"
  done
  sleep 2
}
fo_diskload_stop() {
  [ -n "$FO_DL_PID" ] || return 0
  local p
  for p in $FO_DL_PID; do pkill -P "$p" dd 2>/dev/null; kill "$p" 2>/dev/null; wait "$p" 2>/dev/null; done
  FO_DL_PID=
}
