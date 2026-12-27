package stau.metro.ui.results;

import stau.metro.settings.MetricDisplaySpecification;

import javax.swing.JTable;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/// The headers of the table of a level.
public class HeaderRendererTest extends MetricsDisplayTestCase {

    // The look and feel paints the line between two columns and then the header over it: one with a background of its
    // own left these tables without the lines that the Summary has
    public void testAHeaderDoesNotCoverTheLinesBetweenTheColumns() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        final JTable table = methodTable(display);
        for (int column = 0; column < table.getColumnCount(); column++) {
            final Component header = table.getColumnModel().getColumn(column).getHeaderRenderer()
                    .getTableCellRendererComponent(table, table.getColumnName(column), false, false, -1, column);
            header.setSize(120, 24);
            final BufferedImage image = new BufferedImage(120, 24, BufferedImage.TYPE_INT_RGB);
            final Graphics2D graphics = image.createGraphics();
            graphics.setColor(Color.MAGENTA);
            graphics.fillRect(0, 0, 120, 24);
            header.paint(graphics);
            graphics.dispose();
            for (int y = 0; y < 24; y++) {
                assertEquals(column + ", " + y, Color.MAGENTA.getRGB(), image.getRGB(0, y));
            }
        }
    }
}
