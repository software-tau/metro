package w;

public sealed interface JS permits JS.P, JS.Q {
    record P(int x) implements JS { }
    final class Q implements JS { }
    static JS get() { return new P(1); }
    static int sw(JS j) { return switch (j) { case P p -> 1; case Q q -> 2; }; }
}
