package sigilo.engine

/** Where the letters are. The unit is the width of a key, on both axes, so distances are real ones. */
class Layout(val name: String, val letters: String, val x: FloatArray, val y: FloatArray) {
    private val byChar = HashMap<Char, Int>().also { m -> letters.forEachIndexed { i, c -> m[c] = i } }
    val size get() = letters.length

    /** The keys that write a word: "está" is e-s-t-a, and what has no key is left out ("don't" is d-o-n-t). */
    fun keysOf(word: String): ByteArray {
        val out = ArrayList<Byte>(word.length)
        for (raw in word.lowercase()) {
            val key = byChar[raw] ?: byChar[plain(raw)] ?: continue
            out.add(key.toByte())
        }
        return out.toByteArray()
    }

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

        val SPANISH = rows("es", "qwertyuiop" to 0f, "asdfghjklñ" to 0f, "zxcvbnm" to 1.5f)
        val ENGLISH = rows("en", "qwertyuiop" to 0f, "asdfghjkl" to 0.5f, "zxcvbnm" to 1.5f)

        val GERMAN = rows("de", "qwertzuiop" to 0f, "asdfghjkl" to 0.5f, "yxcvbnm" to 1.5f)

        fun rows(name: String, vararg rows: Pair<String, Float>): Layout {
            val letters = rows.joinToString("") { it.first }
            val x = FloatArray(letters.length)
            val y = FloatArray(letters.length)
            var i = 0
            rows.forEachIndexed { r, (keys, offset) ->
                for (c in keys.indices) { x[i] = offset + c + 0.5f; y[i] = (r + 0.5f) * ROW; i++ }
            }
            return Layout(name, letters, x, y)
        }

        fun plain(c: Char): Char = when (c) {
            'á', 'à', 'â', 'ã', 'ä' -> 'a'
            'é', 'è', 'ê', 'ë' -> 'e'
            'í', 'ì', 'î', 'ï' -> 'i'
            'ó', 'ò', 'ô', 'õ', 'ö' -> 'o'
            'ú', 'ù', 'û', 'ü' -> 'u'
            'ñ' -> 'n'
            'ç' -> 'c'
            'ß' -> 's'
            else -> c
        }
    }
}

internal fun sq(v: Float) = v * v
