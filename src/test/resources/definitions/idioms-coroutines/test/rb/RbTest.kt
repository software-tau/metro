package rb

import kotlinx.coroutines.*

class RbTest {
    fun a() = runBlocking { }
    fun b() { GlobalScope.launch { }; runBlocking { } }
}
