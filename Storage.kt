package com.yuta4k.companion.dl

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import androidx.documentfile.provider.DocumentFile
import com.yuta4k.companion.data.DownloadItem
import java.io.File
import java.io.OutputStream

/**
 * Storage abstraction. Destination is either
 *  - a folder the user picked via the Storage Access Framework (persisted tree URI; no storage permission needed), or
 *  - the app's own external "Movies" folder (no permission needed, removed on uninstall).
 */
object Storage {
    fun freeBytes(ctx: Context): Long {
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        return StatFs(dir.path).availableBytes
    }

    fun destinationLabel(ctx: Context, tree: String?): String =
        if (tree == null) "App storage (Movies folder)"
        else DocumentFile.fromTreeUri(ctx, Uri.parse(tree))?.name?.let { "Folder: $it" } ?: "Chosen folder"

    private fun sanitize(s: String) = s.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), " ").replace(Regex("\\s+"), " ").trim().take(120)

    fun fileBase(i: DownloadItem): String =
        if (i.kind == "series" && i.seriesTitle != null)
            sanitize("${i.seriesTitle} S%02dE%02d".format(i.season ?: 0, i.episode ?: 0) + (if (i.title.isNotBlank()) " - ${i.title}" else ""))
        else sanitize(i.title + (i.year?.let { " ($it)" } ?: ""))

    fun videoMime(ext: String) = when (ext.lowercase()) {
        "mkv" -> "video/x-matroska"; "mp4", "m4v" -> "video/mp4"; "avi" -> "video/x-msvideo"
        "ts" -> "video/mp2t"; "webm" -> "video/webm"; else -> "video/*"
    }

    /** Creates an empty target file; returns its URI (file:// or content://). Never overwrites an existing file. */
    fun createTarget(ctx: Context, tree: String?, name: String, mime: String): Uri? {
        if (tree != null) {
            val dir = DocumentFile.fromTreeUri(ctx, Uri.parse(tree)) ?: return null
            if (!dir.canWrite()) return null
            return dir.createFile(mime, name)?.uri
        }
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(ctx.filesDir, "movies")
        dir.mkdirs()
        var f = File(dir, name)
        var n = 1
        while (f.exists()) { f = File(dir, name.substringBeforeLast('.') + " ($n)." + name.substringAfterLast('.', "")); n++ }
        return if (f.createNewFile()) Uri.fromFile(f) else null
    }

    fun size(ctx: Context, uri: Uri): Long =
        if (uri.scheme == "file") File(uri.path!!).length() else DocumentFile.fromSingleUri(ctx, uri)?.length() ?: 0L

    fun exists(ctx: Context, uri: Uri): Boolean =
        if (uri.scheme == "file") File(uri.path!!).exists() else DocumentFile.fromSingleUri(ctx, uri)?.exists() == true

    fun openOut(ctx: Context, uri: Uri, append: Boolean): OutputStream =
        if (uri.scheme == "file") java.io.FileOutputStream(File(uri.path!!), append)
        else ctx.contentResolver.openOutputStream(uri, if (append) "wa" else "wt") ?: throw java.io.IOException("open")

    fun truncate(ctx: Context, uri: Uri) = openOut(ctx, uri, false).close()

    fun write(ctx: Context, uri: Uri, bytes: ByteArray) = openOut(ctx, uri, false).use { it.write(bytes) }

    fun delete(ctx: Context, uri: Uri) {
        runCatching {
            if (uri.scheme == "file") File(uri.path!!).delete() else DocumentFile.fromSingleUri(ctx, uri)?.delete()
        }
    }
}
