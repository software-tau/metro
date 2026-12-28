package j;

import java.util.function.*;

abstract class H3<K, V extends Comparable<V>> {
    final IntUnaryOperator twice = q -> q * 2;
    static int count;
    static { count = 7; }
    { count++; }

    abstract int none(int a);

    Runnable anon(int p) {
        return new Runnable() {
            int hits = p;
            @Override public void run() {
                if (hits > 0) for (;;) hits--;
            }
        };
    }

    <A, B> int local(int p) {
        class L { int g(int z) { return z > p ? z : p; } }
        IntUnaryOperator f = z -> { if (z > 1) { return z; } return -z; };
        Supplier<L> s = L::new;
        return f.applyAsInt(s.get().g(p));
    }
}
