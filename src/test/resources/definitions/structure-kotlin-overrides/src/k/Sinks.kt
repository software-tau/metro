package k

interface Sink<T> {
    fun put(item: T)
    fun take(item: T) { }
}

class Numbers : Sink<Int> {
    override fun put(item: Int) { }
    override fun take(item: Int) { }
}

@JvmInline
value class Meters(val value: Int)

class Lengths : Sink<Meters> {
    override fun put(item: Meters) { }
    override fun take(item: Meters) { }
}

class Nothings : Sink<Nothing?> {
    override fun put(item: Nothing?) { }
    override fun take(item: Nothing?) { }
}

class Actions : Sink<(Int) -> Unit> {
    override fun put(item: (Int) -> Unit) { }
    override fun take(item: (Int) -> Unit) { }
}

class Both(sink: Sink<Int>) : Sink<Int> by sink

// Takes the body of `take` away
interface Lower : Sink<Int> {
    override fun take(item: Int)
}

class Under : Lower {
    override fun put(item: Int) { }
    override fun take(item: Int) { }
}
