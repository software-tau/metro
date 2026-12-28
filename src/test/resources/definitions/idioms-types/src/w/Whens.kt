package w

import w.Color.GREEN
import w.Color.RED as Rot
import w.Shape.Circle

fun s1(s: Shape) = when (s) { is Circle -> 1; else -> 2 }
fun s2(s: Shape) = when (s) { is Circle, Shape.One -> 1; is Shape.Poly -> 3 }
fun s3(s: Shape?) = when (s) { null -> 0; is Circle -> 1; else -> 2 }
fun s4(a: Any) = if (a is Shape) when (a) { is Circle -> 1; else -> 2 } else 0
fun s5(s: Shape) = if (s is Shape.Poly) when (s) { is Shape.Poly.Sq -> 1; else -> 2 } else 3
fun s6(l: List<Shape>) = l.map { when (it) { is Circle -> 1; else -> 2 } }
fun n1(a: Any) = when (a) { is Circle -> 1; is Shape -> 2; else -> 3 }
fun n2(s: Shape) = when { s is Circle -> 1; else -> 3 }
fun n3(s: Shape) = when (s) { else -> 3 }
fun n4(s: Shape, o: Shape) = when (s) { o -> 1; else -> 3 }
fun <T : Shape> n5(t: T) = when (t) { is Circle -> 1; else -> 2 }
fun e1(c: Color) = when (c) { Color.RED -> 1; Color.GREEN -> 2 }
fun e2(c: Color?) = when (c) { GREEN -> 1; else -> 2 }
fun e3(c: Color) = when (c) { Rot -> 1; else -> 2 }
fun e4(c: Color) = when (c) { Color.DEFAULT -> 1; else -> 2 }
fun l1() = when (val x = load()) { Load.Loading -> 1; is Load.Done -> x.v }
fun l2(l: Load) = when (l) { !is Load.Done -> 1; else -> 2 }
fun l3(l: Load) = when (l) { Load.X -> 1; else -> 2 }
fun load(): Load = Load.X
fun j1() = when (JS.get()) { is JS.P -> 1; else -> 2 }
fun r1(r: Res<Int>?) = when (r) { Res.Err -> 2; else -> 3 }
fun p1(p: Plain) = when (p) { is Plain.Sub -> 1; else -> 2 }

class InCls(val c: Color) {
    val x = when (c) { Color.RED -> 1; else -> 2 }
    init { when (c) { Color.RED -> println(); else -> {} } }
    fun text() = "${when (c) { Color.RED -> 1; else -> 2 }}"
}
