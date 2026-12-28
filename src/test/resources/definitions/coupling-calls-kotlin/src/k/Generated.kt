package k

data class Point(val a: Int, var b: Int = 1) {
    fun self(): Point = copy(a = 1)
}

enum class Color { RED, BLUE }

class CopyUser {
    fun m(p: Point) {
        p.copy()
        p.copy(a = 3)
    }
}

class ComponentUser {
    fun m(p: Point) {
        p.component1()
        p.component2()
    }
}

class EnumUser {
    fun m() {
        Color.values()
        Color.valueOf("RED")
    }
}

class AnyUser {
    fun m(p: Point) {
        p.toString()
        p.hashCode()
        p.equals(p)
    }
}

class NewUser {
    fun m() {
        Point(1)
    }
}
