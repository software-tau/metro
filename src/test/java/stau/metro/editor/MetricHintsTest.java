package stau.metro.editor;

import com.intellij.openapi.util.SystemInfo;
import com.intellij.psi.PsiFile;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;
import stau.metro.thresholds.Assessment;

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

    // The key of a click on a hint, as its tooltip names it
    private static final String CLICK_KEY = SystemInfo.isMac ? "Cmd" : "Ctrl";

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
        expected.put(shop, "WMC 35 > warning 31");
        expected.put(simple, "v(G) 1 · CogC 0");
        expected.put(method + " branchy", "v(G) 12 > warning 10 · CogC 11");
        expected.put(method + " tangled", "v(G) 22 > error 20 · CogC 21 > warning 15");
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
        methodsOnly.put("fun size", "v(G) 1 · CogC 0");
        assertEquals(methodsOnly, texts(file, EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY,
                HintOption.COGNITIVE_COMPLEXITY)));
        final Map<String, String> withLines = new LinkedHashMap<>();
        withLines.put("fun size", "v(G) 1 · CogC 0 · NCLOC 1");
        assertEquals(withLines, texts(file, EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY,
                HintOption.COGNITIVE_COMPLEXITY, HintOption.METHOD_SOURCE_LINES)));
        assertEquals(Map.of(), texts(file, EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY,
                HintOption.ONLY_BEYOND_THRESHOLDS)));
        final Map<String, String> withClass = texts(file, DEFAULTS);
        assertEquals("v(G) 1 · CogC 0", withClass.get("fun size"));
        assertEquals("WMC 2", withClass.get("class Shop"));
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
        expected.put("public class Shop", "WMC 35 > warning 31");
        expected.put("int branchy", "v(G) 12 > warning 10");
        expected.put("int tangled", "v(G) 22 > error 20 · CogC 21 > warning 15");
        assertEquals(expected, texts(file, options));
    }

    // v(G) 4 and CogC 3 are under half of their warning thresholds, 10 and 15; v(G) 5 is not, and the hint is whole
    public void testElementsFarFromTheirThresholdsAreSkipped() {
        final Set<HintOption> options = EnumSet.copyOf(DEFAULTS);
        options.add(HintOption.SKIP_FAR_FROM_THRESHOLDS);
        final PsiFile java = myFixture.configureByText("Shop.java", "class Shop {\n    int simple() { return 1; }\n"
                + javaBranches("far", 3) + javaBranches("near", 4) + "}\n");
        assertEquals(Map.of("int near", "v(G) 5 · CogC 4"), texts(java, options));
        final PsiFile kotlin = myFixture.configureByText("Shop.kt", "class Shop {\n    fun simple() = 1\n"
                + kotlinBranches("far", 3) + kotlinBranches("near", 4) + "}\n");
        assertEquals(Map.of("fun near", "v(G) 5 · CogC 4"), texts(kotlin, options));
        // WMC 16, over half of 31
        final PsiFile large = myFixture.configureByText("Large.java", "class Large {\n" + javaBranches("a", 3)
                + javaBranches("b", 3) + javaBranches("c", 3) + javaBranches("d", 3) + "}\n");
        assertEquals(Map.of("class Large", "WMC 16"), texts(large, options));
    }

    // Trivial for two of the metrics is not trivial: each value that would show counts
    public void testALongMethodWithoutBranchesIsNotSkipped() {
        final Set<HintOption> options = EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY, HintOption.METHOD_SOURCE_LINES,
                HintOption.SKIP_FAR_FROM_THRESHOLDS);
        final PsiFile file = myFixture.configureByText("Long.java", "class Long {\n    int straight(int a) {\n"
                + "        a++;\n".repeat(30) + "        return a;\n    }\n    int one() { return 1; }\n}\n");
        assertEquals(Map.of("int straight", "v(G) 1 · NCLOC 33 > warning 30"), texts(file, options));
        options.remove(HintOption.METHOD_SOURCE_LINES);
        assertEquals(Map.of(), texts(file, options));
    }

    // A value without thresholds has nothing to be far from
    public void testAMetricWithoutThresholdsIsNeverSkipped() {
        final PsiFile file = myFixture.configureByText("Shop.java", "class Shop {\n    int simple() { return 1; }\n}\n");
        assertEquals(Map.of("class Shop", "WMC 1 · NCLOC 3"), texts(file, EnumSet.of(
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
        assertEquals("v(G) 12 > warning 10", alone.get("int branchy"));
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
        expected.put("class A", "NCLOC 5");
        expected.put("void nested", "NBD 4 > warning 3 · NCLOC 3");
        expected.put("interface I", "NCLOC 4");
        expected.put("int f", "NCLOC 1");
        expected.put("void g", "NCLOC 1");
        assertEquals(expected, texts(file, EnumSet.of(HintOption.NESTED_BLOCK_DEPTH,
                HintOption.METHOD_SOURCE_LINES, HintOption.CLASS_SOURCE_LINES)));
    }

    public void testSpanishTexts() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final List<MetricHints.Hint> hints = Languages.spanish(() -> hints(file, DEFAULTS));
        assertEquals("v(G) 12 > aviso 10 · CogC 11", hints.get(2).text());
        assertEquals(List.of("Complejidad ciclomática (v(G)) 12: rebasa el umbral de aviso (> 10)",
                Languages.spanish(() -> summaryOf("method.cc")), "",
                "Complejidad cognitiva (CogC) 11: no rebasa ningún umbral (aviso > 15, error > 25)",
                Languages.spanish(() -> summaryOf("method.cognitive-complexity")), "",
                "Umbrales del perfil «Revisión rápida de salud» · Stau Metro",
                CLICK_KEY + "+clic en un valor para leer sobre su métrica"), hints.get(2).tooltip());
    }

    // The name with the abbreviation of the hint, and an empty line after each metric
    public void testTooltipNamesTheMetricsAndTheProfile() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final List<MetricHints.Hint> hints = Languages.english(() -> hints(file, DEFAULTS));
        assertEquals(List.of("Cyclomatic Complexity (v(G)) 22: beyond the error threshold (> 20)",
                Languages.english(() -> summaryOf("method.cc")), "",
                "Cognitive Complexity (CogC) 21: beyond the warning threshold (> 15)",
                Languages.english(() -> summaryOf("method.cognitive-complexity")), "",
                "Thresholds of the profile 'Quick health check' · Stau Metro",
                CLICK_KEY + "+click a value to read about its metric"), hints.get(3).tooltip());
        assertEquals("the thresholds are there when the value is fine",
                "Cyclomatic Complexity (v(G)) 1: not beyond any threshold (warning > 10, error > 20)",
                hints.get(1).tooltip().getFirst());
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
                final List<String> tooltip = EditorTexts.tooltipPart(metric, 1, Assessment.NONE);
                assertEquals(metric.getId(), 2, tooltip.size());
                assertFalse(tooltip.toString(), markup.matcher(tooltip.get(1)).find());
                assertEquals(tooltip.get(1), EditorTexts.summary(metric));
            }
            assertTrue("no summary has markup, so this checks nothing", withMarkup > 0);
        };
        Languages.english(check);
        Languages.spanish(check);
    }

    // The catalog gives the lines of a class no threshold
    public void testTheTooltipOfAMetricWithoutThresholds() {
        final PsiFile file = myFixture.configureByText("Shop.java", "class Shop {\n}\n");
        assertEquals(List.of("Source Lines of Code (NCLOC) 2", Languages.english(() -> summaryOf("class.ncloc")), "",
                "Thresholds of the profile 'Quick health check' · Stau Metro",
                CLICK_KEY + "+click a value to read about its metric"),
                Languages.english(() -> hints(file, EnumSet.of(HintOption.CLASS_SOURCE_LINES))).get(0).tooltip());
    }

    public void testThresholdsOfTheLastUsedProfile() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        // the profile of the complexity has the metrics of the hints, with the reference thresholds of the catalog
        selected = Profiles.prebuilt("complexity");
        final List<MetricHints.Hint> hints = Languages.english(() -> hints(file, DEFAULTS));
        assertEquals("v(G) 12 > warning 10 · CogC 11", hints.get(2).text());
        assertContainsElements(hints.get(2).tooltip(), "Thresholds of the profile 'Complexity metrics' · Stau Metro");
    }

    // The tooltip names the profile of the thresholds, which is not the selected one
    public void testAProfileWithNothingForTheEditorIsReplacedByTheQuickHealthCheck() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        selected = Profiles.prebuilt("dependencies");
        final List<MetricHints.Hint> hints = Languages.english(() -> hints(file, DEFAULTS));
        assertEquals("v(G) 12 > warning 10 · CogC 11", hints.get(2).text());
        assertContainsElements(hints.get(2).tooltip(), "Thresholds of the profile 'Quick health check' · Stau Metro");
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
