package sigilo.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A field as Android has them, as a string. */
private class Text(var text: String = "", var cursor: Int = text.length) : Field {
    var composing = 0
    private fun put(s: String) { text = text.substring(0, cursor - composing) + s + text.substring(cursor); cursor += s.length - composing }
    override fun before(length: Int) = text.substring(maxOf(0, cursor - length), cursor)
    override fun after(length: Int) = text.substring(cursor, minOf(text.length, cursor + length))
    override fun compose(text: String) { put(text); composing = text.length }
    override fun commit(text: String) { put(text); composing = 0 }
    override fun settle() { composing = 0 }
    override fun reopen(length: Int) { check(composing == 0); composing = length }
    override fun erase(length: Int) { check(composing == 0 && length <= cursor); composing = length; put(""); composing = 0 }
    override fun eraseOne(): Boolean {
        val n = before(2).let { if (it.length == 2 && it[0].isHighSurrogate()) 2 else it.length.coerceAtMost(1) }
        erase(n)
        return true
    }
}

class TypistTest {
    private val es = Language(
        "es", "de 300\nque 310\nla 330\nestá 480\nhola 700\ncasa 730\nMedellín 1300\ncalle 900\nmundo 800\nbien 600\ntengo 650\n",
        "2 100 5:20\n4 100 8:40\n-1 100 4:20\n",
    )
    private val en = Language("en", "the 300\nis 400\nhouse 750\nhello 800\ndon't 520\nI 350\n", "0 100 2:30\n")

    private class Hand(val field: Text, val typist: Typist) {
        val layout = typist.layout
        val text get() = field.text
        /** Lowercase letters are taps on their key; everything else, what each key does. ⌫ erases, ⇧ is shift. */
        fun type(keys: String): Hand = apply {
            for (c in keys) when {
                c == ' ' -> typist.space()
                c == '⌫' -> typist.erase()
                c == '⇧' -> typist.pressShift(false)
                c in layout.letters -> layout.letters.indexOf(c).let { typist.tap(layout.x[it], layout.y[it]) }
                else -> typist.sign(c.toString())
            }
        }
        fun swipe(word: String): Hand = apply {
            val k = layout.keysOf(word)
            typist.swipe(FloatArray(k.size) { layout.x[k[it].toInt()] }, FloatArray(k.size) { layout.y[k[it].toInt()] })
        }
        fun cursor(at: Int): Hand = apply { field.cursor = at; typist.moved(false) }
        fun held(key: Char, offered: Char): Hand = apply { layout.letters.indexOf(key).let { typist.tap(layout.x[it], layout.y[it], offered) } }
        val personal get() = typist.engine!!.personal
    }

    private fun hand(text: String = "", rules: Rules = Rules(), learning: Boolean = false): Hand {
        val field = Text(text)
        val typist = Typist(field, Layout.SPANISH)
        typist.engine = Engine(Layout.SPANISH, listOf(es, en)).also { it.personal.enabled = learning }
        typist.start(rules)
        return Hand(field, typist)
    }
    private val lower = Rules(capitals = Rules.Capitals.NONE)

    @Test fun correctsWhenTheWordEnds() = assertEquals("Hola mundo ", hand().type("hols mumdo ").text)
    @Test fun startsSentencesWithACapital() = assertEquals("Hola. Mundo? Casa", hand().type("hola. mundo?casa").text)
    @Test fun leavesTheSpaceToTheNextWord() {
        assertEquals("Hola", hand().swipe("hola").text)
        assertEquals("Hola mundo", hand().swipe("hola").swipe("mundo").text)
        assertEquals("Hola, mundo", hand().swipe("hola").type(",").swipe("mundo").text)
        assertEquals("Hola mundo ", hand().swipe("hola").type("mundo ").text)
        assertEquals("Hola mundo", hand().swipe("hola").type(" ").swipe("mundo").text)
        assertEquals("Hola mundo", hand().type("hola").swipe("mundo").text)
    }
    @Test fun movesTheSpaceAfterTheComma() = assertEquals("Hola, mundo", hand().type("hola ,").type("mundo").text)
    @Test fun twoSpacesEndTheSentence() {
        val h = hand().type("hola ")
        h.typist.space(true)
        assertEquals("Hola. Casa", h.type("casa").text)
    }
    @Test fun givesBackWhatWasTyped() {
        assertEquals("Hols ", hand().type("hols ⌫").text)
        assertEquals("Hols", hand().type("hols ⌫⌫").text)
    }
    @Test fun takesAWholeSwipe() {
        assertEquals("Hola", hand().swipe("hola").swipe("mundo").type("⌫").text)
        assertEquals("Hola casa ", hand().swipe("hola").swipe("mundo").type("⌫casa ").text)
    }
    @Test fun goesOnWithAWordAlreadyWritten() {
        assertEquals("casa ", hand("cas", lower).type("a ").text)
        assertEquals("cala ", hand("calle ", lower).type("⌫⌫⌫a ").text)
        assertEquals("Medellín ", hand("Medellín").type(" ").text)
    }
    @Test fun leavesAWordInTheMiddleAlone() = assertEquals("caxsa", hand("casa", lower).cursor(2).type("x").text)
    @Test fun movingTheCursorCorrectsNothing() {
        val h = hand().type("hols")
        h.typist.leave()
        assertEquals("Hols", h.text)
        assertEquals(0, h.field.composing)
    }
    @Test fun leavesWhatMovedAway() {
        val h = hand("", lower).type("mumd")
        assertEquals("mumd", h.cursor(1).text)
        assertEquals(0, h.field.composing)
    }
    @Test fun numbersAndSigns() {
        assertEquals("Tengo 3,5", hand().swipe("tengo").type("3,5").text)
        assertEquals("10:30", hand().type("10:30").text)
        assertEquals("Hola (mundo) bien", hand().swipe("hola").type("(").swipe("mundo").type(")").swipe("bien").text)
        assertEquals("Hola \"mundo\" bien", hand().swipe("hola").type("\"").swipe("mundo").type("\"").swipe("bien").text)
        assertEquals("Bien-casa", hand().type("bien-casa").text)
        assertEquals("¿Hola?", hand().type("¿hola?").text)
        assertEquals("Hola...", hand().type("hola...").text)
    }
    @Test fun leavesAddressesAlone() {
        assertEquals("sigilo.io ", hand("", lower).type("sigilo.io ").text)
        assertEquals("@hols ", hand("", lower).type("@hols ").text)
    }
    @Test fun aLetterChosenByHandIsMeant() = assertEquals("holá ", hand("", lower).type("hol").held('a', 'á').type(" ").text)
    @Test fun capitals() {
        assertEquals("CASA ", hand("", lower).apply { typist.pressShift(true) }.type("casa ").text)
        assertEquals("medellín ".replaceFirstChar { 'M' }, hand("", lower).type("medellin ").text)
        assertEquals("Hola Mundo ", hand("", Rules(capitals = Rules.Capitals.WORDS)).type("hola mundo ").text)
    }
    @Test fun emojis() {
        val h = hand().type("hola")
        h.typist.insert("😀"); h.typist.insert("❤️")
        assertEquals("Hola 😀❤️", h.text)
        assertEquals("Hola 😀❤️ casa", h.type("casa").text)
    }
    @Test fun secretsAreWrittenAsTheyCome() {
        val h = hand("", Rules.SECRET, learning = true).type("hols mumdo").swipe("casa")
        assertEquals("hols mumdo", h.text)
        assertTrue(h.typist.offer().words.isEmpty())
        assertTrue(h.personal.known().isEmpty())
        assertEquals("hols mumd", h.type("⌫").text)
    }
    @Test fun offers() {
        assertEquals("Mundo", hand().type("hola ").typist.offer().words.first().replaceFirstChar { it.uppercase() })
        val h = hand().type("hols")
        assertEquals(listOf("Hols", "Hola"), h.typist.offer().words.take(2))
        assertEquals(1, h.typist.offer().chosen)
        h.typist.choose(0)
        assertEquals("Hols casa ", h.type("casa ").text)
    }
    @Test fun choosesAnotherWordForASwipe() {
        val h = hand("", lower).swipe("bien").swipe("casa")
        val other = h.typist.offer().words.getOrNull(1) ?: return
        h.typist.choose(1)
        assertEquals("bien $other", h.text)
    }
    @Test fun learnsWhatStays() {
        val h = hand("", learning = true).type("hola mundo ")
        assertEquals(setOf("hola", "mundo"), h.personal.known().map { it.first }.toSet())
        h.type("⌫⌫⌫⌫⌫⌫⌫")
        assertEquals("Hola", h.type(" ").text.trim())
        assertEquals(setOf("hola"), h.personal.known().map { it.first }.toSet())
    }
    @Test fun incognitoLearnsNothing() {
        val h = hand("", Rules(learn = false), learning = true).type("hols ").swipe("mundo")
        assertEquals("Hola mundo", h.text)
        assertTrue(h.personal.known().isEmpty())
    }
    @Test fun countsWordsAndNotWhichOnes() {
        fun tally(h: Hand) = h.typist.tally.let { it.words to it.corrected }
        assertEquals(2 to 2, tally(hand().type("hols mumdo ")))
        assertEquals(1 to 0, tally(hand().type("hols ⌫"))) // it gave back what was typed
        assertEquals(1 to 0, tally(hand().swipe("hola")))
        assertEquals(0 to 0, tally(hand().swipe("hola").type("⌫")))
        assertEquals(0 to 0, tally(hand("casa ", lower).type("⌫ "))) // it was already there
        assertEquals(0 to 0, tally(hand("", Rules.SECRET).type("hola mundo ")))
        assertEquals(0 to 0, tally(hand("", Rules(learn = false)).type("hola mundo ")))
    }
    @Test fun writesBeforeTheDictionariesAreRead() {
        val h = hand()
        h.typist.engine = null
        assertEquals("Hols mumdo ", h.type("hols mumdo ").text)
        assertFalse(h.typist.swipe(floatArrayOf(1f, 2f), floatArrayOf(1f, 1f)))
    }
    @Test fun erasesFasterByWords() {
        val h = hand("uno dos  tres", lower)
        h.typist.eraseWord(); assertEquals("uno dos  ", h.text)
        h.typist.eraseWord(); assertEquals("uno ", h.text)
        h.typist.eraseWord(); h.typist.eraseWord(); assertEquals("", h.text)
    }
}
