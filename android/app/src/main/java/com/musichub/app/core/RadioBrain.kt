package com.musichub.app.core

import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** A song the radio could play next (from Deezer's artist radio / related artists). */
data class Candidate(
    val title: String,
    val artist: String,
    val album: String,
    val duration: Double,
    val cover: String,
    val explicit: Boolean,
    val rank: Int,            // Deezer popularity
    val source: String,       // "radio" | "top" | "related"
    val order: Int,           // position in the source list (earlier = more relevant)
) {
    val key get() = Recommend.artistKey(artist) to Recommend.titleKey(title)
}

/**
 * What you want to hear *right now*, learned during this listening session:
 * songs you pick or finish pull their artist up, quick skips push it down.
 */
class Taste {
    private val artist = HashMap<String, Double>()

    private fun bump(name: String, by: Double) {
        val k = Recommend.artistKey(name)
        if (k.isNotEmpty()) artist[k] = ((artist[k] ?: 0.0) + by).coerceIn(-4.0, 6.0)
    }

    fun chose(name: String) = bump(name, 3.0)       // you tapped it
    fun finished(name: String) = bump(name, 1.0)    // listened to the end
    fun listened(name: String) = bump(name, 0.3)    // moved on after 30 s+
    fun skipped(name: String) = bump(name, -1.5)    // skipped within 30 s
    fun weight(name: String) = artist[Recommend.artistKey(name)] ?: 0.0
    fun snapshot(): Map<String, Double> = HashMap(artist)
}

/** Builds the candidate pool and picks the next song. Network calls go to Deezer's public API. */
class RadioBrain(private val search: Search, private val random: Random = Random.Default) {
    companion object {
        private const val API = "https://api.deezer.com"
        const val MIN_SECONDS = 70.0           // skip intros / skits
        const val MAX_SECONDS = 9 * 60.0
    }

    private fun json(path: String, params: Map<String, String> = emptyMap()) = JSONObject(Search.httpGet("$API$path", params))

    /** Deezer id of the artist best matching [name], or null. */
    fun artistId(name: String): Long? {
        val main = Recommend.mainArtist(name)
        val arr = json("/search/artist", mapOf("q" to main, "limit" to "5")).optJSONArray("data") ?: return null
        val key = Text.clean(main)
        for (i in 0 until arr.length()) {
            val a = arr.getJSONObject(i)
            val n = Text.clean(a.optString("name"))
            if (n == key || Text.sim(n, key) > 0.85) return a.optLong("id")
        }
        return null
    }

    private fun tracks(arr: JSONArray?, source: String): List<Candidate> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.mapIndexed { i, o ->
            Candidate(
                title = o.optString("title"),
                artist = o.optJSONObject("artist")?.optString("name").orEmpty(),
                album = o.optJSONObject("album")?.optString("title").orEmpty(),
                duration = o.optDouble("duration", 0.0),
                cover = o.optJSONObject("album")?.let { a -> a.optString("cover_xl").ifEmpty { a.optString("cover_big") } }.orEmpty(),
                explicit = o.optBoolean("explicit_lyrics", false),
                rank = o.optInt("rank", 0),
                source = source,
                order = i,
            )
        }
    }

    /** An artist's most popular songs. */
    fun topOf(artistId: Long, n: Int): List<Candidate> =
        tracks(json("/artist/$artistId/top", mapOf("limit" to "$n")).optJSONArray("data"), "top")

    /** Songs in the mood of [anchorArtist]: Deezer's artist radio, the artist's top songs,
     *  and top songs of a few related artists. */
    fun pool(anchorArtist: String): List<Candidate> {
        val id = artistId(anchorArtist) ?: return emptyList()
        val out = mutableListOf<Candidate>()
        out += runCatching { tracks(json("/artist/$id/radio", mapOf("limit" to "40")).optJSONArray("data"), "radio") }.getOrDefault(emptyList())
        out += runCatching { tracks(json("/artist/$id/top", mapOf("limit" to "10")).optJSONArray("data"), "top") }.getOrDefault(emptyList())
        val related = runCatching { json("/artist/$id/related", mapOf("limit" to "4")).optJSONArray("data") }.getOrNull()
        if (related != null) for (i in 0 until related.length()) {
            val rid = related.getJSONObject(i).optLong("id")
            out += runCatching { tracks(json("/artist/$rid/top", mapOf("limit" to "5")).optJSONArray("data"), "related") }.getOrDefault(emptyList())
        }
        val seen = HashSet<Pair<String, String>>()
        return out.filter { it.title.isNotEmpty() && seen.add(it.key) }
    }

    /**
     * The best next song. [recentArtists]: most recent first (played + queued).
     * [exclude]: songs already played/queued/failed this session. [owned]: in your library.
     */
    fun pick(pool: List<Candidate>, taste: Taste, recentArtists: List<String>, exclude: Set<Pair<String, String>>,
             libraryTopArtists: Set<String>, owned: (Candidate) -> Boolean): Candidate? =
        rank(pool, taste, recentArtists, exclude, libraryTopArtists, owned).firstOrNull()?.first

    fun rank(pool: List<Candidate>, taste: Taste, recentArtists: List<String>, exclude: Set<Pair<String, String>>,
             libraryTopArtists: Set<String>, owned: (Candidate) -> Boolean): List<Pair<Candidate, Double>> {
        if (pool.isEmpty()) return emptyList()
        val maxRank = pool.maxOf { it.rank }.coerceAtLeast(1)
        val recent = recentArtists.map { Recommend.artistKey(it) }
        val sizes = pool.groupingBy { it.source }.eachCount()
        var eligible = pool
            .filter { it.key !in exclude }
            .filter { it.duration == 0.0 || it.duration in MIN_SECONDS..MAX_SECONDS }
            .filter { Search.junkPenalty("${it.title} ${it.album}", "") == 0.0 }
            .filter { taste.weight(it.artist) > -2.5 }                       // skipped twice: leave them out
        // variety rule: never the same artist twice in a row (unless nothing else is left)
        if (recent.isNotEmpty()) eligible.filter { Recommend.artistKey(it.artist) != recent[0] }
            .takeIf { it.isNotEmpty() }?.let { eligible = it }
        return eligible
            .map { c ->
                val a = Recommend.artistKey(c.artist)
                var s = 1.0
                s -= 0.4 * c.order / (sizes[c.source] ?: 1).coerceAtLeast(1)  // the source's own relevance order
                s += 0.25 * c.rank / maxRank                                   // popularity
                s += 0.35 * taste.weight(c.artist)                             // what you want right now
                s += when (c.source) { "radio" -> 0.15; "top" -> 0.1; else -> 0.0 }
                if (a in libraryTopArtists) s += 0.25                          // your overall taste
                if (owned(c)) s += 0.2                                         // already in your library: plays instantly
                s -= 0.6 * recent.take(4).count { it == a }                    // spread an artist out
                s += random.nextDouble() * 0.2                                 // a little freshness
                c to s
            }
            .sortedByDescending { it.second }
    }

    /** Full song details for downloading/filing: the Apple catalogue entry when it matches
     *  (genre, explicit flag, album art), else the Deezer data. */
    fun toTrack(c: Candidate, fallbackGenre: String): Track {
        val items = runCatching { search.itunesSearch("${Recommend.mainArtist(c.artist)} ${Recommend.titleKey(c.title)}", 8) }
            .getOrDefault(emptyList())
        for (item in items) {
            val t = search.fromItunes(item)
            if (Recommend.titleKey(t.title) == Recommend.titleKey(c.title) &&
                (Recommend.artistKey(c.artist) in Text.clean(t.artist) || Recommend.artistKey(t.artist) == Recommend.artistKey(c.artist))) {
                t.thumbUrl = Search.thumb(t.artworkUrl)
                return t
            }
        }
        return Track(title = c.title, artist = c.artist, album = c.album, genre = fallbackGenre, duration = c.duration,
            artworkUrl = c.cover, thumbUrl = c.cover, explicit = if (c.explicit) "explicit" else "notExplicit",
            source = "Deezer")
    }
}
