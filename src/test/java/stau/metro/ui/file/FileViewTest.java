package stau.metro.ui.file;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.ColorUtil;
import com.intellij.ui.components.ActionLink;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.breakdown.MetricBreakdown;
import stau.metro.breakdown.ShownBreakdown;
import stau.metro.changes.FakeChanges;
import stau.metro.editor.LiveValue;
import stau.metro.editor.MeasuredElement;
import stau.metro.newcode.FakeBase;
import stau.metro.newcode.NewCode;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Languages;
import stau.metro.ui.WrappingLabel;
import stau.metro.ui.help.ShownExplanation;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.KeyStroke;
import javax.swing.ListModel;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.font.TextAttribute;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

/// The elements of a file and the metrics of the selected one.
public class FileViewTest extends FileFixture {

    private int asked = 0;

    @Override
    protected void tearDown() throws Exception {
        try {
            StauMetroConfig.getInstance().setCurrentFileInCodeOrder(false);
            StauMetroConfig.getInstance().setCurrentFileEveryMetric(false);
            StauMetroConfig.getInstance().setOnlyNewCode(false);
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    private FileView view(int width, int height) {
        final FileView view = Languages.english(() -> new FileView(getProject(), () -> asked++));
        size(view, width, height);
        return view;
    }

    private static void size(FileView view, int width, int height) {
        view.setSize(width, height);
        for (int pass = 0; pass < 3; pass++) {
            UIUtil.uiTraverser(view).forEach(Component::doLayout);
        }
    }

    private static void show(FileView view, FileState state, int caret) {
        Languages.english(() -> view.show(state, caret));
    }

    private static <T> List<T> rows(JList<T> list) {
        final ListModel<T> model = list.getModel();
        return IntStream.range(0, model.getSize()).mapToObj(model::getElementAt).toList();
    }

    private static List<String> names(FileView view) {
        return rows(view.getElements()).stream().map(MeasuredElement::name).toList();
    }

    private static List<String> metrics(FileView view) {
        return rows(view.getMetrics()).stream().map(value -> value.metric().getAbbreviation()).toList();
    }

    private static String selected(FileView view) {
        return view.getElements().getSelectedValue().name();
    }

    public void testTheWorstGoesFirstAndIsSelected() {
        final FileView view = view(900, 260);
        show(view, stateOf(myFixture.configureByText("Shop.java", SHOP), false), -1);
        assertEquals("3 of 4 elements beyond a threshold", view.getSummary().getText());
        assertEquals(List.of("tangled(int)", "Shop", "branchy(int)", "fine(int)"), names(view));
        assertEquals("tangled(int)", selected(view));
        assertTrue(metrics(view).toString(), metrics(view).containsAll(List.of("v(G)", "CogC")));
        assertTrue(rows(view.getMetrics()).stream().allMatch(LiveValue::isJudged));
    }

    public void testTheOrderOfTheCodeIsKept() {
        StauMetroConfig.getInstance().setCurrentFileInCodeOrder(true);
        final FileView view = view(900, 260);
        show(view, stateOf(myFixture.configureByText("Shop.java", SHOP), false), SHOP.indexOf("branchy") + 40);
        assertEquals(List.of("Shop", "fine(int)", "branchy(int)", "tangled(int)"), names(view));
        assertEquals("the element of the caret", "branchy(int)", selected(view));
        assertEquals(FileView.Order.CODE, view.getOrder().getSelectedItem());
    }

    // The view has its values before the tool window gives it a size, and the rows are higher when it is narrow
    public void testAFileOpensWithTheWorstElementInView() {
        final StringBuilder code = new StringBuilder("package p;\n\npublic class Shop {\n");
        for (int i = 0; i < 12; i++) {
            code.append(branches("tangled" + i, 40 - i));
        }
        final PsiFile file = myFixture.configureByText("Shop.java", code.append("}\n").toString());
        final FileState state = stateOf(file, false);
        for (final int width : new int[]{900, 300}) {
            final int height = width == 900 ? 200 : 360;
            for (final int row : new int[]{1, 11}) {
                final FileView view = Languages.english(() -> new FileView(getProject(), () -> asked++));
                show(view, state, code.indexOf("tangled" + (row - 1)));
                size(view, width, height);
                PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
                size(view, width, height);
                PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
                final ElementList elements = view.getElements();
                final String where = "row " + row + " at a width of " + width + ": " + elements.getVisibleRect();
                assertEquals(where, row, elements.getSelectedIndex());
                assertTrue(where, elements.getVisibleRect().contains(elements.getCellBounds(row, row)));
                if (row == 1) {
                    assertEquals(where, 0, elements.getVisibleRect().y);
                }
            }
        }
    }

    public void testNewValuesKeepTheSelection() {
        final FileView view = view(900, 260);
        final PsiFile file = myFixture.configureByText("Shop.java", SHOP);
        show(view, stateOf(file, false), -1);
        view.getElements().setSelectedIndex(3);
        view.getMetrics().setSelectedIndex(1);
        final String metric = view.getMetrics().getSelectedValue().metric().getId();

        myFixture.getEditor().getCaretModel().moveToOffset(SHOP.indexOf("if (a == 0)"));
        for (int i = 0; i < 30; i++) {
            myFixture.type("if (a > " + (100 + i) + ") a--; ");
        }
        PsiDocumentManager.getInstance(getProject()).commitAllDocuments();
        show(view, stateOf(file, false), -1);

        assertEquals("the worst now", "fine(int)", names(view).getFirst());
        assertEquals("fine(int)", selected(view));
        assertEquals(metric, view.getMetrics().getSelectedValue().metric().getId());
    }

    public void testTheRowFollowsTheCaretAndAClickedClassIsNotLeftForItsInitialization() {
        final String text = "package p\n\nclass Shop(a: Int) {\n    init {\n        println(a)\n    }\n"
                + "    fun run() {\n        println()\n    }\n}\n";
        final FileView view = view(900, 260);
        show(view, stateOf(myFixture.configureByText("Shop.kt", text), false), -1);
        view.followCaret(text.indexOf("println()"));
        assertEquals("run()", selected(view));
        view.followCaret(text.indexOf("package"));
        assertEquals("outside of them the last one stays", "run()", selected(view));
        view.followCaret(text.indexOf("println(a)"));
        assertEquals("Shop", selected(view));

        final int initialization = names(view).indexOf("initialization");
        view.getElements().setSelectedIndex(initialization);
        view.followCaret(rows(view.getElements()).get(initialization).offset());
        assertEquals("initialization", selected(view));
    }

    public void testAClickAndEnterGoToTheCode() {
        final PsiFile file = myFixture.configureByText("Shop.java", SHOP);
        final FileView view = view(900, 260);
        show(view, stateOf(file, false), -1);
        click(view.getElements(), 2, 40, 1);
        assertEquals(SHOP.indexOf("branchy"), myFixture.getEditor().getCaretModel().getOffset());
        view.getElements().setSelectedIndex(3);
        view.goToSelected(true);
        assertEquals(SHOP.indexOf("fine"), myFixture.getEditor().getCaretModel().getOffset());
    }

    private static void click(JList<?> list, int row, int x, int count) {
        final Rectangle cell = list.getCellBounds(row, row);
        for (final int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
            list.dispatchEvent(new MouseEvent(list, id, 0, 0, cell.x + x, cell.y + cell.height / 2, count, false,
                    MouseEvent.BUTTON1));
        }
    }

    // The number of a hint does the same
    public void testTheValueOfAMetricOpensWhatAddsUpToIt() {
        final FileView view = view(900, 260);
        show(view, stateOf(myFixture.configureByText("Shop.java", SHOP), false), -1);
        final int row = metrics(view).indexOf("v(G)");
        final MetricList list = view.getMetrics();
        final Rectangle cell = list.getCellBounds(row, row);
        final int middle = cell.y + cell.height / 2;
        assertNull("the icon", list.linkAt(new Point(cell.x + 10, middle)));
        assertNull("the threshold", list.linkAt(new Point(cell.x + cell.width - 30, middle)));
        assertEquals(MetricList.Link.NAME, list.linkAt(new Point(cell.x + 60, middle)));
        final int value = xOfTheValue(list, row);
        assertEquals(MetricList.Link.VALUE, list.linkAt(new Point(cell.x + value, middle)));
        final ShownBreakdown shown = Languages.english(() -> ShownBreakdown.of(() -> click(list, row, value, 1)));
        assertNotNull(shown);
        assertEquals("Cyclomatic Complexity " + list.getSelectedValue().shown(), shown.title());
        assertEquals("p.Shop.tangled(int)", shown.element());
    }

    // The first link from the right, from the middle of the row
    private static int xOfTheValue(MetricList list, int row) {
        final Rectangle cell = list.getCellBounds(row, row);
        for (int x = cell.width; x > 0; x--) {
            if (list.linkAt(new Point(cell.x + x, cell.y + cell.height / 2)) == MetricList.Link.VALUE) {
                return x - 4;
            }
        }
        throw new AssertionError("no link in the value of " + list.getModel().getElementAt(row));
    }

    public void testTheNameOfAMetricOpensItsHelp() {
        final FileView view = view(900, 260);
        show(view, stateOf(myFixture.configureByText("Shop.java", SHOP), false), -1);
        for (final String metric : List.of("v(G)", "NCLOC")) {
            final int row = metrics(view).indexOf(metric);
            final ShownExplanation shown = Languages.english(() -> ShownExplanation.of(() -> {
                click(view.getMetrics(), row, 60, 1);
                NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
            }));
            assertNotNull(metric, shown);
            assertEquals(metric.equals("NCLOC") ? "Source Lines of Code" : "Cyclomatic Complexity", shown.title());
            assertTrue(shown.text(), shown.text().contains("p.Shop.tangled(int)"));
        }
    }

    // Blue says that there is something behind: not every number has it, and the names only show it under the mouse
    public void testOnlyTheValuesToldInPartsLookAsLinks() {
        final FileView view = view(900, 260);
        show(view, stateOf(myFixture.configureByText("Shop.java", SHOP), false), -1);
        final MetricList list = view.getMetrics();
        list.clearSelection();
        for (int row = 0; row < rows(list).size(); row++) {
            final LiveValue value = rows(list).get(row);
            final boolean link = MetricBreakdown.supports(value.metric()) && value.value() > 0;
            final Color color = labelOf(list, row, value.shown()).getForeground();
            assertEquals(value.toString(), link, color.equals(JBUI.CurrentTheme.Link.Foreground.ENABLED));
            assertEquals(UIUtil.getListForeground(false, false),
                    labelOf(list, row, value.metric().getDisplayName()).getForeground());
            final Rectangle cell = list.getCellBounds(row, row);
            final String tooltip = Languages.english(() -> list.getToolTipText(new MouseEvent(list,
                    MouseEvent.MOUSE_MOVED, 0, 0, cell.x + 60, cell.y + cell.height / 2, 0, false)));
            assertTrue(tooltip, tooltip.endsWith((link
                    ? "<br>Click the value to see what adds up to it, or the name to read about the metric"
                    : "<br>Click the name to read about the metric") + "</html>"));
        }

        final Rectangle first = list.getCellBounds(0, 0);
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_MOVED, 0, 0, first.x + 60,
                first.y + first.height / 2, 0, false));
        final String name = rows(list).getFirst().metric().getDisplayName();
        assertTrue(isUnderlined(labelOf(list, 0, name)));
        assertFalse(isUnderlined(labelOf(list, 1, rows(list).get(1).metric().getDisplayName())));
        assertEquals(Cursor.HAND_CURSOR, list.getCursor().getType());
        list.dispatchEvent(new MouseEvent(list, MouseEvent.MOUSE_EXITED, 0, 0, -1, -1, 0, false));
        assertFalse(isUnderlined(labelOf(list, 0, name)));
    }

    private static boolean isUnderlined(JLabel label) {
        return TextAttribute.UNDERLINE_ON.equals(label.getFont().getAttributes().get(TextAttribute.UNDERLINE));
    }

    private static JLabel labelOf(MetricList list, int row, String text) {
        final Component drawn = list.getCellRenderer().getListCellRendererComponent(list,
                list.getModel().getElementAt(row), row, list.isSelectedIndex(row), false);
        return UIUtil.findComponentsOfType((JComponent) drawn, JLabel.class).stream()
                .filter(label -> text.equals(label.getText())).findFirst().orElseThrow();
    }

    // The row of an element names its worst value: it is the first one of its metrics
    public void testTheMetricsBeyondAThresholdGoFirstTheWorstFirst() {
        final FileView view = view(900, 260);
        show(view, stateOf(myFixture.configureByText("Shop.java", SHOP), false), -1);
        for (int row = 0; row < names(view).size(); row++) {
            view.getElements().setSelectedIndex(row);
            final List<LiveValue> beyond = view.getElements().getSelectedValue().beyond();
            assertEquals(beyond, rows(view.getMetrics()).subList(0, beyond.size()));
        }
    }

    // Why the row is there is read at least as well as the rest of the row, above all in the one selected
    public void testTheReasonOfARowIsNotInTheColorOfTheHelpTexts() {
        final FileView view = view(900, 260);
        show(view, stateOf(myFixture.configureByText("Shop.java", SHOP), false), -1);
        final ElementList list = view.getElements();
        final Color text = UIUtil.getListForeground(true, false);
        assertEquals(text, ElementRow.quiet(list, true));
        final Color quiet = ElementRow.quiet(list, false);
        assertTrue(contrast(quiet, list.getBackground())
                > contrast(UIUtil.getContextHelpForeground(), list.getBackground()));
        assertTrue("and still quieter than the name", contrast(quiet, list.getBackground())
                < contrast(UIUtil.getListForeground(false, false), list.getBackground()));
    }

    private static double contrast(Color one, Color other) {
        return ColorUtil.getContrast(one, other);
    }

    // The menu that the keyboard asks for is of the selected row, also when it is out of view
    public void testTheKeyboardOpensTheMenuOfTheSelectedRow() {
        final FileView view = view(900, 260);
        show(view, stateOf(myFixture.configureByText("Shop.java", SHOP), false), -1);
        final ElementList list = view.getElements();
        final List<String> menus = new ArrayList<>();
        final RowMouse mouse = new RowMouse(list) {
            @Override
            void clicked(@NotNull MouseEvent event) {
            }

            @Override
            @NotNull DefaultActionGroup menu() {
                return new DefaultActionGroup();
            }

            @Override
            public void invokePopup(Component component, int x, int y) {
                menus.add(names(view).get(list.locationToIndex(new Point(x, y))) + " of " + selected(view));
            }
        };
        list.setSelectedIndex(2);
        // as the action Show Context Menu makes it, at the middle of the list
        final MouseEvent asked = new MouseEvent(list, MouseEvent.MOUSE_PRESSED, 0, 0, 5, 2, 1, true,
                MouseEvent.BUTTON3);
        mouse.mousePressed(asked);
        assertTrue(asked.isConsumed());
        mouse.mousePressed(new MouseEvent(list, MouseEvent.MOUSE_PRESSED, 0, InputEvent.BUTTON3_DOWN_MASK, 5, 2, 1,
                true, MouseEvent.BUTTON3));
        assertEquals(List.of("branchy(int) of branchy(int)", "tangled(int) of branchy(int)"), menus);
    }

    // The icon says it to who sees it
    public void testAnElementIsToldFromAnotherWithItsNameByWhatItIs() {
        final FileView view = view(900, 260);
        final String code = "package p;\n\nclass Shop {\n    Shop(int a) {\n    }\n}\n";
        Languages.english(() -> {
            view.show(stateOf(myFixture.configureByText("Shop.java", code), false), -1);
            final ElementList list = view.getElements();
            final List<String> said = rows(list).stream().map(element -> list.getCellRenderer()
                    .getListCellRendererComponent(list, element, 0, false, false).getAccessibleContext()
                    .getAccessibleName()).toList();
            assertEquals(List.of("Shop, class", "Shop(int), method"), said);
        });
    }

    public void testEveryMetricIsShownWhenItIsAskedFor() {
        final PsiFile file = myFixture.configureByText("Shop.java", SHOP);
        final FileView view = view(900, 260);
        show(view, stateOf(file, false), -1);
        final int judged = metrics(view).size();
        assertEquals("Show All Metrics", view.getEveryMetricLink().getText());

        Languages.english(() -> view.getEveryMetricLink().doClick());

        assertEquals(1, asked);
        assertTrue(StauMetroConfig.getInstance().isCurrentFileEveryMetric());
        show(view, stateOf(file, true), -1);
        assertTrue(metrics(view).size() > judged);
        assertEquals("Show Only Metrics with Thresholds", view.getEveryMetricLink().getText());
    }

    public void testCopyingAnElementAndAMetric() throws Exception {
        final FileView view = view(900, 260);
        show(view, stateOf(myFixture.configureByText("Shop.java", SHOP), false), -1);
        final List<String> copied = new ArrayList<>();
        for (final JComponent list : List.of(view.getElements(), view.getMetrics())) {
            view.getMetrics().setSelectedIndex(metrics(view).indexOf("v(G)"));
            Languages.english(() -> perform(list, "Copy"));
            copied.add(CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor));
        }
        assertTrue(copied.getFirst(), copied.getFirst().startsWith("p.Shop.tangled(int)\n"));
        assertEquals("p.Shop.tangled(int)\nCyclomatic Complexity 22: beyond the error threshold (> 20)",
                copied.getLast());
    }

    public void testCopyingThePromptOfAnElement() throws Exception {
        final FileView view = view(900, 260);
        final FileState state = stateOf(myFixture.configureByText("Shop.java", SHOP), false);
        show(view, state, -1);
        Languages.english(() -> {
            final DefaultActionGroup menu = new DefaultActionGroup();
            ValueDetails.addPromptTo(menu, Objects.requireNonNull(state.metrics()),
                    view.getElements().getSelectedValue(), view.getElements());
            final AnAction copy = menu.getChildActionsOrStubs()[0];
            copy.actionPerformed(TestActionEvent.createTestEvent(copy));
            NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
        });
        final String prompt = CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);
        assertTrue(prompt, prompt.startsWith("Refactor the method `p.Shop.tangled(int)` "));
        assertTrue(prompt, prompt.contains("- Cyclomatic Complexity: 22 (warning > 10, error > 20)."));
    }

    private static void perform(JComponent component, String name) {
        final var action = ActionUtil.getActions(component).stream()
                .filter(each -> name.equals(each.getTemplatePresentation().getText())).findFirst().orElseThrow();
        action.actionPerformed(TestActionEvent.createTestEvent(action));
    }

    public void testEnterIsForTheRows() {
        final FileView view = view(900, 260);
        final KeyStroke enter = KeyStroke.getKeyStroke("ENTER");
        for (final JComponent list : List.of(view.getElements(), view.getMetrics())) {
            assertTrue(ActionUtil.getActions(list).stream()
                    .flatMap(each -> List.of(each.getShortcutSet().getShortcuts()).stream())
                    .anyMatch(each -> each.toString().contains(enter.toString())));
        }
    }

    // Wide and low at the bottom, narrow and tall at a side
    public void testTheLayoutFollowsTheShape() {
        final FileView view = view(984, 260);
        show(view, stateOf(myFixture.configureByText("Shop.java", SHOP), false), -1);
        assertFalse(view.getSplitter().getOrientation());
        size(view, 300, 800);
        assertTrue("the metrics under the elements", view.getSplitter().getOrientation());
        for (final Component each : UIUtil.uiTraverser(view).filter(Component::isShowing)) {
            assertTrue(each.toString(), each.getWidth() <= 300);
        }
        final Rectangle summary = SwingUtilities.convertRectangle(view.getSummary().getParent(),
                view.getSummary().getBounds(), view);
        assertTrue("a line of its own: " + summary, summary.width >= view.getSummary().getPreferredSize().width
                && summary.width > 270);
        size(view, 500, 200);
        assertFalse("low: side by side, however narrow", view.getSplitter().getOrientation());
    }

    public void testAFileThatNoRunMeasuresSaysSo() {
        final FileView view = view(900, 260);
        final FileState state = stateOf(myFixture.configureByText("Shop.java", SHOP), false);
        show(view, state, -1);
        assertEquals("Thresholds of the profile 'Quick health check'. Coupling and inheritance metrics need the whole "
                + "project.", note(view));
        show(view, FileState.measured(state.file(), state.metrics(), false), -1);
        assertEquals("Thresholds of the profile 'Quick health check'. A run does not measure this file: it is generated, "
                        + "or outside the sources of the project.",
                note(view));
    }

    // Only the elements with a line that is not in the version before; the rest is counted, with a way to see it
    public void testWithOnlyTheNewCodeItSaysHowMuchItLeavesOut() {
        final FakeBase base = FakeBase.install(getTestRootDisposable()).was("main", SHOP);
        final PsiFile file = myFixture.configureByText("Shop.java", SHOP.replaceFirst("a\\+\\+", "a--"));
        final FileView view = view(900, 260);
        show(view, stateOf(file, false), -1);
        assertNull("without the option", view.getNewCode());
        assertFalse(view.getOnlyNewCode().isSelected());

        NewCode.setOn(true);
        show(view, newStateOf(file), -1);
        assertTrue(view.getOnlyNewCode().isSelected());
        assertEquals("2 of 4 elements have changed since main", view.getNewCode());
        assertEquals(List.of("Shop", "fine(int)"), names(view));
        assertEquals("1 of 2 elements beyond a threshold", view.getSummary().getText());

        base.was(null, file.getText());
        NewCode.versionsChanged(getProject());
        PlatformTestUtil.waitWithEventsDispatching("nothing new", () -> newStateOf(file).metrics().elements().isEmpty(),
                30);
        show(view, newStateOf(file), -1);
        assertEquals("0 of 4 elements have changed since the last commit", view.getNewCode());
        assertEquals("Nothing has changed here since the last commit", view.getElements().getEmptyText().getText());
        assertEquals("", view.getSummary().getText());

        view.getOnlyNewCode().doClick();
        assertFalse("the option is the way back to all of them", NewCode.isOn());
    }

    public void testAFileOutOfVersionControlIsShownWholeAndSaysWhy() {
        FakeBase.install(getTestRootDisposable());
        final PsiFile file = myFixture.configureByText("Shop.java", SHOP);
        final FileView view = view(900, 260);
        NewCode.setOn(true);
        show(view, newStateOf(file), -1);
        assertEquals("Shop.java is not under version control, so all its elements are shown.", view.getNewCode());
        assertEquals(4, names(view).size());
    }

    // The state as [LiveFile] reads it with the option, once the version to compare with is known
    private FileState newStateOf(PsiFile file) {
        final FileState state = stateOf(file, false);
        final NewCode.InFile[] code = {null};
        PlatformTestUtil.waitWithEventsDispatching("the version to compare with", () -> {
            code[0] = ReadAction.computeBlocking(() -> NewCode.getInstance(getProject()).of(file));
            return code[0].state() != NewCode.State.PENDING;
        }, 30);
        return FileState.onlyNew(state.file(), state.metrics(), true, code[0]);
    }

    public void testMyChangesCanBeCheckedFromHere() {
        final PsiFile file = myFixture.configureByText("Shop.java", SHOP);
        final FileView without = view(900, 260);
        final FakeChanges changes = FakeChanges.install(getTestRootDisposable());
        show(without, stateOf(file, false), -1);
        assertEquals(List.of("Measure Whole Project"), footerLinks(without));

        changes.are(List::of);
        show(without, stateOf(file, false), -1);
        assertEquals(List.of("Check My Changes", "Measure Whole Project"), footerLinks(without));
    }

    private static List<String> footerLinks(FileView view) {
        final WrappingLabel note = UIUtil.findComponentOfType(view, WrappingLabel.class);
        return UIUtil.findComponentsOfType((JComponent) note.getParent(), ActionLink.class).stream()
                .map(ActionLink::getText).toList();
    }

    private static String note(FileView view) {
        return UIUtil.findComponentOfType(view, WrappingLabel.class).getPlainText();
    }

    public void testTheClassOfAKotlinFileIsNewWithItsFunctionsAndNotWithTheClassesBesideIt() {
        final String before = "package p\n\nclass Shop {\n    fun run() = 1\n}\n\nfun top() = 1\n";
        final FakeBase base = FakeBase.install(getTestRootDisposable());
        StauMetroConfig.getInstance().setOnlyNewCode(true);
        final FileView view = view(900, 260);

        base.was("main", before);
        show(view, newStateOf(myFixture.configureByText("Util.kt", before.replace("run() = 1", "run() = 2"))), -1);
        assertSameElements(names(view), "Shop", "run()");
        show(view, newStateOf(myFixture.configureByText("Util2.kt", before.replace("top() = 1", "top() = 2"))), -1);
        assertSameElements(names(view), "Util2Kt", "top()");
    }

    // The class that Java sees in a Kotlin file: its place is the beginning, and the caret is in it in its functions
    public void testTheClassOfAKotlinFileIsOneMore() {
        final StringBuilder code = new StringBuilder("package p\n\nclass Shop {\n    fun run() {}\n}\n\n");
        for (int i = 0; i < 6; i++) {
            code.append("fun f").append(i).append("(a: Int): Int {\n    var b = a\n")
                    .append("    if (b == 1) b++\n".repeat(8)).append("    return b\n}\n\n");
        }
        code.append("val limit = 10\n");
        final PsiFile file = myFixture.configureByText("Util.kt", code.toString());
        final FileView view = view(900, 260);
        show(view, stateOf(file, false), -1);
        assertEquals("1 of 9 elements beyond a threshold", view.getSummary().getText());
        assertEquals("UtilKt", names(view).getFirst());
        assertEquals("UtilKt", selected(view));
        final int complexity = metrics(view).indexOf("WMC");
        final ShownBreakdown shown = Languages.english(() -> ShownBreakdown.of(() ->
                click(view.getMetrics(), complexity, xOfTheValue(view.getMetrics(), complexity), 1)));
        assertNotNull(shown);
        assertEquals("p.UtilKt", shown.element());

        myFixture.getEditor().getCaretModel().moveToOffset(code.indexOf("fun f3"));
        view.goToSelected(true);
        assertEquals(0, myFixture.getEditor().getCaretModel().getOffset());

        view.followCaret(code.indexOf("run()"));
        assertEquals("run()", selected(view));
        view.followCaret(code.indexOf("fun f3") + 6);
        assertEquals("the innermost one", "f3(Int)", selected(view));
        view.followCaret(code.indexOf("limit"));
        assertEquals("what only the file has", "UtilKt", selected(view));
        view.followCaret(code.indexOf("class Shop"));
        assertEquals("Shop", selected(view));
    }
}
