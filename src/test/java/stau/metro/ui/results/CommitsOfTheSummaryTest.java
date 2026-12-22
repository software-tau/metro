package stau.metro.ui.results;

import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.PlatformTestUtil;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.FakeCommitCountProvider;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static stau.metro.testutil.Languages.english;

/// The Summary shows the results at once, and the commits that changed their files when they are counted.
public class CommitsOfTheSummaryTest extends MetricsDisplayTestCase {

    private boolean savedCount;
    private int savedMonths;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        savedCount = StauMetroConfig.getInstance().isCountCommits();
        savedMonths = StauMetroConfig.getInstance().getCommitMonths();
        StauMetroConfig.getInstance().setCountCommits(true);
        StauMetroConfig.getInstance().setCommitMonths(StauMetroConfig.DEFAULT_COMMIT_MONTHS);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            StauMetroConfig.getInstance().setCountCommits(savedCount);
            StauMetroConfig.getInstance().setCommitMonths(savedMonths);
        } finally {
            super.tearDown();
        }
    }

    // Often.m() with v(G) 30 (an excess of 50%) and Rare.m() with 60 (200%), each in a file of its own
    private MetricsRun twoFiles() {
        final MetricsRun run = new MetricsRun();
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        post(methods, "Often", 30);
        post(methods, "Rare", 60);
        return run;
    }

    private void post(MetricsResult methods, String name, double value) {
        final String path = name + ".java";
        final PsiJavaFile file = (PsiJavaFile) (myFixture.findFileInTempDir(path) == null
                ? myFixture.addFileToProject(path, "class " + name + " { void m() {} }")
                : getPsiManager().findFile(myFixture.findFileInTempDir(path)));
        final PsiMethod method = file.getClasses()[0].getMethods()[0];
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, name + ".m()", value);
        methods.setElementForMeasuredObject(name + ".m()", method);
    }

    private MetricsDisplay display(MetricsRun run) {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        return display;
    }

    private static HotSpotTable table(MetricsDisplay display) {
        return display.getSummaryPanel().hotSpotTable();
    }

    private static Object value(MetricsDisplay display, int row, int column) {
        return table(display).getModel().getValueAt(row, column);
    }

    private static List<String> columns(MetricsDisplay display) {
        final HotSpotTable table = table(display);
        return IntStream.range(0, table.getColumnCount()).mapToObj(table::getColumnName).toList();
    }

    public void testTheCommitsAndThePriorityOfEachFileAreShown() {
        final FakeCommitCountProvider provider =
                new FakeCommitCountProvider(Map.of("Often.java", 12, "Rare.java", 2)).install(getTestRootDisposable());
        english(() -> {
            final MetricsDisplay display = display(twoFiles());
            ResultsUpdates.waitForShown();

            assertEquals(List.of("", "Element", "Category", "Excess", "Commits", "Priority", "Beyond thresholds",
                    "Explanation"), columns(display).stream().map(name -> "Severity".equals(name) ? "" : name).toList());
            // the order does not change: the largest excess first
            assertEquals("Rare.m()", value(display, 0, HotSpotTableModel.ELEMENT_COLUMN));
            assertEquals(2, value(display, 0, HotSpotTableModel.COMMITS_COLUMN));
            assertEquals(4.0, (Double) value(display, 0, HotSpotTableModel.PRIORITY_COLUMN), 1e-9);
            assertEquals(12, value(display, 1, HotSpotTableModel.COMMITS_COLUMN));
            assertEquals(6.0, (Double) value(display, 1, HotSpotTableModel.PRIORITY_COLUMN), 1e-9);

            table(display).getRowSorter().toggleSortOrder(HotSpotTableModel.PRIORITY_COLUMN);
            assertEquals("Often.m()", value(display, 0, HotSpotTableModel.ELEMENT_COLUMN));
        });
        assertEquals(List.of(LocalDate.now().minusMonths(12)), provider.asked);
    }

    public void testWithoutAProviderTheSummaryIsAsItWas() {
        FakeCommitCountProvider.installNone(getTestRootDisposable());
        final MetricsDisplay display = display(twoFiles());
        ResultsUpdates.waitForShown();

        assertEquals(6, table(display).getColumnCount());
        assertEquals(List.of(), display.getSummaryPanel().noticeLines());
    }

    public void testNothingIsAskedInAProjectWithoutRepositories() {
        final FakeCommitCountProvider provider =
                new FakeCommitCountProvider(Map.of("Often.java", 12)).install(getTestRootDisposable());
        provider.available = false;
        final MetricsDisplay display = display(twoFiles());
        ResultsUpdates.waitForShown();

        assertEquals(6, table(display).getColumnCount());
        assertEquals(List.of(), provider.asked);
    }

    public void testNothingIsAskedWithTheOptionOffAndTheColumnsGoWithTheNextResults() {
        final FakeCommitCountProvider provider =
                new FakeCommitCountProvider(Map.of("Often.java", 12)).install(getTestRootDisposable());
        final MetricsDisplay display = display(twoFiles());
        ResultsUpdates.waitForShown();
        assertEquals(8, table(display).getColumnCount());

        StauMetroConfig.getInstance().setCountCommits(false);
        display.updateMetricsResults(twoFiles());
        ResultsUpdates.waitForShown();

        assertEquals(6, table(display).getColumnCount());
        assertEquals(1, provider.asked.size());
    }

    public void testTheMonthsOfTheSettingsAreCounted() {
        final FakeCommitCountProvider provider =
                new FakeCommitCountProvider(Map.of()).install(getTestRootDisposable());
        StauMetroConfig.getInstance().setCommitMonths(3);
        display(twoFiles());
        ResultsUpdates.waitForShown();

        assertEquals(List.of(LocalDate.now().minusMonths(3)), provider.asked);
    }

    // The history of a large repository takes a while to read
    public void testTheResultsDoNotWaitForTheCommits() {
        final FakeCommitCountProvider provider =
                new FakeCommitCountProvider(Map.of("Often.java", 12)).install(getTestRootDisposable());
        final CountDownLatch counting = new CountDownLatch(1);
        final CountDownLatch goOn = new CountDownLatch(1);
        provider.whenAsked = () -> {
            counting.countDown();
            await(goOn);
        };
        try {
            final MetricsDisplay display = display(twoFiles());
            PlatformTestUtil.waitWithEventsDispatching("The commits were not asked",
                    () -> counting.getCount() == 0, 30);

            assertEquals(2, table(display).getRowCount());
            assertEquals(6, table(display).getColumnCount());

            goOn.countDown();
            ResultsUpdates.waitForShown();
            assertEquals(8, table(display).getColumnCount());
        } finally {
            goOn.countDown();
        }
    }

    // The count of the results before ends once the new ones are shown, and must not replace theirs
    public void testACountOfResultsReplacedMeanwhileIsDropped() {
        final FakeCommitCountProvider provider =
                new FakeCommitCountProvider(Map.of("Often.java", 1)).install(getTestRootDisposable());
        final CountDownLatch counting = new CountDownLatch(1);
        final CountDownLatch goOn = new CountDownLatch(1);
        provider.whenAsked = () -> {
            counting.countDown();
            await(goOn);
        };
        try {
            final MetricsDisplay display = display(twoFiles());
            PlatformTestUtil.waitWithEventsDispatching("The commits were not asked",
                    () -> counting.getCount() == 0, 30);
            provider.whenAsked = null;
            provider.commits = Map.of("Often.java", 7);
            display.updateMetricsResults(twoFiles());
            PlatformTestUtil.waitWithEventsDispatching("The new commits are not shown",
                    () -> table(display).getColumnCount() == 8, 30);

            goOn.countDown();
            ResultsUpdates.waitForShown();
            assertEquals(7, value(display, 1, HotSpotTableModel.COMMITS_COLUMN));
        } finally {
            goOn.countDown();
        }
    }

    public void testTheReasonOfAMissingCountIsAboveTheHotSpots() {
        final FakeCommitCountProvider provider =
                new FakeCommitCountProvider(Map.of()).install(getTestRootDisposable());
        provider.problems = List.of("It is a shallow clone.");
        final MetricsDisplay display = display(twoFiles());
        ResultsUpdates.waitForShown();

        assertEquals(List.of("It is a shallow clone."), display.getSummaryPanel().noticeLines());
        assertEquals(6, table(display).getColumnCount());

        provider.problems = List.of();
        provider.commits = Map.of("Often.java", 7);
        display.updateMetricsResults(twoFiles());
        ResultsUpdates.waitForShown();
        assertEquals(List.of(), display.getSummaryPanel().noticeLines());
        assertEquals(8, table(display).getColumnCount());
    }

    // A snapshot keeps no elements, so there is no file to count the commits of
    public void testARunWithoutElementsHasNoCommits() {
        final FakeCommitCountProvider provider =
                new FakeCommitCountProvider(Map.of("Often.java", 12)).install(getTestRootDisposable());
        final MetricsDisplay display = display(cyclomaticRun(23, 12, 4));
        ResultsUpdates.waitForShown();

        assertEquals(6, table(display).getColumnCount());
        assertEquals(List.of(), provider.asked);
    }

    public void testAnExportTakesTheCommitsShown() {
        new FakeCommitCountProvider(Map.of("Often.java", 12)).install(getTestRootDisposable());
        final MetricsDisplay display = display(twoFiles());
        ResultsUpdates.waitForShown();

        assertEquals(Map.of(MetricLevel.METHOD, Map.of("Often.m()", 12)), display.shown().frequency().commits());
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(30, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}
