// Logic tests: the same checks as the Android app's unit tests (they hit the public iTunes,
// Deezer and LRCLIB APIs, like those did). Run: mhtests.exe
#include "discover.h"
#include "search.h"
#include "store.h"
#include "songmatch.h"

#include <QCoreApplication>
#include <cstdio>

static int passed = 0, failed = 0;
static void check(const QString& label, bool ok) {
    std::printf("%s %s\n", ok ? "PASS" : "FAIL", label.toUtf8().constData());
    (ok ? passed : failed)++;
}

#include "engine.h"
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonDocument>
#include <QTemporaryDir>

/** mhtests --download : a real download through yt-dlp + ffmpeg (tags, cover, filing). */
static int downloadTest() {
    Search s;
    Track t = s.searchByName("humble kendrick lamar").value(0);
    check("found HUMBLE.", t.title.startsWith("HUMBLE"));
    QString file;
    try {
        file = Engine::fetch(t, "mp3", "192", newToken(), [](double p, const QString& m) {
            static int last = -1; int pct = int(p * 100);
            if (pct / 20 != last / 20) { std::printf("     %3d%% %s\n", pct, m.toUtf8().constData()); last = pct; }
        });
    } catch (const std::exception& e) { std::printf("     error: %s\n", e.what()); }
    check("downloaded + converted to mp3", QFileInfo(file).suffix() == "mp3" && QFileInfo(file).size() > 1000000);
    std::printf("     source: %s\n", t.sourceUrl.toUtf8().constData());
    QTemporaryDir lib;
    LibTrack probe;
    if (!file.isEmpty()) {
        SaveTarget tg{lib.path(), "PC", "", "", false};
        SavedFile saved = Saver::save(tg, file, t);
        check("filed as Hip-Hop/Rap/Kendrick Lamar - HUMBLE.mp3",
              QDir::fromNativeSeparators(saved.path).endsWith("Hip-Hop/Rap/Kendrick Lamar - HUMBLE.mp3"));
        auto scanned = Library::scan({{lib.path(), "PC"}});
        if (!scanned.isEmpty()) probe = scanned.first();
        check(QString("tags read back: %1 / %2 / %3 / %4 ms").arg(probe.title, probe.artist, probe.album).arg(probe.durationMs),
              probe.title == "HUMBLE." && probe.artist == "Kendrick Lamar" && probe.album == "DAMN." && probe.durationMs > 150000);
        check("cover embedded", !Library::embeddedArt(saved.path).isEmpty());
        QDir(QFileInfo(file).absolutePath()).removeRecursively();
    }
    std::printf("\n%d passed, %d failed\n", passed, failed);
    return failed ? 1 : 0;
}

int main(int argc, char** argv) {
    QCoreApplication app(argc, argv);
    if (app.arguments().contains("--download")) return downloadTest();

    // --- difflib parity (values from Python)
    struct R { const char* a; const char* b; double want; };
    for (auto r : {R{"dynamite bts", "bts dynamite", 0.666667}, R{"blinding lights", "the weeknd blinding lights", 0.731707},
                   R{"wap cardi b", "cardi b wap", 0.636364}, R{"abcabc", "cabcab", 0.833333},
                   R{"hello world", "yellow word", 0.818182}, R{"as it was", "hozier as it was", 0.720000}})
        check(QString("ratio(%1, %2)").arg(r.a, r.b), std::abs(Text::ratio(r.a, r.b) - r.want) < 1e-5);
    check("clean keeps accents", Text::clean(QString::fromUtf8("ROSALÍA – DESPECHÁ (Official Video)!")) == QString::fromUtf8("rosalía despechá"));

    // --- categories (same answers as Python)
    check("BTS Pop -> K-Pop", Categorize::categorize("Pop", "Dynamite", "BTS") == Categorize::Folder("Pop", "K-Pop"));
    check("Alternative Rap -> Rock/Alternative", Categorize::categorize("Alternative Rap") == Categorize::Folder("Rock", "Alternative"));
    check("unknown genre kept", Categorize::categorize("vaporwave dreams") == Categorize::Folder("Vaporwave Dreams", "Vaporwave Dreams"));
    check("censored penalty ignores Clean Bandit", Search::censoredPenalty("Clean Bandit - Rather Be", "Clean Bandit Rather Be") == 0.0);

    // --- exact vs wide (needs internet)
    Search s;
    const QList<QPair<QString, bool>> cases = {
        {"dynamite bts", true}, {"blinding lights the weeknd", true}, {"humble kendrick lamar", true}, {"wap cardi b", true},
        {"bad guy billie eilish", true}, {"21 savage a lot", true}, {"shape of you ed sheeran", true},
        {"the weeknd blinding lights", true}, {"blinding lights", false}, {"dynamite", false}, {"taylor swift", false},
        {"drake", false}, {"bts", false}, {"as it was", false}, {"hello", false}, {"kendrick lamar", false}};
    for (const auto& [q, want] : cases) {
        auto o = s.findSmart(q);
        check(QString("'%1' exact=%2 top=%3 wide=%4").arg(q).arg(o.exact).arg(o.results.value(0).display()).arg(o.wide.size()),
              o.exact == want && (want || o.wide.size() >= 15));
    }

    // --- radio: variety + learning from skips
    RadioBrain brain(7);
    auto pool = brain.pool("BTS");
    check(QString("BTS radio pool %1 songs").arg(pool.size()), pool.size() >= 25);
    Taste taste; taste.chose("BTS");
    QStringList played; QSet<QString> exclude; QStringList session;
    for (int i = 0; i < 8; ++i) {
        QStringList recent = played; std::reverse(recent.begin(), recent.end());
        auto next = brain.pick(pool, taste, recent, exclude, {}, [](const Candidate&) { return false; });
        if (!next) break;
        played << next->artist; exclude.insert(next->key()); session << next->artist + " - " + next->title;
        if (next->artist.contains("Stray Kids")) taste.skipped(next->artist); else taste.finished(next->artist);
    }
    std::printf("     session: %s\n", session.join("  ->  ").toUtf8().constData());
    bool variety = true; for (int i = 1; i < played.size(); ++i) variety &= Recommend::artistKey(played[i]) != Recommend::artistKey(played[i - 1]);
    check("never the same artist twice in a row", variety && played.size() == 8);
    check("skipped artist fades out", played.filter("Stray Kids").size() <= 2);

    // --- recommendations
    const qint64 now = QDateTime::currentMSecsSinceEpoch();
    QList<Song> lib{{"Playboi Carti", "wokeuplikethis ft. Lil Uzi Vert", "Hip-Hop", "Underground", now - 100},
                    {"Playboi Carti, Gunna", "No Time", "Hip-Hop", "Underground", now - 200},
                    {"Moneybagg Yo", "Wockesha", "Hip-Hop", "Rap", now - 300},
                    {"Rio Da Yung Og", "Easy Kill", "Hip-Hop", "Rap", now - 400},
                    {"Philip Bailey & Phil Collins", "Easy Lover", "Pop", "Adult Contemporary", now - 600}};
    auto top = Recommend::topArtists(lib);
    check("top artist Playboi Carti x2", !top.isEmpty() && top[0].name == "Playboi Carti" && top[0].count == 2);
    auto secs = Recommend::onlineSections(s, lib);
    QStringList titles; for (const auto& x : secs) titles << x.title;
    std::printf("     home: %s\n", titles.join(" | ").toUtf8().constData());
    check("home has More from + Top charts", titles.contains("More from Playboi Carti") && titles.contains("Top Hip-Hop right now"));

    // --- lyrics + artist pages
    Lyrics l = LyricsSource::fetch("BTS", "Dynamite", 199);
    check(QString("synced lyrics found (%1 lines)").arg(l.synced.size()), l.synced.size() > 10);
    auto page = Artists::page("Playboi Carti");
    check("artist page", page && page->top.size() >= 5 && page->related.size() >= 5);

    // --- library matching
    LibTrack a; a.path = "a.mp3"; a.artist = "Playboi Carti"; a.title = "wokeuplikethis ft. Lil Uzi Vert";
    LibTrack b; b.path = "b.mp3"; b.artist = "Travis Scott & Quavo"; b.title = "How U Feel (Huncho Jack, Jack Huncho)";
    QList<LibTrack> libs{a, b};
    check("owned: wokeuplikethis*", Library::find(libs, "Playboi Carti", QString::fromUtf8("wokeuplikethis* (feat. Lil Uzi Vert)")).has_value());
    check("owned: How U Feel", Library::find(libs, "Travis Scott", "How U Feel").has_value());
    check("not owned: different artist", !Library::find(libs, "The Guess Who", "No Time").has_value());

    // --- moving a song that's open in another program: it fails cleanly, without a second copy
    {
        QTemporaryDir lib;
        QDir(lib.path()).mkpath("Pop/General");
        QFile song(lib.path() + "/Pop/General/a.mp3");
        song.open(QIODevice::WriteOnly); song.write("x"); song.close();
        song.open(QIODevice::ReadOnly);                       // Windows won't move or delete it now
        bool failed = false;
        try { Library::move(song.fileName(), lib.path(), "Rock", "Metal"); } catch (const std::exception&) { failed = true; }
        check("a stuck file isn't moved and isn't doubled", failed && song.exists() && !QFile::exists(lib.path() + "/Rock/Metal/a.mp3"));
        song.close();
        const QString moved = Library::move(song.fileName(), lib.path(), "Rock", "Metal");
        check("once it's free it moves, and the empty folders go", QFile::exists(moved) && !QFile::exists(lib.path() + "/Pop"));
    }

    // --- the song that plays must be the song you tapped (real YouTube results, saved in testdata/picks.json)
    QFile saved(TESTDATA "/picks.json");
    check("saved results open", saved.open(QIODevice::ReadOnly));
    for (const auto& v : QJsonDocument::fromJson(saved.readAll()).array()) {
        const auto o = v.toObject();
        Track want; want.title = o["title"].toString(); want.artist = o["artist"].toString(); want.album = o["album"].toString();
        want.duration = o["duration"].toDouble(); want.explicitness = o["explicit"].toString();
        QString got;
        try {
            got = s.resolveSource(want, [&](const QString&, int) {
                QList<Track> l;
                for (const auto& r : o["results"].toArray()) {
                    const auto c = r.toObject();
                    Track t; t.sourceUrl = c["id"].toString(); t.channel = c["channel"].toString(); t.duration = c["duration"].toDouble();
                    t.tags = {c["title"].toString()}; l << t;
                }
                return l;
            });
        } catch (const std::exception& e) { got = e.what(); }
        check("plays the right song: " + want.display(), got == o["pick"].toString());
    }
    {
        Track ur; ur.title = "Ur"; ur.artist = "SZA"; ur.duration = 236;
        int asked = 0; QString got;
        try {
            got = s.resolveSource(ur, [&](const QString&, int) {
                ++asked;
                Track a, b, c;
                a.sourceUrl = "a"; a.tags = {"SZA - Open Arms (Official Audio) ft. Travis Scott"}; a.channel = "SZA"; a.duration = 240;
                b.sourceUrl = "b"; b.tags = {"Usher - U R (Official Audio)"}; b.channel = "Usher"; b.duration = 236;
                c.sourceUrl = "c"; c.tags = {"SZA - Ur (Karaoke Version)"}; c.channel = "Sing King"; c.duration = 236;
                return QList<Track>{a, b, c};
            });
        } catch (const std::exception&) {}
        check("never plays a different song, and searches more widely first", got.isEmpty() && asked == 4);
        try { s.resolveSource(ur, [](const QString&, int) -> QList<Track> { throw std::runtime_error("ERROR: [Errno 11001] getaddrinfo failed"); }); }
        catch (const std::exception& e) { got = e.what(); }
        check("offline isn't called \"not found\"", got.startsWith("Couldn't connect"));
    }
    const auto same = [](const char* a1, const char* t1, const char* a2, const char* t2) {
        return SongMatch::same(SongMatch::id(QString::fromUtf8(a1), QString::fromUtf8(t1)), SongMatch::id(QString::fromUtf8(a2), QString::fromUtf8(t2)));
    };
    check("same song, other spelling", same("The Weeknd", "Blinding Lights", "Weeknd", "Blinding Lights (Official Audio)") &&
          same("Kanye West", "Runaway (feat. Pusha T)", "Kanye West, Pusha T", "Runaway") &&
          same("Lil Nas X & Jack Harlow", "INDUSTRY BABY", "Lil Nas X", "Industry Baby") &&
          same("Tyler, The Creator", "See You Again (feat. Kali Uchis)", "Tyler, The Creator & Kali Uchis", "See You Again") &&
          same("Someone", "Some Song Pt. 2", "Someone", "Some Song (Part II)") &&
          same("Queen", "Bohemian Rhapsody - Remastered 2011", "Queen", "Bohemian Rhapsody"));
    check("not the same song or version", !same("BTS", "Boy With Luv", "BTS", "Boy In Luv") && !same("NF", "Intro", "NF", "Intro 2") &&
          !same("Taylor Swift", "Love Story", "Taylor Swift", "Love Story (Taylor's Version)") &&
          !same("Mike Posner", "I Took a Pill in Ibiza", "Mike Posner", "I Took a Pill in Ibiza (Seeb Remix)") &&
          !same("Future", "Low Life", "Future Islands", "Low Life") && !same("", "Hello", "", "Hello") &&
          !same("Ken Carson", "overseas", "Ken Carson", "overseas (𝙎𝙡𝙤𝙬𝙚𝙙 + 𝙧𝙚𝙫𝙚𝙧𝙗)"));
    check("acts with a separator in their name stay whole", Recommend::mainArtist("Tyler, The Creator & Kali Uchis") == "Tyler, The Creator" &&
          Recommend::mainArtist("Earth, Wind & Fire") == "Earth, Wind & Fire" && Recommend::mainArtist("Lil Nas X & Jack Harlow") == "Lil Nas X" &&
          Recommend::mainArtist("Drake & The Weeknd") == "Drake" && Recommend::mainArtist("Travis Scott x Quavo") == "Travis Scott");
    check("artist pages list the right artist's songs", SongMatch::isBy("Tyler, The Creator", "Tyler, The Creator & Kali Uchis") &&
          SongMatch::isBy("The Weeknd", "Metro Boomin, The Weeknd & 21 Savage") && !SongMatch::isBy("Future", "Future Islands") &&
          !SongMatch::isBy("Tyler, The Creator", "Tyler Childers"));
    check("other versions get their own cover and lyrics", SongMatch::songKey("Adele", "Hello (Official Video)") == "adele|hello" &&
          SongMatch::songKey("Taylor Swift", "Love Story (Taylor's Version)") == "taylor swift|love story|ver:taylors");
    auto tyler = Artists::page("Tyler, The Creator");
    check("artist page: Tyler, The Creator", tyler && tyler->name == "Tyler, The Creator");

    std::printf("\n%d passed, %d failed\n", passed, failed);
    return failed ? 1 : 0;
}
