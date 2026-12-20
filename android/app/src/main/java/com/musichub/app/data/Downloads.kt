package com.musichub.app.data

import com.musichub.app.core.Track
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** Your choices in the download options sheet. */
data class DownloadOptions(val toCloud: Boolean, val format: String, val bitrate: String,
                           val category: String, val subcategory: String)

data class DownloadJob(val id: String, val title: String, val progress: Float, val status: String)

/** Downloads straight to your MusicHub folder with chosen options, in the background. */
class Downloads(private val scope: CoroutineScope) {
    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList())
    val jobs: StateFlow<List<DownloadJob>> = _jobs
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events                 // messages for the user
    private val _saved = MutableSharedFlow<SavedFile>(extraBufferCapacity = 8)
    val saved: SharedFlow<SavedFile> = _saved                // → the library rescans
    private val running = ConcurrentHashMap<String, Job>()

    /** Will this reuse the temp copy that's already downloaded (same format + quality)? */
    fun canReuse(tempMediaId: String?, o: DownloadOptions): Boolean {
        val item = tempMediaId?.let { Graph.radio.items.value[it] } ?: return false
        val fmt = audioFormat(o.format)
        return item.temp != null && item.format == fmt.key && (!fmt.lossy || item.bitrate == o.bitrate)
    }

    fun start(track: Track, o: DownloadOptions, tempMediaId: String?, favorite: Boolean = false) {
        val id = "dl-${System.nanoTime()}"
        val t = track.withFolder(o.category.trim().ifEmpty { "Other" }, o.subcategory.trim().ifEmpty { "Uncategorized" })
        _jobs.update { it + DownloadJob(id, t.title, 0f, "Starting…") }
        running[id] = scope.launch(Dispatchers.IO) {
            try {
                val s = Graph.settings.value
                val fmt = audioFormat(o.format)
                val item = tempMediaId?.let { Graph.radio.items.value[it] }
                val saved = if (canReuse(tempMediaId, o)) {
                    progress(id, 0.5f, "Copying…")
                    Graph.downloader.keep(item!!.temp!!, t, o.toCloud, s)
                } else {
                    val file = Graph.downloader.fetch(t, fmt.key, o.bitrate, id) { p, msg -> progress(id, p * 0.95f, msg) }
                    try {
                        progress(id, 0.97f, "Saving…")
                        val name = Graph.downloader.fileName(t, file.extension)
                        val open = { file.inputStream() }
                        if (o.toCloud && s.hasCloud) Graph.downloader.saveToCloud(open, name, t, s)
                        else Graph.downloader.saveToPhone(open, name, t)
                    } finally {
                        file.parentFile?.deleteRecursively()
                    }
                }
                if (tempMediaId != null) Graph.radio.markKept(tempMediaId, saved)
                if (favorite) Graph.playlists.setFavorite(saved.uri.toString(), true)
                _events.tryEmit((if (favorite) "★ Added to Favorites · " else "") + "Saved to ${saved.displayPath}")
                _saved.tryEmit(saved)
            } catch (e: YoutubeDL.CanceledException) {
                _events.tryEmit("Download cancelled")
            } catch (e: kotlinx.coroutines.CancellationException) {
                _events.tryEmit("Download cancelled")
            } catch (e: Throwable) {
                _events.tryEmit("Couldn't download “${t.title}”: ${friendlyError(e)}")
            } finally {
                _jobs.update { l -> l.filter { it.id != id } }
                running.remove(id)
                Engine.forget(id)
            }
        }
    }

    fun cancel(id: String) {
        Engine.cancel(id)
        running[id]?.cancel()
    }

    private fun progress(id: String, p: Float, status: String) =
        _jobs.update { l -> l.map { if (it.id == id) it.copy(progress = p, status = status) else it } }
}

fun friendlyError(e: Throwable): String {
    if (e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException)
        return "Couldn't connect. Check your internet connection and try again."
    val msg = (e.message ?: "").replace(Regex("\u001B\\[[0-9;]*m"), "")
        .lines().map { it.trim() }.lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim()
        ?: e.message?.lines()?.firstOrNull()?.trim()
    return msg?.takeIf { it.isNotEmpty() }?.take(300) ?: e.javaClass.simpleName
}
