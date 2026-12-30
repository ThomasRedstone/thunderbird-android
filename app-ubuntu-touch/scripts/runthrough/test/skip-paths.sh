#!/bin/bash
# Proves run.sh exits 2 with a "skipped:" message for each reason it must not touch the phone.
HERE=$(cd "$(dirname "$0")" && pwd)
rc=0
check() { # check "label" "expected text" VAR=val ...
  local label=$1 want=$2 out code
  shift 2
  out=$(env RT_SSH="$HERE/fake-phone.sh" RT_IDLE_SECS=1 "$@" "$HERE/../run.sh" 9.9.9 2>&1)
  code=$?
  if [ "$code" = 2 ] && grep -q "skipped: .*$want" <<<"$out"; then echo "ok    $label"; else echo "FAIL  $label (exit $code): $out"; rc=1; fi
}
check "lock held elsewhere" "lock is held" FAKE_LOCK=busy FAKE_BRIGHTNESS=700
check "screen off" "screen is off" FAKE_BRIGHTNESS=0
check "session locked" "locked" FAKE_BRIGHTNESS=700 FAKE_LOCKED=yes
check "touch input seen" "in use" FAKE_BRIGHTNESS=700 FAKE_TOUCH=1
exit $rc
