package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentManager;
import stau.metro.action.LastCalculation;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.run.TimeStamp;

import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.Languages.english;

/// The filter of the design smells calculates them when the results do not have the metrics that tell them.
public class FindDesignSmellsTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ResultsToolWindow.register(getProject());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            contents().removeAllContents(true);
            LastCalculation.getInstance(getProject()).clear();
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    private ContentManager contents() {
        return ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID)
                .getContentManager();
    }

    private static AnAction onlyChoice(MetricsView view) {
        final AnAction[] items = view.getMetricsDisplay().getSummaryPanel().filters().smellLink().choiceActions()
                .getChildActionsOrStubs();
        assertEquals(1, items.length);
        return items[0];
    }

    // In another tab, over the same scope, and the profile chosen for the next calculations is still the one it was
    public void testItCalculatesThemOverTheSameScopeWithoutSelectingTheirProfile() {
        myFixture.addClass("package p; public class Shop { int sell(int a) { return a > 0 ? a : -a; } }");
        final MetricsProfileRepository profiles = MetricsProfileRepository.getInstance();
        final MetricsProfile selected = profiles.getSelectedProfile();
        final AnalysisScope scope = new AnalysisScope(getModule());
        final MetricsRun quick = new MetricsRun();
        quick.setProfileName(selected.getName());
        quick.setTimestamp(new TimeStamp());
        quick.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.sell(int)", 25);
        final List<MetricsProfile> told = new ArrayList<>();
        getProject().getMessageBus().connect(getTestRootDisposable()).subscribe(MetricsRunListener.TOPIC,
                (run, profile) -> told.add(profile));

        english(() -> {
            final MetricsView view = new MetricsView(getProject());
            view.show(quick, selected, scope, false);
            ResultsUpdates.waitForShown();
            final AnAction find = onlyChoice(view);
            assertEquals("Find Design Smells...", find.getTemplatePresentation().getText());

            find.actionPerformed(TestActionEvent.createTestEvent(find));
            PlatformTestUtil.waitWithEventsDispatching("the run did not end", () -> !told.isEmpty(), 60);
            ResultsUpdates.waitForShown();
        });

        assertEquals("Design smells", told.getFirst().getName());
        assertSame(selected, profiles.getSelectedProfile());
        assertEquals(2, contents().getContentCount());
        final Content opened = contents().getContent(1);
        assertNotNull(opened);
        final MetricsView smells = opened.getUserData(MetricsView.VIEW);
        assertNotNull(smells);
        assertSame(scope, smells.getCurrentScope());
        final ChoiceLink<?> link = smells.getMetricsDisplay().getSummaryPanel().filters().smellLink();
        assertEquals("measured, whether there are some or not", 0,
                link.choiceActions().getChildActionsOrStubs().length);
    }
}
