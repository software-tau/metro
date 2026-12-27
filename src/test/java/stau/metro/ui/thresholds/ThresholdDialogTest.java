package stau.metro.ui.thresholds;

import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import stau.metro.core.Metric;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsResult;
import stau.metro.ui.UserHelp;

import javax.swing.*;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/// The filter of the metrics and "Reset All" of the threshold dialog.
public class ThresholdDialogTest extends BasePlatformTestCase {

    private static MetricInstance instance(Metric metric) {
        final MetricInstance instance = new MetricInstance(metric);
        instance.setEnabled(true);
        return instance;
    }

    private ThresholdDialog dialog(List<MetricInstance> shown, List<MetricInstance> others) {
        return new ThresholdDialog(getProject(), "mine", shown, new MetricsResult(), others);
    }

    private static List<String> shownAbbreviations(ThresholdDialog dialog) {
        final List<String> shown = new ArrayList<>();
        for (int row = 0; row < dialog.metricsModel().getRowCount(); row++) {
            shown.add(dialog.metricsModel().getMetricInstance(row).getMetric().getAbbreviation());
        }
        return shown;
    }

    public void testTheFilterKeepsTheMetricsWhoseNameOrAbbreviationHasTheWords() {
        final MetricInstance cc = instance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        final MetricInstance loc = instance(MethodMetrics.LINES_OF_CODE);
        final MetricInstance params = instance(MethodMetrics.NUM_PARAMETERS);
        final ThresholdDialog dialog = dialog(List.of(cc, loc, params), List.of());
        try {
            StauLocale.withOverride(Locale.ENGLISH, () -> {
                final ThresholdTableModel model = dialog.metricsModel();
                assertEquals(3, model.getRowCount());

                dialog.filterBy("CYCLOMATIC");
                assertEquals(List.of(cc.getMetric().getAbbreviation()), shownAbbreviations(dialog));

                dialog.filterBy("  lines   code ");
                assertEquals(List.of(loc.getMetric().getAbbreviation()), shownAbbreviations(dialog));

                dialog.filterBy(params.getMetric().getAbbreviation().toLowerCase(Locale.ROOT));
                assertTrue(shownAbbreviations(dialog).contains(params.getMetric().getAbbreviation()));

                dialog.filterBy("no such metric");
                assertEquals(0, model.getRowCount());

                dialog.filterBy("");
                assertEquals(3, model.getRowCount());
                return null;
            });
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // "Minimum" and "Maximum" read as limits, and these are values of the results
    public void testTheHeadersSayThatTheyAreTheLowestAndTheHighestValue() {
        final ThresholdTableModel model = new ThresholdTableModel(
                List.of(instance(MethodMetrics.CYCLOMATIC_COMPLEXITY)), new MetricsResult());
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("Lowest value", model.getColumnName(2));
            assertEquals("Highest value", model.getColumnName(3));
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("Valor más bajo", model.getColumnName(2));
            assertEquals("Valor más alto", model.getColumnName(3));
            return null;
        });
    }

    // At the size the dialog opens with, also with thresholds of the user
    public void testTheNamesAndTheThresholdsAreNotCut() {
        final List<MetricInstance> methods = List.of(instance(MethodMetrics.CYCLOMATIC_COMPLEXITY),
                instance(MethodMetrics.LINES_OF_CODE), instance(MethodMetrics.NUM_PARAMETERS));
        methods.get(0).setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        methods.get(0).setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(25));
        for (Locale locale : new Locale[]{Locale.ENGLISH, StauLocale.SPANISH}) {
            StauLocale.withOverride(locale, () -> {
                final ThresholdDialog dialog = dialog(methods, List.of());
                try {
                    final JBTable table = dialog.metricsTable();
                    final int width = openingWidth(table) - JBUI.scale(30);   // the scroll bar and the borders
                    table.setSize(width, table.getPreferredSize().height);
                    table.doLayout();
                    for (int row = 0; row < table.getRowCount(); row++) {
                        for (int column : new int[]{0, 4}) {
                            final int needed = table.prepareRenderer(table.getCellRenderer(row, column), row, column)
                                    .getPreferredSize().width;
                            final int given = table.getCellRect(row, column, false).width;
                            assertTrue(locale + " " + table.getValueAt(row, column) + ": " + needed + " in " + given,
                                    needed <= given);
                        }
                    }
                } finally {
                    Disposer.dispose(dialog.getDisposable());
                }
                return null;
            });
        }
    }

    // Beside thresholds that nobody has set yet, which are measured too, the names were cut: the last column is the one
    // that gives room
    public void testTheNamesAreWholeWhenThereIsNoRoomForEverything() {
        final List<MetricInstance> classes = List.of(instance(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY),
                instance(ClassMetrics.LACK_OF_COHESION_OF_METHODS));
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final ThresholdDialog dialog = dialog(classes, List.of());
            try {
                final JBTable table = dialog.metricsTable();
                table.setSize(JBUI.scale(560), table.getPreferredSize().height);
                table.doLayout();
                for (int row = 0; row < table.getRowCount(); row++) {
                    final int needed = table.prepareRenderer(table.getCellRenderer(row, 0), row, 0)
                            .getPreferredSize().width;
                    assertTrue(String.valueOf(table.getValueAt(row, 0)),
                            needed <= table.getCellRect(row, 0, false).width);
                }
            } finally {
                Disposer.dispose(dialog.getDisposable());
            }
            return null;
        });
    }

    public void testTheValuesAreAlignedAtTheRightWithTheirHeaders() {
        final ThresholdDialog dialog = dialog(List.of(instance(MethodMetrics.CYCLOMATIC_COMPLEXITY)), List.of());
        try {
            final JBTable table = dialog.metricsTable();
            for (int column = 0; column < table.getColumnCount(); column++) {
                final boolean value = column == 2 || column == 3;
                final JLabel cell = (JLabel) table.prepareRenderer(table.getCellRenderer(0, column), 0, column);
                final JLabel header = (JLabel) table.getColumnModel().getColumn(column).getHeaderRenderer()
                        .getTableCellRendererComponent(table, table.getColumnName(column), false, false, -1, column);
                assertEquals(value, cell.getHorizontalAlignment() == SwingConstants.RIGHT);
                assertEquals(value, header.getHorizontalAlignment() == SwingConstants.RIGHT);
            }
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    private static int openingWidth(JBTable table) {
        Component each = table;
        while (!(each instanceof JPanel && each.isPreferredSizeSet())) {
            each = each.getParent();
        }
        return each.getPreferredSize().width;
    }

    public void testAMetricCanBeSelectedFromOutside() {
        final MetricInstance cc = instance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        final MetricInstance loc = instance(MethodMetrics.LINES_OF_CODE);
        final ThresholdDialog dialog = dialog(List.of(cc, loc), List.of());
        try {
            assertSame(cc, dialog.shownMetric());
            dialog.selectMetric(MethodMetrics.LINES_OF_CODE);
            assertSame(loc, dialog.shownMetric());
            dialog.selectMetric(ClassMetrics.LINES_OF_CODE);
            assertSame("a metric it does not have", loc, dialog.shownMetric());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testTheHelpOfTheDialogIsThatOfThePlugin() {
        final ThresholdDialog dialog = dialog(List.of(instance(MethodMetrics.CYCLOMATIC_COMPLEXITY)), List.of());
        try {
            assertEquals(UserHelp.THRESHOLDS, dialog.getHelpId());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testTheFilterIgnoresAccents() {
        final ThresholdTableModel model = new ThresholdTableModel(
                List.of(instance(MethodMetrics.CYCLOMATIC_COMPLEXITY)), new MetricsResult());
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            model.setFilter("ciclomatica");
            assertEquals(1, model.getRowCount());
            model.setFilter("complejidad ciclomática");
            assertEquals(1, model.getRowCount());
            return null;
        });
    }

    public void testTheEditorFollowsTheMetricTheFilterLeaves() {
        final MetricInstance cc = instance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        final MetricInstance loc = instance(MethodMetrics.LINES_OF_CODE);
        final ThresholdDialog dialog = dialog(List.of(cc, loc), List.of());
        try {
            StauLocale.withOverride(Locale.ENGLISH, () -> {
                dialog.filterBy("lines");
                assertEquals(1, dialog.metricsModel().getRowCount());
                assertSame(loc, dialog.metricsModel().getMetricInstance(0));

                dialog.editor().modeBox(Side.ABOVE, ThresholdLevel.WARNING)
                        .setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
                assertTrue(loc.getThreshold(Side.ABOVE, ThresholdLevel.WARNING) instanceof ThresholdSetting.Custom);
                assertEquals(ThresholdSetting.INHERIT, cc.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));

                dialog.filterBy("");
                assertEquals(2, dialog.metricsModel().getRowCount());
                return null;
            });
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testResetAllAsksAndThenReturnsEveryThresholdOfTheProfileToTheCatalog() {
        final MetricInstance cc = instance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        cc.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        cc.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        // A metric of the profile that the table does not list is reset too, and so is one that is disabled
        final MetricInstance other = new MetricInstance(ClassMetrics.LINES_OF_CODE);
        other.setThreshold(Side.BELOW, ThresholdLevel.ERROR, new ThresholdSetting.Custom(3));
        final ThresholdDialog dialog = dialog(List.of(cc), List.of(other));
        try {
            final List<String> asked = new ArrayList<>();
            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.YES;
            }, getTestRootDisposable());

            assertTrue(dialog.resetAll());

            assertEquals(1, asked.size());
            assertTrue(asked.get(0), asked.get(0).contains("mine"));
            for (MetricInstance instance : List.of(cc, other)) {
                for (Side side : Side.values()) {
                    for (ThresholdLevel level : ThresholdLevel.values()) {
                        assertEquals(ThresholdSetting.INHERIT, instance.getThreshold(side, level));
                    }
                }
            }
            assertTrue(cc.isEnabled());
            assertFalse(other.isEnabled());
            // The editor shows the catalog values again
            assertEquals("10", dialog.editor().valueField(Side.ABOVE, ThresholdLevel.WARNING).getText());
            assertEquals(ThresholdEditorPanel.Mode.REFERENCE,
                    dialog.editor().modeBox(Side.ABOVE, ThresholdLevel.WARNING).getSelectedItem());
            assertEquals(List.of(cc, other), dialog.editedMetrics());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testResetAllChangesNothingWhenNotConfirmed() {
        final MetricInstance cc = instance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        cc.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        final ThresholdDialog dialog = dialog(List.of(cc), List.of());
        try {
            final List<String> asked = new ArrayList<>();
            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.NO;
            }, getTestRootDisposable());

            assertFalse(dialog.resetAll());

            assertEquals(1, asked.size());
            assertEquals(new ThresholdSetting.Custom(12), cc.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testTheConfirmationIsInSpanishToo() {
        final ThresholdDialog dialog = dialog(List.of(instance(MethodMetrics.CYCLOMATIC_COMPLEXITY)), List.of());
        try {
            final List<String> asked = new ArrayList<>();
            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.NO;
            }, getTestRootDisposable());

            StauLocale.withOverride(StauLocale.SPANISH, dialog::resetAll);

            assertTrue(asked.get(0), asked.get(0).startsWith("¿Restablecer todos los umbrales del perfil «mine»"));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // The table has the metrics of one tab of the results: who looks for one of the others is told where it is
    public void testItSaysWhichTabItsMetricsAreOf() {
        final MetricInstance ofMethods = instance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        final MetricInstance ofClasses = instance(ClassMetrics.COUPLING_BETWEEN_OBJECTS);
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("These are the metrics of the Methods tab. The other tabs of the results have their own.",
                    note(List.of(ofMethods), List.of(ofClasses)));
            // it has all of them
            assertNull(note(List.of(ofMethods), List.of()));
            assertNull(note(List.of(ofMethods, ofClasses), List.of()));
            return null;
        });
    }

    private String note(List<MetricInstance> shown, List<MetricInstance> others) {
        final ThresholdDialog dialog = dialog(shown, others);
        try {
            return dialog.levelNote();
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }
}
