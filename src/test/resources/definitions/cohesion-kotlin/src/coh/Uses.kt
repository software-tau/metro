package coh

data class Named(val a: Int, val b: Int) {
    fun ra() = a
    fun rb() = b
    fun positional() = Named(1, 2)
    fun named() = Named(a = 1, b = 2)
    fun copied() = copy(a = 1)
}

data class Parts(val a: Int, val b: Int, val c: Int) {
    fun ra() = a
    fun rb() = b
    fun rc() = c
    fun both(o: Parts): Int {
        val (x, y) = o
        return x + y
    }
    fun second(o: Parts): Int {
        val (_, y) = o
        return y
    }
    fun inLambda(l: List<Parts>) = l.map { (x) -> x }
}

class Text(val a: Int, val b: Int) {
    override fun toString() = "$a"
    fun text() = toString()
    fun ra() = a
}

class Rule(private val limit: Int, val name: String) {
    operator fun invoke() = limit
    fun twice() = this() * 2
    fun label() = name
}
