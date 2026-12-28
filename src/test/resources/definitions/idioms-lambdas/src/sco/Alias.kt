package sco

import kotlin.let as lett
import kotlin.run as go

fun alias(s: String) = s.lett { it.lett { z -> z.go { length } } }
