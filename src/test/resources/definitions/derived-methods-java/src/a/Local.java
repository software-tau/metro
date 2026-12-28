package a;

class Local {
    int outer(int n) {
        class In {
            In() { if (n > 0) return; }
            int m(int k) { return k == 1 ? 2 : 3; }
        }
        record Lr(int a) { Lr { if (a > 0) throw new IllegalStateException(); } }
        enum Le { P, Q; int z() { return this == P ? 1 : 0; } }
        interface Li { default int i() { return 1; } }
        return new In().m(new Lr(n).a());
    }

    void plain() {}

    int rec(int n) { return n < 2 ? n : rec(n - 1) + rec(n - 2); }

    int many(int a, boolean b, boolean c, boolean d) {
        if (a == 1) a++; else if (a == 2) a--; else a = 0;
        if (b && c && d) a++;
        if (b || c) a++;
        while (b && c) { a += 2; }
        return a;
    }
}
