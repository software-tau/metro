package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The package metrics of the dependency map (`package.ca`, `ce`, `a`, `i`, `d` and the package dependencies) and
/// `project.cf` over Kotlin classes: the accumulators of Java count each class of the graph of a Kotlin file, the
/// file class included, as they count a Java class.
public class KotlinPackageCouplingTest extends MetricTestCase {

    private static final List<Metric> PACKAGE_METRICS = List.of(
            PackageMetrics.ABSTRACTNESS, PackageMetrics.AFFERENT_COUPLING, PackageMetrics.EFFERENT_COUPLING,
            PackageMetrics.INSTABILITY, PackageMetrics.DISTANCE, PackageMetrics.LEVEL_ORDER,
            PackageMetrics.ADJUSTED_LEVEL_ORDER, PackageMetrics.NUM_CYCLIC_DEPENDENCIES,
            PackageMetrics.NUM_DEPENDENCY_PACKAGES, PackageMetrics.NUM_DEPENDENT_PACKAGES,
            PackageMetrics.NUM_TRANSITIVE_DEPENDENCY_PACKAGES, PackageMetrics.NUM_TRANSITIVE_DEPENDENT_PACKAGES);

    private List<PsiFile> addKotlinFixture() {
        return new ArrayList<>(List.of(
                myFixture.addFileToProject("a/A.kt", "package a\nclass A1 { val x: b.B1? = null }\ninterface AI\n"),
                myFixture.addFileToProject("b/B.kt", "package b\nclass B1\nfun util() {}\n"),
                myFixture.addFileToProject("c/C.java", "package c; public class C { b.B1 x; void m() { b.BKt.util(); } }")));
    }

    // the same code in Java, in packages of their own
    private List<PsiFile> addJavaTwin() {
        return List.of(
                myFixture.addFileToProject("aj/A1.java", "package aj; public class A1 { bj.B1 x; }"),
                myFixture.addFileToProject("aj/AI.java", "package aj; public interface AI {}"),
                myFixture.addFileToProject("bj/B1.java", "package bj; public class B1 {}"),
                myFixture.addFileToProject("bj/BKt.java", "package bj; public final class BKt { public static void util() {} }"),
                myFixture.addFileToProject("cj/C.java", "package cj; public class C { bj.B1 x; void m() { bj.BKt.util(); } }"));
    }

    private void assertPackage(Map<String, Double> values, String aPackage, double expected) {
        assertEquals(values.toString(), expected, values.get(aPackage), 1e-9);
    }

    public void testThePackageMetricsOfAMixedProject() {
        final List<PsiFile> files = addKotlinFixture();
        final Map<String, Double> ce = calculate(PackageMetrics.EFFERENT_COUPLING, files);
        assertPackage(ce, "a", 1);
        assertPackage(ce, "b", 0);
        assertPackage(ce, "c", 1);
        final Map<String, Double> ca = calculate(PackageMetrics.AFFERENT_COUPLING, files);
        assertPackage(ca, "a", 0);
        assertPackage(ca, "b", 2);
        assertPackage(ca, "c", 0);
        final Map<String, Double> a = calculate(PackageMetrics.ABSTRACTNESS, files);
        assertPackage(a, "a", 0.5);
        assertPackage(a, "b", 0.0);
        assertPackage(a, "c", 0.0);
        final Map<String, Double> i = calculate(PackageMetrics.INSTABILITY, files);
        assertPackage(i, "a", 1.0);
        assertPackage(i, "b", 0.0);
        assertPackage(i, "c", 1.0);
        final Map<String, Double> d = calculate(PackageMetrics.DISTANCE, files);
        assertPackage(d, "a", 0.5);
        assertPackage(d, "b", 1.0);
        assertPackage(d, "c", 0.0);
        final Map<String, Double> dependencies = calculate(PackageMetrics.NUM_DEPENDENCY_PACKAGES, files);
        assertPackage(dependencies, "a", 1);
        assertPackage(dependencies, "b", 0);
        assertPackage(dependencies, "c", 1);
        final Map<String, Double> dependents = calculate(PackageMetrics.NUM_DEPENDENT_PACKAGES, files);
        assertPackage(dependents, "a", 0);
        assertPackage(dependents, "b", 2);
        assertPackage(dependents, "c", 0);
    }

    public void testTheCouplingFactorOfAMixedProject() {
        // A1 with B1, C with B1 and C with BKt, out of 5 * 4 ordered pairs of A1, AI, B1, BKt and C
        assertEquals(0.15, calculate(ProjectMetrics.COUPLING_FACTOR, addKotlinFixture()).get("project"), 1e-9);
    }

    public void testTheJavaTwinHasTheSameValues() {
        final List<PsiFile> files = addKotlinFixture();
        files.addAll(addJavaTwin());
        for (final Metric metric : PACKAGE_METRICS) {
            final Map<String, Double> values = calculate(metric, files);
            for (final String aPackage : List.of("a", "b", "c")) {
                assertEquals(metric.getId() + " " + aPackage + " " + values,
                        values.get(aPackage + "j"), values.get(aPackage));
            }
        }
    }

    public void testAPackageOfOnlyFunctions() {
        final List<PsiFile> files = addKotlinFixture();
        files.add(myFixture.addFileToProject("d/D.kt", "package d\nfun f() = b.B1()\n"));
        assertPackage(calculate(PackageMetrics.EFFERENT_COUPLING, files), "d", 1);
        assertPackage(calculate(PackageMetrics.ABSTRACTNESS, files), "d", 0.0);
    }

    public void testInheritanceIsNotCoupling() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("p/K.kt", "package p\nopen class P1\nclass S1 : P1()\n"));
        assertEquals(0.0, calculate(ProjectMetrics.COUPLING_FACTOR, files).get("project"), 1e-9);
    }

    public void testKotlinUnderATestRootDoesNotCouple() {
        underTestRoot(() -> {
            final List<PsiFile> files = addKotlinFixture();
            files.add(myFixture.addFileToProject("tests/a/T.kt", "package a\nclass T { val x: b.B1? = null }\n"));
            assertPackage(calculate(PackageMetrics.EFFERENT_COUPLING, files), "a", 1);
            assertPackage(calculate(PackageMetrics.AFFERENT_COUPLING, files), "b", 2);
        });
    }

    public void testAMultifileClassCountsOnce() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("m/M1.kt",
                        "@file:JvmName(\"M\")\n@file:JvmMultifileClass\npackage m\nfun f1() { b.B1() }\n"),
                myFixture.addFileToProject("m/M2.kt",
                        "@file:JvmName(\"M\")\n@file:JvmMultifileClass\npackage m\nfun f2() {}\n"),
                myFixture.addFileToProject("m/X.kt", "package m\nclass X { fun g() = f1() }\ninterface I\n"),
                myFixture.addFileToProject("b/B.kt", "package b\nclass B1\n"));
        // M, X and I: one abstract class out of 3 (out of 4 if M counted twice)
        assertPackage(calculate(PackageMetrics.ABSTRACTNESS, files), "m", 1.0 / 3.0);
        // M uses b.B1: one class of m (two if M counted twice)
        assertPackage(calculate(PackageMetrics.EFFERENT_COUPLING, files), "m", 1);
        // X uses M and M uses B1: two of the 4 * 3 ordered pairs of M, X, I and B1
        assertEquals(2.0 / 12.0, calculate(ProjectMetrics.COUPLING_FACTOR, files).get("project"), 1e-9);
    }

    // A companion object is part of its class, as the static members of a Java class are: it is no class of its own
    // in the counts, nor does it use or is used apart from its class
    public void testACompanionObjectIsPartOfItsClass() {
        final List<PsiFile> plain = List.of(
                myFixture.addFileToProject("p/K.kt", "package p\nclass A { val b: q.B? = null }\ninterface I\n"),
                myFixture.addFileToProject("q/B.kt", "package q\nclass B\n"));
        final List<PsiFile> companions = List.of(
                myFixture.addFileToProject("pc/K.kt", "package pc\n"
                        + "class A { val b: qc.B? = null; companion object { val c: qc.B? = null } }\n"
                        + "interface I { companion object }\n"),
                myFixture.addFileToProject("qc/B.kt", "package qc\nclass B { companion object }\n"));
        // A with B, out of the 3 * 2 ordered pairs of A, I and B
        assertEquals(1.0 / 6.0, calculate(ProjectMetrics.COUPLING_FACTOR, plain).get("project"), 1e-9);
        assertEquals(1.0 / 6.0, calculate(ProjectMetrics.COUPLING_FACTOR, companions).get("project"), 1e-9);
        for (final Metric metric : PACKAGE_METRICS) {
            final Map<String, Double> expected = calculate(metric, plain);
            final Map<String, Double> values = calculate(metric, companions);
            assertEquals(metric.getId(), expected.get("p"), values.get("pc"));
            assertEquals(metric.getId(), expected.get("q"), values.get("qc"));
        }
        assertPackage(calculate(PackageMetrics.ABSTRACTNESS, companions), "pc", 0.5);
        assertPackage(calculate(PackageMetrics.EFFERENT_COUPLING, companions), "pc", 1);
    }
}
