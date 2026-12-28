package coh;

import java.util.function.ToIntFunction;

public record Rec(int x, int y, String z) {
    static int made;

    public Rec { made++; }
    public int y() { return y; }
    int sum() { return x() + y(); }
    int px() { return x; }
    int diff(Rec o) { return o.x() - o.y; }
    int viaRef() { ToIntFunction<Rec> f = Rec::x; return f.applyAsInt(this); }
    String name() { return z(); }
    static int m() { return made; }
}
