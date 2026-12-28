package s

enum class Color {
    RED, BLUE;

    companion object {
        fun first(): Color { return entries[0] }
        fun count(): Int { return Color.entries.size }
    }
}

class KSub : JBase() {
    override fun getPath(): String { return "k" }
    override fun isReal(): Boolean { return false }
    fun samePath(o: KSub): Boolean { return path == o.path }
    fun sameName(o: KSub): Boolean { return name == o.name }
    fun real(o: KSub): Boolean { return isReal && o.isReal }
}

class Held(val plain: () -> Int, val two: (Int) -> Int, val three: (Int) -> Int) {
    fun direct(): Int { return plain() }
    fun both(): Int { return two(1) + three(1) }
    fun written(): Int { return two.invoke(1) }
    fun other(o: Held): Int { return o.two(1) + o.two(2) }
    fun given(o: Held, f: (Int) -> Int, g: Held.(Int) -> Int): Int { return f(1) + o.g(2) }
    fun each(l: List<(Int) -> Int>) { l.forEach { it(1) } }
}

class Constants {
    fun fold(x: String): String { return "a" + "b" + x }
    fun millis(m: Long): Long { return 60 * 1000 * m }
    fun nothing(x: String): String { return x + ("a" + null) }
    fun range(n: Int): Boolean { return n in 1..9 }
    fun size(b: StringBuilder): Char { return b[b.length - 1] }
}
