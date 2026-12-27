package stau.metro.ui.file;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.toolWindow.ToolWindowHeadlessManagerImpl;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.content.ContentManager;
import com.intellij.util.ui.EmptyIcon;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.breakdown.ShownBreakdown;
import stau.metro.changes.ChangedText;
import stau.metro.changes.ChangesFixture;
import stau.metro.changes.ChangesReport;
import stau.metro.changes.ElementChange;
import stau.metro.changes.FakeChanges;
import stau.metro.changes.UnreadableChangeException;
import stau.metro.editor.FileMetricsListener;
import stau.metro.editor.LiveValue;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Languages;
import stau.metro.ui.WrappingLabel;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/// The tab My Changes ([MyChangesPanel]) and its texts.
public class MyChangesPanelTest extends ChangesFixture {

    private static final String PACKAGE = "package p;\n\n";

    private FakeChanges local;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        local = FakeChanges.install(getTestRootDisposable());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            StauMetroConfig.getInstance().setCheckBeforeCommit(false);
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    private MyChangesPanel panel() {
        final MyChangesPanel panel = Languages.english(() -> new MyChangesPanel(getProject()));
        Disposer.register(getTestRootDisposable(), panel);
        return panel;
    }

    // The tab once it has compared the changes
    private MyChangesPanel checked(Supplier<List<ChangedText>> changes) {
        local.are(changes);
        final MyChangesPanel panel = panel();
        Languages.english(() -> {
            panel.checkWorkingCopy();
            waitFor(panel);
        });
        return panel;
    }

    private static void waitFor(MyChangesPanel panel) {
        PlatformTestUtil.waitWithEventsDispatching("the comparison", () -> !panel.isComparing(), 60);
    }

    private static List<String> rows(MyChangesPanel panel) {
        final var model = Objects.requireNonNull(panel.getView()).getElements().getModel();
        return IntStream.range(0, model.getSize()).mapToObj(model::getElementAt)
                .map(change -> ChangeList.nameOf(change) + ": " + ChangesTexts.change(change)).toList();
    }

    private List<ChangedText> mixed() {
        return List.of(changed("p/Shop.java", PACKAGE + type("Shop", method("sell", 5, "x"), method("buy", 12, "y")),
                        PACKAGE + type("Shop", method("sell", 11, "x"), method("buy", 11, "y"))),
                changed("p/Till.java", PACKAGE + type("Till"), PACKAGE + type("Till", method("fresh", 10, "z"))));
    }

    public void testWithoutVersionControlItSaysSo() {
        final MyChangesPanel panel = panel();
        Languages.english(panel::checkWorkingCopy);
        assertEquals("The project is not under version control, so there are no changes to compare.",
                panel.getMessage());
        assertNull(panel.getView());
        assertFalse(MyChangesTab.isAvailable(getProject()));
    }

    public void testWhatGotWorseIsNewOrGotBetterInThisOrder() {
        final List<ChangedText> changes = mixed();
        final MyChangesPanel panel = checked(() -> changes);
        assertNull(panel.getMessage());
        assertEquals("1 method got worse · 1 new method beyond a threshold · 1 method got better",
                panel.getHeader().getSummary());
        Languages.english(() -> assertEquals(List.of("Shop.sell(int): Cyclomatic Complexity 6 → 12",
                "Till.fresh(int): New: Cyclomatic Complexity 11 > 10",
                "Shop.buy(int): Cyclomatic Complexity 13 → 12"), rows(panel)));

        final MyChangesView view = panel.getView();
        final ElementChange selected = view.getElements().getSelectedValue();
        assertEquals("p.Shop.sell(int)", selected.element().key());
        final LiveValue value = view.getMetrics().getModel().getElementAt(0);
        assertEquals("12", value.shown());
        assertTrue("the project can accept it", view.getAcceptLink().isVisible());
        view.getElements().setSelectedIndex(2);
        assertFalse("what got better needs no acceptance", view.getAcceptLink().isVisible());
    }

    public void testEnterOnAMetricOpensWhatAddsUpToItsValueNow() {
        final List<ChangedText> changes = mixed();
        final MyChangesView view = Objects.requireNonNull(checked(() -> changes).getView());
        view.getMetrics().setSelectedIndex(0);
        final AnAction open = ActionUtil.getActions(view.getMetrics()).stream()
                .filter(each -> "Explain This Metric".equals(each.getTemplatePresentation().getText()))
                .findFirst().orElseThrow();
        final ShownBreakdown shown = Languages.english(() ->
                ShownBreakdown.of(() -> open.actionPerformed(TestActionEvent.createTestEvent(open))));
        assertNotNull(shown);
        assertEquals("Cyclomatic Complexity 12", shown.title());
        assertEquals("p.Shop.sell(int)", shown.element());
    }

    // As after a commit of a part of the file, whose changes were compared as they were in the commit
    public void testWhatAddsUpSaysThatItIsNotTheValueOfTheRow() {
        final PsiFile file = myFixture.addFileToProject("p/Shop.java",
                PACKAGE + type("Shop", method("sell", 14, "x")));
        final ChangedText part = new ChangedText(file.getVirtualFile(), file.getName(),
                PACKAGE + type("Shop", method("sell", 5, "x")), PACKAGE + type("Shop", method("sell", 11, "x")));
        final MyChangesView view = Objects.requireNonNull(checked(() -> List.of(part)).getView());
        Languages.english(() -> {
            final ElementChange shown = view.getElements().getSelectedValue();
            final Runnable open = () -> ValueDetails.open(shown.metrics(), shown.element(),
                    view.getMetrics().getModel().getElementAt(0), view.getMetrics());
            assertEquals("Cyclomatic Complexity 15", ShownBreakdown.of(open).title());
            assertEquals(List.of("It was 12 when it was measured: the code is different now"),
                    ShownBreakdown.notesOf(open));
        });
    }

    public void testNothingWorseIsSaidWithWhatGotBetter() {
        final List<ChangedText> better = List.of(changed("p/Shop.java",
                PACKAGE + type("Shop", method("sell", 12, "x")), PACKAGE + type("Shop", method("sell", 3, "x"))));
        final MyChangesPanel panel = checked(() -> better);
        assertEquals("Nothing got worse · 1 method got better", panel.getHeader().getSummary());

        final List<ChangedText> fine = List.of(changed("p/Till.java",
                PACKAGE + type("Till", method("sell", 2, "x")), PACKAGE + type("Till", method("sell", 3, "x"))));
        final MyChangesPanel quiet = checked(() -> fine);
        assertEquals("Nothing got worse", quiet.getHeader().getSummary());
        assertEquals("None of your changes takes a value beyond a threshold, or further beyond it.",
                quiet.getMessage());
    }

    // The changes do take values beyond a threshold: to deny it would be false
    public void testTheValuesThatTheProjectAcceptsAreSaid() {
        ProjectBaseline.getInstance(getProject()).accept(List.of(
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.sell(int)", 13, null)));
        final List<ChangedText> changes = List.of(changed("p/Shop.java",
                PACKAGE + type("Shop", method("sell", 2, "x")), PACKAGE + type("Shop", method("sell", 12, "x"))));
        final MyChangesPanel panel = checked(() -> changes);
        assertEquals("Nothing got worse, apart from what the project accepts: 1 value beyond a threshold.",
                panel.getMessage());
        final ChangesReport several =
                new ChangesReport(List.of(), 1, 3, "Quick health check", true, List.of(), List.of(), List.of());
        Languages.spanish(() -> assertEquals(
                "Nada ha empeorado, aparte de lo que el proyecto acepta: 3 valores fuera de umbral.",
                ChangesTexts.message(several)));
    }

    public void testWithoutChangesOrMeasuredFilesItSaysWhy() {
        assertEquals("There are no changes in Java or Kotlin code since the last commit.",
                checked(List::of).getMessage());
        final List<ChangedText> outside = List.of(deleted("Shop.java", PACKAGE + type("Shop")));
        assertEquals("Nothing got worse", checked(() -> outside).getHeader().getSummary());
    }

    public void testAVersionThatCannotBeReadIsSaid() {
        final MyChangesPanel panel = checked(() -> {
            throw new UnreadableChangeException("Shop.java", new java.io.IOException("no such revision"));
        });
        assertEquals("The last committed version of Shop.java could not be read. The IDE log has the "
                        + "details.",
                panel.getMessage());
        assertEquals("a way to try again", "Check Again",
                Objects.requireNonNull(UIUtil.findComponentOfType(panel, ActionLink.class)).getText());
    }

    // The tab opens with the keyboard in it, whatever it has, and a screen reader says what was found
    public void testWhatGetsTheFocusSaysWhatWasFound() {
        final MyChangesPanel withoutChanges = panel();
        Languages.english(withoutChanges::checkWorkingCopy);
        assertTrue(withoutChanges.getPreferredFocus().isFocusable());
        assertEquals("The project is not under version control, so there are no changes to compare.",
                withoutChanges.getPreferredFocus().getAccessibleContext().getAccessibleName());

        final JComponent link = checked(List::of).getPreferredFocus();
        assertInstanceOf(link, ActionLink.class);
        assertEquals("the link is read with the message",
                "There are no changes in Java or Kotlin code since the last commit.",
                link.getAccessibleContext().getAccessibleDescription());

        final List<ChangedText> changes = mixed();
        final MyChangesPanel panel = checked(() -> changes);
        assertSame(panel.getView().getElements(), panel.getPreferredFocus());
        assertEquals("1 method got worse · 1 new method beyond a threshold · 1 method got better",
                panel.getPreferredFocus().getAccessibleContext().getAccessibleDescription());
    }

    public void testTheCheckBeforeEachCommitIsOfferedHere() {
        final MyChangesPanel panel = checked(List::of);
        assertFalse("off until the user asks for it", panel.getHeader().getBeforeCommit().isSelected());
        final List<ChangedText> changes = mixed();
        final MyChangesPanel withChanges = checked(() -> changes);
        assertTrue(withChanges.getHeader().getBeforeCommit().isVisible());
        withChanges.getHeader().getBeforeCommit().doClick();
        assertTrue(StauMetroConfig.getInstance().isCheckBeforeCommit());
        withChanges.getHeader().getBeforeCommit().doClick();
        assertFalse(StauMetroConfig.getInstance().isCheckBeforeCommit());
    }

    // The name of the element says more than how many values more it has
    public void testWithoutRoomForAllARowSaysOnlyItsFirstValue() {
        final List<ChangedText> changes = List.of(changed("p/Shop.java", PACKAGE + type("Shop", method("sell", 5, "x")),
                PACKAGE + type("Shop", method("sell", 30, "x"))));
        final MyChangesPanel panel = checked(() -> changes);
        Languages.english(() -> {
            final ChangeList list = panel.getView().getElements();
            final String whole = ChangesTexts.change(list.getSelectedValue());
            final String first = ChangesTexts.first(list.getSelectedValue());
            assertTrue(whole, whole.startsWith(first + ", and "));
            list.setSize(2000, 300);
            assertTrue(textsOfTheFirstRow(list).contains(whole));
            list.setSize(JBUI.scale(465), 300);
            final ElementRow row = new ElementRow(false);
            row.show(list, false, EmptyIcon.ICON_16, "", list.getSelectedValue().element(), "x".repeat(200), whole, 0);
            row.fit(list.getWidth(), first);
            assertTrue(textsOf(row).contains(first));
            assertTrue(row.getAccessibleContext().getAccessibleName().contains(whole));
        });
    }

    private static List<String> textsOfTheFirstRow(ChangeList list) {
        return textsOf(list.getCellRenderer().getListCellRendererComponent(list, list.getSelectedValue(), 0, false,
                false));
    }

    private static List<String> textsOf(Component row) {
        return UIUtil.findComponentsOfType((JComponent) row, JLabel.class).stream().map(JLabel::getText).toList();
    }

    public void testTheTabIsOneAfterThatOfTheCurrentFileAndCanBeClosed() {
        final ToolWindow toolWindow = new ToolWindowHeadlessManagerImpl.MockToolWindow(getProject());
        Disposer.register(getTestRootDisposable(), toolWindow.getDisposable());
        final ContentManager contents = toolWindow.getContentManager();
        contents.addContent(ContentFactory.getInstance().createContent(new JLabel("results"), "results", false));
        CurrentFileTab.addTo(toolWindow);
        final List<MyChangesPanel> opened = new ArrayList<>();
        Languages.english(() -> {
            MyChangesTab.openIn(toolWindow, opened::add);
            MyChangesTab.openIn(toolWindow, opened::add);
        });
        assertEquals(2, opened.size());
        assertSame("the same tab again", opened.getFirst(), opened.getLast());
        assertEquals(3, contents.getContentCount());
        final Content tab = contents.getContent(1);
        assertSame(tab, MyChangesTab.find(contents));
        assertEquals("My Changes", tab.getDisplayName());
        assertTrue(tab.isCloseable());
        assertSame(tab, contents.getSelectedContent());
        contents.removeContent(tab, true);
        assertNull(MyChangesTab.find(contents));
    }

    // At a side of the IDE the tool window is narrow: nothing of the header is out of it nor over something else
    public void testTheHeaderFitsInANarrowToolWindow() {
        final List<ChangedText> changes = mixed();
        final MyChangesPanel panel = checked(() -> changes);
        final ChangesHeader header = panel.getHeader();
        for (final int width : new int[]{JBUI.scale(300), JBUI.scale(1000)}) {
            // the text takes its lines once it knows its width
            for (int pass = 0; pass < 3; pass++) {
                panel.setSize(width, JBUI.scale(400));
                UIUtil.uiTraverser(panel).forEach(Component::doLayout);
            }
            assertEquals("no room to spare", header.getPreferredSize().height, header.getHeight());
            final Rectangle option = in(header, header.getBeforeCommit());
            final Rectangle again = in(header, header.getAgain());
            assertTrue(option + " in " + width, option.x + option.width <= width && again.x + again.width <= width);
            assertFalse(option + " and " + again, option.intersects(again));
            assertTrue("the option is whole", option.width >= header.getBeforeCommit().getPreferredSize().width);
            final WrappingLabel summary = UIUtil.findComponentOfType(header, WrappingLabel.class);
            assertTrue("every line of the summary", summary.getHeight() >= summary.getPreferredSize().height);
        }
    }

    private static Rectangle in(JComponent parent, JComponent part) {
        return SwingUtilities.convertRectangle(part.getParent(), part.getBounds(), parent);
    }

    public void testItFollowsTheLanguageOfThePlugin() {
        final List<ChangedText> changes = mixed();
        final MyChangesPanel panel = checked(() -> changes);
        assertEquals("Check metrics before each commit", panel.getHeader().getBeforeCommit().getText());
        Languages.spanish(() -> {
            getProject().getMessageBus().syncPublisher(FileMetricsListener.TOPIC).fileMetricsChanged();
            waitFor(panel);
        });
        assertEquals("Comprobar las métricas antes de cada commit", panel.getHeader().getBeforeCommit().getText());
        assertTrue(panel.getHeader().getSummary(), panel.getHeader().getSummary().startsWith("1 método ha empeorado"));
        assertEquals("Clases y métodos cuyas métricas han cambiado",
                panel.getView().getElements().getAccessibleContext().getAccessibleName());
    }

    public void testItIsSaidInSpanishToo() {
        final List<ChangedText> changes = mixed();
        local.are(() -> changes);
        final MyChangesPanel panel = Languages.spanish(() -> new MyChangesPanel(getProject()));
        Disposer.register(getTestRootDisposable(), panel);
        Languages.spanish(() -> {
            panel.checkWorkingCopy();
            waitFor(panel);
        });
        assertTrue(panel.getHeader().getSummary(), panel.getHeader().getSummary().startsWith("1 método ha empeorado"));
    }

    // A part of the comparison may have been judged with the thresholds of before
    public void testNewThresholdsStartAgainTheComparisonThatIsOnItsWay() {
        final List<ChangedText> changes = mixed();
        final AtomicInteger asked = new AtomicInteger();
        final AtomicBoolean cancelled = new AtomicBoolean();
        final MyChangesPanel panel = checked(() -> {
            if (asked.incrementAndGet() == 1) {
                try {
                    // the thresholds change while the first one runs
                    ApplicationManager.getApplication().invokeAndWait(() -> Languages.english(() -> getProject()
                            .getMessageBus().syncPublisher(FileMetricsListener.TOPIC).fileMetricsChanged()),
                            ModalityState.any());
                } finally {
                    cancelled.set(ProgressManager.getInstance().getProgressIndicator().isCanceled());
                }
            }
            return changes;
        });
        assertEquals("with its own changes, not with those of the last one", 2, asked.get());
        assertTrue("the first one ends without a report", cancelled.get());
        assertEquals("1 method got worse · 1 new method beyond a threshold · 1 method got better",
                panel.getHeader().getSummary());
    }

    // It would take the keyboard focus from the list
    public void testOtherValuesDoNotTakeTheElementsOutOfTheTab() {
        final List<ChangedText> changes = mixed();
        final MyChangesPanel panel = checked(() -> changes);
        final MyChangesView view = panel.getView();
        final List<Component> removed = new ArrayList<>();
        panel.addContainerListener(new ContainerAdapter() {
            @Override
            public void componentRemoved(ContainerEvent event) {
                removed.add(event.getChild());
            }
        });
        Languages.english(() -> {
            getProject().getMessageBus().syncPublisher(FileMetricsListener.TOPIC).fileMetricsChanged();
            waitFor(panel);
        });
        assertSame(view, panel.getView());
        assertEmpty(removed);

        // out of the tab, it still follows the theme of the IDE
        local.are(List::of);
        Languages.english(() -> {
            panel.checkWorkingCopy();
            waitFor(panel);
        });
        assertNull(panel.getView());
        assertTrue(UIUtil.uiTraverser(panel).toList().contains(view));
    }

    // "Nothing got worse" would not be all the truth without it
    public void testFilesWithConflictsAreSaid() {
        final PsiFile inConflict = myFixture.addFileToProject("p/Shop.java", PACKAGE + "<<<<<<< HEAD\n");
        final ChangedText conflict = ChangedText.inConflict(inConflict.getVirtualFile());
        assertEquals("Not compared, as they have conflicts that are not resolved: Shop.java.",
                checked(() -> List.of(conflict)).getMessage());

        final ChangedText fine = changed("p/Till.java", PACKAGE + type("Till", method("sell", 2, "x")),
                PACKAGE + type("Till", method("sell", 3, "x")));
        final MyChangesPanel panel = checked(() -> List.of(conflict, fine));
        assertEquals("Nothing got worse · 1 file with conflicts not compared", panel.getHeader().getSummary());
        assertEquals("None of your changes takes a value beyond a threshold, or further beyond it. "
                + "Not compared, as they have conflicts that are not resolved: Shop.java.", panel.getMessage());
    }

    public void testMetricsThatFailedAreSaid() {
        final ChangesReport report = new ChangesReport(List.of(), 1, 0, "Quick health check", true, List.of(), List.of(),
                List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY));
        Languages.english(() -> {
            assertEquals("Nothing got worse · 1 metric not calculated", ChangesTexts.summary(report));
            assertEquals("None of your changes takes a value beyond a threshold, or further beyond it. Some values of "
                    + "these metrics could not be calculated, so it is not known whether they got worse: Cyclomatic "
                    + "Complexity. The IDE log has the details.", ChangesTexts.message(report));
        });
        Languages.spanish(() ->
                assertEquals("Nada ha empeorado · 1 métrica sin calcular", ChangesTexts.summary(report)));
    }
}
