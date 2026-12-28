package shop;

public enum Level {
    LOW, HIGH;
    private int uses;
    public Level next() { uses++; return this == LOW ? HIGH : LOW; }
}
