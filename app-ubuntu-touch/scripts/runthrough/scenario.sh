# The run-through scenario. Sourced by run.sh after the app is up. Coordinates are dp in a 392x851 window (the
# Fairphone 4 at density 2.75); a negative number is measured back from the bottom or right edge.
# shellcheck shell=bash

ACCOUNT=test@greenmail.test
PW=rt-password-1

loc_is() { [ "$(loc_count "$1")" = "$2" ]; }
db_is() { pull_db && [ "$(db_q "$1")" = "$2" ]; }
mdb_is() { pull_db && [ "$(mdb_q "$1")" = "$2" ]; }
smtp_is() { [ "$(st_smtp)" = "$1" ]; }

go_inbox_from_mailbox() { open_drawer && tap_change 60 117; }  # drawer -> Inbox, each tap checked against the picture
# Compose/Send ends on the "Drafts and outbox" page. Wait for it to stop moving, then Mailboxes -> INBOX. The hub does not
# accept input for a moment after it appears (see s_open_inbox), so the INBOX tap is repeated until the picture, once settled,
# differs from the hub's. A bare "the picture changed" is not enough: the hub itself re-renders as it loads.
go_inbox_from_compose() {
  local hubh try
  settle_fast
  tap_change 48 24 8 || return 1
  for try in 1 2 3; do
    settle_fast
    hubh=$(xd1 hash)
    xd "click 196 268" "sleep 3000" || return 1
    settle_fast
    [ "$(xd1 hash)" != "$hubh" ] && wait_for 20 on_message_list && return 0  # a page other than the hub is not enough: Drafts is a different page too
  done
  return 1
}

# advance: press Next, wait for the screen to change, then until it stops changing (the wizard checks the server in between).
settle_screen() {
  local h1 h2 i
  h1=$(xd1 hash)
  for i in $(seq 1 40); do sleep 1; h2=$(xd1 hash); [ "$h2" = "$h1" ] && break; h1=$h2; done
  sleep 0.7
}
advance() {
  local h0 h1 h2 i
  h0=$(xd1 hash)
  xd "click 319 -40" || return 1
  for i in $(seq 1 30); do sleep 0.5; h1=$(xd1 hash); [ "$h1" != "$h0" ] && break; done
  for i in $(seq 1 40); do sleep 1; h2=$(xd1 hash); [ "$h2" = "$h1" ] && break; h1=$h2; done
  sleep 0.7
}

# ---- 1. account setup, manual settings, every field typed ------------------------------------------------------------
s_account_setup() {
  xd "click 196 729" "sleep 2500" || return 1
  fld 196 449 "$ACCOUNT"
  advance || return 1          # auto-configuration lookup; ends on "Configuration not found"
  xd "click 196 405" "sleep 800" || return 1  # Configure manually
  settle_screen
  # incoming: server, port, user, password (security and auth dropdowns keep their defaults: SSL/TLS, password)
  fld 196 188 127.0.0.1; fld 196 332 "$IMAPS_PORT"; fld 196 476 test; fld 170 549 "$PW"
  advance || return 1
  # outgoing
  fld 196 116 127.0.0.1; fld 196 260 "$SMTPS_PORT"; fld 196 404 test; fld 170 476 "$PW"
  advance || return 1
  # special folders: the test server has no SPECIAL-USE flags, so pick Trash and Archive by hand (Delete needs a Trash)
  xd "click 196 554" "sleep 900" "click 80 486" "sleep 700" "click 196 234" "sleep 900" "click 80 438" "sleep 700" \
     "sleep 500" || return 1
  advance || return 1
  # display options
  fld 196 211 "RT Account"; fld 196 284 "Test User"; fld 196 357 "Sig-RT"
  advance || return 1
  advance || return 1
  sleep 4
  wait_for 30 mdb_is "select count(*) from accounts where display_name='RT Account' and address='$ACCOUNT'" 1 || { fail_with "account row missing"; return 1; }
  mdb_is "select name||'|'||signature from account_identities" "Test User|Sig-RT" || { fail_with "identity name/signature not stored"; return 1; }
  sleep 3; HUB_HASH=$(xd1 hash)
  mdb_is "select count(*) from servers where host='127.0.0.1'" "$(mdb_q 'select count(*) from servers')" || { fail_with "server host not stored"; return 1; }
}

# ---- 2. open the inbox ---------------------------------------------------------------------------------------------
# on_message_list: true when the page shows message rows around y=701 (the INBOX list does; an empty folder such as Drafts is blank there)
on_message_list() {
  local bg x y
  bg=$(xd1 pixel 385 701)
  for y in 690 696 701 706 712; do for x in 20 30 40 50 60 70 80 90 100 120; do [ "$(xd1 pixel $x $y)" != "$bg" ] && return 0; done; done
  return 1
}

# hub_ready: the folder list shows its INBOX row (it is replaced by "Working... / Cancel operation" while the app is busy, and taps are lost then)
hub_ready() {
  local bg x y
  bg=$(xd1 pixel 385 251)
  for y in 264 268 272; do for x in 175 180 185 190 195 200 205 210; do [ "$(xd1 pixel $x $y)" != "$bg" ] && return 0; done; done
  return 1
}

s_open_inbox() {  # optional argument: the message count the server holds (8 on a fresh server; later steps have added more)
  local want=${1:-8}
  # the first click can land before the hub accepts input, or while its folder list is still re-ordering: a screen identical to the
  # hub means the click was lost, a page without message rows means another folder opened. Go Back to the hub and click again.
  local try
  for try in 1 2 3; do
    wait_for 120 hub_ready || { fail_with "the hub never showed its INBOX row (app busy: Working...)"; return 1; }
    settle_fast; HUB_HASH=$(xd1 hash)
    xd "click 196 268" "sleep 4500" || return 1
    settle_fast
    if [ "$(xd1 hash)" != "$HUB_HASH" ]; then
      wait_for 90 loc_is INBOX "$want" || { fail_with "inbox did not sync to $want messages locally (have $(loc_count INBOX), server $(st_count INBOX))"; return 1; }
      # every picker lists the store's folder rows one for one, so a server folder stored twice shows twice
      db_is "select count(*) from (select server_id from folders where server_id is not null group by server_id having count(*) > 1)" 0 ||
        { fail_with "a server folder is stored more than once: $(db_q "select group_concat(server_id) from (select server_id from folders where server_id is not null group by server_id having count(*) > 1)")"; return 1; }
      sleep 2; settle_fast
      wait_for 25 on_message_list && return 0  # the list can take a while to draw on a loaded machine
      tap_change 28 152 8 || return 1  # Back: the Mailboxes page, then the account, which is the hub
      tap_change 196 156 8 || return 1
      settle_fast
    fi
  done
  fail_with "could not open the INBOX message list from the hub in 3 tries"; return 1
}

# ---- 3. read a message ---------------------------------------------------------------------------------------------
s_read_message() {
  xd "click 150 701" "sleep 2500" "click 220 544" "sleep 1500" || return 1
  wait_for 15 db_is "select read from messages where subject='Run-through message 7'" 1 || { fail_with "message 7 not marked read locally"; return 1; }
  xd "click 60 318" "sleep 3500" || return 1  # "Sync queued changes"
  go_inbox_from_mailbox
}

# ---- 4. reply and send (checks SMTP at the server) ---------------------------------------------------------------------
s_reply_send() {
  local n0
  n0=$(st_smtp)
  xd "click 150 617" "sleep 2500" "click 372 544" "sleep 1200" "click 50 -127" "sleep 2500" \
     "click 196 540" "key ctrl+Home" "type RT reply body 123" "sleep 1200" "scroll 30" "sleep 800" "click 45 -40" "sleep 3000" || return 1
  wait_for 40 st_smtp_has "Re: Run-through message 8" "RT reply body 123" || { fail_with "server never received the reply with the typed body"; return 1; }
  [ "$(st_smtp)" = "$((n0 + 1))" ] || { fail_with "smtpReceived went $n0 -> $(st_smtp), expected +1"; return 1; }
}

# ---- 5. compose a new message and send -------------------------------------------------------------------------------
s_compose_send() {
  local n0
  n0=$(st_smtp)
  xd "click 77 212" "sleep 1800" "click 196 225" "type bob@greenmail.test" "click 196 355" "type New subject RT" \
     "click 196 484" "type New body RT" "sleep 2500" "click 45 734" "sleep 3000" || return 1
  if ! wait_for 20 st_smtp_has "New subject RT" "New body RT"; then
    xd "click 45 708" "sleep 3000"  # layout without the "Draft saved" line
    wait_for 20 st_smtp_has "New subject RT" "New body RT" || { fail_with "server never received the new message"; return 1; }
  fi
  [ "$(st_smtp)" = "$((n0 + 1))" ] || { fail_with "smtpReceived went $n0 -> $(st_smtp), expected +1"; return 1; }
  go_inbox_from_compose
}

# ---- 6. move to Archive (server counts) -----------------------------------------------------------------------------------
# The reader's tool row (Formatted view, View source, Save message, Move message, Copy message ...) scrolls sideways and on
# the PC a mouse cannot scroll it, so "Move message" is off screen. Since the app can save a message here (0.1.92) "Save message"
# sits where Move used to be, and a tap on it leaves a pending transfer that shifts every later screen. So: focus the row with
# the keyboard (Tab moves focus, which scrolls the focused button into view), check by pixel that the highlight is on the
# Move pill and not on Save or Copy, and only then click it. Window layout at 392x851, light theme, plain-text message.
reader_tool_move() {
  local bg n found=0
  settle_fast
  xd "click 200 700" "sleep 500" || return 1
  bg=$(xd1 pixel 200 720)
  # Tab one press at a time until the highlight sits on the Move pill, which starts at x=247 (Save's, one Tab earlier,
  # reaches 209; Copy's, one later, starts at 251). Never click before that has been seen.
  for n in $(seq 1 16); do
    xd "key Tab" "sleep 400" || return 1
    if [ "$(xd1 pixel 244 264)" = "$bg" ] && [ "$(xd1 pixel 249 264)" != "$bg" ] && [ "$(xd1 pixel 300 254)" != "$bg" ]; then found=1; break; fi
  done
  if [ $found = 0 ]; then
    fail_with "keyboard focus never reached Move message in 16 Tabs (pixels 244:$(xd1 pixel 244 264) 249:$(xd1 pixel 249 264) 300:$(xd1 pixel 300 254) bg $bg); not tapping, a tap on Save leaves a pending transfer"
    return 1
  fi
  tap_change 311 264 || { fail_with "Move message did not respond"; return 1; }
  # the Move panel has the outlined "Find folder" field at y 185; the Save panel does not
  local p ok=1
  for p in "196 185" "196 186" "16 212" "17 212"; do [ "$(xd1 pixel $p)" != "$bg" ] && ok=0; done
  [ $ok = 0 ] || { fail_with "the Move panel did not open"; return 1; }
}

s_move_archive() {
  local i0 a0
  i0=$(st_count INBOX)
  a0=$(st_count Archive)
  tap_change 150 785 || { fail_with "message 6 did not open"; return 1; }
  reader_tool_move || return 1
  xd "click 55 270" "sleep 700" "click 47 474" "sleep 4000" || return 1
  wait_for 30 st_has Archive "Run-through message 6" || { fail_with "message 6 not in Archive on the server"; return 1; }
  [ "$(st_count INBOX)" = "$((i0 - 1))" ] && [ "$(st_count Archive)" = "$((a0 + 1))" ] || { fail_with "server counts INBOX $(st_count INBOX) Archive $(st_count Archive)"; return 1; }
  settle_fast
  # a changed picture is not proof the link worked (the page re-renders while the move finishes): repeat until the message list is back
  local bt
  for bt in 1 2 3 4; do
    xd "click 60 24" "sleep 3000" || return 1
    settle_fast
    wait_for 8 on_message_list && return 0
  done
  fail_with "could not leave the Message operations page (Back to mailbox) in 4 taps"; return 1
}

# reader_busy_over: true when the "Working..." line (y 245-258, left aligned) is not on screen. Advisory only: other pages can have text there.
# Tapping the header while the app is busy is not reliably accepted, so wait for it before leaving the reader.
reader_busy_over() {
  local bg x
  bg=$(xd1 pixel 385 251)
  for x in $(seq 18 2 90); do [ "$(xd1 pixel $x 249)" != "$bg" ] || [ "$(xd1 pixel $x 253)" != "$bg" ] && return 1; done
  return 0
}

# ---- 7. delete (Trash on the server) -----------------------------------------------------------------------------------------
s_delete() {
  local i0 t0
  i0=$(st_count INBOX)
  t0=$(st_count Trash)
  xd "click 150 785" "sleep 2500" "click 135 544" "sleep 4000" || return 1
  wait_for 30 st_has Trash "Run-through message 5" || { fail_with "message 5 not in Trash on the server"; return 1; }
  [ "$(st_count INBOX)" = "$((i0 - 1))" ] && [ "$(st_count Trash)" = "$((t0 + 1))" ] || { fail_with "server counts INBOX $(st_count INBOX) Trash $(st_count Trash)"; return 1; }
  wait_for 40 reader_busy_over; settle_fast  # the app shows Working... while it finishes the delete
  go_inbox_from_mailbox
}

# ---- 8. search (weak oracle: the picture must change with a query and change again when cleared) ---------------------------
s_search() {
  local h0 h1 h2
  require_list || return 1
  h0=$(xd1 hash)
  # the first tap must change the picture (focus ring); if not, this is not the message list (drawer still open?)
  tap_change 196 403 3 || { fail_with "search field did not respond: not on the message list (drawer still open?)"; return 1; }
  xd "key ctrl+a" "type message 4" "click 52 455" "sleep 1800" || return 1
  h1=$(xd1 hash)
  xd "click 143 453" "sleep 1500" || return 1
  h2=$(xd1 hash)
  [ "$h0" != "$h1" ] || { fail_with "typing a query and searching did not change the screen"; return 1; }
  [ "$h1" != "$h2" ] || { fail_with "clearing the search did not change the screen"; return 1; }
  [ -n "$h2" ]
}

# ---- 9. settings text field --------------------------------------------------------------------------------------------------
s_settings_text() {
  require_list || return 1
  open_drawer && tap_change 60 -35 || { fail_with "could not open Settings from the drawer"; return 1; }
  xd "scroll 30" "sleep 1000" || return 1
  tap_change 60 -116 || { fail_with "account entry in Settings did not respond"; return 1; }
  tap_change 110 87 || { fail_with "profile page did not open"; return 1; }
  tap_change 80 459 3 || { fail_with "account name field did not take focus"; return 1; }
  wait_for 20 dialog_field_focused || { fail_with "the account name dialog opened but its field never took focus"; return 1; }
  xd "key ctrl+a" "type RT Renamed" "key Tab Tab Return" "sleep 1500" || return 1
  wait_for 15 mdb_is "select display_name from accounts" "RT Renamed" || { fail_with "account name edit not stored"; return 1; }
}

# ---- 10. restart: state persists ---------------------------------------------------------------------------------------------
s_restart() {
  stop_app TERM
  launch_app || { fail_with "app did not come back"; return 1; }
  sleep 4
  mdb_is "select display_name from accounts" "RT Renamed" || { fail_with "account lost or renamed back after restart"; return 1; }
  mdb_is "select count(*) from accounts" 1 || { fail_with "account count changed"; return 1; }
  srv_cmd "deliver 1 Post-restart"
  wait_for 10 st_has INBOX "Post-restart 9" || { fail_with "server did not take the extra message"; return 1; }
  # the app reopens on the hub or the list; INBOX opens the list (harmless on the list), then Sync folder
  xd "click 196 268" "sleep 4500" "click 67 208" "sleep 5000" || return 1
  wait_for 40 loc_has INBOX "Post-restart 9" || { fail_with "message delivered while stopped did not arrive after restart"; return 1; }
  loc_is INBOX "$(st_count INBOX)" || { fail_with "local INBOX $(loc_count INBOX) != server $(st_count INBOX)"; return 1; }
}

# ---- 11. kill the app part way through a sync, relaunch, converge ----------------------------------------------------------------
s_kill_during_sync() {
  local want
  srv_cmd "deliver 80 Bulk"
  wait_for 20 eq "st_count INBOX" "$(( $(st_count INBOX) + 80 ))" || true
  want=$(st_count INBOX)
  # "Sync folder" on the inbox, then pull the plug after RT_KILL_DELAY_MS
  xd "click 67 208" "sleep 100" || true
  sleep "$(awk "BEGIN{print ${RT_KILL_DELAY_MS:-700}/1000}")"
  stop_app KILL
  pull_db
  local partial
  partial=$(loc_count INBOX)
  log "after kill: local INBOX $partial of server $want"
  launch_app || { fail_with "app did not come back after kill"; return 1; }
  sleep 3
  xd "click 196 268" "sleep 4500" "click 67 208" "sleep 5000" || return 1
  wait_for 60 loc_is INBOX "$want" || { fail_with "local INBOX $(loc_count INBOX) never converged to server $want after kill at $partial"; return 1; }
  pull_db
  [ "$(db_q "select count(*) - count(distinct uid) from messages m join folders f on f.id=m.folder_id where f.name='INBOX' and m.deleted=0")" = 0 ] \
    || { fail_with "duplicate messages after the interrupted sync"; return 1; }
  if [ "$partial" -ge "$want" ]; then echo "note: the sync had already finished when killed (raise RT_KILL_DELAY_MS granularity)" >&2; fi
  echo "killed with $partial/$want messages local" >&2
}

# ---- 12. remove the test account through the app --------------------------------------------------------------------------------
s_remove_account() {
  # Where the previous step left the app varies: on a message list the header bar is grey and Settings is in the drawer; on a hub
  # page (e.g. "Drafts and outbox") the header is the page colour and carries Mailboxes / Write / Settings links.
  settle_fast
  if [ "$(xd1 pixel 200 24)" = "$(xd1 pixel 200 720)" ]; then
    # the link can be tapped while the app is still busy after a restart and be lost; Settings has the grey header bar, this page does not
    local st
    for st in 1 2 3 4; do
      xd "click 200 24" "sleep 3000" || return 1
      settle_fast
      [ "$(xd1 pixel 200 24)" != "$(xd1 pixel 200 720)" ] && break
    done
    [ "$(xd1 pixel 200 24)" != "$(xd1 pixel 200 720)" ] || { fail_with "Settings link on the hub page did not open Settings in 4 taps"; return 1; }
    xd "scroll 30" "sleep 1000" "click 60 -116" "sleep 1200" || return 1
  else
    xd "click 28 32" "sleep 1800" "click 60 -35" "sleep 2200" "scroll 30" "sleep 1000" "click 60 -116" "sleep 1200" || return 1
  fi
  xd "click 66 225" "sleep 1200" "click 364 32" "sleep 800" "click 300 88" "sleep 1200" "click 303 481" "sleep 3000" || return 1
  wait_for 20 mdb_is "select count(*) from accounts" 0 || { fail_with "account still present after Remove account"; return 1; }
  echo "signon identities left: $(mdb_q 'select count(*) from signon_identity_index')" >&2
  # Remove account leaves Settings open; go back to the Mailboxes page, which now offers "Set up account" (maliit-typing starts there)
  tap_change 28 32 || { fail_with "could not leave Settings after removing the account"; return 1; }
  AFTER_REMOVE=1
}

. "$HERE/maliit-typing.sh"  # s_maliit_typing (on-screen keyboard path, fake Maliit)

run_scenario() {
  step account-setup s_account_setup
  step open-inbox s_open_inbox
  step read-message s_read_message
  step reply-send s_reply_send
  step compose-send s_compose_send
  step move-archive s_move_archive
  step delete s_delete
  step search s_search
  step settings-text s_settings_text
  step restart-persists s_restart
  step kill-during-sync s_kill_during_sync
  step remove-account s_remove_account
  step maliit-typing s_maliit_typing
}
