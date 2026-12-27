package stau.metro.editor;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiFile;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.i18n.MetricShortNames;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;
import stau.metro.testutil.Tooltips;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;

import java.io.IOException;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/// The hints of a file ([MetricHints]): which elements get one, where, and what it says, for each set of options, with
/// the thresholds of the last used profile (the Quick health check here: `v(G)` warning > 10, error > 20; `CogC`
/// warning > 15, error > 25; `WMC` warning > 31, error > 47; `NBD` warning > 3, error > 5; `NCLOC` of a method warning
/// > 30, error > 100).
public class MetricHintsTest extends MetricTestCase {

    // The metrics that are on by default, of every element: without the filter that skips the trivial ones
    private static final Set<HintOption> DEFAULTS = EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY,
            HintOption.COGNITIVE_COMPLEXITY, HintOption.WEIGHTED_METHOD_COMPLEXITY);

    // The last used profile of the test
    private MetricsProfile selected;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        selected = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
    }

    // A Java method with `ifs` statements in a row: v(G) ifs + 1, CogC ifs
    static String javaBranches(String name, int ifs) {
        final StringBuilder method = new StringBuilder("    int ").append(name).append("(int a) {\n");
        for (int i = 0; i < ifs; i++) {
            method.append("        if (a == ").append(i).append(") a++;\n");
        }
        return method.append("        return a;\n    }\n").toString();
    }

    // The Kotlin twin of javaBranches
    static String kotlinBranches(String name, int ifs) {
        final StringBuilder function = new StringBuilder("    fun ").append(name).append("(a: Int): Int {\n")
                .append("        var b = a\n");
        for (int i = 0; i < ifs; i++) {
            function.append("        if (b == ").append(i).append(") b++\n");
        }
        return function.append("        return b\n    }\n").toString();
    }

    private static final String JAVA = """
            package p;

            /** A shop. */
            public class Shop {
                /** Simple. */
                @Deprecated
                public int simple() { return 1; }

            """ + javaBranches("branchy", 11) + """

            """ + javaBranches("tangled", 21) + """
            }

            interface Pricing {
                int price(int n);
            }
            """;

    private static final String KOTLIN = """
            package p

            /** A shop. */
            class Shop {
                /** Simple. */
                @Deprecated("old")
                fun simple(): Int = 1

            """ + kotlinBranches("branchy", 11) + """

            """ + kotlinBranches("tangled", 21) + """
            }

            interface Pricing {
                fun price(n: Int): Int
            }
            """;

    public void testJavaDefaultOptions() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        assertEquals(expectedDefaults("public class Shop", "@Deprecated", "int"), texts(file, DEFAULTS));
    }

    public void testKotlinDefaultOptions() {
        final PsiFile file = myFixture.configureByText("Shop.kt", KOTLIN);
        assertEquals(expectedDefaults("class Shop", "@Deprecated \"old\")", "fun"), texts(file, DEFAULTS));
    }

    // The class has WMC 1 + 12 + 22; the interface and its abstract method have no value for these metrics
    private static Map<String, String> expectedDefaults(String shop, String simple, String method) {
        final Map<String, String> expected = new LinkedHashMap<>();
        expected.put(shop, "▲ Weighted complexity 35 > 31");
        expected.put(simple, "Cyclomatic 1 · Cognitive 0");
        expected.put(method + " branchy", "▲ Cyclomatic 12 > 10 · Cognitive 11");
        expected.put(method + " tangled", "✖ Cyclomatic 22 > 20 · ▲ Cognitive 21 > 15");
        return expected;
    }

    public void testHintsHangFromTheDeclarationBelowItsDocComment() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final List<MetricHints.Hint> hints = hints(file, DEFAULTS);
        final String text = file.getText();
        assertTrue(text.startsWith("public class Shop", hints.get(0).offset()));
        assertTrue(text.startsWith("@Deprecated", hints.get(1).offset()));
        assertTrue(text.startsWith("int branchy", hints.get(2).offset()));
    }

    public void testKotlinHintsHangFromTheDeclarationBelowItsDocComment() {
        final PsiFile file = myFixture.configureByText("Shop.kt", KOTLIN);
        final List<MetricHints.Hint> hints = hints(file, DEFAULTS);
        final String text = file.getText();
        assertTrue(text.startsWith("class Shop", hints.get(0).offset()));
        assertTrue(text.startsWith("@Deprecated", hints.get(1).offset()));
        assertTrue(text.startsWith("fun branchy", hints.get(2).offset()));
    }

    // The `<init>` row of a Kotlin class is the class itself; its method values are never shown on the class, with the
    // class metrics on or off
    public void testKotlinInitializationOfAClassHasNoMethodHints() {
        final PsiFile file = myFixture.configureByText("Shop.kt", """
                package p

                class Shop(val r: String) {
                    private val cache = mutableMapOf<String, Int>()

                    fun size(): Int = cache.size
                }
                """);
        final Map<String, String> methodsOnly = new LinkedHashMap<>();
        methodsOnly.put("fun size", "Cyclomatic 1 · Cognitive 0");
        assertEquals(methodsOnly, texts(file, EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY,
                HintOption.COGNITIVE_COMPLEXITY)));
        final Map<String, String> withLines = new LinkedHashMap<>();
        withLines.put("fun size", "Cyclomatic 1 · Cognitive 0 · Code lines 1");
        assertEquals(withLines, texts(file, EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY,
                HintOption.COGNITIVE_COMPLEXITY, HintOption.METHOD_SOURCE_LINES)));
        assertEquals(Map.of(), texts(file, EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY,
                HintOption.ONLY_BEYOND_THRESHOLDS)));
        final Map<String, String> withClass = texts(file, DEFAULTS);
        assertEquals("Cyclomatic 1 · Cognitive 0", withClass.get("fun size"));
        assertEquals("Weighted complexity 2", withClass.get("class Shop"));
    }

    public void testNoOptionNoHints() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        assertEquals(Map.of(), texts(file, EnumSet.noneOf(HintOption.class)));
        assertEquals("the filter alone shows nothing", Map.of(),
                texts(file, EnumSet.of(HintOption.ONLY_BEYOND_THRESHOLDS)));
    }

    public void testOnlyValuesBeyondAThreshold() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final Set<HintOption> options = EnumSet.copyOf(DEFAULTS);
        options.add(HintOption.ONLY_BEYOND_THRESHOLDS);
        final Map<String, String> expected = new LinkedHashMap<>();
        expected.put("public class Shop", "▲ Weighted complexity 35 > 31");
        expected.put("int branchy", "▲ Cyclomatic 12 > 10");
        expected.put("int tangled", "✖ Cyclomatic 22 > 20 · ▲ Cognitive 21 > 15");
        assertEquals(expected, texts(file, options));
    }

    // v(G) 4 and CogC 3 are under half of their warning thresholds, 10 and 15; v(G) 5 is not, and the hint is whole
    public void testElementsFarFromTheirThresholdsAreSkipped() {
        final Set<HintOption> options = EnumSet.copyOf(DEFAULTS);
        options.add(HintOption.SKIP_FAR_FROM_THRESHOLDS);
        final PsiFile java = myFixture.configureByText("Shop.java", "class Shop {\n    int simple() { return 1; }\n"
                + javaBranches("far", 3) + javaBranches("near", 4) + "}\n");
        assertEquals(Map.of("int near", "Cyclomatic 5 · Cognitive 4"), texts(java, options));
        final PsiFile kotlin = myFixture.configureByText("Shop.kt", "class Shop {\n    fun simple() = 1\n"
                + kotlinBranches("far", 3) + kotlinBranches("near", 4) + "}\n");
        assertEquals(Map.of("fun near", "Cyclomatic 5 · Cognitive 4"), texts(kotlin, options));
        // WMC 16, over half of 31
        final PsiFile large = myFixture.configureByText("Large.java", "class Large {\n" + javaBranches("a", 3)
                + javaBranches("b", 3) + javaBranches("c", 3) + javaBranches("d", 3) + "}\n");
        assertEquals(Map.of("class Large", "Weighted complexity 16"), texts(large, options));
    }

    // Trivial for two of the metrics is not trivial: each value that would show counts
    public void testALongMethodWithoutBranchesIsNotSkipped() {
        final Set<HintOption> options = EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY, HintOption.METHOD_SOURCE_LINES,
                HintOption.SKIP_FAR_FROM_THRESHOLDS);
        final PsiFile file = myFixture.configureByText("Long.java", "class Long {\n    int straight(int a) {\n"
                + "        a++;\n".repeat(30) + "        return a;\n    }\n    int one() { return 1; }\n}\n");
        assertEquals(Map.of("int straight", "Cyclomatic 1 · ▲ Code lines 33 > 30"), texts(file, options));
        options.add(HintOption.NESTED_BLOCK_DEPTH);
        options.remove(HintOption.METHOD_SOURCE_LINES);
        assertEquals("with the option off, for its value beyond a threshold",
                Map.of("int straight", "Cyclomatic 1 · Nesting 0 · ▲ Code lines 33 > 30"), texts(file, options));
    }

    // A value without thresholds has nothing to be far from
    public void testAMetricWithoutThresholdsIsNeverSkipped() {
        final PsiFile file = myFixture.configureByText("Shop.java", "class Shop {\n    int simple() { return 1; }\n}\n");
        assertEquals(Map.of("class Shop", "Weighted complexity 1 · Code lines 3"), texts(file, EnumSet.of(
                HintOption.WEIGHTED_METHOD_COMPLEXITY, HintOption.CLASS_SOURCE_LINES,
                HintOption.SKIP_FAR_FROM_THRESHOLDS)));
    }

    public void testOnlyValuesBeyondAThresholdRulesOverTheFilterOfTheTrivialOnes() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final Set<HintOption> options = EnumSet.copyOf(DEFAULTS);
        options.add(HintOption.ONLY_BEYOND_THRESHOLDS);
        final Map<String, String> alone = texts(file, options);
        options.add(HintOption.SKIP_FAR_FROM_THRESHOLDS);
        assertEquals(alone, texts(file, options));
        assertEquals("▲ Cyclomatic 12 > 10", alone.get("int branchy"));
    }

    public void testOtherOptions() {
        final PsiFile file = myFixture.configureByText("A.java", """
                class A {
                    void nested(boolean a) {
                        if (a) { if (a) { if (a) { if (a) { a = !a; } } } }
                    }
                }
                interface I {
                    int f(int n);
                    void g();
                }
                """);
        final Map<String, String> expected = new LinkedHashMap<>();
        expected.put("class A", "Code lines 5");
        expected.put("void nested", "▲ Nesting 4 > 3 · Code lines 3");
        expected.put("interface I", "Code lines 4");
        expected.put("int f", "Code lines 1");
        expected.put("void g", "Code lines 1");
        assertEquals(expected, texts(file, EnumSet.of(HintOption.NESTED_BLOCK_DEPTH,
                HintOption.METHOD_SOURCE_LINES, HintOption.CLASS_SOURCE_LINES)));
    }

    // Only the names change: the marks and the thresholds are the same
    public void testTheAbbreviationsAreAnOption() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final Set<HintOption> options = EnumSet.copyOf(DEFAULTS);
        options.add(HintOption.ABBREVIATIONS);
        final Map<String, String> texts = texts(file, options);
        assertEquals("✖ v(G) 22 > 20 · ▲ CogC 21 > 15", texts.get("int tangled"));
        assertEquals("▲ WMC 35 > 31", texts.get("public class Shop"));
    }

    // The value, which side of the threshold it is on and the threshold, as in the rest of the plugin
    public void testAValueBeyondAThresholdIsNotReadAsAPart() {
        final Metric comments = ClassMetrics.COMMENT_RATIO;
        final Metric complexity = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        Languages.english(() -> {
            assertEquals("▲ Comment Ratio 5% < 20%", part(comments, 0.05, Side.BELOW, 0.2, Severity.WARNING));
            assertEquals("✖ Comment Ratio 60% > 50%", part(comments, 0.6, Side.ABOVE, 0.5, Severity.ERROR));
            assertEquals("▲ Cyclomatic 1 < 5", part(complexity, 1, Side.BELOW, 5, Severity.WARNING));
            assertEquals("▲ Cyclomatic 1,234 > 1,000", part(complexity, 1234, Side.ABOVE, 1000, Severity.WARNING));
        });
        Languages.spanish(() -> assertEquals("▲ Ciclomática 1 < 5",
                part(complexity, 1, Side.BELOW, 5, Severity.WARNING)));
    }

    private static String part(Metric metric, double value, Side side, double limit, Severity severity) {
        return EditorTexts.hintPart(metric, value, new Assessment(severity, new Limit(side,
                severity == Severity.ERROR ? ThresholdLevel.ERROR : ThresholdLevel.WARNING, limit, Source.PROFILE), List.of()), false);
    }

    // The full names are too long for a hint
    public void testEveryMetricOfTheHintsHasAShortName() {
        final Runnable check = () -> {
            for (final HintOption option : HintOption.values()) {
                for (final String id : option.metricIds()) {
                    final Metric metric = Objects.requireNonNull(selected.getMetricInstance(id)).getMetric();
                    assertFalse(id, metric.getDisplayName().equals(MetricShortNames.of(metric)));
                }
            }
        };
        Languages.english(check);
        Languages.spanish(check);
    }

    public void testSpanishTexts() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final List<MetricHints.Hint> hints = Languages.spanish(() -> hints(file, DEFAULTS));
        assertEquals("▲ Ciclomática 12 > 10 · Cognitiva 11", hints.get(2).text());
        assertEquals(List.of("▲ Complejidad ciclomática (v(G)) 12: rebasa el umbral de aviso (> 10)",
                Languages.spanish(() -> summaryOf("method.cc")), "Complejidad cognitiva 11",
                "Umbrales del perfil «Revisión rápida de salud» · Stau Metro",
                "Haz clic en un valor para ver de dónde sale"), tooltip(hints.get(2)));
        assertEquals(List.of("▲ Complejidad ciclomática (v(G)) 12"), boldIn(hints.get(2)));
    }

    // What is beyond a threshold is what there is to read: the mark of the hint, the name with the abbreviation, the
    // threshold and what the metric measures
    public void testTooltipNamesTheMetricsAndTheProfile() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final List<MetricHints.Hint> hints = Languages.english(() -> hints(file, DEFAULTS));
        assertEquals(List.of("✖ Cyclomatic Complexity (v(G)) 22: beyond the error threshold (> 20)",
                Languages.english(() -> summaryOf("method.cc")),
                "▲ Cognitive Complexity (CogC) 21: beyond the warning threshold (> 15)",
                Languages.english(() -> summaryOf("method.cognitive-complexity")),
                "Thresholds of the profile 'Quick health check' · Stau Metro",
                "Click a value to see what adds up to it"), tooltip(hints.get(3)));
        assertEquals(List.of("✖ Cyclomatic Complexity (v(G)) 22", "▲ Cognitive Complexity (CogC) 21"),
                boldIn(hints.get(3)));
        assertEquals("the thresholds are there when every value is fine", List.of(
                "Cyclomatic Complexity (v(G)) 1: not beyond any threshold (warning > 10, error > 20)",
                "Cognitive Complexity (CogC) 0: not beyond any threshold (warning > 15, error > 25)",
                "Thresholds of the profile 'Quick health check' · Stau Metro",
                "Click a value to see what adds up to it"), tooltip(hints.get(1)));
    }

    // The lines that the user reads
    private static List<String> tooltip(MetricHints.Hint hint) {
        return Objects.requireNonNull(Tooltips.shown(hint.tooltip())).lines().toList();
    }

    private static List<String> boldIn(MetricHints.Hint hint) {
        return Pattern.compile("<b>(.*?)</b>").matcher(hint.tooltip()).results()
                .map(found -> StringUtil.unescapeXmlEntities(found.group(1))).toList();
    }

    // What the metric measures, a line of the tooltip under its value
    private static String summaryOf(String metricId) {
        return MetricHelpRenderer.plainText(Objects.requireNonNull(
                Objects.requireNonNull(MetricCatalog.getInstance().conceptFor(metricId)).summary()));
    }

    // The help of a metric is HTML, and the tooltip and the preview of the quick fix show plain text. With every
    // metric, as those of the hints may have no markup in their summaries
    public void testWhatAMetricMeasuresIsShownWithoutTheMarkupOfItsHelp() {
        final Pattern markup = Pattern.compile("</?[a-z]+\\b[^>]*>|&(?:amp|lt|gt|quot|nbsp|#\\d+);");
        final Runnable check = () -> {
            int withMarkup = 0;
            for (final MetricInstance instance : selected.getMetricInstances()) {
                final Metric metric = instance.getMetric();
                final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric.getId());
                if (concept == null || concept.summary() == null) {
                    continue;
                }
                withMarkup += markup.matcher(concept.summary()).find() ? 1 : 0;
                final String summary = Objects.requireNonNull(EditorTexts.summary(metric), metric.getId());
                assertFalse(summary, markup.matcher(summary).find());
            }
            assertTrue("no summary has markup, so this checks nothing", withMarkup > 0);
        };
        Languages.english(check);
        Languages.spanish(check);
    }

    // The catalog gives the lines of a class no threshold
    public void testTheTooltipOfAMetricWithoutThresholds() {
        final PsiFile file = myFixture.configureByText("Shop.java", "class Shop {\n}\n");
        assertEquals(List.of("Source Lines of Code (NCLOC) 2",
                "Thresholds of the profile 'Quick health check' · Stau Metro",
                "Click a value to read about its metric"),
                tooltip(Languages.english(() -> hints(file, EnumSet.of(HintOption.CLASS_SOURCE_LINES))).get(0)));
    }

    public void testThresholdsOfTheLastUsedProfile() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        // the profile of the complexity has the metrics of the hints, with the reference thresholds of the catalog
        selected = Profiles.prebuilt("complexity");
        final List<MetricHints.Hint> hints = Languages.english(() -> hints(file, DEFAULTS));
        assertEquals("▲ Cyclomatic 12 > 10 · Cognitive 11", hints.get(2).text());
        assertContainsElements(tooltip(hints.get(2)), "Thresholds of the profile 'Complexity metrics' · Stau Metro");
    }

    // The tooltip names the profile of the thresholds, which is not the selected one
    public void testAProfileWithNothingForTheEditorIsReplacedByTheQuickHealthCheck() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        selected = Profiles.prebuilt("dependencies");
        final List<MetricHints.Hint> hints = Languages.english(() -> hints(file, DEFAULTS));
        assertEquals("▲ Cyclomatic 12 > 10 · Cognitive 11", hints.get(2).text());
        assertContainsElements(tooltip(hints.get(2)), "Thresholds of the profile 'Quick health check' · Stau Metro");
    }

    // The profile judges nothing with a metric that it has switched off, as the inspection
    public void testAMetricThatTheProfileHasOffHasNoMarkNorThreshold() throws IOException {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile without = repository.duplicateProfile(selected, repository.generateNewProfileName("without"));
        try {
            Objects.requireNonNull(without.getMetricInstance("method.cognitive-complexity")).setEnabled(false);
            selected = without;
            final Set<HintOption> options = EnumSet.copyOf(DEFAULTS);
            assertEquals("✖ Cyclomatic 22 > 20 · Cognitive 21", texts(file, options).get("int tangled"));
            assertContainsElements(tooltip(Languages.english(() -> hints(file, options)).get(3)),
                    "Cognitive Complexity 21");
            // and its trivial values do not make a hint of every getter
            options.add(HintOption.SKIP_FAR_FROM_THRESHOLDS);
            assertFalse(texts(file, options).toString(), texts(file, options).containsKey("@Deprecated"));
            options.add(HintOption.ONLY_BEYOND_THRESHOLDS);
            assertEquals("✖ Cyclomatic 22 > 20", texts(file, options).get("int tangled"));
        } finally {
            repository.deleteProfile(without);
        }
    }

    // The inspection underlines the name for them, and the hint would not say why
    public void testTheMetricsBeyondAThresholdAreInTheHintWithTheirOptionOff() {
        final PsiFile file = myFixture.configureByText("Long.java", "class Long {\n    int straight(int a) {\n"
                + "        a++;\n".repeat(30) + "        return a;\n    }\n    int one() { return 1; }\n}\n");
        final Set<HintOption> options = EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY);
        options.add(HintOption.SKIP_FAR_FROM_THRESHOLDS);
        assertEquals(Map.of("int straight", "Cyclomatic 1 · ▲ Code lines 33 > 30"), texts(file, options));
        options.add(HintOption.ONLY_BEYOND_THRESHOLDS);
        assertEquals(Map.of("int straight", "▲ Code lines 33 > 30"), texts(file, options));
        assertEquals("who has switched off all those of methods wants no hint on them", Map.of("class Long",
                "Weighted complexity 2"), texts(file, EnumSet.of(HintOption.WEIGHTED_METHOD_COMPLEXITY)));
    }

    // The hints of the file with `selected` as the last used profile, computed off the EDT as the daemon does
    private List<MetricHints.Hint> hints(PsiFile file, Set<HintOption> options) {
        final List<List<MetricHints.Hint>> hints = new java.util.ArrayList<>();
        Profiles.withSelected(selected, () -> hints.add(EditorTestSupport.inBackground(() -> MetricHints.collect(
                file, options, ProfileLimits.of(ProfileLimits.LAST_USED)))));
        return hints.get(0);
    }

    // The text of each hint, by the start of the line of its offset (trimmed)
    private Map<String, String> texts(PsiFile file, Set<HintOption> options) {
        final Map<String, String> texts = new LinkedHashMap<>();
        final String text = file.getText();
        for (final MetricHints.Hint hint : Languages.english(() -> hints(file, options))) {
            final int end = text.indexOf('\n', hint.offset());
            final String line = text.substring(hint.offset(), end < 0 ? text.length() : end);
            texts.put(lineStart(line), hint.text());
        }
        return texts;
    }

    // The first two words of the line, three if the first is `public`
    private static String lineStart(String line) {
        final String[] words = line.trim().split("[ (]");
        if (words.length >= 3 && words[0].equals("public")) {
            return words[0] + " " + words[1] + " " + words[2];
        }
        return words.length == 1 ? words[0] : words[0] + " " + words[1];
    }
}
