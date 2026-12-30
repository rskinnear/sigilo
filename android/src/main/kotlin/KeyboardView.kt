package sigilo.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import sigilo.engine.Layout
import sigilo.engine.Shift
import sigilo.engine.Typist
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class Colors(val light: Boolean, val panel: Int, val key: Int, val side: Int, val ink: Int, val soft: Int, val accent: Int, val onAccent: Int) {
    companion object {
        private const val O = 0xFF shl 24
        private val LIGHT = Colors(true, O or 0xe3e8e4, O or 0xffffff, O or 0xcdd6d0, O or 0x17211d, O or 0x55635c, O or 0x1f5c4d, O or 0xffffff)
        private val DARK = Colors(false, O or 0x1a211e, O or 0x2c3632, O or 0x212a26, O or 0xedf2ef, O or 0x9dada5, O or 0x7cc9b3, O or 0x0d1a16)
        fun of(context: Context, theme: Int): Colors {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            return if (theme == 2 || (theme == 0 && night)) DARK else LIGHT
        }
    }
}

/** Fields for numbers get big ones. */
enum class Pad(val side: String, val last: String) { NUMBER("-+", ".0,"), PHONE("-+", "*0#"), DATE("-/", ":0.") }

/** Draws the keys and turns fingers into what [Typist] understands. */
@SuppressLint("ViewConstructor")
class KeyboardView(
    context: Context, private val typist: Typist, private val settings: Settings, private val colors: Colors, private val host: Host,
) : View(context) {
    interface Host {
        fun edit(change: () -> Unit)
        fun enter()
        fun moveCursor(steps: Int)
        fun pickKeyboard()
        fun openSettings()
        fun showEmojis(on: Boolean)
        fun emoji(text: String)
        fun eraseEmoji()
        /** Whether the app being written in takes them. */
        fun takesGifs(): Boolean
        fun gif(gif: Gif)
        fun searchGifs()
        fun showGifs(looking: String)
    }

    private enum class Kind { LETTER, SIGN, SHIFT, ERASE, MODE, EMOJI, SPACE, ENTER }
    private class Key(val kind: Kind, val label: String, val box: RectF, val hint: String = "")

    private val layout = typist.layout
    private val dp = resources.displayMetrics.density
    private val flat = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val bar = 46 * dp
    private val row = dp * if (flat) 42 else intArrayOf(48, 54, 62)[settings.height]
    private val numberRow = settings.numberRow
    private val spaceBar = settings.spaceBar
    private val numbers = if (numberRow) row * 0.84f else 0f
    private val side = 4 * dp
    private val gap = 3 * dp
    private val top = bar + numbers
    val wantedHeight = (top + row * 4 + 6 * dp).toInt()

    private var unit = 1f // the width of a letter
    private var tenth = 1f // and of the keys that are always ten to a row
    private var silence = 0
    private var page = 0 // 0 for letters, or the page of signs
    private var pad: Pad? = null
    private var keys: List<Key> = emptyList()
    private var offer = Typist.Offer(emptyList(), -1)
    private var enterIcon = R.drawable.enter
    private val fingers = LinkedHashMap<Int, Finger>()
    private var more: More? = null
    private var shiftAt = 0L
    private var spaceAt = 0L

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 6 * dp; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        color = colors.accent; alpha = 178
    }
    private val trail = Path()
    private val box = RectF()
    private val icons = HashMap<Int, Drawable>()
    private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

    // Keys

    fun start(pad: Pad?, info: EditorInfo) {
        letGo()
        this.pad = pad
        page = 0
        silence = SigiloService.silenceOf(info)
        enterIcon = if (!SigiloService.hasAction(info)) R.drawable.enter else when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> R.drawable.search
            EditorInfo.IME_ACTION_SEND -> R.drawable.send
            EditorInfo.IME_ACTION_DONE -> R.drawable.done
            else -> R.drawable.next
        }
        lay()
        refresh()
    }

    fun refresh() {
        offer = typist.offer()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) = lay()

    private fun lay() {
        if (width == 0) return
        tenth = (width - 2 * side) / 10
        unit = (width - 2 * side) / layout.columns
        keys = pad?.let(::padKeys) ?: letterKeys()
    }

    private fun at(x: Float, y: Float, w: Float, h: Float = row, unit: Float = tenth) = RectF(side + x * unit, y, side + (x + w) * unit, y + h)

    private fun padKeys(pad: Pad): List<Key> = buildList {
        val rows = listOf("123", "456", "789", pad.last)
        rows.forEachIndexed { r, signs ->
            signs.forEachIndexed { c, s -> add(Key(Kind.SIGN, s.toString(), at(c * 2.6f, bar + r * row, 2.6f), if (s == '0' && pad == Pad.PHONE) "+" else "")) }
        }
        add(Key(Kind.ERASE, "", at(7.8f, bar, 2.2f)))
        pad.side.forEachIndexed { i, s -> add(Key(Kind.SIGN, s.toString(), at(7.8f, bar + (i + 1) * row, 2.2f))) }
        add(Key(Kind.ENTER, "", at(7.8f, bar + 3 * row, 2.2f)))
    }

    private fun letterKeys(): List<Key> = buildList {
        if (numberRow) "1234567890".forEachIndexed { i, c -> add(Key(Kind.SIGN, c.toString(), at(i.toFloat(), bar, 1f, numbers))) }
        if (page == 0) layout.letters.forEachIndexed { i, c ->
            val hint = if (numberRow) "" else digit(c)
            add(Key(Kind.LETTER, c.toString(), at(layout.x[i] - 0.5f, top + (layout.y[i] / Layout.ROW - 0.5f) * row, 1f, row, unit), hint))
        } else SIGNS[page - 1].forEachIndexed { r, signs ->
            signs.forEachIndexed { c, s -> add(Key(Kind.SIGN, s.toString(), at(c + if (r == 2) 1.5f else 0f, top + r * row, 1f))) }
        }
        val wide = if (page == 0) layout.startOf(2) * unit / tenth else 1.5f
        add(Key(Kind.SHIFT, "", at(0f, top + 2 * row, wide)))
        add(Key(Kind.ERASE, "", at(10 - wide, top + 2 * row, wide)))
        val y = top + 3 * row
        add(Key(Kind.MODE, "", at(0f, y, 1.5f)))
        add(Key(Kind.SIGN, ",", at(1.5f, y, 1f)))
        add(Key(Kind.EMOJI, "", at(2.5f, y, 1f)))
        add(Key(Kind.SPACE, "", at(3.5f, y, 4f)))
        add(Key(Kind.SIGN, ".", at(7.5f, y, 1f), "?!"))
        add(Key(Kind.ENTER, "", at(8.5f, y, 1.5f)))
    }

    /** The key under a point, or the closest one: there are no dead spots between them. */
    private fun keyAt(x: Float, y: Float): Key = keys.minBy { k ->
        hypot(max(max(k.box.left - x, x - k.box.right), 0f), max(max(k.box.top - y, y - k.box.bottom), 0f)) +
            hypot(k.box.centerX() - x, k.box.centerY() - y) * 1e-3f
    }

    // Fingers

    private inner class Finger(val key: Key?, x: Float, y: Float) {
        val xs = ArrayList<Float>().apply { add(x) }
        val ys = ArrayList<Float>().apply { add(y) }
        var swiping = false
        var sliding = false
        var steps = 0
        val timer = Runnable { held(this) }
        fun moved() = hypot(xs.last() - xs[0], ys.last() - ys[0]) / unit
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> down(e.getPointerId(e.actionIndex), e.getX(e.actionIndex), e.getY(e.actionIndex))
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                val f = fingers[e.getPointerId(i)] ?: continue
                for (h in 0 until e.historySize) { f.xs.add(e.getHistoricalX(i, h)); f.ys.add(e.getHistoricalY(i, h)) }
                f.xs.add(e.getX(i)); f.ys.add(e.getY(i))
                move(f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> fingers.remove(e.getPointerId(e.actionIndex))?.let(::lift)
            MotionEvent.ACTION_CANCEL -> letGo()
        }
        return true
    }

    private fun down(id: Int, x: Float, y: Float) {
        // A second finger ends the first one's letter: people overlap them when they type fast.
        fingers.keys.toList().forEach { other -> if (fingers[other]?.swiping == false) fingers.remove(other)?.let(::lift) }
        val key = if (y < bar) null else keyAt(x, y)
        val f = Finger(key, x, y)
        fingers[id] = f
        if (key != null && settings.vibrate) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        when (key?.kind) {
            Kind.LETTER, Kind.SIGN, Kind.SPACE -> postDelayed(f.timer, HOLD)
            Kind.SHIFT -> pressShift()
            Kind.ERASE -> { host.edit { typist.erase() }; erasingSince = SystemClock.uptimeMillis(); postDelayed(erasing, HOLD_ERASE) }
            Kind.MODE -> { page = if (page == 0) 1 else 0; lay() }
            null -> postDelayed(f.timer, HOLD)
            else -> {}
        }
        refresh()
    }

    private fun move(f: Finger) {
        val open = more
        when {
            open != null && open.finger === f -> open.move(f.xs.last())
            f.key?.kind == Kind.SPACE -> {
                val slid = (f.xs.last() - f.xs[0]) / tenth
                if (!f.sliding && abs(slid) > 0.7f) { f.sliding = true; removeCallbacks(f.timer) }
                val steps = (slid / 0.45f).toInt()
                if (f.sliding && steps != f.steps) { host.moveCursor(steps - f.steps); f.steps = steps }
            }
            f.key?.kind == Kind.LETTER && !f.swiping && typist.rules.swipe && f.moved() > 0.75f -> { f.swiping = true; removeCallbacks(f.timer) }
        }
        invalidate()
    }

    private fun held(f: Finger) {
        val key = f.key
        when {
            f.swiping || f.moved() > 0.35f -> return
            key == null -> { fingers.values.remove(f); host.openSettings() }
            key.kind == Kind.SPACE -> { fingers.values.remove(f); host.pickKeyboard() }
            else -> {
                val offered = offered(key).ifEmpty { return }
                more = More(f, key, offered)
                if (settings.vibrate) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
        invalidate()
    }

    /** The marked letters of the languages in use go first, then the number, then other languages' ones. */
    private fun offered(key: Key): String {
        if (pad != null) return if (key.label == "0" && pad == Pad.PHONE) "+" else ""
        val usual = MORE[key.label[0]] ?: ""
        if (key.kind != Kind.LETTER) return usual
        val own = typist.engine?.accents?.get(key.label[0]) ?: usual.take(1)
        return (own + digit(key.label[0]) + usual).filter { it != key.label[0] }.toList().distinct().joinToString("").take(9)
    }
    /** In the corner of a key, the letter it hides that is one of its own in some language in use, and not just a vowel with a mark. */
    private fun hidden(key: Key): String {
        val c = typist.engine?.accents?.get(key.label[0])?.firstOrNull { it in "ñçß" } ?: return ""
        return (if (typist.shift != Shift.OFF && c != 'ß') c.uppercaseChar() else c).toString()
    }
    /** The row at the top gives the numbers, whatever its letters are. */
    private fun digit(c: Char) = layout.rows[0].indexOf(c).let { if (it in 0..9) "1234567890".substring(it, it + 1) else "" }

    private fun lift(f: Finger) {
        removeCallbacks(f.timer)
        val chosen = more?.takeIf { it.finger === f }?.value
        if (chosen != null) more = null
        val key = f.key
        when (key?.kind) {
            null -> if (f.ys.last() < bar * 1.3f) {
                val i = (f.xs.last() / (width / 3f)).toInt().coerceIn(0, 2)
                if (i < offer.words.size) { host.edit { typist.choose(i) }; if (settings.vibrate) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
            }
            Kind.LETTER -> host.edit {
                when {
                    f.swiping -> typist.swipe(FloatArray(f.xs.size) { across(f.xs[it]) }, FloatArray(f.ys.size) { down(f.ys[it]) })
                    chosen == null -> typist.tap(across(f.xs[0]), down(f.ys[0]))
                    // Where its own key is, if it has one.
                    layout.has(chosen) -> layout.letters.indexOf(chosen).let { typist.tap(layout.x[it], layout.y[it], chosen) }
                    chosen.isLetter() && chosen !in "ªº" -> typist.tap(across(key.box.centerX()), down(key.box.centerY()), chosen)
                    else -> typist.sign(chosen.toString())
                }
            }
            Kind.SIGN -> host.edit { typist.sign(chosen?.toString() ?: key.label) }
            Kind.SPACE -> if (!f.sliding) {
                val now = SystemClock.uptimeMillis()
                host.edit { typist.space(now - spaceAt < 900) }
                spaceAt = now
                if (page > 0) { page = 0; lay() }
            }
            Kind.EMOJI -> host.showEmojis(true)
            Kind.ENTER -> host.enter()
            Kind.ERASE -> stopErasing()
            Kind.SHIFT, Kind.MODE -> {}
        }
        if (key?.kind != Kind.SPACE) spaceAt = 0
        refresh()
    }

    /** Leaves every finger as if it had never been there. */
    fun letGo() {
        fingers.values.forEach { removeCallbacks(it.timer) }
        fingers.clear()
        more = null
        stopErasing()
        invalidate()
    }

    private fun across(x: Float) = (x - side) / unit
    private fun down(y: Float) = (y - top) / row * Layout.ROW

    private fun pressShift() {
        if (page > 0) { page = 3 - page; lay(); return }
        val now = SystemClock.uptimeMillis()
        typist.pressShift(now - shiftAt < 350)
        shiftAt = now
    }

    // Held down it goes on: letters, faster and faster, and then whole words.
    private var erasingSince = 0L
    private val erasing = object : Runnable {
        override fun run() {
            val held = SystemClock.uptimeMillis() - erasingSince
            val words = held > 1000
            host.edit { if (words) typist.eraseWord() else typist.eraseLetter() }
            refresh()
            postDelayed(this, if (words) max(60, 130 - (held - 1000) * 5 / 100) else max(25, 70 - held * 60 / 1000))
        }
    }
    private fun stopErasing() {
        if (erasingSince == 0L) return
        removeCallbacks(erasing)
        val long = SystemClock.uptimeMillis() - erasingSince > HOLD_ERASE
        erasingSince = 0
        if (long) host.edit { typist.reopen() }
    }

    /** The letters a held key offers, over it. The finger slides to one and lets go. */
    private inner class More(val finger: Finger, val key: Key, offered: String) {
        // On the right they open to the left, so that the first one is always over the key.
        val unit = tenth
        val flip = key.box.left + offered.length * unit > width
        val shown = if (flip) offered.reversed() else offered
        val left = if (flip) max(0f, key.box.right - shown.length * unit) else key.box.left
        val top = max(0f, key.box.top - 54 * dp)
        var on = if (flip) shown.length - 1 else 0
        val value get() = shown[on]
        fun move(x: Float) { on = ((x - left) / unit).toInt().coerceIn(0, shown.length - 1) }
    }

    // Drawing

    override fun onDraw(c: Canvas) {
        c.drawColor(colors.panel)
        drawBar(c)
        for (k in keys) drawKey(c, k)
        val swipe = fingers.values.firstOrNull { it.swiping }
        if (swipe != null) {
            trail.rewind()
            val from = max(0, swipe.xs.size - 80)
            trail.moveTo(swipe.xs[from], swipe.ys[from])
            for (i in from + 1 until swipe.xs.size) trail.lineTo(swipe.xs[i], swipe.ys[i])
            c.drawPath(trail, line)
        }
        // Not over a password: it would show it from further away.
        else if (more == null && typist.rules.help) fingers.values.lastOrNull()?.key?.takeIf { it.kind == Kind.LETTER }?.let { k ->
            val y = max(0f, k.box.top - 50 * dp)
            box.set(k.box.left - 4 * dp, y, k.box.right + 4 * dp, y + 48 * dp)
            round(c, colors.key, true)
            text(c, shown(k), box.centerX(), box.centerY(), 28f, colors.ink)
        }
        more?.let { m ->
            box.set(m.left, m.top, m.left + m.shown.length * m.unit, m.top + 52 * dp)
            round(c, colors.key, true)
            m.shown.forEachIndexed { i, s ->
                box.set(m.left + i * m.unit, m.top, m.left + (i + 1) * m.unit, m.top + 52 * dp)
                if (i == m.on) round(c, colors.accent, false)
                text(c, s.toString().let { if (typist.shift != Shift.OFF && m.key.kind == Kind.LETTER && s !in "ªºß") it.uppercase() else it }, box.centerX(), box.centerY(), 23f, if (i == m.on) colors.onAccent else colors.ink)
            }
        }
    }

    private fun drawBar(c: Canvas) {
        val w = width / 3f
        offer.words.forEachIndexed { i, word ->
            ink.typeface = if (i == offer.chosen) bold else Typeface.DEFAULT
            var size = 17f
            ink.textSize = size * dp
            val wide = ink.measureText(word)
            if (wide > w - 12 * dp) size = max(10f, size * (w - 12 * dp) / wide)
            text(c, word, w * (i + 0.5f), bar / 2, size, if (i == offer.chosen) colors.accent else colors.ink)
            ink.typeface = Typeface.DEFAULT
            if (i > 0) { fill.color = colors.side; c.drawRect(w * i, bar * 0.28f, w * i + dp, bar * 0.72f, fill) }
        }
        // An empty bar says why.
        val why = if (silence != 0) silence else if (typist.engine == null && pad == null) R.string.quiet_loading else 0
        if (offer.words.isEmpty() && why != 0) text(c, context.getString(why), width / 2f, bar / 2, 13f, colors.soft)
    }

    private fun drawKey(c: Canvas, k: Key) {
        val pressed = fingers.values.any { it.key === k && !it.swiping && !it.sliding }
        val on = pressed || (k.kind == Kind.SHIFT && page == 0 && typist.shift != Shift.OFF)
        box.set(k.box); box.inset(gap, gap)
        val light = k.kind == Kind.LETTER || k.kind == Kind.SPACE || (k.kind == Kind.SIGN && k.label !in ",.") || pad != null && k.kind == Kind.SIGN
        round(c, if (on || k.kind == Kind.ENTER) colors.accent else if (light) colors.key else colors.side, false)
        val color = if (on || k.kind == Kind.ENTER) colors.onAccent else colors.ink
        val x = k.box.centerX()
        val y = k.box.centerY()
        when (k.kind) {
            Kind.LETTER, Kind.SIGN -> text(c, shown(k), x, y, if (pad != null) 25f else 22f, color)
            Kind.SHIFT -> if (page > 0) text(c, if (page == 1) "=\\<" else "123", x, y, 15f, color)
                else icon(c, when (typist.shift) { Shift.OFF -> R.drawable.shift; Shift.ONCE -> R.drawable.shift_once; Shift.LOCK -> R.drawable.shift_lock }, x, y, color)
            Kind.ERASE -> icon(c, R.drawable.erase, x, y, color)
            Kind.MODE -> text(c, if (page > 0) "abc" else "123", x, y, 16f, color)
            Kind.EMOJI -> icon(c, R.drawable.emoji, x, y, color)
            Kind.SPACE -> text(c, spaceBar, x, y, 13f, if (pressed) color else colors.soft)
            Kind.ENTER -> icon(c, enterIcon, x, y, color)
        }
        val hint = k.hint.ifEmpty { if (k.kind == Kind.LETTER) hidden(k) else "" }
        if (hint.isNotEmpty() && !pressed) text(c, hint, k.box.right - gap - 8 * dp, k.box.top + gap + 9 * dp, 10.5f, colors.soft)
    }

    private fun shown(k: Key) = if (k.kind == Kind.LETTER && typist.shift != Shift.OFF) k.label.uppercase() else k.label

    private fun round(c: Canvas, color: Int, shadow: Boolean) {
        fill.color = color
        if (shadow) fill.setShadowLayer(6 * dp, 0f, 2 * dp, 0x50000000)
        c.drawRoundRect(box, 8 * dp, 8 * dp, fill)
        if (shadow) fill.clearShadowLayer()
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int) {
        ink.textSize = size * dp * min(1.15f, max(1f, resources.configuration.fontScale))
        ink.color = color
        c.drawText(s, x, y - (ink.ascent() + ink.descent()) / 2, ink)
    }

    private fun icon(c: Canvas, id: Int, x: Float, y: Float, color: Int) {
        val d = icons.getOrPut(id) { context.getDrawable(id)!!.mutate() }
        val half = (12 * dp).toInt()
        d.setTint(color)
        d.setBounds(x.toInt() - half, y.toInt() - half, x.toInt() + half, y.toInt() + half)
        d.draw(c)
    }

    companion object {
        const val HOLD_ERASE = 280L
        private const val HOLD = 400L
        private val SIGNS = listOf(
            listOf("1234567890", "@#$%&-+()/", "¿?¡!\"':"),
            listOf("~`|^°€£¥¢©", "_=[]{}<>\\…", ";*«»•–—"),
        )
        /** Held down, a key offers these, after the ones its languages use. The first one is taken by just letting go. */
        private val MORE = mapOf(
            'e' to "éèëê", 'u' to "úüùû", 'i' to "íìïî", 'o' to "óòöôõº", 'a' to "áàäâãª", 's' to "ß", 'c' to "ç", 'n' to "ñ", '.' to "?!¿¡:;", ',' to ";",
            '"' to "“”«»", '\'' to "’‘", '-' to "–—•", '$' to "€£¥¢", '/' to "\\|", '(' to "[{<", ')' to "]}>",
        )
    }
}
