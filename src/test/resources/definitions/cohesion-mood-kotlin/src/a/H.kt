package a

import kotlin.time.Duration

open class H {
    open val d: Duration = Duration.ZERO
    protected val s: Duration = Duration.ZERO
    var q: Duration = Duration.ZERO
        private set
    open fun f(m: Duration) = m
    protected open fun p(m: Duration) = m
    private fun r(m: Duration) = m
}

interface G {
    val u: UInt
    fun g(x: UInt)
}

class I1(override val u: UInt) : G {
    override fun g(x: UInt) { }
}
