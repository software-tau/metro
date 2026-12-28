package k

import c.X
import java.io.IOException
import org.slf4j.Logger

fun io() {}
class Own { fun error(s: String) {} }

class Kc(val logger: Logger, val log: Logger?) {
    val p = try { 1 } catch (e: Exception) { }
    init { try { io() } catch (e: Exception) { logger.info("x") } }

    fun e1() { try { io() } catch (ignored: Exception) {
        // nothing
    } catch (t: Throwable) { ; } }
    fun e2() = try { io() } catch (e: Exception) { Unit }
    fun e3() { val r = object : Runnable { override fun run() { try { io() } catch (e: Exception) { } } }; r.run() }
    fun e4() { listOf(1).forEach { try { io() } catch (_: Exception) { } } }

    fun g1() { try { io() } catch (e: Exception) { logger.warn("x") } }
    fun g2() { try { io() } catch (e: Exception) { log?.warn("x") } }
    fun g3() { try { io() } catch (e: Exception) { log!!.warn("x") } }
    fun g4() { try { io() } catch (e: Exception) { e.printStackTrace() } }
    fun h1() { try { io() } catch (e: Exception) { println(e) } }
    fun h2() { try { io() } catch (e: Exception) { return logger.info("x") } }

    fun k1() { try { io() } catch (e: Exception) { throw X("m", e) } }
    fun k2() { try { io() } catch (e: Exception) { throw X(e.cause ?: e) } }
    fun k3() { try { io() } catch (e: Exception) { e.cause?.let { throw X(it) } } }
    fun k4() { try { io() } catch (e: Exception) { throw X("m").apply { initCause(e) } } }
    fun k5() { try { io() } catch (e: Exception) { fun l() { throw X("b") }; l() } }
    fun k6() { try { io() } catch (e: Exception) { Own().error("x") } }

    fun l1() { try { io() } catch (e: Exception) { throw X(e.message) } }
    fun l2() { try { io() } catch (e: Exception) { throw X("failed $e") } }
    fun l3() { try { io() } catch (e: Exception) { error("x") } }
    fun l4() { try { io() } catch (e: Exception) { throw kotlin.error("x") } }
    fun l5() { try { io() } catch (e: Exception) { val m = e.message; throw X(m) } }
    fun l6(s: String?): String { try { io() } catch (e: Exception) { return s ?: throw X("a") }; return "" }
    fun l7() {
        try { io() } catch (e: Exception) {
            try { io() } catch (f: Exception) { throw X("a") } finally { error("b") }
        }
    }
    fun l8() { try { io() } catch (e: Exception) { e.message?.let { throw X(it) } } }

    companion object { val z = try { 1 } catch (e: Exception) { throw X("d") } }
}
val top = try { 1 } catch (e: Exception) { }
fun onTop() { try { io() } catch (e: Exception) { e.printStackTrace() } }
