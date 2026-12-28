package ops

val top: String? = null
val len = top!!.length + (top?.length ?: 0)
val ext: Int
    get() = top!!.length

fun String?.size2() = this!!.length

fun topFun(a: String?): Int {
    // a!!

    val x = a!!
        .length
    /* b */ val y = a?.length

    return x + (y ?: 0)
}

fun four(a: Int?) = a!! + a!! +
    a!! + a!!

val ob = object : Named {
    override val name: String? = top!!
    override fun twice() = name!!.length + name!!.length
}

fun none(): Int {
    return 0
}
