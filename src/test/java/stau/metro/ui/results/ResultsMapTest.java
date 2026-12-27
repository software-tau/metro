package stau.metro.ui.results;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiJavaFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.frequency.ChangeFrequencyCounter;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.FakeCommitCountProvider;
import stau.metro.ui.map.MapColorChoice;
import stau.metro.ui.map.MapColoring;
import stau.metro.ui.map.MapElement;
import stau.metro.ui.map.MapException;
import stau.metro.ui.map.MapFill;
import stau.metro.ui.map.MapLegend;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;

import static stau.metro.testutil.Languages.english;

public class ResultsMapTest extends BasePlatformTestCase {

    private static final Metric COMPLEXITY = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric LINES = MethodMetrics.LINES_OF_CODE;
    private static final LocalDate SINCE = LocalDate.of(2026, 1, 31);

    private final MetricsProfile profile = BackgroundRun.enabledProfile("map", COMPLEXITY, LINES,
            ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, PackageMetrics.LINES_OF_CODE);

    private static MapElement type(String name) {
        return new MapElement(MetricLevel.CLASS, name);
    }

    private static MapElement method(String name) {
        return new MapElement(MetricLevel.METHOD, name);
    }

    /// p.Big, whose method big() is beyond the error threshold of v(G) (20) and warn() beyond the warning one (10);
    /// p.Fine, without hot spots, and p.K.top(), a Kotlin function outside any class
    private static MetricsRun sampleRun() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.big()", 25.0);
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.warn()", 12.0);
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Fine.fine()", 2.0);
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.K.top()", 14.0);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.Big", 3.0);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.Fine", 2.0);
        return run;
    }

    private ResultsMap map(MetricsRun run, Acceptances acceptances, ChangeFrequency frequency,
                           @Nullable LocalDate since) {
        final HotSpotReport report = HotSpotFinder.find(run, null, profile, acceptances, false, false, false);
        return new ResultsMap(getProject(), run, profile, report,
                HotSpotGroups.group(report.hotSpots(), HotSpotGroups.typesOf(run)), acceptances, frequency, since);
    }

    private ResultsMap map(MetricsRun run) {
        return map(run, Acceptances.NONE, ChangeFrequency.NONE, null);
    }

    private static MapColorChoice choice(ResultsMap map, String id) {
        return map.choices().stream().filter(choice -> choice.id().equals(id)).findFirst().orElseThrow();
    }

    private static MapColoring coloring(ResultsMap map, String id) {
        return english(() -> {
            try {
                return map.coloring(choice(map, id));
            } catch (MapException e) {
                throw new AssertionError(e);
            }
        });
    }

    public void testWhatTheMapCanBeColoredBy() {
        final List<MapColorChoice> choices = english(() -> map(sampleRun()).choices());
        assertEquals(List.of("Hot spots", "Cyclomatic complexity (v(G))", "Weighted method complexity (WMC)"),
                choices.stream().map(MapColorChoice::title).map(ResultsMapTest::sentenceCase).toList());
        assertNull(choices.get(0).group());
        assertEquals("Methods", choices.get(1).group());
        assertEquals("Classes", choices.get(2).group());
    }

    // The names of the metrics are in title case or not, depending on the metric
    private static String sentenceCase(String text) {
        final int bracket = text.indexOf('(');
        final int end = bracket < 0 ? text.length() : bracket;
        return text.charAt(0) + text.substring(1, end).toLowerCase(Locale.ROOT) + text.substring(end);
    }

    public void testWithoutMetricsOfElementsWithCodeThereIsNothingToColor() {
        final MetricsRun packages = new MetricsRun();
        packages.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.LINES_OF_CODE, "p", 3.0);
        assertEquals(List.of(), map(packages).choices());
    }

    // A class has the worst of what it and its methods have, as its row of the Summary; a function outside every class
    // is there on its own, so that its hot spot is not missing
    public void testByHotSpotsAClassHasTheWorstOfItsMethods() {
        final MapColoring coloring = coloring(map(sampleRun()), ResultsMap.HOT_SPOTS);
        assertEquals(Map.of(type("p.Big"), MapFill.ERROR, type("p.Fine"), MapFill.INSIDE,
                method("p.K.top()"), MapFill.WARNING), coloring.fills());
        assertEquals("v(G) 25", english(() -> coloring.value().apply(type("p.Big"))));
        assertNull(coloring.value().apply(type("p.Fine")));
        final String worst = english(() -> coloring.details().apply(type("p.Big"))).getLast();
        assertTrue(worst, worst.startsWith("Worst method: big(), "));
        assertEquals(List.of("No hot spots"), english(() -> coloring.details().apply(type("p.Fine"))));
        assertFalse(coloring.byFile());
        assertNull(coloring.note());
    }

    public void testWithoutClassesTheMethodsAreGroupedByTheirFile() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.big()", 25.0);
        final MapColoring coloring = coloring(map(run), ResultsMap.HOT_SPOTS);
        assertEquals(Map.of(method("p.Big.big()"), MapFill.ERROR), coloring.fills());
        assertTrue(coloring.byFile());
        assertEquals("Methods", coloring.elements());
    }

    public void testAcceptedHotSpotsAreNotInTheMapUnlessTheyAreShown() {
        final MetricsRun run = sampleRun();
        final Acceptances accepted = Acceptances.of(List.of(
                new Acceptance(COMPLEXITY, "p.Big.big()", 25.0, null)));
        assertEquals(MapFill.WARNING, coloring(map(run, accepted, ChangeFrequency.NONE, null), ResultsMap.HOT_SPOTS)
                .fills().get(type("p.Big")));
    }

    public void testAMetricWithThresholdsHasItsZonesAndTheirLimits() {
        final MapColoring coloring = coloring(map(sampleRun()), COMPLEXITY.getId());
        assertEquals(Map.of(method("p.Big.big()"), MapFill.ERROR, method("p.Big.warn()"), MapFill.WARNING,
                method("p.Fine.fine()"), MapFill.INSIDE, method("p.K.top()"), MapFill.WARNING), coloring.fills());
        assertNull(coloring.legend().scale());
        assertEquals(List.of("OK", "Warning > 10", "Error > 20"),
                coloring.legend().entries().stream().map(MapLegend.Entry::text).toList());
        assertEquals("Elements: 2", coloring.legend().entries().get(1).detail());
        assertTrue(coloring.byFile());
        final String line = english(() -> coloring.details().apply(method("p.Big.big()"))).get(0);
        assertTrue(line, line.startsWith("v(G): 25 > error 20"));
    }

    public void testAMetricWithoutThresholdsHasAScaleWithItsRealEnds() {
        final MetricsRun run = new MetricsRun();
        final Metric metric = MethodMetrics.LINES_OF_CODE;
        final MetricInstance instance = profile.getMetricInstance(metric);
        assertNotNull(instance);
        for (ThresholdLevel level : ThresholdLevel.values()) {
            instance.setThreshold(Side.ABOVE, level, ThresholdSetting.OFF);
            instance.setThreshold(Side.BELOW, level, ThresholdSetting.OFF);
        }
        run.getResults(MetricLevel.METHOD).postValue(metric, "p.A.a()", 3.0);
        run.getResults(MetricLevel.METHOD).postValue(metric, "p.A.b()", 40.0);
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.A.c()", 1.0);
        final MapColoring coloring = coloring(map(run), metric.getId());
        assertEquals(Map.of(method("p.A.a()"), MapFill.STEP_1, method("p.A.b()"), MapFill.STEP_5,
                method("p.A.c()"), MapFill.NO_VALUE), coloring.fills());
        final MapLegend.Scale scale = coloring.legend().scale();
        assertNotNull(scale);
        assertEquals("3", scale.low());
        assertEquals("40", scale.high());
        assertEquals(List.of("No value"), coloring.legend().entries().stream().map(MapLegend.Entry::text).toList());
        assertEquals(List.of(metric.getAbbreviation() + ": no value"),
                english(() -> coloring.details().apply(method("p.A.c()"))));
    }

    /// Adds the file of each class and points the elements of the run to them
    private MetricsRun runWithCode() {
        final MetricsRun run = sampleRun();
        for (String name : List.of("Big", "Fine")) {
            final PsiJavaFile file = (PsiJavaFile) myFixture.addFileToProject("p/" + name + ".java",
                    "package p; class " + name + " { void big() {} void warn() {} }");
            final PsiClass type = file.getClasses()[0];
            run.getResults(MetricLevel.CLASS).setElementForMeasuredObject("p." + name, type);
            if ("Big".equals(name)) {
                run.getResults(MetricLevel.METHOD).setElementForMeasuredObject("p.Big.big()", type.getMethods()[0]);
                run.getResults(MetricLevel.METHOD).setElementForMeasuredObject("p.Big.warn()", type.getMethods()[1]);
            }
        }
        return run;
    }

    private static <T> T offTheEdt(Callable<T> work) throws Exception {
        final Future<T> future = ApplicationManager.getApplication().executeOnPooledThread(work);
        PlatformTestUtil.waitWithEventsDispatching("the work did not end", future::isDone, 20);
        return future.get();
    }

    public void testByCommitsEveryFileIsCountedNotOnlyThoseOfTheHotSpots() throws Exception {
        final FakeCommitCountProvider git = new FakeCommitCountProvider(Map.of("Big.java", 7, "Fine.java", 1))
                .install(getTestRootDisposable());
        final ResultsMap map = map(runWithCode(), Acceptances.NONE, ChangeFrequency.NONE, SINCE);
        final MapColorChoice commits = choice(map, ResultsMap.COMMITS);
        final MapColoring coloring = offTheEdt(() -> map.coloring(commits));
        assertEquals(List.of(SINCE), git.asked);
        assertEquals(Map.of(type("p.Big"), MapFill.STEP_5, type("p.Fine"), MapFill.STEP_1,
                method("p.K.top()"), MapFill.NO_VALUE), coloring.fills());
        assertEquals("7", coloring.value().apply(type("p.Big")));
        assertNotNull(coloring.legend().scale());
    }

    // It is not a map without commits: it says that they were not counted
    public void testCommitsThatCannotBeCountedAreTold() throws Exception {
        final FakeCommitCountProvider git = new FakeCommitCountProvider(Map.of()).install(getTestRootDisposable());
        git.problems = List.of("A shallow clone has no history.");
        final ResultsMap map = map(runWithCode(), Acceptances.NONE, ChangeFrequency.NONE, SINCE);
        final MapColorChoice commits = choice(map, ResultsMap.COMMITS);
        assertEquals("A shallow clone has no history.", offTheEdt(() -> {
            try {
                return "colored " + map.coloring(commits);
            } catch (MapException e) {
                return e.getMessage();
            }
        }));
    }

    public void testByPriorityAClassHasThatOfItsWorstMethod() throws Exception {
        new FakeCommitCountProvider(Map.of("Big.java", 4)).install(getTestRootDisposable());
        final MetricsRun run = runWithCode();
        final ChangeFrequency frequency = offTheEdt(() -> ChangeFrequencyCounter.count(getProject(), run,
                map(run).report().hotSpots(), SINCE));
        final ResultsMap map = map(run, Acceptances.NONE, frequency, SINCE);
        final MapColoring coloring = coloring(map, ResultsMap.PRIORITY);
        assertEquals("1", coloring.value().apply(type("p.Big")));      // 25 is 25 % over 20, in 4 commits
        assertEquals(MapFill.NO_VALUE, coloring.fills().get(type("p.Fine")));
        assertEquals(MapFill.NO_VALUE, coloring.fills().get(method("p.K.top()")));
        assertEquals(List.of("The commits of its file are not counted"),
                english(() -> coloring.details().apply(method("p.K.top()"))));
    }

    // MetricsDisplay: the tab is there with the results, and the menu of a column opens it with its metric
    public void testShowOnMapOpensTheTabColoredByTheMetric() {
        final MetricsDisplay display = display();
        assertEquals(ResultsMap.HOT_SPOTS, display.getMapPanel().colorId());
        final ResultsTable table = display.getTable(MetricLevel.METHOD);
        assertNotNull(table.showOnMap());
        table.showOnMap().accept(COMPLEXITY);
        assertTrue(display.isMapSelected());
        assertEquals(COMPLEXITY.getId(), display.getMapPanel().colorId());
        assertNull(display.getTable(MetricLevel.PACKAGE).showOnMap());
    }

    // Charts... of the toolbar are, in the map, those of the metric that colors it
    public void testTheChartsOfTheMapAreThoseOfItsMetric() {
        final ChartsProvider charts = ChartsProvider.getInstance();
        assertNotNull(charts);
        final MetricsDisplay display = display();
        display.getTabbedPane().setSelectedComponent(display.getMapPanel().getComponent());
        assertNull(display.columnToChart(charts));
        display.getMapPanel().colorBy(COMPLEXITY.getId());
        final MetricsDisplay.ChartedColumn charted = display.columnToChart(charts);
        assertNotNull(charted);
        assertEquals(COMPLEXITY.getId(), charted.columnId());
    }

    private @NotNull MetricsDisplay display() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), sampleRun(), profile);
        ResultsUpdates.waitForShown();
        return display;
    }
}
