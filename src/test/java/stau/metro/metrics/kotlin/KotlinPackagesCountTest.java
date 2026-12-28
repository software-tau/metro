package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;

/// `project.packages` counts the packages with classes of the Kotlin files as well as those of the Java ones.
public class KotlinPackagesCountTest extends MetricTestCase {

    private double packages(List<PsiFile> files) {
        return calculate(ProjectMetrics.NUM_PACKAGES, files).get("project");
    }

    private int packageRows(List<PsiFile> files) {
        return calculate(PackageMetrics.LINES_OF_CODE, files).size();
    }

    public void testAKotlinOnlyProjectCountsItsPackages() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("a/A.kt", "package a\nclass A\n"),
                myFixture.addFileToProject("b/B.kt", "package b\nfun f() = 1\n"));
        assertEquals(2.0, packages(files));
        assertEquals(2, packageRows(files));
    }

    public void testAPackageWithOnlyKotlinCountsInAMixedProject() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("a/A.java", "package a;\npublic class A {}\n"),
                myFixture.addFileToProject("b/B.kt", "package b\nclass B\n"),
                myFixture.addFileToProject("a/C.kt", "package a\nclass C\n"));
        assertEquals(2.0, packages(files));
        assertEquals(2, packageRows(files));
    }

    public void testJavaPackagesStillCount() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("a/A.java", "package a;\npublic class A {}\n"),
                myFixture.addFileToProject("b/B.java", "package b;\npublic class B {}\n"));
        assertEquals(2.0, packages(files));
        assertEquals(2, packageRows(files));
    }

    // it has a row with its lines, but no class to count
    public void testAPackageWithOnlyTypeAliasesDoesNotCount() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("a/A.kt", "package a\nclass A\n"),
                myFixture.addFileToProject("t/T.kt", "package t\ntypealias Names = List<String>\n"));
        assertEquals(1.0, packages(files));
        assertEquals(2, packageRows(files));
    }

    public void testAScriptThatIsNotMeasuredDoesNotCount() {
        KotlinFixtures.measure(getTestRootDisposable(), false, false, false);
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("a/A.kt", "package a\nclass A\n"),
                myFixture.addFileToProject("build.gradle.kts", "val answer = 42\n"),
                myFixture.addFileToProject("s/tool.main.kts", "package s\nprintln(1)\n"));
        assertEquals(1.0, packages(files));
    }
}
