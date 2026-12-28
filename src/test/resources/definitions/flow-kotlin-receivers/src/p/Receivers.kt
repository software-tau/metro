package p

import p.Dog.count
import p.Hue.RED

interface Shape {
    val area: Int
    fun draw()
}

class Box(var v: Int)

typealias Crate = Box
typealias Shapes = List<Shape>

enum class Hue { RED, BLUE }

fun Shape.direct() { draw() }
fun Shape?.nullable() = toString()
fun List<Int>.second() = get(1)
fun StringBuilder.comma() { append(',') }
fun StringBuilder.commaThis() { this.append(',') }
fun Exception.text() = toString()
fun Throwable.top() = printStackTrace()
fun Shapes.many() = size > 9
fun Crate.open() = v

fun <T : Shape> T.bounded() { draw() }
fun <T> T.free() = toString()
fun (() -> Int).twice(times: Int) = invoke() * times
fun <T> (() -> T).later() = lazy { invoke() }

fun Dog.puppy() = Dog(0)
fun Dog.born() = count
fun Dog.older() = age + 1
fun Dog.than(other: Dog) = with(other) { age }
fun Hue.isRed(hue: Hue) = hue == RED

val StringBuilder.last: Char get() = get(length - 1)
val <T : Shape> T.half: Int get() = area / 2
var Box.twice: Int
    get() = v * 2
    set(value) {
        v = value / 2
    }

class Labels(val size: Int) {
    val String.padded: String get() = padEnd(size)
    context(box: Box)
    val String.boxed: Int get() = box.v
    fun String.of(vararg parts: Int, last: Int) = parts.size + last
}
