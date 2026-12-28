package sco

fun interface Op { fun go(x: Int): Int }

class Lams(val f: (Int) -> Int = { it }, g: () -> Unit = fun() { }) {
    val a = { x: Int -> { y: Int -> x + y } }
    val b by lazy { 1 }
    val c = Op { it + 1 }
    val d = object : Op { override fun go(x: Int) = listOf(1).map { it }.map { { 2 }() }.first() }

    init { listOf(1).forEach { println(it) } }

    fun count(l: List<Int>) = l.map { it + 1 }.filter { it > 1 }.map(fun(x: Int) = x * 2).map(::id)
    fun id(x: Int) = x

    fun nested(l: List<List<Int>>) = l.map { a -> if (a.isEmpty()) emptyList() else a.map { b -> l.map { c -> b } } }

    fun viaLocal(): Any {
        fun loc(): () -> Int = { 1 }
        val o = object { val x = { { 3 } }; fun z() = { 4 } }
        val s = suspend { 1 }
        return {
            fun inner() = { loc() }
            o.x to inner()
            s
        }
    }

    fun anonIn() = fun(x: Int): () -> Int { return fun(): Int { return listOf(x).map { it }.first() } }

    fun sam() = Op { x -> Op { y -> x + y }.go(x) }

    fun def(x: () -> Int = { 5 }) = x()

    fun refsOnly(l: List<Int>) = l.map(::id).map(Int::toString)

    fun blockNotLambda(b: Boolean) = if (b) { 1 } else { 2 }

    fun str() = "${listOf(1).map { "${listOf(2).map { it }}" }}"

    val acc get() = { { { 1 } } }

    fun wh(x: Any) = when (x) { is Int -> { { 1 } } ; else -> { -> 2 } }

    fun <T> gen(t: T, vararg f: (T) -> Int) = f.sumOf { it(t) }

    fun ext() = fun String.(): Int = length
}

val tl = { { 1 } }
fun tf(l: List<Int>) = l.associate { (it to it).let { (a, b) -> a to b } }
abstract class LamAbs { abstract fun q(f: (Int) -> Int); val z = { 1 } }
