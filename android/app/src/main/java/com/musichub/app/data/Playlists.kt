package com.musichub.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Playlists: name -> list of song uris, saved as JSON in the app's private storage. */
class Playlists(ctx: Context) {
    private val file = File(ctx.filesDir, "playlists.json")
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<Map<String, List<String>>> = _flow
    val names get() = _flow.value.keys.toList()

    private fun load(): Map<String, List<String>> = try {
        val o = JSONObject(file.readText())
        o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } } }
            .toMap(LinkedHashMap())
    } catch (_: Exception) { linkedMapOf() }

    private fun save(data: Map<String, List<String>>) {
        val o = JSONObject()
        data.forEach { (k, v) -> o.put(k, JSONArray(v)) }
        file.writeText(o.toString(2))
        _flow.value = data
    }

    fun create(name: String): Boolean {
        if (name.isBlank() || name in _flow.value) return false
        save(_flow.value + (name to emptyList())); return true
    }

    fun rename(old: String, new: String): Boolean {
        if (new.isBlank() || new in _flow.value || old !in _flow.value) return false
        save(_flow.value.entries.associateTo(LinkedHashMap()) { (k, v) -> (if (k == old) new else k) to v }); return true
    }

    fun delete(name: String) = save(_flow.value - name)

    fun add(name: String, uris: List<String>) {
        val cur = _flow.value[name].orEmpty()
        save(_flow.value + (name to (cur + uris.filter { it !in cur })))
    }

    fun remove(name: String, uris: List<String>) {
        val drop = uris.toSet()
        _flow.value[name]?.let { save(_flow.value + (name to it.filter { u -> u !in drop })) }
    }

    /** Point entries at songs that were moved (cloud moves change the uri). */
    fun replace(mapping: Map<String, String>) {
        if (mapping.isEmpty()) return
        val next = _flow.value.mapValuesTo(LinkedHashMap()) { (_, v) -> v.map { mapping[it] ?: it } }
        if (next != _flow.value) save(next)
    }

    // ----------------------------------------------------------------- Favorites (the star)
    fun isFavorite(uri: String?) = uri != null && uri in _flow.value[FAVORITES].orEmpty()

    fun setFavorite(uri: String, on: Boolean) {
        if (on) { if (FAVORITES !in _flow.value) create(FAVORITES); add(FAVORITES, listOf(uri)) }
        else remove(FAVORITES, listOf(uri))
    }

    companion object { const val FAVORITES = "Favorites" }

    fun removeEverywhere(uris: Collection<String>) {
        val drop = uris.toSet()
        val next = _flow.value.mapValuesTo(LinkedHashMap()) { (_, v) -> v.filter { it !in drop } }
        if (next != _flow.value) save(next)
    }
}
