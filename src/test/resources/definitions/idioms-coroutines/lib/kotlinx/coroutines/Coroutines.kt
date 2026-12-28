package kotlinx.coroutines

interface Job { val isActive: Boolean; fun cancel(); suspend fun join() }
interface Deferred<out T> : Job { suspend fun await(): T }
interface CoroutineScope
object GlobalScope : CoroutineScope
fun CoroutineScope.launch(block: suspend CoroutineScope.() -> Unit): Job = TODO()
fun <T> CoroutineScope.async(block: suspend CoroutineScope.() -> T): Deferred<T> = TODO()
fun <T> runBlocking(block: suspend CoroutineScope.() -> T): T = TODO()
suspend fun <T> coroutineScope(block: suspend CoroutineScope.() -> T): T = TODO()
suspend fun <T> awaitAll(vararg deferreds: Deferred<T>): List<T> = TODO()
