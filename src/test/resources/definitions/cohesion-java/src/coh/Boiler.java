package coh;

public class Boiler implements Cloneable {
    private int a, b;

    Boiler(int a) { this.a = a; init(); readA(); }
    public void init() { b = 1; }
    public String text() { return toString(); }
    public int readA() { return a; }
    public Boiler twin() { return new Boiler(3); }
    @Override public String toString() { return "x" + a; }
    @Override public boolean equals(Object o) { return o instanceof Boiler x && x.a == a && x.b == b; }
    @Override public int hashCode() { return a + b; }
    @Override protected Boiler clone() { return new Boiler(a + b); }
}
