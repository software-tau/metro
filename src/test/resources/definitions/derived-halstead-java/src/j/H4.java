package j;

class H4 {
    int a;

    H4() { this(1); }

    H4(int a) { this.a = a; }

    int f(int x) { return x; }

    int f(long x) { return (int) x; }

    int calls() {
        return f(1) + f(2L) + this.f(3) + new H4(a).a + new H4().f(Math.abs(a));
    }

    int arrays(int[] q) {
        int[] z = {1, q[0]};
        int[][] w = new int[2][q.length];
        return z[w[0].length];
    }

    void each(java.util.List<String> xs) {
        for (final String x : xs) { assert x != null : x; }
        while (a-- > 0) ;
    }
}
