package ops

open class Base(val b: Int)

interface Named {
    val name: String?
    fun twice(): Int = (name!!.length) * 2
}

/** `!!` in a KDoc and "!!" in text do not count. */
class Node(val next: Node?, override val name: String?, val v: Int = name!!.length) :
    Base(next!!.v), Named by next!!.next!! {
    var n: Node? = next?.next
    val first = n!!.name ?: "a!!b"
    val lz by lazy { n!!.v + (next?.v ?: 0) }
    val acc: Int
        get() = n!!.v

    var both: Int
        get() = n?.v ?: name?.length ?: 0
        set(value) {
            n!!.n!!.both = value
            n?.n?.both = value // !! ?. ?:
        }

    init {
        println("${n!!.name!!}")
        /* n!! */
    }

    constructor(x: String?) : this(null, x!!, x?.length ?: 1) {
        println(x!!)
    }

    operator fun get(i: Int): Node? = if (i == 0) this else next!![i - 1]
    operator fun invoke(): Node? = next

    fun template(m: Map<String, String?>): String = "a ${m["k"]!!} b ${m["z"]?.length ?: "!!"} !!"

    fun lambdas(l: List<Node?>): List<Int> {
        val g = fun(p: Node?): Int = p!!.v
        fun local(q: Node?) = q!!.v + (q?.v ?: 0)
        val o = object : Named {
            override val name: String? = next!!.name
            override fun twice() = name!!.length
            val z get() = name?.length
        }
        return l.map { it!!.v + g(it) + local(it) + o.twice() }
    }

    fun chain(): Any? = next?.next?.next?.let { it.next?.v } ?: next!!.next ?: this[1]!!.next!!()

    fun neg(b: Boolean?): Boolean = !b!! && b != null

    fun defaults(x: Int = next!!.v, y: String = name ?: "n"): Int = x + y.length

    fun assign() {
        next?.n = null
        n?.both = 3
        n?.n?.let { return } ?: return
    }

    fun refs(): List<Any?> = listOf(Node?::hashCode, next as? Named, "?.", '!', "?:")

    fun plain() = 1

    class In(val p: Node?) {
        val q = p!!.v
        fun r() = p?.v ?: 7
    }

    inner class Inn {
        fun s() = next!!.name!!
    }

    companion object {
        val c: Node? = null
        fun d() = c!!.v
    }
}

abstract class Abs {
    abstract fun a(): Int
    open fun b(x: Int?) = x!!
}

enum class En(val p: Int?) {
    A(System.getProperty("x")!!.length) {
        override fun f() = p!!
        val u = p?.plus(1)
    },
    B(null) {
        override fun f() = p ?: 1
    };

    abstract fun f(): Int
    fun g() = p!!
}

object Ob {
    val s: String? = null
    val t = s!!.length
    fun u() = s?.length
}
