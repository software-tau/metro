package a;

public abstract class Base {
    int f = cond() ? 1 : 2;
    static { for (int i = 0; i < 3; i++) if (i > 1 && i < 5) System.out.println(i); }
    { if (f > 0 || f < -3) f = 0; }
    java.util.function.IntUnaryOperator lam = q -> q > 0 ? q : q < -5 ? 1 : 2;
    Runnable anon = new Runnable() { public void run() { if (f > 0) f = 1; else f = 2; } };

    static boolean cond() { return true; }

    protected Base() { try { f = 2; } catch (RuntimeException e) { f = 3; } }

    abstract int abs(int a, int b, int c, int d);

    native int nat(int a);

    int work(int x) {
        return new Object() {
            int deep(int y) { return y > 0 && y < 9 ? y : 0; }
        }.deep(x);
    }

    static class Nested {
        int n(boolean b) { while (b) { b = !b; } return 1; }

        static class Deeper { Deeper(int... v) { if (v.length > 1) return; } }
    }

    class Empty {}

    @interface Ann { int value() default 3; }
}
