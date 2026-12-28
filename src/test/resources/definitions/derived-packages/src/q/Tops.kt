package q

val first = if (System.nanoTime() > 1) 1 else 2

fun pick(a: Int, b: Int = if (a > 0) 1 else 2): Int = a + b

class Start(val n: Int) {
    val kind = if (n > 0) "some" else "none"
    init { for (i in 0..n) println(kind) }
    val twice: Int get() = n * 2
}

object Quiet
