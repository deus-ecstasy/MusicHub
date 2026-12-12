// MusicHub for Windows (C++ / Qt 6).
#include "app.h"

#include <QAbstractNativeEventFilter>
#include <QGuiApplication>
#include <QIcon>
#include <QQmlApplicationEngine>
#include <QQmlComponent>
#include <QQmlContext>
#include <QQuickStyle>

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

int main(int argc, char* argv[]) {
    QGuiApplication app(argc, argv);
    app.setApplicationName("MusicHub");
    app.setOrganizationName("MusicHub");
    app.setWindowIcon(QIcon(":/qt/qml/MusicHub/assets/logo.png"));
    QQuickStyle::setStyle("Basic");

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
