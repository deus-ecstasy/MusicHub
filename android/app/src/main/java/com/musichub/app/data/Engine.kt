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

    /** Update yt-dlp to the latest stable release. Returns a message for the UI. */
    fun update(ctx: Context): String {
        val msg = try {
            when (YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext, YoutubeDL.UpdateChannel._STABLE)) {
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

    fun execute(req: YoutubeDLRequest, processId: String? = null,
                callback: ((Float, Long, String) -> Unit)? = null): YoutubeDLResponse {
        awaitReadyBlocking()
        return YoutubeDL.getInstance().execute(req, processId, callback)
    }

    fun cancel(processId: String) = YoutubeDL.getInstance().destroyProcessById(processId)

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
