#include "core.h"

#include <QThread>
#include <QCryptographicHash>
#include <QEventLoop>
#include <QJsonDocument>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QRegularExpression>
#include <QTimer>
#include <QUrlQuery>
#include <QVector>

// ============================================================================ Text
namespace Text {
namespace {
const QRegularExpression OFFICIAL_PAREN(R"(\((official|lyrics?|audio|video|music video|mv|visualizer|hd|4k)[^)]*\))");
const QRegularExpression OFFICIAL_BRACKET(R"(\[(official|lyrics?|audio|video|music video|mv|visualizer|hd|4k)[^\]]*\])");
const QRegularExpression NON_WORD(R"([^\p{L}\p{N}_\s&'])", QRegularExpression::UseUnicodePropertiesOption);
const QRegularExpression SPACES(R"(\s+)", QRegularExpression::UseUnicodePropertiesOption);
const QRegularExpression FEAT(R"(\s*[(\[](feat|ft|with)\.?\s[^)\]]*[)\]])", QRegularExpression::CaseInsensitiveOption);

struct Match { int i, j, k; };

Match longest(const QString& a, const QString& b, int alo, int ahi, int blo, int bhi) {
    int besti = alo, bestj = blo, bestk = 0;
    QVector<int> prev(b.size() + 1, 0), cur(b.size() + 1, 0);
    for (int i = alo; i < ahi; ++i) {
        std::fill(cur.begin(), cur.end(), 0);
        for (int j = blo; j < bhi; ++j) {
            if (a[i] == b[j]) {
                int k = (j > 0 ? prev[j - 1] : 0) + 1;
                cur[j] = k;
                if (k > bestk) { besti = i - k + 1; bestj = j - k + 1; bestk = k; }
            }
        }
        std::swap(prev, cur);
    }
    return {besti, bestj, bestk};
}
}  // namespace

QString clean(const QString& s) {
    QString t = s.toLower();
    t.replace(OFFICIAL_PAREN, " ");
    t.replace(OFFICIAL_BRACKET, " ");
    t.replace(NON_WORD, " ");
    t.replace(SPACES, " ");
    return t.trimmed();
}

QSet<QString> words(const QString& s) {
    QSet<QString> out;
    for (const auto& w : clean(s).split(' ', Qt::SkipEmptyParts)) out.insert(w);
    return out;
}

QString stripFeat(const QString& title) { QString t = title; t.replace(FEAT, ""); return t.trimmed(); }

double ratio(const QString& a, const QString& b) {
    const int total = a.size() + b.size();
    if (total == 0) return 1.0;
    int matches = 0;
    QList<std::array<int, 4>> queue{{0, int(a.size()), 0, int(b.size())}};
    while (!queue.isEmpty()) {
        auto [alo, ahi, blo, bhi] = queue.takeLast();
        Match m = longest(a, b, alo, ahi, blo, bhi);
        if (m.k > 0) {
            matches += m.k;
            if (alo < m.i && blo < m.j) queue.append({alo, m.i, blo, m.j});
            if (m.i + m.k < ahi && m.j + m.k < bhi) queue.append({m.i + m.k, ahi, m.j + m.k, bhi});
        }
    }
    return 2.0 * matches / total;
}

double sim(const QString& a, const QString& b) { return ratio(clean(a), clean(b)); }

int count(const QString& haystack, const QString& needle) {
    if (needle.isEmpty()) return 0;
    int n = 0, i = haystack.indexOf(needle);
    while (i >= 0) { ++n; i = haystack.indexOf(needle, i + needle.size()); }
    return n;
}
}  // namespace Text

// ============================================================================ Categorize
namespace Categorize {
namespace {
using F = Folder;
const QList<QPair<QString, F>>& genreList() {
    static const QList<QPair<QString, F>> L = {
        {"pop", {"Pop", "Mainstream Pop"}}, {"k-pop", {"Pop", "K-Pop"}}, {"kpop", {"Pop", "K-Pop"}},
        {"korean", {"Pop", "K-Pop"}}, {"j-pop", {"Pop", "J-Pop"}}, {"jpop", {"Pop", "J-Pop"}},
        {"c-pop", {"Pop", "C-Pop"}}, {"mandopop", {"Pop", "C-Pop"}}, {"cantopop", {"Pop", "C-Pop"}},
        {"chinese", {"Pop", "C-Pop"}}, {"taiwanese", {"Pop", "C-Pop"}}, {"teen pop", {"Pop", "Teen Pop"}},
        {"pop/rock", {"Pop", "Pop Rock"}}, {"pop rock", {"Pop", "Pop Rock"}},
        {"synth-pop", {"Pop", "Synth-Pop"}}, {"synthpop", {"Pop", "Synth-Pop"}},
        {"indie pop", {"Pop", "Indie Pop"}}, {"dance pop", {"Pop", "Dance Pop"}},
        {"adult contemporary", {"Pop", "Adult Contemporary"}}, {"singer/songwriter", {"Pop", "Singer-Songwriter"}},
        {"anime", {"Pop", "Anime"}}, {"vocal", {"Pop", "Vocal"}},
        {"hip-hop/rap", {"Hip-Hop", "Rap"}}, {"hip-hop", {"Hip-Hop", "Hip-Hop"}}, {"hip hop", {"Hip-Hop", "Hip-Hop"}},
        {"rap", {"Hip-Hop", "Rap"}}, {"trap", {"Hip-Hop", "Trap"}}, {"drill", {"Hip-Hop", "Drill"}},
        {"k-hip-hop", {"Hip-Hop", "K-Hip-Hop"}}, {"underground rap", {"Hip-Hop", "Underground"}},
        {"gangsta rap", {"Hip-Hop", "Gangsta Rap"}}, {"west coast rap", {"Hip-Hop", "West Coast"}},
        {"east coast rap", {"Hip-Hop", "East Coast"}}, {"uk hip-hop", {"Hip-Hop", "UK Hip-Hop"}},
        {"r&b/soul", {"R&B", "Soul"}}, {"r&b", {"R&B", "Contemporary R&B"}}, {"contemporary r&b", {"R&B", "Contemporary R&B"}},
        {"soul", {"R&B", "Soul"}}, {"neo-soul", {"R&B", "Neo-Soul"}}, {"funk", {"R&B", "Funk"}}, {"disco", {"R&B", "Disco"}},
        {"motown", {"R&B", "Motown"}}, {"k-r&b", {"R&B", "K-R&B"}},
        {"rock", {"Rock", "Classic & Modern Rock"}}, {"alternative", {"Rock", "Alternative"}},
        {"alternative rock", {"Rock", "Alternative"}}, {"indie rock", {"Rock", "Indie Rock"}}, {"indie", {"Rock", "Indie Rock"}},
        {"punk", {"Rock", "Punk"}}, {"pop punk", {"Rock", "Pop Punk"}}, {"hard rock", {"Rock", "Hard Rock"}},
        {"classic rock", {"Rock", "Classic Rock"}}, {"grunge", {"Rock", "Grunge"}}, {"emo", {"Rock", "Emo"}},
        {"j-rock", {"Rock", "J-Rock"}}, {"prog-rock/art rock", {"Rock", "Progressive"}}, {"psychedelic", {"Rock", "Psychedelic"}},
        {"rock & roll", {"Rock", "Rock & Roll"}}, {"metal", {"Metal", "Heavy Metal"}}, {"heavy metal", {"Metal", "Heavy Metal"}},
        {"death metal", {"Metal", "Death Metal"}}, {"black metal", {"Metal", "Black Metal"}}, {"metalcore", {"Metal", "Metalcore"}},
        {"nu metal", {"Metal", "Nu Metal"}}, {"thrash metal", {"Metal", "Thrash"}},
        {"electronic", {"Electronic", "General Electronic"}}, {"electronica", {"Electronic", "General Electronic"}},
        {"dance", {"Electronic", "Dance"}}, {"edm", {"Electronic", "EDM"}}, {"house", {"Electronic", "House"}},
        {"deep house", {"Electronic", "House"}}, {"techno", {"Electronic", "Techno"}}, {"trance", {"Electronic", "Trance"}},
        {"dubstep", {"Electronic", "Dubstep"}}, {"drum & bass", {"Electronic", "Drum & Bass"}},
        {"drum and bass", {"Electronic", "Drum & Bass"}}, {"ambient", {"Electronic", "Ambient"}}, {"lo-fi", {"Electronic", "Lo-Fi"}},
        {"lofi", {"Electronic", "Lo-Fi"}}, {"chillwave", {"Electronic", "Chill"}}, {"phonk", {"Electronic", "Phonk"}},
        {"hardstyle", {"Electronic", "Hardstyle"}}, {"future bass", {"Electronic", "Future Bass"}},
        {"country", {"Country", "Modern Country"}}, {"contemporary country", {"Country", "Modern Country"}},
        {"americana", {"Country", "Americana"}}, {"bluegrass", {"Country", "Bluegrass"}}, {"folk", {"Folk", "Folk"}},
        {"singer-songwriter", {"Folk", "Singer-Songwriter"}}, {"contemporary folk", {"Folk", "Contemporary Folk"}},
        {"latin", {"Latin", "Latin Pop"}}, {"latin pop", {"Latin", "Latin Pop"}}, {"reggaeton", {"Latin", "Reggaeton"}},
        {"urbano latino", {"Latin", "Urbano"}}, {QString::fromUtf8("música mexicana"), {"Latin", "Regional Mexican"}},
        {"regional mexicano", {"Latin", "Regional Mexican"}}, {"salsa", {"Latin", "Salsa"}}, {"bachata", {"Latin", "Bachata"}},
        {"latin urban", {"Latin", "Urbano"}}, {"brazilian", {"Latin", "Brazilian"}}, {"mpb", {"Latin", "Brazilian"}},
        {"sertanejo", {"Latin", "Brazilian"}}, {"funk brasileiro", {"Latin", "Brazilian"}},
        {"jazz", {"Jazz", "Jazz"}}, {"smooth jazz", {"Jazz", "Smooth Jazz"}}, {"vocal jazz", {"Jazz", "Vocal Jazz"}},
        {"bebop", {"Jazz", "Bebop"}}, {"blues", {"Blues", "Blues"}}, {"classical", {"Classical", "Classical"}},
        {"opera", {"Classical", "Opera"}}, {"orchestral", {"Classical", "Orchestral"}}, {"piano", {"Classical", "Piano"}},
        {"soundtrack", {"Soundtrack", "Film & TV"}}, {"original score", {"Soundtrack", "Score"}},
        {"video game", {"Soundtrack", "Video Game"}}, {"musicals", {"Soundtrack", "Musicals"}},
        {"reggae", {"Reggae", "Reggae"}}, {"dancehall", {"Reggae", "Dancehall"}}, {"afrobeats", {"World", "Afrobeats"}},
        {"afro-beat", {"World", "Afrobeats"}}, {"afropop", {"World", "Afrobeats"}}, {"amapiano", {"World", "Amapiano"}},
        {"african", {"World", "African"}}, {"bollywood", {"World", "Bollywood"}}, {"indian pop", {"World", "Indian Pop"}},
        {"worldwide", {"World", "World"}}, {"world", {"World", "World"}}, {"christian", {"Christian & Gospel", "Christian"}},
        {"christian & gospel", {"Christian & Gospel", "Gospel"}}, {"gospel", {"Christian & Gospel", "Gospel"}},
        {"children's music", {"Kids", "Children's Music"}}, {"holiday", {"Holiday", "Holiday"}},
        {"christmas", {"Holiday", "Christmas"}}, {"comedy", {"Other", "Comedy"}}, {"spoken word", {"Other", "Spoken Word"}},
        {"easy listening", {"Other", "Easy Listening"}}, {"new age", {"Other", "New Age"}},
        {"instrumental", {"Other", "Instrumental"}},
    };
    return L;
}
const QHash<QString, F>& genreMap() {
    static QHash<QString, F> m = [] { QHash<QString, F> h; for (auto& [k, v] : genreList()) h.insert(k, v); return h; }();
    return m;
}
const QStringList& byLength() {
    static QStringList keys = [] {
        QStringList k; for (auto& p : genreList()) k << p.first;
        std::stable_sort(k.begin(), k.end(), [](const QString& a, const QString& b) { return a.size() > b.size(); });
        return k;
    }();
    return keys;
}
const QList<QPair<QRegularExpression, F>>& hints() {
    static const QList<QPair<QRegularExpression, F>> H = {
        {QRegularExpression(R"(\bk-?pop\b|\bbts\b|blackpink|\btwice\b|stray kids|newjeans|aespa|le sserafim|\bseventeen\b|\bive\b|\bitzy\b|\btxt\b|enhypen)"), {"Pop", "K-Pop"}},
        {QRegularExpression(R"(\bj-?pop\b|\banime\b|yoasobi|kenshi yonezu|\bado\b)"), {"Pop", "J-Pop"}},
        {QRegularExpression(R"(\bphonk\b)"), {"Electronic", "Phonk"}},
        {QRegularExpression(R"(\blo-?fi\b)"), {"Electronic", "Lo-Fi"}},
        {QRegularExpression(R"(\bnightcore\b)"), {"Electronic", "Nightcore"}},
        {QRegularExpression(R"(\bdrill\b)"), {"Hip-Hop", "Drill"}},
        {QRegularExpression(R"(\btrap\b)"), {"Hip-Hop", "Trap"}},
        {QRegularExpression(R"(\brap\b|hip ?hop|freestyle|cypher)"), {"Hip-Hop", "Rap"}},
        {QRegularExpression(R"(\breggaeton\b|\bperreo\b)"), {"Latin", "Reggaeton"}},
        {QRegularExpression(R"(\bremix\b|\bedm\b|\bhouse\b|\btechno\b)"), {"Electronic", "Dance"}},
        {QRegularExpression(R"(\bmetal\b)"), {"Metal", "Heavy Metal"}},
        {QRegularExpression(R"(\bost\b|soundtrack|from the (film|movie|series))"), {"Soundtrack", "Film & TV"}},
        {QRegularExpression(R"(\bclassical\b|symphony|concerto|sonata|nocturne)"), {"Classical", "Classical"}},
        {QRegularExpression(R"(\bjazz\b)"), {"Jazz", "Jazz"}},
        {QRegularExpression(R"(\bcountry\b)"), {"Country", "Modern Country"}},
        {QRegularExpression(R"(\bchristmas\b|xmas)"), {"Holiday", "Christmas"}},
    };
    return H;
}
}  // namespace

Folder categorize(const QString& genre, const QString& title, const QString& artist, const QStringList& tags) {
    QString g = genre.trimmed().toLower();
    g.replace(QRegularExpression(R"(\s+)"), " ");
    const QString hint = (title + " " + artist + " " + tags.join(' ')).toLower();
    auto it = genreMap().constFind(g);
    if (it != genreMap().constEnd()) {
        if (it->first == "Pop" && it->second == "Mainstream Pop") {
            for (int i = 0; i < 2; ++i) if (hints()[i].first.match(hint).hasMatch()) return hints()[i].second;
        }
        return *it;
    }
    if (!g.isEmpty()) {
        for (const auto& key : byLength()) {
            if (key.size() > 2 &&
                QRegularExpression("(?<![a-z])" + QRegularExpression::escape(key) + "(?![a-z])").match(g).hasMatch())
                return genreMap().value(key);
        }
    }
    for (const auto& [re, result] : hints()) if (re.match(hint).hasMatch()) return result;
    if (!g.isEmpty()) {
        QStringList ws;
        for (const auto& w : genre.trimmed().split(' ')) ws << (w.isEmpty() ? w : w.left(1).toUpper() + w.mid(1).toLower());
        const QString nice = ws.join(' ');
        return {nice, nice};
    }
    return FALLBACK;
}

QMap<QString, QStringList> allCategories() {
    QMap<QString, QSet<QString>> out;
    for (const auto& [k, f] : genreList()) out[f.first].insert(f.second);
    for (const auto& [re, f] : hints()) out[f.first].insert(f.second);
    out[FALLBACK.first].insert(FALLBACK.second);
    QMap<QString, QStringList> res;
    for (auto it = out.begin(); it != out.end(); ++it) {
        QStringList l(it->begin(), it->end());
        l.sort(Qt::CaseInsensitive);
        res.insert(it.key(), l);
    }
    return res;
}
}  // namespace Categorize

// ============================================================================ Track
Track& Track::autoFolder() {
    if (category.isEmpty()) {
        auto f = Categorize::categorize(genre, title, artist, tags);
        category = f.first; subcategory = f.second;
    }
    return *this;
}

QString Track::key() const { return Text::clean(artist.section(',', 0, 0)) + "|" + Text::clean(Text::stripFeat(title)); }

QVariantMap Track::toMap() const {
    return {{"title", title}, {"artist", artist}, {"album", album}, {"genre", genre}, {"year", year},
            {"duration", duration}, {"artworkUrl", artworkUrl}, {"previewUrl", previewUrl}, {"sourceUrl", sourceUrl},
            {"source", source}, {"trackNumber", trackNumber}, {"explicit", explicitness}, {"wantClean", wantClean},
            {"channel", channel}, {"tags", tags}, {"thumbUrl", thumbUrl.isEmpty() ? artworkUrl : thumbUrl},
            {"category", category}, {"subcategory", subcategory}, {"display", display()},
            {"fromPage", fromPage},
            {"hasExplicit", hasExplicitLyrics()}};
}

Track Track::fromMap(const QVariantMap& m) {
    Track t;
    t.title = m.value("title").toString(); t.artist = m.value("artist").toString(); t.album = m.value("album").toString();
    t.genre = m.value("genre").toString(); t.year = m.value("year").toString(); t.duration = m.value("duration").toDouble();
    t.artworkUrl = m.value("artworkUrl").toString(); t.previewUrl = m.value("previewUrl").toString();
    t.sourceUrl = m.value("sourceUrl").toString(); t.source = m.value("source").toString();
    t.trackNumber = m.value("trackNumber").toInt(); t.explicitness = m.value("explicit").toString();
    t.wantClean = m.value("wantClean").toBool(); t.channel = m.value("channel").toString();
    t.tags = m.value("tags").toStringList(); t.thumbUrl = m.value("thumbUrl").toString();
    t.category = m.value("category").toString(); t.subcategory = m.value("subcategory").toString();
    t.fromPage = m.value("fromPage").toBool();
    return t.autoFolder();
}

// ============================================================================ Http
namespace Http {
const char* USER_AGENT = "MusicHub/2.0 (Windows desktop app)";

QByteArray get(const QString& url, const Params& params, int timeoutMs) {
    QUrl u(url);
    if (!params.isEmpty()) {
        QUrlQuery q;
        for (const auto& [k, v] : params) q.addQueryItem(k, QString::fromUtf8(QUrl::toPercentEncoding(v)));
        u.setQuery(q.query(QUrl::FullyEncoded), QUrl::StrictMode);
    }
    QNetworkAccessManager nam;
    QNetworkRequest req(u);
    req.setHeader(QNetworkRequest::UserAgentHeader, USER_AGENT);
    req.setAttribute(QNetworkRequest::RedirectPolicyAttribute, QNetworkRequest::NoLessSafeRedirectPolicy);
    QNetworkReply* reply = nam.get(req);
    QEventLoop loop;
    QTimer timer;
    timer.setSingleShot(true);
    QObject::connect(&timer, &QTimer::timeout, &loop, &QEventLoop::quit);
    QObject::connect(reply, &QNetworkReply::finished, &loop, &QEventLoop::quit);
    timer.start(timeoutMs);
    loop.exec();
    if (!reply->isFinished()) {
        reply->abort(); reply->deleteLater();
        throw std::runtime_error("Couldn't connect (timed out). Check your internet connection.");
    }
    const int status = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
    const auto err = reply->error();
    QByteArray body = reply->readAll();
    QString errText = reply->errorString();
    reply->deleteLater();
    if (err != QNetworkReply::NoError && status == 0)
        throw std::runtime_error(("Couldn't connect. Check your internet connection. (" + errText + ")").toStdString());
    if (status < 200 || status > 299)
        throw std::runtime_error(QString("HTTP %1 from %2").arg(status).arg(u.host()).toStdString());
    return body;
}

QJsonObject getObject(const QString& url, const Params& params) {
    for (int attempt = 1;; ++attempt) {
        const QJsonObject o = QJsonDocument::fromJson(get(url, params)).object();
        // Deezer takes about 50 questions in 5 seconds. Past that it answers "Quota limit exceeded" (code 4) with a
        // normal status, which looks like "nothing found": ask again a little later instead.
        if (o.value("error").toObject().value("code").toInt() != 4) return o;
        if (attempt == 4) throw std::runtime_error("The song catalogue is busy. Try again in a moment.");
        QThread::msleep(1500);
    }
}
QJsonArray getArray(const QString& url, const Params& params) { return QJsonDocument::fromJson(get(url, params)).array(); }
QByteArray download(const QString& url, int timeoutMs) { return get(url, {}, timeoutMs); }
}  // namespace Http

QString friendlyError(const std::exception& e) {
    QString msg = QString::fromUtf8(e.what());
    msg.replace(QRegularExpression("\x1B\\[[0-9;]*m"), "");
    const auto lines = msg.split('\n');
    for (int i = lines.size() - 1; i >= 0; --i) {
        const QString l = lines[i].trimmed();
        if (l.startsWith("ERROR:")) return l.mid(6).trimmed().left(300);
    }
    return lines.value(0).trimmed().left(300);
}
