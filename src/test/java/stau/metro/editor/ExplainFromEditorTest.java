package stau.metro.editor;

import com.intellij.codeInsight.hints.declarative.DeclarativeInlayHintsSettings;
import com.intellij.codeInsight.hints.declarative.impl.inlayRenderer.DeclarativeInlayRendererBase;
import com.intellij.codeInsight.hints.declarative.impl.views.TextInlayPresentationEntry;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.codeInspection.InspectionManager;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.VisualPosition;
import com.intellij.openapi.editor.event.EditorMouseEvent;
import com.intellij.openapi.editor.event.EditorMouseEventArea;
import com.intellij.openapi.editor.impl.EditorImpl;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Ref;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.fixtures.EditorMouseFixture;
import com.intellij.ui.UiInterceptors;
import com.intellij.ui.popup.AbstractPopup;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.breakdown.ShownBreakdown;
import stau.metro.catalog.MetricCatalog;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;
import stau.metro.ui.help.ExplanationDialog;
import stau.metro.ui.help.ShownExplanation;

import java.awt.Cursor;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/// What explains a value, opened from the editor for its element: what adds up to it and the help of its metric, with the
/// thresholds of the profile of the inspection. With the quick fixes of a problem ([ShowBreakdownFix],
/// [ExplainMetricFix]), with a click on a value of a hint, plain ([HintMouseListener]) or with Ctrl
/// ([ExplainMetricHandler]), and from the keyboard ([ShowBreakdownAction]).
public class ExplainFromEditorTest extends MetricTestCase {

    private static final String JAVA = "package p;\n\npublic class Shop {\n"
            + MetricHintsTest.javaBranches("branchy", 11) + "\n" + MetricHintsTest.javaBranches("tangled", 21) + "}\n";
    private static final String KOTLIN = "package p\n\nclass Shop {\n"
            + MetricHintsTest.kotlinBranches("branchy", 11) + "\n" + MetricHintsTest.kotlinBranches("tangled", 21)
            + "}\n";

    private static final String EXPLAIN = "Explain Cyclomatic Complexity";
    private static final String SHOW = "Show What Adds Up to Cyclomatic Complexity";

    private MetricsProfile profile = null;

    @Override
    protected void tearDown() throws Exception {
        try {
            if (profile != null) {
                MetricsProfileRepository.getInstance().deleteProfile(profile);
            }
            // the light project is shared by the tests
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    private static void quick(Runnable work) {
        Profiles.withSelected(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK),
                () -> Languages.english(work));
    }

    // The explanation that the action opens, once its element is found
    private static @Nullable ShownExplanation shown(Runnable action) {
        return ShownExplanation.of(() -> runAndFindElement(action));
    }

    private static void runAndFindElement(Runnable action) {
        action.run();
        ShownBreakdown.waitForPopup();
    }

    // The line of the element: its name, its value and what the thresholds say of it
    private static @NotNull String rowOf(@Nullable ShownExplanation explanation) {
        assertNotNull("no explanation was opened", explanation);
        final List<String> lines = explanation.text().lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).contains(": ")) {
                // "<element>: <value>: <what its thresholds say>", which the help has in two lines
                return lines.get(i).matches("[\\d,]+: .*") ? lines.get(i - 1) + ": " + lines.get(i) : lines.get(i);
            }
        }
        return "";
    }

    // ---------- the quick fix

    private List<String> fixes(String name) {
        myFixture.getEditor().getCaretModel().moveToOffset(getFile().getText().indexOf(name) + 1);
        return myFixture.getAvailableIntentions().stream().map(IntentionAction::getText)
                .filter(text -> text.startsWith("Show What ") || text.startsWith("Explain ")
                        || text.startsWith("Accept ")).toList();
    }

    private @Nullable ShownExplanation explain(String name, String fix) {
        myFixture.getEditor().getCaretModel().moveToOffset(getFile().getText().indexOf(name) + 1);
        final IntentionAction action = myFixture.findSingleIntention(fix);
        return shown(() -> myFixture.launchAction(action));
    }

    public void testTheFixInJava() {
        checkFix("Shop.java", JAVA, "p.Shop.tangled(int)");
    }

    public void testTheFixInKotlin() {
        checkFix("Shop.kt", KOTLIN, "p.Shop.tangled(Int)");
    }

    private void checkFix(String fileName, String text, String element) {
        myFixture.configureByText(fileName, text);
        myFixture.enableInspections(new ThresholdInspection());
        quick(() -> {
            myFixture.doHighlighting();
            assertSameElements(fixes("tangled"), SHOW, "Show What Adds Up to Cognitive Complexity",
                    EXPLAIN, "Explain Cognitive Complexity",
                    "Accept Cyclomatic Complexity 22...", "Accept Cognitive Complexity 21...");
            final ShownExplanation explanation = explain("tangled", EXPLAIN);
            assertEquals(element + ": 22: beyond the error threshold (> 20)", rowOf(explanation));
            assertEquals("Cyclomatic Complexity", explanation.title());
            final IntentionAction show = myFixture.findSingleIntention(SHOW);
            final ShownBreakdown breakdown = ShownBreakdown.of(() -> myFixture.launchAction(show));
            assertNotNull("no breakdown was opened", breakdown);
            assertEquals("Cyclomatic Complexity 22", breakdown.title());
            assertEquals(element, breakdown.element());
            assertEquals("the start and each if", 22, breakdown.parts().size());
        });
        assertEquals("the code does not change", text, getFile().getText());
    }

    // The problem of the initialization is on the name of the class
    public void testTheFixOfTheInitializationOfAKotlinClass() {
        final StringBuilder source = new StringBuilder("package p\n\nclass Wide(a: Int) {\n    init {\n");
        for (int i = 0; i < 21; i++) {
            source.append("        if (a == ").append(i).append(") println(a)\n");
        }
        myFixture.configureByText("Wide.kt", source.append("    }\n}\n").toString());
        myFixture.enableInspections(new ThresholdInspection());
        quick(() -> {
            myFixture.doHighlighting();
            assertEquals("p.Wide.<init>(Int): 22: beyond the error threshold (> 20)", rowOf(explain("Wide", EXPLAIN)));
        });
    }

    // A metric that is not told in parts has only its help
    public void testOnlyTheMetricsToldInPartsHaveTheFixThatShowsThem() {
        myFixture.configureByText("Shop.java", "class Shop {\n    int straight(int a) {\n"
                + "        a++;\n".repeat(30) + "        return a;\n    }\n}\n");
        myFixture.enableInspections(new ThresholdInspection());
        quick(() -> {
            myFixture.doHighlighting();
            assertEquals(List.of("Explain Source Lines of Code", "Accept Source Lines of Code 33..."),
                    fixes("straight"));
        });
    }

    public void testAnAcceptedValueCanBeExplainedButNotAcceptedAgain() {
        myFixture.configureByText("Shop.java", JAVA);
        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(
                MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.branchy(int)", 12, null)));
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.reportAccepted = true;
        myFixture.enableInspections(inspection);
        quick(() -> {
            myFixture.doHighlighting();
            assertEquals(List.of(SHOW, EXPLAIN), fixes("branchy"));
        });
    }

    // What the tooltip of a problem offers with a link is its first fix
    public void testWhatAddsUpGoesBeforeTheHelpAndAcceptingTheValue() {
        myFixture.configureByText("Shop.java", JAVA);
        myFixture.enableInspections(new ThresholdInspection());
        quick(() -> {
            myFixture.doHighlighting();
            assertEquals(List.of(SHOW, EXPLAIN, "Accept Cyclomatic Complexity 12..."), fixes("branchy"));
        });
    }

    // The code changed after the fix was offered, without a new highlighting
    public void testTheFixShowsTheValueOfNow() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        quick(() -> {
            final ProblemDescriptor problem = problem(file, "branchy");
            myFixture.getEditor().getCaretModel().moveToOffset(file.getText().indexOf("if (a == 0)"));
            myFixture.type("if (a > 100) a--; ");
            assertEquals("p.Shop.branchy(int): 13: beyond the warning threshold (> 10)",
                    rowOf(shown(() -> apply(problem))));
        });
    }

    public void testWhileIndexingTheHelpHasNoElement() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        quick(() -> {
            final ProblemDescriptor problem = problem(file, "branchy");
            final List<ShownExplanation> shown = new ArrayList<>();
            DumbModeTestUtils.runInDumbModeSynchronously(getProject(), () -> shown.add(shown(() -> apply(problem))));
            final ShownExplanation explanation = assertOneElement(shown);
            assertNotNull(explanation);
            assertEquals("Cyclomatic Complexity", explanation.title());
            assertFalse(explanation.text(), explanation.text().contains("p.Shop"));
        });
    }

    // The problem of the cyclomatic complexity of the method
    private ProblemDescriptor problem(PsiFile file, String method) {
        final PsiElement name = file.findElementAt(file.getText().indexOf(method));
        return InspectionManager.getInstance(getProject()).createProblemDescriptor(name, "problem", true,
                new LocalQuickFix[]{new ExplainMetricFix(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                        ProfileLimits.ofInspection(file))}, ProblemHighlightType.WARNING);
    }

    private void apply(ProblemDescriptor problem) {
        ((ExplainMetricFix) problem.getFixes()[0]).applyFix(getProject(), problem);
    }

    public void testThePreviewSaysWhatTheMetricMeasures() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        Languages.spanish(() -> {
            final ProblemDescriptor problem = problem(file, "branchy");
            final ExplainMetricFix fix = (ExplainMetricFix) problem.getFixes()[0];
            assertEquals("Explicar Complejidad ciclomática", fix.getName());
            assertEquals("Explicar esta métrica", fix.getFamilyName());
            final String preview = fix.generatePreview(getProject(), problem).toString();
            assertTrue(preview, preview.contains(MetricHelpRenderer.plainText(
                    MetricCatalog.getInstance().conceptFor(MethodMetrics.CYCLOMATIC_COMPLEXITY).summary())));
        });
    }

    // ---------- the hints

    // The hints of the open file as the daemon puts them, from top to bottom
    private List<Inlay<?>> hints() {
        myFixture.doHighlighting();
        final List<Inlay<?>> hints = new ArrayList<>(myFixture.getEditor().getInlayModel()
                .getBlockElementsInRange(0, myFixture.getEditor().getDocument().getTextLength()));
        hints.removeIf(inlay -> !(inlay.getRenderer() instanceof DeclarativeInlayRendererBase<?>));
        hints.sort(Comparator.comparingInt(Inlay::getOffset));
        return hints;
    }

    private static String textOf(Inlay<?> hint) {
        return ((DeclarativeInlayRendererBase<?>) hint.getRenderer()).getPresentationLists().stream()
                .map(list -> Arrays.stream(list.getEntries())
                        .map(entry -> ((TextInlayPresentationEntry) entry).getText()).collect(Collectors.joining()))
                .collect(Collectors.joining(" | "));
    }

    private Inlay<?> hint(String text) {
        final List<Inlay<?>> hints = hints();
        return hints.stream().filter(hint -> textOf(hint).equals(text)).findFirst().orElseThrow(
                () -> new AssertionError(hints.stream().map(ExplainFromEditorTest::textOf).toList().toString()));
    }

    // What the clicks along the hint open, from left to right, each once: "<metric and value> | <element>" for a
    // breakdown and "<metric> | <line of the element>" for a help
    private List<String> clickAlong(Inlay<?> hint, boolean ctrl) {
        final Rectangle bounds = hint.getBounds();
        final List<String> opened = new ArrayList<>();
        for (int x = bounds.x; x < bounds.x + bounds.width; x += 5) {
            final String shown = clickAt(x, bounds.y + bounds.height / 2, ctrl);
            if (shown != null && (opened.isEmpty() || !opened.getLast().equals(shown))) {
                opened.add(shown);
            }
        }
        return opened;
    }

    private @Nullable String clickAt(int x, int y, boolean ctrl) {
        final Ref<String> opened = new Ref<>();
        final Disposable scope = Disposer.newDisposable();
        UiInterceptors.registerPossible(scope, new UiInterceptors.UiInterceptor<>(Object.class) {
            @Override
            protected void doIntercept(@NotNull Object shown) {
                if (shown instanceof ExplanationDialog dialog) {
                    final ShownExplanation help = ShownExplanation.read(dialog);
                    opened.set(help.title() + " | " + rowOf(help));
                } else {
                    final ShownBreakdown breakdown = ShownBreakdown.read((AbstractPopup) shown);
                    opened.set(breakdown.title() + " | " + breakdown.element());
                }
            }
        });
        try {
            final EditorMouseFixture mouse = new EditorMouseFixture((EditorImpl) myFixture.getEditor());
            runAndFindElement(() -> (ctrl ? mouse.ctrl() : mouse).clickAtXY(x, y));
        } finally {
            Disposer.dispose(scope);
        }
        return opened.get();
    }

    public void testAClickOnAValueOfAJavaHint() {
        checkHint("Shop.java", JAVA, "p.Shop.branchy(int)");
    }

    public void testAClickOnAValueOfAKotlinHint() {
        checkHint("Shop.kt", KOTLIN, "p.Shop.branchy(Int)");
    }

    private void checkHint(String fileName, String text, String element) {
        myFixture.configureByText(fileName, text);
        quick(() -> {
            for (final boolean ctrl : new boolean[]{false, true}) {
                assertEquals(List.of("Cyclomatic Complexity 12 | " + element, "Cognitive Complexity 11 | " + element),
                        clickAlong(hint("▲ Cyclomatic 12 > 10 · Cognitive 11"), ctrl));
                assertEquals(List.of("Weighted Method Complexity 34 | p.Shop"),
                        clickAlong(hint("▲ Weighted complexity 34 > 31"), ctrl));
            }
        });
    }

    // The plain click works out by itself where each value is; the platform knows it
    public void testAPlainClickOpensTheSameAsOneWithCtrlAlongTheHint() {
        myFixture.configureByText("Shop.java", JAVA);
        quick(() -> {
            final Rectangle bounds = hint("✖ Cyclomatic 22 > 20 · ▲ Cognitive 21 > 15").getBounds();
            int values = 0;
            for (int x = bounds.x; x < bounds.x + bounds.width; x += 3) {
                final String withCtrl = clickAt(x, bounds.y + bounds.height / 2, true);
                // nothing with Ctrl on the separator, where the plain click is of the value before it
                if (withCtrl != null) {
                    values++;
                    assertEquals("at " + x + " of " + bounds, withCtrl, clickAt(x, bounds.y + bounds.height / 2, false));
                }
            }
            assertTrue("clicks on a value: " + values, values > 20);
        });
    }

    // Its thresholds are none: the catalog gives the lines of a class no reference
    public void testAClickOnAMetricThatIsNotToldInPartsOpensItsHelp() {
        myFixture.configureByText("Shop.java", JAVA);
        final DeclarativeInlayHintsSettings settings = DeclarativeInlayHintsSettings.Companion.getInstance();
        settings.setOptionEnabled(HintOption.CLASS_SOURCE_LINES.id(), "stau.metro.java", true);
        try {
            quick(() -> {
                for (final boolean ctrl : new boolean[]{false, true}) {
                    final List<String> opened = clickAlong(hint("▲ Weighted complexity 34 > 31 · Code lines 40"), ctrl);
                    assertEquals(opened.toString(), 2, opened.size());
                    assertEquals("Weighted Method Complexity 34 | p.Shop", opened.getFirst());
                    assertTrue(opened.toString(), opened.getLast().startsWith("Source Lines of Code | "));
                }
            });
        } finally {
            settings.setOptionEnabled(HintOption.CLASS_SOURCE_LINES.id(), "stau.metro.java", false);
        }
    }

    // Beside the hint, on its line, the click is of the editor
    public void testAClickOutsideTheValuesOpensNothing() {
        myFixture.configureByText("Shop.java", JAVA);
        quick(() -> {
            final Rectangle bounds = hint("▲ Cyclomatic 12 > 10 · Cognitive 11").getBounds();
            final EditorMouseFixture mouse = new EditorMouseFixture((EditorImpl) myFixture.getEditor());
            final int middle = bounds.y + bounds.height / 2;
            assertNull(ShownBreakdown.of(() -> mouse.clickAtXY(bounds.x + 2, middle)));
            assertNull(ShownBreakdown.of(() -> mouse.clickAtXY(bounds.x + bounds.width + 10, middle)));
            assertNull(ShownBreakdown.of(() -> mouse.shift().clickAtXY(bounds.x + bounds.width / 2, middle)));
        });
    }

    // What the click will do is seen before it
    public void testTheMouseIsAHandOverTheValues() {
        myFixture.configureByText("Shop.java", JAVA);
        quick(() -> {
            final Inlay<?> hint = hint("▲ Cyclomatic 12 > 10 · Cognitive 11");
            final Rectangle bounds = hint.getBounds();
            final Point middle = new Point(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
            assertEquals(Cursor.HAND_CURSOR, cursorAfterMoving(middle, hint));
            assertFalse(Cursor.HAND_CURSOR == cursorAfterMoving(new Point(bounds.x + 2, middle.y), hint));
            assertEquals(Cursor.HAND_CURSOR, cursorAfterMoving(middle, hint));
            assertFalse(Cursor.HAND_CURSOR == cursorAfterMoving(new Point(middle.x, middle.y + 40), null));
        });
    }

    // Without the listeners of the platform, which show the tooltip of the hint and need the editor to be on the screen
    private int cursorAfterMoving(Point to, @Nullable Inlay<?> over) {
        final EditorImpl editor = (EditorImpl) myFixture.getEditor();
        new HintMouseListener().mouseMoved(new EditorMouseEvent(editor,
                new MouseEvent(editor.getContentComponent(), MouseEvent.MOUSE_MOVED, 0, 0, to.x, to.y, 0, false),
                EditorMouseEventArea.EDITING_AREA, 0, new LogicalPosition(0, 0), new VisualPosition(0, 0), false, null,
                over, null));
        return editor.getContentComponent().getCursor().getType();
    }

    // The platform draws in one line the hints of the declarations of a line: each value is of its own
    public void testTheHintsOfTwoMethodsInALine() {
        myFixture.configureByText("Shop.java", "class Shop {\n    "
                + MetricHintsTest.javaBranches("one", 9).strip().replaceAll("\\s+", " ") + " "
                + MetricHintsTest.javaBranches("two", 10).strip().replaceAll("\\s+", " ") + "\n}\n");
        quick(() -> {
            for (final boolean ctrl : new boolean[]{false, true}) {
                final List<String> opened = hints().stream().filter(hint -> textOf(hint).contains("Cyclomatic"))
                        .flatMap(hint -> clickAlong(hint, ctrl).stream()).toList();
                assertEquals(List.of("Cyclomatic Complexity 10 | Shop.one(int)", "Cognitive Complexity 9 | Shop.one(int)",
                        "Cyclomatic Complexity 11 | Shop.two(int)", "Cognitive Complexity 10 | Shop.two(int)"), opened);
            }
        });
    }

    // The code above moves the hint: its declaration is still the one below
    public void testAHintThatMovedWithItsLine() {
        myFixture.configureByText("Shop.java", JAVA);
        quick(() -> {
            final Inlay<?> hint = hint("▲ Cyclomatic 12 > 10 · Cognitive 11");
            myFixture.getEditor().getCaretModel().moveToOffset(JAVA.indexOf(';') + 1);
            myFixture.type("\n\n");
            for (final boolean ctrl : new boolean[]{false, true}) {
                assertEquals("Cyclomatic Complexity 12 | p.Shop.branchy(int)", clickAlong(hint, ctrl).getFirst());
            }
        });
    }

    // ---------- the keyboard

    // The metrics of the innermost method or class around the caret that has some
    public void testTheMetricsAtTheCaret() {
        final PsiFile java = myFixture.configureByText("Shop.java", JAVA);
        assertEquals(List.of("p.Shop.branchy(int) method.cc 12", "p.Shop.branchy(int) method.cognitive-complexity 11",
                "p.Shop.branchy(int) method.nbd 1"), atCaret(java, JAVA.indexOf("a == 3")));
        assertEquals(List.of("p.Shop class.wmc 34", "p.Shop class.cognitive-total 32",
                "p.Shop class.lcom 2", "p.Shop class.rfc 2"),
                atCaret(java, JAVA.indexOf("Shop")));
        assertEquals(List.of(), atCaret(java, 0));
        final PsiFile kotlin = myFixture.configureByText("Shop.kt", KOTLIN);
        assertEquals("p.Shop.branchy(Int) method.cc 12", atCaret(kotlin, KOTLIN.indexOf("b == 3")).getFirst());
        assertEquals("not those of the initialization", "p.Shop class.wmc 34",
                atCaret(kotlin, KOTLIN.indexOf("Shop")).getFirst());
    }

    private static List<String> atCaret(PsiFile file, int offset) {
        return EditorTestSupport.inBackground(() -> ShowBreakdownAction.breakdownsAt(file, offset)).stream()
                .map(each -> each.name() + " " + each.metric().getId() + " " + each.value()).toList();
    }

    // ---------- the thresholds

    // Those of the profile of the inspection, also for the hints, and not those of the selected one
    public void testTheThresholdsAreThoseOfTheProfileOfTheInspection() throws Exception {
        inspectWithAProfileOfItsOwn();
        quick(() -> {
            myFixture.doHighlighting();
            final String row = "p.Shop.branchy(int): 12: beyond the warning threshold (> 3)";
            final ShownExplanation explanation = explain("branchy", EXPLAIN);
            assertEquals(row, rowOf(explanation));
            assertTrue(explanation.text(), explanation.text().contains("Warning > 3 (custom threshold)"));
            // also from what adds up to the value
            final Rectangle bounds = hint("▲ Cyclomatic 12 > 3 · Cognitive 11").getBounds();
            assertEquals(row, rowOf(ShownBreakdown.about(() -> new EditorMouseFixture(
                    (EditorImpl) myFixture.getEditor()).clickAtXY(bounds.x + 60, bounds.y + bounds.height / 2))));
        });
    }

    // Also those of a metric that the reader goes on to from the one explained
    public void testTheThresholdsOfAMetricLinkedAreThoseOfTheProfileOfTheInspection() throws Exception {
        inspectWithAProfileOfItsOwn();
        quick(() -> {
            myFixture.doHighlighting();
            myFixture.getEditor().getCaretModel().moveToOffset(getFile().getText().indexOf("branchy") + 1);
            final IntentionAction action = myFixture.findSingleIntention(EXPLAIN);
            final ShownExplanation linked = ShownExplanation.linked(
                    () -> runAndFindElement(() -> myFixture.launchAction(action)), MethodMetrics.NPATH_COMPLEXITY);
            assertNotNull("no explanation was opened", linked);
            assertEquals(MethodMetrics.NPATH_COMPLEXITY.getDisplayName(), linked.title());
            assertTrue(linked.text(), linked.text().contains("Warning > 7 (custom threshold)"));
        });
    }

    // The profile of the inspection, not the selected one, with thresholds of its own for two metrics
    private void inspectWithAProfileOfItsOwn() throws Exception {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        profile = repository.createEmptyProfile(repository.generateNewProfileName("explain"));
        final MetricInstance complexity = profile.getMetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId());
        complexity.setEnabled(true);
        complexity.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(3));
        profile.getMetricInstance(MethodMetrics.NPATH_COMPLEXITY.getId())
                .setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(7));
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.profile = ProfileLimits.keyOf(profile);
        myFixture.configureByText("Shop.java", JAVA);
        myFixture.enableInspections(inspection);
    }
}
