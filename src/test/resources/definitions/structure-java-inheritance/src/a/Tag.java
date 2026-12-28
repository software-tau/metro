package a;

public record Tag(String label) implements Named {
    @Override public double area() { return 0; }
    @Override public String toString() { return label; }
}
