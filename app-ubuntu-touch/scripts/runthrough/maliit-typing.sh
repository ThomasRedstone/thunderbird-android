# The maliit-typing step. Sourced by scenario.sh. Needs the fake Maliit server (xvfb target; see maliit/main.go).
# shellcheck shell=bash
#
# Every other step types with X key events, which reach a text field by the hardware-keyboard path. On the phone
# the on-screen keyboard (Maliit) is the only way in, and it reaches the app by a different path: the app asks
# Maliit to show and hide the keyboard (D-Bus showInputMethod/hideInputMethod), and Maliit sends back preedit
# updates, commit strings and key events. Two faults lived only in that path: the To field never asked for the
# keyboard, and each preedit update repeated the letters before it. This step drives that path against the fake.
#
# For each text field the run-through reaches it checks
#   (a) the app asked for the keyboard when the field was focused (hiddenText for password fields) and released it
#       when focus left, from the fake server's call log; and
#   (b) the text is there exactly once after: preedit chunks then a commit, a whole-word commit (what a swipe sends),
#       backspace, and Enter. The field's text is read from the app's keyboard probe (MAIL_TEST_KEYBOARD_PROBE),
#       and the fields that end up in the database or in the sent message are checked there too.
# The first field typed into is replaced with ctrl+a (an X key event, only a selection): Maliit commits replace the
# selection, as on the phone.

MT_NEUTRAL_WIZARD="196 700"
MT_NEUTRAL_COMPOSE="200 80"
# the list's search bar has no empty spot (the rows below open messages): its close arrow, which takes the field away
MT_NEUTRAL_LIST="28 32"
MT_STATE=   # after Enter: released, or chained (focus moved on to another text field)
MT_MARK=0

mk_ok() { mk "$@" || { fail_with "${MT_FIELD:-maliit}: the fake Maliit server refused '$*' (is the app connected?)"; return 1; }; }
# the Nth column of the app's calls log for an event name
mt_calls() { awk -v e="$1" '$3==e' "$MALIIT_CALLS" | wc -l; }
mt_last_vis() { awk '$3=="showInputMethod"||$3=="hideInputMethod"{v=$3} END{print v}' "$MALIIT_CALLS"; }
mt_last_hidden() { awk '$3=="updateWidgetInformation"{for(i=4;i<=NF;i++) if($i ~ /^hiddenText=/) v=$i} END{print v}' "$MALIIT_CALLS"; }
# the probe: last text / composing region the app reports for the focused field
mt_text() { awk -F'\t' '$3!="end"{t=$4} END{print t}' "$MALIIT_PROBE" 2>/dev/null; }
mt_comp() { awk -F'\t' '$3!="end"{c=$6} END{print c}' "$MALIIT_PROBE" 2>/dev/null; }
mt_sessions() { awk -F'\t' '$3=="start"' "$MALIIT_PROBE" 2>/dev/null | wc -l; }
mt_is() { [ "$(mt_text)" = "$1" ] && [ "$(mt_comp)" = "$2" ]; }
mt_folders_known() { pull_db && [ "$(db_q "select count(*) from folders where name='INBOX'")" -ge 1 ]; }
# the folder list arrives in pieces and the hub's rows move as it does: wait until the count has stopped growing
mt_folders_stable() {
  local a b
  mt_folders_known || return 1
  a=$(db_q "select count(*) from folders"); sleep 8; pull_db; b=$(db_q "select count(*) from folders")
  [ "$a" = "$b" ]
}
mt_gt_sessions() { [ "$(mt_sessions)" -gt "$1" ]; }
mt_gt() { [ "$(mt_calls "$1")" -gt "$2" ]; }

mt_expect() { # STAGE TEXT COMPOSING
  wait_for 6 mt_is "$2" "$3" && return 0
  fail_with "$MT_FIELD: after $1 the field holds '$(mt_text)' (composing $(mt_comp)), expected '$2' (composing $3)"
  return 1
}

# mt_focus NAME X Y [password]: tap the field; the app must ask for the keyboard
mt_focus() {
  local s0 p0 up
  MT_FIELD=$1
  up=$(mt_last_vis)
  [ "$up" = showInputMethod ] || settle_screen  # nothing focused, so no blinking cursor: let a loaded machine finish drawing before the tap
  s0=$(mt_calls showInputMethod)
  p0=$(mt_sessions)
  xd "click $2 $3" "sleep 500" || return 1
  if [ "${MT_WAIT_DIALOG:-}" = 1 ]; then wait_for 20 dialog_field_focused || { fail_with "$1: the dialog opened but its field never took focus (keys sent now would be lost)"; return 1; }; fi
  select_all || return 1
  if [ "$MT_STATE" = chained ]; then
    # the previous field's Enter moved focus on to this one with the keyboard still up: no new request is due, but a new
    # input session must have started since that Enter, and the keyboard must be up
    [ "$(mt_sessions)" -gt "$MT_MARK" ] && wait_for 6 eq mt_last_vis showInputMethod \
      || { fail_with "$1: focus moved on with Enter but the field has no input session or the keyboard is down (last request: $(mt_last_vis))"; return 1; }
  elif [ "$up" = showInputMethod ]; then
    # tapping from one text field straight into another: the keyboard is already up and stays up, so Maliit is not
    # asked again; the app must still have started a new input session for the tapped field
    wait_for 6 mt_gt_sessions "$p0" || { fail_with "$1: tapping from another text field did not start an input session for this one"; return 1; }
    [ "$(mt_last_vis)" = showInputMethod ] || { fail_with "$1: the keyboard went away when focus moved to this field ($(mt_last_vis))"; return 1; }
  else
    wait_for 6 mt_gt showInputMethod "$s0" || { fail_with "$1: tapping the field did not make the app ask Maliit to show the keyboard (showInputMethod $s0 -> $(mt_calls showInputMethod))"; return 1; }
    [ "$(mt_sessions)" -gt "$p0" ] || { fail_with "$1: no text input session started when the field was focused"; return 1; }
  fi
  MT_STATE=
  if [ "${4:-}" = password ] || [ "${4:-}" = number ]; then  # the app sends hiddenText for password and number (NumberPassword) fields
    [ "$(mt_last_hidden)" = hiddenText=true ] || { fail_with "$1: a $4 field did not tell Maliit hiddenText=true ($(mt_last_hidden))"; return 1; }
  else
    [ "$(mt_last_hidden)" = hiddenText=false ] || { fail_with "$1: a plain field told Maliit $(mt_last_hidden)"; return 1; }
  fi
}

# mt_chunks WORD: cumulative preedit steps ending in the whole word (1 letter, about half, all)
mt_chunks() {
  local w=$1 n=${#1} h
  h=$(( (n + 1) / 2 ))
  echo "${w:0:1}"
  [ "$h" -gt 1 ] && [ "$h" -lt "$n" ] && echo "${w:0:h}"
  [ "$n" -gt 1 ] && echo "$w"
  return 0
}

# mt_type WORD KIND: KIND is line (single-line), multi (multi-line body) or chip (recipient: Enter turns the text into a chip)
mt_type() {
  local w=$1 kind=${2:-line} c n=${#1} j=${3:-xy}  # j: the swiped word (one digit for a number field: a port over 65535 is refused)
  while IFS= read -r c; do
    mk_ok preedit "$c" || return 1
    mt_expect "preedit '$c'" "$c" "0-${#c}" || return 1
  done < <(mt_chunks "$w")
  mk_ok commit "$w" || return 1
  mt_expect "committing '$w'" "$w" "-" || return 1
  mk_ok commit "$j" || return 1  # a swiped word arrives as one commit
  mt_expect "a whole-word commit '$j'" "${w}$j" "-" || return 1
  while [ "${#j}" -gt 0 ]; do
    mk_ok backspace || return 1
    j=${j%?}
    mt_expect "a backspace (leaving '${w}$j')" "${w}$j" "-" || return 1
  done
  case $kind in
    dialog)
      # a single-line field in a dialog has no action to run on Enter: nothing may change, and the keyboard stays up
      # until the dialog is accepted
      mk_ok enter || return 1
      sleep 1
      mt_expect "Enter in a dialog field" "$w" "-" || return 1
      [ "$(mt_last_vis)" = showInputMethod ] || { fail_with "$MT_FIELD: Enter in a dialog field changed the keyboard state ($(mt_last_vis))"; return 1; }
      ;;
    multi)
      mk_ok enter || return 1
      mt_expect "Enter in a multi-line field" "$w\\n" "-" || return 1
      mk_ok backspace || return 1
      mt_expect "backspace over the new line" "$w" "-" || return 1
      ;;
    *)
      MT_MARK=$(mt_sessions)
      mk_ok enter || return 1
      mt_enter_settled() { [ "$(mt_last_vis)" = hideInputMethod ] || [ "$(mt_sessions)" -gt "$MT_MARK" ]; }
      wait_for 6 mt_enter_settled; sleep 0.5
      # Enter ends this field's input: the keyboard is released (focus went to something that is not text), or focus
      # moved straight on to another text field (a new input session, keyboard still up)
      if [ "$(mt_last_vis)" = hideInputMethod ]; then MT_STATE=released
      elif [ "$(mt_sessions)" -gt "$MT_MARK" ]; then MT_STATE=chained
      elif [ "$kind" = chip ]; then
        # a recipient field keeps the input after Enter for the next recipient. The probe reports no edit for an IME
        # action, so the chip is checked where it counts: the recipients of the sent message (once each)
        [ "$(mt_last_vis)" = showInputMethod ] || { fail_with "$MT_FIELD: Enter left the keyboard in an unexpected state ($(mt_last_vis))"; return 1; }
        MT_STATE=stay
      else fail_with "$MT_FIELD: Enter neither released the keyboard nor moved focus to another text field"; return 1; fi
      # a single-line field ends its input on Enter; it must not take a new line or repeat the text
      [ "$kind" = chip ] || [ "$MT_STATE" = chained ] || [ "$(mt_text)" = "$w" ] || { fail_with "$MT_FIELD: Enter changed a single-line field to '$(mt_text)', expected '$w'"; return 1; }
      ;;
  esac
  : "$n"
}

# mt_leave NEUTRAL_X NEUTRAL_Y: tap somewhere with no text field; the app must have released the keyboard
mt_leave() {
  [ "$1" = none ] && return 0  # the caller leaves this field itself (Send)
  if [ "$1" = next ]; then xd "click 319 -40" "sleep 1500" || return 1  # a field that keeps focus on Enter (multi-line) is left by going on
  else xd "click $1 $2" "sleep 400" || return 1; fi
  wait_for 6 eq mt_last_vis hideInputMethod || { fail_with "$MT_FIELD: leaving the field did not release the keyboard (last request: $(mt_last_vis))"; return 1; }
}

# mt_field NAME X Y WORD KIND NEUTRAL_X NEUTRAL_Y [password]: focus, type, leave
mt_field() {
  mt_focus "$1" "$2" "$3" "${8:-}" || return 1
  mt_type "$4" "$5" "$([ "${8:-}" = number ] && echo 1 || echo xy)" || return 1
  if [ "$5" = multi ] || [ "$5" = dialog ]; then mt_leave "$6" "${7:-}" || return 1; fi
  echo "ok  $1" >&2
}

mt_advance() { advance; }

s_maliit_typing() {
  local f w s0
  if [ "$TARGET" != xvfb ] || [ -z "${MALIIT_CALLS:-}" ]; then
    echo "skipped: needs the fake Maliit server (xvfb target); on the phone see README 'Maliit typing on the phone'" >&2
    return 0
  fi
  # ---- account setup: every wizard field, then the database must hold what was typed ----
  if [ "${AFTER_REMOVE:-0}" = 1 ]; then  # a full run arrives from remove-account, on the Mailboxes page with no account
    tap_label "Set up account" Button || return 1
  else  # a fresh app opens on the welcome page
    xd "click 196 729" "sleep 2500" || return 1
  fi
  mt_field "wizard email" 196 449 "$ACCOUNT" line $MT_NEUTRAL_WIZARD || return 1
  advance || return 1
  xd "click 196 405" "sleep 800" || return 1
  settle_screen
  mt_field "incoming server" 196 188 127.0.0.1 line $MT_NEUTRAL_WIZARD || return 1
  mt_field "incoming port" 196 332 "$IMAPS_PORT" line $MT_NEUTRAL_WIZARD number || return 1
  mt_field "incoming user" 196 476 test line $MT_NEUTRAL_WIZARD || return 1
  mt_field "incoming password" 170 549 "$PW" line $MT_NEUTRAL_WIZARD password || return 1
  advance || return 1
  mt_field "outgoing server" 196 116 127.0.0.1 line $MT_NEUTRAL_WIZARD || return 1
  mt_field "outgoing port" 196 260 "$SMTPS_PORT" line $MT_NEUTRAL_WIZARD number || return 1
  mt_field "outgoing user" 196 404 test line $MT_NEUTRAL_WIZARD || return 1
  mt_field "outgoing password" 170 476 "$PW" line $MT_NEUTRAL_WIZARD password || return 1
  advance || return 1
  xd "click 196 554" "sleep 900" "click 80 486" "sleep 700" "click 196 234" "sleep 900" "click 80 438" "sleep 700" "sleep 500" || return 1
  advance || return 1
  mt_field "display account name" 196 211 "RT Account" line $MT_NEUTRAL_WIZARD || return 1
  mt_field "display your name" 196 284 "Test User" line $MT_NEUTRAL_WIZARD || return 1
  mt_field "display signature" 196 357 "Sig-RT" multi next || return 1
  settle_screen
  advance || return 1
  sleep 4
  wait_for 30 mdb_is "select count(*) from accounts where display_name='RT Account' and address='$ACCOUNT'" 1 || { fail_with "typed account name/address not stored exactly"; return 1; }
  mdb_is "select name||'|'||signature from account_identities" "Test User|Sig-RT" || { fail_with "typed identity name/signature not stored exactly"; return 1; }
  mdb_is "select group_concat(kind||':'||host||':'||port||':'||username, ',') from (select * from servers order by kind)" \
    "imap:127.0.0.1:$IMAPS_PORT:test,smtp:127.0.0.1:$SMTPS_PORT:test" || { fail_with "typed server settings not stored exactly: $(mdb_q "select kind||':'||host||':'||port||':'||username from servers")"; return 1; }
  # the hub says "Working..." while it discovers folders (long on a loaded machine); the inbox click must wait for the folder list
  wait_for 180 mt_folders_stable || { fail_with "the account never got its folder list"; return 1; }
  settle_screen; sleep 2
  # ---- inbox: the search field ----
  s_open_inbox "$(st_count INBOX)" || return 1  # a full run reaches this step after the bulk delivery of kill-during-sync
  settle_screen; sleep 2
  # the app bar's search icon opens the search bar with its field focused and the keyboard up, as Android's search view
  # does: opening it must ask Maliit for the keyboard and start an input session, so the field is typed into as one that
  # focus moved to (chained), tapped where the semantics dump puts it
  s0=$(mt_calls showInputMethod); MT_MARK=$(mt_sessions)
  tap_label Search Button || return 1
  wait_label 10 Search TextField || { fail_with "no Search field in the INBOX list's search bar: $SEM_WHY"; return 1; }
  wait_for 6 mt_gt showInputMethod "$s0" || { fail_with "opening the search bar did not ask Maliit to show the keyboard"; return 1; }
  MT_STATE=chained
  mt_field "inbox search" "$SEM_X" "$SEM_Y" "message 4" line $MT_NEUTRAL_LIST || return 1
  # leave the search (the bar's close arrow, or the results page's if the typing submitted it) so the compose button shows
  if sem_find "Close search" Button; then tap_label "Close search" Button || return 1; fi
  if sem_find "Clear search" Button; then tap_label "Clear search" Button || return 1; fi
  wait_label 20 "Write message" Button || return 1
  # ---- compose ----
  tap_label "Write message" Button || return 1
  # with no account picked yet the compose hub first lists the accounts to write from
  if ! sem_wait 8 "New message" Button; then
    if sem_find "RT Account" Button; then tap_label "RT Account" Button || return 1; fi
    wait_label 30 "New message" Button || return 1
  fi
  tap_label "New message" Button || return 1
  wait_label 20 Send Button || { fail_with "the compose page did not open: $SEM_WHY"; return 1; }
  settle_screen; sleep 1
  mt_field "compose To" 196 225 "bob@greenmail.test" chip $MT_NEUTRAL_COMPOSE || return 1
  xd "click 68 368" "sleep 1500" || return 1
  mt_field "compose Cc" 196 381 "carol@greenmail.test" chip $MT_NEUTRAL_COMPOSE || return 1
  mt_field "compose Bcc" 196 509 "dave@greenmail.test" chip $MT_NEUTRAL_COMPOSE || return 1
  mt_field "compose Subject" 196 637 "Maliit subject" line $MT_NEUTRAL_COMPOSE || return 1
  mt_field "compose body" 196 766 "Maliit body" multi none || return 1
  # ---- send: what the server received must hold each typed value exactly once ----
  # Send is the last row, below the fold with three recipients: scroll to the end (one scroll fell 29 px short once the body
  # held text, and two fell short once more), keep scrolling while the semantics dump says Send is not yet in view, then tap
  # Send by its label
  xd "scroll 30" "sleep 1200" "scroll 30" "sleep 1500" || return 1
  local more
  for more in 1 2 3 4; do sem_find Send Button && break; xd "scroll 30" "sleep 1200" || return 1; done
  tap_label Send Button || return 1
  sleep 3
  wait_for 30 st_smtp_has "Maliit subject" "Maliit body" || { fail_with "the server never received the message typed through the keyboard (Subject 'Maliit subject', body 'Maliit body')"; return 1; }
  sleep 4; cp "$(STATE)" "$RUN/maliit-state.txt"
  # To and Cc are headers; Bcc is only in the delivery, so check what each mailbox received, once each
  grep -F "  smtp | Maliit subject | " "$(STATE)" | grep -qF " | to [bob@greenmail.test, carol@greenmail.test]" \
    || { fail_with "To/Cc headers not exactly bob and carol: $(grep -F 'smtp | Maliit subject' "$(STATE)")"; return 1; }
  wait_for 20 eq mt_delivered_all 1 || { fail_with "each of bob, carol and dave must hold the message once: $(grep -F 'delivered |' "$(STATE)")"; return 1; }
  # the server keeps one copy per envelope recipient (To, Cc, Bcc = 3); each holds the typed body exactly once
  [ "$(grep -F "  smtp | Maliit subject | " "$(STATE)" | awk '{n=gsub(/Maliit body/,"&"); if (n!=1) bad=1; c++} END{print (c==3 && !bad) ? "ok" : "bad"}')" = ok ] || { fail_with "the typed body is not in the sent message exactly once: $(grep -F "smtp | Maliit subject" "$(STATE)")"; return 1; }
  # ---- settings: the account name ----
  go_inbox_from_compose
  settle_screen
  open_settings && settings_open_account "RT Account" || return 1
  tap_label "Name, colour and avatar" Button || return 1
  wait_label 15 "Account name*" Button || return 1
  settle_screen
  sleep 3  # the dialog opens with its field already focused: let it finish before the select-all
  MT_WAIT_DIALOG=1 mt_field "settings account name" "$SEM_X" "$SEM_Y" "RT Renamed" dialog 296 507 || return 1  # leaves by tapping Accept
  sleep 1.5
  wait_for 15 mdb_is "select display_name from accounts" "RT Renamed" || { fail_with "settings account name typed through the keyboard not stored exactly: $(mdb_q "select display_name from accounts")"; return 1; }
  return 0
}


# 1 when To, Cc and Bcc each received exactly one copy of the sent message
mt_delivered_all() {
  local a n=1
  for a in bob carol dave; do
    [ "$(grep -cF "  delivered | $a@greenmail.test | Maliit subject" "$(STATE)")" = 1 ] || n=0
  done
  echo $n
}
