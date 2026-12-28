package sigilo.engine

/** Where the text goes: on Android, the field of the app being written in. In the tests, a string. */
interface Field {
    /** The text before the cursor, with the word in progress. */
    fun before(length: Int): String
    fun after(length: Int): String
    /** Shows a word that is still being written, in place of what it showed before. */
    fun compose(text: String)
    /** Writes for good, in place of the word in progress if there is one. */
    fun commit(text: String)
    /** Leaves the word in progress as it is. */
    fun settle()
    /** Makes the last letters before the cursor the word in progress. */
    fun reopen(length: Int)
    fun erase(length: Int)
    /** Erases one character as people count them, which an emoji is, or what is selected. False if that was a selection. */
    fun eraseOne(): Boolean
}

/** What a field allows. */
data class Rules(
    /** Suggests and corrects. */
    val help: Boolean = true,
    /** Corrects by itself. */
    val correct: Boolean = true,
    val swipe: Boolean = true,
    /** May count the words written here, if the person agreed to it. */
    val learn: Boolean = true,
    val capitals: Capitals = Capitals.SENTENCES,
) {
    enum class Capitals { NONE, SENTENCES, WORDS, ALL }

    companion object {
        /** Nothing is suggested, corrected, swiped or learned. */
        val SECRET = Rules(help = false, correct = false, swipe = false, learn = false, capitals = Capitals.NONE)
    }
}

enum class Shift { OFF, ONCE, LOCK }

/**
 * Turns taps and swipes into text: capitals, spaces, corrections and how to undo them. It keeps only the word in
 * progress and what is needed to take back the last ones.
 */
class Typist(private val field: Field, val layout: Layout) {
    /** Null while the dictionaries are being read. Until then it writes the letters as they come. */
    var engine: Engine? = null
        set(value) { field = value; read = null }
    var rules = Rules()
        private set
    var shift = Shift.OFF
        private set

    private var shiftPressed = false

    private class Tap(val x: Float, val y: Float, val up: Shift, val char: Char?, val byHand: Boolean)
    private class Read(val typed: String, val correction: String?, val candidates: List<String>)
    private class Written(
        val word: String, val before: String?, var learnAs: String, val up: Shift, val swiped: Boolean,
        /** What it could have been, and what was typed if it was changed. */
        val options: List<String>, val typed: String?, val lead: String,
    )
    private class Reopened(val word: String, val learnAs: String)

    private var taps = ArrayList<Tap>()
    private var read: Read? = null
    private var last: Written? = null
    private val written = ArrayList<Written>()
    private var reopened: Reopened? = null
    /** The next word needs a space before it. It isn't written until then: a message or a search may end here. */
    private var owesSpace = false
    /** What must be right before the cursor for [last] and [owesSpace] to still hold. */
    private var anchor = ""
    /** The word in progress is stuck to something else ("@ana", "sigilo.io"), so it is not for the dictionary. */
    private var attached = false

    val writing get() = taps.isNotEmpty()

    // Fields and cursor

    fun start(rules: Rules) {
        this.rules = rules
        drop()
        written.clear()
        shift = Shift.OFF
        autoShift()
    }

    /** The cursor or the text changed. If it wasn't this, what was in progress no longer is. */
    fun moved(selection: Boolean) {
        val holds = !selection && if (writing) field.before(taps.size + 1).endsWith(shown()) else field.before(anchor.length).endsWith(anchor)
        if (!holds) {
            if (writing) field.settle()
            drop()
            written.clear()
        }
        // Someone may have just pressed shift, and this be the news of what was written before.
        if (!writing && (!holds || (anchor.isEmpty() && !shiftPressed))) autoShift()
    }

    private fun drop() {
        taps.clear(); read = null; last = null; reopened = null; owesSpace = false; anchor = ""; attached = false
    }

    // Context

    private fun sentence(): String {
        val text = field.before(CONTEXT)
        return text.substring(0, if (writing) maxOf(0, text.length - shown().length) else text.length)
            .let { it.substring(it.indexOfLast { c -> c in ".?!\n" } + 1) }
    }
    private fun wordsBefore(): List<String> = WORD.findAll(sentence()).map { it.value }.toList()

    private fun autoShift() {
        shiftPressed = false
        if (shift == Shift.LOCK) return
        val text = field.before(40)
        val up = when (rules.capitals) {
            Rules.Capitals.NONE -> false
            Rules.Capitals.ALL -> true
            Rules.Capitals.WORDS -> text.isEmpty() || text.last().isWhitespace() || owesSpace
            Rules.Capitals.SENTENCES -> STARTS.containsMatchIn(if (owesSpace) "$text " else text)
        }
        shift = if (up) Shift.ONCE else Shift.OFF
    }

    fun pressShift(twice: Boolean) {
        shiftPressed = true
        shift = if (shift == Shift.LOCK) Shift.OFF else if (twice) Shift.LOCK else if (shift == Shift.ONCE) Shift.OFF else Shift.ONCE
    }

    // Letters

    /** A finger on the letters, in key widths. [char] when it was chosen from the ones a held key offers. */
    fun tap(x: Float, y: Float, char: Char? = null) {
        val key = layout.letters[layout.nearest(x, y)]
        if (!rules.help) return raw(char ?: key)
        if (!writing) {
            if (owesSpace) paySpace()
            else if (!reopen()) {
                val previous = field.before(1).firstOrNull()
                val inside = previous != null && (previous.isLetter() || previous in "'’")
                if (inside || field.after(1).firstOrNull()?.isLetter() == true) return raw(char ?: key)
                attached = previous != null && joins(previous)
            }
        }
        taps.add(Tap(x, y, shift, char, char != null))
        changed()
        reopened = null
        if (shift == Shift.ONCE) shift = Shift.OFF
        field.compose(shown())
    }

    private fun raw(c: Char) {
        settleSpace()
        last = null; anchor = ""
        field.commit((if (shift == Shift.OFF) c else upper(c)).toString())
        if (shift == Shift.ONCE) shift = Shift.OFF
    }

    private fun changed() { read = null }

    private fun up() = if (taps.size > 1 && taps.all { it.up == Shift.LOCK }) Shift.LOCK else if (taps[0].up != Shift.OFF) Shift.ONCE else Shift.OFF

    /** The letters under the taps, each with its own capital. */
    private fun shown() = taps.map { t -> letter(t).let { if (t.up == Shift.OFF) it else upper(it) } }.toCharArray().concatToString()
    private fun letter(t: Tap) = t.char ?: layout.letters[layout.nearest(t.x, t.y)]

    private fun read(): Read = read ?: run {
        val typed = taps.map(::letter).toCharArray().concatToString()
        val r = engine?.tap(FloatArray(taps.size) { taps[it].x }, FloatArray(taps.size) { taps[it].y }, wordsBefore())
        // A letter chosen by hand is meant, a word only looked at stays as it was, and so does "iPhone".
        val keep = !rules.correct || attached || reopened != null || taps.any { it.byHand } ||
            (up() != Shift.LOCK && taps.drop(1).any { it.up != Shift.OFF }) || r?.correction == typed
        Read(typed, if (keep) null else r?.correction, r?.candidates?.map { it.text } ?: emptyList())
    }.also { read = it }

    // Words

    private fun put(w: Written) {
        field.commit(w.lead + w.word)
        if (attached) w.learnAs = "" // part of an address or a name: not a word to learn, and not one to unlearn either
        if (rules.learn) { engine?.learn(w.before, w.learnAs); count(w, 1) }
        last = w
        written.add(w)
        if (written.size > 40) written.removeAt(0)
        taps.clear(); changed(); reopened = null; attached = false
        anchor = w.word
        if (shift == Shift.ONCE) shift = Shift.OFF
    }

    private fun finishWord(): Boolean {
        if (!writing) return false
        val again = reopened
        val before = wordsBefore().lastOrNull()
        if (again != null) { put(Written(again.word, before, again.learnAs, Shift.OFF, false, emptyList(), null, "")); return true }
        val r = read()
        val up = up()
        val word = r.correction?.let { cased(it, up) } ?: shown()
        put(Written(word, before, r.correction ?: r.typed, up, false, r.candidates, shown().takeIf { r.correction != null && it != word }, ""))
        return true
    }

    /** False when it was not read as any word. */
    fun swipe(xs: FloatArray, ys: FloatArray): Boolean {
        val engine = engine ?: return false
        if (!rules.swipe) return false
        if (finishWord()) owesSpace = true
        val options = engine.swipe(xs, ys, wordsBefore()).map { it.text }
        if (options.isEmpty()) return false
        val up = shift
        put(Written(cased(options[0], up), wordsBefore().lastOrNull(), options[0], up, true, options, null, lead()))
        owesSpace = true
        autoShift()
        return true
    }

    private fun lead(): String {
        val previous = field.before(1).firstOrNull() ?: return ""
        return if (owesSpace || previous.isLetterOrDigit() || previous in ".,;:!?…)]}”»%") " " else ""
    }

    /** What the bar offers, and which of them goes in if nothing is chosen. */
    class Offer(val words: List<String>, val chosen: Int)

    fun offer(): Offer {
        if (!rules.help || engine == null) return Offer(emptyList(), -1)
        if (writing) {
            val r = read()
            val words = readOptions(r)
            return Offer(words.map { if (it == r.typed) shown() else cased(it, up()) }, maxOf(0, words.indexOf(r.correction ?: r.typed)))
        }
        val swiped = last?.takeIf { it.swiped && owesSpace }
        if (swiped != null) return swiped.options.take(3).map { cased(it, swiped.up) }.let { Offer(it, it.indexOf(swiped.word)) }
        return Offer(following().map { cased(it, shift) }, -1)
    }
    private fun readOptions(r: Read) = (listOf(r.typed) + r.candidates.filter { it != r.typed }).take(3)
    private fun following(): List<String> =
        if (field.after(1).firstOrNull()?.isLetter() == true) emptyList() else engine?.next(wordsBefore())?.map { it.text } ?: emptyList()

    fun choose(index: Int) {
        val swiped = last?.takeIf { it.swiped && owesSpace }
        if (writing) {
            val r = read()
            val raw = readOptions(r).getOrNull(index) ?: return
            put(Written(if (raw == r.typed) shown() else cased(raw, up()), wordsBefore().lastOrNull(), raw, up(), false, emptyList(), null, ""))
        } else if (swiped != null) {
            swiped.options.getOrNull(index)?.let { swap(cased(it, swiped.up), it) }
        } else {
            val raw = following().getOrNull(index) ?: return
            put(Written(cased(raw, shift), wordsBefore().lastOrNull(), raw, shift, false, emptyList(), null, lead()))
        }
        owesSpace = true
        autoShift()
    }

    /** Puts another word where the last one is, with the same spaces around it. */
    private fun swap(word: String, learnAs: String) {
        val old = last ?: return
        val tail = field.before(anchor.length).takeIf { it == anchor }?.substring(old.word.length) ?: return
        field.erase(old.word.length + tail.length)
        takeBack(old)
        put(Written(word, old.before, learnAs, old.up, old.swiped, old.options, null, ""))
        if (tail.isNotEmpty()) { field.commit(tail); anchor = word + tail }
    }

    private fun takeBack(w: Written) {
        written.remove(w)
        if (rules.learn) { engine?.personal?.unlearn(w.before, w.learnAs); count(w, -1) }
    }

    /** How many words were written, and how many of them corrected. Only that: not which ones. */
    class Tally(var words: Int = 0, var corrected: Int = 0)
    var tally = Tally()

    private fun count(w: Written, by: Int) {
        if (w.learnAs.isEmpty()) return
        tally.words += by
        if (w.typed != null) tally.corrected += by
    }

    /** Unlearns the words that are no longer in the text. */
    private fun dropErased() {
        val left = WORD.findAll(field.before(CONTEXT)).map { it.value }.toList().takeLast(2)
        while (written.isNotEmpty() && WORD.findAll(written.last().word).lastOrNull()?.value.let { it != null && it !in left }) takeBack(written.last())
    }

    // Spaces and signs

    private fun paySpace() { field.commit(" "); owesSpace = false; anchor = "" }
    private fun settleSpace() { if (owesSpace) paySpace() }

    /** [twice] when it comes right after another one: that ends the sentence. */
    fun space(twice: Boolean = false) {
        if (finishWord()) {
            field.commit(" "); anchor += " "
        } else if (owesSpace) {
            field.commit(" "); owesSpace = false; anchor += " "
        } else if (twice && rules.correct && ENDED.containsMatchIn(field.before(2))) {
            field.erase(1); field.commit(". "); last = null; anchor = ". "
        } else {
            field.commit(" "); last = null; anchor = " "
        }
        autoShift()
    }

    fun sign(c: String) {
        finishWord()
        when {
            c.length == 1 && c[0] in ENDS -> {
                // "hola ," is "hola,": that space was only there to finish the word.
                val moves = last != null && anchor.endsWith(" ")
                if (moves) field.erase(1)
                field.commit(c)
                owesSpace = rules.correct && (moves || owesSpace || c[0] in ",;?!")
            }
            c.length == 1 && c[0].isDigit() -> {
                if (owesSpace && !DECIMAL.containsMatchIn(field.before(2))) paySpace()
                field.commit(c); owesSpace = false
            }
            c.length == 1 && c[0] in OPENS || c == "\"" && sentence().count { it == '"' } % 2 == 0 -> { settleSpace(); field.commit(c) }
            c.length == 1 && c[0] in "\")]}”»" -> { field.commit(c) } // the space it owed comes after
            else -> { field.commit(c); owesSpace = false }
        }
        last = null
        anchor = c
        autoShift()
    }

    /** An emoji, or anything else that goes in as it is. */
    fun insert(text: String) {
        if (finishWord()) owesSpace = rules.correct
        // A space between a word and an emoji, but not between emojis.
        if (field.before(1).lastOrNull()?.let(::pictures) != true) settleSpace()
        field.commit(text)
        owesSpace = rules.correct
        last = null; anchor = text
        autoShift()
    }

    /** Leaves the word in progress as it is, to go somewhere else. */
    fun leave() {
        if (writing) field.settle()
        drop()
    }

    /** Before a new line, or before the app does what its button says. */
    fun finish() {
        finishWord()
        drop()
    }

    // Erasing

    fun erase() {
        val w = last
        if (!writing && w != null && field.before(anchor.length) == anchor) {
            // Right after a correction it gives back what was typed; right after a swipe it takes the whole word.
            if (w.typed != null) { swap(w.typed, w.typed.lowercase()); return }
            if (w.swiped && owesSpace) {
                field.erase(w.word.length + w.lead.length)
                drop(); dropErased()
                owesSpace = w.lead.isNotEmpty()
                autoShift()
                return
            }
        }
        if (eraseLetter()) reopen()
    }

    /** One letter less. False if there was something selected, and that is what went. */
    fun eraseLetter(): Boolean {
        if (writing) {
            taps.removeAt(taps.size - 1)
            changed(); reopened = null
            field.compose(shown())
            if (!writing) { drop(); autoShift() }
            return true
        }
        drop()
        return field.eraseOne().also { dropErased(); autoShift() }
    }

    fun eraseWord() {
        if (writing) { field.commit(""); drop() }
        else {
            drop()
            val n = LAST.find(field.before(CONTEXT))?.value?.length ?: 0
            if (n > 0) field.erase(n) else field.eraseOne()
        }
        dropErased(); autoShift()
    }

    /** Turns the word the text ends in back into taps, so it can go on being written. */
    fun reopen(): Boolean {
        if (!rules.help || writing) return false
        val text = field.before(MAX_WORD + 1)
        val word = text.takeLastWhile { it.isLetter() }
        if (word.isEmpty() || word.length > MAX_WORD || field.after(1).firstOrNull()?.isLetter() == true) return false
        val previous = text.getOrNull(text.length - word.length - 1)
        if (previous != null && previous in "'’") return false
        val keys = word.map { layout.keysOf(it.toString()).firstOrNull()?.toInt() ?: return false }
        // A word that wasn't written just now is not counted again for passing over it.
        val learnAs = written.lastOrNull()?.takeIf { it.word == word }?.also(::takeBack)?.learnAs ?: ""
        val caps = word.length > 1 && word == word.uppercase()
        drop()
        attached = previous != null && joins(previous)
        word.forEachIndexed { i, c ->
            taps.add(Tap(layout.x[keys[i]], layout.y[keys[i]], if (caps) Shift.LOCK else if (c.isUpperCase()) Shift.ONCE else Shift.OFF, c.lowercaseChar(), false))
        }
        reopened = Reopened(word, learnAs)
        field.reopen(word.length)
        return true
    }

    private companion object {
        const val CONTEXT = 200
        const val MAX_WORD = 28
        val WORD = Regex("[\\p{L}'’]+")
        val LAST = Regex("(\\S+\\s*|\\s+)$")
        val STARTS = Regex("(^|\\n\\s*|[.?!…][\"”»)]?\\s+)[¿¡\"“«(]*$")
        val ENDED = Regex("[\\p{L}\\d)”»\"] $")
        val DECIMAL = Regex("\\d[.,:]$")
        const val ENDS = ".,;:?!"
        const val OPENS = "([{“«‘¿¡#@$€£"
        /** After one of these, letters are part of an address, a name or a file. */
        const val JOINS = "@#/\\_.=~&"
        fun joins(c: Char) = c.isDigit() || c in JOINS
        fun pictures(c: Char) = c.isSurrogate() || c == '\uFE0F' || c in '\u2190'..'\u2BFF'

        fun upper(c: Char): Char = c.uppercase().singleOrNull() ?: c
        fun cased(word: String, up: Shift) = when (up) {
            Shift.OFF -> word
            Shift.ONCE -> upper(word[0]) + word.substring(1)
            Shift.LOCK -> word.uppercase()
        }
    }
}
