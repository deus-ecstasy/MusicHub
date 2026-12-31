package com.musichub.app.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File

/** A song in the temp folder (downloaded for instant play, not kept yet). */
data class TempFile(val uri: Uri, val location: String, val name: String)

/**
 * The temp folder: songs that were played instantly but not kept with Quick download.
 *  - Phone: MusicHub's own app folder (other music apps and the Library don't see it).
 *  - Cloud: a "MusicHub Temp" folder next to MusicHub in your cloud folder.
 * It's emptied when you stop listening (app closed, nothing playing) and on the next start.
 */
object TempStore {
    const val CLOUD_FOLDER = "MusicHub Temp"

    fun useCloud(s: SettingsValues) = s.tempLocation == "cloud" && s.hasCloud

    fun phoneDir(ctx: Context): File = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "temp").apply { mkdirs() }

    private fun cloudDir(ctx: Context, s: SettingsValues, create: Boolean): DocumentFile? {
        val base = CloudLibrary.base(ctx, s) ?: return null
        return base.findFile(CLOUD_FOLDER)?.takeIf { it.isDirectory } ?: if (create) base.createDirectory(CLOUD_FOLDER) else null
    }

    /** Move a freshly downloaded file into the temp folder. */
    fun save(ctx: Context, s: SettingsValues, file: File, name: String): TempFile {
        if (useCloud(s)) {
            val dir = cloudDir(ctx, s, create = true)
                ?: throw java.io.IOException("Your cloud folder isn't available. Pick it again in Settings.")
            val unique = CloudLibrary.uniqueName(dir, name)
            val doc = dir.createFile("application/octet-stream", unique)
                ?: throw java.io.IOException("Couldn't create the temp file in your cloud folder.")
            CloudLibrary.write(ctx, doc) { file.inputStream() }
            file.delete()
            return TempFile(doc.uri, "Cloud", unique)
        }
        val dir = phoneDir(ctx)
        var target = File(dir, name)
        var i = 2
        while (target.exists()) { target = File(dir, "${name.substringBeforeLast('.')} ($i).${name.substringAfterLast('.')}"); i++ }
        if (!file.renameTo(target)) { file.copyTo(target, overwrite = true); file.delete() }
        return TempFile(Uri.fromFile(target), "Phone", name)
    }

    /** Number of songs and bytes on the phone side (cloud side isn't counted: it may be slow). */
    fun phoneStats(ctx: Context): Pair<Int, Long> {
        val files = phoneDir(ctx).listFiles().orEmpty().filter { it.isFile }
        return files.size to files.sumOf { it.length() }
    }

    /** Empty the temp folder on the phone and in the cloud. */
    fun clear(ctx: Context, s: SettingsValues) {
        // Unfinished downloads. First, because the cloud side can take seconds and a song you tap meanwhile
        // works in here; and not while a download with options is running, which needs its folder.
        if (Graph.downloads.jobs.value.isEmpty()) runCatching { File(ctx.cacheDir, "dl").deleteRecursively() }
        runCatching { phoneDir(ctx).listFiles()?.forEach { it.deleteRecursively() } }
        runCatching { cloudDir(ctx, s, create = false)?.delete() }
    }
}
