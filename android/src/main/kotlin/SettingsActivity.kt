package sigilo.keyboard

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.text.InputType
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import android.provider.Settings as Phone

/** How to turn it on, how it looks, and what it learned. */
class SettingsActivity : Activity() {
    private val settings by lazy { Settings(this) }
    private val manager by lazy { getSystemService(InputMethodManager::class.java) }
    private val dp by lazy { resources.displayMetrics.density }
    private lateinit var page: LinearLayout
    private lateinit var enable: Button
    private lateinit var choose: Button
    private lateinit var languages: LinearLayout
    private lateinit var count: TextView
    private lateinit var gifs: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Brain.load(this) { }
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val edge = (20 * dp).toInt()
        val scroll = ScrollView(this).apply { addView(page); clipToPadding = false }
        // The page goes under the buttons at the bottom, but not under the clock.
        val screen = FrameLayout(this).apply {
            addView(scroll)
            setOnApplyWindowInsetsListener { _, insets ->
                fun place(left: Int, top: Int, right: Int, bottom: Int) {
                    setPadding(0, top, 0, 0)
                    scroll.setPadding(edge + left, edge, edge + right, edge + bottom)
                }
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout()).let { place(it.left, it.top, it.right, it.bottom) }
                else place(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(screen)

        text("Sigilo", 30f, bold = true)
        text(getString(R.string.tagline), 16f)
        enable = button("") { startActivity(Intent(Phone.ACTION_INPUT_METHOD_SETTINGS)) }
        choose = button("") { manager.showInputMethodPicker() }
        showSteps()
        text(getString(R.string.warning), 14f)
        page.addView(EditText(this).apply {
            hint = getString(R.string.try_here)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (12 * dp).toInt() })

        title(R.string.languages_title)
        text(getString(R.string.languages_note), 14f)
        languages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { add(it, 4) }
        showLanguages()
        button(getString(R.string.language_add)) {
            pick(PICK) { this }
        }
        button(getString(R.string.language_get)) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.language_page)))) }

        title(R.string.gif_title)
        gifs = text("", 16f)
        text(getString(R.string.gif_note), 14f)
        button(getString(R.string.gif_add)) {
            pick(PICK_GIFS) { putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(GifProvider.MIME, "application/zip", "application/x-zip-compressed", "application/octet-stream")) }
        }
        button(getString(R.string.gif_see)) { seeGifs() }
        showGifs()

        title(R.string.writing)
        switch(R.string.number_row, settings.numberRow) { settings.numberRow = it }
        switch(R.string.vibrate, settings.vibrate) { settings.vibrate = it }
        choice(R.string.height, listOf(R.string.low, R.string.medium, R.string.tall).map(::getString), settings.height) { settings.height = it }
        choice(R.string.theme, listOf(R.string.system, R.string.light, R.string.dark).map(::getString), settings.theme) { settings.theme = it }

        title(R.string.learning)
        switch(R.string.learn, settings.learning) { Brain.setLearning(this, it) }
        text(getString(R.string.learn_note), 14f)
        button(getString(R.string.see_learned)) { showLearned() }

        title(R.string.count_title)
        count = text("", 16f)
        text(getString(R.string.count_note), 14f)
        button(getString(R.string.count_reset)) { settings.resetCount() }
        settings.watch(::showCount)

        title(R.string.about)
        text(getString(R.string.about_text, packageManager.getPackageInfo(packageName, 0).versionName), 14f)
        button(getString(R.string.see_permissions)) { startActivity(Intent(Phone.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        button(getString(R.string.see_source)) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/rskinnear/sigilo"))) }
    }

    /** Also when the list of keyboards, which is another window, closes. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) { showSteps(); showCount() }
    }

    private fun showCount() {
        fun n(v: Long) = NumberFormat.getIntegerInstance().format(v)
        count.text = if (settings.words == 0L) getString(R.string.count_none)
            else getString(R.string.count_words, n(settings.words), DateFormat.getDateInstance(DateFormat.LONG).format(Date(settings.since)), n(settings.corrected))
    }

    // Languages

    private fun showLanguages() {
        val all = Languages(this).all()
        val used = settings.languages.mapNotNull { id -> all.find { it.id == id } }.ifEmpty { all.take(1) }
        fun use(chosen: List<Known>) { settings.use(chosen); Brain.load(this) { }; showLanguages() }
        languages.removeAllViews()
        for (known in all) {
            val row = LinearLayout(this)
            row.addView(Switch(this).apply {
                text = known.name; textSize = 16f; minHeight = (48 * dp).toInt(); isChecked = known in used
                setOnCheckedChangeListener { _, on ->
                    if (on && used.size >= Languages.AT_ONCE) { say(R.string.language_many); showLanguages() }
                    else if (on) use(used + known) else if (used.size > 1) use(used - known) else showLanguages()
                }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (known.file != null) row.addView(Button(this).apply {
                text = "✕"; contentDescription = getString(R.string.language_remove, known.name)
                setOnClickListener { ask(getString(R.string.language_remove, known.name) + "?", R.string.remove) { Languages(this@SettingsActivity).remove(known); use((used - known).ifEmpty { all.take(1) }) } }
            }, LinearLayout.LayoutParams((56 * dp).toInt(), WRAP_CONTENT).apply { marginStart = (12 * dp).toInt() })
            languages.addView(row)
        }
        if (used.size > 1) choice(R.string.main_language, used.map { it.name }, 0, languages) { use(listOf(used[it]) + (used - used[it])) }
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (result != RESULT_OK) return
        if (request == PICK_GIFS) return addGifs(data?.clipData?.let { c -> List(c.itemCount) { c.getItemAt(it).uri } } ?: listOfNotNull(data?.data))
        val uri = data?.data ?: return
        say(R.string.language_reading)
        Thread {
            val added = try { Languages(this).add(uri) } catch (e: Languages.Refused) { runOnUiThread { say(e.reason) }; return@Thread }
            runOnUiThread {
                val all = Languages(this).all()
                val used = settings.languages.mapNotNull { id -> all.find { it.id == id } }
                settings.use(if (used.any { it.id == added.id } || used.size >= Languages.AT_ONCE) used else used + added)
                Brain.load(this) { }
                showLanguages()
                Toast.makeText(this, getString(R.string.language_added, added.name), Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    /** The phone's own window to choose files, opened where downloads go. It gives this app those files and no others. */
    private fun pick(request: Int, more: Intent.() -> Intent) = startActivityForResult(
        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")).more(), request)

    // GIFs

    private fun showGifs() {
        val all = Gifs.all(this)
        gifs.text = if (all.isEmpty()) getString(R.string.gif_none) else getString(R.string.gif_count, all.size, Formatter.formatShortFileSize(this, all.sumOf { it.file.length() }))
    }

    private fun addGifs(uris: List<Uri>) {
        say(R.string.gif_reading)
        Thread {
            val added = Gifs.Added()
            for (uri in uris) if (!added.full) Gifs.add(this, uri, added)
            runOnUiThread {
                showGifs()
                val parts = listOfNotNull(getString(R.string.gif_added, added.new), getString(R.string.gif_repeated, added.repeated).takeIf { added.repeated > 0 },
                    getString(R.string.gif_refused, added.refused).takeIf { added.refused > 0 }, getString(R.string.gif_full).takeIf { added.full })
                Toast.makeText(this, parts.joinToString(" · "), Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun seeGifs() {
        val all = Gifs.all(this)
        if (all.isEmpty()) return say(R.string.gif_none)
        val side = (96 * dp).toInt()
        val grid = GridView(this).apply {
            val gap = (6 * dp).toInt()
            numColumns = 3; horizontalSpacing = gap; verticalSpacing = gap; setPadding(gap * 3, gap * 2, gap * 3, 0)
            adapter = object : BaseAdapter() {
                override fun getCount() = all.size
                override fun getItem(i: Int) = all[i]
                override fun getItemId(i: Int) = i.toLong()
                override fun getView(i: Int, old: View?, parent: ViewGroup): View =
                    (old as? GifImage ?: GifView.picture(this@SettingsActivity, 0x22888888).apply { layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, side) }).also { Pictures.show(it, all[i], side) }
            }
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.gif_title).setView(grid).setPositiveButton(R.string.close, null)
            .setNegativeButton(R.string.gif_remove_all) { _, _ -> ask(getString(R.string.gif_remove_all_question), R.string.gif_remove_all) { all.forEach(Gifs::remove); showGifs() } }.show()
        grid.setOnItemClickListener { _, _, i, _ -> dialog.dismiss(); editGif(all[i]) }
    }

    private fun editGif(gif: Gif) {
        val edge = (20 * dp).toInt()
        val name = EditText(this).apply { setText(gif.name); hint = getString(R.string.gif_name); isSingleLine = true; setSelectAllOnFocus(true) }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(edge, edge, edge, 0)
            addView(GifView.picture(this@SettingsActivity, 0).apply { scaleType = ImageView.ScaleType.FIT_CENTER; Pictures.show(this, gif, (160 * dp).toInt()) }, LinearLayout.LayoutParams(MATCH_PARENT, (160 * dp).toInt()))
            addView(name)
        }
        AlertDialog.Builder(this).setView(body).setPositiveButton(R.string.save) { _, _ -> Gifs.rename(gif, name.text.toString()); seeGifs() }
            .setNegativeButton(R.string.remove) { _, _ -> Gifs.remove(gif); showGifs(); if (Gifs.all(this).isNotEmpty()) seeGifs() }.setNeutralButton(R.string.cancel) { _, _ -> seeGifs() }.show()
    }

    private fun say(id: Int) = Toast.makeText(this, id, Toast.LENGTH_LONG).show()

    private fun showSteps() {
        val enabled = manager.enabledInputMethodList.any { it.packageName == packageName }
        val chosen = Phone.Secure.getString(contentResolver, Phone.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/") == true
        fun label(id: Int, done: Boolean) = getString(id).let { if (done) getString(R.string.done, it) else it }
        enable.text = label(R.string.step_enable, enabled)
        choose.text = label(R.string.step_choose, chosen)
        choose.isEnabled = enabled
    }

    override fun onStop() {
        super.onStop()
        Brain.save(this)
    }

    private fun showLearned(): Unit = Brain.load(this) { engine ->
        val words = engine.personal.known()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.learned).setPositiveButton(R.string.close, null)
        if (words.isEmpty()) dialog.setMessage(R.string.nothing_learned)
        else dialog.setItems(words.map { "${it.first} · ${it.second}" }.toTypedArray()) { _, i ->
            ask(getString(R.string.forget_question, words[i].first), R.string.forget) { Brain.forget(this, words[i].first); showLearned() }
        }.setNegativeButton(R.string.forget_all) { _, _ -> ask(getString(R.string.forget_all_question), R.string.forget_all) { Brain.forgetAll(this) } }
        dialog.show()
    }

    private fun ask(question: String, yes: Int, act: () -> Unit) {
        AlertDialog.Builder(this).setMessage(question).setPositiveButton(yes) { _, _ -> act() }.setNegativeButton(R.string.cancel, null).show()
    }

    // Pieces of the page

    private fun add(view: View, above: Int, to: LinearLayout = page) = to.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (above * dp).toInt() })
    private fun text(s: String, size: Float, bold: Boolean = false, above: Int = 6, to: LinearLayout = page) =
        TextView(this).apply { text = s; textSize = size; if (bold) typeface = Typeface.DEFAULT_BOLD }.also { add(it, above, to) }
    private fun title(id: Int) = text(getString(id), 20f, bold = true, above = 30)
    private fun button(label: String, act: () -> Unit) = Button(this).apply { text = label; isAllCaps = false; setOnClickListener { act() } }.also { add(it, 6) }
    private fun switch(id: Int, on: Boolean, act: (Boolean) -> Unit) =
        add(Switch(this).apply { setText(id); textSize = 16f; isChecked = on; minHeight = (48 * dp).toInt(); setOnCheckedChangeListener { _, v -> act(v) } }, 4)
    private fun choice(id: Int, options: List<String>, now: Int, to: LinearLayout = page, act: (Int) -> Unit) {
        text(getString(id), 16f, above = 14, to = to)
        add(RadioGroup(this).apply {
            orientation = if (options.sumOf { it.length + 8 } > 45) RadioGroup.VERTICAL else RadioGroup.HORIZONTAL
            options.forEachIndexed { i, o -> addView(RadioButton(this@SettingsActivity).apply { text = o; this.id = i + 1; minHeight = (48 * dp).toInt(); setPadding(paddingLeft, 0, (14 * dp).toInt(), 0) }) }
            check(now + 1)
            setOnCheckedChangeListener { _, checked -> act(checked - 1) }
        }, 0, to)
    }

    private companion object { const val PICK = 1; const val PICK_GIFS = 2 }
}
