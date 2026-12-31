package com.musichub.app.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

/** What the recommender needs to know about a library song. */
data class Song(val artist: String, val title: String, val category: String = "", val subcategory: String = "",
                val added: Long = 0, val ref: Any? = null)   // ref = the app's own library item

data class ArtistPick(val name: String, val count: Int, val sample: Song)

sealed class HomeSection(val title: String, val subtitle: String = "") {
    class Recent(val songs: List<Song>) : HomeSection("Recently added")
    class Artists(val artists: List<ArtistPick>) : HomeSection("Your top artists")
    class Tracks(title: String, subtitle: String, val tracks: List<Track>) : HomeSection(title, subtitle)
}

/** Home page picks based on what you've downloaded. Port of recommend.py. */
class Recommend(private val search: Search) {
    companion object {
        private const val CHART = "https://itunes.apple.com/us/rss/topsongs/limit=50%s/json"
        // (" x " isn't a separator when it ends a name: "Lil Nas X & Jack Harlow")
        private val SPLIT = Regex("""\s*(?:&|,| feat\.? | ft\.? | x (?!\s*(?:[&,+]|and |with |feat|ft))| and | with )\s*""", RegexOption.IGNORE_CASE)
        /** One act with a "separator" in its name: cutting these gives you someone else ("Tyler", "Earth"). */
        private val WHOLE = Regex("""^(?:tyler,? the creator|earth,? wind (?:&|and) fire|simon (?:&|and) garfunkel|mumford (?:&|and) sons|""" +
            """kool (?:&|and) the gang|years (?:&|and) years|florence (?:\+|&|and) the machine|(?:daryl )?hall (?:&|and) (?:john )?oates|""" +
            """crosby,? stills(?:,? nash)?(?:,? (?:&|and) (?:nash|young))?|blood,? sweat (?:&|and) tears|emerson,? lake (?:&|and) palmer|""" +
            """peter,? paul (?:&|and) mary|brooks (?:&|and) dunn|iron (?:&|and) wine|above (?:&|and) beyond|chase (?:&|and) status|""" +
            """sam (?:&|and) dave|derek (?:&|and) the dominos|echo (?:&|and) the bunnymen|hootie (?:&|and) the blowfish|""" +
            """the mamas (?:&|and) the papas|kc (?:&|and) the sunshine band|marina (?:&|and) the diamonds|of monsters and men|""" +
            """coheed and cambria|she (?:&|and) him|aly (?:&|and) aj|chloe x halle|for king (?:&|and|\+) country|""" +
            """angus (?:&|and) julia stone|nico (?:&|and) vinz|dan (?:&|and|\+) shay|macklemore (?:&|and) ryan lewis)(?=$|[\s,&+])""",
            RegexOption.IGNORE_CASE)
        private val FT_TAIL = Regex("""(?i)\s+(?:ft|feat)\.?\s.*$""")
        private val EDITION = Regex("""\b(clean|explicit|radio edit|edited)\b""")
        private val PAREN = Regex("""\s*[(\[].*?[)\]]""")

        val SUB_GENRES = mapOf(
            ("Pop" to "K-Pop") to (51 to "K-Pop"), ("Pop" to "J-Pop") to (27 to "J-Pop"), ("Pop" to "Anime") to (29 to "Anime"),
            ("Rock" to "Alternative") to (20 to "Alternative"), ("Rock" to "Indie Rock") to (20 to "Alternative"),
            ("Rock" to "Emo") to (20 to "Alternative"), ("Rock" to "Punk") to (20 to "Alternative"),
            ("Rock" to "Pop Punk") to (20 to "Alternative"), ("Rock" to "Grunge") to (20 to "Alternative"),
            ("Electronic" to "Dance") to (17 to "Dance"), ("Electronic" to "House") to (17 to "Dance"),
            ("Electronic" to "EDM") to (17 to "Dance"), ("Pop" to "Singer-Songwriter") to (10 to "Singer/Songwriter"),
        )
        val CAT_GENRES = mapOf(
            "Pop" to (14 to "Pop"), "Hip-Hop" to (18 to "Hip-Hop"), "R&B" to (15 to "R&B"), "Rock" to (21 to "Rock"),
            "Metal" to (1153 to "Metal"), "Electronic" to (7 to "Electronic"), "Country" to (6 to "Country"),
            "Folk" to (10 to "Singer/Songwriter"), "Latin" to (12 to "Latin"), "Jazz" to (11 to "Jazz"),
            "Blues" to (2 to "Blues"), "Classical" to (5 to "Classical"), "Soundtrack" to (16 to "Soundtrack"),
            "Reggae" to (24 to "Reggae"), "World" to (19 to "World"), "Christian & Gospel" to (22 to "Christian"),
            "Kids" to (4 to "Kids"), "Holiday" to (8 to "Holiday"),
        )

        fun mainArtist(a: String) = a.trim().let { WHOLE.find(it)?.value ?: it.split(SPLIT)[0].trim() }
        fun artistKey(a: String) = Text.clean(mainArtist(a))
        fun titleKey(t: String): String {
            val s = PAREN.replace(FT_TAIL.replace(Text.stripFeat(t), ""), "")
            return EDITION.replace(Text.clean(s), "").trim()
        }
        fun genreFor(cat: String, sub: String) = SUB_GENRES[cat to sub] ?: CAT_GENRES[cat]

        fun topArtists(songs: List<Song>, n: Int = 8, now: Long = System.currentTimeMillis()): List<ArtistPick> {
            val score = LinkedHashMap<String, Double>(); val count = HashMap<String, Int>()
            val names = HashMap<String, String>(); val sample = HashMap<String, Song>()
            for (s in songs) {
                val k = artistKey(s.artist); if (k.isEmpty()) continue
                count[k] = (count[k] ?: 0) + 1
                score[k] = (score[k] ?: 0.0) + 1 + (if (s.added > 0 && now - s.added < 30L * 86_400_000) 0.5 else 0.0)
                names.putIfAbsent(k, mainArtist(s.artist))
                if (sample[k].let { it == null || s.added > it.added }) sample[k] = s
            }
            // stable sort by score, like Counter.most_common
            return score.entries.sortedByDescending { it.value }.take(n).map { ArtistPick(names.getValue(it.key), count.getValue(it.key), sample.getValue(it.key)) }
        }

        fun topGenres(songs: List<Song>, n: Int = 2): List<Pair<Int, String>> {
            val c = LinkedHashMap<Int, Int>(); val labels = HashMap<Int, String>()
            songs.forEach { s -> genreFor(s.category, s.subcategory)?.let { (id, label) -> c[id] = (c[id] ?: 0) + 1; labels[id] = label } }
            return c.entries.sortedByDescending { it.value }.take(n).map { it.key to labels.getValue(it.key) }
        }
    }

    class Owned(songs: List<Song>) {
        private val ids = songs.map { SongMatch.id(it.artist, it.title) }
        fun has(t: Track): Boolean = SongMatch.id(t.artist, t.title).let { id -> ids.any { SongMatch.same(it, id) } }
    }

    private fun json(url: String, params: Map<String, String> = emptyMap()) = JSONObject(Search.httpGet(url, params))

    fun moreFrom(artist: String, owned: Owned, limit: Int = 10): List<Track> {
        val arr = json("https://itunes.apple.com/search", mapOf("term" to artist, "entity" to "song", "media" to "music",
            "attribute" to "artistTerm", "limit" to "50")).optJSONArray("results") ?: return emptyList()
        val out = mutableListOf<Track>(); val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            if (item.optString("kind") != "song") continue
            val t = search.fromItunes(item)
            if (!SongMatch.isBy(artist, t.artist)) continue
            if (Search.junkPenalty("${t.title} ${t.album}", "") > 0) continue
            val tk = titleKey(t.title)
            if (tk.isEmpty() || tk in seen || owned.has(t)) continue
            seen += tk
            t.thumbUrl = Search.thumb(t.artworkUrl)
            out += t
            if (out.size >= limit) break
        }
        return out
    }

    fun chart(genreId: Int?, owned: Owned, limit: Int = 12): List<Track> {
        val feed = json(CHART.format(if (genreId != null) "/genre=$genreId" else "")).optJSONObject("feed") ?: return emptyList()
        val entries = feed.optJSONArray("entry")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            ?: feed.optJSONObject("entry")?.let { listOf(it) } ?: emptyList()
        val ids = entries.mapNotNull { it.optJSONObject("id")?.optJSONObject("attributes")?.optString("im:id")?.ifEmpty { null } }
        if (ids.isEmpty()) return emptyList()
        // the chart has few details; look the songs up for genre, explicitness, preview and art
        val looked = json("https://itunes.apple.com/lookup", mapOf("id" to ids.joinToString(","))).optJSONArray("results")
        val byId = HashMap<String, JSONObject>()
        if (looked != null) for (i in 0 until looked.length()) looked.getJSONObject(i).let {
            if (it.optString("kind") == "song") byId[it.optLong("trackId").toString()] = it
        }
        val out = mutableListOf<Track>(); val seen = HashSet<String>()
        for (id in ids) {
            val t = search.fromItunes(byId[id] ?: continue)
            val tk = titleKey(t.title)
            if (tk in seen || owned.has(t)) continue
            seen += tk
            t.thumbUrl = Search.thumb(t.artworkUrl)
            out += t
            if (out.size >= limit) break
        }
        return out
    }

    /** The library-only sections (instant, no network). */
    fun localSections(songs: List<Song>): List<HomeSection> = buildList {
        if (songs.isNotEmpty()) {
            add(HomeSection.Recent(songs.sortedByDescending { it.added }.take(12)))
            topArtists(songs).takeIf { it.isNotEmpty() }?.let { add(HomeSection.Artists(it)) }
        }
    }

    /** Picks from the catalogue, fetched in parallel; sections that fail are left out. */
    suspend fun onlineSections(songs: List<Song>): List<HomeSection> = coroutineScope {
        val owned = Owned(songs)
        if (songs.isEmpty()) {
            val t = runCatching { chart(null, owned) }.getOrDefault(emptyList())
            return@coroutineScope if (t.isEmpty()) emptyList()
                else listOf(HomeSection.Tracks("Popular right now", "Download a few songs and this page fills up with picks for you", t))
        }
        val jobs = topArtists(songs, 3).map { a ->
            async { HomeSection.Tracks("More from ${a.name}", "Popular songs you don't have yet",
                runCatching { moreFrom(a.name, owned) }.getOrDefault(emptyList())) }
        } + topGenres(songs).map { (id, label) ->
            async { HomeSection.Tracks("Top $label right now", "Because you listen to a lot of $label",
                runCatching { chart(id, owned) }.getOrDefault(emptyList())) }
        }
        jobs.awaitAll().filter { it.tracks.isNotEmpty() }
    }
}
