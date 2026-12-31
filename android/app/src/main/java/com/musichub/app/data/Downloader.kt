package com.musichub.app.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.musichub.app.core.Search
import com.musichub.app.core.Track
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream

class SavedFile(val uri: Uri, val location: String, val displayPath: String)

/** Download a track with yt-dlp, convert + tag it with ffmpeg; then file it in the temp
 *  folder (instant play) or the MusicHub library (Quick download). */
class Downloader(private val ctx: Context, private val search: Search) {

    private val fallbackMime = mapOf("mp3" to "audio/mpeg", "m4a" to "audio/mp4", "flac" to "audio/flac",
        "wav" to "audio/x-wav", "ogg" to "audio/ogg", "opus" to "audio/ogg")

    fun mimeFor(ext: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: fallbackMime[ext] ?: "audio/*"

    fun fileName(track: Track, ext: String) = "${safeName(track.display)}.$ext"

    /**
     * Download + convert [track] with your default format. Returns the audio file inside a
     * private work folder; delete `file.parentFile` when done with it.
     */
    fun fetch(track: Track, formatKey: String, bitrate: String, processId: String,
              progress: (Float, String) -> Unit): File =
        Engine.asPartOf(processId) { fetchSteps(track, formatKey, bitrate, processId, progress) }   // stops as a whole

    private fun fetchSteps(track: Track, formatKey: String, bitrate: String, processId: String,
                           progress: (Float, String) -> Unit): File {
        val fmt = audioFormat(formatKey)
        val job = File(ctx.cacheDir, "dl/${System.nanoTime()}").apply { mkdirs() }
        try {
            progress(0.02f, "Finding the best version…")
            val source = search.resolveSource(track)
            track.sourceUrl = source        // a later download of this song uses the same upload

            // YouTube sometimes refuses a download ("403") that works when the page is read again
            var attempt = 1
            while (true) {
                try {
                    download(source, track, fmt, bitrate, processId, job, progress)
                    break
                } catch (e: Throwable) {
                    if (e is java.util.concurrent.CancellationException || attempt == 3 || "Error 403" !in e.message.orEmpty()) throw e
                    attempt++
                    Thread.sleep(1000)
                    Engine.checkCancelled(processId)
                }
            }
            val produced = output(job, fmt.ext) ?: throw IllegalStateException("Download finished but the converted file wasn't found.")
            // keep the album cover for the library/player (works for every format and the cloud folder)
            ArtStore.saveFromUrl(ctx, track.artist, track.title, track.artworkUrl)
            progress(1f, "Ready")
            return produced
        } catch (e: Throwable) {
            job.deleteRecursively(); throw e
        }
    }

    /** Read the page, then download + convert it to `audio.<ext>` in [job]. */
    private fun download(source: String, track: Track, fmt: AudioFormat, bitrate: String, processId: String,
                         job: File, progress: (Float, String) -> Unit) {
        progress(0.06f, "Reading the song page…")
        val info = Engine.json(YoutubeDLRequest(source).apply {
            addOption("--no-playlist"); addOption("-f", "bestaudio/best"); addOption("-J")
        })
        // our metadata wins over the video's (yt-dlp's meta_* fields)
        info.put("meta_title", track.title)
        if (track.artist.isNotEmpty()) info.put("meta_artist", track.artist)
        if (track.album.isNotEmpty()) info.put("meta_album", track.album)
        info.put("meta_genre", track.genre.ifEmpty { track.subcategory })
        if (track.year.isNotEmpty()) info.put("meta_date", track.year)
        if (track.trackNumber > 0) info.put("meta_track", track.trackNumber.toString())
        if (track.artworkUrl.isNotEmpty() && track.source != "YouTube") {   // album cover, not a video frame
            info.put("thumbnails", JSONArray().put(JSONObject().put("url", track.artworkUrl).put("id", "cover")))
            info.put("thumbnail", track.artworkUrl)
        }
        val infoFile = File(job, "info.json").apply { writeText(info.toString()) }

        // cover embedding is supported for these without extra python modules
        val embedArt = fmt.key in setOf("mp3", "m4a")
        val req = YoutubeDLRequest(emptyList()).apply {
            addOption("--load-info-json", infoFile.absolutePath)
            addOption("-f", "bestaudio/best")
            addOption("-x"); addOption("--audio-format", fmt.codec)
            addOption("--audio-quality", if (fmt.lossy) "${bitrate}K" else "0")
            addOption("-o", File(job, "audio.%(ext)s").absolutePath)
            addOption("--embed-metadata")
            if (embedArt) { addOption("--embed-thumbnail"); addOption("--convert-thumbnails", "jpg") }
            addOption("--no-mtime")
            addOption("--newline")
        }
        var converting = false
        try {
            Engine.execute(req, processId) { p, _, line ->
                when {
                    line.contains("[ExtractAudio]") -> { converting = true; progress(0.9f, "Converting…") }
                    line.contains("[Metadata]") || line.contains("[EmbedThumbnail]") -> progress(0.96f, "Adding song info…")
                    !converting && p >= 0 -> progress(0.08f + 0.8f * (p / 100f), "Downloading… ${p.toInt()}%")
                }
            }
        } catch (e: Throwable) {
            // a failed cover embed still leaves a good audio file; anything else is a real error
            // (and a stopped download may leave a half-converted one: never keep that)
            if (e is java.util.concurrent.CancellationException || output(job, fmt.ext) == null) throw e
        }
        Engine.checkCancelled(processId)
    }

    private fun output(dir: File, ext: String) = dir.listFiles()?.firstOrNull { it.name == "audio.$ext" && it.length() > 0 }

    /** Quick download: copy a temp song into Music/MusicHub (phone) or the cloud MusicHub folder. */
    fun keep(temp: TempFile, track: Track, toCloud: Boolean, s: SettingsValues): SavedFile {
        val open = { ctx.contentResolver.openInputStream(temp.uri) ?: throw java.io.IOException("The temp copy is gone.") }
        return if (toCloud && s.hasCloud) saveToCloud(open, temp.name, track, s) else saveToPhone(open, temp.name, track)
    }

    fun saveToPhone(open: () -> InputStream, name: String, track: Track): SavedFile {
        val rel = PhoneLibrary.relPath(track.category, track.subcategory)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, mimeFor(name.substringAfterLast('.', "")))
            put(MediaStore.Audio.Media.RELATIVE_PATH, rel)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(PhoneLibrary.collection, values) ?: throw java.io.IOException("Couldn't create the file in Music.")
        try {
            resolver.openOutputStream(uri)!!.use { out -> open().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null); throw e
        }
        return SavedFile(uri, "Phone", rel + name)
    }

    fun saveToCloud(open: () -> InputStream, name: String, track: Track, s: SettingsValues): SavedFile {
        val root = CloudLibrary.root(ctx, s, create = true)
            ?: throw java.io.IOException("Your cloud folder isn't available. Pick it again in Settings.")
        val dir = CloudLibrary.dir(CloudLibrary.dir(root, safeName(track.category)), safeName(track.subcategory))
        val unique = CloudLibrary.uniqueName(dir, name)
        val doc = dir.createFile("application/octet-stream", unique)
            ?: throw java.io.IOException("Couldn't create the file in your cloud folder.")
        CloudLibrary.write(ctx, doc, open)
        val shown = listOf(s.cloudName.ifEmpty { "Cloud" }, s.cloudSubfolder, safeName(track.category),
            safeName(track.subcategory), unique).filter { it.isNotEmpty() }.joinToString("/")
        return SavedFile(doc.uri, "Cloud", shown)
    }
}
