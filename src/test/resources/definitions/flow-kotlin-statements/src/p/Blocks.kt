package p

class Blocks {
    var total = 0

    fun branch(a: Boolean) {
        if (a) @Suppress("UNUSED") {
            total = 1
            total = 2
        } else total = 3
    }

    fun entry(n: Int) {
        when (n) {
            1 -> @Suppress("UNUSED") {
                total = 1
            }
            2 -> total = 2
            else -> {}
        }
    }
}

fun topLevel(n: Int) = println(n)
