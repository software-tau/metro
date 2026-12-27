package stau.metro.editor;

import com.intellij.analysis.AnalysisScope;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.codeInspection.InspectionManager;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.ui.InputValidator;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.ui.TestInputDialog;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import org.jdom.Element;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.BaselineListener;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.settings.SharedFiles;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/// MTR-196: the threshold inspection and the hints of the values beyond a threshold leave out what the project
/// accepted until it gets worse, and a value is accepted from the editor as Accept... does in the results.
public class AcceptedInEditorTest extends MetricTestCase {

    // v(G) 12 (warning > 10) and 22 (error > 20), CogC 21 (warning > 15), WMC 34 (warning > 31)
    private static final String JAVA = "package p;\n\npublic class Shop {\n"
            + MetricHintsTest.javaBranches("branchy", 11) + MetricHintsTest.javaBranches("tangled", 21) + "}\n";
    private static final String KOTLIN = "package p\n\nclass Shop {\n"
            + MetricHintsTest.kotlinBranches("branchy", 11) + MetricHintsTest.kotlinBranches("tangled", 21) + "}\n";

    private static final String WMC = "Shop: Weighted Method Complexity is 34: beyond the warning threshold (> 31)";
    private static final String LCOM = "Shop: Lack of Cohesion of Methods is 2: beyond the warning threshold (> 1)";
    private static final String BRANCHY = "branchy: Cyclomatic Complexity is 12: beyond the warning threshold (> 10)";
    private static final String TANGLED_COGC =
            "tangled: Cognitive Complexity is 21: beyond the warning threshold (> 15)";
    private static final String TANGLED = "tangled: Cyclomatic Complexity is 22: beyond the error threshold (> 20)";

    private String prompt = null;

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

    private ProjectBaseline baseline() {
        return ProjectBaseline.getInstance(getProject());
    }

    private void accept(Acceptance... acceptances) {
        baseline().accept(List.of(acceptances));
    }

    private static Acceptance complexity(String element, double value, @Nullable String reason) {
        return new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, element, value, reason);
    }

    // Answers the question of the reason, and keeps it; null cancels
    private void answer(@Nullable String reason) {
        prompt = null;
        TestDialogManager.setTestInputDialog(message -> {
            prompt = message;
            return reason;
        });
    }

    private static <T> T quick(Supplier<T> work) {
        final List<T> result = new ArrayList<>();
        Profiles.withSelected(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK),
                () -> result.add(Languages.english(work)));
        return result.get(0);
    }

    // The problems of the open file, as "<marked text>: <description>", in the order of the file
    private List<String> problems(ThresholdInspection inspection) {
        myFixture.enableInspections(inspection);
        return quick(() -> myFixture.doHighlighting().stream()
                .filter(info -> ThresholdInspection.SHORT_NAME.equals(info.getInspectionToolId()))
                .sorted(Comparator.comparingInt(HighlightInfo::getStartOffset)
                        .thenComparing(HighlightInfo::getDescription))
                .map(info -> info.getText() + ": " + info.getDescription())
                .toList());
    }

    private List<String> problems() {
        return problems(new ThresholdInspection());
    }

    public void testAnAcceptedValueIsNotReportedInJava() {
        checkAccepted("Shop.java", JAVA, "p.Shop.branchy(int)", "p.Shop.tangled(int)");
    }

    public void testAnAcceptedValueIsNotReportedInKotlin() {
        checkAccepted("Shop.kt", KOTLIN, "p.Shop.branchy(Int)", "p.Shop.tangled(Int)");
    }

    private void checkAccepted(String fileName, String text, String branchy, String tangled) {
        myFixture.configureByText(fileName, text);
        assertEquals(List.of(LCOM, WMC, BRANCHY, TANGLED_COGC, TANGLED), problems());

        // equal, better and worse than accepted, and another metric of an element with one accepted
        accept(complexity(branchy, 12, null), complexity(tangled, 22, null),
                new Acceptance(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.Shop", 40, null),
                new Acceptance(ClassMetrics.LACK_OF_COHESION_OF_METHODS, "p.Shop", 1.5, null));
        assertEquals(List.of(LCOM + "; accepted at 1.50", TANGLED_COGC), problems());

        baseline().remove(List.of(complexity(tangled, 22, null).key()));
        assertEquals(List.of(LCOM + "; accepted at 1.50", TANGLED_COGC, TANGLED), problems());

        accept(complexity(branchy, 11, "why"));
        assertContainsElements(problems(), BRANCHY + "; accepted at 11");
    }

    public void testTheOptionReportsTheAcceptedValuesMarked() {
        myFixture.configureByText("Shop.java", JAVA);
        accept(complexity("p.Shop.branchy(int)", 12, null), complexity("p.Shop.tangled(int)", 25, "Generated"));
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.reportAccepted = true;

        assertEquals(List.of(LCOM, WMC, BRANCHY + "; accepted", TANGLED_COGC, TANGLED + "; accepted: Generated"),
                problems(inspection));
        assertEmpty(fixes("branchy"));
    }

    public void testTheOptionIsKept() {
        final ThresholdInspection inspection = new ThresholdInspection();
        assertFalse(inspection.reportAccepted);
        assertNotNull(Languages.english(inspection::getOptionsPane).findControl("reportAccepted"));
        inspection.reportAccepted = true;
        final Element settings = new Element("tool");
        inspection.writeSettings(settings);
        final ThresholdInspection read = new ThresholdInspection();
        read.readSettings(settings);
        assertTrue(read.reportAccepted);
    }

    public void testTheInitializationOfAKotlinClass() {
        final StringBuilder source = new StringBuilder("package p\n\nclass Wide(a: Int) {\n    init {\n");
        for (int i = 0; i < 12; i++) {
            source.append("        if (a == ").append(i).append(") println(a)\n");
        }
        myFixture.configureByText("Wide.kt", source.append("    }\n}\n").toString());
        assertEquals(List.of("Wide: Cyclomatic Complexity of the initialization of the class is 13: beyond the warning "
                + "threshold (> 10)"), problems());
        accept(complexity("p.Wide.<init>(Int)", 13, null));
        assertEquals(List.of(), problems());
    }

    public void testAnAcceptanceIsOfOneOverloadOnly() {
        final String seven = "String b, String c, String d, String e, String f, String g, String h, ";
        final String branches = MetricHintsTest.javaBranches("branchy", 11);
        final String text = "package p;\n\npublic class Shop {\n" + branches.replace("(int a", "(" + seven + "int a")
                + branches.replace("(int a", "(" + seven + "long i, int a") + "}\n";
        myFixture.configureByText("Shop.java", text);
        assertSize(2, problems().stream().filter(BRANCHY::equals).toList());

        accept(complexity("p.Shop.branchy(String, String, String, String, String, String, String, int)", 12, null));

        assertSize(1, problems().stream().filter(BRANCHY::equals).toList());
    }

    // A run that also measured a namesake in another module gives a qualified key
    public void testAnAcceptanceUnderAQualifiedKey() {
        myFixture.configureByText("Shop.java", JAVA);
        accept(complexity("p.Shop.branchy(int) [other]", 12, null));
        assertContainsElements(problems(), BRANCHY);
        accept(complexity("p.Shop.branchy(int) [" + getModule().getName() + "]", 12, null));
        assertDoesntContain(problems(), BRANCHY);
    }

    public void testHints() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        accept(complexity("p.Shop.branchy(int)", 12, null), complexity("p.Shop.tangled(int)", 21, null));
        final EnumSet<HintOption> options = EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY);
        assertEquals(List.of("▲ Cyclomatic 12 > 10", "✖ Cyclomatic 22 > 20 · ▲ Cognitive 21 > 15"),
                hints(file, options));
        options.add(HintOption.ONLY_BEYOND_THRESHOLDS);
        assertEquals(List.of("✖ Cyclomatic 22 > 20 · ▲ Cognitive 21 > 15"), hints(file, options));
        accept(complexity("p.Shop.tangled(int)", 22, null));
        assertEquals(List.of("▲ Cognitive 21 > 15"), hints(file, options));
    }

    private static List<String> hints(PsiFile file, EnumSet<HintOption> options) {
        return quick(() -> EditorTestSupport.inBackground(() -> MetricHints.collect(file, options,
                ProfileLimits.of(ProfileLimits.LAST_USED)).stream().map(MetricHints.Hint::text).toList()));
    }

    // Where the acceptances of the project of the test are: its .ipr file, as it is not stored in .idea
    private String file() {
        final String file = SharedFiles.pathOf(getProject(), ProjectBaseline.FILE_NAME);
        assertTrue(file, file.endsWith(".ipr"));
        return file;
    }

    // The fixes of the inspection at the name of the element
    private List<IntentionAction> fixes(String name) {
        final int offset = getFile().getText().indexOf(name);
        myFixture.getEditor().getCaretModel().moveToOffset(offset + 1);
        return quick(() -> myFixture.filterAvailableIntentions("Accept "));
    }

    public void testTheFixAcceptsWhatTheSummaryWould() {
        checkFix("Shop.java", JAVA, "p.Shop.tangled(int)");
    }

    public void testTheFixInKotlin() {
        checkFix("Shop.kt", KOTLIN, "p.Shop.tangled(Int)");
    }

    private void checkFix(String fileName, String text, String key) {
        myFixture.addFileToProject("p/" + fileName, text);
        myFixture.configureFromTempProjectFile("p/" + fileName);
        problems();
        final List<IntentionAction> fixes = fixes("tangled");
        assertSameElements(fixes.stream().map(IntentionAction::getText).toList(),
                "Accept Cyclomatic Complexity 22...", "Accept Cognitive Complexity 21...");
        final IntentionAction fix = fixes.stream().filter(each -> each.getText().contains("22")).findFirst()
                .orElseThrow();

        answer(null);
        quick(() -> launch(fix));
        assertEquals(key + """

                Accept Cyclomatic Complexity 22 as it is.
                It is saved in %s and is not reported again until it gets worse.

                Reason (optional):""".formatted(file()), prompt);
        assertTrue("cancelled", baseline().getAcceptances().isEmpty());

        answer(" Generated grammar ");
        quick(() -> launch(fix));

        final List<Acceptance> accepted = baseline().getAcceptances().all();
        assertEquals(List.of(complexity(key, 22, "Generated grammar")), accepted);
        assertEquals("the code does not change", text, getFile().getText());
        assertEquals(List.of(LCOM, WMC, BRANCHY, TANGLED_COGC), problems());

        // the values and the keys of a run of the project, as Create Baseline and Accept... take them
        final MetricsProfile profile = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        final MetricsRun run = BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()), profile, 60_000);
        final Acceptance ofTheRun = Acceptances.NONE.withBaselineOf(run, profile).acceptances()
                .get(accepted.get(0).key());
        assertEquals(complexity(key, 22, null), ofTheRun);
    }

    private Void launch(IntentionAction fix) {
        myFixture.launchAction(fix);
        return null;
    }

    public void testTheFixReplacesAnAcceptanceThatGotWorse() {
        myFixture.configureByText("Shop.java", JAVA);
        accept(complexity("p.Shop.branchy(int)", 11, "Known"));
        problems();
        TestDialogManager.setTestInputDialog(new TestInputDialog() {
            @Override
            public String show(String message) {
                return show(message, null);
            }

            @Override
            public String show(String message, @Nullable InputValidator validator) {
                return "Still known";
            }
        });
        quick(() -> launch(fixes("branchy").get(0)));
        assertEquals(List.of(complexity("p.Shop.branchy(int)", 12, "Still known")), baseline().getAcceptances().all());
    }

    // The code changed after the fix was offered, without a new highlighting: the value is the one it has now
    public void testTheFixAcceptsTheValueOfNow() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final List<ProblemDescriptor> found = descriptors(file).stream()
                .filter(each -> each.getPsiElement().getText().equals("branchy")).toList();
        assertSize(1, found);
        myFixture.getEditor().getCaretModel().moveToOffset(file.getText().indexOf("if (a == 0)"));
        myFixture.type("if (a > 100) a--; ");
        answer("");
        final AtomicInteger refreshed = new AtomicInteger();
        applyInBatch(found, refreshed::incrementAndGet);
        assertEquals(List.of(complexity("p.Shop.branchy(int)", 13, null)), baseline().getAcceptances().all());
        assertEquals(1, refreshed.get());
    }

    public void testSeveralProblemsAreAcceptedWithOneReason() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final List<ProblemDescriptor> found = descriptors(file);
        assertSize(5, found);
        final AtomicInteger told = new AtomicInteger();
        getProject().getMessageBus().connect(getTestRootDisposable())
                .subscribe(BaselineListener.TOPIC, told::incrementAndGet);
        final AtomicInteger refreshed = new AtomicInteger();

        answer(null);
        applyInBatch(found, refreshed::incrementAndGet);
        assertEquals("""
                Accept 5 values as they are.
                They are saved in %s and are not reported again until they get worse.

                Reason (optional):""".formatted(file()), prompt);
        assertTrue(baseline().getAcceptances().isEmpty());
        assertEquals("cancelled: the results stay", 0, refreshed.get());

        answer("Legacy");
        applyInBatch(found, refreshed::incrementAndGet);
        assertEquals(1, refreshed.get());
        assertEquals("one change", 1, told.get());
        assertEquals(5, baseline().getAcceptances().size());
        assertTrue(baseline().getAcceptances().all().stream().allMatch(each -> "Legacy".equals(each.reason())));
        assertEmpty(descriptors(file));
    }

    // What Inspect Code finds in the file
    private static List<ProblemDescriptor> descriptors(PsiFile file) {
        return quick(() -> EditorTestSupport.inBackground(() -> {
            final ProblemsHolder holder = new ProblemsHolder(InspectionManager.getInstance(file.getProject()), file,
                    false);
            final PsiElementVisitor visitor = new ThresholdInspection().buildVisitor(holder, false);
            for (final PsiElement element : PsiTreeUtil.findChildrenOfType(file, PsiElement.class)) {
                element.accept(visitor);
            }
            return holder.getResults();
        }));
    }

    private void applyInBatch(List<ProblemDescriptor> problems, Runnable refreshViews) {
        final AcceptValueFix fix = (AcceptValueFix) problems.get(0).getFixes()[0];
        quick(() -> {
            fix.applyFix(getProject(), problems.toArray(ProblemDescriptor.EMPTY_ARRAY), new ArrayList<>(), refreshViews);
            return null;
        });
    }

    // A file of a newer version of the plugin is not written, so there is nothing to offer
    public void testNoFixWithAFileOfANewerFormat() throws Exception {
        myFixture.configureByText("Shop.java", JAVA);
        baseline().loadState(JDOMUtil.load("""
                <state formatVersion="99">
                  <accepted element="p.Shop.branchy(int)" metric="method.cc" value="12" />
                </state>"""));
        assertEquals("its acceptances apply", List.of(LCOM, WMC, TANGLED_COGC, TANGLED), problems());
        assertEmpty(fixes("tangled"));
    }

    // Accepting in the results and removing the acceptance show in the open files without an edit
    public void testAChangeOfTheAcceptancesHighlightsTheOpenFilesAgain() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final DaemonCodeAnalyzerImpl daemon = (DaemonCodeAnalyzerImpl) DaemonCodeAnalyzer.getInstance(getProject());
        problems();
        assertTrue(daemon.isAllAnalysisFinished(file));

        final Acceptance acceptance = complexity("p.Shop.branchy(int)", 12, null);
        accept(acceptance);
        assertFalse("accepted", daemon.isAllAnalysisFinished(file));
        assertDoesntContain(problems(), BRANCHY);

        baseline().remove(List.of(acceptance.key()));
        assertFalse("removed", daemon.isAllAnalysisFinished(file));
        assertContainsElements(problems(), BRANCHY);
    }

    public void testThePreviewSaysWhatIsWrittenAndWritesNothing() {
        myFixture.configureByText("Shop.java", JAVA);
        problems();
        final IntentionAction fix = fixes("branchy").get(0);
        answer("never asked");
        final String preview = quick(() -> myFixture.getIntentionPreviewText(fix));
        assertNull("no change of the code to show", preview);
        final String text = quick(() -> new AcceptValueFix(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                ProfileLimits.ofInspection(getFile()), 12).generatePreview(getProject(),
                descriptors(getFile()).getFirst())).toString();
        assertTrue(text, text.contains("Accepts Cyclomatic Complexity 12 for this element, with an optional reason, in "
                + file() + ". "));
        assertNull(prompt);
        assertTrue(baseline().getAcceptances().isEmpty());
    }

    public void testSpanish() {
        myFixture.configureByText("Shop.java", JAVA);
        accept(complexity("p.Shop.branchy(int)", 11, null));
        myFixture.enableInspections(new ThresholdInspection());
        myFixture.getEditor().getCaretModel().moveToOffset(JAVA.indexOf("branchy"));
        Profiles.withSelected(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK), () -> {
            final List<String> descriptions = Languages.spanish(() -> myFixture.doHighlighting().stream()
                    .map(HighlightInfo::getDescription).toList());
            assertContainsElements(descriptions,
                    "Complejidad ciclomática 12: rebasa el umbral de aviso (> 10); aceptado con 11");
            assertEquals(List.of("Aceptar Complejidad ciclomática 12..."), Languages.spanish(() ->
                    myFixture.filterAvailableIntentions("Aceptar ").stream().map(IntentionAction::getText).toList()));
        });
    }
}
