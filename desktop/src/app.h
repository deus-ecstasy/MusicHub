// The app's brain for the UI (the PC counterpart of the Android AppViewModel).
#pragma once

#include "discover.h"
#include "player.h"
#include "radio.h"
#include "store.h"

#include <QObject>
#include <QVariant>

class App : public QObject {
    Q_OBJECT
    Q_PROPERTY(QVariantList tracks READ tracks NOTIFY libraryChanged)
    Q_PROPERTY(bool scanning READ scanning NOTIFY libraryChanged)
    Q_PROPERTY(QVariantMap categories READ categories NOTIFY libraryChanged)
    Q_PROPERTY(QVariantList playlists READ playlists NOTIFY playlistsChanged)
    Q_PROPERTY(QVariantMap favorites READ favorites NOTIFY playlistsChanged)
    Q_PROPERTY(QVariantMap search READ searchState NOTIFY searchChanged)
    Q_PROPERTY(QStringList searchHistory READ searchHistory NOTIFY historyChanged)
    Q_PROPERTY(QVariantList plays READ plays NOTIFY historyChanged)
    Q_PROPERTY(QVariantList recent READ recent NOTIFY libraryChanged)
    Q_PROPERTY(QVariantList topArtists READ topArtists NOTIFY libraryChanged)
    Q_PROPERTY(QVariantList homeSections READ homeSections NOTIFY homeChanged)
    Q_PROPERTY(QVariantList mixes READ mixes NOTIFY homeChanged)
    Q_PROPERTY(bool homeLoading READ homeLoading NOTIFY homeChanged)
    Q_PROPERTY(QVariantList downloads READ downloads NOTIFY downloadsChanged)
    Q_PROPERTY(QVariantMap keeping READ keeping NOTIFY keepingChanged)
    Q_PROPERTY(QVariantMap settings READ settingsMap NOTIFY settingsChanged)
    Q_PROPERTY(QVariantMap engine READ engine NOTIFY engineChanged)
    Q_PROPERTY(QVariantList formats READ formats CONSTANT)

public:
    explicit App(QObject* parent = nullptr);
    Player* player() { return &player_; }
    Radio* radio() { return &radio_; }

    QVariantList tracks() const;
    bool scanning() const { return scanning_; }
    QVariantMap categories() const;
    QVariantList playlists() const;
    QVariantMap favorites() const;
    QVariantMap searchState() const { return search_; }
    QStringList searchHistory() const { return history_.searches(); }
    QVariantList plays() const { return history_.plays(); }
    QVariantList recent() const;
    QVariantList topArtists() const;
    QVariantList homeSections() const { return homeSections_; }
    QVariantList mixes() const { return mixes_; }
    bool homeLoading() const { return homeLoading_; }
    QVariantList downloads() const;
    QVariantMap keeping() const { return keeping_; }
    QVariantMap settingsMap() const { return settings_.all(); }
    QVariantMap engine() const { return engine_; }
    QVariantList formats() const;

    // ---- library
    Q_INVOKABLE void rescan();
    Q_INVOKABLE void play(const QStringList& paths, int index = 0, bool shuffle = false, const QString& from = {});
    Q_INVOKABLE void playNext(const QString& path);
    Q_INVOKABLE void enqueuePath(const QString& path);
    Q_INVOKABLE void recategorize(const QStringList& paths, const QString& category, const QString& subcategory);
    Q_INVOKABLE void deleteFiles(const QStringList& paths);
    Q_INVOKABLE void reveal(const QString& path);
    Q_INVOKABLE QString artId(const QString& path, const QString& artist, const QString& title) const;

    // ---- instant play, radio, queue
    Q_INVOKABLE void playTrack(const QVariantMap& track, const QString& from = {});
    Q_INVOKABLE void enqueue(const QVariantMap& track);
    Q_INVOKABLE void playArtistRadio(const QString& seed, const QStringList& lean = {}, const QString& label = {});
    Q_INVOKABLE void playMix(const QVariantMap& mix);
    Q_INVOKABLE void playCandidate(const QVariantMap& candidate, const QString& artist);
    Q_INVOKABLE void replay(const QVariantMap& entry);
    Q_INVOKABLE QString rowStatus(const QVariantMap& track) const;     // "", "loading", "playing"
    Q_INVOKABLE QString songKey(const QString& artist, const QString& title) const {
        return SongMatch::songKey(artist, title);
    }

    // ---- keeping, favorites, download options
    Q_INVOKABLE void quickDownload(const QString& id, bool favorite = false);
    Q_INVOKABLE void keep(const QString& id, bool cloud, bool favorite = false);
    Q_INVOKABLE QString libraryPathFor(const QString& id) const;
    Q_INVOKABLE void toggleFavorite(const QString& id);
    Q_INVOKABLE void toggleFavoritePath(const QString& path);
    Q_INVOKABLE void favoriteTrack(const QVariantMap& track, const QString& tempId, const QVariantMap& opts);
    Q_INVOKABLE bool canReuse(const QString& tempId, const QVariantMap& opts) const;
    Q_INVOKABLE void downloadWith(const QVariantMap& track, const QVariantMap& opts, const QString& tempId = {}, bool favorite = false);
    Q_INVOKABLE void cancelDownload(const QString& id);
    Q_INVOKABLE QString savePreview(const QVariantMap& track, const QVariantMap& opts) const;
    Q_INVOKABLE QVariantMap autoFolder(const QVariantMap& track) const {
        const Track t = Track::fromMap(track);
        return {{"category", t.category}, {"subcategory", t.subcategory}};
    }

    // ---- playlists
    Q_INVOKABLE bool createPlaylist(const QString& name);
    Q_INVOKABLE bool renamePlaylist(const QString& from, const QString& to);
    Q_INVOKABLE void deletePlaylist(const QString& name);
    Q_INVOKABLE void addToPlaylist(const QString& name, const QStringList& paths);
    Q_INVOKABLE void removeFromPlaylist(const QString& name, const QStringList& paths);
    Q_INVOKABLE QVariantList playlistTracks(const QString& name) const;

    // ---- search + history
    Q_INVOKABLE void startSearch(const QString& query);
    Q_INVOKABLE void showMore();
    Q_INVOKABLE void addYoutube();
    Q_INVOKABLE void clearSearch();
    Q_INVOKABLE void removeSearch(const QString& q) { history_.removeSearch(q); }
    Q_INVOKABLE void clearSearches() { history_.clearSearches(); }

    // ---- home, artists, lyrics
    Q_INVOKABLE void refreshHome(bool force = false);
    Q_INVOKABLE void loadArtist(const QString& name);
    Q_INVOKABLE void loadLyrics(const QString& artist, const QString& title, double durationSec);
    Q_INVOKABLE QVariantList artistSongs(const QString& name) const;

    // ---- settings + engine + temp
    Q_INVOKABLE void setSetting(const QString& key, const QVariant& value);
    Q_INVOKABLE QVariantMap detectCloud() const { return Settings::detectCloudFolders(); }
    Q_INVOKABLE void updateEngine();
    Q_INVOKABLE QVariantMap tempStats() const;
    Q_INVOKABLE void clearTemp();
    Q_INVOKABLE bool saveScreenshot(QObject* window, const QString& path) const;
    void onQuit();

signals:
    void libraryChanged();
    void playlistsChanged();
    void searchChanged();
    void historyChanged();
    void homeChanged();
    void downloadsChanged();
    void keepingChanged();
    void settingsChanged();
    void engineChanged();
    void message(const QString& text);
    void keepChoiceRequested(const QString& id, bool favorite);
    void artistLoaded(const QString& name, const QVariantMap& page);
    void lyricsLoaded(const QString& key, const QVariantMap& lyrics);

private:
    QList<Song> songs() const;
    std::optional<LibTrack> byPath(const QString& path) const;
    QueueItem libItem(const LibTrack& t, const QString& context) const;
    void startEngine();
    void recordPlay();

    Settings settings_;
    Playlists playlists_;
    History history_;
    Player player_;
    QList<LibTrack> library_;
    Radio radio_;
    Search searcher_;

    bool scanning_ = false;
    int scanToken_ = 0;
    QVariantMap search_;
    QList<Track> results_;
    int searchToken_ = 0;
    QVariantList homeSections_, mixes_;
    bool homeLoading_ = false;
    int homeSignature_ = 0, homeToken_ = 0;
    QVariantMap keeping_;
    QVariantMap engine_;
    struct Job { QString id, title, status; double progress = 0; CancelToken cancel; };
    QList<Job> jobs_;
    QHash<QString, QVariantMap> lyricsCache_;
    QString lastPlayId_;
    int playToken_ = 0;      // looking a song up before it plays: only the last thing you tapped may start
};
