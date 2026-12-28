package sco

import sco.own.Box
import sco.own.let as myLet

class Scopes(val p: String?, val q: Int = p.run { this!!.apply { }.length }) {
    val a = p?.let { it.run { length.also { println(it) } } }
    val b = p.apply { println(this) }
    val c by lazy { with(p) { this } }

    fun three(x: String) = x.let { y -> y.run { length.also { println(it) } } }

    fun chained(x: String) = x.let { it.length }.also { println(it) }.let { it + 1 }

    fun between(x: List<String>) {
        with(x) {
            if (isNotEmpty()) {
                map { s -> s.apply { println(this) } }
            }
        }
    }

    fun refs(x: String) = x.let(::println)

    fun own(b: Box) {
        b.run { b.also { it.myLet { 1 } } }
    }

    fun mixed(b: Box, s: String) {
        s.let { b.run { s.also { } } }
    }

    fun parens(s: String) = s.let({ it.run({ length }) })

    fun named(s: String) = s.let(block = { k -> k.also(block = { println(it) }) })

    fun label(s: String) = s.let lab@{ if (it.isEmpty()) return@lab 0; it.run r@{ return@r length } }

    fun anon(s: String) = s.let(fun(x: String): Int { return x.run { length } })

    fun argument(s: String) = with(s.let { it.trim() }) { length }

    fun receiver(s: String) = run { kotlin.run { with(s) { length } } }.let { it }

    fun local(s: String): Int {
        fun f(t: String) = t.let { it.length }
        return s.run {
            fun g() = length.let { it }
            g() + f(s)
        }
    }

    fun obj(s: String) = s.let {
        object : Runnable {
            val z = s.also { }
            override fun run() { s.apply { with(this) { } } }
        }
    }

    fun template(s: String) = "${s.let { "${it.run { length }}" }}"

    fun none(s: String) = s.takeIf { it.isEmpty() }?.map { it.code }

    fun variable(s: String, run: (Int) -> Int, f: (String) -> Int) = run(1) + s.let(f)

    fun repeated(s: String) { repeat(3) { s.let { repeat(2) { s.run { } } } } }

    fun deep(s: String?) = s?.let { it.let { it.let { it.let { it.length } } } } ?: s.let { 0 }

    val acc: Int get() = p.let { it.let { 1 } }

    constructor(i: Int) : this(i.let { it.toString() }) { i.run { also { let { } } } }

    fun defs(s: String = "".let { it.also { } }) = s
}

fun String.top() = apply { let { } }
fun plain() = 1
abstract class AbsS { abstract fun x(); open fun lam(f: () -> Unit = { run { } }) = f() }
interface IfS { fun x(); fun y() = run { 1 } }
