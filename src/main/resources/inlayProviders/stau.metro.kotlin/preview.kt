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

    /*<# block [▲ Cyclomatic 11 > 10 · Cognitive 11] #>*/
    fun shelf(item: String, weight: Int, cold: Boolean, fragile: Boolean): String {
        if (item.isEmpty() || weight <= 0) {
            return "none"
        }
        if (cold && weight > 20) {
            return "A"
        }
        if (cold || item.startsWith("fresh")) {
            return "B"
        }
        if (fragile && weight > 5 || item.startsWith("glass")) {
            return "C"
        }
        return if (weight > 20) "D" else "E"
    }
}
