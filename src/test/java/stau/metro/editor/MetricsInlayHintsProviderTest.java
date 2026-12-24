package stau.metro.editor;

import com.intellij.codeInsight.hints.declarative.HintFormat;
import com.intellij.codeInsight.hints.declarative.InlayPayload;
import com.intellij.codeInsight.hints.declarative.InlayPosition;
import com.intellij.codeInsight.hints.declarative.InlayTreeSink;
import com.intellij.codeInsight.hints.declarative.OwnBypassCollector;
import com.intellij.codeInsight.hints.declarative.PresentationTreeBuilder;
import com.intellij.codeInsight.hints.declarative.impl.DeclarativeHintsPreviewProvider;
import com.intellij.lang.Language;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The hints in the editor, through the platform: the provider puts each hint above its declaration, in Java and in
/// Kotlin, with the options of Settings | Editor | Inlay Hints, and its previews show hints.
public class MetricsInlayHintsProviderTest extends DeclarativeInlayHintsProviderTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return LightJavaCodeInsightFixtureTestCase.JAVA_21;
    }

    public void testJavaHintsAboveTheDeclarations() {
        doTest("A.java", """
                /*<# block [WMC 13] #>*/
                class A {
                    /** Simple. */
                    /*<# block [v(G) 1 · CogC 0] #>*/
                    int simple() { return 1; }

                    /*<# block [v(G) 12 > warning 10 · CogC 11] #>*/
                """ + MetricHintsTest.javaBranches("branchy", 11) + """
                }
                """, defaults());
    }

    public void testKotlinHintsAboveTheDeclarations() {
        doTest("A.kt", """
                /*<# block [WMC 13] #>*/
                class A {
                    /** Simple. */
                    /*<# block [v(G) 1 · CogC 0] #>*/
                    fun simple() = 1

                    /*<# block [v(G) 12 > warning 10 · CogC 11] #>*/
                """ + MetricHintsTest.kotlinBranches("branchy", 11) + """
                }
                """, defaults());
    }

    // The file class of the top-level functions has a class row in a run, whose element is the file: no hint for it
    public void testKotlinTopLevelFunctionsHaveTheirHintsButTheFileClassHasNone() {
        doTest("Utils.kt", """
                package p

                /*<# block [v(G) 1 · CogC 0] #>*/
                fun simple() = 1

                /*<# block [v(G) 2 · CogC 2] #>*/
                fun twice(x: Int) = if (x > 0) 2 else 0
                """, defaults());
    }

    public void testOptionsChooseTheMetrics() {
        final Map<String, Boolean> options = defaults();
        options.replaceAll((id, enabled) -> false);
        options.put(HintOption.NESTED_BLOCK_DEPTH.id(), true);
        options.put(HintOption.CLASS_SOURCE_LINES.id(), true);
        doTest("A.java", """
                /*<# block [NCLOC 3] #>*/
                class A {
                    /*<# block [NBD 0] #>*/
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
            Languages.english(() -> Profiles.withSelected(profile, () -> assertEquals(
                    List.of("Stau Metro, thresholds of the profile 'R &amp; D': Cyclomatic Complexity 1, beyond the"
                            + " warning threshold < 5"),
                    tooltips(file).stream().map(Tooltips::shown).toList())));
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

    public void testJavaPreviewShowsHints() {
        assertPreview(JavaLanguage.INSTANCE, "stau.metro.java", "preview.java", 4);
    }

    public void testKotlinPreviewShowsHints() {
        assertPreview(KotlinLanguage.INSTANCE, "stau.metro.kotlin", "preview.kt", 5);
    }

    // The preview of Settings | Editor | Inlay Hints shows the hints of the default options: the platform passes the
    // options to the preview, unlike doTestPreview of the test case, which passes none. WMC adds up the branches of the
    // methods, without the operands of `&&` and `||`, as a run does, and in Kotlin the <init> row of the class, which
    // adds 1
    private void assertPreview(Language language, String providerId, String fileName, int wmc) {
        final MetricsInlayHintsProvider provider = new MetricsInlayHintsProvider();
        final String preview = DeclarativeHintsPreviewProvider.INSTANCE.getPreview(language, providerId, provider);
        assertNotNull(providerId + " has a preview", preview);
        final String withHints = preview
                .replaceFirst("(?m)^(class Inventory)", "/*<# block [WMC " + wmc + "] #>*/\n$1")
                .replaceFirst("(?m)^([ \\t]*)((int|fun) reserve)", "$1/*<# block [v(G) 5 · CogC 5] #>*/\n$1$2");
        assertFalse(withHints, withHints.equals(preview));
        doTest(fileName, withHints, defaults());
    }

    private void doTest(String fileName, String text, Map<String, Boolean> options) {
        Languages.english(() -> Profiles.withSelected(
                Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK),
                () -> doTestProvider(fileName, text, new MetricsInlayHintsProvider(), options)));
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
