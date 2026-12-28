@file:JvmName("Shelf")

package m

const val PAGES = 100
private var opened = 0
var wide: Int
    get() = opened
    set(value) { opened = value }

fun shelf(): Runnable = object : Runnable { override fun run() { } }

private fun sort(names: List<String>) = names.map { it.trim() }.sortedWith { a, b -> a.length - b.length }

object Keeper { const val KEY = "k" }
