# On-phone run-through

`run.sh <click-version> [--target phone|xvfb] [--steps a,b,c]` drives the Ubuntu Touch build of the app
through a real account lifecycle against a throwaway GreenMail server and checks results at the server
(and the app's own databases) rather than by eye.

Exit codes: 0 pass, 1 fail, 2 skipped (`skipped: <reason>`). A per-step PASS/FAIL summary is printed.
Failure screenshots are `FAIL-*.png` in the run dir; look, then delete them. Passing runs keep only `run.log`.

## Steps

account-setup (manual settings, every field typed), open-inbox, design-structure (the list, drawer, account page and
Settings have the structure of Thunderbird for Android's screens, with known mismatches allowlisted; see
[design/README.md](design/README.md)), read-message, reply-send and compose-send
(checked at the server's SMTP), move-archive and delete (server folder counts), search, settings-text,
restart-persists, kill-during-sync (killed mid-sync, relaunched, local and server converge, no duplicates),
new-mail-while-open (relaunched with a 5 s test-mode check interval, `MAIL_TEST_CHECK_INTERVAL_SECONDS`; a message
delivered while the app sits on the Inbox must be on screen within 30 s with nothing tapped; the app is then
relaunched without the override),
wrong-password (relaunched with the 5 s interval; the server's password is changed under the idle app with its
`password NEW` command; the "Update password" prompt must show and stay the one prompt, and the server must see no login
at all for six intervals after the refusal; the new password is then saved through the prompt's incoming server page and
a message delivered after that must reach the app with nothing tapped; the outgoing server gets the new password too,
later steps use it, and the app is relaunched without the override),
memory-ceiling (resident memory on a first launch against a ceiling, and the lifecycle log entries; below),
check-on-return (xvfb only; the account keeps the interval the setup wizard stored, its default of 15 minutes,
which the step reads and never writes; relaunched with a 20 s test-mode interval, the focus leaves for the root window,
a message is delivered and for two intervals no check starts and no login reaches the server; the focus comes back and a
check must start within 8 s and bring the message in), screen-off (xvfb only; the screen is faked by the file named in
`MAIL_TEST_SCREEN`, ScreenState.kt: launched with it off, the focused app logs `background cause=screen-off`, arms no
timer and logs in nowhere for six 5 s intervals; lit, `foreground cause=screen-on` and a check; off under the running
app, the timer is cancelled and six intervals pass quietly; lit again, a check brings the next message in),
remove-account (through the app's own flow; reports signon identities left behind), and maliit-typing (below).

## Safety

- The instance is a separate process with its own data under `/home/phablet/rt-mail`
  (`APP_ID=mail-demo.thomasredstone_mail-demo-rt_<version>`). Tom's own app and account are never touched.
- `xdrive` refuses to send any input unless the target window belongs to the pid whose cmdline contains `rt-mail`.
  Processes are stopped by pid only.
- The whole run holds `flock /home/phablet/.ut-phone-test.lock`; if another job holds it, the run skips.
- The run takes over the screen, so it only runs when the phone is idle: screen on (backlight > 0), session
  unlocked, no touch for `RT_IDLE_SECS` (default 15). Otherwise it skips (exit 2). It never wakes or unlocks.
- The server cert is generated at run time (keytool) and trusted only by the test instance; nothing secret is
  committed. GreenMail ports are 3994 (IMAPS) and 3466 (SMTPS), over the tailnet address.
- Test mode: `test-mode.env` is the single place to set the app's test-mode variables (`@HOST@` becomes the
  GreenMail address). It is read by both the phone and Xvfb launches, and turns on the app's test mode
  (`MAIL_TEST_MODE=1`, `MAIL_TEST_ALLOWED_HOSTS`): no real credential stores, no host but GreenMail.

## Gating a phone build

1. Build the click and run verify-click as now.
2. Run `run.sh <version>` BEFORE installing for Tom. The harness needs the click installed on the phone
   (`rt-launch.sh` refuses when the installed version differs), so there are two options, installing being Tom's call:
   - Install first, then run: the run-through gates whether the build stays; a fail means reinstall the previous click.
   - Better: install under a second app name / a spare device, or run `--target xvfb` on the PC against the build
     output (covers everything except phone-specific rendering and Maliit) before installing.
3. Treat exit 2 as "not tested", not a pass: retry when the phone is idle.

## Not covered

- The real Maliit keyboard. maliit-typing covers the app's side of the Maliit protocol against a fake server on the PC;
  nothing here runs the real keyboard. See "Maliit typing on the phone".
- Landscape, other screen sizes. Coordinates are dp at 392x851 and were calibrated on Xvfb; phone calibration is unverified.
- Search has only a weak oracle (screen hash changes with a query and again when cleared).

## Tools

`tools/xdrive` is a small Go XTEST driver (`go build` for amd64 and arm64, `CGO_ENABLED=0`). `run.sh` builds it
and the server into `$RT_BUILD` (default `~/build/ut-runthrough`). `test/skip-paths.sh` checks the skip paths with a fake ssh.
`test/server-idle.sh` checks that the server keeps an idle IMAP connection open past 30 s (GreenMail's default
drops it, which failed loaded syncs). `test/server-logins.sh` checks the server's `password` command and its login
counts (`authAccepted` and `authRefused` in `state.txt`), which wrong-password relies on.
Env overrides are listed at the top of `run.sh`.
`design/capture-run.sh` reuses the harness to screenshot the main screens at the phone's window size and density, for
the side-by-side comparison with Thunderbird for Android (design/README.md).

## Taps and screen state

Navigation taps are state-checked: `tap_change X Y` (lib.sh) clicks, waits for the picture to change, asks the app for a
semantics dump (it answers only from a free UI thread, after composing a frame), then waits for the picture to stop
changing. It fails in one of two ways, each with its own line:

- `NO-CHANGE`: nothing changed within 6 s of the click. The tap was swallowed or hit the wrong place.
- `SLOW`: the picture changed, but the app answered only after `TAP_SLOW_MS` (with the measured times: click to first
  change, click to answer). The tap worked, but the window sat frozen, as when a first open read the new screen's classes
  from a cold disk on the UI thread. The limit is 2000 ms: above the slowest of 280 working taps measured on the PC
  (1390 ms), below the first-open pauses it is for (lib.sh has the numbers). `RT_TAP_SLOW_MS` changes it. Phone runs
  add the ssh round trips of each poll.

Both lines end with the top-layer controls from a dump taken after the wait ("now on screen: ..."), so they say what
the screen shows, not what it showed before the tap. Each passing tap logs its two times (`tap_change X Y: changed A ms,
answered B ms`). The harness never pre-reads the app's jars: a first open pays its real cost.
`open_drawer` waits for the drawer to finish sliding in (a tap during the
slide is swallowed, which once left the drawer open and failed the next three steps).

Controls are found by label where the label is there to find. Compose Desktop on Linux publishes no accessibility tree,
so in test mode the app writes its own: `MAIL_TEST_SEMANTICS` in test-mode.env (SemanticsDump.kt) makes it answer a
request file with a dump of the merged semantics tree, one line per control with its role, bounds in window pixels,
enabled, focused and label (the format is in SemanticsDump.kt). Outside test mode the hook does not exist. Only the labels
of controls (nodes with a role, or editable fields) are written; plain text and role-less rows (where a body, subject or
sender shows) are written as `<text N chars>`, a field's own text never, and addresses become `<address>`. lib.sh:

- `tap_label LABEL [ROLE]` taps the centre of the one visible, enabled control labelled exactly LABEL in the topmost
  layer (a dialog covers the window under it), checked like `tap_change`; it fails naming why when the control is absent,
  scrolled out of view, only under a dialog, disabled, or ambiguous (listing the matches), and on `NO-CHANGE` or `SLOW`
  names the control it tapped.
- `wait_label SECS LABEL [ROLE]` waits for such a control (`sem_wait` is the quiet form for a caller that reports
  itself); `label_focused LABEL [ROLE]` checks it has keyboard focus. A LABEL ending in `*` matches by prefix, for
  labels that carry a value ("Inbox 7", "Theme Use system default", "Account name RT Account").
- `app_ready SECS` waits after a (re)launch until the app answers a dump, which it does only after composing a frame.
- `select_all` sends ctrl+a to the focused field and waits until the dump says its whole text is selected (or it is
  empty) before anything is typed. A text field handles each key against the value it was last composed with, so keys
  that reach a busy app within one frame of ctrl+a went in at the caret, next to the old text (the wrong-password step's
  "LOGIN failed" on Next, and an account set up with user name `test@greenmail.tetestst`). `field_set` and every ctrl+a in
  the scenario go through it.
- `field_set LABEL VALUE` taps the text field labelled LABEL, waits until the dump says it has focus, `select_all`s (a
  prefilled value is replaced), types VALUE, and waits until the dump says the field holds text with the caret after it
  (selection `part`), so the next action cannot overtake the keys. `select_pick LIST ITEM` opens the drop-down list
  labelled LIST (role `DropdownList`), taps its option ITEM (options are buttons, checked to be in the popup), and waits
  for the popup to close.
- `sem_find` / `sem_dump` underneath. Taps go to xdrive as fractions of the window, so the same call works at scale 1
  (xvfb) and 2.5 (phone).

Every navigation step checks that the page it asked for arrived, by a control only that page has:
`open_drawer` (the drawer's `Settings` tab is in view), `goto_inbox_list` from whichever page the app is on (an
account opens on its Inbox, as in Thunderbird, and a sent message closes the composer back to its mailbox; or the
drawer's `Inbox*` tab, after `leave_reader` has tapped the reader's `Navigate up` arrow until `Open navigation` is
back), `on_inbox_list` (the app bar's `Sort by…` and message rows, no reader `Delete`, drawer closed),
`open_settings` (a `Theme*` row), `settings_open_account NAME` (scrolls to the account row, then waits for
`Name, colour and avatar`), `settings_leave`, and `sync_inbox` (once the list's `Sort by…` is enabled, the overflow's
`Sync folder` by `list_overflow`; the sort button is disabled while an operation runs, so it is the list's idle signal, and
the reader's `Navigate up` arrow is in `reader_busy_over`). remove-account goes Settings, the account, `Reading mail`, its overflow
button, the menu's one item `Remove account` (checked to be in a popup), and `OK` (checked to be in a dialog). Buttons that are disabled while the app is busy are waited for,
not tapped: a tap on them is dropped. The drawer's folder entries still do nothing while the app is busy, so
`go_inbox_from_mailbox` checks the list arrived and opens the drawer again if not.

By label as well: reader `Move message` (an entry of the app bar's `More options` menu; the Move panel is recognised
by its `Find folder` field), the move panel's `Archive` and `Move`, the reader's app bar icons `Delete` and `Mark read`,
the sender row's `Reply` icon, and `Sync queued changes` (on the local-changes banner), the list's search: the app bar's `Search`, the search bar's `Search` field (checked to
have focus) and `Search` button, and the results page's `Clear search` arrow; the list's floating `Write message`,
the app bar's `Send` (then the composer must close itself), the `To`, `Cc`, `Bcc`, `Subject` and `Message` fields and
the To row's `Cc/Bcc`, the reply composer's `Remove quoted text`, the profile's `Account name*` row,
`dialog_field_focused` (the dialog's one text field has focus), and in maliit-typing `Set up account`, the search field,
compose and the settings path.

account-setup is by label throughout: `Get started`, the `Email address` field, `Next` (waited for while it is disabled,
then the next page's own control: `setup_next`), the `Configuration not found` result (a button: "Configure
manually"), the server pages' `Server`, `Port`, `Username` and `Password` fields (`Server*` and so on on the outgoing
page, which is told from the incoming one by the incoming page's `Protocol` list), the `Trash folder` and
`Archive folder` lists and their `Trash` and `Archive` options, the display options' `Account name`, `Your name*` and
`Email signature`, the sync options' `Check frequency` list, and the new account's Inbox (its app bar's `Sort by…`).
There is no fixed sleep in it: the database checks wait for their rows.

By their place in the dump, because they have no label: message rows (a row is a role-less clickable, so its text is
withheld; and it would merge sender, subject and date anyway): `list_row_find N` takes the Nth role-less clickable below
the app bar's `Sort by…`, wherever status lines have pushed the list. Menu items (bolt's `DropdownMenuBox`) are buttons
labelled with their text, so the list overflow's `Sync folder` and `Mark All Read` and remove-account's `Remove account`
are tapped by label. The reader's
app bar overflow is the same menu, so `Move message` is tapped by label in its popup layer.

`on_message_list` finds a message row in the dump (`list_row_find 1`), not ink at a fixed height.

Still by coordinate or pixel: the back arrows of Settings and the account page and the overflow button of the account
sub-pages (shared icon buttons with no content description; each is the one unlabelled button on its page, found as
label ""); the reader's header taps; and maliit-typing's account setup, compose fields and field taps (the keyboard path
checks each field through the keyboard probe).
A failed run keeps the instance's `app.log` in the run directory.

## first-open.sh: the first open of a screen

The first time a screen opens in a process, Compose loads its classes on the UI thread, each read from the app's jars;
with the jars out of the page cache and the disk busy that froze the window for seconds. The app now loads those classes
on a background thread once start-up settles (FirstOpenWarmup.kt, list in `first-open-classes.txt`). `first-open.sh` is
a scenario (`RT_SCENARIO=$PWD/first-open.sh`, Xvfb) that relaunches the app for each timed first open, drops its jars
from the page cache, taps, and writes one line per tap to `first-open.tsv` (tap outcome, feedback, answer and open
times, memory); its header lists the settings. To regenerate the class list after screens change, run it with
`FO_CLASSLOG=1` over the screens and pass the `loaded-after-tap.txt` files to `scripts/first-open-classes.sh`.

The account setup wizard has its own list, `account-setup-classes.txt`, loaded only while the app has no account (the
welcome page, or the Mailboxes page offering "Set up account"): it opens once per account, so everyone else keeps that
memory. `FO_SCREENS=setup` times its first open the way a full run reaches it in maliit-typing (Remove account, then
"Set up account"), then goes through the wizard again so that the next round has an account; regenerate that list with
`scripts/first-open-classes.sh --setup`.

## memory-ceiling: resident memory on a first launch

Xvfb only (it skips on the phone). The app is stopped and relaunched as a first launch after an install: the phone's
JVM options are read from `packaging/launch.sh` (`-XX:+UseSerialGC -XX:-ShrinkHeapInSteps`) and given with
`-XX:+RecordDynamicDumpInfo -Xshare:auto` and `MAIL_CDS_DUMP_TO`, so the app dumps its class data archive 45 s after
launch as it does on the phone; `-XX:MaxRAM=5632m -XX:ActiveProcessorCount=8` size the heap and thread pools as on the
FP4; java is JDK 21 (`RT_MEMORY_JAVA_HOME`), the phone's version. Not mirrored: the phone's jlink arm64 runtime and
its hybris GL (on Xvfb Skiko draws in software and maps Mesa, about 50 MiB of file-backed pages the phone does not
have), so the PC's numbers are not the phone's; they move together.

Forty messages are delivered, then resident memory (VmRSS) and its peak (VmHWM) are sampled after the sync, after
scrolling the list, once the archive is written (`archived`), after opening two messages and going back (`opened`),
and at two minutes (`t120`, when the phone's reading was taken). `synced` and `scrolled` are logged but not judged:
they fall before the dump, and what the ceiling is for is what the dump leaves behind. The step fails when
`archived`, `opened` or `t120` is over `RT_MEMORY_CEILING_MIB` (default 470), or the peak by two minutes is over
`RT_MEMORY_HWM_CEILING_MIB` (default 600).

How they were set, on the fixed build (native heap trimmed after the dump): judged samples 360–398 MiB over four
first launches with the step run alone or the sequence run by hand, and 383–439 MiB in five full runs, where the step
comes after the others and the account holds more mail; peak 466–533 MiB, reached during the dump itself (about
3 s). Without the trim (0.1.98 to 0.1.101) the highest judged sample is 493 MiB with the step run alone (0.1.101), and
t120 506–520 MiB in the five first launches run by hand; in a full run it would be higher still, as the fixed build's
is. The RSS ceiling (set at 470 MiB, the highest of the first three full runs plus 37) is 31 MiB over the highest:
a full run has to land further above the highest seen than the spread between full runs (29 MiB, 410–439 at `opened`)
to fail, and the regressed build run alone is already 23 MiB over it. The peak cannot tell the two builds
apart (the dump peaks the same with or without the trim); its ceiling, the highest seen plus 67 MiB, catches a larger
transient.
Mutation check: the 0.1.101 build (`RT_APP_BIN=...`) fails the step (resident memory 493 MiB at `opened`, over the
ceiling; it was run against 450 MiB, and 493 is over 470 too).

Then the lifecycle entries of `sync-diagnostics.log`, for the window signals Xvfb can give: focus moved to the root
window (as Mir's Xwayland window manager does when another app takes the screen) must log `background
cause=focus-lost` and a `background-release` entry that freed memory; focus given back with `xdrive takefocus`
(WM_TAKE_FOCUS, as a window manager gives it; AWT ignores a bare X focus change) logs `foreground cause=focus-gained`;
`xdrive wmstate 3` and `wmstate 1` (WM_STATE Iconic and Normal, typed WM_STATE as Mir writes it, the window staying
mapped) log `background cause=iconified` and `foreground cause=deiconified`. An `alive` entry must have been written
at launch, and SIGTERM must log `exit cause=sigterm`. Only the phone can show what it really sends: whether the screen
going off moves focus, the SIGSTOP lomiri-app-launch sends 1.5 s after an app leaves the screen, and a system suspend
(the app's unit tests cover its handling of the last two).

## maliit-typing: the on-screen keyboard path

Every other step types with X key events, which reach a text field through the hardware-keyboard path. On the phone
the keyboard is Maliit, reached over D-Bus, and two faults lived only there (the To field never asked for the
keyboard; preedit updates repeated the letters before them). `maliit-typing` drives that path on `--target xvfb`.

What runs: `run.sh` starts a private `dbus-daemon --session` (a short directory under `/tmp`, removed on exit; the
real session bus is never touched) and `maliit/main.go`, a fake Maliit server. The app is pointed at that bus with
`DBUS_SESSION_BUS_ADDRESS` and asks for the Maliit path with `MAIL_TEST_MALIIT=1` (honoured only in test mode, so
only by this harness). Set `RT_MALIIT=0` to run without it; the step then fails (there is no keyboard to drive).

The protocol, as the app speaks it (`MaliitKeyboard.kt`): it reads `org.maliit.Server.Address.address` from
`org.maliit.server` at `/org/maliit/server/address` on the session bus, then opens a peer-to-peer D-Bus connection to that
address (SASL EXTERNAL, no `Hello`). It exports `com.meego.inputmethod.inputcontext1` at
`/com/meego/inputmethod/inputcontext` (`commitString`, `updatePreedit`, `keyEvent`, `updateInputMethodArea`,
`notifyImInitiatedHiding`) and calls `com.meego.inputmethod.uiserver1` at `/com/meego/inputmethod/uiserver1`
(`reset`, `activateContext`, `updateWidgetInformation`, `showInputMethod`, `hideInputMethod`). The fake serves the
address property and the peer socket, answers every uiserver1 call, writes each one to `$RUN/maliit-calls.log`, and
takes commands on a control socket (`maliitfake ctl SOCK preedit|commit TEXT|backspace|enter|area X Y W H|imhide`).

For every field the run-through reaches the step checks that
- the app asked for the keyboard when the field was tapped (`showInputMethod`, with `hiddenText=true` for password and
  number fields, as the app sends it) and released it when focus went elsewhere (`hideInputMethod`);
- the text is there exactly once after preedit chunks then a commit, a whole-word commit (what a swipe sends), backspace
  and Enter. The field's text comes from the app's keyboard probe (`MAIL_TEST_KEYBOARD_PROBE`, test mode only:
  the value the field reports to its input session after each edit), not from a screenshot. What ends up in the
  database (account address, names, servers) or in the sent message (subject, body, recipients at the server) is
  checked there too.

Fields: the account wizard (email, IMAP server/port/user/password, SMTP server/port/user/password, account name, your
name, signature), the inbox search, in the composer To, Cc, Bcc, Subject and the body (then sent: the server must hold
the subject, body once, and one copy each for To, Cc and Bcc), and the settings dialog's account name. The step runs
last, from a removed account, and also on its own: `run.sh VERSION --target xvfb --steps maliit-typing`.

How a field is left, and what each leaves the keyboard doing (all asserted): a single-line field is released by Enter (the
app clears focus on Done); a recipient field keeps the input and the keyboard after Enter (for the next recipient), and
tapping the next field then starts a new input session without a new `showInputMethod`, as the keyboard is already up;
a multi-line field keeps focus on Enter, so it is left by going on (Next, Send); a field in a dialog ignores Enter and is
left with Accept. Tapping blank space does not clear focus in this app. The keyboard probe does not report Enter on a
single-line field (it is an IME action, not an edit), so a recipient chip is checked through the sent message.

Machine load: the hub says "Working" while it finds folders, and on a loaded PC taps land early, so the step waits for
the folder list in the database and for the screen to settle before tapping a field that is not focused. It never
retries a tap: a tap that does not open the keyboard is the failure this step exists to catch.

Known gaps against real Maliit: the fake sends what a keyboard sends but is not one. It has no predictive engine, so no
preedit-backspace behaviour, no autocorrect and no surrounding-text round trip; it replies to every call; it does not
check the SASL uid; the app ignores the replacement range and cursor arguments of `commitString`, so they are always 0.
The peer connection is dbus-java on the app's side and a hand-written SASL and message loop (godbus for the messages) on the
fake's, not libdbus or Qt as in Maliit.

### Maliit typing on the phone (follow-up, not done)

The same assertions, with the real keyboard: run the step with the fake's commands replaced by touch injection on the
on-screen keys (`/dev/uinput` touch device, key positions read from the keyboard's layout or found once by screenshot),
and the calls log replaced by the app's own record. The app's probe (`MAIL_TEST_KEYBOARD_PROBE`) works on the phone in
test mode too, so the exactly-once check carries over unchanged. Do it only with the screen on, the phone unlocked and
idle, on a spare app name or after the click is installed as in "Gating a phone build"; never mid-use.
