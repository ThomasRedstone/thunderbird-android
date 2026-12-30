// node fit.test.mjs: checks fit.js against the contentsSize reports the web engine gave for a long newsletter.
import { readFileSync } from "node:fs";
import assert from "node:assert/strict";

const source = readFileSync(new URL("./fit.js", import.meta.url), "utf8").replace(".pragma library", "");
const { zoomToFit } = new Function(`${source}; return { zoomToFit };`)();

// Feeds [contentsWidth, windowWidth?] reports through zoomToFit as Viewer.qml does, and returns every zoom it set.
function run(reports, minimumZoom = 0.3) {
  let zoom = 1, last = 0, width = 540;
  const set = [];
  for (const [contents, windowWidth] of reports) {
    const resized = windowWidth !== undefined && windowWidth !== width;
    if (resized) width = windowWidth;
    const fit = zoomToFit(width, contents, zoom, last, resized, minimumZoom);
    last = contents;
    if (fit > 0) {
      zoom = fit;
      set.push(Number(fit.toFixed(3)));
    }
  }
  return set;
}

// A 648 px wide table in a 540 px window: one step to 540/648.
assert.deepEqual(run([[648], [540], [540]]), [0.833]);
// The report after the zoom repeats the old width (seen on the 6.6 MB newsletter): no overshoot to 0.694.
assert.deepEqual(run([[648], [648], [540], [540]]), [0.833]);
// Reports that keep coming in a little wider than the window (the scrollbar coming and going) only take the zoom
// down, a step at a time, and a narrower one never sends it back up: the old code went 0.69, 0.71 ... 0.86, 0.82 ...
assert.deepEqual(run([[648], [540], [555], [525], [548], [500]]), [0.833, 0.811, 0.799]);
// A page that becomes wider later (pictures shown) is zoomed out further.
assert.deepEqual(run([[648], [540], [800]]), [0.833, 0.563]);
// The window growing (the phone turned) zooms back in, but never past 1.
assert.deepEqual(run([[648], [540], [540, 1000]]), [0.833, 1]);
// A page wider than the minimum allows stops at the minimum.
assert.deepEqual(run([[5400]]), [0.3]);
// Nothing to fit: text that already fits, and a view not laid out yet.
assert.deepEqual(run([[540], [0], [500]]), []);
// A window resized before the page is laid out (no width yet) keeps the zoom it has.
assert.deepEqual(run([[648], [0, 1000]]), [0.833]);
console.log("fit.test.mjs: ok");
