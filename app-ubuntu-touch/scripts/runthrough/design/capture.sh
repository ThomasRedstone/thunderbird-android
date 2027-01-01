# The design capture: the same named screens as the Android reference (design/README.md), at the phone's window size
# and UI density, with the design mailbox (RunthroughServer "design" seed). Sourced by run.sh in place of scenario.sh
# (RT_SCENARIO); run it with design/capture-run.sh, which sets the window, density and seed. Each screen is a step:
# NAME.png and NAME.sem (the semantics dump, bounds in window pixels) land in the run directory, and a screen that
# cannot be reached fails its step without stopping the others.
# shellcheck shell=bash

# shellcheck source=../scenario.sh
. "$HERE/scenario.sh"

# cap NAME: the picture and the semantics dump of the current screen, once it has stopped changing.
cap() {
  settle_fast
  shot "$1" || { fail_with "no screenshot for $1"; return 1; }
  sem_dump >"$RUN/$1.sem" || { fail_with "no semantics dump for $1"; return 1; }
}
# back_key: Escape (closes a sheet or dialog), then settle.
back_key() { xd "key Escape" "sleep 800" >/dev/null; settle_fast; }
# close_menu: a tap on the app bar left of its actions, outside any menu (Escape does not reach a menu's popup on
# Xvfb, so a menu closed with back_key stayed open). Under it is only the title, so a tap that gets through is harmless.
close_menu() { xd "click 0.23 0.035" "sleep 800" >/dev/null; settle_fast; }
# close_composer: the composer's app-bar Back (Escape does not leave it).
close_composer() { tap_label Back Button && wait_for 20 composer_closed; }

c_setup() {
  wait_label 60 "Get started" Button || return 1
  cap setup-1-welcome || return 1
  tap_label "Get started" Button || return 1
  wait_label 20 "Email address" TextField || return 1
  cap setup-3-email || return 1
  field_set "Email address" "$ACCOUNT" || return 1
  cap setup-3b-email-typed || return 1
  setup_next 'sem_find "Configuration not found*" Button' "the \"Configuration not found\" result" || return 1
  cap setup-4-config-not-found || return 1
  tap_label "Configuration not found*" Button || return 1
  wait_for 20 on_incoming_page || { fail_with "no incoming server page"; return 1; }
  field_set Server 127.0.0.1 || return 1
  field_set Port "$IMAPS_PORT" || return 1
  field_set Username test || return 1
  field_set Password "$PW" || return 1
  xd "key Tab" "sleep 400" >/dev/null
  cap setup-5-incoming || return 1
  setup_next on_outgoing_page "the outgoing server page" || return 1
  field_set "Server*" 127.0.0.1 || return 1
  field_set "Port*" "$SMTPS_PORT" || return 1
  field_set "Username*" test || return 1
  field_set "Password*" "$PW" || return 1
  xd "key Tab" "sleep 400" >/dev/null
  cap setup-6-outgoing || return 1
  setup_next 'sem_find "Trash folder" DropdownList' "the special folders page" || return 1
  # no SPECIAL-USE on the test server: choose the special folders the Android reference drawer shows typed
  select_pick "Trash folder" Trash || return 1
  select_pick "Archive folder" Archive || return 1
  select_pick "Drafts folder" Drafts || return 1
  select_pick "Sent folder" Sent || return 1
  cap setup-7-special-folders || return 1
  setup_next 'sem_find "Your name*" TextField' "the display options page" || return 1
  field_set "Account name" "$ACCOUNT_NAME" || return 1
  field_set "Your name*" "Test User" || return 1
  xd "key Tab" "sleep 400" >/dev/null
  cap setup-8-display || return 1
  setup_next 'sem_find "Check frequency" DropdownList' "the sync options page" || return 1
  cap setup-9-sync || return 1
  wait_label 60 Next Button && tap_label Next Button || return 1
  sleep 3
  cap setup-11-after-create
}

c_list() {
  goto_inbox_list || return 1
  wait_for 90 loc_is INBOX 8 || { fail_with "inbox did not sync to 8 messages (have $(loc_count INBOX); is sqlite3 working?)"; return 1; }
  settle_fast
  wait_for 25 on_inbox_list || return 1
  sleep 2
  cap 01-message-list
}

# the list's overflow menu (Thunderbird: Select all, Mark all as read); a tap outside closes it
c_list_overflow() {
  goto_inbox_list || return 1
  tap_label "More options" Button || return 1
  wait_label 5 "Mark All Read" Button || { fail_with "the overflow menu did not open: $SEM_WHY"; return 1; }
  cap 05b-list-overflow || return 1
  close_menu
  goto_inbox_list
}

# selection mode: a long press on a row, as in Thunderbird, swaps the app bar for the contextual bar; its close button ends it
c_selection() {
  goto_inbox_list || return 1
  list_row_find 2 || { fail_with "no list row 2 to long-press: $SEM_WHY"; return 1; }
  xd "down $SEM_X $SEM_Y" "sleep 900" "up $SEM_X $SEM_Y" "sleep 800" || return 1
  wait_label 10 "Cancel selection" Button || { fail_with "a long press on row 2 did not start selecting: $SEM_WHY"; return 1; }
  sleep 1
  cap 13-selection || return 1
  tap_label "Cancel selection" Button || return 1
  goto_inbox_list
}

# expand_folder LABEL: tap the expand chevron of the drawer entry LABEL (Thunderbird's tree: a clickable circle at the
# right end of a parent folder's row, inside the entry's box). Fails when the entry has none.
# The message list under the drawer is in the dump too: its star buttons lie right of the drawer, so only nodes inside the
# entry's width count (a tap there lands on the scrim and closes the drawer).
expand_folder() {
  local dump st wx wy ww wh at
  dump=$(sem_dump) || return 1
  st=$(xd1 status) || return 1
  wx=$(sed -n 's/.* x=\(-\{0,1\}[0-9]*\) .*/\1/p' <<<"$st"); wy=$(sed -n 's/.* y=\(-\{0,1\}[0-9]*\) .*/\1/p' <<<"$st")
  ww=$(sed -n 's/.* w=\([0-9]*\) .*/\1/p' <<<"$st"); wh=$(sed -n 's/.* h=\([0-9]*\) .*/\1/p' <<<"$st")
  at=$(awk -F'\t' -v l="$1" -v wx="$wx" -v wy="$wy" -v ww="$ww" -v wh="$wh" '
    NR == 1 { for (i = 1; i <= NF; i++) if ($i ~ /^screen=/) { split(substr($i, 8), s, ","); sx = s[1]; sy = s[2] } next }
    { n++; r[n] = $3; x0[n] = $4; y0[n] = $5; x1[n] = $6; y1[n] = $7; a[n] = $10; lab[n] = $11 }
    END { for (i = 1; i <= n; i++) if (r[i] == "Tab" && lab[i] ~ ("^" l "( [0-9]+)?$")) { t = i; break }
      if (!t) exit 1
      for (i = 1; i <= n; i++) if (i != t && a[i] ~ /click/ && x0[i] >= (x0[t] + x1[t]) / 2 && x1[i] <= x1[t] && y0[i] >= y0[t] && y1[i] <= y1[t]) {
        printf "%.6f %.6f\n", ((x0[i] + x1[i]) / 2 + sx - wx) / ww, ((y0[i] + y1[i]) / 2 + sy - wy) / wh; exit 0 }
      exit 1 }' <<<"$dump") || return 1
  xd "click $at" "sleep 800" >/dev/null
  settle_fast
}

c_drawer() {
  require_list || return 1
  open_drawer || return 1
  cap 02-drawer || return 1
  # the nested folders (Work > Projects > Alpha on the server), expanded by their chevrons as on Android
  if sem_find "Work*" Tab; then
    expand_folder Work && expand_folder Projects
    if drawer_is_open; then cap 02b-drawer-nested || return 1; else cap 02c-folder-work || return 1; fi
  fi
  goto_inbox_list
}

# open_row_shot N NAME: open list row N, wait for the reader, capture it.
open_row_shot() {
  goto_inbox_list || return 1
  open_list_row "$1" "$2" || return 1
  wait_label 20 "Navigate up" Button || { fail_with "row $1 did not open in the reader: $SEM_WHY"; return 1; }
  sleep 2
  cap "$2"
}

# rows, newest first: 1 Quarterly report draft (attachment), 2 Team lunch on Friday?, 3 Your weekly digest (HTML)
c_reader_plain() { open_row_shot 2 03-reader-plain; }
c_reader_attachment() { open_row_shot 1 03b-reader-attachment; }
c_reader_html() { open_row_shot 3 04-reader-html; }

c_reader_actions() {
  open_row_shot 2 03-reader-plain-again >/dev/null || return 1
  # the sender row's ⋮ opens Thunderbird's popup (Reply all, Forward, Edit as new message); a tap outside closes it
  tap_label "Message actions" Button || return 1
  wait_label 10 Forward Button || { fail_with "the sender row's popup did not open: $SEM_WHY"; return 1; }
  cap 06-reader-actions || return 1
  close_menu
  # the app bar's ⋮ (Thunderbird's 06b toolbar overflow)
  wait_label 10 "More options" Button || { fail_with "the popup did not close: $SEM_WHY"; return 1; }
  tap_label "More options" Button || return 1
  wait_label 10 "View source" Button || { fail_with "the reader's overflow menu did not open: $SEM_WHY"; return 1; }
  cap 06b-reader-toolbar-more || return 1
  close_menu
  wait_label 10 Reply Button || { fail_with "the overflow menu did not close: $SEM_WHY"; return 1; }
  tap_label Reply Button || return 1
  wait_label 20 "Remove quoted text" Button || { fail_with "the reply did not open in the composer: $SEM_WHY"; return 1; }
  cap 08-composer-reply || return 1
  close_composer || return 1
  goto_inbox_list
}

c_reader_move() {
  open_row_shot 2 03-reader-plain-again >/dev/null || return 1
  reader_tool_move || return 1
  cap 10-dialog-move-folder || return 1
  # the Move panel is a page of its own; its "Back to mailbox" link leaves it
  if sem_find "Back to mailbox" Button; then tap_label "Back to mailbox" Button >/dev/null; else back_key; fi
  goto_inbox_list
}

c_composer_new() {
  goto_inbox_list || return 1
  local l
  for l in "Write message" "New message" Write Compose; do
    if sem_find "$l" Button; then
      tap_label "$l" Button || return 1
      # Write opens the composer for the open account directly, as in Thunderbird
      wait_label 20 To TextField || { fail_with "\"$l\" did not open the composer: $SEM_WHY"; return 1; }
      cap 07-composer-new || return 1
      close_composer || return 1
      goto_inbox_list
      return
    fi
  done
  fail_with "no compose button on the message list"
}

c_search() {
  goto_inbox_list || return 1
  # the app bar's search icon opens the search bar (its field takes focus); its Search button opens "Search results"
  tap_label Search Button || return 1
  wait_for 10 label_focused Search TextField || { fail_with "the search field did not take focus (${SEM_WHY:-$SEM_LINE})"; return 1; }
  select_all || return 1
  xd "type report" "sleep 300" || return 1
  cap 09a-search-typing || return 1
  sem_find Search Button || { fail_with "no Search button: $SEM_WHY"; return 1; }
  xd "click $SEM_X $SEM_Y" "sleep 1500" || return 1
  wait_label 10 "Clear search" Button || { fail_with "no Search results page: $SEM_WHY"; return 1; }
  sleep 1
  cap 09-search-results || return 1
  tap_label "Clear search" Button >/dev/null
  goto_inbox_list
}

c_settings() {
  goto_inbox_list || return 1
  open_settings || return 1
  cap 11-settings || return 1
  settings_open_account "$ACCOUNT_NAME" || return 1
  cap 12-account-settings || return 1
  tap_label "Name, colour and avatar" Button || return 1
  wait_label 15 "Account name*" Button || return 1
  cap 12b-account-general
}

# Mark All Read (the list's overflow menu) after the readers (it changes the mailbox). Android asks for confirmation here; a dialog, if this build shows one,
# is captured as 10b-dialog-confirm, otherwise the list after it is.
c_confirm() {
  goto_inbox_list || return 1
  list_overflow "Mark All Read" || return 1
  sleep 1
  cap 10b-dialog-confirm || return 1
  tap_label No Button
}
run_scenario() {
  step setup c_setup
  step message-list c_list
  step design-structure s_design_structure
  step list-overflow c_list_overflow
  step selection c_selection
  step drawer c_drawer
  step reader-plain c_reader_plain
  step reader-attachment c_reader_attachment
  step reader-html c_reader_html
  step reader-actions c_reader_actions
  step reader-move c_reader_move
  step composer-new c_composer_new
  step search c_search
  step confirm c_confirm
  step settings c_settings
}
