// Settings, library, playlists, history, temp folder, saving songs and cover art.
#pragma once

#include "core.h"

#include <QCache>
#include <QColor>
#include <QImage>
#include <QMutex>
#include <QObject>
#include <QQuickAsyncImageProvider>
#include <QVariantMap>

namespace Paths {
QString roaming();     // %APPDATA%\MusicHub   (settings, playlists – shared with the old app)
QString localData();   // %LOCALAPPDATA%\MusicHub (covers, temp, caches)
}

// ---------------------------------------------------------------------------- settings
class Settings : public QObject {
    Q_OBJECT
public:
    explicit Settings(QObject* parent = nullptr);
    Q_INVOKABLE QVariant get(const QString& key) const { return data_.value(key); }
    Q_INVOKABLE void set(const QString& key, const QVariant& value);
    QVariantMap all() const { return data_; }
    QString localFolder() const;
    QString cloudRoot() const;          // cloud folder + subfolder, or "" when not set up
    QString cloudBase() const;          // the synced cloud folder itself
    bool hasCloud() const { return !cloudRoot().isEmpty(); }
    QString cloudName() const;
    static QVariantMap detectCloudFolders();
signals:
    void changed(const QString& key);
private:
    void save() const;
    QVariantMap data_;
};

// ---------------------------------------------------------------------------- library
struct LibTrack {
    QString path, title, artist, album, category, subcategory;
    qint64 durationMs = 0, added = 0;
    QString location;     // "PC" or the cloud service name
    QString root;
    QVariantMap toMap() const;
};

namespace Library {
inline const QStringList AUDIO_EXTS{"mp3", "m4a", "flac", "wav", "ogg", "opus", "aac"};
QList<LibTrack> scan(const QList<QPair<QString, QString>>& roots);   // (root, location)
/** Move to root/Category/Subcategory, tidy up empty folders. Returns the new path. */
QString move(const QString& path, const QString& root, const QString& category, const QString& subcategory);
bool moveToRecycleBin(const QString& path);
QString safeName(const QString& text, int limit = 120);
QString uniquePath(const QString& path);
QByteArray embeddedArt(const QString& path);
/** Write title/artist/album/genre/year/track + the cover (square JPEG) into any supported format. */
void writeTags(const QString& path, const Track& t, const QByteArray& coverImage);
}

// ---------------------------------------------------------------------------- playlists
class Playlists : public QObject {
    Q_OBJECT
public:
    static inline const QString FAVORITES = "Favorites";
    explicit Playlists(QObject* parent = nullptr);
    QMap<QString, QStringList> data() const { return data_; }
    QStringList names() const { return order_; }
    bool create(const QString& name);
    bool rename(const QString& from, const QString& to);
    void remove(const QString& name);
    void add(const QString& name, const QStringList& paths);
    void removeSongs(const QString& name, const QStringList& paths);
    void replace(const QHash<QString, QString>& mapping);
    void removeEverywhere(const QStringList& paths);
    bool isFavorite(const QString& path) const { return data_.value(FAVORITES).contains(path); }
    void setFavorite(const QString& path, bool on);
signals:
    void changed();
private:
    void save();
    QMap<QString, QStringList> data_;
    QStringList order_;
};

// ---------------------------------------------------------------------------- history
class History : public QObject {
    Q_OBJECT
public:
    explicit History(QObject* parent = nullptr);
    QStringList searches() const { return searches_; }
    QVariantList plays() const { return plays_; }
    void addSearch(const QString& q);
    void removeSearch(const QString& q);
    void clearSearches();
    void addPlay(const QVariantMap& entry);    // title, artist, album, art, path, time
signals:
    void changed();
private:
    void save();
    QStringList searches_;
    QVariantList plays_;
};

// ---------------------------------------------------------------------------- temp folder
namespace TempStore {
inline const QString CLOUD_FOLDER = "MusicHub Temp";
QString dir(const Settings& s);                 // where temp songs go right now (call on the UI thread)
QString save(const QString& dir, const QString& file, const QString& name);   // move in, returns new path
void clear(const Settings& s, bool unfinishedToo = true);
QPair<int, qint64> stats(const Settings& s);
}

// ---------------------------------------------------------------------------- saving
struct SavedFile { QString path, location, display; };
/** Where a kept song goes (taken from Settings on the UI thread, used on worker threads). */
struct SaveTarget { QString root, location, displayBase, cloudBase; bool cloud = false; };
namespace Saver {
SaveTarget target(const Settings& s, bool toCloud);
QString fileName(const Track& t, const QString& ext);
/** Copy a song file into your MusicHub folder (PC or cloud) under Category/Subcategory. */
SavedFile save(const SaveTarget& target, const QString& source, const Track& t);
}

namespace Library {
/** The library copy of a song (same artist + title), if you have it. */
std::optional<LibTrack> find(const QList<LibTrack>& lib, const QString& artist, const QString& title);
}

// ---------------------------------------------------------------------------- cover art
namespace ArtStore {
QString key(const QString& artist, const QString& title);
QString file(const QString& artist, const QString& title);
QImage load(const QString& path, const QString& artist, const QString& title);   // blocking
void saveFromUrl(const QString& artist, const QString& title, const QString& url);
void saveImage(const QString& artist, const QString& title, const QByteArray& bytes);
QColor color(const QImage& img);
QString catalogueArt(const QString& artist, const QString& title, bool* offline = nullptr);
}

/** image://art/<id> – covers for library songs (embedded, cached or looked up). */
class ArtProvider : public QQuickAsyncImageProvider {
public:
    QQuickImageResponse* requestImageResponse(const QString& id, const QSize& requestedSize) override;
    static QString idFor(const QString& path, const QString& artist, const QString& title);
};
