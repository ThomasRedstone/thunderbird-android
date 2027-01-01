# shellcheck shell=bash
# check-on-return and screen-off: automatic mail checks follow the app in and out of the foreground. Sourced by
# scenario.sh; both steps run on the xvfb target only (they move the X focus and fake the screen on the PC).
#
# Neither step writes the account's check interval: the account keeps what the setup wizard stored (its default, fifteen
# minutes, as on Thunderbird for Android). The only shortening is the test-mode knob MAIL_TEST_CHECK_INTERVAL_SECONDS
# (TestMode.kt checkPeriod), which applies only to an account whose own interval is not "never", so an account that
# checks manually would fail both steps.

# ci_diag_has PATTERN: a line of the sync diagnostic log after the mark matches PATTERN (grep -E); ci_mark moves the mark.
CI_DIAG= CI_DIAG_LINES=0
ci_diag_has() { [ -n "$CI_DIAG" ] && tail -n +"$((CI_DIAG_LINES + 1))" "$CI_DIAG" | grep -qE "$1"; }
ci_mark() {
  [ -n "$CI_DIAG" ] || CI_DIAG=$(find "$XROOT" -name sync-diagnostics.log 2>/dev/null | head -1)
  CI_DIAG_LINES=$( [ -n "$CI_DIAG" ] && wc -l <"$CI_DIAG" || echo 0)
}
ci_diag_tail() { [ -n "$CI_DIAG" ] && tail -n +"$((CI_DIAG_LINES + 1))" "$CI_DIAG" | tr '\n' ';'; }

# ci_account_interval: the account's interval as the wizard stored it, read from the app's database (read-only).
ci_account_interval() {
  mdb_is "select interval_minutes from account_sync" 15 ||
    { fail_with "the account's stored interval is \"$(mdb_q 'select interval_minutes from account_sync')\", not the wizard's default of 15 minutes"; return 1; }
}

# ci_idle_inbox: the app on its Inbox list with the start-up check over.
ci_idle_inbox() {
  app_ready 30 || return 1
  goto_inbox_list || return 1
  wait_label 180 "$LIST_SORT" Button || return 1
  sleep "${RT_SETTLE_SECONDS:-20}"
  wait_label 60 "$LIST_SORT" Button
}

# ci_quiet SECONDS WHY: for SECONDS, no check starts (diagnostic log), the server sees no login and the delivered message
# stays off the app's database (CI_LOCAL is the local count before the delivery).
ci_quiet() {
  local logins
  logins=$(st_auth accepted)
  sleep "$1"
  ! ci_diag_has ' check phase=start ' || { fail_with "a mail check started $2: $(ci_diag_tail)"; return 1; }
  [ "$(st_auth accepted)" = "$logins" ] || { fail_with "the app logged in to the server $2"; return 1; }
  [ "$(loc_count INBOX)" = "$CI_LOCAL" ] || { fail_with "the delivered message reached the app $2"; return 1; }
}

# ci_deliver SUBJECT: one message on the server; CI_LOCAL is the app's local Inbox count before it.
ci_deliver() {
  local n
  CI_LOCAL=$(loc_count INBOX)
  n=$(st_count INBOX)
  srv_cmd "deliver 1 $1"
  wait_for 10 eq "st_count INBOX" "$((n + 1))" || { fail_with "server did not take the extra message"; return 1; }
}

# ci_fetched_within SECONDS WHAT: a check starts within SECONDS of the mark and the delivered message reaches the app.
ci_fetched_within() {
  local t0=$SECONDS
  wait_for "$1" ci_diag_has ' check phase=start ' || { fail_with "no mail check started within ${1}s of $2: $(ci_diag_tail)"; return 1; }
  log "check started $((SECONDS - t0))s after $2"
  wait_for 40 eq "loc_count INBOX" "$((CI_LOCAL + 1))" || { fail_with "the delivered message did not reach the app after $2"; return 1; }
}

# ci_relaunch_default: the app again with its account's own interval and no fake screen, for the steps after.
ci_relaunch_default() {
  stop_app TERM
  check_interval_env "" || return 1
  unset MAIL_TEST_SCREEN
  launch_app || { fail_with "app did not come back"; return 1; }
  app_ready 30
}

# ---- check-on-return: leaving the foreground stops the timer; coming back once the interval has passed checks at once ----
# Relaunched with a 20 s check interval. Focus goes to the root window (as in memory-ceiling, mem_lifecycle), a message is
# delivered, and over two intervals in the background nothing is checked. Focus comes back: the interval has passed since
# the last check, so a check must start within 8 s (well inside one interval, so not the timer's next tick) and bring
# the message in with no tap.
s_check_on_return() {
  local interval=20 rc=0
  [ "$TARGET" = xvfb ] || { echo "skipped: the X focus is moved on Xvfb only" >&2; return 0; }
  ci_account_interval || return 1
  relaunch_with_interval $interval || { fail_with "app did not come back with a short check interval"; return 1; }
  ci_check_on_return $interval || rc=1
  ci_relaunch_default || return 1
  return $rc
}
ci_check_on_return() {
  local interval=$1 root
  ci_idle_inbox || return 1
  ci_mark
  root=$(DISPLAY=$XDISPLAY xwininfo -root | awk '/Window id/{print $4}')
  DISPLAY=$XDISPLAY xdotool windowfocus "$root" 2>>"$LOG"
  wait_for 20 ci_diag_has '^[^ ]+ background cause=focus-lost' ||
    { fail_with "focus moved to the root window but no \"background cause=focus-lost\" entry was logged"; return 1; }
  wait_for 10 ci_diag_has ' check-timer state=cancelled acct=1 reason=background' ||
    { fail_with "the check timer was not cancelled on leaving the foreground: $(ci_diag_tail)"; return 1; }
  ci_deliver Returned || return 1
  ci_mark
  ci_quiet $((interval * 2)) "in the background" || return 1
  ci_mark
  xd takefocus >/dev/null || { fail_with "xdrive could not give the app the focus back"; return 1; }
  wait_for 20 ci_diag_has '^[^ ]+ foreground cause=focus-gained' ||
    { fail_with "focus came back but no \"foreground cause=focus-gained\" entry was logged"; return 1; }
  ci_fetched_within 8 "the return to the foreground"
}

# ---- screen-off: a dark screen is the background, even with the window focused ----------------------------------------
# The screen is faked by a file (MAIL_TEST_SCREEN, ScreenState.kt), which the app reads every 5 s while its window is
# shown. First a launch with the screen off: the window gets the focus, yet the app is in the background from the start,
# arms no timer and logs in nowhere over six 5 s intervals; lighting the screen brings the foreground (screen-on) and a
# check. Then the screen goes off under the focused, running app: background (screen-off), the timer cancelled and six
# quiet intervals again; lit again, a check brings the next message in.
s_screen_off() {
  local interval=5 rc=0
  [ "$TARGET" = xvfb ] || { echo "skipped: the fake screen is given on Xvfb only" >&2; return 0; }
  ci_account_interval || return 1
  echo off >"$XROOT/screen"
  export MAIL_TEST_SCREEN=$XROOT/screen
  ci_mark
  relaunch_with_interval $interval || { fail_with "app did not come back with a short check interval"; rc=1; }
  [ $rc = 0 ] && { ci_screen_off $interval || rc=1; }
  echo on >"$XROOT/screen"
  ci_relaunch_default || return 1
  return $rc
}
ci_screen_off() {
  local interval=$1
  # the list opens and syncs once at launch whatever the screen; that sync is not a check and must be over before the
  # delivery, or it would bring the message in by itself
  ci_idle_inbox || return 1
  wait_for 20 ci_diag_has ' screen source=test-file on=false' ||
    { fail_with "the app did not log the fake screen as off at launch: $(ci_diag_tail)"; return 1; }
  ci_diag_has '^[^ ]+ background cause=screen-off' ||
    { fail_with "launched with the screen off but no \"background cause=screen-off\" entry was logged: $(ci_diag_tail)"; return 1; }
  ci_deliver Dark || return 1
  ci_quiet $((interval * 6)) "with the screen off since launch" || return 1
  ! ci_diag_has ' foreground cause=' || { fail_with "the app came to the foreground behind the dark screen: $(ci_diag_tail)"; return 1; }
  ! ci_diag_has ' check-timer state=armed' || { fail_with "a check timer was armed behind the dark screen: $(ci_diag_tail)"; return 1; }
  ci_mark
  echo on >"$XROOT/screen"
  wait_for 15 ci_diag_has '^[^ ]+ foreground cause=screen-on' ||
    { fail_with "the screen was lit but no \"foreground cause=screen-on\" entry was logged: $(ci_diag_tail)"; return 1; }
  ci_fetched_within 10 "the screen coming on" || return 1
  # now the screen goes off under the running, focused app
  wait_label 60 "$LIST_SORT" Button || return 1
  ci_mark
  echo off >"$XROOT/screen"
  wait_for 15 ci_diag_has '^[^ ]+ background cause=screen-off' ||
    { fail_with "the screen went off but no \"background cause=screen-off\" entry was logged: $(ci_diag_tail)"; return 1; }
  wait_for 10 ci_diag_has ' check-timer state=cancelled acct=1 reason=background' ||
    { fail_with "the check timer was not cancelled when the screen went off: $(ci_diag_tail)"; return 1; }
  ci_deliver Dimmed || return 1
  ci_mark
  ci_quiet $((interval * 6)) "with the screen off" || return 1
  echo on >"$XROOT/screen"
  wait_for 15 ci_diag_has '^[^ ]+ foreground cause=screen-on' ||
    { fail_with "the screen was lit again but no \"foreground cause=screen-on\" entry was logged: $(ci_diag_tail)"; return 1; }
  ci_fetched_within 10 "the screen coming on again"
}
