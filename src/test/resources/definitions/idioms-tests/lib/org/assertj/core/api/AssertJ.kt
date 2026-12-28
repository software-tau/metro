package org.assertj.core.api

import java.util.function.Consumer

interface StringAssert {
    fun isNotNull(): StringAssert
    fun hasSize(n: Int): StringAssert
    fun satisfies(c: Consumer<String>): StringAssert
}
object Assertions { @JvmStatic fun assertThat(s: String): StringAssert = TODO() }
object BDDAssertions { @JvmStatic fun then(s: String): StringAssert = TODO() }
