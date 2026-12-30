#!/bin/sh
set -eu
MAIL_DEMO_CACHE_ID=mail-demo.thomasredstone
# Click supplies HOME; use the application's confined cache, including AWT/Skiko extraction.
: "${HOME:?HOME is required}"
export XDG_CACHE_HOME="${XDG_CACHE_HOME:-$HOME/.cache}"
export XDG_DATA_HOME="${XDG_DATA_HOME:-$HOME/.local/share}"
export TMPDIR="$XDG_CACHE_HOME/$MAIL_DEMO_CACHE_ID/tmp"
# Java creates this directory before loading AWT or parsing MIME bodies.
# Lomiri does not always set DISPLAY for Click-launched Xwayland clients.
if [ -z "${DISPLAY:-}" ]; then
    for socket in /tmp/.X11-unix/X[0-9]*; do
        [ -S "$socket" ] || continue
        number=${socket##*/X}
        case "$number" in
            *[!0-9]*|'') continue ;;
        esac
        export DISPLAY=":$number"
        break
    done
fi
if [ -z "${DISPLAY:-}" ]; then
    echo 'Mail demo: no Xwayland display available' >&2
    exit 1
fi
# Pass confined extraction paths before the JVM starts (AWT caches the temp path).
case "$0" in
    */*) cd "${0%/*}" ;;
esac
# The formatted-message viewer bundled beside the app (see viewer/).
# As in Morph: Chromium's own sandbox cannot start under click confinement; AppArmor's webview policy confines it.
export QTWEBENGINE_DISABLE_SANDBOX=1
export MAIL_HTML_VIEWER="${MAIL_HTML_VIEWER:-$PWD/viewer/mail-html-viewer}"
# Class data sharing: the archive holds the app's pre-parsed classes, so a start that maps it takes about half as long and
# a little less memory than one that does not (measured on the FP4). The JVM re-creates a stale or missing archive only on
# a clean exit, and Lomiri ends the app with SIGKILL, so that never happened in practice. Instead the first run after an
# install (or update) dumps the archive from the running JVM once it has settled, via a temporary file and a rename.
CDS_ARCHIVE="$XDG_CACHE_HOME/$MAIL_DEMO_CACHE_ID/mail-demo.jsa"
APP_JAR=./mail-demo/lib/app/mail-demo.jar
cds_archive_is_current() {
    [ -f "$CDS_ARCHIVE" ] && [ "$CDS_ARCHIVE" -nt "$APP_JAR" ]
}
refresh_cds_archive() {
    pid=$1
    [ "${MAIL_CDS_REFRESH_DELAY:-45}" = 0 ] || sleep "${MAIL_CDS_REFRESH_DELAY:-45}"
    [ -d "/proc/$pid" ] || return 0
    ! cds_archive_is_current || return 0
    pending="$CDS_ARCHIVE.$pid.new"
    rm -f "$pending"
    if ./mail-demo/lib/runtime/bin/jcmd "$pid" VM.cds dynamic_dump "$pending" && mv -f "$pending" "$CDS_ARCHIVE"; then
        return 0
    fi
    rm -f "$pending"
}
# The shell becomes the JVM below, so its pid is the JVM's. Recording what a dump needs costs memory, so it is
# only switched on for the one run that will dump.
RECORD_FOR_DUMP=-XX:-RecordDynamicDumpInfo
if ! cds_archive_is_current; then
    RECORD_FOR_DUMP=-XX:+RecordDynamicDumpInfo
    (refresh_cds_archive "$$" >/dev/null 2>&1 </dev/null || true) &
fi
# Serial GC uses less memory than the default here: this is a four-thread-at-most interactive client on a phone, not a
# server. C1-only (-XX:TieredStopAtLevel=1) is left out until it is timed on the phone: on the PC it made a large
# message download and parse about 45% slower and its start-up gain did not stand out from the noise.
exec ./mail-demo/lib/runtime/bin/java "-Djava.io.tmpdir=$TMPDIR" \
    "-Dskiko.data.path=$TMPDIR/skiko" \
    -XX:+UseSerialGC "$RECORD_FOR_DUMP" \
    -XX:+AutoCreateSharedArchive "-XX:SharedArchiveFile=$CDS_ARCHIVE" \
    -jar "$APP_JAR" "$@"
