package p

const val LIMIT = 10
var counter = 0

infix fun Int.plusOne(o: Int) = this + o + 1

fun exprs(a: Int, xs: IntArray, m: MutableMap<String, Int>) {
    val s = "v ${a + 1} $a"
    val t = "plain" + "x"
    val u = LIMIT * 2 + a
    m["k"] = xs[0]
    m["k"] = -1
    val v = a..5
    var w = a
    w += 2
    w++
    val f = ::exprs
    val g = String::length
    val h = String::class
    val l = { x: Int -> x + a }
    l(3)
    val n = 1 plusOne 2
    val arr = arrayOf(1, 2)
    val z = IntArray(3) { it }
    val b = a !in v && a is Int
    counter = (w)
}
