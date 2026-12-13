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
                bridge.openLink(request.url)
        }
        onNewWindowRequested: function(request) { bridge.openLink(request.requestedUrl) }
        onLoadingChanged: function(info) {
            if (info.status === WebEngineView.LoadSucceededStatus)
                bridge.loaded(window, true, title)
            else if (info.status === WebEngineView.LoadFailedStatus)
                bridge.loaded(window, false, title)
        }
        onContextMenuRequested: function(request) { request.accepted = true }
    }
}
