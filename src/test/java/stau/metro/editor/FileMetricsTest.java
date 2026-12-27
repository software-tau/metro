package stau.metro.editor;

import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.psi.PsiFile;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.MetricLevel;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;
import stau.metro.thresholds.Severity;
import stau.metro.ui.help.ShownExplanation;

import java.awt.datatransfer.DataFlavor;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/// The elements of a file with the values of now, as the tab of the current file and the widget read them: those of the
/// hints and of the inspection, with the same thresholds and the same accepted values.
public class FileMetricsTest extends MetricTestCase {

    private static final String JAVA = "package p;\n\npublic class Shop {\n"
            + MetricHintsTest.javaBranches("fine", 1) + MetricHintsTest.javaBranches("branchy", 11)
            + MetricHintsTest.javaBranches("tangled", 21)
            + "    interface Till { int count(); }\n"
            + "    static class Desk {\n        Object maker() { return null; }\n"
            + "        Object made = new Object() { public String toString() { return \"\"; } };\n    }\n}\n";
    private static final String KOTLIN = "package p\n\nfun top(a: Int) = a\n\nclass Shop(a: Int) {\n    init {\n"
            + "        println(a)\n    }\n" + MetricHintsTest.kotlinBranches("tangled", 21)
            + "    companion object {\n        fun make() = Shop(1)\n    }\n}\n";

    @Override
    protected void tearDown() throws Exception {
        try {
            TestDialogManager.setTestInputDialog(null);
            // the light project is shared by the tests
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    private static <T> T with(String profile, Supplier<T> work) {
        final List<T> result = new ArrayList<>();
        Profiles.withSelected(Profiles.prebuilt(profile), () -> result.add(Languages.english(work)));
        return result.getFirst();
    }

    private static <T> T quick(Supplier<T> work) {
        return with(PrebuiltMetricProfile.QUICK_HEALTH_CHECK, work);
    }

    private static FileMetrics metricsOf(PsiFile file, boolean everyMetric) {
        return EditorTestSupport.inBackground(() -> FileMetrics.of(file, everyMetric));
    }

    private static MeasuredElement element(FileMetrics metrics, String key) {
        return metrics.elements().stream().filter(each -> each.key().equals(key)).findFirst()
                .orElseThrow(() -> new AssertionError(key + " is not in " + keys(metrics)));
    }

    private static List<String> keys(FileMetrics metrics) {
        return metrics.elements().stream().map(MeasuredElement::key).toList();
    }

    // "level name <- owner", in the order of the code
    private static List<String> tree(FileMetrics metrics) {
        return metrics.elements().stream().map(each -> "  ".repeat(each.depth()) + each.name()
                + (each.level() == MetricLevel.INTERFACE ? " (interface)" : "")).toList();
    }

    public void testTheElementsOfAJavaFileInTheOrderOfTheCode() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final FileMetrics metrics = quick(() -> metricsOf(file, false));
        assertEquals(List.of("Shop", "  fine(int)", "  branchy(int)", "  tangled(int)", "  Till (interface)",
                "    count()", "  Desk", "    maker()", "    $1.toString()"), tree(metrics));
        for (final MeasuredElement element : metrics.elements()) {
            final int offset = element.offset();
            final String name = element.name().replaceAll("^\\$1\\.|\\(.*", "");
            assertEquals(name, file.getText().substring(offset, offset + name.length()));
            assertTrue(element.range().containsOffset(offset));
            assertNotNull(element.icon());
        }
    }

    public void testTheElementsOfAKotlinFile() {
        final PsiFile file = myFixture.configureByText("Shop.kt", KOTLIN);
        final FileMetrics metrics = quick(() -> metricsOf(file, false));
        // first the class that Java sees in the file, as a run has it too
        assertEquals(List.of("ShopKt", "top(Int)", "Shop", "  initialization", "  tangled(Int)", "  Companion",
                "    make()"), tree(metrics));
        final MeasuredElement ofFile = metrics.elements().getFirst();
        assertTrue(ofFile.ofFile());
        assertEquals("p.ShopKt", ofFile.key());
        assertEquals("the beginning of the file", 0, ofFile.offset());
        assertSame(file.getFileType().getIcon(), ofFile.icon());
        assertEquals("only what no class has", List.of("fun top(a: Int) = a"),
                ofFile.code().stream().map(range -> range.substring(file.getText())).toList());
        assertFalse(metrics.elements().subList(1, metrics.elements().size()).stream()
                .anyMatch(MeasuredElement::ofFile));
        final MeasuredElement initialization = element(metrics, "p.Shop.<init>(Int)");
        assertTrue(initialization.initialization());
        assertEquals(element(metrics, "p.Shop").offset(), initialization.offset());
    }

    // The values, the severities and the accepted values are those of the problems of the inspection
    public void testTheValuesAreThoseOfTheInspection() {
        checkInspection(myFixture.configureByText("Shop.java", JAVA), "p.Shop.tangled(int)");
        checkInspection(myFixture.configureByText("Shop.kt", KOTLIN), "p.Shop.tangled(Int)");
    }

    private void checkInspection(PsiFile file, String tangled) {
        assertEquals(problems(file), beyond(quick(() -> metricsOf(file, false))));
        ProjectBaseline.getInstance(getProject()).accept(List.of(
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, tangled, 22, "Generated"),
                new Acceptance(MethodMetrics.COGNITIVE_COMPLEXITY, tangled, 20, null)));

        final FileMetrics accepted = quick(() -> metricsOf(file, false));

        assertEquals(problems(file), beyond(accepted));
        final MeasuredElement element = element(accepted, tangled);
        assertEquals(List.of("Cognitive Complexity 21"), element.beyond().stream()
                .map(each -> each.metric().getDisplayName() + ' ' + each.shown()).toList());
        assertEquals("the accepted value does not count", Severity.WARNING, element.severity());
        assertEquals(List.of("Generated"), element.accepted().stream().map(each -> each.acceptance().reason()).toList());
        assertEquals("worse than accepted", 20.0, element.beyond().getFirst().acceptance().value(), 0);
    }

    // What the inspection reports, as "<metric> <value> <severity>"
    private List<String> problems(PsiFile file) {
        return quick(() -> EditorTestSupport.inBackground(() -> {
            final ProfileLimits limits = ProfileLimits.ofInspection(file);
            return ThresholdInspection.problems(file, limits.enabledLocalMetricsWithLimits(), limits, false,
                            EditorAcceptances.of(file, true), false).values().stream().flatMap(List::stream)
                    .map(each -> each.metric().getId() + ' ' + each.value() + ' ' + each.severity()).sorted().toList();
        }));
    }

    private static List<String> beyond(FileMetrics metrics) {
        return metrics.elements().stream().flatMap(each -> each.beyond().stream())
                .map(each -> each.metric().getId() + ' ' + each.value() + ' ' + each.assessment().severity())
                .sorted().toList();
    }

    public void testTheWorstElementGoesFirstAndTheOthersKeepTheirOrder() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final List<MeasuredElement> elements = new ArrayList<>(quick(() -> metricsOf(file, false)).elements());
        elements.sort(MeasuredElement.WORST_FIRST);
        assertEquals(List.of("tangled(int)", "Shop", "branchy(int)", "fine(int)", "Till", "count()", "Desk", "maker()",
                "$1.toString()"), elements.stream().map(MeasuredElement::name).toList());
    }

    public void testTheMetricsWithoutThresholdsComeWhenTheyAreAskedForAndAreNotJudged() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final MeasuredElement judged = element(quick(() -> metricsOf(file, false)), "p.Shop.tangled(int)");
        assertTrue(judged.values().stream().allMatch(LiveValue::isJudged));

        final MeasuredElement every = element(quick(() -> metricsOf(file, true)), "p.Shop.tangled(int)");

        assertEquals("the ones of the profile first", judged.values(),
                every.values().subList(0, judged.values().size()));
        final List<LiveValue> others = every.values().subList(judged.values().size(), every.values().size());
        assertTrue(others.stream().anyMatch(each -> each.metric().getId().equals("method.halstead-volume")));
        assertTrue(others.stream().allMatch(each -> !each.isJudged() && !each.isBeyond() && each.crossing() == null));
        assertEquals(judged.severity(), every.severity());
    }

    // The inspection judges with the Quick health check when the selected profile has nothing for the editor; a profile
    // chosen by name in its options is used as it is
    public void testAProfileWithoutThresholdsForTheEditorGivesTheValuesAlone() throws Exception {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile empty = repository.createEmptyProfile(repository.generateNewProfileName("none"));
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.profile = ProfileLimits.keyOf(empty);
        try {
            myFixture.enableInspections(inspection);
            final FileMetrics metrics = quick(() -> metricsOf(file, false));
            assertFalse(metrics.hasThresholds());
            assertEquals(empty.getName(), metrics.profileName());
            final MeasuredElement tangled = element(metrics, "p.Shop.tangled(int)");
            assertEquals(Severity.NONE, tangled.severity());
            assertFalse(tangled.values().isEmpty());
        } finally {
            myFixture.disableInspections(inspection);
            repository.deleteProfile(empty);
        }
    }

    public void testAFileWithoutClasses() {
        assertEmpty(quick(() -> metricsOf(myFixture.configureByText("Empty.java", ""), true)).elements());
        assertEmpty(quick(() -> metricsOf(myFixture.configureByText("Empty.kt", "package p\n"), true)).elements());
    }

    public void testTheFilesThatTheEditorMeasures() {
        assertTrue(measures("A.java", "class A {}"));
        assertTrue(measures("A.kt", "class A"));
        assertFalse(measures("a.txt", "class A {}"));
        assertFalse("scripts are not measured by default", measures("a.main.kts", "println()"));
    }

    private boolean measures(String name, String text) {
        final PsiFile file = myFixture.configureByText(name, text);
        return EditorTestSupport.inBackground(() -> FileMetrics.measures(file));
    }

    public void testAcceptingTheValuesOfAnElementAndTakingItBack() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final List<String> asked = new ArrayList<>();
        TestDialogManager.setTestInputDialog(message -> {
            asked.add(message);
            return "Legacy";
        });
        final List<Acceptance> accepted = quick(() -> {
            final FileMetrics metrics = metricsOf(file, false);
            final MeasuredElement tangled = element(metrics, "p.Shop.tangled(int)");
            metrics.accept(tangled, tangled.beyond().stream().map(LiveValue::metric).toList());
            return ProjectBaseline.getInstance(getProject()).getAcceptances().all();
        });
        assertSameElements(accepted,
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.tangled(int)", 22, "Legacy"),
                new Acceptance(MethodMetrics.COGNITIVE_COMPLEXITY, "p.Shop.tangled(int)", 21, "Legacy"));
        assertEquals("asked once, for the element by its name", 1, asked.size());
        assertTrue(asked.getFirst(), asked.getFirst().startsWith("""
                p.Shop.tangled(int)
                • Cyclomatic Complexity 22
                • Cognitive Complexity 21

                Accept these values"""));

        quick(() -> {
            final FileMetrics metrics = metricsOf(file, false);
            metrics.removeAcceptances(element(metrics, "p.Shop.tangled(int)").accepted());
            return null;
        });
        assertTrue(ProjectBaseline.getInstance(getProject()).getAcceptances().isEmpty());
    }

    // The class that Java sees in a Kotlin file has no declaration, but its values are as those of any other
    public void testAcceptingAndAskingForTheClassOfAKotlinFile() throws Exception {
        final StringBuilder code = new StringBuilder("package p\n\n");
        for (int i = 0; i < 6; i++) {
            code.append(MetricHintsTest.kotlinBranches("f" + i, 9));
        }
        final PsiFile file = myFixture.configureByText("Util.kt", code.toString());
        TestDialogManager.setTestInputDialog(message -> "Legacy");
        quick(() -> {
            final FileMetrics metrics = metricsOf(file, false);
            final MeasuredElement util = element(metrics, "p.UtilKt");
            assertEquals(List.of("class.wmc"), util.beyond().stream().map(each -> each.metric().getId()).toList());
            assertEquals("the inspection has nowhere to mark it", List.of(), problems(file));

            metrics.copyPrompt(util, () -> null);
            NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
            final String prompt = CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);
            assertTrue(prompt, prompt.contains("`p.UtilKt`") && prompt.contains("- Weighted Method Complexity: 60 "));
            assertTrue(prompt, prompt.contains("fun f0(a: Int)") && prompt.contains("fun f5(a: Int)"));

            metrics.accept(util, util.beyond().stream().map(LiveValue::metric).toList());
            final MeasuredElement accepted = element(metricsOf(file, false), "p.UtilKt");
            assertEmpty(accepted.beyond());
            assertEquals("Legacy", accepted.accepted().getFirst().acceptance().reason());
            return null;
        });
        assertEquals(List.of("p.UtilKt"), ProjectBaseline.getInstance(getProject()).getAcceptances().all().stream()
                .map(each -> each.element()).toList());
    }

    public void testExplainingAMetricOfAnElement() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final ShownExplanation shown = quick(() -> {
            final FileMetrics metrics = metricsOf(file, false);
            return explained(metrics, element(metrics, "p.Shop.tangled(int)"));
        });
        assertEquals("Cyclomatic Complexity", shown.title());
        assertTrue(shown.text(), shown.text().contains("p.Shop.tangled(int)") && shown.text().contains("22"));
    }

    private static @NotNull ShownExplanation explained(FileMetrics metrics, MeasuredElement element) {
        final ShownExplanation shown = ShownExplanation.of(() -> {
            metrics.explain(element, MethodMetrics.CYCLOMATIC_COMPLEXITY);
            NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
        });
        assertNotNull(shown);
        return shown;
    }
}
