#!/bin/sh
# Stops the running Mail (click mail-demo.thomasredstone) cleanly, so an install never leaves the old version running
# beside the new one on the same data directory. Runs ON THE PHONE as the user that runs the app (phablet), e.g.
#
#   ssh phablet@<phone> sh -s < app-ubuntu-touch/packaging/stop-running.sh
#
# then install the click. The app holds an OS lock on <data>/instance.lock for as long as it runs and writes its pid
# into that file. This script stops that pid only if the kernel says that pid holds the lock (/proc/locks) and the
# process is the app's own java running from the click directory. It sends SIGTERM (the app saves open drafts and
# closes its stores) and waits up to 20 s for the lock to be released. It never sends SIGKILL and never matches
# processes by name.
#
# Exit status: 0 not running or stopped; 1 still running after the wait; 2 refused (the lock holder is not the app).
set -u

APP=mail-demo.thomasredstone
CLICK_ROOT=/opt/click.ubuntu.com/$APP
WAIT_SECONDS=20
# Tests point the click directory at a scratch tree; only together with MAIL_TEST_MODE=1.
if [ "${MAIL_TEST_MODE:-}" = 1 ] && [ -n "${MAIL_DEMO_CLICK_ROOT:-}" ]; then
    CLICK_ROOT=$MAIL_DEMO_CLICK_ROOT
fi

say() {
    echo "stop-running: $*"
}

: "${HOME:?HOME is required}"
case "${XDG_DATA_HOME:-}" in
    /*) DATA_HOME=$XDG_DATA_HOME ;;
    *) DATA_HOME=$HOME/.local/share ;;
esac
LOCK=$DATA_HOME/$APP/instance.lock

if [ ! -f "$LOCK" ]; then
    say "not running (no $LOCK)"
    exit 0
fi
INODE=$(stat -c %i -- "$LOCK") || exit 2

# The pids that hold a lock on the lock file, from the kernel. Lines are "N: POSIX ADVISORY WRITE <pid>
# <maj>:<min>:<inode> <start> <end>"; waiters ("N: -> POSIX ...") hold nothing and are skipped.
holders() {
    awk -v inode="$INODE" '
        $2 == "->" { next }
        {
            for (i = 2; i <= NF; i++) {
                n = split($i, part, ":")
                if (n == 3 && part[3] == inode) { print $(i - 1); break }
            }
        }' /proc/locks
}

HELD=$(holders | tr '\n' ' ')
if [ -z "${HELD% }" ]; then
    say "not running (the lock is free; any pid in $LOCK is stale)"
    exit 0
fi

PID=$(sed -n 's/^pid=\([0-9][0-9]*\)$/\1/p' "$LOCK" | head -n 1)
if [ -z "$PID" ]; then
    say "refused: the lock is held (pid $HELD) but $LOCK names no pid"
    exit 2
fi
case " $HELD " in
    *" $PID "*) ;;
    *)
        say "refused: $LOCK names pid $PID but the lock is held by pid $HELD"
        exit 2
        ;;
esac

# The holder must be the app: java started as launch.sh starts it, from a version directory of the click.
COMM=$(cat "/proc/$PID/comm" 2>/dev/null) || COMM=
ARGV0=$(tr '\0' '\n' < "/proc/$PID/cmdline" 2>/dev/null | head -n 1) || ARGV0=
CWD=$(readlink "/proc/$PID/cwd" 2>/dev/null) || CWD=
CWD=${CWD% (deleted)}
if [ "$COMM" != java ] || [ "$ARGV0" != ./mail-demo/lib/runtime/bin/java ]; then
    say "refused: pid $PID holds the lock but is not the app's java (comm '$COMM', argv0 '$ARGV0')"
    exit 2
fi
case "$CWD" in
    "$CLICK_ROOT"/?*) ;;
    *)
        say "refused: pid $PID runs from '$CWD', not from $CLICK_ROOT/"
        exit 2
        ;;
esac

VERSION=${CWD#"$CLICK_ROOT"/}
say "stopping pid $PID (version ${VERSION%%/*}) with SIGTERM"
if ! kill -TERM "$PID" 2>/dev/null; then
    if [ -z "$(holders)" ]; then
        say "pid $PID exited before the signal; not running"
        exit 0
    fi
    say "could not signal pid $PID"
    exit 1
fi

# Half-second polls of the lock itself: it is released only once the stores are closed or the process is gone.
ticks=0
while [ "$ticks" -lt $((WAIT_SECONDS * 2)) ]; do
    if [ -z "$(holders)" ]; then
        say "stopped pid $PID; the lock is free after about $((ticks / 2)) s"
        exit 0
    fi
    sleep 0.5
    ticks=$((ticks + 1))
done
say "pid $PID still holds the lock after $WAIT_SECONDS s; not killed. Look at it, or force it with: kill -KILL $PID"
exit 1
