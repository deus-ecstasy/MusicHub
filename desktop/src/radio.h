// Instant play + the radio. Port of Radio.kt: tap a song and it plays (from your library if you
// have it, otherwise downloaded to the temp folder), then songs in the same mood keep coming,
// 1–5 downloaded ahead (Settings › Temp folder). Finishes pull an artist up, quick skips push it down.
#pragma once

#include "async.h"
#include "discover.h"
#include "engine.h"
#include "player.h"
#include "store.h"

#include <QHash>
#include <QObject>
#include <algorithm>
#include <optional>

struct RadioItem {
    QString id;                       // = file path (also the queue id)
    Track track;
    std::optional<LibTrack> lib;      // played from your library
    QString tempPath;                 // or from the temp folder
    std::optional<SavedFile> kept;
    QString format, bitrate;          // how the temp copy was made
    bool isTemp() const { return !tempPath.isEmpty(); }
    bool canKeep() const { return isTemp() && !kept; }
};

class Radio : public QObject {
    Q_OBJECT
    Q_PROPERTY(QVariantMap state READ state NOTIFY stateChanged)
    Q_PROPERTY(QVariantMap items READ itemsMap NOTIFY itemsChanged)
public:
    Radio(Settings* settings, Player* player, std::function<QList<LibTrack>()> library, QObject* parent = nullptr);

    QVariantMap state() const;
    QVariantMap itemsMap() const;
    bool active() const { return active_; }
    const QHash<QString, RadioItem>& items() const { return items_; }

    void start(const Track& track, const QString& from = {}, const QString& label = {});
    void startSeeded(const Track& first, const QStringList& artists, const QString& label);
    Q_INVOKABLE void stop();
    /** Skip was pressed but the next song isn't ready: show it downloading and play it as soon as it is. */
    void skipWhenReady();
    Q_INVOKABLE void cancelSkip();
    void enqueue(const Track& track);
    void enqueueLibrary(const LibTrack& lib);
    void markKept(const QString& id, const SavedFile& saved);
    /** Library files were moved (old path → new path) or deleted: follow them. */
    void filesChanged(const QHash<QString, QString>& moved, const QSet<QString>& gone);
    void forgetTemp();
    void keep(const QString& id, const SaveTarget& target, std::function<void(Outcome<SavedFile>)> done);

signals:
    void stateChanged();
    void itemsChanged();
    void notice(const QString& text);

private:
    QueueItem queueItem(const RadioItem& item, const QString& context) const;
    void reg(const RadioItem& item);
    void fillAhead(int session);
    void topUp() { failures_ = 0; fillAhead(session_); }   // try again after failed downloads (e.g. no internet)
    /** Songs to keep ready after the current one (setting "radio_ahead", 1–5). */
    int ahead() const { const int n = settings_->get("radio_ahead").toInt(); return n < 1 ? 2 : std::min(n, 5); }
    int upcoming() const { return player_->count() - 1 - player_->currentIndex(); }
    void onTransition(const QString& prevId, const QString& newId, int reason, qint64 prevPos, int prevIndex, int newIndex);
    void insertQueued(const RadioItem& item);
    void setState(const std::function<void()>& change) { change(); emit stateChanged(); }

    /** A song being downloaded for the queue. */
    struct Fetch { int id = 0; Track track; double progress = 0; QString status; };
    void fetchStarted(int id, const Track& track);
    void fetchProgress(int id, double p, const QString& msg);
    void fetchDone(int id) { fetches_.removeIf([id](const Fetch& f) { return f.id == id; }); emit stateChanged(); }
    void playIfSkipping();
    void skipFailed(const QString& why);

    Settings* settings_;
    Player* player_;
    std::function<QList<LibTrack>()> library_;
    QHash<QString, RadioItem> items_;
    Taste taste_;

    // this listening session
    bool active_ = false;
    int session_ = 0;
    CancelToken cancel_;
    QString radioLabel_ = "Radio";
    Track anchor_;
    QList<Candidate> pool_;
    QString poolArtist_;
    QSet<QString> exclude_;
    QStringList recentArtists_;        // played + queued, oldest first
    QSet<QString> userQueued_;
    bool filling_ = false;
    int failures_ = 0;

    // for the UI
    std::optional<Track> loading_;
    double progress_ = 0;
    QString status_;
    std::optional<Track> upNext_;
    bool preparingNext_ = false;
    QList<Fetch> fetches_;             // oldest first
    int fetchIds_ = 0, fillFetch_ = 0;
    bool skipping_ = false;            // waiting for the next song to be ready
    bool skipPaused_ = false;          // the music was already paused when you skipped
    qint64 skipPos_ = 0;               // how far into the song you were when you skipped
};
