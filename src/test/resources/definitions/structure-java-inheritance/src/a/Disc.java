package a;

public record Disc(int radius, int depth) implements Shape {
    static int made;
    public Disc { made++; }
    @Override public double area() { return radius; }
    @Override public int depth() { return 1; }
    @Override public String toString() { return "disc"; }
}
