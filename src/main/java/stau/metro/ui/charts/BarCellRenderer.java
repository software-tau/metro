package stau.metro.ui.charts;

import com.intellij.util.ui.JBUI;
import stau.metro.thresholds.Severity;
import stau.metro.ui.ChartColors;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.*;
import javax.swing.table.TableCellRenderer;
import java.awt.*;

/**
 * Paints a horizontal bar proportional to the largest magnitude of the table, in the colour of the row's zone.
 */
final class BarCellRenderer extends JComponent implements TableCellRenderer {

    private final double scale;
    private double fraction;
    private Color bar = ChartColors.zone(Severity.OK);
    private String zoneText = "";

    BarCellRenderer(double scale) {
        this.scale = scale;
        setOpaque(true);
    }

    @Override
    public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus,
                                                   int row, int column) {
        final RankingRow ranking = (RankingRow) value;
        fraction = scale > 0 ? Math.min(1, Math.abs(ranking.bar()) / scale) : 0;
        bar = ChartColors.zone(ranking.zone());
        // The zone as text, for what the colour of the bar says
        zoneText = ChartTexts.zone(ranking.zone());
        setBorder(hasFocus ? UIManager.getBorder("Table.focusCellHighlightBorder") : null);
        setBackground(isSelected ? table.getSelectionBackground() : table.getBackground());
        return this;
    }

    @Override
    public AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
                @Override
                public String getAccessibleName() {
                    return zoneText;
                }

                @Override
                public AccessibleRole getAccessibleRole() {
                    return AccessibleRole.LABEL;
                }
            };
        }
        return accessibleContext;
    }

    double fraction() {
        return fraction;
    }

    @Override
    protected void paintComponent(Graphics g) {
        g.setColor(getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        final int inset = JBUI.scale(3);
        final int width = (int) Math.round((getWidth() - 2 * inset) * fraction);
        if (width > 0) {
            g.setColor(bar);
            g.fillRect(inset, inset, width, getHeight() - 2 * inset);
        }
    }
}
