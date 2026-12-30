#!/bin/bash
# Builds the viewer for this PC in an Ubuntu 26.04 container (Qt 6.10; the phone has 6.11) and checks it under xvfb against fixtures/hostile.html:
# the page renders, its script never runs, nothing but the document loads until "Show pictures", then only images,
# a tapped link shows its address and reaches the mail app on stdout only once confirmed, and a page wider than
# the window (fixtures/wide.html) is zoomed out to fit, a long one (built below) in one step that sticks, with --dark
# a white message (fixtures/plain.html) is shown dark, and window activation and Close are reported. fit.test.mjs
# checks the fit-to-width logic first, without Qt.
# Usage: check-pc.sh [screenshot-dir]   (needs docker; no network is used at run time)
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
node "$here/fit.test.mjs"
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
    --screenshot /shots/wide.png 2>/dev/null | sed "s/^/wide /"
# A newsletter 640 px wide and about 300,000 px tall: refitting up and down used to cycle on such a page for seconds.
{ echo "<html><body><table width=640>"
  for row in $(seq 3000); do
      echo "<tr><td><div style=\"width:100px;height:100px;background:#69c\"></div></td><td><b>Product $row</b><br>"
      echo "lorem ipsum dolor sit amet consectetur adipiscing elit sed do eiusmod tempor incididunt ut labore</td></tr>"
  done
  echo "</table></body></html>"; } >/tmp/long.html
/b/mail-html-viewer --document /tmp/long.html --subject Long >/tmp/long 2>/dev/null & long=$!
for _ in $(seq 60); do grep -q "^loaded" /tmp/long && break; sleep 0.5; done; sleep 8
kill $long; wait $long 2>/dev/null || true
echo "long zooms $(grep -c "^zoom" /tmp/long || true) $(grep "^zoom" /tmp/long | tr "\n" " ")"
for theme in light dark; do
    /b/mail-html-viewer --document /src/fixtures/plain.html --subject Plain --quit-after-load $([ $theme = dark ] && echo --dark) \
        --screenshot /shots/$theme.png >/dev/null 2>&1
    echo "$theme page $(convert /shots/$theme.png -alpha off -crop 200x200+300+700 +repage -format "%[fx:mean]" info:)"
done
# Two viewers: focus moves to one, then the other, then Close on the second.
/b/mail-html-viewer --document /src/fixtures/plain.html --subject One >/tmp/one 2>/dev/null & one=$!
/b/mail-html-viewer --document /src/fixtures/plain.html --subject Two >/tmp/two 2>/dev/null & two=$!
for _ in $(seq 60); do grep -q "^loaded" /tmp/one && grep -q "^loaded" /tmp/two && break; sleep 0.5; done; sleep 1
w1=$(xdotool search --pid $one | tail -1); w2=$(xdotool search --pid $two | tail -1)
xdotool windowfocus --sync "$w1"; sleep 1; xdotool windowfocus --sync "$w2"; sleep 1
xdotool windowmove "$w2" 0 0 windowraise "$w2"; sleep 0.5; xdotool mousemove 30 13 click 1
for _ in $(seq 20); do kill -0 $two 2>/dev/null || break; sleep 0.5; done
kill $one $two 2>/dev/null || true; wait $one $two 2>/dev/null || true
echo "focus-one $(grep -E "^(active|closing)" /tmp/one | tr "\n" " ")"
echo "focus-two $(grep -E "^(active|closing)" /tmp/two | tr "\n" " ")"')
echo "$out"
fail() { echo "FAIL: $1" >&2; exit 1; }
first=$(grep -m1 '^loaded' <<<"$out"); second=$(grep '^loaded' <<<"$out" | sed -n 2p)
[[ $first == "loaded ok script-ran=0 "*" requests=1" ]] || fail "first load reached beyond the document: $first"
[[ $second == "loaded ok script-ran=0 "* ]] || fail "Show pictures did not reload: $second"
[[ $second != *" blocked-other=0 "* ]] || fail "non-image remote request was not blocked: $second"
grep -qx 'links-before-open 0' <<<"$out" || fail "a link was handed to the app before its address was confirmed"
grep -qx 'link https://example.invalid/page' <<<"$out" || fail "a confirmed link was not handed to the app"
grep -qE '^wide zoom 0\.[45][0-9]$' <<<"$out" || fail "a page wider than the window was not zoomed out to fit"
grep -qE '^long zooms 1 zoom 0\.8[0-9] $' <<<"$out" || fail "a long page wider than the window was not fitted in one step"
awk '/^light page/ { ok = $3 > 0.9 } END { exit !ok }' <<<"$out" || fail "a white message was not shown white in the light theme"
awk '/^dark page/ { ok = $3 < 0.2 } END { exit !ok }' <<<"$out" || fail "a white message was not darkened in the dark theme"
grep -qx "focus-one active 1 active 0 " <<<"$out" || fail "a window that lost activation to another did not report it"
grep -qx "focus-two active 1 closing " <<<"$out" || fail "a window that took activation, or its Close, was not reported"
echo "PASS (screenshots in $shots)"
