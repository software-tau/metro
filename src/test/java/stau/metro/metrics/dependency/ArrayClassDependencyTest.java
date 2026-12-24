package stau.metro.metrics.dependency;

import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiPackage;
import com.intellij.pom.java.LanguageLevel;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.psi.ElementLocation;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;
import java.util.Set;

/// The class of arrays, what `array.length` and `array.clone()` resolve to, is no dependency of the classes that use
/// it and lies in no package: found on the benchmark corpus, where it added the default package to the package
/// dependencies of every class using arrays so.
public class ArrayClassDependencyTest extends MetricTestCase {

    public void testTheClassOfArraysHasNoPackage() {
        final PsiClass arrayClass = JavaPsiFacade.getElementFactory(getProject()).getArrayClass(LanguageLevel.JDK_21);

        assertNull(ElementLocation.packageOf(arrayClass));
    }

    public void testArrayMembersAddNoPackageDependency() {
        final DependencyMap map = new DependencyMap();
        for (final PsiFile file : addClasses(
                "package p; public class A { int n(int[] a) { return a.length; } "
                        + "int[] c(int[] a) { return a.clone(); } }")) {
            map.collect(file);
        }
        final PsiClass a = myFixture.findClass("p.A");

        assertEquals(Set.of(), map.calculatePackageDependencies(a));
        assertEquals(Set.of(), map.calculateDependencies(a));
    }

    public void testArrayMembersChangeNoDependencyMetric() {
        final List<PsiFile> files = addClasses(
                "package p; public class Length { int n(int[] a) { return a.length; } }",
                "package p; public class Copy { int[] c(int[] a) { return a.clone(); } }",
                "package p; public class New { java.util.function.IntFunction<int[]> f() { return int[]::new; } }",
                "package p; public class Clone { java.util.function.Supplier<int[]> f(int[] a) { return a::clone; } }",
                "package p; public class Element { int e(int[] a) { return a[0]; } }",
                "package p; public record Cells(int[] cells) { int n() { return cells.length; } }",
                "package p; public enum Kind { ONE; int n(int[] a) { return a.clone().length; } }",
                "package p; public interface Sized { default int n(int[] a) { return a.length; } }",
                // the only dependency between classes
                "package p; public class User { Length length; int n(int[] a) { return a.length; } }");

        final Map<String, Double> dependencies = Map.of("p.Length", 0.0, "p.Copy", 0.0, "p.New", 0.0, "p.Clone", 0.0,
                "p.Element", 0.0, "p.Cells", 0.0, "p.Kind", 0.0, "p.User", 1.0);
        assertEquals(dependencies, calculate(ClassMetrics.NUM_DEPENDENCIES, files));
        assertEquals(dependencies, calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENCIES, files));
        final Map<String, Double> coupling = Map.of("p.Length", 1.0, "p.Copy", 0.0, "p.New", 0.0, "p.Clone", 0.0,
                "p.Element", 0.0, "p.Cells", 0.0, "p.Kind", 0.0, "p.User", 1.0);
        assertEquals(coupling, calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS, files));
        assertEquals(coupling, calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS_WITH_TESTS, files));
        final Map<String, Double> levels = Map.of("p.Length", 1.0, "p.Copy", 1.0, "p.New", 1.0, "p.Clone", 1.0,
                "p.Element", 1.0, "p.Cells", 1.0, "p.Kind", 1.0, "p.User", 2.0);
        assertEquals(levels, calculate(ClassMetrics.LEVEL_ORDER, files));
        assertEquals(levels, calculate(ClassMetrics.ADJUSTED_LEVEL_ORDER, files));

        for (final Metric metric : List.of(InterfaceMetrics.NUM_DEPENDENCIES,
                InterfaceMetrics.NUM_TRANSITIVE_DEPENDENCIES, InterfaceMetrics.COUPLING_BETWEEN_OBJECTS)) {
            assertEquals(metric.getId(), Map.of("p.Sized", 0.0), calculate(metric, files));
        }
        assertEquals(Map.of("p.Sized", 1.0), calculate(InterfaceMetrics.LEVEL_ORDER, files));
        assertEquals(Map.of("p.Sized", 1.0), calculate(InterfaceMetrics.ADJUSTED_LEVEL_ORDER, files));
    }

    public void testAnArrayUserKeepsItsOtherPackages() {
        final DependencyMap map = new DependencyMap();
        for (final PsiFile file : addClasses(
                "package p; public class A { int n(q.B[] a) { return a.length; } }",
                "package q; public class B {}")) {
            map.collect(file);
        }
        final PsiClass a = myFixture.findClass("p.A");

        assertEquals(Set.of("q"), Set.copyOf(map.calculatePackageDependencies(a).stream()
                .map(PsiPackage::getQualifiedName).toList()));
    }
}
