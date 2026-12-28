package p

class Jumps {
    fun inside(a: Boolean, xs: List<Int>) {
        if (a) {
            xs.forEach {
                while (true) {
                    if (it > 2) break
                }
            }
        }
    }

    fun outside(a: Boolean, xs: List<Int>) {
        for (x in xs) {
            if (a) {
                run {
                    if (x > 2) continue
                }
            }
        }
    }
}
