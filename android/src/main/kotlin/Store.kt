package sigilo.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import sigilo.engine.Engine
import sigilo.engine.Language
import sigilo.engine.Layout
import java.io.File
import java.util.concurrent.Executors

/** The settings. They say nothing about what is written, so they can be read before the phone is unlocked. */
class Settings(context: Context) {
    private val prefs = context.createDeviceProtectedStorageContext().getSharedPreferences("settings", Context.MODE_PRIVATE)
    var english by Flag("english", false)
    var numberRow by Flag("numberRow", false)
    var vibrate by Flag("vibrate", true)
    /** Off until the person turns it on. */
    var learning by Flag("learning", false)
    var height by Number("height", 1)
    var theme by Number("theme", 0)
    val layout get() = if (english) Layout.ENGLISH else Layout.SPANISH

    /** Changes when the keyboard has to be drawn again. */
    val look get() = listOf(english, numberRow, height, theme)

    private inner class Flag(val key: String, val default: Boolean) {
        operator fun getValue(o: Any?, p: Any?) = prefs.getBoolean(key, default)
        operator fun setValue(o: Any?, p: Any?, v: Boolean) = prefs.edit().putBoolean(key, v).apply()
    }
    private inner class Number(val key: String, val default: Int) {
        operator fun getValue(o: Any?, p: Any?) = prefs.getInt(key, default)
        operator fun setValue(o: Any?, p: Any?, v: Int) = prefs.edit().putInt(key, v).apply()
    }
}

/** The engine, shared by the keyboard and the settings screen, and the file where it keeps what it learned. */
object Brain {
    private val main = Handler(Looper.getMainLooper())
    private val background = Executors.newSingleThreadExecutor()
    private var english: Boolean? = null
    private var restored = false
    private var saved = "" to ""
    private val waiting = ArrayList<(Engine) -> Unit>()
    var engine: Engine? = null
        private set
    /** The last emojis used. Written down only when learning is on. */
    val emojis = ArrayList<String>()

    /** Reads the dictionaries out of the way, which takes a moment, and then calls [ready] on the main thread. */
    fun load(context: Context, ready: (Engine) -> Unit) {
        val app = context.applicationContext
        val settings = Settings(app)
        if (english == settings.english) {
            engine?.let { restore(app); ready(it) } ?: waiting.add(ready)
            return
        }
        engine?.let { save(app) }
        val wanted = settings.english
        english = wanted
        engine = null
        waiting.add(ready)
        background.execute {
            val languages = (if (wanted) listOf("en", "es") else listOf("es", "en")).map { Language(it, app.read("$it.words.txt"), app.read("$it.pairs.txt")) }
            val made = Engine(settings.layout, languages)
            main.post {
                if (english != wanted) return@post
                engine = made
                restored = false
                restore(app)
                waiting.toList().also { waiting.clear() }.forEach { it(made) }
            }
        }
    }

    private fun Context.read(name: String) = assets.open(name).bufferedReader().use { it.readText() }

    // What was learned is in storage that is only readable once the phone was unlocked.
    private fun learned(app: Context) = File(app.filesDir, "learned.tsv")
    private fun recent(app: Context) = File(app.filesDir, "emojis.txt")

    private fun restore(app: Context) {
        val engine = engine ?: return
        if (restored || !app.getSystemService(UserManager::class.java).isUserUnlocked) return
        restored = true
        engine.personal.enabled = Settings(app).learning
        engine.restore(learned(app).takeIf { it.exists() }?.readText() ?: "")
        if (emojis.isEmpty()) recent(app).takeIf { it.exists() }?.readLines()?.let(emojis::addAll)
        saved = known(engine)
    }

    fun setLearning(context: Context, on: Boolean) {
        Settings(context).learning = on
        engine?.personal?.enabled = on
    }

    private fun known(engine: Engine) = engine.personal.export() to emojis.joinToString("\n")

    /** Writes down what is new. */
    fun save(context: Context) {
        val engine = engine ?: return
        if (restored && engine.personal.enabled && known(engine) != saved) write(context)
    }

    private fun replace(file: File, text: String) {
        val fresh = File(file.path + ".new")
        fresh.writeText(text)
        fresh.renameTo(file)
    }

    fun forget(context: Context, word: String) { engine?.personal?.forget(word); write(context) }
    fun forgetAll(context: Context) { engine?.personal?.clear(); emojis.clear(); write(context) }

    /** Called straight after forgetting too, when learning may be off. */
    private fun write(context: Context) {
        val app = context.applicationContext
        val (words, pictures) = known(engine ?: return).also { saved = it }
        background.execute { replace(learned(app), words); replace(recent(app), pictures) }
    }

    fun usedEmoji(emoji: String) {
        emojis.remove(emoji)
        emojis.add(0, emoji)
        while (emojis.size > 40) emojis.removeAt(emojis.size - 1)
    }
}
