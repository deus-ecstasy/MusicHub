#include "store.h"
#include "discover.h"
#include "search.h"

#include <QBuffer>
#include <QCryptographicHash>
#include <QDateTime>
#include <QDir>
#include <QDirIterator>
#include <QFile>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QRunnable>
#include <QStandardPaths>
#include <QStorageInfo>
#include <QThreadPool>

#include <taglib/fileref.h>
#include <taglib/tag.h>
#include <taglib/tpropertymap.h>
#include <taglib/tvariant.h>

// ============================================================================ paths
namespace Paths {
QString roaming() {
    QString d = qEnvironmentVariable("APPDATA") + "/MusicHub";
    QDir().mkpath(d);
    return d;
}
QString localData() {
    QString d = qEnvironmentVariable("LOCALAPPDATA") + "/MusicHub";
    QDir().mkpath(d);
    return d;
}
}

static QJsonObject readJson(const QString& path) {
    QFile f(path);
    if (!f.open(QIODevice::ReadOnly)) return {};
    return QJsonDocument::fromJson(f.readAll()).object();
}

static void writeJson(const QString& path, const QJsonObject& o) {
    QFile f(path + ".tmp");
    if (!f.open(QIODevice::WriteOnly)) return;
    f.write(QJsonDocument(o).toJson(QJsonDocument::Indented));
    f.close();
    QFile::remove(path);
    QFile::rename(path + ".tmp", path);
}

// ============================================================================ settings
Settings::Settings(QObject* parent) : QObject(parent) {
    data_ = {{"local_folder", QStandardPaths::writableLocation(QStandardPaths::MusicLocation) + "/MusicHub"},
             {"cloud_service", ""}, {"cloud_folder", ""}, {"cloud_subfolder", "MusicHub"},
             {"default_destination", "ask"}, {"default_format", "mp3"}, {"default_bitrate", "320"},
             {"volume", 0.7}, {"appearance", "dark"}, {"temp_location", "pc"}, {"radio_ahead", 2}};
    const QVariantMap stored = readJson(Paths::roaming() + "/settings.json").toVariantMap();
    for (auto it = stored.begin(); it != stored.end(); ++it) data_.insert(it.key(), it.value());
}

void Settings::set(const QString& key, const QVariant& value) {
    if (data_.value(key) == value) return;
    data_.insert(key, value);
    save();
    emit changed(key);
}

void Settings::save() const { writeJson(Paths::roaming() + "/settings.json", QJsonObject::fromVariantMap(data_)); }

QString Settings::localFolder() const { return QDir::cleanPath(data_.value("local_folder").toString()); }
QString Settings::cloudBase() const { return QDir::cleanPath(data_.value("cloud_folder").toString()); }
QString Settings::cloudRoot() const {
    const QString base = data_.value("cloud_folder").toString();
    if (base.isEmpty()) return {};
    const QString sub = data_.value("cloud_subfolder").toString().trimmed();
    return QDir::cleanPath(sub.isEmpty() ? base : base + "/" + sub);
}
QString Settings::cloudName() const {
    const QString s = data_.value("cloud_service").toString();
    return s.isEmpty() ? "Cloud" : s;
}

QVariantMap Settings::detectCloudFolders() {
    QVariantMap found;
    const QString home = QDir::homePath();
    for (auto var : {"OneDrive", "OneDriveConsumer", "OneDriveCommercial"}) {
        const QString p = qEnvironmentVariable(var);
        if (!p.isEmpty() && QFileInfo(p).isDir() && !found.contains("OneDrive")) found["OneDrive"] = QDir::cleanPath(p);
    }
    if (!found.contains("OneDrive") && QFileInfo(home + "/OneDrive").isDir()) found["OneDrive"] = home + "/OneDrive";
    for (char l = 'A'; l <= 'Z'; ++l)
        for (auto name : {"My Drive", "Mi unidad", "Meine Ablage"}) {
            const QString p = QString("%1:/%2").arg(l).arg(name);
            if (!found.contains("Google Drive") && QFileInfo(p).isDir()) found["Google Drive"] = p;
        }
    for (auto p : {home + "/Google Drive", home + "/My Drive"})
        if (!found.contains("Google Drive") && QFileInfo(p).isDir()) found["Google Drive"] = p;
    if (QFileInfo(home + "/Dropbox").isDir()) found["Dropbox"] = home + "/Dropbox";
    const QJsonObject db = readJson(qEnvironmentVariable("LOCALAPPDATA") + "/Dropbox/info.json");
    for (const auto& v : db) {
        const QString p = v.toObject().value("path").toString();
        if (!p.isEmpty() && QFileInfo(p).isDir() && !found.contains("Dropbox")) found["Dropbox"] = QDir::cleanPath(p);
    }
    for (auto p : {home + "/iCloudDrive", home + "/iCloud Drive"}) if (QFileInfo(p).isDir()) found["iCloud Drive"] = p;
    if (QFileInfo(home + "/Box").isDir()) found["Box"] = home + "/Box";
    return found;
}

// ============================================================================ library
QVariantMap LibTrack::toMap() const {
    return {{"path", path}, {"title", title}, {"artist", artist}, {"album", album}, {"category", category},
            {"subcategory", subcategory}, {"durationMs", durationMs}, {"added", added}, {"location", location},
            {"lib", true}};
}

namespace Library {
static QString ts(const TagLib::String& s) { return QString::fromStdWString(s.toWString()).trimmed(); }

QString safeName(const QString& text, int limit) {
    QString t = text;
    t.remove(QRegularExpression(R"([<>:"/\\|?*\x00-\x1f])"));
    t = t.trimmed();
    while (t.endsWith('.') || t.endsWith(' ')) t.chop(1);
    while (t.startsWith('.') || t.startsWith(' ')) t.remove(0, 1);
    t = t.left(limit);
    return t.isEmpty() ? "Unknown" : t;
}

QString uniquePath(const QString& path) {
    if (!QFileInfo::exists(path)) return path;
    QFileInfo fi(path);
    for (int i = 2;; ++i) {
        const QString p = fi.dir().filePath(QString("%1 (%2).%3").arg(fi.completeBaseName()).arg(i).arg(fi.suffix()));
        if (!QFileInfo::exists(p)) return p;
    }
}

QByteArray embeddedArt(const QString& path) {
    TagLib::FileRef f(reinterpret_cast<const wchar_t*>(path.utf16()), false);
    if (f.isNull()) return {};
    const auto pics = f.complexProperties("PICTURE");
    for (const auto& m : pics) {
        auto it = m.find("data");
        if (it != m.end()) {
            const TagLib::ByteVector bv = it->second.toByteVector();
            if (!bv.isEmpty()) return QByteArray(bv.data(), int(bv.size()));
        }
    }
    return {};
}

void writeTags(const QString& path, const Track& t, const QByteArray& coverImage) {
    TagLib::FileRef f(reinterpret_cast<const wchar_t*>(path.utf16()), false);
    if (f.isNull()) return;
    auto tl = [](const QString& s) { return TagLib::String(s.toStdWString()); };
    TagLib::PropertyMap props = f.properties();
    props.replace("TITLE", TagLib::StringList(tl(t.title)));
    if (!t.artist.isEmpty()) props.replace("ARTIST", TagLib::StringList(tl(t.artist)));
    if (!t.album.isEmpty()) props.replace("ALBUM", TagLib::StringList(tl(t.album)));
    props.replace("GENRE", TagLib::StringList(tl(t.genre.isEmpty() ? t.subcategory : t.genre)));
    if (!t.year.isEmpty()) props.replace("DATE", TagLib::StringList(tl(t.year)));
    if (t.trackNumber > 0) props.replace("TRACKNUMBER", TagLib::StringList(tl(QString::number(t.trackNumber))));
    f.setProperties(props);
    if (!coverImage.isEmpty()) {
        QImage img;
        if (img.loadFromData(coverImage)) {
            // square cover (video thumbnails are 16:9), max 600px, as JPEG
            const int side = std::min(img.width(), img.height());
            img = img.copy((img.width() - side) / 2, (img.height() - side) / 2, side, side);
            if (side > 600) img = img.scaled(600, 600, Qt::IgnoreAspectRatio, Qt::SmoothTransformation);
            QByteArray jpg; QBuffer buf(&jpg); buf.open(QIODevice::WriteOnly);
            img.convertToFormat(QImage::Format_RGB32).save(&buf, "JPG", 90);
            TagLib::VariantMap pic;
            pic["data"] = TagLib::ByteVector(jpg.constData(), unsigned(jpg.size()));
            pic["pictureType"] = TagLib::String("Front Cover");
            pic["mimeType"] = TagLib::String("image/jpeg");
            pic["description"] = TagLib::String("Cover");
            f.setComplexProperties("PICTURE", {pic});
        }
    }
    f.save();
}

QList<LibTrack> scan(const QList<QPair<QString, QString>>& roots) {
    // tag cache: path -> {mtime, size, title, artist, album, ms}
    const QString cachePath = Paths::localData() + "/library-cache.json";
    QJsonObject cache = readJson(cachePath), next;
    QList<LibTrack> out;
    QSet<QString> seen;
    for (const auto& [root, location] : roots) {
        if (root.isEmpty() || !QFileInfo(root).isDir()) continue;
        QDirIterator it(root, QDir::Files | QDir::NoDotAndDotDot, QDirIterator::Subdirectories);
        while (it.hasNext()) {
            const QString p = it.next();
            const QFileInfo fi(p);
            if (!AUDIO_EXTS.contains(fi.suffix().toLower()) || fi.fileName().startsWith(".mh_")) continue;
            const QString rel = QDir(root).relativeFilePath(p);
            const QStringList parts = rel.split('/');
            if (parts.size() > 1 && parts.first() == TempStore::CLOUD_FOLDER) continue;
            const QString key = fi.canonicalFilePath().toLower();
            if (seen.contains(key)) continue;
            seen.insert(key);

            LibTrack t;
            t.path = QDir::cleanPath(p); t.root = root; t.location = location;
            t.added = fi.lastModified().toMSecsSinceEpoch();
            const QJsonObject c = cache.value(t.path).toObject();
            if (c.value("mtime").toDouble() == double(t.added) && c.value("size").toDouble() == double(fi.size())) {
                t.title = c.value("title").toString(); t.artist = c.value("artist").toString();
                t.album = c.value("album").toString(); t.durationMs = qint64(c.value("ms").toDouble());
            } else {
                TagLib::FileRef f(reinterpret_cast<const wchar_t*>(p.utf16()), true, TagLib::AudioProperties::Fast);
                if (!f.isNull() && f.tag()) {
                    t.title = ts(f.tag()->title()); t.artist = ts(f.tag()->artist()); t.album = ts(f.tag()->album());
                }
                if (!f.isNull() && f.audioProperties()) t.durationMs = f.audioProperties()->lengthInMilliseconds();
            }
            next.insert(t.path, QJsonObject{{"mtime", double(t.added)}, {"size", double(fi.size())}, {"title", t.title},
                                            {"artist", t.artist}, {"album", t.album}, {"ms", double(t.durationMs)}});
            const QString stem = fi.completeBaseName();
            if (t.title.isEmpty()) {
                const int i = stem.indexOf(" - ");
                if (i >= 0) { if (t.artist.isEmpty()) t.artist = stem.left(i); t.title = stem.mid(i + 3); }
                else t.title = stem;
            }
            t.category = parts.size() >= 2 ? parts[0] : "Other";
            t.subcategory = parts.size() >= 3 ? parts[1] : "Uncategorized";
            out << t;
        }
    }
    writeJson(cachePath, next);
    std::sort(out.begin(), out.end(), [](const LibTrack& a, const LibTrack& b) {
        const int c = a.artist.compare(b.artist, Qt::CaseInsensitive);
        return c != 0 ? c < 0 : a.title.compare(b.title, Qt::CaseInsensitive) < 0;
    });
    return out;
}

QString move(const QString& path, const QString& root, const QString& category, const QString& subcategory) {
    const QFileInfo src(path);
    const QString destDir = QDir::cleanPath(root + "/" + safeName(category) + "/" + safeName(subcategory));
    if (QDir::cleanPath(src.absolutePath()).compare(destDir, Qt::CaseInsensitive) == 0) return path;
    QDir().mkpath(destDir);
    const QString dest = uniquePath(destDir + "/" + src.fileName());
    if (!QFile::rename(path, dest)) {
        const bool copied = QFile::copy(path, dest);
        if (!copied || !QFile::remove(path)) {
            if (copied) QFile::remove(dest);            // the old file is stuck: don't leave the song there twice
            throw std::runtime_error("Couldn't move the file (is it open somewhere else?).");
        }
    }
    // remove the old Subcategory / Category folders if they're now empty (never the root)
    QDir old = src.absoluteDir();
    for (int i = 0; i < 2; ++i) {
        if (QDir::cleanPath(old.absolutePath()).compare(QDir::cleanPath(root), Qt::CaseInsensitive) == 0) break;
        if (!old.entryList(QDir::AllEntries | QDir::NoDotAndDotDot | QDir::Hidden).isEmpty()) break;
        const QString name = old.dirName();
        old.cdUp();
        old.rmdir(name);
    }
    return dest;
}

bool moveToRecycleBin(const QString& path) { return QFile::moveToTrash(path); }
}  // namespace Library

// ============================================================================ playlists
Playlists::Playlists(QObject* parent) : QObject(parent) {
    // same playlists.json as the old app: { "name": ["C:/path/song.mp3", ...] }
    QFile f(Paths::roaming() + "/playlists.json");
    if (f.open(QIODevice::ReadOnly)) {
        const QByteArray raw = f.readAll();
        // keep the file's order of playlists
        const QJsonObject o = QJsonDocument::fromJson(raw).object();
        QList<QPair<qsizetype, QString>> pos;
        for (auto it = o.begin(); it != o.end(); ++it) {
            QStringList l;
            for (const auto& v : it.value().toArray()) l << QDir::cleanPath(v.toString());
            data_.insert(it.key(), l);
            pos.append({raw.indexOf(QJsonDocument(QJsonArray{it.key()}).toJson(QJsonDocument::Compact).mid(1).chopped(1)), it.key()});
        }
        std::sort(pos.begin(), pos.end());
        for (const auto& [p, n] : pos) order_ << n;
    }
}

void Playlists::save() {
    // write in our order (QJsonObject sorts keys, so build the text by hand)
    QByteArray out = "{\n";
    for (int i = 0; i < order_.size(); ++i) {
        QJsonArray arr; for (const auto& p : data_.value(order_[i])) arr << p;
        out += "  " + QJsonDocument(QJsonArray{order_[i]}).toJson(QJsonDocument::Compact).mid(1).chopped(1) + ": " +
               QJsonDocument(arr).toJson(QJsonDocument::Compact) + (i + 1 < order_.size() ? ",\n" : "\n");
    }
    out += "}\n";
    QFile f(Paths::roaming() + "/playlists.json");
    if (f.open(QIODevice::WriteOnly)) f.write(out);
    emit changed();
}

bool Playlists::create(const QString& name) {
    if (name.trimmed().isEmpty() || data_.contains(name)) return false;
    data_.insert(name, {}); order_ << name; save(); return true;
}
bool Playlists::rename(const QString& from, const QString& to) {
    if (to.trimmed().isEmpty() || data_.contains(to) || !data_.contains(from)) return false;
    data_.insert(to, data_.take(from)); order_[order_.indexOf(from)] = to; save(); return true;
}
void Playlists::remove(const QString& name) { data_.remove(name); order_.removeAll(name); save(); }
void Playlists::add(const QString& name, const QStringList& paths) {
    if (!data_.contains(name)) { data_.insert(name, {}); order_ << name; }
    QStringList& l = data_[name];
    for (const auto& p : paths) if (!l.contains(p)) l << p;
    save();
}
void Playlists::removeSongs(const QString& name, const QStringList& paths) {
    if (!data_.contains(name)) return;
    for (const auto& p : paths) data_[name].removeAll(p);
    save();
}
void Playlists::replace(const QHash<QString, QString>& mapping) {
    bool changedAny = false;
    for (auto it = data_.begin(); it != data_.end(); ++it)
        for (auto& p : *it) if (mapping.contains(p) && mapping[p] != p) { p = mapping[p]; changedAny = true; }
    if (changedAny) save();
}
void Playlists::removeEverywhere(const QStringList& paths) {
    bool changedAny = false;
    for (auto it = data_.begin(); it != data_.end(); ++it)
        for (const auto& p : paths) changedAny |= it->removeAll(p) > 0;
    if (changedAny) save();
}
void Playlists::setFavorite(const QString& path, bool on) {
    if (on) add(FAVORITES, {path}); else removeSongs(FAVORITES, {path});
}

// ============================================================================ history
History::History(QObject* parent) : QObject(parent) {
    const QJsonObject o = readJson(Paths::roaming() + "/history.json");
    for (const auto& v : o.value("searches").toArray()) searches_ << v.toString();
    plays_ = o.value("plays").toArray().toVariantList();
}
void History::save() {
    writeJson(Paths::roaming() + "/history.json",
              QJsonObject{{"searches", QJsonArray::fromStringList(searches_)}, {"plays", QJsonArray::fromVariantList(plays_)}});
    emit changed();
}
void History::addSearch(const QString& q0) {
    const QString q = q0.trimmed();
    if (q.isEmpty()) return;
    searches_.erase(std::remove_if(searches_.begin(), searches_.end(), [&](const QString& s) { return s.compare(q, Qt::CaseInsensitive) == 0; }), searches_.end());
    searches_.prepend(q);
    while (searches_.size() > 20) searches_.removeLast();
    save();
}
void History::removeSearch(const QString& q) { searches_.removeAll(q); save(); }
void History::clearSearches() { searches_.clear(); save(); }
void History::addPlay(const QVariantMap& e) {
    if (e.value("title").toString().isEmpty()) return;
    const QString key = SongMatch::songKey(e.value("artist").toString(), e.value("title").toString());
    QVariantList next{e};
    for (const auto& v : plays_) {
        const auto m = v.toMap();
        if (SongMatch::songKey(m.value("artist").toString(), m.value("title").toString()) != key) next << v;
        if (next.size() >= 20) break;
    }
    plays_ = next;
    save();
}

// ============================================================================ temp folder
namespace TempStore {
static bool useCloud(const Settings& s) { return s.get("temp_location").toString() == "cloud" && s.hasCloud(); }
QString dir(const Settings& s) {
    const QString d = useCloud(s) ? s.cloudBase() + "/" + CLOUD_FOLDER : Paths::localData() + "/temp";
    QDir().mkpath(d);
    return d;
}
QString save(const QString& dir, const QString& file, const QString& name) {
    QDir().mkpath(dir);
    const QString target = Library::uniquePath(dir + "/" + name);
    if (!QFile::rename(file, target)) {
        if (!QFile::copy(file, target)) throw std::runtime_error("Couldn't write the song to the temp folder.");
        QFile::remove(file);
    }
    return target;
}
void clear(const Settings& s, bool unfinishedToo) {
    QDir(Paths::localData() + "/temp").removeRecursively();
    if (s.hasCloud()) QDir(s.cloudBase() + "/" + CLOUD_FOLDER).removeRecursively();
    if (unfinishedToo) QDir(Paths::localData() + "/jobs").removeRecursively();
}
QPair<int, qint64> stats(const Settings& s) {
    int n = 0; qint64 bytes = 0;
    QDirIterator it(dir(s), QDir::Files);
    while (it.hasNext()) { it.next(); ++n; bytes += it.fileInfo().size(); }
    return {n, bytes};
}
}

// ============================================================================ saving
namespace Saver {
QString fileName(const Track& t, const QString& ext) { return Library::safeName(t.display()) + "." + ext; }

SaveTarget target(const Settings& s, bool toCloud) {
    const bool cloud = toCloud && s.hasCloud();
    return {cloud ? s.cloudRoot() : s.localFolder(), cloud ? s.cloudName() : "PC", cloud ? s.cloudName() : "", s.cloudBase(), cloud};
}

SavedFile save(const SaveTarget& tg, const QString& source, const Track& t) {
    const QString dir = tg.root + "/" + Library::safeName(t.category.isEmpty() ? "Other" : t.category) + "/" +
                        Library::safeName(t.subcategory.isEmpty() ? "Uncategorized" : t.subcategory);
    QDir().mkpath(dir);
    const QString target = Library::uniquePath(dir + "/" + fileName(t, QFileInfo(source).suffix()));
    if (!QFile::copy(source, target)) throw std::runtime_error("Couldn't save the song into your MusicHub folder.");
    const QString shown = tg.cloud ? tg.displayBase + "/" + QDir(tg.cloudBase).relativeFilePath(target)
                                   : QDir::toNativeSeparators(target);
    return {QDir::cleanPath(target), tg.location, shown};
}
}

namespace Library {
std::optional<LibTrack> find(const QList<LibTrack>& lib, const QString& artist, const QString& title) {
    // (the same version: owning a remix doesn't mean you have the original)
    const SongMatch::Id want = SongMatch::id(artist, title);
    for (const auto& l : lib) if (SongMatch::same(SongMatch::id(l.artist, l.title), want)) return l;
    return std::nullopt;
}
}

// ============================================================================ cover art
namespace ArtStore {
static QMutex mutex;
static QCache<QString, QImage> memory(80);
static QHash<QString, qint64> unreachable;     // looked up while offline: try again in a few minutes

QString key(const QString& artist, const QString& title) {
    return QCryptographicHash::hash(SongMatch::songKey(artist, title).toUtf8(),
                                    QCryptographicHash::Md5).toHex();
}
static QString dir() { const QString d = Paths::localData() + "/art"; QDir().mkpath(d); return d; }
QString file(const QString& artist, const QString& title) { return dir() + "/" + key(artist, title) + ".jpg"; }

void saveImage(const QString& artist, const QString& title, const QByteArray& bytes) {
    QImage img;
    if (!img.loadFromData(bytes)) return;
    if (img.width() > 512) img = img.scaled(512, 512, Qt::KeepAspectRatioByExpanding, Qt::SmoothTransformation);
    img.save(file(artist, title), "JPG", 88);
    QFile::remove(dir() + "/" + key(artist, title) + ".none");
    QMutexLocker l(&mutex);
    memory.insert(key(artist, title), new QImage(img));
}

void saveFromUrl(const QString& artist, const QString& title, const QString& url) {
    if (url.isEmpty()) return;
    try { saveImage(artist, title, Http::download(url)); } catch (...) {}
}

QString catalogueArt(const QString& artist, const QString& title, bool* offline) {
    QString clean = Text::stripFeat(title);
    clean.replace(QRegularExpression(R"(\s+(ft|feat)\.?\s.*$)", QRegularExpression::CaseInsensitiveOption), "");
    clean.replace(QRegularExpression(R"(\s*[(\[].*?[)\]])"), "");
    clean = clean.trimmed();
    const QString term = (artist + " " + clean).trimmed();
    if (term.isEmpty()) return {};
    const QString main = Text::clean(Recommend::mainArtist(artist));
    const SongMatch::Id want = SongMatch::id(artist, title);
    auto pick = [&](const QList<std::tuple<QString, QString, QString>>& cands, bool trustTop) -> QString {
        double best = -1; QString bestArt;
        for (int i = 0; i < cands.size(); ++i) {
            const auto& [a0, t0, art] = cands[i];
            if (art.isEmpty()) continue;
            const double ts = Text::sim(Text::stripFeat(t0), clean);
            const QString a = Text::clean(a0);
            const bool artistOk = main.isEmpty() || a.contains(main) || main.contains(a) || Text::sim(a, main) > 0.7;
            // (0.8: "Boy in Luv" must not give "Boy With Luv" its cover; last: Deezer's top hit under a group name)
            const bool same = SongMatch::same(want, SongMatch::id(a0, t0));
            const bool ok = same || (ts >= 0.8 && artistOk) || (trustTop && i == 0 && ts >= 0.9);
            const double score = ts + (artistOk ? 0.5 : 0.0) + (same ? 1.0 : 0.0);
            if (ok && score > best) { best = score; bestArt = art; }
        }
        return bestArt;
    };
    try {
        QList<std::tuple<QString, QString, QString>> c;
        for (const auto& v : Http::getObject("https://itunes.apple.com/search",
                 {{"term", term}, {"entity", "song"}, {"media", "music"}, {"limit", "10"}}).value("results").toArray()) {
            const auto o = v.toObject();
            c.append({o.value("artistName").toString(), o.value("trackName").toString(), o.value("artworkUrl100").toString()});
        }
        const QString a = pick(c, false);
        if (!a.isEmpty()) return Search::hiResArt(a);
    } catch (...) { if (offline) *offline = true; }
    try {
        QList<std::tuple<QString, QString, QString>> c;
        for (const auto& v : Http::getObject("https://api.deezer.com/search", {{"q", term}, {"limit", "8"}}).value("data").toArray()) {
            const auto o = v.toObject();
            c.append({o.value("artist").toObject().value("name").toString(), o.value("title").toString(),
                      o.value("album").toObject().value("cover_big").toString()});
        }
        return pick(c, true);
    } catch (...) { if (offline) *offline = true; }
    return {};
}

QImage load(const QString& path, const QString& artist, const QString& title) {
    const QString k = key(artist, title);
    { QMutexLocker l(&mutex); if (auto* img = memory.object(k)) return *img; }
    QImage img;
    if (img.load(file(artist, title))) { QMutexLocker l(&mutex); memory.insert(k, new QImage(img)); return img; }
    if (!path.isEmpty() && QFileInfo::exists(path)) {
        const QByteArray bytes = Library::embeddedArt(path);
        if (!bytes.isEmpty()) { saveImage(artist, title, bytes); img.load(file(artist, title)); if (!img.isNull()) return img; }
    }
    const QString miss = dir() + "/" + k + ".none";
    if (QFileInfo::exists(miss) && QFileInfo(miss).lastModified().msecsTo(QDateTime::currentDateTime()) < 3LL * 86400000) return {};
    const qint64 now = QDateTime::currentMSecsSinceEpoch();
    { QMutexLocker l(&mutex); if (now - unreachable.value(k, 0) < 3 * 60000) return {}; }
    bool offline = false;
    const QString url = catalogueArt(artist, title, &offline);
    if (!url.isEmpty()) saveFromUrl(artist, title, url);
    if (img.load(file(artist, title))) return img;
    // "no cover" is only remembered when the catalogues really answered
    if (offline || !url.isEmpty()) { QMutexLocker l(&mutex); unreachable.insert(k, now); return {}; }
    QFile m(miss); m.open(QIODevice::WriteOnly); m.close();
    return {};
}

QColor color(const QImage& img) {
    if (img.isNull()) return QColor("#2E1F66");
    const QImage small = img.scaled(12, 12, Qt::IgnoreAspectRatio, Qt::SmoothTransformation).convertToFormat(QImage::Format_RGB32);
    long r = 0, g = 0, b = 0;
    for (int y = 0; y < 12; ++y) for (int x = 0; x < 12; ++x) { QRgb c = small.pixel(x, y); r += qRed(c); g += qGreen(c); b += qBlue(c); }
    QColor c(int(r / 144), int(g / 144), int(b / 144));
    float h, s, v; c.getHsvF(&h, &s, &v);
    return QColor::fromHsvF(h < 0 ? 0 : h, std::max(s, 0.45f), std::clamp(v, 0.30f, 0.45f));
}
}  // namespace ArtStore

// ---------------------------------------------------------------------------- image provider
namespace {
class ArtResponse : public QQuickImageResponse, public QRunnable {
public:
    ArtResponse(QString id, QSize size) : id_(std::move(id)), size_(size) { setAutoDelete(false); }
    QQuickTextureFactory* textureFactory() const override { return QQuickTextureFactory::textureFactoryForImage(image_); }
    void run() override {
        const QByteArray raw = QByteArray::fromBase64(id_.toUtf8(), QByteArray::Base64UrlEncoding);
        const QJsonObject o = QJsonDocument::fromJson(raw).object();
        QImage img = ArtStore::load(o.value("p").toString(), o.value("a").toString(), o.value("t").toString());
        // (no cover: stays empty – the UI shows its neon placeholder underneath)
        if (size_.isValid() && !img.isNull()) img = img.scaled(size_, Qt::KeepAspectRatioByExpanding, Qt::SmoothTransformation);
        image_ = img;
        emit finished();
    }
private:
    QString id_; QSize size_; QImage image_;
};
}

QQuickImageResponse* ArtProvider::requestImageResponse(const QString& id, const QSize& requestedSize) {
    auto* r = new ArtResponse(id, requestedSize);
    static QThreadPool pool;
    pool.setMaxThreadCount(4);
    pool.start(r);
    return r;
}

QString ArtProvider::idFor(const QString& path, const QString& artist, const QString& title) {
    return QString::fromUtf8(QJsonDocument(QJsonObject{{"p", path}, {"a", artist}, {"t", title}}).toJson(QJsonDocument::Compact)
                                 .toBase64(QByteArray::Base64UrlEncoding | QByteArray::OmitTrailingEquals));
}
