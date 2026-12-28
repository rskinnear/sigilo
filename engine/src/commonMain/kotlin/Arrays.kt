package sigilo.engine

/** Lists of plain numbers that can grow. With 60,000 words per language, boxed ones cost memory and time to start. */
internal class Ints(size: Int = 4) {
    private var data = IntArray(size)
    var size = 0
        private set
    operator fun get(i: Int) = data[i]
    operator fun set(i: Int, v: Int) { data[i] = v }
    fun add(v: Int) { if (size == data.size) data = data.copyOf(maxOf(4, size * 2)); data[size++] = v }
}

internal class Floats(size: Int = 4) {
    private var data = FloatArray(size)
    private var size = 0
    operator fun get(i: Int) = data[i]
    fun add(v: Float) { if (size == data.size) data = data.copyOf(maxOf(4, size * 2)); data[size++] = v }
}
