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

  /*<# block [▲ Cyclomatic 11 > 10 · Cognitive 10] #>*/
  String shelf(String item, int weight, boolean cold, boolean fragile) {
    if (item.isEmpty() || weight <= 0) {
      return "none";
    }
    if (cold && weight > 20) {
      return "A";
    }
    if (cold || item.startsWith("fresh")) {
      return "B";
    }
    if (fragile && weight > 5 || item.startsWith("glass")) {
      return "C";
    }
    return weight > 20 ? "D" : "E";
  }
}
