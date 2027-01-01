# shellcheck shell=bash
# memory-ceiling: the app's resident memory at fixed points of a first launch, against a ceiling; and the lifecycle
# entries of the sync diagnostic log for the window signals Xvfb can give (focus out and back, iconify and restore).
# Sourced by scenario.sh. README.md, "memory-ceiling", says how the ceiling was set and why its margin holds.

# Ceilings in MiB, from the fixed build's numbers in this step plus the stated margin (README.md).
MEM_CEILING_MIB=${RT_MEMORY_CEILING_MIB:-470}
MEM_HWM_CEILING_MIB=${RT_MEMORY_HWM_CEILING_MIB:-600}
# The phone's runtime is JDK 21 (a jlink image); the PC's default java may be newer, which uses memory differently.
MEM_JAVA_HOME=${RT_MEMORY_JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}

# mem_launch_opts: the JVM options packaging/launch.sh gives the phone's java, less the two it picks per run (the
# archive options, set here for a first launch), plus the phone's memory and core count: the JVM sizes its default heap
# from MaxRAM (the FP4 has 6 GB; 5.5 GiB is what it reports) and its thread pools from the core count.
mem_launch_opts() {
  sed -n '/^exec .*bin\/java/,/-jar/p' "$HERE/../../packaging/launch.sh" |
    grep -o -- '-XX:[-+][A-Za-z]*\|-XX:[A-Za-z]*=[^ "\\]*' | grep -v RecordDynamicDumpInfo | tr '\n' ' '
  printf '%s' "-XX:MaxRAM=5632m -XX:ActiveProcessorCount=8"
}

# mem_sample NAME [info]: logs resident memory (VmRSS) and its peak (VmHWM) in MiB; sets MEM_RSS and MEM_HWM. A sample
# counts toward the ceiling unless marked info: those are taken while the archive dump may be running (README.md).
mem_sample() {
  local status
  status=$(cat "/proc/$APP_PID/status" 2>/dev/null) || { fail_with "no /proc status for the app (pid $APP_PID)"; return 1; }
  MEM_RSS=$(awk '/^VmRSS:/{print int($2 / 1024)}' <<<"$status")
  MEM_HWM=$(awk '/^VmHWM:/{print int($2 / 1024)}' <<<"$status")
  log "memory $1: rss=${MEM_RSS}MiB hwm=${MEM_HWM}MiB at $((SECONDS - MEM_LAUNCHED))s"
  echo "memory $1: rss=${MEM_RSS}MiB hwm=${MEM_HWM}MiB at $((SECONDS - MEM_LAUNCHED))s" >&2
  [ "${2:-}" = info ] && return 0
  [ "$MEM_RSS" -gt "$MEM_PEAK" ] && MEM_PEAK=$MEM_RSS MEM_PEAK_AT=$1
  return 0
}

# mem_diag_has PATTERN: a line of the sync diagnostic log after the mark matches PATTERN (grep -E). The mark is the
# step's start, moved on by mem_mark before each window signal so that an entry from launch cannot answer for it.
mem_diag_has() { [ -n "$MEM_DIAG" ] && tail -n +"$((MEM_DIAG_LINES + 1))" "$MEM_DIAG" | grep -qE "$1"; }
mem_mark() { MEM_DIAG_LINES=$(wc -l <"$MEM_DIAG"); }

mem_window() { DISPLAY=$XDISPLAY xdotool search --onlyvisible --pid "$APP_PID" 2>/dev/null | head -1; }

# mem_lifecycle: the window signals Xvfb can give, each checked by the entry it must write. Focus goes to the root
# window, as Mir's Xwayland window manager does when another app takes the screen (XWaylandWM::set_focus(false)), and
# comes back as a window manager gives it (xdrive takefocus: WM_TAKE_FOCUS, which is what AWT reports focus from; a
# bare X focus change is not). WM_STATE becomes Iconic without an unmap, as Mir writes it for a hidden surface. SIGSTOP
# and a system suspend are not given here (the app's unit tests cover their handling; only the phone can show them).
mem_lifecycle() {
  local root rel before after
  [ -n "$(mem_window)" ] || { fail_with "no app window for the lifecycle signals"; return 1; }
  [ -n "$MEM_DIAG" ] || { fail_with "no sync-diagnostics.log under $XROOT"; return 1; }
  root=$(DISPLAY=$XDISPLAY xwininfo -root | awk '/Window id/{print $4}')
  mem_mark
  DISPLAY=$XDISPLAY xdotool windowfocus "$root" 2>>"$LOG"
  wait_for 20 mem_diag_has '^[^ ]+ background cause=focus-lost rss=[0-9]+MiB' ||
    { fail_with "focus moved to the root window but no \"background cause=focus-lost\" entry was logged"; return 1; }
  wait_for 30 mem_diag_has 'background-release steps=[a-z,-]+ rss-before=[0-9]+MiB rss-after=[0-9]+MiB' ||
    { fail_with "no background-release entry within 30s of leaving the foreground"; return 1; }
  rel=$(tail -n +"$((MEM_DIAG_LINES + 1))" "$MEM_DIAG" | grep -E 'background-release' | tail -1)
  before=$(sed -n 's/.* rss-before=\([0-9]*\)MiB.*/\1/p' <<<"$rel"); after=$(sed -n 's/.* rss-after=\([0-9]*\)MiB.*/\1/p' <<<"$rel")
  sleep 1
  mem_sample background info || return 1
  log "release: $rel"
  [ "$after" -lt "$before" ] || { fail_with "the background release freed nothing ($before -> $after MiB)"; return 1; }
  mem_mark
  xd takefocus >/dev/null || { fail_with "xdrive could not give the app the focus back"; return 1; }
  wait_for 20 mem_diag_has '^[^ ]+ foreground cause=focus-gained' ||
    { fail_with "focus came back but no \"foreground cause=focus-gained\" entry was logged"; return 1; }
  # Iconic (3) and back to Normal (1), the window staying mapped. The property must have type WM_STATE, as Mir writes
  # it: AWT ignores a CARDINAL one, which is all xprop can set.
  mem_mark
  xd "wmstate 3" >/dev/null || { fail_with "xdrive could not set WM_STATE Iconic"; return 1; }
  wait_for 20 mem_diag_has '^[^ ]+ background cause=iconified' ||
    { fail_with "WM_STATE Iconic was set but no \"background cause=iconified\" entry was logged"; return 1; }
  mem_mark
  xd "wmstate 1" >/dev/null || { fail_with "xdrive could not set WM_STATE Normal"; return 1; }
  wait_for 20 mem_diag_has '^[^ ]+ foreground cause=deiconified' ||
    { fail_with "WM_STATE Normal was set but no \"foreground cause=deiconified\" entry was logged"; return 1; }
  xd takefocus >/dev/null
  return 0
}

s_memory_ceiling() {
  local n archive_dir=$XROOT/cache/rt-memory
  [ "$TARGET" = xvfb ] || { echo "skipped: the ceiling is set from Xvfb numbers; the phone's are measured on the phone" >&2; return 0; }
  [ -x "$MEM_JAVA_HOME/bin/java" ] || echo "note: no JDK at $MEM_JAVA_HOME; the ceiling was set with JDK 21" >&2
  srv_cmd "deliverhtml 40 Newsletter"
  # a first launch, as after an install: the JVM records what the archive needs and the app dumps it after 45 s
  stop_app TERM
  mkdir -p "$archive_dir"  # the run dir is new for each run: no archive from an earlier one
  MEM_PEAK=0 MEM_PEAK_AT=
  MEM_DIAG=$(find "$XROOT" -name sync-diagnostics.log 2>/dev/null | head -1)
  MEM_DIAG_LINES=$( [ -n "$MEM_DIAG" ] && wc -l <"$MEM_DIAG" || echo 0)
  MEM_DIAG_START=$MEM_DIAG_LINES
  MEM_LAUNCHED=$SECONDS
  JAVA_HOME=$MEM_JAVA_HOME MAIL_CDS_DUMP_TO=$archive_dir/mail-demo-rt.jsa \
    RT_JAVA_OPTS="${RT_JAVA_OPTS:-} $(mem_launch_opts) -XX:+RecordDynamicDumpInfo -Xshare:auto" launch_app ||
    { fail_with "app did not start with the phone's JVM options"; return 1; }
  app_ready 60 || return 1
  log "memory launch: $(tr '\0' ' ' <"/proc/$APP_PID/cmdline" | grep -o -- ' -X[^ ]*' | tr -d '\n')"
  goto_inbox_list || return 1
  sync_inbox || return 1
  wait_for 60 loc_is INBOX "$(st_count INBOX)" || true
  wait_label 120 "$LIST_SORT" Button || return 1
  settle_fast; sleep 3
  mem_sample synced info || return 1
  for n in 1 2 3 4 5 6; do xd "scroll 15" "sleep 700" >/dev/null; done
  for n in 1 2 3 4 5 6; do xd "scroll -15" "sleep 700" >/dev/null; done
  settle_fast; sleep 2
  mem_sample scrolled info || return 1
  # the app dumps the archive 45 s after launch, in about 3 s on this PC; what it keeps afterwards is what the ceiling is for
  wait_for 90 test -s "$archive_dir/mail-demo-rt.jsa" ||
    { fail_with "the app wrote no class data archive within 90s of a first launch (see app.log)"; return 1; }
  sleep 3
  mem_sample archived || return 1
  for n in 1 2; do
    open_list_row "$n" "list row $n" || return 1
    # the reader's up arrow, as the scenario looks for it: its Delete button is not always in the app bar
    wait_label 20 "Navigate up" Button || { fail_with "the reader did not open for list row $n: $SEM_WHY"; return 1; }
    sleep 2
    leave_reader || return 1
  done
  settle_fast; sleep 2
  mem_sample opened || return 1
  # two minutes after launch, as the phone's report was taken; the archive dump (45 s) is over by then
  while [ $((SECONDS - MEM_LAUNCHED)) -lt 120 ]; do sleep 2; done
  mem_sample t120 || return 1
  local hwm=$MEM_HWM
  # judged before the lifecycle part, so that a build without its log entries still fails here on memory alone
  if [ "$MEM_PEAK" -gt "$MEM_CEILING_MIB" ]; then
    fail_with "resident memory ${MEM_PEAK}MiB at \"$MEM_PEAK_AT\" is over the ceiling of ${MEM_CEILING_MIB}MiB"; return 1
  fi
  if [ "$hwm" -gt "$MEM_HWM_CEILING_MIB" ]; then
    fail_with "peak resident memory ${hwm}MiB by two minutes is over the ceiling of ${MEM_HWM_CEILING_MIB}MiB"; return 1
  fi
  echo "resident memory at most ${MEM_PEAK}MiB (at $MEM_PEAK_AT; ceiling ${MEM_CEILING_MIB}MiB), peak ${hwm}MiB (ceiling ${MEM_HWM_CEILING_MIB}MiB)" >&2
  [ -n "$MEM_DIAG" ] || MEM_DIAG=$(find "$XROOT" -name sync-diagnostics.log 2>/dev/null | head -1)
  mem_lifecycle || return 1
  MEM_DIAG_LINES=$MEM_DIAG_START  # the alive entry written at launch
  mem_diag_has '^[^ ]+ alive rss=[0-9]+MiB heap=[0-9]+MiB foreground=(true|false) up=[0-9]+s' ||
    { fail_with "no \"alive\" entry was logged at launch"; return 1; }
  mem_mark
  stop_app TERM
  wait_for 10 mem_diag_has '^[^ ]+ exit cause=sigterm rss=[0-9]+MiB up=[0-9]+s' ||
    { fail_with "the app was sent SIGTERM but logged no \"exit cause=sigterm\" entry"; return 1; }
  launch_app || { fail_with "app did not come back after the memory step"; return 1; }
  app_ready 30 || return 1
  goto_inbox_list || return 1
}
