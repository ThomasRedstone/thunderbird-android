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
# Mir places Xwayland windows without reparenting them. Unless told so, AWT ignores the WM's ConfigureNotify for an
# unreparented window (XDecoratedPeer.handleConfigureNotifyEvent), and the canvas keeps the size and position it asked for
# instead of the one Mir gave it, so its bottom can sit off screen and taps land offset.
export _JAVA_AWT_WM_NONREPARENTING=1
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
# install (or update) has the app dump the archive once it has settled (ClassDataArchive.kt), to a temporary file that it
# renames over the old one. jcmd cannot do it: attaching needs a file in the working directory or /tmp, and click
# confinement denies both.
# One archive per version, named after the directory click installs it in: click keeps the packaged file times, so the
# previous version's archive is usually newer than this jar, and the time test alone would take it as current (HotSpot then
# rejects it and the app runs without one). The app deletes other versions' archives once it has written its own.
CDS_ARCHIVE="$XDG_CACHE_HOME/$MAIL_DEMO_CACHE_ID/mail-demo-${PWD##*/}.jsa"
APP_JAR=./mail-demo/lib/app/mail-demo.jar
# The dump run names no archive: HotSpot refuses to start with RecordDynamicDumpInfo while SharedArchiveFile names an
# existing dynamic archive, which a stale one is, and the launcher cannot delete it (confinement runs no host commands).
# Recording what a dump needs costs memory, so only that run records.
if [ -f "$CDS_ARCHIVE" ] && [ "$CDS_ARCHIVE" -nt "$APP_JAR" ]; then
    CDS_OPTION="-XX:SharedArchiveFile=$CDS_ARCHIVE"
    RECORD_FOR_DUMP=-XX:-RecordDynamicDumpInfo
else
    CDS_OPTION=-Xshare:auto
    RECORD_FOR_DUMP=-XX:+RecordDynamicDumpInfo
    export MAIL_CDS_DUMP_TO="$CDS_ARCHIVE"
fi
# Serial GC uses less memory than the default here: this is a four-thread-at-most interactive client on a phone, not a
# server. C1-only (-XX:TieredStopAtLevel=1) is left out until it is timed on the phone: on the PC it made a large
# message download and parse about 45% slower and its start-up gain did not stand out from the noise.
# -ShrinkHeapInSteps: on leaving the foreground the app collects once with the free ratios lowered
# (BackgroundMemoryRelease.kt) and Lomiri then suspends it; in steps, that collection would give back none of the heap.
exec ./mail-demo/lib/runtime/bin/java "-Djava.io.tmpdir=$TMPDIR" \
    "-Dskiko.data.path=$TMPDIR/skiko" \
    -XX:+UseSerialGC -XX:-ShrinkHeapInSteps "$RECORD_FOR_DUMP" \
    "$CDS_OPTION" \
    -jar "$APP_JAR" "$@"
