package s

import s.sub.Point as Dot

fun C.plain() = 1
fun C?.nullable() = 1
suspend fun C.suspending() = 1
fun (C?).inParentheses() = 1
infix fun C.inf(x: C) = 1
fun CA.viaAlias() = 1
fun (C.() -> Unit).onFunction() = 1
fun <T : C> T.onParameter() = 1
fun C.Companion.onCompanion() = 1
fun C.Nested.In2.onInner() = 1
fun <T> Gen<T>.onGeneric() = 1
fun Gen<C>.I.onInnerOfGeneric() = 1
fun List<C>.onLibrary() = 1
fun Sus.onInterface() = 1
fun Single.onObject() = 1
fun Col.onEnum() = 1
fun Sl.One.onNested() = 1
fun Dot.onImportAlias() = 1
fun Rec.onRecord() = 1
fun Rec.Deep?.onNestedInJava() = 1
val C.property get() = 1
