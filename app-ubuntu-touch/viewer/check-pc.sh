#!/bin/bash
# Builds the viewer for this PC in an Ubuntu 24.04 container and checks it under xvfb against fixtures/hostile.html:
# the page renders, its script never runs, nothing but the document loads until "Show pictures", then only images,
# a tapped link shows its address and reaches the mail app on stdout only once confirmed, and a page wider than
# the window (fixtures/wide.html) is zoomed out to fit.
# Usage: check-pc.sh [screenshot-dir]   (needs docker; no network is used at run time)
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
build=${UT_VIEWER_BUILD:-$HOME/build/ut-viewer-amd64}
shots=$(mkdir -p "${1:-$build/shots}" && cd "${1:-$build/shots}" && pwd)
image=ut-viewer-dev:amd64
mkdir -p "$build"
docker build -q -t "$image" -f "$here/Dockerfile.dev" "$here" >/dev/null
out=$(docker run --rm --network none --user "$(id -u):$(id -g)" -e HOME=/tmp \
    -e QTWEBENGINE_DISABLE_SANDBOX=1 -e QTWEBENGINE_CHROMIUM_FLAGS=--disable-gpu \
    -v "$here:/src:ro" -v "$build:/b" -v "$shots:/shots" "$image" bash -c '
set -e
cmake -S /src -B /b -DCMAKE_BUILD_TYPE=Release >/dev/null && cmake --build /b >/dev/null
Xvfb :7 -screen 0 540x1000x24 >/dev/null 2>&1 & sleep 1; export DISPLAY=:7
/b/mail-html-viewer --document /src/fixtures/hostile.html --subject Fixture --has-remote-images >/tmp/out 2>/dev/null &
pid=$!
for _ in $(seq 60); do grep -q "^loaded" /tmp/out && break; sleep 0.5; done; sleep 1
xdotool windowmove "$(xdotool search --pid $pid | tail -1)" 0 0; sleep 0.5
import -window root /shots/blocked.png
xdotool mousemove 490 13 click 1; sleep 3      # Show pictures
import -window root /shots/pictures.png
xdotool mousemove 208 117 click 1; sleep 2     # the fixture link: only asks first
import -window root /shots/link.png
links=$(grep -c "^link" /tmp/out || true)
xdotool mousemove 378 540 click 1; sleep 1     # Open, in the address dialog
kill $pid; wait $pid 2>/dev/null || true
cat /tmp/out; echo "links-before-open $links"
/b/mail-html-viewer --document /src/fixtures/wide.html --subject Wide --quit-after-load \
    --screenshot /shots/wide.png 2>/dev/null | sed "s/^/wide /"')
echo "$out"
fail() { echo "FAIL: $1" >&2; exit 1; }
first=$(grep -m1 '^loaded' <<<"$out"); second=$(grep '^loaded' <<<"$out" | sed -n 2p)
[[ $first == "loaded ok script-ran=0 "*" requests=1" ]] || fail "first load reached beyond the document: $first"
[[ $second == "loaded ok script-ran=0 "* ]] || fail "Show pictures did not reload: $second"
[[ $second != *" blocked-other=0 "* ]] || fail "non-image remote request was not blocked: $second"
grep -qx 'links-before-open 0' <<<"$out" || fail "a link was handed to the app before its address was confirmed"
grep -qx 'link https://example.invalid/page' <<<"$out" || fail "a confirmed link was not handed to the app"
grep -qE '^wide zoom 0\.[45][0-9]$' <<<"$out" || fail "a page wider than the window was not zoomed out to fit"
echo "PASS (screenshots in $shots)"
