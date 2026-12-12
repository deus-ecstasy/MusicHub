// Run blocking work (HTTP, yt-dlp, file scans) off the UI thread and deliver the result back.
#pragma once

#include <QMetaObject>
#include <QObject>
#include <QPointer>
#include <QThreadPool>
#include <exception>
#include <type_traits>

/** A pool for long, blocking jobs (downloads, network), separate from Qt's global pool. */
inline QThreadPool* backgroundPool() {
    static QThreadPool* pool = [] { auto* p = new QThreadPool; p->setMaxThreadCount(24); return p; }();
    return pool;
}

/** work() runs on a background thread; done(result) runs on ctx's (UI) thread. */
template <class Work, class Done>
void runAsync(QObject* ctx, Work work, Done done) {
    QPointer<QObject> guard(ctx);
    backgroundPool()->start([guard, work = std::move(work), done = std::move(done)]() mutable {
        auto result = work();
        if (!guard) return;
        QMetaObject::invokeMethod(guard.data(), [guard, done = std::move(done), result = std::move(result)]() mutable {
            if (guard) done(result);
        }, Qt::QueuedConnection);
    });
}

/** Result of a job that can fail: value or a user-facing error. */
template <class T>
struct Outcome {
    T value{};
    QString error;
    bool cancelled = false;
    bool ok() const { return error.isEmpty() && !cancelled; }
};
