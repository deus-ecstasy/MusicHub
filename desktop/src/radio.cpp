#include "radio.h"
#include "async.h"

#include <QDir>
#include <QFileInfo>
#include <utility>

namespace {
const QString SEP = QString::fromUtf8(" › ");
QString keyOf(const QString& artist, const QString& title) { return Recommend::artistKey(artist) + "|" + Recommend::titleKey(title); }

struct Snapshot {            // what a background job needs, taken on the UI thread
    QList<LibTrack> library;
    QString format, bitrate, tempDir;
};

/** Library copy if you have it; otherwise download to the temp folder with your default format. */
RadioItem prepare(Track track, const Snapshot& s, const CancelToken& cancel, const std::function<void(double, const QString&)>& progress) {
    if (auto lib = Library::find(s.library, track.artist, track.title)) {
        RadioItem it; it.id = lib->path; it.track = track; it.lib = lib; return it;
    }
    const QString file = Engine::fetch(track, s.format, s.bitrate, cancel, progress);
    const QString jobDir = QFileInfo(file).absolutePath();
    QString path;
    try {
        path = TempStore::save(s.tempDir, file, Saver::fileName(track, QFileInfo(file).suffix()));
    } catch (...) { QDir(jobDir).removeRecursively(); throw; }
    QDir(jobDir).removeRecursively();
    ArtStore::saveFromUrl(track.artist, track.title, track.artworkUrl);   // cover for every format
    RadioItem it; it.id = path; it.track = track; it.tempPath = path; it.format = s.format; it.bitrate = s.bitrate;
    return it;
}
}  // namespace

Radio::Radio(Settings* settings, Player* player, std::function<QList<LibTrack>()> library, QObject* parent)
    : QObject(parent), settings_(settings), player_(player), library_(std::move(library)) {
    connect(player_, &Player::transitioned, this, &Radio::onTransition);
    connect(player_, &Player::playingChanged, this, [this] { if (player_->playing()) { skipPaused_ = false; topUp(); } });
    connect(player_, &Player::nothingNext, this, &Radio::skipWhenReady);
    connect(player_, &Player::queueChanged, this, &Radio::playIfSkipping);
    connect(player_, &Player::wentBack, this, &Radio::cancelSkip);
    // "songs downloaded ahead" went up: top up straight away
    connect(settings_, &Settings::changed, this, [this](const QString& key) { if (key == "radio_ahead") fillAhead(session_); });
}

QVariantMap Radio::state() const {
    return {{"active", active_}, {"loading", loading_ ? loading_->toMap() : QVariant()}, {"progress", progress_},
            {"status", status_}, {"upNext", upNext_ ? upNext_->display() : QString()}, {"preparingNext", preparingNext_},
            {"skipping", skipping_}, {"fetching", fetches_.isEmpty() ? QVariant() : fetches_.first().track.toMap()},
            {"fetchProgress", fetches_.isEmpty() ? 0.0 : fetches_.first().progress},
            {"fetchStatus", fetches_.isEmpty() ? QString() : fetches_.first().status}};
}

QVariantMap Radio::itemsMap() const {
    QVariantMap m;
    for (auto it = items_.begin(); it != items_.end(); ++it)
        m.insert(it.key(), QVariantMap{{"temp", it->isTemp()}, {"kept", it->kept.has_value()},
                                       {"keptPath", it->kept ? it->kept->path : QString()},
                                       {"libPath", it->lib ? it->lib->path : QString()},
                                       {"track", it->track.toMap()}, {"format", it->format}, {"bitrate", it->bitrate}});
    return m;
}

QueueItem Radio::queueItem(const RadioItem& item, const QString& context) const {
    QueueItem q;
    q.id = item.id; q.path = item.id; q.title = item.lib ? item.lib->title : item.track.title;
    q.artist = item.lib ? item.lib->artist : item.track.artist; q.album = item.track.album;
    q.context = context; q.temp = item.isTemp(); q.artUrl = item.track.artworkUrl;
    return q;
}

void Radio::reg(const RadioItem& item) { items_.insert(item.id, item); emit itemsChanged(); }

void Radio::start(const Track& track, const QString& from, const QString& label) {
    stop();
    const int session = ++session_;
    active_ = true;
    cancel_ = newToken();
    radioLabel_ = label.isEmpty() ? "Radio" + SEP + track.title : label;
    const QString firstLabel = from.isEmpty() ? radioLabel_ : from;
    taste_.chose(track.artist);
    anchor_ = track;
    pool_.clear(); poolArtist_.clear(); exclude_.clear(); recentArtists_.clear(); userQueued_.clear();
    failures_ = 0;
    exclude_.insert(keyOf(track.artist, track.title));
    setState([&] { loading_ = track; progress_ = 0; status_ = "Getting “" + track.title + "”…"; upNext_.reset(); });

    const Snapshot snap{library_(), settings_->get("default_format").toString(), settings_->get("default_bitrate").toString(),
                        TempStore::dir(*settings_)};
    const CancelToken cancel = cancel_;
    QPointer<Radio> self(this);
    runAsync(this, [track, snap, cancel, self, session]() -> Outcome<RadioItem> {
        Outcome<RadioItem> o;
        try {
            o.value = prepare(track, snap, cancel, [self, session](double p, const QString& msg) {
                QMetaObject::invokeMethod(self.data(), [self, session, p, msg] {
                    if (self && self->session_ == session) self->setState([&] { self->progress_ = p; self->status_ = msg; });
                }, Qt::QueuedConnection);
            });
        } catch (const CancelledError&) { o.cancelled = true; }
          catch (const std::exception& e) { o.error = friendlyError(e); }
        return o;
    }, [this, session, firstLabel, track](const Outcome<RadioItem>& o) {
        if (session != session_) return;
        if (!o.ok()) {
            active_ = false;
            setState([&] { loading_.reset(); status_.clear(); });
            if (!o.cancelled) emit notice("Couldn't play “" + track.title + "”: " + o.error);
            return;
        }
        reg(o.value);
        recentArtists_ << track.artist;
        player_->setQueue({queueItem(o.value, firstLabel)}, 0, false);
        setState([&] { loading_.reset(); progress_ = 0; status_.clear(); });
        fillAhead(session);        // start downloading the next song right away
    });
}

void Radio::startSeeded(const Track& first, const QStringList& artists, const QString& label) {
    start(first, label, label);
    for (int i = 1; i < artists.size(); ++i) { taste_.listened(artists[i]); taste_.listened(artists[i]); }   // a gentle nudge
}

void Radio::stop() {
    ++session_;
    if (cancel_) cancel_->store(true);
    filling_ = false;
    fetches_.removeIf([this](const Fetch& f) { return f.id == fillFetch_; });
    if (active_ || loading_ || skipping_) {
        active_ = false;
        setState([&] { loading_.reset(); status_.clear(); upNext_.reset(); preparingNext_ = false; skipping_ = false; });
    }
}

// ---------------------------------------------------------------------------- skipping ahead of the downloads
void Radio::fetchStarted(int id, const Track& track) {
    setState([&] { Fetch f; f.id = id; f.track = track; fetches_ << f; });
}

void Radio::fetchProgress(int id, double p, const QString& msg) {
    for (auto& f : fetches_) if (f.id == id) { f.progress = p; f.status = msg; if (skipping_) emit stateChanged(); }
}

void Radio::skipWhenReady() {
    if (loading_ || skipping_) return;                 // already on its way
    if (!active_ && fetches_.isEmpty()) return;        // the end of your queue
    skipPos_ = player_->position();
    skipPaused_ = player_->paused();
    setState([&] { skipping_ = true; });
    if (active_) topUp();
}

void Radio::cancelSkip() { if (skipping_) setState([&] { skipping_ = false; }); }

/** Something joined the queue: if a skip is waiting, go to it. */
void Radio::playIfSkipping() {
    // (paused since you skipped: go to the song, but leave it paused)
    if (skipping_ && upcoming() > 0) player_->jump(player_->currentIndex() + 1, skipPaused_ || !player_->paused());
}

void Radio::skipFailed(const QString& why) {
    if (!skipping_ || filling_ || !fetches_.isEmpty()) return;      // something else is still coming
    cancelSkip();
    if (!why.isEmpty()) emit notice(why);
}

void Radio::fillAhead(int session) {
    // (while the song you tapped is loading, the queue is still the old one: it isn't ours to fill)
    if (session != session_ || !active_ || loading_ || filling_ || upcoming() >= ahead() || failures_ >= 4) return;
    filling_ = true;
    setState([&] { preparingNext_ = true; });
    // what the picking needs, copied for the worker thread
    const Snapshot snap{library_(), settings_->get("default_format").toString(), settings_->get("default_bitrate").toString(),
                        TempStore::dir(*settings_)};
    QStringList recent = recentArtists_; std::reverse(recent.begin(), recent.end());
    QList<Song> songs;
    for (const auto& l : snap.library) songs.append({l.artist, l.title, l.category, l.subcategory, l.added, l.path});
    struct Job { QList<Candidate> pool; QString poolArtist; std::optional<Track> pick; std::optional<RadioItem> item; QString error;
                 QStringList seen; };   // every catalogue entry looked at, so none comes back as a repeat
    const QList<Candidate> pool = pool_; const QString poolArtist = poolArtist_; const QSet<QString> exclude = exclude_;
    const Track anchor = anchor_; const Taste taste = taste_; const CancelToken cancel = cancel_;
    const int fetch = fillFetch_ = ++fetchIds_;
    const QPointer<Radio> self(this);
    runAsync(this, [=]() -> Job {
        Job j{pool, poolArtist, {}, {}, {}};
        try {
            const QString anchorKey = Recommend::artistKey(anchor.artist);
            int fresh = 0; for (const auto& c : j.pool) if (!exclude.contains(c.key())) ++fresh;
            if (anchorKey != j.poolArtist || fresh < 8) {   // follow the mood; keep old picks as backup
                QList<Candidate> merged = RadioBrain().pool(anchor.artist);
                QSet<QString> seen; for (const auto& c : merged) seen.insert(c.key());
                for (const auto& c : j.pool) if (!seen.contains(c.key())) { seen.insert(c.key()); merged << c; }
                j.pool = merged.mid(0, 160); j.poolArtist = anchorKey;
            }
            QSet<QString> top; for (const auto& a : Recommend::topArtists(songs)) top.insert(Recommend::artistKey(a.name));
            RadioBrain brain;
            // The same song can be listed under different artist names ("JAY-Z" / "Kanye West & JAY-Z"),
            // so also check the song it resolves to, not just the catalogue entry.
            QSet<QString> skip = exclude;
            for (int tries = 0; tries < 6 && !j.pick; ++tries) {
                auto pick = brain.pick(j.pool, taste, recent, skip, top,
                                       [&](const Candidate& c) { return Library::find(snap.library, c.artist, c.title).has_value(); });
                if (!pick) break;
                j.seen << pick->key(); skip.insert(pick->key());
                Track t;
                if (auto lib = Library::find(snap.library, pick->artist, pick->title)) {
                    t.title = lib->title; t.artist = lib->artist; t.album = lib->album; t.duration = lib->durationMs / 1000.0;
                    t.category = lib->category; t.subcategory = lib->subcategory; t.source = "Library";
                } else t = brain.toTrack(Search(), *pick, anchor.genre);
                if (!exclude.contains(keyOf(t.artist, t.title))) j.pick = t;   // not already played or queued
            }
            if (!j.pick) { if (!j.seen.isEmpty()) j.error = "only repeats"; return j; }   // repeats: excluded now, try again
            const Track pick = *j.pick;
            QMetaObject::invokeMethod(self.data(), [self, session, fetch, pick] {
                if (self && self->session_ == session) self->fetchStarted(fetch, pick);
            }, Qt::QueuedConnection);
            j.item = prepare(pick, snap, cancel, [self, fetch](double p, const QString& msg) {
                QMetaObject::invokeMethod(self.data(), [self, fetch, p, msg] { if (self) self->fetchProgress(fetch, p, msg); },
                                          Qt::QueuedConnection);
            });
        } catch (const CancelledError&) { j.error = "cancelled"; }
          catch (const std::exception& e) { j.error = friendlyError(e); }
        return j;
    }, [this, session, fetch](const Job& j) {
        qInfo().noquote() << "radio: pool" << j.pool.size() << "pick" << (j.pick ? j.pick->display() : QString("-"))
                          << (j.item ? "ready" : "not ready") << j.error;
        // From an older radio (you started another song meanwhile): drop it. stop() already reset
        // filling_ for that radio, and the new one may be downloading right now.
        if (session != session_) return;
        filling_ = false;
        fetchDone(fetch);
        if (!active_) return;
        pool_ = j.pool; poolArtist_ = j.poolArtist;
        for (const auto& k : j.seen) exclude_.insert(k);
        if (j.pick) { exclude_.insert(keyOf(j.pick->artist, j.pick->title)); }
        if (!j.pick && j.error.isEmpty()) {          // nothing left to pick
            setState([&] { preparingNext_ = false; if (upcoming() == 0) status_ = "No more songs found for this radio."; });
            skipFailed("No more songs found for this radio.");
            return;
        }
        if (!j.item) {
            ++failures_;
            setState([&] { preparingNext_ = false; });
            fillAhead(session);                      // another try, unless that was the last one
            skipFailed(j.pick ? "Couldn't get the next song: " + j.error : "Couldn't find a next song right now. Try again in a moment.");
            return;
        }
        failures_ = 0;
        reg(*j.item);
        recentArtists_ << j.pick->artist;
        preparingNext_ = false;
        player_->append(queueItem(*j.item, radioLabel_));       // (plays right away if you skipped to it)
        setState([&] {
            const int i = player_->currentIndex() + 1;
            if (i < player_->count()) { auto it = items_.find(player_->at(i).id); if (it != items_.end()) upNext_ = it->track; }
        });
        fillAhead(session);
    });
}

void Radio::onTransition(const QString& prevId, const QString& newId, int reason, qint64 prevPos, int prevIndex, int newIndex) {
    Q_UNUSED(newId);
    if (std::exchange(skipping_, false)) {
        emit stateChanged();
        // you'd had enough when you pressed skip, not when the next song was ready
        if (reason != Player::Replaced && newIndex > prevIndex) { reason = Player::User; prevPos = skipPos_; }
    }
    if (!active_ || loading_) return;    // (still the old queue: don't let it steer the new radio)
    auto prev = items_.find(prevId);
    if (prev != items_.end() && reason != Player::Replaced) {
        const QString artist = prev->track.artist;
        if (reason == Player::Auto) { taste_.finished(artist); anchor_ = prev->track; }
        else if (reason == Player::User && newIndex > prevIndex) {
            if (prevPos < 30000) taste_.skipped(artist); else { taste_.listened(artist); anchor_ = prev->track; }
        }
    }
    setState([&] {
        const int i = player_->currentIndex() + 1;
        upNext_.reset();
        if (i < player_->count()) { auto it = items_.find(player_->at(i).id); if (it != items_.end()) upNext_ = it->track; }
    });
    topUp();
}

void Radio::insertQueued(const RadioItem& item) {
    int i = player_->currentIndex() + 1;
    while (i < player_->count() && userQueued_.contains(player_->at(i).id)) ++i;
    player_->insert(i, queueItem(item, "Queue"));
    userQueued_.insert(item.id);
}

void Radio::enqueue(const Track& track) {
    if (!player_->hasMedia()) { start(track); return; }
    const Snapshot snap{library_(), settings_->get("default_format").toString(), settings_->get("default_bitrate").toString(),
                        TempStore::dir(*settings_)};
    if (!Library::find(snap.library, track.artist, track.title)) emit notice("Getting “" + track.title + "” for your queue…");
    const int fetch = ++fetchIds_;
    fetchStarted(fetch, track);
    const QPointer<Radio> self(this);
    runAsync(this, [track, snap, self, fetch]() -> Outcome<RadioItem> {
        Outcome<RadioItem> o;
        try {
            o.value = prepare(track, snap, newToken(), [self, fetch](double p, const QString& msg) {
                QMetaObject::invokeMethod(self.data(), [self, fetch, p, msg] { if (self) self->fetchProgress(fetch, p, msg); },
                                          Qt::QueuedConnection);
            });
        } catch (const std::exception& e) { o.error = friendlyError(e); }
        return o;
    }, [this, track, fetch](const Outcome<RadioItem>& o) {
        fetchDone(fetch);
        if (!o.ok()) { emit notice("Couldn't add “" + track.title + "”: " + o.error); skipFailed({}); return; }
        reg(o.value);
        insertQueued(o.value);
        emit notice("Added “" + track.title + "” to the queue");
    });
}

void Radio::enqueueLibrary(const LibTrack& lib) {
    RadioItem item; item.id = lib.path; item.lib = lib;
    item.track.title = lib.title; item.track.artist = lib.artist; item.track.album = lib.album;
    item.track.category = lib.category; item.track.subcategory = lib.subcategory; item.track.source = "Library";
    reg(item);
    if (!player_->hasMedia()) player_->setQueue({queueItem(item, "Queue")}, 0, false);
    else insertQueued(item);
    emit notice("Added “" + lib.title + "” to the queue");
}

void Radio::markKept(const QString& id, const SavedFile& saved) {
    auto it = items_.find(id);
    if (it != items_.end()) { it->kept = saved; emit itemsChanged(); }
}

void Radio::filesChanged(const QHash<QString, QString>& moved, const QSet<QString>& gone) {
    QHash<QString, RadioItem> next;
    for (RadioItem it : std::as_const(items_)) {
        if (it.lib && gone.contains(it.lib->path)) continue;
        if (it.lib && moved.contains(it.lib->path)) it.lib->path = moved[it.lib->path];
        if (it.kept && gone.contains(it.kept->path)) it.kept.reset();
        if (it.kept && moved.contains(it.kept->path)) it.kept->path = moved[it.kept->path];
        if (moved.contains(it.id)) {
            if (userQueued_.remove(it.id)) userQueued_.insert(moved[it.id]);
            it.id = moved[it.id];
        }
        next.insert(it.id, it);
    }
    items_ = next;
    emit itemsChanged();
}

void Radio::forgetTemp() {
    for (auto it = items_.begin(); it != items_.end();) it = it->isTemp() ? items_.erase(it) : std::next(it);
    emit itemsChanged();
}

void Radio::keep(const QString& id, const SaveTarget& target, std::function<void(Outcome<SavedFile>)> done) {
    auto it = items_.find(id);
    if (it == items_.end() || !it->isTemp()) { done({{}, "This song isn't from the temp folder.", false}); return; }
    if (it->kept) { done({*it->kept, {}, false}); return; }
    const RadioItem item = *it;
    runAsync(this, [item, target]() -> Outcome<SavedFile> {
        Outcome<SavedFile> o;
        try { o.value = Saver::save(target, item.tempPath, item.track); } catch (const std::exception& e) { o.error = friendlyError(e); }
        return o;
    }, [this, id, done](const Outcome<SavedFile>& o) {
        if (o.ok()) markKept(id, o.value);
        done(o);
    });
}
