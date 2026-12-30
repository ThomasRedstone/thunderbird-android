#!/bin/bash
# Stand-in for "ssh phone" so the skip paths of run.sh can be exercised without touching a phone.
#   RT_SSH=$PWD/test/fake-phone.sh FAKE_BRIGHTNESS=0 ./run.sh 1.2.3   -> skipped: screen is off
# Only the preflight commands are answered; anything else succeeds silently. Never combine with a passing
# preflight: the later steps would use the real scp address.
cmd="$*"
case $cmd in
  *"flock -n"*) if [ "${FAKE_LOCK:-free}" = busy ]; then echo busy; else echo held; cat >/dev/null; fi ;;
  *"cat /sys/class/backlight"*) echo "${FAKE_BRIGHTNESS:-0}" ;;
  *loginctl*) echo "LockedHint=${FAKE_LOCKED:-no}" ;;
  */proc/bus/input/devices*) echo event2 ;;
  *"head -c 1 /dev/input"*) [ "${FAKE_TOUCH:-0}" = 1 ] && exit 0 || exit 124 ;;
  *) : ;;
esac
