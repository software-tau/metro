package m

import java.util.ArrayList as AL
import kotlin.collections.MutableList as ML
import kotlin.collections.mutableListOf as newList

class Renamed {
    val a: AL<Int>? = null
    val b: ML<Int> = newList()
    val c = AL<Int>()
    val d = newList<Int>()

    val e = newList<Int>().toList()
    val f: List<Int> = newList()
}
