package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.pom.Navigatable;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.speedSearch.SpeedSearchSupply;
import com.intellij.util.ui.JBUI;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.baseline.Acceptance;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.frequency.FrequencyTexts;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.hotspots.ShortExplanation;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Contrast;
import stau.metro.testutil.HotSpotFixture;
import stau.metro.testutil.Tooltips;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;

import javax.swing.*;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class HotSpotTableTest extends BasePlatformTestCase {

    private final List<String> opened = new ArrayList<>();
    private final List<String> shown = new ArrayList<>();

    private HotSpotTable table() {
        return new HotSpotTable((level, element) -> () -> new RecordingNavigatable(level + " " + element),
                (level, element) -> {
                    shown.add(level + " " + element);
                    return true;
                });
    }

    private final class RecordingNavigatable implements Navigatable {
        private final String element;

        RecordingNavigatable(String element) {
            this.element = element;
        }

        @Override
        public void navigate(boolean requestFocus) {
            opened.add(element);
        }

        @Override
        public boolean canNavigate() {
            return true;
        }

        @Override
        public boolean canNavigateToSource() {
            return true;
        }
    }

    private static List<HotSpotGroup> groups() {
        return HotSpotGroups.group(HotSpotFixture.nested(), HotSpotFixture.TYPES);
    }

    private HotSpotTable nested(boolean snapshot) {
        final HotSpotTable table = table();
        table.setSize(800, 400);
        table.show(groups(), snapshot);
        table.doLayout();
        return table;
    }

    private static HotSpotTableModel model(HotSpotTable table) {
        return (HotSpotTableModel) table.getModel();
    }

    private static List<String> rows(HotSpotTable table) {
        final List<String> rows = new ArrayList<>();
        for (int row = 0; row < table.getRowCount(); row++) {
            rows.add(model(table).elementAt(row));
        }
        return rows;
    }

    private static int elementColumn(JTable table) {
        return table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN);
    }

    // A press of the first button, dispatched as the toolkit does: to processMouseEvent and then to the listeners
    private static void press(JTable table, Point point) {
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0,
                point.x, point.y, 1, false, MouseEvent.BUTTON1));
    }

    private static void pressArrow(HotSpotTable table, int row) {
        final Rectangle arrow = Objects.requireNonNull(table.arrowBounds(row));
        press(table, new Point((int) arrow.getCenterX(), (int) arrow.getCenterY()));
    }

    private static void doubleClick(JTable table, int row, int column) {
        final Rectangle cell = table.getCellRect(row, column, true);
        final MouseEvent clicked = new MouseEvent(table, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
                (int) cell.getCenterX(), (int) cell.getCenterY(), 2, false, MouseEvent.BUTTON1);
        for (MouseListener listener : table.getMouseListeners()) {
            listener.mouseClicked(clicked);
        }
    }

    private static void key(JTable table, int keyCode) {
        final Object binding = table.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(keyCode, 0));
        assertNotNull("no binding for " + keyCode, binding);
        table.getActionMap().get(binding).actionPerformed(new ActionEvent(table, ActionEvent.ACTION_PERFORMED, null));
    }

    private static JLabel cell(JTable table, int row, int column) {
        return (JLabel) table.getCellRenderer(row, column)
                .getTableCellRendererComponent(table, table.getValueAt(row, column), false, false, row, column);
    }

    private static JLabel element(JTable table, int row) {
        return cell(table, row, elementColumn(table));
    }

    private static String accessibleNameAt(JTable table, int row, int column) {
        return table.getAccessibleContext().getAccessibleTable().getAccessibleAt(row, column).getAccessibleContext()
                .getAccessibleName();
    }

    public void testClassesStartCollapsedWithAnArrow() {
        final HotSpotTable table = nested(false);
        assertEquals(3, table.getRowCount());
        final Rectangle arrow = table.arrowBounds(0);
        assertNotNull(arrow);
        assertTrue(table.getCellRect(0, elementColumn(table), false).contains(arrow));
        assertNull(table.arrowBounds(2));
    }

    public void testAPressOnTheArrowExpandsAndCollapses() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);
        assertEquals(5, table.getRowCount());
        pressArrow(table, 0);
        assertEquals(3, table.getRowCount());
        assertEquals(List.of(), opened);
    }

    public void testAPressOnTheArrowWithAutoscrollOpensNothing() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final boolean autoscroll = config.isAutoscroll();
        try {
            config.setAutoscroll(true);
            final HotSpotTable table = nested(false);
            pressArrow(table, 0);
            new ResultsAutoscroll().scrollToSource(table);
            final long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
            while (System.nanoTime() < end) {
                PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            }
            assertEquals(List.of(), opened);
        } finally {
            config.setAutoscroll(autoscroll);
        }
    }

    // A press on the arrow that moves a pixel before the release neither selects the row nor lets autoscroll open it
    public void testADragFromTheArrowKeepsTheSelection() {
        final HotSpotTable table = nested(false);
        table.setRowSelectionInterval(1, 1);   // p.Big
        final Rectangle arrow = Objects.requireNonNull(table.arrowBounds(0));
        final int x = (int) arrow.getCenterX();
        final int y = (int) arrow.getCenterY();
        press(table, new Point(x, y));
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(),
                InputEvent.BUTTON1_DOWN_MASK, x + 1, y, 0, false, MouseEvent.NOBUTTON));
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0,
                x + 1, y, 1, false, MouseEvent.BUTTON1));
        assertEquals(5, table.getRowCount());
        assertEquals("p.Big", model(table).elementAt(table.getSelectedRow()));
        assertTrue(table.isSelectionRestored());
    }

    public void testADoubleClickOnAContextRowOpensItsClass() {
        final HotSpotTable table = nested(false);
        doubleClick(table, 0, elementColumn(table));
        assertEquals(List.of("CLASS p.Util"), opened);
    }

    public void testShowInTableWorksForAContextRow() {
        final HotSpotTable table = nested(false);
        assertTrue(table.showInTable(0));
        assertEquals(List.of("CLASS p.Util"), shown);
    }

    public void testRightExpandsAndLeftCollapsesOrGoesToTheClass() {
        final HotSpotTable table = nested(false);
        table.setRowSelectionInterval(0, 0);
        key(table, KeyEvent.VK_RIGHT);
        assertEquals(5, table.getRowCount());
        assertEquals(0, table.getSelectedRow());

        table.setRowSelectionInterval(2, 2);   // p.Util.format()
        key(table, KeyEvent.VK_LEFT);
        assertEquals(0, table.getSelectedRow());
        assertEquals(5, table.getRowCount());
        key(table, KeyEvent.VK_LEFT);
        assertEquals(3, table.getRowCount());
        assertEquals(0, table.getSelectedRow());
    }

    public void testCollapsingAClassSelectsItWhenOneOfItsMethodsWasSelected() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);
        table.setRowSelectionInterval(1, 1);
        pressArrow(table, 0);
        assertEquals(3, table.getRowCount());
        assertEquals(0, table.getSelectedRow());
        assertTrue(table.isSelectionRestored());
    }

    public void testExpandingAClassKeepsTheSelection() {
        final HotSpotTable table = nested(false);
        table.setRowSelectionInterval(1, 1);   // p.Big
        pressArrow(table, 0);
        assertEquals(3, table.getSelectedRow());
        assertEquals("p.Big", model(table).elementAt(3));
    }

    // A class that is here only for its methods shows the severity and the excess of the worst one, which give it its
    // place: an empty cell between errors reads as a class without problems. The excess is in gray, and Copy leaves them
    // out
    public void testAContextRowShowsTheSeverityAndTheExcessOfItsWorstMethod() {
        english(() -> {
            final HotSpotTable table = nested(false);
            final int severity = table.convertColumnIndexToView(HotSpotTableModel.SEVERITY_COLUMN);
            final int excess = table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN);
            final HotSpot method = model(table).placingMethodAt(0);
            assertNotNull(method);
            final JLabel context = cell(table, 0, severity);
            assertSame("a faint icon is hard to see", AllIcons.General.Error, context.getIcon());
            final String name = context.getAccessibleContext().getAccessibleName();
            assertTrue(name, name.contains(HotSpotTexts.severity(method)));
            assertTrue(name, name.contains(method.element().substring(method.element().lastIndexOf('.') + 1)));

            assertEquals(HotSpotTexts.excess(method.mostExceeded()), cell(table, 0, excess).getText());
            final Color gray = cell(table, 0, excess).getForeground();
            assertTrue(gray.toString(), Contrast.ratio(gray, table.getBackground()) >= 4.5);
            assertTrue(gray.toString(), Contrast.ratio(gray, table.getForeground()) >= 2);
            assertNull(model(table).placingMethodAt(1));
            assertEquals("the renderer is reused", table.getForeground(), cell(table, 1, excess).getForeground());
            assertEquals("", cell(table, 0, table.convertColumnIndexToView(HotSpotTableModel.COUNT_COLUMN)).getText());
            assertNull(model(table).getValueAt(0, HotSpotTableModel.EXCESS_COLUMN));
        });
    }

    public void testAMethodShowsItsNameWithoutTheClass() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);
        final JLabel method = element(table, 1);
        assertEquals("parse()", method.getText());
        assertEquals("p.Util.parse()", Tooltips.shown(method.getToolTipText()));
        assertEquals("p.Util.parse()", method.getAccessibleContext().getAccessibleName());
        assertEquals("p.Util.parse()", table.getValueAt(1, HotSpotTableModel.ELEMENT_COLUMN));

        final int column = elementColumn(table);
        // 80 and not 40: the indent and the space of the arrow take 48 pixels with the arrows of the tests, 20 wide
        table.getColumnModel().getColumn(column).setWidth(80);
        final JLabel cut = element(table, 1);
        assertTrue(cut.getText(), cut.getText().startsWith("…"));
        assertTrue(cut.getPreferredSize().width <= table.getCellRect(1, column, false).width);
    }

    public void testMethodsAreIndentedUnderTheirClass() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);
        final int kotlin = rows(table).indexOf("p.KKt.top()");
        assertTrue(margin(table, 1) > margin(table, 0));
        assertEquals(margin(table, 0), margin(table, kotlin));   // the names of the first level align
    }

    // The width of the cell of the element besides its text: the indent and the arrow, or the space of the arrow
    private static int margin(JTable table, int row) {
        final JLabel label = element(table, row);
        return label.getPreferredSize().width - label.getFontMetrics(label.getFont()).stringWidth(label.getText());
    }

    public void testTheAccessibleNameOfAClassSaysItsStateAndItsMethods() {
        english(() -> {
            final HotSpotTable table = nested(false);
            final int column = elementColumn(table);
            assertEquals("p.Util, collapsed, methods beyond thresholds: 2", accessibleNameAt(table, 0, column));
            pressArrow(table, 0);
            assertEquals("p.Util, expanded, methods beyond thresholds: 2", accessibleNameAt(table, 0, column));
        });
        spanish(() -> {
            final HotSpotTable table = nested(false);
            assertEquals("p.Util, contraído, métodos fuera de umbral: 2",
                    accessibleNameAt(table, 0, elementColumn(table)));
        });
    }

    public void testTheMenuExpandsAndCollapsesAll() {
        english(() -> {
            final HotSpotTable table = nested(false);
            final AnAction[] items = itemsOf(table.menu(0, new Point(0, 0)));
            final List<AnAction> actions = Arrays.stream(items)
                    .filter(item -> item.getTemplatePresentation().getText() != null).toList();
            assertEquals(List.of("Jump to Source", "Show in Table", "Copy", "Copy as Markdown", "Copy All as Markdown",
                            "Expand All", "Collapse All"),
                    actions.stream().map(item -> item.getTemplatePresentation().getText()).toList());
            actions.get(5).actionPerformed(TestActionEvent.createTestEvent(actions.get(5)));
            assertEquals(7, table.getRowCount());
            actions.get(6).actionPerformed(TestActionEvent.createTestEvent(actions.get(6)));
            assertEquals(3, table.getRowCount());
        });
    }

    public void testSortingFromTheHeaderKeepsTheMethodsUnderTheirClass() {
        final HotSpotTable table = nested(false);
        model(table).expandAll();
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);
        assertEquals(List.of("p.Util", "p.Util.parse()", "p.Util.format()", "p.Big", "p.Big.sign()",
                "p.Big.verify()", "p.KKt.top()"), rows(table));
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);
        assertEquals(List.of("p.KKt.top()", "p.Big", "p.Big.verify()", "p.Big.sign()", "p.Util", "p.Util.format()",
                "p.Util.parse()"), rows(table));
    }

    // SUM-05: once sorted there was no way back to the initial order. The keys that break the ties go too
    public void testTheThirdClickOnAHeaderGoesBackToTheInitialOrder() {
        final HotSpotTable table = nested(false);
        final List<String> initial = rows(table);
        final RowSorter<?> sorter = table.getRowSorter();
        sorter.toggleSortOrder(HotSpotTableModel.LEVEL_COLUMN);

        sorter.toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
        assertEquals(List.of("p.Big", "p.KKt.top()", "p.Util"), rows(table));
        sorter.toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
        assertEquals(List.of("p.Util", "p.KKt.top()", "p.Big"), rows(table));
        sorter.toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);

        assertEquals(List.of(), sorter.getSortKeys());
        assertEquals(initial, rows(table));
        sorter.toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
        assertEquals(List.of(new RowSorter.SortKey(HotSpotTableModel.ELEMENT_COLUMN, SortOrder.ASCENDING)),
                sorter.getSortKeys());
    }

    public void testTheFirstClickOnTheIconOrOnBeyondThresholdsPutsTheWorstFirst() {
        for (int column : new int[]{HotSpotTableModel.SEVERITY_COLUMN, HotSpotTableModel.COUNT_COLUMN}) {
            final HotSpotTable table = nested(false);
            table.getRowSorter().toggleSortOrder(column);
            assertEquals(List.of(new RowSorter.SortKey(column, SortOrder.DESCENDING)),
                    table.getRowSorter().getSortKeys());
        }
        final HotSpotTable table = table();
        table.show(HotSpotGroups.group(List.of(HotSpotFixture.method("p.K.a()", 12, Change.NONE),
                HotSpotFixture.method("p.K.b()", 30, Change.NONE)), Map.of()), false);
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.SEVERITY_COLUMN);
        assertEquals(List.of("p.K.b()", "p.K.a()"), rows(table));
    }

    // SUM-05, ONB-09: every column, with the commits, the smells and a comparison
    private HotSpotTable withEveryColumn(int width) {
        final HotSpotTable table = table();
        table.setSize(width, 400);
        table.showFrequency(HotSpotGroups.group(HotSpotFixture.smelly(), HotSpotFixture.TYPES), true, true,
                commits(10));
        table.doLayout();
        assertEquals(10, table.getColumnCount());
        return table;
    }

    private static String headerTooltip(HotSpotTable table, int column) {
        final JTableHeader header = table.getTableHeader();
        final Rectangle cell = header.getHeaderRect(table.convertColumnIndexToView(column));
        return Tooltips.shown(header.getToolTipText(new MouseEvent(header, MouseEvent.MOUSE_MOVED, 0, 0,
                (int) cell.getCenterX(), (int) cell.getCenterY(), 0, false)));
    }

    public void testEveryHeaderSaysWhatItsColumnIs() {
        for (boolean spanish : new boolean[]{false, true}) {
            final Runnable check = () -> {
                final HotSpotTable table = withEveryColumn(1200);
                final Set<String> tooltips = new HashSet<>();
                for (int column = 0; column < table.getColumnCount(); column++) {
                    final String tooltip = headerTooltip(table, column);
                    assertNotNull(table.getColumnName(column), tooltip);
                    tooltips.add(tooltip);
                }
                assertEquals(10, tooltips.size());
            };
            if (spanish) {
                spanish(check::run);
            } else {
                english(check::run);
            }
        }
        english(() -> {
            final HotSpotTable table = withEveryColumn(1200);
            assertEquals("Metrics", table.getColumnName(
                    table.convertColumnIndexToView(HotSpotTableModel.COUNT_COLUMN)));
            assertEquals("How many metrics of the element are beyond a threshold.",
                    headerTooltip(table, HotSpotTableModel.COUNT_COLUMN));
            assertTrue(headerTooltip(table, HotSpotTableModel.EXCESS_COLUMN),
                    headerTooltip(table, HotSpotTableModel.EXCESS_COLUMN)
                            .startsWith("How far the worst metric of the element"));
            assertEquals(FrequencyTexts.commitsMeaning(commits(10)),
                    headerTooltip(table, HotSpotTableModel.COMMITS_COLUMN));
        });
        spanish(() -> assertEquals("Cuántas métricas del elemento rebasan un umbral.",
                headerTooltip(withEveryColumn(1200), HotSpotTableModel.COUNT_COLUMN)));
    }

    public void testTheHeaderSaysWhenTheNextClickGoesBackToTheInitialOrder() {
        english(() -> {
            final HotSpotTable table = withEveryColumn(1200);
            final String meaning = headerTooltip(table, HotSpotTableModel.PRIORITY_COLUMN);
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.PRIORITY_COLUMN);
            assertEquals(meaning, headerTooltip(table, HotSpotTableModel.PRIORITY_COLUMN));
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.PRIORITY_COLUMN);
            assertEquals(meaning + "\nClick again to go back to the initial order",
                    headerTooltip(table, HotSpotTableModel.PRIORITY_COLUMN));
            assertFalse(headerTooltip(table, HotSpotTableModel.EXCESS_COLUMN).contains("\n"));
        });
    }

    private static int headerWidth(JTable table, int column) {
        final TableColumn header = table.getColumnModel().getColumn(column);
        return header.getHeaderRenderer().getTableCellRendererComponent(table, header.getHeaderValue(), false, false,
                -1, column).getPreferredSize().width;
    }

    // The columns ask for more than a tool window has, and all of them gave width: the headers of the numbers were cut
    public void testNoHeaderIsCutInAToolWindow() {
        final Runnable check = () -> {
            final HotSpotTable table = withEveryColumn(1000);
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.COUNT_COLUMN);   // with the arrow
            table.doLayout();
            for (int column = 0; column < table.getColumnCount(); column++) {
                final int width = table.getColumnModel().getColumn(column).getWidth();
                // one that repeats what the row says may have left its room to the Explanation, whole
                if (table.convertColumnIndexToModel(column) != HotSpotTableModel.SEVERITY_COLUMN && width > 0) {
                    assertTrue(table.getColumnName(column) + ": " + width + " < " + headerWidth(table, column),
                            width >= headerWidth(table, column));
                }
            }
            assertEquals(1000, table.getColumnModel().getTotalColumnWidth());
        };
        english(check::run);
        spanish(check::run);
    }

    // "+289.4" without its end reads as another number, and "in methods:" without its own says nothing
    public void testTheExcessAndTheSmellsAreShownWholeInAToolWindow() {
        final Runnable check = () -> {
            final HotSpotTable table = table();
            table.show(HotSpotGroups.group(HotSpotFixture.smelly(), HotSpotFixture.TYPES), true, true, commits(10));
            table.setSize(984, 300);
            table.doLayout();
            for (int number : new int[]{HotSpotTableModel.EXCESS_COLUMN, HotSpotTableModel.SMELLS_COLUMN}) {
                final int column = table.convertColumnIndexToView(number);
                for (int row = 0; row < table.getRowCount(); row++) {
                    final int needed = cell(table, row, column).getPreferredSize().width;
                    final int width = table.getCellRect(row, column, false).width;
                    assertTrue(cell(table, row, column).getText() + ": " + width + " < " + needed, width >= needed);
                }
            }
        };
        english(check::run);
        spanish(check::run);
    }

    // "…ncurrentReferenceHashMap" could be another class: without room for everything, the Explanation and the headers
    // give theirs, also with the wider fonts of other systems
    public void testTheNamesOfTheClassesAreNotCutInsideInAToolWindow() {
        english(() -> List.of(1f, 1.1f, 1.2f, 1.3f).forEach(scale -> {
            final HotSpotTable table = table();
            final Font font = table.getFont().deriveFont(table.getFont().getSize2D() * scale);
            table.setFont(font);
            table.getTableHeader().setFont(font);
            table.show(HotSpotGroups.group(List.of(
                    HotSpotFixture.type(MetricLevel.CLASS, "org.example.collections.map.ConcurrentHashMap", 30),
                    HotSpotFixture.method("org.example.collections.map.ConcurrentHashMap.get()", 30, Change.NONE)),
                    HotSpotFixture.TYPES), true, true, commits(10));
            table.setSize(700, 300);
            table.doLayout();
            final String shown = cell(table, 0, table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN))
                    .getText();
            assertTrue(shown, shown.startsWith("…") && shown.endsWith("ConcurrentHashMap"));
            assertTrue(shown, shown.equals("…ConcurrentHashMap") || shown.contains("."));
            assertTrue(table.getColumnModel().getTotalColumnWidth() <= table.getWidth());
        }));
    }

    // The header over its numbers, which end before the text of the next column starts
    public void testTheNumbersHaveTheirHeadersOverThem() {
        english(() -> {
            final HotSpotTable table = withEveryColumn(1200);
            for (int column = 0; column < table.getColumnCount(); column++) {
                final boolean number = Set.of(HotSpotTableModel.EXCESS_COLUMN, HotSpotTableModel.COUNT_COLUMN,
                        HotSpotTableModel.COMMITS_COLUMN, HotSpotTableModel.PRIORITY_COLUMN)
                        .contains(table.convertColumnIndexToModel(column));
                final TableColumn header = table.getColumnModel().getColumn(column);
                final Component title = header.getHeaderRenderer().getTableCellRendererComponent(table,
                        header.getHeaderValue(), false, false, -1, column);
                // that of Element, with "worst first" in gray, is not a label, and starts at the left
                assertEquals(table.getColumnName(column), number ? SwingConstants.RIGHT : SwingConstants.LEFT,
                        title instanceof JLabel label ? label.getHorizontalAlignment() : SwingConstants.LEFT);
                if (number) {
                    assertEquals(SwingConstants.RIGHT, cell(table, 0, column).getHorizontalAlignment());
                    assertTrue(cell(table, 0, column).getInsets().right >= JBUI.scale(6));
                }
            }
        });
    }

    // Nothing else on the screen says what the first order is
    public void testTheHeaderOfTheElementSaysThatTheWorstAreFirst() {
        english(() -> {
            final HotSpotTable table = withEveryColumn(1200);
            final TableColumn element = table.getColumnModel().getColumn(HotSpotTableModel.ELEMENT_COLUMN);
            final Supplier<Component> title = () -> element.getHeaderRenderer().getTableCellRendererComponent(
                    table, element.getHeaderValue(), false, false, -1, HotSpotTableModel.ELEMENT_COLUMN);
            assertEquals("Element · worst first", title.get().toString());
            assertNotNull("it keeps the tooltip of the header", ((JComponent) title.get()).getToolTipText());
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);
            assertEquals("Element", ((JLabel) title.get()).getText());
        });
    }

    public void testTheTextsStartAtTheSamePlaceOfTheirColumns() {
        final HotSpotTable table = nested(false);
        final List<Integer> starts = new ArrayList<>();
        for (int number : List.of(HotSpotTableModel.LEVEL_COLUMN, HotSpotTableModel.EXPLANATION_COLUMN)) {
            final int column = table.convertColumnIndexToView(number);
            final JComponent cell = (JComponent) table.prepareRenderer(table.getCellRenderer(0, column), 0, column);
            starts.add(cell.getInsets().left);
        }
        assertEquals(starts.getFirst(), starts.getLast());
        assertTrue(starts.toString(), starts.getFirst() >= JBUI.scale(6));   // under the text of the header
    }

    public void testEveryColumnGivesWidthWhenNotEvenTheHeadersFit() {
        final HotSpotTable table = withEveryColumn(400);
        assertEquals(400, table.getColumnModel().getTotalColumnWidth());
        for (TableColumn column : Collections.list(table.getColumnModel().getColumns())) {
            // what the user can go down to, in the columns that stay
            assertEquals(column.getWidth() == 0 ? 0 : 15, column.getMinWidth());
        }
    }

    private static List<Integer> shownColumns(HotSpotTable table) {
        return Collections.list(table.getColumnModel().getColumns()).stream().filter(column -> column.getWidth() > 0)
                .map(TableColumn::getModelIndex).toList();
    }

    private static void layOut(HotSpotTable table, int width) {
        table.setSize(width, 400);
        table.doLayout();
    }

    // "+2..." says nothing: in a tool window at the side whole columns go, and what stays is whole
    public void testInANarrowTableWholeColumnsGoAndNoNumberIsCut() {
        final Runnable check = () -> {
            final HotSpotTable table = withEveryColumn(1200);
            assertEquals(10, shownColumns(table).size());
            int before = 10;
            for (int width = 1200; width >= 300; width -= 20) {
                layOut(table, width);
                final List<Integer> shown = shownColumns(table);
                assertTrue("a column came back at " + width, shown.size() <= before);
                before = shown.size();
                assertTrue(shown.containsAll(List.of(HotSpotTableModel.SEVERITY_COLUMN,
                        HotSpotTableModel.ELEMENT_COLUMN, HotSpotTableModel.EXCESS_COLUMN)));
                for (int column = 0; column < table.getColumnCount(); column++) {
                    final int columnWidth = table.getColumnModel().getColumn(column).getWidth();
                    for (int row = 0; table.isNumberColumn(column) && columnWidth > 0
                            && row < table.getRowCount(); row++) {
                        assertTrue(table.getColumnName(column) + " at " + width, table.getCellRect(row, column, false)
                                .width >= cell(table, row, column).getPreferredSize().width);
                    }
                }
                assertEquals(width, table.getColumnModel().getTotalColumnWidth());
            }
        };
        english(check::run);
        spanish(check::run);
    }

    public void testTheColumnsThatSayTheLeastGoFirst() {
        final HotSpotTable table = withEveryColumn(1200);
        final List<Integer> gone = new ArrayList<>();
        for (int width = 1200; width >= 300; width--) {
            layOut(table, width);
            Collections.list(table.getColumnModel().getColumns()).stream().filter(column -> column.getWidth() == 0)
                    .map(TableColumn::getModelIndex).filter(column -> !gone.contains(column)).forEach(gone::add);
        }
        assertEquals(List.of(HotSpotTableModel.LEVEL_COLUMN, HotSpotTableModel.COUNT_COLUMN,
                HotSpotTableModel.COMMITS_COLUMN, HotSpotTableModel.PRIORITY_COLUMN, HotSpotTableModel.SMELLS_COLUMN),
                gone.subList(0, 5));
    }

    // Narrow and wide again, as when the tool window goes to the side and back
    public void testTheColumnsComeBackWithTheWidthAndThePlaceThatTheUserGaveThem() {
        final HotSpotTable table = withEveryColumn(1200);
        table.moveColumn(table.convertColumnIndexToView(HotSpotTableModel.COUNT_COLUMN), 1);
        final TableColumn category = table.getColumnModel()
                .getColumn(table.convertColumnIndexToView(HotSpotTableModel.LEVEL_COLUMN));
        table.getTableHeader().setResizingColumn(category);
        category.setWidth(130);
        table.doLayout();
        table.getTableHeader().setResizingColumn(null);
        final List<Integer> widths = Collections.list(table.getColumnModel().getColumns()).stream()
                .map(TableColumn::getWidth).toList();

        layOut(table, 400);
        assertEquals(0, category.getWidth());
        final String copied = table.allAsMarkdown();
        assertTrue("what is copied does not depend on the width", copied.contains(table.getColumnName(
                table.convertColumnIndexToView(HotSpotTableModel.LEVEL_COLUMN))));
        layOut(table, 1200);

        assertEquals(widths, Collections.list(table.getColumnModel().getColumns()).stream()
                .map(TableColumn::getWidth).toList());
        assertEquals(HotSpotTableModel.COUNT_COLUMN, table.convertColumnIndexToModel(1));
    }

    // Both sides of the edge resize the column that is seen before it
    public void testAnEdgeWithHiddenColumnsIsThatOfTheOneBeforeThem() {
        final HotSpotTable table = nested(false);
        final int excess = table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN);
        final int explanation = table.convertColumnIndexToView(HotSpotTableModel.EXPLANATION_COLUMN);
        assertEquals("Metrics is between them", excess + 2, explanation);
        for (int width = 800; table.getColumnModel().getColumn(excess + 1).getWidth() > 0; width -= 10) {
            layOut(table, width);
        }
        final JTableHeader header = table.getTableHeader();
        final int edge = header.getHeaderRect(explanation).x;

        assertEquals(excess, header.columnAtPoint(new Point(edge - 1, 1)));
        assertEquals(excess, header.columnAtPoint(new Point(edge + 2, 1)));
        assertEquals(explanation, header.columnAtPoint(new Point(edge + 5, 1)));
    }

    public void testAColumnThatTheUserMadeNarrowerThanItsHeaderStaysSo() {
        final HotSpotTable table = withEveryColumn(1000);
        final TableColumn count = table.getColumnModel()
                .getColumn(table.convertColumnIndexToView(HotSpotTableModel.COUNT_COLUMN));
        table.getTableHeader().setResizingColumn(count);
        count.setWidth(40);
        table.doLayout();
        table.getTableHeader().setResizingColumn(null);

        table.doLayout();

        assertEquals(40, count.getWidth());
    }

    public void testASnapshotKeepsTheExpandedClassesTheSortAndTheSelection() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);   // p.Util
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
        final int format = rows(table).indexOf("p.Util.format()");
        table.setRowSelectionInterval(format, format);

        table.show(groups(), true);

        assertEquals(7, table.getColumnCount());
        assertEquals(List.of("p.Big", "p.KKt.top()", "p.Util", "p.Util.format()", "p.Util.parse()"), rows(table));
        assertEquals(3, table.getSelectedRow());
        assertEquals(new RowSorter.SortKey(HotSpotTableModel.ELEMENT_COLUMN, SortOrder.ASCENDING),
                table.getRowSorter().getSortKeys().get(0));
    }

    // The table in a scroll pane of the given number of rows, at the top. The viewport lays out before it scrolls, as
    // the one of a window does when it validates; here no window does, so the rows that a change adds would not count.
    private static ChangeFrequency commits(int ofBig) {
        return new ChangeFrequency(LocalDate.of(2025, 12, 22), Map.of(MetricLevel.CLASS, Map.of("p.Big", ofBig),
                MetricLevel.METHOD, Map.of("p.Util.parse()", 2, "p.Util.format()", 2, "p.Big.sign()", ofBig,
                        "p.Big.verify()", ofBig)), List.of());
    }

    private static List<String> columnNames(JTable table) {
        final List<String> names = new ArrayList<>();
        for (int column = 0; column < table.getColumnCount(); column++) {
            names.add(table.getColumnName(column));
        }
        return names;
    }

    // MTR-194: the columns come with the counts, which are ready after the hot spots are shown
    public void testTheCommitsAddTheirColumnsAndKeepTheSortTheExpandedClassesAndTheSelection() {
        english(() -> {
            final HotSpotTable table = nested(true);
            pressArrow(table, 0);   // p.Util
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.CHANGE_COLUMN);
            final List<String> before = rows(table);
            final int format = before.indexOf("p.Util.format()");
            table.setRowSelectionInterval(format, format);

            table.showFrequency(groups(), true, false, commits(10));

            assertEquals(List.of("Excess", "Commits", "Priority", "Metrics", "Explanation", "Change"),
                    columnNames(table).subList(3, 9));
            assertEquals(before, rows(table));
            assertEquals(format, table.getSelectedRow());
            assertEquals(new RowSorter.SortKey(HotSpotTableModel.CHANGE_COLUMN, SortOrder.ASCENDING),
                    table.getRowSorter().getSortKeys().get(0));
        });
    }

    public void testNewCommitsKeepTheWidthsAndTheOrderOfTheColumnsAndSortAgain() {
        final HotSpotTable table = nested(false);
        table.showFrequency(groups(), false, false, commits(10));
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.PRIORITY_COLUMN);
        assertEquals(List.of("p.Big", "p.Util", "p.KKt.top()"), rows(table));
        table.moveColumn(table.convertColumnIndexToView(HotSpotTableModel.PRIORITY_COLUMN), 0);
        final var moved = table.getColumnModel().getColumn(0);

        table.showFrequency(groups(), false, false, commits(1));

        assertSame(moved, table.getColumnModel().getColumn(0));
        assertEquals(List.of("p.Util", "p.Big", "p.KKt.top()"), rows(table));   // +200% by 2 before +100% by 1
    }

    public void testASortByTheCommitsIsDroppedWithTheirColumns() {
        final HotSpotTable table = nested(false);
        table.showFrequency(groups(), false, false, commits(10));
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.COMMITS_COLUMN);

        table.showFrequency(groups(), false, false, ChangeFrequency.NONE);

        assertEquals(6, table.getColumnCount());
        assertEquals(List.of(), table.getRowSorter().getSortKeys());
        assertEquals(List.of("p.Util", "p.Big", "p.KKt.top()"), rows(table));
    }

    public void testTheTooltipsSayWhatTheCommitsAndThePriorityAre() {
        english(() -> {
            final HotSpotTable table = nested(false);
            table.showFrequency(groups(), false, false, commits(10));
            final int commits = table.convertColumnIndexToView(HotSpotTableModel.COMMITS_COLUMN);
            final int priority = table.convertColumnIndexToView(HotSpotTableModel.PRIORITY_COLUMN);

            assertEquals("10", cell(table, 1, commits).getText());
            assertEquals("Commits: those since December 22, 2025 that changed the file of the element, in any part"
                    + " of it.", Tooltips.shown(cell(table, 1, commits).getToolTipText()));
            assertEquals("10", cell(table, 1, priority).getText());
            assertEquals("Excess × commits: +100% × 10", Tooltips.shown(cell(table, 1, priority).getToolTipText()));
            // a class listed only for its methods has those of its file, which is theirs
            assertEquals("2", cell(table, 0, commits).getText());
            // an element that was not counted
            assertEquals("", cell(table, 2, commits).getText());
            assertNull(cell(table, 2, commits).getToolTipText());
            assertEquals("", cell(table, 2, priority).getText());
            assertNull(cell(table, 2, priority).getToolTipText());
        });
    }

    // p.Util has no value of its own; p.Big is barely beyond a threshold, and its method sign() far beyond another
    private static List<HotSpotGroup> placedByMethods() {
        return HotSpotGroups.group(List.of(HotSpotFixture.method("p.Big.sign()", 60, Change.NONE),
                HotSpotFixture.method("p.Util.parse()", 30, Change.NONE),
                HotSpotFixture.type(MetricLevel.CLASS, "p.Big", 11)), HotSpotFixture.TYPES);
    }

    // The number of the row does not explain its place: the tooltip says which method gives it, and its value
    public void testTheTooltipNamesTheMethodThatPlacesItsClass() {
        english(() -> {
            final HotSpotTable table = table();
            table.show(placedByMethods(), false, false, commits(10));
            final int excess = table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN);
            final int priority = table.convertColumnIndexToView(HotSpotTableModel.PRIORITY_COLUMN);
            assertEquals(List.of("p.Big", "p.Util"), rows(table));

            assertEquals("+200%", cell(table, 0, excess).getText());
            assertTooltip("Cyclomatic Complexity 11, beyond the warning threshold > 10\nIn gray, the value of its worst "
                            + "method, sign(): Cyclomatic Complexity 60, beyond the error threshold > 20",
                    cell(table, 0, excess));
            assertEquals("20", cell(table, 0, priority).getText());
            assertTooltip("Excess × commits: +10% × 10\nIn gray, the value of its worst method, sign(): Excess × commits: +200% × 10",
                    cell(table, 0, priority));
            assertEquals("+50%", cell(table, 1, excess).getText());
            assertTooltip("In gray, the value of its worst method, parse(): Cyclomatic Complexity 30, beyond the error "
                    + "threshold > 20", cell(table, 1, excess));
            assertTooltip("In gray, the value of its worst method, parse(): Excess × commits: +50% × 2", cell(table, 1, priority));

            pressArrow(table, 0);
            assertTooltip("Cyclomatic Complexity 60, beyond the error threshold > 20",
                    cell(table, 1, excess));   // sign() itself
        });
        spanish(() -> {
            final HotSpotTable table = table();
            table.show(placedByMethods(), false, false, commits(10));
            assertTooltip("En gris, el valor de su peor método, parse(): Complejidad ciclomática 30, rebasa el umbral "
                            + "de error > 20",
                    cell(table, 1, table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN)));
        });
    }

    // What the tooltip shows, and the same for a screen reader, in one line
    private static void assertTooltip(String expected, JLabel cell) {
        assertEquals(expected, Tooltips.shown(cell.getToolTipText()));
        assertEquals(expected.replace("\n", "; "), cell.getAccessibleContext().getAccessibleDescription());
    }

    // The platform reads the tooltips as HTML: a limit below has a <, a constructor of Kotlin is <init>, and the reason
    // of an accepted value comes from a file of the project, which anyone may have written
    public void testTheTooltipsShowNamesLimitsAndReasonsAsTheyAre() {
        english(() -> {
            final String constructor = "demo.Config.<init>(java.util.List<String>)";
            final String reason = "legacy <T> & co <img src='x.png'>";
            final Crossing below = new Crossing(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, 0.1,
                    new Limit(Side.BELOW, ThresholdLevel.WARNING, 0.33, Source.REFERENCE), Severity.WARNING, 0.7);
            final HotSpot hotSpot = new HotSpot(MetricLevel.METHOD, constructor, List.of(below), Change.NONE,
                    Map.of(below.metric(), new Acceptance(below.metric().getId(), constructor, 0.1, reason)));
            final HotSpotTable table = table();
            table.show(HotSpotGroups.group(List.of(HotSpotFixture.smelling(hotSpot, DesignSmell.FEATURE_ENVY, 8, 0.1,
                    2)), Map.of()), false);
            table.getColumnModel().getColumn(elementColumn(table)).setWidth(80);   // the name is cut

            assertTooltip(constructor, element(table, 0));
            assertTooltip("Locality of Attribute Accesses 10%, beyond the warning threshold < 33%",
                    cell(table, 0, table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN)));
            final int explanationColumn = table.convertColumnIndexToView(HotSpotTableModel.EXPLANATION_COLUMN);
            table.getColumnModel().getColumn(explanationColumn).setWidth(900);
            final JLabel explanation = cell(table, 0, explanationColumn);
            assertEquals("Locality of Attribute Accesses 10% < 33% (accepted: " + reason + ")", explanation.getText());
            assertTooltip("Locality of Attribute Accesses 10%, beyond the warning threshold < 33% (accepted: "
                    + reason + ")", explanation);
            assertFalse(explanation.getToolTipText(), explanation.getToolTipText().contains("<img"));
            assertTooltip("Feature Envy: ATFD 8 > 5, LAA 10% < 33%, FDP 2 ≤ 5",
                    cell(table, 0, table.convertColumnIndexToView(HotSpotTableModel.SMELLS_COLUMN)));
        });
    }

    private static Crossing crossing(Metric metric, double value, ThresholdLevel level, double limit) {
        final Limit crossed = new Limit(Side.ABOVE, level, limit, Source.REFERENCE);
        return new Crossing(metric, value, crossed,
                level == ThresholdLevel.ERROR ? Severity.ERROR : Severity.WARNING, Crossing.excess(value, crossed));
    }

    // p.Big, beyond the thresholds of two metrics, with its two methods, and p.Util, a context row
    private static List<HotSpotGroup> groupsWithTwoMetrics() {
        final List<HotSpot> hotSpots = new ArrayList<>(HotSpotFixture.nested());
        hotSpots.set(1, new HotSpot(MetricLevel.CLASS, "p.Big", List.of(
                crossing(MethodMetrics.CYCLOMATIC_COMPLEXITY, 40, ThresholdLevel.ERROR, 20),
                crossing(MethodMetrics.LINES_OF_CODE, 300, ThresholdLevel.WARNING, 200)), Change.NONE));
        return HotSpotGroups.group(hotSpots, HotSpotFixture.TYPES);
    }

    // The cell names the first metric in words and the others by their abbreviation, to have them all; the tooltip, each
    // by its name, as the tooltip of a hint of the editor does
    public void testTheTooltipOfAnExplanationNamesEachMetricOnALineOfItsOwn() {
        english(() -> {
            final HotSpotTable table = table();
            table.show(groupsWithTwoMetrics(), false);
            model(table).expandAll();
            final int explanation = table.convertColumnIndexToView(HotSpotTableModel.EXPLANATION_COLUMN);
            assertEquals(List.of("p.Util", "p.Util.parse()", "p.Util.format()", "p.Big", "p.Big.sign()",
                    "p.Big.verify()", "p.KKt.top()"), rows(table));

            table.getColumnModel().getColumn(explanation).setWidth(600);
            assertEquals("the icon says the severity of the first value",
                    "Cyclomatic 40 > 20 · LOC 300 > warning 200 · methods beyond thresholds: 2",
                    cell(table, 3, explanation).getText());
            assertTooltip("Cyclomatic Complexity 40, beyond the error threshold > 20\n"
                    + "Lines of Code 300, beyond the warning threshold > 200\n"
                    + "methods beyond thresholds: 2", cell(table, 3, explanation));
            assertEquals("Cyclomatic Complexity 40, beyond the error threshold > 20; Lines of Code 300, beyond the"
                            + " warning threshold > 200; methods beyond thresholds: 2",
                    cell(table, 3, explanation).getAccessibleContext().getAccessibleDescription());
            // a method, and a class that is only there for its methods
            assertTooltip("Cyclomatic Complexity 12, beyond the warning threshold > 10", cell(table, 5, explanation));
            assertTooltip("In its method parse(): Cyclomatic Complexity 60, beyond the error threshold > 20\n"
                    + "methods beyond thresholds: 2 · errors: 1", cell(table, 0, explanation));
            assertEquals("in a method: Cyclomatic 60 > 20 · methods beyond thresholds: 2 · errors: 1",
                    cell(table, 0, explanation).getText());
            assertEquals("In its method parse(): v(G) 60 > error 20 · methods beyond thresholds: 2 · errors: 1",
                    cell(table, 0, explanation).getAccessibleContext().getAccessibleName());
        });
        spanish(() -> {
            final HotSpotTable table = table();
            table.show(groupsWithTwoMetrics(), false);
            assertTooltip("Complejidad ciclomática 40, rebasa el umbral de error > 20\n"
                            + "Líneas de código 300, rebasa el umbral de aviso > 200\n"
                            + "métodos fuera de umbral: 2",
                    cell(table, 1, table.convertColumnIndexToView(HotSpotTableModel.EXPLANATION_COLUMN)));
        });
    }

    // What is cut in a narrow cell is the end and the names, never a value or its threshold
    public void testANarrowExplanationKeepsTheValueAndTheThreshold() {
        english(() -> {
            final HotSpotTable table = table();
            table.show(groupsWithTwoMetrics(), false);
            final int row = model(table).rowOf(MetricLevel.CLASS, "p.Big");
            final int explanation = table.convertColumnIndexToView(HotSpotTableModel.EXPLANATION_COLUMN);
            final TableColumn column = table.getColumnModel().getColumn(explanation);
            final String inWords = "Cyclomatic 40 > error 20 · LOC 300 > warning 200 · methods beyond thresholds: 2";

            column.setWidth(table.getFontMetrics(table.getFont()).stringWidth("Cyclomatic 40 > 20"));
            final JLabel narrow = cell(table, row, explanation);
            assertEquals("v(G) 40 > 20 …", narrow.getText());
            assertEquals("what is read aloud is not cut", inWords, narrow.getAccessibleContext().getAccessibleName());
            // Copy takes the text in words, whatever the width is
            assertEquals(inWords, table.cellText(row, explanation));
        });
    }

    // A tool window at the side, at any width where the Explanation is there, and in both languages
    public void testTheExplanationShowsAWholeValueWithItsThresholdAtAnyWidth() {
        final Runnable check = () -> {
            final HotSpotTable table = withEveryColumn(1200);
            table.show(groupsWithTwoMetrics(), false);
            int shown = 0;
            for (int width = 1200; width >= 300; width -= 10) {
                layOut(table, width);
                final int column = table.convertColumnIndexToView(HotSpotTableModel.EXPLANATION_COLUMN);
                if (table.getColumnModel().getColumn(column).getWidth() == 0) {
                    continue;
                }
                shown++;
                for (int row = 0; row < table.getRowCount(); row++) {
                    final JLabel cell = cell(table, row, column);
                    assertTrue(cell.getText() + " at " + width, cell.getText().matches(".* \\d+ > \\d+\\b.*"));
                    assertTrue(cell.getText() + " is cut at " + width,
                            cell.getPreferredSize().width <= table.getCellRect(row, column, false).width);
                }
            }
            assertTrue("shown at " + shown + " widths", shown > 80);
        };
        english(check::run);
        spanish(check::run);
    }

    // Short names, as with a baseline that leaves few rows, do not cut what the header says of the order
    public void testTheHeaderOfTheNamesIsWholeBeforeTheCategoryIsShown() {
        spanish(() -> {
            final HotSpotTable table = withEveryColumn(1200);
            table.show(groupsWithTwoMetrics(), false);
            final int element = table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN);
            for (int width = 1200; width >= 700; width -= 10) {
                layOut(table, width);
                if (shownColumns(table).contains(HotSpotTableModel.LEVEL_COLUMN)) {
                    final TableColumn column = table.getColumnModel().getColumn(element);
                    final int header = table.getTableHeader().getDefaultRenderer().getTableCellRendererComponent(table,
                            column.getHeaderValue(), false, false, -1, element).getPreferredSize().width;
                    assertTrue(header + " in " + column.getWidth() + " at " + width, header <= column.getWidth());
                }
            }
        });
    }

    // Three dots in the rows of short numbers and none in the others would say that these are all there is
    public void testAtAnyWidthEveryRowThatIsCutSaysSoOrNoneDoes() {
        english(() -> {
            final HotSpotTable table = withEveryColumn(1200);
            table.show(groupsWithTwoMetrics(), false);
            for (int width = 1200; width >= 300; width -= 5) {
                layOut(table, width);
                final int column = table.convertColumnIndexToView(HotSpotTableModel.EXPLANATION_COLUMN);
                if (table.getColumnModel().getColumn(column).getWidth() == 0) {
                    continue;
                }
                final Set<Boolean> dots = new HashSet<>();
                for (int row = 0; row < table.getRowCount(); row++) {
                    final ShortExplanation explanation = model(table).shortExplanationAt(row);
                    final String whole = explanation.whole();
                    final String text = cell(table, row, column).getText();
                    final boolean cut = explanation.shortestCut().endsWith(" …")
                            && !text.endsWith(whole.substring(whole.lastIndexOf(" · ")));
                    if (cut) {
                        dots.add(text.endsWith(" …"));
                    }
                }
                assertTrue("at " + width, dots.size() < 2);
            }
        });
    }

    // The columns that repeat something of the row leave their width to the Explanation; the others only when its first
    // value would not be whole
    public void testTheExplanationHasRoomBeforeTheColumnsThatRepeatSomething() {
        english(() -> {
            final HotSpotTable table = table();
            table.showFrequency(groupsWithTwoMetrics(), false, false, commits(10));
            final int explanation = HotSpotTableModel.EXPLANATION_COLUMN;
            layOut(table, 760);
            assertFalse(shownColumns(table).contains(HotSpotTableModel.LEVEL_COLUMN));
            assertTrue(shownColumns(table).containsAll(List.of(HotSpotTableModel.COMMITS_COLUMN,
                    HotSpotTableModel.PRIORITY_COLUMN)));
            final int row = model(table).rowOf(MetricLevel.CLASS, "p.Big");
            assertTrue(cell(table, row, table.convertColumnIndexToView(explanation)).getText()
                    .startsWith("Cyclomatic 40 > 20"));
        });
    }

    // Who knows the abbreviations, the headers of the other tables, looks for them
    public void testAnExplanationIsFoundByTheNameAndByTheAbbreviation() {
        english(() -> {
            final HotSpotTable table = table();
            table.show(groupsWithTwoMetrics(), false);
            table.clearSelection();
            final SpeedSearchSupply search = SpeedSearchSupply.getSupply(table, true);
            assertNotNull(search);
            for (String typed : List.of("Cyclomatic 40", "v(G) 40")) {
                table.clearSelection();
                search.findAndSelectElement(typed);
                assertEquals(typed, "p.Big", model(table).elementAt(table.getSelectedRow()));
            }
        });
    }

    private final List<String> explained = new ArrayList<>();

    // A table whose menu explains the metrics, as that of the results
    private HotSpotTable explaining(List<HotSpotGroup> groups) {
        final HotSpotTable table = new HotSpotTable((level, element) -> null, (level, element) -> true, null,
                (element, crossing) -> explained.add(element + " " + crossing.metric().getAbbreviation() + " "
                        + crossing.value()));
        table.show(groups, false);
        return table;
    }

    private static List<String> texts(AnAction[] items) {
        return Arrays.stream(items).map(item -> item.getTemplatePresentation().getText()).filter(Objects::nonNull)
                .toList();
    }

    // Without the lines between its groups
    static AnAction[] itemsOf(DefaultActionGroup menu) {
        return Arrays.stream(menu.getChildActionsOrStubs()).filter(item -> !(item instanceof Separator))
                .toArray(AnAction[]::new);
    }

    // Where to go, what the values are and what to copy are three groups, not one list of ten items
    public void testTheMenuHasALineBetweenEachKindOfItems() {
        english(() -> {
            final AnAction[] items = explaining(groups()).menu(1, new Point(0, 0)).getChildActionsOrStubs();
            assertEquals(List.of("Jump to Source", "Show in Table", "-", "Explain Cyclomatic Complexity", "-", "Copy",
                    "Copy as Markdown", "Copy All as Markdown", "-", "Expand All", "Collapse All"), Arrays.stream(items)
                    .map(item -> item instanceof Separator ? "-" : item.getTemplatePresentation().getText()).toList());
        });
    }

    public void testTheMenuOfAHotSpotWithOneMetricExplainsItByItsName() {
        english(() -> {
            final HotSpotTable table = explaining(groups());
            assertEquals("p.Big", model(table).elementAt(1));

            final AnAction[] items = itemsOf(table.menu(1, new Point(0, 0)));

            assertEquals(List.of("Jump to Source", "Show in Table", "Explain Cyclomatic Complexity", "Copy", "Copy as Markdown",
                    "Copy All as Markdown", "Expand All", "Collapse All"), texts(items));
            items[2].actionPerformed(TestActionEvent.createTestEvent(items[2]));
            assertEquals(List.of("p.Big v(G) 40.0"), explained);
        });
        spanish(() -> assertEquals("Explicar Complejidad ciclomática",
                texts(itemsOf(explaining(groups()).menu(1, new Point(0, 0)))).get(2)));
    }

    public void testTheMenuOfAHotSpotWithSeveralMetricsExplainsEachByItsNameInASubmenu() {
        english(() -> {
            final HotSpotTable table = explaining(groupsWithTwoMetrics());

            final AnAction[] items = itemsOf(table.menu(1, new Point(0, 0)));

            assertEquals(List.of("Jump to Source", "Show in Table", "Explain This Metric", "Copy", "Copy as Markdown",
                    "Copy All as Markdown", "Expand All", "Collapse All"), texts(items));
            final DefaultActionGroup metrics = (DefaultActionGroup) items[2];
            assertTrue(metrics.isPopup());
            final AnAction[] ofMetrics = metrics.getChildActionsOrStubs();
            assertEquals(List.of("Cyclomatic Complexity", "Lines of Code"), texts(ofMetrics));
            ofMetrics[1].actionPerformed(TestActionEvent.createTestEvent(ofMetrics[1]));
            assertEquals(List.of("p.Big LOC 300.0"), explained);
        });
        spanish(() -> {
            final AnAction[] items = itemsOf(explaining(groupsWithTwoMetrics()).menu(1, new Point(0, 0)));
            assertEquals("Explicar esta métrica", texts(items).get(2));
            assertEquals(List.of("Complejidad ciclomática", "Líneas de código"),
                    texts(((DefaultActionGroup) items[2]).getChildActionsOrStubs()));
        });
    }

    // The item explains the value the row had when the menu was opened, by the whole name of a method
    public void testTheMenuOfAMethodExplainsItsOwnMetric() {
        english(() -> {
            final HotSpotTable table = explaining(groups());
            model(table).expandAll();
            assertEquals("p.Big.sign()", model(table).elementAt(4));
            final AnAction[] items = itemsOf(table.menu(4, new Point(0, 0)));

            table.show(List.of(), false);
            items[2].actionPerformed(TestActionEvent.createTestEvent(items[2]));

            assertEquals("Explain Cyclomatic Complexity", items[2].getTemplatePresentation().getText());
            assertEquals(List.of("p.Big.sign() v(G) 30.0"), explained);
        });
    }

    // A class listed only for its methods has no value beyond a threshold to explain
    public void testTheMenuOfAContextRowExplainsNothing() {
        english(() -> {
            final HotSpotTable table = explaining(groups());
            assertNull(model(table).hotSpotAt(0));

            assertEquals(List.of("Jump to Source", "Show in Table", "Copy", "Copy as Markdown", "Copy All as Markdown",
                    "Expand All", "Collapse All"), texts(table.menu(0, new Point(0, 0)).getChildActionsOrStubs()));
        });
    }

    // MTR-195
    public void testTheSmellsHaveAColumnOnlyWhenThereAreSome() {
        english(() -> {
            final HotSpotTable table = nested(false);
            pressArrow(table, 0);   // p.Util
            table.show(HotSpotGroups.group(HotSpotFixture.smelly(), HotSpotFixture.TYPES), false);

            assertEquals(List.of("Element", "Category", "Smells", "Excess", "Metrics", "Explanation"),
                    columnNames(table).subList(1, 7));
            assertEquals(5, table.getRowCount());   // p.Util is still expanded
            final int smells = table.convertColumnIndexToView(HotSpotTableModel.SMELLS_COLUMN);
            assertEquals("Feature Envy, Brain Method", cell(table, 1, smells).getText());
            assertTooltip("Feature Envy: ATFD 6 > 5, LAA 0% < 33%, FDP 1 ≤ 5\nBrain Method: LOC"
                    + " 90 > 65, v(G) 60 ≥ 4, NBD 4 ≥ 3, NOAV 11 > 7", cell(table, 1, smells));
            assertEquals("", cell(table, 2, smells).getText());
            assertNull(cell(table, 2, smells).getToolTipText());
            assertTooltip("God Class: ATFD 12 > 5, WMC 61 ≥ 47, TCC 18% < 33%\nIn its methods:"
                    + " Feature Envy 1", cell(table, 3, smells));
            assertTrue(table.allAsMarkdown(), table.allAsMarkdown().contains("| God Class · in methods: 1 |"));

            // the first click puts the most smells first, and the sort goes with the column
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.SMELLS_COLUMN);
            assertEquals(new RowSorter.SortKey(HotSpotTableModel.SMELLS_COLUMN, SortOrder.DESCENDING),
                    table.getRowSorter().getSortKeys().get(0));
            table.show(groups(), false);
            assertEquals(6, table.getColumnCount());
            assertEquals(List.of(), table.getRowSorter().getSortKeys());
        });
    }

    public void testTheCommitsGoAfterTheSmells() {
        english(() -> {
            final HotSpotTable table = nested(false);
            table.showFrequency(HotSpotGroups.group(HotSpotFixture.smelly(), HotSpotFixture.TYPES), true, true,
                    commits(10));
            assertEquals(List.of("Element", "Category", "Smells", "Excess", "Commits", "Priority", "Metrics",
                    "Explanation", "Change"), columnNames(table).subList(1, 10));
        });
    }

    private static List<HotSpotGroup> smelly() {
        return HotSpotGroups.group(HotSpotFixture.smelly(), HotSpotFixture.TYPES);
    }

    // As the user leaves the table: Element narrower, Excess first and the rows sorted by Element
    private static List<TableColumn> arrange(HotSpotTable table) {
        table.getColumnModel().getColumn(elementColumn(table)).setPreferredWidth(123);
        table.moveColumn(table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN), 0);
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
        return Collections.list(table.getColumnModel().getColumns());
    }

    private static List<String> shownNames(List<TableColumn> columns) {
        return columns.stream().map(column -> String.valueOf(column.getHeaderValue())).toList();
    }

    // The columns that stay are the same ones, in the same order, with the width and the sort the user gave them
    private static void assertArranged(HotSpotTable table, List<TableColumn> before, String... names) {
        final List<TableColumn> now = Collections.list(table.getColumnModel().getColumns());
        assertEquals(List.of(names), shownNames(now));
        assertEquals(before.stream().filter(now::contains).toList(), now.stream().filter(before::contains).toList());
        assertEquals(123, table.getColumnModel().getColumn(elementColumn(table)).getPreferredWidth());
        assertEquals(List.of(new RowSorter.SortKey(HotSpotTableModel.ELEMENT_COLUMN, SortOrder.ASCENDING)),
                table.getRowSorter().getSortKeys());
        assertEquals(List.of("p.Big", "p.KKt.top()", "p.Util"), rows(table));
    }

    // Each new column goes after the one it follows by default, wherever the user put that one
    public void testColumnsThatComeAndGoLeaveTheOthersAsTheyWere() {
        english(() -> {
            final HotSpotTable table = nested(false);
            final List<TableColumn> before = arrange(table);
            assertArranged(table, before, "Excess", "", "Element", "Category", "Metrics", "Explanation");

            table.showFrequency(groups(), false, false, commits(10));
            assertArranged(table, before, "Excess", "Commits", "Priority", "", "Element", "Category",
                    "Metrics", "Explanation");
            assertTrue(Collections.list(table.getColumnModel().getColumns()).containsAll(before));

            table.show(groups(), true, false, commits(10));
            assertArranged(table, before, "Excess", "Commits", "Priority", "", "Element", "Category",
                    "Metrics", "Explanation", "Change");
            table.show(smelly(), true, true, commits(10));
            assertArranged(table, before, "Excess", "Commits", "Priority", "", "Element", "Category", "Smells",
                    "Metrics", "Explanation", "Change");

            final List<TableColumn> all = Collections.list(table.getColumnModel().getColumns());
            table.show(groups(), false, false, ChangeFrequency.NONE);
            assertArranged(table, all, "Excess", "", "Element", "Category", "Metrics", "Explanation");
            assertEquals(before, Collections.list(table.getColumnModel().getColumns()));
        });
    }

    public void testAColumnThatComesHasItsRendererAndItsWidth() {
        final HotSpotTable fresh = table();
        fresh.show(smelly(), true, true, commits(10));
        final HotSpotTable table = nested(false);
        table.show(smelly(), true, true, commits(10));
        for (int number : new int[]{HotSpotTableModel.SMELLS_COLUMN, HotSpotTableModel.COMMITS_COLUMN,
                HotSpotTableModel.PRIORITY_COLUMN, HotSpotTableModel.CHANGE_COLUMN}) {
            final TableColumn expected = fresh.getColumnModel().getColumn(fresh.convertColumnIndexToView(number));
            final TableColumn column = table.getColumnModel().getColumn(table.convertColumnIndexToView(number));
            assertEquals(expected.getPreferredWidth(), column.getPreferredWidth());
            assertEquals(expected.getCellRenderer() == null, column.getCellRenderer() == null);
        }
    }

    // The columns that stay are not made again, so their headers need the language of the plugin
    public void testTheHeadersFollowTheLanguageWhenColumnsCome() {
        final HotSpotTable table = english(() -> nested(false));
        spanish(() -> table.showFrequency(groups(), false, false, commits(10)));
        assertEquals("Elemento", table.getColumnModel().getColumn(elementColumn(table)).getHeaderValue());
        assertEquals("Prioridad", table.getColumnModel().getColumn(
                table.convertColumnIndexToView(HotSpotTableModel.PRIORITY_COLUMN)).getHeaderValue());
    }

    private static void header(HotSpotTable table, int id, int x) {
        final JTableHeader header = table.getTableHeader();
        header.dispatchEvent(new MouseEvent(header, id, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, x,
                header.getHeight() / 2, 1, false, MouseEvent.BUTTON1));
    }

    // Presses the header of the column in its middle and drags it 10 pixels to the right
    private static int drag(HotSpotTable table, int number) {
        table.setSize(1400, 400);
        table.doLayout();
        final JTableHeader header = table.getTableHeader();
        header.setSize(1400, 30);
        final int x = (int) header.getHeaderRect(table.convertColumnIndexToView(number)).getCenterX();
        header(table, MouseEvent.MOUSE_PRESSED, x);
        header(table, MouseEvent.MOUSE_DRAGGED, x + 10);
        assertEquals(number, header.getDraggedColumn().getModelIndex());
        return x + 10;
    }

    // The commits are counted in the background, and their columns come while the user moves another
    public void testAColumnCanBeDraggedWhileOthersCome() {
        final HotSpotTable table = nested(false);
        final int x = drag(table, HotSpotTableModel.ELEMENT_COLUMN);
        final int place = elementColumn(table);

        table.showFrequency(groups(), false, false, commits(10));
        table.doLayout();
        for (int step = 1; step <= 40; step++) {
            header(table, MouseEvent.MOUSE_DRAGGED, x + step * 10);
        }
        header(table, MouseEvent.MOUSE_RELEASED, x + 400);

        assertTrue(columnNames(table).toString(), elementColumn(table) > place);
        assertNull(table.getTableHeader().getDraggedColumn());
        assertEquals(8, table.getColumnCount());
    }

    public void testTheDragOfAColumnThatGoesEnds() {
        final HotSpotTable table = nested(false);
        table.showFrequency(groups(), false, false, commits(10));
        final int x = drag(table, HotSpotTableModel.PRIORITY_COLUMN);

        table.showFrequency(groups(), false, false, ChangeFrequency.NONE);
        assertNull(table.getTableHeader().getDraggedColumn());
        final List<String> names = columnNames(table);
        header(table, MouseEvent.MOUSE_DRAGGED, x + 100);
        header(table, MouseEvent.MOUSE_DRAGGED, x - 300);
        header(table, MouseEvent.MOUSE_RELEASED, x - 300);
        assertEquals(names, columnNames(table));
    }

    public void testTheResizeOfAColumnThatGoesEnds() {
        final HotSpotTable table = nested(false);
        table.showFrequency(groups(), false, false, commits(10));
        final JTableHeader header = table.getTableHeader();
        header.setResizingColumn(table.getColumnModel().getColumn(
                table.convertColumnIndexToView(HotSpotTableModel.PRIORITY_COLUMN)));

        table.showFrequency(groups(), false, false, ChangeFrequency.NONE);

        assertNull(header.getResizingColumn());
    }

    private static JScrollPane scrolled(HotSpotTable table, int rows) {
        final JScrollPane scrollPane = new JScrollPane();
        scrollPane.setBorder(null);
        scrollPane.setViewport(new JViewport() {
            @Override
            public void scrollRectToVisible(Rectangle rectangle) {
                getParent().doLayout();
                doLayout();
                super.scrollRectToVisible(rectangle);
            }
        });
        scrollPane.setViewportView(table);
        scrollPane.setSize(800, rows * table.getRowHeight());
        scrollPane.doLayout();
        scrollPane.getViewport().doLayout();
        return scrollPane;
    }

    private static JScrollPane scrolled(HotSpotTable table) {
        return scrolled(table, 2);
    }

    private static Point viewPosition(HotSpotTable table) {
        return ((JViewport) table.getParent()).getViewPosition();
    }

    private static void scrollToRow(HotSpotTable table, int row) {
        ((JViewport) table.getParent()).setViewPosition(new Point(0, table.getCellRect(row, 0, true).y));
    }

    private void assertSelectionVisible(HotSpotTable table, String element) {
        final int row = table.getSelectedRow();
        assertEquals(element, model(table).elementAt(row));
        final Rectangle cell = table.getCellRect(row, 0, true);
        assertTrue(cell + " is not in " + table.getVisibleRect(), table.getVisibleRect().contains(cell));
        assertEquals(List.of(), opened);   // the view follows the selection, the editor does not
    }

    public void testSortingKeepsTheSelectedHotSpotInView() {
        final HotSpotTable table = nested(false);
        model(table).expandAll();
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);   // p.KKt.top() last
        scrolled(table);
        final int last = rows(table).indexOf("p.KKt.top()");
        table.setRowSelectionInterval(last, last);
        scrollToRow(table, last);
        assertSelectionVisible(table, "p.KKt.top()");

        table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);   // p.KKt.top() first

        assertEquals(0, table.getSelectedRow());
        assertSelectionVisible(table, "p.KKt.top()");
        assertTrue(table.isSelectionRestored());
    }

    public void testCollapsingAClassAboveTheSelectionKeepsItInView() {
        final HotSpotTable table = nested(false);
        model(table).expandAll();
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);
        scrolled(table);
        final int big = rows(table).indexOf("p.Big");
        table.setRowSelectionInterval(big, big);
        scrollToRow(table, big);
        assertSelectionVisible(table, "p.Big");

        pressArrow(table, 0);   // p.Util, two rows above

        assertEquals(5, table.getRowCount());
        assertSelectionVisible(table, "p.Big");
    }

    public void testExpandingAClassAboveTheSelectionKeepsItInView() {
        final HotSpotTable table = nested(false);
        scrolled(table);
        table.setRowSelectionInterval(2, 2);   // p.KKt.top()
        scrollToRow(table, 2);
        assertSelectionVisible(table, "p.KKt.top()");

        pressArrow(table, 0);   // p.Util

        assertEquals(5, table.getRowCount());
        assertSelectionVisible(table, "p.KKt.top()");
    }

    public void testExpandAllAndCollapseAllKeepTheSelectionInView() {
        english(() -> {
            final HotSpotTable table = nested(false);
            scrolled(table);
            table.setRowSelectionInterval(2, 2);   // p.KKt.top()
            scrollToRow(table, 2);
            final AnAction[] items = itemsOf(table.menu(0, new Point(0, 0)));
            final AnAction expandAll = action(items, "Expand All");
            final AnAction collapseAll = action(items, "Collapse All");

            expandAll.actionPerformed(TestActionEvent.createTestEvent(expandAll));
            assertEquals(7, table.getRowCount());
            assertSelectionVisible(table, "p.KKt.top()");

            table.setRowSelectionInterval(3, 3);   // p.Big
            scrollToRow(table, 3);
            collapseAll.actionPerformed(TestActionEvent.createTestEvent(collapseAll));
            assertEquals(3, table.getRowCount());
            assertSelectionVisible(table, "p.Big");
        });
    }

    private static AnAction action(AnAction[] items, String text) {
        return Arrays.stream(items).filter(item -> text.equals(item.getTemplatePresentation().getText()))
                .findFirst().orElseThrow(() -> new AssertionError(text));
    }

    public void testCollapsingTheClassOfTheSelectedMethodSelectsAndShowsTheClass() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);   // p.Util
        scrolled(table);
        table.setRowSelectionInterval(2, 2);   // p.Util.format()
        scrollToRow(table, 2);
        assertSelectionVisible(table, "p.Util.format()");

        pressArrow(table, 0);

        assertEquals(3, table.getRowCount());
        assertSelectionVisible(table, "p.Util");
    }

    public void testNothingScrollsWithoutASelection() {
        final HotSpotTable table = nested(false);
        scrolled(table);
        scrollToRow(table, 1);
        final Point position = viewPosition(table);

        pressArrow(table, 0);   // p.Util

        assertEquals(-1, table.getSelectedRow());
        assertEquals(position, viewPosition(table));
    }

    public void testNothingScrollsInAViewportWithoutHeight() {
        final HotSpotTable table = nested(false);
        scrolled(table, 0);
        table.setRowSelectionInterval(2, 2);   // p.KKt.top()
        final Point position = viewPosition(table);

        pressArrow(table, 0);   // p.Util

        assertEquals(5, table.getRowCount());
        assertEquals(position, viewPosition(table));
    }

    // The user scrolled away from the selection: a click on another class does not take the view back to it
    public void testASelectionOutOfViewStaysOutOfView() {
        final HotSpotTable table = nested(false);
        scrolled(table);
        table.setRowSelectionInterval(2, 2);   // p.KKt.top()
        scrollToRow(table, 0);
        assertFalse(table.getVisibleRect().intersects(table.getCellRect(2, 0, true)));
        final Point position = viewPosition(table);

        pressArrow(table, 0);   // p.Util

        assertEquals(5, table.getRowCount());
        assertEquals(position, viewPosition(table));
    }

    // The refresh is the Summary's: it keeps the view where it was and scrolls to the selection itself
    public void testARefreshDoesNotScrollTheTable() {
        final HotSpotTable table = nested(false);
        model(table).expandAll();
        scrolled(table);
        table.setRowSelectionInterval(6, 6);
        scrollToRow(table, 0);
        final Point position = ((JViewport) table.getParent()).getViewPosition();

        table.show(groups(), false);

        assertEquals(position, ((JViewport) table.getParent()).getViewPosition());
    }

    // An error of v(G) over a threshold of 0, whose Excess is said in words
    private static List<HotSpotGroup> overZero(double value) {
        return HotSpotGroups.group(List.of(new HotSpot(MetricLevel.METHOD, "p.A.m()",
                List.of(new Crossing(MethodMetrics.CYCLOMATIC_COMPLEXITY, value,
                        new Limit(Side.ABOVE, ThresholdLevel.ERROR, 0, Source.REFERENCE), Severity.ERROR, value)),
                Change.NONE)), Map.of());
    }

    private static HideableColumn column(HotSpotTable table, int number) {
        return (HideableColumn) table.getColumnModel().getColumn(table.convertColumnIndexToView(number));
    }

    private static boolean isWhole(HotSpotTable table, int number) {
        final int column = table.convertColumnIndexToView(number);
        return IntStream.range(0, table.getRowCount()).allMatch(row -> table.getCellRect(row, column, false).width
                >= cell(table, row, column).getPreferredSize().width);
    }

    private static void drag(HotSpotTable table, int number, int width) {
        table.getTableHeader().setResizingColumn(column(table, number));
        column(table, number).setWidth(width);
        table.doLayout();
        table.getTableHeader().setResizingColumn(null);
        table.doLayout();
    }

    // The first results have only percentages, and the next ones, or the accepted ones, a threshold of 0
    public void testTheLongerExcessOfLaterResultsIsWhole() {
        final Runnable check = () -> {
            for (int width = 500; width <= 1200; width += 100) {
                final HotSpotTable table = nested(false);
                layOut(table, width);
                table.show(overZero(123_456), false);
                layOut(table, width);
                assertTrue("at " + width, isWhole(table, HotSpotTableModel.EXCESS_COLUMN));
            }
        };
        english(check::run);
        spanish(check::run);
    }

    public void testTheLongerSmellsOfLaterResultsHaveTheWidthOfANewTable() {
        english(() -> {
            final List<HotSpotGroup> longer = HotSpotGroups.group(List.of(HotSpotFixture.smelling(
                    HotSpotFixture.smelly().getFirst(), DesignSmell.DISPERSED_COUPLING, 9, 0.5, 2)), Map.of());
            final HotSpotTable fresh = table();
            fresh.show(longer, false);
            final HotSpotTable table = table();
            table.show(HotSpotGroups.group(HotSpotFixture.smelly().subList(4, 5), Map.of()), false);
            final int before = column(table, HotSpotTableModel.SMELLS_COLUMN).widthWhenShown();
            table.show(longer, false);
            final int after = column(table, HotSpotTableModel.SMELLS_COLUMN).widthWhenShown();
            assertTrue(after + " > " + before, after > before);
            assertEquals(column(fresh, HotSpotTableModel.SMELLS_COLUMN).widthWhenShown(), after);
        });
    }

    public void testAWidthThatTheUserGaveStaysWithLongerTexts() {
        english(() -> {
            for (int chosen : new int[]{40, 90}) {
                final HotSpotTable table = nested(false);
                drag(table, HotSpotTableModel.EXCESS_COLUMN, chosen);
                assertEquals(chosen, column(table, HotSpotTableModel.EXCESS_COLUMN).getWidth());
                table.show(overZero(1_234_567), false);
                table.doLayout();
                assertEquals(chosen, column(table, HotSpotTableModel.EXCESS_COLUMN).widthWhenShown());
            }
        });
    }

    private static List<Integer> preferredWidths(HotSpotTable table) {
        return Collections.list(table.getColumnModel().getColumns()).stream()
                .map(column -> ((HideableColumn) column).widthWhenShown()).toList();
    }

    // As the display does once the components have the fonts of the new look
    private static void withLook(HotSpotTable table, float scale, float fontRatio, Runnable action) {
        IdeLook.change(scale, fontRatio, table, () -> {
            table.followLook();
            action.run();
        });
    }

    public void testAZoomCutsNoNumber() {
        english(() -> IdeLook.withScale(1f, () -> {
            final HotSpotTable table = table();
            table.show(overZero(123_456), false);
            layOut(table, 700);
            assertTrue(isWhole(table, HotSpotTableModel.EXCESS_COLUMN));
            withLook(table, 1.5f, 1.5f, () -> {
                layOut(table, 1050);
                assertTrue(isWhole(table, HotSpotTableModel.EXCESS_COLUMN));
                assertEquals(36, column(table, HotSpotTableModel.SEVERITY_COLUMN).widthWhenShown());
            });
        }));
    }

    // Also those that the user gave a width, and the hidden ones; zoomed back, all are as they were
    public void testAZoomKeepsTheSizeOfTheColumnsOnTheScreen() {
        english(() -> IdeLook.withScale(1f, () -> {
            final HotSpotTable table = withEveryColumn(1200);
            drag(table, HotSpotTableModel.LEVEL_COLUMN, 120);
            drag(table, HotSpotTableModel.EXCESS_COLUMN, 40);
            layOut(table, 400);
            assertTrue(column(table, HotSpotTableModel.LEVEL_COLUMN).isHidden());
            final List<Integer> before = preferredWidths(table);
            withLook(table, 1.5f, 1.5f, () -> {
                assertEquals(180, column(table, HotSpotTableModel.LEVEL_COLUMN).widthWhenShown());
                assertEquals(60, column(table, HotSpotTableModel.EXCESS_COLUMN).widthWhenShown());
            });
            withLook(table, 1f, 1f, () -> assertEquals(before, preferredWidths(table)));
        }));
    }

    // The width of a text does not grow in proportion to its font, above all on Linux, and a column that had to be a
    // little wider for its texts stayed so after the zoom. With several sizes it happens with any font
    public void testAZoomAndBackLeavesEveryColumnAsItWas() {
        english(() -> {
            for (float size : new float[]{11, 12, 13, 14}) {
                IdeLook.change(1f, size / UIManager.getFont("Table.font").getSize2D(), new JPanel(), () -> {
                    for (float zoom : new float[]{0.8f, 1.25f, 1.5f, 2f}) {
                        final HotSpotTable table = withEveryColumn(1200);
                        final List<Integer> before = preferredWidths(table);
                        for (int time = 0; time < 2; time++) {
                            withLook(table, zoom, zoom, () -> { });
                            withLook(table, 1f, 1f, () ->
                                    assertEquals(size + " px, zoom " + zoom, before, preferredWidths(table)));
                        }
                    }
                });
            }
        });
    }

    // A column a little narrower than its texts, because the user made another one wider, can show them whole during the
    // zoom, when they grow less than the column. That is not a reason to make it wider when the zoom ends
    public void testAZoomAndBackLeavesAColumnThatCutsItsTextsAsItWas() {
        english(() -> {
            for (float size : new float[]{11, 12, 13, 14}) {
                IdeLook.change(1f, size / UIManager.getFont("Table.font").getSize2D(), new JPanel(), () -> {
                    for (int missing = 1; missing <= 12; missing++) {
                        for (float zoom : new float[]{0.8f, 1.25f, 1.5f, 2f}) {
                            final HotSpotTable table = withEveryColumn(1200);
                            for (int number : new int[]{HotSpotTableModel.EXCESS_COLUMN,
                                    HotSpotTableModel.SMELLS_COLUMN}) {
                                final HideableColumn column = column(table, number);
                                column.setPreferredWidth(column.widthWhenShown() - missing);
                            }
                            final List<Integer> before = preferredWidths(table);
                            withLook(table, zoom, zoom, () -> { });
                            withLook(table, 1f, 1f, () -> assertEquals(size + " px, zoom " + zoom,
                                    before, preferredWidths(table)));
                        }
                    }
                });
            }
        });
    }

    public void testAnotherThemeLeavesTheColumnsOfTheSummaryAsTheyAre() {
        IdeLook.withScale(1f, () -> {
            final HotSpotTable table = nested(false);
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);
            drag(table, HotSpotTableModel.EXCESS_COLUMN, 45);
            final List<Integer> before = preferredWidths(table);
            withLook(table, 1f, 1f, () -> assertEquals(before, preferredWidths(table)));
        });
    }
}
