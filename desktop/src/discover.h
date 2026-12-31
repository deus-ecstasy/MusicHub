// Recommendations, the radio's song picking, artist pages, mixes and lyrics.
// Ports of Recommend.kt, RadioBrain.kt, Artists.kt and Lyrics.kt.
#pragma once

#include "core.h"
#include "search.h"
#include "songmatch.h"

#include <QHash>
#include <QRandomGenerator>

// ---------------------------------------------------------------------------- recommend
struct Song { QString artist, title, category, subcategory; qint64 added = 0; QString path; };
struct ArtistPick { QString name; int count; Song sample; };

namespace Recommend {
QString mainArtist(const QString& a);
QString artistKey(const QString& a);
QString titleKey(const QString& t);
QList<ArtistPick> topArtists(const QList<Song>& songs, int n = 8, qint64 nowMs = 0);
QList<QPair<int, QString>> topGenres(const QList<Song>& songs, int n = 2);

class Owned {
public:
    explicit Owned(const QList<Song>& songs);
    bool has(const Track& t) const;
private:
    QList<SongMatch::Id> ids_;
};

QList<Track> moreFrom(const Search& s, const QString& artist, const Owned& owned, int limit = 10);
QList<Track> chart(const Search& s, int genreId, const Owned& owned, int limit = 12);   // genreId 0 = all

struct Section { QString title, subtitle; QList<Track> tracks; };
/** "More from <top artist>" ×3 and "Top <genre> right now" ×2 (or "Popular right now"), fetched in parallel. */
QList<Section> onlineSections(const Search& s, const QList<Song>& songs);
}

// ---------------------------------------------------------------------------- radio brain
struct Candidate {
    QString title, artist, album; double duration = 0; QString cover; bool isExplicit = false; int rank = 0;
    QString source; int order = 0;
    QString key() const { return Recommend::artistKey(artist) + "|" + Recommend::titleKey(title); }
};

/** What you want to hear right now: finishes pull an artist up, quick skips push it down. */
class Taste {
public:
    void chose(const QString& a) { bump(a, 3.0); }
    void finished(const QString& a) { bump(a, 1.0); }
    void listened(const QString& a) { bump(a, 0.3); }
    void skipped(const QString& a) { bump(a, -1.5); }
    double weight(const QString& a) const { return w_.value(Recommend::artistKey(a), 0.0); }
private:
    void bump(const QString& a, double by);
    QHash<QString, double> w_;
};

class RadioBrain {
public:
    static constexpr double MIN_SECONDS = 70, MAX_SECONDS = 9 * 60;
    explicit RadioBrain(quint32 seed = 0) : rng_(seed ? seed : QRandomGenerator::global()->generate()) {}
    qint64 artistId(const QString& name) const;
    QList<Candidate> topOf(qint64 artistId, int n) const;
    QList<Candidate> pool(const QString& anchorArtist) const;
    QList<QPair<Candidate, double>> rank(const QList<Candidate>& pool, const Taste& taste, const QStringList& recentArtists,
                                         const QSet<QString>& exclude, const QSet<QString>& libraryTop,
                                         const std::function<bool(const Candidate&)>& owned);
    std::optional<Candidate> pick(const QList<Candidate>& pool, const Taste& taste, const QStringList& recentArtists,
                                  const QSet<QString>& exclude, const QSet<QString>& libraryTop,
                                  const std::function<bool(const Candidate&)>& owned);
    Track toTrack(const Search& s, const Candidate& c, const QString& fallbackGenre) const;
    static QList<Candidate> parseTracks(const QJsonArray& arr, const QString& source);
private:
    QRandomGenerator rng_;
};

// ---------------------------------------------------------------------------- artists & mixes
struct RelatedArtist { QString name, picture; };
struct ArtistPage {
    QString name, picture; int fans = 0; QList<Candidate> top; QList<RelatedArtist> related;
    QString genre;        // Deezer's songs don't have one, and it decides the folder
};
struct Mix { int number; QString seed; QStringList artists; QString picture; };

namespace Artists {
std::optional<ArtistPage> page(const QString& name);
QList<Mix> mixes(const QStringList& topArtists, int n = 4);
}

// ---------------------------------------------------------------------------- lyrics
struct LyricLine { qint64 timeMs; QString text; };
struct Lyrics {
    QList<LyricLine> synced; QString plain;
    bool isEmpty() const { return synced.isEmpty() && plain.trimmed().isEmpty(); }
    int lineAt(qint64 positionMs) const;
    static QList<LyricLine> parseLrc(const QString& lrc);
};
/** Throws when LRCLIB can't be reached, so that isn't remembered as "no lyrics". */
namespace LyricsSource { Lyrics fetch(const QString& artist, const QString& title, double durationSec = 0); }
