package sigilo.engine

import kotlin.math.exp
import kotlin.math.ln

/** A language as the dictionaries folder has it: words with their cost (-ln of how often they appear), and what follows what. */
class Language(val code: String, wordsFile: String, pairsFile: String) {
    val words = ArrayList<String>()
    val cost = ArrayList<Float>()
    private val pairs = HashMap<Int, Following>()
    private val index = HashMap<String, Int>()

    private class Following(val total: Float, val next: IntArray, val count: FloatArray)

    init {
        for (line in wordsFile.lineSequence()) {
            val cut = line.lastIndexOf(' ')
            if (cut <= 0) continue
            index[line.substring(0, cut).lowercase()] = words.size
            words.add(line.substring(0, cut))
            cost.add(line.substring(cut + 1).toInt() / 100f)
        }
        for (line in pairsFile.lineSequence()) {
            if (line.isEmpty()) continue
            val parts = line.split(' ')
            val n = parts.size - 2
            val next = IntArray(n)
            val count = FloatArray(n)
            for (i in 0 until n) {
                val p = parts[i + 2]
                val colon = p.indexOf(':')
                next[i] = p.substring(0, colon).toInt()
                count[i] = p.substring(colon + 1).toFloat()
            }
            val order = next.indices.sortedBy { next[it] }
            pairs[parts[0].toInt().let { if (it < 0) START else it }] = Following(
                parts[1].toFloat(), IntArray(n) { next[order[it]] }, FloatArray(n) { count[order[it]] },
            )
        }
    }

    fun indexOf(word: String): Int = index[word.lowercase()] ?: -1

    /** -ln P(word | the word before it). [before] is null where a sentence starts. */
    fun costAfter(before: String?, word: Int): Float {
        val unigram = exp(-cost[word])
        // After a word this language doesn't have, it takes a step to get into it, as rare pairs do within one.
        val f = pairs[if (before == null) START else indexOf(before)] ?: return cost[word] + STEP
        var lo = 0
        var hi = f.next.size - 1
        var seen = 0f
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (f.next[mid] == word) { seen = f.count[mid]; break }
            if (f.next[mid] < word) lo = mid + 1 else hi = mid - 1
        }
        return -ln((seen + SMOOTHING * unigram) / (f.total + SMOOTHING))
    }

    /** The words that most often come next, as word indices. */
    fun likelyAfter(before: String?, limit: Int): List<Int> {
        val f = pairs[if (before == null) START else indexOf(before)] ?: return emptyList()
        return f.next.indices.sortedByDescending { f.count[it] }.take(limit).map { f.next[it] }
    }

    private companion object {
        const val START = -2
        // Both chosen on the development swipes, checking that the tap measurements didn't get worse.
        const val SMOOTHING = 300f
        const val STEP = 2f
    }
}

/** Every word that can be written on a layout, in all the languages at once, indexed for both decoders. */
class Lexicon(val layout: Layout, val languages: List<Language>) {
    val text = ArrayList<String>()
    val keys = ArrayList<ByteArray>()
    /** Index in [languages], or [PERSONAL]. */
    val language = ArrayList<Int>()
    /** Index of the word in its language. */
    val inLanguage = ArrayList<Int>()
    val cost = ArrayList<Float>()

    private val known = HashMap<String, ArrayList<Int>>()
    private val byEnds = Array(layout.size * layout.size) { ArrayList<Int>() }

    // The trie: a node is an index in these arrays. A node's words hang from it as a linked list.
    internal var child = IntArray(1 shl 18) { -1 }
    internal var sibling = IntArray(1 shl 18) { -1 }
    internal var key = ByteArray(1 shl 18)
    internal var firstWord = IntArray(1 shl 18) { -1 }
    internal var bestBelow = IntArray(1 shl 18) { -1 }
    internal val nextWord = ArrayList<Int>()
    private var nodes = 1

    init {
        languages.forEachIndexed { l, lang -> for (w in lang.words.indices) add(lang.words[w], l, w, lang.cost[w]) }
    }

    fun addPersonal(word: String) {
        if (idsOf(word).isEmpty() && layout.keysOf(word).isNotEmpty()) add(word, PERSONAL, -1, PERSONAL_COST)
    }

    fun idsOf(word: String): List<Int> = known[word.lowercase()] ?: emptyList()

    fun startingAndEnding(first: Int, last: Int): List<Int> = byEnds[first * layout.size + last]

    private fun add(word: String, lang: Int, inLang: Int, wordCost: Float) {
        val k = layout.keysOf(word)
        if (k.isEmpty()) return
        val id = text.size
        text.add(word); keys.add(k); language.add(lang); inLanguage.add(inLang); cost.add(wordCost)
        known.getOrPut(word.lowercase()) { ArrayList(1) }.add(id)
        byEnds[k.first() * layout.size + k.last()].add(id)
        var node = 0
        better(node, id)
        for (c in k) { node = childOf(node, c); better(node, id) }
        nextWord.add(firstWord[node])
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
