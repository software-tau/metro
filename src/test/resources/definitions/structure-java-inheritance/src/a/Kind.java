package a;

public enum Kind implements Shape {
    ROUND { @Override public void paint() { } }, FLAT;
    private int uses;
    @Override public double area() { return uses; }
}
