package com.musichub.app.ui

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.musichub.app.core.HomeSection
import com.musichub.app.core.Recommend
import com.musichub.app.core.Search
import com.musichub.app.core.Song
import com.musichub.app.core.SongMatch
import com.musichub.app.core.Track
import com.musichub.app.data.CloudLibrary
import com.musichub.app.data.Engine
import com.musichub.app.data.Graph
import com.musichub.app.data.LibTrack
import com.musichub.app.data.NeedsUserApproval
import com.musichub.app.data.PhoneLibrary
import com.musichub.app.data.TempStore
import com.musichub.app.playback.PlayerConnection
import com.yausername.youtubedl_android.YoutubeDL
import com.musichub.app.data.PlayEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.UnknownHostException

enum class Tab { Home, Search, Library, Playlists, Settings }

sealed interface SearchState {
    data object Welcome : SearchState
    data class Loading(val text: String) : SearchState
    data class Message(val title: String, val text: String) : SearchState
    data object Results : SearchState
}

data class SearchUi(
    val state: SearchState = SearchState.Welcome,
    val query: String = "",
    val results: List<Track> = emptyList(),
    val shown: Int = AppViewModel.PAGE,
    val topMatch: Boolean = false,     // the first result is an exact match for what you typed
    val ytStatus: String = "",
)

/** How a song row shows the player: idle, being fetched, or playing now. */
enum class RowStatus { Idle, Loading, Playing }

/** A system prompt Android needs before MusicHub may change files it didn't create. */
class Approval(val sender: IntentSender, val onApproved: () -> Unit)

/** The download options sheet is open for this song ([tempMediaId]: it's the playing temp copy). */
data class OptionsRequest(val track: Track, val tempMediaId: String? = null)

/** Quick download (or a star on a temp song) is waiting for Phone or Cloud. */
data class KeepRequest(val mediaId: String, val favorite: Boolean)

/** Full-screen pages shown over the tabs. */
sealed interface Overlay {
    data object Queue : Overlay
    data class Artist(val name: String) : Overlay
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    companion object { const val PAGE = 20 }

    private val ctx get() = getApplication<Application>()
    val settings = Graph.settings
    val search = Graph.search
    val playlists = Graph.playlists
    val radio = Graph.radio
    val player = PlayerConnection(app)

    val tab = MutableStateFlow(Tab.Home)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val approval = MutableStateFlow<Approval?>(null)
    /** Quick download is waiting for you to pick Phone or Cloud (your setting is "Ask"). */
    val keepChoice = MutableStateFlow<KeepRequest?>(null)
    val history = Graph.history
    val overlays = MutableStateFlow<List<Overlay>>(emptyList())
    private val brain = com.musichub.app.core.RadioBrain(Graph.search)
    private val artists = com.musichub.app.core.Artists(brain, Graph.search)
    val homeMixes = MutableStateFlow<List<com.musichub.app.core.Mix>>(emptyList())
    val keeping = MutableStateFlow<Set<String>>(emptySet())
    /** Hold a song (or Quick download): the full download options. */
    val options = MutableStateFlow<OptionsRequest?>(null)
    val downloads = Graph.downloads

    // ------------------------------------------------------------------ library
    private val _tracks = MutableStateFlow<List<LibTrack>>(emptyList())
    val tracks: StateFlow<List<LibTrack>> = _tracks
    val scanning = MutableStateFlow(false)
    private var scanToken = 0

    // ------------------------------------------------------------------ search
    val ui = MutableStateFlow(SearchUi())
    private var searchToken = 0

    // ------------------------------------------------------------------ home
    private val recommend = Recommend(search)
    val homeOnline = MutableStateFlow<List<HomeSection>>(emptyList())
    val homeLoading = MutableStateFlow(false)
    val homeFailed = MutableStateFlow(false)
    private var homeSignature: Int? = null
    private var homeJob: Job? = null

    fun songs(list: List<LibTrack> = _tracks.value) =
        list.map { Song(it.artist, it.title, it.category, it.subcategory, it.added, it) }

    fun homeLocal(list: List<LibTrack>) = recommend.localSections(songs(list))

    /** Refresh the online picks when the library changed (or when asked). */
    fun refreshHome(force: Boolean = false) {
        val list = _tracks.value
        val sig = list.map { "${it.artist}|${it.title}" }.sorted().hashCode()
        if (!force && sig == homeSignature && homeOnline.value.isNotEmpty()) return
        homeSignature = sig
        homeJob?.cancel()
        homeJob = viewModelScope.launch {
            homeLoading.value = true; homeFailed.value = false
            val top = Recommend.topArtists(songs(list), 4).map { it.name }
            val mixes = async(Dispatchers.IO) { runCatching { artists.mixes(top) }.getOrDefault(emptyList()) }
            val sections = withContext(Dispatchers.IO) { recommend.onlineSections(songs(list)) }
            homeMixes.value = mixes.await()
            homeOnline.value = sections
            homeFailed.value = sections.isEmpty()
            homeLoading.value = false
        }
    }

    init {
        viewModelScope.launch {
            try { player.connect(settings.value.volume) }
            catch (e: Throwable) { messages.tryEmit("The player couldn't start: ${e.message}") }
        }
        viewModelScope.launch { while (true) { delay(500); player.tick() } }
        viewModelScope.launch {   // show radio problems (e.g. a song that couldn't be downloaded)
            radio.ui.collect { r -> r.error?.let { messages.tryEmit(it); radio.dismissError() } }
        }
        viewModelScope.launch { downloads.events.collect { messages.tryEmit(it) } }
        viewModelScope.launch { downloads.saved.collect { rescan() } }
        viewModelScope.launch { radio.notices.collect { messages.tryEmit(it) } }
        viewModelScope.launch {   // "Jump back in": remember what you play
            player.state.map { it.mediaId to it.title }.distinctUntilChanged().collect { (id, title) ->
                if (id == null || title.isEmpty()) return@collect
                val s = player.state.value
                val item = radio.items.value[id]
                val lib = Graph.library.firstOrNull { it.uri == id } ?: item?.lib
                val t = item?.track
                history.addPlay(PlayEntry(s.title, s.artist, t?.album ?: lib?.album.orEmpty(),
                    t?.artworkUrl.orEmpty(), lib?.uri ?: item?.kept?.uri?.toString(), System.currentTimeMillis(),
                    t?.duration ?: ((lib?.durationMs ?: 0) / 1000.0), t?.takeIf { it.fromPage }?.sourceUrl.orEmpty()))
            }
        }
        rescan()
    }

    override fun onCleared() {
        player.release()
        super.onCleared()
    }

    fun friendly(e: Throwable): String {
        if (e is UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException)
            return "Couldn't connect. Check your internet connection and try again."
        if (e is YoutubeDL.CanceledException) return "Cancelled."
        val msg = (e.message ?: "").replace(Regex("\u001B\\[[0-9;]*m"), "")
            .lines().map { it.trim() }.lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim()
            ?: e.message?.lines()?.firstOrNull()?.trim()
        return msg?.takeIf { it.isNotEmpty() }?.take(300) ?: e.javaClass.simpleName
    }

    // ================================================================== instant play + radio
    /** Tap a song (Home or Search): play it now – from your library if you have it, otherwise
     *  downloaded to the temp folder – and keep the radio going from it. */
    fun playTrack(track: Track, from: String? = null) { lookup?.cancel(); radio.start(track, from) }

    /** Looking a song up before it plays (artist pages, mixes). Tapping something else cancels it, or the
     *  slower lookup would replace the song you tapped last. */
    private var lookup: Job? = null

    /** Row status for a search/home song. */
    fun rowStatus(t: Track, loading: Track?, currentId: String?): RowStatus {
        fun same(a: Track) = a === t || SongMatch.same(SongMatch.id(a.artist, a.title), SongMatch.id(t.artist, t.title))
        if (loading != null && same(loading)) return RowStatus.Loading
        val cur = currentId?.let { radio.items.value[it]?.track } ?: return RowStatus.Idle
        return if (same(cur)) RowStatus.Playing else RowStatus.Idle
    }

    /** Quick song details from an artist-page entry (the full catalogue lookup happens on play). */
    fun candidateTrack(c: com.musichub.app.core.Candidate, genre: String) = Track(title = c.title, artist = c.artist, album = c.album,
        genre = genre, duration = c.duration, artworkUrl = c.cover, thumbUrl = c.cover, explicit = if (c.explicit) "explicit" else "notExplicit",
        source = "Deezer")

    /** Quick download: keep the playing temp song in your MusicHub folder (your default save location). */
    fun quickDownload(mediaId: String, favorite: Boolean = false) {
        val s = settings.value
        when {
            !s.hasCloud || s.defaultDestination == "phone" -> keep(mediaId, cloud = false, favorite = favorite)
            s.defaultDestination == "cloud" -> keep(mediaId, cloud = true, favorite = favorite)
            else -> keepChoice.value = KeepRequest(mediaId, favorite)          // "Ask": Phone or Cloud?
        }
    }

    /** Hold a song or the Quick download button: choose where, format, quality and folder. */
    fun openOptions(track: Track, tempMediaId: String? = null) { options.value = OptionsRequest(track, tempMediaId) }

    fun downloadWith(req: OptionsRequest, o: com.musichub.app.data.DownloadOptions, favorite: Boolean = false) {
        options.value = null
        downloads.start(req.track, o, req.tempMediaId, favorite)
    }

    // ------------------------------------------------------------------ favorites (★)
    /** The library copy of what's playing (a library song, or a temp song you kept). */
    fun libraryUriFor(mediaId: String?): String? {
        if (mediaId == null) return null
        if (Graph.library.any { it.uri == mediaId }) return mediaId
        val item = radio.items.value[mediaId] ?: return null
        return item.lib?.uri ?: item.kept?.uri?.toString()
    }

    /** Star the playing song: favorite it (a temp song is kept first, with your defaults). */
    fun toggleFavorite(mediaId: String) {
        val uri = libraryUriFor(mediaId)
        if (uri != null) {
            val on = !playlists.isFavorite(uri)
            playlists.setFavorite(uri, on)
            messages.tryEmit(if (on) "★ Added to Favorites" else "Removed from Favorites")
        } else if (radio.items.value[mediaId]?.temp != null) quickDownload(mediaId, favorite = true)
    }

    fun toggleFavoriteLib(uri: String) {
        val on = !playlists.isFavorite(uri)
        playlists.setFavorite(uri, on)
        messages.tryEmit(if (on) "★ Added to Favorites" else "Removed from Favorites")
    }

    /** Star from the song menu: a song you already have is just favorited; otherwise it's downloaded first. */
    fun favoriteTrack(req: OptionsRequest, o: com.musichub.app.data.DownloadOptions) {
        req.tempMediaId?.let { id -> options.value = null; toggleFavorite(id); return }
        val lib = Graph.findInLibrary(req.track.artist, req.track.title)
        if (lib != null) { options.value = null; toggleFavoriteLib(lib.uri) }
        else downloadWith(req, o, favorite = true)
    }

    // ------------------------------------------------------------------ queue, artists, mixes
    fun addToQueue(track: Track) { options.value = null; radio.enqueue(track) }
    fun addToQueue(lib: LibTrack) = radio.enqueueLibrary(lib)

    fun openQueue() { overlays.update { it.filterNot { o -> o is Overlay.Queue } + Overlay.Queue } }
    fun openArtist(name: String) {
        options.value = null
        if (name.isBlank()) return
        overlays.update { it + Overlay.Artist(name.trim()) }
    }
    fun closeOverlay() { overlays.update { it.dropLast(1) } }

    suspend fun artistPage(name: String) = withContext(Dispatchers.IO) { runCatching { artists.page(name) }.getOrNull() }

    /** Play a song from an artist page (details looked up first, then instant play + radio). */
    fun playCandidate(c: com.musichub.app.core.Candidate, artist: String, genre: String) {
        lookup?.cancel()
        lookup = viewModelScope.launch {
            val t = withContext(Dispatchers.IO) { brain.toTrack(c, genre) }
            radio.start(t, from = "Artist › $artist")
        }
    }

    /** "Play artist radio" / a Daily Mix: one of their songs, then the radio in their style. */
    fun playArtistRadio(seed: String, artistsToLean: List<String> = listOf(seed), label: String = "Artist radio › $seed") {
        lookup?.cancel()
        lookup = viewModelScope.launch {
            val first = withContext(Dispatchers.IO) {
                val mine = Graph.library.filter { com.musichub.app.core.Recommend.artistKey(it.artist) == com.musichub.app.core.Recommend.artistKey(seed) }
                mine.randomOrNull()?.let { lib -> Track(title = lib.title, artist = lib.artist, album = lib.album,
                    category = lib.category, subcategory = lib.subcategory, source = "Library") }
                    ?: runCatching {
                        val id = brain.artistId(seed) ?: return@runCatching null
                        brain.topOf(id, 5).randomOrNull()?.let { brain.toTrack(it, "") }
                    }.getOrNull()
            }
            if (first == null) messages.tryEmit("Couldn't find songs by $seed right now.")
            else radio.startSeeded(first, artistsToLean, label)
        }
    }

    fun playMix(mix: com.musichub.app.core.Mix) = playArtistRadio(mix.seed, mix.artists, "Home › Daily Mix ${mix.number}")

    /** "Jump back in": play it from your library, or fetch it again. */
    fun replay(e: PlayEntry) {
        val lib = e.libUri?.let { u -> Graph.library.firstOrNull { it.uri == u } } ?: Graph.findInLibrary(e.artist, e.title)
        if (lib != null) play(listOf(lib), from = "Home › Jump back in")
        else playTrack(Track(title = e.title, artist = e.artist, album = e.album, artworkUrl = e.artworkUrl, thumbUrl = e.artworkUrl,
            duration = e.duration, sourceUrl = e.pageUrl, source = if (e.pageUrl.isEmpty()) "" else "Web"), from = "Home › Jump back in")
    }

    // ------------------------------------------------------------------ lyrics
    private val lyricsCache = HashMap<String, com.musichub.app.core.Lyrics>()

    suspend fun lyrics(artist: String, title: String, durationSec: Double): com.musichub.app.core.Lyrics {
        val key = SongMatch.songKey(artist, title)
        lyricsCache[key]?.let { return it }
        val l = withContext(Dispatchers.IO) { runCatching { com.musichub.app.core.LyricsSource.fetch(artist, title, durationSec) }.getOrNull() }
            ?: return com.musichub.app.core.Lyrics.NONE          // network problem: try again next time
        lyricsCache[key] = l
        return l
    }

    fun keep(mediaId: String, cloud: Boolean, favorite: Boolean = false) {
        keepChoice.value = null
        if (mediaId in keeping.value) return
        keeping.update { it + mediaId }
        viewModelScope.launch {
            try {
                val saved = radio.keep(mediaId, cloud)
                if (favorite) playlists.setFavorite(saved.uri.toString(), true)
                messages.tryEmit((if (favorite) "★ Added to Favorites · " else "") + "Saved to ${saved.displayPath}")
                rescan()
            } catch (e: Throwable) {
                messages.tryEmit("Couldn't save it: ${friendly(e)}")
            } finally {
                keeping.update { it - mediaId }
            }
        }
    }

    // ================================================================== library
    fun rescan() {
        val token = ++scanToken
        scanning.value = true
        viewModelScope.launch {
            val s = settings.value
            val list = withContext(Dispatchers.IO) {
                val phone = runCatching { PhoneLibrary.scan(ctx) }.getOrDefault(emptyList())
                val cloud = runCatching { CloudLibrary.scan(ctx, s) }.getOrDefault(emptyList())
                (phone + cloud).sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
            }
            if (token == scanToken) {
                _tracks.value = list
                Graph.setLibrary(list)
                scanning.value = false
                refreshHome()
            }
        }
    }

    /** Play library / playlist songs (no radio). */
    /** [from]: where it's playing from (null = each song's library folder, e.g. "Library › Hip-Hop › Rap"). */
    fun play(list: List<LibTrack>, index: Int = 0, shuffle: Boolean = false, from: String? = null) {
        if (list.isEmpty()) return
        lookup?.cancel()
        radio.stop()
        player.playQueue(list, if (shuffle) (list.indices).random() else index, shuffle, from)
    }

    fun playlistTracks(name: String): List<LibTrack> {
        val byUri = _tracks.value.associateBy { it.uri }
        return playlists.flow.value[name].orEmpty().mapNotNull { byUri[it] }
    }

    fun recategorize(items: List<LibTrack>, category: String, subcategory: String, retry: Boolean = false) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val s = settings.value
            val moved = mutableMapOf<String, LibTrack>()
            val failed = mutableListOf<String>()
            val needApproval = mutableListOf<LibTrack>()
            var firstApproval: NeedsUserApproval? = null
            withContext(Dispatchers.IO) {
                for (t in items) {
                    if (t.category == category && t.subcategory == subcategory) continue   // already there
                    try {
                        moved[t.uri] = if (t.location == "Phone") {
                            PhoneLibrary.move(ctx, t.uri, category, subcategory)
                            t.copy(category = category, subcategory = subcategory)
                        } else {
                            t.copy(uri = CloudLibrary.move(ctx, s, t.uri, category, subcategory),
                                   category = category, subcategory = subcategory)
                        }
                    } catch (e: NeedsUserApproval) {
                        if (retry) failed += "${t.title}: permission was not given"
                        else { needApproval += t; if (firstApproval == null) firstApproval = e }
                    } catch (e: Throwable) {
                        failed += "${t.title}: ${friendly(e)}"
                    }
                }
            }
            applyMoves(moved)
            if (moved.isNotEmpty()) messages.tryEmit("Moved ${moved.size} song${if (moved.size == 1) "" else "s"} to $category › $subcategory")
            if (failed.isNotEmpty()) messages.tryEmit("Couldn't move: " + failed.take(3).joinToString("; "))
            firstApproval?.let { first ->
                val sender = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                    MediaStore.createWriteRequest(ctx.contentResolver, needApproval.map { Uri.parse(it.uri) }).intentSender
                else first.intentSender
                approval.value = Approval(sender) { recategorize(needApproval, category, subcategory, retry = true) }
            }
        }
    }

    private fun applyMoves(moved: Map<String, LibTrack>) {
        if (moved.isEmpty()) return
        _tracks.value = _tracks.value.map { moved[it.uri] ?: it }
        playlists.replace(moved.mapValues { it.value.uri }.filter { it.key != it.value })
        radio.filesChanged(moved)
        player.replaceUris(moved)
        rescan()
    }

    fun delete(items: List<LibTrack>, retry: Boolean = false) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val s = settings.value
            val gone = mutableSetOf<String>()
            val failed = mutableListOf<String>()
            val phone = items.filter { it.location == "Phone" }
            withContext(Dispatchers.IO) {
                items.filter { it.location == "Cloud" }.forEach { t ->
                    try { CloudLibrary.delete(ctx, s, t.uri); gone += t.uri }
                    catch (e: Throwable) { failed += "${t.title}: ${friendly(e)}" }
                }
            }
            if (phone.isNotEmpty()) {
                try {
                    withContext(Dispatchers.IO) { PhoneLibrary.delete(ctx, phone.map { it.uri }) }
                    gone += phone.map { it.uri }
                } catch (e: NeedsUserApproval) {
                    if (retry) failed += "permission was not given"
                    else approval.value = Approval(e.intentSender) {
                        // Android 11+ deletes the files itself once you approve; Android 10 needs a retry
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) afterDelete(phone.map { it.uri }.toSet())
                        else delete(phone, retry = true)
                    }
                } catch (e: Throwable) { failed += friendly(e) }
            }
            afterDelete(gone)
            if (failed.isNotEmpty()) messages.tryEmit("Couldn't delete: " + failed.take(3).joinToString("; "))
        }
    }

    private fun afterDelete(uris: Set<String>) {
        if (uris.isEmpty()) return
        player.removeUris(uris)
        radio.filesChanged(emptyMap(), uris)
        playlists.removeEverywhere(uris)
        _tracks.value = _tracks.value.filter { it.uri !in uris }
        messages.tryEmit("Deleted ${uris.size} song${if (uris.size == 1) "" else "s"}")
        rescan()
    }

    // ================================================================== search
    /** Search shows a results list; an exact match (song + artist) goes first. Tap a result to play it. */
    fun startSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val token = ++searchToken
        tab.value = Tab.Search
        if (!Search.isUrl(q)) history.addSearch(q)
        ui.value = SearchUi(state = SearchState.Loading("Looking for “$q”…"), query = q)
        viewModelScope.launch {
            try {
                val (results, exact) = withContext(Dispatchers.IO) {
                    val o = search.findSmart(q)
                    when {
                        o.results.isEmpty() -> emptyList<Track>() to false
                        Search.isUrl(q) -> o.results to true
                        o.wide != null -> o.wide to false
                        // exact match: it goes on top, followed by the rest of the results
                        else -> runCatching { search.searchWide(q, o.results) }.getOrDefault(o.results) to true
                    }
                }
                if (token != searchToken) return@launch
                ui.value = if (results.isEmpty())
                    SearchUi(state = SearchState.Message("No matches found", "Try adding the artist's name, or check the spelling."), query = q)
                else SearchUi(state = SearchState.Results, query = q, results = results, topMatch = exact)
            } catch (e: Throwable) {
                if (token == searchToken) ui.value = SearchUi(state = SearchState.Message("Search failed", friendly(e)), query = q)
            }
        }
    }

    fun showMore() = ui.update { it.copy(shown = it.shown + PAGE) }

    fun addYoutube() {
        val token = searchToken
        val q = ui.value.query
        ui.update { it.copy(ytStatus = "Searching YouTube…") }
        viewModelScope.launch {
            try {
                val found = withContext(Dispatchers.IO) { search.youtubeSearch(q, 15) }
                if (token != searchToken) return@launch
                ui.update { s ->
                    val have = s.results.map { it.title.lowercase() to it.artist.lowercase() }.toSet()
                    val new = found.filter { (it.title.lowercase() to it.artist.lowercase()) !in have }
                    if (new.isEmpty()) s.copy(ytStatus = "Nothing new on YouTube.")
                    else s.copy(results = s.results + new, shown = s.results.size + new.size, ytStatus = "")
                }
            } catch (e: Throwable) {
                if (token == searchToken) ui.update { it.copy(ytStatus = friendly(e)) }
            }
        }
    }

    fun clearSearch() { ++searchToken; ui.value = SearchUi() }

    // ================================================================== settings
    fun setVolume(v: Float) { player.setVolume(v); settings.update { it.copy(volume = v) } }

    fun updateEngine(onDone: (String) -> Unit) {
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) { Engine.awaitReady(); Engine.update(ctx) }
            onDone(msg)
        }
    }

    fun tempStats(): Pair<Int, Long> = TempStore.phoneStats(ctx)

    fun clearTemp(onDone: () -> Unit) {
        viewModelScope.launch {
            val playingTemp = player.state.value.mediaId?.let { radio.items.value[it]?.temp } != null
            if (playingTemp) { messages.tryEmit("A temp song is playing. Stop it first, or Quick download it."); onDone(); return@launch }
            radio.stop()
            player.removeUris(radio.items.value.filterValues { it.temp != null }.keys)   // queued temp songs
            radio.forgetTemp()
            withContext(Dispatchers.IO) { TempStore.clear(ctx, settings.value) }
            messages.tryEmit("Temp folder emptied")
            onDone()
        }
    }
}
