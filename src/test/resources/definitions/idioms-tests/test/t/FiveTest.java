package t;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;

class FiveTest {
    final Runnable field = () -> assertTrue(true);

    @BeforeEach void setUp() { assertTrue(true); }
    @Test void a() { assertEquals(1, 1); assertTrue(true); assert 1 == 1; }
    @ParameterizedTest void b(int x) { assertAll(() -> assertEquals(1, x), () -> assertTrue(x > 0)); }
    @RepeatedTest(3) void c() { helper(); Assertions.fail("x"); }
    @Disabled @Test void d() { }
    @TestFactory List<DynamicTest> f1() {
        return List.of(dynamicTest("a", () -> assertTrue(true)),
            DynamicTest.dynamicTest("b", () -> { assertTrue(true); }));
    }
    @TestFactory List<DynamicTest> f2() { return f1(); }
    @Test void inClasses() {
        new Object() { void q() { assertTrue(true); } }.q();
        class L { void r() { assertTrue(true); } }
        new L().r();
    }
    public void testWithoutAnnotation() { assertTrue(true); }
    void testNotPublic() { assertTrue(true); }
    public int testWithResult() { assertTrue(true); return 1; }
    void helper() { assertTrue(true); }

    @Nested class In {
        @Test void n1() { assertTrue(true); }
        @Nested class Deep { @Test void n2() { assertTrue(true); } public void testDeep() { assertTrue(true); } }
    }
    static class Holder { int x; }
    static class StaticTest { @Test void s() { assertTrue(true); } }
}
