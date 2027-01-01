package com.musichub.app.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.musichub.app.data.ArtStore
import com.musichub.app.data.Graph
import com.musichub.app.data.LibTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.guava.await

data class PlayerState(
    val connected: Boolean = false,
    val hasMedia: Boolean = false,
    val mediaId: String? = null,
    val title: String = "",
    val artist: String = "",
    val artwork: ByteArray? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val volume: Float = 1f,
    val context: String = "",      // where it's playing from, e.g. "Playlists › Favorites"
)

/** One song in the play queue (for the Queue screen). */
data class QueueEntry(val index: Int, val mediaId: String, val title: String, val artist: String)

/** The app's handle on PlaybackService (a Media3 MediaController). Main thread only. */
class PlayerConnection(private val ctx: Context) {
    private var controller: MediaController? = null
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state
    private val _queue = MutableStateFlow<List<QueueEntry>>(emptyList())
    val queue: StateFlow<List<QueueEntry>> = _queue
    private val _currentIndex = MutableStateFlow(0)
    val currentIndex: StateFlow<Int> = _currentIndex

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    suspend fun connect(initialVolume: Float) {
        if (controller != null) return
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val c = MediaController.Builder(ctx, token).buildAsync().await()
        c.addListener(listener)
        controller = c
        if (c.mediaItemCount == 0) c.volume = initialVolume
        refresh()
    }

    fun release() {
        controller?.removeListener(listener)
        controller?.release()
        controller = null
    }

    fun refresh() {
        val c = controller ?: return
        val md = c.mediaMetadata
        _state.value = PlayerState(
            connected = true,
            hasMedia = c.mediaItemCount > 0,
            mediaId = c.currentMediaItem?.mediaId,
            title = md.title?.toString().orEmpty(),
            artist = md.artist?.toString().orEmpty(),
            artwork = md.artworkData,
            isPlaying = c.isPlaying,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it > 0 } ?: 0,
            shuffle = c.shuffleModeEnabled,
            repeat = c.repeatMode,
            volume = c.volume,
            context = md.station?.toString().orEmpty(),
        )
        _currentIndex.value = c.currentMediaItemIndex
        val q = (0 until c.mediaItemCount).map { i ->
            val item = c.getMediaItemAt(i)
            QueueEntry(i, item.mediaId, item.mediaMetadata.title?.toString().orEmpty(), item.mediaMetadata.artist?.toString().orEmpty())
        }
        if (q != _queue.value) _queue.value = q
    }

    // ---------------------------------------------------------------- queue screen
    fun moveItem(from: Int, to: Int) { controller?.let { if (from != to) it.moveMediaItem(from, to) } }
    fun removeAt(index: Int) { controller?.removeMediaItem(index) }
    fun playAt(index: Int) { controller?.let { it.seekTo(index, 0); it.prepare(); it.play() } }

    fun tick() {
        val c = controller ?: return
        if (c.isPlaying) _state.value = _state.value.copy(positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it > 0 } ?: _state.value.durationMs)
    }

    // cached cover → lock screen / notification art even when the file has none embedded
    private fun item(t: LibTrack, context: String? = null): MediaItem = MediaItems.library(ctx, t, context)

    /** [context]: where this is playing from (null = each song's own library folder). */
    fun playQueue(tracks: List<LibTrack>, index: Int, shuffle: Boolean = false, context: String? = null) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(tracks.map { item(it, context) }, index.coerceIn(0, tracks.lastIndex), 0)
        c.prepare(); c.play()
    }

    fun playNext(t: LibTrack) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) { playQueue(listOf(t), 0); return }
        c.addMediaItem(c.currentMediaItemIndex + 1, item(t, "Queue"))
    }

    fun togglePlay() { controller?.let { if (it.isPlaying) it.pause() else { if (it.playbackState == Player.STATE_ENDED) it.seekTo(0); it.prepare(); it.play() } } }
    fun pause() { controller?.pause() }
    /** The next song; if it's still downloading, it plays as soon as it's ready. */
    fun next() { controller?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() else Graph.radio.skipWhenReady() } }
    fun previous() { Graph.radio.cancelSkip(); controller?.let { if (it.currentPosition > 3000) it.seekTo(0) else it.seekToPreviousMediaItem() } }
    fun seekTo(ms: Long) { controller?.seekTo(ms); refresh() }
    fun setShuffle(on: Boolean) { controller?.shuffleModeEnabled = on }
    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }
    fun setVolume(v: Float) { controller?.volume = v.coerceIn(0f, 1f); refresh() }
    val isPlaying get() = controller?.isPlaying == true

    /** After files move: point queued items at their new uris (cloud moves change the uri). */
    fun replaceUris(mapping: Map<String, LibTrack>) {
        val c = controller ?: return
        for (i in 0 until c.mediaItemCount) {
            val old = c.getMediaItemAt(i)
            val id = old.mediaId
            val t = mapping[id] ?: continue
            if (t.uri == id) continue
            val label = old.mediaMetadata.station?.toString()?.takeIf { !it.startsWith("Library") }   // library labels follow the new folder
            if (i == c.currentMediaItemIndex) {
                // the playing song moved: reopen it at the same spot
                val pos = c.currentPosition
                c.replaceMediaItem(i, item(t, label))
                c.seekTo(i, pos)
            } else c.replaceMediaItem(i, item(t, label))
        }
    }

    fun removeUris(uris: Set<String>) {
        val c = controller ?: return
        for (i in c.mediaItemCount - 1 downTo 0) if (c.getMediaItemAt(i).mediaId in uris) c.removeMediaItem(i)
    }
}
