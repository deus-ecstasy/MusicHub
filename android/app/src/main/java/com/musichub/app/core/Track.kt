package com.musichub.app.core

/** A song found by search (catalogue or YouTube). Identity matters (like Python's `is`),
 *  so this is a plain class, not a data class. */
class Track(
    val title: String,
    val artist: String,
    val album: String = "",
    val genre: String = "",
    val year: String = "",
    val duration: Double = 0.0,          // seconds
    val artworkUrl: String = "",
    val previewUrl: String = "",         // short catalogue clip (iTunes)
    @Volatile var sourceUrl: String = "", // page yt-dlp can download from
    val source: String = "",             // "Apple Music catalogue", "YouTube", ...
    val trackNumber: Int = 0,
    val explicit: String = "",           // iTunes: "explicit" | "cleaned" | "notExplicit" | ""
    var wantClean: Boolean = false,      // user searched for a clean/radio edit on purpose
    val channel: String = "",            // uploader (YouTube results)
    val tags: List<String> = emptyList(),
    var thumbUrl: String = "",           // small artwork for result lists
    var category: String = "",
    var subcategory: String = "",
) {
    init {
        if (category.isEmpty()) {
            val (c, s) = Categorize.categorize(genre, title, artist, tags)
            category = c; subcategory = s
        }
    }

    /** Apple's search API only returns the clean edition of explicit songs, so "cleaned" = has explicit lyrics. */
    val hasExplicitLyrics get() = explicit == "explicit" || explicit == "cleaned"
    val cataloguePreviewIsCensored get() = explicit == "cleaned" && !wantClean
    /** You picked this very page (a pasted link or a YouTube result), not a song from the catalogue. */
    val fromPage = sourceUrl.isNotEmpty()
    val display get() = if (artist.isNotEmpty()) "$artist - $title" else title

    /** A copy filed under a different Category › Subcategory. */
    fun withFolder(category: String, subcategory: String) = Track(title, artist, album, genre, year, duration,
        artworkUrl, previewUrl, sourceUrl, source, trackNumber, explicit, wantClean, channel, tags, thumbUrl,
        category, subcategory)
}
