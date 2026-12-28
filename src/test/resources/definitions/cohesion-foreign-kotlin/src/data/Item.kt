package data

const val LIMIT = 3
var level = 1
val next get() = level + 1
fun topLevel() = 1
fun Item.extended() = name

open class Item(val name: String, var size: Int) {
    val label get() = name + size
    fun work() { size++ }
    companion object {
        var made = 0
        fun make() = Item("", 0)
    }
}

data class Both(val l: Int, val r: Int)

class Rule(val limit: Int) {
    operator fun invoke() = limit
}

enum class Mode { ON, OFF }
