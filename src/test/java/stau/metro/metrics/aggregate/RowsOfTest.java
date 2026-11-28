package stau.metro.metrics.aggregate;

import com.intellij.openapi.module.Module;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiPackage;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricDefinition;
import stau.metro.core.MetricLevel;
import stau.metro.testutil.MetricTestCase;

import java.util.Collection;
import java.util.List;

/** The rows an element belongs to, according to the level and the recursion of the metric. */
public class RowsOfTest extends MetricTestCase {

    static Metric metric(MetricLevel level, Aggregation aggregation, boolean recursive) {
        final MetricDefinition definition = MetricDefinition.define("Test", level, aggregation, m -> null);
        return recursive ? definition.recursive() : definition;
    }

    private static List<String> packageNames(Collection<?> rows) {
        return rows.stream().map(row -> ((PsiPackage) row).getQualifiedName()).toList();
    }

    public void testPackageMetricHasThePackageOfTheElement() {
        final PsiClass c = myFixture.addClass("package a.b; class C {}");
        assertEquals(List.of("a.b"),
                packageNames(RowsOf.of(metric(MetricLevel.PACKAGE, Aggregation.SUM, false), c)));
    }

    public void testRecursivePackageMetricHasThePackageAndItsAncestors() {
        final PsiClass c = myFixture.addClass("package a.b; class C {}");
        assertEquals(List.of("a.b", "a"),
                packageNames(RowsOf.of(metric(MetricLevel.PACKAGE, Aggregation.SUM, true), c)));
    }

    public void testModuleMetricHasTheModuleOfTheElement() {
        final PsiClass c = myFixture.addClass("package a; class C {}");
        final Collection<?> rows = RowsOf.of(metric(MetricLevel.MODULE, Aggregation.SUM, false), c);
        assertEquals(List.of(myFixture.getModule()), List.copyOf(rows));
        assertTrue(rows.iterator().next() instanceof Module);
    }

    public void testProjectMetricHasASingleRowForEveryElement() {
        final PsiClass c = myFixture.addClass("package a; class C {}");
        final Metric metric = metric(MetricLevel.PROJECT, Aggregation.SUM, false);
        assertEquals(1, RowsOf.of(metric, c).size());
        assertEquals(RowsOf.of(metric, c), RowsOf.of(metric, myFixture.addClass("package b; class D {}")));
    }

    public void testFileTypeMetricHasTheFileTypeOfTheElement() {
        final PsiClass c = myFixture.addClass("package a; class C {}");
        assertEquals(List.of(c.getContainingFile().getFileType()),
                List.copyOf(RowsOf.of(metric(MetricLevel.FILE_TYPE, Aggregation.SUM, false), c)));
    }

    public void testOtherLevelsAreRejected() {
        final PsiClass c = myFixture.addClass("package a; class C {}");
        for (final MetricLevel level : List.of(MetricLevel.METHOD, MetricLevel.CLASS, MetricLevel.INTERFACE)) {
            try {
                RowsOf.of(metric(level, Aggregation.SUM, false), c);
                fail(level.name());
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }
    }
}
