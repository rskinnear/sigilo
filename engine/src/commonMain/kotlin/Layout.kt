package sigilo.engine

/** Where the letters are. The unit is the width of a key, on both axes, so distances are real ones. */
class Layout private constructor(val rows: List<String>) {
    val letters: String = rows.joinToString("")
    val x = FloatArray(letters.length)
    val y = FloatArray(letters.length)
    /** Keys in the widest row. */
    val columns = rows.maxOf { it.length }
    val size get() = letters.length
    private val byChar = ByteArray(TABLE) { -1 }
    private val others = HashMap<Char, Byte>()

    init {
        var i = 0
        rows.forEachIndexed { r, keys -> for (c in keys.indices) { x[i] = startOf(r) + c + 0.5f; y[i] = (r + 0.5f) * ROW; i++ } }
        letters.forEachIndexed { k, c -> if (c.code < TABLE) byChar[c.code] = k.toByte() else others[c] = k.toByte() }
        for (c in 0 until TABLE) if (byChar[c] < 0) plain(c.toChar()).code.let { if (it < TABLE && letters.indexOf(it.toChar()) >= 0) byChar[c] = letters.indexOf(it.toChar()).toByte() }
    }

    /** Every row is centred. */
    fun startOf(row: Int) = (columns - rows[row].length) / 2f

    fun has(c: Char) = letters.indexOf(c) >= 0

    private fun keyOf(c: Char): Byte = if (c.code < TABLE) byChar[c.code] else others[c] ?: -1

    /** The keys that write a word: "está" is e-s-t-a, and what has no key is left out ("don't" is d-o-n-t). */
    fun keysOf(word: String): ByteArray {
        val out = ByteArray(word.length)
        var n = 0
        for (c in word) {
            var k = keyOf(c)
            if (k < 0) k = keyOf(c.lowercaseChar())
            if (k >= 0) out[n++] = k
        }
        return if (n == out.size) out else out.copyOf(n)
    }

    /** How much of a language these keys can write, from 0 to 1. */
    fun reach(language: Language): Float = language.words.count { keysOf(it).size * 2 > it.length }.toFloat() / language.words.size

    fun nearest(px: Float, py: Float): Int {
        var best = 0
        var bestD = Float.MAX_VALUE
        for (k in 0 until size) {
            val d = sq(px - x[k]) + sq(py - y[k])
            if (d < bestD) { bestD = d; best = k }
        }
        return best
    }

    companion object {
        /** Height of a row, in key widths: what phones usually have. */
        const val ROW = 1.35f
        private const val TABLE = 0x180 // the Latin letters of Europe

        private val MARKED = listOf(
            "a" to "àáâãäåāăąæ", "c" to "çćĉċč", "d" to "ďđð", "e" to "èéêëēĕėęě", "g" to "ĝğġģ", "h" to "ĥħ", "i" to "ìíîïĩīĭįı", "j" to "ĵ",
            "k" to "ķ", "l" to "ĺļľŀł", "n" to "ñńņňŋ", "o" to "òóôõöøōŏőœ", "r" to "ŕŗř", "s" to "śŝşšß", "t" to "ţťŧþ", "u" to "ùúûüũūŭůűų",
            "w" to "ŵ", "y" to "ýÿŷ", "z" to "źżž",
        )
        private val PLAIN = CharArray(TABLE) { it.toChar() }.also { t -> for ((plain, marked) in MARKED) for (c in marked) t[c.code] = plain[0] }

        val SPANISH = of("qwertyuiop asdfghjklñ zxcvbnm")
        val ENGLISH = of("qwertyuiop asdfghjkl zxcvbnm")

        /** From its three rows, separated by spaces. The last one leaves room for shift and erase at its sides. */
        fun of(rows: String): Layout {
            val r = rows.split(' ')
            val letters = r.joinToString("")
            require(r.size == 3 && r.all { it.isNotEmpty() } && letters.all { it.isLetter() && it == it.lowercaseChar() } && letters.toSet().size == letters.length) { "not three rows of letters" }
            val columns = r.maxOf { it.length }
            require(columns in 8..12 && r[2].length <= columns - 2) { "too many keys, or too few" }
            return Layout(r)
        }

        /** The keys people expect for a language, when a file doesn't say. */
        fun usual(code: String): String = when (code) {
            "es", "gl", "eu", "ast" -> "qwertyuiop asdfghjklñ zxcvbnm"
            "de" -> "qwertzuiopü asdfghjklöä yxcvbnm"
            "cs", "sk", "sl", "hr", "bs", "hu" -> "qwertzuiop asdfghjkl yxcvbnm"
            "fr" -> "azertyuiop qsdfghjklm wxcvbn"
            else -> "qwertyuiop asdfghjkl zxcvbnm"
        }

        fun plain(c: Char): Char = if (c.code < TABLE) PLAIN[c.code] else when (c) { 'ș' -> 's'; 'ț' -> 't'; else -> c }
    }
}

internal fun sq(v: Float) = v * v
