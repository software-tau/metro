package stau.metro.breakdown;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.TextEditor;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBList;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.ChangesFixture;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import java.awt.Font;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/// The popup with what adds up to a value ([BreakdownPopup]) and the marks of Show in the Code ([BreakdownMarks]).
public class BreakdownPopupTest extends MetricTestCase {

    private static final Metric COGNITIVE = MethodMetrics.COGNITIVE_COMPLEXITY;

    private static final Metric WMC = ClassMetrics.WEIGHTED_METHOD_COMPLEXITY;
    private static final String NOTE =
            "Without catch, && and ||, so a method can add less than its Cyclomatic Complexity";

    private static final String CODE = """
            class Shop {
                int total(int a, boolean b) {
                    if (a > 0) {
                        while (b) {
                            a--;
                        }
                    }
                    return b ? a : 0;
                }

                int other() { return 1; }
            }
            """;

    private final List<ValueDetail> explained = new ArrayList<>();

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.configureByText("Shop.java", CODE);
    }

    private @Nullable ShownBreakdown shown(Metric metric, String name, @Nullable Double value,
                                           Consumer<BreakdownPanel> reader) {
        final PsiElement element = MetricBreakdownTest.named(getFile(), name);
        return Languages.english(() -> ShownBreakdown.of(() -> BreakdownPopup.show(getProject(),
                new BreakdownRequest(metric, () -> element, null, value, explained::add),
                new RelativePoint(myFixture.getEditor().getContentComponent(), new Point())), reader));
    }

    private @Nullable ShownBreakdown shown(Consumer<BreakdownPanel> reader) {
        return shown(COGNITIVE, "total", null, reader);
    }

    private static List<String> labels(BreakdownPanel panel) {
        return UIUtil.findComponentsOfType(panel, JLabel.class).stream().map(JLabel::getText).toList();
    }

    private static List<String> links(BreakdownPanel panel) {
        return UIUtil.findComponentsOfType(panel, ActionLink.class).stream().map(ActionLink::getText).toList();
    }

    private static void click(BreakdownPanel panel, String link) {
        UIUtil.findComponentsOfType(panel, ActionLink.class).stream().filter(each -> link.equals(each.getText()))
                .findFirst().orElseThrow().doClick();
    }

    public void testThePartsInTheOrderOfTheCode() {
        final ShownBreakdown shown = shown(panel -> {
            assertEquals(List.of("Show in the Code", "Explain This Metric"), links(panel));
            assertEquals("What adds up to Cognitive Complexity 4",
                    panel.parts().getAccessibleContext().getAccessibleName());
            assertEquals("ready for the keyboard", 0, panel.parts().getSelectedIndex());
        });
        assertEquals(new ShownBreakdown("Cognitive Complexity 4", "Shop.total(int, boolean)", List.of(
                "+1, if (a > 0), if · line 3",
                "+2, while (b), loop, 1 for nesting · line 4",
                "+1, b ? a : 0, ?: operator · line 8")), shown);
    }

    public void testTheLargestFirstAndBack() {
        final List<String> byCode = shown(panel -> { }).parts();
        assertEquals(List.of(byCode.get(1), byCode.get(0), byCode.get(2)), shown(panel -> {
            panel.largestFirst().doClick();
            assertEquals("the largest is selected", "while (b)", panel.parts().getSelectedValue().code());
        }).parts());
        assertEquals(byCode, shown(panel -> {
            panel.largestFirst().doClick();
            panel.largestFirst().doClick();
            assertEquals("the same part stays selected", "while (b)", panel.parts().getSelectedValue().code());
        }).parts());
    }

    // Which of its methods are complex is what is asked of a class
    public void testTheTotalOfAClassHasTheLargestFirst() {
        final ShownBreakdown shown = shown(WMC, "Shop", null, panel -> {
            assertTrue(panel.largestFirst().isSelected());
            assertEquals(0, panel.parts().getSelectedIndex());
            assertTrue(labels(panel).contains(NOTE));
        });
        assertEquals(List.of("+4, total(int a, boolean b), method · line 2", "+1, other(), method · line 11"),
                shown.parts());
        shown(panel -> {
            assertFalse(panel.largestFirst().isSelected());
            assertFalse(labels(panel).contains(NOTE));
        });
    }

    // In the font of the IDE, whose digits are not all as wide, `+4` needs more room than `+9`
    public void testEachAmountFitsInItsColumn() {
        final String methods = IntStream.range(0, 9).mapToObj(i -> ChangesFixture.method("m" + i, i, "x"))
                .collect(Collectors.joining("\n"));
        myFixture.configureByText("Many.java", "class Many {\n" + methods + "}\n");
        final Object font = UIManager.get("Label.font");
        UIManager.put("Label.font", new FontUIResource("Inter", Font.PLAIN, 13));
        try {
            shown(WMC, "Many", null, panel -> assertEquals("each one whole", 9, amounts(panel.parts()).stream()
                    .filter(amount -> amount.getPreferredSize().width
                            >= amount.getFontMetrics(amount.getFont()).stringWidth(amount.getText())).count()));
        } finally {
            UIManager.put("Label.font", font);
        }
    }

    // The renderer is one for all the rows, so each amount is copied
    private static List<JLabel> amounts(JBList<MetricBreakdown.Part> parts) {
        return IntStream.range(0, parts.getModel().getSize()).mapToObj(i -> {
            final JLabel amount = (JLabel) ((JPanel) parts.getCellRenderer().getListCellRendererComponent(parts,
                    parts.getModel().getElementAt(i), i, false, false)).getComponent(0);
            final JLabel copy = new JLabel(amount.getText());
            copy.setFont(amount.getFont());
            copy.setPreferredSize(amount.getPreferredSize());
            return copy;
        }).toList();
    }

    // With all the amounts equal, there is nothing to order
    public void testNothingToOrder() {
        shown(MethodMetrics.CYCLOMATIC_COMPLEXITY, "total", null, panel -> assertNull(panel.largestFirst().getParent()));
        shown(panel -> assertNotNull(panel.largestFirst().getParent()));
    }

    public void testAValueOfZeroSaysThatNothingAdds() {
        final ShownBreakdown shown = shown(COGNITIVE, "other", null, panel -> {
            assertEquals(List.of("Explain This Metric"), links(panel));
            assertEquals("Nothing in this code adds to this metric", panel.parts().getEmptyText().getText());
        });
        assertEquals(new ShownBreakdown("Cognitive Complexity 0", "Shop.other()", List.of()), shown);
    }

    // The value of the results of a run, which the code may have left behind
    public void testAnotherValueThanThatOfTheResultsIsTold() {
        final String note = "It was 7 when it was measured: the code is different now";
        final List<Boolean> told = new ArrayList<>();
        final Consumer<BreakdownPanel> reader = panel -> told.add(labels(panel).contains(note));
        shown(COGNITIVE, "total", 7.0, reader);
        shown(COGNITIVE, "total", 4.0, reader);
        assertEquals(List.of(true, false), told);
    }

    public void testEnterGoesToTheCode() {
        shown(panel -> {
            panel.parts().setSelectedIndex(1);
            panel.parts().getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0))
                    .actionPerformed(new ActionEvent(panel.parts(), ActionEvent.ACTION_PERFORMED, ""));
        });
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(CODE.indexOf("while"), myFixture.getEditor().getCaretModel().getOffset());
    }

    // As in the lists of the results and of the tabs
    public void testTheKeyOfJumpToSourceGoesToTheCodeToo() {
        shown(panel -> {
            panel.parts().setSelectedIndex(1);
            final AnAction jump = ActionUtil.getActions(panel.parts()).stream()
                    .filter(action -> List.of(action.getShortcutSet().getShortcuts())
                            .equals(List.of(CommonShortcuts.getEditSource().getShortcuts())))
                    .findFirst().orElseThrow();
            jump.actionPerformed(TestActionEvent.createTestEvent(jump));
        });
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(CODE.indexOf("while"), myFixture.getEditor().getCaretModel().getOffset());
    }

    public void testAboutThisMetric() {
        shown(panel -> click(panel, "Explain This Metric"));
        assertEquals("Shop.total(int, boolean)", assertOneElement(explained).name());
    }

    public void testWhyThereIsNothingToShow() {
        final PsiElement method = MetricBreakdownTest.named(getFile(), "total");
        Languages.english(() -> {
            assertEquals("The code of this element is no longer in the project", problem(COGNITIVE, null));
            assertEquals("This element has no value for Weighted Method Complexity now",
                    problem(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, method));
            assertNull(problem(COGNITIVE, method));
            WriteCommandAction.runWriteCommandAction(getProject(), method::delete);
            assertEquals("The code of this element is no longer in the project", problem(COGNITIVE, method));
        });
    }

    private @Nullable String problem(Metric metric, @Nullable PsiElement element) {
        return BreakdownTestSupport.inBackground(() -> BreakdownPopup.find(
                new BreakdownRequest(metric, () -> element, null, null, explained::add))).problem();
    }

    // ---------- Show in the Code

    // The marks of the open file, from top to bottom: the code of the line of each one and its text
    private List<String> marks() {
        final Editor editor = myFixture.getEditor();
        return editor.getInlayModel().getAfterLineEndElementsInRange(0, editor.getDocument().getTextLength()).stream()
                .filter(inlay -> inlay.getRenderer() instanceof MarkRenderer)
                .sorted(Comparator.comparingInt(Inlay::getOffset))
                .map(inlay -> editor.getDocument().getText().lines().toList()
                        .get(editor.getDocument().getLineNumber(inlay.getOffset())).strip()
                        + " " + ((MarkRenderer) inlay.getRenderer()).text())
                .toList();
    }

    private void showInTheCode() {
        Languages.english(() -> {
            shown(panel -> click(panel, "Show in the Code"));
            NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        });
        assertEquals(List.of("if (a > 0) { +1", "while (b) { +2 (1 for nesting)", "return b ? a : 0; +1"), marks());
    }

    public void testTheMarksOfTheCode() {
        final int caret = CODE.indexOf("other");
        myFixture.getEditor().getCaretModel().moveToOffset(caret);
        showInTheCode();
        assertEquals("the caret stays", caret, myFixture.getEditor().getCaretModel().getOffset());
        for (final Inlay<?> mark : myFixture.getEditor().getInlayModel()
                .getAfterLineEndElementsInRange(0, CODE.length())) {
            assertTrue(mark.getWidthInPixels() > 0);
        }
    }

    // As from a table of the results, whose code may not be open
    public void testTheMarksOpenTheFileIfItIsClosed() {
        final PsiElement element = MetricBreakdownTest.named(getFile(), "total");
        final VirtualFile file = getFile().getVirtualFile();
        final FileEditorManager editors = FileEditorManager.getInstance(getProject());
        editors.closeFile(file);
        assertFalse(editors.isFileOpen(file));
        final MetricBreakdown breakdown = Objects.requireNonNull(MetricBreakdown.of(COGNITIVE, element));

        BreakdownMarks.getInstance(getProject()).toggle(breakdown);
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();

        assertTrue(editors.isFileOpen(file));
        assertTrue(BreakdownMarks.isMarked(((TextEditor) editors.getSelectedEditor(file)).getEditor()));
        assertTrue(BreakdownMarks.getInstance(getProject()).areShown(breakdown));
    }

    public void testEscRemovesTheMarks() {
        showInTheCode();
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_ESCAPE);
        assertEquals(List.of(), marks());
        assertFalse(BreakdownMarks.isMarked(myFixture.getEditor()));
    }

    public void testAskingAgainRemovesTheMarks() {
        showInTheCode();
        shown(panel -> {
            assertEquals(List.of("Hide from the Code", "Explain This Metric"), links(panel));
            click(panel, "Hide from the Code");
        });
        assertEquals(List.of(), marks());
        shown(panel -> assertEquals("Show in the Code", links(panel).getFirst()));
    }

    // Those of another value take the place of the ones there
    public void testOneValueAtATime() {
        showInTheCode();
        shown(MethodMetrics.CYCLOMATIC_COMPLEXITY, "other", null, panel -> click(panel, "Show in the Code"));
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
        assertEquals(List.of("int other() { return 1; } +1"), marks());
    }

    // Beside the value of another element they would seem to be its parts
    public void testTheMarksGoWhenAnotherElementIsAskedFor() {
        showInTheCode();
        shown(MethodMetrics.CYCLOMATIC_COMPLEXITY, "total", null, panel -> { });
        assertEquals("another value of the same element", 3, marks().size());
        shown(MethodMetrics.CYCLOMATIC_COMPLEXITY, "other", null, panel -> { });
        assertEquals(List.of(), marks());
    }

    public void testAnEditOfTheElementRemovesTheMarks() {
        showInTheCode();
        myFixture.getEditor().getCaretModel().moveToOffset(CODE.indexOf("return 1") + 7);
        myFixture.type("1");
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals("an edit elsewhere leaves them", 3, marks().size());
        myFixture.getEditor().getCaretModel().moveToOffset(CODE.indexOf("a > 0") + 5);
        myFixture.type("0");
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(List.of(), marks());
        assertFalse(BreakdownMarks.isMarked(myFixture.getEditor()));
    }

    public void testTheMarksGoWithTheEditor() {
        showInTheCode();
        final Editor editor = myFixture.getEditor();
        FileEditorManager.getInstance(getProject()).closeFile(getFile().getVirtualFile());
        assertFalse(BreakdownMarks.isMarked(editor));
    }
}
