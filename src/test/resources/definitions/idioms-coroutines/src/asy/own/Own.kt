package asy.own

import kotlinx.coroutines.CoroutineScope

fun CoroutineScope.async(x: Int, f: () -> Int) = f() + x
fun use(s: CoroutineScope) { s.async(1) { 1 } }
