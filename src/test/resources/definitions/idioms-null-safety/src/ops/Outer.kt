package ops

class Outer {
    val f = object : Named {
        override val name: String? = top!!
        override fun twice(): Int {
            return name?.length ?: 4
        }
    }
    val g: () -> Int = {
        class Loc {
            val k = top!!
            fun m() = top!!.length
        }
        Loc().m() + top!!.length
    }

    fun h(): Int {
        class Loc2(val a: String?) {
            val k = a!!
            fun m() = a!!.length
        }
        return Loc2("").m()
    }
}
