package stau.metro.editor;

import com.intellij.psi.PsiFile;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricsProfile;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The hints of a file ([MetricHints]): which elements get one, where, and what it says, for each set of options, with
/// the thresholds of the last used profile (the Quick health check here: `v(G)` warning > 10, error > 20; `CogC`
/// warning > 15, error > 25; `WMC` warning > 31, error > 47; `NBD` warning > 3, error > 5; `NCLOC` of a method warning
/// > 30, error > 100).
public class MetricHintsTest extends MetricTestCase {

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
        assertEquals("Stau Metro, umbrales del perfil 'Revisión rápida de salud': Complejidad ciclomática 12, rebasa "
                + "el umbral de aviso > 10 · Complejidad cognitiva 11", hints.get(2).tooltip());
    }

    public void testTooltipNamesTheMetricsAndTheProfile() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        final List<MetricHints.Hint> hints = Languages.english(() -> hints(file, DEFAULTS));
        assertEquals("Stau Metro, thresholds of the profile 'Quick health check': Cyclomatic Complexity 22, beyond "
                + "the error threshold > 20 · Cognitive Complexity 21, beyond the warning threshold > 15",
                hints.get(3).tooltip());
    }

    public void testThresholdsOfTheLastUsedProfile() {
        final PsiFile file = myFixture.configureByText("Shop.java", JAVA);
        // the profile of the complexity has the metrics of the hints, with the reference thresholds of the catalog
        selected = Profiles.prebuilt("complexity");
        final List<MetricHints.Hint> hints = Languages.english(() -> hints(file, DEFAULTS));
        assertEquals("v(G) 12 > warning 10 · CogC 11", hints.get(2).text());
        assertTrue(hints.get(2).tooltip(), hints.get(2).tooltip().contains("'" + selected.getName() + "'"));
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
