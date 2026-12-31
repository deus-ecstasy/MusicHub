package com.musichub.app.core

import org.json.JSONObject

data class RelatedArtist(val name: String, val picture: String)

data class ArtistPage(
    val name: String,
    val picture: String,
    val fans: Int,
    val top: List<Candidate>,          // popular songs
    val related: List<RelatedArtist>,  // fans also like
    val genre: String = "",            // Deezer's songs don't have one, and it decides the folder
)

/** A "Daily Mix": a radio seeded by one of your top artists, with similar artists mixed in. */
data class Mix(val number: Int, val seed: String, val artists: List<String>, val picture: String)

/** Artist pages and mixes, from Deezer's public API. */
class Artists(private val brain: RadioBrain, private val search: Search) {
    private fun json(path: String, params: Map<String, String> = emptyMap()) =
        JSONObject(Search.httpGet("https://api.deezer.com$path", params))

    fun page(name: String): ArtistPage? {
        val id = brain.artistId(name) ?: return null
        val info = json("/artist/$id")
        val top = runCatching { brain.topOf(id, 10) }.getOrDefault(emptyList())
        val related = runCatching {
            val arr = json("/artist/$id/related", mapOf("limit" to "10")).optJSONArray("data")
            if (arr == null) emptyList() else (0 until arr.length()).map { arr.getJSONObject(it) }
                .map { RelatedArtist(it.optString("name"), it.optString("picture_medium")) }
        }.getOrDefault(emptyList())
        return ArtistPage(info.optString("name").ifEmpty { name }, info.optString("picture_xl").ifEmpty { info.optString("picture_big") },
            info.optInt("nb_fan"), top, related, top.firstOrNull()?.let { search.lookup(it.artist, it.title, it.duration).genre }.orEmpty())
    }

    /** Up to [n] mixes, one per top artist. */
    fun mixes(topArtists: List<String>, n: Int = 4): List<Mix> = topArtists.take(n).mapIndexedNotNull { i, seed ->
        runCatching {
            val id = brain.artistId(seed) ?: return@runCatching Mix(i + 1, seed, listOf(seed), "")
            val info = json("/artist/$id")
            val arr = json("/artist/$id/related", mapOf("limit" to "3")).optJSONArray("data")
            val names = if (arr == null) emptyList() else (0 until arr.length()).map { arr.getJSONObject(it).optString("name") }
            Mix(i + 1, seed, listOf(info.optString("name").ifEmpty { seed }) + names, info.optString("picture_medium"))
        }.getOrNull()
    }
}
