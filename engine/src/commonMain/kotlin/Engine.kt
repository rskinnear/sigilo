package sigilo.engine

/** The whole engine as an app uses it. It reads no files and opens no connections: what it knows is handed to it. */
class Engine(val layout: Layout, languages: List<Language>) {
    val lexicon = Lexicon(layout, languages)
    val personal = Personal()
    /** What a held key offers for these languages, by key. */
    val accents: Map<Char, String> = lexicon.accents()
    private val taps = TapDecoder(lexicon)
    private val swipes = SwipeDecoder(lexicon)

    fun tap(xs: FloatArray, ys: FloatArray, before: List<String>): TapResult = taps.decode(xs, ys, context(before))

    fun swipe(xs: FloatArray, ys: FloatArray, before: List<String>): List<Candidate> = swipes.decode(xs, ys, context(before))

    fun next(before: List<String>, limit: Int = 3): List<Candidate> = context(before).next(limit)

    /** A new word joins the dictionary when it has been written a few times. */
    fun learn(before: String?, word: String) {
        personal.learn(before, word)
        if (personal.timesWritten(word) >= Personal.USUAL) lexicon.addPersonal(word)
    }

    fun export(): String = personal.export(lexicon::inLanguages)

    fun restore(data: String) {
        personal.import(data)
        personal.known().filter { it.second >= Personal.USUAL }.forEach { lexicon.addPersonal(it.first) }
    }

    private fun context(before: List<String>) = Context(lexicon, personal, before)
}
