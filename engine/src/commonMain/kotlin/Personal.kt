package sigilo.engine

import kotlin.math.exp
import kotlin.math.ln

/**
 * What the keyboard learned from one person. It is only counts, it lives where the app keeps it, and it can be
 * read, exported, turned off and erased. Nothing here knows how to send anything.
 */
class Personal {
    var enabled = false
    private val words = HashMap<String, Int>()
    private val pairs = HashMap<String, HashMap<String, Int>>()
    private var total = 0

    fun learn(before: String?, word: String) {
        if (!enabled || word.none { it.isLetter() }) return
        words[word] = (words[word] ?: 0) + 1
        total++
        val next = pairs.getOrPut(before?.lowercase() ?: START) { HashMap() }
        next[word] = (next[word] ?: 0) + 1
    }

    fun timesWritten(word: String): Int = words[word] ?: 0

    fun knows(word: String): Boolean = enabled && word in words

    /** Takes back a word that was corrected or erased right after. */
    fun unlearn(before: String?, word: String) {
        val n = words[word] ?: return
        if (n > 1) words[word] = n - 1 else words.remove(word)
        total--
        pairs[before?.lowercase() ?: START]?.let { next ->
            val c = next[word] ?: return@let
            if (c > 1) next[word] = c - 1 else next.remove(word)
        }
    }

    fun forget(word: String) {
        total -= words.remove(word) ?: 0
        pairs.values.forEach { it.remove(word) }
        pairs.remove(word.lowercase())
    }

    fun clear() { words.clear(); pairs.clear(); total = 0 }

    fun known(): List<Pair<String, Int>> = words.entries.sortedByDescending { it.value }.map { it.key to it.value }

    fun likelyAfter(before: String?): List<String> =
        if (!enabled) emptyList()
        else pairs[before ?: START]?.entries?.sortedByDescending { it.value }?.take(6)?.map { it.key } ?: emptyList()

    /** Mixes the general cost with the person's own habits. They weigh more as more is known, up to 40%. */
    fun blend(base: Float, before: String?, word: String): Float {
        if (!enabled || total == 0) return base
        val general = exp(-base)
        val own = (words[word] ?: 0).toFloat() / total
        val next = pairs[before ?: START]
        val seen = next?.values?.sum() ?: 0
        val after = ((next?.get(word) ?: 0) + 5f * own) / (seen + 5f)
        val weight = 0.4f * total / (total + 300f)
        return -ln((1 - weight) * general + weight * after)
    }

    fun export(): String = pairs.entries.flatMap { (b, next) -> next.map { (w, n) -> "$b\t$w\t$n" } }.joinToString("\n")

    fun import(data: String) {
        clear()
        for (line in data.lineSequence()) {
            val (before, word, count) = line.split('\t').takeIf { it.size == 3 } ?: continue
            val n = count.toIntOrNull()?.takeIf { it > 0 } ?: continue
            pairs.getOrPut(before) { HashMap() }[word] = n
            words[word] = (words[word] ?: 0) + n
            total += n
        }
    }

    private companion object { const val START = "^" }
}
