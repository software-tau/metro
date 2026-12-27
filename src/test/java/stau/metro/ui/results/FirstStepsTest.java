package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.ide.projectView.PresentationData;
import com.intellij.ide.projectView.ViewSettings;
import com.intellij.ide.projectView.impl.nodes.PsiFileNode;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.ide.util.treeView.PresentableNodeDescriptor;
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.ui.InplaceButton;
import com.intellij.ui.components.ActionLink;
import com.intellij.util.TimeoutUtil;
import org.jdom.Element;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.projectview.HotSpotDecorator;
import stau.metro.projectview.HotSpotMarks;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.settings.StauMetroConfig;

import javax.swing.KeyStroke;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.stream.IntStream;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// The banner above the hot spots of the first runs of a project: when it is there, what its links do, and that it ends.
public class FirstStepsTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String DONE = "stau.metro.first.steps.done";

    private StauMetroConfig config;
    private boolean savedMarks;
    private PsiJavaFile file;
    private MetricsProfile profile;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ResultsToolWindow.register(getProject());
        config = StauMetroConfig.getInstance();
        savedMarks = config.isMarkHotSpotsInProjectView();
        config.setMarkHotSpotsInProjectView(false);
        PropertiesComponent.getInstance(getProject()).unsetValue(DONE);
        final StringBuilder methods = new StringBuilder("package p; public class Big {");
        for (int i = 0; i < 70; i++) {
            methods.append(" void m").append(i).append("() {}");
        }
        file = (PsiJavaFile) myFixture.addFileToProject("p/Big.java", methods + " }");
        // v(G), with the thresholds of the catalog: warning 10, error 20
        profile = new MetricsProfile("first steps", List.of(new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY)));
        profile.getMetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId()).setEnabled(true);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID).getContentManager()
                    .removeAllContents(true);
            config.setMarkHotSpotsInProjectView(false);
            HotSpotMarks.optionChangedInOpenProjects(project -> null);
            config.setMarkHotSpotsInProjectView(savedMarks);
            PropertiesComponent.getInstance(getProject()).unsetValue(DONE);
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    // As many hot spots as asked for, the first ones the worst
    private MetricsRun run(int hotSpots) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        final PsiMethod[] methods = file.getClasses()[0].getMethods();
        for (int i = 0; i < methods.length; i++) {
            run.record(MethodMetrics.CYCLOMATIC_COMPLEXITY, methods[i], i < hotSpots ? 100 - i : 1);
        }
        return run;
    }

    private SummaryPanel show(MetricsRun run) {
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        return view.getMetricsDisplay().getSummaryPanel();
    }

    private static List<String> links(@Nullable NoticeStrip banner) {
        assertNotNull(banner);
        return banner.links().stream().map(ActionLink::getText).toList();
    }

    private static void follow(@Nullable NoticeStrip banner, String text) {
        assertNotNull(banner);
        for (ActionLink link : banner.links()) {
            if (text.equals(link.getText())) {
                assertTrue(text, link.isFocusable());
                link.doClick();
                ResultsUpdates.waitForShown();
                return;
            }
        }
        throw new AssertionError("No link " + text + " in " + links(banner));
    }

    public void testTheBannerOffersThreeStepsWhenThereAreManyHotSpots() {
        english(() -> {
            final NoticeStrip banner = show(run(FirstSteps.MANY_HOT_SPOTS)).firstStepsBanner();
            assertEquals(List.of("Show the 10 Worst", "Create Baseline", "Mark Them in the Project View"),
                    links(banner));
            assertEquals(List.of("It is normal to find many hot spots the first time. With a baseline you see only what "
                    + "is new from now on."), banner.lines());
        });
        spanish(() -> assertEquals(List.of("Mostrar los 10 peores", "Crear línea base",
                "Marcarlos en la vista Project"), links(show(run(30)).firstStepsBanner())));
    }

    public void testThereIsNoBannerWithFewHotSpotsNorForChangedFilesNorInAComparison() {
        assertNull(show(run(FirstSteps.MANY_HOT_SPOTS - 1)).firstStepsBanner());
        final MetricsRun changedFiles = run(35);
        changedFiles.setScopeKey("changed:main:project");
        assertTrue(changedFiles.isPartial());
        assertNull(show(changedFiles).firstStepsBanner());

        final MetricsView view = new MetricsView(getProject());
        view.show(run(35), profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        final SummaryPanel summary = view.getMetricsDisplay().getSummaryPanel();
        assertNotNull(summary.firstStepsBanner());
        view.reloadAsDiff(run(35));
        ResultsUpdates.waitForShown();
        assertNull(summary.firstStepsBanner());
    }

    // One value accepted is not a baseline yet: the others are still to be decided on
    public void testTheBannerStaysUntilTheProjectAcceptsMoreThanItReports() {
        final SummaryPanel summary = show(run(70));
        accept(1);
        assertNotNull(summary.firstStepsBanner());
        accept(34);
        assertNotNull(summary.firstStepsBanner());
        // 35 accepted, and the other 35 are still many
        accept(35);
        assertNull(summary.firstStepsBanner());
    }

    private void accept(int methods) {
        ProjectBaseline.getInstance(getProject()).accept(IntStream.range(0, methods).mapToObj(i -> new Acceptance(
                MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Big.m" + i + "()", 100, null)).toList());
        ResultsUpdates.waitForShown();
    }

    // To look at the worst is not to decide what to do with the others: the banner still offers the baseline
    public void testShowTheWorstLeavesTenAndTheBannerStays() {
        english(() -> {
            final SummaryPanel summary = show(run(35));
            follow(summary.firstStepsBanner(), "Show the 10 Worst");
            assertNotNull(summary.firstStepsBanner());
            assertEquals("Severity: the 10 worst", summary.filters().severityLink().getText());
            assertEquals("Shown: 10 of 35", summary.filters().shownCount().getCount().getText());
            assertNotNull("in the next results too", show(run(35)).firstStepsBanner());
        });
    }

    // Esc goes back to the editor, as in every tool window: it must not close the banner for good
    public void testTheKeyboardClosesTheBannerWithItsButtonAndNotWithEscape() {
        final SummaryPanel summary = show(run(35));
        final NoticeStrip banner = summary.firstStepsBanner();
        assertNotNull(banner);
        assertNull(banner.getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0)));
        final InplaceButton close = banner.closeButton();
        assertNotNull(close);
        assertTrue(close.isFocusable());
        close.getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0))
                .actionPerformed(new ActionEvent(close, ActionEvent.ACTION_PERFORMED, null));
        assertNull(summary.firstStepsBanner());
        assertNull(show(run(35)).firstStepsBanner());
    }

    public void testCreateBaselineAcceptsWhatTheRunHas() {
        english(() -> {
            final SummaryPanel summary = show(run(35));
            follow(summary.firstStepsBanner(), "Create Baseline");
            assertEquals(35, ProjectBaseline.getInstance(getProject()).getAcceptances().all().size());
            assertNull(summary.firstStepsBanner());
            assertFalse(summary.hasHotSpots());
            assertNull("nor in the next results", show(run(35)).firstStepsBanner());
        });
    }

    // The option goes on, and the marks are those of the results shown: there is no other run to wait for
    public void testMarkThemMarksTheRunShownAtOnce() {
        english(() -> {
            final SummaryPanel summary = show(run(35));
            show(run(32));   // the newest one, whose hot spots are marked
            follow(summary.firstStepsBanner(), "Mark Them in the Project View");
            assertTrue(config.isMarkHotSpotsInProjectView());
            assertEquals(List.of("Big.java", " 32 hot spots"), mark());
            assertEquals("there is nothing left to turn on", List.of("Show the 10 Worst", "Create Baseline"),
                    links(summary.firstStepsBanner()));
        });
    }

    // The checkbox of the settings does the same, and turning the option off takes the marks away
    public void testTheOptionOfTheSettingsMarksTheResultsShownToo() {
        english(() -> {
            show(run(35));
            config.setMarkHotSpotsInProjectView(true);
            HotSpotMarks.optionChangedInOpenProjects(MetricsView::newestRunIn);
            assertEquals(List.of("Big.java", " 35 hot spots"), mark());

            config.setMarkHotSpotsInProjectView(false);
            HotSpotMarks.optionChangedInOpenProjects(MetricsView::newestRunIn);
            assertEquals(List.of(), mark());
        });
    }

    public void testWithTheOptionOnTheBannerDoesNotOfferIt() {
        english(() -> {
            config.setMarkHotSpotsInProjectView(true);
            assertEquals(List.of("Show the 10 Worst", "Create Baseline"), links(show(run(35)).firstStepsBanner()));
        });
    }

    // What the Project view shows after the name of the file, once the marks are worked out
    private List<String> mark() {
        final PsiFileNode node = new PsiFileNode(getProject(), file, ViewSettings.DEFAULT);
        List<String> texts = List.of();
        for (int i = 0; i < 100 && texts.isEmpty(); i++) {
            NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            final PresentationData data = new PresentationData();
            data.setPresentableText("Big.java");
            new HotSpotDecorator().decorate(node, data);
            texts = data.getColoredText().stream()
                    .map(PresentableNodeDescriptor.ColoredFragment::getText).toList();
            if (!config.isMarkHotSpotsInProjectView()) {
                return texts;
            }
            TimeoutUtil.sleep(20);
        }
        return texts;
    }
}
