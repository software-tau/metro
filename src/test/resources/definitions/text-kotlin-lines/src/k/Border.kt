package k

/**
 * Doc of the class.
 */
class Border( // header
    /** Doc of p. */ /* and p */ val p: Int
) {
    val r = 1; val s = 2 /* one */ /* two */

    val t: String
        /* the getter */
        get() = """
            // no comment

            """ // after the text

    init {
        /* two
           lines */ /* and another */
        println(p) // TODO in init
    }

    fun a() = 1; fun b() = 2 // after b

    /** One. */ fun c(/** Two. */ x: Int): Int {
        // TODO
        return x /* a */ + p /* b */
    }

    interface Shape { // FIXME
        /** KDoc. */
        /* a */ fun area(): Double // b
    }
}

/* above */
fun top() = 1 /* x */ + 2 /* y */
