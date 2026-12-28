package shop;

record Money(long amount, String currency) {
    public static Money last;
    public String currency() { return currency.trim(); }
    public Money twice() { return new Money(amount * 2, currency); }
}
