package stau.metro.ui.results;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.SimpleColoredComponent;
import com.intellij.ui.SimpleTextAttributes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.Tooltips;

import javax.swing.*;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.HashSet;
import java.util.Set;

public abstract class MetricsDisplayTestCase extends BasePlatformTestCase {

    // The profile the results are shown with
    static MetricsProfile selectedProfile() {
        return MetricsProfileRepository.getInstance().getSelectedProfile();
    }

    static final String METHOD = "A.m()";

    static MetricsRun methodRun() {
        final MetricsRun run = new MetricsRun();
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.LINES_OF_CODE, METHOD, 3.0);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, METHOD, 1.0);
        return run;
    }

    static MetricsRun methodAndClassRun() {
        final MetricsRun run = new MetricsRun();
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, METHOD, 1.0);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 0.5);
        return run;
    }

    // v(G) (Complexity) in error; LOC (Size) without thresholds; Jm (Documentation) in the Class tab
    static MetricsRun aspectsRun() {
        final MetricsRun run = new MetricsRun();
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, METHOD, 25.0);
        methods.postValue(MethodMetrics.LINES_OF_CODE, METHOD, 3.0);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 0.5);
        return run;
    }

    // More methods than a table sorts and filters at once, in the EDT: a table of them works its rows out off it. Half
    // of them are in classes named Parser*, half in classes named Writer*
    static MetricsRun largeMethodRun() {
        final MetricsRun run = new MetricsRun();
        postLargeMethods(run.getResults(MetricLevel.METHOD));
        return run;
    }

    private static void postLargeMethods(MetricsResult methods) {
        for (int i = 0; i < 2_500; i++) {
            final String method = (i % 2 == 0 ? "Parser" : "Writer") + i / 100 + ".m" + i + "()";
            methods.postValue(MethodMetrics.LINES_OF_CODE, method, (i * 37) % 200);
            methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, method, (i * 13) % 30);
        }
    }

    /// The methods of [#largeMethodRun()], which keep the elements whose name or values are read in the EDT, as
    /// filtering or sorting their rows reads every one of them
    static final class EdtReads extends MetricsResult {
        final Set<String> read = new HashSet<>();

        EdtReads() {
            postLargeMethods(this);
        }

        @Override
        public Object getOriginalForMeasuredObject(String measuredObject) {
            readIfInEdt(measuredObject);
            return super.getOriginalForMeasuredObject(measuredObject);
        }

        @Override
        public Double getValueForMetric(Metric metric, String measured) {
            readIfInEdt(measured);
            return super.getValueForMetric(metric, measured);
        }

        private void readIfInEdt(String element) {
            if (ApplicationManager.getApplication().isDispatchThread()) {
                read.add(element);
            }
        }
    }

    /// A run of [#largeMethodRun()] whose methods are [EdtReads]
    static final class LargeRunReadInEdt extends MetricsRun {
        final EdtReads methods = new EdtReads();

        @Override
        public MetricsResult getResults(@NotNull MetricLevel level) {
            return level == MetricLevel.METHOD ? methods : super.getResults(level);
        }
    }

    static int tabOf(MetricsDisplay display, MetricLevel level) {
        return display.getTabbedPane().indexOfComponent(display.tabOf(level));
    }

    static JTable methodTable(MetricsDisplay display) {
        final JTabbedPane tabs = display.getTabbedPane();
        assertEquals(2, tabs.getTabCount());   // Summary and Method metrics
        return display.getTable(MetricLevel.METHOD);
    }

    static MetricsRun cyclomaticRun(double error, double warning, double ok) {
        final MetricsRun run = new MetricsRun();
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        final MetricDefinition metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        methods.postValue(metric, "A.error()", error);
        methods.postValue(metric, "A.warning()", warning);
        methods.postValue(metric, "A.ok()", ok);
        return run;
    }

    static int rowOf(JTable table, String element) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        for (int row = 0; row < model.getRowCount(); row++) {
            if (element.equals(model.getValueAt(row, model.getElementColumn()))) {
                return row;
            }
        }
        throw new AssertionError("No row for " + element);
    }

    static ColoredTableCellRenderer rendered(JTable table, int row, int column) {
        return (ColoredTableCellRenderer) table.getCellRenderer(row, column)
                .getTableCellRendererComponent(table, table.getValueAt(row, column), false, false, row, column);
    }

    // As the user reads it
    static @Nullable String tooltip(JTable table, int row, int column) {
        final Rectangle cell = table.getCellRect(row, column, true);
        return Tooltips.shown(table.getToolTipText(new MouseEvent(table, MouseEvent.MOUSE_MOVED,
                System.currentTimeMillis(), 0, cell.x + cell.width / 2, cell.y + cell.height / 2, 0, false)));
    }

    // The text of a rendered cell, whether it is bold and its background
    static String look(JTable table, int row, int column) {
        final ColoredTableCellRenderer renderer = rendered(table, row, column);
        final StringBuilder look = new StringBuilder(renderer.toString());
        for (SimpleColoredComponent.ColoredIterator it = renderer.iterator(); it.hasNext(); ) {
            it.next();
            final SimpleTextAttributes attributes = it.getTextAttributes();
            look.append((attributes.getStyle() & SimpleTextAttributes.STYLE_BOLD) != 0 ? " bold" : "")
                    .append(" bg=").append(attributes.getBgColor());
        }
        return look.toString();
    }
}
