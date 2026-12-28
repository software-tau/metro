package p

class Returns(val on: Boolean) {
    constructor(n: Int) : this(n > 0) {
        if (n > 1) return
        error("no")
    }

    fun fail(text: String): Nothing = throw IllegalStateException(text)

    fun either() {
        if (on) return else fail("either")
    }

    fun stops() {
        println("a")
        TODO()
    }

    fun maybe() {
        if (on) error("b")
    }

    fun caught() {
        try {
            error("b")
        } catch (e: IllegalStateException) {
            println(e)
        }
    }

    fun branches(n: Int) {
        when {
            n > 2 -> return
            n > 1 -> return
            else -> this.fail("n")
        }
    }

    fun mayBeNull(other: Returns?) {
        other?.fail("x")
    }

    fun value(xs: List<Int>): Int {
        xs.forEach {
            if (it == 0) return@forEach
            if (it > 3) return it
        }
        if (on) return 1
        return 2
    }

    fun expression() = println("x")

    var written: Int = 3
        get() = if (field > 0) field else 1
        set(value) {
            if (value == field) return
            field = value
        }
}

class Never {
    init {
        error("never")
    }
}

class Once {
    init {
        println("once")
    }
}
