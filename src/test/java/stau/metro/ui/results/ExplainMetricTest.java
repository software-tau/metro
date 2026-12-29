package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.TestActionEvent;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.ui.help.ShownExplanation;

import javax.swing.JTable;
import java.awt.Point;
import java.awt.event.MouseListener;
import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// The explanation of a metric asked from the results: from a cell of a table and from a hot spot of the Summary it
/// says the value of that row, from a header it does not, and it gives the thresholds of the profile of the results.
public class ExplainMetricTest extends MetricsViewTestCase {

    private static final Metric CYCLOMATIC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric LINES = MethodMetrics.LINES_OF_CODE;

    private MetricsView view;

    // v(G) with its reference thresholds (warning 10, error 20) and LOC with one of the profile (warning 50). bad() is
    // beyond both, warn() beyond that of v(G), and half() has no v(G)
    @Override
    protected void setUp() throws Exception {
        super.setUp();
        enabledCyclomatic(profile);
        final MetricInstance lines = profile.getMetricInstance(LINES.getId());
        lines.setEnabled(true);
        lines.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(50));
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        post(run, "A.bad()", 25.0, 80.0);
        post(run, "A.warn()", 12.0, 9.0);
        post(run, "A.ok()", 1.0, 3.0);
        run.getResults(MetricLevel.METHOD).postValue(LINES, "A.half()", 4.0);
        // what adds up to a value is only offered if its code is known
        final PsiMethod[] methods = ((PsiJavaFile) myFixture.addFileToProject("A.java",
                "class A { void bad() { } void warn() { } void half() { } }")).getClasses()[0].getMethods();
        for (final PsiMethod method : methods) {
            run.getResults(MetricLevel.METHOD).setElementForMeasuredObject("A." + method.getName() + "()", method);
        }
        view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
    }

    private static void post(MetricsRun run, String method, double cyclomatic, double lines) {
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, method, cyclomatic);
        run.getResults(MetricLevel.METHOD).postValue(LINES, method, lines);
    }

    private ResultsTable table() {
        return view.getMetricsDisplay().getTable(MetricLevel.METHOD);
    }

    private MetricTableModel model() {
        return (MetricTableModel) table().getModel();
    }

    private int viewColumnOf(Metric metric) {
        return table().convertColumnIndexToView(model().columnOf(metric.getId()));
    }

    // The menu of a cell, the one a right click on it shows
    private DefaultActionGroup cellMenu(String element, Metric metric) {
        for (MouseListener listener : table().getMouseListeners()) {
            if (listener instanceof MetricTableMouseListener menus) {
                return menus.menu(model().getRowOfMeasuredObject(element), viewColumnOf(metric));
            }
        }
        throw new AssertionError("No menu of the cells");
    }

    private HotSpotTable summary() {
        return view.getMetricsDisplay().getSummaryPanel().hotSpotTable();
    }

    private DefaultActionGroup summaryMenu(String element) {
        final JTable summary = summary();
        for (int row = 0; row < summary.getRowCount(); row++) {
            if (element.equals(summary.getValueAt(row, HotSpotTableModel.ELEMENT_COLUMN))) {
                return summary().menu(row, new Point(0, 0));
            }
        }
        throw new AssertionError("No hot spot " + element);
    }

    private static List<String> texts(DefaultActionGroup menu) {
        final List<String> texts = new ArrayList<>();
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if (!(item instanceof Separator)) {
                texts.add(item.getTemplatePresentation().getText());
            }
        }
        return texts;
    }

    private static AnAction item(DefaultActionGroup menu, String text) {
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if (text.equals(item.getTemplatePresentation().getText())) {
                return item;
            }
        }
        throw new AssertionError("No item " + text + " in " + texts(menu));
    }

    private static ShownExplanation explanationOf(AnAction item) {
        final ShownExplanation shown =
                ShownExplanation.of(() -> item.actionPerformed(TestActionEvent.createTestEvent(item)));
        assertNotNull("No explanation was shown", shown);
        return shown;
    }

    public void testTheExplanationAskedFromACellSaysTheValueOfItsRow() {
        english(() -> {
            final ShownExplanation shown = explanationOf(item(cellMenu("A.bad()", LINES), "Explain This Metric"));

            assertEquals(LINES.getDisplayName(), shown.title());
            assertTrue(shown.text(), shown.text().contains("A.bad()\n80: beyond the warning threshold (> 50)"));
            // the thresholds of the profile of the results, not the reference ones
            assertTrue(shown.text(), shown.text().contains("Warning > 50 (custom threshold)"));
        });
    }

    public void testTheExplanationAskedFromACellWithinTheThresholdsSaysSo() {
        english(() -> {
            final ShownExplanation shown = explanationOf(item(cellMenu("A.ok()", CYCLOMATIC), "Explain This Metric"));

            assertTrue(shown.text(), shown.text().contains("A.ok()\n1: not beyond any threshold (warning > 10, error > 20)"));
        });
    }

    // Only for a value that has a detail, next to the help of the metric
    public void testTheMenuOfACellShowsWhatAddsUpToItsValue() {
        english(() -> {
            final List<String> items = texts(cellMenu("A.bad()", CYCLOMATIC));
            assertTrue(items.toString(), items.contains("Show What Adds Up"));
            assertTrue(items.indexOf("Show What Adds Up") < items.indexOf("Explain This Metric"));
            assertFalse(texts(cellMenu("A.bad()", LINES)).contains("Show What Adds Up"));
            assertFalse("without a value", texts(cellMenu("A.half()", CYCLOMATIC)).contains("Show What Adds Up"));
            assertFalse("without its code", texts(cellMenu("A.ok()", CYCLOMATIC)).contains("Show What Adds Up"));
        });
    }

    public void testTheExplanationAskedFromAHeaderHasNoRow() {
        english(() -> {
            table().setRowSelectionInterval(0, 0);
            final ShownExplanation shown = explanationOf(item(
                    ColumnMenu.create(getProject(), table(), viewColumnOf(LINES)), "Explain This Metric"));

            assertEquals(LINES.getDisplayName(), shown.title());
            assertTrue(shown.text(), shown.text().contains("Warning > 50 (custom threshold)"));
            assertFalse(shown.text(), shown.text().contains("A."));
        });
    }

    // The row has no value of the metric of the column: there is nothing to say of it
    public void testTheExplanationAskedFromAnEmptyCellHasNoRow() {
        english(() -> {
            final ShownExplanation shown =
                    explanationOf(item(cellMenu("A.half()", CYCLOMATIC), "Explain This Metric"));

            assertEquals(CYCLOMATIC.getDisplayName(), shown.title());
            assertFalse(shown.text(), shown.text().contains("A.half()"));
        });
    }

    public void testTheExplanationOfACellIsOfItsColumnWhereverItIsNow() {
        english(() -> {
            final AnAction explain = item(cellMenu("A.bad()", CYCLOMATIC), "Explain This Metric");
            table().moveColumn(viewColumnOf(CYCLOMATIC), viewColumnOf(LINES));

            final ShownExplanation shown = explanationOf(explain);

            assertEquals(CYCLOMATIC.getDisplayName(), shown.title());
            assertTrue(shown.text(), shown.text().contains("A.bad()\n25: beyond the error threshold (> 20)"));

            model().setColumnHidden(CYCLOMATIC.getId(), true);
            assertNull(ShownExplanation.of(() -> explain.actionPerformed(TestActionEvent.createTestEvent(explain))));
        });
    }

    // The metrics an explanation links to are shown with the thresholds of the same profile
    public void testTheTableGivesAMetricAsTheProfileOfTheResultsHasIt() {
        assertSame(profile.getMetricInstance(LINES.getId()), model().thresholdsOf(LINES));

        final Metric absent = MethodMetrics.NESTING_DEPTH;
        profile.removeMetricInstance(absent.getId());

        assertSame(absent, model().thresholdsOf(absent).getMetric());
    }

    public void testAHotSpotWithOneMetricBeyondAThresholdExplainsIt() {
        english(() -> {
            final DefaultActionGroup menu = summaryMenu("A.warn()");

            assertEquals(List.of("Jump to Source", "Show in Table", "Charts...", "Evolution...",
                    "Show What Adds Up to Cyclomatic Complexity", "Explain Cyclomatic Complexity", "Copy"), texts(menu).subList(0, 7));
            final ShownExplanation shown = explanationOf(item(menu, "Explain Cyclomatic Complexity"));
            assertEquals(CYCLOMATIC.getDisplayName(), shown.title());
            assertTrue(shown.text(), shown.text().contains("A.warn()\n12: beyond the warning threshold (> 10)"));
        });
        spanish(() -> assertEquals(List.of("Ir al código", "Mostrar en la tabla", "Gráficos...", "Evolución...",
                "Mostrar de dónde sale el valor de Complejidad ciclomática", "Explicar Complejidad ciclomática"),
                texts(summaryMenu("A.warn()")).subList(0, 6)));
    }

    public void testAHotSpotWithSeveralMetricsBeyondAThresholdExplainsEachFromASubmenu() {
        english(() -> {
            final DefaultActionGroup menu = summaryMenu("A.bad()");

            assertEquals(List.of("Jump to Source", "Show in Table", "Charts...", "Evolution...",
                    "Show What Adds Up to Cyclomatic Complexity", "Explain This Metric", "Copy"),
                    texts(menu).subList(0, 7));
            final DefaultActionGroup metrics = (DefaultActionGroup) item(menu, "Explain This Metric");
            assertTrue(metrics.isPopup());
            assertEquals(List.of("Cyclomatic Complexity", "Lines of Code"),
                    texts(metrics).stream().sorted().toList());

            final ShownExplanation shown = explanationOf(item(metrics, "Lines of Code"));
            assertEquals(LINES.getDisplayName(), shown.title());
            assertTrue(shown.text(), shown.text().contains("A.bad()\n80: beyond the warning threshold (> 50)"));
            assertTrue(shown.text(), shown.text().contains("Warning > 50 (custom threshold)"));
        });
        spanish(() -> assertEquals("Explicar esta métrica", texts(summaryMenu("A.bad()")).get(5)));
    }
}
