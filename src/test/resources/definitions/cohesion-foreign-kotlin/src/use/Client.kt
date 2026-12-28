package use

import data.*

class Client(private val item: Item, count: Int) {
    private var n = count
    private val first = item.size

    fun direct() = item.name + item.size
    fun write() { item.size = 3; item.size += 1 }
    fun operations() { item.work(); item.extended(); topLevel() }
    fun computed() = item.label
    fun top() = level + LIMIT + next
    fun ofCompanion() = Item.made + Item.make().size
    fun reference() = Item::size
    fun java(p: Person) = p.name + p.fullName + p.isAdult
    fun destructured(b: Both): Int {
        val (l, r) = b
        return l + r
    }
    fun half(b: Both): Int {
        val (_, r) = b
        return r
    }
    fun named() = Both(l = 1, r = 2)
    fun invoked(r: Rule) = r()
    fun copied(b: Both) = b.copy(l = 3)
    fun ofEnum() = Mode.values().size + Mode.valueOf("ON").ordinal
    fun lambda(items: List<Item>) = items.map { it.size }
    fun own() = n + first

    companion object {
        fun of(r: Rule) = r.limit
    }
}
