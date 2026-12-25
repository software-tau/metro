package stau.metro.cli;

import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.PlainTestCase;
import stau.metro.testutil.TestMetric;
import stau.metro.thresholds.Severity;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class QualityGateTest extends PlainTestCase {

    // Catalog thresholds (above): v(G) warning 10 / error 20; NBD warning 3 / error 5
    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric NESTING = MethodMetrics.NESTING_DEPTH;
    private static final Metric OUTSIDE_CATALOG = TestMetric.outsideCatalog(MetricLevel.METHOD);

    private static MetricsProfile profile(Metric... metrics) {
        final List<MetricInstance> instances = new ArrayList<>();
        for (Metric metric : metrics) {
            instances.add(new MetricInstance(metric));
        }
        return new MetricsProfile("gate", instances);
    }

    private static void post(MetricsRun run, Metric metric, String element, double value) {
        run.getResults(metric.getLevel()).postValue(metric, element, value);
    }

    private static List<String> failing(QualityGate.Verdict verdict) {
        return verdict.failures().stream().map(QualityGate.Failure::element).toList();
    }

    // MTR-162: a run of the files changed since a reference gives a package the value of those files only
    public void testAPartialRunJudgesNoAggregate() {
        final Metric cycles = PackageMetrics.NUM_CYCLIC_DEPENDENCIES;
        final MetricsRun run = new MetricsRun();
        post(run, cycles, "demo", 1);
        post(run, CC, "A.m()", 25);

        final QualityGate.Verdict whole = QualityGate.judge(run, null, profile(CC, cycles), false, Acceptances.NONE);
        assertEquals(List.of("A.m()", "demo"), failing(whole).stream().sorted().toList());

        final QualityGate.Verdict partial =
                QualityGate.judge(run, null, profile(CC, cycles), false, Acceptances.NONE, true);
        assertEquals(List.of("A.m()"), failing(partial));
        assertEquals(ExitCode.THRESHOLD_EXCEEDED, partial.exitCode());

        final MetricsRun onlyPackages = new MetricsRun();
        post(onlyPackages, cycles, "demo", 1);
        assertEquals(ExitCode.OK,
                QualityGate.judge(onlyPackages, null, profile(cycles), true, Acceptances.NONE, true).exitCode());
    }

    // MTR-190: a baseline of the files changed since a reference has the value of those files for a package: a whole run
    // does not judge the package against it; a method is judged as with any baseline
    public void testABaselineOfChangedFilesJudgesNoAggregate() {
        final Metric cycles = PackageMetrics.NUM_CYCLIC_DEPENDENCIES;
        final MetricsRun baseline = new MetricsRun();
        post(baseline, cycles, "demo", 0);
        post(baseline, CC, "A.m()", 5);
        final MetricsRun run = new MetricsRun();
        post(run, cycles, "demo", 1);
        post(run, CC, "A.m()", 25);

        assertEquals(List.of("A.m()", "demo"), failing(QualityGate.judge(run, baseline, profile(CC, cycles), false,
                Acceptances.NONE)).stream().sorted().toList());
        baseline.setScopeKey("changed:main:project");
        final QualityGate.Verdict verdict = QualityGate.judge(run, baseline, profile(CC, cycles), false,
                Acceptances.NONE);
        assertEquals(List.of("A.m()"), failing(verdict));
        assertEquals(ExitCode.WORSE_THAN_BASELINE, verdict.exitCode());
    }

    // MTR-192: a baseline of the files changed since a reference has no value of a method of another file, which it
    // did not measure: the method is judged as without a baseline, by the thresholds alone, and it fails as a value
    // beyond them, not as one worse than the baseline. A method new in a class the baseline measured is new code,
    // which fails as worse than the baseline; so does one of another file that got worse than in the baseline
    public void testABaselineOfChangedFilesJudgesTheFilesItDidNotMeasureByTheThresholdsAlone() {
        final Metric wmc = ClassMetrics.WEIGHTED_METHOD_COMPLEXITY;
        final MetricsRun baseline = new MetricsRun();
        baseline.setScopeKey("changed:main:project");
        post(baseline, wmc, "p.A", 1);
        post(baseline, CC, "p.A.m()", 5);
        final MetricsRun run = new MetricsRun();
        post(run, wmc, "p.A", 1);
        post(run, CC, "p.A.m()", 5);
        post(run, wmc, "p.B", 1);
        post(run, CC, "p.B.untouched()", 25);
        post(run, CC, "p.B.warned()", 12);

        final QualityGate.Verdict errors = QualityGate.judge(run, baseline, profile(CC, wmc), false,
                Acceptances.NONE);
        assertEquals(List.of("p.B.untouched()"), failing(errors));
        assertFalse(errors.failures().get(0).compared());
        assertEquals(Severity.NONE, errors.failures().get(0).baseline());
        assertEquals(ExitCode.THRESHOLD_EXCEEDED, errors.exitCode());
        final QualityGate.Verdict warnings = QualityGate.judge(run, baseline, profile(CC, wmc), true,
                Acceptances.NONE);
        assertEquals(List.of("p.B.untouched()", "p.B.warned()"), failing(warnings));
        assertEquals(ExitCode.THRESHOLD_EXCEEDED, warnings.exitCode());
        // as strict as without a baseline
        assertEquals(failing(QualityGate.judge(run, null, profile(CC, wmc), true, Acceptances.NONE)),
                failing(warnings));

        post(run, CC, "p.A.added()", 25);
        final QualityGate.Verdict added = QualityGate.judge(run, baseline, profile(CC, wmc), false,
                Acceptances.NONE);
        assertEquals(List.of("p.A.added()", "p.B.untouched()"), failing(added).stream().sorted().toList());
        assertEquals(List.of("p.A.added()"), added.failures().stream().filter(QualityGate.Failure::compared)
                .map(QualityGate.Failure::element).toList());
        assertEquals(ExitCode.WORSE_THAN_BASELINE, added.exitCode());

        // a value of the baseline is compared, in any file
        final MetricsRun worse = new MetricsRun();
        post(worse, CC, "p.C.m()", 25);
        post(baseline, CC, "p.C.m()", 12);
        final QualityGate.Verdict worsened = QualityGate.judge(worse, baseline, profile(CC), false,
                Acceptances.NONE);
        assertEquals(List.of("p.C.m()"), failing(worsened));
        assertEquals(Severity.WARNING, worsened.failures().get(0).baseline());
        assertEquals(ExitCode.WORSE_THAN_BASELINE, worsened.exitCode());

        // with a whole baseline, a method it did not have is new
        baseline.setScopeKey("project");
        final QualityGate.Verdict whole = QualityGate.judge(run, baseline, profile(CC, wmc), false,
                Acceptances.NONE);
        assertEquals(ExitCode.WORSE_THAN_BASELINE, whole.exitCode());
    }

    // MTR-192: an expect class and its actual class share a name, kept apart in the baseline: the class of the run of
    // that name tells no file, so a method only one of them has is not compared
    public void testAClassOfTheSameNameAsTwoOfAPartialBaselineTellsNoFile() {
        final Metric wmc = ClassMetrics.WEIGHTED_METHOD_COMPLEXITY;
        final MetricsRun baseline = new MetricsRun();
        baseline.setScopeKey("changed:main:project");
        post(baseline, wmc, "p.K [common]", 1);
        post(baseline, wmc, "p.K [jvm]", 1);
        post(baseline, CC, "p.K.common() [common]", 1);
        final MetricsRun run = new MetricsRun();
        post(run, wmc, "p.K", 1);
        post(run, CC, "p.K.jvmOnly()", 25);

        assertEquals(ExitCode.THRESHOLD_EXCEEDED,
                QualityGate.judge(run, baseline, profile(CC, wmc), false, Acceptances.NONE).exitCode());
    }

    public void testWithinTheThresholdsPasses() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.m()", 10);

        final QualityGate.Verdict verdict = QualityGate.judge(run, null, profile(CC), true);

        assertEquals(ExitCode.OK, verdict.exitCode());
        assertEquals(List.of(), verdict.failures());
    }

    public void testWarningsFailOnlyWhenAskedTo() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.m()", 15);

        assertEquals(ExitCode.OK, QualityGate.judge(run, null, profile(CC), false).exitCode());
        final QualityGate.Verdict verdict = QualityGate.judge(run, null, profile(CC), true);
        assertEquals(ExitCode.THRESHOLD_EXCEEDED, verdict.exitCode());
        final QualityGate.Failure failure = verdict.failures().get(0);
        assertEquals(MetricLevel.METHOD, failure.level());
        assertEquals("A.m()", failure.element());
        assertSame(CC, failure.crossing().metric());
        assertEquals(Severity.WARNING, failure.crossing().severity());
        assertEquals(Severity.NONE, failure.baseline());
    }

    public void testErrorsFailWorstFirst() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.small()", 21);
        post(run, CC, "A.huge()", 40);
        post(run, NESTING, "A.small()", 4);
        post(run, CC, "A.warned()", 12);

        final QualityGate.Verdict errors = QualityGate.judge(run, null, profile(CC, NESTING), false);
        assertEquals(ExitCode.THRESHOLD_EXCEEDED, errors.exitCode());
        assertEquals(List.of("A.huge()", "A.small()"), failing(errors));

        final QualityGate.Verdict warnings = QualityGate.judge(run, null, profile(CC, NESTING), true);
        // errors first, then the warnings by how far they go: NBD 4 is a third beyond 3, v(G) 12 a fifth beyond 10
        assertEquals(List.of("A.huge()", "A.small()", "A.small()", "A.warned()"), failing(warnings));
        assertSame(NESTING, warnings.failures().get(2).crossing().metric());
    }

    public void testOnlyTheMetricsWithThresholdsAreJudged() {
        final MetricsRun run = new MetricsRun();
        post(run, OUTSIDE_CATALOG, "A.m()", 1_000);
        post(run, CC, "A.m()", 50);

        // the metric of the run that the profile does not have, and the one without thresholds, are left out
        final QualityGate.Verdict verdict = QualityGate.judge(run, null, profile(OUTSIDE_CATALOG), true);

        assertEquals(ExitCode.OK, verdict.exitCode());
    }

    public void testABaselineAcceptsWhatWasAlreadyThere() {
        final MetricsRun baseline = new MetricsRun();
        post(baseline, CC, "A.warned()", 15);
        post(baseline, CC, "A.failed()", 25);
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.warned()", 18);
        post(run, CC, "A.failed()", 35);

        final QualityGate.Verdict verdict = QualityGate.judge(run, baseline, profile(CC), true);

        // the same severity, though the values grew
        assertEquals(ExitCode.OK, verdict.exitCode());
        assertEquals(Set.of(), verdict.notCompared());
    }

    public void testABaselineFailsWhatGotWorse() {
        final MetricsRun baseline = new MetricsRun();
        post(baseline, CC, "A.fine()", 5);
        post(baseline, CC, "A.warned()", 15);
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.fine()", 12);
        post(run, CC, "A.warned()", 22);
        post(run, CC, "A.added()", 30);

        final QualityGate.Verdict errors = QualityGate.judge(run, baseline, profile(CC), false);
        assertEquals(ExitCode.WORSE_THAN_BASELINE, errors.exitCode());
        // a new warning does not fail without --fail-on-warnings
        assertEquals(List.of("A.added()", "A.warned()"), failing(errors));
        assertEquals(Severity.NONE, errors.failures().get(0).baseline());
        assertEquals(Severity.WARNING, errors.failures().get(1).baseline());

        final QualityGate.Verdict warnings = QualityGate.judge(run, baseline, profile(CC), true);
        assertEquals(List.of("A.added()", "A.warned()", "A.fine()"), failing(warnings));
        assertEquals(Severity.OK, warnings.failures().get(2).baseline());
    }

    public void testAMetricTheBaselineDidNotMeasureIsNotCompared() {
        final MetricsRun baseline = new MetricsRun();
        post(baseline, CC, "A.m()", 5);
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.m()", 5);
        post(run, NESTING, "A.m()", 9);
        post(run, ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "A", 500);

        final QualityGate.Verdict verdict =
                QualityGate.judge(run, baseline, profile(CC, NESTING, ClassMetrics.WEIGHTED_METHOD_COMPLEXITY), true);

        assertEquals(ExitCode.OK, verdict.exitCode());
        assertEquals(Set.of(NESTING, ClassMetrics.WEIGHTED_METHOD_COMPLEXITY), verdict.notCompared());
    }

    public void testFailureLinesNameTheElementAndTheBaseline() {
        final MetricsRun baseline = new MetricsRun();
        post(baseline, CC, "A.m()", 15);
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.m()", 25);
        final QualityGate.Failure failure = QualityGate.judge(run, baseline, profile(CC), false).failures().get(0);

        final String alone = HeadlessRun.failureLine(run, failure, false);
        final String compared = HeadlessRun.failureLine(run, failure, true);

        assertTrue(alone, alone.contains("A.m()"));
        assertTrue(alone, alone.contains("25"));
        assertTrue(alone, alone.contains("20"));
        assertTrue(compared, compared.startsWith(alone));
        assertTrue(compared, compared.length() > alone.length());
    }

    // MTR-89: a value the baseline of the project accepts does not fail; one worse than accepted does
    public void testAcceptedValuesDoNotFail() {
        final MetricsRun run = new MetricsRun();
        post(run, CC, "A.accepted()", 25);
        post(run, CC, "A.worse()", 30);
        post(run, CC, "A.warning()", 12);
        final Acceptances acceptances = Acceptances.of(List.of(
                new Acceptance(CC, "A.accepted()", 25, null),
                new Acceptance(CC, "A.worse()", 25, null),
                new Acceptance(CC, "A.warning()", 12, null)));

        final QualityGate.Verdict verdict = QualityGate.judge(run, null, profile(CC), true, acceptances);

        assertEquals(ExitCode.THRESHOLD_EXCEEDED, verdict.exitCode());
        assertEquals(List.of("A.worse()"), failing(verdict));
        assertEquals(2, verdict.accepted());

        final MetricsRun fixed = new MetricsRun();
        post(fixed, CC, "A.accepted()", 25);
        final QualityGate.Verdict passing = QualityGate.judge(fixed, null, profile(CC), true, acceptances);
        assertEquals(ExitCode.OK, passing.exitCode());
        assertEquals(1, passing.accepted());
    }

    // With a baseline snapshot too, an acceptance excuses what the snapshot does not
    public void testAcceptancesApplyWithABaselineSnapshot() {
        final MetricsRun before = new MetricsRun();
        post(before, CC, "A.m()", 3);
        final MetricsRun now = new MetricsRun();
        post(now, CC, "A.m()", 25);
        final Acceptances acceptances = Acceptances.of(List.of(new Acceptance(CC, "A.m()", 25, null)));

        assertEquals(ExitCode.WORSE_THAN_BASELINE, QualityGate.judge(now, before, profile(CC), false).exitCode());
        assertEquals(ExitCode.OK, QualityGate.judge(now, before, profile(CC), false, acceptances).exitCode());
    }
}
