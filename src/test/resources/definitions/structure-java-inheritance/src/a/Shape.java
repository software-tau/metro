package a;

public interface Shape {
    int SIDES = 0;
    double area();
    default String label() { return "shape"; }
    default void paint() { }
    static Shape none() { return null; }
    private void hidden() { }
}
