package com.musichub.app.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.musichub.app.core.Candidate
import com.musichub.app.core.RadioBrain
import com.musichub.app.core.Recommend
import com.musichub.app.core.Song
import com.musichub.app.core.Taste
import com.musichub.app.core.Track
import com.musichub.app.data.Engine
import com.musichub.app.data.Graph
import com.musichub.app.data.LibTrack
import com.musichub.app.data.SavedFile
import com.musichub.app.data.TempFile
import com.musichub.app.data.TempStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections

/** A song the radio queued: from your library, or downloaded to the temp folder. */
data class RadioItem(val mediaId: String, val track: Track, val lib: LibTrack?, val temp: TempFile?,
                     val kept: SavedFile? = null,
                     val format: String = "", val bitrate: String = "") {   // how the temp copy was made
    val canKeep get() = temp != null && kept == null
}

data class RadioUi(
    val active: Boolean = false,
    val loading: Track? = null,        // the song you tapped, while it's being fetched
    val progress: Float = 0f,
    val status: String = "",
    val upNext: Track? = null,         // the next song (ready or still downloading)
    val preparingNext: Boolean = false,
    val error: String? = null,
    val skipping: Boolean = false,     // you skipped, and the next song isn't ready yet
    val fetching: Track? = null,       // the song being downloaded for the queue
    val fetchProgress: Float = 0f,
    val fetchStatus: String = "",
)

/**
 * Instant play + the radio. Tap a song and it plays (from your library if you have it, otherwise
 * downloaded to the temp folder); then songs in the same mood keep coming, 1–5 downloaded ahead
 * (Settings › Temp folder). What it picks follows what you do: songs you finish pull their artist up,
 * quick skips push it down.
 */
class Radio(context: Context, private val scope: CoroutineScope) {
    companion object {
        private const val SKIP_MS = 30_000L
    }

    /** Songs to keep ready after the current one, so skipping doesn't leave you waiting. */
    private fun ahead() = Graph.settings.value.radioAhead.coerceIn(1, 5)

    /** The "songs downloaded ahead" setting changed: top up straight away if it went up. */
    fun aheadChanged() { if (active) fillAhead(sessionId) }

    private val app = context.applicationContext
    private val brain by lazy { RadioBrain(Graph.search) }
    val taste = Taste()                     // learned across the whole app session

    private val _ui = MutableStateFlow(RadioUi())
    val ui: StateFlow<RadioUi> = _ui
    private val _items = MutableStateFlow<Map<String, RadioItem>>(emptyMap())
    val items: StateFlow<Map<String, RadioItem>> = _items

    private var controller: MediaController? = null
    private var sessionId = 0
    private var session: Job? = null
    private var filler: Job? = null
    private var ticker: Job? = null
    private val processes = Collections.synchronizedSet(HashSet<String>())

    // this listening session
    private var anchor: Track? = null                  // the song whose mood we follow
    private var pool: List<Candidate> = emptyList()
    private var poolArtist = ""
    private val exclude = HashSet<Pair<String, String>>()
    private val recentArtists = ArrayList<String>()   // played + queued, oldest first
    private var currentId: String? = null
    private var currentIndex = 0
    private var lastPos = 0L

    val active get() = _ui.value.active

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = onTransition(mediaItem, reason)
        // (after failed downloads, e.g. no internet for a while, pressing play picks the radio up again)
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying && active) fillAhead(sessionId) }
        override fun onTimelineChanged(timeline: Timeline, reason: Int) { controller?.let { playIfSkipping(it) } }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { if (playWhenReady) skipPaused = false }
    }

    // ---------------------------------------------------------------------------------- control
    /** "Playing from" label for the radio's own picks, e.g. "Radio › Dynamite" or "Home › Daily Mix 1". */
    private var radioLabel = "Radio"

    /** Play [track] now and start a radio from it. [from]: where you tapped it (e.g. "Search › “bts”");
     *  [label]: the label for the radio's picks (default "Radio › <this song>"). */
    fun start(track: Track, from: String? = null, label: String? = null) {
        stop()
        val id = ++sessionId
        radioLabel = label ?: "Radio${MediaItems.SEP}${track.title}"
        val firstLabel = from ?: radioLabel
        taste.chose(track.artist)
        anchor = track
        pool = emptyList(); poolArtist = ""
        exclude.clear(); recentArtists.clear(); userQueued.clear()
        exclude += key(track.artist, track.title)
        _ui.value = RadioUi(active = true, loading = track, status = "Getting “${track.title}”…")
        session = scope.launch(Dispatchers.Main) {
            try {
                val item = prepare(track) { p, msg ->
                    if (id == sessionId) _ui.update { it.copy(progress = p, status = msg) }
                }
                if (id != sessionId) return@launch
                val c = controller()
                c.shuffleModeEnabled = false
                c.setMediaItems(listOf(mediaItem(item, firstLabel)), 0, 0)
                c.prepare(); c.play()
                currentId = item.mediaId; currentIndex = 0; lastPos = 0
                recentArtists += track.artist
                _ui.update { it.copy(loading = null, progress = 0f, status = "") }
                startTicker(id)
                fillAhead(id)          // start downloading the next song right away
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (id == sessionId) _ui.value = RadioUi(error = friendly(e))
            }
        }
    }

    /** End the radio (e.g. you started a playlist or the library). Doesn't stop the music. */
    fun stop() {
        sessionId++
        session?.cancel(); filler?.cancel(); ticker?.cancel()
        synchronized(processes) { processes.forEach { Engine.cancel(it) }; processes.clear() }
        fetches.clear()
        if (_ui.value != RadioUi()) _ui.value = RadioUi()
        controller?.let { c ->
            controller = null
            scope.launch(Dispatchers.Main) { c.removeListener(listener); c.release() }
        }
    }

    fun dismissError() { if (_ui.value.error != null) _ui.value = RadioUi() }

    // ------------------------------------------------------------------- skipping ahead of the downloads
    /** A song being downloaded for the queue. */
    private class Fetch(val track: Track) {
        @Volatile var progress = 0f
        @Volatile var status = ""
    }
    private val fetches = ArrayList<Fetch>()       // oldest first
    private var skipPos = 0L                       // how far into the song you were when you skipped
    private var skipPaused = false                 // the music was already paused when you skipped

    /** Skip was pressed but the next song isn't ready: show it downloading and play it as soon as it is. */
    fun skipWhenReady() {
        val c = controller ?: return
        if (_ui.value.loading != null || _ui.value.skipping) return     // already on its way
        if (!active && fetches.isEmpty()) return                        // the end of your queue
        if (active && upcoming() > 0) { c.seekTo(c.currentMediaItemIndex + 1, 0); return }   // (shuffle: one is ready after all)
        skipPos = c.currentPosition
        skipPaused = !c.playWhenReady
        _ui.update { it.copy(skipping = true) }
        showFetch()
        if (active) fillAhead(sessionId)
    }

    fun cancelSkip() { if (_ui.value.skipping) _ui.update { it.copy(skipping = false) } }

    /** Something joined the queue: if a skip is waiting, go to it. */
    private fun playIfSkipping(c: MediaController): Boolean {
        val index = c.currentMediaItemIndex + 1
        if (!_ui.value.skipping || index >= c.mediaItemCount) return false
        val play = skipPaused || c.playWhenReady       // (paused since you skipped: go to the song, but leave it paused)
        c.seekTo(index, 0); c.prepare()
        if (play) c.play()
        return true
    }

    private fun skipFailed(why: String) {
        if (!_ui.value.skipping || fetches.isNotEmpty()) return         // (something else is still coming)
        cancelSkip()
        if (why.isNotEmpty()) _notices.tryEmit(why)
    }

    /** [prepare] a song for the queue, showing its progress if you skip before it's ready. */
    private suspend fun fetchNext(track: Track): RadioItem {
        val f = Fetch(track)
        fetches += f; showFetch()
        try {
            return prepare(track) { p, msg ->
                f.progress = p; f.status = msg
                _ui.update { if (it.skipping && it.fetching === track) it.copy(fetchProgress = p, fetchStatus = msg) else it }
            }
        } finally { fetches -= f; showFetch() }
    }

    private fun showFetch() {
        val f = fetches.firstOrNull()
        _ui.update { it.copy(fetching = f?.track, fetchProgress = f?.progress ?: 0f, fetchStatus = f?.status.orEmpty()) }
    }

    // ---------------------------------------------------------------------------------- queue
    private val userQueued = HashSet<String>()
    private val _notices = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices: kotlinx.coroutines.flow.SharedFlow<String> = _notices

    /** Add to queue: after the current song and anything you queued before (ahead of the radio's picks). */
    fun enqueue(track: Track) {
        scope.launch(Dispatchers.Main) {
            val c = controller()
            if (c.mediaItemCount == 0) { start(track); return@launch }
            val owned = Graph.findInLibrary(track.artist, track.title)
            if (owned == null) _notices.tryEmit("Getting “${track.title}” for your queue…")
            try {
                val item = fetchNext(track)
                insertQueued(controller(), item)
                _notices.tryEmit("Added “${track.title}” to the queue")
            } catch (e: CancellationException) { throw e }
            catch (e: Throwable) {
                _notices.tryEmit("Couldn't add “${track.title}”: ${friendly(e)}")
                if (filler?.isActive != true) skipFailed("")
            }
        }
    }

    fun enqueueLibrary(lib: LibTrack) {
        scope.launch(Dispatchers.Main) {
            val track = Track(title = lib.title, artist = lib.artist, album = lib.album, duration = lib.durationMs / 1000.0,
                category = lib.category, subcategory = lib.subcategory, source = "Library")
            val item = RadioItem(lib.uri, track, lib, null).also { reg(it) }
            val c = controller()
            if (c.mediaItemCount == 0) { c.setMediaItems(listOf(mediaItem(item, "Queue"))); c.prepare(); c.play() }
            else insertQueued(c, item)
            _notices.tryEmit("Added “${lib.title}” to the queue")
        }
    }

    private fun insertQueued(c: MediaController, item: RadioItem) {
        var i = c.currentMediaItemIndex + 1
        while (i < c.mediaItemCount && c.getMediaItemAt(i).mediaId in userQueued) i++
        c.addMediaItem(i.coerceAtMost(c.mediaItemCount), mediaItem(item, "Queue"))
        userQueued += item.mediaId
        // (nothing left to play, or the last song couldn't be played: carry on with this one)
        if (!playIfSkipping(c)) if (c.playbackState == Player.STATE_ENDED || c.playerError != null) { c.seekTo(i, 0); c.prepare(); c.play() }
        refreshUpNext()
    }

    /** Daily mix / artist radio: start from [first] and lean towards these artists. */
    fun startSeeded(first: Track, artists: List<String>, label: String) {
        start(first, label, label)
        artists.drop(1).forEach { taste.listened(it); taste.listened(it) }   // a gentle nudge, not a takeover
    }

    /** Quick download: copy a temp song into your MusicHub folder (phone or cloud). */
    suspend fun keep(mediaId: String, toCloud: Boolean): SavedFile {
        val item = _items.value[mediaId] ?: throw IllegalStateException("This song isn't from the temp folder.")
        item.kept?.let { return it }
        val temp = item.temp ?: throw IllegalStateException("This song is already in your library.")
        val saved = withContext(Dispatchers.IO) { Graph.downloader.keep(temp, item.track, toCloud, Graph.settings.value) }
        _items.update { it + (mediaId to item.copy(kept = saved)) }
        return saved
    }

    /** The player couldn't play this one. It isn't a skip, so the radio doesn't learn from it. */
    fun playbackFailed(mediaId: String?, title: String, skipping: Boolean) {
        if (mediaId != null && currentId == mediaId) currentId = null
        _notices.tryEmit("Couldn't play “${title.ifEmpty { "this song" }}”." + if (skipping) " Skipping." else "")
    }

    /** Library files got a new uri (old → new) or were deleted: follow them. */
    fun filesChanged(moved: Map<String, LibTrack>, gone: Set<String> = emptySet()) {
        _items.update { m ->
            m.values.filterNot { it.lib != null && it.lib.uri in gone }.map { i ->
                val kept = i.kept?.takeIf { it.uri.toString() !in gone }
                i.copy(mediaId = moved[i.mediaId]?.uri ?: i.mediaId, lib = i.lib?.let { moved[it.uri] ?: it },
                    kept = kept?.let { k -> moved[k.uri.toString()]?.let { SavedFile(Uri.parse(it.uri), k.location, k.displayPath) } ?: k })
            }.associateBy { it.mediaId }
        }
        moved.forEach { (old, t) -> if (userQueued.remove(old)) userQueued += t.uri; if (currentId == old) currentId = t.uri }
    }

    /** Called when the temp folder is emptied. */
    fun forgetTemp() = _items.update { m -> m.filterValues { it.temp == null } }

    /** A temp song was saved to the library some other way (download options). */
    fun markKept(mediaId: String, saved: SavedFile) =
        _items.update { m -> m[mediaId]?.let { m + (mediaId to it.copy(kept = saved)) } ?: m }

    // ---------------------------------------------------------------------------------- internals
    private suspend fun controller(): MediaController {
        controller?.let { return it }
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val c = MediaController.Builder(app, token).buildAsync().await()
        c.addListener(listener)
        controller = c
        return c
    }

    private fun key(artist: String, title: String) = Recommend.artistKey(artist) to Recommend.titleKey(title)

    private fun mediaItem(item: RadioItem, context: String): MediaItem =
        item.lib?.let { MediaItems.library(app, it, context) }
            ?: MediaItems.temp(app, item.mediaId, Uri.parse(item.mediaId), item.track, context)

    /** Library copy if you have it; otherwise download to the temp folder with your default format. */
    private suspend fun prepare(track: Track, progress: (Float, String) -> Unit): RadioItem = withContext(Dispatchers.IO) {
        Graph.findInLibrary(track.artist, track.title)?.let { lib ->
            return@withContext RadioItem(lib.uri, track, lib, null).also { reg(it) }
        }
        val s = Graph.settings.value
        val pid = "radio-${System.nanoTime()}"
        processes += pid
        try {
            val file = Graph.downloader.fetch(track, s.defaultFormat, s.defaultBitrate, pid, progress)
            try {
                val temp = TempStore.save(app, s, file, Graph.downloader.fileName(track, file.extension))
                RadioItem(temp.uri.toString(), track, null, temp, format = s.defaultFormat, bitrate = s.defaultBitrate)
                    .also { reg(it) }
            } finally {
                file.parentFile?.deleteRecursively()
            }
        } finally {
            processes -= pid
            Engine.forget(pid)
        }
    }

    private fun reg(item: RadioItem) = _items.update { it + (item.mediaId to item) }

    private fun startTicker(id: Int) {
        ticker?.cancel()
        ticker = scope.launch(Dispatchers.Main) {
            while (id == sessionId) {
                controller?.let { lastPos = it.currentPosition }
                delay(1000)
            }
        }
    }

    private fun upcoming(): Int = controller?.let { it.mediaItemCount - 1 - it.currentMediaItemIndex } ?: 0

    /** Keep [ahead] songs ready after the current one (one download at a time). */
    private fun fillAhead(id: Int) {
        if (filler?.isActive == true || _ui.value.loading != null) return     // (the song you tapped comes first)
        filler = scope.launch(Dispatchers.Main) {
            var failures = 0
            var problem = ""
            while (id == sessionId && upcoming() < ahead() && failures < 4) {
                val chosen = withContext(Dispatchers.IO) { runCatching { chooseNext() } }
                if (id != sessionId) break                     // you started something else meanwhile
                val choice = chosen.getOrNull()
                if (choice == null) {
                    problem = chosen.exceptionOrNull()?.let { friendly(it) }.orEmpty()
                    if (upcoming() == 0) _ui.update { it.copy(status = "No more songs found for this radio.") }
                    break
                }
                exclude += choice.seen
                val next = choice.track
                if (next == null) { failures++; continue }     // only repeats this time: they're excluded now, try again
                exclude += key(next.artist, next.title)
                recentArtists += next.artist
                _ui.update { it.copy(preparingNext = true, upNext = it.upNext ?: next) }
                try {
                    val item = fetchNext(next)
                    if (id != sessionId) break
                    val c = controller()
                    c.addMediaItem(mediaItem(item, radioLabel))
                    // you skipped to it, or the queue ran dry while this was downloading: carry on now
                    if (!playIfSkipping(c)) if (c.playbackState == Player.STATE_ENDED || (c.playbackState == Player.STATE_IDLE && upcoming() == 1)) {
                        c.seekTo(c.mediaItemCount - 1, 0); c.prepare(); c.play()
                    }
                    failures = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // You started another song or radio: that stopped this download on purpose, and the
                    // new radio has its own lists now, so leave them alone.
                    if (id != sessionId) break
                    failures++
                    problem = friendly(e)
                    val i = recentArtists.lastIndexOf(next.artist)
                    if (i >= 0) recentArtists.removeAt(i)
                    _ui.update { it.copy(preparingNext = false) }     // (it isn't up next any more)
                }
                refreshUpNext()
            }
            if (id == sessionId) {
                _ui.update { it.copy(preparingNext = false) }; refreshUpNext()
                if (upcoming() == 0) skipFailed(if (problem.isEmpty()) "No more songs found for this radio." else "Couldn't get the next song: $problem")
            }
        }
    }

    private fun refreshUpNext() {
        val c = controller ?: return
        val i = c.currentMediaItemIndex + 1
        val next = if (i < c.mediaItemCount) _items.value[c.getMediaItemAt(i).mediaId]?.track else null
        _ui.update { it.copy(upNext = next ?: if (it.preparingNext) it.upNext else null) }
    }

    /** A radio pick, plus every catalogue entry it looked at (so none of them comes back as a repeat).
     *  [track] is null when every pick turned out to be a song already played or queued. */
    private class Choice(val track: Track?, val seen: List<Pair<String, String>>)

    /** Pick the next song in the current mood (runs on a background thread). */
    private fun chooseNext(): Choice? {
        val a = anchor ?: return null
        val anchorKey = Recommend.artistKey(a.artist)
        // follow the mood: rebuild the pool from the latest liked artist, keeping the old picks as backup
        if (anchorKey != poolArtist || pool.count { it.key !in exclude } < 8) {
            val fresh = brain.pool(a.artist)
            val seen = HashSet<Pair<String, String>>()
            pool = (fresh + pool).filter { seen.add(it.key) }.take(160)
            poolArtist = anchorKey
        }
        val topArtists = Recommend.topArtists(Graph.library.map { Song(it.artist, it.title, it.category, it.subcategory, it.added) })
            .map { Recommend.artistKey(it.name) }.toSet()
        // The same song can be listed under different artist names ("JAY-Z" / "Kanye West & JAY-Z"),
        // so also check the song it resolves to, not just the catalogue entry.
        val played = HashSet(exclude)          // already played or queued
        val skip = HashSet(played)
        val seen = ArrayList<Pair<String, String>>()
        repeat(6) {
            val pick = brain.pick(pool, taste, recentArtists.reversed(), skip, topArtists) {
                Graph.findInLibrary(it.artist, it.title) != null
            } ?: return if (seen.isEmpty()) null else Choice(null, seen)
            seen += pick.key; skip += pick.key
            val track = Graph.findInLibrary(pick.artist, pick.title)?.let { lib ->
                Track(title = lib.title, artist = lib.artist, album = lib.album, duration = lib.durationMs / 1000.0,
                    category = lib.category, subcategory = lib.subcategory, source = "Library")
            } ?: brain.toTrack(pick, a.genre)
            if (key(track.artist, track.title) !in played) return Choice(track, seen)
        }
        return Choice(null, seen)
    }

    /** Learn from what you just did with the previous song, then top up the queue. */
    private fun onTransition(mediaItem: MediaItem?, reason: Int) {
        val skipped = _ui.value.skipping
        cancelSkip()
        if (!active) return
        val c = controller ?: return
        val prev = currentId?.let { _items.value[it] }
        val prevIndex = currentIndex
        val listenedMs = if (skipped) skipPos else lastPos      // (you'd had enough when you skipped, not when it was ready)
        currentId = mediaItem?.mediaId
        currentIndex = c.currentMediaItemIndex
        lastPos = 0
        // (a library song you added with "Play next" isn't ours: we just don't learn from it)
        if (prev != null && reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
            val artist = prev.track.artist
            when {
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> { taste.finished(artist); anchor = prev.track }
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && currentIndex > prevIndex ->
                    if (listenedMs < SKIP_MS) taste.skipped(artist) else { taste.listened(artist); anchor = prev.track }
            }
        }
        refreshUpNext()
        fillAhead(sessionId)
    }

    private fun friendly(e: Throwable): String {
        if (e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException)
            return "Couldn't connect. Check your internet connection and try again."
        val msg = (e.message ?: "").replace(Regex("\u001B\\[[0-9;]*m"), "")
            .lines().map { it.trim() }.lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim()
            ?: e.message?.lines()?.firstOrNull()?.trim()
        return msg?.takeIf { it.isNotEmpty() }?.take(300) ?: e.javaClass.simpleName
    }
}
