package stau.metro.run;

import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.testutil.PlainTestCase;

import java.util.List;

/// MTR-190: which elements of a snapshot a run of changed files measured the file of.
public class MeasuredFilesTest extends PlainTestCase {

    // The classes p.A and p.K and the interface p.I, in both runs
    private static MeasuredFiles measured() {
        final MetricsRun run = types();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.A.kept(int)", 1);
        return new MeasuredFiles(run, types());
    }

    private static MetricsRun types() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.A", 1);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.K", 1);
        run.getResults(MetricLevel.INTERFACE).postValue(InterfaceMetrics.COMMENT_RATIO, "p.I", 1);
        return run;
    }

    public void testTheElementsOfTheRunAreMeasured() {
        assertTrue(measured().covers(MetricLevel.METHOD, "p.A.kept(int)"));
        assertTrue(measured().covers(MetricLevel.CLASS, "p.A"));
    }

    public void testWhatIsGoneFromAMeasuredClassOrInterfaceWasInAMeasuredFile() {
        final MeasuredFiles measured = measured();
        assertTrue(measured.covers(MetricLevel.METHOD, "p.A.gone(java.util.List<p.A.Inner>)"));
        assertTrue(measured.covers(MetricLevel.CLASS, "p.A.Inner"));
        assertTrue(measured.covers(MetricLevel.CLASS, "p.A$1"));
        assertTrue(measured.covers(MetricLevel.METHOD, "p.A$1.run()"));
        assertTrue(measured.covers(MetricLevel.METHOD, "p.K.f()"));
        assertTrue(measured.covers(MetricLevel.METHOD, "p.I.m()"));
    }

    public void testWhatIsInAClassTheRunDidNotMeasureIsNot() {
        final MeasuredFiles measured = measured();
        assertFalse(measured.covers(MetricLevel.METHOD, "p.B.m()"));
        assertFalse(measured.covers(MetricLevel.CLASS, "p.Gone"));
        assertFalse(measured.covers(MetricLevel.CLASS, "p.AB"));
        assertFalse(measured.covers(MetricLevel.METHOD, "p.AB.m()"));
        // a parameter type is no class of the element
        assertFalse(measured.covers(MetricLevel.METHOD, "p.B.m(p.A.Inner)"));
        // a key qualified with its origin may be that of another element of the same name
        assertFalse(measured.covers(MetricLevel.METHOD, "p.A.clash() [app]"));
    }

    // An expect class of commonMain and its actual class of jvmMain share a name: the snapshot keeps them apart, and a
    // method only the actual class has may be in jvmMain, which a run of commonMain did not measure. So with a class
    // of the main and one of the test sources
    public void testAClassWhoseNameAnotherClassOfTheSnapshotSharesTellsNoFile() {
        final MetricsRun snapshot = new MetricsRun();
        snapshot.getResults(MetricLevel.CLASS).postValue(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.A [common]", 1);
        snapshot.getResults(MetricLevel.CLASS).postValue(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.A [jvm]", 1);
        snapshot.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.A.jvmOnly()", 1);
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.A", 1);

        final MeasuredFiles measured = new MeasuredFiles(run, snapshot);

        assertFalse(measured.covers(MetricLevel.METHOD, "p.A.jvmOnly()"));
        assertFalse(measured.covers(MetricLevel.CLASS, "p.A$1"));
        assertTrue(measured.covers(MetricLevel.CLASS, "p.A"));
    }

    // A snapshot compared with a run of part of the project has the plain key of the class of the run, and keeps the
    // one of the other module qualified: a method that only that one has is not gone from the run
    public void testAClassWithThePlainKeyAndAQualifiedNamesakeTellsNoFile() {
        final MetricsRun snapshot = types();
        snapshot.getResults(MetricLevel.CLASS).postValue(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.A [lib]", 1);
        snapshot.getResults(MetricLevel.INTERFACE).postValue(InterfaceMetrics.COMMENT_RATIO, "p.I [lib]", 1);

        for (MeasuredFiles measured : List.of(new MeasuredFiles(types(), snapshot),
                new MeasuredFiles(snapshot, types()))) {
            assertFalse(measured.covers(MetricLevel.METHOD, "p.A.onlyInLib()"));
            assertFalse(measured.covers(MetricLevel.METHOD, "p.I.onlyInLib()"));
            assertTrue(measured.covers(MetricLevel.CLASS, "p.A"));
            assertTrue(measured.covers(MetricLevel.METHOD, "p.K.gone()"));
        }
    }

    // Only a class or interface of both runs tells the file of an element of the snapshot
    public void testAClassOnlyTheRunHasTellsNoFile() {
        final MetricsRun run = types();
        assertFalse(new MeasuredFiles(run, new MetricsRun()).covers(MetricLevel.METHOD, "p.A.gone()"));
    }

    // MTR-192: the other way round, a partial snapshot and a run compared with it: the elements of the run that the
    // snapshot does not have are in a file it measured only if a class or interface of both runs has them
    public void testTheFilesAPartialSnapshotMeasuredAmongTheElementsOfARun() {
        final MetricsRun snapshot = types();
        snapshot.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.A.kept(int)", 1);
        final MetricsRun run = types();
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.B", 1);

        final MeasuredFiles measured = new MeasuredFiles(snapshot, run);

        assertTrue(measured.covers(MetricLevel.METHOD, "p.A.kept(int)"));
        assertTrue(measured.covers(MetricLevel.METHOD, "p.A.added()"));
        assertTrue(measured.covers(MetricLevel.CLASS, "p.A.Inner"));
        assertTrue(measured.covers(MetricLevel.METHOD, "p.I.added()"));
        assertFalse(measured.covers(MetricLevel.CLASS, "p.B"));
        assertFalse(measured.covers(MetricLevel.METHOD, "p.B.untouched()"));
    }

    // MTR-192: a package, a module or a file type that the partial run does not have is one of whose files it measured
    // none, though it covers every aggregate
    public void testOnlyTheAggregatesOfThePartialRunHaveAMeasuredFile() {
        final MetricsRun snapshot = types();
        snapshot.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "p", 0);
        final MeasuredFiles measured = new MeasuredFiles(snapshot, types());

        assertTrue(measured.measuredFileOf(MetricLevel.PACKAGE, "p"));
        assertFalse(measured.measuredFileOf(MetricLevel.PACKAGE, "q"));
        assertTrue(measured.covers(MetricLevel.PACKAGE, "q"));
        assertTrue(measured.measuredFileOf(MetricLevel.METHOD, "p.A.added()"));
        assertFalse(measured.measuredFileOf(MetricLevel.METHOD, "p.B.m()"));
    }

    public void testEveryAggregateIsCovered() {
        assertTrue(measured().covers(MetricLevel.PACKAGE, "q"));
    }
}
