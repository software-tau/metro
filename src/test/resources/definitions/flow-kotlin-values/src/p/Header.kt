package p

open class Base(val b: Int, extra: String = "")

interface Named { val name: String }

class NamedBy(override val name: String) : Named

class Header(val a: Int, c: Int, d: Named) : Base(a + 1, c.toString()), Named by d {
    var x = if (a > 1) c else 2
    val y by lazy { if (x > 3) 1 else 2 }
    lateinit var z: String
    val calc get() = a * 2
    val o = object : Runnable {
        override fun run() {
            if (a > 0) println(a)
        }
    }
    val fn: (Int) -> Int = { it + x }

    init {
        for (i in 0..a) {
            if (i == c) x += i
        }
        z = ""
    }

    init {
        println(d)
    }

    constructor(s: String) : this(s.length, 2, NamedBy(s)) {
        if (s.isEmpty()) return
        z = s
    }

    companion object {
        const val K = 3
        val L = listOf(K)

        init {
            println(L)
        }
    }
}

class Plain(val p: Int)

class OnlyFields {
    val a = 1
    val b = a + 1
}

class Secondary {
    val a: Int

    constructor() {
        a = 1
    }

    constructor(q: Int) : super() {
        a = q
    }
}

object Single {
    val m = HashMap<String, Int>()

    @JvmStatic
    fun put(s: String, n: Int) {
        m[s] = n + Header.K
    }
}
