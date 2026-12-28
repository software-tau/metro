package w

sealed interface Shape {
    data class Circle(val r: Int) : Shape
    data object One : Shape
    sealed interface Poly : Shape { class Sq : Poly; object Tri : Poly }
}
sealed class Load {
    object Loading : Load()
    class Done(val v: Int) : Load()
    companion object { val X: Load = Loading }
}
enum class Color { RED, GREEN; companion object { val DEFAULT = RED } }
enum class Unused { A }
sealed class Res<out T> { class Ok<T>(val t: T) : Res<T>(); object Err : Res<Nothing>() }
open class Plain { class Sub : Plain() }
