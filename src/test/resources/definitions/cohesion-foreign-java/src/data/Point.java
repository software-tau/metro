package data;

public record Point(int x, int y, int z) {
    public int z() { return Math.abs(z); }
    public int twice() { return x * 2; }
}
