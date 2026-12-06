package stau.metro.metrics.modules;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ModuleDescriptorMetricsTest extends MetricTestCase {

    private static final String MODULE = "light_idea_test_case";

    private static final String FOUR_PACKAGES_EXPORTING_TWO = """
            module app {
                exports a;
                exports b to other.module;
            }
            """;

    private List<PsiFile> addFourPackages() {
        return new ArrayList<>(addClasses(
                "package a; public class A {}",
                "package b; public class B {}",
                "package c; public class C {}",
                "package d; public class D {}"));
    }

    private List<PsiFile> addFourPackagesAndDescriptor(String descriptor) {
        final List<PsiFile> files = addFourPackages();
        files.add(myFixture.addFileToProject("module-info.java", descriptor));
        return files;
    }

    private Double value(Metric metric, List<PsiFile> files) {
        final Map<String, Double> values = calculate(metric, files);
        assertTrue(values.toString(), values.size() <= 1);
        return values.get(MODULE);
    }

    public void testHalfOfThePackagesExported() {
        final List<PsiFile> files = addFourPackagesAndDescriptor(FOUR_PACKAGES_EXPORTING_TWO);

        assertEquals(2.0, value(ModuleMetrics.EXPORTED_PACKAGES, files));
        assertEquals(0.5, value(ModuleMetrics.EXPORTED_PACKAGES_RATIO, files));
    }

    public void testRequiresAreCountedAndTheTransitiveOnesApart() {
        final List<PsiFile> files = addFourPackagesAndDescriptor("""
                module app {
                    requires java.sql;
                    requires transitive java.logging;
                    requires static java.compiler;
                }
                """);

        assertEquals(3.0, value(ModuleMetrics.REQUIRES, files));
        assertEquals(1.0, value(ModuleMetrics.REQUIRES_TRANSITIVE, files));
    }

    public void testOpensUsesAndProvides() {
        final List<PsiFile> files = addFourPackagesAndDescriptor("""
                module app {
                    opens a;
                    opens b to some.framework;
                    opens c;
                    uses java.sql.Driver;
                    uses java.nio.file.spi.FileSystemProvider;
                    provides java.sql.Driver with a.A;
                }
                """);

        assertEquals(3.0, value(ModuleMetrics.OPENED_PACKAGES, files));
        assertEquals(2.0, value(ModuleMetrics.SERVICES_USED, files));
        assertEquals(1.0, value(ModuleMetrics.SERVICES_PROVIDED, files));
        assertEquals(0.0, value(ModuleMetrics.OPEN_MODULE, files));
    }

    public void testAnOpenModule() {
        final List<PsiFile> files = addFourPackagesAndDescriptor("open module app { exports a; }");

        assertEquals(1.0, value(ModuleMetrics.OPEN_MODULE, files));
        assertEquals(0.0, value(ModuleMetrics.OPENED_PACKAGES, files));
    }

    public void testADescriptorWithNoDirectivesGivesZeros() {
        final List<PsiFile> files = addFourPackagesAndDescriptor("module app { }");

        assertEquals(0.0, value(ModuleMetrics.REQUIRES, files));
        assertEquals(0.0, value(ModuleMetrics.EXPORTED_PACKAGES, files));
        assertEquals(0.0, value(ModuleMetrics.EXPORTED_PACKAGES_RATIO, files));
        assertEquals(0.0, value(ModuleMetrics.SERVICES_USED, files));
    }

    public void testAModuleWithoutADescriptorHasNoValues() {
        final List<PsiFile> files = addFourPackages();

        for (Metric metric : descriptorMetrics()) {
            assertNull(metric.getId(), value(metric, files));
        }
    }

    public void testTheDescriptorOfTheTestRootIsIgnored() {
        underTestRoot(() -> {
            final List<PsiFile> files = addFourPackages();
            files.add(myFixture.addFileToProject("tests/module-info.java", FOUR_PACKAGES_EXPORTING_TWO));

            for (Metric metric : descriptorMetrics()) {
                assertNull(metric.getId(), value(metric, files));
            }
        });
    }

    public void testTheDescriptorOfTheProductionRootCountsWhenThereIsAlsoOneInTests() {
        underTestRoot(() -> {
            final List<PsiFile> files = addFourPackagesAndDescriptor("module app { exports a; }");
            files.add(myFixture.addFileToProject("tests/module-info.java", """
                    open module app.test {
                        requires java.sql;
                        exports a;
                        exports b;
                        exports c;
                    }
                    """));

            assertEquals(1.0, value(ModuleMetrics.EXPORTED_PACKAGES, files));
            assertEquals(0.25, value(ModuleMetrics.EXPORTED_PACKAGES_RATIO, files));
            assertEquals(0.0, value(ModuleMetrics.OPEN_MODULE, files));
            assertEquals(0.0, value(ModuleMetrics.REQUIRES, files));
        });
    }

    public void testPackagesOfTheTestRootAreNotCountedAsPackagesOfTheModule() {
        underTestRoot(() -> {
            final List<PsiFile> files = addFourPackagesAndDescriptor("module app { exports a; }");
            files.add(myFixture.addFileToProject("tests/t/TTest.java", "package t; public class TTest {}"));

            assertEquals(0.25, value(ModuleMetrics.EXPORTED_PACKAGES_RATIO, files));
        });
    }

    public void testAnExportedPackageOutsideTheScopeDoesNotCount() {
        final List<PsiFile> measured = new ArrayList<>(addClasses("package api; public class Api {}"));
        addClasses("package spi; public class Spi {}");
        measured.add(myFixture.addFileToProject("module-info.java", "module app { exports api; exports spi; }"));

        assertEquals(1.0, value(ModuleMetrics.EXPORTED_PACKAGES_RATIO, measured));
        assertEquals(2.0, value(ModuleMetrics.EXPORTED_PACKAGES, measured));
    }

    public void testAnExportedPackageThatIsLeftOutOfTheRunDoesNotCount() {
        // gen is generated code, which the run leaves out by default: its file is not among the measured ones
        final List<PsiFile> files = new ArrayList<>(addClasses("package a; public class A {}",
                "package b; public class B {}"));
        addClasses("package gen; public class G {}");
        files.add(myFixture.addFileToProject("module-info.java", "module app { exports a; exports gen; }"));

        assertEquals(0.5, value(ModuleMetrics.EXPORTED_PACKAGES_RATIO, files));
    }

    private static List<Metric> descriptorMetrics() {
        return List.of(ModuleMetrics.REQUIRES, ModuleMetrics.REQUIRES_TRANSITIVE, ModuleMetrics.EXPORTED_PACKAGES,
                ModuleMetrics.EXPORTED_PACKAGES_RATIO, ModuleMetrics.OPENED_PACKAGES, ModuleMetrics.OPEN_MODULE,
                ModuleMetrics.SERVICES_USED, ModuleMetrics.SERVICES_PROVIDED);
    }
}
