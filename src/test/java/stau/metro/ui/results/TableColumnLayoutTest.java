package stau.metro.ui.results;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.fileTypes.FileType;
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
import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

public class TableColumnLayoutTest extends BasePlatformTestCase {

    // The profile the results are shown with
    private static MetricsProfile selectedProfile() {
        return MetricsProfileRepository.getInstance().getSelectedProfile();
    }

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
            table = display.getTable(MetricLevel.METHOD);
            layout = display.getColumnLayout(MetricLevel.METHOD);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        });

        assertTrue(errors.toString(), errors.isEmpty());
        assertEquals(List.of("@element", "method.loc", "method.nbd", "method.ncloc", "method.cc"), shown());
        for (String id : shown().subList(1, 5)) {
            assertEquals(id, JBUI.scale(100), column(id).getPreferredWidth());
        }
        final MetricTableModel model = (MetricTableModel) table.getModel();
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        assertTrue(model.isAscending());

        column("method.nbd").setWidth(111);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        final MetricTableSpecification after = legacy.getSpecification(MetricLevel.METHOD);
        assertEquals(after.getColumnOrder().toString(), List.of("@element", "method.loc",
                "method.nbd", "method.ncloc", "method.cc"), after.getColumnOrder());
    }

    public void testAColumnWithoutASavedWidthGetsTheDefaultWidth() {
        final MetricDisplaySpecification partial = new MetricDisplaySpecification();
        final MetricTableSpecification method = partial.getSpecification(MetricLevel.METHOD);
        method.setColumnOrder(new ArrayList<>(List.of("@element", "method.cc")));
        method.setColumnWidths(new ArrayList<>(List.of(300, 61)));

        display.setMetricsResults(partial, newRun(), selectedProfile());
        table = display.getTable(MetricLevel.METHOD);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        assertEquals(61, column("method.cc").getPreferredWidth());
        for (String id : List.of("method.loc", "method.ncloc", "method.nbd")) {
            assertEquals(id, JBUI.scale(100), column(id).getPreferredWidth());
        }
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
        final JTable fileTable = other.getTable(MetricLevel.FILE_TYPE);
        final MetricTableModel model = (MetricTableModel) fileTable.getModel();
        final int width = fileTable.getColumnModel().getColumn(fileTable.convertColumnIndexToView(
                model.getElementColumn())).getPreferredWidth();

        final int shownText = fileTable.getFontMetrics(fileTable.getFont()).stringWidth(wide.getDescription());
        assertTrue(width + " < " + shownText, width >= shownText);
    }

    public void testColumnsAreOrderedByAbbreviationByDefault() {
        assertEquals(List.of("@element", "method.loc", "method.nbd", "method.ncloc", "method.cc"), shown());
    }

    public void testAColumnDroppedAnywhereStaysThere() {
        final List<String> dropped = List.of("@element", "method.cc", "method.loc", "method.nbd", "method.ncloc");

        table.getColumnModel().moveColumn(4, 1);   // v(G) dropped right after the element

        assertEquals(dropped, shown());
        assertEquals(dropped, saved().getColumnOrder());

        display.updateMetricsResults(newRun());
        assertEquals(dropped, shown());
    }

    // The order the build before this change saved: grouped by aspect
    public void testASavedOrderAndItsWidthsAreShownAsSaved() {
        final List<String> order = List.of("@element", "method.loc", "method.ncloc", "method.nbd", "method.cc");
        final MetricDisplaySpecification stored = new MetricDisplaySpecification();
        stored.getSpecification(MetricLevel.METHOD).setColumns(order, List.of(300, 61, 62, 63, 64));

        display.setMetricsResults(stored, newRun(), selectedProfile());
        table = display.getTable(MetricLevel.METHOD);

        assertEquals(order, shown());
        assertEquals(63, column("method.nbd").getPreferredWidth());
    }

    public void testAWidthChangedAfterAnUpdateIsSaved() {
        display.updateMetricsResults(newRun());

        column("method.nbd").setWidth(123);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        assertEquals(123, savedWidth("method.nbd"));
    }

    public void testWidthsSurviveADragAndAnUpdate() {
        column("method.nbd").setWidth(123);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        table.getColumnModel().moveColumn(4, 1);
        display.updateMetricsResults(newRun());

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
}
