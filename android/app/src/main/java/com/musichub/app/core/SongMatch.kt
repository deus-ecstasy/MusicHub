package com.musichub.app.core

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * "Is this really the song that was asked for?" – used to pick the upload to download, to find a
 * song in your library and to look songs up in the catalogue.
 *
 * Being *similar* isn't enough: "Boy in Luv" looks a lot like "Boy With Luv", and "Intro 2" like
 * "Intro". So the title has to be there as a phrase of its own, the artist has to be named (or be
 * the uploader), and remixes, live versions, part 2s … only count as the same song when that's
 * what was asked for. The desktop app has the same rules (songmatch.cpp).
 */
object SongMatch {
    /** A word, and whether something separates it from the word before it: "(", " - ", ":" … */
    class Tok(val w: String, val hard: Boolean)

    private const val HARD = "()[]{}|–—•:;\"“”„«»~/,「」『』【】〈〉《》・"

    private fun set(words: String) = words.trim().split(Regex("""\s+""")).toSet()

    /** Words that say nothing about which song it is. */
    private val NOISE = set("""official audio video videos music lyric lyrics lyrical visualizer visualiser visual mv m v hd hq uhd
        4k 8k 1080p 720p explicit clean uncensored dirty censored remaster remastered version ver full song single album original new
        prod produced by from the a soundtrack motion picture ost clip oficial letra videoclip color coded eng sub with and feat ft
        featuring x high quality performance edition deluxe bonus track mix radio edit edited main lp ep stereo mono digital vevo
        topic hot premiere""")
    /** …unless they're right next to the title: "New Home" isn't "Home". */
    private val GLUE = set("""the a new with from and x radio original hot visual single high mono special mix picture motion music full""")
    /** "(Album Version)" is just the song; "(Taylor's Version)" is another recording. */
    private val NEUTRAL_VER = set("""album single main original explicit clean full lyric lyrics official audio video soundtrack remaster
        remastered studio long standard lp ep the radio edited uncensored censored dirty short stereo mono digital deluxe hd hq new""")
    /** Not the recording you asked for, whatever else matches. */
    private val NEVER = set("""karaoke cover covers covered tribute reaction reacts tutorial lesson teaser trailer snippet interview
        nightcore 8d loop looped hour hours mashup practice instrumental parody drumless chords megamix medley fanmade unboxing
        instrumentals""")
    /** The same song in another recording: only when nothing better exists. */
    private val ALTERED = mapOf("remix" to "remix", "rmx" to "remix", "bootleg" to "remix", "rework" to "remix", "live" to "live",
        "acoustic" to "acoustic", "slowed" to "slowed", "reverb" to "slowed", "sped" to "sped", "speed" to "sped", "demo" to "demo",
        "extended" to "extended", "unplugged" to "live", "stripped" to "acoustic", "acapella" to "acapella",
        "orchestral" to "orchestral", "boosted" to "boosted", "lofi" to "lofi", "piano" to "piano", "unreleased" to "demo",
        "chopped" to "slowed", "screwed" to "slowed")
    private val CHANNEL_WORDS = set("topic vevo official music channel tv the oficial")
    private val ROMAN = mapOf("ii" to "2", "iii" to "3", "iv" to "4", "one" to "1", "two" to "2", "three" to "3", "i" to "1")

    private val SPLIT = Regex("""\s*(?:&|,|\+| feat\.? | ft\.? | featuring | x (?!\s*(?:[&,+]|and |with |feat|ft))| and | with | vs\.? )\s*""", RegexOption.IGNORE_CASE)
    private val BRACKETS = Regex("""\s*[(\[\{][^)\]\}]*[)\]\}]?""")
    private val IN_BRACKETS = Regex("""[(\[\{]([^)\]\}]*)[)\]\}]""")
    private val FT_TAIL = Regex("""\s+(?:ft|feat|featuring)\.?\s.*$""", RegexOption.IGNORE_CASE)
    private val CHANNEL_TAIL = Regex("""(vevo|official|topic)$""")

    // ---------------------------------------------------------------------------- words
    /** Lower case, no accents, plain letters: "Beyoncé" → "beyonce", "𝙨𝙡𝙤𝙬𝙚𝙙" → "slowed", "（" → "(" */
    private fun fold(s: String): String {
        val d = Normalizer.normalize(s.replace('™', ' ').replace('®', ' ').replace('©', ' '), Normalizer.Form.NFKD)
        val b = StringBuilder(d.length)
        for (c in d) if (c.category != CharCategory.NON_SPACING_MARK) b.append(c)
        return Normalizer.normalize(b, Normalizer.Form.NFC).lowercase()
    }

    fun tokens(text: String): List<Tok> {
        val s = fold(text).replace('’', '\'').replace('‘', '\'').replace('`', '\'')
        val out = ArrayList<Tok>()
        val cur = StringBuilder()
        var hard = true
        fun flush() {
            var w = cur.toString(); cur.setLength(0)
            if (w.count { it == '*' } == 1) w = w.trimEnd('*')             // "wokeuplikethis*"
            if (w.any { it.isLetterOrDigit() }) { out += Tok(if (w == "part") "pt" else w, hard); hard = false }
        }
        for (i in s.indices) {
            val c = s[i]
            val prev = if (i > 0) s[i - 1] else ' '
            val next = if (i + 1 < s.length) s[i + 1] else ' '
            when {
                c.isLetterOrDigit() || c == '*' -> cur.append(c)
                c == '$' -> cur.append('s')
                c == '!' && prev.isLetterOrDigit() && next.isLetterOrDigit() -> cur.append('i')
                c == '\'' -> if (!(prev.isLetterOrDigit() && next.isLetterOrDigit())) { flush(); hard = true }
                c == '&' || c == '+' -> { flush(); out += Tok("and", hard); hard = false }
                c in HARD || (c == '-' && (prev == ' ' || next == ' ')) -> { flush(); hard = true }
                else -> flush()
            }
        }
        flush()
        return out
    }

    fun words(s: String) = tokens(s).map { it.w }

    private fun isYear(w: String) = w.length == 4 && w.all { it in '0'..'9' } && (w.startsWith("19") || w.startsWith("20"))
    private fun isNumber(w: String) = w.isNotEmpty() && w.all { it.isDigit() }

    /** The bare song title: no (feat. X), (Remix), – Remastered 2011 … */
    fun core(title: String): List<String> {
        var t = FT_TAIL.replace(BRACKETS.replace(fold(title), " "), "")
        val i = t.indexOf(" - ")
        if (i > 0 && words(t.substring(i + 3)).any { it in NOISE || it in ALTERED || it in NEVER }) t = t.substring(0, i)
        return words(t).ifEmpty { words(title) }
    }

    /** Second names in brackets: "Burning Up (FIRE)" → [fire] */
    private fun alternatives(title: String): List<List<String>> = IN_BRACKETS.findAll(fold(title)).map { words(it.groupValues[1]) }
        .filter { w -> w.isNotEmpty() && w.none { it in NOISE || it in ALTERED || it in NEVER || it == "pt" || isYear(it) } }.toList()

    private fun sameWord(a: String, b: String) = a == b || (('*' in a || '*' in b) && a[0] == b[0])   // N***A / N****

    /** First window of [ws] (from [start]) that spells [want], however it's split into words. End is exclusive. */
    private fun find(ws: List<String>, want: List<String>, start: Int = 0): IntRange? {
        if (want.isEmpty()) return null
        val target = want.joinToString("")
        for (i in start until ws.size) {
            if (i + want.size <= ws.size && want.indices.all { sameWord(ws[i + it], want[it]) }) return i until i + want.size
            var acc = ""
            for (j in i until ws.size) {
                acc += ws[j]
                if (acc == target) return i until j + 1
                if (acc.length >= target.length || !target.startsWith(acc)) break
            }
        }
        return null
    }

    /** The artist credit as a whole, and each name in it. */
    private fun credited(artist: String): List<List<String>> =
        (listOf(artist) + artist.split(SPLIT)).map { words(it) }.filter { it.isNotEmpty() }.distinct()

    /** Version tags of the words outside the title: "remix", "live", "ver:taylors", "pt:2" … */
    private fun versions(toks: List<Tok>): Set<String> {
        val tags = HashSet<String>()
        toks.forEachIndexed { i, t ->
            val before = if (i > 0) toks[i - 1].w else ""
            val altered = ALTERED[t.w]
            if (altered != null) tags += altered
            else if ((t.w == "version" || t.w == "ver") && i > 0 && !t.hard && before !in NEUTRAL_VER && before !in ALTERED && !isNumber(before))
                tags += "ver:$before"
            else if (t.w == "pt" && i + 1 < toks.size) tags += "pt:" + (ROMAN[toks[i + 1].w] ?: toks[i + 1].w)
        }
        return tags
    }

    /** Who made the remix: "(Seeb Remix)" → {seeb} */
    private fun remixer(toks: List<Tok>, artistWords: Set<String>): Set<String> {
        val out = HashSet<String>()
        toks.forEachIndexed { i, t ->
            if (t.w == "remix" || t.w == "rmx" || t.w == "bootleg" || t.w == "rework") {
                var j = i
                while (j > 0 && !toks[j].hard) {
                    j--
                    val w = toks[j].w
                    if (w !in NOISE && w !in artistWords && !isYear(w)) out += w
                }
            }
        }
        return out
    }

    // ---------------------------------------------------------------------------- the same song?
    /** What identifies a song: its bare title, its version and who it's credited to. */
    class Id(artist: String, title: String) {
        internal val title: List<String>
        internal val spelled: String
        internal val tags: Set<String>
        internal val names: Set<String>

        init {
            var c = core(title)
            val all = tokens(title)
            val hit = find(all.map { it.w }, c)
            val rest = if (hit == null) emptyList() else all.subList(0, hit.first) + all.subList(hit.last + 1, all.size)
            val t = HashSet(versions(rest))
            rest.forEach { if (it.w in NEVER) t += it.w }
            // "Runaway Pt. 2" = "Runaway (Part 2)"
            if (c.size > 2 && c[c.size - 2] == "pt") { t += "pt:" + (ROMAN[c.last()] ?: c.last()); c = c.dropLast(2) }
            this.title = c
            spelled = c.joinToString("")
            tags = t
            names = credited(artist).map { squash(it) }.toSet()
        }

        /** Text form, for caches ("remix" and "original" get their own entry). */
        val versionKey get() = tags.sorted().joinToString(",")
    }

    /** A name without spaces, "the", "VEVO" …: "The Weeknd" = "Weeknd" = "TheWeekndVEVO" */
    private fun squash(name: List<String>): String {
        val s = CHANNEL_TAIL.replace(name.filter { it !in CHANNEL_WORDS }.joinToString(""), "")
        return s.ifEmpty { name.joinToString("") }
    }

    private val ids = object : LinkedHashMap<Pair<String, String>, Id>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, Id>) = size > 4000
    }

    fun id(artist: String, title: String): Id {
        val k = artist to title
        synchronized(ids) { ids[k] }?.let { return it }
        return Id(artist, title).also { synchronized(ids) { ids[k] = it } }
    }

    /** Is [name] one of the people in this [credit]? ("Future" isn't in "Future Islands", and
     *  "Tyler, The Creator" is one person in "Tyler, The Creator & Kali Uchis".) */
    fun isBy(name: String, credit: String): Boolean {
        fun flat(s: String): String {
            val w = words(s).filter { it != "and" }
            return w.filter { it !in CHANNEL_WORDS }.ifEmpty { w }.joinToString("")
        }
        val want = flat(name)
        if (want.isEmpty()) return false
        val parts = credit.split(SPLIT).map { flat(it) }
        for (i in parts.indices) {
            var run = ""
            for (j in i until parts.size) { run += parts[j]; if (run == want) return true }
        }
        return false
    }

    /** One text key per song, for caches: the same for every spelling, different for a remix, live version … */
    fun songKey(artist: String, title: String): String {
        val tags = id(artist, title).versionKey
        return "${Recommend.artistKey(artist)}|${Recommend.titleKey(title)}" + if (tags.isEmpty()) "" else "|$tags"
    }

    fun sameTitle(a: Id, b: Id): Boolean = a.tags == b.tags && a.spelled.isNotEmpty() && (a.spelled == b.spelled ||
        (('*' in a.spelled || '*' in b.spelled) && a.title.size == b.title.size && a.title.indices.all { sameWord(a.title[it], b.title[it]) }))

    fun sameArtist(a: Id, b: Id): Boolean = a.names.any { it in b.names }

    /** The same recording (as far as names can tell): same title, same version, an artist in common. */
    fun same(a: Id, b: Id): Boolean = sameTitle(a, b) && sameArtist(a, b)

    // ---------------------------------------------------------------------------- is this upload the song?
    /** The song you asked for. [duration] in seconds (0 = unknown). */
    class Want(title: String, artist: String, val duration: Double = 0.0, album: String = "") {
        internal val core = core(title)
        internal val alts = alternatives(title).filter { it != core }
        private val full = tokens(title)
        internal val fullWords = full.map { it.w }
        internal val artists = credited(artist)
        internal val artistWords = artists.flatten().toSet()
        internal val known = fullWords.toSet() + words(album) + artistWords
        private val rest = find(fullWords, core)?.let { full.subList(0, it.first) + full.subList(it.last + 1, full.size) } ?: emptyList()
        internal val vers = versions(rest)
        internal val never = fullWords.filter { it in NEVER }.toSet()
        internal val remixer = remixer(rest, artistWords)
        internal val latin = core.any { w -> w.any { it in 'a'..'z' } }
    }

    /** [score]: higher = better upload. [same]: the version that was asked for. [official]: on the artist's own channel. */
    class Verdict(val score: Double, val same: Boolean, val official: Boolean)

    /** Is the upload [title] by [channel] the song [want]? null = no, it's something else. */
    fun judge(want: Want, title: String, channel: String, duration: Double): Verdict? {
        val toks = tokens(title)
        val ws = toks.map { it.w }
        val ch = words(channel)
        val chJoined = ch.joinToString("")
        val chName = CHANNEL_TAIL.replace(ch.filter { it !in CHANNEL_WORDS }.joinToString(""), "")

        // ---- the artist must be named, in the title or as the uploader
        var official = false; var near = false; var named = false
        for (a in want.artists) {
            val sq = a.joinToString("")
            val bare = a.filter { it !in CHANNEL_WORDS }.joinToString("").ifEmpty { sq }
            if (chName.isNotEmpty() && (chName == sq || chName == bare)) official = true
            else if (find(ch, a) != null || (sq.length >= 5 && sq in chJoined)) near = true
            if (find(ws, a) != null) named = true
        }
        if (want.artists.isNotEmpty() && !(official || near || named)) return null
        val artistHit = want.artists.firstNotNullOfOrNull { find(ws, it) }
        val diff = if (duration > 0 && want.duration > 0) abs(duration - want.duration) else null

        // features and credits after ft./prod. don't count as title words
        val credit = BooleanArray(toks.size)
        var on = false
        toks.forEachIndexed { i, t ->
            if (t.hard) on = false
            credit[i] = on
            if (t.w == "ft" || t.w == "feat" || t.w == "featuring" || t.w == "prod" || t.w == "produced") on = true
        }
        fun extra(i: Int, glue: Boolean = false): Boolean {
            val w = ws[i]
            if (w in want.known || credit[i] || isYear(w) || w in ALTERED || w in NEVER) return false
            return w !in NOISE || (glue && w in GLUE)
        }

        // ---- the title must be there, as a phrase of its own
        /** How well the title stands on its own there (null = it's part of another title). */
        fun at(hit: IntRange): Double? {
            val a = hit.first; val b = hit.last + 1
            // a song named like its artist ("THE SCOTTS"): the artist's name alone doesn't prove the title
            if (artistHit != null && a >= artistHit.first && b <= artistHit.last + 1 &&
                ws.indices.any { it !in artistHit && ws[it] !in NOISE }) return null
            var glued = 0
            var i = a
            while (i > 0 && !toks[i].hard) { i--; if (extra(i, true)) glued++ }
            i = b
            while (i < ws.size && !toks[i].hard) { if (extra(i, true)) glued++; i++ }
            if (b < ws.size && !toks[b].hard && !isYear(ws[b]) &&
                (isNumber(ws[b]) || ws[b] == "ii" || ws[b] == "iii" || ws[b] == "iv")) return null            // "Intro 2"
            // words in the same breath make it another title ("Stay With Me"), unless the length says otherwise
            if (glued > 0 && (diff == null || diff > 10 || glued > 3)) return null
            val other = max(0, ws.indices.count { it !in hit && extra(it) } - glued)
            return -0.25 * glued - 0.03 * min(other, 6)
        }

        var best: Pair<Double, IntRange>? = null
        for ((k, name) in (listOf(want.core) + want.alts).withIndex()) {
            if (k > 0 && (diff == null || diff > 10)) break
            var hit = find(ws, name)
            while (hit != null) {
                val v = at(hit)?.let { if (k > 0) it - 0.3 else it }
                if (v != null && (best == null || v > best!!.first)) best = v to hit
                hit = find(ws, name, hit.first + 1)
            }
        }
        if (best == null && diff != null && diff <= 5) {                  // a near spelling (Colour / Color)
            val t = want.core.joinToString(""); val n = want.core.size
            if (t.length >= 8) for (i in 0..ws.size - n) {
                val win = ws.subList(i, i + n).joinToString("")
                if (Text.ratio(win, t) >= 0.9 && win.filter { it.isDigit() } == t.filter { it.isDigit() }) {
                    at(i until i + n)?.let { best = (it - 0.2) to (i until i + n) }
                    break
                }
            }
        }
        if (best == null) {                                               // the title in another alphabet, on the artist's own channel
            val left = ws.indices.filter { extra(it) }.map { ws[it] }
            if (want.latin && left.isNotEmpty() && left.none { w -> w.any { it in 'a'..'z' } } && official && diff != null && diff <= 2)
                best = -0.5 to IntRange.EMPTY
            else return null
        }
        var s = best!!.first
        val hit = best!!.second

        // ---- the same version
        val never = ws.indices.filter { it !in hit && ws[it] in NEVER }.map { ws[it] }.toSet()
        if ("type" in ws && "beat" in ws && "type" !in want.fullWords) return null
        if (never.any { it !in want.never }) return null
        val outside = if (hit.isEmpty()) toks else toks.subList(0, hit.first) + toks.subList(hit.last + 1, toks.size)
        val vers = versions(outside)
        if (vers.filter { it.startsWith("pt:") }.toSet() != want.vers.filter { it.startsWith("pt:") }.toSet()) return null
        var wrong = (vers - want.vers).size + (want.vers - vers).size + (want.never - never).size
        val by = remixer(outside, want.artistWords)
        if (by.isNotEmpty() && want.remixer.isNotEmpty() && by.none { it in want.remixer }) wrong++
        s -= 0.8 * wrong

        // ---- length
        if (diff != null) {
            if (duration > want.duration * 1.6 + 30 || duration < want.duration * 0.6) return null   // full album, 1-hour loop, clip
            s += if (diff <= 3) 0.6 else if (diff <= 10) 0.3 else if (diff > 40) -0.4 else 0.0
            s -= 0.01 * min(diff, 10.0)
        }
        s += if (official) 0.55 else (if (near) 0.15 else 0.0) + (if (named) 0.15 else 0.0)
        if ("video" in ws && "lyric" !in ws && "lyrics" !in ws) s -= 0.05        // music videos can have intros and gaps
        return Verdict(s, wrong == 0, official)
    }
}
