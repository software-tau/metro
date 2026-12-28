package k

enum class E { X, Y }

class K2(private val items: MutableList<Int>) {
    fun safe(s: String?): Int = s?.length ?: return -1

    fun whens(x: Any?, e: E): String = when (x) {
        null -> "n"
        is Int if x > 3 && e != E.X -> "i$x"
        in setOf(1), !is String -> "r" + x
        else -> when (e) { E.X -> "a"; E.Y -> "b" }
    }

    fun loops(n: Int) {
        outer@ for ((i, v) in items.withIndex()) {
            while (true) { if (v > n) break@outer else continue }
        }
        do { items.add(n) } while (items.size != n)
        items.forEach { if (it > 1) return@forEach }
    }

    fun tries(a: Array<String>): Int {
        try {
            return (a.first() as String).toInt()
        } catch (e: Exception) {
            throw IllegalStateException(e)
        } finally {
            println(listOf(*a).size * 2)
        }
    }

    fun create(): Any {
        val (p, q) = Pair(K2(mutableListOf()), 1)
        fun inner(z: Int): Int { return if (z > 0) z else q }
        val r: Any = object : Runnable { override fun run() { inner(3) } }
        return if (p === r) p else r
    }
}

object Single { var hits = 0 }
