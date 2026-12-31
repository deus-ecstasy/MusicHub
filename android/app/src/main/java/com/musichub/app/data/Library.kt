package com.musichub.app.data

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile

/** A song in the library. `uri` identifies it everywhere (player queue, playlists). */
data class LibTrack(
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val category: String,
    val subcategory: String,
    val durationMs: Long,
    val added: Long,
    val location: String,     // "Phone" or "Cloud"
    val name: String,         // file name
)

val AUDIO_EXTS = setOf("mp3", "m4a", "flac", "wav", "ogg", "opus", "aac")

fun safeName(text: String, limit: Int = 120): String =
    text.replace(Regex("""[<>:"/\\|?*\u0000-\u001f]"""), "").trim(' ', '.').take(limit).ifEmpty { "Unknown" }

/** Thrown when Android needs the user's OK to change a file MusicHub didn't create
 *  (e.g. songs from before a reinstall). The UI shows the system prompt, then retries. */
class NeedsUserApproval(val intentSender: IntentSender) : Exception("Needs permission")

private fun splitName(stem: String): Pair<String, String> {
    val i = stem.indexOf(" - ")
    return if (i >= 0) stem.substring(0, i) to stem.substring(i + 3) else "" to stem
}

// ============================================================================ phone (MediaStore)
object PhoneLibrary {
    const val ROOT = "Music/MusicHub/"
    val collection: Uri get() = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    fun relPath(category: String, subcategory: String) = "$ROOT${safeName(category)}/${safeName(subcategory)}/"

    fun scan(ctx: Context): List<LibTrack> {
        val proj = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DATE_ADDED)
        val out = mutableListOf<LibTrack>()
        ctx.contentResolver.query(collection, proj, "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("$ROOT%"), null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(6) ?: continue
                val rel = c.getString(5) ?: ROOT
                val parts = rel.removePrefix(ROOT).trim('/').split('/').filter { it.isNotEmpty() }
                val category = parts.getOrNull(0) ?: "Other"
                val sub = if (parts.isEmpty()) "Uncategorized" else parts.getOrNull(1) ?: "Uncategorized"
                var title = c.getString(1).orEmpty()
                var artist = c.getString(2).orEmpty().let { if (it == "<unknown>") "" else it }
                val stem = name.substringBeforeLast('.')
                if (title.isEmpty() || title == stem) {
                    val (a, t) = splitName(stem)
                    title = t; if (artist.isEmpty()) artist = a
                }
                out += LibTrack(ContentUris.withAppendedId(collection, id).toString(), title, artist,
                    c.getString(3).orEmpty().let { if (it == "<unknown>" || it == "MusicHub" || it == sub) "" else it },
                    category, sub, c.getLong(4), c.getLong(7) * 1000, "Phone", name)
            }
        }
        return out
    }

    /** Move to Music/MusicHub/Category/Subcategory (same uri afterwards). */
    fun move(ctx: Context, uri: String, category: String, subcategory: String) {
        val values = ContentValues().apply { put(MediaStore.Audio.Media.RELATIVE_PATH, relPath(category, subcategory)) }
        guarded(ctx, listOf(Uri.parse(uri)), write = true) {
            ctx.contentResolver.update(Uri.parse(uri), values, null, null)
        }
    }

    fun delete(ctx: Context, uris: List<String>) {
        val list = uris.map { Uri.parse(it) }
        guarded(ctx, list, write = false) { list.forEach { ctx.contentResolver.delete(it, null, null) } }
    }

    /** Runs `block`; if Android refuses because the file isn't ours, asks for approval instead. */
    private fun guarded(ctx: Context, uris: List<Uri>, write: Boolean, block: () -> Unit) {
        try {
            block()
        } catch (e: SecurityException) {
            val sender = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                    (if (write) MediaStore.createWriteRequest(ctx.contentResolver, uris)
                     else MediaStore.createDeleteRequest(ctx.contentResolver, uris)).intentSender
                e is RecoverableSecurityException -> e.userAction.actionIntent.intentSender
                else -> throw e
            }
            throw NeedsUserApproval(sender)
        }
    }
}

// ============================================================================ cloud (Storage Access Framework)
object CloudLibrary {
    fun base(ctx: Context, s: SettingsValues): DocumentFile? {
        if (!s.hasCloud) return null
        return DocumentFile.fromTreeUri(ctx, Uri.parse(s.cloudTree))?.takeIf { it.canRead() }
    }

    /** The MusicHub folder inside the chosen cloud folder (created when `create`). */
    fun root(ctx: Context, s: SettingsValues, create: Boolean): DocumentFile? {
        val base = base(ctx, s) ?: return null
        val sub = s.cloudSubfolder.trim()
        if (sub.isEmpty()) return base
        return base.findFile(sub)?.takeIf { it.isDirectory } ?: if (create) base.createDirectory(sub) else null
    }

    fun dir(parent: DocumentFile, name: String): DocumentFile =
        parent.findFile(name)?.takeIf { it.isDirectory } ?: parent.createDirectory(name)
            ?: throw java.io.IOException("Couldn't create folder “$name” in your cloud folder.")

    fun scan(ctx: Context, s: SettingsValues): List<LibTrack> {
        val root = root(ctx, s, create = false) ?: return emptyList()
        val out = mutableListOf<LibTrack>()
        fun add(f: DocumentFile, cat: String, sub: String) {
            val name = f.name ?: return
            if (!f.isFile || name.substringAfterLast('.', "").lowercase() !in AUDIO_EXTS || name.startsWith(".")) return
            val (artist, title) = splitName(name.substringBeforeLast('.'))
            out += LibTrack(f.uri.toString(), title, artist, "", cat, sub, 0, f.lastModified(), "Cloud", name)
        }
        for (f in root.listFiles()) {
            if (f.isDirectory) {
                val cat = f.name ?: continue
                if (cat == TempStore.CLOUD_FOLDER) continue      // temp songs aren't in the library
                for (g in f.listFiles()) {
                    if (g.isDirectory) { val sub = g.name ?: continue; g.listFiles().forEach { add(it, cat, sub) } }
                    else add(g, cat, "Uncategorized")
                }
            } else add(f, "Other", "Uncategorized")
        }
        return out
    }

    /** Move a song into root/Category/Subcategory. Returns the new uri. */
    fun move(ctx: Context, s: SettingsValues, uri: String, category: String, subcategory: String): String {
        val root = root(ctx, s, create = true) ?: throw java.io.IOException("Your cloud folder isn't available.")
        val dest = dir(dir(root, safeName(category)), safeName(subcategory))
        val src = Uri.parse(uri)
        val file = DocumentFile.fromSingleUri(ctx, src) ?: throw java.io.IOException("File not found.")
        val name = file.name ?: "song"
        val parent = parentOf(ctx, root, src)
        if (parent != null && parent.uri == dest.uri) return uri
        // try a real move first (fast, keeps the file), fall back to copy + delete
        if (parent != null) {
            try {
                val moved = DocumentsContract.moveDocument(ctx.contentResolver, src, parent.uri, dest.uri)
                if (moved != null) { cleanup(root, parent); return moved.toString() }
            } catch (_: Exception) { }
        }
        val target = dest.createFile("application/octet-stream", uniqueName(dest, name))
            ?: throw java.io.IOException("Couldn't create the file in the new folder.")
        write(ctx, target) { ctx.contentResolver.openInputStream(src) ?: throw java.io.IOException("The song couldn't be opened.") }
        file.delete()
        parent?.let { cleanup(root, it) }
        return target.uri.toString()
    }

    /** Copy a song into the new file [target]; if that fails, no half-written file is left in the library. */
    fun write(ctx: Context, target: DocumentFile, open: () -> java.io.InputStream) {
        try {
            open().use { i -> (ctx.contentResolver.openOutputStream(target.uri)
                ?: throw java.io.IOException("Couldn't write to your cloud folder.")).use { i.copyTo(it) } }
        } catch (e: Throwable) {
            runCatching { target.delete() }
            throw e
        }
    }

    fun delete(ctx: Context, s: SettingsValues, uri: String) {
        val src = Uri.parse(uri)
        val root = root(ctx, s, create = false)
        val parent = root?.let { parentOf(ctx, it, src) }
        val file = DocumentFile.fromSingleUri(ctx, src)
        if (file != null && !file.delete() && file.exists()) throw java.io.IOException("your cloud app didn't delete it (are you offline?)")
        if (root != null && parent != null) cleanup(root, parent)
    }

    fun uniqueName(dir: DocumentFile, name: String): String {
        if (dir.findFile(name) == null) return name
        val stem = name.substringBeforeLast('.'); val ext = name.substringAfterLast('.', "")
        var i = 2
        while (true) {
            val n = if (ext.isEmpty()) "$stem ($i)" else "$stem ($i).$ext"
            if (dir.findFile(n) == null) return n
            i++
        }
    }

    /** Find the folder (within root, two levels deep) that contains the document. */
    private fun parentOf(ctx: Context, root: DocumentFile, doc: Uri): DocumentFile? {
        val id = DocumentsContract.getDocumentId(doc)
        fun contains(d: DocumentFile) = d.listFiles().any { it.isFile && DocumentsContract.getDocumentId(it.uri) == id }
        if (contains(root)) return root
        for (c in root.listFiles().filter { it.isDirectory }) {
            if (contains(c)) return c
            for (s in c.listFiles().filter { it.isDirectory }) if (contains(s)) return s
        }
        return null
    }

    /** Remove the old Subcategory / Category folders if they're now empty (never the root). */
    private fun cleanup(root: DocumentFile, folder: DocumentFile) {
        if (folder.uri == root.uri || folder.listFiles().isNotEmpty()) return
        val cat = root.listFiles().firstOrNull { c -> c.isDirectory && c.listFiles().any { it.uri == folder.uri } }
        folder.delete()
        if (cat != null && cat.uri != root.uri && cat.listFiles().isEmpty()) cat.delete()
    }
}
