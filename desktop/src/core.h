// Core helpers shared by everything: text matching, categories, the Track type, HTTP.
// Ported from the Android app (Text.kt, Categorize.kt, Track.kt, Search.httpGet).
#pragma once

#include <QJsonArray>
#include <QJsonObject>
#include <QList>
#include <QMap>
#include <QPair>
#include <QSet>
#include <QString>
#include <QStringList>
#include <QVariantMap>
#include <stdexcept>

// ---------------------------------------------------------------------------- text
namespace Text {
QString clean(const QString& s);                 // lower-case, drop "(Official Video)" etc. and punctuation
QSet<QString> words(const QString& s);
QString stripFeat(const QString& title);         // "Song (feat. X)" -> "Song"
double ratio(const QString& a, const QString& b); // difflib.SequenceMatcher.ratio()
double sim(const QString& a, const QString& b);   // ratio of the cleaned strings
int count(const QString& haystack, const QString& needle);
}

// ---------------------------------------------------------------------------- categories
namespace Categorize {
using Folder = QPair<QString, QString>;          // Category, Subcategory
Folder categorize(const QString& genre, const QString& title = {}, const QString& artist = {},
                  const QStringList& tags = {});
QMap<QString, QStringList> allCategories();       // category -> subcategories (sorted)
inline const Folder FALLBACK{"Other", "Uncategorized"};
}

// ---------------------------------------------------------------------------- track
/** A song found by search (catalogue, YouTube or Deezer). */
struct Track {
    QString title, artist, album, genre, year;
    double duration = 0;            // seconds
    QString artworkUrl, previewUrl, sourceUrl, source;
    int trackNumber = 0;
    QString explicitness;           // iTunes: explicit | cleaned | notExplicit | ""
    bool wantClean = false;
    QString channel;
    QStringList tags;
    QString thumbUrl, category, subcategory;
    bool fromPage = false;          // you picked this very page (a pasted link or a YouTube result), not a catalogue song

    /** Fill category/subcategory from the genre and hints (call after setting the fields). */
    Track& autoFolder();
    bool hasExplicitLyrics() const { return explicitness == "explicit" || explicitness == "cleaned"; }
    QString display() const { return artist.isEmpty() ? title : artist + " - " + title; }
    QString key() const;            // artist|title key for "same song" checks

    QVariantMap toMap() const;
    static Track fromMap(const QVariantMap& m);
};

// ---------------------------------------------------------------------------- http
namespace Http {
using Params = QList<QPair<QString, QString>>;
/** Blocking GET (call from a worker thread). Throws std::runtime_error on failure. */
QByteArray get(const QString& url, const Params& params = {}, int timeoutMs = 12000);
QJsonObject getObject(const QString& url, const Params& params = {});
QJsonArray getArray(const QString& url, const Params& params = {});
QByteArray download(const QString& url, int timeoutMs = 20000);
extern const char* USER_AGENT;
}

/** A user-facing message for an exception. */
QString friendlyError(const std::exception& e);
