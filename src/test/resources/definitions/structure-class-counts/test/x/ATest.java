package x;

import org.junit.Test;

public class ATest extends A {
    abstract static class Fake { }
    @Test public void starts() { Runnable r = () -> { }; r.run(); }
}
