package p

enum class Color { RED, GREEN, BLUE }

sealed interface Shape
data class Circle(val r: Double) : Shape
data class Square(val s: Double, var name: String? = null) : Shape
data object Empty : Shape

class Whens(private val limit: Int) {
    var total = 0

    fun subject(a: Int): Int = when (a) {
        1, 2 -> 1
        in 3..5 -> 2
        !in 0..100, limit -> 3
        else -> 4
    }

    fun noSubject(a: Int, b: Boolean): String {
        when {
            a > 1 && b -> return "x"
            a > 2 || b -> println("y")
            b -> {
                if (a == 0) return "z"
            }
        }
        return "end"
    }

    fun exhaustiveEnum(c: Color) = when (c) {
        Color.RED -> 1
        Color.GREEN -> 2
        Color.BLUE -> 3
    }

    fun exhaustiveSealed(s: Shape): Double {
        return when (s) {
            is Circle -> s.r
            is Square -> s.s
            Empty -> 0.0
        }
    }

    fun exhaustiveBoolean(b: Boolean) {
        when (b) {
            true -> total = 1
            false -> total = 2
        }
    }

    fun notExhaustive(a: Int) {
        when (a) {
            1 -> total++
            2 -> total--
        }
    }

    fun partSealed(s: Shape?): Int {
        val r = when (s) {
            is Circle if s.r > 1.0 && s.r < 2.0 -> 1
            is Circle -> 2
            is Square if s.name == null -> 3
            null -> 0
            is Square, Empty -> 5
        }
        return r
    }

    fun elseIfGuard(s: Shape): Int = when (s) {
        is Circle -> 1
        else if s is Square && total > 1 -> 2
        else -> 3
    }

    fun subjectVal(x: Any): Int {
        when (val y = x.toString()) {
            "a" -> return y.length
            else -> {
                when (y.length) {
                    1 -> total = 1
                    else -> {
                        while (total > 0) {
                            when (total) {
                                5 -> break
                                6 -> continue
                            }
                            total--
                        }
                    }
                }
            }
        }
        return 0
    }

    fun loopElvis(xs: List<String?>): Int {
        for (x in xs) {
            val s = x ?: continue
            val t = s.toIntOrNull() ?: return -1
            if (t > 3) total += t else break
        }
        return total
    }
}
