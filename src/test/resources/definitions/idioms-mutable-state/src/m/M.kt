package m

import java.util.LinkedList
import java.util.ArrayList as AL
import kotlin.properties.Delegates
import kotlinx.coroutines.flow.MutableStateFlow
import m.own.TreeSet

typealias Al = MutableList<Int>

open class M(
    var a: Int, open val b: MutableList<Int>, private var c: Int, internal var d: Int, protected var e: Int,
    val f: List<Int>, val g: ArrayList<String>?, h: Int, vararg var i: Int
) {
    var v1 = 1
    var v2 = 2
        private set
    var v3 = 3
        protected set
    var v4 = 4
        internal set
    var v5 = 5
        public set
    lateinit var v6: String
    var v7 by Delegates.observable(1) { _, _, _ -> }
    @JvmField var v8 = 1
    @Volatile var v9 = 1
    var v10: Int
        get() = 1
        set(value) { println(value) }
    var v11 = 1
        @Synchronized private set(value) { field = value }
    var v12 = 1
        @Synchronized set
    private var v13 = 1
    internal var v14 = 1
    protected var v15 = 1
    public var v16 = 1
    open var v17 = 1
    protected open var v18 = 1
    val v19 = 1
    var String.v20: Int
        get() = 1
        set(value) { println(value) }
    var v21: List<Int> = listOf()
        private set
    var v22: MutableList<Int> = mutableListOf()
        private set
    var v23: MutableSet<Int>? = null
    init { var local = h; local++ }
    constructor(z: MutableList<Int>) : this(1, z, 1, 1, 1, z, null, 1)
    fun f(x: MutableList<Int>) { val y = x }
}

class Sub(override val b: MutableList<Int>) : M(b) {
    override var v17 = 3
    override var v18 = 4
}

class Colls(val n: Int) {
    val c1: MutableList<Int> = mutableListOf()
    val c2: MutableSet<Int>? = null
    val c3: MutableMap<Int, Int> = mutableMapOf()
    val c4: MutableCollection<Int> = mutableListOf()
    val c5: HashMap<Int, Int> = hashMapOf()
    val c6: HashSet<Int> = hashSetOf()
    val c7: LinkedHashMap<Int, Int> = linkedMapOf()
    val c8: LinkedHashSet<Int> = linkedSetOf()
    val c9: LinkedList<Int> = LinkedList()
    val c10: java.util.TreeMap<Int, Int> = java.util.TreeMap()
    val c11: java.util.TreeSet<Int> = java.util.TreeSet()
    val c12: ArrayDeque<Int> = ArrayDeque()
    val c13: java.util.ArrayDeque<Int> = java.util.ArrayDeque()
    val c14: AL<Int> = AL()
    val c15: kotlin.collections.MutableList<Int> = mutableListOf()
    val c16: (MutableList<Int>) = mutableListOf()
    val c17: MutableList<out Any?>? = null

    val n1: Array<Int> = arrayOf()
    val n2 = intArrayOf(1)
    val n3: Al = mutableListOf()
    val n4: List<Int> = mutableListOf()
    val n5: MutableIterable<Int> = mutableListOf()
    val n6: MutableIterator<Int>? = null
    val n7: java.util.Vector<Int>? = null
    val n8: java.util.concurrent.ConcurrentHashMap<Int, Int>? = null
    val n9: List<MutableList<Int>> = listOf()
    val n10: () -> MutableList<Int> = { mutableListOf() }
    val n11 = MutableStateFlow(1)
    val n12: TreeSet<Int> = TreeSet()
    val n13 = TreeSet<Int>()
    val n14: Set<Int> = hashSetOf()
    val n15: StringBuilder = StringBuilder()
    val n16: java.util.Queue<Int>? = null
    private val n17 = mutableListOf<Int>()
    internal val n18: MutableList<Int> = mutableListOf()
    protected val n19: MutableList<Int> = mutableListOf()
}

class Inferred {
    val i1 = mutableListOf<Int>()
    val i2 = mutableSetOf(1)
    val i3 = mutableMapOf(1 to 2)
    val i4 = arrayListOf(1)
    val i5 = hashMapOf(1 to 2)
    val i6 = hashSetOf(1)
    val i7 = linkedMapOf(1 to 2)
    val i8 = linkedSetOf(1)
    val i9 = listOf(1).toMutableList()
    val i10 = setOf(1).toMutableSet()
    val i11 = mapOf(1 to 2).toMutableMap()
    val i12 = listOf(1).toHashSet()
    val i13 = ArrayList<Int>()
    val i14 = HashMap<Int, Int>(3)
    val i15 = java.util.TreeSet<Int>()
    val i16 = LinkedList(listOf(1))
    val i17 = AL<Int>()
    val i18 = ArrayDeque<Int>()
    val i19 = java.util.ArrayDeque<Int>()
    val i20 = kotlin.collections.mutableListOf<Int>()
    val i21: MutableList<Int> by lazy { mutableListOf() }
    val i22: MutableList<Int> get() = i1
    var i23 = mutableListOf<Int>()
    val i24 = listOf(1).map { it }.toMutableList()

    val n1 = listOf(1)
    val n2 = mutableListOf(1).toList()
    val n3 = mutableListOf(1).size
    val n4 = m.own.mutableListOf(1)
    val n5 = m.own.hashMapOf(1)
    val n6 = m.own.ArrayList<Int>()
    val n7 = listOf(1).toCollection(ArrayList())
    val n8 by lazy { mutableListOf<Int>() }
    val n9 get() = mutableListOf<Int>()
    val n10 = make()
    val n11 = i1
    val n12 = mutableListOf<Int>() as List<Int>
    fun make() = mutableListOf<Int>()
}

internal class Inter(var a: Int) {
    var b = 1
    val c = mutableListOf<Int>()
    class Pub { var d = 1 }
    companion object { var e = 1 }
}
private class Priv(var a: Int) { var b = 1 }
open class Outer {
    var o = 1
    class Nested { var a = 1; var b = 2; class Deep { var c = 1; val d = hashSetOf<Int>() } }
    inner class Inn { var a = 1 }
    protected class Prot { var a = 1; class InProt { var a = 1 } }
    private class Pri { var a = 1 }
    internal object Ob { var a = 1 }
    object Ob2 { var a = 1; val b = ArrayList<Int>() }
    fun loc() {
        class Loc { var a = 1; val b = mutableListOf<Int>() }
        val o = object { var a = 1 }
    }
    val exp = object : Runnable { var z = 1; override fun run() {} }
    companion object {
        var c1 = 1
        private var c2 = 1
        val c3 = mutableListOf<Int>()
        @JvmStatic var c4 = 1
        const val K = 1
    }
}
class Named { companion object Nm { var x = 1; lateinit var y: String } }
class PrivComp { var q = 1; private companion object { var x = 1 } }
abstract class Abs { abstract var a: Int; abstract val b: MutableList<Int>; var c = 1; protected abstract var d: Int }
class Impl : Abs() { override var a = 1; override val b = mutableListOf<Int>(); override var d = 1 }
interface If { var a: Int; val b: MutableList<Int>; companion object { var ic = 1; val id = mutableListOf<Int>() } }
annotation class Ann { companion object { var ac = 1 } }
enum class En(var p: Int) { A(1) { var inEntry = 1 }, B(2); var q = 1; companion object { var r = 1 } }
data class Dat(var x: Int, val y: MutableList<Int>, val z: Int)
sealed class Sea { var s = 1; class One(var t: Int) : Sea() }
data object Dob { var x = 1 }
object Obj { var a = 1; internal var b = 1; val c = mutableMapOf<Int, Int>(); class InObj { var z = 1 } }
@JvmInline value class Val(val x: MutableList<Int>)
class PrivCons private constructor(var x: Int)
class Generic<T : MutableList<Int>>(val t: T, var u: T)
