package com.musichub.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class AudioFormat(val key: String, val label: String, val ext: String, val lossy: Boolean, val codec: String)

val AUDIO_FORMATS = listOf(
    AudioFormat("mp3", "MP3 – plays everywhere", "mp3", true, "mp3"),
    AudioFormat("m4a", "M4A / AAC – Apple-friendly, small", "m4a", true, "m4a"),
    AudioFormat("flac", "FLAC – lossless, large files", "flac", false, "flac"),
    AudioFormat("wav", "WAV – uncompressed, very large", "wav", false, "wav"),
    AudioFormat("ogg", "OGG Vorbis – open format", "ogg", true, "vorbis"),
    AudioFormat("opus", "OPUS – best quality per MB", "opus", true, "opus"),
)
val BITRATES = listOf("320", "256", "192", "128")
fun audioFormat(key: String) = AUDIO_FORMATS.firstOrNull { it.key == key } ?: AUDIO_FORMATS[0]

/** Rough size of a 3½-minute song in this format, for the "songs downloaded ahead" hint. */
fun estimatedSongMb(format: String, bitrate: String): Int = when (format) {
    "flac" -> 25
    "wav" -> 37
    else -> ((bitrate.toIntOrNull() ?: 320) * 210 / 8 / 1024.0).toInt().coerceAtLeast(1)
}

data class SettingsValues(
    val cloudTree: String = "",            // SAF tree URI of the cloud folder ("" = not set up)
    val cloudName: String = "",            // shown to the user, e.g. "OneDrive › Music"
    val cloudSubfolder: String = "MusicHub",
    val defaultDestination: String = "ask", // ask | phone | cloud
    val defaultFormat: String = "mp3",
    val defaultBitrate: String = "320",
    val previewSeconds: Int = 30,
    val autoplayPreview: Boolean = true,   // (old confirm screen; no longer used)
    val tempLocation: String = "phone",    // phone | cloud – where instantly played songs are downloaded
    val radioAhead: Int = 2,               // songs the radio keeps downloaded ahead (1–5)
    val volume: Float = 1f,
    val theme: String = "dark",            // dark | light | system
) {
    val hasCloud get() = cloudTree.isNotEmpty()
}

class Settings(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<SettingsValues> = _flow
    val value get() = _flow.value

    private fun load() = SettingsValues(
        cloudTree = p.getString("cloud_tree", "")!!,
        cloudName = p.getString("cloud_name", "")!!,
        cloudSubfolder = p.getString("cloud_subfolder", "MusicHub")!!,
        defaultDestination = p.getString("default_destination", "ask")!!,
        defaultFormat = p.getString("default_format", "mp3")!!,
        defaultBitrate = p.getString("default_bitrate", "320")!!,
        previewSeconds = p.getInt("preview_seconds", 30),
        autoplayPreview = p.getBoolean("autoplay_preview", true),
        tempLocation = p.getString("temp_location", "phone")!!,
        radioAhead = p.getInt("radio_ahead", 2).coerceIn(1, 5),
        volume = p.getFloat("volume", 1f),
        theme = p.getString("theme", "dark")!!,
    )

    fun update(block: (SettingsValues) -> SettingsValues) {
        val v = block(_flow.value)
        p.edit()
            .putString("cloud_tree", v.cloudTree).putString("cloud_name", v.cloudName)
            .putString("cloud_subfolder", v.cloudSubfolder)
            .putString("default_destination", v.defaultDestination)
            .putString("default_format", v.defaultFormat).putString("default_bitrate", v.defaultBitrate)
            .putInt("preview_seconds", v.previewSeconds).putFloat("volume", v.volume)
            .putBoolean("autoplay_preview", v.autoplayPreview)
            .putString("temp_location", v.tempLocation)
            .putInt("radio_ahead", v.radioAhead.coerceIn(1, 5))
            .putString("theme", v.theme)
            .apply()
        _flow.value = v
    }
}
