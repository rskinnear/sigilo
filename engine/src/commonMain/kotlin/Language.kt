package sigilo.engine

import kotlin.math.exp
import kotlin.math.ln

/**
 * The words of a language with their cost (-ln of how often they appear), and what follows what. It is made from two
 * texts: a "word cost" per line, the most common first, and "word total next:times next:times…" with the numbers of
 * those lines, where -1 is the start of a sentence. The second one may be empty.
 * What it reads can come from a file someone else made, so anything out of place throws [IllegalArgumentException].
 */
class Language(val code: String, wordsText: String, pairsText: String) {
    val words: Array<String>
    internal val cost: FloatArray
    private val index: HashMap<String, Int>

    // What follows word w is in next, from first[w] until last[w], ordered, and how many times, in times.
    // The start of a sentence is kept after the last word.
    private val first: IntArray
    private val last: IntArray
    private val total: FloatArray
    private val next: IntArray
    private val times: IntArray

    init {
        val lines = wordsText.count { it == '\n' } + 1
        require(lines <= MAX_WORDS + 1) { "too many words" }
        val words = ArrayList<String>(lines)
        val cost = FloatArray(lines)
        index = HashMap(lines * 4 / 3 + 1)
        var at = 0
        while (at < wordsText.length) {
            val end = wordsText.indexOf('\n', at).let { if (it < 0) wordsText.length else it }
            val cut = wordsText.lastIndexOf(' ', end - 1)
            if (cut > at) {
                val word = wordsText.substring(at, cut)
                require(isWord(word)) { "not a word" }
                cost[words.size] = Numbers(wordsText, cut + 1, end).last() / 100f
                index[word.lowercase()] = words.size
                words.add(word)
            }
            at = end + 1
        }
        require(words.isNotEmpty()) { "no words" }
        this.words = words.toTypedArray()
        this.cost = cost
        first = IntArray(words.size + 1)
        last = IntArray(words.size + 1)
        total = FloatArray(words.size + 1)
        var next = IntArray(pairsText.length / 6 + 16)
        var times = IntArray(next.size)
        var row = DoubleArray(256) // a word and its times in one number, which is what can be sorted without objects
        var used = 0
        at = 0
        while (at < pairsText.length) {
            val end = pairsText.indexOf('\n', at).let { if (it < 0) pairsText.length else it }
            if (end > at) {
                val numbers = Numbers(pairsText, at, end)
                val word = numbers.next(' ').let { if (it == -1) words.size else it }
                require(word in 0..words.size) { "a pair of a word that isn't there" }
                total[word] = numbers.next(' ').toFloat()
                first[word] = used
                var n = 0
                while (numbers.more()) {
                    val after = numbers.next(':')
                    val seen = numbers.next(' ')
                    require(after in words.indices && seen >= 0) { "a pair of a word that isn't there" }
                    if (n == row.size) row = row.copyOf(n * 2)
                    row[n++] = after * SHIFT + seen
                }
                row.sort(0, n)
                if (used + n > next.size) { next = next.copyOf((used + n) * 2); times = times.copyOf(next.size) }
                for (i in 0 until n) { next[used] = (row[i] / SHIFT).toInt(); times[used] = (row[i] - next[used] * SHIFT).toInt(); used++ }
                last[word] = used
            }
            at = end + 1
        }
        this.next = next.copyOf(used)
        this.times = times.copyOf(used)
    }

    fun costOf(word: Int) = cost[word]
    fun indexOf(word: String): Int = index[word] ?: index[word.lowercase()] ?: -1

    private fun entry(before: String?) = if (before == null) words.size else indexOf(before)

    /** -ln P(word | the word before it). [before] is null where a sentence starts. */
    fun costAfter(before: String?, word: Int): Float {
        val e = entry(before)
        // After a word this language doesn't have, it takes a step to get into it, as rare pairs do within one.
        if (e < 0 || first[e] == last[e]) return cost[word] + STEP
        var lo = first[e]
        var hi = last[e] - 1
        var seen = 0f
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (next[mid] == word) { seen = times[mid].toFloat(); break }
            if (next[mid] < word) lo = mid + 1 else hi = mid - 1
        }
        return -ln((seen + SMOOTHING * exp(-cost[word])) / (total[e] + SMOOTHING))
    }

    /** The words that most often come next, as word indices. */
    fun likelyAfter(before: String?, limit: Int): List<Int> {
        val e = entry(before)
        if (e < 0) return emptyList()
        return (first[e] until last[e]).sortedByDescending { times[it] }.take(limit).map { next[it] }
    }

    /** Reads whole numbers off a line without cutting it in pieces. */
    private class Numbers(val text: String, var at: Int, val end: Int) {
        fun more() = at < end
        fun last() = next('\n')
        fun next(until: Char): Int {
            val negative = at < end && text[at] == '-'
            if (negative) at++
            val from = at
            var n = 0
            while (at < end && text[at] != until) {
                val d = text[at] - '0'
                require(d in 0..9 && at - from < 9) { "not a number" }
                n = n * 10 + d
                at++
            }
            require(at > from) { "a number is missing" }
            at++
            return if (negative) -n else n
        }
    }

    companion object {
        const val MAX_WORDS = 100_000
        private const val MAX_LETTERS = 40
        private const val SHIFT = 1073741824.0 // 2^30, more than any count: they have nine digits at most
        // Both chosen on the development swipes, checking that the tap measurements didn't get worse.
        private const val SMOOTHING = 300f
        private const val STEP = 2f

        private fun isWord(w: String) = w.length <= MAX_LETTERS && w[0].isLetter() && w.all { it.isLetter() || it in "'’-·" }

        /**
         * From a plain list: a word per line, with how many times it was seen if that is known, as in FrequencyWords.
         * What isn't a word is left out. Without counts, the first ones are taken as the most common.
         */
        fun fromList(code: String, text: String): Language {
            val seen = LinkedHashMap<String, Double>()
            var line = 0
            for (raw in text.lineSequence()) {
                val parts = raw.trim().trimStart('\uFEFF').split(' ', '\t', ',', ';').filter { it.isNotEmpty() }
                val word = parts.firstOrNull() ?: continue
                line++
                if (parts.size > 2 || !isWord(word) || (word.length == 1 && line > 200)) continue
                val times = if (parts.size == 2) parts[1].toDoubleOrNull()?.takeIf { it > 0 } ?: continue else 1e6 / (line + 3)
                if (word !in seen) seen[word] = times
                if (seen.size >= 4 * MAX_WORDS) break
            }
            require(seen.size >= 100) { "too few words" }
            val top = seen.entries.sortedByDescending { it.value }.take(60_000)
            val sum = top.sumOf { it.value }
            return Language(code, top.joinToString("\n") { "${it.key} ${(-100 * ln(it.value / sum)).toInt()}" }, "")
        }
    }
}
