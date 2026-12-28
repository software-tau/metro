package x;

public class A {
    static class Nested extends A { }
    enum Kind { ONE, TWO { } }
    @interface Mark { }
    interface Act { void run(); }
    Act act = () -> { };
    Object body = new Object() { int size() { return 1; } };
    public A() { }
    void go() {
        record Local(int n) { int twice() { return n * 2; } }
        new A() { void more() { new Object() { }; } };
        act = () -> go();
    }
}
