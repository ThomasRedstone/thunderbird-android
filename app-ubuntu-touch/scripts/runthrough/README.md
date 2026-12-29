# On-phone run-through

`run.sh <click-version> [--target phone|xvfb] [--steps a,b,c]` drives the Ubuntu Touch build of the app
through a real account lifecycle against a throwaway GreenMail server and checks results at the server
(and the app's own databases) rather than by eye.

Exit codes: 0 pass, 1 fail, 2 skipped (`skipped: <reason>`). A per-step PASS/FAIL summary is printed.
Failure screenshots are `FAIL-*.png` in the run dir; look, then delete them. Passing runs keep only `run.log`.

## Steps

account-setup (manual settings, every field typed), open-inbox, read-message, reply-send and compose-send
(checked at the server's SMTP), move-archive and delete (server folder counts), search, settings-text,
restart-persists, kill-during-sync (killed mid-sync, relaunched, local and server converge, no duplicates),
remove-account (through the app's own flow; reports signon identities left behind).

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

- On-screen keyboard (Maliit): X key events reach text fields by the hardware-keyboard path. Real coverage needs
  touch injection through `/dev/uinput`; not implemented.
- Landscape, other screen sizes. Coordinates are dp at 392x851 and were calibrated on Xvfb; phone calibration is unverified.
- Search has only a weak oracle (screen hash changes with a query and again when cleared).

## Tools

`tools/xdrive` is a small Go XTEST driver (`go build` for amd64 and arm64, `CGO_ENABLED=0`). `run.sh` builds it
and the server into `$RT_BUILD` (default `~/build/ut-runthrough`). `test/skip-paths.sh` checks the skip paths with a fake ssh.
Env overrides are listed at the top of `run.sh`.

## Taps and screen state

Coordinates are fixed, but navigation taps are state-checked: `tap_change X Y` (lib.sh) clicks, waits for the picture to
change, then for it to stop changing, and fails when nothing changed; `open_drawer` waits for the drawer to finish
sliding in (a tap during the slide is swallowed, which once left the drawer open and failed the next three steps).
`require_list` / `drawer_is_open` read one pixel next to the drawer (`xdrive pixel X Y`; calibrated for the dark theme)
so a stuck drawer fails the step that finds it, naming the cause. Controls are not yet found by accessibility name or
test tag: Compose Desktop on Linux publishes no accessibility tree, so that needs an app-side hook (in test mode, dump the
semantics tree with bounds to a file or socket) and an `xdrive tap-tag NAME` that reads it.
A failed run keeps the instance's `app.log` in the run directory.
