package stau.metro.metrics.packages;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.PsiTestUtil;
import org.jetbrains.jps.model.java.JavaResourceRootType;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.run.FileElements;
import stau.metro.run.MetricPass;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.RecordingResultSink;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class PackageMetricValuesTest extends MetricTestCase {

    public void testIsolatedPackageHasNoDistanceNorInstability() {
        final List<PsiFile> files = addClasses("package p; public class A {}");

        assertFalse(calculate(PackageMetrics.DISTANCE, files).containsKey("p"));
        assertFalse(calculate(PackageMetrics.INSTABILITY, files).containsKey("p"));
    }

    public void testInstabilityCountsNestedClassesLikeDistance() {
        final List<PsiFile> files = addClasses(
                """
                package p;
                public class Outer {
                    static class Inner {
                        q.B b;
                    }
                }
                """,
                "package q; public class B {}",
                "package q; public class C { p.Outer outer; }");

        final Double instability = calculate(PackageMetrics.INSTABILITY, files).get("p");
        final Double distance = calculate(PackageMetrics.DISTANCE, files).get("p");

        assertNotNull(instability);
        assertNotNull(distance);
        // Package p is fully concrete (A = 0), so D = 1 - I when both count the same dependencies
        assertEquals(1.0 - instability, distance, 1e-9);
        assertTrue(instability > 0.0);
    }

    // Cycle a -> b -> c -> a where only c leaves the cycle, towards d
    private List<PsiFile> addThreePackageCycle() {
        return addClasses(
                "package a; public class A { b.B b; }",
                "package b; public class B { c.C c; }",
                "package c; public class C { a.A a; d.D d; }",
                "package d; public class D {}");
    }

    public void testLevelOrderIsTheSameForEveryMemberOfACycle() {
        final Map<String, Double> values = calculate(PackageMetrics.LEVEL_ORDER, addThreePackageCycle());

        assertEquals(1.0, values.get("d"));
        assertEquals(2.0, values.get("a"));
        assertEquals(2.0, values.get("b"));
        assertEquals(2.0, values.get("c"));
    }

    public void testAdjustedLevelOrderAddsTheSizeOfTheCycle() {
        final Map<String, Double> values =
                calculate(PackageMetrics.ADJUSTED_LEVEL_ORDER, addThreePackageCycle());

        assertEquals(1.0, values.get("d"));
        assertEquals(4.0, values.get("a"));
        assertEquals(4.0, values.get("b"));
        assertEquals(4.0, values.get("c"));
    }

    // Like calculate, but drops the PSI caches once the dependency map is built, so the packages found while visiting
    // the files are new PsiPackage instances, as after a PSI change or a garbage collection during a real run
    private Map<String, Double> calculateWithNewPackageInstances(Metric metric, List<PsiFile> files) {
        final RecordingResultSink sink = new RecordingResultSink();
        final MetricPass pass = MetricPass.of(metric);
        final Project project = getProject();
        final RunContext context = new SimpleRunContext(project, new AnalysisScope(project));
        ProgressManager.getInstance().runProcess(() -> {
            pass.prepare(context);
            pass.begin(sink, context);
        }, new EmptyProgressIndicator());
        PsiManager.getInstance(project).dropPsiCaches();
        for (PsiFile file : files) {
            pass.processFile(file, FileElements.of(file));
        }
        pass.end();
        return sink.getValues();
    }


    // p.A uses q.B once and p.C (same package) once
    private List<PsiFile> addPackageWithInternalReference() {
        return addClasses(
                "package p; public class A { q.B b; C c; }",
                "package p; public class C {}",
                "package q; public class B {}");
    }

    public void testEfferentCouplingSkipsInternalReferencesWithNewPackageInstances() {
        final Map<String, Double> values =
                calculateWithNewPackageInstances(PackageMetrics.EFFERENT_COUPLING, addPackageWithInternalReference());

        assertEquals(1.0, values.get("p"));
    }

    public void testAfferentCouplingSkipsInternalReferencesWithNewPackageInstances() {
        final Map<String, Double> values =
                calculateWithNewPackageInstances(PackageMetrics.AFFERENT_COUPLING, addPackageWithInternalReference());

        assertEquals(0.0, values.get("p"));
        assertEquals(1.0, values.get("q"));
    }

    public void testInstabilitySkipsInternalReferencesWithNewPackageInstances() {
        final Map<String, Double> values =
                calculateWithNewPackageInstances(PackageMetrics.INSTABILITY, addPackageWithInternalReference());

        assertEquals(1.0, values.get("p"));
        assertEquals(0.0, values.get("q"));
    }

    public void testDistanceSkipsInternalReferencesWithNewPackageInstances() {
        final Map<String, Double> values =
                calculateWithNewPackageInstances(PackageMetrics.DISTANCE, addPackageWithInternalReference());

        // p: I = 1, A = 0; q: I = 0, A = 0
        assertEquals(0.0, values.get("p"), 1e-9);
        assertEquals(1.0, values.get("q"), 1e-9);
    }

    public void testTransitiveDependencyPackagesDoNotCountThePackageItself() {
        final Map<String, Double> values =
                calculate(PackageMetrics.NUM_TRANSITIVE_DEPENDENCY_PACKAGES, addThreePackageCycle());

        assertEquals(3.0, values.get("a"));
        assertEquals(0.0, values.get("d"));
    }

    public void testTransitiveDependentPackagesDoNotCountThePackageItself() {
        final Map<String, Double> values =
                calculate(PackageMetrics.NUM_TRANSITIVE_DEPENDENT_PACKAGES, addThreePackageCycle());

        assertEquals(2.0, values.get("a"));
        assertEquals(3.0, values.get("d"));
    }

    // Number of packages p.A depends on, through the only construct in it that references another package
    private double dependencyPackagesOfP(String... sources) {
        final Map<String, Double> values =
                calculate(PackageMetrics.NUM_DEPENDENCY_PACKAGES, addClasses(sources));
        return values.get("p");
    }

    public void testAnonymousClassDependsOnItsBaseType() {
        assertEquals(1.0, dependencyPackagesOfP(
                "package p; public class A { Object o = new q.L() {}; }",
                "package q; public interface L {}"));
    }

    public void testLocalClassDependsOnItsSupertypes() {
        assertEquals(1.0, dependencyPackagesOfP(
                "package p; public class A { void m() { class Local implements q.L {} } }",
                "package q; public interface L {}"));
    }

    public void testAnnotationIsADependency() {
        assertEquals(1.0, dependencyPackagesOfP(
                "package p; @q.Marker public class A {}",
                "package q; public @interface Marker {}"));
    }

    public void testMultiCatchDependsOnEveryAlternative() {
        assertEquals(2.0, dependencyPackagesOfP(
                "package p; public class A { void m() { try { } catch (q.E | r.E e) { } } }",
                "package q; public class E extends RuntimeException {}",
                "package r; public class E extends RuntimeException {}"));
    }

    public void testIntersectionCastDependsOnEveryBound() {
        assertEquals(1.0, dependencyPackagesOfP(
                "package p; public class A { Object m(Object o) { return (Runnable & q.M) o; } }",
                "package q; public interface M {}"));
    }

    public void testRecordPatternDependsOnTheRecord() {
        assertEquals(1.0, dependencyPackagesOfP(
                "package p; public class A { boolean m(Object o) { return o instanceof q.R(int x); } }",
                "package q; public record R(int x) {}"));
    }

    public void testMethodReferenceDependsOnItsFunctionalInterface() {
        assertEquals(2.0, dependencyPackagesOfP(
                "package p; public class A { void m() { r.B.take(A::helper); } static void helper() {} }",
                "package q; public interface F { void run(); }",
                "package r; public class B { public static void take(q.F f) {} }"));
    }

    public void testMethodReferenceWithAnExpressionQualifierDependsOnTheMethodsClass() {
        assertEquals(2.0, dependencyPackagesOfP(
                "package p; public class A { Runnable m(q.F f) { return f.helper()::run; } }",
                "package q; public class F { public r.H helper() { return null; } }",
                "package r; public class H { public void run() {} }"));
    }

    public void testClassDoesNotDependOnItsOwnLocalClass() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_DEPENDENCIES,
                "package p; public class A { Object m() { class Local {} return new Local(); } }");

        assertEquals(0.0, values.get("p.A"));
    }

    // Runs the metric over a production class in p and a test class in t, under a test source root
    private Map<String, Double> calculateWithTestSources(Metric metric) {
        return underTestRoot(() -> {
            final List<PsiFile> files = new ArrayList<>(addClasses("package p; public class A {}"));
            files.add(myFixture.addFileToProject("tests/t/ATest.java",
                    "package t; public class ATest { p.A a; }"));
            return calculate(metric, files);
        });
    }

    public void testEncapsulationRatioHasNoValueForPackageWithOnlyTests() {
        final Map<String, Double> values = calculateWithTestSources(PackageMetrics.ENCAPSULATION_RATIO);

        assertEquals(1.0, values.get("p"));
        assertFalse(values.containsKey("t"));
    }

    public void testEncapsulationRatioHasNoValueForModuleWithOnlyTests() {
        underTestRoot(() -> {
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/t/ATest.java",
                    "package t; public class ATest {}"));
            final Map<String, Double> values = calculate(ModuleMetrics.ENCAPSULATION_RATIO, files);

            assertFalse(values.containsKey(getModule().getName()));
        });
    }

    public void testRecursivePackageMetricHasNoRowForTheDefaultPackage() {
        final Map<String, Double> values = calculate(PackageMetrics.NUM_CLASSES_RECURSIVE,
                "package p.q; public class A {}",
                "package p; public class B {}");

        assertEquals(1.0, values.get("p.q"));
        assertEquals(2.0, values.get("p"));
        assertFalse(values.containsKey("<default>"));
    }

    public void testRecursivePackageMetricKeepsClassesOfTheDefaultPackage() {
        final Map<String, Double> values = calculate(PackageMetrics.NUM_CLASSES_RECURSIVE,
                "package p; public class B {}",
                "public class C {}");

        assertEquals(1.0, values.get("p"));
        assertEquals(1.0, values.get("<default>"));
    }

    public void testDependencyMetricsRunWithoutProgressIndicator() {
        final Map<String, Double> values = calculate(PackageMetrics.LEVEL_ORDER, addThreePackageCycle());

        assertEquals(1.0, values.get("d"));
    }

    public void testDependencyMapIsBuiltOverTheAnalysisScope() {
        final List<PsiFile> files = addClasses(
                "package p; public class A {}",
                "package q; public class B { p.A a; }");
        final AnalysisScope scope = new AnalysisScope(getProject(), List.of(files.getFirst().getVirtualFile()));

        assertEquals(0.0, calculate(PackageMetrics.NUM_DEPENDENT_PACKAGES, scope, List.of(files.getFirst())).get("p"));
    }

    public void testProcessFileStopsWhenTheRunIsCanceled() {
        final List<PsiFile> files = addClasses("package p; public class A { void m() {} }");
        final ProgressIndicator indicator = new EmptyProgressIndicator();

        try {
            ProgressManager.getInstance().runProcess(() -> {
                indicator.cancel();
                calculate(PackageMetrics.NUM_CLASSES, files);
            }, indicator);
            fail("the canceled run went on visiting the file");
        } catch (ProcessCanceledException expected) {
            // the calculator checks the indicator of the run
        }
    }

    public void testAbstractnessCountsInterfacesAndAbstractClassesButNotAnonymousOnes() {
        final Map<String, Double> values = calculate(PackageMetrics.ABSTRACTNESS,
                "package p; public interface I {}",
                "package p; public abstract class B {}",
                "package p; public class C { Object o = new B() {}; static class Nested {} }");

        // I and B out of I, B, C and C.Nested
        assertEquals(0.5, values.get("p"), 1e-9);
    }

    public void testAbstractnessDoesNotNeedTheDependencyMap() {
        assertTrue(PackageMetrics.ABSTRACTNESS.getInputs().isEmpty());

        final Map<String, Double> values = calculate(PackageMetrics.ABSTRACTNESS,
                "package p; public abstract class A {}",
                "package p; public class B {}");

        assertEquals(0.5, values.get("p"), 1e-9);
    }

    public void testAbstractnessDoesNotCountAnEnumWithAbstractMethods() {
        final Map<String, Double> values = calculate(PackageMetrics.ABSTRACTNESS,
                "package p; enum Kind { A { int w() { return 1; } }; abstract int w(); }",
                "package p; class C {}");

        // an enum is not an abstract class: 0 out of Kind and C
        assertEquals(0.0, values.get("p"), 1e-9);
    }

    public void testEfferentAndAfferentCouplingCountDistinctClasses() {
        final List<PsiFile> files = addClasses(
                "package p; public class A { q.B b1; q.B b2; static class Inner { q.B b3; } }",
                "package q; public class B { p.A a; }");
        final Map<String, Double> efferent = calculate(PackageMetrics.EFFERENT_COUPLING, files);
        final Map<String, Double> afferent = calculate(PackageMetrics.AFFERENT_COUPLING, files);

        // Ce(p): A and A.Inner each use a class outside p, however many times; Ce(q): B
        assertEquals(2.0, efferent.get("p"));
        assertEquals(1.0, efferent.get("q"));
        // Ca(q): A and A.Inner depend on B; Ca(p): B depends on A
        assertEquals(2.0, afferent.get("q"));
        assertEquals(1.0, afferent.get("p"));
    }

    public void testCouplingsCountEachClassOnce() {
        final List<PsiFile> files = addClasses(
                "package p; public class A { q.B b; q.C c; }",
                "package q; public class B {}",
                "package q; public class C {}");

        // A is one class that depends on classes outside p; it is also the only outside class depending on q
        assertEquals(1.0, calculate(PackageMetrics.EFFERENT_COUPLING, files).get("p"));
        assertEquals(1.0, calculate(PackageMetrics.AFFERENT_COUPLING, files).get("q"));
    }

    public void testStaticCallCountsItsClassOnce() {
        final List<PsiFile> files = addClasses(
                "package p; public class A { void m() { q.B.util(); } }",
                "package q; public class B { public static void util() {} }");

        assertEquals(1.0, calculate(PackageMetrics.EFFERENT_COUPLING, files).get("p"));
        assertEquals(1.0, calculate(PackageMetrics.AFFERENT_COUPLING, files).get("q"));
    }

    public void testMartinMetricsLeaveOutTestClasses() {
        underTestRoot(() -> {
            final List<PsiFile> files = new ArrayList<>(addClasses(
                    "package p; public interface I {}",
                    "package p; public abstract class B { q.Q q; }",
                    "package q; public class Q {}"));
            files.add(myFixture.addFileToProject("tests/p/BTest.java", "package p; public class BTest { q.Q q; }"));
            files.add(myFixture.addFileToProject("tests/t/X.java", "package t; public class X { p.I i; }"));

            // p holds I and B (both abstract) and the test BTest; t holds only a test
            final Map<String, Double> abstractness = calculate(PackageMetrics.ABSTRACTNESS, files);
            assertEquals(1.0, abstractness.get("p"), 1e-9);
            assertFalse(abstractness.containsKey("t"));
            // Ce(p): only B counts (BTest is a test); Ca(q): only B (BTest is a test); Ca(p): X is a test
            assertEquals(1.0, calculate(PackageMetrics.EFFERENT_COUPLING, files).get("p"));
            assertEquals(1.0, calculate(PackageMetrics.AFFERENT_COUPLING, files).get("q"));
            assertEquals(0.0, calculate(PackageMetrics.AFFERENT_COUPLING, files).get("p"));
        });
    }

    // p.Foo is production code; p.FooTest and q.FooIT, under a test root, only use it: as at class level, they add
    // no dependent to the package of Foo, and keep nothing at package level of their own
    public void testTestClassesAreNotDependentsOfProductionPackages() {
        underTestRoot(() -> {
            final List<PsiFile> files = new ArrayList<>(addClasses("package p; public class Foo {}"));
            files.add(myFixture.addFileToProject("tests/p/FooTest.java",
                    "package p; public class FooTest { Foo foo; }"));
            files.add(myFixture.addFileToProject("tests/q/FooIT.java",
                    "package q; public class FooIT { p.Foo foo; }"));

            assertEquals(0.0, calculate(PackageMetrics.AFFERENT_COUPLING, files).get("p"));
            assertEquals(0.0, calculate(PackageMetrics.NUM_DEPENDENT_PACKAGES, files).get("p"));
            assertEquals(0.0, calculate(PackageMetrics.NUM_TRANSITIVE_DEPENDENT_PACKAGES, files).get("p"));
            assertEquals(0.0, calculate(PackageMetrics.NUM_DEPENDENCY_PACKAGES, files).get("q"));
            assertEquals(0.0, calculate(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, files).get("p"));
        });
    }

    // a.Service uses b.Model; a test in package b, under a test root, uses a.Service
    public void testPackageDependenciesLeaveOutTestClasses() {
        underTestRoot(() -> {
            final List<PsiFile> files = new ArrayList<>(addClasses(
                    "package a; public class Service { b.Model m; }",
                    "package b; public class Model { }"));
            files.add(myFixture.addFileToProject("tests/b/ModelTest.java",
                    "package b; public class ModelTest { a.Service s; }"));

            final Map<String, Double> cycles = calculate(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, files);
            assertEquals(0.0, cycles.get("a"));
            assertEquals(0.0, cycles.get("b"));
            assertEquals(0.0, calculate(PackageMetrics.NUM_DEPENDENT_PACKAGES, files).get("a"));
            assertEquals(0.0, calculate(PackageMetrics.NUM_TRANSITIVE_DEPENDENCY_PACKAGES, files).get("b"));
            final Map<String, Double> levels = calculate(PackageMetrics.LEVEL_ORDER, files);
            assertEquals(2.0, levels.get("a"));
            assertEquals(1.0, levels.get("b"));
        });
    }

    // As for Ca, only the classes of the analysed scope count: q.B is in the project, but not in the scope
    public void testEfferentCouplingCountsOnlyClassesOfTheAnalysisScope() {
        final List<PsiFile> files = addClasses(
                "package p; public class A { q.B b; }",
                "package q; public class B { p.A a; }");
        final List<PsiFile> onlyP = List.of(files.getFirst());

        assertEquals(0.0, calculate(PackageMetrics.EFFERENT_COUPLING, scopeOf(onlyP), onlyP).get("p"));
        assertEquals(0.0, calculate(PackageMetrics.AFFERENT_COUPLING, scopeOf(onlyP), onlyP).get("p"));
    }

    public void testEfferentCouplingCountsKotlinClasses() {
        final List<PsiFile> files = new ArrayList<>(addClasses("package p; public class A { q.K k; }"));
        files.add(myFixture.addFileToProject("q/K.kt", "package q\nclass K(val a: p.A?)\n"));

        // A uses the Kotlin class K, and K uses A: each package has one class that uses the other
        final Map<String, Double> values = calculate(PackageMetrics.EFFERENT_COUPLING, files);
        assertEquals(1.0, values.get("p"));
        assertEquals(1.0, values.get("q"));
    }

    public void testEncapsulationRatioIgnoresJavadocAndImports() {
        final List<PsiFile> files = new ArrayList<>(addClasses(
                "package p; public class A {}",
                "package q; import p.A; /** See {@link p.A}. */ public class U {}"));
        files.add(myFixture.addFileToProject("r/K.kt", "package r\n\n/** See [p.A]. */\nfun f() {}\n"));

        assertEquals(1.0, calculate(PackageMetrics.ENCAPSULATION_RATIO, files).get("p"));
    }

    public void testResourceRootsAndModuleInfoAreNotPackages() throws IOException {
        final VirtualFile res = myFixture.getTempDirFixture().findOrCreateDir("res");
        PsiTestUtil.addSourceRoot(getModule(), res, JavaResourceRootType.RESOURCE);
        try {
            final List<PsiFile> files = new ArrayList<>(addClasses(
                    "package p; public class A { q.B b; }", "package q; public class B {}"));
            files.add(myFixture.addFileToProject("res/messages/Bundle.properties", "key=value"));
            files.add(myFixture.addFileToProject("res/application.yml", "a: 1"));
            assertEquals(Set.of("p", "q"), calculate(PackageMetrics.NUM_DEPENDENCY_PACKAGES, files).keySet());
            assertEquals(Set.of("p", "q"), calculate(PackageMetrics.NUM_DEPENDENT_PACKAGES, files).keySet());
            assertEquals(Set.of("p", "q"), calculate(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, files).keySet());
            assertEquals(Set.of("p", "q"), calculate(PackageMetrics.LINES_OF_CODE, files).keySet());
            assertEquals(Set.of("p", "q"), calculate(PackageMetrics.LINES_OF_CODE_RECURSIVE, files).keySet());
        } finally {
            PsiTestUtil.removeSourceRoot(getModule(), res);
        }
    }

    public void testModuleInfoIsNotInTheDefaultPackage() {
        final List<PsiFile> files = new ArrayList<>(addClasses("package p; public class A {}"));
        files.add(myFixture.addFileToProject("module-info.java", "module m {}"));
        assertEquals(Set.of("p"), calculate(PackageMetrics.LEVEL_ORDER, files).keySet());
        assertEquals(Set.of("p"), calculate(PackageMetrics.NUM_DEPENDENCY_PACKAGES, files).keySet());
        assertEquals(Set.of("p"), calculate(PackageMetrics.LINES_OF_CODE, files).keySet());
    }

    public void testEncapsulationRatioCountsReferencesOutsideClasses() {
        final List<PsiFile> files = new ArrayList<>(addClasses("package p; public @interface Marker {}"));
        files.add(myFixture.addFileToProject("q/package-info.java", "@p.Marker\npackage q;"));
        assertEquals(0.0, calculate(PackageMetrics.ENCAPSULATION_RATIO, files).get("p"));
    }

    // Guard: passes before the change too; a module without Java files keeps its row
    public void testNumTestMethodsModuleHasARowForAModuleWithoutJavaFiles() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("p/K.kt", "package p\nfun f() = 1\n"),
                myFixture.addFileToProject("p/notes.xml", "<a>\n  <b/>\n</a>\n"));
        assertEquals(0.0, calculate(ModuleMetrics.NUM_TEST_METHODS, files).get(getModule().getName()));
    }

    public void testEncapsulationRatioCountsReferencesFromKotlin() {
        final List<PsiFile> files = new ArrayList<>(addClasses("package p; public class A {}"));
        files.add(myFixture.addFileToProject("q/K.kt", "package q\nfun f(a: p.A) {}"));
        assertEquals(0.0, calculate(PackageMetrics.ENCAPSULATION_RATIO, files).get("p"));
    }

    public void testCommentLinesPerPackageCountEveryCommentLine() {
        final List<PsiFile> files = addClasses("""
                package p;
                // a
                /* b
                   c */
                public class A {}
                """);
        files.add(myFixture.addFileToProject("p/notes.xml", "<!-- x -->\n<root/>"));
        final Double flat = calculate(PackageMetrics.COMMENT_LINES_OF_CODE, files).get("p");
        final Double recursive = calculate(PackageMetrics.COMMENT_LINES_OF_CODE_RECURSIVE, files).get("p");
        assertEquals(recursive, flat);
        assertEquals(4.0, flat);
    }

    // As in the source lines of code: a package with nothing else has no row
    public void testPlainTextIsNoCodeOfTheTrueCommentRatio() {
        final List<PsiFile> files = addClasses("package p;\n// a\npublic class A {}\n");
        files.add(myFixture.addFileToProject("p/notes.txt", "one\ntwo\n"));
        files.add(myFixture.addFileToProject("q/notes.txt", "one\ntwo\n"));

        assertEquals(Map.of("p", 0.5), calculate(PackageMetrics.TRUE_COMMENT_RATIO, files));
        assertEquals(0.5, calculate(ModuleMetrics.TRUE_COMMENT_RATIO, files).get(getModule().getName()));
        assertEquals(Set.of("p"), calculate(PackageMetrics.SOURCE_LINES_OF_CODE, files).keySet());
    }

    public void testJavadocLinesCountAsCommentLinesInThePackage() {
        final List<PsiFile> files = addClasses("package p;\n/** a\n b */\npublic class A {}\n");

        assertEquals(2.0, calculate(PackageMetrics.COMMENT_LINES_OF_CODE, files).get("p"));
        assertEquals(2.0, calculate(PackageMetrics.COMMENT_LINES_OF_CODE_RECURSIVE, files).get("p"));
        assertEquals(2.0, calculate(ModuleMetrics.COMMENT_LINES_OF_CODE, files).get(getModule().getName()));
        assertEquals(calculate(ModuleMetrics.COMMENT_RATIO, files).get(getModule().getName()),
                calculate(PackageMetrics.COMMENT_RATIO, files).get("p"));
        assertEquals(calculate(ModuleMetrics.COMMENT_RATIO, files).get(getModule().getName()),
                calculate(PackageMetrics.COMMENT_RATIO_RECURSIVE, files).get("p"));
    }

    public void testRecursiveTestMethodsCountInThePackageAndItsAncestors() {
        final List<PsiFile> files = addClasses(
                "package org.junit.jupiter.api; public @interface Test {}",
                """
                package p.q;
                public class T {
                    @org.junit.jupiter.api.Test void a() {}
                    @org.junit.jupiter.api.Test void b() {}
                }
                """);
        final Map<String, Double> values = calculate(PackageMetrics.NUM_TEST_METHODS_RECURSIVE, files);
        assertEquals(2.0, values.get("p.q"));
        assertEquals(2.0, values.get("p"));
        assertEquals(2.0, calculate(PackageMetrics.NUM_TEST_METHODS, files).get("p.q"));
    }

    public void testRecursiveVariantsCreateRowsLikeTheFlatOnes() {
        // No comments, no Javadoc: the flat and the recursive variants give 0.0 for the package and its ancestors
        final List<PsiFile> files = addClasses("package p.q; public class A {}");
        assertEquals(0.0, calculate(PackageMetrics.COMMENT_LINES_OF_CODE, files).get("p.q"));
        assertEquals(0.0, calculate(PackageMetrics.COMMENT_LINES_OF_CODE_RECURSIVE, files).get("p.q"));
        assertEquals(0.0, calculate(PackageMetrics.COMMENT_LINES_OF_CODE_RECURSIVE, files).get("p"));
        assertEquals(0.0, calculate(PackageMetrics.JAVADOC_LINES_OF_CODE, files).get("p.q"));
        assertEquals(0.0, calculate(PackageMetrics.JAVADOC_LINES_OF_CODE_RECURSIVE, files).get("p.q"));
        assertEquals(0.0, calculate(PackageMetrics.JAVADOC_LINES_OF_CODE_RECURSIVE, files).get("p"));
        assertEquals(0.0, calculate(PackageMetrics.SOURCE_LINES_OF_CODE_TEST, files).get("p.q"));
        assertEquals(0.0, calculate(PackageMetrics.SOURCE_LINES_OF_CODE_TEST_RECURSIVE, files).get("p.q"));
        assertEquals(0.0, calculate(PackageMetrics.SOURCE_LINES_OF_CODE_TEST_RECURSIVE, files).get("p"));
    }

    public void testSourceLinesOfProductRecursiveHasRowsForPackagesWithOnlyTests() {
        underTestRoot(() -> {
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/t/u/T.java",
                    "package t.u; public class T {}"));
            assertEquals(0.0, calculate(PackageMetrics.SOURCE_LINES_OF_CODE_PRODUCT, files).get("t.u"));
            assertEquals(0.0, calculate(PackageMetrics.SOURCE_LINES_OF_CODE_PRODUCT_RECURSIVE, files).get("t.u"));
            assertEquals(0.0, calculate(PackageMetrics.SOURCE_LINES_OF_CODE_PRODUCT_RECURSIVE, files).get("t"));
        });
    }

    public void testAnonymousClassesCountButEnumConstantBodiesDoNot() {
        final Map<String, Double> values = calculate(PackageMetrics.NUM_ANONYMOUS_CLASSES,
                "package p; public enum E { A { }, B; Runnable r = new Runnable() { public void run() {} }; }");
        assertEquals(1.0, values.get("p"));
    }

    // The methods are the method rows: a method declared inside another one (in an anonymous or a local class) is
    // part of it, so the total complexity over the methods is the average
    public void testMethodsCountTheMethodRows() {
        final List<PsiFile> files = addClasses("""
                package p;
                public class A {
                    Runnable field = new Runnable() { public void run() { if (field == null) { } } };
                    int m(int x) {
                        class Local { void local() { } }
                        Runnable r = new Runnable() { public void run() { } };
                        return x > 0 ? 1 : 2;
                    }
                }
                """);
        final String module = getModule().getName();

        assertEquals(2.0, calculate(PackageMetrics.NUM_METHODS, files).get("p"));
        assertEquals(2.0, calculate(PackageMetrics.NUM_METHODS_RECURSIVE, files).get("p"));
        assertEquals(2.0, calculate(ModuleMetrics.NUM_METHODS, files).get(module));
        assertEquals(2.0, calculate(ProjectMetrics.NUM_METHODS, files).get("project"));
        assertEquals((double) calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, files).size(),
                calculate(PackageMetrics.NUM_METHODS, files).get("p"));
        assertEquals(calculate(PackageMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, files).get("p"),
                calculate(PackageMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, files).get("p")
                        / calculate(PackageMetrics.NUM_METHODS, files).get("p"), 1e-9);
        assertEquals(calculate(ModuleMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, files).get(module),
                calculate(ModuleMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, files).get(module)
                        / calculate(ModuleMetrics.NUM_METHODS, files).get(module), 1e-9);
    }

    // An enum or a record extends no class of the project, as a class that only extends Object
    public void testEnumsAndRecordsAreRootClasses() {
        final List<PsiFile> files = addClasses(
                "package p; public enum E { A { }, B }",
                "package p; public record R(int x) { }",
                "package p; public class C { }",
                "package p; public class D extends C { }",
                "package p; public interface I { }");

        assertEquals(3.0, calculate(PackageMetrics.NUM_ROOT_CLASSES, files).get("p"));
        assertEquals(3.0, calculate(ModuleMetrics.NUM_ROOT_CLASSES, files).get(getModule().getName()));
        assertEquals(3.0, calculate(ProjectMetrics.NUM_ROOT_CLASSES, files).get("project"));
    }
}
