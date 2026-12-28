package sigilo.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** What was written before the word: it says how likely each word is, and in which language. */
class Context(private val lexicon: Lexicon, private val personal: Personal, before: List<String>) {
    private val previous: String? = before.lastOrNull()?.lowercase()
    private val languageCost: FloatArray = languageCosts(before)

    /** -ln P(word | context), blending the language and what the person tends to write. */
    fun cost(id: Int): Float {
        val l = lexicon.language[id]
        val base = if (l == Lexicon.PERSONAL) if (personal.knows(lexicon.text[id])) lexicon.cost[id] else FORGOTTEN
        else languageCost[l] + lexicon.languages[l].costAfter(previous, lexicon.inLanguage(id))
        return personal.blend(base, previous, lexicon.text[id])
    }

    /** How likely each language is, from the last words. Never zero: "voy a hacer el deploy" is a normal sentence. */
    private fun languageCosts(before: List<String>): FloatArray {
        val langs = lexicon.languages
        val score = FloatArray(langs.size)
        score[0] += HOME // the first one is the person's own
        var weight = 1f
        for (w in before.takeLast(6).asReversed()) {
            val costs = langs.map { l -> l.indexOf(w).let { if (it < 0) UNKNOWN else min(l.cost[it], UNKNOWN) } }
            for (l in langs.indices) score[l] -= weight * costs[l]
            weight *= 0.8f
        }
        val top = score.maxOrNull() ?: 0f
        val p = FloatArray(langs.size) { exp(max(score[it] - top, -30f)) }
        val sum = p.sum()
        return FloatArray(langs.size) { -ln((1 - FLOOR * langs.size) * p[it] / sum + FLOOR) }
    }

    /** What may come next, before anything of it is written. */
    fun next(limit: Int): List<Candidate> {
        val ids = LinkedHashSet<Int>()
        lexicon.languages.forEach { l ->
            l.likelyAfter(previous, 12).forEach { w -> lexicon.idsOf(l.words[w]).let(ids::addAll) }
        }
        personal.likelyAfter(previous).forEach { ids.addAll(lexicon.idsOf(it)) }
        // Nothing is known to follow "parce" or "jajaja": then what starts sentences, and if not, what is most common.
        if (ids.size < limit) lexicon.languages.forEach { l -> l.likelyAfter(null, 12).forEach { ids.addAll(lexicon.idsOf(l.words[it])) } }
        if (ids.size < limit) lexicon.languages.forEach { l -> for (w in 0 until min(12, l.words.size)) ids.addAll(lexicon.idsOf(l.words[w])) }
        return best(ids.map { Candidate(lexicon.text[it], cost(it)) }, limit)
    }

    private companion object {
        const val UNKNOWN = 15f
        const val FORGOTTEN = 40f
        const val FLOOR = 0.06f
        const val HOME = 0.5f
    }
}

/** A word the decoder proposes. The lower the cost, the better. */
class Candidate(val text: String, val cost: Float, val completion: Boolean = false)

/** The best ones, each word once even when two languages have it. */
internal fun best(all: List<Candidate>, limit: Int): List<Candidate> {
    val seen = HashSet<String>()
    return all.sortedBy { it.cost }.filter { seen.add(it.text.lowercase()) }.take(limit)
}
