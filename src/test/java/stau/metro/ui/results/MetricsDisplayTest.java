package stau.metro.ui.results;

import com.intellij.ide.ui.laf.darcula.ui.DarculaTabbedPaneUI;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.SearchTextField;
import com.intellij.util.Alarm;
import org.jetbrains.concurrency.AsyncPromise;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.HotSpot;
import stau.metro.i18n.LevelNames;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.MetricTableSpecification;

import javax.swing.*;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

import javax.swing.plaf.ComponentUI;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

public class MetricsDisplayTest extends MetricsDisplayTestCase {

    private static void assertElementColumnFirst(JTable table) {
        assertEquals(StringUtil.capitalize(LevelNames.shortName(MetricLevel.METHOD)), table.getColumnName(0));
        assertEquals(METHOD, table.getValueAt(0, 0));
    }

    public void testRefreshAfterLanguageSwitchKeepsElementColumn() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        english(() -> {
            display.setMetricsResults(specification, methodRun(), selectedProfile());
            ResultsUpdates.waitForShown();
        });

        spanish(() -> {
            display.updateMetricsResults(methodRun());
            ResultsUpdates.waitForShown();
            assertElementColumnFirst(methodTable(display));
            display.overlayWithDiff(methodRun());
            ResultsUpdates.waitForShown();
            assertElementColumnFirst(methodTable(display));
            display.removeDiffOverlay();
            ResultsUpdates.waitForShown();
            assertElementColumnFirst(methodTable(display));
            display.updateMetricsResultsWithDiff(methodRun());
            ResultsUpdates.waitForShown();
            assertElementColumnFirst(methodTable(display));
        });
    }

    public void testUpdateAfterLanguageSwitchTranslatesTabTitles() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        english(() -> {
            display.setMetricsResults(specification, methodRun(), selectedProfile());
            ResultsUpdates.waitForShown();
            assertEquals("Summary", display.getTabbedPane().getTitleAt(0));
            assertEquals("Map", display.getTabbedPane().getTitleAt(1));
            assertEquals("Methods", display.getTabbedPane().getTitleAt(2));
        });

        spanish(() -> {
            display.updateMetricsResults(methodRun());
            ResultsUpdates.waitForShown();
            assertEquals("Resumen", display.getTabbedPane().getTitleAt(0));
            assertEquals("Mapa", display.getTabbedPane().getTitleAt(1));
            assertEquals("Métodos", display.getTabbedPane().getTitleAt(2));
        });
    }

    // The tab UI of the IDE keeps the bounds of the selected tab from one layout to the next: after a language switch
    // the selected tab kept the width of its old title and overlapped the tab next to it
    public void testTheTabsAreLaidOutAgainAfterALanguageSwitch() {
        final Object before = UIManager.get(TabBoundsUI.ID);
        UIManager.put(TabBoundsUI.ID, TabBoundsUI.class.getName());
        try {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            final JTabbedPane tabs = display.getTabbedPane();
            tabs.updateUI();
            tabs.setSize(900, 400);
            english(() -> {
                display.setMetricsResults(new MetricDisplaySpecification(), methodAndClassRun(), selectedProfile());
                ResultsUpdates.waitForShown();
            });
            tabs.setSelectedIndex(tabOf(display, MetricLevel.METHOD));
            tabs.doLayout();
            assertLaidEndToEnd(tabs);

            spanish(() -> {
                display.updateMetricsResults(methodAndClassRun());
                ResultsUpdates.waitForShown();
            });
            tabs.doLayout();
            assertEquals("Métodos", tabs.getTitleAt(tabs.getSelectedIndex()));
            assertLaidEndToEnd(tabs);
        } finally {
            UIManager.put(TabBoundsUI.ID, before);
        }
    }

    // Each tab begins where the one before it ends. The bounds are those of the last layout: getBoundsAt would lay
    // the tabs out again, as the pane of a test has no peer
    private static void assertLaidEndToEnd(JTabbedPane tabs) {
        final Rectangle[] bounds = assertInstanceOf(tabs.getUI(), TabBoundsUI.class).bounds();
        assertEquals(4, tabs.getTabCount());
        for (int index = 1; index < tabs.getTabCount(); index++) {
            assertEquals(tabs.getTitleAt(index), bounds[index - 1].x + bounds[index - 1].width, bounds[index].x);
        }
    }

    /// The tab UI of the IDE, with the bounds of its last layout in sight
    public static final class TabBoundsUI extends DarculaTabbedPaneUI {

        static final String ID = "TabbedPaneUI";

        @SuppressWarnings("unused")   // found by UIManager
        public static ComponentUI createUI(JComponent component) {
            return new TabBoundsUI();
        }

        Rectangle[] bounds() {
            return rects;
        }
    }

    public void testLayoutSavedInEnglishIsKeptInSpanish() {
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(specification, methodRun(), selectedProfile());
            ResultsUpdates.waitForShown();
            methodTable(display).getColumnModel().getColumn(0).setWidth(180);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        });

        spanish(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(specification, methodRun(), selectedProfile());
            ResultsUpdates.waitForShown();
            final JTable table = methodTable(display);
            assertElementColumnFirst(table);
            assertEquals(180, table.getColumnModel().getColumn(0).getPreferredWidth());
        });
    }

    // U-09: the selected element stays selected when the table is sorted again or its results are replaced
    public void testTheSelectionSurvivesSortingAndRefreshing() {
        final ResultsTable table = new ResultsTable();
        final MetricTableModel model = new MetricTableModel(cyclomaticRun(30, 12, 2).getResults(
                MetricLevel.METHOD), MetricLevel.METHOD, new stau.metro.settings.MetricTableSpecification(),
                selectedProfile());
        table.setModel(model);
        table.getSelectionModel().setSelectionInterval(rowOf(table, "A.warning()"), rowOf(table, "A.warning()"));

        model.changeSort(1, false);
        assertEquals(1, table.getSelectedRowCount());
        assertEquals("A.warning()", table.getValueAt(table.getSelectedRow(), model.getElementColumn()));

        model.setResults(cyclomaticRun(2, 12, 30).getResults(MetricLevel.METHOD));
        assertEquals(1, table.getSelectedRowCount());
        assertEquals("A.warning()", table.getValueAt(table.getSelectedRow(), model.getElementColumn()));
    }

    // R2-7: the selection restored after sorting or refreshing keeps its lead row, and autoscroll does not follow it
    public void testARestoredSelectionKeepsTheLeadAndIsNotTheUsers() {
        final ResultsTable table = new ResultsTable();
        final MetricTableModel model = new MetricTableModel(cyclomaticRun(30, 12, 2).getResults(
                MetricLevel.METHOD), MetricLevel.METHOD, new stau.metro.settings.MetricTableSpecification(),
                selectedProfile());
        table.setModel(model);
        table.getSelectionModel().setSelectionInterval(rowOf(table, "A.warning()"), rowOf(table, "A.warning()"));
        table.getSelectionModel().addSelectionInterval(rowOf(table, "A.error()"), rowOf(table, "A.error()"));
        table.getSelectionModel().addSelectionInterval(rowOf(table, "A.ok()"), rowOf(table, "A.ok()"));
        table.getSelectionModel().removeSelectionInterval(rowOf(table, "A.ok()"), rowOf(table, "A.ok()"));
        table.getSelectionModel().addSelectionInterval(rowOf(table, "A.error()"), rowOf(table, "A.error()"));
        assertFalse(table.isSelectionRestored());

        for (Runnable refresh : List.<Runnable>of(() -> model.changeSort(1, false), () -> model.changeSort(1, true),
                () -> model.setResults(cyclomaticRun(2, 12, 30).getResults(MetricLevel.METHOD)))) {
            refresh.run();
            assertEquals(2, table.getSelectedRowCount());
            assertEquals("A.error()", table.getValueAt(table.getSelectionModel().getLeadSelectionIndex(),
                    model.getElementColumn()));
            assertTrue(table.isSelectionRestored());
        }

        table.getSelectionModel().setSelectionInterval(rowOf(table, "A.ok()"), rowOf(table, "A.ok()"));
        assertFalse(table.isSelectionRestored());
    }

    // U-10: quick search matches the text shown for an element and nothing else
    public void testQuickSearchTextIsTheShownTextOfTheElementColumnOnly() {
        final MetricsResult fileTypes = new MetricsResult();
        fileTypes.postValue(stau.metro.metrics.filetypes.FileTypeMetrics.NUM_FILES, "JAVA", 3.0);
        fileTypes.postValue(stau.metro.metrics.filetypes.FileTypeMetrics.NUM_FILES, "OTHER", 0.3125);
        fileTypes.setOriginalForMeasuredObject("JAVA", com.intellij.ide.highlighter.JavaFileType.INSTANCE);
        final ResultsTable table = new ResultsTable();
        final MetricTableModel model = new MetricTableModel(fileTypes, MetricLevel.FILE_TYPE,
                new stau.metro.settings.MetricTableSpecification(), selectedProfile());
        table.setModel(model);
        final int element = model.getElementColumn();
        final int metric = 1 - element;
        final int java = rowOf(table, "JAVA");
        final int other = rowOf(table, "OTHER");

        assertEquals(com.intellij.ide.highlighter.JavaFileType.INSTANCE.getDescription(),
                table.speedSearchText("JAVA", new com.intellij.ui.Cell(java, element)));
        assertEquals("OTHER", table.speedSearchText("OTHER", new com.intellij.ui.Cell(other, element)));
        assertEquals("", table.speedSearchText(0.3125, new com.intellij.ui.Cell(other, metric)));
    }

    public void testSummaryIsTheFirstTabAndFollowsUpdates() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        english(() -> {
            display.setMetricsResults(specification, cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            assertSame(display.getSummaryPanel().getComponent(), display.getTabbedPane().getComponentAt(0));
            assertEquals(2, display.getSummaryPanel().hotSpotTable().getRowCount());

            display.updateMetricsResults(cyclomaticRun(5, 4, 3));
            ResultsUpdates.waitForShown();
            assertEquals("No value is beyond a threshold · elements: 3", display.getSummaryPanel().messageText());
        });
        spanish(() -> {
            display.updateMetricsResults(cyclomaticRun(23, 12, 4));
            ResultsUpdates.waitForShown();
            assertEquals("Resumen", display.getTabbedPane().getTitleAt(0));
            assertEquals("Elemento", display.getSummaryPanel().hotSpotTable().getColumnName(HotSpotTableModel.ELEMENT_COLUMN));
        });
    }

    // MTR-178: compared with an earlier run, a run of the files changed since a reference does not resolve the hot
    // spots of the files it did not measure, nor those of a package, whose value covers only those files
    public void testTheSummaryOfAPartialRunResolvesOnlyWhatItMeasured() {
        final MetricsRun snapshot = cyclomaticRun(23, 12, 4);
        snapshot.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "B.untouched()", 30);
        snapshot.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "demo", 1);
        final MetricsRun full = cyclomaticRun(2, 12, 4);
        full.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "demo", 0);
        final MetricsRun partial = cyclomaticRun(2, 12, 4);
        partial.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "demo", 0);
        partial.setScope(new ChangedFilesScope(getProject(), "main", null));

        english(() -> {
            assertTrue(resolvedLineOf(full, snapshot).endsWith("no longer hot spots: 3"));
            assertTrue(resolvedLineOf(partial, snapshot).endsWith("no longer hot spots: 1"));
        });
    }

    // MTR-190: compared with a snapshot of the files changed since a reference, a whole run resolves the methods the
    // snapshot had and it does not, but not a package, whose value in the snapshot covered only those files
    public void testTheSummaryResolvesNoAggregateOfAPartialSnapshot() {
        final MetricsRun full = cyclomaticRun(23, 12, 4);
        full.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "B.gone()", 30);
        full.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "demo", 1);
        final MetricsRun partial = cyclomaticRun(23, 12, 4);
        partial.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "B.gone()", 30);
        partial.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "demo", 1);
        partial.setScopeKey("changed:main:project");
        final MetricsRun run = cyclomaticRun(2, 12, 4);
        run.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "demo", 0);

        english(() -> {
            assertTrue(resolvedLineOf(run, full).endsWith("no longer hot spots: 3"));
            assertTrue(resolvedLineOf(run, partial).endsWith("no longer hot spots: 2"));
        });
    }

    // MTR-192: compared with a snapshot of the files changed since a reference, the Summary marks new only the hot
    // spots of the files the snapshot measured: B.untouched() is in a class it did not measure, so it is not compared;
    // A.added() is new in class A, which it measured. So for a whole run and for one of changed files, as Compare with
    // Previous in a series of Only files changed since
    public void testTheSummaryMarksNewOnlyTheHotSpotsOfTheFilesAPartialSnapshotMeasured() {
        final MetricsRun snapshot = cyclomaticRun(23, 12, 4);
        snapshot.getResults(MetricLevel.CLASS).postValue(ClassMetrics.CLASS_SIZE_ATTRIBUTES, "A", 1);
        snapshot.setScopeKey("changed:main:project");
        for (boolean partialRun : List.of(false, true)) {
            final MetricsRun run = cyclomaticRun(23, 12, 4);
            run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.CLASS_SIZE_ATTRIBUTES, "A", 1);
            run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.CLASS_SIZE_ATTRIBUTES, "B", 1);
            run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.added()", 30);
            run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "B.untouched()", 30);
            if (partialRun) {
                run.setScope(new ChangedFilesScope(getProject(), "main", null));
            }
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
            display.overlayWithDiff(snapshot);
            ResultsUpdates.waitForShown();

            final Map<String, Change> changes = new HashMap<>();
            for (HotSpot hotSpot : ((HotSpotTableModel) display.getSummaryPanel().hotSpotTable().getModel())
                    .hotSpotsInOrder()) {
                changes.put(hotSpot.element(), hotSpot.change());
            }
            assertEquals(Change.NEW, changes.get("A.added()"));
            assertEquals(Change.NONE, changes.get("B.untouched()"));
            assertEquals(Change.NONE, changes.get("A.error()"));
        }
    }

    private String resolvedLineOf(MetricsRun run, MetricsRun snapshot) {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        display.overlayWithDiff(snapshot);
        ResultsUpdates.waitForShown();
        return display.getSummaryPanel().globalLineText();
    }

    // R-01: the Summary names the metrics that failed or were partial, in the run and in the snapshot compared
    public void testTheSummaryNamesTheFailedAndThePartialMetrics() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        final MetricsRun run = cyclomaticRun(23, 12, 4);
        run.setFailedMetrics(List.of(ClassMetrics.PERCENT_METHODS_JAVADOCED));
        run.setPartialMetrics(List.of(MethodMetrics.LINES_OF_CODE));
        english(() -> {
            display.setMetricsResults(specification, run, selectedProfile());
            ResultsUpdates.waitForShown();
            assertEquals(List.of(
                    "Metrics that failed in this run, without values: "
                            + ClassMetrics.PERCENT_METHODS_JAVADOCED.getDisplayName(),
                    "Metrics that failed on some files in this run, with values that may be partial: "
                            + MethodMetrics.LINES_OF_CODE.getDisplayName()),
                    display.getSummaryPanel().noticeLines());
            assertEquals(2, display.getSummaryPanel().hotSpotTable().getRowCount());

            final MetricsRun snapshot = cyclomaticRun(4, 4, 4);
            snapshot.setFailedMetrics(List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY));
            display.overlayWithDiff(snapshot);
            ResultsUpdates.waitForShown();
            assertEquals("Metrics that failed in the results compared with, so they have no values there: "
                            + MethodMetrics.CYCLOMATIC_COMPLEXITY.getDisplayName(),
                    display.getSummaryPanel().noticeLines().get(2));

            display.removeDiffOverlay();
            ResultsUpdates.waitForShown();
            assertEquals(2, display.getSummaryPanel().noticeLines().size());

            // without hot spots, above the message
            final MetricsRun healthy = cyclomaticRun(5, 4, 3);
            healthy.setFailedMetrics(List.of(ClassMetrics.PERCENT_METHODS_JAVADOCED));
            display.updateMetricsResults(healthy);
            ResultsUpdates.waitForShown();
            assertEquals(1, display.getSummaryPanel().noticeLines().size());
            assertEquals("No value is beyond a threshold · elements: 3", display.getSummaryPanel().messageText());
        });
        spanish(() -> {
            display.updateMetricsResults(run);
            ResultsUpdates.waitForShown();
            assertEquals("Métricas que fallaron en esta ejecución, sin valores: "
                            + ClassMetrics.PERCENT_METHODS_JAVADOCED.getDisplayName(),
                    display.getSummaryPanel().noticeLines().getFirst());
        });

        display.updateMetricsResults(cyclomaticRun(23, 12, 4));
        ResultsUpdates.waitForShown();
        assertEquals(List.of(), display.getSummaryPanel().noticeLines());
    }

    public void testSnapshotAddsTheChangeColumn() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        display.setMetricsResults(specification, cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        display.overlayWithDiff(cyclomaticRun(4, 4, 4));
        ResultsUpdates.waitForShown();

        assertEquals(7, display.getSummaryPanel().hotSpotTable().getColumnCount());

        display.removeDiffOverlay();
        ResultsUpdates.waitForShown();
        assertEquals(6, display.getSummaryPanel().hotSpotTable().getColumnCount());
    }

    public void testInitialTabDependsOnHotSpots() {
        final MetricsDisplay withProblems = new MetricsDisplay(getProject());
        withProblems.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        withProblems.getTabbedPane().setSelectedIndex(2);
        withProblems.selectInitialTab();
        assertTrue(withProblems.isSummarySelected());

        final MetricsDisplay healthy = new MetricsDisplay(getProject());
        healthy.setMetricsResults(new MetricDisplaySpecification(), methodRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        healthy.selectInitialTab();
        assertEquals(MetricLevel.METHOD, healthy.getSelectedLevel());   // not the map, which is before it
    }

    public void testOverlayAndRemoveDiffKeepTheSelectedClassTab() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        display.setMetricsResults(specification, methodAndClassRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        final Component classTab = display.tabOf(MetricLevel.CLASS);
        display.getTabbedPane().setSelectedComponent(classTab);

        display.overlayWithDiff(methodAndClassRun());
        ResultsUpdates.waitForShown();
        assertSame(classTab, display.getTabbedPane().getSelectedComponent());

        display.removeDiffOverlay();
        ResultsUpdates.waitForShown();
        assertSame(classTab, display.getTabbedPane().getSelectedComponent());
    }

    public void testOverlayAndRemoveDiffKeepTheOnlySelectedLevelTab() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        display.setMetricsResults(specification, methodRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        final Component methodTab = display.tabOf(MetricLevel.METHOD);
        display.getTabbedPane().setSelectedComponent(methodTab);

        display.overlayWithDiff(methodRun());
        ResultsUpdates.waitForShown();
        assertSame(methodTab, display.getTabbedPane().getSelectedComponent());

        display.removeDiffOverlay();
        ResultsUpdates.waitForShown();
        assertSame(methodTab, display.getTabbedPane().getSelectedComponent());
    }

    public void testUpdateMetricsResultsWithDiffKeepsTheSelectedClassTab() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        display.setMetricsResults(specification, methodAndClassRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        final Component classTab = display.tabOf(MetricLevel.CLASS);
        display.getTabbedPane().setSelectedComponent(classTab);

        display.updateMetricsResultsWithDiff(methodAndClassRun());
        ResultsUpdates.waitForShown();

        assertSame(classTab, display.getTabbedPane().getSelectedComponent());
    }

    public void testTheSummaryNestsTheMethodsUnderTheirClass() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricsRun run = cyclomaticRun(23, 12, 4);
        // no thresholds in the catalog: A is no hot spot
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 0.5);
        english(() -> {
            display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
            ResultsUpdates.waitForShown();
        });

        final HotSpotTable table = display.getSummaryPanel().hotSpotTable();
        assertEquals(1, table.getRowCount());                                  // A, collapsed
        assertEquals("A", table.getValueAt(0, HotSpotTableModel.ELEMENT_COLUMN));
        assertEquals("Hot spots: 2 of 4 elements · errors: 1", display.getSummaryPanel().globalLineText());
        assertTrue(table.showInTable(0));
        final JTable classes = display.getTable(MetricLevel.CLASS);
        assertEquals("A", classes.getModel().getValueAt(classes.convertRowIndexToModel(classes.getSelectedRow()),
                ((MetricTableModel) classes.getModel()).getElementColumn()));
    }

    public void testShowInTableFromTheSummarySelectsTheRow() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();

        assertTrue(display.getSummaryPanel().hotSpotTable().showInTable(0));

        final JTable table = display.getTable(MetricLevel.METHOD);
        assertEquals("A.error()", table.getModel().getValueAt(table.convertRowIndexToModel(table.getSelectedRow()),
                ((MetricTableModel) table.getModel()).getElementColumn()));
        assertFalse(display.isSummarySelected());
    }

    // U4: every row of the table has a locator for Edit Source; Total and Average are in the footer, which
    // does not navigate
    public void testEveryRowHasAnElementAndTheFooterDoesNotNavigate() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();

        final ResultsTable table = display.getTable(MetricLevel.METHOD);
        assertEquals(3, table.getRowCount());
        for (int row = 0; row < table.getRowCount(); row++) {
            assertNotNull(table.locate(row));
        }
        final JTable footer = display.getFooter(MetricLevel.METHOD);
        assertFalse(footer instanceof NavigatableTable);
    }

    public void testUpdateMetricsResultsWithDiffAfterAnOverlayThatDropsATabDoesNotThrow() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        specification.getSpecification(MetricLevel.CLASS)
                .setColumnOrder(new ArrayList<>(List.of("class.javadoc-method-coverage", "@element")));

        display.setMetricsResults(specification, methodRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        display.overlayWithDiff(methodAndClassRun());
        ResultsUpdates.waitForShown();

        display.updateMetricsResultsWithDiff(methodRun());
        ResultsUpdates.waitForShown();
    }

    // U4: Update shows the tab of a level that was empty in the first calculation, in its usual place
    public void testUpdateAddsTheTabOfALevelThatWasEmpty() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        final MetricsRun classesOnly = new MetricsRun();
        classesOnly.getResults(MetricLevel.CLASS)
                .postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 0.5);
        display.setMetricsResults(specification, classesOnly, selectedProfile());
        ResultsUpdates.waitForShown();
        assertEquals(-1, tabOf(display, MetricLevel.METHOD));

        display.updateMetricsResults(methodAndClassRun());
        ResultsUpdates.waitForShown();

        assertEquals(2, tabOf(display, MetricLevel.METHOD));   // after the Summary and the map
        assertEquals(3, tabOf(display, MetricLevel.CLASS));
    }

    // The elements of the rows of a level, without Total and Average, in the order shown
    private static List<String> shownElements(MetricsDisplay display, MetricLevel level) {
        final MetricTableModel model = (MetricTableModel) display.getTable(level).getModel();
        final List<String> elements = new ArrayList<>();
        for (int row = 0; row < model.getRowCount(); row++) {
            final String element = model.getMeasuredObjectAtRow(row);
            if (element != null) {
                elements.add(element);
            }
        }
        return elements;
    }

    // One line per step: whether a comparison is shown (by the display and by the method table) and its rows
    private static String state(String step, MetricsDisplay display) {
        final MetricTableModel model = (MetricTableModel) display.getTable(MetricLevel.METHOD).getModel();
        return step + ": overlay=" + display.hasDiffOverlay() + " snapshot=" + (display.getSnapshotRun() != null)
                + " modelSnapshot=" + model.hasSnapshot() + " rows=" + shownElements(display, MetricLevel.METHOD);
    }

    // Show, compare with a snapshot, remove the comparison, update with differences, drop a metric, update
    private List<String> trace(boolean onlyWarnings) {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        display.setShowOnlyWarnings(onlyWarnings);
        ResultsUpdates.waitForShown();
        final List<String> states = new ArrayList<>();

        display.setMetricsResults(specification, cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        states.add(state("show", display));

        final MetricsRun snapshot = new MetricsRun();
        final MetricsResult snapshotMethods = snapshot.getResults(MetricLevel.METHOD);
        snapshotMethods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.error()", 5.0);
        snapshotMethods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.gone()", 30.0);
        snapshotMethods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.fine()", 1.0);
        display.overlayWithDiff(snapshot);
        ResultsUpdates.waitForShown();
        states.add(state("overlay", display));

        display.removeDiffOverlay();
        ResultsUpdates.waitForShown();
        states.add(state("remove", display));

        final MetricsRun next = new MetricsRun();
        final MetricsResult nextMethods = next.getResults(MetricLevel.METHOD);
        nextMethods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.error()", 2.0);
        nextMethods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.warning()", 12.0);
        nextMethods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.new()", 1.0);
        nextMethods.postValue(MethodMetrics.LINES_OF_CODE, "A.locOnly()", 3.0);
        display.updateMetricsResultsWithDiff(next);
        ResultsUpdates.waitForShown();
        states.add(state("updateWithDiff", display));

        display.retainMetrics(metric -> metric != MethodMetrics.LINES_OF_CODE);
        ResultsUpdates.waitForShown();
        states.add(state("retain", display));

        display.updateMetricsResults(cyclomaticRun(23, 12, 4));
        ResultsUpdates.waitForShown();
        states.add(state("update", display));
        return states;
    }

    public void testTheUpdatePathsKeepTheComparisonAndTheRowsShown() {
        assertEquals(List.of(
                "show: overlay=false snapshot=false modelSnapshot=false rows=[A.error(), A.warning(), A.ok()]",
                "overlay: overlay=true snapshot=true modelSnapshot=true"
                        + " rows=[A.error(), A.warning(), A.fine(), A.gone(), A.ok()]",
                "remove: overlay=false snapshot=false modelSnapshot=false rows=[A.error(), A.warning(), A.ok()]",
                "updateWithDiff: overlay=true snapshot=true modelSnapshot=true"
                        + " rows=[A.warning(), A.error(), A.locOnly(), A.new(), A.ok()]",
                "retain: overlay=true snapshot=true modelSnapshot=true rows=[A.warning(), A.error(), A.new(), A.ok()]",
                "update: overlay=true snapshot=true modelSnapshot=true rows=[A.error(), A.warning(), A.ok()]"),
                trace(false));
    }

    // With "only warnings" both sides keep the rows with a warning in either run
    public void testTheUpdatePathsKeepTheComparisonAndTheRowsShownWithOnlyWarnings() {
        assertEquals(List.of(
                "show: overlay=false snapshot=false modelSnapshot=false rows=[A.error(), A.warning()]",
                "overlay: overlay=true snapshot=true modelSnapshot=true rows=[A.error(), A.warning(), A.gone()]",
                "remove: overlay=false snapshot=false modelSnapshot=false rows=[A.error(), A.warning()]",
                "updateWithDiff: overlay=true snapshot=true modelSnapshot=true rows=[A.warning(), A.error()]",
                "retain: overlay=true snapshot=true modelSnapshot=true rows=[A.warning(), A.error()]",
                "update: overlay=true snapshot=true modelSnapshot=true rows=[A.error(), A.warning()]"),
                trace(true));
    }

    public void testAStructureChangeOfTheModelKeepsTheRenderers() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), aspectsRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        final JTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();

        model.setResults(model.getResults());

        for (int column = 0; column < table.getColumnCount(); column++) {
            assertTrue(table.getColumnModel().getColumn(column).getCellRenderer() instanceof MetricCellRenderer);
        }
    }

    public void testRemovingAComparisonThatDropsATabDoesNotThrow() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        specification.getSpecification(MetricLevel.CLASS)
                .setColumnOrder(new ArrayList<>(List.of("class.javadoc-method-coverage", "@element")));

        display.setMetricsResults(specification, methodRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        display.overlayWithDiff(methodAndClassRun());
        ResultsUpdates.waitForShown();
        display.removeDiffOverlay();
        ResultsUpdates.waitForShown();

        assertEquals(-1, tabOf(display, MetricLevel.CLASS));
    }

    public void testATabThatAnUpdateLeftEmptyStaysEnabled() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), methodAndClassRun(), selectedProfile());
        ResultsUpdates.waitForShown();

        display.updateMetricsResults(methodRun());   // no class results any more
        ResultsUpdates.waitForShown();

        final JTabbedPane tabs = display.getTabbedPane();
        final int classTab = tabOf(display, MetricLevel.CLASS);
        assertTrue(tabs.isEnabledAt(classTab));
        assertNull(tabs.getToolTipTextAt(classTab));
    }

    public void testTheResultsAreOnlyTheTabsUnderTheirLoadingState() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final JLayer<?> layer = assertInstanceOf(display.getComponent(), JLayer.class);
        assertSame(display.getTabbedPane(), layer.getView());
        assertSame(display.getUpdatingLayer(), layer.getUI());
    }

    // The view column of v(G) in the table of methods
    private static int cyclomaticColumn(MetricsDisplay display) {
        final JTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        for (int column = 0; column < model.getColumnCount(); column++) {
            if ("method.cc".equals(model.getColumnId(column))) {
                return table.convertColumnIndexToView(column);
            }
        }
        throw new AssertionError("No v(G) column");
    }

    public void testTheFooterShowsOnlyWithMoreThanOneRow() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final ResultsFooter footer = display.getFooter(MetricLevel.METHOD);
        assertFalse(footer.getPane().isVisible());                       // before any results

        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        assertEquals(3, display.getTable(MetricLevel.METHOD).getRowCount());
        assertEquals(2, footer.getRowCount());
        assertTrue(footer.getPane().isVisible());

        display.updateMetricsResults(methodRun());                       // a single method
        ResultsUpdates.waitForShown();
        assertEquals(1, display.getTable(MetricLevel.METHOD).getRowCount());
        assertFalse(footer.getPane().isVisible());

        display.setShowOnlyWarnings(true);
        ResultsUpdates.waitForShown();
        display.updateMetricsResults(methodRun());                       // nothing beyond a threshold: no rows
        ResultsUpdates.waitForShown();
        assertEquals(0, display.getTable(MetricLevel.METHOD).getRowCount());
        assertFalse(footer.getPane().isVisible());
        assertEquals(2, tabOf(display, MetricLevel.METHOD));             // the tab stays
    }

    public void testTheFooterAddsUpTheWholeRunWhateverRowsAreShown() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        final ResultsFooter footer = display.getFooter(MetricLevel.METHOD);
        final int c = cyclomaticColumn(display);
        assertEquals(39.0, footer.getValueAt(ResultsFooter.TOTAL_ROW, c));
        assertEquals(13.0, footer.getValueAt(ResultsFooter.AVERAGE_ROW, c));

        display.setShowOnlyWarnings(true);
        ResultsUpdates.waitForShown();
        display.updateMetricsResults(cyclomaticRun(23, 12, 4));          // A.error() and A.warning() stay
        ResultsUpdates.waitForShown();
        assertEquals(2, display.getTable(MetricLevel.METHOD).getRowCount());
        assertEquals(39.0, footer.getValueAt(ResultsFooter.TOTAL_ROW, c));   // MTR-40: of the whole run still
        assertEquals(13.0, footer.getValueAt(ResultsFooter.AVERAGE_ROW, c));
    }

    public void testANewCalculationGivesTheFooterTheNewModel() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(2, 12, 30), selectedProfile());
        ResultsUpdates.waitForShown();
        final ResultsFooter footer = display.getFooter(MetricLevel.METHOD);

        assertEquals(44.0, footer.getValueAt(ResultsFooter.TOTAL_ROW, cyclomaticColumn(display)));
        assertSame(display.getTable(MetricLevel.METHOD).getColumnModel(), footer.getColumnModel());
    }

    public void testSortingLeavesTheFooterAlone() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        final ResultsTable table = display.getTable(MetricLevel.METHOD);
        final ResultsFooter footer = display.getFooter(MetricLevel.METHOD);
        final int c = cyclomaticColumn(display);

        ColumnMenu.sort(table, c, true);
        assertEquals(2, footer.getRowCount());
        assertEquals(39.0, footer.getValueAt(ResultsFooter.TOTAL_ROW, c));

        ColumnMenu.sortWorstFirst(table);
        assertEquals(2, footer.getRowCount());
        assertEquals(39.0, footer.getValueAt(ResultsFooter.TOTAL_ROW, c));
    }

    // MTR-140: a click on a header of a large table sorts its rows off the EDT. Meanwhile the header shows the new
    // sort and the table the rows of before, with their selection, under the loading state
    public void testALargeTableSortsOffTheEdtUnderTheLoadingState() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), largeMethodRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        final ResultsTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final List<String> before = model.rowsNow();
        table.getSelectionModel().setSelectionInterval(5, 5);

        english(() -> ColumnMenu.sort(table, table.convertColumnIndexToView(model.getElementColumn()), true));

        assertEquals("Updating the results...", display.getUpdatingLayer().getText());
        assertEquals(model.getElementColumn(), model.getSortColumn());
        assertEquals(before, model.rowsNow());
        assertEquals(before, display.shown().rows().get(MetricLevel.METHOD));   // what Only the Rows Shown exports
        assertEquals(before.get(5), table.selectedElement());

        ResultsUpdates.waitForShown();

        assertNull(display.getUpdatingLayer().getText());
        assertEquals(before.stream().sorted(StringUtil::naturalCompare).toList(), model.rowsNow());
        assertEquals(1, table.getSelectedRowCount());
        assertEquals(before.get(5), table.selectedElement());
    }

    // MTR-140: the same with Worst First, which looks at the thresholds of every metric of every row
    public void testWorstFirstOfALargeTableIsWorkedOutOffTheEdt() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), largeMethodRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        final ResultsTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final List<String> worstFirst = model.rowsNow();
        ColumnMenu.sort(table, table.convertColumnIndexToView(model.getElementColumn()), true);
        ResultsUpdates.waitForShown();
        final List<String> byName = model.rowsNow();

        ColumnMenu.sortWorstFirst(table);

        assertNotNull(display.getUpdatingLayer().getText());
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        assertEquals(byName, model.rowsNow());
        ResultsUpdates.waitForShown();
        assertNull(display.getUpdatingLayer().getText());
        assertEquals(worstFirst, model.rowsNow());
    }

    // MTR-140: a newer sort of a large table replaces the one in course, whose rows are never shown
    public void testANewerSortOfALargeTableReplacesTheOneInCourse() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), largeMethodRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        final ResultsTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final List<List<String>> shown = new ArrayList<>();
        model.addTableModelListener(event -> shown.add(model.rowsNow()));
        int loc = 0;
        while (!model.getColumnId(loc).equals("method.loc")) {
            loc++;
        }

        ColumnMenu.sort(table, table.convertColumnIndexToView(model.getElementColumn()), true);
        ColumnMenu.sort(table, table.convertColumnIndexToView(loc), false);
        ResultsUpdates.waitForShown();

        final MetricTableModel atOnce = new MetricTableModel(largeMethodRun().getResults(MetricLevel.METHOD),
                MetricLevel.METHOD, new MetricTableSpecification(), selectedProfile());
        atOnce.changeSort(loc, false);
        assertEquals(List.of(atOnce.rowsNow()), shown);
        assertNull(display.getUpdatingLayer().getText());
        // The sorted column stays selected, for the actions of a column, although the rows came later
        assertEquals(table.convertColumnIndexToView(loc), table.getSelectedColumn());
    }

    // MTR-140: new results shown while the rows of a sort are worked out off the EDT drop them, in a new model or in
    // the same one, and the loading state ends with the update. The rows are worked out here only when the test says.
    public void testAnUpdateDropsTheRowsBeingWorkedOut() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), largeMethodRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        for (boolean newCalculation : new boolean[]{true, false}) {
            final ResultsTable table = display.getTable(MetricLevel.METHOD);
            final MetricTableModel model = (MetricTableModel) table.getModel();
            final List<String> before = model.rowsNow();
            final List<Callable<Runnable>> work = new ArrayList<>();
            final List<AsyncPromise<Object>> promises = new ArrayList<>();
            model.workOffEdt((rows, failed) -> {
                work.add(rows);
                promises.add(new AsyncPromise<>());
                return promises.get(promises.size() - 1);
            }, () -> {
            });
            ColumnMenu.sort(table, table.convertColumnIndexToView(model.getElementColumn()), !newCalculation);
            assertTrue(model.isWorkingOutRows());
            final List<List<String>> shown = new ArrayList<>();
            model.addTableModelListener(event -> shown.add(model.rowsNow()));

            if (newCalculation) {
                display.setMetricsResults(new MetricDisplaySpecification(), largeMethodRun(), selectedProfile());
            } else {
                display.updateMetricsResults(largeMethodRun());
            }
            ResultsUpdates.waitForShown();

            assertFalse(model.isWorkingOutRows());
            assertTrue(promises.get(0).isCancelled());
            assertNull(display.getUpdatingLayer().getText());
            final int events = shown.size();
            // The rows come all the same, worked out off the EDT and given in it: they are not shown
            final List<Runnable> late = new ArrayList<>();
            ResultsUpdates.offTheEdt(() -> late.add(work.get(0).call()));
            late.get(0).run();
            assertEquals(events, shown.size());
            if (newCalculation) {
                assertNotSame(model, table.getModel());
                assertEquals(List.of(), shown);   // the model replaced never shows the rows of the sort
                assertEquals(before, model.rowsNow());
            } else {
                assertSame(model, table.getModel());
                assertEquals(1, shown.size());    // the update, sorted at once as asked
                assertEquals(before.stream().sorted(StringUtil::naturalCompare).toList(), model.rowsNow());
            }
        }
    }

    public void testTheTabOfALevelHoldsTheTableAndItsFooter() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), methodAndClassRun(), selectedProfile());
        ResultsUpdates.waitForShown();

        final JComponent tab = display.tabOf(MetricLevel.CLASS);
        assertSame(tab, display.getTabbedPane().getComponentAt(3));
        assertTrue(SwingUtilities.isDescendingFrom(display.getTable(MetricLevel.CLASS), tab));
        assertTrue(SwingUtilities.isDescendingFrom(display.getFooter(MetricLevel.CLASS), tab));
    }

    public void testTheSelectedLevelIsTheOneOfTheSelectedTab() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), methodAndClassRun(), selectedProfile());
        ResultsUpdates.waitForShown();

        display.getTabbedPane().setSelectedComponent(display.tabOf(MetricLevel.CLASS));
        assertEquals(MetricLevel.CLASS, display.getSelectedLevel());
        display.getTabbedPane().setSelectedIndex(2);
        assertEquals(MetricLevel.METHOD, display.getSelectedLevel());
        display.getTabbedPane().setSelectedIndex(1);
        assertTrue(display.isMapSelected());
        assertNull(display.getSelectedLevel());
        display.getTabbedPane().setSelectedIndex(0);
        assertNull(display.getSelectedLevel());
    }

    // MTR-8: the tabs of the results stay in one row in a narrow window, scrolled when they do not fit. The test IDE
    // has no screen and does not lay the tabs out in rows, so the policy is what can be checked here
    public void testTheTabsStayInOneScrolledRow() {
        final JTabbedPane tabbedPane = new MetricsDisplay(getProject()).getTabbedPane();
        assertEquals(JTabbedPane.SCROLL_TAB_LAYOUT, tabbedPane.getTabLayoutPolicy());
    }

    // Works the rows out off the EDT and gives them to the model in it
    private static void finish(Callable<Runnable> work) {
        final List<Runnable> show = new ArrayList<>();
        ResultsUpdates.offTheEdt(() -> show.add(work.call()));
        show.get(0).run();
    }

    // Lays out the components from the top, as a window shown would
    private static void layOut(Component component) {
        if (component instanceof Container container) {
            container.doLayout();
            for (Component child : container.getComponents()) {
                layOut(child);
            }
        }
    }

    // MTR-179: in a view the loading state waits a moment before it shows, so work shorter than that never shows it.
    // An update veils every tab; the rows of a large table only the table, not the filter field above it, where the
    // text is typed
    public void testTheLoadingStateWaitsAndVeilsOnlyTheTableWhoseRowsAreWorkedOut() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setViewLifetime(getTestRootDisposable());
        final UpdatingLayer veil = display.getUpdatingLayer();
        final JComponent component = display.getComponent();
        component.setSize(800, 600);

        english(() -> display.setMetricsResults(new MetricDisplaySpecification(), largeMethodRun(),
                selectedProfile()));

        assertNull(veil.getText());
        assertEquals(List.of(), veil.veiled(component));
        final Alarm alarm = display.veilAlarm();
        assertNotNull(alarm);
        assertEquals(1, alarm.getActiveRequestCount());
        english(alarm::drainRequestsInTest);
        assertEquals("Updating the results...", veil.getText());
        assertEquals(List.of(new Rectangle(0, 0, 800, 600)), veil.veiled(component));
        ResultsUpdates.waitForShown();
        assertNull(veil.getText());
        assertEquals(0, alarm.getActiveRequestCount());

        display.getTabbedPane().setSelectedComponent(display.tabOf(MetricLevel.METHOD));
        layOut(component);
        final ResultsTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final List<Callable<Runnable>> work = new ArrayList<>();
        model.workOffEdt((rows, failed) -> {
            work.add(rows);
            return new AsyncPromise<>();
        }, display::refreshUpdatingLayer);
        final int elementColumn = table.convertColumnIndexToView(model.getElementColumn());

        english(() -> ColumnMenu.sort(table, elementColumn, true));
        assertNull(veil.getText());
        assertEquals(1, alarm.getActiveRequestCount());
        finish(work.get(0));
        assertEquals(0, alarm.getActiveRequestCount());
        assertNull(veil.getText());

        english(() -> ColumnMenu.sort(table, elementColumn, false));
        assertNull(veil.getText());
        english(alarm::drainRequestsInTest);
        assertEquals("Updating the results...", veil.getText());
        final JScrollPane scrollPane = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, table);
        final Rectangle tableArea =
                SwingUtilities.convertRectangle(scrollPane.getParent(), scrollPane.getBounds(), component);
        final SearchTextField field = display.getFilterField(MetricLevel.METHOD);
        final Rectangle fieldArea = SwingUtilities.convertRectangle(field.getParent(), field.getBounds(), component);
        assertTrue(tableArea.height > 0 && fieldArea.height > 0);
        assertEquals(List.of(tableArea), veil.veiled(component));
        assertFalse(tableArea.intersects(fieldArea));
        finish(work.get(1));
        assertNull(veil.getText());
        assertEquals(List.of(), veil.veiled(component));
    }

    // MTR-179: a loading state already shown stays on while the tables take an update and go on working out rows,
    // now only over the table, rather than going and coming back after its delay
    public void testALoadingStateShownStaysOnWhileTheTablesTakeAnUpdate() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setViewLifetime(getTestRootDisposable());
        final UpdatingLayer veil = display.getUpdatingLayer();
        final JComponent component = display.getComponent();
        component.setSize(800, 600);
        display.setMetricsResults(new MetricDisplaySpecification(), largeMethodRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        display.getTabbedPane().setSelectedComponent(display.tabOf(MetricLevel.METHOD));
        layOut(component);
        final ResultsTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final List<Callable<Runnable>> work = new ArrayList<>();
        model.workOffEdt((rows, failed) -> {
            work.add(rows);
            return new AsyncPromise<>();
        }, display::refreshUpdatingLayer);
        final Alarm alarm = display.veilAlarm();

        english(() -> display.updateMetricsResults(largeMethodRun()));
        english(alarm::drainRequestsInTest);
        assertEquals(List.of(new Rectangle(0, 0, 800, 600)), veil.veiled(component));
        english(() -> ColumnMenu.sort(table, table.convertColumnIndexToView(model.getElementColumn()), true));
        english(ResultsUpdates::waitForShown);

        // The update dropped the rows of the sort worked out from the rows of before, and works them out from its own
        assertEquals(2, work.size());
        assertTrue(model.isWorkingOutRows());
        assertEquals("Updating the results...", veil.getText());
        final JScrollPane scrollPane = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, table);
        assertEquals(List.of(SwingUtilities.convertRectangle(scrollPane.getParent(), scrollPane.getBounds(),
                component)), veil.veiled(component));
        assertEquals(0, alarm.getActiveRequestCount());
        finish(work.get(1));
        assertNull(veil.getText());
    }

    // MTR-179: once the view is closed the loading state that waited for its delay does not show, and the rows being
    // worked out are dropped
    public void testNoLoadingStateAfterTheViewIsClosed() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final Disposable view = Disposer.newDisposable("results view");
        Disposer.register(getTestRootDisposable(), view);
        display.setViewLifetime(view);
        display.setMetricsResults(new MetricDisplaySpecification(), largeMethodRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        final ResultsTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final List<String> before = model.rowsNow();
        final Alarm alarm = display.veilAlarm();

        english(() -> ColumnMenu.sort(table, table.convertColumnIndexToView(model.getElementColumn()), true));
        assertEquals(1, alarm.getActiveRequestCount());
        Disposer.dispose(view);
        ResultsUpdates.waitForShown();

        assertNull(display.veilAlarm());
        assertEquals(0, alarm.getActiveRequestCount());
        assertNull(display.getUpdatingLayer().getText());
        assertFalse(model.isWorkingOutRows());
        assertEquals(before, model.rowsNow());
    }
}
