package sigilo.keyboard

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import sigilo.engine.Language
import sigilo.engine.Layout
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A language that can be turned on: one of the two that come with the app, or one from a file. */
class Known(val id: String, val name: String, val rows: String, val file: File?)

/**
 * The languages on this phone. A file can be a .sigilo one, made by tools/build_data.py (a zip with language.txt,
 * words.txt and pairs.txt), or a plain list of words. Either can come from anywhere, so it is read whole and checked
 * before it is kept.
 */
class Languages(context: Context) {
    class Refused(val reason: Int) : Exception()

    private val app = context.applicationContext
    // Not secret, and needed before the phone is unlocked.
    private val folder = File(app.createDeviceProtectedStorageContext().filesDir, "languages")

    fun all(): List<Known> = BUILT_IN + (folder.listFiles()?.filter { it.extension == "sigilo" }?.sorted()?.mapNotNull { f ->
        try { f.inputStream().use { open(it, true) }.let { Known("+${f.nameWithoutExtension}", it.name, it.rows, f) } } catch (e: Exception) { null }
    } ?: emptyList())

    fun read(id: String): Language? = try {
        if (id.startsWith("+")) File(folder, "${id.drop(1)}.sigilo").inputStream().use { open(it) }.let { Language(it.code, it.words, it.pairs) }
        else Language(id, asset("$id.words.txt"), asset("$id.pairs.txt"))
    } catch (e: Exception) { null }

    private fun asset(name: String) = app.assets.open(name).use { it.readBytes() }.decodeToString()

    /** Reads a file someone chose, and keeps it if it is a language. Takes a moment. */
    fun add(uri: Uri): Known {
        val file = try { app.contentResolver.openInputStream(uri)?.use { it.upTo(MAX_FILE) } } catch (e: java.io.IOException) { null } ?: throw Refused(R.string.language_bad)
        val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: ""
        val content = try {
            if (file.size > 3 && file[0] == 'P'.code.toByte() && file[1] == 'K'.code.toByte()) open(file.inputStream()) else list(name, file.decodeToString())
        } catch (e: Exception) { throw Refused(R.string.language_bad) }
        val language = try { Language(content.code, content.words, content.pairs) } catch (e: IllegalArgumentException) { throw Refused(R.string.language_bad) }
        if (Layout.of(content.rows).reach(language) < 0.5f) throw Refused(R.string.language_letters)
        folder.mkdirs()
        val fresh = File(folder, "${content.file}.new")
        ZipOutputStream(fresh.outputStream().buffered()).use { zip ->
            for ((entry, text) in listOf("language.txt" to content.about(), "words.txt" to content.words, "pairs.txt" to content.pairs)) {
                zip.putNextEntry(ZipEntry(entry)); zip.write(text.encodeToByteArray()); zip.closeEntry()
            }
        }
        val kept = File(folder, "${content.file}.sigilo")
        if (!fresh.renameTo(kept)) throw Refused(R.string.language_bad)
        return Known("+${content.file}", content.name, content.rows, kept)
    }

    fun remove(known: Known) { known.file?.delete() }

    private class Content(val code: String, val name: String, val rows: String, val credits: String, val file: String, val words: String, val pairs: String) {
        fun about() = "format=1\ncode=$code\nname=$name\nrows=$rows\ncredits=$credits\n"
    }

    /** With [about], only what it says of itself. */
    private fun open(stream: InputStream, about: Boolean = false): Content {
        val parts = HashMap<String, String>()
        ZipInputStream(stream).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name !in PARTS) continue
                parts[entry.name] = (zip.upTo(MAX_PART) ?: throw IllegalArgumentException("too big")).decodeToString()
                if (about && entry.name == PARTS[0]) break
            }
        }
        val says = (parts[PARTS[0]] ?: throw IllegalArgumentException("not a language")).lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=').trim() }
        val code = says["code"] ?: ""
        val rows = says["rows"] ?: ""
        require(says["format"] == "1" && CODE.matches(code))
        Layout.of(rows)
        val name = says["name"]?.filter { it.isLetterOrDigit() || it in " ()-'" }?.trim()?.take(30)?.ifEmpty { null } ?: code
        return Content(code, name, rows, says["credits"]?.take(2000) ?: "", code.lowercase(), parts[PARTS[1]] ?: "", parts[PARTS[2]] ?: "")
    }

    /** A plain list says nothing of itself, except in its name: "de_50k.txt" is German. */
    private fun list(fileName: String, text: String): Content {
        val base = fileName.substringBeforeLast('.').lowercase()
        val code = base.split('_', '-', '.', ' ').first().takeIf { it in ISO } ?: "xx"
        val language = Language.fromList(code, text)
        val name = if (code == "xx") base.take(30) else Locale.forLanguageTag(code).let { l -> l.getDisplayLanguage(l).replaceFirstChar { it.titlecase(l) } }
        val words = buildString { for (i in language.words.indices) append(language.words[i]).append(' ').append((language.costOf(i) * 100).toInt()).append('\n') }
        return Content(code, name.ifEmpty { "?" }, Layout.usual(code), "", base.filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(30).ifEmpty { "list" }, words, "")
    }

    /** Null if there is more than [limit]: a small zip can grow without end. */
    private fun InputStream.upTo(limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val piece = ByteArray(1 shl 16)
        while (true) {
            val n = read(piece)
            if (n < 0) return out.toByteArray()
            out.write(piece, 0, n)
            if (out.size() > limit) return null
        }
    }

    companion object {
        /** More at once would take memory, and they would start to get in each other's way. */
        const val AT_ONCE = 3
        private const val MAX_FILE = 24 shl 20
        private const val MAX_PART = 16 shl 20
        private val PARTS = listOf("language.txt", "words.txt", "pairs.txt")
        private val CODE = Regex("[a-z]{2,3}(-[A-Za-z]{2,4})?")
        private val ISO = Locale.getISOLanguages().toSet()
        val BUILT_IN = listOf(Known("es", "Español", Layout.usual("es"), null), Known("en", "English", Layout.usual("en"), null))
    }
}
