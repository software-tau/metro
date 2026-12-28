package lom;

import lombok.Data;
import lombok.experimental.Delegate;

public class Del {
    static class Impl {
        private int n;
        public int size() { return n; }
        public void put(int i) { n = i; }
    }

    @Delegate private final Impl impl = new Impl();
    private int n;
    public int total() { return size(); }
    public void fill() { put(n); }
    public int cnt() { return n; }
    public Impl raw() { return impl; }
}

@Data
class All {
    private int a;
    private String b;
    public String all() { return toString(); }
    public int justA() { return a; }
    public String viaGetter() { return getB(); }
    public String justB() { return b; }
}
