package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.i18n.StauLocale;
import stau.metro.testutil.Tooltips;
import stau.metro.thresholds.Severity;

import javax.swing.*;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class RankingTableTest extends BasePlatformTestCase {

    private static final List<RankingRow> ROWS = List.of(
            new RankingRow("A.big()", 40, Severity.ERROR, List.of("40", "50%")),
            new RankingRow("A.small()", -10, Severity.OK, List.of("10", "12.5%")));

    public void testColumnsAndCells() {
        final RankingTable table = new RankingTable("Methods", List.of("Value", "% of total"), ROWS, name -> true);

        assertEquals(4, table.getColumnCount());
        assertEquals("Methods", table.getColumnName(0));
        assertEquals("", table.getColumnName(1));
        assertEquals("% of total", table.getColumnName(3));
        assertEquals("A.small()", table.getValueAt(1, 0));
        assertEquals("12.5%", table.getValueAt(1, 3));
        assertFalse(table.isCellEditable(0, 0));
    }

    // CMP-12: "Cumulative %" was cut
    public void testTheColumnsOfNumbersAreAsWideAsTheirHeader() {
        final String header = "Cumulative % of a long name that does not fit in 75 pixels";
        final RankingTable table = new RankingTable("Methods", List.of("Value", header), ROWS, name -> true);

        assertTrue(table.getColumnModel().getColumn(3).getPreferredWidth()
                >= table.getFontMetrics(table.getTableHeader().getFont()).stringWidth(header));
        assertTrue(table.getColumnModel().getColumn(2).getPreferredWidth()
                < table.getColumnModel().getColumn(3).getPreferredWidth());
    }

    // A long name is cut at the start, as in the other tables, since its end tells the rows apart, and the tooltip and the
    // screen reader have it whole
    public void testALongNameIsCutAtTheStartWithTheWholeOneInTheTooltip() {
        final String name = "org.example.a.very.long.name.of.a.package.that.has.many.parts.AbstractLinkedList";
        final RankingTable table = new RankingTable("Classes", List.of("Value"),
                List.of(new RankingRow(name, 40, Severity.ERROR, List.of("40"))), row -> true);
        table.getColumnModel().getColumn(0).setWidth(200);
        final JLabel cell = (JLabel) table.prepareRenderer(table.getCellRenderer(0, 0), 0, 0);

        assertTrue(cell.getText(), cell.getText().startsWith("…") && cell.getText().endsWith("AbstractLinkedList"));
        assertEquals(name, cell.getAccessibleContext().getAccessibleName());
        final Rectangle bounds = table.getCellRect(0, 0, false);
        assertEquals(name, Tooltips.shown(table.getToolTipText(new MouseEvent(table, MouseEvent.MOUSE_MOVED, 0, 0,
                bounds.x + 5, bounds.y + 5, 0, false))));
    }

    public void testTheNumbersHaveTheirHeadersOverThem() {
        final RankingTable table = new RankingTable("Classes", List.of("Value", "% of total"), ROWS, name -> true);
        for (int column = 0; column < table.getColumnCount(); column++) {
            final JLabel header = (JLabel) table.getColumnModel().getColumn(column).getHeaderRenderer()
                    .getTableCellRendererComponent(table, table.getColumnName(column), false, false, -1, column);
            assertEquals(column >= 2, header.getHorizontalAlignment() == SwingConstants.RIGHT);
        }
    }

    public void testBarsAreProportionalToTheLargestMagnitude() {
        final RankingTable table = new RankingTable("Methods", List.of("Value"), ROWS, name -> true);

        final BarCellRenderer renderer = (BarCellRenderer) table.getCellRenderer(1, 1);
        renderer.getTableCellRendererComponent(table, table.getValueAt(1, 1), false, false, 1, 1);

        assertEquals(0.25, renderer.fraction(), 1e-12);
    }

    public void testTheBarCellShowsTheFocus() {
        final RankingTable table = new RankingTable("Methods", List.of("Value"), ROWS, name -> true);
        final BarCellRenderer renderer = (BarCellRenderer) table.getCellRenderer(0, 1);

        renderer.getTableCellRendererComponent(table, table.getValueAt(0, 1), false, true, 0, 1);
        assertEquals(UIManager.getBorder("Table.focusCellHighlightBorder"), renderer.getBorder());

        renderer.getTableCellRendererComponent(table, table.getValueAt(0, 1), false, false, 0, 1);
        assertNull(renderer.getBorder());
    }

    public void testOpeningARowAsksForItsElement() {
        final List<String> asked = new ArrayList<>();
        final RankingTable table = new RankingTable("Methods", List.of(), ROWS, name -> {
            asked.add(name);
            return false;
        });

        assertFalse(table.open(1));
        assertEquals(List.of("A.small()"), asked);
    }

    private static void press(RankingTable table, int keyCode) {
        final ActionListener action = table.getActionForKeyStroke(KeyStroke.getKeyStroke(keyCode, 0));
        assertNotNull(action);
        action.actionPerformed(new ActionEvent(table, ActionEvent.ACTION_PERFORMED, ""));
    }

    // G-05: Enter and F4 open the selected row, as in the results tables
    public void testEnterAndF4OpenTheSelectedRow() {
        final List<String> asked = new ArrayList<>();
        final RankingTable table = new RankingTable("Methods", List.of(), ROWS, name -> asked.add(name));
        table.setRowSelectionInterval(1, 1);

        press(table, KeyEvent.VK_ENTER);
        press(table, KeyEvent.VK_F4);

        assertEquals(List.of("A.small()", "A.small()"), asked);
    }

    public void testTheZoneOfARowIsAlsoText() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final RankingTable table = new RankingTable("Methods", List.of(), ROWS, name -> true);
            final BarCellRenderer renderer = (BarCellRenderer) table.getCellRenderer(0, 1);

            renderer.getTableCellRendererComponent(table, table.getValueAt(0, 1), false, false, 0, 1);

            assertEquals(ChartTexts.zone(Severity.ERROR), renderer.getAccessibleContext().getAccessibleName());
            assertEquals(ChartTexts.zone(Severity.ERROR), table.toolTipAt(0, 1));
            assertEquals(ChartTexts.zone(Severity.OK), table.toolTipAt(1, 1));
            assertEquals("the name, which may be cut", "<html>A.big()</html>", table.toolTipAt(0, 0));
            return null;
        });
    }

    public void testTheElementShowsItsDisplayNameAndNavigatesByItsName() {
        final List<String> asked = new ArrayList<>();
        final List<RankingRow> rows = List.of(new RankingRow("JAVA", "Java", 3, Severity.OK, List.of("3")));
        final RankingTable table = new RankingTable("File types", List.of("Value"), rows, name -> asked.add(name));

        assertEquals("Java", table.getValueAt(0, 0));
        assertTrue(table.open(0));
        assertEquals(List.of("JAVA"), asked);
    }
}
