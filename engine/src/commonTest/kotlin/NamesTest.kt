package sigilo.engine

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NamesTest {
    @Test fun findsByHowWordsStart() {
        assertTrue(finds("Gatos feliz_cumpleaños", "cumpleanos gat"))
        assertTrue(finds("ÑANDÚ corriendo", "nandu"))
        assertTrue(finds("lo que sea", ""))
        assertTrue(finds("lo que sea", " "))
        assertFalse(finds("gatos feliz", "gatos triste"))
        assertFalse(finds("gatos", "atos"))
    }
}
