package sigilo.engine

import kotlin.math.max
import kotlin.math.min

class TapResult(
    /** What the keys under the finger say, letter by letter. */
    val typed: String,
    val candidates: List<Candidate>,
    /** The word to put in place of [typed], or null to leave it as it is. */
    val correction: String?,
)

/**
 * Finds the words that explain a series of taps. It looks at where the finger fell and not at which key it hit, and
 * weighs that against how likely each word is there.
 */
class TapDecoder(private val lexicon: Lexicon) {
    private val layout = lexicon.layout
    private val rows = Array(MAX_TAPS + 5) { FloatArray(MAX_TAPS + 1) }

    fun decode(xs: FloatArray, ys: FloatArray, context: Context, limit: Int = 3): TapResult {
        val n = xs.size
        val typed = CharArray(n) { layout.letters[layout.nearest(xs[it], ys[it])] }.concatToString()
        if (n == 0 || n > MAX_TAPS) return TapResult(typed, emptyList(), null)

        val tap = Array(n) { i -> FloatArray(layout.size) { k -> tapCost(xs[i], ys[i], k) } }
        val hit = IntArray(n) { layout.nearest(xs[it], ys[it]) }
        for (i in 0 until n) for (k in 0 until layout.size) if (soundsLike(layout.letters[hit[i]], layout.letters[k])) {
            tap[i][k] = min(tap[i][k], tap[i][hit[i]] + SOUND)
        }

        val found = ArrayList<Candidate>()
        val spatial = HashMap<String, Float>()
        // A tap too many usually lands next to the one before or after it. Far from both, it was meant.
        val extra = FloatArray(n) { i ->
            val beside = listOf(i - 1, i + 1).any { it in 0 until n && sq(xs[i] - xs[it]) + sq(ys[i] - ys[it]) < 2.2f }
            if (beside) EXTRA_BESIDE else EXTRA_FAR
        }
        val search = Search(n, tap, extra, context, found, spatial, limit + 5)
        rows[0][0] = 0f
        for (j in 1..n) rows[0][j] = rows[0][j - 1] + extra[j - 1]
        search.children(0, 0, -1)

        val literalSpatial = (0 until n).sumOf { tap[it][hit[it]].toDouble() }.toFloat()
        val ranked = best(found, limit + 2)
        return TapResult(typed, ranked.take(limit), correction(typed, literalSpatial, ranked, spatial, context))
    }

    private fun correction(
        typed: String, literalSpatial: Float, ranked: List<Candidate>, spatial: Map<String, Float>, context: Context,
    ): String? {
        val top = ranked.firstOrNull { !it.completion } ?: return null
        if (top.text.lowercase() == typed) return top.text.takeIf { it != typed }
        val asIs = lexicon.idsOf(typed).minOfOrNull { context.cost(it) }
        val literal = literalSpatial + LANGUAGE * (asIs ?: (UNKNOWN + UNKNOWN_LETTER * typed.length))
        val onlyAccents = layout.keysOf(top.text).contentEquals(layout.keysOf(typed))
        val margin = when {
            asIs == null -> 0f
            onlyAccents -> ACCENT_MARGIN
            else -> KNOWN_MARGIN
        }
        // A single letter says too little to change it for another word.
        if (typed.length == 1 && !onlyAccents) return null
        if ((spatial[top.text] ?: 0f) - literalSpatial > MAX_CHANGE + typed.length) return null
        return top.text.takeIf { top.cost + margin < literal }
    }

    private inner class Search(
        val n: Int, val tap: Array<FloatArray>, val extra: FloatArray, val context: Context,
        val found: ArrayList<Candidate>, val spatial: HashMap<String, Float>, val keep: Int,
    ) {
        private val top = FloatArray(keep) { Float.MAX_VALUE }
        private val spatialLimit = min(5f + 1.7f * n, 17f)

        fun children(node: Int, depth: Int, last: Int, beforeLast: Int = -1) {
            if (depth >= n + 3) return
            var c = lexicon.child[node]
            while (c >= 0) { visit(c, depth + 1, last, beforeLast); c = lexicon.sibling[c] }
        }

        private fun visit(node: Int, depth: Int, last: Int, beforeLast: Int) {
            val k = lexicon.key[node].toInt()
            val up = rows[depth - 1]
            val row = rows[depth]
            val missed = when {
                k == last -> MISSED_DOUBLE
                layout.letters[k] == 'h' -> MISSED_H
                else -> MISSED
            }
            row[0] = up[0] + missed
            var least = row[0]
            for (j in 1..n) {
                var v = min(up[j - 1] + tap[j - 1][k], min(up[j] + missed, row[j - 1] + extra[j - 1]))
                if (depth > 1 && j > 1) v = min(v, rows[depth - 2][j - 2] + tap[j - 1][last] + tap[j - 2][k] + SWAPPED)
                row[j] = v
                least = min(least, v)
            }
            if (least > spatialLimit) return
            // Context can make a word more likely than its frequency says, so only part of that is counted on.
            val hope = LANGUAGE * 0.45f * lexicon.cost[lexicon.bestBelow[node]]
            if (least + hope > top[keep - 1]) return

            var id = lexicon.firstWord[node]
            if (id >= 0 && row[n] <= spatialLimit) while (id >= 0) {
                val cost = row[n] + LANGUAGE * context.cost(id)
                offer(Candidate(lexicon.text[id], cost), row[n])
                id = lexicon.nextWord[id]
            }
            if (n >= 2 && depth >= n && row[n] < 6f) {
                val b = lexicon.bestBelow[node]
                val more = lexicon.keys[b].size - depth
                if (more > 0) offer(
                    Candidate(lexicon.text[b], row[n] + LANGUAGE * context.cost(b) + COMPLETE + 0.4f * more, true), null,
                )
            }
            children(node, depth, k, last)
        }

        private fun offer(c: Candidate, space: Float?) {
            if (c.cost >= top[keep - 1]) return
            found.add(c)
            if (space != null) spatial[c.text] = min(space, spatial[c.text] ?: Float.MAX_VALUE)
            var i = keep - 1
            while (i > 0 && top[i - 1] > c.cost) { top[i] = top[i - 1]; i-- }
            top[i] = c.cost
        }
    }

    /** -ln of how likely a finger that wanted this key falls there. Flat far away: any key can be hit by accident. */
    private fun tapCost(px: Float, py: Float, k: Int): Float =
        min((sq((px - layout.x[k]) / SPREAD_X) + sq((py - layout.y[k]) / SPREAD_Y)) / 2, FAR)

    private fun soundsLike(a: Char, b: Char): Boolean = a != b && SOUNDS.any { a in it && b in it }

    companion object {
        const val MAX_TAPS = 28
        const val LANGUAGE = 0.85f
        private const val SPREAD_X = 0.36f
        private const val SPREAD_Y = 0.48f
        private const val FAR = 8.5f
        private const val SOUND = 4.5f
        private const val EXTRA_BESIDE = 5.5f
        private const val EXTRA_FAR = 8f
        private const val MISSED = 6.5f
        private const val MISSED_DOUBLE = 3.5f
        private const val MISSED_H = 4f
        private const val SWAPPED = 4.5f
        private const val COMPLETE = 1.5f
        private const val UNKNOWN = 13f
        private const val UNKNOWN_LETTER = 0.9f
        private const val KNOWN_MARGIN = 3f
        private const val ACCENT_MARGIN = 0.5f
        private const val MAX_CHANGE = 9f
        private val SOUNDS = listOf("bv", "scz", "gj", "yl", "kqc")
    }
}
