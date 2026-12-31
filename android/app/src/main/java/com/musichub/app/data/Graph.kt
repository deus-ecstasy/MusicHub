package com.musichub.app.data

import android.app.Application
import com.musichub.app.core.Search
import com.musichub.app.core.SongMatch
import com.musichub.app.playback.Radio
import kotlinx.coroutines.CoroutineScope

/** App-wide objects, shared by the screens and the radio (which keeps going in the background). */
object Graph {
    lateinit var settings: Settings; private set
    lateinit var search: Search; private set
    lateinit var downloader: Downloader; private set
    lateinit var playlists: Playlists; private set
    lateinit var radio: Radio; private set
    lateinit var downloads: Downloads; private set
    lateinit var history: History; private set

    @Volatile var library: List<LibTrack> = emptyList(); private set
    @Volatile private var ids: List<Pair<SongMatch.Id, LibTrack>> = emptyList()

    fun init(app: Application, scope: CoroutineScope) {
        if (::settings.isInitialized) return
        settings = Settings(app)
        search = Search(Engine)
        downloader = Downloader(app, search)
        playlists = Playlists(app)
        radio = Radio(app, scope)
        downloads = Downloads(scope)
        history = History(app)
    }

    fun setLibrary(list: List<LibTrack>) {
        library = list
        ids = list.map { SongMatch.id(it.artist, it.title) to it }
    }

    /** The library copy of a song, if you already have it in your MusicHub folder (the same version:
     *  owning a remix doesn't mean you have the original). */
    fun findInLibrary(artist: String, title: String): LibTrack? {
        val want = SongMatch.id(artist, title)
        return ids.firstOrNull { SongMatch.same(it.first, want) }?.second
    }
}
