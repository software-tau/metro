package stau.metro.ui.results;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.filetypes.FileTypeMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.MetricTableSpecification;

import javax.swing.*;
import javax.swing.table.TableColumn;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

public class TableColumnLayoutTest extends BasePlatformTestCase {

    // The profile the results are shown with
    private static MetricsProfile selectedProfile() {
        return MetricsProfileRepository.getInstance().getSelectedProfile();
    }

    // Those with thresholds in the profile, then the others, each by abbreviation: NBD, v(G), LOC, NCLOC
    private static final List<String> DEFAULT_ORDER =
            List.of("@element", "method.nbd", "method.ncloc", "method.cc", "method.loc");

    private MetricsDisplay display;
    private MetricDisplaySpecification specification;
    private JTable table;
    private TableColumnLayout layout;

    // Named newRun, not run: TestCase (junit.framework) already declares an instance run() with no arguments.
    private static MetricsRun newRun() {
        final MetricsRun run = new MetricsRun();
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m()", 1.0);
        methods.postValue(MethodMetrics.NESTING_DEPTH, "A.m()", 1.0);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 3.0);
        methods.postValue(MethodMetrics.SOURCE_LINES_OF_CODE, "A.m()", 2.0);
        return run;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        display = new MetricsDisplay(getProject());
        specification = new MetricDisplaySpecification();
        display.setMetricsResults(specification, newRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        table = display.getTable(MetricLevel.METHOD);
        layout = display.getColumnLayout(MetricLevel.METHOD);
    }

    private List<String> shown() {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final List<String> ids = new ArrayList<>();
        for (int column = 0; column < table.getColumnCount(); column++) {
            ids.add(model.getColumnId(table.convertColumnIndexToModel(column)));
        }
        return ids;
    }

    private TableColumn column(String id) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        for (int column = 0; column < table.getColumnCount(); column++) {
            if (model.getColumnId(table.convertColumnIndexToModel(column)).equals(id)) {
                return table.getColumnModel().getColumn(column);
            }
        }
        throw new AssertionError("No visible column " + id);
    }

    private MetricTableSpecification saved() {
        return specification.getSpecification(MetricLevel.METHOD);
    }

    private int savedWidth(String id) {
        return saved().getColumnWidths().get(saved().getColumnOrder().indexOf(id));
    }

    // A layout saved by an earlier build names its columns by abbreviation
    public void testALayoutSavedByAbbreviationGoesBackToTheDefaults() {
        final MetricDisplaySpecification legacy = new MetricDisplaySpecification();
        final MetricTableSpecification method = legacy.getSpecification(MetricLevel.METHOD);
        method.setColumnOrder(new ArrayList<>(List.of("@element", "v(G)", "NBD", "LOC", "NCLOC")));
        method.setColumnWidths(new ArrayList<>(List.of(300, 61, 62, 63, 64)));
        method.setSortColumn(4);
        method.setSortColumnId("v(G)");
        method.setAscending(false);

        final List<String> errors = loggedErrors(() -> {
            display.setMetricsResults(legacy, newRun(), selectedProfile());
            ResultsUpdates.waitForShown();
            table = display.getTable(MetricLevel.METHOD);
            layout = display.getColumnLayout(MetricLevel.METHOD);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        });

        assertTrue(errors.toString(), errors.isEmpty());
        assertEquals(DEFAULT_ORDER, shown());
        for (String id : shown().subList(1, 5)) {
            assertEquals(id, valuesWidth(id), column(id).getPreferredWidth());
        }
        final MetricTableModel model = (MetricTableModel) table.getModel();
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        assertTrue(model.isAscending());

        column("method.nbd").setWidth(111);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        final MetricTableSpecification after = legacy.getSpecification(MetricLevel.METHOD);
        assertEquals(DEFAULT_ORDER, after.getColumnOrder());
    }

    public void testAColumnWithoutASavedWidthGetsTheDefaultWidth() {
        final MetricDisplaySpecification partial = new MetricDisplaySpecification();
        final MetricTableSpecification method = partial.getSpecification(MetricLevel.METHOD);
        method.setColumnOrder(new ArrayList<>(List.of("@element", "method.cc")));
        method.setColumnWidths(new ArrayList<>(List.of(300, 61)));

        display.setMetricsResults(partial, newRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        table = display.getTable(MetricLevel.METHOD);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        assertEquals(61, column("method.cc").getPreferredWidth());
        for (String id : List.of("method.loc", "method.ncloc", "method.nbd")) {
            assertEquals(id, valuesWidth(id), column(id).getPreferredWidth());
        }
    }

    // The width that a column gets by itself: that of its header or of its values, the wider one, and not less than 56
    private int valuesWidth(String id) {
        final TableColumn column = column(id);
        return Math.max(JBUI.scale(56), Math.max(((ResultsTable) table).valuesWidth(column),
                ((HeaderRenderer) column.getHeaderRenderer()).fullWidth(table, column)));
    }

    // Three digits do not need the width of ten: more columns are in sight, and the layouts saved with the width that
    // every column started with, 100, get it too
    public void testAColumnIsAsWideAsItsHeaderAndItsValues() {
        table.setSize(table.getPreferredSize());
        table.doLayout();
        column("method.ncloc").setWidth(90);   // the layout is saved from the first change on
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        final int narrow = column("method.nbd").getPreferredWidth();
        assertTrue("" + narrow, narrow >= JBUI.scale(56) && narrow < JBUI.scale(90));
        assertEquals("what is saved says that it follows its values", JBUI.scale(100), savedWidth("method.nbd"));

        final MetricsRun wide = newRun();
        wide.getResults(MetricLevel.METHOD).postValue(MethodMetrics.NESTING_DEPTH, "A.m()", 1234567890.0);
        display.updateMetricsResults(wide);
        ResultsUpdates.waitForShown();
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        assertTrue(column("method.nbd").getPreferredWidth() > narrow);
        assertEquals(JBUI.scale(100), savedWidth("method.nbd"));

        final List<String> order = List.of("@element", "method.nbd", "method.loc", "method.ncloc", "method.cc");
        final MetricDisplaySpecification stored = new MetricDisplaySpecification();
        stored.getSpecification(MetricLevel.METHOD).setColumns(order, List.of(300, 100, 130, 100, 100), 1f);
        show(stored);
        assertEquals(valuesWidth("method.nbd"), column("method.nbd").getPreferredWidth());
        assertEquals("the one the user chose", JBUI.scale(130), column("method.loc").getPreferredWidth());
    }

    // A number cut by the edge of its cell reads as another number: the column has room for each value, whatever the
    // digits, also for one that the name filter hides now
    public void testEveryValueFitsInItsColumn() {
        final MetricsRun run = new MetricsRun();
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        final double[] values = {0, 7, -40, 88, 99.999, 444, 1111, 8888, 12345.678, 1e6, 999999};
        for (int i = 0; i < values.length; i++) {
            methods.postValue(MethodMetrics.NESTING_DEPTH, "A.m" + i + "()", values[i]);
        }
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        table = display.getTable(MetricLevel.METHOD);
        table.setSize(table.getPreferredSize());
        table.doLayout();
        final int column = shown().indexOf("method.nbd");
        final int room = MetricCellRenderer.cellWidth(table, column);
        assertEquals(values.length, table.getRowCount());
        for (int row = 0; row < table.getRowCount(); row++) {
            final Component cell = table.prepareRenderer(table.getCellRenderer(row, column), row, column);
            assertTrue(cell + " in " + room, cell.getPreferredSize().width <= room);
        }

        final int before = column("method.nbd").getPreferredWidth();
        ((MetricTableModel) table.getModel()).setNameFilter("A.m1()");
        assertEquals(before, valuesWidth("method.nbd"));
    }

    // A file type whose description is the text its row shows
    private static FileType fileType(String description, Icon icon) {
        return new FileType() {
            @Override
            public @NotNull String getName() {
                return "Test " + description;
            }

            @Override
            public @NotNull String getDescription() {
                return description;
            }

            @Override
            public @NotNull String getDefaultExtension() {
                return "wide";
            }

            @Override
            public Icon getIcon() {
                return icon;
            }

            @Override
            public boolean isBinary() {
                return false;
            }
        };
    }

    private int initialElementWidthOfFileTypes(boolean withIcons) {
        final String name = "W".repeat(30);
        final MetricsRun run = new MetricsRun();
        final MetricsResult fileTypes = run.getResults(MetricLevel.FILE_TYPE);
        fileTypes.postValue(FileTypeMetrics.NUM_FILES, name + "1", 1.0);
        fileTypes.postValue(FileTypeMetrics.NUM_FILES, name + "2", 1.0);
        if (withIcons) {
            // The description is the text of the row, so it is as wide as the key of the run without icons
            fileTypes.setOriginalForMeasuredObject(name + "1", fileType(name + "1", JavaFileType.INSTANCE.getIcon()));
            fileTypes.setOriginalForMeasuredObject(name + "2", fileType(name + "2", JavaFileType.INSTANCE.getIcon()));
        }
        final MetricsDisplay other = new MetricsDisplay(getProject());
        other.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        final JTable fileTable = other.getTable(MetricLevel.FILE_TYPE);
        final MetricTableModel model = (MetricTableModel) fileTable.getModel();
        return fileTable.getColumnModel().getColumn(fileTable.convertColumnIndexToView(model.getElementColumn()))
                .getPreferredWidth();
    }

    // U-14: the initial width of the element column leaves room for the icon of the rows
    public void testTheInitialElementWidthCountsTheIcon() {
        final int without = initialElementWidthOfFileTypes(false);
        final int with = initialElementWidthOfFileTypes(true);

        assertTrue(without > JBUI.scale(100));
        assertEquals(JavaFileType.INSTANCE.getIcon().getIconWidth(), with - without);
    }

    // D-05: the width follows the text the cell shows (the file type description), not the key of the row
    public void testTheInitialElementWidthMeasuresTheShownText() {
        final FileType wide = fileType("W".repeat(30), null);
        final MetricsRun run = new MetricsRun();
        final MetricsResult fileTypes = run.getResults(MetricLevel.FILE_TYPE);
        fileTypes.postValue(FileTypeMetrics.NUM_FILES, "w", 1.0);
        fileTypes.setOriginalForMeasuredObject("w", wide);
        final MetricsDisplay other = new MetricsDisplay(getProject());
        other.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        final JTable fileTable = other.getTable(MetricLevel.FILE_TYPE);
        final MetricTableModel model = (MetricTableModel) fileTable.getModel();
        final int width = fileTable.getColumnModel().getColumn(fileTable.convertColumnIndexToView(
                model.getElementColumn())).getPreferredWidth();

        final int shownText = fileTable.getFontMetrics(fileTable.getFont()).stringWidth(wide.getDescription());
        assertTrue(width + " < " + shownText, width >= shownText);
    }

    // The metrics with thresholds, all but LOC in this profile, are what places the rows: they go first, and the others
    // may be out of view
    public void testTheMetricsWithThresholdsGoFirstByDefault() {
        assertEquals(DEFAULT_ORDER, shown());
    }

    // The name takes no more than a third of a tool window by default, and is cut at the start, where its packages are
    public void testALongNameLeavesRoomForTheMetrics() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                "org.example.a.very.long.name.of.a.package.that.has.many.parts.in.it.ShortName.go()", 1.0);
        final MetricsDisplay other = new MetricsDisplay(getProject());
        other.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        table = other.getTable(MetricLevel.METHOD);
        assertEquals(JBUI.scale(320), column("@element").getPreferredWidth());
    }

    // "… → 98.61%" does not say whether the value went up or down: the column has room for both values while the results
    // are compared, and the width that is saved is the one it had
    public void testAComparisonMakesRoomForBothValuesAndDoesNotSaveIt() {
        final MetricsRun before = newRun();
        before.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 1234567890123456.0);
        column("method.ncloc").setWidth(90);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        final int usual = savedWidth("method.loc");

        display.overlayWithDiff(before);
        ResultsUpdates.waitForShown();
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        final int column = shown().indexOf("method.loc");
        final int width = column("method.loc").getPreferredWidth();
        assertTrue("" + width, width > JBUI.scale(100));
        table.setSize(table.getPreferredSize());
        table.doLayout();
        final String shown = table.prepareRenderer(table.getCellRenderer(0, column), 0, column).toString();
        assertTrue(shown + " in " + table.getColumnModel().getColumn(column).getWidth() + ", needs " + width, shown.contains("1,234,567,890,123,456"));
        assertEquals("nothing changed", 90, column("method.ncloc").getPreferredWidth());
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        assertEquals(usual, savedWidth("method.loc"));

        display.removeDiffOverlay();
        ResultsUpdates.waitForShown();
        assertEquals(usual, column("method.loc").getPreferredWidth());
    }

    public void testAColumnDroppedAnywhereStaysThere() {
        table.getColumnModel().moveColumn(shown().indexOf("method.cc"), 1);   // v(G) dropped right after the element
        final List<String> dropped = List.of("@element", "method.cc", "method.nbd", "method.ncloc", "method.loc");
        assertEquals(dropped, shown());

        assertEquals(dropped, shown());
        assertEquals(dropped, saved().getColumnOrder());

        display.updateMetricsResults(newRun());
        ResultsUpdates.waitForShown();
        assertEquals(dropped, shown());
    }

    // The order the build before this change saved: grouped by aspect
    public void testASavedOrderAndItsWidthsAreShownAsSaved() {
        final List<String> order = List.of("@element", "method.loc", "method.ncloc", "method.nbd", "method.cc");
        final MetricDisplaySpecification stored = new MetricDisplaySpecification();
        stored.getSpecification(MetricLevel.METHOD).setColumns(order, List.of(300, 61, 62, 63, 64));

        display.setMetricsResults(stored, newRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        table = display.getTable(MetricLevel.METHOD);

        assertEquals(order, shown());
        assertEquals(63, column("method.nbd").getPreferredWidth());
    }

    public void testAWidthChangedAfterAnUpdateIsSaved() {
        display.updateMetricsResults(newRun());
        ResultsUpdates.waitForShown();

        column("method.nbd").setWidth(123);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        assertEquals(123, savedWidth("method.nbd"));
    }

    public void testWidthsSurviveADragAndAnUpdate() {
        column("method.nbd").setWidth(123);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        table.getColumnModel().moveColumn(4, 1);
        display.updateMetricsResults(newRun());
        ResultsUpdates.waitForShown();

        assertEquals(123, savedWidth("method.nbd"));
        assertEquals(123, column("method.nbd").getPreferredWidth());
    }

    // U12: a layout sets every width; they are saved once, after it
    public void testWidthsAreSavedOnceAfterTheLayout() {
        column("method.loc").setWidth(70);
        column("method.nbd").setWidth(80);
        assertFalse(saved().getColumnWidths().contains(70));

        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        assertEquals(70, savedWidth("method.loc"));
        assertEquals(80, savedWidth("method.nbd"));
    }

    // The layout the user chose: columns moved and widths changed, saved
    private List<String> chooseALayout() {
        table.getColumnModel().moveColumn(shown().indexOf("method.cc"), 1);
        table.getColumnModel().moveColumn(shown().indexOf("method.ncloc"), 2);
        table.getColumnModel().moveColumn(shown().indexOf("method.loc"), 3);
        column("method.nbd").setWidth(140);
        column("method.loc").setWidth(90);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        final List<String> chosen = List.of("@element", "method.cc", "method.ncloc", "method.loc", "method.nbd");
        assertEquals(chosen, shown());
        assertEquals(chosen, saved().getColumnOrder());
        return chosen;
    }

    // MTR-39: a table with only the element column, as the warnings filter leaves it, does not erase the layout
    public void testALayoutSurvivesATableWithOnlyTheElementColumn() {
        final List<String> chosen = chooseALayout();
        final int elementWidth = savedWidth("@element");

        display.setShowOnlyWarnings(true);
        ResultsUpdates.waitForShown();
        display.updateMetricsResults(newRun());
        ResultsUpdates.waitForShown();
        assertEquals(List.of("@element"), shown());
        // Whatever the table does with a table of one column: a drag, a width
        column("@element").setWidth(elementWidth + 10);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        table.getColumnModel().moveColumn(0, 0);

        assertEquals(chosen, saved().getColumnOrder());
        assertEquals(140, savedWidth("method.nbd"));
        assertEquals(90, savedWidth("method.loc"));
        assertEquals(elementWidth + 10, savedWidth("@element"));

        display.setShowOnlyWarnings(false);
        ResultsUpdates.waitForShown();
        display.updateMetricsResults(newRun());
        ResultsUpdates.waitForShown();
        table = display.getTable(MetricLevel.METHOD);
        assertEquals(chosen, shown());
        assertEquals(140, column("method.nbd").getPreferredWidth());
        assertEquals(90, column("method.loc").getPreferredWidth());
    }

    // MTR-39: the columns a table lacks keep their place among their neighbours and their width
    public void testALayoutSurvivesATableWithSomeColumns() {
        final List<String> chosen = chooseALayout();   // element, v(G), NCLOC, LOC, NBD
        final MetricsRun partial = new MetricsRun();
        final MetricsResult methods = partial.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m()", 1.0);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 3.0);

        display.updateMetricsResults(partial);
        ResultsUpdates.waitForShown();
        assertEquals(List.of("@element", "method.cc", "method.loc"), shown());
        table.getColumnModel().moveColumn(2, 1);   // LOC before v(G)
        column("method.loc").setWidth(77);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        // NCLOC stays after v(G) and NBD after LOC, though v(G) and LOC changed places
        assertEquals(List.of("@element", "method.loc", "method.nbd", "method.cc", "method.ncloc"),
                saved().getColumnOrder());
        assertEquals(77, savedWidth("method.loc"));
        assertEquals(140, savedWidth("method.nbd"));
        assertEquals(chosen.size(), saved().getColumnWidths().size());

        display.updateMetricsResults(newRun());
        ResultsUpdates.waitForShown();
        assertEquals(List.of("@element", "method.loc", "method.nbd", "method.cc", "method.ncloc"), shown());
        assertEquals(140, column("method.nbd").getPreferredWidth());
    }

    private void show(MetricDisplaySpecification shown) {
        display.setMetricsResults(shown, newRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        table = display.getTable(MetricLevel.METHOD);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
    }

    // MTR-159: a width saved at one scale is the same logical size at another
    public void testASavedWidthFollowsAChangeOfTheScale() {
        final MetricDisplaySpecification stored = new MetricDisplaySpecification();
        IdeLook.withScale(1f, () -> {
            show(stored);
            column("method.nbd").setWidth(123);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        });
        final MetricTableSpecification method = stored.getSpecification(MetricLevel.METHOD);
        assertEquals(123, method.getColumnWidths().get(method.getColumnOrder().indexOf("method.nbd")).intValue());
        assertEquals(1f, method.getColumnWidthScale());

        IdeLook.withScale(2f, () -> {
            show(stored);
            assertEquals(246, column("method.nbd").getPreferredWidth());
            // Showing it at another scale does not change what was saved until the user does
            assertEquals(123, method.getColumnWidths().get(method.getColumnOrder().indexOf("method.nbd")).intValue());
            column("method.loc").setWidth(300);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            assertEquals(2f, method.getColumnWidthScale());
            assertEquals(300, method.getColumnWidths().get(method.getColumnOrder().indexOf("method.loc")).intValue());
        });

        IdeLook.withScale(1f, () -> {
            show(stored);
            assertEquals(150, column("method.loc").getPreferredWidth());
        });
    }

    // MTR-159: the widths of the columns a table lacks are brought to the scale the layout is saved at
    public void testTheWidthsOfAbsentColumnsAreSavedAtTheNewScale() {
        final MetricTableSpecification method = saved();
        IdeLook.withScale(1f, () -> {
            column("method.nbd").setWidth(140);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            assertEquals(1f, method.getColumnWidthScale());
        });

        IdeLook.withScale(2f, () -> {
            display.setShowOnlyWarnings(true);
            ResultsUpdates.waitForShown();
            display.updateMetricsResults(newRun());
            ResultsUpdates.waitForShown();
            table = display.getTable(MetricLevel.METHOD);
            assertEquals(List.of("@element"), shown());
            column("@element").setWidth(500);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

            assertEquals(2f, method.getColumnWidthScale());
            assertEquals(500, savedWidth("@element"));
            assertEquals(280, savedWidth("method.nbd"));
        });
    }

    public void testASavedWidthDoesNotChangeAtTheSameScale() {
        final MetricDisplaySpecification stored = new MetricDisplaySpecification();
        IdeLook.withScale(1.5f, () -> {
            show(stored);
            column("method.nbd").setWidth(123);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            show(stored);
            assertEquals(123, column("method.nbd").getPreferredWidth());
        });
        assertEquals(1.5f, stored.getSpecification(MetricLevel.METHOD).getColumnWidthScale());
    }

    // MTR-159: the widths saved by 0.1.4 have no scale; they are shown as they are, and from then on have one
    public void testWidthsSavedWithoutAScaleAreShownAsTheyAre() {
        final MetricDisplaySpecification legacy = new MetricDisplaySpecification();
        final MetricTableSpecification method = legacy.getSpecification(MetricLevel.METHOD);
        method.setColumns(List.of("@element", "method.loc", "method.nbd", "method.ncloc", "method.cc"),
                List.of(300, 61, 62, 63, 64));
        assertEquals(0f, method.getColumnWidthScale());

        IdeLook.withScale(2f, () -> {
            show(legacy);
            assertEquals(300, column("@element").getPreferredWidth());
            assertEquals(62, column("method.nbd").getPreferredWidth());

            column("method.cc").setWidth(80);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            assertEquals(2f, method.getColumnWidthScale());
            assertEquals(80, method.getColumnWidths().get(method.getColumnOrder().indexOf("method.cc")).intValue());
        });
    }

    // The results in a scroll pane, whose table is as wide as its columns ask for
    private void layOut() {
        table.setSize(table.getPreferredSize());
        table.doLayout();
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
    }

    private List<Integer> widths() {
        return shown().stream().map(id -> column(id).getPreferredWidth()).toList();
    }

    // With NBD as wide as the user chose, the others as their values, and all of it saved
    private void showWithAChosenWidth() {
        show(specification);
        layOut();
        column("method.nbd").setPreferredWidth(140);
        layOut();
        assertEquals(List.of(1f, 140, 100), List.of(saved().getColumnWidthScale(), savedWidth("method.nbd"),
                savedWidth("method.loc")));
    }

    // The layouts that the tables save while the action runs
    private int savesDuring(Runnable action) {
        final int[] saves = {0};
        final Disposable listening = Disposer.newDisposable();
        ApplicationManager.getApplication().getMessageBus().connect(listening)
                .subscribe(TableLayoutListener.TOPIC, (layout, source) -> saves[0]++);
        try {
            action.run();
        } finally {
            Disposer.dispose(listening);
        }
        return saves[0];
    }

    // A number cut by a zoom reads as another one
    public void testAZoomWithTheResultsOpenKeepsTheWidthsInProportionAndSavesNothing() {
        display.setViewLifetime(getTestRootDisposable());
        IdeLook.withScale(1f, () -> {
            showWithAChosenWidth();
            final List<Integer> before = widths();
            assertEquals(0, savesDuring(() -> {
                IdeLook.change(1.5f, 1.5f, display.getComponent(), () -> {
                    layOut();
                    assertEquals(210, column("method.nbd").getWidth());
                    assertEquals(valuesWidth("method.loc"), column("method.loc").getWidth());
                    assertTrue(column("method.loc").getWidth() > before.get(shown().indexOf("method.loc")));
                    assertEquals(Math.round(before.getFirst() * 1.5f), column("@element").getWidth());
                });
                IdeLook.follow(display.getComponent());
                layOut();
            }));
            assertEquals("zoomed back", before, widths());
            assertEquals(1f, saved().getColumnWidthScale());
            assertEquals(140, savedWidth("method.nbd"));
        });
    }

    // The columns that the user does not touch go on being as wide as their values, and the one with a chosen width keeps
    // its size on the screen
    public void testAColumnMovedAfterAZoomSavesTheWidthsAtTheNewScale() {
        display.setViewLifetime(getTestRootDisposable());
        IdeLook.withScale(1f, () -> {
            showWithAChosenWidth();
            IdeLook.change(1.5f, 1.5f, display.getComponent(), () -> {
                layOut();
                table.moveColumn(1, 2);
                PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
                assertEquals(1.5f, saved().getColumnWidthScale());
                assertEquals(210, savedWidth("method.nbd"));
                assertEquals("that of its values", 150, savedWidth("method.loc"));
                show(specification);
                assertEquals(valuesWidth("method.loc"), column("method.loc").getPreferredWidth());
            });
        });
    }

    public void testAWidthChosenJustBeforeAZoomIsSavedAtTheScaleItWasChosenAt() {
        display.setViewLifetime(getTestRootDisposable());
        IdeLook.withScale(1f, () -> {
            showWithAChosenWidth();
            column("method.ncloc").setWidth(120);   // the zoom comes before it is saved
            IdeLook.change(1.5f, 1.5f, display.getComponent(), () -> {
                assertEquals(1f, saved().getColumnWidthScale());
                assertEquals(120, savedWidth("method.ncloc"));
                assertEquals(180, column("method.ncloc").getPreferredWidth());
            });
        });
    }

    // The look of the IDE also changes with the theme, with the same scale and the same font
    public void testAnotherThemeLeavesTheTableAsItIs() {
        display.setViewLifetime(getTestRootDisposable());
        IdeLook.withScale(1f, () -> {
            showWithAChosenWidth();
            table.setRowSelectionInterval(0, 0);
            table.setColumnSelectionInterval(2, 2);
            final TableColumn selected = table.getColumnModel().getColumn(2);
            final List<Integer> before = widths();
            assertEquals(0, savesDuring(() -> IdeLook.change(1f, 1f, display.getComponent(), this::layOut)));
            assertEquals(before, widths());
            assertSame("the columns are the same ones", selected, table.getColumnModel().getColumn(2));
            assertEquals(2, table.getSelectedColumn());
            assertEquals(0, table.getSelectedRow());
        });
    }

    // A larger font with the same scale, as with a zoom of 110%
    public void testAnotherFontOnlyMovesTheColumnsAsWideAsTheirValues() {
        display.setViewLifetime(getTestRootDisposable());
        IdeLook.withScale(1f, () -> {
            showWithAChosenWidth();
            final int element = column("@element").getPreferredWidth();
            assertEquals(0, savesDuring(() -> IdeLook.change(1f, 1.5f, display.getComponent(), () -> {
                layOut();
                assertEquals(140, column("method.nbd").getWidth());
                assertEquals(element, column("@element").getWidth());
                assertEquals(valuesWidth("method.loc"), column("method.loc").getWidth());
            })));
        });
    }

    public void testTheTablesOfAClosedViewDoNotFollowTheLook() {
        final Disposable view = Disposer.newDisposable();
        display.setViewLifetime(view);
        IdeLook.withScale(1f, () -> {
            showWithAChosenWidth();
            final List<Integer> before = widths();
            Disposer.dispose(view);
            IdeLook.change(1.5f, 1.5f, display.getComponent(), () -> assertEquals(before, widths()));
        });
    }

    // The Summary has columns of its own, which nothing saves
    public void testTheSummaryFollowsAZoomToo() {
        display.setViewLifetime(getTestRootDisposable());
        final MetricsRun run = newRun();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.bad()", 90.0);
        IdeLook.withScale(1f, () -> {
            display.setMetricsResults(specification, run, selectedProfile());
            ResultsUpdates.waitForShown();
            final HotSpotTable hotSpots = display.getSummaryPanel().hotSpotTable();
            final TableColumn category = hotSpots.getColumnModel()
                    .getColumn(hotSpots.convertColumnIndexToView(HotSpotTableModel.LEVEL_COLUMN));
            final int before = ((HideableColumn) category).widthWhenShown();
            IdeLook.change(1.5f, 1.5f, display.getComponent(), () -> assertEquals(Math.round(before * 1.5f),
                    ((HideableColumn) category).widthWhenShown(), 1));
        });
    }
}
