package sigilo.keyboard

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.UserManager
import android.provider.OpenableColumns
import sigilo.engine.finds
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** [name] is only for looking for it: the app that gets the picture doesn't get it. */
class Gif(val id: String, val name: String, val file: File)

/**
 * The GIFs someone added, each one a file named "id name.gif", where the id comes from what is in it. The last ones used
 * go first, and that is all that is known about their use.
 */
object Gifs {
    class Added(var new: Int = 0, var repeated: Int = 0, var refused: Int = 0, var full: Boolean = false)

    private const val MAX_FILE = 20L shl 20
    private const val MAX_AT_ONCE = 1000
    private const val MAX_SIDE = 2048
    private const val ROOM = 200L shl 20 // to leave free on the phone

    // Unlike the languages, they are personal, so they can't be read until the phone is unlocked.
    private fun folder(context: Context) = File(context.filesDir, "gifs")

    fun all(context: Context, search: String = ""): List<Gif> {
        if (!context.getSystemService(UserManager::class.java).isUserUnlocked) return emptyList()
        return (folder(context).listFiles() ?: return emptyList()).mapNotNull { f -> of(f)?.let { it to f.lastModified() } }
            .filter { finds(it.first.name, search) }.sortedByDescending { it.second }.map { it.first }
    }
    fun find(context: Context, id: String) = folder(context).listFiles()?.firstNotNullOfOrNull { f -> of(f)?.takeIf { it.id == id } }

    private fun of(file: File): Gif? = FILE.matchEntire(file.name)?.let { Gif(it.groupValues[1], it.groupValues[2], file) }

    fun used(gif: Gif) { gif.file.setLastModified(System.currentTimeMillis()) }
    fun remove(gif: Gif) { gif.file.delete() }
    fun rename(gif: Gif, name: String) { gif.file.renameTo(File(gif.file.parentFile, "${gif.id} ${clean(name)}.gif")) }

    /** From "cats/happy-dance.gif", "cats happy dance": the folders of a ZIP help to find what is in them. */
    private fun clean(path: String) =
        path.map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ").take(60).trim().ifEmpty { "gif" }

    /** Copies a GIF, or the ones in a ZIP. Takes a while. */
    fun add(context: Context, uri: Uri, added: Added) {
        val folder = folder(context).apply { mkdirs() }
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: ""
        try {
            val stream = context.contentResolver.openInputStream(uri)?.buffered() ?: throw FileNotFoundException()
            stream.use {
                stream.mark(8)
                val zipped = stream.read() == 'P'.code && stream.read() == 'K'.code
                stream.reset()
                if (!zipped) return keep(folder, stream, name, added)
                val zip = ZipInputStream(stream)
                var seen = 0
                while (!added.full) {
                    val entry = zip.nextEntry ?: break
                    // Macs put in a second, hidden copy of each file.
                    if (!entry.name.endsWith(".gif", true) || entry.name.startsWith("__MACOSX")) continue
                    if (++seen > MAX_AT_ONCE) { added.full = true; break }
                    keep(folder, zip, entry.name, added)
                }
                if (seen == 0) added.refused++
            }
        } catch (e: IOException) { added.refused++ } catch (e: SecurityException) { added.refused++ } catch (e: IllegalArgumentException) { added.refused++ }
    }

    private fun keep(folder: File, stream: InputStream, path: String, added: Added) {
        if (folder.usableSpace < ROOM) { added.full = true; return }
        val fresh = File(folder, "new")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val piece = ByteArray(1 shl 16)
            val head = ByteArray(10)
            var size = 0L
            fresh.outputStream().use { out ->
                while (size <= MAX_FILE) {
                    val n = stream.read(piece)
                    if (n < 0) break
                    for (i in 0 until n) { if (size + i >= head.size) break; head[(size + i).toInt()] = piece[i] }
                    digest.update(piece, 0, n); out.write(piece, 0, n); size += n
                }
            }
            if (size > MAX_FILE || !isGif(head)) { added.refused++; return }
            val id = digest.digest().take(8).joinToString("") { "%02x".format(it) }
            if (folder.list()?.any { it.startsWith("$id ") } == true) { added.repeated++; return }
            if (fresh.renameTo(File(folder, "$id ${clean(path.removeSuffix(".gif").removeSuffix(".GIF"))}.gif"))) added.new++ else added.refused++
        } finally { fresh.delete() }
    }

    /** By how it starts, and with a size that can be shown: one that says it is enormous would take all the memory. */
    private fun isGif(head: ByteArray): Boolean {
        fun side(at: Int) = (head[at].toInt() and 255) or ((head[at + 1].toInt() and 255) shl 8)
        return head.copyOf(6).decodeToString() in listOf("GIF87a", "GIF89a") && side(6) in 1..MAX_SIDE && side(8) in 1..MAX_SIDE
    }

    private val FILE = Regex("([0-9a-f]{16}) (.+)\\.gif")
}

/**
 * How the app being written in gets the picture. No other app can open this: Android lets that one read the GIF it was
 * sent, and no other. It isn't told what the file was called.
 */
class GifProvider : ContentProvider() {
    private fun gif(uri: Uri) = Gifs.find(context!!, uri.lastPathSegment ?: "") ?: throw FileNotFoundException()

    override fun onCreate() = true
    override fun getType(uri: Uri) = MIME
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("only to read")
        return ParcelFileDescriptor.open(gif(uri).file, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, columns: Array<String>?, where: String?, values: Array<String>?, order: String?): Cursor {
        val asked = (columns ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }
        return MatrixCursor(asked.toTypedArray()).apply { addRow(asked.map { if (it == OpenableColumns.SIZE) gif(uri).file.length() else "image.gif" }) }
    }
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0

    companion object {
        const val MIME = "image/gif"
        fun uri(context: Context, gif: Gif): Uri = Uri.parse("content://${context.packageName}.gifs/${gif.id}")
    }
}
