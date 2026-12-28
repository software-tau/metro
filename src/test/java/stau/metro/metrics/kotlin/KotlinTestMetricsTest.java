package stau.metro.metrics.kotlin;

import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PsiTestUtil;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.KotlinPlatforms;
import stau.metro.testutil.MetricTestCase;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The test classes, cases, methods and assertions of the Kotlin rows, twins of the Java ones: the definition is that
/// of `JUnitElements`, applied to what Java sees of the Kotlin code.
public class KotlinTestMetricsTest extends MetricTestCase {

    private static final String MODULE = "light_idea_test_case";

    static final String KOTLIN = """
            package t
            import org.junit.Test
            fun assertEquals(a: Int, b: Int) {}
            fun assertTrue(a: Boolean) {}
            fun fail() {}
            open class K1 {
                @Test fun a() { assertEquals(1, 1); fail(); listOf(1).forEach { assertTrue(true) } }
                fun helper() { assertTrue(true) }
            }
            class K2 : K1()
            class K3 : junit.framework.TestCase() {
                fun testX() { assertTrue(true) }
                fun helper() {}
                private fun testPriv() {}
                fun testVal(): Int = 1
            }
            class K7 : JBase()
            class K8 { @Test fun viaObject() { val o = object : Runnable { override fun run() { fail() } } } }
            object O { @Test fun o() {} }
            @Test fun topLevel() { fail() }
            """;

    static final String JAVA_BASE = """
            package t;
            public class JBase { @org.junit.Test public void jb() {} }
            """;

    /// Adds the JUnit sources of the project (under the test root) and the files of the fixture, in the same order:
    /// `t/K.kt` and `t/JBase.java`.
    private List<PsiFile> fixture() {
        return fixture(KOTLIN);
    }

    private List<PsiFile> fixture(String kotlin) {
        myFixture.addFileToProject("tests/org/junit/Test.java", "package org.junit;\npublic @interface Test { }\n");
        myFixture.addFileToProject("tests/junit/framework/TestCase.java",
                "package junit.framework;\npublic class TestCase { }\n");
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("tests/t/K.kt", kotlin));
        files.add(myFixture.addFileToProject("tests/t/JBase.java", JAVA_BASE));
        return files;
    }

    private void assertFixtureValues(List<PsiFile> files) {
        assertEquals(Map.of("t.K1", 1.0, "t.K2", 0.0, "t.K3", 1.0, "t.K7", 0.0, "t.K8", 1.0, "t.O", 1.0,
                "t.JBase", 1.0), calculate(ClassMetrics.NUM_TEST_METHODS, files));
        assertEquals(Map.of("t.K1", 3.0, "t.K2", 0.0, "t.K3", 1.0, "t.K7", 0.0, "t.K8", 1.0, "t.O", 0.0,
                "t.JBase", 0.0), calculate(ClassMetrics.NUM_TEST_ASSERTS, files));
        assertAllLevels(6.0, files, PackageMetrics.NUM_TEST_METHODS, PackageMetrics.NUM_TEST_METHODS_RECURSIVE,
                ModuleMetrics.NUM_TEST_METHODS, ProjectMetrics.NUM_TEST_METHODS);
        assertAllLevels(6.0, files, PackageMetrics.NUM_TEST_ASSERTS, PackageMetrics.NUM_TEST_ASSERTS_RECURSIVE,
                ModuleMetrics.NUM_TEST_ASSERTS, ProjectMetrics.NUM_TEST_ASSERTS);
        // K1, K2, K3, K7, K8, O and JBase
        assertAllLevels(7.0, files, PackageMetrics.NUM_TEST_CASES, PackageMetrics.NUM_TEST_CASES_RECURSIVE,
                ModuleMetrics.NUM_TEST_CASES, ProjectMetrics.NUM_TEST_CASES);
        // the five K, O, the object expression and JBase
        assertAllLevels(8.0, files, PackageMetrics.NUM_TEST_CLASSES, PackageMetrics.NUM_TEST_CLASSES_RECURSIVE,
                ModuleMetrics.NUM_TEST_CLASSES, ProjectMetrics.NUM_TEST_CLASSES);
    }

    private void assertAllLevels(double expected, List<PsiFile> files, Metric pkg, Metric recursive, Metric module,
                                 Metric project) {
        assertEquals(Map.of("t", expected), calculate(pkg, files));
        assertEquals(Map.of("t", expected), calculate(recursive, files));
        assertEquals(Map.of(MODULE, expected), calculate(module, files));
        assertEquals(Map.of("project", expected), calculate(project, files));
    }

    public void testTheTestMetricsOfClassesAndOfEveryLevel() {
        underTestRoot(() -> assertFixtureValues(fixture()));
    }

    public void testTheSameValuesWithTheStandardLibrary() {
        underTestRoot(() -> {
            KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
            assertFixtureValues(fixture());
        });
    }

    public void testTheRealKotlinTestAnnotation() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final File lib = new File(PathManager.getHomePath(), "plugins/Kotlin/kotlinc/lib");
        final File copies = new File(FileUtil.getTempDirectory(), "kotlin-test-jars");
        assertTrue(copies.isDirectory() || copies.mkdirs());
        // the tests may not read the jars of the platform: they are copied to the temporary directory
        for (final String jar : List.of("kotlin-test.jar", "kotlin-test-junit.jar")) {
            assertTrue(jar + " is not in " + lib, new File(lib, jar).isFile());
            copy(new File(lib, jar), new File(copies, jar));
        }
        copy(new File(PathManager.getJarPathForClass(org.junit.Test.class)), new File(copies, "junit4.jar"));
        PsiTestUtil.addLibrary(getTestRootDisposable(), getModule(), "kotlin-test", copies.getPath(),
                "kotlin-test.jar", "kotlin-test-junit.jar");
        PsiTestUtil.addLibrary(getTestRootDisposable(), getModule(), "junit4", copies.getPath(), "junit4.jar");
        underTestRoot(() -> {
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/tk/K.kt",
                    "package tk\nimport kotlin.test.Test\nclass K5 { @Test fun c() {} }\n"));
            assertEquals(Map.of("tk.K5", 1.0), calculate(ClassMetrics.NUM_TEST_METHODS, files));
            assertEquals(Map.of("tk", 1.0), calculate(PackageMetrics.NUM_TEST_CASES, files));
        });
    }

    private static void copy(File from, File to) {
        try {
            Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void testAMemberOfAValueClassIsNoTestMethod() {
        underTestRoot(() -> {
            myFixture.addFileToProject("tests/org/junit/Test.java", "package org.junit;\npublic @interface Test { }\n");
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/v/V.kt",
                    "package v\nimport org.junit.Test\nvalue class V(val x: Int) { @Test fun t() {} }\n"));
            assertEquals(Map.of("v.V", 0.0), calculate(ClassMetrics.NUM_TEST_METHODS, files));
        });
    }

    public void testAJUnit5Test() {
        underTestRoot(() -> {
            myFixture.addFileToProject("tests/org/junit/jupiter/api/Test.java",
                    "package org.junit.jupiter.api;\npublic @interface Test { }\n");
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/j5/K.kt",
                    "package j5\nclass K4 { @org.junit.jupiter.api.Test fun b() {} }\n"));
            assertEquals(Map.of("j5.K4", 1.0), calculate(ClassMetrics.NUM_TEST_METHODS, files));
        });
    }

    public void testTheTwinInJavaGivesTheSameAssertions() {
        underTestRoot(() -> {
            myFixture.addFileToProject("tests/org/junit/Test.java", "package org.junit;\npublic @interface Test { }\n");
            final List<PsiFile> files = List.of(
                    myFixture.addFileToProject("tests/g/G.kt", """
                            package g
                            import org.junit.Test
                            fun fail() {}
                            class GK { @Test fun a() { fail(); val o = object : Runnable { override fun run() { fail() } }; listOf(1).forEach { fail() } } }
                            """),
                    myFixture.addFileToProject("tests/g/GJ.java", """
                            package g;
                            class GJ { @org.junit.Test void a() { fail(); Runnable o = new Runnable() { public void run() { fail(); } }; Runnable r = () -> fail(); } static void fail() {} }
                            """));
            // the one of run() is written inside the test too
            assertEquals(Map.of("g.GK", 3.0, "g.GJ", 3.0), calculate(ClassMetrics.NUM_TEST_ASSERTS, files));
            assertEquals(Map.of("g.GK", 1.0, "g.GJ", 1.0), calculate(ClassMetrics.NUM_TEST_METHODS, files));
        });
    }

    public void testWithoutJUnitNothingIsATestAndNothingThrows() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("n/N.kt",
                        "package n\nimport org.junit.Test\nclass NoJUnit { @Test fun a() { fail() } }\n"),
                myFixture.addFileToProject("n/NJ.java",
                        "package n;\nimport org.junit.Test;\nclass NoJUnitJ { @Test void a() { fail(); } static void fail() {} }\n"));
        assertEquals(Map.of("n.NoJUnit", 0.0, "n.NoJUnitJ", 0.0), calculate(ClassMetrics.NUM_TEST_METHODS, files));
        assertEquals(Map.of("n.NoJUnit", 0.0, "n.NoJUnitJ", 0.0), calculate(ClassMetrics.NUM_TEST_ASSERTS, files));
    }

    public void testAHalfWrittenFileDoesNotThrowAndKeepsTheOtherRows() {
        underTestRoot(() -> {
            final List<PsiFile> broken = fixture(KOTLIN + "class Broken { fun m() { missing(; K(\n");
            final Map<String, Double> methods = calculate(ClassMetrics.NUM_TEST_METHODS, broken);
            assertEquals(1.0, methods.get("t.K1"));
            assertEquals(3.0, calculate(ClassMetrics.NUM_TEST_ASSERTS, broken).get("t.K1"));
            for (final Metric metric : List.of(PackageMetrics.NUM_TEST_METHODS, PackageMetrics.NUM_TEST_ASSERTS,
                    PackageMetrics.NUM_TEST_CASES, PackageMetrics.NUM_TEST_CLASSES,
                    PackageMetrics.NUM_TEST_METHODS_RECURSIVE, ModuleMetrics.NUM_TEST_METHODS,
                    ProjectMetrics.NUM_TEST_CLASSES)) {
                calculate(metric, broken);
            }
        });
    }

    public void testKotlinOfAnotherPlatformGivesOnlyWhatJavaHas() {
        underTestRoot(() -> {
            final List<PsiFile> files = fixture();
            final double lines = calculate(PackageMetrics.LINES_OF_TEST_CODE, files).get("t");
            KotlinPlatforms.declareJs(getModule());
            assertEquals(Map.of("t", 1.0), calculate(PackageMetrics.NUM_TEST_METHODS, files));
            assertEquals(Map.of("t", 1.0), calculate(PackageMetrics.NUM_TEST_CASES, files));
            assertEquals(Map.of("t", lines), calculate(PackageMetrics.LINES_OF_TEST_CODE, files));
        });
    }

    private void addModernStubs() {
        myFixture.addFileToProject("tests/org/junit/jupiter/api/Test.java",
                "package org.junit.jupiter.api;\npublic @interface Test { }\n");
        myFixture.addFileToProject("tests/org/junit/jupiter/api/Nested.java",
                "package org.junit.jupiter.api;\npublic @interface Nested { }\n");
        myFixture.addFileToProject("tests/org/junit/jupiter/api/TestFactory.java",
                "package org.junit.jupiter.api;\npublic @interface TestFactory { }\n");
        myFixture.addFileToProject("tests/org/junit/jupiter/api/DynamicTest.java", """
                package org.junit.jupiter.api;
                public class DynamicTest {
                    public static DynamicTest dynamicTest(String name, Runnable body) { return null; }
                }
                """);
        myFixture.addFileToProject("tests/org/assertj/core/api/Assertions.java", """
                package org.assertj.core.api;
                public class Assertions {
                    public static Chain assertThat(Object actual) { return null; }
                    public static class Chain {
                        public Chain isNotNull() { return this; }
                        public Chain hasSize(int size) { return this; }
                    }
                }
                """);
        myFixture.addFileToProject("tests/org/mockito/Mockito.java", """
                package org.mockito;
                public class Mockito { public static <T> T verify(T mock) { return mock; } }
                """);
        myFixture.addFileToProject("tests/org/mockito/kotlin/Verification.kt",
                "package org.mockito.kotlin\nfun <T> verify(mock: T): T = mock\n");
    }

    private static final String MODERN = """
            package kn
            import org.assertj.core.api.Assertions.assertThat
            import org.junit.jupiter.api.DynamicTest
            import org.junit.jupiter.api.DynamicTest.dynamicTest
            import org.junit.jupiter.api.Nested
            import org.junit.jupiter.api.Test
            import org.junit.jupiter.api.TestFactory
            import org.mockito.Mockito
            import org.mockito.kotlin.verify
            class Service { fun run() {} }
            class OuterK {
                @Test fun a() {
                    assertThat(1).isNotNull().hasSize(2)
                    Mockito.verify(Service()).run()
                    verify(Service()).run()
                }
                @Nested inner class Inner {
                    @Test fun b() { assertThat(2).isNotNull() }
                    @Test fun c() {}
                }
                @TestFactory fun dyn(): List<DynamicTest> = listOf(dynamicTest("x") {}, dynamicTest("y") {})
                @TestFactory fun delegated(): List<DynamicTest> = dyn()
            }
            class OnlyNestedK { @Nested inner class G { @Test fun a() {} } }
            """;

    public void testNestedClassesDynamicTestsAndQualifiedAssertionsInKotlin() {
        underTestRoot(() -> {
            KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
            addModernStubs();
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/kn/K.kt", MODERN));
            // a, the two dynamic tests, the one of delegated and b and c of the nested class; the nested class keeps its
            // own two
            assertEquals(Map.of("kn.OuterK", 6.0, "kn.OuterK.Inner", 2.0, "kn.OnlyNestedK", 1.0,
                    "kn.OnlyNestedK.G", 1.0, "kn.Service", 0.0), calculate(ClassMetrics.NUM_TEST_METHODS, files));
            assertEquals(Map.of("kn.OuterK", 4.0, "kn.OuterK.Inner", 1.0, "kn.OnlyNestedK", 0.0,
                    "kn.OnlyNestedK.G", 0.0, "kn.Service", 0.0), calculate(ClassMetrics.NUM_TEST_ASSERTS, files));
            assertAllLevels(7.0, files, PackageMetrics.NUM_TEST_METHODS, PackageMetrics.NUM_TEST_METHODS_RECURSIVE,
                    ModuleMetrics.NUM_TEST_METHODS, ProjectMetrics.NUM_TEST_METHODS, "kn");
            assertAllLevels(4.0, files, PackageMetrics.NUM_TEST_ASSERTS, PackageMetrics.NUM_TEST_ASSERTS_RECURSIVE,
                    ModuleMetrics.NUM_TEST_ASSERTS, ProjectMetrics.NUM_TEST_ASSERTS, "kn");
            // OuterK and OnlyNestedK: a nested class is part of its outer class
            assertAllLevels(2.0, files, PackageMetrics.NUM_TEST_CASES, PackageMetrics.NUM_TEST_CASES_RECURSIVE,
                    ModuleMetrics.NUM_TEST_CASES, ProjectMetrics.NUM_TEST_CASES, "kn");
        });
    }

    public void testTheThenOfMockitoKotlinAndTheChecksOfInOrderCount() {
        underTestRoot(() -> {
            addModernStubs();
            myFixture.addFileToProject("tests/org/mockito/InOrder.java", """
                    package org.mockito;
                    public interface InOrder { <T> T verify(T mock); void verifyNoMoreInteractions(); }
                    """);
            myFixture.addFileToProject("tests/org/mockito/kotlin/BDDMockito.kt", """
                    package org.mockito.kotlin
                    fun <T> then(mock: T): T = mock
                    fun <T> given(call: T): T = call
                    """);
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/kn/K.kt", """
                    package kn
                    import org.junit.jupiter.api.Test
                    import org.mockito.InOrder
                    import org.mockito.kotlin.given
                    import org.mockito.kotlin.then
                    class Service { fun run() {} }
                    class BddK {
                        @Test fun a() {
                            given(Service().run())
                            then(Service()).run()
                        }
                        @Test fun b(order: InOrder) {
                            order.verify(Service()).run()
                            order.verifyNoMoreInteractions()
                        }
                    }"""));
            assertEquals(3.0, calculate(ClassMetrics.NUM_TEST_ASSERTS, files).get("kn.BddK"));
            assertAllLevels(3.0, files, PackageMetrics.NUM_TEST_ASSERTS, PackageMetrics.NUM_TEST_ASSERTS_RECURSIVE,
                    ModuleMetrics.NUM_TEST_ASSERTS, ProjectMetrics.NUM_TEST_ASSERTS, "kn");
        });
    }

    public void testAnAssertionOrADynamicTestUnderAnImportAliasCounts() {
        underTestRoot(() -> {
            addModernStubs();
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/kn/K.kt", """
                    package kn
                    import org.assertj.core.api.Assertions.assertThat as expect
                    import org.junit.jupiter.api.DynamicTest
                    import org.junit.jupiter.api.DynamicTest.dynamicTest as case
                    import org.junit.jupiter.api.Test
                    import org.junit.jupiter.api.TestFactory
                    import org.mockito.Mockito.verify as called
                    class AliasK {
                        @Test fun a() { expect(1).isNotNull(); called("x").length }
                        @TestFactory fun f(): List<DynamicTest> = listOf(case("x") {}, case("y") {})
                    }
                    """));
            assertEquals(Map.of("kn.AliasK", 2.0), calculate(ClassMetrics.NUM_TEST_ASSERTS, files));
            assertEquals(Map.of("kn.AliasK", 3.0), calculate(ClassMetrics.NUM_TEST_METHODS, files));
        });
    }

    // A test method inside the code of another one is part of it, in Kotlin and in Java
    public void testAnAssertionInATestMethodInsideAnotherCountsOnce() {
        underTestRoot(() -> {
            addModernStubs();
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/kn/K.kt", """
                    package kn
                    import org.junit.jupiter.api.Test
                    fun fail() {}
                    class InK { @Test fun a() { class L { @Test fun b() { fail() }; fun c() { fail() } }; L().b() } }
                    """), myFixture.addFileToProject("tests/kn/InJ.java", """
                    package kn;
                    import org.junit.jupiter.api.Test;
                    class InJ {
                        @Test void a() {
                            class L { @Test void b() { fail(); } class M { boolean x = fail(); } }
                            new L().b();
                        }
                        void helper() { new Object() { void d() { fail(); } }.d(); }
                        static boolean fail() { return true; }
                    }
                    """));
            assertEquals(Map.of("kn.InK", 2.0, "kn.InJ", 2.0), calculate(ClassMetrics.NUM_TEST_ASSERTS, files));
            assertAllLevels(4.0, files, PackageMetrics.NUM_TEST_ASSERTS, PackageMetrics.NUM_TEST_ASSERTS_RECURSIVE,
                    ModuleMetrics.NUM_TEST_ASSERTS, ProjectMetrics.NUM_TEST_ASSERTS, "kn");
        });
    }

    public void testAVerifyThatIsNotMockitoDoesNotCountInKotlin() {
        underTestRoot(() -> {
            addModernStubs();
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/ko/K.kt", """
                    package ko
                    import org.junit.jupiter.api.Test
                    fun verify(x: Int) {}
                    fun then(x: Int) {}
                    class OwnK { @Test fun a() { verify(1); then(2) } }
                    """));
            assertEquals(0.0, calculate(ClassMetrics.NUM_TEST_ASSERTS, files).get("ko.OwnK"));
        });
    }

    private void assertAllLevels(double expected, List<PsiFile> files, Metric pkg, Metric recursive, Metric module,
                                 Metric project, String packageName) {
        assertEquals(Map.of(packageName, expected), calculate(pkg, files));
        assertEquals(Map.of(packageName, expected), calculate(recursive, files));
        assertEquals(Map.of(MODULE, expected), calculate(module, files));
        assertEquals(Map.of("project", expected), calculate(project, files));
    }
}
