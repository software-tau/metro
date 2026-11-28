package stau.metro.metrics.dependency;

import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiPackage;
import com.intellij.pom.java.LanguageLevel;
import stau.metro.metrics.psi.ElementLocation;
import stau.metro.testutil.MetricTestCase;

import java.util.Set;

/// The class of arrays, what `array.length` and `array.clone()` resolve to, lies in no package: found on the
/// benchmark corpus, where it added the default package to the package dependencies of every class using arrays so.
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
