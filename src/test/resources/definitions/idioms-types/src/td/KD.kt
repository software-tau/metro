package td

import other.Base
import other.Kid
import other.Low
import other.Mid as Middle
import w.JS
import w.Load
import w.Shape
import w.Shape.Circle

typealias Al = Shape

open class KD(val o: Any?, val b: Boolean = o is String) {
    val f = o is Int
    val g by lazy { o !is Long }
    val h: Boolean get() = o is String
    init { if (o is KD) println() }

    fun plain(a: Any) = a is String || a !is Int
    fun conditions(a: Any) = when (a) { is String, is Int -> 1; !is Long -> 2; is Circle -> 3; else -> 4 }
    fun noSubject(a: Any) = when { a is String -> 1; a is List<*> -> 2; else -> 3 }
    fun sealedOnes(a: Any?) = a is Shape || a is Circle || a is Shape.Poly.Sq || a is Load.Done || a is Load? ||
        a is Base || a is Kid || a is Low || a is Middle || a is JS.P || a is SameFile
    fun alias(a: Any) = a is Al
    inline fun <reified T : Shape> parameter(a: Any) = a is T
    fun cast(a: Any) = a as? String
    fun local(a: Any): Boolean { fun l(): Boolean { return a is String }; return l() }

    override fun equals(other: Any?): Boolean {
        val l = listOf(1).any { other is KD }
        fun loc() = other is String
        return other is KD && l && loc()
    }
    override fun hashCode() = 1
    fun equals(a: KD, b: Any) = b is String

    class Nested { fun n(a: Any) = a is String }
    companion object { fun c(a: Any) = a is String }
}

sealed class SameFile { class Leaf : SameFile(); fun inside(a: Any) = a is Leaf }
open class Holder {
    fun light(a: Any) = a is Light
    sealed class Part { class Door : Part() }
    class Wheel
    companion object { sealed interface Light }
}
class Heir : Holder() { fun part(a: Any) = a is Part; fun wheel(a: Any) = a is Wheel }

val top = (1 as Any) is String
fun onTop(a: Any) = a is String && a is Comparable<*>
