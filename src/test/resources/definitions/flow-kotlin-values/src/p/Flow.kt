package p

import java.io.IOException

class Flow {
    var total = 0
    val computed: Int get() = 1

    @Throws(IOException::class, IllegalStateException::class)
    fun thrower(x: Any?): String = x as? String ?: throw IOException("no")

    @Throws(IOException::class)
    fun elvisReturn(x: String?) {
        val y = x ?: return
        println(y)
    }

    fun lambdas(xs: List<Int?>): Int {
        xs.forEach {
            if (it == null) return@forEach
            if (it > 3) return it
            total += it
        }
        xs.forEach lit@{ y ->
            if (y === null) return@lit
            while (true) {
                if (y !== null && y > total) return@lambdas 7
            }
        }
        for (x in xs) {
            run {
                if (x == null) continue
                if (x > 5) break
            }
        }
        return xs.map(fun(z: Int?): Int { return z ?: 0 }).sum()
    }

    fun unitType(): Unit {
        assert(total > 0) { "m" }
        kotlin.assert(total > 1)
    }

    fun casts(x: Any): Boolean {
        val c = x as CharSequence
        if (x !is String && c is StringBuilder) return false
        return when (x) {
            is Int -> true
            else -> x is Long
        }
    }

    fun bool(a: Boolean, b: Boolean, c: Boolean, d: Boolean): Boolean {
        val x = a || b && c || d
        val y = a && (b && c)
        return !(x || y) || c
    }

    fun safe(s: String?, t: Flow?): Int {
        s?.length
        s?.let { if (it.isEmpty()) total = 1 }
        s!!.also { println(it) }
        val u = t?.computed?.plus(1) ?: t?.total ?: 5
        t?.total = u
        return u
    }
}
