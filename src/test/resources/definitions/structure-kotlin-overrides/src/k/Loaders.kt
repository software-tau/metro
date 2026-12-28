package k

abstract class Loader<L> {
    abstract fun all(items: List<L>): Int
    open suspend fun load(): Any = 1
    open fun clear() { }
    open fun rest() { }
}

class Files : Loader<Number>() {
    override fun all(items: List<Number>) = 1
    override suspend fun load(): String = ""
    @Deprecated("", level = DeprecationLevel.HIDDEN)
    override fun clear() { }
}

class News : Feed {
    override fun raw(items: List<*>) { }
    override fun map(items: Map<*, *>) { }
}
