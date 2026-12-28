package p

class Tree(val left: Tree?, val right: Tree?) {
    fun nodes(): Int = 1 + (left?.nodes() ?: 0) + (right?.nodes() ?: 0)

    fun text(n: Number): String = text(n.toString())

    fun text(s: String): String = s

    fun walk(tree: Tree) {
        tree.walk(this)
    }

    infix fun joins(other: Tree): Boolean = other === this || other joins this

    override fun hashCode(): Int = super.hashCode()

    fun later(n: Int): Runnable = object : Runnable {
        override fun run() {
            later(n - 1)
        }
    }
}
