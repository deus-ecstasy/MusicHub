package com.musichub.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.util.Size
import com.musichub.app.core.Recommend
import com.musichub.app.core.Search
import com.musichub.app.core.SongMatch
import com.musichub.app.core.Text
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * Cover art for library songs, wherever they're stored (phone or cloud folder).
 *  1. memory  2. MusicHub's own cover cache (filled at download time)
 *  3. art embedded in the file (phone songs)  4. look the song up in the Apple catalogue
 * Found covers are cached on disk, keyed by artist + title so they survive moves.
 */
object ArtStore {
    private val memory = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val locks = HashMap<String, Mutex>()
    private val network = Semaphore(2)            // be gentle with the iTunes API
    private const val RETRY_MS = 3L * 24 * 60 * 60 * 1000
    private const val OFFLINE_RETRY_MS = 3L * 60 * 1000
    private val unreachable = java.util.concurrent.ConcurrentHashMap<String, Long>()   // looked up while offline

    fun key(artist: String, title: String): String {
        val a = Text.clean(artist.split(Regex("""\s*(?:&|,| feat\.? | ft\.? | x | and | with )\s*""", RegexOption.IGNORE_CASE))[0])
        val t = Text.clean(Text.stripFeat(title).replace(Regex("""(?i)\s+(ft|feat)\.?\s.*$"""), ""))
        val md = MessageDigest.getInstance("MD5").digest("$a|$t".toByteArray())
        return md.joinToString("") { "%02x".format(it) }
    }

    private fun dir(ctx: Context) = File(ctx.filesDir, "art").apply { mkdirs() }
    fun file(ctx: Context, artist: String, title: String) = File(dir(ctx), key(artist, title) + ".jpg")
    private fun missFile(ctx: Context, k: String) = File(dir(ctx), "$k.none")

    fun cached(artist: String, title: String): Bitmap? = memory.get(key(artist, title))

    /** Save a cover (e.g. the album art we already had when downloading). */
    fun save(ctx: Context, artist: String, title: String, bytes: ByteArray) {
        val bmp = decode(bytes, 512) ?: return
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
        file(ctx, artist, title).writeBytes(out.toByteArray())
        missFile(ctx, key(artist, title)).delete()
        memory.put(key(artist, title), bmp)
    }

    fun saveFromUrl(ctx: Context, artist: String, title: String, url: String) {
        if (url.isEmpty()) return
        runCatching { save(ctx, artist, title, download(url)) }
    }

    /** Blocking-free cover lookup for a song (call from a background coroutine). */
    suspend fun load(ctx: Context, uri: String, artist: String, title: String, onPhone: Boolean): Bitmap? {
        val k = key(artist, title)
        memory.get(k)?.let { return it }
        val lock = synchronized(locks) { locks.getOrPut(k) { Mutex() } }
        return lock.withLock {
            memory.get(k)?.let { return@withLock it }
            val f = File(dir(ctx), "$k.jpg")
            if (f.exists()) decode(f.readBytes(), 512)?.let { memory.put(k, it); return@withLock it }

            // embedded in the file (cheap for songs on the phone)
            if (onPhone) {
                embedded(ctx, uri)?.let { bytes -> save(ctx, artist, title, bytes); return@withLock memory.get(k) }
            }
            // look it up in the catalogue (skip if we recently failed)
            val miss = missFile(ctx, k)
            if (miss.exists() && System.currentTimeMillis() - miss.lastModified() < RETRY_MS) return@withLock null
            if (System.currentTimeMillis() - (unreachable[k] ?: 0L) < OFFLINE_RETRY_MS) return@withLock null
            // "no cover" is only remembered when the catalogues really answered
            val answered = runCatching {
                network.withPermit { catalogueArt(artist, title) }?.let { save(ctx, artist, title, download(it)) }
            }.isSuccess
            memory.get(k) ?: run { if (answered) miss.writeText("") else unreachable[k] = System.currentTimeMillis(); null }
        }
    }

    private fun embedded(ctx: Context, uri: String): ByteArray? {
        val r = MediaMetadataRetriever()
        val pic = try {
            r.setDataSource(ctx, Uri.parse(uri))
            r.embeddedPicture
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { r.release() }
        }
        if (pic != null) return pic
        return runCatching {   // Android's own thumbnail (also finds folder art)
            val bmp = ctx.contentResolver.loadThumbnail(Uri.parse(uri), Size(512, 512), null)
            ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        }.getOrNull()
    }

    /** Best-matching cover for "artist - title": Apple catalogue first, then Deezer's public search
     *  (which has many songs Apple's search API doesn't). Returns an image URL or null; throws when
     *  nothing was found because a catalogue couldn't be reached. */
    private fun catalogueArt(artist: String, title: String): String? {
        val cleanTitle = Text.stripFeat(title).replace(Regex("""(?i)\s+(ft|feat)\.?\s.*$"""), "")
            .replace(Regex("""\s*[(\[].*?[)\]]"""), "").trim()
        val term = "$artist $cleanTitle".trim()
        if (term.isEmpty()) return null
        val mainArtist = Text.clean(Recommend.mainArtist(artist))
        val want = SongMatch.id(artist, title)

        /** candidates: (artist, title, art url) in the service's relevance order */
        fun pick(cands: List<Triple<String, String, String>>, trustTop: Boolean): String? {
            var best: Pair<Double, String>? = null
            cands.forEachIndexed { i, (a0, t0, art) ->
                if (art.isEmpty()) return@forEachIndexed
                val titleSim = Text.sim(Text.stripFeat(t0), cleanTitle)
                val a = Text.clean(a0)
                val artistOk = mainArtist.isEmpty() || mainArtist in a || a in mainArtist || Text.sim(a, mainArtist) > 0.7
                // Deezer's top hit with the exact title is right even under a group name (e.g. "Huncho Jack")
                // (0.8: "Boy in Luv" must not give "Boy With Luv" its cover)
                val same = SongMatch.same(want, SongMatch.id(a0, t0))
                val ok = same || (titleSim >= 0.8 && artistOk) || (trustTop && i == 0 && titleSim >= 0.9)
                val score = titleSim + (if (artistOk) 0.5 else 0.0) + (if (same) 1.0 else 0.0)
                if (ok && (best == null || score > best!!.first)) best = score to art
            }
            return best?.second
        }

        val apple = runCatching {
            val arr = JSONObject(Search.httpGet("https://itunes.apple.com/search",
                mapOf("term" to term, "entity" to "song", "media" to "music", "limit" to "10"))).optJSONArray("results")
            if (arr != null) pick((0 until arr.length()).map { arr.getJSONObject(it) }.map {
                Triple(it.optString("artistName"), it.optString("trackName"), it.optString("artworkUrl100"))
            }, trustTop = false)?.let { return Search.hiResArt(it) }
        }
        val arr = JSONObject(Search.httpGet("https://api.deezer.com/search", mapOf("q" to term, "limit" to "8")))
            .optJSONArray("data") ?: org.json.JSONArray()
        return pick((0 until arr.length()).map { arr.getJSONObject(it) }.map {
            Triple(it.optJSONObject("artist")?.optString("name").orEmpty(), it.optString("title"),
                it.optJSONObject("album")?.optString("cover_big").orEmpty())
        }, trustTop = true) ?: apple.exceptionOrNull()?.let { throw it }
    }

    private fun download(url: String): ByteArray {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", Search.UA)
        try { return c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
    }

    private fun decode(bytes: ByteArray, max: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= max && bounds.outHeight / (sample * 2) >= max) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()
}
