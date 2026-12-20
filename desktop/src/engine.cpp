#include "engine.h"
#include "search.h"
#include "store.h"

#include <QCoreApplication>
#include <QDateTime>
#include <QDir>
#include <QElapsedTimer>
#include <QFile>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QProcess>
#include <QRegularExpression>
#include <QStandardPaths>

#ifdef Q_OS_WIN
#include <windows.h>
#endif

const QList<AudioFormat>& audioFormats() {
    static const QList<AudioFormat> F = {
        {"mp3", "MP3 – plays everywhere", "mp3", true, "mp3"},
        {"m4a", "M4A / AAC – Apple-friendly, small", "m4a", true, "m4a"},
        {"flac", "FLAC – lossless, large files", "flac", false, "flac"},
        {"wav", "WAV – uncompressed, very large", "wav", false, "wav"},
        {"ogg", "OGG Vorbis – open format", "ogg", true, "vorbis"},
        {"opus", "OPUS – best quality per MB", "opus", true, "opus"},
    };
    return F;
}

const AudioFormat& audioFormat(const QString& key) {
    for (const auto& f : audioFormats()) if (f.key == key) return f;
    return audioFormats().first();
}

namespace Engine {
QString toolsDir() { return QCoreApplication::applicationDirPath() + "/tools"; }
QString ytdlp() { return toolsDir() + "/yt-dlp.exe"; }
bool available() { return QFileInfo::exists(ytdlp()); }

static void hideConsole(QProcess& p) {
#ifdef Q_OS_WIN
    p.setCreateProcessArgumentsModifier([](QProcess::CreateProcessArguments* a) { a->flags |= CREATE_NO_WINDOW; });
#else
    Q_UNUSED(p);
#endif
}

// The cancel token of the download running on this thread, so the searches it does (finding the
// upload) stop with it too, not just the download step.
static thread_local CancelToken currentDownload;

QByteArray run(const QStringList& args, const CancelToken& cancelArg, const std::function<void(const QString&)>& onLine,
               int timeoutMs) {
    if (!available()) throw std::runtime_error("The download engine (yt-dlp) is missing from the tools folder.");
    const CancelToken cancel = cancelArg ? cancelArg : currentDownload;
    if (cancel && cancel->load()) throw CancelledError();
    QProcess p;
    hideConsole(p);
    QStringList full{"--encoding", "utf-8", "--ffmpeg-location", toolsDir(), "--no-warnings"};
    full += args;
    p.start(ytdlp(), full);
    if (!p.waitForStarted(15000)) throw std::runtime_error("Couldn't start the download engine.");
    QByteArray out, pending;
    QElapsedTimer t; t.start();
    while (p.state() != QProcess::NotRunning) {
        p.waitForReadyRead(150);
        QByteArray chunk = p.readAllStandardOutput();
        if (!chunk.isEmpty()) {
            out += chunk;
            if (onLine) {
                pending += chunk;
                int nl;
                while ((nl = pending.indexOf('\n')) >= 0) {
                    onLine(QString::fromUtf8(pending.left(nl)).trimmed());
                    pending.remove(0, nl + 1);
                }
            }
        }
        if ((cancel && cancel->load()) || t.elapsed() > timeoutMs) {
            p.kill(); p.waitForFinished(3000);
            if (cancel && cancel->load()) throw CancelledError();
            throw std::runtime_error("The download engine took too long.");
        }
    }
    out += p.readAllStandardOutput();
    const QByteArray err = p.readAllStandardError();
    if (p.exitCode() != 0) {
        QString msg = QString::fromUtf8(err).trimmed();
        throw std::runtime_error((msg.isEmpty() ? QString("yt-dlp failed (exit %1)").arg(p.exitCode()) : msg).toStdString());
    }
    return out;
}

QJsonObject json(const QStringList& args, const CancelToken& cancel) {
    QByteArray out = run(args, cancel);
    int i = out.indexOf('{');
    if (i < 0) throw std::runtime_error("yt-dlp returned no data");
    return QJsonDocument::fromJson(out.mid(i)).object();
}

QJsonObject search(const QString& query, int n) {
    return json({"--flat-playlist", "-J", QString("ytsearch%1:%2").arg(n).arg(query)});
}

QJsonObject info(const QString& url) { return json({"--no-playlist", "-J", url}); }

QString version() {
    try { return QString::fromUtf8(run({"--version"})).trimmed(); } catch (...) { return {}; }
}

QString update() {
    try {
        QString out = QString::fromUtf8(run({"-U"}, {}, {}, 120000));
        if (out.contains("up to date", Qt::CaseInsensitive)) return "Already up to date.";
        if (out.contains("Updated", Qt::CaseInsensitive)) return "Updated to the latest version.";
        return out.split('\n').last().trimmed().left(120);
    } catch (const std::exception& e) {
        return "Couldn't check for updates (" + friendlyError(e).left(80) + ").";
    }
}

QString fetch(Track& track, const QString& formatKey, const QString& bitrate, const CancelToken& cancel,
              const std::function<void(double, const QString&)>& onProgress) {
    // background (radio) downloads pass no callback
    const auto progress = [&onProgress](double p, const QString& msg) { if (onProgress) onProgress(p, msg); };
    const AudioFormat& fmt = audioFormat(formatKey);
    QDir jobs(Paths::localData() + "/jobs");
    const QString job = jobs.absoluteFilePath(QString::number(QDateTime::currentMSecsSinceEpoch()) + "-" +
                                              QString::number(quintptr(&track), 16));
    QDir().mkpath(job);
    auto fail = [&](auto&& e) { QDir(job).removeRecursively(); throw e; };
    struct Owner {                           // this thread's yt-dlp runs belong to this download until we return
        CancelToken old;
        explicit Owner(const CancelToken& c) : old(currentDownload) { currentDownload = c; }
        ~Owner() { currentDownload = old; }
    } owner(cancel);
    const auto stopped = [&] { return cancel && cancel->load(); };
    try {
        progress(0.02, "Finding the best version…");
        Search search;
        QString source;
        try { source = search.resolveSource(track); }
        catch (...) { if (stopped()) throw CancelledError(); throw; }   // a search we stopped isn't "no source found"
        if (stopped()) throw CancelledError();
        track.sourceUrl = source;            // a later download of this song uses the same upload

        // yt-dlp downloads + converts straight from the page; MusicHub then writes the tags and the
        // album cover itself (TagLib), which works for every format, FLAC/OGG/Opus included.
        QStringList args{"--no-playlist", "-f", "bestaudio/best", "-x", "--audio-format", fmt.codec,
                         "--audio-quality", fmt.lossy ? bitrate + "K" : "0", "-o", job + "/audio.%(ext)s",
                         "--no-mtime", "--newline", source};
        static const QRegularExpression PCT(R"(\[download\]\s+([\d.]+)%)");
        bool converting = false;
        auto output = [&]() -> QString {
            QFileInfo fi(job + "/audio." + fmt.ext);
            return fi.exists() && fi.size() > 0 ? fi.absoluteFilePath() : QString();
        };
        progress(0.06, "Downloading…");
        run(args, cancel, [&](const QString& line) {
            if (line.contains("[ExtractAudio]")) { converting = true; progress(0.9, "Converting…"); }
            else if (!converting) {
                auto m = PCT.match(line);
                if (m.hasMatch()) { double p = m.captured(1).toDouble(); progress(0.06 + 0.82 * p / 100.0, QString("Downloading… %1%").arg(int(p))); }
            }
        });
        const QString produced = output();
        if (produced.isEmpty()) throw std::runtime_error("Download finished but the converted file wasn't found.");

        progress(0.95, "Adding song info and cover…");
        QByteArray cover;
        if (!track.artworkUrl.isEmpty()) try { cover = Http::download(track.artworkUrl); } catch (...) {}
        Library::writeTags(produced, track, cover);
        progress(1.0, "Ready");
        return produced;
    } catch (const CancelledError& e) { fail(e); }
      catch (const std::runtime_error& e) { fail(e); }
    return {};
}
}  // namespace Engine
