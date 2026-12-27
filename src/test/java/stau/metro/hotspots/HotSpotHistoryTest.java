package stau.metro.hotspots;

import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.LeftOut;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.run.TimeStamp;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.RunSettings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/// The hot spots of the runs of the history, judged as the Summary judges the run it shows.
public class HotSpotHistoryTest extends BasePlatformTestCase {

    private static final String VERSION = "9.9.9";

    private RunHistory runs;
    private HotSpotHistory history;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        runs = RunHistory.inDirectory(FileUtil.createTempDirectory("trend", null, true).toPath(), () -> true, () -> 40);
        history = HotSpotHistory.of(runs);
    }

    private static Metric registered(Metric metric) {
        final Metric registered = MetricsProfileRepository.getInstance().getMetric(metric.getId());
        assertNotNull(registered);
        return registered;
    }

    // Catalog thresholds: warning above 10, error above 20
    private static Metric complexity() {
        return registered(MethodMetrics.CYCLOMATIC_COMPLEXITY);
    }

    // Warning above 3, error above 5
    private static Metric nesting() {
        return registered(MethodMetrics.NESTING_DEPTH);
    }

    private static MetricsProfile profile(Metric... metrics) {
        final List<MetricInstance> instances = new ArrayList<>();
        for (Metric metric : metrics) {
            instances.add(new MetricInstance(metric));
        }
        return new MetricsProfile("Mine", instances);
    }

    private static MetricsRun run(int minute, double... complexities) {
        final MetricsRun run = new MetricsRun();
        run.setTimestamp(new TimeStamp(String.format("Fri, 4 Dec 2026 10:%02d:00 +01:00 [Europe/Madrid]", minute)));
        run.setPluginVersion(VERSION);
        run.setProfileName("Mine");
        run.setProfileKey("user:Mine");
        run.setScopeName("Project");
        run.setScopeKey("project");
        post(run, complexity(), complexities);
        return run;
    }

    private static void post(MetricsRun run, Metric metric, double... values) {
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        for (int i = 0; i < values.length; i++) {
            methods.postValue(metric, "A.m" + i + "()", values[i]);
        }
    }

    private HotSpotTrend trend(MetricsRun run, MetricsProfile profile, Acceptances acceptances, boolean showAccepted) {
        final HotSpotReport report = HotSpotFinder.find(run, null, profile, acceptances, showAccepted);
        return history.trend(run, report, profile, acceptances);
    }

    private HotSpotTrend trend(MetricsRun run, MetricsProfile profile) {
        return trend(run, profile, Acceptances.NONE, false);
    }

    private static List<Integer> totals(HotSpotTrend trend) {
        return trend.points().stream().map(HotSpotTrend.Point::total).toList();
    }

    private static List<Integer> errors(HotSpotTrend trend) {
        return trend.points().stream().map(HotSpotTrend.Point::errors).toList();
    }

    public void testEachRunIsAPointAndTheLastOneIsTheRunShown() throws IOException {
        runs.save(run(1, 25, 12, 11));
        runs.save(run(2, 25, 12, 5));
        final MetricsRun shown = run(3, 25, 5, 5);
        runs.save(shown);

        final HotSpotTrend trend = trend(shown, profile(complexity()));

        assertEquals(List.of(3, 2, 1), totals(trend));
        assertEquals(List.of(1, 1, 1), errors(trend));
        assertEquals(List.of(false, false, true), trend.points().stream().map(HotSpotTrend.Point::current).toList());
        assertEquals(-1, trend.difference());
        assertEquals(Map.of(), trend.leftOut());
    }

    // The same code counts them, so a run read from the history has the hot spots it had when it was shown
    public void testARunOfTheHistoryHasTheHotSpotsTheSummaryShowed() throws IOException {
        final MetricsRun before = run(1, 25, 12, 10, 21, 3);
        post(before, nesting(), 4, 1, 6, 0, 2);
        runs.save(before);
        final MetricsProfile profile = profile(complexity(), nesting());
        final Acceptances acceptances = Acceptances.of(List.of(new Acceptance(complexity(), "A.m1()", 12, null)));
        final MetricsRun shown = run(2, 1);
        post(shown, nesting(), 1);
        for (boolean showAccepted : new boolean[]{false, true}) {
            final HotSpotReport report = HotSpotFinder.find(before, null, profile, acceptances, showAccepted);

            final HotSpotTrend trend = trend(shown, profile, acceptances, showAccepted);

            assertEquals(report.hotSpots().size(), trend.points().get(0).total());
            assertEquals(report.errorCount(), trend.points().get(0).errors());
        }
    }

    // A threshold changed now is not a change of the code
    public void testEveryRunIsJudgedWithTheThresholdsOfNow() throws IOException {
        runs.save(run(1, 25, 12, 11));
        final MetricsRun shown = run(2, 25, 12, 11);
        final MetricsProfile profile = profile(complexity());
        assertEquals(List.of(3, 3), totals(trend(shown, profile)));

        profile.getMetricInstance(complexity())
                .setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(15));

        assertEquals(List.of(1, 1), totals(trend(shown, profile)));
    }

    public void testEveryRunIsJudgedWithTheAcceptedValuesOfNow() throws IOException {
        runs.save(run(1, 25, 12, 11));
        final MetricsRun shown = run(2, 25, 12, 5);
        final MetricsProfile profile = profile(complexity());
        final Acceptances acceptances = Acceptances.of(List.of(new Acceptance(complexity(), "A.m1()", 12, null)));

        assertEquals(List.of(2, 1), totals(trend(shown, profile, acceptances, false)));
        assertEquals(List.of(3, 2), totals(trend(shown, profile, acceptances, true)));
    }

    public void testARunOfAnotherVersionOfThePluginIsLeftOut() throws IOException {
        final MetricsRun other = run(1, 25, 12);
        other.setPluginVersion("0.1.5");
        runs.save(other);
        runs.save(run(2, 25));
        final HotSpotTrend trend = trend(run(3, 25), profile(complexity()));

        assertEquals(List.of(1, 1), totals(trend));
        assertEquals(Map.of(LeftOut.OTHER_VERSION, 1), trend.leftOut());
    }

    // The hot spots of the code excluded since would go away as if they had been fixed
    public void testARunWithAnotherListOfExcludedCodeIsLeftOut() throws IOException {
        runs.save(run(1, 25, 12, 11));
        final MetricsRun shown = run(2, 25);
        shown.setExcluded(ExcludedCode.of(List.of("src/legacy")), 2);
        runs.save(shown);

        final HotSpotTrend trend = trend(shown, profile(complexity()));

        assertEquals(List.of(1), totals(trend));
        assertEquals(Map.of(LeftOut.OTHER_EXCLUDED_CODE, 1), trend.leftOut());
        assertTrue(trend.hasOnlyRunsLeftOut());
        // and the next one with the same list has it to compare with
        final MetricsRun next = run(3, 25, 12);
        next.setExcluded(ExcludedCode.of(List.of("src/legacy")), 2);
        assertEquals(List.of(1, 2), totals(trend(next, profile(complexity()))));
    }

    // An entry that covers nothing changes no value: it must not take the history away
    public void testAnotherListThatExcludesTheSameFilesIsNotAnotherOne() throws IOException {
        final MetricsRun none = run(1, 25, 12);
        none.setExcluded(ExcludedCode.of(List.of()), 0);
        runs.save(none);
        final MetricsRun shown = run(2, 25);
        shown.setExcluded(ExcludedCode.of(List.of("src/gone")), 0);

        assertEquals(List.of(2, 1), totals(trend(shown, profile(complexity()))));

        final MetricsRun legacy = run(3, 25);
        legacy.setExcluded(ExcludedCode.of(List.of("src/legacy")), 4);
        runs.save(legacy);
        final MetricsRun longer = run(4, 25);
        longer.setExcluded(ExcludedCode.of(List.of("src/legacy", "src/gone")), 4);
        final HotSpotTrend trend = trend(longer, profile(complexity()));
        assertEquals(List.of(1, 1), totals(trend));
        assertEquals(Map.of(LeftOut.OTHER_EXCLUDED_CODE, 1), trend.leftOut());
    }

    // As many files, but none in common
    public void testAListThatExcludesOtherFilesIsAnotherOneAlsoWithAsMany() throws IOException {
        final MetricsRun before = run(1, 25, 12);
        before.setExcluded(ExcludedCode.of(List.of("src/legacy")), 2);
        runs.save(before);
        final MetricsRun shown = run(2, 25);
        shown.setExcluded(ExcludedCode.of(List.of("src/samples")), 2);

        assertEquals(Map.of(LeftOut.OTHER_EXCLUDED_CODE, 1), trend(shown, profile(complexity())).leftOut());
    }

    public void testARunWithOtherMeasurementOptionsIsLeftOut() throws IOException {
        for (RunSettings.Option option : RunSettings.Option.values()) {
            final MetricsRun before = run(option.ordinal(), 25, 12);
            before.setOptions(Set.of(option));
            runs.save(before);
        }
        final MetricsRun same = run(10, 25, 12);
        same.setOptions(Set.of());
        runs.save(same);
        final MetricsRun shown = run(11, 25);
        shown.setOptions(Set.of());

        final HotSpotTrend trend = trend(shown, profile(complexity()));

        assertEquals(List.of(2, 1), totals(trend));
        assertEquals(Map.of(LeftOut.OTHER_OPTIONS, RunSettings.Option.values().length), trend.leftOut());
    }

    // A file of before the options were saved says nothing of them, and its version already leaves it out
    public void testARunThatDoesNotSayItsOptionsIsNotLeftOutForThem() throws IOException {
        runs.save(run(1, 25, 12));
        final MetricsRun shown = run(2, 25);
        shown.setOptions(Set.of(RunSettings.Option.GENERATED_CODE));

        assertEquals(List.of(2, 1), totals(trend(shown, profile(complexity()))));
    }

    // It would have fewer hot spots only because it did not look for some
    public void testARunWithoutAMetricOfTheRunShownIsLeftOut() throws IOException {
        runs.save(run(1, 25));
        final MetricsRun shown = run(2, 25);
        post(shown, nesting(), 1, 9);

        final HotSpotTrend trend = trend(shown, profile(complexity(), nesting()));

        assertFalse(trend.isComparable());
        assertEquals(Map.of(LeftOut.OTHER_METRICS, 1), trend.leftOut());
    }

    public void testAMetricWithoutThresholdsDoesNotMatter() throws IOException {
        runs.save(run(1, 25));
        final MetricsRun shown = run(2, 25);
        post(shown, registered(MethodMetrics.LINES_OF_CODE), 100);

        assertEquals(List.of(1, 1),
                totals(trend(shown, profile(complexity(), registered(MethodMetrics.LINES_OF_CODE)))));
    }

    // Disabled since in the profile: the hot spots it gave are of no one now
    public void testAMetricThatTheRunShownDidNotCalculateCountsInNone() throws IOException {
        final MetricsRun before = run(1, 25, 1);
        post(before, nesting(), 1, 9);
        runs.save(before);
        final MetricsRun shown = run(2, 25, 1);
        shown.setCalculatedMetrics(Set.of(complexity()));

        assertEquals(List.of(1, 1), totals(trend(shown, profile(complexity(), nesting()))));
    }

    // Calculated, and nothing left to measure: what it found before did go away
    public void testAMetricThatFoundNothingToMeasureCounts() throws IOException {
        final MetricsRun before = run(1, 25, 1);
        post(before, nesting(), 1, 9);
        runs.save(before);
        final MetricsRun shown = run(2, 25, 1);
        shown.setCalculatedMetrics(Set.of(complexity(), nesting()));

        assertEquals(List.of(2, 1), totals(trend(shown, profile(complexity(), nesting()))));
    }

    public void testARunWithAMetricThatFailedIsLeftOut() throws IOException {
        final MetricsRun failed = run(1, 25);
        failed.setPartialMetrics(Set.of(complexity()));
        runs.save(failed);

        final HotSpotTrend trend = trend(run(2, 25), profile(complexity()));

        assertEquals(List.of(1), totals(trend));
        assertEquals(Map.of(LeftOut.OTHER_METRICS, 1), trend.leftOut());
    }

    public void testRunsOfAnotherScopeAreNotOfTheSeries() throws IOException {
        final MetricsRun other = run(1, 25);
        other.setScopeKey("module:app");
        runs.save(other);

        final HotSpotTrend trend = trend(run(2, 25), profile(complexity()));

        assertFalse(trend.isComparable());
        assertEquals(Map.of(), trend.leftOut());
    }

    // The last point has the count shown, also in the tab of older results
    public void testTheRunsMadeAfterTheRunShownAreLeftOut() throws IOException {
        runs.save(run(1, 25, 12));
        final MetricsRun shown = run(2, 25);
        runs.save(shown);
        runs.save(run(3, 25, 12, 11));

        final HotSpotTrend trend = trend(shown, profile(complexity()));

        assertEquals(List.of(2, 1), totals(trend));
        assertEquals(Map.of(LeftOut.LATER, 1), trend.leftOut());
    }

    public void testAFileThatCannotBeReadIsLeftOut() throws IOException {
        final Path file = runs.save(run(1, 25));
        // the root element is as it was, and the rest is no XML, not even once repaired
        final String text = textOf(file);
        Files.writeString(file, text.substring(0, text.indexOf("<METRIC ")) + "<METRIC <");
        runs.save(run(2, 25));

        final HotSpotTrend trend = trend(run(3, 25), profile(complexity()));

        assertEquals(List.of(1, 1), totals(trend));
        assertEquals(Map.of(LeftOut.UNREADABLE, 1), trend.leftOut());
    }

    // The files of the history are compressed; those of before are as they are written here
    private static String textOf(Path file) throws IOException {
        try (GZIPInputStream compressed = new GZIPInputStream(Files.newInputStream(file))) {
            return new String(compressed.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    // Each run of the changed files measures other files
    public void testARunOfTheChangedFilesHasNoTrend() throws IOException {
        final String key = "changed:main";
        final MetricsRun before = run(1, 25);
        before.setScopeKey(key);
        final MetricsRun shown = run(2, 25);
        shown.setScopeKey(key);
        if (!shown.isPartial()) {
            fail("The key of a scope of changed files is another one now");
        }
        runs.save(before);

        assertEquals(List.of(), trend(shown, profile(complexity())).points());
    }

    public void testARunWithoutADateHasNoTrend() {
        final MetricsRun shown = run(1, 25);
        shown.setTimestamp(null);

        assertEquals(List.of(), trend(shown, profile(complexity())).points());
    }

    public void testOnlyTheLastRunsAreRead() throws IOException {
        for (int minute = 0; minute < HotSpotHistory.MAX_RUNS + 5; minute++) {
            runs.save(run(minute, 25, minute));
        }

        final HotSpotTrend trend = trend(run(50, 25), profile(complexity()));

        assertEquals(HotSpotHistory.MAX_RUNS, trend.points().size());
    }

    // A file is read again only when it changed, or when what judges it did
    public void testTheCountsOfAFileAreRemembered() throws IOException {
        final Path file = runs.save(run(1, 25, 12));
        final String text = textOf(file);
        Files.writeString(file, text);
        final MetricsRun shown = run(2, 25);
        assertEquals(List.of(2, 1), totals(trend(shown, profile(complexity()))));
        final FileTime modified = Files.getLastModifiedTime(file);

        // other values in a file of the same size and date, which nothing but the test writes
        Files.writeString(file, text.replace("\"12.0\"", "\"02.0\""));
        Files.setLastModifiedTime(file, modified);
        assertEquals(List.of(2, 1), totals(trend(shown, profile(complexity()))));

        Files.setLastModifiedTime(file, FileTime.fromMillis(modified.toMillis() + 5000));
        assertEquals(List.of(1, 1), totals(trend(shown, profile(complexity()))));
    }

    public void testItStopsWhenItIsCancelled() throws IOException {
        runs.save(run(1, 25));
        final MetricsRun shown = run(2, 25);
        final EmptyProgressIndicator indicator = new EmptyProgressIndicator();
        indicator.cancel();
        assertThrows(ProcessCanceledException.class, () -> ProgressManager.getInstance()
                .executeProcessUnderProgress(() -> trend(shown, profile(complexity())), indicator));
    }

    /// Measured, not only checked: the time goes to the output of the test
    public void testTwentyRunsOfTenThousandElements() throws IOException {
        final List<Metric> metrics = MetricsProfileRepository.getInstance().getSelectedProfile()
                .getMetricInstances().stream().map(MetricInstance::getMetric)
                .filter(metric -> metric.getLevel() == MetricLevel.METHOD).limit(30).toList();
        final MetricsProfile profile = profile(metrics.toArray(Metric[]::new));
        MetricsRun shown = null;
        for (int minute = 0; minute < 20; minute++) {
            shown = large(minute, metrics);
            runs.save(shown);
        }
        final MetricsRun last = shown;
        final long first = millis(() -> trend(last, profile));
        final long again = millis(() -> trend(last, profile));
        System.out.println("TREND of 20 runs of 10,000 methods with " + metrics.size() + " metrics: " + first
                + " ms, then " + again + " ms");
        assertEquals(20, trend(last, profile).points().size());
        assertTrue("remembered: " + again + " of " + first + " ms", again < first);
    }

    private static long millis(@NotNull Runnable work) {
        final long start = System.nanoTime();
        work.run();
        return (System.nanoTime() - start) / 1_000_000;
    }

    private static MetricsRun large(int minute, List<Metric> metrics) {
        final MetricsRun run = run(minute);
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        for (int element = 0; element < 10_000; element++) {
            final String name = "com.acme.project.component" + element / 200 + ".Class" + element / 10 + ".method"
                    + element + "(java.lang.String, int)";
            for (int i = 0; i < metrics.size(); i++) {
                methods.postValue(metrics.get(i), name, (element * 31L + i * 17L + minute) % 40);
            }
        }
        return run;
    }
}
