package sigilo.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import sigilo.engine.Engine
import sigilo.engine.Layout
import sigilo.engine.Typist
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** The settings. They say nothing about what is written, so they can be read before the phone is unlocked. */
class Settings(context: Context) {
    private val prefs = context.createDeviceProtectedStorageContext().getSharedPreferences("settings", Context.MODE_PRIVATE)
    var numberRow by Flag("numberRow", false)
    var vibrate by Flag("vibrate", true)
    /** Off until the person turns it on. */
    var learning by Flag("learning", false)
    var height by Number("height", 1)
    var theme by Number("theme", 0)

    /** The ones in use. The first one is the main one: it decides the keys and wins the ties. */
    val languages: List<String> get() = prefs.getString("languages", null)?.split(',') ?: if (prefs.getBoolean("english", false)) listOf("en", "es") else listOf("es", "en")
    private val rows get() = prefs.getString("rows", null) ?: Layout.usual(languages[0])
    val layout get() = Layout.of(rows)
    /** What the space bar says. */
    val spaceBar: String get() = prefs.getString("spaceBar", null) ?: if (languages[0] == "en") "english · español" else "español · english"

    fun use(chosen: List<Known>) {
        val names = chosen.joinToString(" · ") { it.name.lowercase() }
        prefs.edit().putString("languages", chosen.joinToString(",") { it.id }).putString("rows", chosen[0].rows)
            .putString("spaceBar", if (names.length > 26) chosen.joinToString(" · ") { it.id.removePrefix("+").takeWhile(Char::isLetter).take(3) } else names)
            .putInt("languagesTime", prefs.getInt("languagesTime", 0) + 1).apply()
    }
    /** Changes with every choice, also when a file was replaced by a newer one of the same language. */
    val languagesTime get() = prefs.getInt("languagesTime", 0)

    // Just two totals, to show them in the settings.
    val words get() = prefs.getLong("words", 0)
    val corrected get() = prefs.getLong("corrected", 0)
    val since get() = prefs.getLong("since", 0)
    fun count(tally: Typist.Tally) {
        if (tally.words == 0 && tally.corrected == 0) return
        val e = prefs.edit().putLong("words", maxOf(0, words + tally.words)).putLong("corrected", maxOf(0, corrected + tally.corrected))
        if (since == 0L) e.putLong("since", System.currentTimeMillis())
        e.apply()
    }
    fun resetCount() = prefs.edit().remove("words").remove("corrected").remove("since").apply()

    /** Changes when the keyboard has to be drawn again. */
    val look get() = listOf(languages, languagesTime, numberRow, height, theme)

    private var watcher: SharedPreferences.OnSharedPreferenceChangeListener? = null // the phone only holds it weakly
    fun watch(act: () -> Unit) {
        watcher = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> act() }.also(prefs::registerOnSharedPreferenceChangeListener)
    }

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
    private var loaded: Int? = null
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
        val wanted = settings.languagesTime
        if (loaded == wanted) {
            engine?.let { restore(app); ready(it) } ?: waiting.add(ready)
            return
        }
        engine?.let { save(app) }
        loaded = wanted
        engine = null
        waiting.add(ready)
        background.execute {
            val files = Languages(app)
            // One thread each: until this ends there is nothing to suggest.
            val threads = Executors.newFixedThreadPool(Languages.AT_ONCE)
            val languages = settings.languages.map { id -> threads.submit(Callable { files.read(id) }) }.mapNotNull { it.get() }
            threads.shutdown()
            val made = Engine(settings.layout, languages.ifEmpty { listOfNotNull(files.read("es")) })
            main.post {
                if (loaded != wanted) return@post
                engine = made
                restored = false
                restore(app)
                waiting.toList().also { waiting.clear() }.forEach { it(made) }
            }
        }
    }

    // What was learned is in storage that is only readable once the phone was unlocked.
    private fun learned(app: Context) = File(app.filesDir, "learned.tsv")
    private fun recent(app: Context) = File(app.filesDir, "emojis.txt")

    private fun restore(app: Context) {
        val engine = engine ?: return
        if (restored || !app.getSystemService(UserManager::class.java).isUserUnlocked) return
        restored = true
        engine.personal.enabled = Settings(app).learning
        val written = learned(app).takeIf { it.exists() }?.readText() ?: ""
        engine.restore(written)
        if (emojis.isEmpty()) recent(app).takeIf { it.exists() }?.readLines()?.let(emojis::addAll)
        saved = written to emojis.joinToString("\n") // what an older version wrote and this one wouldn't goes with the next save
    }

    fun setLearning(context: Context, on: Boolean) {
        Settings(context).learning = on
        engine?.personal?.enabled = on
    }

    private fun known(engine: Engine) = engine.export() to emojis.joinToString("\n")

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
