// "Is this really the song that was asked for?" – used to pick the upload to download, to find a
// song in your library and to look songs up in the catalogue. Port of SongMatch.kt (Android).
//
// Being *similar* isn't enough: "Boy in Luv" looks a lot like "Boy With Luv", and "Intro 2" like
// "Intro". So the title has to be there as a phrase of its own, the artist has to be named (or be
// the uploader), and remixes, live versions, part 2s … only count as the same song when that's
// what was asked for.
#pragma once

#include <QList>
#include <QSet>
#include <QString>
#include <QStringList>
#include <optional>

namespace SongMatch {
/** A word, and whether something separates it from the word before it: "(", " - ", ":" … */
struct Tok { QString w; bool hard; };

QList<Tok> tokens(const QString& text);
QStringList words(const QString& text);
/** The bare song title: no (feat. X), (Remix), – Remastered 2011 … */
QStringList core(const QString& title);

// ---- the same song?
/** What identifies a song: its bare title, its version and who it's credited to. */
struct Id {
    QStringList title;
    QString spelled;
    QSet<QString> tags, names;
};
Id id(const QString& artist, const QString& title);       // (remembered, callable from any thread)
bool sameArtist(const Id& a, const Id& b);
/** The same recording (as far as names can tell): same title, same version, an artist in common. */
bool same(const Id& a, const Id& b);
/** Is `name` one of the people in this credit? ("Future" isn't in "Future Islands") */
bool isBy(const QString& name, const QString& credit);
/** One text key per song, for caches: the same for every spelling, different for a remix, live version … */
QString songKey(const QString& artist, const QString& title);

// ---- is this upload the song?
/** The song you asked for. `duration` in seconds (0 = unknown). */
struct Want {
    Want(const QString& title, const QString& artist, double duration = 0, const QString& album = {});
    double duration;
    QStringList core, fullWords;
    QList<QStringList> alts, artists;
    QSet<QString> artistWords, known, vers, never, remixer;
    bool latin = false;
};
/** score: higher = better upload. same: the version that was asked for. official: on the artist's own channel. */
struct Verdict { double score; bool same, official; };
/** Is the upload `title` by `channel` the song `want`? nullopt = no, it's something else. */
std::optional<Verdict> judge(const Want& want, const QString& title, const QString& channel, double duration);
}
