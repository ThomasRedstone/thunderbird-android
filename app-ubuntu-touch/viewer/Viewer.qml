import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtWebEngine

ApplicationWindow {
    id: window
    visible: true
    width: 540
    height: 1000
    title: messageTitle

    header: ToolBar {
        RowLayout {
            anchors.fill: parent
            ToolButton { text: "Close"; onClicked: Qt.quit() }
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
        url: documentUrl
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
        function fitToWidth() {
            if (width <= 0 || contentsSize.width <= 0) return
            const laidOut = contentsSize.width / zoomFactor
            const fit = Math.max(minimumZoom, Math.min(1, width / laidOut))
            if (Math.abs(fit - zoomFactor) < 0.01) return
            zoomFactor = fit
            bridge.zoomed(fit)
        }
        readonly property real minimumZoom: 0.3
        onContentsSizeChanged: fitToWidth()
        onWidthChanged: fitToWidth()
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
