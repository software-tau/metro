package c;

/// Markdown.
public class Cov {
    /** Both. */
    private int a, b;
    int c; /** Of d. */ int d;

    /** Doc. */
    Cov() { }

    /** Doc.
     */
    // a comment between
    void one() { }

    /* no Javadoc */
    void two() { }

    record Rec(/** no field */ int x) {
        /** All of them. */
        static final int K = 1, L = 2, M = 3;

        int y() { return x; }
    }

    /** Doc. */
    enum Color { /** Red. */ RED, GREEN { void inBody() { } } }

    Object anon() {
        return new Object() { /** not counted */ int z; };
    }
}
