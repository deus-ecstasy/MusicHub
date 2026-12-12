package com.musichub.app.data

import android.app.Application
import com.musichub.app.core.Recommend
import com.musichub.app.core.Search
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
    @Volatile private var index: Map<Pair<String, String>, LibTrack> = emptyMap()
    @Volatile private var byTitle: Map<String, List<LibTrack>> = emptyMap()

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
        index = list.associateBy { Recommend.artistKey(it.artist) to Recommend.titleKey(it.title) }
        byTitle = list.groupBy { Recommend.titleKey(it.title) }
    }

    /** The library copy of a song, if you already have it in your MusicHub folder. */
    fun findInLibrary(artist: String, title: String): LibTrack? {
        val a = Recommend.artistKey(artist)
        val t = Recommend.titleKey(title)
        if (t.isEmpty()) return null
        index[a to t]?.let { return it }
        // files named from video titles may spell the artist differently
        return byTitle[t]?.firstOrNull { lib ->
            val la = Recommend.artistKey(lib.artist)
            la.isNotEmpty() && a.isNotEmpty() && (la in com.musichub.app.core.Text.clean(artist) || a in la)
        }
    }
}
