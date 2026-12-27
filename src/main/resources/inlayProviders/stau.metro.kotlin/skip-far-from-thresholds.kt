/*<# block opt:end #>*/
class Inventory {
    private val stock = mutableMapOf<String, Int>()

    fun size(): Int = stock.size

    /*<# block [Cyclomatic 5 · Cognitive 5] #>*/
    fun reserve(item: String, quantity: Int, partial: Boolean): Int {
        val available = stock[item]
        if (available == null || quantity <= 0) {
            return 0
        }
        var reserved = quantity
        if (available < quantity) {
            if (!partial) {
                return 0
            }
            reserved = available
        }
        stock[item] = available - reserved
        return reserved
    }
}
