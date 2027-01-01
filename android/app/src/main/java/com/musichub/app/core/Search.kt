package com.musichub.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/** What Search needs from yt-dlp (the Android app uses youtubedl-android; tests can stub it). */
interface VideoBackend {
    /** `yt-dlp -J --flat-playlist "ytsearchN:query"` */
    fun search(query: String, n: Int): JSONObject
    /** `yt-dlp -J --no-playlist url` */
    fun info(url: String): JSONObject
}

class SearchOutcome(
    val query: String,
    val results: List<Track>,
    val exact: Boolean,                // true -> show the single best match; false -> wide list
    val wide: List<Track>? = null,
)

/** Port of search.py: find the song the user means, by name (iTunes + YouTube) or by link. */
class Search(private val backend: VideoBackend?) {

    companion object {
        const val UA = "MusicHub/1.0"
        private const val ITUNES_SEARCH = "https://itunes.apple.com/search"
        private const val ITUNES_LOOKUP = "https://itunes.apple.com/lookup"

        /** Words that usually mean "not the original recording". */
        val JUNK_WORDS = listOf("karaoke", "instrumental", "cover", "tribute", "remix", "sped up",
            "slowed", "reverb", "8d", "nightcore", "live", "reaction", "lyrics video", "piano version",
            "acoustic", "made famous", "kidz bop", "in the style of", "originally performed", "lullaby",
            "8 bit", "workout")

        /** Words that mean "censored version" – the uncensored original is preferred. */
        val CLEAN_PATTERNS = listOf("""\bclean\b""", """\bcensored\b""", """\bradio edit\b""",
            """\bradio version\b""", """\bedited\b""", """\bfamily friendly\b""", """\bno swearing\b""",
            """\bkidz?\b version""").map { Regex(it, RegexOption.IGNORE_CASE) }
        val EXPLICIT_PATTERNS = listOf("""\bexplicit\b""", """\buncensored\b""", """\bdirty\b""")
            .map { Regex(it, RegexOption.IGNORE_CASE) }

        private val ARTIST_SPLIT = Regex("""\s*(?:&|,| feat\.? | x | and )\s*""")
        private val ARTIST_SPLIT_WIDE = Regex("""\s*(?:&|,| feat\.? | ft\.? | x | and | with )\s*""")
        private val CREDITED = Regex("""(?:originally performed by|in the style of|made famous by|tribute to)\s+([^)\]]+)""",
            RegexOption.IGNORE_CASE)
        private val EDITION_WORDS = Regex("""\b(clean|explicit|radio edit|edited)\b""")
        private val OFFICIAL_SUFFIX = Regex("""(?i)\s*[(\[](official|lyrics?|audio|video|music video|mv|visualizer|hd|4k)[^)\]]*[)\]]""")

        private val SPOTIFY_ARTISTS = Regex("\"artists\":\\s*(\\[[^\\]]*\\])")
        private val SPOTIFY_DURATION = Regex("\"duration\":\\s*(\\d+)")
        private val LYRIC = Regex("""\blyrics?\b""", RegexOption.IGNORE_CASE)
        private val OFFLINE_SIGNS = Regex("""getaddrinfo|Errno|name resolution|resolve host|timed out|Network is unreachable|Connection (refused|reset|aborted)""",
            RegexOption.IGNORE_CASE)
        const val OFFLINE = "Couldn't connect. Check your internet connection and try again."

        /** yt-dlp's way of saying there's no connection. */
        fun isOffline(e: Throwable) = OFFLINE_SIGNS.containsMatchIn(e.message.orEmpty())

        fun matches(patterns: List<Regex>, text: String) = patterns.any { it.containsMatchIn(text) }

        fun isUrl(text: String) = Regex("""^(https?://|www\.)\S+$""", RegexOption.IGNORE_CASE).matches(text.trim())

        /** Penalty for words like "clean"/"radio edit" not already in the real title/artist. */
        fun censoredPenalty(candidate: String, reference: String): Double {
            val c = candidate.lowercase(); val ref = reference.lowercase()
            return if (CLEAN_PATTERNS.any { it.containsMatchIn(c) && !it.containsMatchIn(ref) }) 0.6 else 0.0
        }

        fun junkPenalty(candidate: String, query: String): Double {
            val c = candidate.lowercase(); val q = query.lowercase()
            return JUNK_WORDS.count { it in c && it !in q } * 0.25
        }

        fun hiResArt(url: String) = url.replace(Regex("""/\d+x\d+bb\."""), "/600x600bb.")
        fun thumb(url: String) = url.replace(Regex("""/\d+x\d+bb\."""), "/120x120bb.")

        fun mainArtist(artist: String) = artist.lowercase().split(ARTIST_SPLIT)[0]

        // ------------------------------------------------------------------ http
        /** Deezer takes about 50 questions in 5 seconds. Past that it answers "Quota limit exceeded" with a normal
         *  status, which looks like "nothing found": ask again a little later instead. */
        fun httpGet(url: String, params: Map<String, String> = emptyMap()): String {
            repeat(3) {
                val body = httpGetOnce(url, params)
                if (!isBusy(body)) return body
                Thread.sleep(1500)
            }
            return httpGetOnce(url, params).also { if (isBusy(it)) throw java.io.IOException("The song catalogue is busy. Try again in a moment.") }
        }

        internal fun isBusy(body: String) = body.length < 300 && "\"Quota limit exceeded\"" in body

        private fun httpGetOnce(url: String, params: Map<String, String>): String {
            val q = params.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
            val conn = URL(if (q.isEmpty()) url else "$url?$q").openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000; conn.readTimeout = 10_000
            conn.setRequestProperty("User-Agent", UA)
            try {
                if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode} from ${conn.url.host}")
                return conn.inputStream.bufferedReader().use { it.readText() }
            } finally { conn.disconnect() }
        }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    }

    // ---------------------------------------------------------------------- iTunes
    fun fromItunes(item: JSONObject) = Track(
        title = item.optString("trackName"),
        artist = item.optString("artistName"),
        album = item.optString("collectionName"),
        genre = item.optString("primaryGenreName"),
        year = item.optString("releaseDate").take(4),
        duration = item.optDouble("trackTimeMillis", 0.0).let { if (it.isNaN()) 0.0 else it / 1000 },
        artworkUrl = hiResArt(item.optString("artworkUrl100")),
        previewUrl = item.optString("previewUrl"),
        trackNumber = item.optInt("trackNumber", 0),
        explicit = item.optString("trackExplicitness"),
        source = "Apple Music catalogue",
    )

    private fun itunes(params: Map<String, String>): List<JSONObject> {
        val arr = JSONObject(httpGet(ITUNES_SEARCH, params)).optJSONArray("results") ?: JSONArray()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.optString("kind") == "song" }
    }

    fun itunesSearch(term: String, limit: Int = 15) =
        itunes(mapOf("term" to term, "entity" to "song", "media" to "music", "limit" to "$limit"))

    private fun itunesArtistSongs(term: String, limit: Int = 30) =
        itunes(mapOf("term" to term, "entity" to "song", "media" to "music", "attribute" to "artistTerm", "limit" to "$limit"))

    private fun splitArtistTitle(raw: String, fallbackArtist: String): Pair<String, String> {
        val r = OFFICIAL_SUFFIX.replace(raw, "").trim()
        for (sep in listOf(" - ", " – ", " — ", " | ")) {
            val i = r.indexOf(sep)
            if (i >= 0) return r.substring(0, i).trim() to r.substring(i + sep.length).trim()
        }
        return fallbackArtist to r
    }

    // ---------------------------------------------------------------------- name search
    /** Candidates, best match first. */
    fun searchByName(query: String): List<Track> {
        val items = try { itunesSearch(query) } catch (e: Exception) { emptyList() }
        val wantsClean = matches(CLEAN_PATTERNS, query)

        // Popularity hint: the original artist appears several times and is named by covers
        val allArtists = items.joinToString(" | ") { it.optString("artistName").lowercase() }
        val credited = items.flatMap { i ->
            CREDITED.findAll("${i.optString("trackName")} ${i.optString("collectionName")}").map { it.groupValues[1].lowercase() }
        }.joinToString(" | ")

        fun popularity(artist: String): Double {
            val main = mainArtist(artist)
            if (main.length < 2) return 0.0
            val extra = Text.count(allArtists, main) - 1
            return minOf(0.15 * extra, 0.3) + (if (main in credited) 0.3 else 0.0)
        }

        val n = maxOf(items.size, 1)
        val qWords = Text.words(query)
        val scored = items.mapIndexed { rank, item ->
            val t = fromItunes(item)
            val baseTitle = Text.stripFeat(t.title)
            val sim = maxOf(Text.sim(query, "${t.artist} $baseTitle"), Text.sim(query, "$baseTitle ${t.artist}"),
                            Text.sim(query, baseTitle))
            val cWords = Text.words("${t.artist} ${t.title}")
            val coverage = if (qWords.isNotEmpty()) (qWords intersect cWords).size.toDouble() / qWords.size else 0.0
            val textScore = 0.5 * sim + 0.5 * coverage
            val rankScore = 1 - rank.toDouble() / n
            val score = 0.55 * textScore + 0.45 * rankScore + popularity(t.artist) -
                junkPenalty("${t.title} ${t.album} ${t.artist}", query)
            t.wantClean = wantsClean
            score to t
        }.sortedByDescending { it.first }   // stable, like Python's sort

        // Drop duplicates (same song on several albums, clean + explicit editions)
        val seen = HashSet<Pair<String, String>>()
        var results = scored.map { it.second }.filter { t ->
            seen.add(EDITION_WORDS.replace(Text.clean(t.title), "").trim() to Text.clean(t.artist))
        }
        if (results.isEmpty() && backend != null) {
            results = youtubeSearch(query, 8)
            if (!wantsClean) results = results.sortedBy { censoredPenalty(it.title, query) }
        }
        return results
    }

    fun youtubeSearch(query: String, n: Int = 5): List<Track> {
        val be = backend ?: return emptyList()
        val info = be.search(query, n)
        val entries = info.optJSONArray("entries") ?: JSONArray()
        return (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }.map { e ->
            val channel = e.optString("channel").ifEmpty { e.optString("uploader") }
            val uploader = channel.replace(" - Topic", "")
            val (artist, title) = splitArtistTitle(e.optString("title"), uploader)
            val url = e.optString("url").ifEmpty { "https://www.youtube.com/watch?v=${e.optString("id")}" }
            val thumbs = e.optJSONArray("thumbnails")
            val art = if (thumbs != null && thumbs.length() > 0) thumbs.getJSONObject(thumbs.length() - 1).optString("url") else ""
            Track(title = title, artist = artist, duration = e.optDouble("duration", 0.0).let { if (it.isNaN()) 0.0 else it },
                  artworkUrl = art, thumbUrl = art, sourceUrl = url, source = "YouTube", channel = channel,
                  tags = listOf(e.optString("title")))
        }
    }

    // ---------------------------------------------------------------------- link search
    /** Artists and length (seconds) of a Spotify track. The link preview only has the title, and many songs share one. */
    private fun spotifyDetails(url: String): Pair<String, Double>? {
        val id = Regex("""/track/([A-Za-z0-9]+)""").find(url)?.groupValues?.get(1) ?: return null
        return try {
            val page = httpGet("https://open.spotify.com/embed/track/$id")
            val names = JSONArray(SPOTIFY_ARTISTS.find(page)!!.groupValues[1])
            val artist = (0 until names.length()).joinToString(", ") { names.getJSONObject(it).optString("name") }
            val ms = SPOTIFY_DURATION.find(page)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            if (artist.isBlank()) null else artist to ms / 1000
        } catch (_: Exception) { null }
    }

    fun searchByLink(raw: String): List<Track> {
        var url = raw.trim()
        if (!url.lowercase().startsWith("http")) url = "https://$url"
        val host = URL(url).host.lowercase()

        // Spotify: not downloadable directly – read which song it is and match it
        if ("spotify.com" in host) {
            val info = JSONObject(httpGet("https://open.spotify.com/oembed", mapOf("url" to url)))
            val title = info.optString("title")
            if (title.isEmpty()) throw IllegalArgumentException("Couldn't read that Spotify link.")
            val (artist, duration) = spotifyDetails(url) ?: return searchByName(title)      // (an album or playlist link)
            val found = lookup(artist, title, duration)
            return listOf(found.track ?: info.optString("thumbnail_url").let { art ->
                Track(title = title, artist = artist, genre = found.genre, duration = duration, artworkUrl = art, thumbUrl = art, source = "Spotify")
            })
        }
        // Apple Music / iTunes: look the track id up directly
        if ("music.apple.com" in host || "itunes.apple.com" in host) {
            val qs = URL(url).query.orEmpty().split("&").mapNotNull {
                val kv = it.split("=", limit = 2); if (kv.size == 2) kv[0] to URLDecoder.decode(kv[1], "UTF-8") else null
            }.toMap()
            val id = qs["i"] ?: Regex("""/song/[^/]+/(\d+)""").find(url)?.groupValues?.get(1)
            if (id != null) {
                val arr = JSONObject(httpGet(ITUNES_LOOKUP, mapOf("id" to id))).optJSONArray("results") ?: JSONArray()
                val songs = (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.optString("kind") == "song" }
                if (songs.isNotEmpty()) return listOf(fromItunes(songs[0]))
            }
        }
        // Everything else (YouTube, SoundCloud, Bandcamp, ...): ask yt-dlp
        val be = backend ?: throw IllegalStateException("The download engine isn't ready yet.")
        var info = be.info(url)
        if (info.optString("_type") == "playlist") {
            val entries = info.optJSONArray("entries") ?: JSONArray()
            info = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }.firstOrNull()
                ?: throw IllegalArgumentException("That playlist is empty.")
        }
        val uploader = listOf("artist", "creator", "channel", "uploader").map { info.optString(it) }
            .firstOrNull { it.isNotEmpty() }.orEmpty().replace(" - Topic", "")
        val (artist, title) = if (info.optString("track").isNotEmpty()) uploader to info.optString("track")
                              else splitArtistTitle(info.optString("title"), uploader)
        val tags = listOf("tags", "categories").flatMap { k ->
            val a = info.optJSONArray(k); if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
        }
        val year = info.optString("release_year").takeIf { it.isNotEmpty() && it != "null" }
            ?: info.optString("upload_date").take(4)
        var track = Track(title = title, artist = artist, album = info.optString("album"),
            genre = info.optString("genre"), duration = info.optDouble("duration", 0.0).let { if (it.isNaN()) 0.0 else it },
            year = year, artworkUrl = info.optString("thumbnail"),
            sourceUrl = info.optString("webpage_url").ifEmpty { url },
            source = info.optString("extractor_key").ifEmpty { "Web" }, tags = tags)

        // Enrich with catalogue info (genre, album, cover art) if this upload is a song from the catalogue
        try {
            val items = itunesSearch("$artist $title", 8).sortedBy { it.optString("trackExplicitness") == "cleaned" }
            val pageTitle = info.optString("title").ifEmpty { title }
            for (item in items) {
                val cand = fromItunes(item)
                val v = SongMatch.judge(SongMatch.Want(cand.title, cand.artist, cand.duration, cand.album), pageTitle, uploader, track.duration)
                if (v != null && v.same) {
                    val genre = track.genre.ifEmpty { cand.genre }
                    val (c, s) = Categorize.categorize(genre, title, artist, tags)
                    track = Track(title = title, artist = artist, album = track.album.ifEmpty { cand.album },
                        genre = genre, year = cand.year.ifEmpty { track.year }, duration = track.duration,
                        artworkUrl = cand.artworkUrl.ifEmpty { track.artworkUrl }, previewUrl = cand.previewUrl,
                        sourceUrl = track.sourceUrl, source = track.source, trackNumber = cand.trackNumber,
                        explicit = cand.explicit, tags = tags, category = c, subcategory = s)
                    break
                }
            }
        } catch (_: Exception) { }
        return listOf(track)
    }

    fun find(query: String): List<Track> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return if (isUrl(q)) searchByLink(q) else searchByName(q)
    }

    // ---------------------------------------------------------------------- exact match / wide
    /** True when the query names both the song and its artist (e.g. "dynamite bts"),
     *  rather than just the title or just the artist. */
    fun isExactMatch(query: String, track: Track): Boolean {
        val q = Text.words(Regex("""(?i)\b(clean|explicit|radio edit|lyrics|official|audio)\b""").replace(query, " "))
        if (q.isEmpty()) return false
        val title = Text.words(Regex("""\s*[(\[].*?[)\]]""").replace(Text.stripFeat(track.title), ""))
            .ifEmpty { Text.words(track.title) }
        val artists = track.artist.lowercase().split(ARTIST_SPLIT_WIDE)
        val artistWords = artists.flatMap { Text.words(it) }.toSet()
        if (title.isEmpty() || artistWords.isEmpty()) return false
        val titleOk = (title intersect q).size.toDouble() / title.size >= 0.8
        val qSquashed = Text.clean(query).replace(" ", "")
        val artistOk = ((artistWords - title) intersect q).isNotEmpty() || artists.any { a ->
            a.replace(" ", "").length > 2 && Text.clean(a).replace(" ", "") in qSquashed && !title.containsAll(Text.words(a))
        }
        val extra = q - title - artistWords
        return titleOk && artistOk && extra.size <= maxOf(1, q.size / 4)
    }

    /** A broad, SoundCloud-style list: ranked best matches, then more songs with those words,
     *  then more by a matching artist. */
    fun searchWide(query: String, best: List<Track>? = null, limit: Int = 60): List<Track> {
        val q = query.trim()
        val wantsClean = matches(CLEAN_PATTERNS, q)
        val results = (best ?: searchByName(q)).toMutableList()
        val seen = HashSet<Pair<String, String>>()
        fun key(t: Track) = EDITION_WORDS.replace(Text.clean(Text.stripFeat(t.title)), "").trim() to
            Recommend.artistKey(t.artist)
        results.forEach { seen.add(key(it)) }

        data class Extra(val score: Double, val order: Int, val track: Track)
        val extra = mutableListOf<Extra>()
        fun add(items: List<JSONObject>, bonus: Double) {
            items.forEachIndexed { rank, item ->
                val t = fromItunes(item)
                if (t.title.isEmpty() || !seen.add(key(t))) return@forEachIndexed
                t.wantClean = wantsClean
                val junk = junkPenalty("${t.title} ${t.album} ${t.artist}", q)
                extra += Extra(bonus - junk - rank / 200.0, extra.size, t)
            }
        }
        try { add(itunesSearch(q, 50), 0.0) } catch (_: Exception) { }
        val qClean = Text.clean(q)
        val artistHit = results.take(10).firstOrNull {
            Text.sim(Text.clean(it.artist), qClean) > 0.8 || (Text.clean(it.artist).isNotEmpty() && Text.clean(it.artist) in qClean)
        }?.artist
        if (artistHit != null) try { add(itunesArtistSongs(artistHit, 50), 0.1) } catch (_: Exception) { }

        results += extra.sortedWith(compareBy<Extra>({ -it.score }, { it.order })).map { it.track }
        results.forEach { t -> if (t.thumbUrl.isEmpty()) t.thumbUrl = if (t.source == "YouTube") t.artworkUrl else thumb(t.artworkUrl) }
        return results.take(limit)
    }

    /** Decide whether we found *the* song or the user typed something broad (just a title or artist). */
    fun findSmart(query: String): SearchOutcome {
        val q = query.trim()
        if (q.isEmpty()) return SearchOutcome(q, emptyList(), true)
        if (isUrl(q)) return SearchOutcome(q, searchByLink(q), true)
        val results = searchByName(q)
        if (results.isEmpty()) return SearchOutcome(q, emptyList(), true)
        if (results[0].source != "YouTube" && isExactMatch(q, results[0])) return SearchOutcome(q, results, true)
        val wide = if (results[0].source != "YouTube") searchWide(q, results) else results
        wide.forEach { if (it.thumbUrl.isEmpty()) it.thumbUrl = it.artworkUrl }
        return SearchOutcome(q, results, false, wide)
    }

    // ---------------------------------------------------------------------- the right song
    /** [track]: the catalogue entry, or null. [genre]: this artist's genre, even when the song itself isn't listed. */
    class Lookup(val track: Track?, val genre: String)

    /** The Apple catalogue's entry for exactly this song: same title, version and artist, and about as long. */
    fun lookup(artist: String, title: String, duration: Double): Lookup {
        val want = SongMatch.id(artist, title)
        val name = if (want.tags.isEmpty()) Recommend.titleKey(title) else Text.stripFeat(title)
        val items = (try { itunesSearch("${Recommend.mainArtist(artist)} $name", 8) } catch (_: Exception) { emptyList() })
            .map { fromItunes(it) }
        fun off(t: Track) = if (duration > 0 && t.duration > 0) Math.abs(t.duration - duration) else 0.0
        val hit = items.filter { SongMatch.same(want, SongMatch.id(it.artist, it.title)) && off(it) <= 10 }
            .minWithOrNull(compareBy({ off(it) > 3 }, { it.explicit == "cleaned" }, { off(it) }))
        hit?.let { it.thumbUrl = thumb(it.artworkUrl) }
        return Lookup(hit, items.firstOrNull { SongMatch.sameArtist(want, SongMatch.id(it.artist, it.title)) }?.genre.orEmpty())
    }

    /** Pick the best downloadable page for a song. Only uploads that really are this song count (see
     *  [SongMatch]); of those, the artist's own upload with the right length wins, and censored ones lose. */
    fun resolveSource(track: Track): String {
        if (track.sourceUrl.isNotEmpty()) return track.sourceUrl
        val want = SongMatch.Want(track.title, track.artist, track.duration, track.album)
        val reference = "${track.artist} ${track.title}"
        val seen = HashSet<String>()
        var best: Track? = null; var bestScore = 0.0; var rightVersion = false
        var answered = false; var error: Exception? = null

        fun look(query: String, n: Int) {
            val found = try { youtubeSearch(query, n) } catch (e: Exception) { error = e; return }
            answered = true
            for (c in found) {
                if (!seen.add(c.sourceUrl)) continue
                val fullTitle = c.tags.firstOrNull() ?: c.title          // untrimmed YouTube title
                val v = SongMatch.judge(want, fullTitle, c.channel, c.duration) ?: continue
                var s = v.score
                val censored = censoredPenalty(fullTitle, reference) > 0
                val explicit = matches(EXPLICIT_PATTERNS, fullTitle)
                if (track.hasExplicitLyrics && !v.official && LYRIC.containsMatchIn(fullTitle)) s -= 0.2
                if (track.wantClean) s += if (censored) 0.3 else if (explicit) -0.3 else 0.0
                else { if (censored) s -= 0.6; if (explicit) s += 0.2 }
                if (best == null || s > bestScore) { best = c; bestScore = s; rightVersion = v.same }
            }
        }

        if (track.wantClean) look("${track.artist} - ${track.title} clean", 8)
        else if (track.explicit != "notExplicit") look("${track.artist} - ${track.title} explicit", 8)
        look("${track.artist} - ${track.title} official audio", 8)
        if (!rightVersion) {     // not found (or only as a remix, live …): search more widely
            look("${Recommend.mainArtist(track.artist)} ${if (want.vers.isEmpty()) Recommend.titleKey(track.title) else track.title}", 15)
            if (!rightVersion) look("${track.artist} ${track.title} lyrics", 8)
        }
        best?.let { return it.sourceUrl }
        if (!answered) error?.let { throw if (isOffline(it)) java.io.IOException(OFFLINE, it) else it }
        throw NoSuchElementException("This exact song wasn't found on YouTube.")
    }
}