package sigilo.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import kotlin.math.max

/** The emojis, by groups. Held down, the ones that have skin tones offer them. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class EmojiView(context: Context, private val colors: Colors, private val high: Int, private val host: KeyboardView.Host) : LinearLayout(context) {
    private val dp = resources.displayMetrics.density
    private val tabs = LinearLayout(context)
    private val grid = GridView(context)
    private var shown: List<List<String>> = emptyList()
    private var groups: List<List<List<String>>> = emptyList()

    init {
        orientation = VERTICAL
        setBackgroundColor(colors.panel)
        val button = (46 * dp).toInt()
        addView(tabs, LayoutParams(LayoutParams.MATCH_PARENT, button))
        grid.numColumns = GridView.AUTO_FIT
        grid.columnWidth = (44 * dp).toInt()
        grid.adapter = Cells()
        grid.setOnItemClickListener { _, _, i, _ -> host.emoji(shown[i][0]) }
        grid.setOnItemLongClickListener { _, cell, i, _ -> if (shown[i].size > 1) tones(cell, shown[i]); true }
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        val bottom = LinearLayout(context)
        bottom.addView(cell("abc", 16f).apply { setOnClickListener { host.showEmojis(false) } }, LayoutParams((64 * dp).toInt(), button))
        bottom.addView(View(context), LayoutParams(0, button, 1f))
        bottom.addView(eraser(), LayoutParams((64 * dp).toInt(), button))
        addView(bottom)
    }

    fun open() {
        if (groups.isEmpty()) load()
        show(if (Brain.emojis.isEmpty()) 1 else 0)
    }

    private fun load() {
        val pen = Paint()
        val lists = ArrayList<ArrayList<List<String>>>()
        context.assets.open("emoji.txt").bufferedReader().forEachLine { line ->
            // Newer ones than the phone knows would be empty boxes.
            if (line.startsWith("# ")) lists.add(ArrayList()) else line.split(' ').let { if (pen.hasGlyph(it[0])) lists.last().add(it) }
        }
        groups = lists
        tabs.removeAllViews()
        (listOf("🕘") + lists.map { it.first()[0] }).forEachIndexed { i, sign ->
            tabs.addView(cell(sign, 19f).apply { setOnClickListener { show(i) } }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
    }

    private fun show(group: Int) {
        shown = if (group == 0) Brain.emojis.map { listOf(it) } else groups[group - 1]
        for (i in 0 until tabs.childCount) tabs.getChildAt(i).background = if (i == group) plate(colors.side) else null
        (grid.adapter as BaseAdapter).notifyDataSetChanged()
        grid.setSelection(0)
    }

    private fun plate(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = 8 * dp }

    private fun cell(text: String, size: Float) = TextView(context).apply {
        this.text = text; textSize = size; gravity = Gravity.CENTER; setTextColor(colors.ink)
    }

    private fun tones(anchor: View, all: List<String>) {
        val row = LinearLayout(context).apply { background = plate(colors.key) }
        val popup = PopupWindow(row, LayoutParams.WRAP_CONTENT, (52 * dp).toInt()).apply { elevation = 8 * dp; isOutsideTouchable = true } // never focusable: that would close the keyboard
        for (e in all) row.addView(cell(e, 26f).apply { setOnClickListener { host.emoji(e); popup.dismiss() } }, LayoutParams((46 * dp).toInt(), LayoutParams.MATCH_PARENT))
        popup.showAsDropDown(anchor, 0, -anchor.height - (56 * dp).toInt())
    }

    private fun eraser() = ImageView(context).apply {
        setImageDrawable(context.getDrawable(R.drawable.erase)!!.mutate().apply { setTint(colors.ink) })
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(R.string.key_erase)
        var since = 0L
        val again = object : Runnable {
            override fun run() { host.eraseEmoji(); postDelayed(this, max(35, 90 - (SystemClock.uptimeMillis() - since) / 25)) }
        }
        setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { since = SystemClock.uptimeMillis(); host.eraseEmoji(); postDelayed(again, KeyboardView.HOLD_ERASE) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(again)
            }
            true
        }
    }

    private inner class Cells : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View =
            (old as? TextView ?: cell("", 26f).apply { layoutParams = ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, (46 * dp).toInt()) }).apply { text = shown[i][0] }
    }
}
