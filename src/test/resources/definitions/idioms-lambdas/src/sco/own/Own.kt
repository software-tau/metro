package sco.own

inline fun <T, R> T.let(f: (T) -> R): R = f(this)
class Box { fun run(f: () -> Unit) = f(); fun also(f: (Box) -> Unit): Box = this }
