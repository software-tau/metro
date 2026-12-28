package j;

enum H6 {
    P(1) { @Override int op(int x) { return x > 0 ? x : -x; } },
    Q(2);

    private final int n;

    H6(int n) { this.n = n; }

    int op(int x) { return x + n; }
}
