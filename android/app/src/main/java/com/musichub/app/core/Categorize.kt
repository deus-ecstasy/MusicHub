package com.musichub.app.core

/** Turn a genre string (plus title hints) into Category › Subcategory. Port of categorize.py. */
object Categorize {
    val FALLBACK = "Other" to "Uncategorized"

    val GENRE_MAP: Map<String, Pair<String, String>> = linkedMapOf(
        // Pop
        "pop" to ("Pop" to "Mainstream Pop"), "k-pop" to ("Pop" to "K-Pop"), "kpop" to ("Pop" to "K-Pop"),
        "korean" to ("Pop" to "K-Pop"), "j-pop" to ("Pop" to "J-Pop"), "jpop" to ("Pop" to "J-Pop"),
        "c-pop" to ("Pop" to "C-Pop"), "mandopop" to ("Pop" to "C-Pop"), "cantopop" to ("Pop" to "C-Pop"),
        "chinese" to ("Pop" to "C-Pop"), "taiwanese" to ("Pop" to "C-Pop"), "teen pop" to ("Pop" to "Teen Pop"),
        "pop/rock" to ("Pop" to "Pop Rock"), "pop rock" to ("Pop" to "Pop Rock"),
        "synth-pop" to ("Pop" to "Synth-Pop"), "synthpop" to ("Pop" to "Synth-Pop"),
        "indie pop" to ("Pop" to "Indie Pop"), "dance pop" to ("Pop" to "Dance Pop"),
        "adult contemporary" to ("Pop" to "Adult Contemporary"),
        "singer/songwriter" to ("Pop" to "Singer-Songwriter"), "anime" to ("Pop" to "Anime"),
        "vocal" to ("Pop" to "Vocal"),
        // Hip-Hop
        "hip-hop/rap" to ("Hip-Hop" to "Rap"), "hip-hop" to ("Hip-Hop" to "Hip-Hop"),
        "hip hop" to ("Hip-Hop" to "Hip-Hop"), "rap" to ("Hip-Hop" to "Rap"), "trap" to ("Hip-Hop" to "Trap"),
        "drill" to ("Hip-Hop" to "Drill"), "k-hip-hop" to ("Hip-Hop" to "K-Hip-Hop"),
        "underground rap" to ("Hip-Hop" to "Underground"), "gangsta rap" to ("Hip-Hop" to "Gangsta Rap"),
        "west coast rap" to ("Hip-Hop" to "West Coast"), "east coast rap" to ("Hip-Hop" to "East Coast"),
        "uk hip-hop" to ("Hip-Hop" to "UK Hip-Hop"),
        // R&B
        "r&b/soul" to ("R&B" to "Soul"), "r&b" to ("R&B" to "Contemporary R&B"),
        "contemporary r&b" to ("R&B" to "Contemporary R&B"), "soul" to ("R&B" to "Soul"),
        "neo-soul" to ("R&B" to "Neo-Soul"), "funk" to ("R&B" to "Funk"), "disco" to ("R&B" to "Disco"),
        "motown" to ("R&B" to "Motown"), "k-r&b" to ("R&B" to "K-R&B"),
        // Rock / Metal
        "rock" to ("Rock" to "Classic & Modern Rock"), "alternative" to ("Rock" to "Alternative"),
        "alternative rock" to ("Rock" to "Alternative"), "indie rock" to ("Rock" to "Indie Rock"),
        "indie" to ("Rock" to "Indie Rock"), "punk" to ("Rock" to "Punk"), "pop punk" to ("Rock" to "Pop Punk"),
        "hard rock" to ("Rock" to "Hard Rock"), "classic rock" to ("Rock" to "Classic Rock"),
        "grunge" to ("Rock" to "Grunge"), "emo" to ("Rock" to "Emo"), "j-rock" to ("Rock" to "J-Rock"),
        "prog-rock/art rock" to ("Rock" to "Progressive"), "psychedelic" to ("Rock" to "Psychedelic"),
        "rock & roll" to ("Rock" to "Rock & Roll"), "metal" to ("Metal" to "Heavy Metal"),
        "heavy metal" to ("Metal" to "Heavy Metal"), "death metal" to ("Metal" to "Death Metal"),
        "black metal" to ("Metal" to "Black Metal"), "metalcore" to ("Metal" to "Metalcore"),
        "nu metal" to ("Metal" to "Nu Metal"), "thrash metal" to ("Metal" to "Thrash"),
        // Electronic
        "electronic" to ("Electronic" to "General Electronic"), "electronica" to ("Electronic" to "General Electronic"),
        "dance" to ("Electronic" to "Dance"), "edm" to ("Electronic" to "EDM"), "house" to ("Electronic" to "House"),
        "deep house" to ("Electronic" to "House"), "techno" to ("Electronic" to "Techno"),
        "trance" to ("Electronic" to "Trance"), "dubstep" to ("Electronic" to "Dubstep"),
        "drum & bass" to ("Electronic" to "Drum & Bass"), "drum and bass" to ("Electronic" to "Drum & Bass"),
        "ambient" to ("Electronic" to "Ambient"), "lo-fi" to ("Electronic" to "Lo-Fi"), "lofi" to ("Electronic" to "Lo-Fi"),
        "chillwave" to ("Electronic" to "Chill"), "phonk" to ("Electronic" to "Phonk"),
        "hardstyle" to ("Electronic" to "Hardstyle"), "future bass" to ("Electronic" to "Future Bass"),
        // Country / Folk
        "country" to ("Country" to "Modern Country"), "contemporary country" to ("Country" to "Modern Country"),
        "americana" to ("Country" to "Americana"), "bluegrass" to ("Country" to "Bluegrass"),
        "folk" to ("Folk" to "Folk"), "singer-songwriter" to ("Folk" to "Singer-Songwriter"),
        "contemporary folk" to ("Folk" to "Contemporary Folk"),
        // Latin
        "latin" to ("Latin" to "Latin Pop"), "latin pop" to ("Latin" to "Latin Pop"),
        "reggaeton" to ("Latin" to "Reggaeton"), "urbano latino" to ("Latin" to "Urbano"),
        "música mexicana" to ("Latin" to "Regional Mexican"), "regional mexicano" to ("Latin" to "Regional Mexican"),
        "salsa" to ("Latin" to "Salsa"), "bachata" to ("Latin" to "Bachata"), "latin urban" to ("Latin" to "Urbano"),
        "brazilian" to ("Latin" to "Brazilian"), "mpb" to ("Latin" to "Brazilian"),
        "sertanejo" to ("Latin" to "Brazilian"), "funk brasileiro" to ("Latin" to "Brazilian"),
        // Jazz / Blues / Classical
        "jazz" to ("Jazz" to "Jazz"), "smooth jazz" to ("Jazz" to "Smooth Jazz"), "vocal jazz" to ("Jazz" to "Vocal Jazz"),
        "bebop" to ("Jazz" to "Bebop"), "blues" to ("Blues" to "Blues"), "classical" to ("Classical" to "Classical"),
        "opera" to ("Classical" to "Opera"), "orchestral" to ("Classical" to "Orchestral"),
        "piano" to ("Classical" to "Piano"), "soundtrack" to ("Soundtrack" to "Film & TV"),
        "original score" to ("Soundtrack" to "Score"), "video game" to ("Soundtrack" to "Video Game"),
        "musicals" to ("Soundtrack" to "Musicals"),
        // World / Reggae / Other
        "reggae" to ("Reggae" to "Reggae"), "dancehall" to ("Reggae" to "Dancehall"),
        "afrobeats" to ("World" to "Afrobeats"), "afro-beat" to ("World" to "Afrobeats"),
        "afropop" to ("World" to "Afrobeats"), "amapiano" to ("World" to "Amapiano"),
        "african" to ("World" to "African"), "bollywood" to ("World" to "Bollywood"),
        "indian pop" to ("World" to "Indian Pop"), "worldwide" to ("World" to "World"), "world" to ("World" to "World"),
        "christian" to ("Christian & Gospel" to "Christian"), "christian & gospel" to ("Christian & Gospel" to "Gospel"),
        "gospel" to ("Christian & Gospel" to "Gospel"), "children's music" to ("Kids" to "Children's Music"),
        "holiday" to ("Holiday" to "Holiday"), "christmas" to ("Holiday" to "Christmas"),
        "comedy" to ("Other" to "Comedy"), "spoken word" to ("Other" to "Spoken Word"),
        "easy listening" to ("Other" to "Easy Listening"), "new age" to ("Other" to "New Age"),
        "instrumental" to ("Other" to "Instrumental"),
    )

    /** Checked in order (more specific first) against title/artist/tags. */
    val KEYWORD_HINTS: List<Pair<Regex, Pair<String, String>>> = listOf(
        """\bk-?pop\b|\bbts\b|blackpink|\btwice\b|stray kids|newjeans|aespa|le sserafim|\bseventeen\b|\bive\b|\bitzy\b|\btxt\b|enhypen""" to ("Pop" to "K-Pop"),
        """\bj-?pop\b|\banime\b|yoasobi|kenshi yonezu|\bado\b""" to ("Pop" to "J-Pop"),
        """\bphonk\b""" to ("Electronic" to "Phonk"),
        """\blo-?fi\b""" to ("Electronic" to "Lo-Fi"),
        """\bnightcore\b""" to ("Electronic" to "Nightcore"),
        """\bdrill\b""" to ("Hip-Hop" to "Drill"),
        """\btrap\b""" to ("Hip-Hop" to "Trap"),
        """\brap\b|hip ?hop|freestyle|cypher""" to ("Hip-Hop" to "Rap"),
        """\breggaeton\b|\bperreo\b""" to ("Latin" to "Reggaeton"),
        """\bremix\b|\bedm\b|\bhouse\b|\btechno\b""" to ("Electronic" to "Dance"),
        """\bmetal\b""" to ("Metal" to "Heavy Metal"),
        """\bost\b|soundtrack|from the (film|movie|series)""" to ("Soundtrack" to "Film & TV"),
        """\bclassical\b|symphony|concerto|sonata|nocturne""" to ("Classical" to "Classical"),
        """\bjazz\b""" to ("Jazz" to "Jazz"),
        """\bcountry\b""" to ("Country" to "Modern Country"),
        """\bchristmas\b|xmas""" to ("Holiday" to "Christmas"),
    ).map { (p, r) -> Regex(p) to r }

    private val byLength = GENRE_MAP.keys.sortedByDescending { it.length }

    private fun norm(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")

    fun categorize(genre: String?, title: String = "", artist: String = "",
                   tags: List<String> = emptyList()): Pair<String, String> {
        val g = norm(genre ?: "")
        val hint = listOf(title, artist, tags.joinToString(" ")).joinToString(" ").lowercase()

        GENRE_MAP[g]?.let { (cat, sub) ->
            // generic "Pop" on a Korean/Japanese act -> K-Pop / J-Pop
            if (cat == "Pop" && sub == "Mainstream Pop") {
                for ((re, result) in KEYWORD_HINTS.take(2)) if (re.containsMatchIn(hint)) return result
            }
            return cat to sub
        }
        if (g.isNotEmpty()) {
            // partial match, e.g. "Alternative Rap" contains "rap"
            for (key in byLength) {
                if (key.length > 2 && Regex("(?<![a-z])" + Regex.escape(key) + "(?![a-z])").containsMatchIn(g))
                    return GENRE_MAP.getValue(key)
            }
        }
        for ((re, result) in KEYWORD_HINTS) if (re.containsMatchIn(hint)) return result
        if (g.isNotEmpty()) {
            // unknown genre: keep it as its own category so nothing is lost
            val nice = genre!!.trim().split(" ").joinToString(" ") { w ->
                w.lowercase().replaceFirstChar { it.titlecase() }
            }
            return nice to nice
        }
        return FALLBACK
    }

    fun allCategories(): MutableMap<String, MutableSet<String>> {
        val out = sortedMapOf<String, MutableSet<String>>()
        (GENRE_MAP.values + KEYWORD_HINTS.map { it.second } + FALLBACK).forEach { (c, s) ->
            out.getOrPut(c) { sortedSetOf() }.add(s)
        }
        return out
    }
}
