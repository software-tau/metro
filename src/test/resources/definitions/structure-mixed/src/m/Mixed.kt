package m

open class Feed : Base(), Source<String> {
    override fun go() { }
    override fun getVal() = 2
    override fun convert(item: String) = item
    override fun getTitle() = ""
    open var extra = 1
    open val weight: Int get() = 1
}

interface Meter : Source<Int> {
    override fun start() { super.start() }
    val unit: Int
    val scale: Int get() = 2
    fun stop() { }
}

open class Titled : Model() {
    override fun getTitle() = "x"
}

class Deep : n.Report() {
    override fun go() { }
    internal fun sort() { }
}

@JvmRecord
data class Row(val cell: Int) : Source<Int> {
    override fun convert(item: Int) = item
    override fun getTitle() = ""
    override fun toString() = ""
}

object Clock : Source<Long> {
    override fun convert(item: Long) = item
    override fun getTitle() = ""
}
