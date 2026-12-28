package a;

public class Circle extends Base implements Named {
    private double radius;
    public Circle() { super(1); }
    public Circle(double radius) { super(2); this.radius = radius; }
    @Override public double area() { return radius; }
    @Override public String label() { return "circle"; }
    @Override public void draw() { }
    @Override public int cost() { return 3; }
    @Override public void move() { }
    class Arc { }
    interface Part { void cut(); }
}
