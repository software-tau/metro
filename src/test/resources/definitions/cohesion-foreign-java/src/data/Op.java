package data;

public enum Op {
    PLUS { @Override public int apply(int i) { return i + 1; } },
    MINUS { @Override public int apply(int i) { return i - 1; } };
    public abstract int apply(int i);
    public int twice(int i) { return apply(apply(i)); }
}
