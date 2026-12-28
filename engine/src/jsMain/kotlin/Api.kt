@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package sigilo.engine

@JsExport
class Typed(val typed: String, val correction: String?, val candidates: Array<String>)

/** What the web demo uses. */
@JsExport
class Keyboard(layout: String, esWords: String, esPairs: String, enWords: String, enPairs: String) {
    private val engine = Engine(
        if (layout == "en") Layout.ENGLISH else Layout.SPANISH,
        listOf(Language("es", esWords, esPairs), Language("en", enWords, enPairs)),
    )
    val letters: String = engine.layout.letters
    val x: FloatArray = engine.layout.x
    val y: FloatArray = engine.layout.y
    val rowHeight: Double = Layout.ROW.toDouble()

    var learning: Boolean
        get() = engine.personal.enabled
        set(value) { engine.personal.enabled = value }

    fun tap(xs: FloatArray, ys: FloatArray, before: Array<String>): Typed =
        engine.tap(xs, ys, before.toList()).let { r -> Typed(r.typed, r.correction, r.candidates.map { it.text }.toTypedArray()) }

    fun swipe(xs: FloatArray, ys: FloatArray, before: Array<String>): Array<String> =
        engine.swipe(xs, ys, before.toList()).map { it.text }.toTypedArray()

    fun next(before: Array<String>): Array<String> = engine.next(before.toList()).map { it.text }.toTypedArray()

    fun learn(before: String?, word: String) = engine.learn(before, word)
    fun unlearn(before: String?, word: String) = engine.personal.unlearn(before, word)
    fun forget(word: String) = engine.personal.forget(word)
    fun forgetAll() = engine.personal.clear()
    fun learned(): Array<String> = engine.personal.known().map { "${it.first}\t${it.second}" }.toTypedArray()
    fun save(): String = engine.personal.export()
    fun restore(data: String) = engine.restore(data)
}
