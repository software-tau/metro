package stau.metro.metrics.packages;

import com.intellij.psi.PsiFile;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// A file whose `package` statement does not match its directory (which `javac` accepts) counts in the package it
/// declares, so the package rows still add up to the module row.
public class MismatchedPackageTest extends MetricTestCase {

    private List<PsiFile> addFiles() {
        return List.of(
                myFixture.addFileToProject("com/foo/Bar.java",
                        "package com.foo.typo;\npublic class Bar {\n    void m() {\n    }\n}\n"),
                myFixture.addFileToProject("com/foo/Baz.java",
                        "package com.foo;\npublic class Baz {\n}\n"));
    }

    public void testFileCountsInThePackageItDeclares() {
        final Map<String, Double> values = calculate(PackageMetrics.LINES_OF_CODE, addFiles());

        assertEquals(5.0, values.get("com.foo.typo"));
        assertEquals(3.0, values.get("com.foo"));
    }

    public void testRecursivePackageRowsIncludeTheDeclaredPackage() {
        final Map<String, Double> values = calculate(PackageMetrics.LINES_OF_CODE_RECURSIVE, addFiles());

        assertEquals(5.0, values.get("com.foo.typo"));
        assertEquals(8.0, values.get("com.foo"));
        assertEquals(8.0, values.get("com"));
    }

    public void testPackageRowsAddUpToTheModuleRow() {
        final List<PsiFile> files = addFiles();
        final double packages = calculate(PackageMetrics.LINES_OF_CODE, files).values().stream()
                .mapToDouble(Double::doubleValue).sum();
        final Map<String, Double> module = calculate(ModuleMetrics.LINES_OF_CODE, files);

        assertEquals(module.values().iterator().next(), packages, 1e-9);
        assertEquals(8.0, packages, 1e-9);
    }
}
