package stau.metro.editor;

import com.intellij.codeInsight.hints.ImmediateConfigurable;
import com.intellij.codeInsight.hints.declarative.HintFormat;
import com.intellij.codeInsight.hints.declarative.InlayHintsProviderExtensionBean;
import com.intellij.codeInsight.hints.declarative.InlayPayload;
import com.intellij.codeInsight.hints.declarative.InlayPosition;
import com.intellij.codeInsight.hints.declarative.InlayTreeSink;
import com.intellij.codeInsight.hints.declarative.OwnBypassCollector;
import com.intellij.codeInsight.hints.declarative.PresentationTreeBuilder;
import com.intellij.codeInsight.hints.declarative.impl.DeclarativeHintsPreviewProvider;
import com.intellij.codeInsight.hints.declarative.impl.DeclarativeHintsProviderSettingsModel;
import com.intellij.codeInsight.hints.declarative.impl.inlayRenderer.DeclarativeInlayRendererBase;
import com.intellij.codeInsight.hints.declarative.impl.views.TextInlayPresentationEntry;
import com.intellij.lang.Language;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.Inlay;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.UsefulTestCase;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.testFramework.utils.inlays.declarative.DeclarativeInlayHintsProviderTestCase;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.idea.KotlinLanguage;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.testutil.Languages;
import stau.metro.testutil.Profiles;
import stau.metro.testutil.Tooltips;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The hints in the editor, through the platform: the provider puts each hint above its declaration, in Java and in
/// Kotlin, with the options of Settings | Editor | Inlay Hints, and its previews there show hints.
public class MetricsInlayHintsProviderTest extends DeclarativeInlayHintsProviderTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return LightJavaCodeInsightFixtureTestCase.JAVA_21;
    }

    // v(G) 5 is half of the lowest threshold, 10; v(G) 1 and 2 and WMC 18 of 31 tell which declarations are skipped
    public void testByDefaultTheDeclarationsFarFromTheirThresholdsHaveNoHint() {
        doTest("A.java", """
                /*<# block [Weighted complexity 18] #>*/
                class A {
                    int simple() { return 1; }

                    int twice(int x) { return x > 0 ? 2 : 0; }

                    /*<# block [Cyclomatic 5 · Cognitive 4] #>*/
                """ + MetricHintsTest.javaBranches("half", 4) + """

                    /*<# block [Cyclomatic 10 · Cognitive 9] #>*/
                """ + MetricHintsTest.javaBranches("near", 9) + """
                }
                """, defaults());
        doTest("A.kt", """
                class A {
                    fun simple() = 1

                    /*<# block [▲ Cyclomatic 12 > 10 · Cognitive 11] #>*/
                """ + MetricHintsTest.kotlinBranches("branchy", 11) + """
                }
                """, defaults());
    }

    public void testJavaHintsAboveTheDeclarations() {
        doTest("A.java", """
                /*<# block [Weighted complexity 13] #>*/
                class A {
                    /** Simple. */
                    /*<# block [Cyclomatic 1 · Cognitive 0] #>*/
                    int simple() { return 1; }

                    /*<# block [▲ Cyclomatic 12 > 10 · Cognitive 11] #>*/
                """ + MetricHintsTest.javaBranches("branchy", 11) + """
                }
                """, ofEveryDeclaration());
    }

    public void testKotlinHintsAboveTheDeclarations() {
        doTest("A.kt", """
                /*<# block [Weighted complexity 13] #>*/
                class A {
                    /** Simple. */
                    /*<# block [Cyclomatic 1 · Cognitive 0] #>*/
                    fun simple() = 1

                    /*<# block [▲ Cyclomatic 12 > 10 · Cognitive 11] #>*/
                """ + MetricHintsTest.kotlinBranches("branchy", 11) + """
                }
                """, ofEveryDeclaration());
    }

    // The file class of the top-level functions has a class row in a run, whose element is the file: no hint for it
    public void testKotlinTopLevelFunctionsHaveTheirHintsButTheFileClassHasNone() {
        doTest("Utils.kt", """
                package p

                /*<# block [Cyclomatic 1 · Cognitive 0] #>*/
                fun simple() = 1

                /*<# block [Cyclomatic 2 · Cognitive 2] #>*/
                fun twice(x: Int) = if (x > 0) 2 else 0
                """, ofEveryDeclaration());
    }

    // What a click on each value opens (ExplainMetricHandler): its metric, for the declaration at that column
    public void testEachValueHasItsActionAndTheSeparatorNone() {
        doTest("A.java", """
                /*<# block [[class.wmc:0:stau.metro.explain]Weighted complexity 12] #>*/
                class A {
                    /*<# block [[method.cc:4:stau.metro.explain]▲ Cyclomatic 12 > 10| · |\
                [method.cognitive-complexity:4:stau.metro.explain]Cognitive 11] #>*/
                """ + MetricHintsTest.javaBranches("branchy", 11) + """
                }
                """, ofEveryDeclaration(), ProviderTestMode.DETAILED);
    }

    public void testOptionsChooseTheMetrics() {
        final Map<String, Boolean> options = defaults();
        options.replaceAll((id, enabled) -> false);
        options.put(HintOption.NESTED_BLOCK_DEPTH.id(), true);
        options.put(HintOption.CLASS_SOURCE_LINES.id(), true);
        doTest("A.java", """
                /*<# block [Code lines 3] #>*/
                class A {
                    /*<# block [Nesting 0] #>*/
                    int simple() { return 1; }
                }
                """, options);
    }

    public void testDisabledOptionsShowNothing() {
        final Map<String, Boolean> options = defaults();
        options.replaceAll((id, enabled) -> false);
        doTest("A.java", "class A {\n    int simple() { return 1; }\n}\n", options);
    }

    // The platform reads the tooltip of a hint as HTML: neither the < of a limit below nor the name of the profile are
    public void testTheTooltipShowsTheLimitsAndTheProfileAsTheyAre() throws IOException {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile profile = repository.createEmptyProfile("R &amp; D");
        try {
            final MetricInstance complexity = profile.getMetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId());
            complexity.setEnabled(true);
            complexity.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(5));
            final PsiFile file = myFixture.configureByText("A.java", "class A {\n    int simple() { return 1; }\n}\n");
            Languages.english(() -> Profiles.withSelected(profile, () -> {
                final String shown = Tooltips.shown(UsefulTestCase.assertOneElement(tooltips(file)));
                final List<String> lines = shown.lines().toList();
                assertEquals("▲ Cyclomatic Complexity (v(G)) 1: beyond the warning threshold (< 5)", lines.getFirst());
                assertEquals("Thresholds of the profile 'R &amp; D' · Stau Metro", lines.get(2));
                assertEquals("the value, what it measures, the profile and the click", 4, lines.size());
            }));
        } finally {
            repository.deleteProfile(profile);
        }
    }

    public void testTheThresholdsAreThoseOfTheProfileOfTheInspection() throws IOException {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile profile = repository.createEmptyProfile(repository.generateNewProfileName("hints"));
        try {
            final MetricInstance complexity = profile.getMetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId());
            complexity.setEnabled(true);
            complexity.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(3));
            final ThresholdInspection inspection = new ThresholdInspection();
            inspection.profile = ProfileLimits.keyOf(profile);
            myFixture.enableInspections(inspection);
            // with the Quick health check, the last used profile, it has none
            doTest("A.java", """
                    class A {
                        /*<# block [▲ Cyclomatic 4 > 3] #>*/
                    """ + MetricHintsTest.javaBranches("some", 3) + """
                    }
                    """, onlyOf(HintOption.CYCLOMATIC_COMPLEXITY, HintOption.ONLY_BEYOND_THRESHOLDS));
        } finally {
            repository.deleteProfile(profile);
        }
    }

    // The tooltips that the provider gives the platform for the hints of the cyclomatic complexity
    private List<String> tooltips(PsiFile file) {
        final OwnBypassCollector collector = (OwnBypassCollector) new MetricsInlayHintsProvider()
                .createCollector(file, myFixture.getEditor());
        final List<String> tooltips = new ArrayList<>();
        EditorTestSupport.inBackground(() -> {
            collector.collectHintsForFile(file, new InlayTreeSink() {
                @Override
                public void addPresentation(@NotNull InlayPosition position, List<InlayPayload> payloads,
                                            String tooltip, @NotNull HintFormat format,
                                            @NotNull Function1<? super PresentationTreeBuilder, Unit> builder) {
                    tooltips.add(tooltip);
                }

                @Override
                public void whenOptionEnabled(@NotNull String id, @NotNull Function0<Unit> block) {
                    if (id.equals(HintOption.CYCLOMATIC_COMPLEXITY.id())) {
                        block.invoke();
                    }
                }
            });
            return null;
        });
        return tooltips;
    }

    public void testJavaPreviewsShowTheHintsOfTheirCode() {
        assertPreviews(JavaLanguage.INSTANCE, "stau.metro.java", "java");
    }

    public void testKotlinPreviewsShowTheHintsOfTheirCode() {
        assertPreviews(KotlinLanguage.INSTANCE, "stau.metro.kotlin", "kt");
    }

    // Settings | Editor | Inlay Hints draws the hints written in the preview itself, without asking the provider for
    // them: the ones written are those that the provider shows for that code, with the default options in the preview of
    // the provider and with the option alone, or added to them if it is a filter, in the one of each option
    private void assertPreviews(Language language, String providerId, String extension) {
        final DeclarativeHintsPreviewProvider previews = DeclarativeHintsPreviewProvider.INSTANCE;
        final MetricsInlayHintsProvider provider = new MetricsInlayHintsProvider();
        doTest("preview." + extension, withoutOptions(previews.getPreview(language, providerId, provider)),
                defaults());
        for (final HintOption option : HintOption.values()) {
            final Map<String, Boolean> options = defaults();
            if (!option.metricIds().isEmpty()) {
                options.replaceAll((id, enabled) -> false);
            }
            options.put(option.id(), true);
            doTest(option.id() + "." + extension,
                    withoutOptions(previews.getOptionPreview(language, providerId, option.id(), provider)), options);
        }
    }

    // The preview without the marks that say which option the next hints are of, such as `opt:end`
    private static String withoutOptions(String preview) {
        assertNotNull(preview);
        assertTrue(preview, preview.contains("/*<# block ["));
        return preview.replaceAll("(?m)^\\s*/\\*<# block opt:\\S+ #>\\*/\\R", "");
    }

    public void testTheSettingsDrawTheHintsOfThePreviews() {
        assertDrawn("JAVA", "stau.metro.java", List.of("Cyclomatic 5 · Cognitive 5",
                "▲ Cyclomatic 11 > 10 · Cognitive 10"));
        assertDrawn("kotlin", "stau.metro.kotlin", List.of("Cyclomatic 5 · Cognitive 5",
                "▲ Cyclomatic 11 > 10 · Cognitive 11"));
    }

    // Through the model of the settings page: every preview has hints, struck out when the option of their metric is
    // off, but not when a filter is
    private void assertDrawn(String languageId, String providerId, List<String> hints) {
        final Language language = Language.findLanguageByID(languageId);
        final InlayHintsProviderExtensionBean bean = InlayHintsProviderExtensionBean.Companion.getEP()
                .getExtensionList().stream()
                .filter(each -> providerId.equals(each.getProviderId()))
                .findFirst()
                .orElseThrow();
        final DeclarativeHintsProviderSettingsModel model =
                new DeclarativeHintsProviderSettingsModel(bean, true, language, getProject());
        assertEquals(hints, drawn(model, language, model.getPreviewText(), null));
        for (final ImmediateConfigurable.Case option : model.getCases()) {
            final boolean filter = HintOption.values()[model.getCases().indexOf(option)].metricIds().isEmpty();
            option.setValue(true);
            final List<String> on = drawn(model, language, model.getCasePreview(option), option.getId());
            assertEquals(option.getId(), 1, on.size());
            assertFalse(on.toString(), on.getFirst().endsWith(" (off)"));
            option.setValue(false);
            assertEquals(option.getId(), filter ? on : List.of(on.getFirst() + " (off)"),
                    drawn(model, language, model.getCasePreview(option), option.getId()));
        }
    }

    // The texts of the hints that the settings page draws over the preview, from top to bottom
    private List<String> drawn(DeclarativeHintsProviderSettingsModel model, Language language, String preview,
                               String optionId) {
        final EditorFactory editors = EditorFactory.getInstance();
        final Document document = editors.createDocument(preview);
        final Editor editor = editors.createEditor(document, getProject());
        try {
            final PsiFile file = model.createFile(getProject(), language.getAssociatedFileType(), document, optionId);
            EditorTestSupport.inBackground(() -> model.collectData(editor, file)).run();
            return editor.getInlayModel().getBlockElementsInRange(0, document.getTextLength()).stream()
                    .sorted(Comparator.comparingInt(Inlay::getOffset))
                    .flatMap(inlay -> ((DeclarativeInlayRendererBase<?>) inlay.getRenderer()).getPresentationLists()
                            .stream())
                    .map(hint -> ((TextInlayPresentationEntry) hint.getEntries()[0]).getText()
                            + (hint.getModel().getDisabled() ? " (off)" : ""))
                    .toList();
        } finally {
            editors.releaseEditor(editor);
        }
    }

    // Compares the hints as they are read
    private void doTest(String fileName, String text, Map<String, Boolean> options) {
        doTest(fileName, text, options, ProviderTestMode.SIMPLE);
    }

    private void doTest(String fileName, String text, Map<String, Boolean> options, ProviderTestMode mode) {
        Languages.english(() -> Profiles.withSelected(
                Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK),
                () -> doTestProvider(fileName, text, new MetricsInlayHintsProvider(), options, null, false, mode)));
    }

    // The default options without the filter that skips the declarations far from their thresholds
    private static Map<String, Boolean> ofEveryDeclaration() {
        final Map<String, Boolean> options = defaults();
        options.put(HintOption.SKIP_FAR_FROM_THRESHOLDS.id(), false);
        return options;
    }

    private static Map<String, Boolean> onlyOf(HintOption... enabled) {
        final Map<String, Boolean> options = defaults();
        options.replaceAll((id, on) -> false);
        for (final HintOption option : enabled) {
            options.put(option.id(), true);
        }
        return options;
    }

    // The options with their default state, as plugin.xml declares them
    private static Map<String, Boolean> defaults() {
        final Map<String, Boolean> options = new LinkedHashMap<>();
        for (final HintOption option : HintOption.values()) {
            options.put(option.id(), option.isEnabledByDefault());
        }
        return options;
    }
}
