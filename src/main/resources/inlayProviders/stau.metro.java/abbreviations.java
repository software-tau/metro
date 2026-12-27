/*<# block opt:end #>*/
class Inventory {
  private final java.util.Map<String, Integer> stock = new java.util.HashMap<>();

  /*<# block [▲ v(G) 11 > 10 · CogC 10] #>*/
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
