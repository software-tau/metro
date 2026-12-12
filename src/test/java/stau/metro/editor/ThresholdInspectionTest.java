package stau.metro.editor;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInspection.options.OptCheckbox;
import com.intellij.codeInspection.options.OptDropdown;
import com.intellij.codeInspection.options.OptPane;
import org.jdom.Element;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/// The inspection «Stau Metro: threshold exceeded» ([ThresholdInspection]) in the editor: its problems in Java and in
/// Kotlin with the thresholds of the last used profile (the Quick health check here) or of the profile of its options,
/// only the errors if so chosen, suppressed with the mechanism of each language, and its options and description.
public class ThresholdInspectionTest extends MetricTestCase {

    // v(G) 1 + 12 + 22 = WMC 35: warning > 31 in the Quick health check; LCOM 3 (no method shares a field): warning > 1
    private static final String JAVA = """
            package p;

            public class Shop {
                int simple() { return 1; }

            """ + MetricHintsTest.javaBranches("branchy", 11) + """

            """ + MetricHintsTest.javaBranches("tangled", 21) + """
            }
            """;

    private static final String KOTLIN = """
            package p

            class Shop {
                fun simple() = 1

            """ + MetricHintsTest.kotlinBranches("branchy", 11) + """

            """ + MetricHintsTest.kotlinBranches("tangled", 21) + """
            }
            """;

    private static final List<String> QUICK_HEALTH_CHECK_PROBLEMS = List.of(
            "Shop: Lack of Cohesion of Methods is 3: beyond the warning threshold (> 1)",
            "Shop: Weighted Method Complexity is 35: beyond the warning threshold (> 31)",
            "branchy: Cyclomatic Complexity is 12: beyond the warning threshold (> 10)",
            "tangled: Cognitive Complexity is 21: beyond the warning threshold (> 15)",
            "tangled: Cyclomatic Complexity is 22: beyond the error threshold (> 20)");

    private final List<MetricsProfile> created = new ArrayList<>();

    @Override
    protected void tearDown() throws Exception {
        try {
            for (final MetricsProfile profile : created) {
                MetricsProfileRepository.getInstance().deleteProfile(profile);
            }
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    public void testJavaProblemsBeyondTheThresholdsOfTheLastUsedProfile() {
        assertEquals(QUICK_HEALTH_CHECK_PROBLEMS, problems("Shop.java", JAVA, new ThresholdInspection()));
    }

    public void testKotlinProblemsBeyondTheThresholdsOfTheLastUsedProfile() {
        assertEquals(QUICK_HEALTH_CHECK_PROBLEMS, problems("Shop.kt", KOTLIN, new ThresholdInspection()));
    }

    // The `<init>` row of a Kotlin class is the class itself: its problem is on the class name and says that it is the
    // initialization of the class that goes beyond the threshold
    public void testKotlinInitializationProblemSaysSo() {
        final StringBuilder source = new StringBuilder("package p\n\nclass Wide(a: Int) {\n    init {\n");
        for (int i = 0; i < 21; i++) {
            source.append("        if (a == ").append(i).append(") println(a)\n");
        }
        source.append("    }\n}\n");
        assertEquals(List.of(
                "Wide: Cognitive Complexity of the initialization of the class is 21: beyond the warning threshold "
                        + "(> 15)",
                "Wide: Cyclomatic Complexity of the initialization of the class is 22: beyond the error threshold "
                        + "(> 20)"),
                problems("Wide.kt", source.toString(), new ThresholdInspection()));
    }

    public void testSpanishKotlinInitializationProblem() {
        final StringBuilder source = new StringBuilder("package p\n\nclass Wide(a: Int) {\n    init {\n");
        for (int i = 0; i < 21; i++) {
            source.append("        if (a == ").append(i).append(") println(a)\n");
        }
        source.append("    }\n}\n");
        assertEquals(List.of("Wide: Complejidad ciclomática de la inicialización de la clase vale 22: rebasa el "
                + "umbral de error (> 20)",
                "Wide: Complejidad cognitiva de la inicialización de la clase vale 21: rebasa el umbral de aviso "
                + "(> 15)"),
                Languages.spanish(() -> highlight("Wide.kt", source.toString(), new ThresholdInspection())));
    }

    public void testOnlyErrors() {
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.onlyErrors = true;
        assertEquals(List.of("tangled: Cyclomatic Complexity is 22: beyond the error threshold (> 20)"),
                problems("Shop.java", JAVA, inspection));
    }

    public void testTheProfileOfTheOptions() throws Exception {
        final MetricsProfile profile = emptyProfile();
        final MetricInstance cc = profile.getMetricInstance("method.cc");
        cc.setEnabled(true);
        cc.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(5));
        // enabled, but it needs the rest of the project: the inspection leaves it out
        final MetricInstance dit = profile.getMetricInstance("class.dit");
        dit.setEnabled(true);
        dit.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(0));
        // with a threshold, but disabled
        final MetricInstance cognitive = profile.getMetricInstance("method.cognitive-complexity");
        cognitive.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(1));

        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.profile = ProfileLimits.keyOf(profile);
        assertEquals(List.of(
                "branchy: Cyclomatic Complexity is 12: beyond the warning threshold (> 5)",
                "tangled: Cyclomatic Complexity is 22: beyond the error threshold (> 20)"),
                problems("Shop.java", JAVA, inspection));
    }

    public void testAPrebuiltProfileOfTheOptions() {
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.profile = "prebuilt:complexity";
        assertEquals(ProfileLimits.find(inspection.profile), Profiles.prebuilt("complexity"));
        final List<String> problems = problems("Shop.java", JAVA, inspection);
        assertTrue(problems.toString(),
                problems.contains("tangled: Cyclomatic Complexity is 22: beyond the error threshold (> 20)"));
    }

    public void testAProfileThatIsGoneFallsBackToTheLastUsedOne() {
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.profile = "a profile deleted since";
        assertEquals(QUICK_HEALTH_CHECK_PROBLEMS, problems("Shop.java", JAVA, inspection));
    }

    public void testJavaSuppression() {
        final String suppressed = JAVA
                .replace("    int tangled", "    @SuppressWarnings(\"" + ThresholdInspection.SHORT_NAME + "\")\n"
                        + "    int tangled")
                .replace("    int branchy", "    /** @noinspection " + ThresholdInspection.SHORT_NAME + " */\n"
                        + "    int branchy");
        assertEquals(List.of("Shop: Lack of Cohesion of Methods is 3: beyond the warning threshold (> 1)",
                "Shop: Weighted Method Complexity is 35: beyond the warning threshold (> 31)"),
                problems("Shop.java", suppressed, new ThresholdInspection()));
        final String wholeClass = JAVA.replace("public class Shop",
                "@SuppressWarnings(\"" + ThresholdInspection.SHORT_NAME + "\")\npublic class Shop");
        assertEquals(List.of(), problems("Shop.java", wholeClass, new ThresholdInspection()));
    }

    public void testKotlinSuppression() {
        final String suppressed = KOTLIN.replace("    fun tangled",
                "    @Suppress(\"" + ThresholdInspection.SHORT_NAME + "\")\n    fun tangled");
        assertEquals(List.of("Shop: Lack of Cohesion of Methods is 3: beyond the warning threshold (> 1)",
                "Shop: Weighted Method Complexity is 35: beyond the warning threshold (> 31)",
                "branchy: Cyclomatic Complexity is 12: beyond the warning threshold (> 10)"),
                problems("Shop.kt", suppressed, new ThresholdInspection()));
    }

    public void testSpanishProblems() {
        final List<String> problems = Languages.spanish(() -> highlight("Shop.java", JAVA, new ThresholdInspection()));
        assertTrue(problems.toString(), problems.contains(
                "tangled: Complejidad ciclomática vale 22: rebasa el umbral de error (> 20)"));
    }

    public void testAFileWithoutClassesHasNoProblems() {
        assertEquals(List.of(), problems("package-info.java", "package p;\n", new ThresholdInspection()));
        assertEquals(List.of(), problems("a.txt", "if if if", new ThresholdInspection()));
    }

    public void testOptions() throws Exception {
        final MetricsProfile profile = emptyProfile();
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.profile = "a profile deleted since";
        final OptPane pane = Languages.english(inspection::getOptionsPane);
        final OptDropdown profiles = (OptDropdown) pane.findControl("profile");
        final List<String> keys = profiles.options().stream().map(OptDropdown.Option::key).toList();
        assertEquals("the last used profile comes first", ProfileLimits.LAST_USED, keys.get(0));
        assertTrue(keys.toString(), keys.contains("prebuilt:" + PrebuiltMetricProfile.QUICK_HEALTH_CHECK));
        assertTrue(keys.toString(), keys.contains(profile.getName()));
        assertEquals("a stale choice stays", "a profile deleted since", keys.get(keys.size() - 1));
        assertEquals("Last used (in Calculate Metrics)", profiles.options().get(0).label().label());
        assertTrue(pane.findControl("onlyErrors") instanceof OptCheckbox);

        inspection.profile = ProfileLimits.keyOf(profile);
        inspection.onlyErrors = true;
        final Element settings = new Element("tool");
        inspection.writeSettings(settings);
        final ThresholdInspection read = new ThresholdInspection();
        read.readSettings(settings);
        assertEquals(profile.getName(), read.profile);
        assertTrue(read.onlyErrors);
    }

    public void testDescriptionInTheLanguageOfThePlugin() {
        final ThresholdInspection inspection = new ThresholdInspection();
        final String english = Languages.english(inspection::getStaticDescription);
        final String spanish = Languages.spanish(inspection::getStaticDescription);
        assertNotNull(english);
        assertNotNull(spanish);
        assertTrue(english, english.contains("@SuppressWarnings(\"" + ThresholdInspection.SHORT_NAME + "\")"));
        assertTrue(spanish, spanish.contains("@SuppressWarnings(\"" + ThresholdInspection.SHORT_NAME + "\")"));
        assertTrue(spanish, spanish.contains("umbral"));
        assertFalse(spanish.equals(english));
    }

    // A user profile with no metric enabled, deleted after the test
    private MetricsProfile emptyProfile() throws Exception {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile profile = repository.createEmptyProfile(repository.generateNewProfileName("editor"));
        created.add(profile);
        return profile;
    }

    // The problems of the inspection in the file in English, with the Quick health check as the last used profile
    private List<String> problems(String fileName, String text, ThresholdInspection inspection) {
        return Languages.english(() -> highlight(fileName, text, inspection));
    }

    // The problems of the inspection in the file, as "<marked text>: <description>", by offset and description, with
    // the Quick health check as the last used profile
    private List<String> highlight(String fileName, String text, ThresholdInspection inspection) {
        myFixture.configureByText(fileName, text);
        myFixture.enableInspections(inspection);
        final List<HighlightInfo> infos = new ArrayList<>();
        Profiles.withSelected(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK),
                () -> infos.addAll(myFixture.doHighlighting()));
        return infos.stream()
                .filter(info -> ThresholdInspection.SHORT_NAME.equals(info.getInspectionToolId()))
                .sorted(Comparator.comparingInt(HighlightInfo::getStartOffset)
                        .thenComparing(HighlightInfo::getDescription))
                .map(info -> info.getText() + ": " + info.getDescription())
                .toList();
    }
}
