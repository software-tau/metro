package kotlinx.coroutines.channels

import kotlinx.coroutines.CoroutineScope

interface ProducerScope<in E> : CoroutineScope
fun <E> CoroutineScope.produce(block: suspend ProducerScope<E>.() -> Unit): E = TODO()
