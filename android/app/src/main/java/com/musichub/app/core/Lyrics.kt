package com.musichub.app.core

import org.json.JSONArray
import org.json.JSONObject

/** One line of synced lyrics. */
data class LyricLine(val timeMs: Long, val text: String)

/** Lyrics for a song: synced (time-stamped lines) when available, else plain text. */
data class Lyrics(val synced: List<LyricLine>, val plain: String) {
    val isEmpty get() = synced.isEmpty() && plain.isBlank()

    /** Index of the line being sung at [positionMs] (-1 before the first line). */
    fun lineAt(positionMs: Long): Int {
        var lo = 0; var hi = synced.lastIndex; var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (synced[mid].timeMs <= positionMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    companion object {
        val NONE = Lyrics(emptyList(), "")
        private val TAG = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

        /** Parse LRC text ("[01:02.34] words"); lines with several time tags are repeated. */
        fun parseLrc(lrc: String): List<LyricLine> {
            val out = mutableListOf<LyricLine>()
            for (raw in lrc.lines()) {
                val tags = TAG.findAll(raw).toList()
                if (tags.isEmpty()) continue
                val text = raw.substring(tags.last().range.last + 1).trim()
                for (m in tags) {
                    val (mm, ss, frac) = m.destructured
                    val fracMs = when (frac.length) { 0 -> 0; 1 -> frac.toInt() * 100; 2 -> frac.toInt() * 10; else -> frac.take(3).toInt() }
                    out += LyricLine(mm.toLong() * 60_000 + ss.toLong() * 1000 + fracMs, text)
                }
            }
            return out.sortedBy { it.timeMs }
        }
    }
}

/** Free synced lyrics from LRCLIB (lrclib.net). */
object LyricsSource {
    private const val API = "https://lrclib.net/api"

    private fun fromJson(o: JSONObject) = Lyrics(Lyrics.parseLrc(o.optString("syncedLyrics").takeIf { it != "null" }.orEmpty()),
        o.optString("plainLyrics").takeIf { it != "null" }.orEmpty())

    /** Throws when LRCLIB can't be reached, so that isn't remembered as "no lyrics". */
    fun fetch(artist: String, title: String, durationSec: Double = 0.0): Lyrics {
        val a = Recommend.mainArtist(artist)
        val t = Text.stripFeat(title).replace(Regex("""(?i)\s+(ft|feat)\.?\s.*$"""), "")
            .replace(Regex("""\s*[(\[].*?[)\]]"""), "").trim()
        if (t.isEmpty()) return Lyrics.NONE
        // 1. exact lookup
        runCatching {
            val params = mutableMapOf("artist_name" to a, "track_name" to t)
            if (durationSec > 0) params["duration"] = durationSec.toInt().toString()
            val l = fromJson(JSONObject(Search.httpGet("$API/get", params)))
            if (!l.isEmpty) return l
        }
        // 2. search, keeping only real matches (same title and artist), synced lyrics first
        val arr = JSONArray(Search.httpGet("$API/search", mapOf("artist_name" to a, "track_name" to t)))
        val tk = Recommend.titleKey(t); val ak = Recommend.artistKey(a)
        val matches = (0 until arr.length()).map { arr.getJSONObject(it) }.filter { o ->
            Recommend.titleKey(o.optString("trackName")) == tk &&
                (ak in Text.clean(o.optString("artistName")) || Recommend.artistKey(o.optString("artistName")) == ak)
        }.sortedWith(compareBy({ it.optString("syncedLyrics").let { s -> s.isEmpty() || s == "null" } },
            { if (durationSec > 0) Math.abs(it.optDouble("duration", 0.0) - durationSec) else 0.0 }))
        return matches.firstOrNull()?.let(::fromJson) ?: Lyrics.NONE
    }
}
