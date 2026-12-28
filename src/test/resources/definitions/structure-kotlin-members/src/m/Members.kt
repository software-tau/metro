package m

interface Titled {
    val title: String
    val short: String get() = title.take(3)
    var note: String
    fun show()
    fun hide() = println(title)
    private fun log() { }
    companion object { const val LIMIT = 80 }
}

abstract class Item(override val title: String, protected var rank: Int) : Titled {
    constructor() : this("", 0)
    abstract val price: Double
    val cheap get() = price < 10
    var last = 0
        private set
    open var discount = 0.0
        set(value) { field = value; changed() }
    val lines by lazy { 1 }
    lateinit var owner: String
    private fun changed() { }
    internal open fun reset() { }
    override fun show() = changed()
    companion object {
        const val MAX = 9
        var made = 0
        @JvmStatic fun create() = made++
    }
    inner class Slot(val at: Int)
}

data class Book(override val title: String, val pages: Int) : Item(title, 1) {
    override val price get() = 1.5
    override var note = ""
        get() = field.trim()
    override fun reset() { }
    override fun hide() { }
    override fun toString() = title
    fun read(): Book = copy(pages = pages - 1)
}

enum class Size(val cm: Int) {
    SMALL(10) { override fun fits(n: Int) = n < cm },
    LARGE(90);
    private var asked = 0
    open fun fits(n: Int) = n <= cm
}

sealed class Shape {
    abstract val area: Int
    open fun name() = "shape"
    object Dot : Shape() { override val area = 0 }
    class Ring(val r: Int) : Shape() {
        override val area get() = r
        override fun name() = "ring"
    }
}

annotation class Mark(val level: Int)
