package sigilo.engine

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EngineTest {
    private val es = Language(
        "es", "de 300\nque 310\nla 330\nestá 480\nesta 520\nhola 700\ncasa 730\npero 540\nperro 800\nMedellín 1300\ncalle 900\nnos 600\nhacer 650\nvemos 850\n",
        "2 100 6:20 10:15 4:10\n0 100 9:20 2:40\n",
    )
    private val en = Language("en", "the 300\nis 400\nhouse 750\nhello 800\ncall 790\ndon't 520\nplease 700\nI 350\n", "0 100 2:30 4:5\n")
    private fun engine() = Engine(Layout.SPANISH, listOf(es, en))

    private fun Engine.taps(keys: String, dx: Float = 0f, before: List<String> = emptyList()): TapResult {
        val k = layout.keysOf(keys)
        return tap(FloatArray(k.size) { layout.x[k[it].toInt()] + dx }, FloatArray(k.size) { layout.y[k[it].toInt()] }, before)
    }

    private fun Engine.draw(word: String, before: List<String> = emptyList()): List<String> {
        val k = layout.keysOf(word)
        val x = FloatArray(k.size) { layout.x[k[it].toInt()] }
        val y = FloatArray(k.size) { layout.y[k[it].toInt()] }
        return swipe(x, y, before).map { it.text }
    }

    @Test fun fixesNeighbouringKeys() = assertEquals("hola", engine().taps("hols").correction)
    @Test fun fixesSwappedLetters() = assertEquals("hola", engine().taps("hoal").correction)
    @Test fun fixesMissingH() = assertEquals("hacer", engine().taps("acer").correction)
    @Test fun leavesAKnownWordAlone() = assertNull(engine().taps("casa").correction)
    @Test fun leavesWhatItCannotExplain() = assertNull(engine().taps("xkqzwv").correction)
    @Test fun putsCapitalsAndApostrophes() {
        assertEquals("Medellín", engine().taps("medellin").correction)
        assertEquals("don't", engine().taps("dont").correction)
    }
    @Test fun completes() = assertContains(engine().taps("mede").candidates.map { it.text }, "Medellín")
    @Test fun emptyInputIsFine() {
        val e = engine()
        assertEquals("", e.tap(FloatArray(0), FloatArray(0), emptyList()).typed)
        assertTrue(e.swipe(FloatArray(0), FloatArray(0), emptyList()).isEmpty())
        assertTrue(e.swipe(floatArrayOf(1f), floatArrayOf(1f), emptyList()).isEmpty())
    }

    @Test fun readsASwipe() {
        assertEquals("hola", engine().draw("hola").first())
        assertEquals("house", engine().draw("house").first())
        assertEquals("Medellín", engine().draw("medellin").first())
    }
    @Test fun offersBothWordsOfTheSamePath() {
        val c = engine().draw("pero")
        assertContains(c, "pero"); assertContains(c, "perro")
    }

    @Test fun learnsNothingUntilAllowed() {
        val e = engine()
        repeat(3) { e.learn(null, "sigilo") }
        assertTrue(e.personal.known().isEmpty())
        assertFalse("sigilo" in e.draw("sigilo"))
    }
    @Test fun learnsAWordAndForgetsIt() {
        val e = engine().apply { personal.enabled = true }
        repeat(2) { e.learn(null, "sigilo") }
        assertFalse("sigilo" in e.draw("sigilo"))
        e.learn(null, "sigilo")
        assertEquals("sigilo", e.draw("sigilo").first())
        e.personal.enabled = false
        assertNull(e.taps("sigilp").correction)
        e.personal.enabled = true
        e.personal.forget("sigilo")
        assertTrue(e.personal.known().isEmpty())
        assertNull(e.taps("sigilp").correction)
        assertFalse(e.export().contains("sigilo"))
    }
    @Test fun savesAndRestores() {
        val a = engine().apply { personal.enabled = true }
        repeat(3) { a.learn("la", "Aguacatala") }
        val b = engine().apply { personal.enabled = true; restore(a.export()) }
        assertEquals(a.personal.known(), b.personal.known())
        assertEquals("Aguacatala", b.draw("aguacatala").first())
    }
    /** A password in a chat, or a sentence said once, can't be read in what is written down. */
    @Test fun writesDownOnlyWhatIsUsual() {
        val e = engine().apply { personal.enabled = true }
        e.learn(null, "casa"); e.learn("casa", "xkqzpw"); e.learn("xkqzpw", "pero"); e.learn("pero", "perro")
        assertEquals("\tperro\t1\n\tpero\t1\n^\tcasa\t1".lines().sorted(), e.export().lines())
        e.learn("pero", "perro"); e.learn("casa", "xkqzpw")
        assertContains(e.export(), "pero\tperro\t2")
        assertFalse(e.export().contains("xkqzpw"))
        e.learn("casa", "xkqzpw")
        assertContains(e.export(), "casa\txkqzpw\t3")
        assertEquals(3, engine().apply { personal.enabled = true; restore(e.export()) }.personal.timesWritten("xkqzpw"))
    }
    @Test fun unlearns() {
        val e = engine().apply { personal.enabled = true }
        e.learn("la", "casa"); e.personal.unlearn("la", "casa")
        assertTrue(e.personal.known().isEmpty())
    }
}
