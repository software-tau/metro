package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.colors.EditorColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.ui.Cell;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.SimpleColoredComponent;
import com.intellij.ui.SimpleTextAttributes;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.testutil.Profiles;

import javax.swing.*;
import javax.swing.table.TableColumn;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;

public class MetricCellRendererTest extends MetricsDisplayTestCase {

    private static int metricColumn(JTable table) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        return table.convertColumnIndexToView(model.getElementColumn() == 0 ? 1 : 0);
    }

    private void withComplexityProfile(Runnable action) {
        Profiles.withSelected(Profiles.prebuilt("complexity"), action);
    }

    private static final String LONG_NAME = "com.example.operations.LongClassName.method()";

    // The last part of it is long, so that it is cut at any character
    private static final String NAME_WITH_A_LONG_END = "com.example.Operations.aVeryLongMethodNameThatNeedsCutting()";

    private static JTable longNameTable(MetricsDisplay display) {
        return longNameTable(display, LONG_NAME);
    }

    private static JTable longNameTable(MetricsDisplay display, String name) {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, name, 4.0);
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        return methodTable(display);
    }

    private static int elementColumn(JTable table) {
        return table.convertColumnIndexToView(((MetricTableModel) table.getModel()).getElementColumn());
    }

    public void testALongElementNameIsCutAtTheStartAndKeptInTheTooltip() {
        english(() -> {
            final JTable table = longNameTable(new MetricsDisplay(getProject()));
            final int row = rowOf(table, LONG_NAME);
            final int c = elementColumn(table);

            table.getColumnModel().getColumn(c).setWidth(120);
            final String shown = rendered(table, row, c).getCharSequence(false).toString();
            assertTrue(shown, shown.startsWith("…"));
            assertTrue(shown, shown.endsWith("method()"));
            assertEquals(LONG_NAME, tooltip(table, row, c));

            table.getColumnModel().getColumn(c).setWidth(2000);
            assertEquals(LONG_NAME, rendered(table, row, c).getCharSequence(false).toString());
            assertNull(tooltip(table, row, c));
        });
    }

    // The platform reads the tooltips as HTML, where a constructor of Kotlin and a type argument would be tags
    public void testTheTooltipOfACutNameShowsItAsItIs() {
        english(() -> {
            final String constructor = "com.example.operations.Config.<init>(java.util.List<String>)";
            final JTable names = longNameTable(new MetricsDisplay(getProject()), constructor);
            final int c = elementColumn(names);
            names.getColumnModel().getColumn(c).setWidth(120);
            assertEquals(constructor, tooltip(names, rowOf(names, constructor), c));
            assertEquals(constructor, rendered(names, rowOf(names, constructor), c).getAccessibleContext()
                    .getAccessibleDescription());
        });
    }

    public void testTheTooltipOfAValueShowsALimitBelowAsItIs() throws IOException {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile profile = repository.createEmptyProfile(repository.generateNewProfileName("limit below"));
        try {
            final MetricInstance complexity = profile.getMetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId());
            complexity.setEnabled(true);
            complexity.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(5));
            Profiles.withSelected(profile, () -> english(() -> {
                final JTable table = longNameTable(new MetricsDisplay(getProject()));   // its value is 4
                final int row = rowOf(table, LONG_NAME);
                final String shown = tooltip(table, row, metricColumn(table));
                assertTrue(shown, shown.startsWith(LONG_NAME + "\nCyclomatic Complexity (v(G)): 4 < warning 5"));
                assertTrue(shown, shown.endsWith(": " + rendered(table, row, metricColumn(table))
                        .getAccessibleContext().getAccessibleDescription()));
            }));
        } finally {
            repository.deleteProfile(profile);
        }
    }

    public void testACutNameFitsInTheCellWithAColumnMargin() {
        english(() -> {
            final JTable table = longNameTable(new MetricsDisplay(getProject()), NAME_WITH_A_LONG_END);
            final int row = rowOf(table, NAME_WITH_A_LONG_END);
            final int c = elementColumn(table);
            table.setIntercellSpacing(new Dimension(60, 1));
            table.getColumnModel().getColumn(c).setWidth(140);

            final ColoredTableCellRenderer renderer = rendered(table, row, c);
            assertTrue(renderer.getCharSequence(false).toString(), renderer.getCharSequence(false).toString()
                    .startsWith("…"));
            assertTrue(renderer.getPreferredSize().width <= table.getCellRect(row, c, false).width);
        });
    }

    public void testTheSpeedSearchUsesTheWholeName() {
        english(() -> {
            final JTable table = longNameTable(new MetricsDisplay(getProject()));
            final int row = rowOf(table, LONG_NAME);
            final int c = elementColumn(table);
            table.getColumnModel().getColumn(c).setWidth(120);

            assertEquals(LONG_NAME, ((ResultsTable) table).speedSearchText(table.getValueAt(row, c), new Cell(row, c)));
        });
    }

    public void testCellsShowSeverityIconAndTooltip() {
        withComplexityProfile(() -> english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            final JTable table = methodTable(display);
            final int column = metricColumn(table);

            final ColoredTableCellRenderer error = rendered(table, rowOf(table, "A.error()"), column);
            assertSame(AllIcons.General.Error, error.getIcon());
            assertNull(error.getToolTipText()); // the renderer no longer builds the text
            assertEquals("A.error()\nCyclomatic Complexity (v(G)): 23 > error 20 · reference threshold",
                    tooltip(table, rowOf(table, "A.error()"), column));
            final ColoredTableCellRenderer warning = rendered(table, rowOf(table, "A.warning()"), column);
            assertSame(AllIcons.General.Warning, warning.getIcon());
            final ColoredTableCellRenderer ok = rendered(table, rowOf(table, "A.ok()"), column);
            assertNull(ok.getIcon());
            assertEquals("A.ok()\nCyclomatic Complexity (v(G)): 4 · OK · warning > 10, error > 20",
                    tooltip(table, rowOf(table, "A.ok()"), column));
            final ResultsFooter footer = display.getFooter(MetricLevel.METHOD);   // the total, 39, beyond error 20
            assertNull(rendered(footer, 0, column).getIcon());
            assertNull(tooltip(footer, 0, column));
            // the name says what places the row; one without values beyond a threshold is all in sight
            assertEquals("A.error()\nv(G) 23 > error 20",
                    tooltip(table, rowOf(table, "A.error()"), elementColumn(table)));
            assertNull(tooltip(table, rowOf(table, "A.ok()"), elementColumn(table)));
        }));
    }

    public void testTheTooltipOfAValueWithoutThresholdsNamesItAndShowsIt() {
        withComplexityProfile(() -> english(() -> {
            final MetricsProfile profile = selectedProfile();
            profile.getMetricInstance(MethodMetrics.NESTING_DEPTH.getId()).setEnabled(true);
            profile.getMetricInstance(MethodMetrics.NESTING_DEPTH.getId())
                    .setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Off());
            profile.getMetricInstance(MethodMetrics.NESTING_DEPTH.getId())
                    .setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Off());
            final MetricsRun run = new MetricsRun();
            run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.NESTING_DEPTH, "A.deep()", 7.0);
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), run, profile);
            ResultsUpdates.waitForShown();
            final JTable table = methodTable(display);

            assertNull(((ResultsTable) table).cellTooltip(0, metricColumn(table)));
            assertEquals("A.deep()\n" + MethodMetrics.NESTING_DEPTH.getDisplayName() + " ("
                    + MethodMetrics.NESTING_DEPTH.getAbbreviation() + "): 7", tooltip(table, 0, metricColumn(table)));
        }));
    }

    // RES-02: the icon is beside the number at the right of the cell, not at its left, by the number of the column before
    public void testTheIconOfAValueIsBesideItsNumber() {
        withComplexityProfile(() -> english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            final JTable table = methodTable(display);
            final int column = metricColumn(table);
            final int row = rowOf(table, "A.error()");
            table.getColumnModel().getColumn(column).setWidth(300);
            final int cellWidth = MetricCellRenderer.cellWidth(table, column);

            final ColoredTableCellRenderer wide = rendered(table, row, column);
            final int needed = wide.getPreferredSize().width;   // what fits the width of the column to its cells
            assertTrue("needed: " + needed, needed < 150);
            final int padding = rendered(table, rowOf(table, "A.ok()"), column).getIpad().left;
            final List<Integer> painted = new ArrayList<>();
            final ColoredTableCellRenderer cell = rendered(table, row, column);
            final Icon error = cell.getIcon();
            cell.setIcon(new Icon() {
                @Override
                public void paintIcon(Component component, Graphics g, int x, int y) {
                    painted.add(x);
                }

                @Override
                public int getIconWidth() {
                    return error.getIconWidth();
                }

                @Override
                public int getIconHeight() {
                    return error.getIconHeight();
                }
            });
            cell.setSize(cellWidth, table.getRowHeight());
            cell.paint(new BufferedImage(cellWidth, table.getRowHeight(), BufferedImage.TYPE_INT_ARGB)
                    .createGraphics());
            // all the room left over goes before the icon, none between it and the number
            assertEquals(List.of(cellWidth - needed + padding), painted);

            // without room for both, the icon stays whole at the left and the text is cut
            table.getColumnModel().getColumn(column).setWidth(needed - 5);
            final ColoredTableCellRenderer narrow = rendered(table, row, column);
            assertEquals(rendered(table, rowOf(table, "A.ok()"), column).getIpad().left, narrow.getIpad().left);
            assertSame(AllIcons.General.Error, rendered(table, row, column).getIcon());
        }));
    }

    public void testDiffCellsUseTheCurrentValue() {
        withComplexityProfile(() -> english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            final MetricDisplaySpecification specification = new MetricDisplaySpecification();
            display.setMetricsResults(specification, cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            final MetricsRun previous = new MetricsRun();
            final MetricsResult methods = previous.getResults(MetricLevel.METHOD);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.error()", 5.0);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.gone()", 30.0);
            display.overlayWithDiff(previous);
            ResultsUpdates.waitForShown();
            final JTable table = methodTable(display);
            final int column = metricColumn(table);

            assertSame(AllIcons.General.Error, rendered(table, rowOf(table, "A.error()"), column).getIcon());
            final ColoredTableCellRenderer gone = rendered(table, rowOf(table, "A.gone()"), column);
            assertNull(gone.getIcon());
            assertEquals("A.gone()\nCyclomatic Complexity (v(G)): Removed: before 30, no value now",
                    tooltip(table, rowOf(table, "A.gone()"), column));
            assertEquals("A.error()\nCyclomatic Complexity (v(G)): Worse by +18 (+360%): now 23, before 5."
                            + " 23 > error 20 · reference threshold", tooltip(table, rowOf(table, "A.error()"), column));
        }));
    }

    // U-06: a metric cell is read with its value and severity, and described with the explanation of the tooltip
    public void testCellsHaveAnAccessibleNameAndDescription() {
        withComplexityProfile(() -> english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            final JTable table = methodTable(display);
            final int column = metricColumn(table);

            final ColoredTableCellRenderer error = rendered(table, rowOf(table, "A.error()"), column);
            assertEquals("23, Error", error.getAccessibleContext().getAccessibleName());
            assertEquals("23 > error 20 · reference threshold", error.getAccessibleContext().getAccessibleDescription());
            final ColoredTableCellRenderer warning = rendered(table, rowOf(table, "A.warning()"), column);
            assertEquals("12, Warning", warning.getAccessibleContext().getAccessibleName());
            final ColoredTableCellRenderer ok = rendered(table, rowOf(table, "A.ok()"), column);
            assertEquals("4", ok.getAccessibleContext().getAccessibleName());
            assertEquals("OK · warning > 10, error > 20", ok.getAccessibleContext().getAccessibleDescription());
        }));
    }

    // U-05: in a comparison the tooltip and the accessible name give the current value, the previous one and the state
    public void testComparisonCellsSayTheirStateInTheTooltipAndTheAccessibleName() {
        withComplexityProfile(() -> english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            final MetricDisplaySpecification specification = new MetricDisplaySpecification();
            display.setMetricsResults(specification, cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            final MetricsRun previous = new MetricsRun();
            final MetricsResult methods = previous.getResults(MetricLevel.METHOD);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.error()", 5.0);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.warning()", 12.0);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.gone()", 30.0);
            display.overlayWithDiff(previous);
            ResultsUpdates.waitForShown();
            final JTable table = methodTable(display);
            final int column = metricColumn(table);

            final int changed = rowOf(table, "A.error()");
            assertEquals("A.error()\nCyclomatic Complexity (v(G)): Worse by +18 (+360%): now 23, before 5."
                    + " 23 > error 20 · reference threshold", tooltip(table, changed, column));
            assertEquals("Worse by +18 (+360%): now 23, before 5, Error",
                    rendered(table, changed, column).getAccessibleContext().getAccessibleName());
            final int added = rowOf(table, "A.ok()");
            assertEquals("A.ok()\nCyclomatic Complexity (v(G)): New: now 4, no value before."
                    + " OK · warning > 10, error > 20", tooltip(table, added, column));
            assertEquals("New: now 4, no value before",
                    rendered(table, added, column).getAccessibleContext().getAccessibleName());
            final int gone = rowOf(table, "A.gone()");
            assertEquals("A.gone()\nCyclomatic Complexity (v(G)): Removed: before 30, no value now",
                    tooltip(table, gone, column));
            assertEquals("Removed: before 30, no value now",
                    rendered(table, gone, column).getAccessibleContext().getAccessibleName());
            final int same = rowOf(table, "A.warning()");
            assertEquals("12, Warning", rendered(table, same, column).getAccessibleContext().getAccessibleName());
            assertFalse(tooltip(table, same, column), tooltip(table, same, column).contains("before"));
        }));
    }

    // Most cells of a comparison: their tooltip is that of the cell without it, with the value
    public void testTheTooltipOfAnUnchangedCellOfAComparisonHasItsValue() {
        withComplexityProfile(() -> english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            final JTable table = methodTable(display);
            final int column = metricColumn(table);
            final String ok = tooltip(table, rowOf(table, "A.ok()"), column);
            final String error = tooltip(table, rowOf(table, "A.error()"), column);

            display.overlayWithDiff(cyclomaticRun(23, 12, 4));
            ResultsUpdates.waitForShown();

            assertEquals("A.ok()\nCyclomatic Complexity (v(G)): 4 · OK · warning > 10, error > 20", ok);
            assertEquals(ok, tooltip(table, rowOf(table, "A.ok()"), column));
            assertEquals(error, tooltip(table, rowOf(table, "A.error()"), column));
        }));
    }

    // Element and value cells: Total in bold, Average in its format; in a comparison both values on the colour of the
    // change, which is the same for better and for worse: what got worse is in bold
    public void testCellsShowTheValuesTheTotalInBoldAndTheChangeColour() {
        english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            final JTable table = methodTable(display);
            final MetricTableModel model = (MetricTableModel) table.getModel();
            final int column = metricColumn(table);
            final int elementColumn = table.convertColumnIndexToView(model.getElementColumn());
            final ResultsFooter footer = display.getFooter(MetricLevel.METHOD);

            assertEquals("23 bg=null", look(table, rowOf(table, "A.error()"), column));
            assertEquals("A.error() bg=null", look(table, rowOf(table, "A.error()"), elementColumn));
            assertEquals("39 bold bg=null", look(footer, 0, column));
            assertEquals("Total bold bg=null", look(footer, 0, elementColumn));
            assertEquals("13.00 bg=null", look(footer, 1, column));

            final MetricsRun previous = new MetricsRun();
            final MetricsResult methods = previous.getResults(MetricLevel.METHOD);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.error()", 5.0);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.warning()", 12.0);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.gone()", 30.0);
            display.overlayWithDiff(previous);
            ResultsUpdates.waitForShown();
            final EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();

            // Room for both values of the average, which has two decimals
            table.getColumnModel().getColumn(column).setWidth(200);
            footer.getColumnModel().getColumn(column).setWidth(200);
            assertEquals("5 → 23 bold bg=" + scheme.getColor(EditorColors.MODIFIED_LINES_COLOR),
                    look(table, rowOf(table, "A.error()"), column));
            assertEquals("12 bg=null", look(table, rowOf(table, "A.warning()"), column));
            assertEquals("+4 bg=" + scheme.getColor(EditorColors.ADDED_LINES_COLOR),
                    look(table, rowOf(table, "A.ok()"), column));
            assertEquals("−30 bg=" + scheme.getColor(EditorColors.DELETED_LINES_COLOR),
                    look(table, rowOf(table, "A.gone()"), column));
            assertEquals("47 → 39 bold bg=" + scheme.getColor(EditorColors.MODIFIED_LINES_COLOR),
                    look(footer, 0, column));
            assertEquals("15.67 → 13.00 bg=" + scheme.getColor(EditorColors.MODIFIED_LINES_COLOR),
                    look(footer, 1, column));
        });
    }

    // CMP-07: a cell without room for both values keeps the current one whole, as a number cut by the edge reads as
    // another number; the tooltip has both, and a double click on the edge of the header makes room for them
    public void testACellWithoutRoomForBothValuesKeepsTheCurrentOneWhole() {
        english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            final MetricsRun previous = new MetricsRun();
            previous.getResults(MetricLevel.METHOD)
                    .postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.error()", 12345.0);
            display.overlayWithDiff(previous);
            ResultsUpdates.waitForShown();
            final ResultsTable table = (ResultsTable) methodTable(display);
            final int column = metricColumn(table);
            final int row = rowOf(table, "A.error()");
            final String whole = MetricValueFormat.format(MethodMetrics.CYCLOMATIC_COMPLEXITY, 12345.0, false)
                    + " → 23";
            final TableColumn resized = table.getColumnModel().getColumn(column);
            resized.setMinWidth(1);

            resized.setWidth(400);
            assertEquals(whole, rendered(table, row, column).toString());
            final int room = rendered(table, row, column).getPreferredSize().width
                    + table.getColumnModel().getColumnMargin();
            resized.setWidth(room);
            assertEquals(whole, rendered(table, row, column).toString());
            resized.setWidth(room - 1);
            assertEquals("… → 23", rendered(table, row, column).toString());
            assertTrue(tooltip(table, row, column), tooltip(table, row, column).contains("now 23, before "));
            resized.setWidth(20);
            assertEquals("23", rendered(table, row, column).toString());

            final int fit = table.getExpandedColumnWidth(column);
            assertEquals("the fit is over", "23", rendered(table, row, column).toString());
            resized.setWidth(fit);
            assertEquals(whole, rendered(table, row, column).toString());
        });
    }

    // MTR-48: new and removed cells differ by a marker, not only by colour, and their text is readable on it
    public void testNewAndRemovedCellsHaveAMarkerAndReadableText() {
        english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            final MetricsRun previous = new MetricsRun();
            final MetricsResult methods = previous.getResults(MetricLevel.METHOD);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.error()", 5.0);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.gone()", 30.0);
            display.overlayWithDiff(previous);
            ResultsUpdates.waitForShown();
            final JTable table = methodTable(display);
            final int column = metricColumn(table);

            for (String[] expected : new String[][]{{"A.ok()", "+4"}, {"A.gone()", "\u221230"}}) {
                final ColoredTableCellRenderer renderer = rendered(table, rowOf(table, expected[0]), column);
                assertEquals(expected[1], renderer.toString());
                final SimpleTextAttributes attributes = firstAttributes(renderer);
                assertNotNull(attributes.getBgColor());
                assertNotNull(attributes.getFgColor());
                assertTrue(MetricCellRenderer.contrast(attributes.getFgColor(), attributes.getBgColor()) >= 4.5);
            }
            assertFalse(rendered(table, rowOf(table, "A.error()"), column).toString().startsWith("+"));
        });
    }

    // MTR-114: the colour of a change is painted over the whole cell, though the renderer is not opaque, and not on a
    // selected one
    public void testTheColourOfAChangeIsPaintedOverTheWholeCell() {
        english(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
            ResultsUpdates.waitForShown();
            final MetricsRun previous = new MetricsRun();
            final MetricsResult methods = previous.getResults(MetricLevel.METHOD);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.error()", 5.0);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.warning()", 12.0);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.gone()", 30.0);
            display.overlayWithDiff(previous);
            ResultsUpdates.waitForShown();
            final JTable table = methodTable(display);
            final int column = metricColumn(table);
            final EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();

            assertEquals(scheme.getColor(EditorColors.MODIFIED_LINES_COLOR),
                    corner(table, rowOf(table, "A.error()"), column, false));
            assertEquals(scheme.getColor(EditorColors.ADDED_LINES_COLOR),
                    corner(table, rowOf(table, "A.ok()"), column, false));
            assertEquals(scheme.getColor(EditorColors.DELETED_LINES_COLOR),
                    corner(table, rowOf(table, "A.gone()"), column, false));
            assertEquals(scheme.getColor(EditorColors.MODIFIED_LINES_COLOR),
                    corner(display.getFooter(MetricLevel.METHOD), 0, column, false));
            assertEquals(new Color(table.getBackground().getRGB()),
                    corner(table, rowOf(table, "A.warning()"), column, false));
            assertFalse(scheme.getColor(EditorColors.MODIFIED_LINES_COLOR)
                    .equals(corner(table, rowOf(table, "A.error()"), column, true)));
        });
    }

    // What the renderer paints at the top left corner of a cell, away from its text, on a paper it must cover
    private static final Color PAPER = new Color(0x123456);

    private static Color corner(JTable table, int row, int column, boolean selected) {
        final Rectangle cell = table.getCellRect(row, column, false);
        final JComponent renderer = (JComponent) table.getCellRenderer(row, column)
                .getTableCellRendererComponent(table, table.getValueAt(row, column), selected, false, row, column);
        renderer.setBounds(0, 0, cell.width, cell.height);
        final BufferedImage image = new BufferedImage(cell.width, cell.height, BufferedImage.TYPE_INT_RGB);
        final Graphics2D g = image.createGraphics();
        try {
            g.setColor(PAPER);
            g.fillRect(0, 0, cell.width, cell.height);
            renderer.paint(g);
        } finally {
            g.dispose();
        }
        return new Color(image.getRGB(1, 1));
    }

    public void testTheTextColourIsReadableOnAnyBackground() {
        for (Color background : new Color[]{Color.WHITE, Color.BLACK, new Color(0x808080), new Color(0x2E7D32),
                new Color(0xC62828), new Color(0xE8F5E9), new Color(0x1B3A1B), new Color(0x777777)}) {
            assertTrue(background.toString(),
                    MetricCellRenderer.contrast(MetricCellRenderer.readableOn(background), background) >= 4.5);
        }
    }

    private static SimpleTextAttributes firstAttributes(ColoredTableCellRenderer renderer) {
        final SimpleColoredComponent.ColoredIterator it = renderer.iterator();
        it.next();
        return it.getTextAttributes();
    }

    public void testTooltipsFollowTheLanguageAfterUpdate() {
        withComplexityProfile(() -> {
            final MetricsDisplay display = new MetricsDisplay(getProject());
            final MetricDisplaySpecification specification = new MetricDisplaySpecification();
            english(() -> {
                display.setMetricsResults(specification, cyclomaticRun(23, 12, 4), selectedProfile());
                ResultsUpdates.waitForShown();
            });
            spanish(() -> {
                display.updateMetricsResults(cyclomaticRun(23, 12, 4));
                ResultsUpdates.waitForShown();
                final JTable table = methodTable(display);
                final int column = metricColumn(table);
                assertEquals("A.error()\nComplejidad ciclomática (v(G)): 23 > error 20 · umbral de referencia",
                        tooltip(table, rowOf(table, "A.error()"), column));
                final JComponent header = (JComponent) table.getColumnModel().getColumn(column).getHeaderRenderer()
                        .getTableCellRendererComponent(table, table.getColumnName(column), false, false, -1, column);
                assertTrue(header.getToolTipText(),
                        header.getToolTipText().contains("Más alto es peor · Aviso &gt; 10"));
            });
        });
    }
}
