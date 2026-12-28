package s

typealias CA = C

open class C {
    suspend fun a() = 1
    suspend fun b(): Int {
        suspend fun local() = 1
        val o = object : Sus {
            override suspend fun one() = 1
            override fun C.inInterface() = 1
        }
        class Loc { suspend fun l() = 1; fun C.inLocalClass() = 1 }
        fun C.localExtension() = 1
        return local() + o.one() + Loc().l() + localExtension()
    }
    fun plain() = 1
    private suspend fun d() = 1
    open suspend fun e() {}
    suspend operator fun invoke() = 1
    suspend inline fun f(crossinline x: suspend () -> Unit) = x()
    val lambda: suspend () -> Int = { 1 }
    val obj = object : Sus {
        override suspend fun one() = 1
        override fun C.inInterface() = 1
        fun C.inObject() = 1
        val inner = object : Sus { override suspend fun one() = 3; override fun C.inInterface() = 1 }
    }
    val local = run {
        class L2 { suspend fun q() = 1 }
        L2()
    }
    val accessor: Sus get() = object : Sus { override suspend fun one() = 1; override fun C.inInterface() = 1 }

    class Nested {
        suspend fun n1() = 1
        fun C.inNested() = 1
        inner class In2 { suspend fun n2() = 1 }
    }

    companion object {
        suspend fun comp() = 1
        fun Companion.onSelf() = 1
    }
}

interface Sus {
    suspend fun one(): Int
    suspend fun def() = 1
    fun not() = 2
    fun C.inInterface(): Int
    companion object { suspend fun ic() = 1 }
}

abstract class AbsSus : C(), Sus {
    abstract suspend fun abs()
    override suspend fun e() {}
}

object Single { suspend fun s() = 1; fun Single.ex() = 1 }
enum class Col {
    R { override suspend fun g() = 1 },
    G { override suspend fun g() = 2; suspend fun h() = 3 };
    abstract suspend fun g(): Int
}
sealed interface Sl { data class One(val x: Int) : Sl }
class Gen<T> { inner class I }
class WithDefault(c: C = object : C() { suspend fun z() = 1 })

suspend fun top() = 1
private suspend fun hidden() = 1
suspend fun outer() {
    suspend fun l() {}
    fun C.l2() {}
    val anonymous = fun C.() = 1
    l()
}
val topObject = object : Sus {
    override suspend fun one() = 1
    override fun C.inInterface() = 1
    suspend fun more() = 1
}
val topLazy by lazy { object { suspend fun z() = 1 } }
val topAccessor: Sus get() = object : Sus { override suspend fun one() = 1; override fun C.inInterface() = 1 }
