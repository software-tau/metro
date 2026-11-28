package stau.metro.testutil;

/**
 * A Java source with records, enum constants with bodies, anonymous classes in field initializers, arrow and
 * expression switches, {@code yield}, and statements without braces. Shared by the value tests of method and class
 * metrics.
 */
public final class ModernFixture {

    public static final String SOURCE = """
            public class Modern {
                record Point(int x, int y) { int sum() { return x + y; } }
                enum Op {
                    PLUS { int apply(int a, int b) { return a + b; } },
                    TIMES { int apply(int a, int b) { if (a == 0) return 0; return a * b; } };
                    abstract int apply(int a, int b);
                }
                private final Runnable task = new Runnable() {
                    public void run() { if (ready()) for (int i = 0; i < 3; i++) step(); }
                };
                boolean ready() { return true; }
                void step() {}
                int arrow(int k) {
                    switch (k) {
                        case 1 -> { if (ready()) { step(); } }
                        default -> step();
                    }
                    return 0;
                }
                int expression(int k) {
                    return switch (k) {
                        case 1 -> 10;
                        case 2 -> { step(); yield 20; }
                        default -> 0;
                    };
                }
                void unbraced(boolean p, boolean q) { if (p) for (;;) while (q) step(); }
                Object create(boolean b) { if (b && ready()) { return new StringBuilder(); } return null; }
            }
            """;

    private ModernFixture() {
    }
}
