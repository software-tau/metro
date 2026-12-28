package q;

/// The documentation of the class: see [#plain(int, long)].
public class Doc {
    static final int MAX = 10;

    /**
     * See {@link String#charAt(int)}, {@link Doc#MAX} and {@link #plain(int, long)}.
     *
     * @see String#substring(int, int)
     */
    int documented(int a) { return a; }

    int plain(int a, long b) { return a; }

    String fold(String x) { return "a" + "b" + x; }

    long millis(long m) { return 60 * 1000 * m; }

    long start(long m) { return (60) * -MAX * /* two */ (int) 2L * m * 60 * 1000; }

    String nul(String x) { return x + (String) null + null; }

    void wide(int a, int b, int c, int d, int e, int f, int g, int h) { }

    void wide(int a, int b, int c, int d, int e, int f, int g, String h) { }

    void both() {
        wide(1, 1, 1, 1, 1, 1, 1, 1);
        wide(1, 1, 1, 1, 1, 1, 1, "1");
    }

    int same() { return hashCode() + this.hashCode() + super.hashCode(); }
}
