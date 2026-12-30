.pragma library
// Fit-to-width zoom for the viewer (Viewer.qml), kept apart so that fit.test.mjs can check it without Qt.
//
// contentsWidth is the page width in device pixels at the current zoom, as WebEngineView.contentsSize reports it.
// That report follows a zoom change only after a while, and can first repeat the width from before it; acting on it
// overshoots, and on a long page refitting up and down can then cycle for seconds, laying the page out again at every
// step, and leave the web engine holding several times the memory (a 6.6 MB newsletter: about 950 MB in place of
// 130 MB). So only a new width is acted on, and while the window keeps its width the zoom only goes down.

// The zoom to set, or 0 to keep the current one. lastContentsWidth is the contentsWidth of the previous call.
function zoomToFit(windowWidth, contentsWidth, zoom, lastContentsWidth, windowResized, minimumZoom) {
    if (windowWidth <= 0 || contentsWidth <= 0) return 0
    if (!windowResized && contentsWidth === lastContentsWidth) return 0
    const fit = Math.max(minimumZoom, Math.min(1, windowWidth * zoom / contentsWidth))
    if (Math.abs(fit - zoom) < 0.01) return 0
    if (!windowResized && fit > zoom) return 0
    return fit
}
