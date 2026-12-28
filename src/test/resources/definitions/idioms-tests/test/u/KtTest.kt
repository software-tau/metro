package u

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertTrue as ok
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Test as Check
import org.junit.jupiter.api.TestFactory

class KtTest {
    @Test fun a() { assertEquals(1, 1); assert(1 == 1); check(true) }
    @Check fun b() = ok(true)
    @Test fun inLambda() { listOf(1).forEach { assertTrue(it > 0) } }
    @Test fun inClasses() {
        object : Runnable { override fun run() { assertTrue(true) } }.run()
        class L { fun m() { assertTrue(true) } }
        L().m()
    }
    @Test fun chain() { Page().assertTitle("a").assertEmpty() }
    @TestFactory fun f() = listOf(dynamicTest("a") { assertTrue(true) }, dynamicTest("b") { })
    fun testWithoutAnnotation() { assertTrue(true) }
    internal fun testInternal() { assertTrue(true) }
    private fun testPrivate() { assertTrue(true) }
    fun testWithResult(): Int { assertTrue(true); return 1 }
    fun helper() { assertTrue(true) }

    @Nested inner class In { @Test fun n() { assertTrue(true) } }
}
abstract class KBase { @Test fun base() { assertTrue(true) } }
class KInherits : KBase()
class KPlain { fun testLike() { assertTrue(true) } }
class Page { fun assertTitle(t: String) = this; fun assertEmpty() = this }
