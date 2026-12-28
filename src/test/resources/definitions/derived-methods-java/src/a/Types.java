package a;

interface Face<A, B extends A> {
    void plain();
    default int d(int x) { if (x > 0) { for (;;) x++; } return x; }
    static <T> T s(T t) { return t; }
    private boolean p(boolean q) { return q && plainer() || q; }
    private boolean plainer() { return false; }
    class InFace { void w() { do {} while (hashCode() > 1); } }
}

enum En {
    ONE { int op(int x) { return x > 0 ? 1 : x < -9 ? 2 : 3; } },
    TWO;
    En() {}
    int op(int x) { switch (x) { case 1: return 1; case 2: return 2; } return x; }
}

record Rec(int x, String y) {
    Rec { if (x < 0 || y == null) throw new IllegalArgumentException(); }
    Rec(int x) { this(x, ""); }
    public String y() { return y; }
    record Bare(int z) {}
}

final class NoMethods { int q; static final Runnable R = () -> { if (NoMethods.class != null) return; }; }

abstract class OnlyAbstract { abstract void one(int a); protected abstract int two(); }

class OnlyNative { native void go(int a, int b); static native void gone(); }
