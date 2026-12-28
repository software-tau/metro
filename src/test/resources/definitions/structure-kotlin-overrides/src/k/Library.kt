package k

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

// Java sees `remove(int)` in `ArrayList`
class Names : ArrayList<String>() {
    override fun removeAt(index: Int): String = ""
}

class Few : Iterable<String> {
    override fun iterator(): Iterator<String> = listOf("").iterator()
}

class Press : (Int) -> Unit {
    override fun invoke(p1: Int) { }
}

// The members of a Kotlin library, with `get`, `fold`, `minusKey` and `plus` as interface functions with a body
class Tag : AbstractCoroutineContextElement(Tag) {
    companion object Key : CoroutineContext.Key<Tag>
}

class Mark : CoroutineContext.Element {
    override val key: CoroutineContext.Key<*> get() = Tag
    override fun <R> fold(initial: R, operation: (R, CoroutineContext.Element) -> R): R = initial
}
