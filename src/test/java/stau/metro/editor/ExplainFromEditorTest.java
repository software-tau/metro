package stau.metro.editor;

import com.intellij.codeInsight.hints.declarative.impl.inlayRenderer.DeclarativeInlayRendererBase;
import com.intellij.codeInsight.hints.declarative.impl.views.TextInlayPresentationEntry;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.codeInspection.InspectionManager;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.impl.EditorImpl;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.fixtures.EditorMouseFixture;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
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
import stau.metro.ui.help.ShownExplanation;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/// The help of a metric opened from the editor, with the element, its value and the thresholds of the profile of the
/// inspection: with the quick fix of a problem ([ExplainMetricFix]) and with Ctrl+click on a value of a hint
/// ([ExplainMetricHandler]).
public class ExplainFromEditorTest extends MetricTestCase {

    private static final String JAVA = "package p;\n\npublic class Shop {\n"
            + MetricHintsTest.javaBranches("branchy", 11) + "\n" + MetricHintsTest.javaBranches("tangled", 21) + "}\n";
    private static final String KOTLIN = "package p\n\nclass Shop {\n"
            + MetricHintsTest.kotlinBranches("branchy", 11) + "\n" + MetricHintsTest.kotlinBranches("tangled", 21)
            + "}\n";

    private static final String EXPLAIN = "Explain Cyclomatic Complexity";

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
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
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
                .filter(text -> text.startsWith("Explain ") || text.startsWith("Accept ")).toList();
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
            assertSameElements(fixes("tangled"), EXPLAIN, "Explain Cognitive Complexity",
                    "Accept Cyclomatic Complexity 22...", "Accept Cognitive Complexity 21...");
            final ShownExplanation explanation = explain("tangled", EXPLAIN);
            assertEquals(element + ": 22: beyond the error threshold (> 20)", rowOf(explanation));
            assertEquals("Cyclomatic Complexity", explanation.title());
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

    public void testAnAcceptedValueCanBeExplainedButNotAcceptedAgain() {
        myFixture.configureByText("Shop.java", JAVA);
        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(
                MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.branchy(int)", 12, null)));
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.reportAccepted = true;
        myFixture.enableInspections(inspection);
        quick(() -> {
            myFixture.doHighlighting();
            assertEquals(List.of(EXPLAIN), fixes("branchy"));
        });
    }

    // What the tooltip of a problem offers with a link is its first fix
    public void testReadingAboutTheMetricGoesBeforeAcceptingTheValue() {
        myFixture.configureByText("Shop.java", JAVA);
        myFixture.enableInspections(new ThresholdInspection());
        quick(() -> {
            myFixture.doHighlighting();
            assertEquals(List.of(EXPLAIN, "Accept Cyclomatic Complexity 12..."), fixes("branchy"));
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

    // What the clicks along the hint open, from left to right: "<title> | <line of the element>", each once
    private List<String> clickAlong(Inlay<?> hint, boolean ctrl) {
        final Rectangle bounds = hint.getBounds();
        final List<String> opened = new ArrayList<>();
        for (int x = bounds.x; x < bounds.x + bounds.width; x += 5) {
            final EditorMouseFixture mouse = new EditorMouseFixture((EditorImpl) myFixture.getEditor());
            final int at = x;
            final ShownExplanation explanation = shown(() ->
                    (ctrl ? mouse.ctrl() : mouse).clickAtXY(at, bounds.y + bounds.height / 2));
            if (explanation != null) {
                final String shown = explanation.title() + " | " + rowOf(explanation);
                if (opened.isEmpty() || !opened.getLast().equals(shown)) {
                    opened.add(shown);
                }
            }
        }
        return opened;
    }

    public void testCtrlClickOnAValueOfAJavaHint() {
        checkHint("Shop.java", JAVA, "p.Shop.branchy(int)");
    }

    public void testCtrlClickOnAValueOfAKotlinHint() {
        checkHint("Shop.kt", KOTLIN, "p.Shop.branchy(Int)");
    }

    private void checkHint(String fileName, String text, String element) {
        myFixture.configureByText(fileName, text);
        quick(() -> {
            assertEquals(List.of("Cyclomatic Complexity | " + element + ": 12: beyond the warning threshold (> 10)",
                    "Cognitive Complexity | " + element + ": 11: not beyond any threshold (warning > 15, error > 25)"),
                    clickAlong(hint("v(G) 12 > warning 10 · CogC 11"), true));
            assertEquals(List.of("Weighted Method Complexity | p.Shop: 34: beyond the warning threshold (> 31)"),
                    clickAlong(hint("WMC 34 > warning 31"), true));
        });
    }

    public void testAClickWithoutCtrlOpensNothing() {
        myFixture.configureByText("Shop.java", JAVA);
        quick(() -> assertEquals(List.of(), clickAlong(hint("v(G) 12 > warning 10 · CogC 11"), false)));
    }

    // The platform draws in one line the hints of the declarations of a line: each value is of its own
    public void testTheHintsOfTwoMethodsInALine() {
        myFixture.configureByText("Shop.java", "class Shop {\n    "
                + MetricHintsTest.javaBranches("one", 9).strip().replaceAll("\\s+", " ") + " "
                + MetricHintsTest.javaBranches("two", 10).strip().replaceAll("\\s+", " ") + "\n}\n");
        quick(() -> {
            final List<String> opened = hints().stream().filter(hint -> textOf(hint).contains("v(G)"))
                    .flatMap(hint -> clickAlong(hint, true).stream())
                    .filter(each -> each.startsWith("Cyclomatic")).toList();
            assertEquals(List.of(
                    "Cyclomatic Complexity | Shop.one(int): 10: not beyond any threshold (warning > 10, error > 20)",
                    "Cyclomatic Complexity | Shop.two(int): 11: beyond the warning threshold (> 10)"), opened);
        });
    }

    // The code above moves the hint: its declaration is still the one below
    public void testAHintThatMovedWithItsLine() {
        myFixture.configureByText("Shop.java", JAVA);
        quick(() -> {
            final Inlay<?> hint = hint("v(G) 12 > warning 10 · CogC 11");
            myFixture.getEditor().getCaretModel().moveToOffset(JAVA.indexOf(';') + 1);
            myFixture.type("\n\n");
            assertEquals("Cyclomatic Complexity | p.Shop.branchy(int): 12: beyond the warning threshold (> 10)",
                    clickAlong(hint, true).getFirst());
        });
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
            assertEquals("Cyclomatic Complexity | " + row,
                    clickAlong(hint("v(G) 12 > warning 3 · CogC 11"), true).getFirst());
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
