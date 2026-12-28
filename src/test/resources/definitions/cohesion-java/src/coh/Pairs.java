package coh;

import java.util.function.IntSupplier;

record Pair(int a, int b) {
    int ra() { return a; }
    int rb() { return b; }
    static int sum(Object o) { return o instanceof Pair(int p, int q) ? p + q : 0; }
    static int left(Object o) { return o instanceof Pair(int p, _) ? p : 0; }
    static int typed(Object o) { return o instanceof Pair i ? i.a() : 0; }
}

class Refs {
    int a;
    int b;
    int ga() { return a; }
    int byRef() { IntSupplier s = this::ga; return s.getAsInt(); }
    int rb() { return b; }
}
