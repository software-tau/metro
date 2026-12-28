package p

class Flow {
    var total = 0

    fun ifValue(a: Int, b: Int): Int {
        val m = if (a > b) a else if (a == b) 0 else b
        val n = if (m > 0) {
            total++
            m + 1
        } else {
            if (a > 0) 5 else 6
        }
        return if (n > m) n else m
    }

    fun tryValue(s: String): Int {
        val r = try {
            s.toInt()
        } catch (e: NumberFormatException) {
            -1
        } catch (e: java.lang.NumberFormatException) {
            -2
        } catch (_: RuntimeException) {
            return 3
        } finally {
            total = 2
        }
        return r
    }

    fun lambdas(xs: List<Int?>): Int {
        xs.forEach {
            if (it == null) return@forEach
            if (it > 3) return it
            total += it
        }
        xs.forEach lit@{ y ->
            if (y === null) return@lit
            while (true) {
                if (y !== null && y > total) return@lambdas 7
            }
        }
        for (x in xs) {
            run {
                if (x == null) continue
                if (x > 5) break
            }
        }
        return xs.map(fun(z: Int?): Int { return z ?: 0 }).sum()
    }

    fun local(n: Int): Int {
        fun fact(k: Int): Int {
            if (k < 2) return 1
            return k * fact(k - 1)
        }
        fun twice(k: Int) = k * 2
        class Loc(val q: Int) {
            init {
                if (q > 0) total = q
            }

            fun go(): Int {
                return q
            }
        }
        return if (n > 0) fact(n) + twice(n) else Loc(n).go()
    }

    fun labels(m: List<List<Int>>) {
        outer@ for (r in m) {
            for (i in r) {
                if (i == 1) continue@outer
                if (i == 2) break@outer
                if (i == 3) break
                do {
                    total++
                } while (total < i)
            }
        }
    }

    fun forever() {
        while (true) {
            total++
        }
    }

    fun nested(a: Boolean, b: Boolean): Int {
        if (a) {
            val x = if (b) {
                try {
                    1
                } finally {
                    listOf(1).forEach { println(it) }
                }
            } else 2
            return x
        }
        val o = object : Runnable {
            var n = 1

            init {
                if (a) n = 2
            }

            override fun run() {
                if (a && b || a) n++
                fun inner() {
                    n--
                }
                inner()
            }
        }
        o.run()
        return 0
    }
}
