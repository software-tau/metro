package p

enum class Hue { RED, BLUE }

fun size() = Hue.entries.size
fun labels() = Hue.entries.map { it.name }
fun all() = Hue.entries
fun first() = Hue.RED.name
fun hue() = Hue::class.java
inline fun <reified T : Any> type() = T::class
inline fun <reified T : Any> java() = T::class.java
