package k

import k.Imported as Renamed

@JvmInline
value class Amount(val i: Int) {
    constructor(s: String) : this(s.length)

    init {
        one()
    }
}

class AmountUser {
    fun m() {
        Amount(1)
        Amount("a")
    }

    fun priced(): Priced = Priced(Amount(2))
}

class Priced(val amount: Amount)

open class Base(val i: Int) {
    constructor() : this(0)
}

typealias Alias = Base

class Sub : Alias(3)

fun make(): Any = Alias()

class Imported(val i: Int)

class RenamedUser {
    fun m() {
        Renamed(3)
    }
}

class Argument {
    val base: Any = object : Base(one()) {}
    val root: Any = object : Root by root() {}
}

@JvmName("other")
fun named() {
}

fun callNamed() {
    named()
}
