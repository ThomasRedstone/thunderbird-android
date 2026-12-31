# The design-structure step: checks that the main screens have the structure of Thunderbird for Android's, so that a
# stand-in page (a column of plain text buttons where Android has a list with icons) or a list without avatars is
# caught. Sourced by scenario.sh; design/README.md explains the choice and the known mismatches.
#
# Every check reads the app's semantics dump (where each control is, in window pixels) and, where the dump cannot say
# (merged rows hide their icons), samples pixels inside a box the dump gave. Sizes are compared in dp with wide ranges,
# and pixel tests look for shapes (a filled disc, a glyph set apart from the text), never for exact colours or
# positions, so font, density and theme changes do not trip them. A finding is a short id such as
# "list-row-avatar"; ids listed in design/known-mismatches.txt are reported as known and do not fail the step.
# shellcheck shell=bash

DS_FINDINGS=() DS_CHECKED=()
DS_KNOWN=$HERE/design/known-mismatches.txt

# ds_scale: pixels per dp of the app under test (the phone's density; xdrive's -scale on the xvfb target).
ds_scale() { if [ "$TARGET" = phone ]; then echo 2.5; else echo "$XD_SCALE"; fi; }

ds_find() { DS_FINDINGS+=("$1	$2"); log "design-structure finding: $1: $2"; }

# ds_win: the window's origin and size (screen pixels) into DS_WX DS_WY DS_WW DS_WH.
ds_win() {
  local st
  st=$(xd1 status) || return 1
  DS_WX=$(sed -n 's/.* x=\(-\{0,1\}[0-9]*\) .*/\1/p' <<<"$st"); DS_WY=$(sed -n 's/.* y=\(-\{0,1\}[0-9]*\) .*/\1/p' <<<"$st")
  DS_WW=$(sed -n 's/.* w=\([0-9]*\) .*/\1/p' <<<"$st"); DS_WH=$(sed -n 's/.* h=\([0-9]*\) .*/\1/p' <<<"$st")
}

# ds_dump: a semantics dump with every box moved to window pixels: "layer role left top right bottom actions label".
# Call ds_win first (in the calling shell: a command substitution cannot set its variables).
ds_dump() {
  local d
  d=$(sem_dump) || return 1
  awk -F'\t' -v wx="$DS_WX" -v wy="$DS_WY" 'NR == 1 { for (i = 1; i <= NF; i++) if ($i ~ /^screen=/) { split(substr($i, 8), s, ","); sx = s[1]; sy = s[2] } next }
    $7 > $5 && $6 > $4 { printf "%s\t%s\t%d\t%d\t%d\t%d\t%s\t%s\n", $1, $3, $4 + sx - wx, $5 + sy - wy, $6 + sx - wx, $7 + sy - wy, $10, $11 }' <<<"$d"
}

# ds_pixels X0 X1 STEP Y...: the colours along each row Y from window pixel X0 to X1 every STEP pixels (STEP may be
# fractional; one xdrive call), one line per Y.
ds_pixels() {
  local x0=$1 x1=$2 stp=$3
  shift 3
  awk -v x0="$x0" -v x1="$x1" -v stp="$stp" -v w="$DS_WW" -v h="$DS_WH" -v ys="$*" \
    'BEGIN { n = split(ys, y, " "); for (i = 1; i <= n; i++) for (x = x0; x <= x1; x += stp) printf "pixel %.6f %.6f\n", (x + 0.5) / w, (y[i] + 0.5) / h }' |
    xd_script | awk -v n="$(awk -v a="$x0" -v b="$x1" -v t="$stp" 'BEGIN { k = 0; for (x = a; x <= b; x += t) k++; print k }')" \
      '{ row = row " " $1 } NR % n == 0 { print substr(row, 2); row = "" }'
}
# xd_script: xdrive commands from stdin, run in one call.
xd_script() { local c=(); mapfile -t c; xd "${c[@]}"; }

# ds_disc LEFT TOP RIGHT BOTTOM: true when the leading 80 dp of the box hold a filled shape at least 24 dp wide on the
# box's middle line or 12 dp above or below it (an avatar or monogram disc, whose letter breaks the middle line; text
# strokes and an unread dot are far narrower).
ds_disc() {
  local s x0 x1 y lines
  s=$(ds_scale)
  x0=$1; x1=$(awk -v l="$1" -v s="$s" -v r="$3" 'BEGIN { x = int(l + 80 * s); print (x < r ? x : r - 1) }')
  y=$((($2 + $4) / 2))
  # shellcheck disable=SC2046
  lines=$(ds_pixels "$x0" "$x1" 1 $(awk -v c="$y" -v s="$s" 'BEGIN { printf "%d %d %d", c, c - 12 * s, c + 12 * s }'))
  awk -v s="$s" '{ bg = $1; best = 0; run = 0; prev = ""
      for (i = 1; i <= NF; i++) { if ($i != bg && $i == prev) run++; else run = ($i != bg); prev = $i; if (run > best) best = run }
      if (best >= 24 * s) found = 1 }
    END { exit !found }' <<<"$lines"
}

# ds_lead_glyph LEFT TOP RIGHT BOTTOM: true when an icon sits before the box's text: ink within the leading 56 dp,
# then a blank gap of at least 8 dp (word spaces in 14 sp text are about 4 dp), then more ink.
ds_lead_glyph() {
  local s x1 cy ys lines
  s=$(ds_scale)
  x1=$(awk -v l="$1" -v s="$s" -v r="$3" 'BEGIN { x = l + 96 * s; print (x < r ? x : r - 1) }')
  cy=$((($2 + $4) / 2))
  # thirteen lines over 24 dp around the middle, sampled once per dp: a label's letters cross several of them, so the
  # spaces between letters and words stay narrow; an icon's gap before the label stays wide
  ys=$(awk -v c="$cy" -v s="$s" 'BEGIN { for (d = -12; d <= 12; d += 2) printf "%d ", c + d * s }')
  # shellcheck disable=SC2086
  lines=$(ds_pixels "$1" "$x1" "$s" $ys)
  # the background is the commonest colour (a selected entry's highlight is the background, not ink); columns are dp
  awk '{ for (i = 1; i <= NF; i++) { c[NR, i] = $i; cnt[$i]++ }; if (NF > n) n = NF; rows = NR }
    END { for (k in cnt) if (cnt[k] > most) { most = cnt[k]; bg = k }
      for (r = 1; r <= rows; r++) for (i = 1; i <= n; i++) if (c[r, i] != bg) ink[i] = 1
      # ink touching the left edge is the outline of the button itself (the rounded end of a tonal pill): skip it
      i = 1; if (ink[1]) while (i <= n && ink[i]) i++
      first = 0; for (; i <= n; i++) if (ink[i]) { first = i; break }
      if (!first || first > 56) exit 1
      gap = 0; for (i = first; i <= n; i++) { if (ink[i]) { if (gap >= 8) exit 0; gap = 0 } else gap++ }
      exit 1 }' <<<"$lines"
}

# ds_rows DUMP: the message rows of a list page (role-less clickable text below the app bar's sort button, LIST_SORT),
# as "left top right bottom"; a clickable inside the row before it (the avatar) is part of that row.
ds_rows() {
  awk -F'\t' -v sort="$LIST_SORT" '$1 == 0 && $2 == "Button" && $8 == sort { below = $6; next }
    below != "" && $1 == 0 && $2 == "-" && $7 ~ /click/ && $8 ~ /^<text / && $4 >= below &&
      !($3 >= pl && $5 <= pr && $4 >= pt && $6 <= pb) { print $3, $4, $5, $6; pl = $3; pt = $4; pr = $5; pb = $6 }' <<<"$1"
}

# ds_plain_buttons PAGE DUMP: finds a column of four or more full-width-ish plain text buttons (each below the last,
# none with an icon before its text): the shape of a stand-in page where Android has a proper list.
ds_plain_buttons() {
  local page=$1 dump=$2 col n=0 plain=0 l t r b lab s
  s=$(ds_scale)
  # the longest run of labelled buttons stacked one under the next (same left edge within 8 dp, gaps under 24 dp), whatever
  # their width: a stand-in page's text buttons may fill the width or hug their labels
  col=$(awk -F'\t' -v s="$s" -v ww="$DS_WW" '$1 == 0 && $2 == "Button" && $8 != "" && ($6 - $4) >= 32 * s { print $3, $4, $5, $6, $8 }' <<<"$dump" |
    sort -k2,2n | awk -v s="$s" '{ l = $1; t = $2; b = $4
        if (k > 0 && (l - pl) <= 8 * s && (pl - l) <= 8 * s && t >= pb - 4 && t - pb <= 24 * s) { buf = buf "\n" $0; k++ } else { buf = $0; k = 1 }
        if (k > best) { best = k; out = buf }; pl = l; pb = b }
      END { print out }')
  while read -r l t r b lab; do
    [ -n "$l" ] || continue
    n=$((n + 1))
    ds_lead_glyph "$l" "$t" "$r" "$b" || plain=$((plain + 1))
  done <<<"$col"
  if [ "$n" -ge 4 ] && [ "$plain" = "$n" ]; then ds_find "plain-button-list:$page" "$n stacked buttons without icons ($(cut -d' ' -f5- <<<"$col" | head -4 | paste -sd, -)...)"
  elif [ "$n" -ge 4 ]; then log "design-structure: $page: $n stacked buttons, $((n - plain)) with a leading icon"; fi
}

# ---- the pages ------------------------------------------------------------------------------------------------------
ds_check_list() {
  local dump rows first n=0 s l t r b h noavatar=0 nostar=0
  s=$(ds_scale)
  ds_win || { fail_with "no app window"; return 1; }
  dump=$(ds_dump) || { fail_with "no semantics dump of the list"; return 1; }
  # the last visible row is left out when the list's viewport cuts it (its box is clipped: shorter than the one before)
  rows=$(ds_rows "$dump" | awk '{ r[NR] = $0; h[NR] = $4 - $2 } END { n = NR; if (n > 1 && h[n] < 0.8 * h[n - 1]) n--; for (i = 1; i <= n; i++) print r[i] }')
  first=$(head -1 <<<"$rows" | awk -v s="$s" '{ printf "%d", $2 / s }')
  [ -z "$first" ] || [ "$first" -le 160 ] || ds_find list-first-row-depth "the first message row starts $first dp down the window (Android: about 64 dp, under the toolbar)"
  while read -r l t r b; do
    [ -n "$l" ] || continue
    n=$((n + 1)); [ $n -le 3 ] || break
    h=$(awk -v a="$t" -v z="$b" -v s="$s" 'BEGIN { printf "%d", (z - a) / s }')
    [ "$h" -ge 56 ] && [ "$h" -le 120 ] || ds_find list-row-height "row $n is $h dp tall (Android's rows are 72-96 dp)"
    [ $((r - l)) -ge $((DS_WW * 85 / 100)) ] || ds_find list-row-width "row $n is $((r - l)) of $DS_WW px wide"
    ds_disc "$l" "$t" "$r" "$b" || noavatar=$((noavatar + 1))
    awk -F'\t' -v l="$l" -v t="$t" -v r="$r" -v b="$b" -v s="$s" '$2 == "Button" && $3 >= l + (r - l) / 2 && $5 <= r + 1 && $4 >= t && $6 <= b + 1 && ($5 - $3) >= 20 * s && ($5 - $3) <= 64 * s { f = 1 } END { exit !f }' <<<"$dump" ||
      nostar=$((nostar + 1))
  done <<<"$rows"
  [ "$n" -ge 2 ] || ds_find list-rows "the INBOX list shows $n whole message rows, expected at least 2"
  [ "$noavatar" = 0 ] || ds_find list-row-avatar "$noavatar of the first 3 rows have no avatar disc in their leading 80 dp"
  [ "$nostar" = 0 ] || ds_find list-row-star "$nostar of the first 3 rows have no star button at their right end"
  ds_plain_buttons list "$dump"
}

ds_check_drawer() {
  local dump tabs n=0 noicon=0 l t r b lab
  ds_win || { fail_with "no app window"; return 1; }
  dump=$(ds_dump) || { fail_with "no semantics dump of the drawer"; return 1; }
  tabs=$(awk -F'\t' '$1 == 0 && $2 == "Tab" { print $3, $4, $5, $6, $8 }' <<<"$dump")
  grep -Eq ' Inbox [0-9]+$' <<<"$tabs" || ds_find drawer-unread-count "the drawer's Inbox entry carries no unread count"
  while read -r l t r b lab; do
    [ -n "$l" ] || continue
    case $lab in Settings | "Sync account") continue ;; esac
    n=$((n + 1))
    ds_lead_glyph "$l" "$t" "$r" "$b" || { noicon=$((noicon + 1)); log "design-structure: drawer entry without icon: $lab"; }
  done <<<"$tabs"
  [ "$n" -ge 4 ] || ds_find drawer-folders "the drawer lists $n folders, expected at least 4"
  [ "$noicon" = 0 ] || ds_find drawer-folder-icons "$noicon of $n drawer folders have no icon before their name"
  ds_drawer_order "$tabs"
}

# ds_drawer_order TABS: Thunderbird's folder order (Inbox, Outbox, the special folders, then the rest) and its tree (a
# child folder sits under its parent, shown by its own name, not as a full path beside the parent).
ds_drawer_order() {
  local names order flat
  names=$(awk '{ $1 = $2 = $3 = $4 = ""; sub(/^ +/, ""); sub(/ [0-9]+$/, ""); print }' <<<"$1" | grep -vx -e Settings -e 'Sync account')
  order=$(awk 'function special(n) { return n ~ /^(Archive|Drafts|Sent|Trash|Spam|Junk)$/ }
      NR == 1 && $0 != "Inbox" { print "the first folder is " $0 ", not Inbox"; exit }
      NR == 2 && $0 != "Outbox" { print "the second folder is " $0 ", not Outbox"; exit }
      NR > 2 && !special($0) { plain = $0 }
      NR > 2 && special($0) && plain != "" { print "the special folder " $0 " comes after " plain; exit }' <<<"$names")
  [ -z "$order" ] || ds_find drawer-folder-order "$order (Android: Inbox, Outbox, the special folders, then the rest)"
  flat=$(awk '{ n[NR] = $0 } END { for (i in n) for (j in n) if (index(n[j], n[i] ".") == 1 || index(n[j], n[i] "/") == 1) { print n[j]; exit } }' <<<"$names")
  [ -z "$flat" ] || ds_find drawer-folder-tree "the drawer lists $flat as a full path beside its parent (Android nests it under the parent)"
}

ds_check_page() { # NAME: the generic rules on whatever page is showing
  local dump
  ds_win || { fail_with "no app window"; return 1; }
  dump=$(ds_dump) || { fail_with "no semantics dump of $1"; return 1; }
  DS_CHECKED+=("$1")
  # RT_DESIGN_SHOTS=1 keeps what each check saw: design-PAGE.png and .sem in the run directory
  if [ "${RT_DESIGN_SHOTS:-0}" = 1 ]; then shot "design-$1"; sem_dump >"$RUN/design-$1.sem"; fi
  ds_plain_buttons "$1" "$dump"
}

s_design_structure() {
  DS_FINDINGS=() DS_CHECKED=(list drawer)
  goto_inbox_list || return 1
  settle_fast
  ds_check_list || return 1
  open_drawer || return 1
  ds_check_drawer || return 1
  go_inbox_from_mailbox || return 1
  # Settings and the account's settings get the generic rules (the account folder page is gone: an account opens on its Inbox)
  open_settings || return 1
  ds_check_page settings || return 1
  # the account's settings page (Android: six categories, each with an icon)
  settings_open_account "$ACCOUNT_NAME" || return 1
  settle_fast
  ds_check_page account-settings || return 1
  tap_label "" Button || return 1  # its back button, the page's one unlabelled button
  settings_leave || return 1
  goto_inbox_list || return 1
  ds_verdict
}

# ds_verdict: log the findings that known-mismatches.txt allows and any stale entry in it; fail on the rest
ds_verdict() {
  local f id known=() unknown=() k
  for f in "${DS_FINDINGS[@]}"; do
    id=${f%%	*}
    if [ -f "$DS_KNOWN" ] && grep -q "^$id[[:space:]]" "$DS_KNOWN"; then known+=("$id"); else unknown+=("$f"); fi
  done
  [ ${#known[@]} = 0 ] || log "design-structure: known mismatches still present: ${known[*]}"
  # an allowlist entry whose finding has gone is stale: say so, so it is removed with the fix that cleared it
  if [ -f "$DS_KNOWN" ]; then
    while read -r k _; do
      case $k in '' | '#'* | *:move-page) continue ;; esac  # move-page is checked in move-archive
      # an entry for a page this run did not reach says nothing either way (the page part is after the colon)
      case $k in *:*) printf '%s\n' "${DS_CHECKED[@]}" | grep -qx "${k#*:}" || continue ;; esac
      printf '%s\n' "${known[@]}" | grep -qx "$k" || log "design-structure: STALE allowlist entry $k (no longer found; remove it from design/known-mismatches.txt)"
    done <"$DS_KNOWN"
  fi
  [ ${#unknown[@]} = 0 ] || { fail_with "design mismatch: $(printf '%s; ' "${unknown[@]}" | tr '\t' ' ')"; return 1; }
}

# ds_check_move_page: the Move panel (move-archive reaches it with test data that the reader then moves, so the check
# rides on that step rather than opening and marking a message read here). Its own findings only: stale entries for the
# other pages are not reported from here, nor this page's from there.
ds_check_move_page() {
  local f id unknown=()
  DS_FINDINGS=()
  ds_check_page move-page || return 1
  for f in "${DS_FINDINGS[@]}"; do
    id=${f%%	*}
    if [ -f "$DS_KNOWN" ] && grep -q "^$id[[:space:]]" "$DS_KNOWN"; then log "design-structure: known mismatch still present: $id"; else unknown+=("$f"); fi
  done
  if [ ${#DS_FINDINGS[@]} = 0 ] && grep -q "^plain-button-list:move-page[[:space:]]" "$DS_KNOWN" 2>/dev/null; then
    log "design-structure: STALE allowlist entry plain-button-list:move-page (no longer found; remove it from design/known-mismatches.txt)"
  fi
  [ ${#unknown[@]} = 0 ] || { fail_with "design mismatch: $(printf '%s; ' "${unknown[@]}" | tr '\t' ' ')"; return 1; }
}
