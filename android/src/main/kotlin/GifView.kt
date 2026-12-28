package sigilo.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import sigilo.engine.Field
import sigilo.engine.Rules
import sigilo.engine.Typist
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.max

/** Where a GIF is seen. The cells of a grid change of GIF, so it knows which one it is for now. */
class GifImage(context: Context) : ImageView(context) { @Volatile var shows: String? = null }

/** Reads GIFs out of the way and puts them where they are seen, moving. Before Android 9, only their first picture. */
object Pictures {
    private val readers = Executors.newFixedThreadPool(2)

    fun show(view: GifImage, gif: Gif, side: Int) {
        if (view.shows == gif.id && view.drawable != null) return
        view.shows = gif.id
        view.contentDescription = gif.name
        view.setImageDrawable(null)
        readers.execute {
            if (view.shows != gif.id) return@execute // it was scrolled away meanwhile
            val picture = try { read(gif.file, side) } catch (e: IOException) { null } ?: return@execute
            view.post {
                if (view.shows != gif.id) return@post
                view.setImageDrawable(picture)
                if (Build.VERSION.SDK_INT >= 28) (picture as? AnimatedImageDrawable)?.start()
            }
        }
    }

    /** No bigger than it is going to be seen. */
    private fun read(file: File, side: Int): Drawable? {
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val small = side.toFloat() / minOf(info.size.width, info.size.height)
            if (small < 1) decoder.setTargetSize(max(1, (info.size.width * small).toInt()), max(1, (info.size.height * small).toInt()))
        }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, size)
        val options = BitmapFactory.Options().apply { inSampleSize = max(1, minOf(size.outWidth, size.outHeight) / side) }
        return BitmapFactory.decodeFile(file.path, options)?.let { BitmapDrawable(null, it) }
    }
}

/** The GIFs on this phone, the last used first. */
@SuppressLint("ViewConstructor")
class GifView(context: Context, private val colors: Colors, private val host: KeyboardView.Host) : LinearLayout(context) {
    private val dp = resources.displayMetrics.density
    private val search = TextView(context)
    private val clear = TextView(context)
    private val grid = GridView(context)
    private val message = TextView(context)
    private val add = TextView(context)
    private val cell = (92 * dp).toInt()
    private var shown: List<Gif> = emptyList()

    init {
        orientation = VERTICAL
        val edge = (6 * dp).toInt()
        val line = LinearLayout(context).apply { background = plate(colors.key, dp); setPadding(edge * 2, 0, 0, 0) }
        search.apply {
            textSize = 15f; gravity = Gravity.CENTER_VERTICAL; isSingleLine = true
            compoundDrawablePadding = edge
            setCompoundDrawablesWithIntrinsicBounds(context.getDrawable(R.drawable.search)!!.mutate().apply { setTint(colors.soft) }, null, null, null)
            setOnClickListener { host.searchGifs() }
        }
        clear.apply { text = "✕"; textSize = 15f; gravity = Gravity.CENTER; setTextColor(colors.soft); contentDescription = context.getString(R.string.gif_clear); setOnClickListener { open() } }
        line.addView(search, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        line.addView(clear, LayoutParams((46 * dp).toInt(), LayoutParams.MATCH_PARENT))
        addView(line, LayoutParams(LayoutParams.MATCH_PARENT, (40 * dp).toInt()).apply { setMargins(edge, edge, edge, edge) })
        grid.apply {
            numColumns = GridView.AUTO_FIT; columnWidth = (104 * dp).toInt(); stretchMode = GridView.STRETCH_COLUMN_WIDTH
            horizontalSpacing = edge; verticalSpacing = edge; setPadding(edge, 0, edge, 0)
            adapter = Cells()
            setOnItemClickListener { _, _, i, _ -> host.gif(shown[i]) }
        }
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        message.apply { textSize = 14f; gravity = Gravity.CENTER; setTextColor(colors.soft); setPadding(edge * 4, edge * 4, edge * 4, edge * 2) }
        addView(message, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        add.apply {
            text = context.getString(R.string.gif_add); textSize = 15f; gravity = Gravity.CENTER; setTextColor(colors.onAccent)
            background = plate(colors.accent, dp); setPadding(edge * 3, edge * 2, edge * 3, edge * 2); setOnClickListener { host.openSettings() }
        }
        addView(add, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
    }

    fun open(looking: String = "") {
        val takes = host.takesGifs()
        shown = if (takes) Gifs.all(context, looking) else emptyList()
        val none = takes && shown.isEmpty() && looking.isBlank()
        search.text = looking.ifBlank { context.getString(R.string.gif_search) }
        search.setTextColor(if (looking.isBlank()) colors.soft else colors.ink)
        clear.visibility = if (looking.isBlank()) View.GONE else View.VISIBLE
        (search.parent as View).visibility = if (takes && !none) View.VISIBLE else View.GONE
        grid.visibility = if (shown.isEmpty()) View.GONE else View.VISIBLE
        message.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        message.text = context.getString(if (!takes) R.string.gif_not_here else if (none) R.string.gif_none else R.string.gif_not_found)
        add.visibility = if (none) View.VISIBLE else View.GONE
        (grid.adapter as BaseAdapter).notifyDataSetChanged()
        grid.setSelection(0)
    }

    /** Lets go of the pictures. */
    fun close() {
        shown = emptyList()
        (grid.adapter as BaseAdapter).notifyDataSetChanged()
    }

    private inner class Cells : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View =
            (old as? GifImage ?: picture(context, colors.side).apply { layoutParams = ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, cell) }).also { Pictures.show(it, shown[i], cell) }
    }

    companion object {
        fun plate(color: Int, dp: Float) = GradientDrawable().apply { setColor(color); cornerRadius = 8 * dp }
        fun picture(context: Context, color: Int) = GifImage(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; background = plate(color, resources.displayMetrics.density); clipToOutline = true
        }
    }
}

/** Looking for one by its name. What is written here goes nowhere else: not to the app, and not to what was learned. */
@SuppressLint("ViewConstructor")
class GifSearch(context: Context, settings: Settings, private val colors: Colors, private val host: KeyboardView.Host) : LinearLayout(context) {
    private class Draft : Field {
        var text = ""
        private var open = 0
        override fun before(length: Int) = text.takeLast(length)
        override fun after(length: Int) = ""
        override fun compose(text: String) { this.text = this.text.dropLast(open) + text; open = text.length }
        override fun commit(text: String) { compose(text); open = 0 }
        override fun settle() { open = 0 }
        override fun reopen(length: Int) { open = length }
        override fun erase(length: Int) { text = text.dropLast(length) }
        override fun eraseOne(): Boolean { text = text.dropLast(1); return true }
    }

    private val dp = resources.displayMetrics.density
    private val draft = Draft()
    private val written = TextView(context)
    private val strip = LinearLayout(context)
    private val side = ((if (resources.configuration.screenHeightDp < 480) 52 else 92) * dp).toInt()

    init {
        orientation = VERTICAL
        setBackgroundColor(colors.panel)
        val edge = (6 * dp).toInt()
        written.apply {
            textSize = 15f; gravity = Gravity.CENTER_VERTICAL; isSingleLine = true; ellipsize = TextUtils.TruncateAt.START; setTextColor(colors.ink); setHintTextColor(colors.soft)
            hint = context.getString(R.string.gif_search); background = plate(); setPadding(edge * 2, 0, edge * 2, 0)
        }
        addView(written, LayoutParams(LayoutParams.MATCH_PARENT, (36 * dp).toInt()).apply { setMargins(edge, edge, edge, edge) })
        addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(strip) }, LayoutParams(LayoutParams.MATCH_PARENT, side))

        val typist = Typist(draft, settings.layout)
        typist.engine = Brain.engine?.takeIf { it.layout.rows == typist.layout.rows }
        typist.start(Rules(correct = false, learn = false, capitals = Rules.Capitals.NONE))
        val keys = KeyboardView(context, typist, settings, colors, object : KeyboardView.Host by host {
            override fun edit(change: () -> Unit) { change(); look() }
            override fun enter() = host.showGifs(draft.text)
            override fun showEmojis(on: Boolean) = host.showGifs(draft.text)
            override fun moveCursor(steps: Int) {}
        })
        keys.start(null, EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_ACTION_SEARCH })
        addView(keys, LayoutParams(LayoutParams.MATCH_PARENT, keys.wantedHeight))
        look()
    }

    private fun plate() = GifView.plate(colors.key, dp)

    private var before: List<String>? = null
    private fun look() {
        written.text = draft.text
        val found = Gifs.all(context, draft.text).take(AT_ONCE)
        if (found.map { it.id } == before) return
        before = found.map { it.id }
        strip.removeAllViews()
        for (gif in found) strip.addView(GifView.picture(context, colors.side).apply { Pictures.show(this, gif, side); setOnClickListener { host.gif(gif) } },
            LayoutParams(side, side).apply { marginStart = (6 * dp).toInt() })
        if (found.isEmpty()) strip.addView(TextView(context).apply { text = context.getString(R.string.gif_not_found); textSize = 14f; setTextColor(colors.soft); gravity = Gravity.CENTER_VERTICAL }, LayoutParams(LayoutParams.WRAP_CONTENT, side).apply { marginStart = (18 * dp).toInt() })
    }

    private companion object { const val AT_ONCE = 12 }
}
