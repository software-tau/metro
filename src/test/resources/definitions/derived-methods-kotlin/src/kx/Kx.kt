package kx

class Nat(val a: Int) {
    external fun low(x: Int, y: Int): Int
    fun high(x: Int): Int = if (x > a && x < 9) low(x, 1) else 0
}

class InitLocal(n: Int) {
    val size: Int
    init {
        class Lc(val z: Int) {
            init { if (z > 3) println(z) }
            fun q(k: Int): Int { while (k > z) { if (z > 0) return 1 }; return 0 }
        }
        fun loc(k: Int): Int = if (k > 0) 1 else 2
        size = Lc(n).q(1) + loc(2)
    }
    fun f(): Int {
        class Inner(val w: Int) { fun g() = if (w > 0) 1 else 2 }
        val o = object : Comparator<Int> {
            override fun compare(a: Int, b: Int): Int = if (a > b) 1 else if (a < b) -1 else 0
        }
        return Inner(1).g() + o.compare(1, 2)
    }
}

class Sec(val a: Int, vararg b: Int) {
    constructor() : this(1, 2) { for (i in 0..3) println(i) }
    val String.twice: Int get() = if (length > a) 2 else 1
    var p: Int = if (a > 0) 1 else 2
        set(v) { if (v > 0) field = v }
}

interface Cmp<in T, out R : Any> {
    fun <A, B> m(t: T): R
    companion object { fun make(): Int { try { return 1 } catch (e: Exception) { return 2 } } }
    class Nest<X> { fun n() {} }
    object Obj { init { if (System.nanoTime() > 1) println() } }
}

abstract class Gen<T, out U : Any, in V> {
    abstract fun <Q> z(q: Q): T
    val <W> List<W>.fst: W get() = this[0]
}

enum class Lv(val n: Int) {
    A(if (System.nanoTime() > 1) 1 else 2) { override fun go() = 1 },
    B(3) { override fun go(): Int { if (n > 0) return 1; return 2 } };
    abstract fun go(): Int
    companion object { val all = entries.filter { it.n > 1 || it.n < 0 } }
}
