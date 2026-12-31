#!/bin/bash
set -euo pipefail
[[ $# = 1 && -f "$1" ]] || { echo 'Usage: verify-click.sh package.click' >&2; exit 1; }
PACKAGE=$(realpath "$1")
TEMP=$(mktemp -d)
trap 'rm -rf "$TEMP"' EXIT
dpkg-deb -x "$PACKAGE" "$TEMP"
APP="$TEMP/mail-demo"
check_arm64() {
    readelf -h "$1" | grep -q 'Machine:.*AArch64' || { echo "Not ARM64: $1" >&2; exit 1; }
}
check_arm64 "$APP/bin/mail-demo"
check_arm64 "$TEMP/mail-demo-push-helper"
[[ -x "$TEMP/mail-demo-push-helper" ]] || { echo "Push helper is not executable" >&2; exit 1; }
dpkg-deb -I "$PACKAGE" manifest | grep -q "\"push-helper\": \"push-helper.json\"" ||
    { echo "Click manifest has no push hook" >&2; exit 1; }
check_arm64 "$TEMP/viewer/mail-html-viewer"
[[ -x "$TEMP/viewer/mail-html-viewer" ]] || { echo "Formatted viewer is not executable" >&2; exit 1; }
dpkg-deb -I "$PACKAGE" manifest > "$TEMP/control-manifest.json"
grep -q "\"framework\": \"ubuntu-touch-24.04-2.x\"" "$TEMP/control-manifest.json" ||
    { echo "Click manifest framework is not ubuntu-touch-24.04-2.x" >&2; exit 1; }
# Every file a hook names must be in the package, or the click installs without that hook's feature.
for hooked in $(node -e 'const m=require(process.argv[1]); for (const h of Object.values(m.hooks)) for (const v of Object.values(h)) console.log(v)' "$TEMP/control-manifest.json"); do
    [[ -e "$TEMP/$hooked" ]] || { echo "Hook file missing from package: $hooked" >&2; exit 1; }
done
check_arm64 "$APP/lib/runtime/bin/java"
check_arm64 "$APP/lib/runtime/lib/server/libjvm.so"
for lib in "$APP"/lib/runtime/lib/libawt*.so; do check_arm64 "$lib"; done
found=0
for jar in "$APP"/lib/app/*skiko*.jar; do
    if unzip -Z1 "$jar" | grep '^libskiko-linux-arm64.so$' > /dev/null; then
        unzip -p "$jar" libskiko-linux-arm64.so > "$TEMP/skiko.so"
        check_arm64 "$TEMP/skiko.so"
        found=1
    fi
    if unzip -Z1 "$jar" | grep -E '^libskiko-linux-x64.so$' > /dev/null; then
        echo 'Unexpected host Skiko library in ARM64 package' >&2
        exit 1
    fi
done
[[ "$found" = 1 ]] || { echo 'ARM64 Skiko library missing' >&2; exit 1; }
# AndroidX ships a multi-platform JAR. Validate the ARM64 member that the
# driver's native loader selects; preserve the original JAR and licence.
for jar in "$APP"/lib/app/*sqlite-bundled-jvm*.jar; do
    [[ -f "$jar" ]] || continue
    unzip -p "$jar" natives/linux_arm64/libsqliteJni.so > "$TEMP/sqlite.so"
    check_arm64 "$TEMP/sqlite.so"
done
# Bolt's JVM jar bundles Roboto (the theme's font on the desktop; DejaVu Sans would stand in without it) and its licence.
fonts=0
for jar in "$APP"/lib/app/*bolt-jvm*.jar; do
    [[ -f "$jar" ]] || continue
    members=$(unzip -Z1 "$jar")
    for member in Roboto-Regular.ttf Roboto-Medium.ttf Roboto-Bold.ttf LICENSE-Roboto.txt; do
        grep -qx "net/thunderbird/components/ui/bolt/font/$member" <<<"$members" ||
            { echo "Bolt font file missing from $(basename "$jar"): $member" >&2; exit 1; }
    done
    fonts=1
done
[[ "$fonts" = 1 ]] || { echo 'Bolt JVM jar (with the bundled Roboto) missing' >&2; exit 1; }
sha256sum "$PACKAGE"
stat --printf='Package bytes: %s\n' "$PACKAGE"
echo 'ARM64 launcher, JVM, AWT, Skiko, formatted viewer and bundled Roboto verified; framework 24.04-2.x'
