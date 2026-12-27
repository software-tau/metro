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
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.help.ShownExplanation;

import javax.swing.JPanel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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

    public void testTheItemOfACell() {
        final PsiFile file = myFixture.configureByText("A.java", CODE);
        final MetricsRun run = new MetricsRun();
        run.record(CYCLOMATIC, MetricBreakdownTest.named(file, "f"), 2);
        final var results = run.getResults(MetricLevel.METHOD);
        final String row = results.getMeasuredObjects()[0];
        Languages.english(() -> {
            assertEquals(List.of(), BreakdownItems.ofCell(getProject(), results, row, LINES, MetricInstance::new));
            assertEquals("without a value", List.of(),
                    BreakdownItems.ofCell(getProject(), results, row, COGNITIVE, MetricInstance::new));

            final AnAction item = assertOneElement(
                    BreakdownItems.ofCell(getProject(), results, row, CYCLOMATIC, MetricInstance::new));

            assertEquals("Show What Adds Up", textOf(item));
            assertEquals(new ShownBreakdown("Cyclomatic Complexity 2", "A.f(int)", List.of(
                    "+1, f(int a), every method starts at 1 · line 2",
                    "+1, a > 0 ? 1 : 2, ?: operator · line 3")), breakdownOf(item));
            final ShownExplanation help = ShownBreakdown.about(
                    () -> item.actionPerformed(eventOf(item)));
            assertNotNull("no help was opened", help);
            assertTrue(help.text(), help.text().contains("A.f(int)"));
        });
    }

    private static Crossing crossing(Metric metric, double value) {
        return new Crossing(metric, value,
                new Limit(Side.ABOVE, ThresholdLevel.WARNING, 1, Source.REFERENCE), Severity.WARNING, value);
    }

    private List<AnAction> itemsOf(PsiFile file, List<Crossing> about, Crossing... crossings) {
        return BreakdownItems.ofHotSpot(new HotSpot(MetricLevel.METHOD, "A.f(int)", List.of(crossings), Change.NONE),
                () -> MetricBreakdownTest.named(file, "f"), about::add);
    }

    public void testTheItemsOfAHotSpot() {
        final PsiFile file = myFixture.configureByText("A.java", CODE);
        final List<Crossing> about = new ArrayList<>();
        Languages.english(() -> {
            assertEquals(List.of(), itemsOf(file, about, crossing(LINES, 3)));

            final AnAction one = assertOneElement(itemsOf(file, about, crossing(LINES, 3), crossing(CYCLOMATIC, 2)));
            assertEquals("Show What Adds Up to Cyclomatic Complexity", textOf(one));
            assertEquals("Cyclomatic Complexity 2", breakdownOf(one).title());

            final DefaultActionGroup several = (DefaultActionGroup) assertOneElement(
                    itemsOf(file, about, crossing(CYCLOMATIC, 2), crossing(COGNITIVE, 1)));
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
