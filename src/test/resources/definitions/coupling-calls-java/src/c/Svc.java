package c;

class Svc {
    private int count;

    Svc() {
    }

    Svc(int count) {
        this();
    }

    void a() {
    }

    void a(int x) {
        a();
    }

    int getCount() {
        return count;
    }

    static Svc of() {
        return new Svc(3);
    }

    static void sm() {
    }

    void rec(int n) {
        if (n > 0) {
            rec(n - 1);
        }
    }

    private void priv() {
    }

    /** {@link #priv()} */
    void callPriv() {
        priv();
        priv();
        Runnable r = this::priv;
    }
}

class SvcSub extends Svc {
    SvcSub() {
        super(9);
    }

    void n() {
        a();
        new SvcSub().a();
    }
}
