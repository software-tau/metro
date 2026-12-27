/*<# block [Weighted complexity 4] #>*/
class Inventory {
  private final java.util.Map<String, Integer> stock = new java.util.HashMap<>();

  int reserve(String item, int quantity, boolean partial) {
    Integer available = stock.get(item);
    if (available == null || quantity <= 0) {
      return 0;
    }
    if (available < quantity) {
      if (!partial) {
        return 0;
      }
      quantity = available;
    }
    stock.put(item, available - quantity);
    return quantity;
  }
}
