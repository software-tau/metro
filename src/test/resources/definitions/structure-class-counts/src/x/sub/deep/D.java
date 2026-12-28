package x.sub.deep;

public abstract class D extends x.A {
    protected D() { }
    abstract int depth();
    public record Pair(int a, int b) { public Pair { } }
}

interface Deep { enum Level { LOW, HIGH } }
