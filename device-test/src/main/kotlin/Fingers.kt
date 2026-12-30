package sigilo.devicetest

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.EditText
import android.widget.LinearLayout
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** An app with one field, which each test changes. */
class Fields : Activity() {
    lateinit var field: EditText
    @Volatile var action = 0
    lateinit var web: WebView
    /** The last picture someone sent here. */
    @Volatile var got: Uri? = null

    override fun onCreate(state: Bundle?) { super.onCreate(state); show(InputType.TYPE_CLASS_TEXT, 0, "", gifs = true) }

    /** A search box as Google's and Brave's: a page in the engine of Chrome, asking for no completions. */
    fun showPage() {
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            loadDataWithBaseURL(null, "<meta name=viewport content='width=device-width'><input id=q autocomplete=off autocorrect=off autocapitalize=off style='width:90%;height:60px;font-size:24px;margin-top:80px'>", "text/html", "utf-8", null)
        }
        setContentView(web); web.requestFocus()
    }

    fun show(type: Int, options: Int, text: String, gifs: Boolean = false) {
        action = 0
        field = EditText(this).apply {
            inputType = type; imeOptions = options; textSize = 22f
            setText(text); setSelection(text.length)
            if (gifs && Build.VERSION.SDK_INT >= 31) setOnReceiveContentListener(arrayOf("image/gif")) { _, content -> got = content.clip.getItemAt(0).uri; null }
            setOnEditorActionListener { _, id, _ -> action = id; true }
        }
        setContentView(LinearLayout(this).apply { setPadding(40, 160, 40, 0); addView(field, LinearLayout.LayoutParams(-1, -2)) })
        field.requestFocus()
        field.post { getSystemService(InputMethodManager::class.java).showSoftInput(field, 0) }
    }
}

/** Uses the keyboard from outside, as a person would: fingers on the screen, and then it looks at what the app got. */
class Fingers : Instrumentation() {
    private lateinit var app: Fields
    private var failed = 0
    private val out = StringBuilder()
    private val dp get() = app.resources.displayMetrics.density
    private val wide get() = app.window.decorView.width.toFloat()
    private val unit get() = (wide - 8 * dp) / 10
    private var row = 54f
    private var top = 0f // of the letters, on the screen

    private val sentences = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    private val lower = InputType.TYPE_CLASS_TEXT
    private val many = sentences or InputType.TYPE_TEXT_FLAG_MULTI_LINE

    /** Only one of its parts, to go faster while working on it. */
    private var only: String? = null
    override fun onCreate(args: Bundle?) { super.onCreate(args); only = args?.getString("only"); start() }

    override fun onStart() {
        try { run() } catch (e: Throwable) { failed++; out.append("FAIL stopped: ").append(e.stackTraceToString()).append('\n') }
        finish(if (failed == 0) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply { putString("stream", "\n$out${if (failed == 0) "ALL OK" else "$failed FAILED"}\n") })
    }

    private fun run() {
        uiAutomation.serviceInfo = uiAutomation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        app = startActivitySync(Intent(targetContext, Fields::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as Fields
        app.getExternalFilesDir(null)?.listFiles()?.forEach { it.delete() } // the pictures of another time
        // The first time it has to read its dictionaries.
        check("the dictionaries are read", waitFor(20000) { open(lower); type("hols "); text() == "hola " }, true)

        val parts = mapOf("writing" to ::writing, "browsers" to ::browsers, "gifs" to ::gifs, "languages" to ::languages)
        for ((name, part) in parts) if (only == null || only == name) part()
    }

    private fun writing() {
        open(sentences); type("hols mumdo "); check("corrects taps", text(), "Hola mundo ")
        open(sentences); swipe("hola"); picture("swiped"); swipe("mundo"); check("reads swipes", text(), "Hola mundo")
        type("⌫"); check("takes back a swipe", text(), "Hola")
        open(lower); swipe("the"); swipe("house"); check("reads English too", text(), "the house")
        open(lower); type("tengi "); type("⌫"); check("gives back what was typed", text(), "tengi ")
        open(lower); type("medellin "); check("puts accents and capitals", text(), "Medellín ")
        open(lower, text = "calle "); type("⌫⌫⌫ma "); check("goes on with a word already there", text(), "calma ")
        open(lower); together("casa"); type(" "); check("overlapping fingers", text(), "casa ")
        open(lower); letter('a', 600); check("a held key", text(), "á")
        open(lower); type("ni"); letter('n', 600); type("o "); check("ñ is under n too", text(), "niño ")
        open(lower); letter('c', 600); check("ç is under c", text(), "ç")
        open(lower); type("hola?"); check("signs", text(), "hola?")
        open(lower, text = "hola mundo bien casa"); at(9.25f, 2.5f, 3500); check("holding erase", text(), "")
        open(many); type("hola\nmundo "); check("a new line", text(), "Hola\nMundo ")
        open(lower, text = "abcdef"); drag(3.8f, 3.5f, -1.4f); type("x"); check("the space bar moves the cursor", text(), "abcxdef")
        open(lower, text = "casa"); select(2); type("x"); check("the middle of a word", text(), "caxsa")
        open(lower); type("mumd"); select(0); type("a"); check("moving away while writing", text(), "amumd")

        open(lower); type("hola"); at(3f, 3.5f); SystemClock.sleep(500); picture("emojis"); at(0.5f, 0.3f); at(0.5f, 3.6f); SystemClock.sleep(200)
        check("an emoji", text().startsWith("hola ") && text().length > 6, true)
        type("⌫"); check("erases a whole emoji", text(), "hola ")

        val secret = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        open(secret); type("hols mumdo"); picture("password"); check("a password stays as typed", text(), "hols mumdo")
        open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI); type("sigilo.io"); check("an address stays as typed", text(), "sigilo.io")
        open(InputType.TYPE_CLASS_NUMBER); at(1.3f, 0.5f); at(3.9f, 1.5f); picture("numbers"); check("a number", text(), "15")
        open(InputType.TYPE_CLASS_PHONE); at(3.9f, 3.5f, 600); at(1.3f, 0.5f); check("a phone number", text(), "+1")
        open(lower, EditorInfo.IME_ACTION_SEARCH); type("casa"); at(9.2f, 3.5f); SystemClock.sleep(200)
        check("the search key", "${text()} ${app.action}", "casa ${EditorInfo.IME_ACTION_SEARCH}")

        open(lower); type("parce "); at(5f, -0.4f); SystemClock.sleep(150); check("the bar offers something after any word", text().length > 6, true)
        open(secret); type("ab"); at(5f, -0.4f); SystemClock.sleep(150); check("the bar offers nothing in a password", text(), "ab")
        open(lower or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); picture("quiet")

        open(sentences); val times = ArrayList<Long>()
        for (c in "manana vamos a hacer mercado ") times.add(timed { if (c == ' ') at(5.5f, 3.5f, 20, 0) else letter(c, 20, 0) })
        SystemClock.sleep(200); check("a sentence", text(), "Mañana vamos a hacer mercado ")
        out.append("ms from lifting the finger to the text changing, ${times.size} taps: middle ${times.sorted()[times.size / 2]}, worst ${times.max()}\n")
        picture("sentence")

        runOnMainSync { app.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        SystemClock.sleep(2500); row = 42f
        open(sentences); type("hols "); swipe("mundo"); picture("landscape"); check("lying down", text(), "Hola mundo")
        runOnMainSync { app.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        SystemClock.sleep(2500); row = 54f

    }

    private fun browsers() {
        open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        type("hols"); check("an address bar is not corrected", text(), "hols")
        at(5f, -0.4f); SystemClock.sleep(150); check("but it offers words", text() != "hols", true)
        runOnMainSync { app.showPage() }; SystemClock.sleep(2500)
        touch(wide / 2, 118 * dp, 60, 1500); measure()
        type("hols mumdo "); picture("web"); check("a search box in a page is not corrected", page(), "hols mumdo ")
        swipe("casa"); check("it can be swiped in", page(), "hols mumdo casa")
        type(" "); at(5f, -0.4f); SystemClock.sleep(300); check("and it offers words", page().length > 17, true)
    }
    private fun page(): String {
        SystemClock.sleep(300); val got = LinkedBlockingQueue<String>()
        runOnMainSync { app.web.evaluateJavascript("document.getElementById('q').value") { got.put(it) } }
        return got.poll(5, TimeUnit.SECONDS)?.trim('"') ?: "nothing"
    }

    /** Adds a ZIP of GIFs, sends one, looks for another by its name, and tries to read one that wasn't sent. */
    private fun gifs() {
        open(lower); at(3f, 3.5f); SystemClock.sleep(500); press("GIF", exact = true); picture("gifs-not-here")
        check("a field that takes no GIFs says so", find("take GIFs from a keyboard") != null, true)
        settings()
        check("adds the GIFs of a ZIP", pick("gifs.zip", "Add GIFs or a ZIP") { find("3 GIFs") != null }, true)
        back()
        open(lower, gifs = true); at(3f, 3.5f); SystemClock.sleep(500); press("GIF", exact = true); SystemClock.sleep(800); picture("gifs")
        check("shows them by name", listOf("gatos feliz cumpleaños", "gatos dormido", "perro corriendo").all { find(it, exact = true) != null }, true)
        tap("perro corriendo"); check("sends one", received(), "image/gif image.gif 48x48")
        val sent = app.got!!
        press("Search by name"); SystemClock.sleep(900); measure(140f)
        type("gatos cum"); SystemClock.sleep(600); picture("gifs-search")
        check("finds by name", listOf("gatos feliz cumpleaños", "gatos dormido", "perro corriendo").count { find(it, exact = true) != null }, 1)
        check("what is looked for isn't written in the app", text(), "")
        tap("gatos feliz cumpleaños"); check("sends it from the search", received(), "image/gif image.gif 60x60")
        type("\n"); SystemClock.sleep(600); tap("gatos feliz cumpleaños"); check("sends the one found", received(), "image/gif image.gif 60x60")
        val other = sent.buildUpon().path(sent.lastPathSegment!!.reversed()).build()
        val closed = try { app.contentResolver.openInputStream(other)?.close(); "open" } catch (e: SecurityException) { "closed" } catch (e: Exception) { e.toString() }
        check("a GIF that wasn't sent is closed to the app", closed, "closed")
        open(lower); type("hola "); check("and it goes back to writing", text(), "hola ")
    }
    private fun received(): String {
        waitFor(3000) { app.got != null }; val uri = app.got ?: return "nothing"
        val name = app.contentResolver.query(uri, null, null, null, null)!!.use { it.moveToFirst(); it.getString(it.getColumnIndexOrThrow("_display_name")) }
        val head = app.contentResolver.openInputStream(uri)!!.use { it.readNBytes(10) }
        app.got.also { SystemClock.sleep(200) }
        return "${app.contentResolver.getType(uri)} $name ${head[6]}x${head[8]}".also { if (head.copyOf(6).decodeToString() != "GIF89a") return "not a GIF" }
    }
    /** With a finger, and not as a screen reader would. */
    private fun tap(label: String) {
        app.got = null
        val box = Rect().also { (find(label, exact = true) ?: throw IllegalStateException("no «$label» on the screen")).getBoundsInScreen(it) }
        touch(box.exactCenterX(), box.exactCenterY(), 60, 400)
    }

    /** Adds German from a file with the phone's own file window, makes it the main one, writes, and takes it away. */
    private fun languages() {
        settings()
        check("counts the words", waitFor(3000) { find("words written since")?.text?.matches(Regex("(?s)[1-9].* words written since .*")) == true }, true)
        find("words written since")?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id); picture("totals")
        check("adds a language", pick("de.sigilo") { find("Deutsch") != null }, true)
        check("and one from a plain list", pick("it_500.txt") { find("Italiano") != null }, true)
        press("Remove Italiano"); press("Remove", exact = true)
        pick("license.txt") { find("Add a language from a file") != null }; SystemClock.sleep(1500)
        check("not one from any text", nodes().count { it.contentDescription?.startsWith("Remove ") == true }, 1)
        press("Deutsch", among = "android.widget.RadioButton"); SystemClock.sleep(1500); picture("languages")
        back()
        check("reads the new language", waitFor(15000) { open(sentences); german("schöbe "); text() == "Schöne " }, true)
        german("grüse "); check("corrects in the new language", text(), "Schöne Grüße "); picture("german")
        open(lower); at(7.5f * 10 / 11, 2.5f, 600); check("ñ is under n when it has no key", text(), "ñ"); picture("german-corners")
        open(lower); at(5.5f * 10 / 11, 0.5f, 600); check("the numbers stay in their place", text(), "6")
        settings(); press("Remove Deutsch"); SystemClock.sleep(500); press("Remove", exact = true); SystemClock.sleep(1500)
        check("takes it away", find("Deutsch") == null, true)
        back()
        check("and goes on in the others", waitFor(15000) { open(sentences); type("hols mumdo "); text() == "Hola mundo " }, true)
        // Without ñ in the middle row, only the other two rows stay where they were.
        settings(); press("English", among = "android.widget.RadioButton"); SystemClock.sleep(500); back()
        check("changes the main language", waitFor(15000) { open(lower); type("porwue "); text() == "porque " }, true); picture("english-corners")
        open(lower); type("ni"); letter('n', 600); type("o "); check("ñ is under n in English", text(), "niño ")
        settings(); press("Español", among = "android.widget.RadioButton"); SystemClock.sleep(500); back()
    }

    // Another app's screen, read as a screen reader does

    /** Chooses a file in the phone's own window, which takes a moment to listen to fingers after showing its files. */
    private fun pick(file: String, button: String = "Add a language from a file", done: () -> Boolean): Boolean {
        press(button)
        return waitFor(20000) { find(file, exact = true)?.let { n -> Rect().also(n::getBoundsInScreen).let { touch(it.exactCenterX(), it.exactCenterY(), 60, 1500) } }; done() }
    }
    private fun settings() {
        app.startActivity(Intent().setClassName("io.github.rskinnear.sigilo", "sigilo.keyboard.SettingsActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitFor(8000) { find("Add a language from a file") != null }
    }
    private fun back() {
        uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        waitFor(6000) { app.hasWindowFocus() }; SystemClock.sleep(300)
    }
    /** What is on the screen, the keyboard's window included. */
    private fun nodes() = uiAutomation.windows.asSequence().flatMap { nodes(it.root) }
    private fun nodes(of: AccessibilityNodeInfo?): Sequence<AccessibilityNodeInfo> = sequence {
        if (of != null) { yield(of); for (i in 0 until of.childCount) yieldAll(nodes(of.getChild(i))) }
    }
    private fun find(label: String, among: String? = null, exact: Boolean = false) = nodes().firstOrNull { n ->
        (among == null || n.className == among) && listOf(n.text, n.contentDescription).any { it != null && if (exact) it.toString().equals(label, true) else label in it }
    }
    private fun press(label: String, among: String? = null, exact: Boolean = false) {
        var node = find(label, among, exact) ?: throw IllegalStateException("no «$label» on the screen")
        while (!node.isClickable) node = node.parent ?: break
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK); SystemClock.sleep(400)
    }
    /** German keys: eleven to a row, and z where y was. */
    private fun german(keys: String) {
        val rows = listOf("qwertzuiopü" to 0f, "asdfghjklöä" to 0f, "yxcvbnm" to 2f)
        for (c in keys) if (c == ' ') at(5.5f, 3.5f) else {
            val r = rows.indexOfFirst { c in it.first }
            at((rows[r].second + rows[r].first.indexOf(c) + 0.5f) * 10 / 11, r + 0.5f)
        }
    }

    // Looking

    private fun check(what: String, got: Any, want: Any) {
        val ok = got == want
        if (!ok) { failed++; picture("failed-$failed") }
        out.append(if (ok) "ok   $what\n" else "FAIL $what: got «$got», wanted «$want»\n")
    }
    private fun text(): String { waitForIdleSync(); SystemClock.sleep(80); var t = ""; runOnMainSync { t = app.field.text.toString() }; return t }
    private fun waitFor(limit: Long, ready: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + limit
        while (SystemClock.uptimeMillis() < end) { if (ready()) return true; SystemClock.sleep(300) }
        return false
    }
    private fun picture(name: String) {
        SystemClock.sleep(250)
        File(app.getExternalFilesDir(null), "$name.png").outputStream().use { uiAutomation.takeScreenshot()?.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun open(type: Int, options: Int = 0, text: String = "", gifs: Boolean = false) {
        runOnMainSync { app.show(type, options, text, gifs) }
        waitFor(6000) { var up = false; runOnMainSync { up = app.window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true }; up }
        SystemClock.sleep(350); measure()
    }
    /** Finds the letters. [above] is what there is over the keyboard's own bar. */
    private fun measure(above: Float = 0f) {
        runOnMainSync {
            val view = app.window.decorView
            val at = IntArray(2).also(view::getLocationOnScreen)
            val ime = view.rootWindowInsets.getInsets(WindowInsets.Type.ime()).bottom
            top = at[1] + view.height - ime + (above + 46) * dp
        }
    }
    private fun select(at: Int) { runOnMainSync { app.field.setSelection(at) }; SystemClock.sleep(150) }

    // Fingers. Places are in key widths and rows from the first letter's corner.

    private fun x(u: Float) = 4 * dp + u * unit
    private fun y(r: Float) = top + r * row * dp
    private fun place(c: Char): Pair<Float, Float> {
        val rows = listOf("qwertyuiop" to 0f, "asdfghjklñ" to 0f, "zxcvbnm" to 1.5f)
        val r = rows.indexOfFirst { c in it.first }
        return rows[r].let { (keys, from) -> from + keys.indexOf(c) + 0.5f } to r + 0.5f
    }
    private fun type(keys: String) {
        for (c in keys) when (c) {
            ' ' -> at(5.5f, 3.5f)
            '⌫' -> at(9.25f, 2.5f)
            '\n' -> at(9.25f, 3.5f)
            '.' -> at(8f, 3.5f)
            '?' -> at(8f, 3.5f, 600)
            else -> letter(c)
        }
    }
    private fun letter(c: Char, hold: Long = 25, after: Long = 25) = place(c).let { (u, r) -> at(u, r, hold, after) }
    private fun at(u: Float, r: Float, hold: Long = 25, after: Long = 25) = touch(x(u), y(r), hold, after)
    private fun touch(px: Float, py: Float, hold: Long = 25, after: Long = 25) {
        val t = SystemClock.uptimeMillis()
        send(t, MotionEvent.ACTION_DOWN, listOf(px to py)); SystemClock.sleep(hold)
        send(t, MotionEvent.ACTION_UP, listOf(px to py)); SystemClock.sleep(after)
    }
    private fun drag(u: Float, r: Float, by: Float) {
        val t = SystemClock.uptimeMillis()
        send(t, MotionEvent.ACTION_DOWN, listOf(x(u + 2) to y(r)))
        for (i in 1..20) { SystemClock.sleep(12); send(t, MotionEvent.ACTION_MOVE, listOf(x(u + 2 + by * i / 20) to y(r))) }
        send(t, MotionEvent.ACTION_UP, listOf(x(u + 2 + by) to y(r))); SystemClock.sleep(300)
    }
    private fun swipe(word: String) {
        val keys = word.map(::place)
        val path = ArrayList<Pair<Float, Float>>()
        for ((a, b) in keys.zipWithNext()) for (i in 0 until 12) path.add(x(a.first + (b.first - a.first) * i / 12) to y(a.second + (b.second - a.second) * i / 12))
        path.add(x(keys.last().first) to y(keys.last().second))
        val t = SystemClock.uptimeMillis()
        path.forEachIndexed { i, p -> send(t, if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_MOVE, listOf(p)); SystemClock.sleep(8) }
        send(t, MotionEvent.ACTION_UP, listOf(path.last())); SystemClock.sleep(150)
    }
    /** Each finger lands before the last one leaves. */
    private fun together(word: String) = word.map(::place).map { (u, r) -> x(u) to y(r) }.zipWithNext().forEachIndexed { i, (a, b) ->
        if (i % 2 == 1) return@forEachIndexed
        val t = SystemClock.uptimeMillis()
        send(t, MotionEvent.ACTION_DOWN, listOf(a)); SystemClock.sleep(20)
        send(t, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(a, b)); SystemClock.sleep(20)
        send(t, MotionEvent.ACTION_POINTER_UP, listOf(a, b)); SystemClock.sleep(10)
        send(t, MotionEvent.ACTION_UP, listOf(b), 1); SystemClock.sleep(20)
    }
    private fun timed(act: () -> Unit): Long {
        var before = ""; runOnMainSync { before = app.field.text.toString() }
        act()
        val t = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() - t < 1000) { var now = ""; runOnMainSync { now = app.field.text.toString() }; if (now != before) break; SystemClock.sleep(1) }
        return abs(SystemClock.uptimeMillis() - t)
    }
    private fun send(start: Long, action: Int, points: List<Pair<Float, Float>>, firstId: Int = 0) {
        val ids = Array(points.size) { MotionEvent.PointerProperties().apply { id = firstId + it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(points.size) { MotionEvent.PointerCoords().apply { x = points[it].first; y = points[it].second; pressure = 1f; size = 1f } }
        val e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, points.size, ids, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        uiAutomation.injectInputEvent(e, true)
        e.recycle()
    }
}
