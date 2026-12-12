// yt-dlp + ffmpeg (bundled in the app's tools folder). Port of Engine.kt / Downloader.fetch.
#pragma once

#include "core.h"

#include <QJsonObject>
#include <QString>
#include <atomic>
#include <functional>
#include <memory>

using CancelToken = std::shared_ptr<std::atomic_bool>;
inline CancelToken newToken() { return std::make_shared<std::atomic_bool>(false); }

struct CancelledError : std::runtime_error { CancelledError() : std::runtime_error("Cancelled.") {} };

namespace Engine {
QString toolsDir();
QString ytdlp();
bool available();

/** Run yt-dlp with args (blocking; worker thread). onLine gets each stdout line. */
QByteArray run(const QStringList& args, const CancelToken& cancel = {}, const std::function<void(const QString&)>& onLine = {},
               int timeoutMs = 10 * 60 * 1000);
QJsonObject json(const QStringList& args, const CancelToken& cancel = {});
QJsonObject search(const QString& query, int n);   // ytsearchN, flat
QJsonObject info(const QString& url);

/** Update yt-dlp (yt-dlp -U). Returns a message. */
QString update();
QString version();

/**
 * Download + convert a song with our metadata and the album cover (yt-dlp --load-info-json with
 * meta_* fields, exactly like the Android app). Returns the produced file in a private work folder
 * (delete its folder when done). progress(fraction, message).
 */
QString fetch(Track& track, const QString& formatKey, const QString& bitrate, const CancelToken& cancel,
              const std::function<void(double, const QString&)>& progress);
}

/** Audio formats (same list as the other apps). */
struct AudioFormat { QString key, label, ext; bool lossy; QString codec; };
const QList<AudioFormat>& audioFormats();
const AudioFormat& audioFormat(const QString& key);
inline const QStringList BITRATES{"320", "256", "192", "128"};
