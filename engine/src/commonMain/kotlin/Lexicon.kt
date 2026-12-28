package sigilo.engine

/** Every word that can be written on a layout, in all the languages at once, indexed for both decoders. */
class Lexicon(val layout: Layout, val languages: List<Language>) {
    private val all = languages.sumOf { it.words.size }
    internal val text = ArrayList<String>(all + 64)
    internal val keys = ArrayList<ByteArray>(all + 64)
    /** Index in [languages], or [PERSONAL]. */
    internal val language = Ints(all + 64)
    internal val cost = Floats(all + 64)

    /** Where each language starts: its word w is the word starts[l] + w. */
    private val starts = IntArray(languages.size)
    private val personal = HashMap<String, Int>()
    private val byEnds = Array(layout.size * layout.size) { Ints(8) }

    // The trie: a node is an index in these arrays. A node's words hang from it as a linked list.
    internal var child = IntArray(1 shl 18) { -1 }
    internal var sibling = IntArray(1 shl 18) { -1 }
    internal var key = ByteArray(1 shl 18)
    internal var firstWord = IntArray(1 shl 18) { -1 }
    internal var bestBelow = IntArray(1 shl 18) { -1 }
    internal val nextWord = Ints(all + 64)
    private var nodes = 1

    init {
        languages.forEachIndexed { l, lang ->
            starts[l] = text.size
            for (w in lang.words.indices) add(lang.words[w], l, lang.cost[w])
        }
    }

    val size get() = text.size
    fun textOf(id: Int) = text[id]

    /** Index of the word in its language. */
    internal fun inLanguage(id: Int) = id - starts[language[id]]

    fun addPersonal(word: String) {
        if (idsOf(word).isEmpty() && layout.keysOf(word).isNotEmpty()) {
            personal[word.lowercase()] = text.size
            add(word, PERSONAL, PERSONAL_COST)
        }
    }

    /** Whether it is in a dictionary, and not only among the person's words. */
    fun inLanguages(word: String) = languages.any { it.indexOf(word) >= 0 }

    fun idsOf(word: String): List<Int> {
        val lower = word.lowercase()
        val out = ArrayList<Int>(2)
        for (l in languages.indices) {
            val w = languages[l].indexOf(lower)
            if (w >= 0 && keys[starts[l] + w].isNotEmpty()) out.add(starts[l] + w)
        }
        personal[lower]?.let(out::add)
        return out
    }

    internal fun startingAndEnding(first: Int, last: Int): Ints = byEnds[first * layout.size + last]

    /** The letters without a key of their own that these languages use, by the key they are on, the most common first. */
    fun accents(): Map<Char, String> {
        val seen = HashMap<Char, Float>()
        for (id in 0 until text.size) for (c in text[id]) if (c > '\u007f' && c.isLetter()) {
            val l = c.lowercaseChar()
            if (!layout.has(l) && Layout.plain(l).let { it != l && layout.has(it) }) seen[l] = (seen[l] ?: 0f) + kotlin.math.exp(-cost[id])
        }
        return seen.entries.filter { it.value > 1e-5f }.sortedByDescending { it.value }.groupBy({ Layout.plain(it.key) }, { it.key }).mapValues { it.value.joinToString("") }
    }

    private fun add(word: String, lang: Int, wordCost: Float) {
        val k = layout.keysOf(word)
        val id = text.size
        text.add(word); keys.add(k); language.add(lang); cost.add(wordCost); nextWord.add(-1)
        if (k.isEmpty()) return // a sign or a letter of another alphabet: it can't be written with these keys
        byEnds[k.first() * layout.size + k.last()].add(id)
        var node = 0
        better(node, id)
        for (c in k) { node = childOf(node, c); better(node, id) }
        nextWord[id] = firstWord[node]
        firstWord[node] = id
    }

    private fun better(node: Int, id: Int) {
        if (bestBelow[node] < 0 || cost[id] < cost[bestBelow[node]]) bestBelow[node] = id
    }

    private fun childOf(node: Int, k: Byte): Int {
        var c = child[node]
        while (c >= 0) { if (key[c] == k) return c; c = sibling[c] }
        if (nodes == child.size) grow()
        key[nodes] = k
        sibling[nodes] = child[node]
        child[node] = nodes
        return nodes++
    }

    private fun grow() {
        val n = child.size
        fun IntArray.more() = copyOf(n * 2).also { it.fill(-1, n) }
        child = child.more(); sibling = sibling.more(); firstWord = firstWord.more(); bestBelow = bestBelow.more()
        key = key.copyOf(n * 2)
    }

    companion object {
        const val PERSONAL = -1
        const val PERSONAL_COST = 11f
    }
}
