// Find the song the user means: by name (iTunes + YouTube) or by link. Port of Search.kt.
#pragma once

#include "core.h"

#include <QList>
#include <QRegularExpression>

struct SearchOutcome {
    QString query;
    QList<Track> results;
    bool exact = true;
    QList<Track> wide;        // empty unless !exact
};

class Search {
public:
    static const QStringList JUNK_WORDS;
    static bool isUrl(const QString& text);
    static double junkPenalty(const QString& candidate, const QString& query);
    static double censoredPenalty(const QString& candidate, const QString& reference);
    static bool matchesClean(const QString& text);
    static bool matchesExplicit(const QString& text);
    static QString hiResArt(const QString& url);
    static QString thumb(const QString& url);
    static QString mainArtist(const QString& artist);

    Track fromItunes(const QJsonObject& item) const;
    QList<QJsonObject> itunesSearch(const QString& term, int limit = 15) const;
    QList<QJsonObject> itunesArtistSongs(const QString& term, int limit = 30) const;

    QList<Track> searchByName(const QString& query) const;
    QList<Track> youtubeSearch(const QString& query, int n = 5) const;
    QList<Track> searchByLink(const QString& raw) const;
    bool isExactMatch(const QString& query, const Track& track) const;
    QList<Track> searchWide(const QString& query, const QList<Track>& best, int limit = 60) const;
    SearchOutcome findSmart(const QString& query) const;
    /** Pick the best downloadable page for a catalogue track, avoiding censored uploads. */
    QString resolveSource(const Track& track) const;

private:
    static QPair<QString, QString> splitArtistTitle(const QString& raw, const QString& fallbackArtist);
};
