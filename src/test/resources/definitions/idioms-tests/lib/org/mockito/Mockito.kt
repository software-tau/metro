package org.mockito

interface Mode
interface Stubbing { fun thenReturn(x: Any?) }
interface InOrder { fun <T> verify(t: T): T }
interface MockedStatic<T> { fun verifyNoInteractions() }
object Mockito {
    @JvmStatic fun <T> mock(c: Class<T>): T = TODO()
    @JvmStatic fun <T> verify(t: T): T = t
    @JvmStatic fun <T> verify(t: T, m: Mode): T = t
    @JvmStatic fun times(n: Int): Mode = TODO()
    @JvmStatic fun verifyNoMoreInteractions(vararg m: Any) {}
    @JvmStatic fun `when`(x: Any?): Stubbing = TODO()
}
object BDDMockito {
    interface Then<T> { fun should(): T }
    @JvmStatic fun <T> then(t: T): Then<T> = TODO()
    @JvmStatic fun given(x: Any?): Stubbing = TODO()
}
