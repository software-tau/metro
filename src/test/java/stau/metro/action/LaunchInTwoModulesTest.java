package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.ExtraModulesDescriptor;
import stau.metro.testutil.FakeChangedFilesProvider;
import stau.metro.ui.results.MetricsView;
import stau.metro.ui.results.ResultsToolWindow;
import stau.metro.ui.results.ResultsUpdates;

import java.util.ArrayList;
import java.util.List;

/// Calculate Metrics over part of a project where another module has a class, an interface and a method of the same
/// name: the run has the keys that the acceptances of the project have, before anyone gets it.
public class LaunchInTwoModulesTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String LIB = "lib";
    private static final String APP = LightProjectDescriptor.TEST_MODULE_NAME;
    private static final LightProjectDescriptor TWO_MODULES = new ExtraModulesDescriptor(LIB);

    private VirtualFile libSrc;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return TWO_MODULES;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ResultsToolWindow.register(getProject());
        libSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + LIB + "_src");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID).getContentManager()
                    .removeAllContents(true);
            LastCalculation.getInstance(getProject()).clear();
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
            ExtraModulesDescriptor.deleteChildren(this, libSrc);
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    public void testTheRunHasTheKeysOfTheAcceptances() {
        final String text = "package p; public class Shop { void sell() { } interface Stock { int left(); } }";
        final VirtualFile shop = myFixture.addFileToProject("p/Shop.java", text).getVirtualFile();
        VfsTestUtil.createFile(libSrc, "p/Shop.java", text);
        ProjectBaseline.getInstance(getProject()).accept(List.of(
                new Acceptance(ClassMetrics.LINES_OF_CODE, "p.Shop [" + APP + "]", 9, null),
                new Acceptance(InterfaceMetrics.LINES_OF_CODE, "p.Shop.Stock [" + APP + "]", 9, null),
                new Acceptance(MethodMetrics.LINES_OF_CODE, "p.Shop.sell() [" + APP + "]", 9, null)));
        final MetricsProfile profile = BackgroundRun.enabledProfile("two modules", ClassMetrics.LINES_OF_CODE,
                InterfaceMetrics.LINES_OF_CODE, MethodMetrics.LINES_OF_CODE);
        final List<MetricsRun> told = new ArrayList<>();
        getProject().getMessageBus().connect(getTestRootDisposable()).subscribe(MetricsRunListener.TOPIC,
                (run, itsProfile) -> told.add(run));
        new FakeChangedFilesProvider(List.of(shop)).install(getTestRootDisposable());

        for (AnalysisScope scope : List.of(new AnalysisScope(getModule()),
                new ChangedFilesScope(getProject(), "main", null))) {
            told.clear();
            MetricsLauncher.launch(getProject(), scope, profile, false);
            PlatformTestUtil.waitWithEventsDispatching("the run did not end", () -> !told.isEmpty(), 60);
            ResultsUpdates.waitForShown();

            final MetricsRun run = told.getFirst();
            assertEquals(List.of("p.Shop [" + APP + "]"),
                    List.of(run.getResults(MetricLevel.CLASS).getMeasuredObjects()));
            assertEquals(List.of("p.Shop.Stock [" + APP + "]"),
                    List.of(run.getResults(MetricLevel.INTERFACE).getMeasuredObjects()));
            // the project accepted nothing of the method of the interface
            assertEquals(List.of("p.Shop.Stock.left()", "p.Shop.sell() [" + APP + "]"),
                    List.of(run.getResults(MetricLevel.METHOD).getMeasuredObjects()));
        }
    }
}
