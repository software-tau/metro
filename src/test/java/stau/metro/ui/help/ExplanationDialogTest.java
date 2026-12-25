package stau.metro.ui.help;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.UiInterceptors;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.help.RowContext;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;

import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLDocument;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class ExplanationDialogTest extends BasePlatformTestCase {

    private static final Metric CYCLOMATIC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric LINES = MethodMetrics.LINES_OF_CODE;
    private static final Metric PARAMETERS = MethodMetrics.NUM_PARAMETERS;

    private ExplanationDialog dialog;
    // The metrics as a profile with thresholds of its own has them
    private final Map<Metric, MetricInstance> profile = new HashMap<>();

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        dialog = new ExplanationDialog(getProject());
        final MetricInstance cyclomatic = new MetricInstance(CYCLOMATIC);
        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(3));
        profile.put(CYCLOMATIC, cyclomatic);
        final MetricInstance lines = new MetricInstance(LINES);
        lines.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(7));
        profile.put(LINES, lines);
        profile.put(PARAMETERS, new MetricInstance(PARAMETERS));
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            Disposer.dispose(dialog.getDisposable());
        } finally {
            super.tearDown();
        }
    }

    // Shows the explanation without a window: the dialog stays, to be read and to follow its links
    private void show(Metric metric, RowContext row) {
        UiInterceptors.register(new UiInterceptors.UiInterceptor<>(ExplanationDialog.class) {
            @Override
            protected void doIntercept(@NotNull ExplanationDialog shown) {
            }
        });
        english(() -> dialog.show(profile.get(metric), row, profile::get));
    }

    private void follow(String target) {
        final JEditorPane pane = dialog.descriptionPane();
        english(() -> pane.fireHyperlinkUpdate(
                new HyperlinkEvent(pane, HyperlinkEvent.EventType.ACTIVATED, null, target)));
    }

    private String text() {
        return ShownExplanation.read(dialog).text();
    }

    public void testTheExplanationHasTheNameOfTheMetricTheThresholdsInForceAndTheRow() {
        final MetricInstance instance = profile.get(CYCLOMATIC);

        show(CYCLOMATIC, RowContext.of(instance, "A.a()", 4));

        assertEquals(CYCLOMATIC.getDisplayName(), dialog.getTitle());
        assertTrue(text(), text().contains("Warning > 3 (custom threshold)"));
        assertTrue(text(), text().contains("A.a()\n4: beyond the warning threshold (> 3)"));
    }

    public void testAnExplanationAskedFromNoRowHasNoRowLine() {
        show(CYCLOMATIC, null);

        assertTrue(text(), text().contains("Warning > 3 (custom threshold)"));
        assertFalse(text(), text().contains("A.a()"));
    }

    // The explanation of the metric linked takes the place of the one shown: with the thresholds of the same profile,
    // and without the row, which was of the other metric
    public void testALinkToAnotherMetricShowsItInTheSameDialog() {
        show(CYCLOMATIC, RowContext.of(profile.get(CYCLOMATIC), "A.a()", 4));

        follow("metric:" + LINES.getId());

        assertEquals(LINES.getDisplayName(), dialog.getTitle());
        assertTrue(text(), text().contains("Warning > 7 (custom threshold)"));
        assertFalse(text(), text().contains("A.a()"));
        assertEquals(0, dialog.descriptionPane().getCaretPosition());
    }

    public void testALinkToAMetricThatIsNotRegisteredChangesNothing() {
        show(CYCLOMATIC, RowContext.of(profile.get(CYCLOMATIC), "A.a()", 4));
        final String before = text();

        follow("metric:no.such.metric");

        assertEquals(CYCLOMATIC.getDisplayName(), dialog.getTitle());
        assertEquals(before, text());
    }

    private void press(String key) {
        for (final AnAction action : dialog.buttons()) {
            if (Arrays.asList(action.getShortcutSet().getShortcuts()).contains(KeyboardShortcut.fromString(key))) {
                english(() -> action.actionPerformed(TestActionEvent.createTestEvent(action)));
            }
        }
    }

    private void goBack() {
        press("LEFT");
    }

    private void goForward() {
        press("RIGHT");
    }

    // Whether the buttons of the window are enabled: Back, Forward
    private List<Boolean> enabledButtons() {
        final List<Boolean> enabled = new ArrayList<>();
        for (final AnAction action : dialog.buttons()) {
            final AnActionEvent event = AnActionEvent.createEvent(action, DataContext.EMPTY_CONTEXT, null,
                    "ExplanationDialogTest", ActionUiKind.TOOLBAR, null);
            action.update(event);
            enabled.add(event.getPresentation().isEnabled());
        }
        return enabled;
    }

    // The explanation the reader came from: with its title, its thresholds and the line of its row
    public void testBackReturnsToTheMetricWithItsRow() {
        show(CYCLOMATIC, RowContext.of(profile.get(CYCLOMATIC), "A.a()", 4));
        assertEquals(List.of(false, false), enabledButtons());
        follow("metric:" + LINES.getId());
        assertEquals(List.of(true, false), enabledButtons());

        goBack();

        assertEquals(CYCLOMATIC.getDisplayName(), dialog.getTitle());
        assertEquals(CYCLOMATIC.getDisplayName(),
                dialog.descriptionPane().getAccessibleContext().getAccessibleName());
        assertTrue(text(), text().contains("Warning > 3 (custom threshold)"));
        assertTrue(text(), text().contains("A.a()\n4: beyond the warning threshold (> 3)"));
        assertEquals(List.of(false, true), enabledButtons());
    }

    public void testForwardReturnsToTheMetricLeftWithBack() {
        show(CYCLOMATIC, RowContext.of(profile.get(CYCLOMATIC), "A.a()", 4));
        follow("metric:" + LINES.getId());
        goBack();

        goForward();

        assertEquals(LINES.getDisplayName(), dialog.getTitle());
        assertTrue(text(), text().contains("Warning > 7 (custom threshold)"));
        assertFalse(text(), text().contains("A.a()"));
        assertEquals(List.of(true, false), enabledButtons());
    }

    public void testALinkFollowedAfterGoingBackDropsTheMetricsForward() {
        show(CYCLOMATIC, null);
        follow("metric:" + LINES.getId());
        goBack();

        follow("metric:" + PARAMETERS.getId());

        assertEquals(PARAMETERS.getDisplayName(), dialog.getTitle());
        assertEquals(List.of(true, false), enabledButtons());
        goBack();
        assertEquals(CYCLOMATIC.getDisplayName(), dialog.getTitle());
        assertEquals(List.of(false, true), enabledButtons());
    }

    // Nothing happens, and the shortcut does not go on to Back of the IDE, which would move the editor behind
    public void testAShortcutWithNowhereToGoIsTakenAndDoesNothing() {
        show(CYCLOMATIC, null);
        final String before = text();

        for (final AnAction action : dialog.buttons()) {
            final AnActionEvent event = TestActionEvent.createTestEvent(action);
            action.update(event);
            assertTrue(event.getPresentation().isEnabled());
            english(() -> action.actionPerformed(event));
        }

        assertEquals(before, text());
        assertEquals(CYCLOMATIC.getDisplayName(), dialog.getTitle());
    }

    public void testALinkToAMetricThatIsNotRegisteredIsNoPlaceToGoBackFrom() {
        show(CYCLOMATIC, null);

        follow("metric:no.such.metric");

        assertEquals(List.of(false, false), enabledButtons());
    }

    // The reader is where he was in the text, at the link he followed, and a metric opened by a link is read from its
    // start
    public void testBackAndForwardReturnToTheReadingPosition() {
        final JEditorPane pane = dialog.descriptionPane();
        show(CYCLOMATIC, null);
        layOut(300);
        pane.setCaretPosition(400);
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        scrollTo(180);

        follow("metric:" + LINES.getId());
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(0, viewport().getViewPosition().y);
        assertEquals(0, pane.getCaretPosition());
        scrollTo(60);

        goBack();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(180, viewport().getViewPosition().y);
        assertEquals(400, pane.getCaretPosition());

        goForward();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(60, viewport().getViewPosition().y);
    }

    // A key held down goes through several metrics before the window scrolls to the place of the first
    public void testThePlaceOfAMetricIsKeptWhenItIsLeftAtOnce() {
        show(CYCLOMATIC, null);
        layOut(300);
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        scrollTo(180);
        follow("metric:" + LINES.getId());
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        scrollTo(60);

        goBack();
        goForward();
        goBack();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(180, viewport().getViewPosition().y);

        goForward();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(60, viewport().getViewPosition().y);
    }

    // The line of the link followed, not the pixels: with another width the text has other lines
    public void testTheReadingPositionIsKeptInAWindowResizedMeanwhile() throws Exception {
        final JEditorPane pane = dialog.descriptionPane();
        show(CYCLOMATIC, null);
        layOut(300);
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        pane.setCaretPosition(600);
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        final double line = pane.modelToView2D(600).getY();
        scrollTo((int) line - 40);

        follow("metric:" + LINES.getId());
        layOut(500);
        goBack();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();

        final double lineNow = pane.modelToView2D(600).getY();
        assertTrue(line + " px, now " + lineNow, lineNow < line);
        assertEquals((int) lineNow - 40, viewport().getViewPosition().y);
    }

    private JViewport viewport() {
        return (JViewport) dialog.descriptionPane().getParent();
    }

    private void scrollTo(int y) {
        viewport().setViewPosition(new Point(0, y));
    }

    // A window of this width and 100 px high, with the text as long as it needs
    private void layOut(int width) {
        final JEditorPane pane = dialog.descriptionPane();
        viewport().setSize(width, 100);
        pane.setSize(width, Integer.MAX_VALUE);
        pane.setSize(width, pane.getPreferredSize().height);
        assertTrue(pane.getHeight() + " px", pane.getHeight() > 400);
    }

    // Those of the IDE for its editors, and the arrows, as in Quick Documentation
    public void testBackAndForwardHaveTheShortcutsOfTheIde() {
        final List<AnAction> actions = dialog.buttons();

        assertShortcuts(actions.get(0), IdeActions.ACTION_GOTO_BACK, "LEFT");
        assertShortcuts(actions.get(1), IdeActions.ACTION_GOTO_FORWARD, "RIGHT");
    }

    private static void assertShortcuts(AnAction action, String ideAction, String arrow) {
        final List<Shortcut> shortcuts = List.of(action.getShortcutSet().getShortcuts());
        final Shortcut[] ofTheIde = ActionManager.getInstance().getAction(ideAction).getShortcutSet().getShortcuts();
        assertTrue(ofTheIde.length > 0);
        assertTrue(shortcuts.toString(), shortcuts.containsAll(List.of(ofTheIde)));
        assertTrue(shortcuts.toString(), shortcuts.contains(KeyboardShortcut.fromString(arrow)));
    }

    public void testBackAndForwardSayWhatTheyDoInTheLanguageOfThePlugin() {
        final ExplanationDialog inSpanish = spanish(() -> new ExplanationDialog(getProject()));
        final ExplanationDialog inEnglish = english(() -> new ExplanationDialog(getProject()));
        try {
            assertEquals(List.of("Atrás: Volver a la métrica desde la que llegaste",
                    "Adelante: Volver a la métrica que dejaste con «Atrás»"), texts(inSpanish));
            assertEquals(List.of("Back: Return to the metric you came from",
                    "Forward: Return to the metric you left with Back"), texts(inEnglish));
        } finally {
            Disposer.dispose(inSpanish.getDisposable());
            Disposer.dispose(inEnglish.getDisposable());
        }
    }

    private static List<String> texts(ExplanationDialog dialog) {
        return dialog.buttons().stream().map(AnAction::getTemplatePresentation)
                .map(presentation -> presentation.getText() + ": " + presentation.getDescription()).toList();
    }

    // The window opens with the focus in its text, and Tab and Enter follow a link as a click does
    public void testALinkIsFollowedWithTheKeyboard() {
        final JEditorPane pane = dialog.descriptionPane();
        assertSame(pane, dialog.getPreferredFocusedComponent());
        show(CYCLOMATIC, RowContext.of(profile.get(CYCLOMATIC), "A.a()", 4));
        HelpPane.show("<html><body><p>See <a href=\"metric:" + LINES.getId() + "\">Lines</a>.</p></body></html>", pane);

        assertTrue(PressedKey.in(pane, "TAB"));
        assertTrue(english(() -> PressedKey.in(pane, "ENTER")));

        assertEquals(LINES.getDisplayName(), dialog.getTitle());
        goBack();
        assertEquals(CYCLOMATIC.getDisplayName(), dialog.getTitle());
        assertTrue(text(), text().contains("A.a()\n4: beyond the warning threshold (> 3)"));
    }

    // Swing breaks the line with Enter also in a text that cannot be edited, and OK would not get the key
    public void testAtNoLinkEnterGoesOnToTheDefaultButton() {
        final JEditorPane pane = dialog.descriptionPane();
        show(CYCLOMATIC, null);

        assertFalse(PressedKey.in(pane, "ENTER"));
        assertFalse(SwingUtilities.processKeyBindings(
                new KeyEvent(pane, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_ENTER, '\n')));
    }

    // What a click on a link of a page gives the listener: the pane has no URL for a link to a metric, only the text of
    // its target
    public void testALinkToAMetricKeepsItsTargetInThePane() {
        final JEditorPane pane = dialog.descriptionPane();
        HelpPane.show("<html><body><p>See <a href=\"metric:" + LINES.getId() + "\">" + LINES.getDisplayName()
                + "</a>.</p></body></html>", pane);

        final HTMLDocument.Iterator links = ((HTMLDocument) pane.getDocument()).getIterator(HTML.Tag.A);

        assertTrue(links.isValid());
        final String target = (String) links.getAttributes().getAttribute(HTML.Attribute.HREF);
        assertEquals("metric:" + LINES.getId(), target);
        show(CYCLOMATIC, null);
        follow(target);
        assertEquals(LINES.getDisplayName(), dialog.getTitle());
    }

    // A window never resized opens taller than wide, and no wider than its lines can be read
    public void testTheDialogOpensTallerThanWideAndNoWiderThanALineCanBeRead() {
        final JScrollPane scroll = (JScrollPane) dialog.descriptionPane().getParent().getParent();

        final Dimension size = scroll.getPreferredSize();

        assertEquals(JBUI.scale(540), size.width);
        assertEquals(JBUI.scale(560), size.height);
        assertTrue(size.width <= JBUI.scale(560));
        assertEquals(JBUI.insets(8, 12), dialog.descriptionPane().getInsets());
    }
}
