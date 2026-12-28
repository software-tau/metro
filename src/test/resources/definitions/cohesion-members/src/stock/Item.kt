package stock

import shop.Cart
import shop.Level

class Item(val code: String, var price: Long, internal var hidden: Int) {
    var stock = 0
        private set
    lateinit var owner: String
    private val cart = Cart()
    val label get() = code + price
    fun sell(level: Level) { stock-- }

    companion object {
        const val MAX = 9
        var made = 0
        @JvmField var last: Item? = null
        fun make() = Item("", 0, 0)
    }
}

interface Priced {
    val price: Long
    fun discount() = 0
}

private class Shelf {
    var rows = 1
}

var opened = 0
val closed = 1
private var count = 0
