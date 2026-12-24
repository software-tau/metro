package stau.metro.run;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiJavaFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class MetricsResultTest extends BasePlatformTestCase {

    private static MetricInstance instance(Metric metric, Double lower, Double upper) {
        final MetricInstance instance = new MetricInstance(metric);
        instance.setEnabled(true);
        if (lower != null) {
            instance.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(lower));
        }
        if (upper != null) {
            instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(upper));
        }
        return instance;
    }

    private static MetricsProfile profile(MetricInstance... instances) {
        return new MetricsProfile("test", List.of(instances));
    }

    @SuppressWarnings("StringOperationCanBeSimplified")
    public void testEveryMetricOfAnElementSharesOneKey() {
        final MetricsResult results = new MetricsResult();
        final String first = new String("A.m()");

        results.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, first, 1.0);
        results.postValue(MethodMetrics.LINES_OF_CODE, new String("A.m()"), 2.0);

        assertSame(first, results.canonicalKey(new String("A.m()")));
        assertSame(first, results.getMeasuredObjects()[0]);
        assertEquals(2.0, results.getValueForMetric(MethodMetrics.LINES_OF_CODE, "A.m()"));
    }

    private static RowOrigin origin(String module) {
        return new RowOrigin("temp:///" + module + "/p/A.java", module, "src", "p/A.java");
    }

    public void testAnElementOfTheSameOriginKeepsThePlainKey() {
        final MetricsResult results = new MetricsResult();

        assertEquals("p.A", results.keyFor("p.A", origin("app")));
        assertEquals("p.A", results.keyFor("p.A", origin("app")));
        assertEquals("p.A", results.keyFor("p.A", null));
    }

    public void testASecondOriginQualifiesBothRows() {
        final MetricsResult results = new MetricsResult();
        final Metric loc = ClassMetrics.LINES_OF_CODE;
        results.postValue(loc, results.keyFor("p.A", origin("app")), 10.0);
        results.postValue(loc, results.keyFor("p.B", origin("app")), 5.0);

        final String lib = results.keyFor("p.A", origin("lib"));
        results.postValue(loc, lib, 20.0);

        assertEquals("p.A [lib]", lib);
        assertEquals(List.of("p.A [app]", "p.A [lib]", "p.B"), List.of(results.getMeasuredObjects()));
        assertEquals(10.0, results.getValueForMetric(loc, "p.A [app]"));
        assertEquals(20.0, results.getValueForMetric(loc, "p.A [lib]"));
        assertNull(results.getValueForMetric(loc, "p.A"));
        // later values of each element go to its own row; one whose origin is unknown goes to the first
        assertEquals("p.A [app]", results.keyFor("p.A", origin("app")));
        assertEquals("p.A [lib]", results.keyFor("p.A", origin("lib")));
        assertEquals("p.A [app]", results.keyFor("p.A", null));
    }

    public void testAThirdOriginInAModuleAlreadySeenRenamesItsRow() {
        final MetricsResult results = new MetricsResult();
        final Metric loc = ClassMetrics.LINES_OF_CODE;
        final RowOrigin main = new RowOrigin("temp:///app/main/p/A.java", "app", "main", "p/A.java");
        final RowOrigin test = new RowOrigin("temp:///app/test/p/A.java", "app", "test", "p/A.java");
        results.postValue(loc, results.keyFor("p.A", main), 1.0);
        results.postValue(loc, results.keyFor("p.A", origin("lib")), 2.0);

        results.postValue(loc, results.keyFor("p.A", test), 3.0);

        assertEquals(List.of("p.A [app, main]", "p.A [app, test]", "p.A [lib]"),
                List.of(results.getMeasuredObjects()));
        assertEquals(1.0, results.getValueForMetric(loc, "p.A [app, main]"));
        assertEquals(3.0, results.getValueForMetric(loc, "p.A [app, test]"));
        assertEquals(2.0, results.getValueForMetric(loc, "p.A [lib]"));
    }

    @SafeVarargs
    private static List<String> aligned(MetricsResult results, List<String>... references) {
        final List<Set<String>> keys = new ArrayList<>();
        for (List<String> reference : references) {
            keys.add(Set.copyOf(reference));
        }
        results.alignKeys(keys);
        return List.of(results.getMeasuredObjects());
    }

    private static MetricsResult measured(RowOrigin... origins) {
        final MetricsResult results = new MetricsResult();
        double value = 1.0;
        for (RowOrigin origin : origins) {
            results.postValue(ClassMetrics.LINES_OF_CODE, results.keyFor("p.A", origin), value++);
        }
        return results;
    }

    // A run of some files measures one of two elements of the same name: it takes the key that tells them apart
    public void testAnElementTakesTheKeyItHasInAReference() {
        final MetricsResult results = measured(origin("app"));
        assertEquals(List.of("p.A [app]"), aligned(results, List.of("p.A [app]", "p.A [lib]")));
        assertEquals(1.0, results.getValueForMetric(ClassMetrics.LINES_OF_CODE, "p.A [app]"));

        assertEquals("by the source root", List.of("p.A [app, src]"),
                aligned(measured(origin("app")), List.of("p.A [app, src]", "p.A [app, test]")));
        assertEquals("a qualified key too", List.of("p.A [app, src]", "p.A [lib]"),
                aligned(measured(origin("app"), origin("lib")),
                        List.of("p.A [app, src]", "p.A [app, test]", "p.A [lib]")));
    }

    public void testAnElementKeepsItsKeyWhenNoReferenceTellsAnother() {
        assertEquals(List.of("p.A"), aligned(measured(origin("app"))));
        assertEquals("the key as it is", List.of("p.A"), aligned(measured(origin("app")), List.of("p.A")));
        assertEquals("only others of the name", List.of("p.A"),
                aligned(measured(origin("app")), List.of("p.A [core]", "p.A [lib]")));
        assertEquals("the first reference goes first", List.of("p.A"),
                aligned(measured(origin("app")), List.of("p.A"), List.of("p.A [app]", "p.A [lib]")));
        assertEquals("the second one decides when the first has none", List.of("p.A [app]"),
                aligned(measured(origin("app")), List.of("p.B"), List.of("p.A [app]", "p.A [lib]")));
        // one of the two is new, and it cannot be told which
        final RowOrigin test = new RowOrigin("temp:///app/test/p/A.java", "app", "test", "p/A.java");
        assertEquals(List.of("p.A [app, src]", "p.A [app, test]"),
                aligned(measured(origin("app"), test), List.of("p.A [app]", "p.A [lib]")));
    }

    // The first one is the key of the row, whichever it has
    public void testThePossibleKeysOfARow() {
        final List<String> qualified = List.of("p.A [app]", "p.A [app, src]", "p.A [app, src, p/A.java]");
        final MetricsResult results = measured(origin("app"));
        results.postValue(ClassMetrics.LINES_OF_CODE, "p.B", 1.0);
        assertEquals("p.A", results.possibleKeys("p.A").getFirst());
        assertEquals(qualified, results.possibleKeys("p.A").subList(1, 4));
        assertEquals("not known where it is", List.of("p.B"), results.possibleKeys("p.B"));
        assertEquals("no such row", List.of("p.A [lib]"), results.possibleKeys("p.A [lib]"));

        aligned(results, List.of("p.A [app, src]"));
        assertEquals("a row with the key of a reference",
                List.of("p.A [app, src]", "p.A", "p.A [app]", "p.A [app, src, p/A.java]"),
                results.possibleKeys("p.A [app, src]"));
        assertEquals("the key it had is of no row now", List.of("p.A"), results.possibleKeys("p.A"));
        assertEquals("a copy knows it too", results.possibleKeys("p.A [app, src]"),
                results.withMetrics(metric -> true).possibleKeys("p.A [app, src]"));
    }

    // What both could be called is of neither
    public void testThePossibleKeysOfRowsWithTheSameName() {
        assertEquals(List.of("p.A [app]", "p.A [app, src]", "p.A [app, src, p/A.java]"),
                measured(origin("app"), origin("lib")).possibleKeys("p.A [app]"));
        final RowOrigin test = new RowOrigin("temp:///app/test/p/A.java", "app", "test", "p/A.java");
        assertEquals(List.of("p.A [app, test]", "p.A [app, test, p/A.java]"),
                measured(origin("app"), test).possibleKeys("p.A [app, test]"));
    }

    // A snapshot compared with a run of some files takes the keys of the run, for the elements of both
    public void testASnapshotTakesTheKeysOfTheRunItIsComparedWith() {
        final Metric loc = ClassMetrics.LINES_OF_CODE;
        final MetricsResult snapshot = measured(origin("app"), origin("lib"));

        final MetricsResult compared = snapshot.withKeysOf(measured(origin("lib")));

        assertEquals(List.of("p.A", "p.A [app]"), List.of(compared.getMeasuredObjects()));
        assertEquals("the value of its own module", 2.0, compared.getValueForMetric(loc, "p.A"));
        assertEquals("a copy", List.of("p.A [app]", "p.A [lib]"), List.of(snapshot.getMeasuredObjects()));

        // the other way round: the run took the key of an acceptance, and the snapshot has the plain one
        final MetricsResult run = measured(origin("app"));
        aligned(run, List.of("p.A [app]"));
        assertEquals(List.of("p.A [app]"),
                List.of(measured(origin("app")).withKeysOf(run).getMeasuredObjects()));
        assertSame("nothing to rename", snapshot, snapshot.withKeysOf(snapshot));
        assertSame("not the class of another module", snapshot, snapshot.withKeysOf(measured(origin("core"))));
    }

    public void testANameThatTheOtherResultHasSeveralElementsOfIsNotCompared() {
        final MetricsResult partial = measured(origin("app"));
        partial.postValue(ClassMetrics.LINES_OF_CODE, "p.B", 1.0);

        assertEquals(List.of("p.B"), List.of(partial.withoutNamesSharedIn(measured(origin("app"), origin("lib")))
                .getMeasuredObjects()));
        assertSame(partial, partial.withoutNamesSharedIn(measured(origin("app"))));
    }

    // A copy with fewer metrics, as a run makes when it drops the values of a metric that failed, keeps the origins of
    // the keys: an element recorded later gets the key it would have got in the original
    public void testACopyWithFewerMetricsKeepsTheOriginsOfTheKeys() {
        final MetricsResult results = new MetricsResult();
        final Metric loc = ClassMetrics.LINES_OF_CODE;
        final Metric dropped = ClassMetrics.NUM_OPERATIONS_ADDED;
        results.postValue(loc, results.keyFor("p.A", origin("app")), 1.0);
        results.postValue(loc, results.keyFor("p.A", origin("lib")), 2.0);
        results.postValue(dropped, results.keyFor("p.B", origin("app")), 3.0);

        final MetricsResult copy = results.withMetrics(metric -> !metric.equals(dropped));

        assertEquals(List.of("p.A [app]", "p.A [lib]"), List.of(copy.getMeasuredObjects()));
        assertEquals("p.A [lib]", copy.keyFor("p.A", origin("lib")));
        assertEquals("p.A [app]", copy.keyFor("p.A", null));
        // the row of p.B is gone, but not where its element is declared
        assertEquals("p.B", copy.keyFor("p.B", origin("app")));
        assertEquals("p.B [lib]", copy.keyFor("p.B", origin("lib")));
        // what the copy learns later does not reach the original, which still knows p.B of app only
        assertEquals("p.B [lib]", results.keyFor("p.B", origin("lib")));
    }

    // A clash that the copy changes, renaming the rows it already had, stays as it was in the original
    public void testACopyWithFewerMetricsHasClashesOfItsOwn() {
        final MetricsResult results = new MetricsResult();
        final Metric loc = ClassMetrics.LINES_OF_CODE;
        results.postValue(loc, results.keyFor("p.A", origin("app")), 1.0);
        results.postValue(loc, results.keyFor("p.A", origin("lib")), 2.0);
        final MetricsResult copy = results.withMetrics(metric -> true);

        // a second source root of app: the module no longer tells the two of app apart
        final RowOrigin appTests = new RowOrigin("temp:///app/tests/p/A.java", "app", "tests", "p/A.java");
        assertEquals("p.A [app, tests]", copy.keyFor("p.A", appTests));

        assertEquals(List.of("p.A [app, src]", "p.A [lib]"), List.of(copy.getMeasuredObjects()));
        assertEquals(List.of("p.A [app]", "p.A [lib]"), List.of(results.getMeasuredObjects()));
        assertEquals("p.A [app]", results.keyFor("p.A", origin("app")));
        assertEquals("p.A [lib]", results.keyFor("p.A", origin("lib")));
        assertEquals("p.A [app]", results.keyFor("p.A", null));
        assertEquals(List.of("p.A [app]", "p.A [lib]"), List.of(results.getMeasuredObjects()));
    }

    public void testARenamedRowKeepsItsElementAndItsOtherMetrics() {
        final PsiClass aClass = ((PsiJavaFile) myFixture.addFileToProject("p/A.java", "package p; class A { }"))
                .getClasses()[0];
        final MetricsResult results = new MetricsResult();
        final String app = results.keyFor("p.A", origin("app"));
        results.postValue(ClassMetrics.LINES_OF_CODE, app, 1.0);
        results.postValue(ClassMetrics.NUM_OPERATIONS_ADDED, app, 4.0);
        results.setElementForMeasuredObject(app, aClass);

        results.keyFor("p.A", origin("lib"));

        assertEquals(4.0, results.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, "p.A [app]"));
        assertSame(aClass, results.getElementForMeasuredObject("p.A [app]"));
        assertNull(results.getElementForMeasuredObject("p.A"));
        // nothing was posted for lib yet
        assertEquals(List.of("p.A [app]"), List.of(results.getMeasuredObjects()));
    }

    public void testMissingValueDoesNotRaiseWarning() {
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricsResult result = new MetricsResult();
        result.postValue(loc, "x", 10.0);
        result.postValue(cc, "y", 1.0);

        assertFalse(result.hasWarnings(profile(instance(loc, 5.0, null), instance(cc, null, null))));
    }

    public void testMetricDisabledAfterTheRunStillRaisesWarning() {
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final MetricsResult result = new MetricsResult();
        result.postValue(loc, "x", 10.0);
        final MetricInstance disabled = instance(loc, null, 5.0);
        disabled.setEnabled(false);
        final MetricsProfile profile = profile(disabled);

        // the run is a snapshot: disabling the metric afterwards does not change what it measured
        assertTrue(result.hasWarnings(profile));
        assertEquals(1, result.filterRowsWithoutWarnings(profile).getMeasuredObjects().length);
    }

    public void testRatioThresholdsArePercentages() {
        final MetricDefinition ratio = ClassMetrics.PERCENT_METHODS_JAVADOCED;
        final MetricsProfile profile = profile(instance(ratio, null, 50.0));
        final MetricsResult above = new MetricsResult();
        above.postValue(ratio, "A", 3.0, 5.0);
        final MetricsResult below = new MetricsResult();
        below.postValue(ratio, "A", 2.0, 5.0);

        assertTrue(above.hasWarnings(profile));
        assertFalse(below.hasWarnings(profile));
        assertEquals(1, above.filterRowsWithoutWarnings(profile).getMeasuredObjects().length);
        assertEquals(0, below.filterRowsWithoutWarnings(profile).getMeasuredObjects().length);
    }

    public void testFilteredRowsDoNotGetInventedValues() {
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricsResult result = new MetricsResult();
        result.postValue(loc, "x", 10.0);
        result.postValue(cc, "y", 1.0);

        final MetricsResult filtered =
                result.filterRowsWithoutWarnings(profile(instance(loc, null, 5.0), instance(cc, null, null)));

        assertEquals(10.0, filtered.getValueForMetric(loc, "x"));
        assertNull(filtered.getValueForMetric(cc, "x"));
    }

    public void testCatalogThresholdsApplyWithoutProfileLimits() {
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricsResult result = new MetricsResult();
        result.postValue(cc, "complex", 12.0);
        result.postValue(cc, "simple", 2.0);
        final MetricsProfile profile = profile(instance(cc, null, null));

        assertTrue(result.hasWarnings(profile));
        assertEquals(List.of("complex"), List.of(result.filterRowsWithoutWarnings(profile).getMeasuredObjects()));
    }

    public void testAggregatesOfMetricWithoutValuesAreNull() {
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final MetricsResult result = new MetricsResult();

        assertNull(result.getMinimumForMetric(loc));
        assertNull(result.getMaximumForMetric(loc));
        assertNull(result.getTotalForMetric(loc));
        assertNull(result.getAverageForMetric(loc));
    }

    // The rows of com.acme and com include those of com.acme.app and com.acme.lib: adding them up would count the same
    // lines three times, and an average would weigh each file by the depth of its package
    public void testARecursiveMetricHasNoTotalNorAverage() {
        final MetricsResult result = new MetricsResult();
        result.postValue(PackageMetrics.LINES_OF_CODE, "com.acme.app", 60.0);
        result.postValue(PackageMetrics.LINES_OF_CODE, "com.acme.lib", 40.0);
        result.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com", 100.0);
        result.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme", 100.0);
        result.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme.app", 60.0);
        result.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme.lib", 40.0);
        result.postValue(PackageMetrics.COMMENT_RATIO, "com.acme.app", 6.0, 60.0);
        result.postValue(PackageMetrics.COMMENT_RATIO, "com.acme.lib", 10.0, 40.0);
        result.postValue(PackageMetrics.COMMENT_RATIO_RECURSIVE, "com.acme", 16.0, 100.0);
        result.postValue(PackageMetrics.COMMENT_RATIO_RECURSIVE, "com.acme.app", 6.0, 60.0);
        result.postValue(PackageMetrics.COMMENT_RATIO_RECURSIVE, "com.acme.lib", 10.0, 40.0);

        assertEquals(100.0, result.getTotalForMetric(PackageMetrics.LINES_OF_CODE));
        assertEquals(50.0, result.getAverageForMetric(PackageMetrics.LINES_OF_CODE));
        assertEquals(0.16, result.getAverageForMetric(PackageMetrics.COMMENT_RATIO));
        for (Metric recursive : List.of(PackageMetrics.LINES_OF_CODE_RECURSIVE,
                PackageMetrics.COMMENT_RATIO_RECURSIVE)) {
            assertNull(recursive.getId(), result.getTotalForMetric(recursive));
            assertNull(recursive.getId(), result.getAverageForMetric(recursive));
        }
        // the values of the rows and their extremes stay
        assertEquals(100.0, result.getMaximumForMetric(PackageMetrics.LINES_OF_CODE_RECURSIVE));
        assertEquals(40.0, result.getMinimumForMetric(PackageMetrics.LINES_OF_CODE_RECURSIVE));
    }

    // 0.1 + 0.2 + 0.3 and 0.3 + 0.2 + 0.1 differ in the last bit: a run posts its values in the order the code is
    // traversed, and a snapshot gives them back in the order of the rows
    public void testTheSumsDoNotDependOnTheOrderTheValuesArrived() {
        final Metric average = ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY;
        final Metric ratio = ClassMetrics.PERCENT_METHODS_JAVADOCED;
        final MetricsResult inOrder = new MetricsResult();
        final MetricsResult reversed = new MetricsResult();
        final List<String> elements = List.of("A", "B", "C");
        final List<Double> values = List.of(0.1, 0.2, 0.3);
        for (int i = 0; i < elements.size(); i++) {
            inOrder.postValue(average, elements.get(i), values.get(i));
            inOrder.postValue(ratio, elements.get(i), values.get(i), 1.0);
            final int last = elements.size() - 1 - i;
            reversed.postValue(average, elements.get(last), values.get(last));
            reversed.postValue(ratio, elements.get(last), values.get(last), 1.0);
        }

        assertEquals(elements, List.copyOf(reversed.getValuesByElement(average).keySet()));
        assertEquals(inOrder.getAverageForMetric(average), reversed.getAverageForMetric(average));
        assertEquals(inOrder.getAverageForMetric(ratio), reversed.getAverageForMetric(ratio));
    }

    public void testRatioWithoutDenominatorHasNoValueAndNoWarning() {
        final MetricDefinition ratio = ClassMetrics.PERCENT_METHODS_JAVADOCED;
        final MetricsResult result = new MetricsResult();
        result.postValue(ratio, "Marker", 0.0, 0.0);
        result.postValue(ratio, "Documented", 3.0, 5.0);

        assertNull(result.getValueForMetric(ratio, "Marker"));
        assertEquals(0.6, result.getMinimumForMetric(ratio));
        assertEquals(0.6, result.getMaximumForMetric(ratio));
        assertEquals(0.6, result.getAverageForMetric(ratio));
        assertEquals(2, result.getMeasuredObjects().length);
        // Warn below 50%: the marker has nothing to document, so it is not a warning
        assertFalse(result.hasWarnings(profile(instance(ratio, 50.0, null))));
    }

    public void testFilteredRowsKeepTheirFractions() {
        final MetricDefinition ratio = ClassMetrics.PERCENT_METHODS_JAVADOCED;
        final MetricsResult result = new MetricsResult();
        result.postValue(ratio, "A", 3.0, 5.0);
        result.postValue(ratio, "B", 1.0, 1.0);
        // Warn above 50%: both rows stay
        final MetricsProfile profile = profile(instance(ratio, null, 50.0));

        final MetricsResult filtered = result.filterRowsWithoutWarnings(profile);

        assertEquals(2, filtered.getMeasuredObjects().length);
        // The average is the ratio of the sums, not the mean of the ratios
        assertEquals(4.0 / 6.0, filtered.getAverageForMetric(ratio));
        assertEquals(result.getAverageForMetric(ratio), filtered.getAverageForMetric(ratio));
    }

    public void testTheValuesOfAMetricByElementLeaveOutTheRatiosOfNothing() {
        final MetricsResult result = new MetricsResult();
        result.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "B.m()", 7.0);
        result.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m()", 3.0);
        result.postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 10.0);
        result.postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 0.0, 0.0);

        assertEquals(java.util.Map.of("A.m()", 3.0, "B.m()", 7.0),
                result.getValuesByElement(MethodMetrics.CYCLOMATIC_COMPLEXITY));
        assertTrue(result.getValuesByElement(ClassMetrics.PERCENT_METHODS_JAVADOCED).isEmpty());
        assertTrue(result.getValuesByElement(MethodMetrics.NUM_PARAMETERS).isEmpty());
    }

    // MTR-89: "only warnings" leaves out a row whose every warning is accepted, and keeps one that got worse
    public void testAcceptedWarningsAreFilteredOut() {
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final MetricsResult result = new MetricsResult();
        result.postValue(cc, "accepted", 12.0);
        result.postValue(cc, "worse", 15.0);
        result.postValue(cc, "partly", 12.0);
        result.postValue(loc, "partly", 10.0);
        result.postValue(cc, "new", 11.0);
        final MetricsProfile profile = profile(instance(cc, null, null), instance(loc, null, 5.0));
        final Acceptances acceptances = Acceptances.of(List.of(
                new Acceptance(cc, "accepted", 12.0, null),
                new Acceptance(cc, "worse", 14.0, null),
                new Acceptance(cc, "partly", 12.0, null)));

        assertEquals(List.of("new", "partly", "worse"),
                List.of(result.filterRowsWithoutWarnings(profile, null, acceptances).getMeasuredObjects()));
        assertEquals(4, result.filterRowsWithoutWarnings(profile, null, Acceptances.NONE).getMeasuredObjects().length);

        // a warning of the snapshot compared with is judged the same way
        final MetricsResult snapshot = new MetricsResult();
        snapshot.postValue(cc, "accepted", 12.0);
        final MetricsResult now = new MetricsResult();
        now.postValue(cc, "accepted", 3.0);
        assertEquals(0, now.filterRowsWithoutWarnings(profile, snapshot, acceptances).getMeasuredObjects().length);
        assertEquals(1, now.filterRowsWithoutWarnings(profile, snapshot).getMeasuredObjects().length);
    }
}
