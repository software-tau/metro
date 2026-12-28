package b

import a.H
import kotlin.time.Duration

class K1(override val d: Duration) : H() {
    override fun f(m: Duration) = m
    override fun p(m: Duration) = m
}

class K2 : H() {
    override val d: Duration get() = Duration.INFINITE
}

class K3 : H()
