package p;

abstract class Plain {
    static int count;

    static { if (count > 0) count = 1; }

    Plain() { if (count > 1) count--; }

    abstract int none(boolean a, boolean b);

    native int outside(int a);

    int both(boolean a, boolean b) { return a && b ? 1 : 0; }

    int anonymous(int x) {
        return new Object() {
            int inside(int y) { while (y > x) { if (y > 9) return 1; y--; } return y; }
        }.inside(x);
    }

    class Inner { void nothing() { } }
}
