# The run-through scenario. Sourced by run.sh after the app is up. Coordinates are dp in a 392x851 window (the xvfb
# window; the Fairphone 4 at density 2.5 is 432x904); a negative number is measured back from the bottom or right edge.
# shellcheck shell=bash

ACCOUNT=test@greenmail.test
PW=rt-password-1
# The account name the wizard is given (the design capture uses the Android reference's "Test Account").
ACCOUNT_NAME=${RT_ACCOUNT_NAME:-RT Account}

loc_is() { [ "$(loc_count "$1")" = "$2" ]; }
db_is() { pull_db && [ "$(db_q "$1")" = "$2" ]; }
mdb_is() { pull_db && [ "$(mdb_q "$1")" = "$2" ]; }
smtp_is() { [ "$(st_smtp)" = "$1" ]; }

# ---- navigation, every page checked by the app's semantics dump -------------------------------------------------------
# "The picture changed" is not proof a navigation worked: a page re-renders as it loads, and a tap the app drops (it does
# while busy) can still repaint. Each helper names the page it expects and waits for that page's own controls.

# LIST_SORT: the list app bar's sort button, as Thunderbird has it (search, sort, overflow). Only a message list (or its
# search results) has it, and it is disabled while the app is busy, so an enabled one means an idle list page.
LIST_SORT="Sort by…"
# on_inbox_list: a message list is showing, not a reader over it (Delete), not under the drawer, with rows drawn.
on_inbox_list() {
  sem_find "$LIST_SORT" Button || return 1
  ! sem_find Delete Button && ! drawer_is_open && on_message_list
}
# go_inbox_from_mailbox: from any mail page: the drawer's Inbox entry (labelled with its unread count, "Inbox 7"), then
# wait for the list. Tried three times: the drawer's entries do nothing while the app is busy (the drawer just closes).
go_inbox_from_mailbox() {
  local try
  for try in 1 2 3; do
    leave_reader || continue
    open_drawer || continue
    tap_label "Inbox*" Tab || continue
    wait_for 20 on_inbox_list && return 0
  done
  fail_with "the drawer's Inbox entry did not bring up the INBOX message list in 3 tries (${SEM_WHY:-no list rows})"; return 1
}
# leave_reader: a message (its reader, its source) or a conversation shows the top bar's up arrow ("Navigate up") in place
# of the drawer's "Open navigation" button, as Thunderbird does; tap it until the drawer's button is back. The arrow is
# disabled while the app is busy, so it is tapped again for about 40 s in all.
leave_reader() {
  local try
  for try in $(seq 1 20); do
    sem_shown "Open navigation" Button && return 0
    if sem_find "Navigate up" Button; then xd "click $SEM_X $SEM_Y" "sleep 800" || return 1; else sleep 1; fi
  done
  fail_with "the up arrow did not lead back to the message list (${SEM_WHY:-no Open navigation button})"; return 1
}
# goto_inbox_list: from whatever page the app shows (after a relaunch it reopens on the account's Inbox; a sent message
# closes the composer back to the mailbox it was written from), reach the INBOX message list. The list's sort button is
# enabled only once the app is idle, so on_inbox_list is waited for, not slept on.
goto_inbox_list() {
  local try
  for try in 1 2 3 4; do
    on_inbox_list && return 0
    wait_for 30 on_inbox_list && return 0
    go_inbox_from_mailbox && return 0
  done
  fail_with "could not reach the INBOX message list in 4 tries (${SEM_WHY:-})"; return 1
}
go_inbox_from_compose() { settle_fast; goto_inbox_list; }
# list_overflow ENTRY: on a list page, the app bar's overflow menu ("More options"), then its entry ENTRY (a menu item
# is a button labelled with its text).
list_overflow() {
  tap_label "More options" Button || return 1
  wait_label 5 "$1" Button || return 1
  tap_label "$1" Button
}
# sync_inbox: on the INBOX list, once the app is idle (the sort button is disabled while an operation runs), the
# overflow's "Sync folder", as Thunderbird keeps folder sync in its list's menu.
sync_inbox() { wait_label 180 "$LIST_SORT" Button && list_overflow "Sync folder"; }
# list_row_find N: the Nth message row on the list page, counted from the top (1 is the newest with the default sort),
# by the semantics dump: a role-less clickable below the app bar's sort button, with a visible box. A row has no label
# (its text is message content, written as <text N chars>), so it is found by its place in the list, wherever status lines
# above the list have pushed it. Clickables inside a row (its avatar, which selects it, as in Thunderbird) are not rows.
# Sets SEM_X SEM_Y (as fractions of the window, like sem_find) and SEM_LINE, or SEM_WHY.
list_row_find() {
  local n=$1 dump st wx wy ww wh out
  SEM_X= SEM_Y= SEM_LINE= SEM_WHY=
  dump=$(sem_dump) || { SEM_WHY="the app did not answer a semantics dump request"; return 1; }
  st=$(xd1 status) || { SEM_WHY="no window"; return 1; }
  wx=$(sed -n 's/.* x=\(-\{0,1\}[0-9]*\) .*/\1/p' <<<"$st"); wy=$(sed -n 's/.* y=\(-\{0,1\}[0-9]*\) .*/\1/p' <<<"$st")
  ww=$(sed -n 's/.* w=\([0-9]*\) .*/\1/p' <<<"$st"); wh=$(sed -n 's/.* h=\([0-9]*\) .*/\1/p' <<<"$st")
  out=$(awk -F'\t' -v n="$n" -v sort="$LIST_SORT" -v wx="$wx" -v wy="$wy" -v ww="$ww" -v wh="$wh" '
    NR == 1 { for (i = 1; i <= NF; i++) if ($i ~ /^screen=/) { split(substr($i, 8), s, ","); sx = s[1]; sy = s[2] } next }
    $1 == 0 && $3 == "Button" && $11 == sort && $7 > $5 { below = $7; next }
    below != "" && $1 == 0 && $3 == "-" && $10 ~ /click/ && $11 ~ /^<text / && $7 > $5 && $5 >= below &&
      !($4 >= pl && $6 <= pr && $5 >= pt && $7 <= pb) { k++; pl = $4; pt = $5; pr = $6; pb = $7
      if (k == n) { printf "OK\t%.6f\t%.6f\t%s\n", (($4 + $6) / 2 + sx - wx) / ww, (($5 + $7) / 2 + sy - wy) / wh, $0; done = 1; exit } }
    END { if (done) exit
      if (below == "") print "WHY\tno " sort " button on screen (not the message list)"
      else print "WHY\tthe list shows " k + 0 " message rows, wanted row " n }' <<<"$dump")
  case $out in
    OK*) IFS=$'\t' read -r _ SEM_X SEM_Y SEM_LINE <<<"$out"; return 0 ;;
    *) SEM_WHY=${out#WHY	}; SEM_WHY=${SEM_WHY:-no answer}; return 1 ;;
  esac
}

# open_list_row N WHAT: from the list page, open its Nth row (list_row_find) and check the tap with tap_change; WHAT
# names the message in the failure. The caller then waits for a control of the reader.
open_list_row() {
  list_row_find "$1" || { fail_with "no list row $1 to open $2: $SEM_WHY"; return 1; }
  local tapped=$SEM_LINE
  tap_change "$SEM_X" "$SEM_Y" || { fail_with "the tap on list row $1 ($2, tapped: $tapped): $TAP_WHY"; return 1; }
}

# open_settings: from a hub page by its Settings link, otherwise from the drawer; Settings is up when its Theme row shows.
open_settings() {
  local try
  for try in 1 2 3; do
    if sem_find Settings Button; then tap_label Settings Button || continue
    else open_drawer && tap_label Settings Tab || continue
    fi
    wait_label 20 "Theme*" Button && return 0
  done
  fail_with "Settings did not open in 3 tries (${SEM_WHY:-})"; return 1
}
# settings_open_account NAME: on the Settings page, scroll to the account row labelled NAME and open it; the account page is
# up when its "Name, colour and avatar" row shows.
settings_open_account() {
  local more
  for more in 1 2 3 4; do sem_find "$1" Button && break; xd "scroll 30" "sleep 1000" || return 1; done
  tap_label "$1" Button || return 1
  wait_label 15 "Name, colour and avatar" Button
}
# settings_leave: from the Settings page, its back button (the page's one unlabelled button) to the mail pages.
settings_leave() {
  wait_label 15 "Theme*" Button || return 1
  tap_label "" Button || return 1
  wait_for 15 sem_find "Open navigation" Button || { fail_with "Settings' back button did not return to the mail pages"; return 1; }
}

# advance (maliit-typing's account setup): press Next by position, wait for the screen to change, then until it stops
# changing (the wizard checks the server in between).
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
# Every control is found by its label in the semantics dump, and every action waits for the page or state it leads to:
# a field is typed into only once it has focus and its old text is selected, a page is acted on only once its own control
# shows, and the database is checked by waiting for the rows, not after a fixed sleep.
# The wizard's pages, each recognised by a control only it has (the incoming and outgoing server pages share their field
# labels, the outgoing ones marked required: "Server*"; a LABEL ending in * matches by prefix, so the incoming page is
# told apart by its Protocol list):
on_incoming_page() { sem_find Protocol DropdownList; }
on_outgoing_page() { ! sem_find Protocol DropdownList && sem_find "Server*" TextField; }
# setup_next PAGE WHAT: tap Next once it is enabled (it is disabled while the wizard checks a server), then wait for PAGE
# (a shell condition, evaluated) to hold; WHAT names that page in the failure.
setup_next() {
  wait_label 60 Next Button || return 1
  tap_label Next Button || return 1
  wait_for 60 eval "$1" || { fail_with "Next did not lead to $2 (${SEM_WHY:-})"; return 1; }
}
s_account_setup() {
  wait_label 60 "Get started" Button || return 1
  tap_label "Get started" Button || return 1
  account_wizard
}
# account_wizard: from the wizard's first page (the email address) to the new account's Inbox, checking what was stored
account_wizard() {
  wait_label 20 "Email address" TextField || return 1
  field_set "Email address" "$ACCOUNT" || return 1
  # auto-configuration lookup; the test domain has none, so it ends on "Configuration not found / Configure manually"
  setup_next 'sem_find "Configuration not found*" Button' "the \"Configuration not found\" result" || return 1
  tap_label "Configuration not found*" Button || return 1
  wait_for 20 on_incoming_page || { fail_with "Configure manually did not open the incoming server page (${SEM_WHY:-})"; return 1; }
  # incoming: server, port, user, password (security and auth lists keep their defaults: SSL/TLS, password). The wizard
  # prefills server, port and user from the address, so each field's text is selected before typing.
  field_set Server 127.0.0.1 || return 1
  field_set Port "$IMAPS_PORT" || return 1
  field_set Username test || return 1
  field_set Password "$PW" || return 1
  setup_next on_outgoing_page "the outgoing server page" || return 1
  field_set "Server*" 127.0.0.1 || return 1
  field_set "Port*" "$SMTPS_PORT" || return 1
  field_set "Username*" test || return 1
  field_set "Password*" "$PW" || return 1
  setup_next 'sem_find "Trash folder" DropdownList' "the special folders page" || return 1
  # special folders: the test server has no SPECIAL-USE flags, and Thunderbird types special folders only from those
  # flags or the user's choice (no name guessing), so pick them by hand as the Android reference account did: Trash
  # (Delete needs one), Archive, Drafts and Sent
  select_pick "Trash folder" Trash || return 1
  select_pick "Archive folder" Archive || return 1
  select_pick "Drafts folder" Drafts || return 1
  select_pick "Sent folder" Sent || return 1
  setup_next 'sem_find "Your name*" TextField' "the display options page" || return 1
  # display options (the account name is prefilled with the address)
  field_set "Account name" "$ACCOUNT_NAME" || return 1
  field_set "Your name*" "Test User" || return 1
  field_set "Email signature" Sig-RT || return 1
  setup_next 'sem_find "Check frequency" DropdownList' "the sync options page" || return 1
  # sync options keep their defaults; Next creates the account and opens its Inbox (its app bar has the sort button)
  setup_next 'sem_shown "$LIST_SORT" Button' "the new account's Inbox" || return 1
  wait_for 30 mdb_is "select count(*) from accounts where display_name='$ACCOUNT_NAME' and address='$ACCOUNT'" 1 || { fail_with "account row missing"; return 1; }
  wait_for 30 mdb_is "select name||'|'||signature from account_identities" "Test User|Sig-RT" || { fail_with "identity name/signature not stored"; return 1; }
  # both servers stored (incoming and outgoing), each on the test host
  wait_for 30 eval '[ "$(mdb_q "select count(*) from servers")" -ge 2 ]' || { fail_with "the account's servers were not stored"; return 1; }
  mdb_is "select count(*) from servers where host='127.0.0.1'" "$(mdb_q 'select count(*) from servers')" || { fail_with "server host not stored"; return 1; }
}

# ---- 2. open the inbox ---------------------------------------------------------------------------------------------
# on_message_list: true when a list page shows at least one message row (list_row_find; an empty folder such as Drafts
# has none). The rows start under the app bar, so a short list leaves the lower window blank: no fixed pixel to look at.
on_message_list() { list_row_find 1; }

s_open_inbox() {  # optional argument: the message count the server holds (8 on a fresh server; later steps have added more)
  local want=${1:-8}
  # the account opens on its Inbox: the list once the app is idle (goto_inbox_list checks each page)
  goto_inbox_list || return 1
  wait_for 90 loc_is INBOX "$want" || { fail_with "inbox did not sync to $want messages locally (have $(loc_count INBOX), server $(st_count INBOX))"; return 1; }
  # every picker lists the store's folder rows one for one, so a server folder stored twice shows twice
  db_is "select count(*) from (select server_id from folders where server_id is not null group by server_id having count(*) > 1)" 0 ||
    { fail_with "a server folder is stored more than once: $(db_q "select group_concat(server_id) from (select server_id from folders where server_id is not null group by server_id having count(*) > 1)")"; return 1; }
  settle_fast
  wait_for 25 on_inbox_list || { fail_with "the INBOX list left the screen after its messages synced"; return 1; }
}

# ---- 3. read a message ---------------------------------------------------------------------------------------------
s_read_message() {
  # message 7 (the list's second row), then the reader's Mark read once it is enabled (it is disabled while busy)
  open_list_row 2 "message 7" || return 1
  wait_label 20 "Mark read" Button || { fail_with "message 7 did not open in the reader: $SEM_WHY"; return 1; }
  tap_label "Mark read" Button || return 1
  wait_for 15 db_is "select read from messages where subject='Run-through message 7'" 1 || { fail_with "message 7 not marked read locally"; return 1; }
  # push the read flag ("Sync queued changes" shows while it is queued; it can have gone out already)
  if sem_wait 5 "Sync queued changes" Button; then tap_label "Sync queued changes" Button || return 1; fi
  go_inbox_from_mailbox
}

# compose_tap_field LABEL: tap the compose field labelled LABEL (To, Subject, Message) where the semantics dump puts it,
# until the dump says it has focus. Status lines ("Draft saved") appear above the fields as they are filled and move them
# down, so a tap at where a field was can land between fields and the next typing goes into the previous one.
compose_tap_field() {
  local try
  for try in 1 2 3 4; do
    settle_fast
    wait_label 20 "$1" TextField || return 1
    xd "click $SEM_X $SEM_Y" "sleep 600" || return 1
    label_focused "$1" TextField && return 0
  done
  fail_with "the compose field \"$1\" did not take focus in 4 taps (${SEM_WHY:-$SEM_LINE})"; return 1
}
# compose_send: tap the app bar's Send icon once it is enabled, then wait for the composer to close itself. A message
# that went out closes it; a failure leaves it open with its notice, so the step fails here and says so.
compose_send() {
  wait_label 20 Send Button || return 1
  tap_label Send Button || return 1
  wait_for 60 composer_closed || { fail_with "the composer stayed open after Send (${SEM_WHY:-the Send icon is still there})"; return 1; }
}
# composer_closed: no Send icon on screen, enabled or not (it is disabled while the message is being sent).
composer_closed() { ! sem_find Send Button && [ "$SEM_WHY" != "\"Send\" is disabled" ]; }

# sent_copy_check N0 S0: after one send, the server holds exactly two new messages: the SMTP delivery and the copy the
# app saved in the account's Sent folder (picked in setup, as the Android reference account has it). GreenMail's
# received list counts every message in every mailbox, so the Sent copy is in it too.
sent_copy_check() {
  wait_for 30 st_count_is Sent "$(($2 + 1))" || { fail_with "the Sent folder went $2 -> $(st_count Sent), expected the sent copy (+1)"; return 1; }
  [ "$(st_smtp)" = "$(($1 + 2))" ] || { fail_with "smtpReceived went $1 -> $(st_smtp), expected +2 (the delivery and the Sent copy)"; return 1; }
}
st_count_is() { [ "$(st_count "$1")" = "$2" ]; }

# ---- 4. reply and send (checks SMTP at the server) ---------------------------------------------------------------------
# Message 8 (the list's first row), the Reply icon in the reader's sender row (as Thunderbird's message header has it),
# then the composer. Each tap waits for the next page's own control; the label "Reply" is exact, so it is not the sender
# row's "Message actions" menu; the server check at the end ("Re: Run-through message 8") proves it was Reply on message 8.
s_reply_send() {
  local n0 s0
  n0=$(st_smtp); s0=$(st_count Sent)
  on_inbox_list || { fail_with "not on the INBOX message list"; return 1; }
  open_list_row 1 "message 8" || return 1
  wait_label 20 Reply Button || { fail_with "message 8 did not open in the reader (no Reply icon): $SEM_WHY"; return 1; }
  tap_label Reply Button || return 1
  wait_label 20 "Remove quoted text" Button || { fail_with "the reply did not open in the composer with its quote panel: $SEM_WHY"; return 1; }
  compose_tap_field Message || { fail_with "the reply did not open in the composer: $SEM_WHY"; return 1; }
  xd "key ctrl+Home" "type RT reply body 123" "sleep 1200" || return 1
  compose_send || return 1
  wait_for 40 st_smtp_has "Re: Run-through message 8" "RT reply body 123" || { fail_with "server never received the reply with the typed body"; return 1; }
  sent_copy_check "$n0" "$s0" || return 1
}

# ---- 5. compose a new message and send -------------------------------------------------------------------------------
s_compose_send() {
  local n0 s0
  n0=$(st_smtp); s0=$(st_count Sent)
  # the sent reply closed the composer back to the message list, whose Write message icon opens a new draft directly
  wait_label 60 "Write message" Button || return 1
  tap_label "Write message" Button || return 1
  compose_tap_field To || return 1
  xd "type bob@greenmail.test" || return 1
  compose_tap_field Subject || return 1
  xd "type New subject RT" || return 1
  compose_tap_field Message || return 1
  xd "type New body RT" "sleep 2500" || return 1
  compose_send || return 1
  wait_for 40 st_smtp_has "New subject RT" "New body RT" || { fail_with "server never received the new message"; return 1; }
  sent_copy_check "$n0" "$s0" || return 1
  go_inbox_from_compose
}

# ---- 6. move to Archive (server counts) -----------------------------------------------------------------------------------
# The reader's app bar overflow ("More options", as Thunderbird's message view has it) holds "Move message", the
# port's Move panel; it is a menu item in the popup, the topmost layer, so the exact label finds it there and nowhere
# else. "Save message (.eml)" is a separate entry of the same menu and is never tapped here. No coordinates or pixels.
reader_tool_move() {
  wait_label 20 "Navigate up" Button || { fail_with "the message did not open in the reader: $SEM_WHY"; return 1; }
  settle_fast
  wait_label 10 "More options" Button || { fail_with "the reader has no overflow menu: $SEM_WHY"; return 1; }
  tap_label "More options" Button || return 1
  wait_label 10 "Move message" Button || { fail_with "the reader's overflow menu has no Move message: $SEM_WHY"; return 1; }
  tap_label "Move message" Button || return 1
  # the Move panel has the "Find folder" field; the Save panel does not
  wait_label 10 "Find folder" TextField || { fail_with "the Move panel did not open (no Find folder field): $SEM_WHY"; return 1; }
}

s_move_archive() {
  local i0 a0
  i0=$(st_count INBOX)
  a0=$(st_count Archive)
  open_list_row 3 "message 6" || return 1
  reader_tool_move || return 1
  ds_check_move_page || return 1  # design/structure.sh: the folder picker is not a stand-in list of text buttons
  # pick the Archive folder, then the Move button (disabled until a folder is picked; tap_label refuses a disabled control)
  tap_label Archive Button || return 1
  wait_label 10 "Selected: Archive" Button || return 1
  tap_label Move Button || return 1
  sleep 4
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

# reader_busy_over: true once the app is idle: the reader's up arrow ("Navigate up"), or the list's sort button if it went back to the
# list, is enabled again (both are disabled while an operation runs). Leaving the reader while the app is busy is not
# reliably accepted, so it is waited for first.
reader_busy_over() { sem_find "Navigate up" Button || sem_find "$LIST_SORT" Button; }

# ---- 7. delete (Trash on the server) -----------------------------------------------------------------------------------------
s_delete() {
  local i0 t0
  i0=$(st_count INBOX)
  t0=$(st_count Trash)
  open_list_row 3 "message 5" || return 1
  wait_label 15 Delete Button || { fail_with "message 5 did not open (no Delete button)"; return 1; }
  tap_label Delete Button || return 1
  sleep 4
  wait_for 30 st_has Trash "Run-through message 5" || { fail_with "message 5 not in Trash on the server"; return 1; }
  [ "$(st_count INBOX)" = "$((i0 - 1))" ] && [ "$(st_count Trash)" = "$((t0 + 1))" ] || { fail_with "server counts INBOX $(st_count INBOX) Trash $(st_count Trash)"; return 1; }
  wait_for 40 reader_busy_over; settle_fast  # the app shows Working... while it finishes the delete
  go_inbox_from_mailbox
}

# ---- 8. search (weak oracle: the picture must change with a query and change again when cleared) ---------------------------
s_search() {
  local h0 h1 h2
  require_list || return 1
  on_inbox_list || { fail_with "not on the INBOX message list"; return 1; }
  h0=$(xd1 hash)
  # the app bar's search icon opens the search bar, whose field takes focus; its Search button submits, and the
  # "Search results" page's up arrow ("Clear search") clears it, as in Thunderbird
  tap_label Search Button || return 1
  wait_for 10 label_focused Search TextField || { fail_with "the search bar's field did not take focus (${SEM_WHY:-$SEM_LINE})"; return 1; }
  select_all || return 1
  xd "type message 4" "sleep 300" || return 1
  sem_find Search Button || { fail_with "no Search button: $SEM_WHY"; return 1; }
  xd "click $SEM_X $SEM_Y" "sleep 1800" || return 1
  wait_label 10 "Clear search" Button || { fail_with "no Search results page (its Clear search arrow) after searching: $SEM_WHY"; return 1; }
  h1=$(xd1 hash)
  xd "click $SEM_X $SEM_Y" "sleep 1500" || return 1
  h2=$(xd1 hash)
  [ "$h0" != "$h1" ] || { fail_with "typing a query and searching did not change the screen"; return 1; }
  [ "$h1" != "$h2" ] || { fail_with "clearing the search did not change the screen"; return 1; }
  [ -n "$h2" ]
}

# ---- 9. settings text field --------------------------------------------------------------------------------------------------
s_settings_text() {
  require_list || return 1
  open_settings || return 1
  settings_open_account "$ACCOUNT_NAME" || return 1
  tap_label "Name, colour and avatar" Button || return 1
  wait_label 15 "Account name*" Button || return 1
  tap_label "Account name*" Button || return 1
  # the name dialog's field (it has no label) takes focus as the dialog opens
  wait_for 20 dialog_field_focused || { fail_with "the account name dialog's field never took focus (${SEM_WHY:-$SEM_LINE})"; return 1; }
  select_all || return 1
  xd "type RT Renamed" "key Tab Tab Return" "sleep 1500" || return 1
  wait_for 15 mdb_is "select display_name from accounts" "RT Renamed" || { fail_with "account name edit not stored"; return 1; }
}

# ---- 10. restart: state persists ---------------------------------------------------------------------------------------------
s_restart() {
  stop_app TERM
  launch_app || { fail_with "app did not come back"; return 1; }
  app_ready 30 || return 1
  mdb_is "select display_name from accounts" "RT Renamed" || { fail_with "account lost or renamed back after restart"; return 1; }
  mdb_is "select count(*) from accounts" 1 || { fail_with "account count changed"; return 1; }
  srv_cmd "deliver 1 Post-restart"
  wait_for 10 st_has INBOX "Post-restart 9" || { fail_with "server did not take the extra message"; return 1; }
  # the app reopens on the account's Inbox: to the INBOX list, then Sync once the app is idle
  goto_inbox_list || return 1
  sync_inbox || return 1
  wait_for 40 loc_has INBOX "Post-restart 9" || { fail_with "message delivered while stopped did not arrive after restart"; return 1; }
  loc_is INBOX "$(st_count INBOX)" || { fail_with "local INBOX $(loc_count INBOX) != server $(st_count INBOX)"; return 1; }
}

# ---- 11. kill the app part way through a sync, relaunch, converge ----------------------------------------------------------------
s_kill_during_sync() {
  local want
  srv_cmd "deliver 80 Bulk"
  wait_for 20 eq "st_count INBOX" "$(( $(st_count INBOX) + 80 ))" || true
  want=$(st_count INBOX)
  # Sync on the inbox (the overflow's "Sync folder"), then pull the plug after RT_KILL_DELAY_MS
  if sem_find "$LIST_SORT" Button && tap_label "More options" Button && sem_wait 5 "Sync folder" Button; then
    xd "click $SEM_X $SEM_Y" "sleep 100" || true
  else echo "note: no enabled Sync folder entry before the kill ($SEM_WHY); the app's own sync is what gets cut" >&2
  fi
  sleep "$(awk "BEGIN{print ${RT_KILL_DELAY_MS:-700}/1000}")"
  stop_app KILL
  pull_db
  local partial
  partial=$(loc_count INBOX)
  log "after kill: local INBOX $partial of server $want"
  launch_app || { fail_with "app did not come back after kill"; return 1; }
  app_ready 30 || return 1
  goto_inbox_list || return 1
  sync_inbox || return 1
  wait_for 60 loc_is INBOX "$want" || { fail_with "local INBOX $(loc_count INBOX) never converged to server $want after kill at $partial"; return 1; }
  pull_db
  [ "$(db_q "select count(*) - count(distinct uid) from messages m join folders f on f.id=m.folder_id where f.name='INBOX' and m.deleted=0")" = 0 ] \
    || { fail_with "duplicate messages after the interrupted sync"; return 1; }
  if [ "$partial" -ge "$want" ]; then echo "note: the sync had already finished when killed (raise RT_KILL_DELAY_MS granularity)" >&2; fi
  echo "killed with $partial/$want messages local" >&2
}

# ---- 12. new mail appears on the open Inbox with no refresh tap ---------------------------------------------------------
# The app is relaunched with the test-mode check interval override (MAIL_TEST_CHECK_INTERVAL_SECONDS, TestMode.kt); the
# account keeps its stored setting. Nothing is tapped after the delivery: only the app's own timer can bring it in.
# The delivered subject is longer than any other row, so "a row that long is on screen" means this message is showing.
long_row_shown() {
  sem_dump | awk -F'\t' '$6 > $4 && $7 > $5 && $11 ~ /^<text [0-9]+ chars>$/ { split($11, a, " "); if (a[2] + 0 >= 150) found = 1 }
    END { exit !found }'
}
# arrives_unprompted BOUND: on the idle Inbox list, deliver one message and wait BOUND seconds for its row.
arrives_unprompted() {
  local bound=$1 n subject
  subject=Unprompted$(printf 'x%.0s' $(seq 1 150))
  app_ready 30 || return 1
  goto_inbox_list || return 1
  # the start-up sync must be over before the delivery, or it could bring the message in by itself
  wait_label 180 "$LIST_SORT" Button || return 1
  sleep "${RT_SETTLE_SECONDS:-20}"
  wait_label 60 "$LIST_SORT" Button || return 1
  long_row_shown && { fail_with "a row as long as the one to be delivered is already on screen"; return 1; }
  n=$(st_count INBOX)
  srv_cmd "deliver 1 $subject"
  wait_for 10 eq "st_count INBOX" "$((n + 1))" || { fail_with "server did not take the extra message"; return 1; }
  local t0=$SECONDS
  while ! long_row_shown; do
    [ $((SECONDS - t0)) -lt "$bound" ] || { fail_with "the delivered message did not appear on the open Inbox within ${bound}s without a refresh tap"; return 1; }
    sleep 1
  done
  log "delivered message on screen after $((SECONDS - t0))s without a tap"
  on_inbox_list || { fail_with "the INBOX list left the screen when the message arrived"; return 1; }
}
s_new_mail_while_open() {
  local interval=5 rc=0
  stop_app TERM
  check_interval_env $interval || return 1
  # six intervals: the check due, its sync and a repaint, with room for a loaded PC
  if launch_app; then arrives_unprompted $((interval * 6)) || rc=1
  else fail_with "app did not come back with a short check interval"; rc=1
  fi
  # the remaining steps run with the account's own interval again
  check_interval_env "" || return 1
  [ $rc = 0 ] || return 1
  stop_app TERM
  launch_app || { fail_with "app did not come back"; return 1; }
  app_ready 30
}

# check_interval_env SECONDS: the next launch checks mail every SECONDS (the test-mode override); an empty SECONDS drops the
# override, so the next launch uses the account's own interval again.
check_interval_env() {
  if [ -n "$1" ]; then
    if [ "$TARGET" = phone ]; then ph "echo MAIL_TEST_CHECK_INTERVAL_SECONDS=$1 >>$PH_R/test-mode.env" || return 1
    else export MAIL_TEST_CHECK_INTERVAL_SECONDS=$1
    fi
  else
    if [ "$TARGET" = phone ]; then ph "sed -i '/^MAIL_TEST_CHECK_INTERVAL_SECONDS=/d' $PH_R/test-mode.env" || return 1
    else unset MAIL_TEST_CHECK_INTERVAL_SECONDS
    fi
  fi
}
# relaunch_with_interval SECONDS: stop the app and start it again with check_interval_env SECONDS. The caller waits for it
# (app_ready).
relaunch_with_interval() {
  stop_app TERM
  check_interval_env "$1" || return 1
  launch_app
}

# ---- 13. the server refuses the saved password: one prompt, no more automatic logins, checking resumes once it is updated ----
# Relaunched with the 5 s check interval. The server's password is changed under the idle app (the server's "password"
# command), so an automatic check is refused. Then, with nothing tapped:
#   - the "Update password" prompt shows, and stays the one prompt (it never goes and comes back) over six intervals;
#   - the server sees no password check at all over those six intervals (state.txt counts every LOGIN, AUTHENTICATE and
#     SMTP AUTH): automatic checks stopped at the first refusal, where a timer that kept going would log in six more times.
# The prompt's own button then leads to the incoming server page, where the new password is typed and saved (Next checks
# it against the server); a message delivered after that must reach the app's database with no refresh tap, by the
# re-armed automatic check alone. The outgoing server gets the same password, so the account is whole for later steps
# ($PW becomes the new password), and the app is relaunched with the account's own interval.
prompt_shown() { sem_find "Update password" Button; }
# server_password_page PASSWORD: on an incoming or outgoing server settings page, type PASSWORD into its Password field and
# save with Next, which checks it against the server and returns to the account's settings page. SAVED_PW is PASSWORD once
# the page has saved it (back on the settings page), even if a later check fails.
SAVED_PW=
server_password_page() {
  local before
  SAVED_PW=
  # the field is "Password" on the incoming page and "Password*" (required) on the outgoing one
  wait_label 20 "Password*" TextField || return 1
  xd "click $SEM_X $SEM_Y" "sleep 500" || return 1
  select_all || return 1
  xd "type $1" "sleep 500" || return 1
  label_focused "Password*" TextField || { fail_with "the Password field did not take focus (${SEM_WHY:-$SEM_LINE})"; return 1; }
  before=$(st_auth accepted)
  tap_label Next Button || return 1
  wait_label 30 "Incoming server" Button || { fail_with "Next on the server page did not return to the account's settings (${SEM_WHY:-})"; return 1; }
  SAVED_PW=$1
  wait_for 10 eval '[ "$(st_auth accepted)" -gt "$before" ]' || { fail_with "saving the new password did not log in to the server with it"; return 1; }
}
s_wrong_password() {
  local interval=5 rc=0
  if relaunch_with_interval $interval; then
    # a failure anywhere in the flow can leave the server on a password the app does not hold, so later steps (a new
    # account in maliit-typing) could not log in: put the server back on $PW, the password the account is known to hold
    # at that point (the new one once the flow has saved it)
    wrong_password_flow $interval || { rc=1; srv_cmd "password $PW"; }
  else fail_with "app did not come back with a short check interval"; rc=1
  fi
  relaunch_with_interval "" || { fail_with "app did not come back"; return 1; }
  app_ready 30 || return 1
  return $rc
}
wrong_password_flow() {
  local interval=$1 newpw=rt-password-2 r0 a0 up=1 again=0 t0 subject
  app_ready 30 || return 1
  goto_inbox_list || return 1
  # the start-up sync must be over, so that the refusal comes from the timer, not from the start-up sync
  wait_label 180 "$LIST_SORT" Button || return 1
  sleep "${RT_SETTLE_SECONDS:-20}"
  wait_label 60 "$LIST_SORT" Button || return 1
  prompt_shown && { fail_with "the Update password prompt shows before the server refused anything"; return 1; }
  r0=$(st_auth refused)
  srv_cmd "password $newpw"
  # six intervals for the next automatic check to be refused and the prompt to show
  wait_for $((interval * 6)) prompt_shown || { fail_with "no Update password prompt within $((interval * 6))s of the server refusing the password (refused logins: $(( $(st_auth refused) - r0 )))"; return 1; }
  # state.txt is rewritten every half second: give it time to count the refused check (all of its attempts)
  wait_for 5 eval '[ "$(st_auth refused)" -gt "$r0" ]' || { fail_with "the prompt showed but the server refused no login"; return 1; }
  sleep 2
  r0=$(st_auth refused); a0=$(st_auth accepted)
  log "prompt shown; refused logins so far $r0"
  # six more intervals with nothing tapped: the prompt stays up as the one prompt (never gone and back), and nobody logs in
  t0=$SECONDS
  while [ $((SECONDS - t0)) -lt $((interval * 6)) ]; do
    if prompt_shown; then
      [ "$up" = 0 ] && again=$((again + 1))
      up=1
    elif [ "${SEM_WHY#no control labelled}" != "$SEM_WHY" ]; then
      up=0  # a dump the app did not answer says nothing either way
    fi
    sleep 1
  done
  local refused=$(( $(st_auth refused) - r0 )) accepted=$(( $(st_auth accepted) - a0 ))
  log "over $((interval * 6))s after the prompt: $refused refused and $accepted accepted logins; prompt shown again $again times"
  if [ "$refused" != 0 ] || [ "$accepted" != 0 ]; then
    fail_with "automatic checks went on after the refusal: $refused refused and $accepted accepted logins in $((interval * 6))s with nothing tapped"; return 1
  fi
  if [ "$again" != 0 ] || [ "$up" != 1 ]; then
    fail_with "the Update password prompt did not stay the one prompt (shown again $again times; up at the end: $up)"; return 1
  fi
  # update the password through the prompt
  tap_label "Update password" Button || return 1
  server_password_page "$newpw" || { [ "$SAVED_PW" = "$newpw" ] && PW=$newpw; return 1; }
  PW=$newpw
  # checking resumes by itself: a message delivered now reaches the app with nothing tapped (Settings stays open)
  srv_cmd "deliver 1 Resumed after password"
  # read the numbered subject back from the received list: the Inbox may be too big for its subjects to be listed
  wait_for 10 grep -q '^  smtp | Resumed after password [0-9]* |' "$(STATE)" || { fail_with "server did not take the extra message"; return 1; }
  subject=$(sed -n 's/^  smtp | \(Resumed after password [0-9]*\) | .*/\1/p' "$(STATE)" | head -1)
  t0=$SECONDS
  wait_for $((interval * 6)) loc_has INBOX "$subject" || { fail_with "checking did not resume: \"$subject\" did not reach the app within $((interval * 6))s of saving the new password, with nothing tapped"; return 1; }
  log "\"$subject\" reached the app $((SECONDS - t0))s after the password was saved, without a tap"
  # the outgoing server gets the new password too, so that sending works for any later step
  tap_label "Outgoing server" Button || return 1
  server_password_page "$newpw" || return 1
  # Settings: the account page's back button (its one unlabelled button) to the account list, then back to the mail pages
  tap_label "" Button || return 1
  settings_leave
}

# ---- 14. remove the test account through the app --------------------------------------------------------------------------------
s_remove_account() {  # optional argument: the account's name (RT Renamed, as settings-text leaves it)
  # Where the previous step left the app varies (a list or the reader): open_settings handles both
  settle_fast
  open_settings || return 1
  settings_open_account "${1:-RT Renamed}" || return 1
  # Remove account is in the overflow menu of the account's sub-pages; Reading mail is one
  tap_label "Reading mail" Button || return 1
  wait_label 15 "Navigate up" Button || return 1
  # the overflow button has no content description: it is the sub-page's one unlabelled button
  tap_label "" Button || return 1
  # menu items are buttons labelled with their text: Remove account is the popup's only item
  wait_label 10 "Remove account" Button || return 1
  [ "$(cut -f2 <<<"$SEM_LINE")" = popup ] || { fail_with "the overflow menu did not open (found instead: $SEM_LINE)"; return 1; }
  tap_label "Remove account" Button || return 1
  wait_label 10 OK Button || return 1
  [ "$(cut -f2 <<<"$SEM_LINE")" = dialog ] || { fail_with "no Remove account confirmation dialog (found instead: $SEM_LINE)"; return 1; }
  tap_label OK Button || return 1
  wait_for 20 mdb_is "select count(*) from accounts" 0 || { fail_with "account still present after Remove account"; return 1; }
  echo "signon identities left: $(mdb_q 'select count(*) from signon_identity_index')" >&2
  # Remove account leaves Settings open; go back to the Mailboxes page, which now offers "Set up account" (maliit-typing starts there)
  settings_leave || return 1
  wait_label 15 "Set up account" Button || return 1
  AFTER_REMOVE=1
}

. "$HERE/maliit-typing.sh"  # s_maliit_typing (on-screen keyboard path, fake Maliit)
. "$HERE/design/structure.sh"  # s_design_structure (screens shaped like Thunderbird for Android's; design/README.md)
. "$HERE/memory.sh"  # s_memory_ceiling (resident memory against a ceiling; lifecycle entries)
. "$HERE/check-interval.sh"  # s_check_on_return, s_screen_off (automatic checks follow the foreground)

run_scenario() {
  step account-setup s_account_setup
  step open-inbox s_open_inbox
  step design-structure s_design_structure
  step read-message s_read_message
  step reply-send s_reply_send
  step compose-send s_compose_send
  step move-archive s_move_archive
  step delete s_delete
  step search s_search
  step settings-text s_settings_text
  step restart-persists s_restart
  step kill-during-sync s_kill_during_sync
  step new-mail-while-open s_new_mail_while_open
  step wrong-password s_wrong_password
  # after new-mail-while-open: its newsletter's preview is a row as long as that step's own message
  step memory-ceiling s_memory_ceiling
  step check-on-return s_check_on_return
  step screen-off s_screen_off
  step remove-account s_remove_account
  step maliit-typing s_maliit_typing
}
