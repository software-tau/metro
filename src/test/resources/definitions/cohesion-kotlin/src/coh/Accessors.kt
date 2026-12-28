package coh

class Logged {
    private var log = 0
    var a = 0
        set(v) { field = v; log++ }
    fun read() = a
    fun readLog() = log
    fun write() { a = 2 }
    fun add() { a += 2 }
}

class Scaled {
    var raw = 1
        get() = field * factor
    var factor = 2
    fun read() = raw
    fun write() { raw = 3 }
    fun readFactor() = factor
}

class Counter {
    private var n = 0
    fun inc() { n++; total++ }
    fun current() = n
    companion object {
        private var total = 0
        fun all() = total
    }
}
