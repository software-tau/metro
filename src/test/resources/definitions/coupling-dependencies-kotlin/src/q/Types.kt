package q

open class Plain {
    var size = 0

    open fun run() {}
}

class Made {
    var n = 0

    fun far(): Far = Far()
}

class Far

class Maker {
    fun make(): Made = Made()

    fun all(): List<Made> = listOf()
}

open class Sub : Plain()

interface Mark

fun interface Action {
    fun act()
}

class Taker {
    fun take(action: Action) {}
}

enum class Color { RED, BLUE }

class Fault : Exception()

annotation class Note(val type: kotlin.reflect.KClass<*> = Any::class)

class Named {
    companion object Factory {
        const val TAG = "t"

        fun build(): Far? = null
    }
}

interface Shared {
    companion object {
        fun of(): Made? = null
    }
}

class Num {
    operator fun plus(o: Num): Num = this

    operator fun component1(): Int = 1

    operator fun component2(): Int = 1

    operator fun getValue(owner: Any?, property: kotlin.reflect.KProperty<*>): Int = 1
}

class Numbers {
    val num = Num()
}

fun Plain.extended(): Int = 1

const val LIMIT = 5
