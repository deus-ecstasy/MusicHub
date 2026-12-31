#include "discover.h"

#include <QDateTime>
#include <QFuture>
#include <QJsonArray>
#include <QtConcurrent>
#include <algorithm>

// ============================================================================ Recommend
namespace Recommend {
namespace {
// (" x " isn't a separator when it ends a name: "Lil Nas X & Jack Harlow")
const QRegularExpression SPLIT(R"(\s*(?:&|,| feat\.? | ft\.? | x (?!\s*(?:[&,+]|and |with |feat|ft))| and | with )\s*)", QRegularExpression::CaseInsensitiveOption);
/** One act with a "separator" in its name: cutting these gives you someone else ("Tyler", "Earth"). */
const QRegularExpression WHOLE(
    R"(^(?:tyler,? the creator|earth,? wind (?:&|and) fire|simon (?:&|and) garfunkel|mumford (?:&|and) sons|)"
    R"(kool (?:&|and) the gang|years (?:&|and) years|florence (?:\+|&|and) the machine|(?:daryl )?hall (?:&|and) (?:john )?oates|)"
    R"(crosby,? stills(?:,? nash)?(?:,? (?:&|and) (?:nash|young))?|blood,? sweat (?:&|and) tears|emerson,? lake (?:&|and) palmer|)"
    R"(peter,? paul (?:&|and) mary|brooks (?:&|and) dunn|iron (?:&|and) wine|above (?:&|and) beyond|chase (?:&|and) status|)"
    R"(sam (?:&|and) dave|derek (?:&|and) the dominos|echo (?:&|and) the bunnymen|hootie (?:&|and) the blowfish|)"
    R"(the mamas (?:&|and) the papas|kc (?:&|and) the sunshine band|marina (?:&|and) the diamonds|of monsters and men|)"
    R"(coheed and cambria|she (?:&|and) him|aly (?:&|and) aj|chloe x halle|for king (?:&|and|\+) country|)"
    R"(angus (?:&|and) julia stone|nico (?:&|and) vinz|dan (?:&|and|\+) shay|macklemore (?:&|and) ryan lewis)(?=$|[\s,&+]))",
    QRegularExpression::CaseInsensitiveOption);
const QRegularExpression FT_TAIL(R"(\s+(?:ft|feat)\.?\s.*$)", QRegularExpression::CaseInsensitiveOption);
const QRegularExpression EDITION(R"(\b(clean|explicit|radio edit|edited)\b)");
const QRegularExpression PAREN(R"(\s*[(\[].*?[)\]])");
const QString CHART = "https://itunes.apple.com/us/rss/topsongs/limit=50%1/json";

QPair<int, QString> genreFor(const QString& cat, const QString& sub) {
    static const QHash<QString, QPair<int, QString>> SUB = {
        {"Pop|K-Pop", {51, "K-Pop"}}, {"Pop|J-Pop", {27, "J-Pop"}}, {"Pop|Anime", {29, "Anime"}},
        {"Rock|Alternative", {20, "Alternative"}}, {"Rock|Indie Rock", {20, "Alternative"}}, {"Rock|Emo", {20, "Alternative"}},
        {"Rock|Punk", {20, "Alternative"}}, {"Rock|Pop Punk", {20, "Alternative"}}, {"Rock|Grunge", {20, "Alternative"}},
        {"Electronic|Dance", {17, "Dance"}}, {"Electronic|House", {17, "Dance"}}, {"Electronic|EDM", {17, "Dance"}},
        {"Pop|Singer-Songwriter", {10, "Singer/Songwriter"}}};
    static const QHash<QString, QPair<int, QString>> CAT = {
        {"Pop", {14, "Pop"}}, {"Hip-Hop", {18, "Hip-Hop"}}, {"R&B", {15, "R&B"}}, {"Rock", {21, "Rock"}},
        {"Metal", {1153, "Metal"}}, {"Electronic", {7, "Electronic"}}, {"Country", {6, "Country"}},
        {"Folk", {10, "Singer/Songwriter"}}, {"Latin", {12, "Latin"}}, {"Jazz", {11, "Jazz"}}, {"Blues", {2, "Blues"}},
        {"Classical", {5, "Classical"}}, {"Soundtrack", {16, "Soundtrack"}}, {"Reggae", {24, "Reggae"}},
        {"World", {19, "World"}}, {"Christian & Gospel", {22, "Christian"}}, {"Kids", {4, "Kids"}}, {"Holiday", {8, "Holiday"}}};
    auto it = SUB.find(cat + "|" + sub);
    if (it != SUB.end()) return *it;
    return CAT.value(cat, {0, {}});
}
}  // namespace

QString mainArtist(const QString& a) {
    const QString t = a.trimmed();
    const auto whole = WHOLE.match(t);
    return whole.hasMatch() ? whole.captured() : t.split(SPLIT).value(0).trimmed();
}
QString artistKey(const QString& a) { return Text::clean(mainArtist(a)); }
QString titleKey(const QString& t) {
    QString s = Text::stripFeat(t); s.replace(FT_TAIL, ""); s.replace(PAREN, "");
    QString c = Text::clean(s); c.replace(EDITION, "");
    return c.trimmed();
}

QList<ArtistPick> topArtists(const QList<Song>& songs, int n, qint64 nowMs) {
    if (nowMs == 0) nowMs = QDateTime::currentMSecsSinceEpoch();
    QList<QString> order; QHash<QString, double> score; QHash<QString, int> count;
    QHash<QString, QString> names; QHash<QString, Song> sample;
    for (const auto& s : songs) {
        const QString k = artistKey(s.artist);
        if (k.isEmpty()) continue;
        if (!score.contains(k)) order << k;
        count[k] += 1;
        score[k] += 1 + ((s.added > 0 && nowMs - s.added < 30LL * 86400000) ? 0.5 : 0.0);
        if (!names.contains(k)) names[k] = mainArtist(s.artist);
        if (!sample.contains(k) || s.added > sample[k].added) sample[k] = s;
    }
    std::stable_sort(order.begin(), order.end(), [&](const QString& a, const QString& b) { return score[a] > score[b]; });
    QList<ArtistPick> out;
    for (int i = 0; i < std::min<int>(n, order.size()); ++i) out.append({names[order[i]], count[order[i]], sample[order[i]]});
    return out;
}

QList<QPair<int, QString>> topGenres(const QList<Song>& songs, int n) {
    QList<int> order; QHash<int, int> c; QHash<int, QString> labels;
    for (const auto& s : songs) {
        auto g = genreFor(s.category, s.subcategory);
        if (g.first == 0) continue;
        if (!c.contains(g.first)) order << g.first;
        c[g.first]++; labels[g.first] = g.second;
    }
    std::stable_sort(order.begin(), order.end(), [&](int a, int b) { return c[a] > c[b]; });
    QList<QPair<int, QString>> out;
    for (int i = 0; i < std::min<int>(n, order.size()); ++i) out.append({order[i], labels[order[i]]});
    return out;
}

Owned::Owned(const QList<Song>& songs) { for (const auto& s : songs) ids_ << SongMatch::id(s.artist, s.title); }

bool Owned::has(const Track& t) const {
    const SongMatch::Id want = SongMatch::id(t.artist, t.title);
    return std::any_of(ids_.begin(), ids_.end(), [&](const SongMatch::Id& i) { return SongMatch::same(i, want); });
}

QList<Track> moreFrom(const Search& s, const QString& artist, const Owned& owned, int limit) {
    const auto items = s.itunesArtistSongs(artist, 50);
    QList<Track> out; QSet<QString> seen;
    for (const auto& item : items) {
        Track t = s.fromItunes(item);
        if (!SongMatch::isBy(artist, t.artist)) continue;
        if (Search::junkPenalty(t.title + " " + t.album, "") > 0) continue;
        const QString tk = titleKey(t.title);
        if (tk.isEmpty() || seen.contains(tk) || owned.has(t)) continue;
        seen.insert(tk);
        t.thumbUrl = Search::thumb(t.artworkUrl);
        out << t;
        if (out.size() >= limit) break;
    }
    return out;
}

QList<Track> chart(const Search& s, int genreId, const Owned& owned, int limit) {
    const QJsonObject feed = Http::getObject(CHART.arg(genreId ? QString("/genre=%1").arg(genreId) : QString()))
                                 .value("feed").toObject();
    QJsonArray entries = feed.value("entry").isArray() ? feed.value("entry").toArray() : QJsonArray{feed.value("entry")};
    QStringList ids;
    for (const auto& e : entries) {
        const QString id = e.toObject().value("id").toObject().value("attributes").toObject().value("im:id").toString();
        if (!id.isEmpty()) ids << id;
    }
    if (ids.isEmpty()) return {};
    // the chart has few details; look the songs up for genre, explicitness and art
    QHash<QString, QJsonObject> byId;
    for (const auto& v : Http::getObject("https://itunes.apple.com/lookup", {{"id", ids.join(',')}}).value("results").toArray()) {
        const auto o = v.toObject();
        if (o.value("kind").toString() == "song") byId.insert(QString::number(qint64(o.value("trackId").toDouble())), o);
    }
    QList<Track> out; QSet<QString> seen;
    for (const auto& id : ids) {
        if (!byId.contains(id)) continue;
        Track t = s.fromItunes(byId[id]);
        const QString tk = titleKey(t.title);
        if (seen.contains(tk) || owned.has(t)) continue;
        seen.insert(tk);
        t.thumbUrl = Search::thumb(t.artworkUrl);
        out << t;
        if (out.size() >= limit) break;
    }
    return out;
}

QList<Section> onlineSections(const Search& s, const QList<Song>& songs) {
    const Owned owned(songs);
    if (songs.isEmpty()) {
        QList<Track> t;
        try { t = chart(s, 0, owned); } catch (...) {}
        if (t.isEmpty()) return {};
        return {{"Popular right now", "Download a few songs and this page fills up with picks for you", t}};
    }
    QList<QFuture<Section>> jobs;
    for (const auto& a : topArtists(songs, 3)) {
        const QString name = a.name;
        jobs << QtConcurrent::run([&s, &owned, name] {
            Section sec{"More from " + name, "Popular songs you don't have yet", {}};
            try { sec.tracks = moreFrom(s, name, owned); } catch (...) {}
            return sec;
        });
    }
    for (const auto& [id, label] : topGenres(songs)) {
        const int gid = id; const QString lab = label;
        jobs << QtConcurrent::run([&s, &owned, gid, lab] {
            Section sec{"Top " + lab + " right now", "Because you listen to a lot of " + lab, {}};
            try { sec.tracks = chart(s, gid, owned); } catch (...) {}
            return sec;
        });
    }
    QList<Section> out;
    for (auto& f : jobs) { Section sec = f.result(); if (!sec.tracks.isEmpty()) out << sec; }
    return out;
}
}  // namespace Recommend

// ============================================================================ Taste / RadioBrain
void Taste::bump(const QString& a, double by) {
    const QString k = Recommend::artistKey(a);
    if (!k.isEmpty()) w_[k] = std::clamp(w_.value(k, 0.0) + by, -4.0, 6.0);
}

static QJsonObject deezer(const QString& path, const Http::Params& p = {}) {
    return Http::getObject("https://api.deezer.com" + path, p);
}

static qint64 findArtist(const QString& name) {
    const QString key = Text::clean(name);
    const QJsonArray found = deezer("/search/artist", {{"q", name}, {"limit", "5"}}).value("data").toArray();
    for (const bool exact : {true, false}) for (const auto& v : found) {
        const auto a = v.toObject();
        const QString n = Text::clean(a.value("name").toString());
        if (exact ? n == key : Text::sim(n, key) > 0.85) return qint64(a.value("id").toDouble());
    }
    return 0;
}

qint64 RadioBrain::artistId(const QString& name) const {
    // "Hall & Oates" is one act, "Drake & Future" are two: try the whole name first
    const QString whole = name.trimmed(), main = Recommend::mainArtist(whole);
    const qint64 id = findArtist(whole);
    return id || main == whole ? id : findArtist(main);
}

QList<Candidate> RadioBrain::parseTracks(const QJsonArray& arr, const QString& source) {
    QList<Candidate> out;
    for (int i = 0; i < arr.size(); ++i) {
        const auto o = arr[i].toObject();
        const auto album = o.value("album").toObject();
        QString cover = album.value("cover_xl").toString();
        if (cover.isEmpty()) cover = album.value("cover_big").toString();
        out.append({o.value("title").toString(), o.value("artist").toObject().value("name").toString(),
                    album.value("title").toString(), o.value("duration").toDouble(), cover,
                    o.value("explicit_lyrics").toBool(), o.value("rank").toInt(), source, i});
    }
    return out;
}

QList<Candidate> RadioBrain::topOf(qint64 id, int n) const {
    return parseTracks(deezer(QString("/artist/%1/top").arg(id), {{"limit", QString::number(n)}}).value("data").toArray(), "top");
}

QList<Candidate> RadioBrain::pool(const QString& anchorArtist) const {
    const qint64 id = artistId(anchorArtist);
    if (!id) return {};
    QList<Candidate> out;
    try { out += parseTracks(deezer(QString("/artist/%1/radio").arg(id), {{"limit", "40"}}).value("data").toArray(), "radio"); } catch (...) {}
    try { out += topOf(id, 10); } catch (...) {}
    try {
        for (const auto& v : deezer(QString("/artist/%1/related").arg(id), {{"limit", "4"}}).value("data").toArray()) {
            const qint64 rid = qint64(v.toObject().value("id").toDouble());
            try { out += parseTracks(deezer(QString("/artist/%1/top").arg(rid), {{"limit", "5"}}).value("data").toArray(), "related"); } catch (...) {}
        }
    } catch (...) {}
    QSet<QString> seen; QList<Candidate> res;
    for (const auto& c : out) if (!c.title.isEmpty() && !seen.contains(c.key())) { seen.insert(c.key()); res << c; }
    return res;
}

QList<QPair<Candidate, double>> RadioBrain::rank(const QList<Candidate>& pool, const Taste& taste, const QStringList& recentArtists,
                                                const QSet<QString>& exclude, const QSet<QString>& libraryTop,
                                                const std::function<bool(const Candidate&)>& owned) {
    if (pool.isEmpty()) return {};
    int maxRank = 1; QHash<QString, int> sizes;
    for (const auto& c : pool) { maxRank = std::max(maxRank, c.rank); sizes[c.source]++; }
    QStringList recent; for (const auto& a : recentArtists) recent << Recommend::artistKey(a);
    QList<Candidate> eligible;
    for (const auto& c : pool) {
        if (exclude.contains(c.key())) continue;
        if (c.duration != 0 && (c.duration < MIN_SECONDS || c.duration > MAX_SECONDS)) continue;
        if (Search::junkPenalty(c.title + " " + c.album, "") != 0) continue;
        if (taste.weight(c.artist) <= -2.5) continue;           // skipped twice: leave them out
        eligible << c;
    }
    if (!recent.isEmpty()) {   // variety rule: never the same artist twice in a row (unless nothing else is left)
        QList<Candidate> other;
        for (const auto& c : eligible) if (Recommend::artistKey(c.artist) != recent.first()) other << c;
        if (!other.isEmpty()) eligible = other;
    }
    QList<QPair<Candidate, double>> out;
    for (const auto& c : eligible) {
        const QString a = Recommend::artistKey(c.artist);
        double s = 1.0;
        s -= 0.4 * c.order / std::max(1, sizes.value(c.source, 1));
        s += 0.25 * c.rank / maxRank;
        s += 0.35 * taste.weight(c.artist);
        s += c.source == "radio" ? 0.15 : c.source == "top" ? 0.1 : 0.0;
        if (libraryTop.contains(a)) s += 0.25;
        if (owned(c)) s += 0.2;
        int inRecent = 0; for (int i = 0; i < std::min<int>(4, recent.size()); ++i) if (recent[i] == a) ++inRecent;
        s -= 0.6 * inRecent;
        s += rng_.generateDouble() * 0.2;
        out.append({c, s});
    }
    std::stable_sort(out.begin(), out.end(), [](const auto& x, const auto& y) { return x.second > y.second; });
    return out;
}

std::optional<Candidate> RadioBrain::pick(const QList<Candidate>& pool, const Taste& taste, const QStringList& recent,
                                          const QSet<QString>& exclude, const QSet<QString>& libraryTop,
                                          const std::function<bool(const Candidate&)>& owned) {
    auto r = rank(pool, taste, recent, exclude, libraryTop, owned);
    if (r.isEmpty()) return std::nullopt;
    return r.first().first;
}

Track RadioBrain::toTrack(const Search& s, const Candidate& c, const QString& fallbackGenre) const {
    const Search::Lookup found = s.lookup(c.artist, c.title, c.duration);
    if (found.track) return *found.track;
    Track t;
    t.title = c.title; t.artist = c.artist; t.album = c.album; t.genre = found.genre.isEmpty() ? fallbackGenre : found.genre; t.duration = c.duration;
    t.artworkUrl = c.cover; t.thumbUrl = c.cover; t.explicitness = c.isExplicit ? "explicit" : "notExplicit"; t.source = "Deezer";
    return t.autoFolder();
}

// ============================================================================ Artists
namespace Artists {
std::optional<ArtistPage> page(const QString& name) {
    RadioBrain brain;
    const qint64 id = brain.artistId(name);
    if (!id) return std::nullopt;
    const QJsonObject info = deezer(QString("/artist/%1").arg(id));
    ArtistPage p;
    p.name = info.value("name").toString(name);
    p.picture = info.value("picture_xl").toString(info.value("picture_big").toString());
    p.fans = info.value("nb_fan").toInt();
    try { p.top = brain.topOf(id, 10); } catch (...) {}
    try {
        for (const auto& v : deezer(QString("/artist/%1/related").arg(id), {{"limit", "10"}}).value("data").toArray()) {
            const auto o = v.toObject();
            p.related.append({o.value("name").toString(), o.value("picture_medium").toString()});
        }
    } catch (...) {}
    if (!p.top.isEmpty()) p.genre = Search().lookup(p.top.first().artist, p.top.first().title, p.top.first().duration).genre;
    return p;
}

QList<Mix> mixes(const QStringList& topArtists, int n) {
    QList<Mix> out;
    RadioBrain brain;
    for (int i = 0; i < std::min<int>(n, topArtists.size()); ++i) {
        const QString seed = topArtists[i];
        try {
            const qint64 id = brain.artistId(seed);
            if (!id) { out.append({i + 1, seed, {seed}, {}}); continue; }
            const QJsonObject info = deezer(QString("/artist/%1").arg(id));
            QStringList names{info.value("name").toString(seed)};
            for (const auto& v : deezer(QString("/artist/%1/related").arg(id), {{"limit", "3"}}).value("data").toArray())
                names << v.toObject().value("name").toString();
            out.append({i + 1, seed, names, info.value("picture_medium").toString()});
        } catch (...) {}
    }
    return out;
}
}  // namespace Artists

// ============================================================================ Lyrics
int Lyrics::lineAt(qint64 pos) const {
    int lo = 0, hi = int(synced.size()) - 1, ans = -1;
    while (lo <= hi) {
        int mid = (lo + hi) / 2;
        if (synced[mid].timeMs <= pos) { ans = mid; lo = mid + 1; } else hi = mid - 1;
    }
    return ans;
}

QList<LyricLine> Lyrics::parseLrc(const QString& lrc) {
    static const QRegularExpression TAG(R"(\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\])");
    QList<LyricLine> out;
    for (const QString& raw : lrc.split('\n')) {
        QList<QRegularExpressionMatch> tags;
        auto it = TAG.globalMatch(raw);
        while (it.hasNext()) tags << it.next();
        if (tags.isEmpty()) continue;
        const QString text = raw.mid(tags.last().capturedEnd()).trimmed();
        for (const auto& m : tags) {
            const QString frac = m.captured(3);
            const int fracMs = frac.isEmpty() ? 0 : frac.size() == 1 ? frac.toInt() * 100 : frac.size() == 2 ? frac.toInt() * 10 : frac.left(3).toInt();
            out.append({m.captured(1).toLongLong() * 60000 + m.captured(2).toLongLong() * 1000 + fracMs, text});
        }
    }
    std::stable_sort(out.begin(), out.end(), [](const LyricLine& a, const LyricLine& b) { return a.timeMs < b.timeMs; });
    return out;
}

namespace LyricsSource {
static Lyrics fromJson(const QJsonObject& o) {
    Lyrics l;
    if (o.value("syncedLyrics").isString()) l.synced = Lyrics::parseLrc(o.value("syncedLyrics").toString());
    if (o.value("plainLyrics").isString()) l.plain = o.value("plainLyrics").toString();
    return l;
}

Lyrics fetch(const QString& artist, const QString& title, double durationSec) {
    const QString a = Recommend::mainArtist(artist);
    QString t = Text::stripFeat(title);
    t.replace(QRegularExpression(R"(\s+(ft|feat)\.?\s.*$)", QRegularExpression::CaseInsensitiveOption), "");
    t.replace(QRegularExpression(R"(\s*[(\[].*?[)\]])"), "");
    t = t.trimmed();
    if (t.isEmpty()) return {};
    try {
        Http::Params p{{"artist_name", a}, {"track_name", t}};
        if (durationSec > 0) p.append({"duration", QString::number(int(durationSec))});
        Lyrics l = fromJson(Http::getObject("https://lrclib.net/api/get", p));
        if (!l.isEmpty()) return l;
    } catch (...) {}
    const QJsonArray arr = Http::getArray("https://lrclib.net/api/search", {{"artist_name", a}, {"track_name", t}});
    const QString tk = Recommend::titleKey(t), ak = Recommend::artistKey(a);
    QList<QJsonObject> matches;
    for (const auto& v : arr) {
        const auto o = v.toObject();
        if (Recommend::titleKey(o.value("trackName").toString()) == tk &&
            (Text::clean(o.value("artistName").toString()).contains(ak) || Recommend::artistKey(o.value("artistName").toString()) == ak))
            matches << o;
    }
    std::stable_sort(matches.begin(), matches.end(), [&](const QJsonObject& x, const QJsonObject& y) {
        const bool xs = x.value("syncedLyrics").isString(), ys = y.value("syncedLyrics").isString();
        if (xs != ys) return xs;
        if (durationSec <= 0) return false;
        return std::abs(x.value("duration").toDouble() - durationSec) < std::abs(y.value("duration").toDouble() - durationSec);
    });
    return matches.isEmpty() ? Lyrics{} : fromJson(matches.first());
}
}  // namespace LyricsSource
