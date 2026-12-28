package rb

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runBlocking as block

fun main() { runBlocking { }; listOf(1).forEach { block { } } }
fun main(args: Array<String>) = runBlocking { }
fun notMain() = runBlocking { block { 1 } }
fun main(x: Int) = runBlocking { x }
fun String.main() = runBlocking { }

class R(val x: Int = runBlocking { 1 }) {
    val a by lazy { block { 3 } }
    val c get() = runBlocking { 4 }
    fun main() { runBlocking { } }
    fun own() = Own.runBlocking { 1 }
    companion object { @JvmStatic fun main(args: Array<String>) = runBlocking { } }
}

object Own { fun <T> runBlocking(f: () -> T) = f() }
val top = runBlocking { 1 }
interface I { fun d() = runBlocking { 1 } }
