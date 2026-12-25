package stau.metro.ui.results;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.RuntimeExceptionWithAttachments;
import com.intellij.openapi.progress.util.ProgressIndicatorBase;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpot;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public class ResultsComputationTest extends MetricsDisplayTestCase {

    private static ResultsComputation.Input input(MetricsRun run, MetricsRun snapshot, boolean onlyWarnings) {
        return new ResultsComputation.Input(run, snapshot, new MetricsProfile(selectedProfile()), onlyWarnings,
                Map.of(MetricLevel.METHOD, new MetricTableModel.Sort("@element", true)));
    }

    private static ResultsComputation.Input input(MetricsRun run, MetricsRun snapshot, boolean onlyWarnings,
                                                  boolean partial) {
        return new ResultsComputation.Input(run, snapshot, new MetricsProfile(selectedProfile()), onlyWarnings,
                Map.of(MetricLevel.METHOD, new MetricTableModel.Sort("@element", true)), Acceptances.NONE, false,
                partial, false);
    }

    private static <T> T offTheEdt(Callable<T> computation) throws Exception {
        return ApplicationManager.getApplication().executeOnPooledThread(computation).get(10, TimeUnit.SECONDS);
    }

    // What the tabs show is never worked out in the EDT, where the tests run
    public void testTheComputationRefusesTheEdt() {
        assertTrue(ApplicationManager.getApplication().isDispatchThread());

        assertThrows(RuntimeExceptionWithAttachments.class,
                () -> ResultsComputation.compute(input(cyclomaticRun(23, 12, 4), null, false)));
    }

    public void testOffTheEdtItFiltersSortsAndFindsTheHotSpots() throws Exception {
        final ResultsComputation.Output output =
                offTheEdt(() -> ResultsComputation.compute(input(cyclomaticRun(23, 12, 4), null, true)));

        final MetricTableModel.Rows methods = output.rows().get(MetricLevel.METHOD);
        assertEquals(List.of("A.error()", "A.warning()"), methods.order());   // only warnings, by name
        assertEquals(new MetricTableModel.Sort("@element", true), methods.sort());
        assertEquals(MetricTableModel.Sort.WORST_FIRST, output.rows().get(MetricLevel.CLASS).sort());
        // The Summary looks at the whole run
        assertEquals(List.of("A.error()", "A.warning()"),
                output.report().hotSpots().stream().map(HotSpot::element).toList());
        assertEquals(3, output.report().elementCount());
        assertEquals(2, output.grouped().size());
    }

    public void testWithASnapshotBothSidesKeepTheRowsWithAWarningInEither() throws Exception {
        final ResultsComputation.Output output = offTheEdt(() -> ResultsComputation.compute(
                input(cyclomaticRun(2, 3, 4), cyclomaticRun(23, 3, 4), true)));

        final MetricTableModel.Rows methods = output.rows().get(MetricLevel.METHOD);
        assertEquals(List.of("A.error()"), methods.order());
        assertNotNull(methods.snapshotResults());
        assertEquals(1, methods.snapshotResults().getMeasuredObjects().length);
        assertTrue(output.report().hasSnapshot());
        assertEquals(1, output.report().resolvedCount());
    }

    // MTR-178: the run of the files changed since a reference did not measure the other files, whose hot spots are not
    // resolved; one it measured within the thresholds is
    public void testAPartialRunResolvesOnlyWhatItMeasured() throws Exception {
        final MetricsRun snapshot = cyclomaticRun(23, 12, 4);
        snapshot.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "B.untouched()", 30);
        final MetricsRun run = cyclomaticRun(2, 12, 4);

        final ResultsComputation.Output full = offTheEdt(() -> ResultsComputation.compute(input(run, snapshot, false)));
        final ResultsComputation.Output partial =
                offTheEdt(() -> ResultsComputation.compute(input(run, snapshot, false, true)));

        assertEquals(2, full.report().resolvedCount());
        assertEquals(1, partial.report().resolvedCount());
    }

    // MTR-193: with a partial run or a partial snapshot the rows of the packages are not compared: those of the run,
    // all of them not compared, and the footer with the values of the run alone; a package only in the snapshot is
    // no removed row, nor is one kept by "only warnings" for a warning in the snapshot alone. The methods are compared
    // as before, and two runs of every file compare the packages too
    public void testNoAggregateIsComparedWhenEitherSideIsPartial() throws Exception {
        final MetricInstance cycles = new MetricInstance(PackageMetrics.NUM_CYCLIC_DEPENDENCIES);
        cycles.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(1));
        final MetricsProfile profile = new MetricsProfile("aggregates",
                List.of(cycles, new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY)));
        for (boolean onlyWarnings : List.of(false, true)) {
            for (boolean partialRun : List.of(false, true)) {
                for (boolean partialSnapshot : List.of(false, true)) {
                    final String combination = "only warnings " + onlyWarnings + ", partial run " + partialRun
                            + ", partial snapshot " + partialSnapshot;
                    final MetricsRun snapshot = cyclomaticRun(23, 12, 4);
                    snapshot.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES,
                            "demo", 5);
                    snapshot.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES,
                            "gone", 5);
                    final MetricsRun run = cyclomaticRun(2, 12, 4);
                    run.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "demo", 0);
                    run.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "added", 3);
                    final ResultsComputation.Input input = new ResultsComputation.Input(run, snapshot, profile,
                            onlyWarnings, Map.of(MetricLevel.PACKAGE, new MetricTableModel.Sort("@element", true)),
                            Acceptances.NONE, false, partialRun, partialSnapshot);

                    final ResultsComputation.Output output = offTheEdt(() -> ResultsComputation.compute(input));

                    final MetricTableModel.Rows packages = output.rows().get(MetricLevel.PACKAGE);
                    final MetricTableModel.Rows methods = output.rows().get(MetricLevel.METHOD);
                    if (partialRun || partialSnapshot) {
                        assertEquals(combination, onlyWarnings ? List.of("added") : List.of("added", "demo"),
                                packages.order());
                        assertEquals(combination, Set.copyOf(packages.order()), packages.notCompared());
                        assertEquals(combination, Set.of(), packages.changed());
                        assertTrue(combination, packages.totalsNotCompared());
                    } else {
                        assertEquals(combination, List.of("added", "demo", "gone"), packages.order());
                        assertEquals(combination, Set.of(), packages.notCompared());
                        assertEquals(combination, Set.of("added", "demo", "gone"), packages.changed());
                        assertFalse(combination, packages.totalsNotCompared());
                    }
                    assertEquals(combination, Set.of(), methods.notCompared());
                    assertEquals(combination, Set.of("A.error()"), methods.changed());
                }
            }
        }
    }

    // A computation whose update was cancelled stops instead of running to its end
    // A hot spot may be there only because another version of the plugin updated the baseline: it is said while one is
    // not accepted, also when the version is not known, and not for a baseline of this version
    public void testABaselineOfAnotherVersionIsToldWithTheHotSpots() throws Exception {
        final Acceptance accepted = new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.error()", 23, null);
        final Acceptance warning = new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.warning()", 12, null);
        for (String version : new String[]{"0.0.1", null}) {
            final Acceptances old = Acceptances.of(List.of(accepted), version);
            final List<String> notices = noticesWith(old, false);
            assertEquals(notices.toString(), 1, notices.size());
            assertTrue(notices.toString(), notices.getFirst().contains(old.versionText()));
            assertTrue(notices.toString(), notices.getFirst().contains("Stau Metro " + PluginVersion.get()));
            assertEquals(List.of(), noticesWith(Acceptances.of(List.of(accepted, warning), version), false));
            assertEquals("shown, but accepted", List.of(),
                    noticesWith(Acceptances.of(List.of(accepted, warning), version), true));
        }
        assertEquals(List.of(), noticesWith(Acceptances.of(List.of(accepted)), false));
        assertEquals(List.of(), noticesWith(Acceptances.NONE, false));
    }

    private static List<String> noticesWith(Acceptances acceptances, boolean showAccepted) throws Exception {
        final ResultsComputation.Input input = new ResultsComputation.Input(cyclomaticRun(23, 12, 4), null,
                new MetricsProfile(selectedProfile()), false, Map.of(), acceptances, showAccepted, false, false);
        return offTheEdt(() -> ResultsComputation.compute(input)).notices();
    }

    public void testACancelledComputationStops() throws Exception {
        final ProgressIndicator cancelled = new ProgressIndicatorBase();
        cancelled.start();   // started, so that running the computation under it does not start it again
        cancelled.cancel();

        // In a thread of its own, without a context that would pass the cancellation on later
        final FutureTask<ResultsComputation.Output> computation = new FutureTask<>(
                () -> ProgressManager.getInstance().runProcess(
                        () -> ResultsComputation.compute(input(cyclomaticRun(23, 12, 4), null, false)), cancelled));
        new Thread(computation, "Stau Metro cancelled computation").start();
        try {
            computation.get(10, TimeUnit.SECONDS);
            fail("A cancelled computation ran to its end");
        } catch (ExecutionException e) {
            assertInstanceOf(e.getCause(), ProcessCanceledException.class);
        }
    }
}
