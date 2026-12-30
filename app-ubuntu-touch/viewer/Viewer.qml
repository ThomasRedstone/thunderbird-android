import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtWebEngine
import "fit.js" as Fit

ApplicationWindow {
    id: window
    visible: true
    width: 540
    height: 1000
    title: messageTitle
    // The mail app is another process: it learns from these that focus moved here, not to another app.
    onActiveChanged: bridge.active(active)
    // The toolbar and link dialog follow the message into the dark theme.
    Component.onCompleted: {
        if (!darkMode) return
        palette.window = "#121212"
        palette.windowText = "#f3f3f3"
        palette.base = "#1e1e1e"
        palette.text = "#f3f3f3"
        palette.button = "#2a2a2a"
        palette.buttonText = "#f3f3f3"
    }

    header: ToolBar {
        RowLayout {
            anchors.fill: parent
            ToolButton {
                text: "Close"
                onClicked: {
                    bridge.closing()
                    Qt.quit()
                }
            }
            Label {
                text: messageTitle
                elide: Label.ElideRight
                Layout.fillWidth: true
            }
            ToolButton {
                objectName: "showPictures"
                text: "Show pictures"
                visible: hasRemoteImages && !view.remoteImages
                onClicked: {
                    requestPolicy.allowRemoteImages()
                    view.remoteImages = true
                    view.reload()
                }
            }
        }
    }

    WebEngineView {
        id: view
        anchors.fill: parent
        profile: viewerProfile
        backgroundColor: darkMode ? "#121212" : "white"
        // Two layers: local content may not reach the network at all until the reader asks for pictures,
        // and even then the request policy lets through images only.
        property bool remoteImages: remoteImagesAtStart

        settings.javascriptEnabled: false
        settings.javascriptCanOpenWindows: false
        settings.javascriptCanAccessClipboard: false
        settings.localContentCanAccessFileUrls: false
        settings.localContentCanAccessRemoteUrls: remoteImages
        settings.localStorageEnabled: false
        settings.pluginsEnabled: false
        settings.webGLEnabled: false
        settings.accelerated2dCanvasEnabled: false
        settings.dnsPrefetchEnabled: false
        settings.errorPageEnabled: false
        settings.hyperlinkAuditingEnabled: false
        settings.autoLoadIconsForPage: false
        settings.playbackRequiresUserGesture: true

        // Thunderbird darkens messages with Chromium's own algorithm (WebView algorithmic darkening); this is the
        // same Blink feature. The setting exists from Qt 6.7, and the document loads only once it is applied.
        Component.onCompleted: {
            if (darkMode && "forceDarkMode" in settings) settings.forceDarkMode = true
            url = documentUrl
        }

        onNavigationRequested: function(request) {
            if (request.url === documentUrl && request.navigationType !== WebEngineNavigationRequest.LinkClickedNavigation)
                return
            request.reject()
            if (request.navigationType === WebEngineNavigationRequest.LinkClickedNavigation)
                confirmLink.ask(request.url)
        }
        onNewWindowRequested: function(request) { confirmLink.ask(request.requestedUrl) }
        onLoadingChanged: function(info) {
            if (info.status === WebEngineView.LoadSucceededStatus)
                bridge.loaded(window, true, title)
            else if (info.status === WebEngineView.LoadFailedStatus)
                bridge.loaded(window, false, title)
        }
        onContextMenuRequested: function(request) { request.accepted = true }

        // Desktop Chromium ignores the viewport meta tag, so a message laid out wider than the window
        // (a fixed-width newsletter table, say) is zoomed out to fit. Text alone never needs it: the
        // reader styles give the body the window's width. No page script is involved.
        // Fit.zoomToFit explains why only a new contents width is acted on, and why the zoom then only goes down.
        property real fittedContentsWidth: 0
        function fitToWidth(windowResized) {
            const fit = Fit.zoomToFit(width, contentsSize.width, zoomFactor, fittedContentsWidth, windowResized, minimumZoom)
            fittedContentsWidth = contentsSize.width
            if (fit <= 0) return
            zoomFactor = fit
            bridge.zoomed(fit)
        }
        readonly property real minimumZoom: 0.3
        onContentsSizeChanged: fitToWidth(false)
        onWidthChanged: fitToWidth(true)
    }

    // A tapped link is shown in full before anything opens it, so a misleading link text can be checked.
    Dialog {
        id: confirmLink
        objectName: "confirmLink"
        property url target
        function ask(url) {
            target = url
            open()
        }
        anchors.centerIn: parent
        width: Math.min(parent.width - 32, 480)
        modal: true
        title: "Open this link?"
        standardButtons: Dialog.Open | Dialog.Cancel
        Label {
            width: parent.width
            text: confirmLink.target.toString()
            textFormat: Text.PlainText
            wrapMode: Text.WrapAnywhere
            maximumLineCount: 8
            elide: Text.ElideRight
        }
        onAccepted: bridge.openLink(target)
    }
}
