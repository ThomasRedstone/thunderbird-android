#!/usr/bin/env bash
# Runs the design capture (design/capture.sh) through a run-through runner, with the phone's window and density:
#   design/capture-run.sh [RUNNER ARGS...]     default runner: bash run.sh 0.0.0-design --target xvfb
# e.g. design/capture-run.sh ~/scratch/<dir>/go.sh design-before (a wrapper that calls run.sh; the environment passes through).
# The Xvfb screen is the Fairphone 4's app area (1080x2340 less its 80 px status bar). RT_PHONE_MODE=1 starts the app with
# an APP_ID, so it takes its Ubuntu Touch paths: the phone's UI density (UiDensity.kt FAIRPHONE_4) and a window the size of
# the screen. xdrive's dp coordinates follow the same density, read from UiDensity.kt so the capture keeps working when it changes.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
main=$here/../../../src/main/kotlin/net/thunderbird/app/ubuntutouch/UiDensity.kt
density=$(sed -n 's/.*FAIRPHONE_4 *= *\([0-9.]*\)f.*/\1/p' "$main" | head -1)
[ -n "$density" ] || { echo "cannot read FAIRPHONE_4 from $main" >&2; exit 2; }
export RT_SCENARIO=$here/capture.sh RT_PHONE_MODE=1 RT_SERVER_SEED=design RT_ACCOUNT_NAME="Test Account"
export RT_XVFB_SCREEN=${RT_XVFB_SCREEN:-1080x2260} RT_WINDOW=${RT_WINDOW:-1080x2260} RT_WINDOW_X=0 RT_WINDOW_Y=0
export RT_XD_SCALE=${RT_XD_SCALE:-$density}
# the phone (and the Android reference) use the dark theme; MAIL_THEME reaches the app through the runner's environment
export MAIL_THEME=${MAIL_THEME:-dark}
echo "design capture at density $RT_XD_SCALE, screen $RT_XVFB_SCREEN" >&2
if [ $# = 0 ]; then cd "$here/.." && exec bash run.sh 0.0.0-design --target xvfb; fi
exec "$@"
