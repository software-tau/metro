package sco

data class Line(val amount: Int, val tags: List<String>)
data class Order(val lines: List<Line>)

class Its(o: List<Order>, val x: Any = o.map { it.lines.map { it.amount } }) {
    val f = o.map { it.lines.filter { it.amount > 0 } }

    fun help(orders: List<Order>) = orders.map { it.lines.filter { it.amount > 1 } }
    fun siblings(o: List<Order>) = o.map { it.lines }.map { it.size }
    fun outerNamed(o: List<Order>) = o.map { order -> order.lines.filter { it.amount > 1 } }
    fun outerUnused(o: List<Order>) = o.map { o.map { it.lines } }
    fun innerNamed(o: List<Order>) = o.map { it.lines.map { l -> l.amount } }
    fun innerUnused(o: List<Order>) = o.map { it.lines.map { 1 } }
    fun three(o: List<Order>) = o.map { it.lines.map { it.tags.map { it.length } } }
    fun gap(o: List<Order>) = o.map { it.lines.map { l -> l.tags.map { it.length } } }
    fun gapUnused(o: List<Order>) = o.map { it.lines.map { listOf(1).map { it + 1 } } }
    fun two(o: List<Order>) = o.map { it.lines.map { it.amount } + it.lines.map { it.tags.size } }
    fun runNoParam(o: Order?) = o?.let { run { it.lines } }
    fun runBetween(o: Order?) = o?.let { it.run { lines.map { it.amount } } }
    fun runOnly(o: Order?) = o?.let { run { o.lines.map { it.amount } } }
    fun runUsesOuterOnly(o: Order?) = o?.let { with(it) { it.lines.map { l -> it } } }
    fun outerAfter(o: List<Order>) = o.map { val z = o.map { it.lines }; z.size + it.lines.size }
    fun viaLocalNamedIt(o: List<Order>) = o.map { val it = 3; listOf(1).map { it + 1 } }
    fun explicitIt(o: List<Order>) = o.map { it -> it.lines.map { it.amount } }
    fun innerExplicitIt(o: List<Order>) = o.map { it.lines.map { it -> it.amount } }
    fun localFun(o: List<Order>) = o.map {
        fun g(l: List<Line>) = l.map { it.amount }
        g(it.lines)
    }
    fun paramIt(it: List<Order>) = it.map { it.lines }
    fun localVarIt(o: List<Order>): Any { val it = o; return it.map { it.lines.size } }
    fun inObj(o: List<Order>) = o.map {
        object {
            val a = it.lines
            fun b() = a.map { it.amount }
        }
    }
    fun template(o: List<Order>) = o.map { "${it.lines} $it ${o.map { "$it" }}" }
    fun sel(o: List<Order>) = o.map { it.lines.let { it.also { println(it) } } }
    fun anonBetween(o: List<Order>) = o.map { it.lines.map(fun(l: Line) = l.tags.map { it.length }) }
    fun shadowRead(o: List<Order>) = o.map { it.lines.map { it.tags }.also { run { println(it) } } }
    val acc get() = listOf(listOf(1)).map { it.map { it + 1 } }
    fun sam(l: List<Int>) = l.map { Op { it + 1 }.go(it) }
}

fun topIt(o: List<Order>) = o.flatMap { it.lines.flatMap { it.tags } }
