#include "app.h"
#include "async.h"
#include "engine.h"

#include <QDateTime>
#include <QDesktopServices>
#include <QDir>
#include <QFileInfo>
#include <QPointer>
#include <QProcess>
#include <QQuickWindow>
#include <QRandomGenerator>
#include <QUrl>
#include <QtConcurrent>

namespace {
const QString SEP = QString::fromUtf8(" › ");

QVariantMap candidateMap(const Candidate& c, const QString& genre) {
    return {{"title", c.title}, {"artist", c.artist}, {"album", c.album}, {"duration", c.duration}, {"artworkUrl", c.cover},
            {"thumbUrl", c.cover}, {"explicit", c.isExplicit ? "explicit" : "notExplicit"}, {"hasExplicit", c.isExplicit},
            {"source", "Deezer"}, {"genre", genre}, {"rank", c.rank}, {"display", c.artist + " - " + c.title}};
}
Candidate candidateFrom(const QVariantMap& m) {
    Candidate c;
    c.title = m.value("title").toString(); c.artist = m.value("artist").toString(); c.album = m.value("album").toString();
    c.duration = m.value("duration").toDouble(); c.cover = m.value("artworkUrl").toString();
    c.isExplicit = m.value("hasExplicit").toBool(); c.rank = m.value("rank").toInt(); c.source = "top";
    return c;
}
QVariantList trackList(const QList<Track>& l) { QVariantList v; for (const auto& t : l) v << t.toMap(); return v; }
}  // namespace

App::App(QObject* parent)
    : QObject(parent),
      radio_(&settings_, &player_, [this] { return library_; }) {
    player_.setVolume(settings_.get("volume").toDouble());
    search_ = {{"state", "welcome"}};
    connect(&playlists_, &Playlists::changed, this, &App::playlistsChanged);
    connect(&history_, &History::changed, this, &App::historyChanged);
    connect(&settings_, &Settings::changed, this, &App::settingsChanged);
    connect(&player_, &Player::message, this, &App::message);
    connect(&radio_, &Radio::notice, this, &App::message);
    connect(&player_, &Player::volumeChanged, this, [this] { settings_.set("volume", player_.volume()); });
    connect(&player_, &Player::currentChanged, this, &App::recordPlay);
    // a fresh start means you'd stopped listening: empty the temp folder left from last time
    TempStore::clear(settings_);
    startEngine();
    rescan();
}

void App::onQuit() {
    radio_.stop();
    for (const auto& j : jobs_) if (j.cancel) j.cancel->store(true);
    TempStore::clear(settings_);       // you stopped listening: drop songs you didn't keep
}

// ============================================================================ engine
void App::startEngine() {
    engine_ = {{"status", Engine::available() ? "starting" : "missing"}, {"version", ""}, {"note", ""}};
    emit engineChanged();
    if (!Engine::available()) return;
    const qint64 last = settings_.get("ytdlp_last_update").toLongLong();
    const bool due = QDateTime::currentMSecsSinceEpoch() - last > 24LL * 3600 * 1000;
    if (due) settings_.set("ytdlp_last_update", QDateTime::currentMSecsSinceEpoch());
    runAsync(this, [] { return Engine::version(); }, [this, due](const QString& v) {
        engine_ = {{"status", "ready"}, {"version", v}, {"note", ""}};
        emit engineChanged();
        if (!due) return;
        // the daily update goes on in the background: you can play songs meanwhile
        runAsync(this, [] { const QString note = Engine::update(); return QPair<QString, QString>(Engine::version(), note); },
                 [this](const QPair<QString, QString>& r) {
            engine_ = {{"status", "ready"}, {"version", r.first}, {"note", r.second}};
            emit engineChanged();
        });
    });
}

void App::updateEngine() {
    engine_["status"] = "updating"; emit engineChanged();
    runAsync(this, [] { const QString note = Engine::update(); return QPair<QString, QString>(note, Engine::version()); },
             [this](const QPair<QString, QString>& r) {
                 engine_ = {{"status", "ready"}, {"version", r.second}, {"note", r.first}};
                 settings_.set("ytdlp_last_update", QDateTime::currentMSecsSinceEpoch());
                 emit engineChanged();
             });
}

// ============================================================================ library
QVariantList App::tracks() const { QVariantList v; for (const auto& t : library_) v << t.toMap(); return v; }

QVariantMap App::categories() const {
    auto all = Categorize::allCategories();
    for (const auto& t : library_) if (!all.value(t.category).contains(t.subcategory)) all[t.category] << t.subcategory;
    QVariantMap m;
    for (auto it = all.begin(); it != all.end(); ++it) { QStringList l = it.value(); l.sort(Qt::CaseInsensitive); m.insert(it.key(), l); }
    return m;
}

QList<Song> App::songs() const {
    QList<Song> s;
    for (const auto& t : library_) s.append({t.artist, t.title, t.category, t.subcategory, t.added, t.path});
    return s;
}

std::optional<LibTrack> App::byPath(const QString& path) const {
    for (const auto& t : library_) if (t.path.compare(path, Qt::CaseInsensitive) == 0) return t;
    return std::nullopt;
}

void App::rescan() {
    const int token = ++scanToken_;
    scanning_ = true; emit libraryChanged();
    QList<QPair<QString, QString>> roots{{settings_.localFolder(), "PC"}};
    if (settings_.hasCloud() && settings_.cloudRoot() != settings_.localFolder()) roots.append({settings_.cloudRoot(), settings_.cloudName()});
    runAsync(this, [roots] { return Library::scan(roots); }, [this, token](const QList<LibTrack>& list) {
        if (token != scanToken_) return;
        library_ = list;
        scanning_ = false;
        emit libraryChanged();
        refreshHome();
    });
}

QueueItem App::libItem(const LibTrack& t, const QString& context) const {
    QueueItem q;
    q.id = t.path; q.path = t.path; q.title = t.title; q.artist = t.artist; q.album = t.album;
    q.context = context.isEmpty() ? QStringList{"Library", t.category, t.subcategory}.join(SEP) : context;
    return q;
}

void App::play(const QStringList& paths, int index, bool shuffle, const QString& from) {
    QList<QueueItem> items;
    int start = 0;
    for (int i = 0; i < paths.size(); ++i) {
        auto t = byPath(paths[i]);
        if (!t) continue;
        if (i == index) start = int(items.size());
        items << libItem(*t, from);
    }
    if (items.isEmpty()) return;
    ++playToken_;
    radio_.stop();
    player_.setQueue(items, shuffle ? QRandomGenerator::global()->bounded(int(items.size())) : start, shuffle);
}

void App::playNext(const QString& path) {
    auto t = byPath(path);
    if (!t) return;
    if (!player_.hasMedia()) { play({path}); return; }
    player_.insert(player_.currentIndex() + 1, libItem(*t, "Queue"));
}

void App::enqueuePath(const QString& path) { if (auto t = byPath(path)) radio_.enqueueLibrary(*t); }

void App::recategorize(const QStringList& paths, const QString& category, const QString& subcategory) {
    QList<LibTrack> items;
    for (const auto& p : paths) if (auto t = byPath(p)) items << *t;
    // Windows won't move a file that's open, so the playing song is closed for a moment
    if (std::any_of(items.begin(), items.end(), [this](const LibTrack& t) { return t.path == player_.currentId(); })) player_.suspend();
    runAsync(this, [items, category, subcategory] {
        QHash<QString, QString> moved; QStringList failed;
        for (const auto& t : items) {
            try { moved.insert(t.path, QDir::cleanPath(Library::move(t.path, t.root, category, subcategory))); }
            catch (const std::exception& e) { failed << t.title + ": " + friendlyError(e); }
        }
        return QPair<QHash<QString, QString>, QStringList>(moved, failed);
    }, [this, category, subcategory](const QPair<QHash<QString, QString>, QStringList>& r) {
        playlists_.replace(r.first);
        radio_.filesChanged(r.first, {});
        // the playing song may have moved: point the queue at the new file
        for (int i = 0; i < player_.count(); ++i) {
            const auto& q = player_.at(i);
            if (r.first.contains(q.id) && r.first[q.id] != q.id) {
                QueueItem n = q; n.id = n.path = r.first[q.id];
                if (n.context.startsWith("Library")) n.context = QStringList{"Library", category, subcategory}.join(SEP);
                player_.replaceItem(i, n);
            }
        }
        player_.resume();
        if (!r.first.isEmpty()) emit message(QString("Moved %1 song%2 to %3 › %4").arg(r.first.size()).arg(r.first.size() == 1 ? "" : "s").arg(category, subcategory));
        if (!r.second.isEmpty()) emit message("Couldn't move: " + r.second.mid(0, 3).join("; "));
        rescan();
    });
}

void App::deleteFiles(const QStringList& paths) {
    QStringList gone, failed;
    for (const auto& p : paths) {
        if (player_.currentId() == p) player_.removeAt(player_.currentIndex());
        (Library::moveToRecycleBin(p) ? gone : failed) << p;
    }
    QSet<QString> ids(gone.begin(), gone.end());
    player_.removeIds(ids);
    radio_.filesChanged({}, ids);
    playlists_.removeEverywhere(gone);
    if (!gone.isEmpty()) emit message(QString("Moved %1 song%2 to the Recycle Bin").arg(gone.size()).arg(gone.size() == 1 ? "" : "s"));
    if (!failed.isEmpty()) emit message(QString("Couldn't delete %1 file(s) – are they open elsewhere?").arg(failed.size()));
    rescan();
}

void App::reveal(const QString& path) {
    QProcess::startDetached("explorer.exe", {"/select,", QDir::toNativeSeparators(path)});
}

QString App::artId(const QString& path, const QString& artist, const QString& title) const {
    return ArtProvider::idFor(path, artist, title);
}

// ============================================================================ instant play
void App::playTrack(const QVariantMap& track, const QString& from) { ++playToken_; radio_.start(Track::fromMap(track), from); }
void App::enqueue(const QVariantMap& track) { radio_.enqueue(Track::fromMap(track)); }

void App::playArtistRadio(const QString& seed, const QStringList& lean, const QString& label0) {
    const QString label = label0.isEmpty() ? "Artist radio" + SEP + seed : label0;
    const QStringList artists = lean.isEmpty() ? QStringList{seed} : lean;
    const QList<LibTrack> lib = library_;
    const int token = ++playToken_;
    runAsync(this, [seed, lib]() -> std::optional<Track> {
        QList<LibTrack> mine;
        for (const auto& l : lib) if (Recommend::artistKey(l.artist) == Recommend::artistKey(seed)) mine << l;
        if (!mine.isEmpty()) {
            const auto& l = mine[QRandomGenerator::global()->bounded(int(mine.size()))];
            Track t; t.title = l.title; t.artist = l.artist; t.album = l.album; t.category = l.category; t.subcategory = l.subcategory;
            t.source = "Library"; return t;
        }
        try {
            RadioBrain brain;
            const qint64 id = brain.artistId(seed);
            if (!id) return std::nullopt;
            const auto top = brain.topOf(id, 5);
            if (top.isEmpty()) return std::nullopt;
            return brain.toTrack(Search(), top[QRandomGenerator::global()->bounded(int(top.size()))], "");
        } catch (...) { return std::nullopt; }
    }, [this, seed, artists, label, token](const std::optional<Track>& first) {
        if (token != playToken_) return;
        if (!first) { emit message("Couldn't find songs by " + seed + " right now."); return; }
        radio_.startSeeded(*first, artists, label);
    });
}

void App::playMix(const QVariantMap& mix) {
    playArtistRadio(mix.value("seed").toString(), mix.value("artists").toStringList(),
                    "Home" + SEP + "Daily Mix " + QString::number(mix.value("number").toInt()));
}

void App::playCandidate(const QVariantMap& c, const QString& artist) {
    const Candidate cand = candidateFrom(c);
    const QString genre = c.value("genre").toString();
    const int token = ++playToken_;
    runAsync(this, [cand, genre] { return RadioBrain().toTrack(Search(), cand, genre); }, [this, artist, token](const Track& t) {
        if (token == playToken_) radio_.start(t, "Artist" + SEP + artist);
    });
}

void App::replay(const QVariantMap& e) {
    const QString path = e.value("path").toString();
    std::optional<LibTrack> lib = path.isEmpty() ? std::nullopt : byPath(path);
    if (!lib) lib = Library::find(library_, e.value("artist").toString(), e.value("title").toString());
    const QString from = "Home" + SEP + "Jump back in";
    if (lib) { play({lib->path}, 0, false, from); return; }
    Track t; t.title = e.value("title").toString(); t.artist = e.value("artist").toString(); t.album = e.value("album").toString();
    t.artworkUrl = t.thumbUrl = e.value("art").toString();
    t.duration = e.value("duration").toDouble(); t.sourceUrl = e.value("url").toString(); t.fromPage = !t.sourceUrl.isEmpty();
    ++playToken_;
    radio_.start(t.autoFolder(), from);
}

QString App::rowStatus(const QVariantMap& m) const {
    const QString key = SongMatch::songKey(m.value("artist").toString(), m.value("title").toString());
    const QVariant loading = radio_.state().value("loading");
    if (loading.isValid()) {
        const auto l = loading.toMap();
        if (SongMatch::songKey(l.value("artist").toString(), l.value("title").toString()) == key) return "loading";
    }
    if (player_.hasMedia()) {
        const auto cur = player_.current();
        if (SongMatch::songKey(cur.value("artist").toString(), cur.value("title").toString()) == key) return "playing";
    }
    return {};
}

void App::recordPlay() {
    if (!player_.hasMedia() || player_.currentId() == lastPlayId_) return;
    lastPlayId_ = player_.currentId();
    const auto cur = player_.current();
    const auto it = radio_.items().find(lastPlayId_);
    QString path;
    double duration = 0;                // finds the same recording again
    const auto lib = byPath(lastPlayId_);
    if (lib) { path = lastPlayId_; duration = lib->durationMs / 1000.0; }
    else if (it != radio_.items().end()) { duration = it->track.duration; if (it->kept) path = it->kept->path; }
    const bool page = it != radio_.items().end() && it->track.fromPage;      // a link or a YouTube result
    history_.addPlay({{"title", cur.value("title")}, {"artist", cur.value("artist")}, {"album", cur.value("album")},
                      {"art", it != radio_.items().end() ? it->track.artworkUrl : QString()}, {"path", path},
                      {"duration", duration}, {"url", page ? it->track.sourceUrl : QString()}, {"time", QDateTime::currentMSecsSinceEpoch()}});
}

// ============================================================================ keeping + favorites
void App::quickDownload(const QString& id, bool favorite) {
    const QString dest = settings_.get("default_destination").toString();
    if (!settings_.hasCloud() || dest == "local") keep(id, false, favorite);
    else if (dest == "cloud") keep(id, true, favorite);
    else emit keepChoiceRequested(id, favorite);           // "Ask": PC or cloud?
}

void App::keep(const QString& id, bool cloud, bool favorite) {
    if (keeping_.contains(id)) return;
    keeping_.insert(id, true); emit keepingChanged();
    radio_.keep(id, Saver::target(settings_, cloud), [this, id, favorite](const Outcome<SavedFile>& o) {
        keeping_.remove(id); emit keepingChanged();
        if (!o.ok()) { emit message("Couldn't save it: " + o.error); return; }
        if (favorite) playlists_.setFavorite(o.value.path, true);
        emit message((favorite ? QString::fromUtf8("★ Added to Favorites · ") : QString()) + "Saved to " + o.value.display);
        rescan();
    });
}

QString App::libraryPathFor(const QString& id) const {
    if (id.isEmpty()) return {};
    if (byPath(id)) return id;
    auto it = radio_.items().find(id);
    if (it == radio_.items().end()) return {};
    if (it->lib) return it->lib->path;
    return it->kept ? it->kept->path : QString();
}

void App::toggleFavoritePath(const QString& path) {
    const bool on = !playlists_.isFavorite(path);
    playlists_.setFavorite(path, on);
    emit message(on ? QString::fromUtf8("★ Added to Favorites") : "Removed from Favorites");
}

void App::toggleFavorite(const QString& id) {
    const QString path = libraryPathFor(id);
    if (!path.isEmpty()) { toggleFavoritePath(path); return; }
    auto it = radio_.items().find(id);
    if (it != radio_.items().end() && it->isTemp()) quickDownload(id, true);   // a temp song is kept first
}

void App::favoriteTrack(const QVariantMap& track, const QString& tempId, const QVariantMap& opts) {
    if (!tempId.isEmpty()) { toggleFavorite(tempId); return; }
    const Track t = Track::fromMap(track);
    if (auto lib = Library::find(library_, t.artist, t.title)) { toggleFavoritePath(lib->path); return; }
    downloadWith(track, opts, {}, true);
}

bool App::canReuse(const QString& tempId, const QVariantMap& o) const {
    auto it = radio_.items().find(tempId);
    if (tempId.isEmpty() || it == radio_.items().end() || !it->isTemp()) return false;
    const AudioFormat& f = audioFormat(o.value("format").toString());
    return it->format == f.key && (!f.lossy || it->bitrate == o.value("bitrate").toString());
}

QString App::savePreview(const QVariantMap& track, const QVariantMap& o) const {
    Track t = Track::fromMap(track);
    t.category = o.value("category").toString().trimmed(); t.subcategory = o.value("subcategory").toString().trimmed();
    const SaveTarget tg = Saver::target(settings_, o.value("cloud").toBool());
    const QString path = tg.root + "/" + Library::safeName(t.category.isEmpty() ? "Other" : t.category) + "/" +
                         Library::safeName(t.subcategory.isEmpty() ? "Uncategorized" : t.subcategory) + "/" +
                         Saver::fileName(t, audioFormat(o.value("format").toString()).ext);
    return QDir::toNativeSeparators(path);
}

void App::downloadWith(const QVariantMap& track, const QVariantMap& o, const QString& tempId, bool favorite) {
    Track t = Track::fromMap(track);
    t.category = o.value("category").toString().trimmed(); if (t.category.isEmpty()) t.category = "Other";
    t.subcategory = o.value("subcategory").toString().trimmed(); if (t.subcategory.isEmpty()) t.subcategory = "Uncategorized";
    const QString format = o.value("format").toString(), bitrate = o.value("bitrate").toString();
    const SaveTarget target = Saver::target(settings_, o.value("cloud").toBool());
    const bool reuse = canReuse(tempId, o);
    const QString tempPath = reuse ? radio_.items().value(tempId).tempPath : QString();
    const QString id = QString::number(QDateTime::currentMSecsSinceEpoch()) + QString::number(jobs_.size());
    Job job{id, t.title, "Starting…", 0, newToken()};
    jobs_ << job; emit downloadsChanged();
    const CancelToken cancel = job.cancel;
    QPointer<App> self(this);
    runAsync(this, [t, format, bitrate, target, reuse, tempPath, cancel, self, id]() mutable -> Outcome<SavedFile> {
        Outcome<SavedFile> out;
        auto progress = [self, id](double p, const QString& msg) {
            QMetaObject::invokeMethod(self.data(), [self, id, p, msg] {
                if (!self) return;
                for (auto& j : self->jobs_) if (j.id == id) { j.progress = p * 0.97; j.status = msg; }
                emit self->downloadsChanged();
            }, Qt::QueuedConnection);
        };
        try {
            if (reuse) { progress(0.5, "Copying…"); out.value = Saver::save(target, tempPath, t); }
            else {
                const QString file = Engine::fetch(t, format, bitrate, cancel, progress);
                try { out.value = Saver::save(target, file, t); } catch (...) { QDir(QFileInfo(file).absolutePath()).removeRecursively(); throw; }
                QDir(QFileInfo(file).absolutePath()).removeRecursively();
                ArtStore::saveFromUrl(t.artist, t.title, t.artworkUrl);
            }
        } catch (const CancelledError&) { out.cancelled = true; }
          catch (const std::exception& e) { out.error = friendlyError(e); }
        return out;
    }, [this, id, tempId, favorite, title = t.title](const Outcome<SavedFile>& o) {
        jobs_.erase(std::remove_if(jobs_.begin(), jobs_.end(), [&](const Job& j) { return j.id == id; }), jobs_.end());
        emit downloadsChanged();
        if (o.cancelled) { emit message("Download cancelled"); return; }
        if (!o.ok()) { emit message("Couldn't download “" + title + "”: " + o.error); return; }
        if (!tempId.isEmpty()) radio_.markKept(tempId, o.value);
        if (favorite) playlists_.setFavorite(o.value.path, true);
        emit message((favorite ? QString::fromUtf8("★ Added to Favorites · ") : QString()) + "Saved to " + o.value.display);
        rescan();
    });
}

QVariantList App::downloads() const {
    QVariantList l;
    for (const auto& j : jobs_) l << QVariantMap{{"id", j.id}, {"title", j.title}, {"status", j.status}, {"progress", j.progress}};
    return l;
}

void App::cancelDownload(const QString& id) { for (auto& j : jobs_) if (j.id == id && j.cancel) j.cancel->store(true); }

QVariantList App::formats() const {
    QVariantList l;
    for (const auto& f : audioFormats()) l << QVariantMap{{"key", f.key}, {"label", f.label}, {"ext", f.ext}, {"lossy", f.lossy}};
    return l;
}

// ============================================================================ playlists
QVariantList App::playlists() const {
    QVariantList l;
    auto entry = [&](const QString& n) {
        int count = 0;
        for (const auto& p : playlists_.data().value(n)) if (byPath(p)) ++count;
        return QVariantMap{{"name", n}, {"count", count}, {"favorites", n == Playlists::FAVORITES}};
    };
    l << entry(Playlists::FAVORITES);            // ★ Favorites is always first
    for (const auto& n : playlists_.names()) if (n != Playlists::FAVORITES) l << entry(n);
    return l;
}

QVariantMap App::favorites() const {
    QVariantMap m;
    for (const auto& p : playlists_.data().value(Playlists::FAVORITES)) m.insert(p, true);
    return m;
}

bool App::createPlaylist(const QString& n) {
    if (!playlists_.create(n.trimmed())) { emit message("A playlist called “" + n + "” already exists."); return false; }
    return true;
}
bool App::renamePlaylist(const QString& f, const QString& t) {
    if (f == Playlists::FAVORITES || !playlists_.rename(f, t.trimmed())) { emit message("Couldn't rename (that name may be taken)."); return false; }
    return true;
}
void App::deletePlaylist(const QString& n) { if (n != Playlists::FAVORITES) playlists_.remove(n); }
void App::addToPlaylist(const QString& n, const QStringList& paths) { playlists_.add(n, paths); emit message("Added to " + n); }
void App::removeFromPlaylist(const QString& n, const QStringList& paths) { playlists_.removeSongs(n, paths); }
QVariantList App::playlistTracks(const QString& name) const {
    QVariantList l;
    for (const auto& p : playlists_.data().value(name)) if (auto t = byPath(p)) l << t->toMap();
    return l;
}

// ============================================================================ search
void App::startSearch(const QString& query) {
    const QString q = query.trimmed();
    if (q.isEmpty()) return;
    const int token = ++searchToken_;
    if (!Search::isUrl(q)) history_.addSearch(q);
    search_ = {{"state", "loading"}, {"text", "Looking for “" + q + "”…"}, {"query", q}};
    emit searchChanged();
    runAsync(this, [q]() -> Outcome<QPair<QList<Track>, bool>> {
        Outcome<QPair<QList<Track>, bool>> o;
        try {
            Search s;
            auto r = s.findSmart(q);
            if (r.results.isEmpty()) o.value = {{}, false};
            else if (Search::isUrl(q)) o.value = {r.results, true};
            else if (!r.exact) o.value = {r.wide, false};
            else {   // exact match: on top, followed by the rest of the results
                QList<Track> wide;
                try { wide = s.searchWide(q, r.results); } catch (...) { wide = r.results; }
                o.value = {wide, true};
            }
        } catch (const std::exception& e) { o.error = friendlyError(e); }
        return o;
    }, [this, token, q](const Outcome<QPair<QList<Track>, bool>>& o) {
        if (token != searchToken_) return;
        if (!o.ok()) search_ = {{"state", "message"}, {"title", "Search failed"}, {"text", o.error}, {"query", q}};
        else if (o.value.first.isEmpty())
            search_ = {{"state", "message"}, {"title", "No matches found"}, {"text", "Try adding the artist's name, or check the spelling."}, {"query", q}};
        else {
            results_ = o.value.first;
            search_ = {{"state", "results"}, {"query", q}, {"results", trackList(results_)}, {"topMatch", o.value.second},
                       {"shown", 20}, {"ytStatus", ""}};
        }
        emit searchChanged();
    });
}

void App::showMore() { search_["shown"] = search_.value("shown").toInt() + 20; emit searchChanged(); }

void App::addYoutube() {
    const int token = searchToken_;
    const QString q = search_.value("query").toString();
    search_["ytStatus"] = "Searching YouTube…"; emit searchChanged();
    runAsync(this, [q]() -> Outcome<QList<Track>> {
        Outcome<QList<Track>> o;
        try { o.value = Search().youtubeSearch(q, 15); } catch (const std::exception& e) { o.error = friendlyError(e); }
        return o;
    }, [this, token](const Outcome<QList<Track>>& o) {
        if (token != searchToken_) return;
        if (!o.ok()) { search_["ytStatus"] = o.error; emit searchChanged(); return; }
        QSet<QString> have; for (const auto& t : results_) have.insert(t.title.toLower() + "|" + t.artist.toLower());
        int added = 0;
        for (const auto& t : o.value) if (!have.contains(t.title.toLower() + "|" + t.artist.toLower())) { results_ << t; ++added; }
        search_["results"] = trackList(results_);
        search_["shown"] = int(results_.size());
        search_["ytStatus"] = added ? "" : "Nothing new on YouTube.";
        emit searchChanged();
    });
}

void App::clearSearch() { ++searchToken_; search_ = {{"state", "welcome"}}; results_.clear(); emit searchChanged(); }

// ============================================================================ home
QVariantList App::recent() const {
    QList<LibTrack> l = library_;
    std::stable_sort(l.begin(), l.end(), [](const LibTrack& a, const LibTrack& b) { return a.added > b.added; });
    QVariantList v; for (int i = 0; i < std::min<int>(12, l.size()); ++i) v << l[i].toMap();
    return v;
}

QVariantList App::topArtists() const {
    QVariantList v;
    for (const auto& a : Recommend::topArtists(songs()))
        v << QVariantMap{{"name", a.name}, {"count", a.count}, {"art", ArtProvider::idFor(a.sample.path, a.sample.artist, a.sample.title)}};
    return v;
}

void App::refreshHome(bool force) {
    int sig = 0;
    for (const auto& t : library_) sig = sig * 31 + qHash(t.artist + "|" + t.title);
    if (!force && sig == homeSignature_ && !homeSections_.isEmpty()) return;
    homeSignature_ = sig;
    const int token = ++homeToken_;
    homeLoading_ = true; emit homeChanged();
    const QList<Song> s = songs();
    QStringList top; for (const auto& a : Recommend::topArtists(s, 4)) top << a.name;
    struct HomeData { QVariantList sections, mixes; };
    runAsync(this, [s, top] {
        HomeData d;
        auto mixesF = QtConcurrent::run([top] { try { return Artists::mixes(top); } catch (...) { return QList<Mix>{}; } });
        Search search;
        for (const auto& sec : Recommend::onlineSections(search, s))
            d.sections << QVariantMap{{"title", sec.title}, {"subtitle", sec.subtitle}, {"tracks", trackList(sec.tracks)}};
        for (const auto& m : mixesF.result())
            d.mixes << QVariantMap{{"number", m.number}, {"seed", m.seed}, {"artists", m.artists}, {"picture", m.picture}};
        return d;
    }, [this, token](const HomeData& d) {
        if (token != homeToken_) return;
        homeSections_ = d.sections; mixes_ = d.mixes; homeLoading_ = false;
        emit homeChanged();
    });
}

void App::loadArtist(const QString& name) {
    runAsync(this, [name] { try { return Artists::page(name); } catch (...) { return std::optional<ArtistPage>{}; } },
             [this, name](const std::optional<ArtistPage>& p) {
        if (!p) { emit artistLoaded(name, {{"ok", false}}); return; }
        QVariantList top, related;
        for (const auto& c : p->top) top << candidateMap(c, p->genre);
        for (const auto& r : p->related) related << QVariantMap{{"name", r.name}, {"picture", r.picture}};
        emit artistLoaded(name, {{"ok", true}, {"name", p->name}, {"picture", p->picture}, {"fans", p->fans},
                                 {"top", top}, {"related", related}});
    });
}

QVariantList App::artistSongs(const QString& name) const {
    QVariantList l;
    for (const auto& t : library_) if (SongMatch::isBy(name, t.artist)) l << t.toMap();
    return l;
}

void App::loadLyrics(const QString& artist, const QString& title, double durationSec) {
    const QString key = songKey(artist, title);
    if (lyricsCache_.contains(key)) { emit lyricsLoaded(key, lyricsCache_.value(key)); return; }
    runAsync(this, [artist, title, durationSec]() -> Outcome<Lyrics> {
        Outcome<Lyrics> o;
        try { o.value = LyricsSource::fetch(artist, title, durationSec); } catch (const std::exception& e) { o.error = friendlyError(e); }
        return o;
    }, [this, key](const Outcome<Lyrics>& o) {
        const Lyrics& l = o.value;
        QVariantList lines;
        for (const auto& x : l.synced) lines << QVariantMap{{"t", x.timeMs}, {"text", x.text}};
        const QVariantMap m{{"key", key}, {"synced", lines}, {"plain", l.plain}, {"empty", l.isEmpty()}};
        if (o.ok()) lyricsCache_.insert(key, m);     // (a connection problem: try again next time)
        emit lyricsLoaded(key, m);
    });
}

// ============================================================================ settings / temp
void App::setSetting(const QString& key, const QVariant& value) {
    settings_.set(key, value);
    if (key == "local_folder" || key.startsWith("cloud_")) rescan();
}

QVariantMap App::tempStats() const {
    auto s = TempStore::stats(settings_);
    return {{"count", s.first}, {"mb", double(s.second) / 1048576.0}, {"dir", QDir::toNativeSeparators(TempStore::dir(settings_))}};
}

bool App::saveScreenshot(QObject* window, const QString& path) const {
    auto* w = qobject_cast<QQuickWindow*>(window);
    return w && w->grabWindow().save(path);
}

void App::clearTemp() {
    const auto cur = player_.current();
    if (cur.value("temp").toBool()) { emit message("A temp song is playing. Stop it first, or Quick download it."); return; }
    radio_.stop();
    QSet<QString> temp;
    for (auto it = radio_.items().begin(); it != radio_.items().end(); ++it) if (it->isTemp()) temp.insert(it.key());
    player_.removeIds(temp);
    radio_.forgetTemp();
    TempStore::clear(settings_, jobs_.isEmpty());       // (a download that's running keeps its work folder)
    emit message("Temp folder emptied");
}
