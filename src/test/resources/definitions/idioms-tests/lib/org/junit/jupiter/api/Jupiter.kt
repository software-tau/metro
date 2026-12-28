package org.junit.jupiter.api

annotation class Test
annotation class Nested
annotation class TestFactory
annotation class RepeatedTest(val value: Int)
annotation class BeforeEach
annotation class Disabled
fun interface Executable { fun execute() }
object Assertions {
    @JvmStatic fun assertTrue(b: Boolean) {}
    @JvmStatic fun assertEquals(a: Int, b: Int) {}
    @JvmStatic fun assertAll(vararg e: Executable) {}
    @JvmStatic fun fail(m: String) {}
}
