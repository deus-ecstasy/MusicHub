#include "songmatch.h"
#include "core.h"
#include "discover.h"

#include <QCache>
#include <QHash>
#include <QMutex>
#include <QRegularExpression>
#include <algorithm>
#include <cmath>

namespace SongMatch {
namespace {
QSet<QString> set(const char* words) {
    const QStringList l = QString::fromUtf8(words).simplified().split(' ');
    return QSet<QString>(l.begin(), l.end());
}

const QString HARD = QString::fromUtf8("()[]{}|–—•:;\"“”„«»~/,「」『』【】〈〉《》・");

/** Words that say nothing about which song it is. */
const QSet<QString> NOISE = set("official audio video videos music lyric lyrics lyrical visualizer visualiser visual mv m v hd hq uhd "
    "4k 8k 1080p 720p explicit clean uncensored dirty censored remaster remastered version ver full song single album original new "
    "prod produced by from the a soundtrack motion picture ost clip oficial letra videoclip color coded eng sub with and feat ft "
    "featuring x high quality performance edition deluxe bonus track mix radio edit edited main lp ep stereo mono digital vevo "
    "topic hot premiere");
/** …unless they're right next to the title: "New Home" isn't "Home". */
const QSet<QString> GLUE = set("the a new with from and x radio original hot visual single high mono special mix picture motion music full");
/** "(Album Version)" is just the song; "(Taylor's Version)" is another recording. */
const QSet<QString> NEUTRAL_VER = set("album single main original explicit clean full lyric lyrics official audio video soundtrack remaster "
    "remastered studio long standard lp ep the radio edited uncensored censored dirty short stereo mono digital deluxe hd hq new");
/** Not the recording you asked for, whatever else matches. */
const QSet<QString> NEVER = set("karaoke cover covers covered tribute reaction reacts tutorial lesson teaser trailer snippet interview "
    "nightcore 8d loop looped hour hours mashup practice instrumental parody drumless chords megamix medley fanmade unboxing "
    "instrumentals");
/** The same song in another recording: only when nothing better exists. */
const QHash<QString, QString> ALTERED = {
    {"remix", "remix"}, {"rmx", "remix"}, {"bootleg", "remix"}, {"rework", "remix"}, {"live", "live"}, {"acoustic", "acoustic"},
    {"slowed", "slowed"}, {"reverb", "slowed"}, {"sped", "sped"}, {"speed", "sped"}, {"demo", "demo"}, {"extended", "extended"},
    {"unplugged", "live"}, {"stripped", "acoustic"}, {"acapella", "acapella"}, {"orchestral", "orchestral"}, {"boosted", "boosted"},
    {"lofi", "lofi"}, {"piano", "piano"}, {"unreleased", "demo"}, {"chopped", "slowed"}, {"screwed", "slowed"}};
const QSet<QString> CHANNEL_WORDS = set("topic vevo official music channel tv the oficial");
const QHash<QString, QString> ROMAN = {{"ii", "2"}, {"iii", "3"}, {"iv", "4"}, {"one", "1"}, {"two", "2"}, {"three", "3"}, {"i", "1"}};

const QRegularExpression SPLIT(
    R"(\s*(?:&|,|\+| feat\.? | ft\.? | featuring | x (?!\s*(?:[&,+]|and |with |feat|ft))| and | with | vs\.? )\s*)",
    QRegularExpression::CaseInsensitiveOption);
const QRegularExpression BRACKETS(R"(\s*[(\[{][^)\]}]*[)\]}]?)");
const QRegularExpression IN_BRACKETS(R"([(\[{]([^)\]}]*)[)\]}])");
const QRegularExpression FT_TAIL(R"(\s+(?:ft|feat|featuring)\.?\s.*$)", QRegularExpression::CaseInsensitiveOption);
const QRegularExpression CHANNEL_TAIL("(vevo|official|topic)$");

// ---------------------------------------------------------------------------- words
bool alnum(QChar c) { return c.isLetter() || c.isDigit(); }

/** Lower case, no accents, plain letters: "Beyoncé" → "beyonce", "𝙨𝙡𝙤𝙬𝙚𝙙" → "slowed", "（" → "(" */
QString fold(const QString& text) {
    QString s = text, out;
    s.replace(QChar(0x2122), ' ').replace(QChar(0xAE), ' ').replace(QChar(0xA9), ' ');       // ™ ® ©
    for (QChar c : s.normalized(QString::NormalizationForm_KD)) if (c.category() != QChar::Mark_NonSpacing) out += c;
    return out.normalized(QString::NormalizationForm_C).toLower();
}

QStringList wordsOf(const QList<Tok>& toks) { QStringList l; for (const auto& t : toks) l << t.w; return l; }
bool isNumber(const QString& w) { return !w.isEmpty() && std::all_of(w.begin(), w.end(), [](QChar c) { return c.isDigit(); }); }
bool isYear(const QString& w) { return w.size() == 4 && isNumber(w) && (w.startsWith("19") || w.startsWith("20")); }
bool isLatin(const QString& w) { return std::any_of(w.begin(), w.end(), [](QChar c) { return c >= 'a' && c <= 'z'; }); }
QString digits(const QString& w) { QString d; for (QChar c : w) if (c.isDigit()) d += c; return d; }
bool tells(const QString& w) { return NOISE.contains(w) || ALTERED.contains(w) || NEVER.contains(w); }

QString without(const QStringList& ws, const QSet<QString>& drop) {
    QString s;
    for (const auto& w : ws) if (!drop.contains(w)) s += w;
    return s;
}

/** A name without spaces, "the", "VEVO" …: "The Weeknd" = "Weeknd" = "TheWeekndVEVO" */
QString squash(const QStringList& name) {
    QString s = without(name, CHANNEL_WORDS);
    s.remove(CHANNEL_TAIL);
    return s.isEmpty() ? name.join("") : s;
}

/** Second names in brackets: "Burning Up (FIRE)" → [fire] */
QList<QStringList> alternatives(const QString& title) {
    QList<QStringList> out;
    const QString t = fold(title);
    auto it = IN_BRACKETS.globalMatch(t);
    while (it.hasNext()) {
        const QStringList w = words(it.next().captured(1));
        if (!w.isEmpty() && std::none_of(w.begin(), w.end(), [](const QString& x) { return tells(x) || x == "pt" || isYear(x); })) out << w;
    }
    return out;
}

bool sameWord(const QString& a, const QString& b) {          // N***A / N****
    return a == b || ((a.contains('*') || b.contains('*')) && a[0] == b[0]);
}

struct Span {                                                // [from, to)
    int from = 0, to = 0;
    bool contains(int i) const { return i >= from && i < to; }
};

/** First window of ws (from start) that spells `want`, however it's split into words. */
std::optional<Span> find(const QStringList& ws, const QStringList& want, int start = 0) {
    if (want.isEmpty()) return std::nullopt;
    const QString target = want.join("");
    for (int i = start; i < ws.size(); ++i) {
        if (i + want.size() <= ws.size()) {
            bool all = true;
            for (int k = 0; k < want.size() && all; ++k) all = sameWord(ws[i + k], want[k]);
            if (all) return Span{i, i + int(want.size())};
        }
        QString acc;
        for (int j = i; j < ws.size(); ++j) {
            acc += ws[j];
            if (acc == target) return Span{i, j + 1};
            if (acc.size() >= target.size() || !target.startsWith(acc)) break;
        }
    }
    return std::nullopt;
}

/** The artist credit as a whole, and each name in it. */
QList<QStringList> credited(const QString& artist) {
    QList<QStringList> out;
    for (const auto& n : QStringList{artist} + artist.split(SPLIT)) {
        const QStringList w = words(n);
        if (!w.isEmpty() && !out.contains(w)) out << w;
    }
    return out;
}

/** Version tags of the words outside the title: "remix", "live", "ver:taylors", "pt:2" … */
QSet<QString> versions(const QList<Tok>& toks) {
    QSet<QString> tags;
    for (int i = 0; i < toks.size(); ++i) {
        const QString& w = toks[i].w;
        const QString before = i > 0 ? toks[i - 1].w : QString();
        if (ALTERED.contains(w)) tags << ALTERED[w];
        else if ((w == "version" || w == "ver") && i > 0 && !toks[i].hard && !NEUTRAL_VER.contains(before) &&
                 !ALTERED.contains(before) && !isNumber(before)) tags << "ver:" + before;
        else if (w == "pt" && i + 1 < toks.size()) tags << "pt:" + ROMAN.value(toks[i + 1].w, toks[i + 1].w);
    }
    return tags;
}

QSet<QString> parts(const QSet<QString>& tags) { QSet<QString> p; for (const auto& t : tags) if (t.startsWith("pt:")) p << t; return p; }

/** Who made the remix: "(Seeb Remix)" → {seeb} */
QSet<QString> remixerOf(const QList<Tok>& toks, const QSet<QString>& artistWords) {
    QSet<QString> out;
    for (int i = 0; i < toks.size(); ++i) {
        const QString& t = toks[i].w;
        if (t != "remix" && t != "rmx" && t != "bootleg" && t != "rework") continue;
        for (int j = i; j > 0 && !toks[j].hard;) {
            --j;
            const QString& w = toks[j].w;
            if (!NOISE.contains(w) && !artistWords.contains(w) && !isYear(w)) out << w;
        }
    }
    return out;
}
}  // namespace

QList<Tok> tokens(const QString& text) {
    QString s = fold(text);
    s.replace(QChar(0x2019), '\'').replace(QChar(0x2018), '\'').replace('`', '\'');
    QList<Tok> out;
    QString cur;
    bool hard = true;
    auto flush = [&] {
        QString w = cur; cur.clear();
        if (w.count('*') == 1) while (w.endsWith('*')) w.chop(1);          // "wokeuplikethis*"
        if (std::any_of(w.begin(), w.end(), alnum)) { out.append({w == "part" ? QString("pt") : w, hard}); hard = false; }
    };
    for (int i = 0; i < s.size(); ++i) {
        const QChar c = s[i], prev = i > 0 ? s[i - 1] : QChar(' '), next = i + 1 < s.size() ? s[i + 1] : QChar(' ');
        if (alnum(c) || c == '*') cur += c;
        else if (c == '$') cur += 's';
        else if (c == '!' && alnum(prev) && alnum(next)) cur += 'i';
        else if (c == '\'') { if (!(alnum(prev) && alnum(next))) { flush(); hard = true; } }
        else if (c == '&' || c == '+') { flush(); out.append({"and", hard}); hard = false; }
        else if (HARD.contains(c) || (c == '-' && (prev == ' ' || next == ' '))) { flush(); hard = true; }
        else flush();
    }
    flush();
    return out;
}

QStringList words(const QString& s) { return wordsOf(tokens(s)); }

QStringList core(const QString& title) {
    QString t = fold(title);
    t.replace(BRACKETS, " ").remove(FT_TAIL);
    const int i = int(t.indexOf(" - "));
    if (i > 0) {
        const QStringList tail = words(t.mid(i + 3));
        if (std::any_of(tail.begin(), tail.end(), tells)) t = t.left(i);
    }
    const QStringList w = words(t);
    return w.isEmpty() ? words(title) : w;
}

// ---------------------------------------------------------------------------- the same song?
static Id makeId(const QString& artist, const QString& title) {
    Id id;
    id.title = core(title);
    const QList<Tok> all = tokens(title);
    if (const auto hit = find(wordsOf(all), id.title)) {
        const QList<Tok> rest = all.mid(0, hit->from) + all.mid(hit->to);
        id.tags = versions(rest);
        for (const auto& t : rest) if (NEVER.contains(t.w)) id.tags << t.w;
    }
    // "Runaway Pt. 2" = "Runaway (Part 2)"
    const int n = int(id.title.size());
    if (n > 2 && id.title[n - 2] == "pt") {
        id.tags << "pt:" + ROMAN.value(id.title[n - 1], id.title[n - 1]);
        id.title = id.title.mid(0, n - 2);
    }
    id.spelled = id.title.join("");
    for (const auto& a : credited(artist)) id.names << squash(a);
    return id;
}

Id id(const QString& artist, const QString& title) {
    static QMutex mutex;
    static QCache<QString, Id> known(4000);
    const QString k = artist + '\n' + title;
    { QMutexLocker l(&mutex); if (const Id* i = known.object(k)) return *i; }
    const Id made = makeId(artist, title);
    QMutexLocker l(&mutex);
    known.insert(k, new Id(made));
    return made;
}

bool sameArtist(const Id& a, const Id& b) { return a.names.intersects(b.names); }

static bool sameTitle(const Id& a, const Id& b) {
    if (a.spelled.isEmpty() || a.tags != b.tags) return false;
    if (a.spelled == b.spelled) return true;
    if (!(a.spelled.contains('*') || b.spelled.contains('*')) || a.title.size() != b.title.size()) return false;
    for (int i = 0; i < a.title.size(); ++i) if (!sameWord(a.title[i], b.title[i])) return false;
    return true;
}

bool same(const Id& a, const Id& b) { return sameTitle(a, b) && sameArtist(a, b); }

bool isBy(const QString& name, const QString& credit) {
    const auto flat = [](const QString& s) {
        QStringList w = words(s);
        w.removeAll("and");
        const QString f = without(w, CHANNEL_WORDS);
        return f.isEmpty() ? w.join("") : f;
    };
    const QString want = flat(name);
    if (want.isEmpty()) return false;
    const QStringList people = credit.split(SPLIT);
    // (a run of names, because "Tyler, The Creator" is one person in "Tyler, The Creator & Kali Uchis")
    for (int i = 0; i < people.size(); ++i) {
        QString run;
        for (int j = i; j < people.size(); ++j) { run += flat(people[j]); if (run == want) return true; }
    }
    return false;
}

QString songKey(const QString& artist, const QString& title) {
    const Id i = id(artist, title);
    QStringList tags(i.tags.begin(), i.tags.end());
    tags.sort();
    return Recommend::artistKey(artist) + "|" + Recommend::titleKey(title) + (tags.isEmpty() ? QString() : "|" + tags.join(','));
}

// ---------------------------------------------------------------------------- is this upload the song?
Want::Want(const QString& title, const QString& artist, double seconds, const QString& album) : duration(seconds) {
    core = SongMatch::core(title);
    for (const auto& a : alternatives(title)) if (a != core) alts << a;
    const QList<Tok> full = tokens(title);
    fullWords = wordsOf(full);
    artists = credited(artist);
    for (const auto& a : artists) for (const auto& w : a) artistWords << w;
    for (const auto& w : fullWords + words(album)) known << w;
    known.unite(artistWords);
    QList<Tok> rest;
    if (const auto hit = find(fullWords, core)) rest = full.mid(0, hit->from) + full.mid(hit->to);
    vers = versions(rest);
    for (const auto& w : fullWords) if (NEVER.contains(w)) never << w;
    remixer = remixerOf(rest, artistWords);
    latin = isLatin(core.join(""));
}

std::optional<Verdict> judge(const Want& want, const QString& title, const QString& channel, double duration) {
    const QList<Tok> toks = tokens(title);
    const QStringList ws = wordsOf(toks);
    const QStringList ch = words(channel);
    const QString chJoined = ch.join("");
    QString chName = without(ch, CHANNEL_WORDS);
    chName.remove(CHANNEL_TAIL);
    const int n = int(ws.size());

    // ---- the artist must be named, in the title or as the uploader
    bool official = false, near = false, named = false;
    std::optional<Span> artistHit;
    for (const auto& a : want.artists) {
        const QString sq = a.join("");
        QString bare = without(a, CHANNEL_WORDS);
        if (bare.isEmpty()) bare = sq;
        if (!chName.isEmpty() && (chName == sq || chName == bare)) official = true;
        else if (find(ch, a) || (sq.size() >= 5 && chJoined.contains(sq))) near = true;
        if (const auto hit = find(ws, a)) { named = true; if (!artistHit) artistHit = hit; }
    }
    if (!want.artists.isEmpty() && !(official || near || named)) return std::nullopt;
    const bool timed = duration > 0 && want.duration > 0;
    const double diff = timed ? std::abs(duration - want.duration) : 0.0;

    // features and credits after ft./prod. don't count as title words
    QList<bool> credit(n, false);
    bool on = false;
    for (int i = 0; i < n; ++i) {
        if (toks[i].hard) on = false;
        credit[i] = on;
        if (ws[i] == "ft" || ws[i] == "feat" || ws[i] == "featuring" || ws[i] == "prod" || ws[i] == "produced") on = true;
    }
    const auto extra = [&](int i, bool glue = false) {
        const QString& w = ws[i];
        if (want.known.contains(w) || credit[i] || isYear(w) || ALTERED.contains(w) || NEVER.contains(w)) return false;
        return !NOISE.contains(w) || (glue && GLUE.contains(w));
    };

    // ---- the title must be there, as a phrase of its own
    /** How well the title stands on its own there (nullopt = it's part of another title). */
    const auto at = [&](const Span& hit) -> std::optional<double> {
        // a song named like its artist ("THE SCOTTS"): the artist's name alone doesn't prove the title
        if (artistHit && hit.from >= artistHit->from && hit.to <= artistHit->to)
            for (int i = 0; i < n; ++i) if (!artistHit->contains(i) && !NOISE.contains(ws[i])) return std::nullopt;
        int glued = 0;
        for (int i = hit.from; i > 0 && !toks[i].hard;) if (extra(--i, true)) ++glued;
        for (int i = hit.to; i < n && !toks[i].hard; ++i) if (extra(i, true)) ++glued;
        if (hit.to < n && !toks[hit.to].hard && !isYear(ws[hit.to]) &&
            (isNumber(ws[hit.to]) || ws[hit.to] == "ii" || ws[hit.to] == "iii" || ws[hit.to] == "iv")) return std::nullopt;   // "Intro 2"
        // words in the same breath make it another title ("Stay With Me"), unless the length says otherwise
        if (glued > 0 && (!timed || diff > 10 || glued > 3)) return std::nullopt;
        int other = -glued;
        for (int i = 0; i < n; ++i) if (!hit.contains(i) && extra(i)) ++other;
        return -0.25 * glued - 0.03 * std::clamp(other, 0, 6);
    };

    bool found = false;
    double s = 0;
    Span hit;
    const auto better = [&](double v, const Span& h) { if (!found || v > s) { found = true; s = v; hit = h; } };
    const QList<QStringList> names = QList<QStringList>{want.core} + want.alts;
    for (int k = 0; k < names.size(); ++k) {
        if (k > 0 && (!timed || diff > 10)) break;
        for (auto h = find(ws, names[k]); h; h = find(ws, names[k], h->from + 1))
            if (const auto v = at(*h)) better(k > 0 ? *v - 0.3 : *v, *h);
    }
    if (!found && timed && diff <= 5) {                                     // a near spelling (Colour / Color)
        const QString t = want.core.join("");
        const int len = int(want.core.size());
        if (t.size() >= 8) for (int i = 0; i + len <= n; ++i) {
            const QString win = ws.mid(i, len).join("");
            if (Text::ratio(win, t) < 0.9 || digits(win) != digits(t)) continue;
            if (const auto v = at({i, i + len})) better(*v - 0.2, {i, i + len});
            break;
        }
    }
    if (!found) {                                                           // the title in another alphabet, on the artist's own channel
        bool any = false, latin = false;
        for (int i = 0; i < n; ++i) if (extra(i)) { any = true; latin |= isLatin(ws[i]); }
        if (!(want.latin && any && !latin && official && timed && diff <= 2)) return std::nullopt;
        better(-0.5, {0, 0});
    }

    // ---- the same version
    if (ws.contains("type") && ws.contains("beat") && !want.fullWords.contains("type")) return std::nullopt;
    QSet<QString> never;
    for (int i = 0; i < n; ++i) if (!hit.contains(i) && NEVER.contains(ws[i])) never << ws[i];
    if (!want.never.contains(never)) return std::nullopt;
    const QList<Tok> outside = toks.mid(0, hit.from) + toks.mid(hit.to);
    const QSet<QString> vers = versions(outside);
    if (parts(vers) != parts(want.vers)) return std::nullopt;
    int wrong = int((QSet<QString>(vers) - want.vers).size() + (QSet<QString>(want.vers) - vers).size() +
                    (QSet<QString>(want.never) - never).size());
    const QSet<QString> by = remixerOf(outside, want.artistWords);
    if (!by.isEmpty() && !want.remixer.isEmpty() && !by.intersects(want.remixer)) ++wrong;
    s -= 0.8 * wrong;

    // ---- length
    if (timed) {
        if (duration > want.duration * 1.6 + 30 || duration < want.duration * 0.6) return std::nullopt;   // full album, 1-hour loop, clip
        s += diff <= 3 ? 0.6 : diff <= 10 ? 0.3 : diff > 40 ? -0.4 : 0.0;
        s -= 0.01 * std::min(diff, 10.0);
    }
    s += official ? 0.55 : (near ? 0.15 : 0.0) + (named ? 0.15 : 0.0);
    if (ws.contains("video") && !ws.contains("lyric") && !ws.contains("lyrics")) s -= 0.05;   // music videos can have intros and gaps
    return Verdict{s, wrong == 0, official};
}
}  // namespace SongMatch
