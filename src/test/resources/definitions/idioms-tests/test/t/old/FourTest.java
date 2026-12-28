package t.old;

import static org.junit.Assert.*;

import org.junit.Before;
import org.junit.Test;

public class FourTest {
    @Before public void setUp() { assertTrue(true); }
    @Test public void a() { assertEquals(1, 1); org.junit.Assert.assertTrue(true); }
    @Test(expected = Exception.class) public void b() { fail(); }
    public void testPublic() { fail("x"); }
}
class ThreeTest extends junit.framework.TestCase {
    public void testOne() { assertEquals(1, 1); assertTrue(true); }
    public void testTwo() { helper(); }
    public void helper() { assertTrue(true); }
    void testHidden() { fail(); }
    public boolean testWithResult() { return true; }
}
abstract class NoTestsYet extends junit.framework.TestCase { }
