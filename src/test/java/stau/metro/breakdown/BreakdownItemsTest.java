package stau.metro.breakdown;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.TestActionEvent;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;

import javax.swing.JPanel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/// The Show What Adds Up items of the results ([BreakdownItems]): which menus have them, and that they open the
/// breakdown of the element of the row.
public class BreakdownItemsTest extends MetricTestCase {

    private static final Metric CYCLOMATIC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric COGNITIVE = MethodMetrics.COGNITIVE_COMPLEXITY;
    private static final Metric LINES = MethodMetrics.LINES_OF_CODE;

    private static final String CODE = "class A {\n    int f(int a) {\n        return a > 0 ? 1 : 2;\n    }\n}\n";

    // From the menu of some component, next to which the popup opens
    private AnActionEvent eventOf(AnAction item) {
        return TestActionEvent.createTestEvent(item, SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, getProject())
                .add(PlatformCoreDataKeys.CONTEXT_COMPONENT, new JPanel()).build());
    }

    private @NotNull ShownBreakdown breakdownOf(AnAction item) {
        final ShownBreakdown shown =
                ShownBreakdown.of(() -> item.actionPerformed(eventOf(item)));
        assertNotNull("no breakdown was opened", shown);
        return shown;
    }

    private static String textOf(AnAction item) {
        return item.getTemplatePresentation().getText();
    }

    private AnAction itemOf(MetricsRun run, Metric metric, List<ValueDetail> about) {
        final List<AnAction> items = BreakdownItems.ofCell(BreakdownRequest.ofRow(run, metric, "A.f(int)", about::add));
        return items.isEmpty() ? null : assertOneElement(items);
    }

    private MetricsRun runOf(PsiFile file, double cyclomatic) {
        final MetricsRun run = new MetricsRun();
        run.record(CYCLOMATIC, MetricBreakdownTest.named(file, "f"), cyclomatic);
        run.record(LINES, MetricBreakdownTest.named(file, "f"), 3);
        return run;
    }

    public void testTheItemOfACell() {
        final PsiFile file = myFixture.configureByText("A.java", CODE);
        final MetricsRun run = runOf(file, 2);
        final List<ValueDetail> about = new ArrayList<>();
        Languages.english(() -> {
            assertNull(itemOf(run, LINES, about));
            assertNull("without a value", itemOf(run, COGNITIVE, about));
            assertNull("nothing adds up to 0", itemOf(runOf(file, 0), CYCLOMATIC, about));

            final AnAction item = itemOf(run, CYCLOMATIC, about);

            assertEquals("Show What Adds Up", textOf(item));
            assertEquals(new ShownBreakdown("Cyclomatic Complexity 2", "A.f(int)", List.of(
                    "+1, f(int a), every method starts at 1 · line 2",
                    "+1, a > 0 ? 1 : 2, ?: operator · line 3")), breakdownOf(item));
            assertNull(ShownBreakdown.about(() -> item.actionPerformed(eventOf(item))));
            assertEquals("A.f(int)", assertOneElement(about).name());
        });
    }

    // A snapshot has the values and not the code
    public void testResultsWithoutTheirCodeHaveNoItems() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "A.f(int)", 2);
        assertNull(itemOf(run, CYCLOMATIC, new ArrayList<>()));
    }

    private static List<AnAction> itemsOf(MetricsRun run, List<ValueDetail> about, Metric... metrics) {
        return BreakdownItems.ofHotSpot(Arrays.stream(metrics)
                .map(metric -> BreakdownRequest.ofRow(run, metric, "A.f(int)", about::add))
                .filter(Objects::nonNull).toList());
    }

    public void testTheItemsOfAHotSpot() {
        final PsiFile file = myFixture.configureByText("A.java", CODE);
        final MetricsRun run = runOf(file, 2);
        run.record(COGNITIVE, MetricBreakdownTest.named(file, "f"), 1);
        final List<ValueDetail> about = new ArrayList<>();
        Languages.english(() -> {
            assertEquals(List.of(), itemsOf(run, about, LINES));

            final AnAction one = assertOneElement(itemsOf(run, about, LINES, CYCLOMATIC));
            assertEquals("Show What Adds Up to Cyclomatic Complexity", textOf(one));
            assertEquals("Cyclomatic Complexity 2", breakdownOf(one).title());

            final DefaultActionGroup several =
                    (DefaultActionGroup) assertOneElement(itemsOf(run, about, CYCLOMATIC, COGNITIVE));
            assertTrue(several.isPopup());
            assertEquals("Show What Adds Up", textOf(several));
            final AnAction[] items = several.getChildActionsOrStubs();
            assertEquals(List.of("Cyclomatic Complexity", "Cognitive Complexity"),
                    Arrays.stream(items).map(BreakdownItemsTest::textOf).toList());
            assertEquals("Cognitive Complexity 1", breakdownOf(items[1]).title());
            assertEquals(List.of(), about);
            assertNull(ShownBreakdown.about(() -> items[1].actionPerformed(eventOf(items[1]))));
            assertEquals(COGNITIVE, assertOneElement(about).metric());
        });
    }
}
