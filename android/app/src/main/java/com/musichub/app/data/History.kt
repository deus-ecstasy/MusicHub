package com.musichub.app.data

import android.content.Context
import com.musichub.app.core.SongMatch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A song you played (for Home's "Jump back in"). */
data class PlayEntry(val title: String, val artist: String, val album: String, val artworkUrl: String,
                     val libUri: String?, val time: Long,
                     val duration: Double = 0.0,        // seconds: finds the same recording again
                     val pageUrl: String = "")          // for songs that came from a link or a YouTube result

/** Recent searches and recently played songs, kept on the phone. */
class History(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("history", Context.MODE_PRIVATE)

    private val _searches = MutableStateFlow(loadSearches())
    val searches: StateFlow<List<String>> = _searches
    private val _plays = MutableStateFlow(loadPlays())
    val plays: StateFlow<List<PlayEntry>> = _plays

    private fun loadSearches(): List<String> = runCatching {
        JSONArray(p.getString("searches", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } }
    }.getOrDefault(emptyList())

    private fun loadPlays(): List<PlayEntry> = runCatching {
        JSONArray(p.getString("plays", "[]")).let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                PlayEntry(it.optString("title"), it.optString("artist"), it.optString("album"), it.optString("art"),
                    it.optString("lib").ifEmpty { null }, it.optLong("time"), it.optDouble("duration", 0.0), it.optString("url"))
            }
        }
    }.getOrDefault(emptyList())

    fun addSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val next = (listOf(q) + _searches.value.filterNot { it.equals(q, ignoreCase = true) }).take(20)
        _searches.value = next
        p.edit().putString("searches", JSONArray(next).toString()).apply()
    }

    fun removeSearch(query: String) {
        val next = _searches.value - query
        _searches.value = next
        p.edit().putString("searches", JSONArray(next).toString()).apply()
    }

    fun clearSearches() { _searches.value = emptyList(); p.edit().remove("searches").apply() }

    fun addPlay(e: PlayEntry) {
        if (e.title.isEmpty()) return
        val id = SongMatch.id(e.artist, e.title)
        val next = (listOf(e) + _plays.value.filterNot {
            (it.artist == e.artist && it.title == e.title) || SongMatch.same(SongMatch.id(it.artist, it.title), id)
        }).take(20)
        _plays.value = next
        val arr = JSONArray()
        next.forEach {
            arr.put(JSONObject().put("title", it.title).put("artist", it.artist).put("album", it.album)
                .put("art", it.artworkUrl).put("lib", it.libUri ?: "").put("time", it.time)
                .put("duration", it.duration).put("url", it.pageUrl))
        }
        p.edit().putString("plays", arr.toString()).apply()
    }
}
