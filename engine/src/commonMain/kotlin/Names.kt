package sigilo.engine

/** Whether a name has every word being looked for, by how they start, without minding capitals or accents. */
fun finds(name: String, search: String): Boolean {
    fun words(s: String) = s.lowercase().map { Layout.plain(it) }.joinToString("").split(BETWEEN).filter { it.isNotEmpty() }
    val has = words(name)
    return words(search).all { w -> has.any { it.startsWith(w) } }
}
private val BETWEEN = Regex("[^\\p{L}\\p{N}]+")
