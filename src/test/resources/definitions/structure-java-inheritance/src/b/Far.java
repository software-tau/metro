package b;

/// In another package: it does not inherit `local`, nor override it.
public class Far extends a.Base {
    public Far() { super(5); }
    void local() { }
    @Override public double area() { return 1; }
    @Override public void draw() { }
    @Override public int cost() { return 2; }
}
