#include "search.h"
#include "engine.h"
#include "discover.h"
#include "songmatch.h"

#include <QHash>
#include <QJsonArray>
#include <QJsonDocument>
#include <QUrl>
#include <QUrlQuery>
#include <algorithm>

namespace {
const QString ITUNES_SEARCH = "https://itunes.apple.com/search";
const QString ITUNES_LOOKUP = "https://itunes.apple.com/lookup";
const QList<QRegularExpression> CLEAN_PATTERNS = [] {
    QList<QRegularExpression> l;
    for (auto p : {R"(\bclean\b)", R"(\bcensored\b)", R"(\bradio edit\b)", R"(\bradio version\b)", R"(\bedited\b)",
                   R"(\bfamily friendly\b)", R"(\bno swearing\b)", R"(\bkidz?\b version)"})
        l << QRegularExpression(p, QRegularExpression::CaseInsensitiveOption);
    return l;
}();
const QList<QRegularExpression> EXPLICIT_PATTERNS = [] {
    QList<QRegularExpression> l;
    for (auto p : {R"(\bexplicit\b)", R"(\buncensored\b)", R"(\bdirty\b)"})
        l << QRegularExpression(p, QRegularExpression::CaseInsensitiveOption);
    return l;
}();
const QRegularExpression ARTIST_SPLIT(R"(\s*(?:&|,| feat\.? | x | and )\s*)");
const QRegularExpression ARTIST_SPLIT_WIDE(R"(\s*(?:&|,| feat\.? | ft\.? | x | and | with )\s*)");
const QRegularExpression CREDITED(R"((?:originally performed by|in the style of|made famous by|tribute to)\s+([^)\]]+))",
                                  QRegularExpression::CaseInsensitiveOption);
const QRegularExpression EDITION_WORDS(R"(\b(clean|explicit|radio edit|edited)\b)");
const QRegularExpression OFFICIAL_SUFFIX(R"(\s*[(\[](official|lyrics?|audio|video|music video|mv|visualizer|hd|4k)[^)\]]*[)\]])",
                                         QRegularExpression::CaseInsensitiveOption);

QString str(const QJsonObject& o, const char* k) {
    const auto v = o.value(QLatin1String(k));
    if (v.isString()) return v.toString();
    if (v.isDouble()) return QString::number(v.toDouble(), 'f', 0);
    return {};
}

bool anyMatch(const QList<QRegularExpression>& pats, const QString& t) {
    for (const auto& p : pats) if (p.match(t).hasMatch()) return true;
    return false;
}

QString editionKey(const QString& title) { QString t = Text::clean(title); t.replace(EDITION_WORDS, ""); return t.trimmed(); }
}  // namespace

const QStringList Search::JUNK_WORDS = {"karaoke", "instrumental", "cover", "tribute", "remix", "sped up", "slowed",
    "reverb", "8d", "nightcore", "live", "reaction", "lyrics video", "piano version", "acoustic", "made famous",
    "kidz bop", "in the style of", "originally performed", "lullaby", "8 bit", "workout"};

bool Search::isUrl(const QString& text) {
    static const QRegularExpression re(R"(^(https?://|www\.)\S+$)", QRegularExpression::CaseInsensitiveOption);
    return re.match(text.trimmed()).hasMatch();
}

double Search::junkPenalty(const QString& candidate, const QString& query) {
    const QString c = candidate.toLower(), q = query.toLower();
    int n = 0;
    for (const auto& w : JUNK_WORDS) if (c.contains(w) && !q.contains(w)) ++n;
    return n * 0.25;
}

double Search::censoredPenalty(const QString& candidate, const QString& reference) {
    const QString c = candidate.toLower(), ref = reference.toLower();
    for (const auto& p : CLEAN_PATTERNS) if (p.match(c).hasMatch() && !p.match(ref).hasMatch()) return 0.6;
    return 0.0;
}

bool Search::matchesClean(const QString& t) { return anyMatch(CLEAN_PATTERNS, t); }
bool Search::matchesExplicit(const QString& t) { return anyMatch(EXPLICIT_PATTERNS, t); }

QString Search::hiResArt(const QString& url) { QString u = url; u.replace(QRegularExpression(R"(/\d+x\d+bb\.)"), "/600x600bb."); return u; }
QString Search::thumb(const QString& url) { QString u = url; u.replace(QRegularExpression(R"(/\d+x\d+bb\.)"), "/120x120bb."); return u; }
QString Search::mainArtist(const QString& artist) { return artist.toLower().split(ARTIST_SPLIT).value(0); }

// ---------------------------------------------------------------------------- iTunes
Track Search::fromItunes(const QJsonObject& item) const {
    Track t;
    t.title = str(item, "trackName"); t.artist = str(item, "artistName"); t.album = str(item, "collectionName");
    t.genre = str(item, "primaryGenreName"); t.year = str(item, "releaseDate").left(4);
    t.duration = item.value("trackTimeMillis").toDouble() / 1000.0;
    t.artworkUrl = hiResArt(str(item, "artworkUrl100")); t.previewUrl = str(item, "previewUrl");
    t.trackNumber = item.value("trackNumber").toInt(); t.explicitness = str(item, "trackExplicitness");
    t.source = "Apple Music catalogue";
    return t.autoFolder();
}

static QList<QJsonObject> songsOf(const QJsonObject& resp) {
    QList<QJsonObject> out;
    for (const auto& v : resp.value("results").toArray()) {
        auto o = v.toObject();
        if (o.value("kind").toString() == "song") out << o;
    }
    return out;
}

QList<QJsonObject> Search::itunesSearch(const QString& term, int limit) const {
    return songsOf(Http::getObject(ITUNES_SEARCH, {{"term", term}, {"entity", "song"}, {"media", "music"},
                                                   {"limit", QString::number(limit)}}));
}

QList<QJsonObject> Search::itunesArtistSongs(const QString& term, int limit) const {
    return songsOf(Http::getObject(ITUNES_SEARCH, {{"term", term}, {"entity", "song"}, {"media", "music"},
                                                   {"attribute", "artistTerm"}, {"limit", QString::number(limit)}}));
}

QPair<QString, QString> Search::splitArtistTitle(const QString& raw, const QString& fallbackArtist) {
    QString r = raw; r.replace(OFFICIAL_SUFFIX, ""); r = r.trimmed();
    for (const QString sep : {QString(" - "), QString::fromUtf8(" – "), QString::fromUtf8(" — "), QString(" | ")}) {
        int i = r.indexOf(sep);
        if (i >= 0) return {r.left(i).trimmed(), r.mid(i + sep.size()).trimmed()};
    }
    return {fallbackArtist, r};
}

// ---------------------------------------------------------------------------- name search
QList<Track> Search::searchByName(const QString& query) const {
    QList<QJsonObject> items;
    try { items = itunesSearch(query); } catch (...) {}
    const bool wantsClean = matchesClean(query);

    QStringList artistNames, creditedNames;
    for (const auto& i : items) {
        artistNames << str(i, "artistName").toLower();
        auto it = CREDITED.globalMatch(str(i, "trackName") + " " + str(i, "collectionName"));
        while (it.hasNext()) creditedNames << it.next().captured(1).toLower();
    }
    const QString allArtists = artistNames.join(" | "), credited = creditedNames.join(" | ");
    auto popularity = [&](const QString& artist) {
        const QString main = mainArtist(artist);
        if (main.size() < 2) return 0.0;
        const int extra = Text::count(allArtists, main) - 1;
        return std::min(0.15 * extra, 0.3) + (credited.contains(main) ? 0.3 : 0.0);
    };

    const int n = std::max<int>(items.size(), 1);
    const QSet<QString> qWords = Text::words(query);
    QList<QPair<double, Track>> scored;
    for (int rank = 0; rank < items.size(); ++rank) {
        Track t = fromItunes(items[rank]);
        const QString base = Text::stripFeat(t.title);
        const double sim = std::max({Text::sim(query, t.artist + " " + base), Text::sim(query, base + " " + t.artist),
                                     Text::sim(query, base)});
        const QSet<QString> cWords = Text::words(t.artist + " " + t.title);
        const double coverage = qWords.isEmpty() ? 0.0 : double(QSet<QString>(qWords).intersect(cWords).size()) / qWords.size();
        const double textScore = 0.5 * sim + 0.5 * coverage;
        const double rankScore = 1.0 - double(rank) / n;
        const double score = 0.55 * textScore + 0.45 * rankScore + popularity(t.artist) -
                             junkPenalty(t.title + " " + t.album + " " + t.artist, query);
        t.wantClean = wantsClean;
        scored.append({score, t});
    }
    std::stable_sort(scored.begin(), scored.end(), [](const auto& a, const auto& b) { return a.first > b.first; });

    QSet<QString> seen;
    QList<Track> results;
    for (const auto& [s, t] : scored) {
        const QString key = editionKey(t.title) + "|" + Text::clean(t.artist);
        if (seen.contains(key)) continue;
        seen.insert(key);
        results << t;
    }
    if (results.isEmpty()) {
        try { results = youtubeSearch(query, 8); } catch (...) {}
        if (!wantsClean)
            std::stable_sort(results.begin(), results.end(), [&](const Track& a, const Track& b) {
                return censoredPenalty(a.title, query) < censoredPenalty(b.title, query);
            });
    }
    return results;
}

QList<Track> Search::youtubeSearch(const QString& query, int n) const {
    const QJsonObject info = Engine::search(query, n);
    QList<Track> out;
    for (const auto& v : info.value("entries").toArray()) {
        const QJsonObject e = v.toObject();
        if (e.isEmpty()) continue;
        QString channel = str(e, "channel"); if (channel.isEmpty()) channel = str(e, "uploader");
        const QString uploader = QString(channel).replace(" - Topic", "");
        auto [artist, title] = splitArtistTitle(str(e, "title"), uploader);
        QString url = str(e, "url"); if (url.isEmpty()) url = "https://www.youtube.com/watch?v=" + str(e, "id");
        const QJsonArray thumbs = e.value("thumbnails").toArray();
        const QString art = thumbs.isEmpty() ? QString() : thumbs.last().toObject().value("url").toString();
        Track t;
        t.title = title; t.artist = artist; t.duration = e.value("duration").toDouble();
        t.artworkUrl = art; t.thumbUrl = art; t.sourceUrl = url; t.source = "YouTube"; t.channel = channel; t.fromPage = true;
        t.tags = {str(e, "title")};
        out << t.autoFolder();
    }
    return out;
}

// ---------------------------------------------------------------------------- link search
/** Artists and length (seconds) of a Spotify track. The link preview only has the title, and many songs share one. */
std::optional<QPair<QString, double>> Search::spotifyDetails(const QString& url) {
    static const QRegularExpression ID(R"(/track/([A-Za-z0-9]+))"), ARTISTS(R"("artists":\s*(\[[^\]]*\]))"), DURATION(R"("duration":\s*(\d+))");
    const auto id = ID.match(url);
    if (!id.hasMatch()) return std::nullopt;
    try {
        const QString page = QString::fromUtf8(Http::get("https://open.spotify.com/embed/track/" + id.captured(1)));
        QStringList names;
        for (const auto& a : QJsonDocument::fromJson(ARTISTS.match(page).captured(1).toUtf8()).array()) names << a.toObject().value("name").toString();
        names.removeAll(QString());
        if (names.isEmpty()) return std::nullopt;
        return QPair<QString, double>{names.join(", "), DURATION.match(page).captured(1).toDouble() / 1000.0};
    } catch (...) { return std::nullopt; }
}
QList<Track> Search::searchByLink(const QString& raw) const {
    QString url = raw.trimmed();
    if (!url.toLower().startsWith("http")) url = "https://" + url;
    const QUrl u(url);
    const QString host = u.host().toLower();

    if (host.contains("spotify.com")) {   // not downloadable directly – read which song it is and match it
        const QJsonObject info = Http::getObject("https://open.spotify.com/oembed", {{"url", url}});
        const QString title = info.value("title").toString();
        if (title.isEmpty()) throw std::runtime_error("Couldn't read that Spotify link.");
        const auto details = spotifyDetails(url);
        if (!details) return searchByName(title);                    // (an album or playlist link)
        const Lookup found = lookup(details->first, title, details->second);
        if (found.track) return {*found.track};
        Track t;
        t.title = title; t.artist = details->first; t.duration = details->second; t.genre = found.genre; t.source = "Spotify";
        t.artworkUrl = t.thumbUrl = info.value("thumbnail_url").toString();
        return {t.autoFolder()};
    }
    if (host.contains("music.apple.com") || host.contains("itunes.apple.com")) {
        QString id = QUrlQuery(u).queryItemValue("i");
        if (id.isEmpty()) {
            auto m = QRegularExpression(R"(/song/[^/]+/(\d+))").match(url);
            if (m.hasMatch()) id = m.captured(1);
        }
        if (!id.isEmpty()) {
            auto songs = songsOf(Http::getObject(ITUNES_LOOKUP, {{"id", id}}));
            if (!songs.isEmpty()) return {fromItunes(songs.first())};
        }
    }
    QJsonObject info = Engine::info(url);
    if (info.value("_type").toString() == "playlist") {
        const auto entries = info.value("entries").toArray();
        if (entries.isEmpty()) throw std::runtime_error("That playlist is empty.");
        info = entries.first().toObject();
    }
    QString uploader;
    for (auto k : {"artist", "creator", "channel", "uploader"}) { uploader = str(info, k); if (!uploader.isEmpty()) break; }
    uploader.replace(" - Topic", "");
    QString artist, title;
    if (!str(info, "track").isEmpty()) { artist = uploader; title = str(info, "track"); }
    else std::tie(artist, title) = splitArtistTitle(str(info, "title"), uploader);
    QStringList tags;
    for (auto k : {"tags", "categories"}) for (const auto& v : info.value(k).toArray()) tags << v.toString();
    QString year = str(info, "release_year"); if (year.isEmpty()) year = str(info, "upload_date").left(4);
    Track track;
    track.title = title; track.artist = artist; track.album = str(info, "album"); track.genre = str(info, "genre");
    track.duration = info.value("duration").toDouble(); track.year = year; track.artworkUrl = str(info, "thumbnail");
    track.sourceUrl = str(info, "webpage_url").isEmpty() ? url : str(info, "webpage_url");
    track.source = str(info, "extractor_key").isEmpty() ? "Web" : str(info, "extractor_key");
    track.tags = tags; track.fromPage = true;
    track.autoFolder();
    try {   // enrich with catalogue info (genre, album, cover art) if this upload is a song from the catalogue
        const QString pageTitle = str(info, "title").isEmpty() ? title : str(info, "title");
        auto items = itunesSearch(artist + " " + title, 8);
        std::stable_sort(items.begin(), items.end(), [](const QJsonObject& a, const QJsonObject& b) {
            return (str(a, "trackExplicitness") == "cleaned") < (str(b, "trackExplicitness") == "cleaned");
        });
        for (const auto& item : items) {
            const Track c = fromItunes(item);
            const auto v = SongMatch::judge(SongMatch::Want(c.title, c.artist, c.duration, c.album), pageTitle, uploader, track.duration);
            if (v && v->same) {
                if (track.album.isEmpty()) track.album = c.album;
                if (track.genre.isEmpty()) track.genre = c.genre;
                if (!c.year.isEmpty()) track.year = c.year;
                if (!c.artworkUrl.isEmpty()) track.artworkUrl = c.artworkUrl;
                track.previewUrl = c.previewUrl; track.trackNumber = c.trackNumber; track.explicitness = c.explicitness;
                track.category.clear(); track.autoFolder();
                break;
            }
        }
    } catch (...) {}
    return {track};
}

// ---------------------------------------------------------------------------- exact / wide
bool Search::isExactMatch(const QString& query, const Track& track) const {
    QString q0 = query; q0.replace(QRegularExpression(R"(\b(clean|explicit|radio edit|lyrics|official|audio)\b)",
                                                      QRegularExpression::CaseInsensitiveOption), " ");
    const QSet<QString> q = Text::words(q0);
    if (q.isEmpty()) return false;
    QString tt = Text::stripFeat(track.title); tt.replace(QRegularExpression(R"(\s*[(\[].*?[)\]])"), "");
    QSet<QString> title = Text::words(tt);
    if (title.isEmpty()) title = Text::words(track.title);
    const QStringList artists = track.artist.toLower().split(ARTIST_SPLIT_WIDE);
    QSet<QString> artistWords;
    for (const auto& a : artists) artistWords.unite(Text::words(a));
    if (title.isEmpty() || artistWords.isEmpty()) return false;
    const bool titleOk = double(QSet<QString>(title).intersect(q).size()) / title.size() >= 0.8;
    const QString qSquashed = Text::clean(query).remove(' ');
    bool artistOk = !QSet<QString>(artistWords).subtract(title).intersect(q).isEmpty();
    if (!artistOk) for (const auto& a : artists) {
        const QString sq = Text::clean(a).remove(' ');
        if (QString(a).remove(' ').size() > 2 && qSquashed.contains(sq) && !title.contains(Text::words(a))) { artistOk = true; break; }
    }
    const QSet<QString> extra = QSet<QString>(q).subtract(title).subtract(artistWords);
    return titleOk && artistOk && extra.size() <= std::max<qsizetype>(1, q.size() / 4);
}

QList<Track> Search::searchWide(const QString& query, const QList<Track>& best, int limit) const {
    const QString q = query.trimmed();
    const bool wantsClean = matchesClean(q);
    QList<Track> results = best;
    QSet<QString> seen;
    auto key = [](const Track& t) {
        return editionKey(Text::stripFeat(t.title)) + "|" + Recommend::artistKey(t.artist);
    };
    for (const auto& t : results) seen.insert(key(t));

    struct Extra { double score; int order; Track track; };
    QList<Extra> extra;
    auto add = [&](const QList<QJsonObject>& items, double bonus) {
        for (int rank = 0; rank < items.size(); ++rank) {
            Track t = fromItunes(items[rank]);
            if (t.title.isEmpty() || seen.contains(key(t))) continue;
            seen.insert(key(t));
            t.wantClean = wantsClean;
            const double junk = junkPenalty(t.title + " " + t.album + " " + t.artist, q);
            extra.append({bonus - junk - rank / 200.0, int(extra.size()), t});
        }
    };
    try { add(itunesSearch(q, 50), 0.0); } catch (...) {}
    const QString qClean = Text::clean(q);
    QString artistHit;
    for (int i = 0; i < std::min<int>(10, results.size()); ++i) {
        const QString a = Text::clean(results[i].artist);
        if (Text::sim(a, qClean) > 0.8 || (!a.isEmpty() && qClean.contains(a))) { artistHit = results[i].artist; break; }
    }
    if (!artistHit.isEmpty()) try { add(itunesArtistSongs(artistHit, 50), 0.1); } catch (...) {}
    std::stable_sort(extra.begin(), extra.end(), [](const Extra& a, const Extra& b) {
        return a.score != b.score ? a.score > b.score : a.order < b.order;
    });
    for (const auto& e : extra) results << e.track;
    for (auto& t : results) if (t.thumbUrl.isEmpty()) t.thumbUrl = t.source == "YouTube" ? t.artworkUrl : thumb(t.artworkUrl);
    return results.mid(0, limit);
}

SearchOutcome Search::findSmart(const QString& query) const {
    SearchOutcome o;
    o.query = query.trimmed();
    if (o.query.isEmpty()) return o;
    if (isUrl(o.query)) { o.results = searchByLink(o.query); return o; }
    o.results = searchByName(o.query);
    if (o.results.isEmpty()) return o;
    if (o.results.first().source != "YouTube" && isExactMatch(o.query, o.results.first())) return o;
    o.exact = false;
    o.wide = o.results.first().source != "YouTube" ? searchWide(o.query, o.results) : o.results;
    for (auto& t : o.wide) if (t.thumbUrl.isEmpty()) t.thumbUrl = t.artworkUrl;
    return o;
}

// ---------------------------------------------------------------------------- the right song
Search::Lookup Search::choose(const QList<Track>& items, const QString& artist, const QString& title, double duration) {
    const SongMatch::Id want = SongMatch::id(artist, title);
    Lookup out;
    std::tuple<bool, bool, double> best;
    for (const auto& t : items) {
        const SongMatch::Id is = SongMatch::id(t.artist, t.title);
        if (out.genre.isEmpty() && SongMatch::sameArtist(want, is)) out.genre = t.genre;
        const double off = duration > 0 && t.duration > 0 ? std::abs(t.duration - duration) : 0.0;
        if (off > 10 || !SongMatch::same(want, is)) continue;
        const std::tuple<bool, bool, double> rank{off > 3, t.explicitness == "cleaned", off};
        if (!out.track || rank < best) { out.track = t; best = rank; }
    }
    if (out.track) out.track->thumbUrl = thumb(out.track->artworkUrl);
    return out;
}

Search::Lookup Search::lookup(const QString& artist, const QString& title, double duration) const {
    const QString name = SongMatch::id(artist, title).tags.isEmpty() ? Recommend::titleKey(title) : Text::stripFeat(title);
    QList<Track> items;
    try { for (const auto& i : itunesSearch(Recommend::mainArtist(artist) + " " + name, 8)) items << fromItunes(i); } catch (...) {}
    return choose(items, artist, title, duration);
}

QString Search::resolveSource(const Track& track, const std::function<QList<Track>(const QString&, int)>& youtube) const {
    if (!track.sourceUrl.isEmpty()) return track.sourceUrl;
    static const QRegularExpression LYRIC(R"(\blyrics?\b)", QRegularExpression::CaseInsensitiveOption);
    static const QRegularExpression OFFLINE("getaddrinfo|Errno|name resolution|resolve host|timed out|Network is unreachable|"
                                            "Connection (refused|reset|aborted)", QRegularExpression::CaseInsensitiveOption);
    const SongMatch::Want want(track.title, track.artist, track.duration, track.album);
    const QString reference = track.artist + " " + track.title;
    QSet<QString> seen;
    QString best, error;
    double bestScore = 0;
    bool rightVersion = false, answered = false;

    const auto look = [&](const QString& query, int n) {
        QList<Track> found;
        try { found = youtube(query, n); }
        catch (const CancelledError&) { throw; }
        catch (const std::exception& e) { error = QString::fromUtf8(e.what()); return; }
        answered = true;
        for (const auto& c : found) {
            if (seen.contains(c.sourceUrl)) continue;
            seen.insert(c.sourceUrl);
            const QString full = c.tags.isEmpty() ? c.title : c.tags.first();          // untrimmed YouTube title
            const auto v = SongMatch::judge(want, full, c.channel, c.duration);
            if (!v) continue;
            double s = v->score;
            const bool censored = censoredPenalty(full, reference) > 0, expl = matchesExplicit(full);
            if (track.hasExplicitLyrics() && !v->official && LYRIC.match(full).hasMatch()) s -= 0.2;
            if (track.wantClean) s += censored ? 0.3 : expl ? -0.3 : 0.0;
            else { if (censored) s -= 0.6; if (expl) s += 0.2; }
            if (best.isEmpty() || s > bestScore) { best = c.sourceUrl; bestScore = s; rightVersion = v->same; }
        }
    };

    if (track.wantClean) look(track.artist + " - " + track.title + " clean", 8);
    else if (track.explicitness != "notExplicit") look(track.artist + " - " + track.title + " explicit", 8);
    look(track.artist + " - " + track.title + " official audio", 8);
    if (!rightVersion) {     // not found (or only as a remix, live …): search more widely
        look(Recommend::mainArtist(track.artist) + " " + (want.vers.isEmpty() ? Recommend::titleKey(track.title) : track.title), 15);
        if (!rightVersion) look(track.artist + " " + track.title + " lyrics", 8);
    }
    if (!best.isEmpty()) return best;
    if (!answered) throw std::runtime_error(OFFLINE.match(error).hasMatch()
        ? std::string("Couldn't connect. Check your internet connection and try again.") : error.toStdString());
    throw std::runtime_error("This exact song wasn't found on YouTube.");
}
