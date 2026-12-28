package sigilo.engine

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LanguageTest {
    private val german = Language("de", "und 300\nstraße 700\nüber 600\nschön 650\nMädchen 800\n", "0 50 4:9 2:12\n-1 40 2:30\n")

    @Test fun readsWhatFollowsWhat() {
        assertEquals(listOf(2, 4), german.likelyAfter("und", 5))
        assertEquals(listOf(2), german.likelyAfter(null, 5))
        assertTrue(german.costAfter("und", 2) < german.costAfter("und", 3))
        assertTrue(german.likelyAfter("nada", 5).isEmpty())
    }
    @Test fun writesALanguageWithoutItsLetters() {
        val e = Engine(Layout.of("qwertzuiop asdfghjkl yxcvbnm"), listOf(german))
        fun taps(keys: String) = e.layout.keysOf(keys).let { k -> e.tap(FloatArray(k.size) { e.layout.x[k[it].toInt()] }, FloatArray(k.size) { e.layout.y[k[it].toInt()] }, emptyList()) }
        assertEquals("über", taps("uber").correction)
        assertEquals("straße", taps("strase").correction)
        assertEquals("Mädchen", taps("madchen").correction)
        assertEquals(mapOf('u' to "ü", 'o' to "ö", 's' to "ß", 'a' to "ä"), e.accents)
    }
    /** These files can come from anywhere. */
    @Test fun refusesBrokenFiles() {
        for ((words, pairs) in listOf(
            "" to "", "hola\n" to "", "hola x\n" to "", "hola 1\n" to "0 5 7:1\n", "hola 1\n" to "9 5 0:1\n", "hola 1\n" to "0 5 0\n",
            "hola 1\n" to "0 5 0:-3\n", "hola 99999999999\n" to "", "<b> 1\n" to "", "a".repeat(60) + " 1\n" to "", "hola 1\n" to "-7 5 0:1\n",
        )) assertFailsWith<IllegalArgumentException>("$words|$pairs") { Language("xx", words, pairs) }
    }
    @Test fun readsAPlainList() {
        val list = (1..200).joinToString("\r\n") { "palabra${"abcdefghij"[it / 10 % 10]}${"abcdefghij"[it % 10]}${"abc"[it / 100]} ${1000 - it}" }
        val l = Language.fromList("xx", "\uFEFF$list\r\n123 50\r\nuna frase entera 3\r\n")
        assertEquals(200, l.words.size)
        assertEquals("palabraaba", l.words[0])
        assertEquals(150, Language.fromList("xx", (1..150).joinToString("\n") { "palabra${"abcdefghij"[it / 10 % 10]}${"abcdefghij"[it % 10]}${"abc"[it / 100]}" }).words.size)
        assertFailsWith<IllegalArgumentException> { Language.fromList("xx", "hola 3\n") }
        val russian = Language.fromList("ru", (1..150).joinToString("\n") { "слово${"абвгдежзик"[it / 10 % 10]}${"абвгдежзик"[it % 10]}${"абв"[it / 100]}" })
        assertEquals(0f, Layout.SPANISH.reach(russian))
        assertEquals(1f, Layout.SPANISH.reach(german))
    }
    @Test fun layoutsOfAnyLanguage() {
        for (code in listOf("es", "de", "fr", "pt")) assertNotNull(Layout.of(Layout.usual(code)))
        assertEquals(11, Layout.of("йцукенгшщзх фывапролджэ ячсмитьбю").columns)
        for (bad in listOf("", "abc", "qwertyuiop asdfghjkl", "qwertyuiop asdfghjkl zxcvbnmqw", "qwertyuiopasdf ghjkl zxcvbnm", "QWERTYUIOP asdfghjkl zxcvbnm", "qwertyuiop asdfghjkl zxcvbn1"))
            assertFailsWith<IllegalArgumentException>(bad) { Layout.of(bad) }
    }
    @Test fun alwaysHasSomethingToOffer() {
        val es = Language("es", "de 300\nque 310\nla 330\nno 350\nparce 900\n", "0 100 2:40\n-1 100 3:40 2:5\n")
        val e = Engine(Layout.SPANISH, listOf(es))
        assertEquals(3, e.next(listOf("parce")).size)
        assertEquals(3, e.next(listOf("desconocida")).size)
        assertEquals("no", e.next(emptyList()).first().text)
        assertContains(Engine(Layout.SPANISH, listOf(Language("es", "de 300\nque 310\nla 330\n", ""))).next(emptyList()).map { it.text }, "de")
    }
}
