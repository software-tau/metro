package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.TestActionEvent;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.AcceptanceReason;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.BaselineListener;
import stau.metro.baseline.BaselineXml;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.settings.SharedFiles;
import stau.metro.testutil.ShownBalloons;
import stau.metro.testutil.Tooltips;

import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import java.awt.Point;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// MTR-89: accepting hot spots from the results, the Summary and "only warnings" hiding them, the toggle that shows
/// them, a value that gets worse coming back, and a baseline created from a run.
public class MetricsViewBaselineTest extends MetricsViewTestCase {

    private Metric cyclomatic;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final MetricInstance instance = enabledCyclomatic(profile);
        cyclomatic = instance.getMetric();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            TestDialogManager.setTestInputDialog(null);
            // the light project is shared by the tests
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    // v(G) by method; catalog thresholds: warning 10, error 20
    private MetricsRun run(Map<String, Double> values) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        values.forEach((method, value) -> run.getResults(MetricLevel.METHOD).postValue(cyclomatic, method, value));
        return run;
    }

    private MetricsView show(MetricsRun run, boolean onlyWarnings) {
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), onlyWarnings);
        ResultsUpdates.waitForShown();
        return view;
    }

    private static SummaryPanel summary(MetricsView view) {
        return view.getMetricsDisplay().getSummaryPanel();
    }

    private static List<String> hotSpots(MetricsView view) {
        final SummaryPanel summary = summary(view);
        final List<String> elements = new ArrayList<>();
        if (summary.messageText() != null) {
            return elements;
        }
        final JTable table = summary.hotSpotTable();
        for (int row = 0; row < table.getRowCount(); row++) {
            elements.add((String) table.getValueAt(row, HotSpotTableModel.ELEMENT_COLUMN));
        }
        return elements;
    }

    private static String explanation(MetricsView view, int row) {
        return (String) summary(view).hotSpotTable().getValueAt(row, HotSpotTableModel.EXPLANATION_COLUMN);
    }

    private static AnAction item(DefaultActionGroup menu, String text) {
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if (text.equals(item.getTemplatePresentation().getText())) {
                return item;
            }
        }
        throw new AssertionError("No item " + text);
    }

    private static boolean isEnabled(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event.getPresentation().isEnabled();
    }

    // Runs an item of a menu as the platform would, after its update, and waits for the views to follow
    private static void perform(AnAction action) {
        assertTrue(isEnabled(action));
        action.actionPerformed(TestActionEvent.createTestEvent(action));
        ResultsUpdates.waitForShown();
    }

    private DefaultActionGroup summaryMenu(MetricsView view, int row) {
        return summary(view).hotSpotTable().menu(row, new Point(0, 0));
    }

    public void testAcceptingAHotSpotHidesItFromTheSummary() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.warn()", 12.0, "A.ok()", 1.0)), false);
            assertEquals(List.of("A.bad()", "A.warn()"), hotSpots(view));

            TestDialogManager.setTestInputDialog(message -> "Legacy parser");
            perform(item(summaryMenu(view, 0), "Accept..."));

            assertEquals(List.of("A.warn()"), hotSpots(view));
            assertTrue(summary(view).globalLineText(), summary(view).globalLineText().endsWith("accepted, hidden: 1"));
            final Acceptance acceptance = ProjectBaseline.getInstance(getProject()).getAcceptances()
                    .get(cyclomatic, "A.bad()");
            assertNotNull(acceptance);
            assertEquals(25.0, acceptance.value());
            assertEquals("Legacy parser", acceptance.reason());

            // Cancel accepts nothing
            TestDialogManager.setTestInputDialog(message -> null);
            perform(item(summaryMenu(view, 0), "Accept..."));
            assertEquals(List.of("A.warn()"), hotSpots(view));
        });
    }

    // MTR-104: the file read again from disk off the EDT, and a notice told there, reach the Summary in the EDT
    public void testAcceptancesChangedOffTheEdtReachTheSummaryOnTheEdt() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.warn()", 12.0, "A.ok()", 1.0)), false);
            assertEquals(List.of("A.bad()", "A.warn()"), hotSpots(view));
            final Element file = BaselineXml.write(
                    Acceptances.NONE.with(List.of(new Acceptance(cyclomatic, "A.bad()", 25.0, null))));

            ResultsUpdates.offTheEdt(() -> {
                ProjectBaseline.getInstance(getProject()).loadState(file);
                // a publisher that does not move to the EDT itself
                getProject().getMessageBus().syncPublisher(BaselineListener.TOPIC).baselineChanged();
            });
            assertEquals("Nothing changed off the EDT", List.of("A.bad()", "A.warn()"), hotSpots(view));

            ResultsUpdates.waitForNoticesShown();
            assertEquals(List.of("A.warn()"), hotSpots(view));
        });
    }

    public void testTheToggleShowsWhatIsAcceptedAndRemoveAcceptanceBringsItBack() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0)), false);
            ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "A.bad()", 25, "known")));
            ResultsUpdates.waitForShown();
            assertEquals(List.of(), hotSpots(view));
            assertTrue(summary(view).messageText(),
                    summary(view).messageText().startsWith("No hot spots besides the accepted ones"));

            final ToggleShowAcceptedAction toggle = new ToggleShowAcceptedAction(view);
            toggle.setSelected(TestActionEvent.createTestEvent(toggle), true);
            ResultsUpdates.waitForShown();
            assertTrue(view.isShowAccepted());
            assertEquals(List.of("A.bad()"), hotSpots(view));
            assertTrue(explanation(view, 0), explanation(view, 0).endsWith("(accepted: known)"));

            perform(item(summaryMenu(view, 0), "Remove Acceptance"));
            assertTrue(ProjectBaseline.getInstance(getProject()).getAcceptances().isEmpty());
            assertEquals(List.of("A.bad()"), hotSpots(view));
            assertFalse(explanation(view, 0).contains("accepted"));
            assertFalse(isEnabled(item(summaryMenu(view, 0), "Remove Acceptance")));
        });
    }

    // SUM-09: the links of the Summary do what the button of the toolbar does, and it follows them
    public void testTheLinksOfTheSummaryShowAndHideWhatIsAccepted() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0)), false);
            ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "A.bad()", 25, null)));
            ResultsUpdates.waitForShown();
            assertEquals(List.of(), hotSpots(view));

            summary(view).showAcceptedLink().doClick();
            ResultsUpdates.waitForShown();
            assertEquals(List.of("A.bad()"), hotSpots(view));
            final ToggleShowAcceptedAction toggle = new ToggleShowAcceptedAction(view);
            assertTrue(toggle.isSelected(TestActionEvent.createTestEvent(toggle)));

            summary(view).acceptedLink().doClick();
            ResultsUpdates.waitForShown();
            assertEquals(List.of(), hotSpots(view));
            assertFalse(toggle.isSelected(TestActionEvent.createTestEvent(toggle)));
        });
    }

    public void testAValueWorseThanAcceptedComesBack() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0)), false);
            ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "A.bad()", 25, null)));
            ResultsUpdates.waitForShown();
            assertEquals(List.of(), hotSpots(view));

            view.update(run(Map.of("A.bad()", 31.0)));
            ResultsUpdates.waitForShown();

            assertEquals(List.of("A.bad()"), hotSpots(view));
            assertTrue(explanation(view, 0), explanation(view, 0).endsWith("(accepted at 25)"));
            // accepting again takes the new value
            TestDialogManager.setTestInputDialog(message -> "");
            perform(item(summaryMenu(view, 0), "Accept..."));
            assertEquals(List.of(), hotSpots(view));
            assertEquals(31.0, ProjectBaseline.getInstance(getProject()).getAcceptances()
                    .get(cyclomatic, "A.bad()").value());
        });
    }

    // The check of the card: a baseline empties the Summary, and then only what is added shows up
    public void testABaselineLeavesOnlyWhatIsNew() {
        english(() -> {
            final Map<String, Double> before = Map.of("A.bad()", 25.0, "A.warn()", 12.0, "A.ok()", 1.0);
            final MetricsView view = show(run(before), false);
            assertEquals(2, hotSpots(view).size());

            perform(new CreateBaselineAction(view, getProject()));

            assertEquals(List.of(), hotSpots(view));
            assertEquals(2, ProjectBaseline.getInstance(getProject()).getAcceptances().size());

            view.update(run(Map.of("A.bad()", 25.0, "A.warn()", 12.0, "A.ok()", 14.0)));
            ResultsUpdates.waitForShown();
            assertEquals(List.of("A.ok()"), hotSpots(view));
        });
    }

    // Create Baseline from This Run, with the balloon it would show and the click on its Undo link
    private final class RecordedCreate extends CreateBaselineAction {

        private String notice = null;
        private HyperlinkListener undo = null;

        RecordedCreate(MetricsView view) {
            super(view, getProject());
        }

        @Override
        void showNotice(@NotNull String notice, @NotNull HyperlinkListener undo) {
            this.notice = notice;
            this.undo = undo;
        }

        void clickUndo() {
            assertTrue(notice, notice.endsWith("<a href=\"undo\">Undo</a>"));
            undo.hyperlinkUpdate(new HyperlinkEvent(this, HyperlinkEvent.EventType.ACTIVATED, null, "undo"));
            ResultsUpdates.waitForShown();
        }
    }

    // Where the acceptances of the project of the test are: its .ipr file, as it is not stored in .idea
    private String file() {
        final String file = SharedFiles.pathOf(getProject(), ProjectBaseline.FILE_NAME);
        assertTrue(file, file.endsWith(".ipr"));
        return file;
    }

    private List<Acceptance> accepted() {
        return ProjectBaseline.getInstance(getProject()).getAcceptances().all();
    }

    private void accept(Acceptance... acceptances) {
        ProjectBaseline.getInstance(getProject()).accept(List.of(acceptances));
        ResultsUpdates.waitForShown();
    }

    // Answers the questions with OK or Cancel, and gives them as the user reads them
    private List<String> answer(int answer) {
        final List<String> asked = new ArrayList<>();
        TestDialogManager.setTestDialog(message -> {
            asked.add(Tooltips.shown(message));
            return answer;
        }, getTestRootDisposable());
        return asked;
    }

    // ONB-08, SUM-01: the first baseline asks nothing, says what to do with the file, and Undo leaves no acceptances
    public void testTheFirstBaselineIsUndoneFromItsNotice() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.warn()", 12.0, "A.ok()", 1.0)), false);
            final List<String> asked = answer(Messages.CANCEL);
            final RecordedCreate create = new RecordedCreate(view);

            perform(create);

            assertEquals(List.of(), asked);
            assertEquals(2, accepted().size());
            assertEquals("Baseline created: 2 values beyond a threshold accepted in " + file() + ".<br>"
                    + "Commit the file to share it with the team and the CI. <a href=\"undo\">Undo</a>", create.notice);

            create.clickUndo();
            assertEquals(List.of(), accepted());
            assertEquals(List.of("A.bad()", "A.warn()"), hotSpots(view));
        });
    }

    // SUM-04: accepting again what got worse would hide it, so it is asked, with how many; Cancel changes nothing
    public void testABaselineAsksBeforeAcceptingAgainWhatGotWorse() {
        english(() -> {
            final List<Acceptance> before = List.of(new Acceptance(cyclomatic, "A.bad()", 21, "Legacy parser"),
                    new Acceptance(cyclomatic, "A.better()", 30, null),
                    new Acceptance(cyclomatic, "A.fixed()", 15, "to do"));
            accept(before.toArray(Acceptance[]::new));
            final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.better()", 22.0, "A.fixed()", 3.0,
                    "A.new()", 12.0)), false);
            assertEquals(List.of("A.bad()", "A.new()"), hotSpots(view));
            final RecordedCreate create = new RecordedCreate(view);

            List<String> asked = answer(Messages.CANCEL);
            perform(create);
            assertEquals(List.of("Updating the baseline accepts every value of this run beyond a threshold: 3.\n"
                    + "Values that got worse since they were accepted: 1. The Summary, the editor and the CI command "
                    + "stop reporting them until they get worse again."), asked);
            assertNull(create.notice);
            assertEquals(before, accepted());

            asked = answer(Messages.OK);
            perform(create);
            assertEquals(1, asked.size());
            assertEquals("Baseline updated: 3 values beyond a threshold accepted in " + file() + ".<br>"
                    + "New or at another value: 3. Acceptances removed: 1.<br>Commit the file to share it with the "
                    + "team and the CI. <a href=\"undo\">Undo</a>", create.notice);
            assertEquals(List.of(new Acceptance(cyclomatic, "A.bad()", 25, "Legacy parser"),
                    new Acceptance(cyclomatic, "A.better()", 22, null),
                    new Acceptance(cyclomatic, "A.new()", 12, null)), accepted());

            // the acceptances replaced, changed and removed are back
            create.clickUndo();
            assertEquals(before, accepted());
            assertEquals(List.of("A.bad()", "A.new()"), hotSpots(view));
        });
    }

    // What was accepted before and is not worse is no question, and what is accepted after the baseline is not undone
    public void testUndoKeepsWhatWasAcceptedSince() {
        english(() -> {
            accept(new Acceptance(cyclomatic, "A.bad()", 25, "Known"));
            final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.new()", 12.0, "A.warn()", 14.0)), false);
            final List<String> asked = answer(Messages.CANCEL);
            final RecordedCreate create = new RecordedCreate(view);
            perform(create);
            assertEquals(List.of(), asked);
            assertEquals(3, accepted().size());

            final Acceptance reasoned = new Acceptance(cyclomatic, "A.warn()", 14, "A reason given since");
            final Acceptance other = new Acceptance(cyclomatic, "B.other()", 40, null);
            accept(reasoned, other);
            create.clickUndo();

            assertEquals(List.of(new Acceptance(cyclomatic, "A.bad()", 25, "Known"), reasoned, other), accepted());
        });
    }

    // Nothing to accept, nothing new and nothing left say so, and offer to undo only what changed
    public void testTheNoticesOfABaselineThatAcceptsNothingNew() {
        english(() -> {
            final MetricsView healthy = show(run(Map.of("A.ok()", 1.0)), false);
            RecordedCreate create = new RecordedCreate(healthy);
            perform(create);
            assertEquals("No value of this run is beyond a threshold. There is nothing to accept.", create.notice);

            final Acceptance known = new Acceptance(cyclomatic, "A.ok()", 12, "Known");
            accept(known);
            create = new RecordedCreate(show(run(Map.of("A.ok()", 12.0)), false));
            perform(create);
            assertEquals("The baseline was already up to date. Values of this run beyond a threshold, accepted in "
                    + file() + ": 1.", create.notice);

            create = new RecordedCreate(healthy);
            perform(create);
            assertEquals(List.of(), accepted());
            assertEquals("Baseline updated: no value of this run is beyond a threshold, and the project has no accepted "
                    + "values left.<br>Commit the change in " + file() + " to share it with the team "
                    + "and the CI. <a href=\"undo\">Undo</a>", create.notice);
            create.clickUndo();
            assertEquals(List.of(known), accepted());
        });
    }

    // The file is not deleted then, so the notice does not say so
    public void testABaselineWithoutAcceptancesLeftKeepsTheEntriesNotRead() {
        final ProjectBaseline baseline = ProjectBaseline.getInstance(getProject());
        final Element file = BaselineXml.write(Acceptances.of(List.of(new Acceptance(cyclomatic, "A.ok()", 12, null))));
        file.addContent(new Element("accepted").setAttribute("element", "A.damaged()"));
        baseline.loadState(file);
        final RecordedCreate create = new RecordedCreate(show(run(Map.of("A.ok()", 1.0)), false));

        english(() -> perform(create));

        assertEquals(List.of(), accepted());
        assertEquals(1, baseline.getState().getChildren().size());
        assertFalse(create.notice, create.notice.contains("deleted"));
    }

    public void testTheNoticeOfABaselineAgreesWithItsNumberOfValues() {
        final Acceptances one = Acceptances.of(List.of(new Acceptance(cyclomatic, "A.bad()", 25, null)));
        final String undo = "<a href=\"undo\">";
        english(() -> {
            final String next = "<br>Commit the file to share it with the team and the CI. " + undo + "Undo</a>";
            assertEquals("Baseline created: 1 value beyond a threshold accepted in .idea/stau-metro-baseline.xml."
                    + next, notice(Acceptances.NONE, one, 1));
            assertEquals("Baseline created: " + NumberTexts.formatCount(12345)
                    + " values beyond a threshold accepted in .idea/stau-metro-baseline.xml." + next,
                    notice(Acceptances.NONE, one, 12345));
        });
        spanish(() -> {
            final String next = "<br>Sube el fichero al control de versiones para compartirla con el equipo y el CI. "
                    + undo + "Deshacer</a>";
            assertEquals("Línea base creada: 1 valor fuera de umbral aceptado en .idea/stau-metro-baseline.xml."
                    + next, notice(Acceptances.NONE, one, 1));
            assertEquals("Línea base actualizada: " + NumberTexts.formatCount(12345)
                    + " valores fuera de umbral aceptados en .idea/stau-metro-baseline.xml.<br>Nuevos o con otro "
                    + "valor: 2. Aceptaciones quitadas: 4." + next,
                    notice(Acceptances.of(List.of(new Acceptance(cyclomatic, "A.old()", 25, null))), one, 12345));
        });
    }

    private static String notice(Acceptances before, Acceptances after, int accepted) {
        return CreateBaselineAction.noticeOf(".idea/" + ProjectBaseline.FILE_NAME, before,
                new Acceptances.Baseline(after, accepted, 2, 0, 4));
    }

    // The balloon reads HTML, and the name of a project stored in a file is that of its .ipr file
    public void testTheNoticeOfABaselineShowsTheNameOfTheFileAsItIs() {
        final Acceptances one = Acceptances.of(List.of(new Acceptance(cyclomatic, "A.bad()", 25, null)));
        english(() -> {
            final String notice = CreateBaselineAction.noticeOf("R&D <old>.ipr", Acceptances.NONE,
                    new Acceptances.Baseline(one, 1, 1, 0, 0));
            assertTrue(notice, notice.contains(" accepted in R&amp;D &lt;old&gt;.ipr.<br>"));
        });
    }

    // Two classes and their methods; reference thresholds: WMC 31 and 47, CBO 13 and 20
    private MetricsRun runOfClasses() {
        for (Metric metric : List.of(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY,
                ClassMetrics.COUPLING_BETWEEN_OBJECTS)) {
            Objects.requireNonNull(profile.getMetricInstance(metric.getId())).setEnabled(true);
        }
        final MetricsRun run = run(Map.of("p.Shop.sell()", 25.0, "p.Shop.buy()", 12.0, "p.Shop.fine()", 1.0,
                "p.Util.sign()", 30.0));
        final MetricsResult classes = run.getResults(MetricLevel.CLASS);
        classes.postValue(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.Shop", 120);
        classes.postValue(ClassMetrics.COUPLING_BETWEEN_OBJECTS, "p.Shop", 15);
        classes.postValue(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.Util", 3);
        return run;
    }

    // The menu of the row of an element of the Summary, whose classes are folded
    private DefaultActionGroup menuOf(MetricsView view, String element) {
        final JTable table = summary(view).hotSpotTable();
        for (int row = 0; row < table.getRowCount(); row++) {
            if (((HotSpotTableModel) table.getModel()).elementAt(row).equals(element)) {
                return summaryMenu(view, row);
            }
        }
        throw new AssertionError("No row of " + element);
    }

    private static List<String> acceptanceItems(DefaultActionGroup menu) {
        return Arrays.stream(menu.getChildActionsOrStubs()).map(item -> item.getTemplatePresentation().getText())
                .filter(text -> text != null && text.contains("Accept")).toList();
    }

    // Answers the question of the reason and gives what it says
    private static List<String> reason(@Nullable String reason) {
        final List<String> asked = new ArrayList<>();
        TestDialogManager.setTestInputDialog(message -> {
            asked.add(message);
            return reason;
        });
        return asked;
    }

    // SUM-08: which values of which element, where they are saved and until when they are not reported
    public void testTheQuestionOfTheReasonNamesWhatIsAccepted() {
        english(() -> {
            final MetricsView view = show(runOfClasses(), false);
            final List<String> asked = reason(null);

            perform(item(menuOf(view, "p.Shop"), "Accept..."));
            final ResultsTable table = view.getMetricsDisplay().getTable(MetricLevel.CLASS);
            final MetricTableModel model = (MetricTableModel) table.getModel();
            perform(item(new MetricTableMouseListener(getProject(), table,
                    new AcceptanceActions(getProject(), table::run)).menu(model.getRowOfMeasuredObject("p.Shop"),
                    table.convertColumnIndexToView(columnOf(model, ClassMetrics.COUPLING_BETWEEN_OBJECTS))),
                    "Accept..."));

            assertEquals(List.of("""
                    p.Shop
                    Accept WMC 120 and CBO 15 as they are.
                    They are saved in %s and are not reported again until they get worse.
                    Reason (optional):""".formatted(file()), """
                    p.Shop
                    Accept CBO 15 as it is.
                    It is saved in %s and is not reported again until it gets worse.
                    Reason (optional):""".formatted(file())), asked);
            assertEquals(List.of(), accepted());
        });
        spanish(() -> {
            final List<String> asked = reason(null);
            perform(item(summaryMenu(show(run(Map.of("A.bad()", 25.0)), false), 0), "Aceptar..."));
            assertEquals(List.of("""
                    A.bad()
                    Aceptar v(G) 25 tal como está.
                    Se guarda en %s y no se vuelve a avisar de él hasta que empeore.
                    Motivo (opcional):""".formatted(file())), asked);
        });
    }

    // Of more than six values, the first ones by their name and how many more there are; the values of one method are
    // named with it, and those of several, counted
    public void testTheQuestionOfTheReasonCountsTheValuesItDoesNotName() {
        final List<String> values = List.of("CBO 55", "WMC 120", "RFC 90", "NOM 41", "DIT 7", "NOC 12", "LCOM 9");
        final Map<String, List<String>> methods =
                Map.of("buy()", List.of("v(G) 12", "CogC 30"), "sell()", List.of("v(G) 25"));
        final Function<Runnable, String> secondLine = ask -> {
            final List<String> asked = reason("");
            ask.run();
            return asked.getFirst().split("\n")[1];
        };
        english(() -> {
            assertEquals("Accept CBO 55, WMC 120, RFC 90, NOM 41, DIT 7 and NOC 12 as they are.", secondLine.apply(
                    () -> AcceptanceReason.ask(getProject(), "p.Shop", values.subList(0, 6), null)));
            assertEquals("Accept CBO 55, WMC 120, RFC 90, NOM 41, DIT 7 and 2 more as they are.", secondLine.apply(
                    () -> AcceptanceReason.ask(getProject(), "p.Shop", values, null)));
            assertEquals("Accept CBO 55, WMC 120 and 3 values of 2 methods as they are.", secondLine.apply(
                    () -> AcceptanceReason.askWithMethods(getProject(), "p.Shop", values.subList(0, 2), methods, null)));
            assertEquals("Accept CBO 55, v(G) 12 of buy() and CogC 30 of buy() as they are.", secondLine.apply(
                    () -> AcceptanceReason.askWithMethods(getProject(), "p.Shop", values.subList(0, 1),
                            Map.of("buy()", methods.get("buy()")), null)));
        });
        spanish(() -> {
            assertEquals("Aceptar CBO 55, WMC 120 y 3 valores de 2 métodos tal como están.", secondLine.apply(
                    () -> AcceptanceReason.askWithMethods(getProject(), "p.Shop", values.subList(0, 2), methods, null)));
            assertEquals("Aceptar v(G) 25 de sell() tal como está.", secondLine.apply(
                    () -> AcceptanceReason.askWithMethods(getProject(), "p.Shop", List.of(),
                            Map.of("sell()", methods.get("sell()")), null)));
        });
    }

    // SUM-10: the values of a class and of its methods, folded, with one reason and in one change
    public void testAClassIsAcceptedWithItsMethods() {
        english(() -> {
            final MetricsView view = show(runOfClasses(), false);
            assertEquals(List.of("p.Shop", "p.Util"), hotSpots(view));
            assertEquals(List.of("Accept...", "Accept with Its Methods...", "Remove Acceptance"),
                    acceptanceItems(menuOf(view, "p.Shop")));
            final int[] changes = {0};
            getProject().getMessageBus().connect(getTestRootDisposable()).subscribe(BaselineListener.TOPIC,
                    () -> changes[0]++);

            reason(null);
            perform(item(menuOf(view, "p.Shop"), "Accept with Its Methods..."));
            assertEquals("cancelled", List.of(), accepted());

            final List<String> asked = reason("Legacy");
            perform(item(menuOf(view, "p.Shop"), "Accept with Its Methods..."));

            assertEquals(List.of("""
                    p.Shop
                    Accept WMC 120, CBO 15 and 2 values of 2 methods as they are.
                    They are saved in %s and are not reported again until they get worse.
                    Reason (optional):""".formatted(file())), asked);
            assertEquals(1, changes[0]);
            assertEquals(List.of(new Acceptance(ClassMetrics.COUPLING_BETWEEN_OBJECTS, "p.Shop", 15, "Legacy"),
                    new Acceptance(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.Shop", 120, "Legacy"),
                    new Acceptance(cyclomatic, "p.Shop.buy()", 12, "Legacy"),
                    new Acceptance(cyclomatic, "p.Shop.sell()", 25, "Legacy")), accepted());
            assertEquals(List.of("p.Util"), hotSpots(view));
        });
    }

    // A class that is no hot spot is listed for its methods: they are what its menu accepts
    public void testTheMethodsOfAClassListedOnlyForThemAreAccepted() {
        english(() -> {
            final MetricsView view = show(runOfClasses(), false);
            final DefaultActionGroup menu = menuOf(view, "p.Util");
            assertEquals(List.of("Accept with Its Methods..."), acceptanceItems(menu));

            final List<String> asked = reason("");
            perform(item(menu, "Accept with Its Methods..."));

            assertTrue(asked.toString(), asked.getFirst().startsWith("p.Util\nAccept v(G) 30 of sign() as it is.\n"));
            assertEquals(List.of(new Acceptance(cyclomatic, "p.Util.sign()", 30, null)), accepted());
            assertEquals(List.of("p.Shop"), hotSpots(view));
        });
    }

    // With the accepted hot spots shown, the ones accepted before keep the value and the reason they were accepted with
    public void testWhatIsAcceptedAlreadyKeepsItsReason() {
        english(() -> {
            final Acceptance known = new Acceptance(cyclomatic, "p.Shop.sell()", 25, "Generated");
            final Acceptance better = new Acceptance(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.Shop", 130, "Parser");
            accept(known, better);
            final MetricsView view = show(runOfClasses(), false);
            view.setShowAccepted(true);
            ResultsUpdates.waitForShown();

            final List<String> asked = reason("Legacy");
            perform(item(menuOf(view, "p.Shop"), "Accept with Its Methods..."));

            assertTrue(asked.toString(),
                    asked.getFirst().startsWith("p.Shop\nAccept CBO 15 and v(G) 12 of buy() as they are.\n"));
            assertEquals(List.of(new Acceptance(ClassMetrics.COUPLING_BETWEEN_OBJECTS, "p.Shop", 15, "Legacy"), better,
                    new Acceptance(cyclomatic, "p.Shop.buy()", 12, "Legacy"), known), accepted());
            assertFalse("nothing left to accept",
                    isEnabled(item(menuOf(view, "p.Shop"), "Accept with Its Methods...")));
        });
    }

    // The packages, modules and project of a run of changed files have the values of those files only
    public void testNoBaselineFromARunOfChangedFiles() {
        english(() -> {
            final MetricsRun run = run(Map.of("A.bad()", 25.0));
            run.setScopeKey("changed:main:project");
            final AnAction create = new CreateBaselineAction(show(run, false), getProject());
            final AnActionEvent event = TestActionEvent.createTestEvent(create);
            create.update(event);
            assertFalse(event.getPresentation().isEnabled());
            assertTrue(event.getPresentation().getDescription().startsWith("Not available"));
            create.actionPerformed(event);
            assertTrue(ProjectBaseline.getInstance(getProject()).getAcceptances().isEmpty());

            run.setScopeKey("project");
            assertTrue(isEnabled(create));
        });
    }

    // The file of a newer version is kept as it is, and the actions say so
    public void testNoChangeOfAFileOfANewerFormat() throws Exception {
        final Element newer = JDOMUtil.load("""
                <state formatVersion="2">
                  <accepted element="A.gone()" metric="method.cc" value="30" />
                </state>""");
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0)), false);
            final AnAction create = new CreateBaselineAction(view, getProject());
            assertTrue(isEnabled(create));

            ProjectBaseline.getInstance(getProject()).loadState(newer);
            ResultsUpdates.waitForShown();

            for (AnAction action : List.of(create, new RemoveMissingAcceptancesAction(view, getProject()))) {
                final AnActionEvent event = TestActionEvent.createTestEvent(action);
                action.update(event);
                assertFalse(event.getPresentation().isEnabled());
                assertTrue(event.getPresentation().getDescription().contains("has a format"));
            }
        });
    }

    public void testOnlyWarningsHidesTheAcceptedRows() {
        final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.warn()", 12.0, "A.ok()", 1.0)), true);
        final Supplier<Integer> rows = () -> view.getMetricsDisplay().getTable(MetricLevel.METHOD).getRowCount();
        assertEquals(2, (int) rows.get());

        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "A.bad()", 25, null)));
        ResultsUpdates.waitForShown();
        assertEquals(1, (int) rows.get());

        view.setShowAccepted(true);
        ResultsUpdates.waitForShown();
        assertEquals(2, (int) rows.get());
    }

    public void testTheCellMenuAcceptsTheValueOfItsColumnOrOfTheRow() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.ok()", 1.0)), false);
            final ResultsTable table = view.getMetricsDisplay().getTable(MetricLevel.METHOD);
            final MetricTableModel model = (MetricTableModel) table.getModel();
            final MetricTableMouseListener listener =
                    new MetricTableMouseListener(getProject(), table,
                            new AcceptanceActions(getProject(), table::run));
            final int bad = model.getRowOfMeasuredObject("A.bad()");
            final int ok = model.getRowOfMeasuredObject("A.ok()");
            final int metricColumn = table.convertColumnIndexToView(columnOf(model, cyclomatic));
            final int nameColumn = table.convertColumnIndexToView(model.getElementColumn());

            assertFalse(isEnabled(item(listener.menu(ok, metricColumn), "Accept...")));
            assertFalse(isEnabled(item(listener.menu(bad, metricColumn), "Remove Acceptance")));

            TestDialogManager.setTestInputDialog(message -> "from the table");
            perform(item(listener.menu(bad, metricColumn), "Accept..."));
            final Acceptance acceptance = ProjectBaseline.getInstance(getProject()).getAcceptances()
                    .get(cyclomatic, "A.bad()");
            assertNotNull(acceptance);
            assertEquals("from the table", acceptance.reason());
            assertEquals(List.of(), hotSpots(view));

            // the cells keep their colour: the value is still beyond the threshold
            perform(item(listener.menu(model.getRowOfMeasuredObject("A.bad()"), nameColumn), "Remove Acceptance"));
            assertTrue(ProjectBaseline.getInstance(getProject()).getAcceptances().isEmpty());
            assertEquals(List.of("A.bad()"), hotSpots(view));
        });
    }

    // MTR-185: a run of the whole project, as the IDE leaves it: it knows its scope, the metrics it calculated and the
    // files it measured
    private MetricsRun wholeRun(Map<String, Double> values, AnalysisScope scope) {
        final MetricsRun run = run(values);
        run.setScope(scope);
        run.setCalculatedMetrics(List.of(cyclomatic));
        run.setSourceFiles(1);
        run.setUnmeasuredLanguage(false);
        run.setStartedAt(System.nanoTime());
        return run;
    }

    // MTR-185: Remove Acceptances of Missing Elements asks first, with how many, and removes only the acceptances of
    // the elements the run of the whole project does not find; Cancel removes nothing
    public void testRemoveAcceptancesOfMissingElements() {
        english(() -> {
            final Acceptance kept = new Acceptance(cyclomatic, "A.bad()", 25, null);
            final Acceptance gone = new Acceptance(cyclomatic, "Gone.m()", 30, "old");
            final Acceptance renamed = new Acceptance(cyclomatic, "Renamed.m()", 31, null);
            ProjectBaseline.getInstance(getProject()).accept(List.of(kept, gone, renamed));
            final MetricsView view = show(wholeRun(Map.of("A.bad()", 25.0, "A.ok()", 1.0),
                    new AnalysisScope(getProject())), false);
            final RemoveMissingAcceptancesAction action = new RemoveMissingAcceptancesAction(view, getProject());
            assertEquals("Remove Acceptances of Missing Elements", action.getTemplatePresentation().getText());
            final List<String> asked = new ArrayList<>();

            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.CANCEL;
            }, getTestRootDisposable());
            perform(action);
            assertEquals(3, ProjectBaseline.getInstance(getProject()).getAcceptances().size());

            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.OK;
            }, getTestRootDisposable());
            perform(action);
            assertEquals(List.of(kept), ProjectBaseline.getInstance(getProject()).getAcceptances().all());
            assertEquals(2, asked.size());
            assertTrue(asked.get(0), asked.get(0).contains("Remove 2 acceptances from " + file() + "?"));
            // which, by metric and element, and which settings decided what the run measured
            final String question = Tooltips.shown(asked.get(0));
            assertTrue(question, question.contains("\nmethod.cc Gone.m()\nmethod.cc Renamed.m()\n"));
            assertTrue(asked.get(0), asked.get(0).contains("The project does not share its measurement options in "
                    + file() + ", so the options of this IDE decided what the run measured."));

            // nothing left to remove: nothing asked
            perform(action);
            assertEquals(2, asked.size());
            assertEquals(List.of(kept), ProjectBaseline.getInstance(getProject()).getAcceptances().all());

            // Undo of the balloon gives them back
            action.restore(List.of(gone, renamed));
            assertEquals(List.of(kept, gone, renamed),
                    ProjectBaseline.getInstance(getProject()).getAcceptances().all());
        });
    }

    // In Spanish the verbs also change with the number of acceptances
    public void testTheQuestionOfTheMissingElementsAgreesInSpanish() {
        final Map<Integer, String> expected = Map.of(
                1, "ya no encuentra su elemento, porque se renombró, se movió o se borró.",
                2, "ya no encuentra sus elementos, porque se renombraron, se movieron o se borraron.");
        expected.forEach((count, end) -> {
            final String question = StauLocale.withOverride(StauLocale.SPANISH,
                    () -> MetroBundle.message("baseline.prune.confirm", String.valueOf(count), count, "x.xml"));
            assertTrue(question, question.endsWith(end));
        });
    }

    public void testTheNoticeOfTheRemovedAcceptancesNamesTheFileOfTheProject() {
        accept(new Acceptance(cyclomatic, "Gone.m()", 30, null));
        final MetricsView view = show(wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject())), false);
        answer(Messages.OK);
        // until the end of this only, as the project has no tool window meanwhile
        final Disposable shown = Disposer.newDisposable();
        try {
            final ShownBalloons balloons = ShownBalloons.of(getProject(), shown);
            english(() -> perform(new RemoveMissingAcceptancesAction(view, getProject())));
            assertEquals(List.of("Acceptances of missing elements removed from " + file()
                    + ": 1. <a href=\"undo\">Undo</a>"), balloons.texts());
        } finally {
            Disposer.dispose(shown);
        }
        assertEquals(List.of(), accepted());
    }

    // MTR-185: a tab that keeps an older run of the whole project does not take as missing an acceptance added after
    // that run began, as one of a class created since and accepted from a newer run: only the older ones are listed
    // and removed
    public void testAnAcceptanceAddedAfterTheRunIsNeverMissing() {
        english(() -> {
            final Acceptance gone = new Acceptance(cyclomatic, "Gone.m()", 30, null);
            ProjectBaseline.getInstance(getProject()).accept(List.of(gone));
            final MetricsView stale = show(wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject())), false);
            final Acceptance created = new Acceptance(cyclomatic, "New.m()", 22, null);
            // a newer run, in another tab, measured New and accepted its hot spot
            ProjectBaseline.getInstance(getProject()).accept(List.of(created));
            final List<String> asked = new ArrayList<>();
            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.OK;
            }, getTestRootDisposable());

            perform(new RemoveMissingAcceptancesAction(stale, getProject()));

            assertEquals(1, asked.size());
            assertTrue(asked.get(0), asked.get(0).contains("Remove 1 acceptance "));
            assertTrue(asked.get(0), asked.get(0).contains("method.cc Gone.m()"));
            assertFalse(asked.get(0), asked.get(0).contains("New.m()"));
            assertEquals(List.of(created), ProjectBaseline.getInstance(getProject()).getAcceptances().all());
        });
    }

    // MTR-185: the question lists the first 10 acceptances and counts the rest; with settings the project shares, it
    // says that those decided what was measured
    public void testTheQuestionListsTheFirstTenWithSharedSettings() {
        english(() -> {
            final List<Acceptance> gone = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                gone.add(new Acceptance(cyclomatic, String.format(java.util.Locale.ROOT, "Gone.m%02d()", i), 30, null));
            }
            ProjectBaseline.getInstance(getProject()).accept(gone);
            final MetricsRun run = wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject()));
            run.setSettingsSource(MetricsRun.SettingsSource.SHARED);
            final MetricsView view = show(run, false);
            final List<String> asked = new ArrayList<>();
            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.CANCEL;
            }, getTestRootDisposable());

            perform(new RemoveMissingAcceptancesAction(view, getProject()));

            assertEquals(1, asked.size());
            final String question = Tooltips.shown(asked.get(0));
            assertTrue(question, question.contains("Remove 12 acceptances"));
            assertTrue(question, question.contains("method.cc Gone.m09()\n\u2026 and 2 more"));
            assertFalse(question, question.contains("Gone.m10()"));
            assertTrue(question, question.contains("The measurement options that the project shares in "
                    + file() + " decided what the run measured."));
            assertFalse(question, question.contains("does not share"));
        });
    }

    // The dialog reads HTML, and the elements are those written in the baseline file, which anyone may have edited
    public void testTheQuestionShowsTheElementsAsTheyAre() {
        english(() -> {
            final String constructor = "p.Config.<init>(java.util.List<String>)";
            final String image = "p.Gone.m() <img src='x.png'>";
            ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, constructor, 30, null),
                    new Acceptance(cyclomatic, image, 30, null)));
            final MetricsView view = show(wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject())), false);
            final List<String> asked = new ArrayList<>();
            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.CANCEL;
            }, getTestRootDisposable());

            perform(new RemoveMissingAcceptancesAction(view, getProject()));

            assertEquals(1, asked.size());
            assertFalse(asked.get(0), asked.get(0).contains("<img"));
            final String question = Tooltips.shown(asked.get(0));
            assertTrue(question, question.contains("\nmethod.cc " + constructor + "\n"));
            assertTrue(question, question.contains("\nmethod.cc " + image + "\n"));
        });
    }

    // MTR-185: a run of the whole project that could not measure every element that exists, as it recorded when it
    // ended, disables the action, and its description says why
    public void testRemoveAcceptancesOfMissingElementsIsDisabledForARunThatCouldNotMeasureEverything() {
        english(() -> {
            ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "Gone.m()", 30, null)));
            final MetricsRun kotlinOff = wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject()));
            kotlinOff.setUnmeasuredLanguage(true);
            final MetricsRun unloaded = wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject()));
            unloaded.setUnloadedModules(true);
            final MetricsRun inexact = wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject()));
            inexact.setSettingsSource(MetricsRun.SettingsSource.SHARED_INEXACT);
            for (var expected : Map.of(kotlinOff, "Kotlin plugin disabled", unloaded, "unloaded modules",
                    inexact, "did not read exactly the measurement options").entrySet()) {
                final RemoveMissingAcceptancesAction action =
                        new RemoveMissingAcceptancesAction(show(expected.getKey(), false), getProject());
                final AnActionEvent event = TestActionEvent.createTestEvent(action);
                action.update(event);
                assertFalse(event.getPresentation().isEnabled());
                assertTrue(event.getPresentation().getDescription(),
                        event.getPresentation().getDescription().contains(expected.getValue()));
            }
        });
    }

    // Without a baseline it looked enabled, only to say that there was nothing to remove
    public void testRemoveAcceptancesOfMissingElementsIsDisabledWithoutAcceptances() {
        english(() -> {
            final MetricsView view = show(wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject())), false);
            final AnAction action = new RemoveMissingAcceptancesAction(view, getProject());
            final AnActionEvent event = TestActionEvent.createTestEvent(action);
            action.update(event);
            assertFalse(event.getPresentation().isEnabled());
            assertEquals(MetroBundle.message("baseline.prune.no-acceptances"),
                    event.getPresentation().getDescription());

            ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "Gone.m()", 30, null)));
            assertTrue(isEnabled(action));
        });
    }

    // In a menu a check mark is an option that is on: the baseline seemed to exist already
    public void testCreateBaselineHasNoCheckMarkInTheMenu() {
        final MetricsView view = show(run(Map.of("A.bad()", 25.0)), false);
        assertNull(new CreateBaselineAction(view, getProject()).getTemplatePresentation().getIcon());
    }

    // MTR-185: a run of part of the project does not measure elements that still exist, and a run without what it
    // calculated (a snapshot, a run from the history) cannot tell: the action is disabled for them
    public void testRemoveAcceptancesOfMissingElementsNeedsARunOfTheWholeProject() {
        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "Gone.m()", 30, null)));
        final AnalysisScope withoutTests = new AnalysisScope(getProject());
        withoutTests.setIncludeTestSource(false);
        for (AnalysisScope scope : List.of(new AnalysisScope(getModule()), withoutTests)) {
            final MetricsView view = show(wholeRun(Map.of("A.bad()", 25.0), scope), false);
            assertFalse(scope.getDisplayName(), isEnabled(new RemoveMissingAcceptancesAction(view, getProject())));
        }
        final MetricsView snapshot = show(run(Map.of("A.bad()", 25.0)), false);
        assertFalse(isEnabled(new RemoveMissingAcceptancesAction(snapshot, getProject())));
    }

    // MTR-185: it reads the run and the acceptances only, not the code, so it works the same while indexing
    public void testRemoveAcceptancesOfMissingElementsWhileIndexing() {
        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "A.bad()", 25, null),
                new Acceptance(cyclomatic, "Gone.m()", 30, null)));
        final MetricsView view = show(wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject())), false);
        TestDialogManager.setTestDialog(message -> Messages.OK, getTestRootDisposable());
        final RemoveMissingAcceptancesAction action = new RemoveMissingAcceptancesAction(view, getProject());
        final DumbModeTestUtils.EternalTaskShutdownToken token =
                DumbModeTestUtils.startEternalDumbModeTask(getProject());
        try {
            assertTrue(DumbService.isDumb(getProject()));
            assertTrue(action.isDumbAware());
            assertTrue(isEnabled(action));
            action.actionPerformed(TestActionEvent.createTestEvent(action));
        } finally {
            DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(getProject(), token);
        }
        ResultsUpdates.waitForShown();
        assertEquals(List.of(new Acceptance(cyclomatic, "A.bad()", 25, null)),
                ProjectBaseline.getInstance(getProject()).getAcceptances().all());
    }

    private static int columnOf(MetricTableModel model, Metric metric) {
        for (int column = 0; column < model.getColumnCount(); column++) {
            if (model.getColumnId(column).equals(metric.getId())) {
                return column;
            }
        }
        throw new AssertionError("No column " + metric.getId());
    }

    // RES-05: the icon of an accepted value stays in its cell, and the tooltip says that it is accepted
    public void testTheTooltipOfAValueSaysThatItIsAccepted() {
        english(() -> {
            ProjectBaseline.getInstance(getProject()).loadState(BaselineXml.write(Acceptances.NONE.with(List.of(
                    new Acceptance(cyclomatic, "A.bad()", 25.0, "Legacy parser"),
                    new Acceptance(cyclomatic, "A.worse()", 21.0, null)))));
            final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.worse()", 30.0, "A.new()", 40.0)), false);
            final ResultsTable table = view.getMetricsDisplay().getTable(MetricLevel.METHOD);
            final MetricTableModel model = (MetricTableModel) table.getModel();
            final int value = table.convertColumnIndexToView(columnOf(model, cyclomatic));
            final int name = table.convertColumnIndexToView(model.getElementColumn());
            final String metric = cyclomatic.getDisplayName() + " (" + cyclomatic.getAbbreviation() + "): ";

            final int accepted = MetricsDisplayTestCase.rowOf(table, "A.bad()");
            assertEquals(List.of("A.bad()", metric + "25 > error 20 · reference threshold (accepted: Legacy parser)"),
                    table.tooltipLines(accepted, value));
            assertEquals(List.of("A.bad()", "v(G) 25 > error 20 (accepted: Legacy parser)"),
                    table.tooltipLines(accepted, name));
            assertEquals(List.of("A.worse()", metric + "30 > error 20 · reference threshold (accepted at 21)"),
                    table.tooltipLines(MetricsDisplayTestCase.rowOf(table, "A.worse()"), value));
            assertEquals(List.of("A.new()", metric + "40 > error 20 · reference threshold"),
                    table.tooltipLines(MetricsDisplayTestCase.rowOf(table, "A.new()"), value));
        });
    }

    // RES-06: a table without rows says why, also when its rows are accepted
    public void testATableWithOnlyAcceptedValuesSaysSo() {
        english(() -> {
            ProjectBaseline.getInstance(getProject()).loadState(BaselineXml.write(Acceptances.NONE.with(List.of(
                    new Acceptance(cyclomatic, "A.bad()", 25.0, null)))));
            final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.ok()", 1.0)), false);
            view.setShowOnlyWarnings(true);
            ResultsUpdates.waitForShown();

            final String text = view.getMetricsDisplay().getTable(MetricLevel.METHOD).getEmptyText().getText();
            assertEquals("No row is beyond a threshold, not counting the accepted values", text);
            view.setShowOnlyWarnings(false);
        });
    }
}
