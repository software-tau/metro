package stau.metro.metrics.classes;

import com.intellij.psi.PsiFile;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The test metrics of modern suites: the `@Nested` classes and the dynamic tests of JUnit 5, and the assertions that do
/// not start with `assert` (Mockito's `verify`) or that come in chains (`assertThat`).
public class ModernTestMetricsTest extends MetricTestCase {

    private static final String[] STUBS = {
            "package org.junit.jupiter.api; public @interface Test {}",
            "package org.junit.jupiter.api; public @interface Nested {}",
            "package org.junit.jupiter.api; public @interface TestFactory {}",
            """
            package org.junit.jupiter.api;
            public class DynamicTest {
                public static DynamicTest dynamicTest(String name, Runnable body) { return null; }
            }
            """,
            """
            package org.junit.jupiter.api;
            public class Assertions {
                public static void assertThrows(Class<?> type, Runnable body) {}
                public static void assertAll(Runnable... bodies) {}
            }
            """,
            """
            package org.assertj.core.api;
            public class Assertions {
                public static Chain assertThat(Object actual) { return null; }
                public static Chain then(Object actual) { return null; }
                public static class Chain {
                    public Chain isNotNull() { return this; }
                    public Chain hasSize(int size) { return this; }
                }
            }
            """,
            "package org.assertj.core.api; public class BDDAssertions { public static Assertions.Chain then(Object o) { return null; } }",
            """
            package com.google.common.truth;
            public class Truth {
                public static Subject assertThat(Object actual) { return null; }
                public static class Subject { public void isNotNull() {} }
            }
            """,
            "package org.hamcrest; public class MatcherAssert { public static void assertThat(Object actual, Object matcher) {} }",
            """
            package org.mockito;
            public class Mockito {
                public static <T> T verify(T mock) { return mock; }
                public static <T> T verify(T mock, Object mode) { return mock; }
                public static void verifyNoMoreInteractions(Object... mocks) {}
                public static void verifyNoInteractions(Object... mocks) {}
                public static InOrder inOrder(Object... mocks) { return null; }
                public static Object times(int n) { return null; }
            }
            """,
            "package org.mockito; public interface InOrder { <T> T verify(T mock); void verifyNoMoreInteractions(); }",
            "package org.mockito; public class BDDMockito extends Mockito { public static <T> T then(T mock) { return mock; } }",
            "package my; public class Own { public static void verify(Object o) {} public static Object then(Object o) { return o; } public static void verifyNoMoreInteractions() {} public static Object dynamicTest(String n, Runnable r) { return null; } }",
            "package my; public class Service { public void run() {} }",
    };

    private List<PsiFile> addSources(String... sources) {
        final List<PsiFile> files = new ArrayList<>(addClasses(STUBS));
        files.addAll(addClasses(sources));
        return files;
    }

    private Map<String, Double> measure(stau.metro.core.Metric metric, String... sources) {
        final List<PsiFile> files = addSources(sources);
        final Map<String, Double> values = calculate(metric, files.subList(STUBS.length, files.size()));
        return values;
    }

    // --- assertions that do not start with assert ---

    public void testAChainOfAssertThatAndAVerifyAreTwoAssertions() {
        final Map<String, Double> values = measure(ClassMetrics.NUM_TEST_ASSERTS,
                """
                package t;
                import static org.assertj.core.api.Assertions.assertThat;
                import static org.mockito.Mockito.verify;
                class MyTest {
                    @org.junit.jupiter.api.Test
                    void works(Object x, my.Service mock) {
                        assertThat(x).isNotNull().hasSize(2);
                        verify(mock).run();
                    }
                }
                """);
        assertEquals(2.0, values.get("t.MyTest"));
    }

    public void testEachChainCountsOnceWhateverItsLength() {
        final Map<String, Double> values = measure(ClassMetrics.NUM_TEST_ASSERTS,
                """
                package t;
                import static org.assertj.core.api.Assertions.assertThat;
                class MyTest {
                    @org.junit.jupiter.api.Test
                    void works(Object x) {
                        assertThat(x).isNotNull().hasSize(2).isNotNull().hasSize(3);
                        assertThat(x).isNotNull();
                        assertThat(x);
                    }
                }
                """);
        assertEquals(3.0, values.get("t.MyTest"));
    }

    public void testTruthAndHamcrestAssertThatCount() {
        final Map<String, Double> values = measure(ClassMetrics.NUM_TEST_ASSERTS,
                """
                package t;
                import static com.google.common.truth.Truth.assertThat;
                class TruthTest {
                    @org.junit.jupiter.api.Test
                    void works(Object x) { assertThat(x).isNotNull(); }
                }
                """,
                """
                package t;
                import static org.hamcrest.MatcherAssert.assertThat;
                class HamcrestTest {
                    @org.junit.jupiter.api.Test
                    void works(Object x) { assertThat(x, x); }
                }
                """);
        assertEquals(1.0, values.get("t.TruthTest"));
        assertEquals(1.0, values.get("t.HamcrestTest"));
    }

    public void testTheVariantsOfMockitoVerifyCount() {
        final Map<String, Double> values = measure(ClassMetrics.NUM_TEST_ASSERTS,
                """
                package t;
                import org.mockito.InOrder;
                import org.mockito.BDDMockito;
                import org.mockito.Mockito;
                class MockTest {
                    @org.junit.jupiter.api.Test
                    void works(my.Service mock, InOrder order) {
                        Mockito.verify(mock).run();
                        Mockito.verify(mock, Mockito.times(2)).run();
                        Mockito.verifyNoMoreInteractions(mock);
                        Mockito.verifyNoInteractions(mock);
                        order.verify(mock).run();
                        order.verifyNoMoreInteractions();
                        BDDMockito.then(mock).run();
                        BDDMockito.verify(mock).run();
                    }
                }
                """);
        assertEquals(8.0, values.get("t.MockTest"));
    }

    public void testAssertionsByQualifiedNameAreCountedOnlyInsideTestMethods() {
        final Map<String, Double> values = measure(ClassMetrics.NUM_TEST_ASSERTS,
                """
                package t;
                import static org.mockito.Mockito.verify;
                class MockTest {
                    void helper(my.Service mock) { verify(mock).run(); }
                    @org.junit.jupiter.api.Test
                    void works(my.Service mock) { helper(mock); }
                }
                """);
        assertEquals(0.0, values.get("t.MockTest"));
    }

    public void testAVerifyOrThenThatIsNotOneOfTheRecognisedMethodsDoesNotCount() {
        final Map<String, Double> values = measure(ClassMetrics.NUM_TEST_ASSERTS,
                """
                package t;
                import static my.Own.verify;
                import static my.Own.verifyNoMoreInteractions;
                import static my.Own.then;
                class OwnTest {
                    @org.junit.jupiter.api.Test
                    void works(Object x) {
                        verify(x);
                        verifyNoMoreInteractions();
                        then(x);
                        undefined(x);
                        verify(x, 1, 2);
                    }
                    void undefined(Object x) {}
                }
                """);
        assertEquals(0.0, values.get("t.OwnTest"));
    }

    public void testAssertThrowsAndAssertAllCount() {
        final Map<String, Double> values = measure(ClassMetrics.NUM_TEST_ASSERTS,
                """
                package t;
                import static org.junit.jupiter.api.Assertions.*;
                class MyTest {
                    @org.junit.jupiter.api.Test
                    void works() {
                        assertThrows(IllegalStateException.class, () -> {});
                        assertAll(() -> {}, () -> {});
                    }
                }
                """);
        assertEquals(2.0, values.get("t.MyTest"));
    }

    public void testAssertionsByQualifiedNameAddUpAtEveryLevel() {
        final List<PsiFile> files = addSources(
                """
                package t;
                import static org.assertj.core.api.Assertions.assertThat;
                import static org.mockito.Mockito.verify;
                class MyTest {
                    @org.junit.jupiter.api.Test
                    void works(Object x, my.Service mock) {
                        assertThat(x).isNotNull().hasSize(2);
                        verify(mock).run();
                    }
                }
                """);
        final List<PsiFile> own = files.subList(STUBS.length, files.size());
        assertEquals(2.0, calculate(PackageMetrics.NUM_TEST_ASSERTS, own).get("t"));
        assertEquals(2.0, calculate(PackageMetrics.NUM_TEST_ASSERTS_RECURSIVE, own).get("t"));
        assertEquals(2.0, calculate(ModuleMetrics.NUM_TEST_ASSERTS, own).get(getModule().getName()));
        assertEquals(2.0, calculate(ProjectMetrics.NUM_TEST_ASSERTS, own).get("project"));
    }

    // --- @Nested classes ---

    private static final String NESTED = """
            package t;
            import static org.assertj.core.api.Assertions.assertThat;
            import org.junit.jupiter.api.Nested;
            import org.junit.jupiter.api.Test;
            class OuterTest {
                @Test void a() { assertThat(1).isNotNull(); }
                @Nested class Inner {
                    @Test void b() { assertThat(2).isNotNull(); assertThat(3).isNotNull(); }
                    @Test void c() {}
                    @Nested class Deeper {
                        @Test void d() { assertThat(4).isNotNull(); }
                    }
                }
                class NotNested {
                    void helper() {}
                }
            }
            """;

    public void testTheMethodsOfNestedClassesCountForTheOuterClass() {
        final Map<String, Double> values = measure(ClassMetrics.NUM_TEST_METHODS, NESTED);
        assertEquals(4.0, values.get("t.OuterTest"));
        assertEquals(3.0, values.get("t.OuterTest.Inner"));
        assertEquals(1.0, values.get("t.OuterTest.Inner.Deeper"));
        assertEquals(0.0, values.get("t.OuterTest.NotNested"));
    }

    public void testTheAssertionsOfNestedClassesCountForTheOuterClass() {
        final Map<String, Double> values = measure(ClassMetrics.NUM_TEST_ASSERTS, NESTED);
        assertEquals(4.0, values.get("t.OuterTest"));
        assertEquals(3.0, values.get("t.OuterTest.Inner"));
        assertEquals(1.0, values.get("t.OuterTest.Inner.Deeper"));
    }

    public void testNestedClassesAreCountedOnceAtPackageModuleAndProjectLevel() {
        final List<PsiFile> own = addSources(NESTED).subList(STUBS.length, STUBS.length + 1);
        assertEquals(4.0, calculate(PackageMetrics.NUM_TEST_METHODS, own).get("t"));
        assertEquals(4.0, calculate(PackageMetrics.NUM_TEST_METHODS_RECURSIVE, own).get("t"));
        assertEquals(4.0, calculate(ModuleMetrics.NUM_TEST_METHODS, own).get(getModule().getName()));
        assertEquals(4.0, calculate(ProjectMetrics.NUM_TEST_METHODS, own).get("project"));
        assertEquals(4.0, calculate(PackageMetrics.NUM_TEST_ASSERTS, own).get("t"));
        assertEquals(4.0, calculate(ProjectMetrics.NUM_TEST_ASSERTS, own).get("project"));
    }

    public void testANestedClassIsPartOfItsOuterTestCaseAndNotOneOfItsOwn() {
        final List<PsiFile> own = addSources(NESTED).subList(STUBS.length, STUBS.length + 1);
        assertEquals(1.0, calculate(PackageMetrics.NUM_TEST_CASES, own).get("t"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_TEST_CASES_RECURSIVE, own).get("t"));
        assertEquals(1.0, calculate(ModuleMetrics.NUM_TEST_CASES, own).get(getModule().getName()));
        assertEquals(1.0, calculate(ProjectMetrics.NUM_TEST_CASES, own).get("project"));
    }

    public void testAnOuterClassWithOnlyNestedTestsIsATestCase() {
        final List<PsiFile> own = addSources(
                """
                package t;
                class OnlyNestedTest {
                    @org.junit.jupiter.api.Nested class Group {
                        @org.junit.jupiter.api.Test void a() {}
                    }
                }
                """,
                """
                package t;
                class NoTests {
                    @org.junit.jupiter.api.Nested class Group {
                        void helper() {}
                    }
                }
                """).subList(STUBS.length, STUBS.length + 2);
        assertEquals(1.0, calculate(PackageMetrics.NUM_TEST_CASES, own).get("t"));
        assertEquals(1.0, calculate(ClassMetrics.NUM_TEST_METHODS, own).get("t.OnlyNestedTest"));
    }

    public void testANestedTestClassWithoutTheAnnotationIsStillATestCase() {
        final List<PsiFile> own = addSources(
                """
                package t;
                class OuterTest {
                    @org.junit.jupiter.api.Test void a() {}
                    static class Plain {
                        @org.junit.jupiter.api.Test void b() {}
                    }
                }
                """).subList(STUBS.length, STUBS.length + 1);
        assertEquals(2.0, calculate(PackageMetrics.NUM_TEST_CASES, own).get("t"));
        assertEquals(1.0, calculate(ClassMetrics.NUM_TEST_METHODS, own).get("t.OuterTest"));
    }

    // --- dynamic tests ---

    private static final String FACTORIES = """
            package t;
            import static org.junit.jupiter.api.DynamicTest.dynamicTest;
            import org.junit.jupiter.api.DynamicTest;
            import org.junit.jupiter.api.TestFactory;
            import java.util.List;
            import java.util.stream.Stream;
            class DynTest {
                @TestFactory
                List<DynamicTest> three() {
                    return List.of(
                            dynamicTest("one", () -> {}),
                            DynamicTest.dynamicTest("two", () -> {}),
                            dynamicTest("three", () -> {}));
                }
                @TestFactory
                Stream<DynamicTest> fromAStream() {
                    return Stream.of("a", "b").map(s -> dynamicTest(s, () -> {}));
                }
                @TestFactory
                List<DynamicTest> delegated() { return three(); }
                @TestFactory
                List<DynamicTest> others() { return List.of(my.Own.dynamicTest("x", () -> {})); }
                @org.junit.jupiter.api.Test
                void plain() { dynamicTest("not a factory", () -> {}); }
            }
            """;

    public void testEveryDynamicTestWrittenInAFactoryIsATestCase() {
        final Map<String, Double> values = measure(ClassMetrics.NUM_TEST_METHODS, FACTORIES);
        // three: 3; fromAStream: 1 (the call is written once); delegated: 1; others: 1; plain: 1
        assertEquals(7.0, values.get("t.DynTest"));
    }

    public void testDynamicTestsAddUpAtEveryLevel() {
        final List<PsiFile> own = addSources(FACTORIES).subList(STUBS.length, STUBS.length + 1);
        assertEquals(7.0, calculate(PackageMetrics.NUM_TEST_METHODS, own).get("t"));
        assertEquals(7.0, calculate(PackageMetrics.NUM_TEST_METHODS_RECURSIVE, own).get("t"));
        assertEquals(7.0, calculate(ModuleMetrics.NUM_TEST_METHODS, own).get(getModule().getName()));
        assertEquals(7.0, calculate(ProjectMetrics.NUM_TEST_METHODS, own).get("project"));
    }

    public void testAFactoryIsStillATestCase() {
        final List<PsiFile> own = addSources(
                """
                package t;
                class OnlyFactory {
                    @org.junit.jupiter.api.TestFactory Object f() { return null; }
                }
                """).subList(STUBS.length, STUBS.length + 1);
        assertEquals(1.0, calculate(PackageMetrics.NUM_TEST_CASES, own).get("t"));
        assertEquals(1.0, calculate(ClassMetrics.NUM_TEST_METHODS, own).get("t.OnlyFactory"));
    }

    public void testATestMethodDeclaredInsideAnotherMethodIsPartOfItAtEveryLevel() {
        final List<PsiFile> own = addSources(
                """
                package t;
                import org.junit.jupiter.api.Test;
                class LocalTest {
                    @Test void a() { class Local { @Test void x() {} } }
                }
                """).subList(STUBS.length, STUBS.length + 1);
        assertEquals(1.0, calculate(ClassMetrics.NUM_TEST_METHODS, own).get("t.LocalTest"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_TEST_METHODS, own).get("t"));
        assertEquals(1.0, calculate(ModuleMetrics.NUM_TEST_METHODS, own).get(getModule().getName()));
        assertEquals(1.0, calculate(ProjectMetrics.NUM_TEST_METHODS, own).get("project"));
    }
}
