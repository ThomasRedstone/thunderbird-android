#!/bin/bash
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
TEMP=$(mktemp -d)
trap 'rm -rf "$TEMP"' EXIT
mkdir -p "$TEMP/0.1.94/mail-demo/lib/runtime/bin" "$TEMP/home with spaces"
cp "$HERE/launch.sh" "$TEMP/0.1.94/launch.sh"
cat > "$TEMP/0.1.94/mail-demo/lib/runtime/bin/java" <<'JAVA'
#!/bin/sh
set -eu
printf '%s\n' "$DISPLAY" "$TMPDIR" "$APP_ID" "$@" > "$HOME/launcher-result"
JAVA
chmod +x "$TEMP/0.1.94/mail-demo/lib/runtime/bin/java"
APP_ID=mail-demo.thomasredstone_mail-demo_test PATH=/nonexistent HOME="$TEMP/home with spaces" DISPLAY=:87 XDG_CACHE_HOME="$TEMP/cache with spaces" \
    "$TEMP/0.1.94/launch.sh" 'argument with spaces'
EXPECTED="$TEMP/cache with spaces/mail-demo.thomasredstone/tmp"
grep -Fx 'mail-demo.thomasredstone_mail-demo_test' "$TEMP/home with spaces/launcher-result"
grep -Fx ':87' "$TEMP/home with spaces/launcher-result"
grep -Fx -- "-Djava.io.tmpdir=$EXPECTED" "$TEMP/home with spaces/launcher-result"
grep -Fx -- "-Dskiko.data.path=$EXPECTED/skiko" "$TEMP/home with spaces/launcher-result"
grep -Fx 'argument with spaces' "$TEMP/home with spaces/launcher-result"
grep -Fx -- '-XX:+UseSerialGC' "$TEMP/home with spaces/launcher-result"
grep -Fx -- '-XX:-ShrinkHeapInSteps' "$TEMP/home with spaces/launcher-result"
if grep -F -- 'TieredStopAtLevel' "$TEMP/home with spaces/launcher-result"; then echo 'C1-only must stay off until timed on the phone' >&2; exit 1; fi
echo 'Launcher preserves DISPLAY, confined paths and argument boundaries'

# Class data archive. The fake JVM behaves as HotSpot does: it refuses +RecordDynamicDumpInfo while SharedArchiveFile
# names an existing archive (what stopped 0.1.93 starting after the update). It records what the app would be asked.
mkdir -p "$TEMP/0.1.94/mail-demo/lib/app"
: > "$TEMP/0.1.94/mail-demo/lib/app/mail-demo.jar"
cat > "$TEMP/0.1.94/mail-demo/lib/runtime/bin/java" <<'JAVA'
#!/bin/sh
record=; archive=
for argument in "$@"; do
    case "$argument" in
        -XX:+RecordDynamicDumpInfo) record=on ;;
        -XX:-RecordDynamicDumpInfo) record=off ;;
        -XX:SharedArchiveFile=*) archive=${argument#-XX:SharedArchiveFile=} ;;
    esac
done
if [ "$record" = on ] && [ -f "$archive" ]; then
    echo "-XX:+RecordDynamicDumpInfo is unsupported when a dynamic CDS archive is specified in -XX:SharedArchiveFile: $archive" >&2
    exit 1
fi
printf 'record=%s archive=%s dump_to=%s\n' "$record" "$archive" "${MAIL_CDS_DUMP_TO:-}" > "$HOME/cds-result"
JAVA
chmod +x "$TEMP/0.1.94/mail-demo/lib/runtime/bin/java"
launch() {
    rm -f "$TEMP/home with spaces/cds-result"
    APP_ID=mail-demo.thomasredstone_mail-demo_test PATH=/nonexistent HOME="$TEMP/home with spaces" DISPLAY=:87 \
        XDG_CACHE_HOME="$TEMP/cache with spaces" "$TEMP/0.1.94/launch.sh"
}
# Click installs each version in a directory named after it; the archive is per version.
ARCHIVE="$TEMP/cache with spaces/mail-demo.thomasredstone/mail-demo-0.1.94.jsa"
PREVIOUS="$TEMP/cache with spaces/mail-demo.thomasredstone/mail-demo.jsa"
mkdir -p "$TEMP/cache with spaces/mail-demo.thomasredstone"
fail() { echo "$1" >&2; exit 1; }

rm -f "$ARCHIVE"
launch || fail 'did not start without an archive'
grep -Fx "record=on archive= dump_to=$ARCHIVE" "$TEMP/home with spaces/cds-result" > /dev/null || fail 'missing archive: no dump asked for'

echo archive > "$ARCHIVE"; touch -d '2000-01-01' "$TEMP/0.1.94/mail-demo/lib/app/mail-demo.jar"
launch || fail 'did not start with a current archive'
grep -Fx "record=off archive=$ARCHIVE dump_to=" "$TEMP/home with spaces/cds-result" > /dev/null || fail 'current archive: dump asked for again'
[ -f "$ARCHIVE" ] || fail 'current archive was removed'

touch -d '2000-01-01' "$ARCHIVE"; touch "$TEMP/0.1.94/mail-demo/lib/app/mail-demo.jar"
launch || fail 'did not start after an update left a stale archive'
grep -Fx "record=on archive= dump_to=$ARCHIVE" "$TEMP/home with spaces/cds-result" > /dev/null || fail 'stale archive: no dump asked for'

# What 0.1.94 met on the phone: click keeps the packaged file times, so the previous version's archive, written when
# that version stopped, was newer than the new jar. HotSpot rejects it, and it must not stand in for this version's.
rm -f "$ARCHIVE"; touch -d '2000-01-01' "$TEMP/0.1.94/mail-demo/lib/app/mail-demo.jar"; echo archive > "$PREVIOUS"
launch || fail "did not start beside the previous version's archive"
grep -Fx "record=on archive= dump_to=$ARCHIVE" "$TEMP/home with spaces/cds-result" > /dev/null ||
    fail "previous version's archive taken as current"
if grep -q bin/jcmd "$HERE/launch.sh"; then fail 'jcmd cannot attach under click confinement; the app dumps the archive itself'; fi
echo "Launcher starts with a missing, current, stale or previous version's class-data archive and asks the app to dump only when needed"
