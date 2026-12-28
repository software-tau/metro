package s.sub

import s.C

class Other { suspend fun s1() = 1; suspend fun s2() = 1 }
class Point(val x: Int) { fun Point.member() = 1 }
fun C.fromOtherPackage() = 1
suspend fun C.suspending2() = 1
