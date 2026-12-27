/*<# block opt:end #>*/
class Inventory {
  private final java.util.Map<String, Integer> stock = new java.util.HashMap<>();

  int size() {
    return stock.size();
  }

  /*<# block [Cyclomatic 5 · Cognitive 5] #>*/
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
