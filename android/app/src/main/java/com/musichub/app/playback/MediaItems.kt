package com.musichub.app.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.musichub.app.core.Track
import com.musichub.app.data.ArtStore
import com.musichub.app.data.LibTrack

/**
 * Player items for library songs and temp (instantly played) songs.
 * Each item carries where it's playing from (e.g. "Library › Hip-Hop › Underground",
 * "Playlists › Favorites") in the metadata's `station` field, shown above the song name.
 */
object MediaItems {
    const val SEP = " › "

    fun libraryContext(t: LibTrack) = listOf("Library", t.category, t.subcategory).filter { it.isNotEmpty() }.joinToString(SEP)

    private fun cover(ctx: Context, artist: String, title: String) =
        ArtStore.file(ctx, artist, title).takeIf { it.exists() }?.let { Uri.fromFile(it) }

    fun library(ctx: Context, t: LibTrack, context: String? = null): MediaItem = MediaItem.Builder()
        .setMediaId(t.uri)
        .setUri(Uri.parse(t.uri))
        .setMediaMetadata(MediaMetadata.Builder()
            .setTitle(t.title).setArtist(t.artist).setAlbumTitle(t.album.ifEmpty { null })
            .setGenre("${t.category} › ${t.subcategory}").setStation(context ?: libraryContext(t))
            .setArtworkUri(cover(ctx, t.artist, t.title)).build())
        .build()

    fun temp(ctx: Context, mediaId: String, uri: Uri, t: Track, context: String): MediaItem = MediaItem.Builder()
        .setMediaId(mediaId)
        .setUri(uri)
        .setMediaMetadata(MediaMetadata.Builder()
            .setTitle(t.title).setArtist(t.artist).setAlbumTitle(t.album.ifEmpty { null })
            .setGenre("${t.category} › ${t.subcategory}").setStation(context)
            .setArtworkUri(cover(ctx, t.artist, t.title)).build())
        .build()
}
