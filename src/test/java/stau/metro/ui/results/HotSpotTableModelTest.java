package stau.metro.ui.results;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.testutil.HotSpotFixture;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;

import javax.swing.RowSorter;
import javax.swing.SortOrder;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static stau.metro.testutil.HotSpotFixture.type;
import static stau.metro.testutil.Languages.english;

public class HotSpotTableModelTest extends BasePlatformTestCase {

    private static List<HotSpotGroup> nestedGroups() {
        return HotSpotGroups.group(HotSpotFixture.nested(), HotSpotFixture.TYPES);
    }

    private static HotSpotTableModel nested(boolean snapshot) {
        return new HotSpotTableModel(nestedGroups(), snapshot, Set.of());
    }

    private static List<String> rows(HotSpotTableModel model) {
        final List<String> rows = new ArrayList<>();
        for (int row = 0; row < model.getRowCount(); row++) {
            rows.add(model.elementAt(row));
        }
        return rows;
    }

    private static RowSorter.SortKey key(int column, SortOrder order) {
        return new RowSorter.SortKey(column, order);
    }

    // R2-6: the project row is shown in the plugin language, as in its results table; its key does not change
    public void testTheProjectRowIsShownInThePluginLanguage() {
        final HotSpot project = new HotSpot(MetricLevel.PROJECT, "project", List.of(
                new Crossing(ProjectMetrics.LINES_OF_CODE, 30, new Limit(Side.ABOVE, ThresholdLevel.WARNING, 20,
                        Source.REFERENCE), Severity.WARNING, 0.5)), Change.NEW);
        final HotSpotTableModel model = new HotSpotTableModel(HotSpotGroups.group(List.of(project), Map.of()),
                false, Set.of());

        assertEquals("Proyecto", StauLocale.withOverride(StauLocale.SPANISH, () -> model.getValueAt(0, HotSpotTableModel.ELEMENT_COLUMN)));
        assertEquals("project", model.hotSpotAt(0).element());
    }

    public void testClassesStartCollapsed() {
        final HotSpotTableModel model = nested(false);
        assertEquals(List.of("p.Util", "p.Big", "p.KKt.top()"), rows(model));
        assertTrue(model.isNested());
        assertEquals(2, model.methodCount(0));
        assertFalse(model.isExpanded(0));
        assertEquals(0, model.methodCount(2));
    }

    public void testAContextRowHasNoSeverityExcessCountOrChange() {
        english(() -> {
            final HotSpotTableModel model = nested(true);
            assertNull(model.hotSpotAt(0));
            assertNull(model.getValueAt(0, HotSpotTableModel.SEVERITY_COLUMN));
            assertEquals("p.Util", model.getValueAt(0, HotSpotTableModel.ELEMENT_COLUMN));
            assertEquals("class", model.getValueAt(0, HotSpotTableModel.LEVEL_COLUMN));
            assertNull(model.getValueAt(0, HotSpotTableModel.EXCESS_COLUMN));
            assertNull(model.getValueAt(0, HotSpotTableModel.COUNT_COLUMN));
            assertEquals("methods beyond thresholds: 2 · in error: 1",
                    model.getValueAt(0, HotSpotTableModel.EXPLANATION_COLUMN));
            assertEquals("", model.getValueAt(0, HotSpotTableModel.CHANGE_COLUMN));
        });
    }

    public void testAClassHotSpotSaysHowManyMethodsItHas() {
        english(() -> {
            final HotSpotTableModel model = nested(false);
            assertEquals(Severity.ERROR, model.getValueAt(1, HotSpotTableModel.SEVERITY_COLUMN));
            assertEquals(1.0, model.getValueAt(1, HotSpotTableModel.EXCESS_COLUMN));
            assertEquals(1, model.getValueAt(1, HotSpotTableModel.COUNT_COLUMN));
            assertEquals("v(G) 40 > error 20 · methods beyond thresholds: 2",
                    model.getValueAt(1, HotSpotTableModel.EXPLANATION_COLUMN));
            final HotSpotTableModel alone = new HotSpotTableModel(HotSpotGroups.group(
                    List.of(type(MetricLevel.CLASS, "p.Big", 40)), HotSpotFixture.TYPES), false, Set.of());
            assertEquals("v(G) 40 > error 20", alone.getValueAt(0, HotSpotTableModel.EXPLANATION_COLUMN));
        });
    }

    public void testExpandingShowsTheMethodsUnderTheirClass() {
        final HotSpotTableModel model = nested(false);
        final int[] events = {0};
        model.addTableModelListener(event -> events[0]++);
        model.setExpanded(0, true);
        assertEquals(List.of("p.Util", "p.Util.parse()", "p.Util.format()", "p.Big", "p.KKt.top()"), rows(model));
        assertTrue(model.isExpanded(0));
        assertTrue(model.isChild(1));
        assertEquals(0, model.groupRow(2));
        assertEquals("parse()", model.shownName(1));
        assertEquals("p.Util.parse()", model.getValueAt(1, HotSpotTableModel.ELEMENT_COLUMN));
        model.setExpanded(0, false);
        assertEquals(3, model.getRowCount());
        assertEquals(2, events[0]);
        model.setExpanded(2, true);
        assertEquals(2, events[0]);
        assertEquals(3, model.getRowCount());
    }

    public void testExpandAllAndCollapseAll() {
        final HotSpotTableModel model = nested(false);
        model.expandAll();
        assertEquals(7, model.getRowCount());
        assertEquals(Set.of("p.Util", "p.Big"), model.expanded());
        model.collapseAll();
        assertEquals(3, model.getRowCount());
        assertEquals(Set.of(), model.expanded());
    }

    public void testTheExpandedClassesSurviveNewRows() {
        final HotSpotTableModel model = nested(false);
        model.setExpanded(0, true);
        model.setGroups(nestedGroups(), ChangeFrequency.NONE);
        assertEquals(5, model.getRowCount());
        assertEquals(5, new HotSpotTableModel(nestedGroups(), true, model.expanded()).getRowCount());
        model.setGroups(HotSpotGroups.group(HotSpotFixture.nested(), Map.of()), ChangeFrequency.NONE);
        model.setGroups(nestedGroups(), ChangeFrequency.NONE);
        assertEquals(5, model.getRowCount());
    }

    public void testRowOfFindsARowOrItsCollapsedClass() {
        final HotSpotTableModel model = nested(false);
        assertEquals(1, model.rowOf(MetricLevel.CLASS, "p.Big"));
        assertEquals(1, model.rowOf(MetricLevel.METHOD, "p.Big.sign()"));   // collapsed: the row of its class
        model.setExpanded(1, true);
        assertEquals(2, model.rowOf(MetricLevel.METHOD, "p.Big.sign()"));
        assertEquals(-1, model.rowOf(MetricLevel.METHOD, "p.Gone.m()"));
    }

    public void testSortingByExcessKeepsTheMethodsUnderTheirClass() {
        final HotSpotTableModel model = nested(false);
        model.expandAll();
        model.sort(List.of(key(HotSpotTableModel.EXCESS_COLUMN, SortOrder.ASCENDING)));
        assertEquals(List.of("p.KKt.top()", "p.Big", "p.Big.verify()", "p.Big.sign()", "p.Util", "p.Util.format()",
                "p.Util.parse()"), rows(model));
        model.sort(List.of(key(HotSpotTableModel.EXCESS_COLUMN, SortOrder.DESCENDING)));
        assertEquals(List.of("p.Util", "p.Util.parse()", "p.Util.format()", "p.Big", "p.Big.sign()",
                "p.Big.verify()", "p.KKt.top()"), rows(model));
    }

    public void testSortingByElementKeepsTheMethodsUnderTheirClass() {
        final HotSpotTableModel model = nested(false);
        model.expandAll();
        model.sort(List.of(key(HotSpotTableModel.ELEMENT_COLUMN, SortOrder.ASCENDING)));
        assertEquals(List.of("p.Big", "p.Big.sign()", "p.Big.verify()", "p.KKt.top()", "p.Util", "p.Util.format()",
                "p.Util.parse()"), rows(model));
        model.sort(List.of(key(HotSpotTableModel.ELEMENT_COLUMN, SortOrder.DESCENDING)));
        assertEquals(List.of("p.Util", "p.Util.parse()", "p.Util.format()", "p.KKt.top()", "p.Big",
                "p.Big.verify()", "p.Big.sign()"), rows(model));
        model.sort(List.of());
        assertEquals(List.of("p.Util", "p.Util.parse()", "p.Util.format()", "p.Big", "p.Big.sign()",
                "p.Big.verify()", "p.KKt.top()"), rows(model));
        assertEquals(List.of(), model.sortKeys());
    }

    public void testAContextRowSortsByItsWorstMethod() {
        final HotSpotTableModel model = nested(false);
        model.sort(List.of(key(HotSpotTableModel.SEVERITY_COLUMN, SortOrder.DESCENDING)));
        assertEquals(List.of("p.Util", "p.Big", "p.KKt.top()"), rows(model));   // p.Util ranks as an error
        final HotSpotTableModel withSnapshot = nested(true);
        withSnapshot.sort(List.of(key(HotSpotTableModel.CHANGE_COLUMN, SortOrder.DESCENDING)));
        assertEquals(List.of("p.KKt.top()", "p.Util", "p.Big"), rows(withSnapshot));
        withSnapshot.sort(List.of(key(HotSpotTableModel.CHANGE_COLUMN, SortOrder.ASCENDING)));
        assertEquals(List.of("p.Big", "p.Util", "p.KKt.top()"), rows(withSnapshot));
    }

    // Util.java has 2 commits, Big.java 10, and KKt.kt was not counted
    private static ChangeFrequency frequency() {
        return new ChangeFrequency(LocalDate.of(2025, 12, 22), Map.of(
                MetricLevel.CLASS, Map.of("p.Big", 10),
                MetricLevel.METHOD, Map.of("p.Util.parse()", 2, "p.Util.format()", 2, "p.Big.sign()", 10,
                        "p.Big.verify()", 10)), List.of());
    }

    public void testTheColumnsAreThoseOfTheResults() {
        final HotSpotTableModel without = nested(false);
        assertTrue(without.hasColumn(HotSpotTableModel.EXPLANATION_COLUMN));
        assertFalse(without.hasColumn(HotSpotTableModel.CHANGE_COLUMN));
        assertFalse(without.hasColumn(HotSpotTableModel.COMMITS_COLUMN));
        assertFalse(without.hasColumn(HotSpotTableModel.PRIORITY_COLUMN));
        assertFalse(without.hasColumn(HotSpotTableModel.SMELLS_COLUMN));
        assertTrue(without.hasColumnsOf(false, false, ChangeFrequency.NONE));
        assertFalse(without.hasColumnsOf(true, false, ChangeFrequency.NONE));
        assertFalse(without.hasColumnsOf(false, false, frequency()));
        assertFalse(without.hasColumnsOf(false, true, ChangeFrequency.NONE));

        final HotSpotTableModel with = new HotSpotTableModel(nestedGroups(), true, false, frequency(), Set.of());
        assertTrue(with.hasColumn(HotSpotTableModel.CHANGE_COLUMN));
        assertTrue(with.hasColumn(HotSpotTableModel.COMMITS_COLUMN));
        assertTrue(with.hasColumn(HotSpotTableModel.PRIORITY_COLUMN));
    }

    // With a level chosen, the smells of the report may be all of other levels
    public void testTheSmellsColumnIsThatOfTheReport() {
        final HotSpotTableModel model = new HotSpotTableModel(nestedGroups(), false, true, ChangeFrequency.NONE,
                Set.of());
        assertTrue(model.hasColumn(HotSpotTableModel.SMELLS_COLUMN));
        assertEquals("", model.getValueAt(1, HotSpotTableModel.SMELLS_COLUMN));
        assertTrue(model.expandedCopy().hasColumn(HotSpotTableModel.SMELLS_COLUMN));
    }

    public void testAHotSpotHasTheCommitsOfItsFileAndAPriority() {
        final HotSpotTableModel model = new HotSpotTableModel(nestedGroups(), false, false, frequency(), Set.of());
        // p.Util is listed only for its methods, and p.KKt.top() was not counted
        for (int row : new int[]{0, 2}) {
            assertNull(model.getValueAt(row, HotSpotTableModel.COMMITS_COLUMN));
            assertNull(model.getValueAt(row, HotSpotTableModel.PRIORITY_COLUMN));
        }
        assertEquals(10, model.getValueAt(1, HotSpotTableModel.COMMITS_COLUMN));
        assertEquals(10.0, model.getValueAt(1, HotSpotTableModel.PRIORITY_COLUMN));   // +100% by 10
    }

    // The default order is that of the excess; by priority, what changes often goes first, and what was not counted last
    public void testSortingByCommitsOrPriorityKeepsTheMethodsUnderTheirClass() {
        final HotSpotTableModel model = new HotSpotTableModel(nestedGroups(), false, false, frequency(), Set.of());
        assertEquals(List.of("p.Util", "p.Big", "p.KKt.top()"), rows(model));
        model.expandAll();
        // p.Util ranks as parse(): +200% by 2 commits
        final List<String> often = List.of("p.Big", "p.Big.sign()", "p.Big.verify()", "p.Util", "p.Util.parse()",
                "p.Util.format()", "p.KKt.top()");
        model.sort(List.of(key(HotSpotTableModel.PRIORITY_COLUMN, SortOrder.DESCENDING)));
        assertEquals(often, rows(model));
        model.sort(List.of(key(HotSpotTableModel.COMMITS_COLUMN, SortOrder.DESCENDING)));
        assertEquals(often, rows(model));
        model.sort(List.of(key(HotSpotTableModel.PRIORITY_COLUMN, SortOrder.ASCENDING)));
        assertEquals(List.of("p.KKt.top()", "p.Util", "p.Util.format()", "p.Util.parse()", "p.Big",
                "p.Big.verify()", "p.Big.sign()"), rows(model));
    }

    // p.Big is barely beyond the threshold, +10%, and its method sign() is at +200%; p.Util is listed only for its
    // methods, an error at +50% that goes first and a warning at +100%; p.KKt.top() is at +75%
    private static List<HotSpotGroup> uneven() {
        return HotSpotGroups.group(List.of(HotSpotFixture.method("p.Big.sign()", 60, Change.NONE),
                HotSpotFixture.method("p.KKt.top()", 35, Change.NONE),
                HotSpotFixture.method("p.Util.parse()", 30, Change.NONE),
                HotSpotFixture.method("p.Util.format()", 20, Change.NONE),
                type(MetricLevel.CLASS, "p.Big", 11)), HotSpotFixture.TYPES);
    }

    // The commits of the files of p.Big, p.Util and p.KKt.top(); null when they were not counted
    private static HotSpotTableModel uneven(Integer big, Integer util, Integer top) {
        final Map<String, Integer> types = new HashMap<>();
        final Map<String, Integer> methods = new HashMap<>();
        if (big != null) {
            types.put("p.Big", big);
            methods.put("p.Big.sign()", big);
        }
        if (util != null) {
            methods.put("p.Util.parse()", util);
            methods.put("p.Util.format()", util);
        }
        if (top != null) {
            methods.put("p.KKt.top()", top);
        }
        return new HotSpotTableModel(uneven(), false, false, new ChangeFrequency(LocalDate.of(2025, 12, 22),
                Map.of(MetricLevel.CLASS, types, MetricLevel.METHOD, methods), List.of()), Set.of());
    }

    private static String placing(HotSpotTableModel model, String element, int column) {
        final HotSpot method = model.placingMethodAt(rows(model).indexOf(element), column);
        return method == null ? null : method.element();
    }

    // A method far beyond a threshold is not buried because its class, folded, is barely beyond another; a class listed
    // only for its methods goes by the largest of them, which is not always the first
    public void testAClassSortsByTheLargestExcessAmongItsOwnAndThoseOfItsMethods() {
        final HotSpotTableModel model = new HotSpotTableModel(uneven(), false, Set.of());
        model.sort(List.of(key(HotSpotTableModel.EXCESS_COLUMN, SortOrder.DESCENDING)));
        assertEquals(List.of("p.Big", "p.Util", "p.KKt.top()"), rows(model));
        assertEquals(0.1, (Double) model.getValueAt(0, HotSpotTableModel.EXCESS_COLUMN), 1e-9);   // still its own
        model.sort(List.of(key(HotSpotTableModel.EXCESS_COLUMN, SortOrder.ASCENDING)));
        assertEquals(List.of("p.KKt.top()", "p.Util", "p.Big"), rows(model));

        assertEquals("p.Big.sign()", placing(model, "p.Big", HotSpotTableModel.EXCESS_COLUMN));
        assertEquals("p.Util.format()", placing(model, "p.Util", HotSpotTableModel.EXCESS_COLUMN));
        assertNull(placing(model, "p.KKt.top()", HotSpotTableModel.EXCESS_COLUMN));
    }

    public void testAClassSortsByTheLargestPriorityAmongItsOwnAndThoseOfItsMethods() {
        final HotSpotTableModel model = uneven(2, 3, 5);   // the largest: 4, 3 and 3.75
        model.sort(List.of(key(HotSpotTableModel.PRIORITY_COLUMN, SortOrder.DESCENDING)));
        assertEquals(List.of("p.Big", "p.KKt.top()", "p.Util"), rows(model));
        model.sort(List.of(key(HotSpotTableModel.PRIORITY_COLUMN, SortOrder.ASCENDING)));
        assertEquals(List.of("p.Util", "p.KKt.top()", "p.Big"), rows(model));

        assertEquals("p.Big.sign()", placing(model, "p.Big", HotSpotTableModel.PRIORITY_COLUMN));
        assertEquals("p.Util.format()", placing(model, "p.Util", HotSpotTableModel.PRIORITY_COLUMN));
        assertNull(placing(model, "p.KKt.top()", HotSpotTableModel.PRIORITY_COLUMN));
    }

    // The methods keep the order of their own values, whatever the one that places their class
    public void testTheMethodsOfAClassSortByTheirOwnValue() {
        final HotSpotTableModel model = uneven(2, 3, 5);
        model.expandAll();
        for (int column : new int[]{HotSpotTableModel.EXCESS_COLUMN, HotSpotTableModel.PRIORITY_COLUMN}) {
            model.sort(List.of(key(column, SortOrder.DESCENDING)));
            final int util = rows(model).indexOf("p.Util");
            assertEquals(List.of("p.Util.format()", "p.Util.parse()"), rows(model).subList(util + 1, util + 3));
            model.sort(List.of(key(column, SortOrder.ASCENDING)));
            final int again = rows(model).indexOf("p.Util");
            assertEquals(List.of("p.Util.parse()", "p.Util.format()"), rows(model).subList(again + 1, again + 3));
            assertNull(placing(model, "p.Util.format()", column));
        }
    }

    public void testAClassWithTheLargestValueKeepsItsPlaceByIt() {
        final HotSpotTableModel model = nested(false);   // p.Big at +100%, and its methods at +50% and +20%
        assertNull(placing(model, "p.Big", HotSpotTableModel.EXCESS_COLUMN));
        final HotSpotTableModel tied = new HotSpotTableModel(HotSpotGroups.group(List.of(
                HotSpotFixture.method("p.Big.sign()", 40, Change.NONE), type(MetricLevel.CLASS, "p.Big", 40)),
                HotSpotFixture.TYPES), false, Set.of());
        assertNull(placing(tied, "p.Big", HotSpotTableModel.EXCESS_COLUMN));
    }

    // Without commits counted there is no priority, neither its own nor of its methods; one of 0 goes before
    public void testARowWithoutPriorityGoesLastFromTheLargest() {
        final HotSpotTableModel model = uneven(null, 0, 5);
        model.sort(List.of(key(HotSpotTableModel.PRIORITY_COLUMN, SortOrder.DESCENDING)));
        assertEquals(List.of("p.KKt.top()", "p.Util", "p.Big"), rows(model));
        model.sort(List.of(key(HotSpotTableModel.PRIORITY_COLUMN, SortOrder.ASCENDING)));
        assertEquals(List.of("p.Big", "p.Util", "p.KKt.top()"), rows(model));
        assertNull(placing(model, "p.Big", HotSpotTableModel.PRIORITY_COLUMN));
    }

    // The class was not counted and its method was
    public void testAClassWithoutPriorityTakesThatOfItsMethod() {
        final HotSpotTableModel model = new HotSpotTableModel(uneven(), false, false,
                new ChangeFrequency(LocalDate.of(2025, 12, 22), Map.of(MetricLevel.METHOD,
                        Map.of("p.Big.sign()", 2, "p.KKt.top()", 5)), List.of()), Set.of());
        model.sort(List.of(key(HotSpotTableModel.PRIORITY_COLUMN, SortOrder.DESCENDING)));
        assertEquals(List.of("p.Big", "p.KKt.top()", "p.Util"), rows(model));
        assertEquals("p.Big.sign()", placing(model, "p.Big", HotSpotTableModel.PRIORITY_COLUMN));
    }

    public void testAnInfiniteExcessOfAMethodPutsItsClassFirst() {
        final List<HotSpotGroup> groups = HotSpotGroups.group(List.of(
                HotSpotFixture.method("p.KKt.top()", 60, Change.NONE), type(MetricLevel.CLASS, "p.Big", 11),
                HotSpotFixture.method("p.Big.sign()", Double.POSITIVE_INFINITY, Change.NONE)), HotSpotFixture.TYPES);
        final HotSpotTableModel model = new HotSpotTableModel(groups, false, false, new ChangeFrequency(
                LocalDate.of(2025, 12, 22), Map.of(MetricLevel.CLASS, Map.of("p.Big", 1), MetricLevel.METHOD,
                Map.of("p.Big.sign()", 1, "p.KKt.top()", 9)), List.of()), Set.of());
        for (int column : new int[]{HotSpotTableModel.EXCESS_COLUMN, HotSpotTableModel.PRIORITY_COLUMN}) {
            model.sort(List.of(key(column, SortOrder.DESCENDING)));
            assertEquals(List.of("p.Big", "p.KKt.top()"), rows(model));
            model.sort(List.of(key(column, SortOrder.ASCENDING)));
            assertEquals(List.of("p.KKt.top()", "p.Big"), rows(model));
            assertEquals("p.Big.sign()", placing(model, "p.Big", column));
        }
    }

    private static List<HotSpotGroup> smellyGroups() {
        return HotSpotGroups.group(HotSpotFixture.smelly(), HotSpotFixture.TYPES);
    }

    // MTR-195: the methods are folded, so their class says how many smells they have
    public void testTheRowsNameTheirSmellsAndCountThoseOfTheMethods() {
        english(() -> {
            final HotSpotTableModel model = new HotSpotTableModel(smellyGroups(), false, Set.of());
            assertTrue(model.hasColumn(HotSpotTableModel.SMELLS_COLUMN));
            assertEquals(List.of("in methods: 2", "God Class · in methods: 1", "Dispersed Coupling"), smells(model));

            model.expandAll();
            assertEquals(List.of("p.Util", "p.Util.parse()", "p.Util.format()", "p.Big", "p.Big.sign()",
                    "p.Big.verify()", "p.KKt.top()"), rows(model));
            assertEquals(List.of("in methods: 2", "Feature Envy, Brain Method", "", "God Class · in methods: 1",
                    "Feature Envy", "", "Dispersed Coupling"), smells(model));
            assertEquals(List.of(), model.smellExplanationsAt(2));
            assertEquals(List.of("In its methods: Feature Envy 1, Brain Method 1"), model.smellExplanationsAt(0));
        });
    }

    private static List<Object> smells(HotSpotTableModel model) {
        final List<Object> smells = new ArrayList<>();
        for (int row = 0; row < model.getRowCount(); row++) {
            smells.add(model.getValueAt(row, HotSpotTableModel.SMELLS_COLUMN));
        }
        return smells;
    }

    // Those of the methods count for their class; with the same number, the default order
    public void testSortingBySmellsPutsTheMostFirst() {
        final HotSpotTableModel model = new HotSpotTableModel(smellyGroups(), false, Set.of());
        model.expandAll();
        model.sort(List.of(key(HotSpotTableModel.SMELLS_COLUMN, SortOrder.DESCENDING)));
        assertEquals(List.of("p.Util", "p.Util.parse()", "p.Util.format()", "p.Big", "p.Big.sign()",
                "p.Big.verify()", "p.KKt.top()"), rows(model));
        model.sort(List.of(key(HotSpotTableModel.SMELLS_COLUMN, SortOrder.ASCENDING)));
        assertEquals(List.of("p.KKt.top()", "p.Util", "p.Util.format()", "p.Util.parse()", "p.Big",
                "p.Big.verify()", "p.Big.sign()"), rows(model));
    }

    public void testAFlatListIsNotNested() {
        final HotSpotTableModel model = new HotSpotTableModel(HotSpotGroups.group(HotSpotFixture.nested(),
                Map.of()), false, Set.of());
        assertEquals(6, model.getRowCount());
        assertFalse(model.isNested());
        for (int row = 0; row < model.getRowCount(); row++) {
            assertEquals(0, model.methodCount(row));
            assertEquals(model.elementAt(row), model.shownName(row));
        }
    }
}
