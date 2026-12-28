package g

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.GlobalScope as GS
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.produce
import kotlinx.coroutines.launch
import kotlinx.coroutines.launch as go

class Glob(val j: Job = GS.async { 1 }) {
    val a = GS.launch { }
    val c get() = kotlinx.coroutines.GlobalScope.async { 1 }

    init { GS.go { GS.launch { } } }

    fun produced() = GS.produce<Int> { }
    fun inWith() = with(GS) { launch { } }
    fun variable(): Job { val s = GS; return s.launch { } }
    fun inParentheses() = (GS).launch { }
    fun local() {
        fun x() = GS.launch { }
        object : Runnable { override fun run() { GS.go { } } }.run()
        x()
    }
    fun text() = "GlobalScope.launch { }"

    class Nested { fun n() = GS.async { } }
    companion object { val scope: CoroutineScope = GS; val started = GS.launch { } }
}

interface G { fun a(); fun b() = GS.launch { } }
