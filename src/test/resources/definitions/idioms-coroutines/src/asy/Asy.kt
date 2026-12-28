package asy

import asy.own.async as ownAsync
import kotlinx.coroutines.*
import kotlinx.coroutines.async
import kotlinx.coroutines.async as later

fun take(d: Deferred<*>) = d

class Asy(val s: CoroutineScope) {
    var prop: Deferred<Int>? = null
    val stored = s.async { 1 }

    init {
        s.async { 1 }
        val lost = s.async { 2 }
        val taken = s.async { 3 }
        take(taken)
    }

    fun discard() { s.async { 1 } }
    fun discardAlias() { s.later { 1 } }
    fun own() { s.ownAsync(1) { 2 } }
    fun returned() = s.async { 1 }
    fun returnedLater(): Deferred<Int> { val d = s.async { 1 }; return d }
    fun neverUsed() { val d = s.async { 1 } }
    suspend fun awaited() { val d = s.async { 1 }; println(d.await()) }
    suspend fun chained() { s.async { 1 }.await() }
    fun chainedLet() { s.async { 1 }.let { println(it) } }
    suspend fun all() { val a = s.async { 1 }; val b = s.async { 2 }; awaitAll(a, b) }
    suspend fun joined() { val d = s.async { 1 }; d.join() }
    fun cancelled() { s.async { 1 }.cancel() }
    fun state() { val d = s.async { 1 }; println(d.isActive) }
    fun toProperty() { val d = s.async { 1 }; prop = d }
    fun toEarlierVariable() { var d: Deferred<Int>? = null; d = s.async { 1 } }
    fun argument() { take(s.async { 1 }) }
    fun inMap(l: List<Int>) = l.map { s.async { it } }
    fun inForEach(l: List<Int>) { l.forEach { s.async { it } } }
    fun inFor(l: List<Int>) { for (x in l) s.async { x } }
    fun inScope() = s.launch { async { 1 } }
    suspend fun twoInScope() = coroutineScope { async { 1 }; async { 2 }.await() }
    fun branches(b: Boolean) { if (b) s.async { 1 } else s.async { 2 } }
    fun branchValue(b: Boolean) = if (b) s.async { 1 } else s.async { 2 }
    fun branchVariable(b: Boolean) { val d = if (b) s.async { 1 } else s.async { 2 } }
    suspend fun branchAwaited(b: Boolean) { val d = if (b) s.async { 1 } else s.async { 2 }; d.await() }
    fun whens(x: Int) { when (x) { 1 -> s.async { 1 }; else -> { s.async { 3 }; println() } } }
    fun tryValue() = try { s.async { 1 } } catch (e: Exception) { s.async { 2 } } finally { s.async { 3 } }
    fun elvis(d: Deferred<Int>?) { d ?: s.async { 1 } }
    fun elvisVariable(d: Deferred<Int>?) { val e = d ?: s.async { 1 } }
    fun cast() { s.async { 1 } as Job }
    fun annotated() { @Suppress("unused") s.async { 1 } }
    fun compared() { val d = s.async { 1 }; println(d == null) }
    fun inTemplate() { val d = s.async { 1 }; println("$d") }
    fun safe(x: CoroutineScope?) { x?.async { 1 } }
    fun localFunction() { fun f() { s.async { 1 } }; f() }
    fun inObject() { val d = s.async { 1 }; object { suspend fun f() = d.await() }.hashCode() }
    fun nested() { s.async { s.async { 1 } } }
    val accessor: Int get() { s.async { 1 }; return 1 }

    class Nested(val s: CoroutineScope) { fun n() { s.async { 1 } } }
    companion object { fun c(s: CoroutineScope) { s.async { 1 } } }
}

val top = GlobalScope.async { 1 }
fun onTop() { GlobalScope.async { 1 } }
interface Starter { fun x(s: CoroutineScope) { s.async { 1 } } }
