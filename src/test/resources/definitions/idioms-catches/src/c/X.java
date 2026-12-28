package c;

public class X extends RuntimeException {
    public X(String m) { super(m); }
    public X(String m, Throwable t) { super(m, t); }
    public X(Throwable t) { super(t); }
}
