// MusicHub for Windows (C++ / Qt 6).
#include "app.h"
#include "async.h"

#include <QAbstractNativeEventFilter>
#include <QCryptographicHash>
#include <QGuiApplication>
#include <QIcon>
#include <QLocalServer>
#include <QLocalSocket>
#include <QQmlApplicationEngine>
#include <QQmlComponent>
#include <QQmlContext>
#include <QQuickStyle>
#include <QQuickWindow>

#ifdef Q_OS_WIN
#include <windows.h>

/** Keyboard media keys (play/pause, next, previous) work even when MusicHub isn't focused. */
class MediaKeys : public QAbstractNativeEventFilter {
public:
    explicit MediaKeys(Player* p) : player_(p) {
        RegisterHotKey(nullptr, 1, 0, VK_MEDIA_PLAY_PAUSE);
        RegisterHotKey(nullptr, 2, 0, VK_MEDIA_NEXT_TRACK);
        RegisterHotKey(nullptr, 3, 0, VK_MEDIA_PREV_TRACK);
    }
    bool nativeEventFilter(const QByteArray&, void* message, qintptr*) override {
        auto* msg = static_cast<MSG*>(message);
        if (msg->message != WM_HOTKEY) return false;
        switch (msg->wParam) {
            case 1: player_->togglePlay(); return true;
            case 2: player_->next(); return true;
            case 3: player_->previous(); return true;
        }
        return false;
    }
private:
    Player* player_;
};
#endif

static int runApp(QGuiApplication& app) {
    // One MusicHub at a time: a second one would empty the temp folder the first is playing from.
    // Opening it again just brings the open window to the front.
    const QString instance = "MusicHub-" + QString::fromLatin1(
        QCryptographicHash::hash(Paths::roaming().toLower().toUtf8(), QCryptographicHash::Md5).toHex());
    {
        QLocalSocket open;
        open.connectToServer(instance);
        if (open.waitForConnected(1000)) {
#ifdef Q_OS_WIN
            AllowSetForegroundWindow(ASFW_ANY);
#endif
            open.write("show");
            open.waitForBytesWritten(1000);
            return 0;
        }
    }
    QLocalServer server;
    server.listen(instance);

    App hub;
    QObject::connect(&app, &QGuiApplication::aboutToQuit, &hub, &App::onQuit);
#ifdef Q_OS_WIN
    MediaKeys keys(hub.player());
    app.installNativeEventFilter(&keys);
#endif

    QQmlApplicationEngine engine;
    engine.addImageProvider("art", new ArtProvider);
    engine.rootContext()->setContextProperty("app", &hub);
    engine.rootContext()->setContextProperty("player", hub.player());
    engine.rootContext()->setContextProperty("radio", hub.radio());
    QObject::connect(&engine, &QQmlApplicationEngine::objectCreationFailed, &app, [] { QCoreApplication::exit(1); },
                     Qt::QueuedConnection);
    engine.loadFromModule("MusicHub", "Main");

    QObject::connect(&server, &QLocalServer::newConnection, &engine, [&] {
        while (QLocalSocket* s = server.nextPendingConnection()) QObject::connect(s, &QLocalSocket::disconnected, s, &QObject::deleteLater);
        auto* w = engine.rootObjects().isEmpty() ? nullptr : qobject_cast<QQuickWindow*>(engine.rootObjects().first());
        if (!w) return;
        w->setWindowStates(w->windowStates() & ~Qt::WindowMinimized);
        w->raise();
        w->requestActivate();
        qInfo() << "opened again: showing the window that's already open";
    });

    // Developer test hook: MUSICHUB_TEST=<file.qml> runs a script against the live window.
    const QString test = qEnvironmentVariable("MUSICHUB_TEST");
    if (!test.isEmpty() && !engine.rootObjects().isEmpty()) {
        engine.rootContext()->setContextProperty("mainWindow", engine.rootObjects().first());
        auto* c = new QQmlComponent(&engine, QUrl::fromLocalFile(test), &engine);
        if (QObject* o = c->create()) o->setParent(&engine);
        else qWarning().noquote() << "test script failed:" << c->errorString();
    }
    return app.exec();
}

int main(int argc, char* argv[]) {
    QGuiApplication app(argc, argv);
    app.setApplicationName("MusicHub");
    app.setOrganizationName("MusicHub");
    app.setWindowIcon(QIcon(":/qt/qml/MusicHub/assets/logo.png"));
    QQuickStyle::setStyle("Basic");
    const int code = runApp(app);
    // Everything is saved and closed here. Stopped downloads get a moment to end yt-dlp, but Home's lookups
    // may still be running too, and waiting for all of those kept MusicHub running without a window.
    backgroundPool()->waitForDone(1000);
#ifdef Q_OS_WIN
    TerminateProcess(GetCurrentProcess(), UINT(code));
#endif
    return code;
}
