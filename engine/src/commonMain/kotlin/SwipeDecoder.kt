package sigilo.engine

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Finds the word a finger drew. Each word has an ideal path, the line through its letters, and the trace is compared
 * with the paths of the words that start and end near it (the idea of SHARK2, Kristensson and Zhai, 2004).
 * How much each difference matters is not a guess: [weights] are learned from real swipes, see Eval.kt.
 */
class SwipeDecoder(private val lexicon: Lexicon) {
    private val layout = lexicon.layout
    var weights: FloatArray = DEFAULT_WEIGHTS

    private val tx = FloatArray(POINTS)
    private val ty = FloatArray(POINTS)
    private val wx = FloatArray(POINTS)
    private val wy = FloatArray(POINTS)
    private val warpA = FloatArray(POINTS + 1)
    private val warpB = FloatArray(POINTS + 1)
    private val toKey = Array(layout.size) { FloatArray(POINTS) }

    class Scored(val id: Int, val features: FloatArray)

    fun decode(xs: FloatArray, ys: FloatArray, context: Context, limit: Int = 4): List<Candidate> {
        val found = compare(xs, ys, context).map { Candidate(lexicon.text[it.id], cost(it.features)) }
        return best(found, limit)
    }

    fun cost(f: FloatArray): Float {
        var s = 0f
        for (i in f.indices) s += weights[i] * f[i]
        return s
    }

    /** Every word that could be, with what sets it apart from the trace. */
    fun compare(xs: FloatArray, ys: FloatArray, context: Context): List<Scored> {
        if (xs.size < 2) return emptyList()
        val length = resample(xs, ys, xs.size, tx, ty)
        for (k in 0 until layout.size) for (i in 0 until POINTS) {
            toKey[k][i] = sq(tx[i] - layout.x[k]) + sq(ty[i] - layout.y[k])
        }
        val firsts = (0 until layout.size).filter { toKey[it][0] < sq(REACH) }
        val lasts = (0 until layout.size).filter { toKey[it][POINTS - 1] < sq(REACH) }
        val out = ArrayList<Scored>()
        for (a in firsts) for (b in lasts) for (i in 0 until lexicon.startingAndEnding(a, b).size) {
            val id = lexicon.startingAndEnding(a, b)[i]
            val keys = lexicon.keys[id]
            val ideal = pathLength(keys)
            if (abs(ideal - length) > 1.6f + 0.45f * max(ideal, length)) continue
            val near = alongKeys(keys)
            if (near > 1.4f * keys.size + 1f) continue
            out.add(Scored(id, features(keys, ideal, length, near, context.cost(id))))
        }
        return out
    }

    private fun features(keys: ByteArray, ideal: Float, length: Float, near: Float, language: Float): FloatArray {
        val px = FloatArray(keys.size) { layout.x[keys[it].toInt()] }
        val py = FloatArray(keys.size) { layout.y[keys[it].toInt()] }
        resample(px, py, keys.size, wx, wy)
        var place = 0f
        for (i in 0 until POINTS) place += sq(tx[i] - wx[i]) + sq(ty[i] - wy[i])
        val warp = warped()
        val ends = toKey[keys.first().toInt()][0] + toKey[keys.last().toInt()][POINTS - 1]
        val size = 1f + min(length, 25f) / 5f
        return floatArrayOf(
            sqrt(place / POINTS),
            shape(ideal, length),
            sqrt(warp / POINTS),
            warp / POINTS * size,
            near / keys.size,
            near,
            ends,
            abs(ln((length + 1f) / (ideal + 1f))),
            language,
        )
    }

    /** The least the trace strays from the letters, passing by them in order. */
    private fun alongKeys(keys: ByteArray): Float {
        var prev = warpA
        var cur = warpB
        for (i in 0 until POINTS) prev[i] = toKey[keys[0].toInt()][min(i, 2)].let { if (i <= 2) it else Float.MAX_VALUE / 4 }
        for (i in 1 until POINTS) prev[i] = min(prev[i], prev[i - 1])
        for (k in 1 until keys.size) {
            val d = toKey[keys[k].toInt()]
            var least = Float.MAX_VALUE / 4
            for (i in 0 until POINTS) {
                least = min(least, prev[i] + d[i])
                cur[i] = least
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[POINTS - 1]
    }

    /** Distance between trace and path letting one run ahead of the other: fingers slow down and cut corners. */
    private fun warped(): Float {
        var prev = warpA
        var cur = warpB
        prev.fill(HUGE); prev[0] = 0f
        for (i in 1..POINTS) {
            cur.fill(HUGE)
            for (j in max(1, i - BAND)..min(POINTS, i + BAND)) {
                val d = sq(tx[i - 1] - wx[j - 1]) + sq(ty[i - 1] - wy[j - 1])
                cur[j] = d + min(prev[j - 1], min(prev[j], cur[j - 1]))
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[POINTS]
    }

    /** The same comparison once both are centred, so that swiping a bit to one side doesn't matter. */
    private fun shape(ideal: Float, length: Float): Float {
        var ax = 0f; var ay = 0f; var bx = 0f; var by = 0f
        for (i in 0 until POINTS) { ax += tx[i]; ay += ty[i]; bx += wx[i]; by += wy[i] }
        val dx = (ax - bx) / POINTS
        val dy = (ay - by) / POINTS
        var s = 0f
        for (i in 0 until POINTS) s += sq(tx[i] - wx[i] - dx) + sq(ty[i] - wy[i] - dy)
        return sqrt(s / POINTS) / (1f + min(ideal, length) / 10f)
    }

    private fun pathLength(keys: ByteArray): Float {
        var s = 0f
        for (i in 1 until keys.size) s += between[keys[i - 1] * layout.size + keys[i]]
        return s
    }

    private val between = FloatArray(layout.size * layout.size) {
        val a = it / layout.size
        val b = it % layout.size
        sqrt(sq(layout.x[a] - layout.x[b]) + sq(layout.y[a] - layout.y[b]))
    }

    companion object {
        const val POINTS = 32
        private const val BAND = 6
        private const val HUGE = 1e9f
        /** How far from the trace's ends, in key widths, the first and last letters can be. */
        private const val REACH = 1.75f
        val FEATURES = listOf("place", "shape", "warp", "warpSum", "near", "nearSum", "ends", "length", "language")
        /** From `./dev eval train`: 4,000 real swipes of the FUTO dataset. */
        val DEFAULT_WEIGHTS =
            floatArrayOf(1.547f, 3.173f, 0.365f, 2.298f, 0.751f, 0.639f, 1.361f, 1.870f, 0.562f)

        /** Puts [POINTS] points at equal distances along a line, and returns its length. */
        fun resample(xs: FloatArray, ys: FloatArray, n: Int, outX: FloatArray, outY: FloatArray): Float {
            var length = 0f
            for (i in 1 until n) length += sqrt(sq(xs[i] - xs[i - 1]) + sq(ys[i] - ys[i - 1]))
            outX[0] = xs[0]; outY[0] = ys[0]
            val step = length / (POINTS - 1)
            var made = 1
            var walked = 0f
            for (i in 1 until n) {
                val d = sqrt(sq(xs[i] - xs[i - 1]) + sq(ys[i] - ys[i - 1]))
                while (made < POINTS - 1 && d > 0 && walked + d >= made * step) {
                    val t = (made * step - walked) / d
                    outX[made] = xs[i - 1] + t * (xs[i] - xs[i - 1])
                    outY[made] = ys[i - 1] + t * (ys[i] - ys[i - 1])
                    made++
                }
                walked += d
            }
            while (made < POINTS) { outX[made] = xs[n - 1]; outY[made] = ys[n - 1]; made++ }
            return length
        }
    }
}
