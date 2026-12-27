package stau.metro.ui.results;

import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.psi.PsiJavaFile;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.Languages;

import java.awt.datatransfer.DataFlavor;
import java.util.List;

/// Copy as AI Prompt, in the menu of a hot spot of the Summary.
public class CopyPromptActionTest extends LightJavaCodeInsightFixtureTestCase {

    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric COGNITIVE = MethodMetrics.COGNITIVE_COMPLEXITY;
    private static final Metric CBO = ClassMetrics.COUPLING_BETWEEN_OBJECTS;
    private static final String SELL = "p.Shop.sell(int)";

    private final MetricsProfile profile = new MetricsProfile("Prompt", List.of(new MetricInstance(CC),
            new MetricInstance(COGNITIVE), new MetricInstance(CBO)));
    private PsiJavaFile file;
    private MetricsRun run;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        file = (PsiJavaFile) myFixture.addFileToProject("p/Shop.java",
                "package p;\n\npublic class Shop {\n    int sell(int a) {\n        return a;\n    }\n}\n");
        run = new MetricsRun();
        run.setStartedAt(System.nanoTime());
        run.record(CC, file.getClasses()[0].getMethods()[0], 25);
        run.record(COGNITIVE, file.getClasses()[0].getMethods()[0], 30);
        run.record(CBO, file.getClasses()[0], 40);
        run.setOrigin("Prompt", null);
    }

    private HotSpot hotSpot(MetricLevel level, Acceptances acceptances, boolean showAccepted) {
        return HotSpotFinder.find(run, null, profile, acceptances, showAccepted).hotSpots().stream()
                .filter(each -> each.level() == level).findFirst().orElseThrow();
    }

    private String copied(HotSpot hotSpot) {
        return Languages.english(() -> {
            final CopyPromptAction action = CopyPromptAction.of(getProject(), run, profile, hotSpot).getFirst();
            assertEquals("Copy as AI Prompt", action.getTemplateText());
            action.actionPerformed(TestActionEvent.createTestEvent(action));
            NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
            return CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);
        });
    }

    public void testTheValuesOfTheRunWithTheCodeOfNow() {
        final String prompt = copied(hotSpot(MetricLevel.METHOD, Acceptances.NONE, false));
        assertTrue(prompt, prompt.startsWith("Refactor the method `" + SELL + "` to bring the values below within "
                + "their thresholds, without changing what it does.\n\nIt is in `p/Shop.java`, lines 4 to 6.\n\n"));
        assertTrue(prompt, prompt.contains("- Cyclomatic Complexity: 25 (warning > 10, error > 20)."));
        assertTrue(prompt, prompt.contains("- Cognitive Complexity: 30 (warning > 15, error > 25)."));
        assertTrue(prompt, prompt.contains("```java\nint sell(int a) {\n    return a;\n}\n```"));
        assertFalse(prompt, prompt.contains("has changed since"));
    }

    // The tools of the MCP server measure a file, and the coupling takes the whole project
    public void testAMetricOfTheWholeProjectIsAskedToTheUser() {
        final String prompt = copied(hotSpot(MetricLevel.CLASS, Acceptances.NONE, false));
        assertTrue(prompt, prompt.contains("Refactor the class `p.Shop`"));
        assertTrue(prompt, prompt.endsWith("ask me for the new values of Coupling Between Objects: Stau Metro "
                + "calculates them.\n"));
    }

    public void testItSaysThatTheFileHasChanged() throws Exception {
        final HotSpot hotSpot = hotSpot(MetricLevel.METHOD, Acceptances.NONE, false);
        WriteAction.runAndWait(() -> file.getVirtualFile().setBinaryContent(
                file.getText().getBytes(file.getVirtualFile().getCharset()), -1,
                System.currentTimeMillis() + 60_000));
        final String prompt = copied(hotSpot);
        assertTrue(prompt, prompt.contains("The file has changed since these values were measured"));
    }

    public void testTheAcceptedValuesAreAskedForOnlyWhenThereAreNoOthers() {
        final Acceptance cyclomatic = new Acceptance(CC, SELL, 25, null);
        final Acceptance cognitive = new Acceptance(COGNITIVE, SELL, 30, null);
        final String one = copied(hotSpot(MetricLevel.METHOD, Acceptances.of(List.of(cyclomatic)), true));
        assertFalse(one, one.contains("Cyclomatic"));
        assertTrue(one, one.contains("- Cognitive Complexity: 30 "));
        final String all = copied(hotSpot(MetricLevel.METHOD, Acceptances.of(List.of(cyclomatic, cognitive)), true));
        assertTrue(all, all.contains("- Cyclomatic Complexity: 25 ") && all.contains("- Cognitive Complexity: 30 "));
    }

    public void testItIsNotThereWithoutCode() {
        final HotSpot method = hotSpot(MetricLevel.METHOD, Acceptances.NONE, false);
        assertEmpty("a run read from a snapshot",
                CopyPromptAction.of(getProject(), new MetricsRun(), profile, method));
        assertEmpty("a package", CopyPromptAction.of(getProject(), run, profile,
                new HotSpot(MetricLevel.PACKAGE, "p", method.crossings(), method.change())));
    }
}
