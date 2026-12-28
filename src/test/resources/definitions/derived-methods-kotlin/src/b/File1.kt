package b

import kotlin.properties.Delegates

val eager = if (System.nanoTime() > 1) 1 else 2
val lazily by lazy { if (eager > 1 && eager < 9) 1 else 2 }
val withObject = object : Runnable {
    override fun run() { if (eager > 0) for (i in 0..3) println(i) }
}
var acc: Int = 0
    get() = if (field > 1) field else 0
    set(v) { field = v }
var auto: Int = 1
    private set

fun top(a: Int, b: Int = if (a > 0) 1 else 2): Int = a + b
fun String.ext(z: Int) = length + z
fun nested(n: Int): Int {
    fun loc(k: Int): Int { return if (k > 0) 1 else 2 }
    val f = fun(k: Int): Int { while (k > 9) return 1; return 0 }
    return loc(n) + f(n)
}
