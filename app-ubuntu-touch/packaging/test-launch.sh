#!/bin/bash
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
TEMP=$(mktemp -d)
trap 'rm -rf "$TEMP"' EXIT
mkdir -p "$TEMP/app/mail-demo/lib/runtime/bin" "$TEMP/home with spaces"
cp "$HERE/launch.sh" "$TEMP/app/launch.sh"
cat > "$TEMP/app/mail-demo/lib/runtime/bin/java" <<'JAVA'
#!/bin/sh
set -eu
printf '%s\n' "$DISPLAY" "$TMPDIR" "$APP_ID" "$@" > "$HOME/launcher-result"
JAVA
chmod +x "$TEMP/app/mail-demo/lib/runtime/bin/java"
APP_ID=mail-demo.thomasredstone_mail-demo_test PATH=/nonexistent HOME="$TEMP/home with spaces" DISPLAY=:87 XDG_CACHE_HOME="$TEMP/cache with spaces" \
    "$TEMP/app/launch.sh" 'argument with spaces'
EXPECTED="$TEMP/cache with spaces/mail-demo.thomasredstone/tmp"
grep -Fx 'mail-demo.thomasredstone_mail-demo_test' "$TEMP/home with spaces/launcher-result"
grep -Fx ':87' "$TEMP/home with spaces/launcher-result"
grep -Fx -- "-Djava.io.tmpdir=$EXPECTED" "$TEMP/home with spaces/launcher-result"
grep -Fx -- "-Dskiko.data.path=$EXPECTED/skiko" "$TEMP/home with spaces/launcher-result"
grep -Fx -- "-XX:SharedArchiveFile=$TEMP/cache with spaces/mail-demo.thomasredstone/mail-demo.jsa" "$TEMP/home with spaces/launcher-result"
grep -Fx 'argument with spaces' "$TEMP/home with spaces/launcher-result"
grep -Fx -- '-XX:+UseSerialGC' "$TEMP/home with spaces/launcher-result"
if grep -F -- 'TieredStopAtLevel' "$TEMP/home with spaces/launcher-result"; then echo 'C1-only must stay off until timed on the phone' >&2; exit 1; fi
echo 'Launcher preserves DISPLAY, confined paths and argument boundaries'

# The archive is dumped from the running JVM when it is missing, and left alone when it is newer than the jar.
mkdir -p "$TEMP/app/mail-demo/lib/app"
: > "$TEMP/app/mail-demo/lib/app/mail-demo.jar"
cat > "$TEMP/app/mail-demo/lib/runtime/bin/java" <<'JAVA'
#!/bin/sh
/bin/sleep 3
JAVA
cat > "$TEMP/app/mail-demo/lib/runtime/bin/jcmd" <<'JCMD'
#!/bin/sh
printf '%s\n' "$@" >> "$HOME/jcmd-calls"
[ "$2" = VM.cds ] && : > "$4"
JCMD
chmod +x "$TEMP/app/mail-demo/lib/runtime/bin/java" "$TEMP/app/mail-demo/lib/runtime/bin/jcmd"
refresh() {
    APP_ID=mail-demo.thomasredstone_mail-demo_test HOME="$TEMP/home with spaces" DISPLAY=:87 MAIL_CDS_REFRESH_DELAY=0 \
        XDG_CACHE_HOME="$TEMP/cache with spaces" "$TEMP/app/launch.sh"
}
ARCHIVE="$TEMP/cache with spaces/mail-demo.thomasredstone/mail-demo.jsa"
rm -f "$TEMP/home with spaces/jcmd-calls"; mkdir -p "$TEMP/cache with spaces/mail-demo.thomasredstone"
refresh
[ -f "$ARCHIVE" ] || { echo 'missing archive was not dumped' >&2; exit 1; }
[ "$(grep -c '^VM.cds$' "$TEMP/home with spaces/jcmd-calls")" = 1 ]
grep -Fx dynamic_dump "$TEMP/home with spaces/jcmd-calls"
ls "$TEMP/cache with spaces/mail-demo.thomasredstone" | grep -v '\.new$' > /dev/null
if ls "$TEMP/cache with spaces/mail-demo.thomasredstone" | grep -q '\.new$'; then echo 'temporary archive left behind' >&2; exit 1; fi
touch -d '2000-01-01' "$TEMP/app/mail-demo/lib/app/mail-demo.jar"
refresh
[ "$(grep -c '^VM.cds$' "$TEMP/home with spaces/jcmd-calls")" = 1 ] || { echo 'current archive was dumped again' >&2; exit 1; }
touch "$TEMP/app/mail-demo/lib/app/mail-demo.jar"
refresh
[ "$(grep -c '^VM.cds$' "$TEMP/home with spaces/jcmd-calls")" = 2 ] || { echo 'stale archive was not dumped again' >&2; exit 1; }
echo 'Launcher refreshes a missing or stale class-data archive once'
