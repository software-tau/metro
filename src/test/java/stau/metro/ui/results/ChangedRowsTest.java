package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.util.Pair;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.testFramework.TestActionEvent;
import stau.metro.catalog.Direction;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.export.ExportContent;
import stau.metro.hotspots.HotSpot;
import stau.metro.i18n.MetroBundle;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.MetricTableSpecification;
import stau.metro.testutil.TestMetric;
import stau.metro.thresholds.ThresholdResolver;
import stau.metro.ui.charts.ChangeSummary;

import javax.swing.table.JTableHeader;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// MTR-168: in a comparison, "Show Only Changed Rows" and the sorts by change and by relative change of a metric
/// column.
public class ChangedRowsTest extends MetricsDisplayTestCase {

    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;      // higher is worse
    private static final Metric MI = MethodMetrics.MAINTAINABILITY_INDEX;      // higher is better
    private static final Metric LOC = MethodMetrics.LINES_OF_CODE;
    private static final Metric CSA = ClassMetrics.CLASS_SIZE_ATTRIBUTES;      // neither
    private static final Metric WMC = ClassMetrics.WEIGHTED_METHOD_COMPLEXITY;

    private MetricsDisplay display;
    private final MetricDisplaySpecification specification = new MetricDisplaySpecification();

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        display = new MetricsDisplay(getProject());
    }

    // The values of a metric: element, value, element, value...
    private static MetricsResult values(Metric metric, Object... elementsAndValues) {
        return add(new MetricsResult(), metric, elementsAndValues);
    }

    private static MetricsResult add(MetricsResult results, Metric metric, Object... elementsAndValues) {
        for (int i = 0; i < elementsAndValues.length; i += 2) {
            results.postValue(metric, (String) elementsAndValues[i], ((Number) elementsAndValues[i + 1]).doubleValue());
        }
        return results;
    }

    private static MetricsProfile profileOf(Metric... metrics) {
        return new MetricsProfile("changes", Arrays.stream(metrics).map(MetricInstance::new).toList());
    }

    private static MetricTableModel compared(MetricTableSpecification specification, MetricsResult current,
                                             MetricsResult previous, Metric... metrics) {
        final MetricTableModel model =
                new MetricTableModel(current, MetricLevel.METHOD, specification, profileOf(metrics));
        model.setSnapshotResults(previous);
        return model;
    }

    private static MetricTableModel compared(MetricsResult current, MetricsResult previous, Metric... metrics) {
        return compared(new MetricTableSpecification(), current, previous, metrics);
    }

    private static int columnOf(MetricTableModel model, Metric metric) {
        for (int column = 0; column < model.getColumnCount(); column++) {
            if (model.getColumnId(column).equals(metric.getId())) {
                return column;
            }
        }
        throw new AssertionError("No column " + metric.getId());
    }

    private static Set<String> set(List<String> rows) {
        return new HashSet<>(rows);
    }

    // The filter

    public void testOnlyChangedRowsKeepsTheRowsWithAChange() {
        final MetricsResult current = add(values(CC, "Same.m()", 5, "Worse.m()", 7, "Added.m()", 3, "Loc.m()", 1),
                LOC, "Same.m()", 10, "Worse.m()", 10, "Added.m()", 1, "Loc.m()", 5);
        final MetricsResult previous = add(values(CC, "Same.m()", 5, "Worse.m()", 4, "Gone.m()", 9, "Loc.m()", 1),
                LOC, "Same.m()", 10, "Worse.m()", 10, "Gone.m()", 2, "Loc.m()", 6);
        final MetricTableModel model = compared(current, previous, CC, LOC);
        assertEquals(5, model.getRowCount());

        model.setChangedOnly(true);

        assertTrue(model.isChangedOnly());
        assertEquals(Set.of("Worse.m()", "Added.m()", "Gone.m()", "Loc.m()"), set(model.rowsNow()));
        // A change in a hidden column counts too, as worst first looks at every metric
        model.setColumnHidden(LOC.getId(), true);
        assertEquals(Set.of("Worse.m()", "Added.m()", "Gone.m()", "Loc.m()"), set(model.rowsNow()));

        model.setChangedOnly(false);
        assertEquals(5, model.getRowCount());
    }

    public void testWithoutAComparisonOnlyChangedRowsKeepsEveryRow() {
        final MetricTableModel model = new MetricTableModel(values(CC, "A.m()", 1, "B.m()", 2), MetricLevel.METHOD,
                new MetricTableSpecification(), profileOf(CC));

        model.setChangedOnly(true);
        assertEquals(2, model.getRowCount());

        model.setSnapshotResults(values(CC, "A.m()", 1, "B.m()", 3));
        assertEquals(List.of("B.m()"), model.rowsNow());
        model.setSnapshotResults(null);
        assertEquals(2, model.getRowCount());
    }

    // A metric turned on since the snapshot has values only now: it would make every row a change
    public void testAMetricWithValuesInOnlyOneRunChangesNoRow() {
        final MetricsResult current = add(values(CC, "A.m()", 1, "B.m()", 2), MI, "A.m()", 50, "B.m()", 60);
        final MetricTableModel model = compared(current, values(CC, "A.m()", 1, "B.m()", 2), CC, MI);

        model.setChangedOnly(true);

        assertEquals(List.of(), model.rowsNow());
        assertTrue(model.hasRows());
        assertFalse(model.hasSummaryRows());
    }

    // The rows found off the EDT with the rows of an update are those the model finds itself
    public void testTheChangesWorkedOutApartAreThoseOfTheModel() {
        final MetricsResult current = values(CC, "A.m()", 1, "B.m()", 2, "C.m()", 5);
        final MetricsResult previous = values(CC, "A.m()", 1, "B.m()", 3, "D.m()", 5);
        final MetricsProfile profile = profileOf(CC);

        assertEquals(Set.of("B.m()", "C.m()", "D.m()"),
                MetricTableModel.changedElements(current, previous, profile));
        assertEquals(Set.of(), MetricTableModel.changedElements(current, null, profile));
        final MetricTableModel.Rows rows = MetricTableModel.rows(current, previous, null, null, profile,
                MetricTableModel.Sort.WORST_FIRST);
        assertEquals(Set.of("B.m()", "C.m()", "D.m()"), rows.changed());
        final MetricTableModel model =
                new MetricTableModel(rows, MetricLevel.METHOD, new MetricTableSpecification(), profile);
        model.setChangedOnly(true);
        assertEquals(Set.of("B.m()", "C.m()", "D.m()"), set(model.rowsNow()));
    }

    // The sorts

    // The rows that worsen most first, then those that did not change, those that improved, the new, the removed and
    // those without a value
    public void testSortByChangePutsTheWorstChangeFirstWhenHigherIsWorse() {
        final MetricsResult current = add(values(CC, "Up5.m()", 10, "Up1.m()", 3, "Same.m()", 4, "Down2.m()", 1,
                "Added.m()", 8), LOC, "None.m()", 1);
        final MetricsResult previous = add(values(CC, "Up5.m()", 5, "Up1.m()", 2, "Same.m()", 4, "Down2.m()", 3,
                "Gone.m()", 6), LOC, "None.m()", 1);
        final MetricTableModel model = compared(current, previous, CC, LOC);

        model.sortByChange(columnOf(model, CC), false);

        assertEquals(List.of("Up5.m()", "Up1.m()", "Same.m()", "Down2.m()", "Added.m()", "Gone.m()", "None.m()"),
                model.rowsNow());
        assertEquals(columnOf(model, CC), model.getSortColumn());
        assertEquals(MetricTableModel.SortBy.CHANGE, model.getSortBy());
        assertFalse(model.isAscending());
    }

    public void testSortByChangePutsTheWorstChangeFirstWhenHigherIsBetter() {
        final MetricsResult current = values(MI, "Up5.m()", 60, "Down10.m()", 40, "Down1.m()", 49, "Same.m()", 50,
                "Added.m()", 10);
        final MetricsResult previous = values(MI, "Up5.m()", 55, "Down10.m()", 50, "Down1.m()", 50, "Same.m()", 50,
                "Gone.m()", 10);
        final MetricTableModel model = compared(current, previous, MI);

        model.sortByChange(columnOf(model, MI), false);
        assertEquals(List.of("Down10.m()", "Down1.m()", "Same.m()", "Up5.m()", "Added.m()", "Gone.m()"),
                model.rowsNow());

        model.sortByChange(columnOf(model, MI), true);   // -20%, -2%, 0, +9.1%
        assertEquals(List.of("Down10.m()", "Down1.m()", "Same.m()", "Up5.m()", "Added.m()", "Gone.m()"),
                model.rowsNow());
    }

    // Neither worse nor better: the biggest changes first, of either sign; also for a metric the catalog does not know
    public void testSortByChangeOfANeutralMetricPutsTheBiggestChangeFirst() {
        final Metric outside = TestMetric.outsideCatalog(MetricLevel.METHOD);
        for (Metric metric : List.of(CSA, outside)) {
            final MetricsResult current = values(metric, "Plus3.m()", 13, "Minus5.m()", 5, "Plus1.m()", 11,
                    "Same.m()", 10, "Added.m()", 1);
            final MetricsResult previous = values(metric, "Plus3.m()", 10, "Minus5.m()", 10, "Plus1.m()", 10,
                    "Same.m()", 10, "Gone.m()", 1);
            final MetricTableModel model = compared(current, previous, metric);

            model.sortByChange(columnOf(model, metric), false);
            assertEquals(metric.getId(),
                    List.of("Minus5.m()", "Plus3.m()", "Plus1.m()", "Same.m()", "Added.m()", "Gone.m()"),
                    model.rowsNow());

            model.sortByChange(columnOf(model, metric), true);   // -50%, +30%, +10%, 0
            assertEquals(metric.getId(),
                    List.of("Minus5.m()", "Plus3.m()", "Plus1.m()", "Same.m()", "Added.m()", "Gone.m()"),
                    model.rowsNow());
        }
    }

    // A metric that the catalog takes as neither worse nor better higher takes the side of its thresholds, when they
    // are all on one side
    public void testSortByChangeOfANeutralMetricWithThresholdsOnOneSideFollowsThem() {
        final MetricsResult current = values(CSA, "Plus3.m()", 13, "Minus5.m()", 5, "Plus1.m()", 11, "Same.m()", 10);
        final MetricsResult previous = values(CSA, "Plus3.m()", 10, "Minus5.m()", 10, "Plus1.m()", 10, "Same.m()", 10);
        final List<List<String>> expected = List.of(
                List.of("Plus3.m()", "Plus1.m()", "Same.m()", "Minus5.m()"),     // a limit above: higher is worse
                List.of("Minus5.m()", "Same.m()", "Plus1.m()", "Plus3.m()"),     // a limit below: higher is better
                List.of("Minus5.m()", "Plus3.m()", "Plus1.m()", "Same.m()"));    // both: the size of the change
        final List<List<Side>> sides = List.of(List.of(Side.ABOVE), List.of(Side.BELOW),
                List.of(Side.ABOVE, Side.BELOW));
        for (int i = 0; i < sides.size(); i++) {
            final MetricInstance instance = new MetricInstance(CSA);
            for (Side side : sides.get(i)) {
                instance.setThreshold(side, ThresholdLevel.WARNING,
                        new ThresholdSetting.Custom(side == Side.ABOVE ? 12 : 3));
            }
            assertEquals(List.of(Direction.HIGHER_IS_WORSE, Direction.HIGHER_IS_BETTER, Direction.NEUTRAL).get(i),
                    ThresholdResolver.direction(CSA, ThresholdResolver.effectiveLimits(instance)));
            final MetricTableModel model = new MetricTableModel(current, MetricLevel.METHOD,
                    new MetricTableSpecification(), new MetricsProfile("changes", List.of(instance)));
            model.setSnapshotResults(previous);

            model.sortByChange(columnOf(model, CSA), false);

            assertEquals(sides.get(i).toString(), expected.get(i), model.rowsNow());
        }
        // The catalog wins over the thresholds of a metric it gives a direction
        final MetricInstance cc = new MetricInstance(CC);
        cc.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(1));
        assertEquals(Direction.HIGHER_IS_WORSE, ThresholdResolver.direction(CC, ThresholdResolver.effectiveLimits(cc)));
    }

    // By relative change a change from 0 is infinite: worse than every finite worsening, or better than every finite
    // improvement; the same relative change goes by the change itself
    public void testSortByRelativeChangeTakesAChangeFromZeroAsInfinite() {
        final MetricsResult current = values(CC, "Half.m()", 15, "Double.m()", 4, "FromZero3.m()", 3,
                "FromZero1.m()", 1, "Zero.m()", 0, "Down.m()", 2, "Little.m()", 21, "ToNegative.m()", -2,
                "Big.m()", 30, "Small.m()", 3, "Added.m()", 1);
        final MetricsResult previous = values(CC, "Half.m()", 10, "Double.m()", 2, "FromZero3.m()", 0,
                "FromZero1.m()", 0, "Zero.m()", 0, "Down.m()", 4, "Little.m()", 20, "ToNegative.m()", 0,
                "Big.m()", 20, "Small.m()", 2, "Gone.m()", 1);
        final MetricTableModel model = compared(current, previous, CC);
        final int cc = columnOf(model, CC);

        model.sortByChange(cc, true);

        assertEquals(MetricTableModel.SortBy.RELATIVE_CHANGE, model.getSortBy());
        assertEquals(List.of("FromZero3.m()", "FromZero1.m()", "Double.m()", "Big.m()", "Half.m()", "Small.m()",
                "Little.m()", "Zero.m()", "Down.m()", "ToNegative.m()", "Added.m()", "Gone.m()"), model.rowsNow());

        model.sortByChange(cc, false);

        assertEquals(List.of("Big.m()", "Half.m()", "FromZero3.m()", "Double.m()", "FromZero1.m()", "Little.m()",
                "Small.m()", "Zero.m()", "Down.m()", "ToNegative.m()", "Added.m()", "Gone.m()"), model.rowsNow());
    }

    // Higher is better: a value that goes up from 0 improves infinitely, one that goes down from 0 worsens so
    public void testSortByRelativeChangeFromZeroFollowsTheDirection() {
        final MetricsResult current = values(MI, "UpFromZero.m()", 5, "DownFromZero.m()", -1, "Down.m()", 40,
                "Up.m()", 60, "Zero.m()", 0);
        final MetricsResult previous = values(MI, "UpFromZero.m()", 0, "DownFromZero.m()", 0, "Down.m()", 50,
                "Up.m()", 50, "Zero.m()", 0);
        final MetricTableModel model = compared(current, previous, MI);

        model.sortByChange(columnOf(model, MI), true);

        assertEquals(List.of("DownFromZero.m()", "Down.m()", "Zero.m()", "Up.m()", "UpFromZero.m()"),
                model.rowsNow());
    }

    // NaN is no value; infinities sort without throwing and without losing a row
    public void testSortByChangeCopesWithNaNAndInfinity() {
        final MetricsResult current = values(CC, "Nan.m()", Double.NaN, "Inf.m()", Double.POSITIVE_INFINITY,
                "BothInf.m()", Double.POSITIVE_INFINITY, "Up.m()", 3);
        final MetricsResult previous = values(CC, "Nan.m()", 1, "Inf.m()", 1, "BothInf.m()", Double.POSITIVE_INFINITY,
                "Up.m()", 2);
        for (boolean relative : List.of(false, true)) {
            final MetricTableModel model = compared(current, previous, CC);
            model.sortByChange(columnOf(model, CC), relative);
            assertEquals(List.of("Inf.m()", "Up.m()", "BothInf.m()", "Nan.m()"), model.rowsNow());
        }
    }

    public void testASortByChangeIsSavedAndNeedsAComparison() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        final MetricsResult current = values(CC, "Worse.m()", 9, "Error.m()", 25, "Better.m()", 1);
        final MetricsResult previous = values(CC, "Worse.m()", 2, "Error.m()", 25, "Better.m()", 3);
        final MetricTableModel model = compared(specification, current, previous, CC);
        final int cc = columnOf(model, CC);

        model.sortByChange(model.getElementColumn(), false);   // only a metric column
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        model.sortByChange(cc, false);

        assertEquals(CC.getId(), specification.getSortColumnId());
        assertEquals("change", specification.getSortBy());
        assertEquals(List.of("Worse.m()", "Error.m()", "Better.m()"), model.rowsNow());

        // Without the comparison the rows are worst first; with it again, by change again
        model.setSnapshotResults(null);
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        assertEquals(MetricTableModel.SortBy.VALUE, model.getSortBy());
        assertEquals(new MetricTableModel(current, MetricLevel.METHOD, new MetricTableSpecification(), profileOf(CC))
                .rowsNow(), model.rowsNow());
        model.sortByChange(cc, true);   // nothing to compare with
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        model.setSnapshotResults(previous);
        assertEquals(cc, model.getSortColumn());
        assertEquals(MetricTableModel.SortBy.CHANGE, model.getSortBy());
        assertEquals(List.of("Worse.m()", "Error.m()", "Better.m()"), model.rowsNow());

        // A sort by values forgets it
        model.changeSort(cc, true);
        assertEquals(MetricTableModel.SortBy.VALUE, model.getSortBy());
        assertNull(specification.getSortBy());
        assertEquals(List.of("Better.m()", "Worse.m()", "Error.m()"), model.rowsNow());
        model.sortByChange(cc, true);
        model.sortWorstFirst();
        assertNull(specification.getSortBy());
        assertEquals(MetricTableModel.SortBy.VALUE, model.getSortBy());
    }

    // The rows of an update, worked out off the EDT, are in the sort by change that the layout saves, as the model
    // sorts them itself, so that it does not sort them again in the EDT
    public void testRowsWorkedOutApartAreSortedByChangeAsTheModelSortsThem() {
        final MetricsResult current = values(CC, "A.m()", 9, "B.m()", 25, "C.m()", 1, "D.m()", 4);
        final MetricsResult previous = values(CC, "A.m()", 2, "B.m()", 25, "C.m()", 3, "E.m()", 1);
        final MetricsProfile profile = profileOf(CC);
        for (String by : List.of("change", "relative_change")) {
            final MetricTableSpecification specification = new MetricTableSpecification();
            specification.setSort(1, CC.getId(), false, by);
            final MetricTableModel sortedByItself = compared(specification, current, previous, CC);

            final MetricTableModel.Rows rows = MetricTableModel.rows(current, previous, null, null, profile,
                    MetricTableModel.Sort.of(specification));
            final MetricTableModel shown = new MetricTableModel(rows, MetricLevel.METHOD, specification, profile);

            assertEquals(by, MetricTableModel.SortBy.of(by), rows.sort().by());
            assertEquals(by, sortedByItself.rowsNow(), rows.order());
            assertEquals(by, sortedByItself.rowsNow(), shown.rowsNow());
            assertEquals(by, sortedByItself.getSortBy(), shown.getSortBy());
            // Without a snapshot the sort asked for is the default one
            assertEquals(MetricTableModel.Sort.WORST_FIRST, MetricTableModel.rows(current, null, null, null, profile,
                    MetricTableModel.Sort.of(specification)).sort());
        }
        // A sort by change saved on the element column is by name
        final MetricTableSpecification byElement = new MetricTableSpecification();
        byElement.setSort(0, "@element", true, "change");
        assertEquals(new MetricTableModel.Sort("@element", true), MetricTableModel.Sort.of(byElement));
    }

    // Large tables: the filter and the sorts are worked out off the EDT, as a sort by values and the name filter are

    private static MetricsResult largeSnapshot() {
        final MetricsResult previous = new MetricsResult();
        final MetricsResult current = largeMethodRun().getResults(MetricLevel.METHOD);
        int i = 0;
        for (String method : current.getMeasuredObjects()) {
            final double cc = current.getValueForMetric(CC, method);
            previous.postValue(CC, method, i % 7 == 0 ? cc + i % 5 - 2 : cc);
            previous.postValue(LOC, method, current.getValueForMetric(LOC, method));
            i++;
        }
        return previous;
    }

    public void testALargeTableFiltersAndSortsByChangeOffTheEdt() {
        final MetricsResult current = largeMethodRun().getResults(MetricLevel.METHOD);
        final MetricsResult previous = largeSnapshot();
        final MetricTableModelTest.ManualWorker worker = new MetricTableModelTest.ManualWorker();
        final MetricTableModel offEdt = compared(current, previous, CC, LOC);
        offEdt.workOffEdt(worker, () -> worker.workingChanges++);
        final MetricTableModel atOnce = compared(current, previous, CC, LOC);
        assertTrue(offEdt.worksOffEdt());
        final List<Consumer<MetricTableModel>> changes = List.of(
                model -> model.setChangedOnly(true),
                model -> model.sortByChange(columnOf(model, CC), false),
                model -> model.setNameFilter("parser"),
                model -> model.sortByChange(columnOf(model, CC), true),
                model -> model.setChangedOnly(false),
                model -> model.changeSort(columnOf(model, LOC), false),
                model -> model.setChangedOnly(true));
        for (Consumer<MetricTableModel> change : changes) {
            final List<String> before = offEdt.rowsNow();
            change.accept(atOnce);
            change.accept(offEdt);

            assertTrue(offEdt.isWorkingOutRows());
            assertEquals(before, offEdt.rowsNow());
            assertEquals(atOnce.getSortColumn(), offEdt.getSortColumn());
            assertEquals(atOnce.getSortBy(), offEdt.getSortBy());
            worker.last().finish();
            assertFalse(offEdt.isWorkingOutRows());
            assertEquals(atOnce.rowsNow(), offEdt.rowsNow());
        }
        assertEquals(changes.size(), worker.jobs.size());
        final List<String> shown = offEdt.rowsNow();
        assertFalse(shown.isEmpty());
        assertTrue(shown.size() < current.getMeasuredObjects().length / 2);
        assertTrue(shown.stream().allMatch(row -> !current.getValueForMetric(CC, row)
                .equals(previous.getValueForMetric(CC, row))));
    }

    // In the display

    private MetricTableModel model() {
        return (MetricTableModel) display.getTable(MetricLevel.METHOD).getModel();
    }

    private List<String> rows() {
        return model().rowsNow();
    }

    // A.error() changed, A.warning() and A.ok() did not
    private static MetricsRun previousOfCyclomatic() {
        final MetricsRun previous = new MetricsRun();
        previous.getResults(MetricLevel.METHOD).postValue(CC, "A.error()", 5.0);
        previous.getResults(MetricLevel.METHOD).postValue(CC, "A.warning()", 12.0);
        previous.getResults(MetricLevel.METHOD).postValue(CC, "A.ok()", 4.0);
        return previous;
    }

    private void showCompared(MetricsRun run) {
        display.setMetricsResults(specification, run, selectedProfile());
        ResultsUpdates.waitForShown();
        display.overlayWithDiff(previousOfCyclomatic());
        ResultsUpdates.waitForShown();
    }

    public void testTheFilterCombinesWithTheOneOfWarningsAndTheNameFilter() {
        display.setShowOnlyWarnings(true);
        final MetricsRun run = cyclomaticRun(23, 12, 4);
        showCompared(run);
        assertEquals(Set.of("A.error()", "A.warning()"), set(rows()));

        display.setShowOnlyChanged(true);
        assertTrue(display.isShowOnlyChanged());
        assertEquals(List.of("A.error()"), rows());

        display.getFilterField(MetricLevel.METHOD).setText("warn");
        assertEquals(List.of(), rows());
        display.getFilterField(MetricLevel.METHOD).setText("A.");
        assertEquals(List.of("A.error()"), rows());

        // The Total and the Average are those of the whole runs
        final ResultsFooter footer = display.getFooter(MetricLevel.METHOD);
        assertEquals(2, footer.getRowCount());
        assertEquals(Pair.create(39.0, 21.0), model().getSummaryValueAt(columnOf(model(), CC), true));

        // Every row, not only those with a warning: A.ok() did not change either
        display.setShowOnlyWarnings(false);
        display.updateMetricsResults(run);
        ResultsUpdates.waitForShown();
        assertTrue(display.isShowOnlyChanged());
        assertEquals(List.of("A.error()"), rows());
        display.setShowOnlyChanged(false);
        assertEquals(Set.of("A.error()", "A.warning()", "A.ok()"), set(rows()));
    }

    public void testTheFilterAppliesToTheSummaryToo() {
        showCompared(cyclomaticRun(23, 12, 4));
        assertEquals(List.of("A.error()", "A.warning()"), hotSpots());

        display.setShowOnlyChanged(true);
        assertEquals(List.of("A.error()"), hotSpots());
        display.setShowOnlyWarnings(true);
        display.updateMetricsResults(cyclomaticRun(23, 14, 4));
        ResultsUpdates.waitForShown();
        assertEquals("also after an update", List.of("A.error()", "A.warning()"), hotSpots());
        display.updateMetricsResults(cyclomaticRun(23, 12, 4));
        ResultsUpdates.waitForShown();
        assertEquals(List.of("A.error()"), hotSpots());

        display.setShowOnlyChanged(false);
        assertEquals(List.of("A.error()", "A.warning()"), hotSpots());
    }

    private List<String> hotSpots() {
        return ((HotSpotTableModel) display.getSummaryPanel().hotSpotTable().getModel()).hotSpotsInOrder().stream()
                .map(HotSpot::element).toList();
    }

    public void testRemovingTheComparisonTurnsTheFilterOff() {
        showCompared(cyclomaticRun(23, 12, 4));
        display.setShowOnlyChanged(true);
        assertEquals(List.of("A.error()"), rows());

        display.removeDiffOverlay();
        ResultsUpdates.waitForShown();

        assertFalse(display.isShowOnlyChanged());
        assertFalse(model().isChangedOnly());
        assertEquals(3, rows().size());
        display.setShowOnlyChanged(true);   // nothing to compare with
        assertFalse(display.isShowOnlyChanged());
        display.overlayWithDiff(previousOfCyclomatic());
        ResultsUpdates.waitForShown();
        assertEquals(3, rows().size());
    }

    // MTR-190: a run of the files changed since a reference did not measure the other files, whose methods only the
    // snapshot has: they are not removed, so they are no rows, nor changed ones, nor part of the Total. Since MTR-193
    // no package is compared with such a run, whose packages cover only those files: one only in the snapshot is no
    // row, and none is a changed row
    public void testAPartialRunDoesNotShowTheElementsItDidNotMeasureAsRemoved() {
        final MetricsRun previous = previousOfCyclomatic();
        previous.getResults(MetricLevel.METHOD).postValue(CC, "B.untouched()", 30.0);
        previous.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "untouched", 1.0);
        final MetricsRun run = cyclomaticRun(23, 12, 4);
        run.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "demo", 0.0);
        run.setScope(new ChangedFilesScope(getProject(), "main", null));
        display.setMetricsResults(specification, run, selectedProfile());
        ResultsUpdates.waitForShown();
        display.overlayWithDiff(previous);
        ResultsUpdates.waitForShown();

        assertEquals(Set.of("A.error()", "A.warning()", "A.ok()"), set(rows()));
        assertEquals(Pair.create(39.0, 21.0), model().getSummaryValueAt(columnOf(model(), CC), true));
        assertEquals(List.of("demo"), packageModel().rowsNow());
        display.setShowOnlyChanged(true);
        assertEquals(List.of("A.error()"), rows());
        assertEquals(List.of(), packageModel().rowsNow());
        display.getFilterField(MetricLevel.METHOD).setText("B.");
        assertEquals(List.of(), rows());
        display.setShowOnlyChanged(false);
        assertEquals(List.of(), rows());
        assertFalse(model().isHiddenByNameFilter("B.untouched()"));

        // A whole run measured every file: a method it does not have is gone
        display.getFilterField(MetricLevel.METHOD).setText("");
        display.setMetricsResults(specification, cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        display.overlayWithDiff(previous);
        ResultsUpdates.waitForShown();
        assertEquals(Set.of("A.error()", "A.warning()", "A.ok()", "B.untouched()"), set(rows()));
        display.setShowOnlyChanged(true);
        assertEquals(Set.of("A.error()", "B.untouched()"), set(rows()));
    }

    // MTR-190: a method gone from a class that the run measured was in a file it measured: it is removed, a changed row
    public void testAPartialRunShowsWhatIsGoneFromAClassItMeasuredAsRemoved() {
        final MetricsRun previous = previousOfCyclomatic();
        previous.getResults(MetricLevel.METHOD).postValue(CC, "A.gone()", 30.0);
        previous.getResults(MetricLevel.METHOD).postValue(CC, "A$1.run()", 3.0);
        previous.getResults(MetricLevel.METHOD).postValue(CC, "B.untouched()", 30.0);
        previous.getResults(MetricLevel.CLASS).postValue(CSA, "A", 1.0);
        final MetricsRun run = cyclomaticRun(23, 12, 4);
        run.getResults(MetricLevel.CLASS).postValue(CSA, "A", 1.0);
        run.setScope(new ChangedFilesScope(getProject(), "main", null));
        display.setMetricsResults(specification, run, selectedProfile());
        ResultsUpdates.waitForShown();
        display.overlayWithDiff(previous);
        ResultsUpdates.waitForShown();

        assertEquals(Set.of("A.error()", "A.warning()", "A.ok()", "A.gone()", "A$1.run()"), set(rows()));
        display.setShowOnlyChanged(true);
        assertEquals(Set.of("A.error()", "A.gone()", "A$1.run()"), set(rows()));
    }

    // MTR-190: the same in a large table, whose rows are worked out off the EDT, by the update and by the table
    public void testALargePartialRunDoesNotShowTheElementsItDidNotMeasureAsRemoved() {
        final MetricsRun run = largeMethodRun();
        run.setScope(new ChangedFilesScope(getProject(), "main", null));
        final MetricsRun previous = new MetricsRun();
        final MetricsResult methods = previous.getResults(MetricLevel.METHOD);
        final MetricsResult largeSnapshot = largeSnapshot();
        for (String method : largeSnapshot.getMeasuredObjects()) {
            methods.postValue(CC, method, largeSnapshot.getValueForMetric(CC, method));
            methods.postValue(LOC, method, largeSnapshot.getValueForMetric(LOC, method));
        }
        for (int i = 0; i < 100; i++) {
            methods.postValue(CC, "Parser1.untouched" + i + "()", 3.0);
        }
        display.setMetricsResults(specification, run, selectedProfile());
        ResultsUpdates.waitForShown();
        display.getFilterField(MetricLevel.METHOD).setText("parser1");
        display.overlayWithDiff(previous);
        ResultsUpdates.waitForShown();
        assertTrue(model().worksOffEdt());
        final List<String> filtered = rows();
        assertTrue(filtered.stream().noneMatch(row -> row.contains("untouched")));
        display.setShowOnlyChanged(true);
        ResultsUpdates.waitForShown();

        final List<String> changed = rows();
        assertFalse(changed.isEmpty());
        assertTrue(changed.stream().noneMatch(row -> row.contains("untouched")));
        display.setShowOnlyChanged(false);
        ResultsUpdates.waitForShown();
        assertEquals(filtered, rows());
        assertTrue(filtered.size() > changed.size());
        display.getFilterField(MetricLevel.METHOD).setText("untouched");
        ResultsUpdates.waitForShown();
        assertEquals(List.of(), rows());
        display.getFilterField(MetricLevel.METHOD).setText("");
        ResultsUpdates.waitForShown();
        assertEquals(run.getResults(MetricLevel.METHOD).getMeasuredObjects().length, rows().size());
    }

    // MTR-192: a snapshot of the files changed since a reference did not measure the other files: a method, a class or
    // a package of one of them that the run has and the snapshot does not is not new, only not compared. Its cells
    // show the value of the run alone, it is no changed row, and a sort by change puts it after the removed rows. A
    // method added to a class the snapshot measured is new. So whether the run is whole or of changed files too, as
    // two runs of Compare with Previous in a series of Only files changed since
    public void testAPartialSnapshotDoesNotShowTheElementsOfFilesItDidNotMeasureAsNew() {
        for (boolean partialRun : List.of(false, true)) {
            final MetricsRun previous = previousOfCyclomatic();
            previous.getResults(MetricLevel.METHOD).postValue(CC, "Z.old()", 1.0);
            previous.getResults(MetricLevel.METHOD).postValue(CC, "Z.gone()", 2.0);
            previous.getResults(MetricLevel.CLASS).postValue(CSA, "Z", 1.0);
            previous.setScopeKey("changed:main:project");
            final MetricsRun run = cyclomaticRun(23, 12, 4);
            run.getResults(MetricLevel.METHOD).postValue(CC, "Z.old()", 1.0);
            run.getResults(MetricLevel.METHOD).postValue(CC, "Z.added()", 3.0);
            run.getResults(MetricLevel.METHOD).postValue(CC, "B.untouched()", 30.0);
            run.getResults(MetricLevel.CLASS).postValue(CSA, "Z", 1.0);
            run.getResults(MetricLevel.CLASS).postValue(CSA, "B", 2.0);
            run.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "untouched", 1.0);
            if (partialRun) {
                run.setScope(new ChangedFilesScope(getProject(), "main", null));
            }
            display.setShowOnlyChanged(false);
            display.setMetricsResults(specification, run, selectedProfile());
            ResultsUpdates.waitForShown();
            display.overlayWithDiff(previous);
            ResultsUpdates.waitForShown();

            final MetricTableModel model = model();
            final int cc = columnOf(model, CC);
            assertEquals(30.0, model.getValueAt(model.getRowOfMeasuredObject("B.untouched()"), cc));
            assertEquals(Pair.create(3.0, null), model.getValueAt(model.getRowOfMeasuredObject("Z.added()"), cc));
            assertEquals(Pair.create(null, 2.0), model.getValueAt(model.getRowOfMeasuredObject("Z.gone()"), cc));
            model.sortByChange(cc, false);
            assertEquals(List.of("A.error()", "A.ok()", "A.warning()", "Z.old()", "Z.added()", "Z.gone()",
                    "B.untouched()"), rows());
            model.sortWorstFirst();
            display.setShowOnlyChanged(true);
            assertEquals(Set.of("A.error()", "Z.added()", "Z.gone()"), set(rows()));
            assertEquals(List.of(), packageModel().rowsNow());
            display.getFilterField(MetricLevel.METHOD).setText("untouched");
            assertEquals(List.of(), rows());
            assertTrue(model().isHiddenByChangedFilter("B.untouched()"));
            display.getFilterField(MetricLevel.METHOD).setText("");
        }
    }

    // MTR-192: neither does the Changes tab of the charts count a method of a file such a snapshot did not measure as
    // added, while a method added to a class it measured still is, nor does the footer compare the Total and the
    // Average of the run with those of a snapshot of only some files: it shows the values of the run alone. A snapshot
    // of every file compares both
    public void testAPartialSnapshotAddsNoElementOfAFileItDidNotMeasureToTheChartsNorComparesTheFooter() {
        for (boolean partialSnapshot : List.of(false, true)) {
            final MetricsRun previous = previousOfCyclomatic();
            previous.getResults(MetricLevel.METHOD).postValue(CC, "Z.old()", 1.0);
            previous.getResults(MetricLevel.CLASS).postValue(CSA, "Z", 1.0);
            if (partialSnapshot) {
                previous.setScopeKey("changed:main:project");
            }
            final MetricsRun run = cyclomaticRun(23, 12, 4);
            run.getResults(MetricLevel.METHOD).postValue(CC, "Z.old()", 1.0);
            run.getResults(MetricLevel.METHOD).postValue(CC, "Z.added()", 3.0);
            run.getResults(MetricLevel.METHOD).postValue(CC, "B.untouched()", 30.0);
            run.getResults(MetricLevel.CLASS).postValue(CSA, "Z", 1.0);
            run.getResults(MetricLevel.CLASS).postValue(CSA, "B", 2.0);
            display.setMetricsResults(specification, run, selectedProfile());
            ResultsUpdates.waitForShown();
            display.overlayWithDiff(previous);
            ResultsUpdates.waitForShown();

            final MetricTableModel model = model();
            final int cc = columnOf(model, CC);
            // MTR-193: through the source the charts dialog opens with, as Charts... does
            final ChartData chart = new TableChartSource(model, cc, (metric, snapshot) -> true).data(CC);
            final ChangeSummary summary = ChangeSummary.of(chart.elements(), Direction.HIGHER_IS_WORSE);
            assertEquals(partialSnapshot ? 1 : 2, summary.added());
            // the zones of now and the total leave out the method that is not compared: the snapshot has no value of it
            assertEquals(partialSnapshot ? 1 : 2, summary.after().error());
            assertEquals(chart.elements().size() - (partialSnapshot ? 1 : 0), summary.total());
            assertTrue(chart.hasSnapshot());
            assertTrue(model.hasSnapshotFor(CC));
            final ChartElement untouched = chart.elements().stream()
                    .filter(element -> element.name().equals("B.untouched()")).findFirst().orElseThrow();
            assertEquals(30.0, untouched.current());
            assertNull(untouched.previous());
            assertEquals(partialSnapshot, untouched.notCompared());
            final ChartElement added = chart.elements().stream()
                    .filter(element -> element.name().equals("Z.added()")).findFirst().orElseThrow();
            assertFalse(added.notCompared());
            final MetricsResult methods = run.getResults(MetricLevel.METHOD);
            final Double total = methods.getTotalForMetric(CC);
            final Double average = methods.getAverageForMetric(CC);
            if (partialSnapshot) {
                assertEquals(total, model.getSummaryValueAt(cc, true));
                assertEquals(average, model.getSummaryValueAt(cc, false));
            } else {
                final MetricsResult before = previous.getResults(MetricLevel.METHOD);
                assertEquals(Pair.create(total, before.getTotalForMetric(CC)), model.getSummaryValueAt(cc, true));
                assertEquals(Pair.create(average, before.getAverageForMetric(CC)),
                        model.getSummaryValueAt(cc, false));
            }
        }
    }

    // MTR-192: the same in a large table, whose rows are worked out off the EDT, by the update and by the table: the
    // methods of Writer1, a class the snapshot did not measure, are not new; Parser2.m200(), added to a class it
    // measured, is
    public void testALargePartialSnapshotDoesNotShowTheElementsOfFilesItDidNotMeasureAsNew() {
        final MetricsRun run = largeMethodRun();
        run.getResults(MetricLevel.CLASS).postValue(CSA, "Parser2", 1.0);
        run.getResults(MetricLevel.CLASS).postValue(CSA, "Writer1", 1.0);
        final MetricsRun previous = new MetricsRun();
        previous.setScopeKey("changed:main:project");
        previous.getResults(MetricLevel.CLASS).postValue(CSA, "Parser2", 1.0);
        final MetricsResult methods = previous.getResults(MetricLevel.METHOD);
        final MetricsResult largeSnapshot = largeSnapshot();
        for (String method : largeSnapshot.getMeasuredObjects()) {
            if (!method.startsWith("Writer1.") && !method.equals("Parser2.m200()")) {
                methods.postValue(CC, method, largeSnapshot.getValueForMetric(CC, method));
                methods.postValue(LOC, method, largeSnapshot.getValueForMetric(LOC, method));
            }
        }
        methods.postValue(CC, "Gone.m()", 3.0);
        methods.postValue(LOC, "Gone.m()", 3.0);
        display.setMetricsResults(specification, run, selectedProfile());
        ResultsUpdates.waitForShown();
        display.overlayWithDiff(previous);
        ResultsUpdates.waitForShown();
        assertTrue(model().worksOffEdt());

        display.setShowOnlyChanged(true);
        ResultsUpdates.waitForShown();
        final List<String> changed = rows();
        assertTrue(changed.contains("Parser2.m200()"));
        assertTrue(changed.contains("Gone.m()"));
        assertTrue(changed.stream().noneMatch(row -> row.startsWith("Writer1.")));
        display.setShowOnlyChanged(false);
        ResultsUpdates.waitForShown();
        model().sortByChange(columnOf(model(), CC), false);
        ResultsUpdates.waitForShown();

        final List<String> sorted = rows();
        assertEquals(2_501, sorted.size());
        final List<String> notCompared = sorted.subList(sorted.size() - 50, sorted.size());
        assertTrue(notCompared.toString(), notCompared.stream().allMatch(row -> row.startsWith("Writer1.")));
        assertEquals("Gone.m()", sorted.get(sorted.size() - 51));
        assertEquals("Parser2.m200()", sorted.get(sorted.size() - 52));
        assertTrue(model().getValueAt(model().getRowOfMeasuredObject("Writer1.m101()"), columnOf(model(), CC))
                instanceof Double);
    }

    // MTR-193: when the run or the snapshot is of the files changed since a reference, the value of a package covers
    // only some of its files on one side, so no package is compared: its cells show the value of the run alone, it is
    // no changed row nor added in the Changes chart, a sort by change puts it with those not compared, the footer shows
    // the Total and the Average of the run alone, and a package only in the snapshot is no removed row. Two runs of
    // every file compare them all as before, and the methods are compared in all four cases
    public void testNoAggregateIsComparedWhenEitherSideIsPartial() {
        final Metric cycles = PackageMetrics.NUM_CYCLIC_DEPENDENCIES;
        for (boolean partialRun : List.of(false, true)) {
            for (boolean partialSnapshot : List.of(false, true)) {
                final String combination = "partial run " + partialRun + ", partial snapshot " + partialSnapshot;
                final MetricsRun previous = previousOfCyclomatic();
                previous.getResults(MetricLevel.PACKAGE).postValue(cycles, "demo", 1.0);
                previous.getResults(MetricLevel.PACKAGE).postValue(cycles, "gone", 2.0);
                if (partialSnapshot) {
                    previous.setScopeKey("changed:main:project");
                }
                final MetricsRun run = cyclomaticRun(23, 12, 4);
                run.getResults(MetricLevel.PACKAGE).postValue(cycles, "demo", 3.0);
                run.getResults(MetricLevel.PACKAGE).postValue(cycles, "added", 4.0);
                if (partialRun) {
                    run.setScope(new ChangedFilesScope(getProject(), "main", null));
                }
                display.setShowOnlyChanged(false);
                display.setMetricsResults(specification, run, selectedProfile());
                ResultsUpdates.waitForShown();
                display.overlayWithDiff(previous);
                ResultsUpdates.waitForShown();

                final boolean compared = !partialRun && !partialSnapshot;
                final MetricTableModel packages = packageModel();
                final int column = columnOf(packages, cycles);
                final MetricsResult now = run.getResults(MetricLevel.PACKAGE);
                final MetricsResult before = previous.getResults(MetricLevel.PACKAGE);
                if (compared) {
                    assertEquals(combination, Set.of("demo", "added", "gone"), set(packages.rowsNow()));
                    assertEquals(combination, Pair.create(3.0, 1.0),
                            packages.getValueAt(packages.getRowOfMeasuredObject("demo"), column));
                    assertEquals(combination, Pair.create(null, 2.0),
                            packages.getValueAt(packages.getRowOfMeasuredObject("gone"), column));
                    assertEquals(combination, Pair.create(now.getTotalForMetric(cycles),
                            before.getTotalForMetric(cycles)), packages.getSummaryValueAt(column, true));
                    assertEquals(combination, Pair.create(now.getAverageForMetric(cycles),
                            before.getAverageForMetric(cycles)), packages.getSummaryValueAt(column, false));
                } else {
                    assertEquals(combination, Set.of("demo", "added"), set(packages.rowsNow()));
                    assertEquals(combination, 3.0,
                            packages.getValueAt(packages.getRowOfMeasuredObject("demo"), column));
                    assertEquals(combination, 4.0,
                            packages.getValueAt(packages.getRowOfMeasuredObject("added"), column));
                    assertEquals(combination, now.getTotalForMetric(cycles), packages.getSummaryValueAt(column, true));
                    assertEquals(combination, now.getAverageForMetric(cycles),
                            packages.getSummaryValueAt(column, false));
                }
                // The Changes tab of the charts, through the source the charts dialog opens with: not offered when
                // no package is compared
                final ChartData chart = new TableChartSource(packages, column, (metric, snapshot) -> true)
                        .data(cycles);
                assertEquals(combination, compared, chart.hasSnapshot());
                assertEquals(combination, compared, packages.hasSnapshotFor(cycles));
                final ChangeSummary summary = ChangeSummary.of(chart.elements(), chart.direction());
                assertEquals(combination, compared ? 1 : 0, summary.added());
                assertEquals(combination, compared ? 1 : 0, summary.removed());
                if (!compared) {
                    assertEquals(combination, List.of(), summary.ranking());
                    assertNull(combination, summary.statsBefore());
                    assertNull(combination, summary.statsAfter());
                    assertEquals(combination, 0, summary.total());
                    assertTrue(combination, chart.elements().stream().allMatch(ChartElement::notCompared));
                }
                // The sort by change
                packages.sortByChange(column, false);
                assertEquals(combination, compared ? List.of("demo", "added", "gone") : List.of("added", "demo"),
                        packageModel().rowsNow());
                packages.sortWorstFirst();
                // "Only changed rows", with the name filter
                display.setShowOnlyChanged(true);
                assertEquals(combination, compared ? Set.of("demo", "added", "gone") : Set.of(),
                        set(packageModel().rowsNow()));
                display.getFilterField(MetricLevel.PACKAGE).setText("demo");
                assertEquals(combination, compared ? List.of("demo") : List.of(), packageModel().rowsNow());
                assertEquals(combination, !compared, packageModel().isHiddenByChangedFilter("demo"));
                display.getFilterField(MetricLevel.PACKAGE).setText("");
                display.setShowOnlyChanged(false);
                // The methods are compared all the same
                assertEquals(combination, Pair.create(23.0, 5.0),
                        model().getValueAt(model().getRowOfMeasuredObject("A.error()"), columnOf(model(), CC)));
            }
        }
    }

    // MTR-193: the same in a large table of packages, whose rows are worked out off the EDT, by the update and by the
    // table: with a partial run or a partial snapshot no package is a changed row nor a removed one, and a sort by
    // change keeps them all with those not compared, by name; two runs of every file compare them
    public void testALargeTableComparesNoAggregateWhenEitherSideIsPartial() {
        final Metric cycles = PackageMetrics.NUM_CYCLIC_DEPENDENCIES;
        for (int partial = 0; partial < 3; partial++) {
            final String combination = List.of("full", "partial run", "partial snapshot").get(partial);
            final MetricsRun run = cyclomaticRun(23, 12, 4);
            final MetricsRun previous = previousOfCyclomatic();
            final MetricsResult now = run.getResults(MetricLevel.PACKAGE);
            final MetricsResult before = previous.getResults(MetricLevel.PACKAGE);
            for (int i = 0; i < 2_500; i++) {
                now.postValue(cycles, "p" + i, i % 5);
                before.postValue(cycles, "p" + i, i % 7 == 0 ? i % 5 + 1 : i % 5);
            }
            before.postValue(cycles, "gone", 1.0);
            if (partial == 1) {
                run.setScope(new ChangedFilesScope(getProject(), "main", null));
            } else if (partial == 2) {
                previous.setScopeKey("changed:main:project");
            }
            display.setShowOnlyChanged(false);
            display.setMetricsResults(specification, run, selectedProfile());
            ResultsUpdates.waitForShown();
            display.overlayWithDiff(previous);
            ResultsUpdates.waitForShown();
            assertTrue(combination, packageModel().worksOffEdt());
            final int column = columnOf(packageModel(), cycles);

            display.setShowOnlyChanged(true);
            ResultsUpdates.waitForShown();
            final List<String> changed = packageModel().rowsNow();
            if (partial == 0) {
                assertEquals(combination, 359, changed.size());   // 358 changed, and the one gone
                assertTrue(combination, changed.contains("gone"));
            } else {
                assertEquals(combination, List.of(), changed);
            }
            display.setShowOnlyChanged(false);
            ResultsUpdates.waitForShown();
            packageModel().sortByChange(column, false);
            ResultsUpdates.waitForShown();

            final List<String> sorted = packageModel().rowsNow();
            if (partial == 0) {
                assertEquals(combination, 2_501, sorted.size());
                assertEquals(combination, "gone", sorted.get(sorted.size() - 1));
            } else {
                final List<String> byName = new ArrayList<>(Arrays.asList(now.getMeasuredObjects()));
                byName.sort(StringUtil::naturalCompare);
                assertEquals(combination, byName, sorted);
                assertTrue(combination, packageModel().getValueAt(packageModel().getRowOfMeasuredObject("p7"),
                        column) instanceof Double);
            }
            packageModel().sortWorstFirst();
            ResultsUpdates.waitForShown();
        }
    }

    private MetricTableModel packageModel() {
        return (MetricTableModel) display.getTable(MetricLevel.PACKAGE).getModel();
    }

    // MTR-120 and MTR-169: an export of the rows shown, Copy and Copy as Markdown take only the changed rows
    public void testTheExportOfTheRowsShownAndTheCopiesTakeOnlyTheChangedRows() {
        final MetricsRun run = cyclomaticRun(23, 12, 4);
        showCompared(run);
        display.setShowOnlyChanged(true);

        final MetricsDisplay.Shown shown = display.shown();
        assertNotNull(shown);
        assertEquals(List.of("A.error()"), shown.rows().get(MetricLevel.METHOD));
        final MetricsRun exported = ExportContent.SHOWN_ROWS.runToExport(shown.run(), shown.rows());
        assertEquals(List.of("A.error()"),
                Arrays.asList(exported.getResults(MetricLevel.METHOD).getMeasuredObjects()));

        final ResultsTable table = display.getTable(MetricLevel.METHOD);
        table.selectAll();
        assertEquals(1, table.getSelectedRowCount());
        final String copied = TableCopy.of(table).text();
        assertEquals(2, copied.split("\n").length);   // the header and the changed row
        assertTrue(copied, copied.contains("A.error()"));
        final String markdown = TableMarkdown.selection(table);
        assertEquals(3, markdown.split("\n").length);   // the header, its rule and the changed row
        assertTrue(markdown, markdown.contains("A.error()"));
    }

    // The Summary keeps a class that did not change with its method that did. Show in Table shows the row of the class:
    // the filter, which hides it there, is turned off
    public void testShowInTableOfAnUnchangedRowTurnsTheFilterOff() {
        final MetricsRun run = cyclomaticRun(23, 12, 4);
        run.getResults(MetricLevel.CLASS).postValue(WMC, "A", 500.0);
        display.setMetricsResults(specification, run, selectedProfile());
        ResultsUpdates.waitForShown();
        final MetricsRun previous = previousOfCyclomatic();
        previous.getResults(MetricLevel.CLASS).postValue(WMC, "A", 500.0);
        display.overlayWithDiff(previous);
        ResultsUpdates.waitForShown();
        display.setShowOnlyChanged(true);
        final ResultsTable table = display.getTable(MetricLevel.CLASS);
        final MetricTableModel classes = (MetricTableModel) table.getModel();
        assertEquals(List.of(), classes.rowsNow());
        assertEquals(Set.of("A", "A.error()"), set(hotSpots()));
        final HotSpotTable hotSpots = display.getSummaryPanel().hotSpotTable();
        assertEquals("A", hotSpots.getValueAt(0, HotSpotTableModel.ELEMENT_COLUMN));
        assertTrue(classes.isHiddenByChangedFilter("A"));
        assertFalse(classes.isHiddenByNameFilter("A"));

        assertTrue(hotSpots.showInTable(0));

        assertFalse(display.isShowOnlyChanged());
        assertEquals(List.of("A"), classes.rowsNow());
        assertEquals("A", classes.getMeasuredObjectAtRow(table.getSelectedRow()));
    }

    // The menu of a metric column sorts by change only in a comparison
    public void testTheMenuOfAMetricColumnSortsByChangeInAComparison() {
        english(() -> {
            display.setMetricsResults(specification, cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            final ResultsTable table = display.getTable(MetricLevel.METHOD);
            final int column = table.convertColumnIndexToView(columnOf(model(), CC));
            assertFalse(menuTexts(table, column).contains("Sort by Change"));

            display.overlayWithDiff(previousOfCyclomatic());
            ResultsUpdates.waitForShown();
            final List<String> texts = menuTexts(table, column);
            assertEquals(texts.indexOf("Sort Descending") + 1, texts.indexOf("Sort by Change"));
            assertEquals(texts.indexOf("Sort Descending") + 2, texts.indexOf("Sort by Relative Change"));
            assertFalse(menuTexts(table, table.convertColumnIndexToView(model().getElementColumn()))
                    .contains("Sort by Change"));

            perform(table, column, "Sort by Change");
            assertEquals(MetricTableModel.SortBy.CHANGE, model().getSortBy());
            assertEquals("A.error()", rows().get(0));
            assertEquals("change", specification.getSpecification(MetricLevel.METHOD).getSortBy());
            perform(table, column, "Sort by Relative Change");
            assertEquals(MetricTableModel.SortBy.RELATIVE_CHANGE, model().getSortBy());
        });
        spanish(() -> {
            final ResultsTable table = display.getTable(MetricLevel.METHOD);
            final List<String> texts = menuTexts(table, table.convertColumnIndexToView(columnOf(model(), CC)));
            assertTrue(texts.toString(), texts.contains("Ordenar por cambio"));
            assertTrue(texts.toString(), texts.contains("Ordenar por cambio relativo"));
        });
    }

    // The header names the change a column sorts by; a click on it sorts by its values again, as a first click does
    public void testTheHeaderShowsASortByChangeAndAClickSortsByValuesAgain() {
        showCompared(cyclomaticRun(23, 12, 4));
        final ResultsTable table = display.getTable(MetricLevel.METHOD);
        final int column = table.convertColumnIndexToView(columnOf(model(), CC));
        final String name = table.getColumnName(column);
        assertEquals(name, header(table, column));

        perform(table, column, MetroBundle.message("column.sort.change"));
        assertEquals(name + " \u0394", header(table, column));
        perform(table, column, MetroBundle.message("column.sort.relative-change"));
        assertEquals(name + " \u0394%", header(table, column));
        assertFalse(model().isAscending());

        clickHeader(table, column);

        // Higher values of v(G) are worse: high to low, as the first click, not the other way of the sort by change
        assertEquals(MetricTableModel.SortBy.VALUE, model().getSortBy());
        assertEquals(columnOf(model(), CC), model().getSortColumn());
        assertFalse(model().isAscending());
        assertEquals(List.of("A.error()", "A.warning()", "A.ok()"), rows());
        assertEquals(name, header(table, column));
        clickHeader(table, column);
        assertTrue(model().isAscending());
    }

    private static String header(ResultsTable table, int viewColumn) {
        return table.getColumnModel().getColumn(viewColumn).getHeaderRenderer()
                .getTableCellRendererComponent(table, table.getColumnName(viewColumn), false, false, -1, viewColumn)
                .toString();
    }

    private static void clickHeader(ResultsTable table, int viewColumn) {
        final JTableHeader header = table.getTableHeader();
        final Rectangle cell = header.getHeaderRect(viewColumn);
        for (MouseListener listener : header.getMouseListeners()) {
            if (listener instanceof MetricTableHeaderMouseListener click) {
                click.mouseClicked(new MouseEvent(header, MouseEvent.MOUSE_CLICKED, 0, 0, (int) cell.getCenterX(),
                        (int) cell.getCenterY(), 1, false, MouseEvent.BUTTON1));
                return;
            }
        }
        throw new AssertionError("No header listener");
    }

    private List<String> menuTexts(ResultsTable table, int viewColumn) {
        final List<String> texts = new ArrayList<>();
        for (AnAction item :
                ColumnMenu.create(getProject(), table, viewColumn).getChildActionsOrStubs()) {
            texts.add(item.getTemplatePresentation().getText());
        }
        return texts;
    }

    private void perform(ResultsTable table, int viewColumn, String text) {
        for (AnAction item :
                ColumnMenu.create(getProject(), table, viewColumn).getChildActionsOrStubs()) {
            if (text.equals(item.getTemplatePresentation().getText())) {
                item.actionPerformed(TestActionEvent.createTestEvent(item));
                return;
            }
        }
        throw new AssertionError("No item " + text);
    }

    // The tooltip of a changed cell

    public void testTheTooltipOfAChangedCellGivesTheChange() {
        english(() -> {
            assertEquals("Worse by +3 (+25%): now 15, before 12",
                    MetricCellRenderer.diffText(CC, Direction.HIGHER_IS_WORSE, Pair.create(15.0, 12.0), false));
            assertEquals("Better by -2 (-50%): now 2, before 4",
                    MetricCellRenderer.diffText(CC, Direction.HIGHER_IS_WORSE, Pair.create(2.0, 4.0), false));
            // A change from 0 has no relative change
            assertEquals("Worse by +3: now 3, before 0",
                    MetricCellRenderer.diffText(CC, Direction.HIGHER_IS_WORSE, Pair.create(3.0, 0.0), false));
            // A ratio changes in percentage points
            assertEquals("Better by +10 pp (+25%): now 50.00%, before 40.00%",
                    MetricCellRenderer.diffText(ClassMetrics.PERCENT_METHODS_JAVADOCED, Direction.HIGHER_IS_BETTER,
                            Pair.create(0.5, 0.4), false));
            assertEquals("Worse by -10 pp (-20%): now 40.00%, before 50.00%",
                    MetricCellRenderer.diffText(ClassMetrics.PERCENT_METHODS_JAVADOCED, Direction.HIGHER_IS_BETTER,
                            Pair.create(0.4, 0.5), false));
            // A metric that is neither good nor bad only changes
            assertEquals("Changed by +3 (+25%): now 15, before 12",
                    MetricCellRenderer.diffText(CC, Direction.NEUTRAL, Pair.create(15.0, 12.0), false));
            // A saturated value is more than it shows: no change to speak of
            final Metric npath = MethodMetrics.NPATH_COMPLEXITY;
            final double saturation = npath.getSaturation();
            assertFalse(MetricCellRenderer.diffText(npath, Direction.HIGHER_IS_WORSE, Pair.create(saturation, 10.0),
                    false).contains("by"));
            assertNull(MetricCellRenderer.diffText(CC, Direction.HIGHER_IS_WORSE, Pair.create(3.0, 3.0), false));
            // A change too small to show is not given as "+0 (+0%)"
            assertEquals("Changed: now 1, before 1",
                    MetricCellRenderer.diffText(CC, Direction.HIGHER_IS_WORSE, Pair.create(1.0000001, 1.0), false));
            assertEquals("Changed: now 50.00%, before 50.00%",
                    MetricCellRenderer.diffText(ClassMetrics.PERCENT_METHODS_JAVADOCED, Direction.HIGHER_IS_BETTER,
                            Pair.create(0.5000001, 0.5), false));
        });
        // The numbers of the plugin language, as in an Average row
        spanish(() -> {
            assertEquals("Peor en +2,5 (+50\u00A0%): ahora 7,50, antes 5,00",
                    MetricCellRenderer.diffText(CC, Direction.HIGHER_IS_WORSE, Pair.create(7.5, 5.0), true));
            assertEquals("Mejor en -2,5 (-33,3\u00A0%): ahora 5,00, antes 7,50",
                    MetricCellRenderer.diffText(CC, Direction.HIGHER_IS_WORSE, Pair.create(5.0, 7.5), true));
            assertEquals("Nuevo: ahora 4, antes sin valor",
                    MetricCellRenderer.diffText(CC, Direction.HIGHER_IS_WORSE, Pair.create(4.0, null), false));
            assertEquals("Eliminado: antes 4, ahora sin valor",
                    MetricCellRenderer.diffText(CC, Direction.HIGHER_IS_WORSE, Pair.create(null, 4.0), false));
        });
    }
}
