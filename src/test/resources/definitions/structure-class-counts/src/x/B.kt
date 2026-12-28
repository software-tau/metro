package x

open class B : A() {
    companion object { const val ZERO = 0 }
    fun list() = listOf(1).map { it + 1 }
}
object Single : B()
sealed interface Shape {
    data class Dot(val size: Int) : Shape
    data object None : Shape
}
abstract class Base { abstract fun run() }
annotation class Tag(val name: String)
fun top() = object : Base() { override fun run() { } }
fun local(): Int {
    class Here : B()
    return Here().hashCode()
}
