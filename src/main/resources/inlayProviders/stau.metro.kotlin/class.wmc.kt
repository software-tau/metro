/*<# block [Weighted complexity 5] #>*/
class Inventory {
    private val stock = mutableMapOf<String, Int>()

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
