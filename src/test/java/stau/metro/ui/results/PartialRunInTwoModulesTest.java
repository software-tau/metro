package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.util.ProgressWindow;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.util.messages.MessageBusConnection;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.BaselineListener;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.export.CsvOptions;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.HotSpot;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.run.RunHistory;
import stau.metro.run.TimeStamp;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.ExtraModulesDescriptor;
import stau.metro.testutil.FakeChangedFilesProvider;

import java.awt.Point;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static stau.metro.testutil.Languages.english;

/// The runs of part of a project where two modules declare a class, an interface and their methods with the same names:
/// what the project accepted applies to them, what is accepted in them applies to a run of the project, and they are
/// compared with a run of the project element by element.
public class PartialRunInTwoModulesTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String LIB = "lib";
    private static final String APP = LightProjectDescriptor.TEST_MODULE_NAME;
    private static final LightProjectDescriptor TWO_MODULES = new ExtraModulesDescriptor(LIB);

    private static final Map<MetricLevel, Metric> LINES = Map.of(
            MetricLevel.METHOD, MethodMetrics.LINES_OF_CODE,
            MetricLevel.CLASS, ClassMetrics.LINES_OF_CODE,
            MetricLevel.INTERFACE, InterfaceMetrics.LINES_OF_CODE);

    // beyond 2 lines: the class, its method and the interface, whose method has one line
    private static final String SHOP = """
            package p;
            public class Shop {
                void sell(int amount) {
                    int left = amount;
                }
            }
            """;
    private static final String STOCK = """
            package p;
            public interface Stock {
                int left();
            }
            """;
    // the ones of the other module, longer
    private static final String LIB_SHOP = """
            package p;
            public class Shop {
                void sell(int amount) {
                    int left = amount;
                    int sold = amount;
                }
                void onlyInLib() {
                    int left = 0;
                }
            }
            """;
    private static final String LIB_STOCK = """
            package p;
            public interface Stock {
                int left();
                int sold();
            }
            """;

    private static final List<String> PLAIN = List.of("p.Shop", "p.Shop.sell(int)", "p.Stock");

    private MetricsProfile profile;
    private VirtualFile libSrc;
    private VirtualFile appTests;
    private VirtualFile shop;
    private VirtualFile stock;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return TWO_MODULES;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ResultsToolWindow.register(getProject());
        libSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + LIB + "_src");
        profile = BackgroundRun.enabledProfile("two modules", List.copyOf(LINES.values()));
        for (MetricInstance instance : profile.getMetricInstances()) {
            instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(2));
            instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(100));
        }
        shop = myFixture.addFileToProject("p/Shop.java", SHOP).getVirtualFile();
        stock = myFixture.addFileToProject("p/Stock.java", STOCK).getVirtualFile();
        VfsTestUtil.createFile(libSrc, "p/Shop.java", LIB_SHOP);
        VfsTestUtil.createFile(libSrc, "p/Stock.java", LIB_STOCK);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            TestDialogManager.setTestInputDialog(null);
            ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID).getContentManager()
                    .removeAllContents(true);
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
            if (appTests != null) {
                PsiTestUtil.removeSourceRoot(getModule(), appTests);
            }
            ExtraModulesDescriptor.deleteChildren(this, libSrc);
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    private MetricsRun calculate(AnalysisScope scope) {
        final MetricsRun run = BackgroundRun.calculate(getProject(), scope, profile, 60_000);
        run.setOrigin(profile, scope);
        return run;
    }

    private MetricsRun wholeRun() {
        return calculate(new AnalysisScope(getProject()));
    }

    private AnalysisScope app() {
        return new AnalysisScope(getModule());
    }

    // The files changed since a reference: those of the test module
    private AnalysisScope changed(VirtualFile... files) {
        new FakeChangedFilesProvider(List.of(files)).install(getTestRootDisposable());
        return new ChangedFilesScope(getProject(), "main", null);
    }

    private MetricsView show(MetricsRun run, AnalysisScope scope) {
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, scope, false);
        ResultsUpdates.waitForShown();
        return view;
    }

    private static List<HotSpot> hotSpots(MetricsView view) {
        final SummaryPanel summary = view.getMetricsDisplay().getSummaryPanel();
        return summary.messageText() != null ? List.of()
                : ((HotSpotTableModel) summary.hotSpotTable().getModel()).hotSpotsInOrder();
    }

    private static List<String> elements(MetricsView view) {
        return hotSpots(view).stream().map(HotSpot::element).sorted().toList();
    }

    private static List<String> keys(MetricsRun run) {
        final TreeSet<String> keys = new TreeSet<>();
        LINES.keySet().forEach(level -> keys.addAll(List.of(run.getResults(level).getMeasuredObjects())));
        keys.remove("p.Stock.left()");
        keys.remove("p.Stock.left() [" + APP + "]");
        return List.copyOf(keys);
    }

    private static List<String> in(String module, List<String> plain) {
        return plain.stream().map(key -> key + " [" + module + "]").toList();
    }

    private List<Acceptance> accepted() {
        return ProjectBaseline.acceptancesOf(getProject()).all();
    }

    private List<String> acceptedElements() {
        return accepted().stream().map(Acceptance::element).toList();
    }

    // Accepts the values of the elements of a module in a run of the project
    private void acceptAll(MetricsRun run, String module) {
        final List<Acceptance> values = new ArrayList<>();
        LINES.forEach((level, metric) -> run.getResults(level).getValuesByElement(metric).forEach((element, value) -> {
            if (value > 2 && element.endsWith(" [" + module + "]")) {
                values.add(new Acceptance(metric, element, value, "Known"));
            }
        }));
        ProjectBaseline.getInstance(getProject()).accept(values);
        assertEquals(in(module, PLAIN), acceptedElements());
    }

    private void perform(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        assertTrue(event.getPresentation().getDescription(), event.getPresentation().isEnabled());
        action.actionPerformed(event);
        ResultsUpdates.waitForShown();
    }

    private void recalculate(MetricsView view, AnAction action) {
        perform(action);
        PlatformTestUtil.waitWithEventsDispatching("the run did not end", () -> !view.isCalculating(), 60);
        ResultsUpdates.waitForShown();
    }

    private static AnAction item(DefaultActionGroup menu, String text) {
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if (text.equals(item.getTemplatePresentation().getText())) {
                return item;
            }
        }
        throw new AssertionError("No item " + text);
    }

    // The menu of the row of an element in the Summary
    private static DefaultActionGroup menuOf(MetricsView view, String element) {
        final HotSpotTable table = view.getMetricsDisplay().getSummaryPanel().hotSpotTable();
        final HotSpotTableModel model = (HotSpotTableModel) table.getModel();
        model.expandAll();
        for (int row = 0; row < model.getRowCount(); row++) {
            if (model.hotSpotAt(row) != null && model.elementAt(row).equals(element)) {
                return table.menu(row, new Point(0, 0));
            }
        }
        throw new AssertionError("No hot spot " + element + " in " + hotSpots(view));
    }

    // Accepts every hot spot of the Summary, one by one
    private void acceptEach(MetricsView view) {
        for (String element : elements(view)) {
            perform(item(menuOf(view, element), "Accept..."));
        }
    }

    // What the project accepted of the module is known in a run of it, whose rows have no namesake
    public void testARecalculationHidesWhatTheProjectAccepted() {
        acceptAll(wholeRun(), APP);
        final List<MetricsRun> told = new ArrayList<>();
        getProject().getMessageBus().connect(getTestRootDisposable()).subscribe(MetricsRunListener.TOPIC,
                (run, itsProfile) -> told.add(run));
        for (AnalysisScope scope : List.of(app(), changed(shop, stock))) {
            told.clear();
            final MetricsView view = show(calculate(scope), scope);
            assertEquals(PLAIN, keys(view.getCurrentRun()));

            recalculate(view, new UpdateMetricsViewAction(view, getProject()));

            assertEquals(List.of(), elements(view));
            assertEquals(1, told.size());
            assertEquals("the listeners and the history get the keys of the project", in(APP, PLAIN),
                    keys(told.getFirst()));
            assertSame(told.getFirst(), view.getCurrentRun());
        }
    }

    // A run that was not given those keys, as one shown while the project accepts its values, is read with the same
    // rule
    public void testAViewFollowsWhatIsAcceptedUnderTheKeysOfTheProject() {
        final MetricsView view = show(calculate(app()), app());
        assertEquals(PLAIN, elements(view));

        acceptAll(wholeRun(), APP);
        ResultsUpdates.waitForShown();

        assertEquals(List.of(), elements(view));
        view.setShowOnlyWarnings(true);
        ResultsUpdates.waitForShown();
        for (MetricLevel level : LINES.keySet()) {
            assertFalse(level.toString(), view.getMetricsDisplay().getTable(level).getModel() instanceof
                    MetricTableModel model && model.hasRows());
        }
    }

    public void testWhatTheOtherModuleAcceptedIsNotAccepted() {
        final MetricsView view = show(calculate(app()), app());

        acceptAll(wholeRun(), LIB);
        ResultsUpdates.waitForShown();

        assertEquals(PLAIN, elements(view));
    }

    public void testAcceptingInTheSummaryWritesTheKeysOfTheProject() {
        english(() -> {
            for (AnalysisScope scope : List.of(app(), changed(shop, stock))) {
                ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
                final MetricsView view = show(calculate(scope), scope);
                final MetricsRun shown = view.getCurrentRun();
                TestDialogManager.setTestInputDialog(message -> "Legacy");

                acceptEach(view);

                assertEquals(in(APP, PLAIN), acceptedElements());
                assertEquals("Legacy", accepted().getFirst().reason());
                assertEquals("the view that is open", List.of(), elements(view));
                assertSame("with the keys it had", shown, view.getCurrentRun());
                assertEquals(PLAIN, keys(shown));
                assertEquals("a run of the project", in(LIB, PLAIN), elements(show(wholeRun(),
                        new AnalysisScope(getProject()))).stream().filter(key -> key.contains(" [")).toList());
            }
        });
    }

    // SUM-10: the class and its method, of two levels, each under its key of the project
    public void testAcceptingAClassWithItsMethodsWritesTheKeysOfTheProject() {
        english(() -> {
            final MetricsView view = show(calculate(app()), app());
            TestDialogManager.setTestInputDialog(message -> "Legacy");

            perform(item(menuOf(view, "p.Shop"), "Accept with Its Methods..."));

            assertEquals(in(APP, List.of("p.Shop", "p.Shop.sell(int)")), acceptedElements());
            assertEquals(List.of("p.Stock"), elements(view));
        });
    }

    public void testAcceptingACellAndRemovingTheAcceptance() {
        english(() -> {
            final MetricsView view = show(calculate(app()), app());
            final ResultsTable table = view.getMetricsDisplay().getTable(MetricLevel.CLASS);
            final MetricTableMouseListener listener = new MetricTableMouseListener(getProject(), table,
                    new AcceptanceActions(getProject(), table::run));
            TestDialogManager.setTestInputDialog(message -> "");

            perform(item(listener.menu(rowOf(table, "p.Shop"), 0), "Accept..."));

            assertEquals(List.of("p.Shop [" + APP + "]"), acceptedElements());
            assertEquals(List.of("p.Shop.sell(int)", "p.Stock"), elements(view));

            perform(item(listener.menu(rowOf(table, "p.Shop"), 0), "Remove Acceptance"));

            assertEquals(List.of(), accepted());
            assertEquals(PLAIN, elements(view));
        });
    }

    private static int rowOf(ResultsTable table, String element) {
        return ((MetricTableModel) table.getModel()).getRowOfMeasuredObject(element);
    }

    // One accepted before another module had its name is of the element all the same: accepting the value again takes
    // its place, in one change
    public void testAcceptingAgainTakesThePlaceOfTheAcceptanceOfAnotherKey() {
        english(() -> {
            final Metric lines = LINES.get(MetricLevel.CLASS);
            ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(lines, "p.Shop", 3, "Before")));
            final MetricsView view = show(calculate(app()), app());
            TestDialogManager.setTestInputDialog(message -> "Now");
            final int[] changes = {0};
            getProject().getMessageBus().connect(getTestRootDisposable()).subscribe(BaselineListener.TOPIC,
                    () -> changes[0]++);

            perform(item(menuOf(view, "p.Shop"), "Accept..."));

            assertEquals(1, changes[0]);
            assertEquals(List.of(new Acceptance(lines, "p.Shop [" + APP + "]", 5, "Now")), accepted());
        });
    }

    public void testABaselineOfAModuleWritesTheKeysOfTheProject() {
        final MetricsRun whole = wholeRun();
        final Metric lines = LINES.get(MetricLevel.CLASS);
        // an earlier value, with its reason, and one of the other module
        ProjectBaseline.getInstance(getProject()).accept(List.of(
                new Acceptance(lines, "p.Shop [" + APP + "]", 3, "Known"),
                new Acceptance(lines, "p.Shop [" + LIB + "]", 9, "Of lib")));
        final MetricsView view = show(calculate(app()), app());
        assertEquals(PLAIN, elements(view));
        // the value got worse since it was accepted
        TestDialogManager.setTestDialog(message -> Messages.OK, getTestRootDisposable());

        perform(new CreateBaselineAction(view, getProject()));

        assertEquals(List.of(), elements(view));
        final List<Acceptance> expected = new ArrayList<>();
        expected.add(new Acceptance(lines, "p.Shop [" + LIB + "]", 9, "Of lib"));
        expected.add(new Acceptance(lines, "p.Shop [" + APP + "]", 5, "Known"));
        expected.add(new Acceptance(LINES.get(MetricLevel.METHOD), "p.Shop.sell(int) [" + APP + "]", 3, null));
        expected.add(new Acceptance(LINES.get(MetricLevel.INTERFACE), "p.Stock [" + APP + "]", 3, null));
        assertEquals(expected, accepted());
        // every key is one of a run of the project
        for (Acceptance acceptance : accepted()) {
            assertTrue(acceptance.toString(), keys(whole).contains(acceptance.element()));
        }
    }

    // The rows of two source roots of the module, which the run tells apart, and the one of the other module, which it
    // did not measure
    public void testTwoNamesakesInTheRun() throws Exception {
        appTests = myFixture.getTempDirFixture().findOrCreateDir("tests");
        PsiTestUtil.addSourceRoot(getModule(), appTests, true);
        VfsTestUtil.createFile(appTests, "p/Shop.java", SHOP);
        final String main = "p.Shop [" + APP + ", src]";
        final String tests = "p.Shop [" + APP + ", tests]";
        english(() -> {
            // the class of the tests is not among the changed files, and that of lib is
            final AnalysisScope scope = changed(shop, libSrc.findFileByRelativePath("p/Shop.java"));
            final MetricsView view = show(calculate(scope), scope);
            TestDialogManager.setTestInputDialog(message -> "");

            perform(item(menuOf(view, "p.Shop [" + APP + "]"), "Accept..."));

            assertEquals(List.of(main), acceptedElements());
            assertFalse(elements(view).contains("p.Shop [" + APP + "]"));
            assertTrue(elements(view).contains("p.Shop [" + LIB + "]"));
        });
        assertTrue(keys(wholeRun()).containsAll(List.of(main, tests, "p.Shop [" + LIB + "]")));

        final MetricsView module = show(calculate(app()), app());
        assertFalse(elements(module).contains(main));
        assertTrue(elements(module).contains(tests));
    }

    // Looking for the namesakes needs the indexes: the values are accepted when indexing ends
    public void testAcceptingWhileIndexing() {
        english(() -> {
            final MetricsView view = show(calculate(app()), app());
            final AnAction accept = item(menuOf(view, "p.Shop"), "Accept...");
            final AnAction create = new CreateBaselineAction(view, getProject());
            TestDialogManager.setTestInputDialog(message -> "Later");
            final Runnable waitForBoth;
            final DumbModeTestUtils.EternalTaskShutdownToken token =
                    DumbModeTestUtils.startEternalDumbModeTask(getProject());
            try {
                perform(accept);
                assertEquals(List.of(), accepted());
                perform(create);
                assertEquals(List.of(), accepted());
                waitForBoth = ResultsUpdates.afterIndexing(getProject());
            } finally {
                DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(getProject(), token);
            }
            waitForBoth.run();

            assertEquals(in(APP, PLAIN), acceptedElements());
            assertEquals("Later", accepted().getFirst().reason());
            assertEquals(List.of(), elements(view));
        });
    }

    public void testCancellingTheSearchAcceptsNothing() {
        english(() -> {
            final MetricsView view = show(calculate(app()), app());
            TestDialogManager.setTestInputDialog(message -> "Legacy");
            for (AnAction action : List.of(item(menuOf(view, "p.Shop"), "Accept..."),
                    new CreateBaselineAction(view, getProject()))) {
                final MessageBusConnection connection =
                        ApplicationManager.getApplication().getMessageBus().connect(getTestRootDisposable());
                connection.subscribe(ProgressWindow.TOPIC, ProgressWindow::cancel);

                perform(action);

                connection.disconnect();
                assertEquals(List.of(), accepted());
            }
            assertEquals(PLAIN, elements(view));
        });
    }

    // The elements of the module are compared with their own of the project, not with those of the other module, and
    // none of them is new
    public void testAPartialRunComparedWithOneOfTheProject() {
        final MetricsRun whole = wholeRun();
        for (AnalysisScope scope : List.of(app(), changed(shop, stock))) {
            final MetricsView view = show(calculate(scope), scope);
            final MetricsRun shown = view.getCurrentRun();
            view.reloadAsDiff(whole);
            ResultsUpdates.waitForShown();

            assertEquals(PLAIN, elements(view));
            for (HotSpot hotSpot : hotSpots(view)) {
                assertEquals(hotSpot.element(), Change.NONE, hotSpot.change());
            }
            LINES.forEach((level, metric) -> {
                final MetricTableModel model =
                        (MetricTableModel) view.getMetricsDisplay().getTable(level).getModel();
                for (String element : shown.getResults(level).getMeasuredObjects()) {
                    assertEquals(element, shown.getResults(level).getValueForMetric(metric, element),
                            model.snapshotResults().getValueForMetric(metric, element));
                }
                if (scope instanceof ChangedFilesScope) {
                    // nothing of the other module is a removed row
                    assertSameElements(model.snapshotResults().getMeasuredObjects(),
                            shown.getResults(level).getMeasuredObjects());
                }
            });
            assertSame(shown, view.getCurrentRun());
            assertSame("the snapshot of the view is the one it was given", whole, view.getSnapshotRun());
        }
    }

    // The new run has the keys of what was accepted in the one before
    public void testRecalculateAndCompareAfterAccepting() {
        english(() -> {
            final MetricsView view = show(calculate(app()), app());
            TestDialogManager.setTestInputDialog(message -> "");
            acceptEach(view);

            recalculate(view, new UpdateWithDiffAction(view, getProject()));

            assertEquals(in(APP, PLAIN), keys(view.getCurrentRun()));
            assertEquals(PLAIN, keys(view.getSnapshotRun()));
            view.setShowAccepted(true);
            ResultsUpdates.waitForShown();
            assertEquals(in(APP, PLAIN), elements(view));
            for (HotSpot hotSpot : hotSpots(view)) {
                assertEquals(hotSpot.element(), Change.NONE, hotSpot.change());
            }
            view.setShowOnlyChanged(true);
            ResultsUpdates.waitForShown();
            assertEquals("no change in the Summary", List.of(), elements(view));
            for (MetricLevel level : LINES.keySet()) {
                final MetricTableModel model =
                        (MetricTableModel) view.getMetricsDisplay().getTable(level).getModel();
                assertEquals("no change at " + level, 0, model.getElementRowCount());
            }
        });
    }

    // A run of the changed files does not tell which of the two classes it measured
    public void testARunOfTheProjectComparedWithAPartialOne() {
        english(() -> {
            final MetricsRun partial = calculate(changed(shop, stock));
            final MetricsView view = show(wholeRun(), new AnalysisScope(getProject()));

            view.reloadAsDiff(partial);
            ResultsUpdates.waitForShown();

            for (HotSpot hotSpot : hotSpots(view)) {
                assertEquals(hotSpot.element(), Change.NONE, hotSpot.change());
            }
            final String summary = view.getMetricsDisplay().getSummaryPanel().globalLineText();
            assertTrue(summary, summary.contains("no longer hot spots: 0"));
            for (MetricLevel level : List.of(MetricLevel.CLASS, MetricLevel.INTERFACE)) {
                final MetricTableModel model =
                        (MetricTableModel) view.getMetricsDisplay().getTable(level).getModel();
                assertEquals("no removed row at " + level, 0, model.snapshotResults().getMeasuredObjects().length);
            }
        });
    }

    // The runs from before the element was accepted have it under its plain key, and those from after, under that of
    // the project
    public void testTheEvolutionFollowsAnElementThroughItsKeys() throws Exception {
        final Path directory = FileUtil.createTempDirectory("evolution", null, true).toPath();
        final RunHistory history = RunHistory.inDirectory(directory, () -> true, () -> 20);
        final MetricsRun before = calculate(app());
        before.setTimestamp(new TimeStamp("Fri, 4 Dec 2026 10:01:00 +01:00 [Europe/Madrid]"));
        history.save(before);
        acceptAll(wholeRun(), APP);
        final MetricsRun after = calculate(app());
        after.setTimestamp(new TimeStamp("Fri, 4 Dec 2026 10:02:00 +01:00 [Europe/Madrid]"));
        after.alignKeys(null, ProjectBaseline.acceptancesOf(getProject()));
        history.save(after);
        final MetricsRun last = calculate(app());

        for (MetricsRun shown : List.of(last, after)) {
            final String element = shown == last ? "p.Shop" : "p.Shop [" + APP + "]";
            final EvolutionData data =
                    EvolutionCollector.collect(history, shown, LINES.get(MetricLevel.CLASS), element);
            assertEquals(shown == last ? List.of(5.0, 5.0, 5.0) : List.of(5.0, 5.0),
                    data.points().stream().map(EvolutionData.Point::value).toList());
        }
    }

    public void testTheExportsReadTheAcceptancesAsTheView() throws Exception {
        acceptAll(wholeRun(), APP);
        final MetricsView view = show(calculate(app()), app());
        final File file = File.createTempFile("partial", ".sarif");
        try {
            ExportAction.Request.of(view, getProject(), ExportFormat.SARIF, ExportContent.ALL,
                    CsvOptions.DEFAULT).writeTo(file.getPath());
            final String sarif = Files.readString(file.toPath());
            assertFalse(sarif, sarif.contains("p.Shop"));
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }
}
