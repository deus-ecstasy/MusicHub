package com.musichub.app.data

import android.content.Context
import com.musichub.app.core.VideoBackend
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import kotlin.concurrent.read
import kotlin.concurrent.write

/** yt-dlp + ffmpeg (youtubedl-android). Unpacked on first launch and kept up to date,
 *  because YouTube changes break old yt-dlp versions. */
object Engine : VideoBackend {
    enum class Status { STARTING, UPDATING, READY, FAILED }

    val status = MutableStateFlow(Status.STARTING)
    val version = MutableStateFlow("")
    val note = MutableStateFlow("")
    private val ready = CompletableDeferred<Unit>()
    private const val DAY = 24 * 60 * 60 * 1000L

    fun start(ctx: Context, scope: CoroutineScope) {
        val app = ctx.applicationContext
        scope.launch(Dispatchers.IO) {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
            } catch (e: Throwable) {
                status.value = Status.FAILED
                note.value = "Couldn't start the download engine: ${e.message}"
                ready.completeExceptionally(e)
                return@launch
            }
            val prefs = app.getSharedPreferences("engine", Context.MODE_PRIVATE)
            if (System.currentTimeMillis() - prefs.getLong("last_update", 0) > DAY) {
                status.value = Status.UPDATING
                update(app)
                prefs.edit().putLong("last_update", System.currentTimeMillis()).apply()
            }
            version.value = runCatching { YoutubeDL.getInstance().versionName(app) }.getOrNull() ?: ""
            status.value = Status.READY
            ready.complete(Unit)
        }
    }

    // yt-dlp keeps reading its own file while it runs, so replacing it breaks the downloads in progress:
    // an update waits for the run in progress, and the next run waits for the update.
    private val engineFile = java.util.concurrent.locks.ReentrantReadWriteLock()

    /** Update yt-dlp to the latest stable release. Returns a message for the UI. */
    fun update(ctx: Context): String {
        val msg = try {
            when (engineFile.write { YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext, YoutubeDL.UpdateChannel._STABLE) }) {
                YoutubeDL.UpdateStatus.DONE -> "Updated to the latest version."
                else -> "Already up to date."
            }
        } catch (e: Throwable) {
            "Couldn't check for updates (${e.message?.take(80)})."
        }
        version.value = runCatching { YoutubeDL.getInstance().versionName(ctx.applicationContext) }.getOrNull() ?: version.value
        note.value = msg
        return msg
    }

    suspend fun awaitReady() = ready.await()
    private fun awaitReadyBlocking() = runBlocking { ready.await() }

    // ------------------------------------------------------------------ stopping a download
    // A download is several yt-dlp runs (find the upload, read its page, download + convert).
    // Each run belongs to its download, so cancelling stops the run in progress and the rest never start.
    // Without this, a cancelled download kept going in the background and slowed down the next one.

    /** Thrown inside a download that was cancelled. */
    class DownloadCancelled : java.util.concurrent.CancellationException("Download cancelled")

    private val cancelledIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val runningStep = java.util.concurrent.ConcurrentHashMap<String, String>()   // download id -> its yt-dlp run
    private val stepOwner = ThreadLocal<String?>()
    private val stepCounter = java.util.concurrent.atomic.AtomicLong()

    fun isCancelled(id: String?) = id != null && id in cancelledIds
    fun checkCancelled(id: String?) { if (isCancelled(id)) throw DownloadCancelled() }

    /** Run [block] (on this thread) as part of download [id]: every yt-dlp run inside it stops with it. */
    fun <T> asPartOf(id: String, block: () -> T): T {
        val old = stepOwner.get()
        stepOwner.set(id)
        try {
            return block().also { checkCancelled(id) }
        } catch (e: Throwable) {
            checkCancelled(id); throw e          // a search that failed because we stopped it = cancelled
        } finally {
            stepOwner.set(old)
        }
    }

    /** The download is over: forget it. */
    fun forget(id: String) { cancelledIds.remove(id); runningStep.remove(id) }

    fun execute(req: YoutubeDLRequest, processId: String? = null,
                callback: ((Float, Long, String) -> Unit)? = null): YoutubeDLResponse {
        awaitReadyBlocking()
        val owner = processId ?: stepOwner.get() ?: return engineFile.read { YoutubeDL.getInstance().execute(req, null, callback) }
        checkCancelled(owner)
        val step = "$owner#${stepCounter.incrementAndGet()}"     // unique per run
        runningStep[owner] = step
        try {
            return engineFile.read {
                checkCancelled(owner)
                YoutubeDL.getInstance().execute(req, step, callback)
            }
        } catch (e: Throwable) {
            checkCancelled(owner); throw e
        } finally {
            runningStep.remove(owner, step)
        }
    }

    fun cancel(processId: String) {
        cancelledIds += processId
        // the run may be starting up right now: keep trying for a few seconds
        kotlin.concurrent.thread(isDaemon = true, name = "cancel-$processId") {
            repeat(12) {
                runningStep[processId]?.let { if (YoutubeDL.getInstance().destroyProcessById(it)) return@thread }
                Thread.sleep(250)
            }
        }
    }

    fun json(req: YoutubeDLRequest): JSONObject {
        val out = execute(req).out
        val i = out.indexOf('{')
        if (i < 0) throw IllegalStateException("yt-dlp returned no data")
        return JSONObject(out.substring(i))
    }

    override fun search(query: String, n: Int): JSONObject =
        json(YoutubeDLRequest("ytsearch$n:$query").apply { addOption("--flat-playlist"); addOption("-J") })

    override fun info(url: String): JSONObject =
        json(YoutubeDLRequest(url).apply { addOption("--no-playlist"); addOption("-J") })

    /** Direct audio stream (for previews): url + the HTTP headers yt-dlp says to send. */
    fun stream(pageUrl: String): Pair<String, Map<String, String>> {
        val info = json(YoutubeDLRequest(pageUrl).apply {
            addOption("--no-playlist"); addOption("-f", "bestaudio[ext=m4a]/bestaudio/best"); addOption("-J")
        })
        val headers = mutableMapOf<String, String>()
        info.optJSONObject("http_headers")?.let { h -> h.keys().forEach { k -> headers[k] = h.optString(k) } }
        val url = info.optString("url").ifEmpty {
            info.optJSONArray("requested_formats")?.optJSONObject(0)?.optString("url").orEmpty()
        }
        if (url.isEmpty()) throw IllegalStateException("No playable stream found.")
        return url to headers
    }
}
