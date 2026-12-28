package q

class Written {
    val plain: Plain? = null
    val made: Map<String, List<out Made>>? = null
    val far: ((Far) -> Unit)? = null
}

class Signature<X : Plain>(mark: Mark) {
    fun make(made: Made): Far? = null
}

class Inferred {
    val made = Maker().make()
}

class Chain {
    fun m(maker: Maker) = maker.make().far()
}

class Checks {
    fun m(o: Any): Any = when (o) {
        is Made -> o
        !is Plain -> Far::class
        else -> o as Mark
    }
}

class Lambdas {
    fun m(taker: Taker, maker: Maker) {
        taker.take { }
        maker.all().forEach { it.n = 1 }
        val f = { plain: Plain -> 1 }
    }
}

class Inherited {
    fun m(sub: Sub) {
        sub.run()
        sub.size = 1
    }
}

@Note(Far::class)
class Annotated {
    @Throws(Fault::class)
    fun m() {
    }
}

class Companions {
    fun m(): String = Named.TAG + Named.build() + Named.Factory.build()
}

class SharedUser {
    val made: Any? = Shared.of()
}

class Operators {
    fun m(numbers: Numbers) {
        numbers.num + numbers.num
    }
}

class Destructured {
    fun m(numbers: Numbers) {
        val (a, b) = numbers.num
    }
}

class Delegated {
    val num by Num()
}

class Delegating(mark: Mark) : Mark by mark

class TopLevel {
    fun m(): Int = LIMIT
}

class Extension {
    fun m(sub: Sub): Int = sub.extended()
}

class Aliased {
    fun m(alias: Alias) {}
}

class Unnamed {
    val mark: Any = object : Mark {
        val far: Far? = null
    }

    fun m() {
        class Local : Plain()
        Local()
    }
}

class Outer {
    val x = 0

    inner class Inner {
        fun outer() = this@Outer.x
    }
}

/** [Plain] */
class Documented
