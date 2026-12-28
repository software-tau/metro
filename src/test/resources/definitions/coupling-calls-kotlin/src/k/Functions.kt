package k

interface Root {
    fun r()
}

open class Middle : Root {
    override fun r() {}
}

object Last : Middle() {
    override fun r() {
        super.r()
    }
}

class RootUser {
    fun m(a: Root, b: Middle) {
        a.r()
        b.r()
        Last.r()
        val f = b::r
        one()
    }
}

interface Later<T> : () -> T

class Invoker {
    fun m(f: () -> Int, z: Later<Int>) {
        f()
        f.invoke()
        z()
    }
}

fun one(): Int = 1

fun root(): Root = Middle()

class Overloads {
    @JvmOverloads
    fun def(x: Int = 1, y: Int = 2) {}

    companion object {
        @JvmStatic
        fun of() {}
    }
}

class Cells {
    operator fun get(i: Int): Int = i

    operator fun set(i: Int, v: Int) {}

    operator fun plus(o: Cells): Cells = o

    operator fun invoke(k: Int): Int = k
}

class CellsUser {
    fun m(x: Cells) {
        x[1] += 3
        x[2]++
        x[3] = 1
        x[4]
        x + x
        x(5)
    }
}

@Note(n = 1, value = "x")
class Annotated
