// Shows one sanitized message document with Qt WebEngine and nothing else.
//
// The document is a local file written by the mail app. JavaScript, plugins, storage and cookies are off.
// Every request other than the document itself and inline data is blocked; remote images load only after the
// reader asks for them. Clicked links are not followed here: they are written to stdout for the mail app.

#include <QCommandLineParser>
#include <QFileInfo>
#include <QGuiApplication>
#include <QQmlApplicationEngine>
#include <QQmlContext>
#include <QQuickWebEngineProfile>
#include <QQuickWindow>
#include <QTextStream>
#include <QTimer>
#include <QUrl>
#include <QWebEngineCookieStore>
#include <QWebEngineUrlRequestInterceptor>
#include <QtWebEngineQuick>

namespace {

QTextStream &out()
{
    static QTextStream stream(stdout);
    return stream;
}

class RequestPolicy : public QWebEngineUrlRequestInterceptor
{
    Q_OBJECT
public:
    explicit RequestPolicy(QUrl document, QObject *parent = nullptr)
        : QWebEngineUrlRequestInterceptor(parent), m_document(std::move(document)) {}

    void interceptRequest(QWebEngineUrlRequestInfo &info) override
    {
        ++m_seen;
        const QUrl url = info.requestUrl();
        const QString scheme = url.scheme();
        if (url == m_document || scheme == QLatin1String("data")) return;
        const bool remote = scheme == QLatin1String("http") || scheme == QLatin1String("https");
        const bool image = info.resourceType() == QWebEngineUrlRequestInfo::ResourceTypeImage;
        if (remote && image && m_remoteImages) return;
        info.block(true);
        ++(remote && image ? m_blockedImages : m_blockedOther);
    }

    Q_INVOKABLE void allowRemoteImages() { m_remoteImages = true; }
    int blockedImages() const { return m_blockedImages; }
    int blockedOther() const { return m_blockedOther; }
    int seen() const { return m_seen; }

private:
    const QUrl m_document;
    std::atomic<bool> m_remoteImages{false};
    std::atomic<int> m_blockedImages{0};
    std::atomic<int> m_blockedOther{0};
    std::atomic<int> m_seen{0};
};

class Bridge : public QObject
{
    Q_OBJECT
public:
    Bridge(QString screenshot, bool quitAfterLoad, RequestPolicy *policy, QObject *parent = nullptr)
        : QObject(parent), m_screenshot(std::move(screenshot)), m_quitAfterLoad(quitAfterLoad), m_policy(policy) {}

    Q_INVOKABLE void openLink(const QUrl &url)
    {
        const QString scheme = url.scheme();
        if (scheme != QLatin1String("http") && scheme != QLatin1String("https") && scheme != QLatin1String("mailto"))
            return;
        out() << "link " << url.toString(QUrl::FullyEncoded) << Qt::endl;
    }

    // Whether the window is active, and that Close was tapped: the mail app (another process) would otherwise take
    // focus moving to this window, and back when it closes, for leaving the app. No document content is involved.
    Q_INVOKABLE void active(bool active) { out() << "active " << (active ? 1 : 0) << Qt::endl; }
    Q_INVOKABLE void closing() { out() << "closing" << Qt::endl; }

    // Reports the fit-to-width zoom, for the PC check; the mail app ignores it.
    Q_INVOKABLE void zoomed(qreal factor) { out() << "zoom " << QString::number(factor, 'f', 2) << Qt::endl; }

    // Reports the outcome of a load without any document content.
    Q_INVOKABLE void loaded(QQuickWindow *window, bool ok, const QString &title)
    {
        // The test fixture has a script that would retitle the page; with JavaScript off it must never run.
        out() << "loaded " << (ok ? "ok" : "failed") << " script-ran=" << (title == QLatin1String("script-ran") ? 1 : 0)
              << " blocked-images=" << m_policy->blockedImages() << " blocked-other=" << m_policy->blockedOther() << " requests=" << m_policy->seen()
              << Qt::endl;
        if (!m_quitAfterLoad) return;
        // Give the compositor a moment to paint the loaded page before grabbing it.
        QTimer::singleShot(1500, this, [this, window, ok] {
            if (!m_screenshot.isEmpty()) window->grabWindow().save(m_screenshot);
            QCoreApplication::exit(ok ? 0 : 3);
        });
    }

private:
    const QString m_screenshot;
    const bool m_quitAfterLoad;
    RequestPolicy *m_policy;
};

} // namespace

int main(int argc, char *argv[])
{
    QCoreApplication::setAttribute(Qt::AA_ShareOpenGLContexts);
    QtWebEngineQuick::initialize();
    QGuiApplication app(argc, argv);
    QCoreApplication::setApplicationName(QStringLiteral("mail-html-viewer"));

    QCommandLineParser parser;
    QCommandLineOption documentOption("document", "Sanitized HTML file to show.", "file");
    // Not "title": QGuiApplication consumes -title itself.
    QCommandLineOption titleOption("subject", "Message subject for the window title.", "text");
    QCommandLineOption screenshotOption("screenshot", "Save a PNG after loading (testing).", "file");
    QCommandLineOption quitOption("quit-after-load", "Exit once the document has loaded (testing).");
    QCommandLineOption hasRemoteOption("has-remote-images", "The document refers to remote images; offer Show pictures.");
    QCommandLineOption remoteOption("remote-images", "Load remote images from the start (testing).");
    QCommandLineOption darkOption("dark", "Show the message darkened, as Thunderbird does in its dark theme.");
    parser.addOptions({documentOption, titleOption, screenshotOption, quitOption, hasRemoteOption, remoteOption, darkOption});
    parser.addHelpOption();
    parser.process(app);

    const QFileInfo document(parser.value(documentOption));
    if (!document.isFile()) {
        QTextStream(stderr) << "mail-html-viewer: --document must name a file" << Qt::endl;
        return 2;
    }
    const QUrl documentUrl = QUrl::fromLocalFile(document.absoluteFilePath());

    auto *profile = new QQuickWebEngineProfile(&app); // No storage name: off the record, nothing on disk.
    profile->setHttpCacheType(QQuickWebEngineProfile::MemoryHttpCache);
    profile->setPersistentCookiesPolicy(QQuickWebEngineProfile::NoPersistentCookies);
    profile->setSpellCheckEnabled(false);
    profile->cookieStore()->setCookieFilter([](const QWebEngineCookieStore::FilterRequest &) { return false; });
    auto *policy = new RequestPolicy(documentUrl, &app);
    if (parser.isSet(remoteOption)) policy->allowRemoteImages();
    profile->setUrlRequestInterceptor(policy);

    const QString title = parser.value(titleOption).isEmpty() ? QStringLiteral("Message") : parser.value(titleOption);
    auto *bridge = new Bridge(parser.value(screenshotOption), parser.isSet(quitOption), policy, &app);

    QQmlApplicationEngine engine;
    engine.rootContext()->setContextProperty("viewerProfile", profile);
    engine.rootContext()->setContextProperty("requestPolicy", policy);
    engine.rootContext()->setContextProperty("bridge", bridge);
    engine.rootContext()->setContextProperty("documentUrl", documentUrl);
    engine.rootContext()->setContextProperty("messageTitle", title);
    engine.rootContext()->setContextProperty("hasRemoteImages", parser.isSet(hasRemoteOption));
    engine.rootContext()->setContextProperty("remoteImagesAtStart", parser.isSet(remoteOption));
    engine.rootContext()->setContextProperty("darkMode", parser.isSet(darkOption));
    QObject::connect(&engine, &QQmlApplicationEngine::objectCreationFailed, &app,
                     [] { QCoreApplication::exit(4); }, Qt::QueuedConnection);
    engine.load(QUrl(QStringLiteral("qrc:/Viewer.qml")));
    return app.exec();
}

#include "main.moc"
