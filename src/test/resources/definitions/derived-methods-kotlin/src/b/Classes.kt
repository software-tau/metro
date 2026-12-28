package b

class NoCtor
class ParenCtor()
class PropCtor(val a: Int, var b: String)
class PropInit { val a = 3 }
class NoInit { lateinit var s: String; var n: Int
    get() = 1
    set(v) { } }
open class Sup
class SubNoArg : Sup()
open class SupArg(i: Int)
class SubArg : SupArg(if (System.nanoTime() > 3) 1 else 2)
class SubSuper : SupArg { constructor() : super(1); constructor(a: Int, b: Int) : this() { if (a > b) println() } }
class Deleg(r: Runnable) : Runnable by r

class Inits(val p: Int = if (System.nanoTime() > 1) 1 else 2) {
    val a = p > 1 && p < 5
    val lz by lazy { for (i in 0..p) println(i); 3 }
    init { if (a) println() }
    init { try { println() } catch (e: Exception) { } }
    val o = object : Runnable { override fun run() { if (a) { while (true) { } } } }
    fun f(q: Int) = when (q) { 1 -> 2; 2, 3 -> 4; else -> 5 }
    val comp: Int get() = p ?: 3
    abstract inner class Inner { abstract fun ab(z: Int); fun con() {} }
    companion object { val k = 3; @JvmStatic fun make(): Inits? = null }
}

enum class Ek(val c: Int) {
    A(1) { override fun op(x: Int) = if (x > 0) 1 else 2 },
    B(2);
    open fun op(x: Int): Int = x
}

data class Dat(val a: Int, val b: Int)
@JvmInline value class Vc(val v: String)
sealed interface Si { fun si(): Int; fun de(b: Boolean): Int { if (b) return 1; return 2 }; val pr: Int get() = 4 }
fun interface Fi { fun go(a: Int, b: Int, c: Int) }
object Ob { fun x(): Int { return listOf(1).map { if (it > 0) it else 0 }.size } }
object ObInit { init { println() } }
annotation class An(val v: Int)
context(s: Sup) fun Int.ctx(a: Int): Int = a
