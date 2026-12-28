package coh;

public class Basic {
    private int a, b, c;

    public int useA() { return a; }
    public int useAB() { return a + b; }
    int useB() { return b; }
    protected void useC() { c++; }
    private int hidden() { return c; }
    public int viaHidden() { return hidden(); }
    public void nothing() { System.out.println(); }
    public void empty() { }
    @Override public String toString() { return "" + a + b + c; }
}
