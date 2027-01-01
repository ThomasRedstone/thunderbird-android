#!/bin/bash
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
: "${UT_ARM_PACKAGER_IMAGE:?Build arm-packager.Dockerfile and set an image ID or digest}"
: "${UT_VIEWER_BUILDER_IMAGE:?Build viewer-builder.Dockerfile and set an image ID or digest}"
: "${UT_OUTPUT:?Choose a new absent absolute output directory}"
[[ "$UT_OUTPUT" = /* && ! -e "$UT_OUTPUT" ]] || { echo 'UT_OUTPUT must be absolute and absent' >&2; exit 1; }
[[ ${UT_BUILD_JOBS:-4} =~ ^[1-9][0-9]*$ ]] || exit 1
STAGE=$(mktemp -d "$(dirname "$UT_OUTPUT")/.mail-demo-build.XXXXXX")
trap 'echo "Build staging retained: $STAGE" >&2' EXIT
cd "$ROOT"
gradle_options=()
if [[ -n ${UT_GRADLE_JVMARGS:-} ]]; then
    gradle_options+=("-Dorg.gradle.jvmargs=$UT_GRADLE_JVMARGS" -Dkotlin.compiler.execution.strategy=in-process)
fi
./gradlew :app-ubuntu-touch:stageUtJvmInput -PutTargetArch=arm64 "-PutJvmOutput=$STAGE/inputs" \
    --no-configuration-cache -Dorg.gradle.unsafe.isolated-projects=false --max-workers="${UT_BUILD_JOBS:-4}" \
    "${gradle_options[@]}"
mkdir "$STAGE/image"
# Iteration may reuse a previously verified target-native JRE. jpackage still
# runs on ARM64; no host runtime is ever relabelled as the target.
runtime_mounts=()
runtime_options=(--add-modules ALL-MODULE-PATH --jlink-options '--strip-debug --no-man-pages --no-header-files')
if [[ -n ${UT_RUNTIME_IMAGE:-} ]]; then
    [[ "$UT_RUNTIME_IMAGE" = /* && -d "$UT_RUNTIME_IMAGE" ]] || exit 1
    readelf -h "$UT_RUNTIME_IMAGE/lib/server/libjvm.so" | grep -q 'Machine:.*AArch64'
    [[ -f "$UT_RUNTIME_IMAGE/lib/libawt.so" && -x "$UT_RUNTIME_IMAGE/bin/java" ]] || exit 1
    runtime_mounts=(-v "$UT_RUNTIME_IMAGE:/target-runtime:ro")
    runtime_options=(--runtime-image /target-runtime)
fi
# UT_ARM_DOCKER_OPTIONS: extra docker options for the ARM64 containers (word-split), e.g. a binfmt interpreter mount.
docker run --rm --platform linux/arm64 --network none ${UT_ARM_DOCKER_OPTIONS:-} --cpus "${UT_BUILD_JOBS:-4}" --memory 4g \
    --user "$(id -u):$(id -g)" -v "$STAGE/inputs:/inputs:ro" -v "$STAGE/image:/output" \
    "${runtime_mounts[@]}" "$UT_ARM_PACKAGER_IMAGE" /usr/lib/jvm/java-21-openjdk-arm64/bin/jpackage \
    --type app-image --name mail-demo --input /inputs --main-jar mail-demo.jar \
    --main-class net.thunderbird.app.ubuntutouch.MainKt --dest /output --app-version 0.1.104 \
    "${runtime_options[@]}"
mkdir "$STAGE/viewer" "$STAGE/payload" "$STAGE/payload/viewer"
docker run --rm --network none --cpus "${UT_BUILD_JOBS:-4}" --memory 4g \
    --user "$(id -u):$(id -g)" -v "$HERE/../viewer:/src:ro" -v "$STAGE/viewer:/build" "$UT_VIEWER_BUILDER_IMAGE" \
    sh -c "cmake -S /src -B /build -DCMAKE_BUILD_TYPE=Release -DCMAKE_SYSTEM_NAME=Linux -DCMAKE_SYSTEM_PROCESSOR=aarch64 \
        -DCMAKE_LIBRARY_ARCHITECTURE=aarch64-linux-gnu -DCMAKE_FIND_ROOT_PATH=/usr/lib/aarch64-linux-gnu -DQT_HOST_PATH=/usr >/dev/null && cmake --build /build -j${UT_BUILD_JOBS:-4} >/dev/null && aarch64-linux-gnu-strip /build/mail-html-viewer"
cp "$STAGE/viewer/mail-html-viewer" "$STAGE/payload/viewer/"
(cd "$HERE/push-helper" && CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -trimpath -ldflags "-s -w" -o "$STAGE/payload/mail-demo-push-helper" .)
docker run --rm --network none "$UT_VIEWER_BUILDER_IMAGE" cat /BUILD-PACKAGES.txt > "$STAGE/payload/viewer/BUILDER-PACKAGES.txt"
cp -a "$STAGE/image/mail-demo" "$STAGE/payload/"
for name in manifest.json push-apparmor.json push-helper.json mail-demo.apparmor mail-demo.desktop mail-demo.content-hub.json mail-demo.url-dispatcher mail-demo.svg launch.sh clickable.yaml; do
    cp "$HERE/$name" "$STAGE/payload/"
done
cp "$ROOT/LICENSE" "$STAGE/payload/mail-demo/UPSTREAM-LICENSE"
docker image inspect "$UT_ARM_PACKAGER_IMAGE" > "$STAGE/payload/mail-demo/PACKAGER-IMAGE.json"
docker run --rm --platform linux/arm64 --network none ${UT_ARM_DOCKER_OPTIONS:-} "$UT_ARM_PACKAGER_IMAGE" cat /BUILD-PACKAGES.txt > "$STAGE/payload/mail-demo/PACKAGER-PACKAGES.txt"
if [[ -n ${UT_RUNTIME_IMAGE:-} ]]; then
    sha256sum "$UT_RUNTIME_IMAGE/lib/modules" > "$STAGE/payload/mail-demo/REUSED-RUNTIME-SHA256.txt"
fi
git rev-parse HEAD > "$STAGE/payload/mail-demo/SOURCE-COMMIT.txt"
git diff --binary HEAD > "$STAGE/payload/mail-demo/SOURCE-CHANGES.patch"
tar --exclude=build -czf "$STAGE/payload/mail-demo/PORT-SOURCES.tar.gz" \
    app-ubuntu-touch app-composition feature/mail/message/list/api feature/mail/message/list/internal \
    feature/mail/message/reader/api feature/mail/message/reader/impl feature/mail/message/reader/html \
    library/html-cleaner \
    core/common core/ui/contract settings.gradle.kts gradle/libs.versions.toml docs/engineering/ubuntu-touch-roadmap.md \
    components/ui/bolt/src/commonMain/kotlin/net/thunderbird/components/ui/bolt/atom/textfield/TextFieldOutlinedPassword.kt \
    mail/common/src/main/java/com/fsck/k9/mail/ssl/PlainSocketFactory.kt \
    mail/protocols/imap/src/main/java/com/fsck/k9/mail/store/imap/RealImapConnection.kt \
    mail/protocols/smtp/src/main/java/com/fsck/k9/mail/transport/smtp/SmtpTransport.kt
# Refuse to replace an existing output, including one created since the initial check.
mkdir "$UT_OUTPUT"
cp -a "$STAGE/payload/." "$UT_OUTPUT/"
cd "$UT_OUTPUT"
clickable build --arch arm64 --skip-review
package=$(find "$UT_OUTPUT/build" -name '*.click' -print -quit)
# click-reviewers-tools (bundled and upstream master, Oct 2026) maps Qt 6.10 only to 26.04-1.x, though
# 24.04-2.x ships Qt 6.10, so the viewer built on the framework's own SDK fails qt_version_framework.
# The contacts policy group (address book suggestions in the composer) is reserved: OpenStore reviews it by hand,
# while a sideloaded click installs with it. read_path (the backlight, the one screen-off signal the confinement
# lets the app read; see ScreenState.kt) is a redflagged field, reviewed by hand the same way.
# Those three errors are tolerated; anything else fails the build.
review=$(clickable review --arch arm64 2>&1) || {
    errors=$(sed -n '/^Errors/,/: FAIL/p' <<<"$review" | grep -E '^ - |^\t')
    expected=$(printf ' - functional:qt_version_framework\n\tLinked Qt version too new for framework used: viewer/mail-html-viewer\n - security:policy_groups_safe:mail-demo:contacts\n\t(NEEDS REVIEW) reserved policy group '"'"'contacts'"'"': vetted applications only\n - security:redflag_fields:mail-demo.apparmor\n\t(NEEDS REVIEW) found redflagged fields: read_path')
    [[ "$errors" == "$expected" ]] || { printf '%s\n' "$review" >&2; exit 1; }
    echo "click-review: only the known qt_version_framework, reserved contacts group and read_path findings"
}
"$HERE/verify-click.sh" "$package"
