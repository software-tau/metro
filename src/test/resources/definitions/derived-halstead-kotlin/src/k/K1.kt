package k

const val MAX = 10
val top = MAX + 1
var counter: Int = 0
    get() = field + 1
    set(value) { if (value > 0) field = value }

open class P1(val a: Int, b: Int = 3) {
    val c = a * b
    private val d by lazy { if (a > 1) 1 else 2 }
    val next: P1 get() = this

    init { println(c) }

    fun consts(): Int {
        val x = MAX + 1
        val y = MAX+1
        return x * y - -1
    }

    fun names(o: P1) = o.next.a + this.a + d

    constructor(s: String) : this(s.length)
}

fun <T, R> gen(t: T, f: (T) -> R): R { return f(t) }

suspend inline fun <reified T> Any.ext(vararg p: Int): Boolean = this is T && p.size !in 1..2
