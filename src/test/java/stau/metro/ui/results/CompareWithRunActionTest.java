package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.NioFiles;
import com.intellij.openapi.wm.ToolWindowBalloonShowOptions;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.ServiceContainerUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.toolWindow.ToolWindowHeadlessManagerImpl;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpotTrend;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.LeftOut;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.run.TimeStamp;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.StauMetroConfig;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// Choose a Run to Compare With...: which runs of the history it lists and how, and the comparison with the one chosen.
public class CompareWithRunActionTest extends MetricsViewTestCase {

    private static final String VERSION = "9.9.9";

    private boolean savedHistory;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        savedHistory = StauMetroConfig.getInstance().isSaveHistory();
        StauMetroConfig.getInstance().setSaveHistory(true);
        NioFiles.deleteRecursively(history().getDirectory());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            NioFiles.deleteRecursively(history().getDirectory());
            StauMetroConfig.getInstance().setSaveHistory(savedHistory);
        } finally {
            super.tearDown();
        }
    }

    private RunHistory history() {
        return RunHistory.getInstance(getProject());
    }

    // Of this year, whose dates are told without it
    private static MetricsRun run(String dayAndTime, double lines) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("compare with a run");
        run.setProfileKey("user:compare with a run");
        run.setScopeName("Directory 'compare-with-a-run'");
        run.setScopeKey("directory:compare-with-a-run");
        run.setPluginVersion(VERSION);
        run.setTimestamp(timestamp(dayAndTime));
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, "A.m()", lines);
        return run;
    }

    private static TimeStamp timestamp(String dayAndTime) {
        final LocalDateTime moment = LocalDateTime.parse(Year.now() + "-" + dayAndTime);
        return new TimeStamp(DateTimeFormatter
                .ofPattern("EEE, d MMM yyyy HH:mm:ss xxx '['VV']'", Locale.ENGLISH)
                .format(moment.atZone(ZoneId.of("Europe/Madrid"))));
    }

    private MetricsView show(MetricsRun run) {
        final MetricsView view = new MetricsView(getProject());
        view.show(run, new MetricsProfile("compare with a run", List.of()), new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        return view;
    }

    private static List<String> texts(CompareWithRunAction.Offer offer, HotSpotTrend trend) {
        return offer.choices(trend).stream().map(CompareWithRunAction.Choice::text).toList();
    }

    public void testItListsTheEarlierRunsTheLatestFirst() throws IOException {
        history().save(run("01-03T10:00:00", 1));
        history().save(run("01-04T10:15:07", 2));
        history().save(run("01-04T10:15:40", 3));
        final MetricsRun current = run("01-05T09:00:00", 4);
        history().save(current);
        history().save(run("01-06T09:00:00", 5));

        final CompareWithRunAction.Offer offer = CompareWithRunAction.Offer.of(history(), current);

        // two of the same minute are told apart by their seconds
        english(() -> assertEquals(List.of("4 Jan 10:15:40", "4 Jan 10:15:07", "3 Jan 10:00"), texts(offer, null)));
        assertEquals(Map.of(), offer.leftOut());
    }

    // The Summary has counted them already: the list does not read the files again
    public void testItTellsTheHotSpotsThatTheSummaryHasCounted() throws IOException {
        history().save(run("01-02T10:00:00", 1));
        history().save(run("01-03T10:00:00", 1));
        final MetricsRun current = run("01-05T09:00:00", 4);
        final HotSpotTrend trend = new HotSpotTrend(List.of(
                new HotSpotTrend.Point(timestamp("01-03T10:00:00"), false, 1250, 7),
                new HotSpotTrend.Point(timestamp("01-05T09:00:00"), true, 3, 0)), Map.of());

        final CompareWithRunAction.Offer offer = CompareWithRunAction.Offer.of(history(), current);

        english(() -> assertEquals(List.of("3 Jan 10:00 · hot spots: 1,250", "2 Jan 10:00"), texts(offer, trend)));
        spanish(() -> assertEquals(List.of("3 ene 10:00 · puntos calientes: 1.250", "2 ene 10:00"),
                texts(offer, trend)));
        // of two runs of one second, the files do not tell which count is of which
        final HotSpotTrend sameSecond = new HotSpotTrend(List.of(
                new HotSpotTrend.Point(timestamp("01-03T10:00:00"), false, 10, 0),
                new HotSpotTrend.Point(timestamp("01-03T10:00:00"), false, 20, 0)), Map.of());
        english(() -> assertEquals("3 Jan 10:00", texts(offer, sameSecond).getFirst()));
    }

    // What changed since them may not be the code
    public void testTheRunsMeasuredInAnotherWayAreNotListed() throws IOException {
        final MetricsRun otherVersion = run("01-01T10:00:00", 1);
        otherVersion.setPluginVersion("0.0.1");
        history().save(otherVersion);
        final MetricsRun otherList = run("01-02T10:00:00", 1);
        otherList.setExcluded(ExcludedCode.of(List.of("src/legacy")), 2);
        history().save(otherList);
        history().save(run("01-03T10:00:00", 1));

        final CompareWithRunAction.Offer offer =
                CompareWithRunAction.Offer.of(history(), run("01-05T09:00:00", 4));

        english(() -> assertEquals(List.of("3 Jan 10:00"), texts(offer, null)));
        assertEquals(Map.of(LeftOut.OTHER_VERSION, 1, LeftOut.OTHER_EXCLUDED_CODE, 1), offer.leftOut());
    }

    public void testTheResultsAreComparedWithTheRunChosen() throws IOException {
        history().save(run("01-02T10:00:00", 2));
        history().save(run("01-03T10:00:00", 3));
        final MetricsRun current = run("01-05T09:00:00", 4);
        history().save(current);
        english(() -> {
            final MetricsView view = show(current);
            final AnAction action = view.compareWithRunAction();
            final AnActionEvent event = TestActionEvent.createTestEvent(action);
            action.update(event);
            assertTrue(event.getPresentation().isEnabled());
            final CompareWithRunAction.Offer offer = CompareWithRunAction.Offer.of(history(), current);

            ((CompareWithRunAction) action).compare(offer.runs().getLast().entry(), current);
            PlatformTestUtil.waitWithEventsDispatching("the comparison was not shown", view::hasDiffOverlay, 30);
            ResultsUpdates.waitForShown();

            assertEquals(2.0, view.getSnapshotRun().getResults(MetricLevel.METHOD).getValueForMetric(
                    view.getSnapshotRun().getResults(MetricLevel.METHOD).getMetrics()[0], "A.m()"));
            final String notice = view.getComparisonNotice().text();
            assertTrue(notice, notice.startsWith("Compared with an earlier run (2 Jan 10:00)."));
        });
    }

    public void testWithoutADateItCannotBeUsed() {
        final MetricsRun current = run("01-05T09:00:00", 4);
        current.setTimestamp(null);
        final AnAction action = show(current).compareWithRunAction();
        final AnActionEvent event = TestActionEvent.createTestEvent(action);

        action.update(event);

        assertFalse(event.getPresentation().isEnabled());
    }

    // With nothing to list it says so, and why when there are runs that cannot be compared
    public void testWithNothingToListItSaysWhy() throws IOException {
        final MetricsRun current = run("01-05T09:00:00", 4);
        final MetricsView view = show(current);
        final Disposable replaced = Disposer.newDisposable();
        final List<String> balloons = new ArrayList<>();
        ServiceContainerUtil.replaceService(getProject(), ToolWindowManager.class,
                new ToolWindowHeadlessManagerImpl(getProject()) {
                    @Override
                    public void notifyByBalloon(@NotNull ToolWindowBalloonShowOptions options) {
                        balloons.add(options.getHtmlBody());
                    }
                }, replaced);
        try {
            english(() -> choose(view, balloons, 1));
            final MetricsRun other = run("01-01T10:00:00", 1);
            other.setPluginVersion("0.0.1");
            history().save(other);
            english(() -> choose(view, balloons, 2));
        } finally {
            Disposer.dispose(replaced);
        }

        assertTrue(balloons.get(0), balloons.get(0).startsWith("The history of this project has no earlier run"));
        assertEquals("No earlier run of this scope and profile can be compared with these results. Runs left out: "
                + "another version of the plugin (1)", balloons.get(1));
    }

    private static void choose(MetricsView view, List<String> balloons, int expected) {
        final AnAction action = view.compareWithRunAction();
        action.actionPerformed(TestActionEvent.createTestEvent(action));
        PlatformTestUtil.waitWithEventsDispatching("nothing was said", () -> balloons.size() == expected, 30);
    }
}
