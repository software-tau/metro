package j;

public class H1 {
    static final int MAX = 10;
    private int item = 3;
    int[] data;
    H1 next;

    public H1(int item) {
        super();
        this.item = item;
    }

    int consts() {
        int x = MAX + 1;
        int y = MAX+1;
        return x * y - -1;
    }

    int names(H1 o) {
        o.next.item = item;
        this.item += o.next.item;
        o.next().item++;
        return this.next.data.length;
    }

    H1 next() {
        return this;
    }

    boolean logic(boolean a, boolean b) {
        return !a && b || a == b && (a ? b : null != next);
    }

    @SuppressWarnings({"a", "b"})
    synchronized final <T extends Number> long gen(final T t, int... r) throws IllegalStateException, RuntimeException {
        /* a comment */
        if (t instanceof Integer i && i > 0) return (long) i;
        else throw new IllegalStateException("x" + 1);
    }

    static native int nat(long z);
}
