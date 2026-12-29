package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.SimpleColoredComponent;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nullable;
import stau.metro.breakdown.ShownBreakdown;
import stau.metro.breakdown.ShownTree;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;

import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

/// The numbers of the results that open what they come from ([ValueLinks]).
public class ValueLinksTest extends MetricTestCase {

    private static final MetricsProfile PROFILE = BackgroundRun.enabledProfile("cycles",
            ClassMetrics.NUM_CYCLIC_DEPENDENCIES, ClassMetrics.NUM_DEPENDENCIES, PackageMetrics.NUM_CYCLIC_DEPENDENCIES,
            ClassMetrics.LACK_OF_COHESION_OF_METHODS, ClassMetrics.RESPONSE_FOR_CLASS,
            ClassMetrics.COUPLING_BETWEEN_OBJECTS, MethodMetrics.CYCLOMATIC_COMPLEXITY);

    private MetricsDisplay display;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        addClasses("package p; public class A { B b; }", "package p; public class B { A a; int one() { return 1; } }",
                "package p; public class Alone { q.C c; }", "package q; public class C { p.Alone back; }");
        show(BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()), PROFILE, 120_000));
    }

    private void show(MetricsRun run) {
        display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, PROFILE);
        ResultsUpdates.waitForShown();
    }

    private ResultsTable table(MetricLevel level) {
        final ResultsTable table = display.getTable(level);
        table.setSize(table.getPreferredSize());
        table.doLayout();
        return table;
    }

    private static int columnOf(ResultsTable table, String metric) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        for (int i = 0; i < table.getColumnCount(); i++) {
            final int column = table.convertColumnIndexToModel(i);
            if (!model.isElementColumn(column) && model.getMetricForColumn(column).getMetric().getId().equals(metric)) {
                return i;
            }
        }
        throw new AssertionError(metric);
    }

    // Over the number, which is at the right of its cell
    private static Point numberOf(ResultsTable table, int row, int column) {
        final Rectangle cell = table.getCellRect(row, column, false);
        return new Point(cell.x + cell.width - JBUI.scale(8), cell.y + cell.height / 2);
    }

    private static MouseEvent mouse(ResultsTable table, int id, Point point, int modifiers, int clicks) {
        return new MouseEvent(table, id, 0, modifiers, point.x, point.y, clicks, false,
                id == MouseEvent.MOUSE_MOVED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1);
    }

    private static @Nullable ShownTree click(ResultsTable table, Point point, int modifiers, int clicks) {
        return ShownTree.of(() -> clicked(table, point, modifiers, clicks));
    }

    private static void clicked(ResultsTable table, Point point, int modifiers, int clicks) {
        final MouseEvent event = mouse(table, MouseEvent.MOUSE_CLICKED, point, modifiers, clicks);
        Arrays.stream(table.getMouseListeners()).filter(MetricTableMouseListener.class::isInstance)
                .forEach(listener -> listener.mouseClicked(event));
    }

    private static int rowOf(ResultsTable table, String element) {
        return MetricsDisplayTestCase.rowOf(table, element);
    }

    private static SimpleTextAttributes lookOf(ResultsTable table, int row, int column) {
        final SimpleColoredComponent cell =
                (SimpleColoredComponent) table.prepareRenderer(table.getCellRenderer(row, column), row, column);
        final SimpleColoredComponent.ColoredIterator texts = cell.iterator();
        texts.next();
        return texts.getTextAttributes();
    }

    public void testAClickOnTheNumberShowsTheCycle() {
        Languages.english(() -> {
            final ResultsTable table = table(MetricLevel.CLASS);
            final int column = columnOf(table, "class.cyclic-dependencies");
            final int row = rowOf(table, "p.A");
            final Point number = numberOf(table, row, column);

            final ShownTree shown = click(table, number, 0, 1);
            assertNotNull("no cycle", shown);
            assertEquals("Cyclic Dependencies 1", shown.title());
            assertEquals("p.A", shown.notes().getFirst());
            assertEquals("a double click is on the link too", shown, click(table, number, 0, 2));

            assertNull("it adds the row to the selection", click(table, number, InputEvent.META_DOWN_MASK, 1));
            final Rectangle cell = table.getCellRect(row, column, false);
            assertNull("beside the number", click(table, new Point(cell.x + 1, number.y), 0, 1));
            assertNull("another metric", click(table, numberOf(table, row, columnOf(table, "class.dependencies")), 0, 1));

            final ResultsTable packages = table(MetricLevel.PACKAGE);
            final ShownTree ofPackage = click(packages, numberOf(packages, rowOf(packages, "p"),
                    columnOf(packages, "package.cyclic-dependencies")), 0, 1);
            assertNotNull(ofPackage);
            assertEquals(List.of("p", "These two packages depend on each other"), ofPackage.notes());
        });
    }

    public void testAClickOnTheNumberShowsWhatItComesFrom() {
        Languages.english(() -> {
            final ResultsTable classes = table(MetricLevel.CLASS);
            for (final String[] metric : new String[][]{{"class.lcom", "Lack of Cohesion of Methods 1"},
                    {"class.rfc", "Response for Class 1"}, {"class.cbo", "Coupling Between Objects 1"}}) {
                final int column = columnOf(classes, metric[0]);
                final ShownTree shown = click(classes, numberOf(classes, rowOf(classes, "p.B"), column), 0, 1);
                assertNotNull(metric[0], shown);
                assertEquals(metric[1], shown.title());
                assertEquals("p.B", shown.notes().getFirst());
                assertEquals("Click the number to see what adds up to it",
                        classes.tooltipLines(rowOf(classes, "p.B"), column).getLast());
            }
            final int cohesion = columnOf(classes, "class.lcom");
            assertNull("nothing adds up to 0", click(classes, numberOf(classes, rowOf(classes, "p.A"), cohesion), 0, 1));
            assertNull(lookOf(classes, rowOf(classes, "p.A"), cohesion).getFgColor());

            final ResultsTable methods = table(MetricLevel.METHOD);
            final Point number = numberOf(methods, rowOf(methods, "p.B.one()"), columnOf(methods, "method.cc"));
            final ShownBreakdown shown = ShownBreakdown.of(() -> clicked(methods, number, 0, 1));
            assertNotNull("told in parts", shown);
            assertEquals("Cyclomatic Complexity 1", shown.title());
        });
    }

    public void testTheNumberLooksLikeALink() {
        final ResultsTable table = table(MetricLevel.CLASS);
        final int column = columnOf(table, "class.cyclic-dependencies");
        final int row = rowOf(table, "p.A");
        final Color link = JBUI.CurrentTheme.Link.Foreground.ENABLED;
        assertEquals(link, lookOf(table, row, column).getFgColor());
        assertEquals(0, lookOf(table, row, column).getStyle() & SimpleTextAttributes.STYLE_UNDERLINE);
        assertNull(lookOf(table, row, columnOf(table, "class.dependencies")).getFgColor());

        move(table, numberOf(table, row, column));
        assertEquals(Cursor.HAND_CURSOR, table.getCursor().getType());
        assertTrue((lookOf(table, row, column).getStyle() & SimpleTextAttributes.STYLE_UNDERLINE) != 0);
        assertEquals("only the one under the mouse", 0,
                lookOf(table, rowOf(table, "p.B"), column).getStyle() & SimpleTextAttributes.STYLE_UNDERLINE);

        move(table, new Point(table.getCellRect(row, column, false).x + 1, numberOf(table, row, column).y));
        assertEquals(Cursor.DEFAULT_CURSOR, table.getCursor().getType());
        assertEquals(0, lookOf(table, row, column).getStyle() & SimpleTextAttributes.STYLE_UNDERLINE);
        Languages.english(() -> {
            assertEquals("Click the number to see the cycle", table.tooltipLines(row, column).getLast());
            assertFalse(table.tooltipLines(row, columnOf(table, "class.dependencies")).toString().contains("cycle"));
        });
    }

    private static void move(ResultsTable table, Point point) {
        final MouseEvent event = mouse(table, MouseEvent.MOUSE_MOVED, point, 0, 0);
        Arrays.stream(table.getMouseMotionListeners()).filter(listener ->
                listener.getClass().getName().startsWith(ValueLinks.class.getName())).forEach(listener -> listener.mouseMoved(event));
    }

    private @Nullable AnAction itemOf(AnAction[] items) {
        return Arrays.stream(items).filter(item -> "Show Dependency Cycle".equals(item.getTemplatePresentation().getText()))
                .findFirst().orElse(null);
    }

    private ShownTree shownBy(@Nullable AnAction item) {
        assertNotNull("no item", item);
        return Objects.requireNonNull(ShownTree.of(() -> item.actionPerformed(TestActionEvent.createTestEvent(item,
                SimpleDataContext.builder().add(CommonDataKeys.PROJECT, getProject())
                        .add(PlatformCoreDataKeys.CONTEXT_COMPONENT, new JPanel()).build()))));
    }

    public void testTheMenuOfACellHasItToo() {
        Languages.english(() -> {
            final ResultsTable table = table(MetricLevel.CLASS);
            final MetricTableMouseListener listener = new MetricTableMouseListener(getProject(), table);
            final int column = columnOf(table, "class.cyclic-dependencies");
            assertEquals("Cyclic Dependencies 1", shownBy(itemOf(
                    listener.menu(rowOf(table, "p.B"), column).getChildActionsOrStubs())).title());
            assertNull(itemOf(listener.menu(rowOf(table, "p.B"), columnOf(table, "class.dependencies"))
                    .getChildActionsOrStubs()));
        });
    }

    public void testTheSummaryShowsTheCycleOfAHotSpot() {
        Languages.english(() -> {
            final HotSpotTable hotSpots = display.getSummaryPanel().hotSpotTable();
            final HotSpotTableModel model = (HotSpotTableModel) hotSpots.getModel();
            final int row = IntStream.range(0, hotSpots.getRowCount())
                    .filter(i -> model.hotSpotAt(i) != null && model.hotSpotAt(i).element().equals("p"))
                    .findFirst().orElseThrow();
            assertEquals(List.of("p", "These two packages depend on each other"),
                    shownBy(itemOf(hotSpots.menu(row, new Point()).getChildActionsOrStubs())).notes());
            assertTrue(hotSpots.linksOf(row).stream().map(HotSpotTable.RowLink::text).toList().toString(),
                    hotSpots.linksOf(row).stream().anyMatch(link -> link.text().equals("Dependency Cycle")));
        });
    }

    // A snapshot has the values, and not the cycles nor the code
    public void testResultsWithoutTheirCodeHaveNoLinks() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.LACK_OF_COHESION_OF_METHODS, "p.A", 2);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.COUPLING_BETWEEN_OBJECTS, "p.A", 2);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.NUM_CYCLIC_DEPENDENCIES, "p.A", 1);
        show(run);
        final ResultsTable table = table(MetricLevel.CLASS);
        for (final String metric : List.of("class.cyclic-dependencies", "class.lcom", "class.cbo")) {
            final int column = columnOf(table, metric);
            assertNull(metric, lookOf(table, 0, column).getFgColor());
            assertNull(metric, click(table, numberOf(table, 0, column), 0, 1));
        }
        assertNull(itemOf(new MetricTableMouseListener(getProject(), table)
                .menu(0, columnOf(table, "class.cyclic-dependencies")).getChildActionsOrStubs()));
    }
}
