package k

/**
 * @property a the a
 * @param b the b
 */
class AfterProperty(val a: Int, val b: Int, val c: Int, d: Int) {
    /** Doc. */ val e = 1
    val f = /** not of f */ 2
}

/**
 * Doc.
 *
 * @constructor Creates it.
 * @param a the a
 */
class AfterConstructor(val a: Int, val b: Int) {
    /** Doc. */
    fun one() = 1
    fun two() = /** not of two */ 2
    /** Doc. */
    constructor() : this(1, 2)

    companion object {
        /** Doc. */ const val K = 1
    }
}

/** Doc. */
interface Face {
    /** Doc. */ val v: Int
    fun m()
    /** Doc. */ fun n()
}

@Suppress("unused") /** Doc. */
fun top() = /** not of top */ 3
fun undocumented() = /** of nothing */ 4
/** Doc. */ val prop = 1
