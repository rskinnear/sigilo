package sigilo.engine

import java.io.File
import java.util.zip.ZipFile
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random
import kotlin.random.asJavaRandom

/** One that comes with the app, or one that can be added to it. */
private fun language(code: String): Language {
    if (File("dictionaries/$code.words.txt").exists()) return Language(code, File("dictionaries/$code.words.txt").readText(), File("dictionaries/$code.pairs.txt").readText())
    ZipFile("languages/$code.sigilo").use { zip ->
        fun part(name: String) = zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }.decodeToString()
        return Language(code, part("words.txt"), part("pairs.txt"))
    }
}

private class Swipe(val word: String, val before: List<String>, val xs: FloatArray, val ys: FloatArray)

private fun swipes(split: String, every: Int, offset: Int = 0): List<Swipe> =
    File("data/eval/swipes.$split.tsv").readLines().filterIndexed { i, _ -> i % every == offset }.map { line ->
        val (word, before, _, pts) = line.split('\t')
        val p = pts.split(' ').map { it.split(',') }
        Swipe(word, before.split(' ').filter { it.isNotEmpty() },
            FloatArray(p.size) { p[it][0].toFloat() }, FloatArray(p.size) { p[it][1].toFloat() })
    }

private fun pct(a: Int, b: Int) = "%.1f%%".format(100.0 * a / maxOf(b, 1))

fun main(args: Array<String>) {
    val start = System.currentTimeMillis()
    for (mode in args) when (mode) {
        // One language alone, to know what having both at once costs.
        "taps-es-only" -> taps("es", listOf("es"))
        "taps-en-only" -> taps("en", listOf("en"))
        "swipes-dev-only" -> swipesReal("dev", 4, listOf("en"))
        "swipes-es-only" -> swipesDrawn(listOf("es"))
        "swipes-dev" -> swipesReal("dev", 4)
        "taps-es" -> taps("es")
        "taps-en" -> taps("en")
        "swipes" -> swipesReal("test", 2)
        "swipes-es" -> swipesDrawn()
        "train" -> train()
        // Any language: "taps:de:de" alone, "swipes:de:es+en+de" with others.
        else -> mode.split(':').let { (what, code, codes) ->
            if (what == "taps") taps(code, codes.split('+')) else swipesDrawn(codes.split('+'), code)
        }
    }
    println("%.1f s".format((System.currentTimeMillis() - start) / 1000.0))
}

/** Real people swiping English sentences. The words before are given, as if they had come out right. */
private fun swipesReal(split: String, every: Int, codes: List<String> = listOf("en", "es")) {
    val lexicon = Lexicon(Layout.ENGLISH, codes.map(::language))
    val decoder = SwipeDecoder(lexicon)
    val all = swipes(split, every, 1)
    report("real swipes, $split, $codes", lexicon, decoder, all)
}

private fun report(name: String, lexicon: Lexicon, decoder: SwipeDecoder, all: List<Swipe>) {
    val personal = Personal()
    var first = 0; var top3 = 0; var unknown = 0
    val misses = ArrayList<String>()
    val t = System.nanoTime()
    for (s in all) {
        val c = decoder.decode(s.xs, s.ys, Context(lexicon, personal, s.before), 4).map { it.text.lowercase() }
        if (lexicon.idsOf(s.word).isEmpty()) unknown++
        if (c.firstOrNull() == s.word) first++ else misses.add("${s.word}>${c.firstOrNull()}")
        if (s.word in c.take(3)) top3++
    }
    val ms = (System.nanoTime() - t) / 1e6 / all.size
    println("$name: ${all.size} words, first ${pct(first, all.size)}, in the first three ${pct(top3, all.size)}, " +
        "not in the dictionary ${pct(unknown, all.size)}, ${"%.1f".format(ms)} ms each")
    println("  misses: " + misses.shuffled(Random(1)).take(25).joinToString(" "))
}

/** Spanish has no public swipes, so these are drawn: a path that misses each letter a bit and rounds the corners. */
private fun layoutOf(code: String) = Layout.of(Layout.usual(code))

private fun swipesDrawn(codes: List<String> = listOf("es", "en"), code: String = "es") {
    val lexicon = Lexicon(layoutOf(code), codes.map(::language))
    val rnd = Random(7).asJavaRandom()
    val all = File("data/eval/$code.txt").readLines().take(500).flatMap { line ->
        val words = line.split(' ')
        words.mapIndexedNotNull { i, w ->
            val keys = lexicon.layout.keysOf(w)
            if (keys.size < 2) return@mapIndexedNotNull null
            val x = FloatArray(keys.size) { (lexicon.layout.x[keys[it].toInt()] + rnd.nextGaussian() * 0.3).toFloat() }
            val y = FloatArray(keys.size) { (lexicon.layout.y[keys[it].toInt()] + rnd.nextGaussian() * 0.35).toFloat() }
            val ax = FloatArray(SwipeDecoder.POINTS); val ay = FloatArray(SwipeDecoder.POINTS)
            SwipeDecoder.resample(x, y, keys.size, ax, ay)
            fun smooth(a: FloatArray) = FloatArray(a.size) { j ->
                if (j == 0 || j == a.size - 1) a[j] else (a[j - 1] + a[j] + a[j + 1]) / 3
            }
            Swipe(w, words.take(i), smooth(ax), smooth(ay))
        }
    }
    report("drawn swipes, $code, $codes", lexicon, SwipeDecoder(lexicon), all)
}

/** Learns the weights: the ones that make the right word the likeliest among those compared. */
private fun train() {
    val lexicon = Lexicon(Layout.ENGLISH, listOf(language("en"), language("es")))
    val decoder = SwipeDecoder(lexicon)
    val personal = Personal()
    class Case(val f: Array<FloatArray>, val right: Int)
    val cases = swipes("dev", 2).mapNotNull { s ->
        val scored = decoder.compare(s.xs, s.ys, Context(lexicon, personal, s.before))
        val right = scored.filter { lexicon.text[it.id].lowercase() == s.word }.minByOrNull { decoder.cost(it.features) }
            ?: return@mapNotNull null
        val others = scored.filter { lexicon.text[it.id].lowercase() != s.word }.sortedBy { decoder.cost(it.features) }.take(40)
        Case((listOf(right) + others).map { it.features }.toTypedArray(), 0)
    }
    val w = decoder.weights.copyOf()
    val sum = FloatArray(w.size)
    repeat(150) { round ->
        val g = FloatArray(w.size)
        var loss = 0.0
        for (c in cases) {
            val s = c.f.map { f -> -f.indices.sumOf { (f[it] * w[it]).toDouble() } }
            val m = s.max()
            val z = s.sumOf { exp(it - m) }
            loss -= s[c.right] - m - ln(z)
            for (i in w.indices) {
                g[i] += c.f[c.right][i]
                for (j in c.f.indices) g[i] -= (exp(s[j] - m) / z).toFloat() * c.f[j][i]
            }
        }
        for (i in w.indices) {
            val d = g[i] / cases.size + 0.0005f * w[i]
            sum[i] += d * d
            w[i] = maxOf(0f, w[i] - 0.3f * d / kotlin.math.sqrt(sum[i] + 1e-8f))
        }
        if (round % 50 == 49) println("round ${round + 1}: loss %.4f".format(loss / cases.size))
    }
    println(SwipeDecoder.FEATURES.zip(w.toList()).joinToString { (n, v) -> "$n %.3f".format(v) })
    println("floatArrayOf(" + w.joinToString { "%.3ff".format(java.util.Locale.ROOT, it) } + ")")
    decoder.weights = w
    report("real swipes, dev not trained on", lexicon, decoder, swipes("dev", 8, 1))
}

/** Sentences nobody trained on, typed with a finger that misses, skips, repeats and swaps like people do. */
private fun taps(code: String, codes: List<String> = listOf("es", "en")) {
    val lexicon = Lexicon(layoutOf(code), codes.map(::language))
    val decoder = TapDecoder(lexicon)
    val personal = Personal()
    val rnd = Random(3)
    val g = rnd.asJavaRandom()
    var words = 0; var wrong = 0; var fixed = 0; var right = 0; var broken = 0; var offered = 0
    val spoiled = ArrayList<String>(); val missed = ArrayList<String>()
    val t = System.nanoTime()
    for (line in File("data/eval/$code.txt").readLines().take(700)) {
        val sentence = line.split(' ')
        sentence.forEachIndexed { i, w ->
            val keys = lexicon.layout.keysOf(w).map { it.toInt() }.toMutableList()
            if (keys.size > 2) {
                val at = rnd.nextInt(keys.size - 1)
                when (rnd.nextDouble()) {
                    in 0.0..0.02 -> keys.removeAt(at + 1)
                    in 0.02..0.03 -> keys.add(at, keys[at])
                    in 0.03..0.045 -> { val k = keys[at]; keys[at] = keys[at + 1]; keys[at + 1] = k }
                }
            }
            val xs = FloatArray(keys.size) { (lexicon.layout.x[keys[it]] + g.nextGaussian() * 0.27).toFloat() }
            val ys = FloatArray(keys.size) { (lexicon.layout.y[keys[it]] + g.nextGaussian() * 0.32).toFloat() }
            val r = decoder.decode(xs, ys, Context(lexicon, personal, sentence.take(i)), 3)
            val out = (r.correction ?: r.typed).lowercase()
            words++
            if (r.typed == w) { right++; if (out != w) { broken++; spoiled.add("$w>$out") } }
            else { wrong++; if (out == w) fixed++ else missed.add("$w:${r.typed}>$out") }
            if (out == w || r.candidates.any { it.text.lowercase() == w }) offered++
        }
    }
    val ms = (System.nanoTime() - t) / 1e6 / words
    println("taps $code, $codes: $words words, ${pct(wrong, words)} typed wrong or without accent, of those fixed ${pct(fixed, wrong)}; " +
        "of the right ones spoiled ${pct(broken, right)}; right or one touch away ${pct(offered, words)}; ${"%.1f".format(ms)} ms each")
    println("  spoiled: " + spoiled.shuffled(Random(1)).take(14).joinToString(" "))
    println("  not fixed: " + missed.shuffled(Random(1)).take(18).joinToString(" "))
}
