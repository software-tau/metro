package stau.metro.editor;

import com.intellij.codeHighlighting.HighlightDisplayLevel;
import com.intellij.codeInsight.daemon.HighlightDisplayKey;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInspection.options.OptCheckbox;
import com.intellij.codeInspection.options.OptDropdown;
import com.intellij.codeInspection.options.OptPane;
import com.intellij.profile.codeInspection.InspectionProjectProfileManager;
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

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/// The inspection «Stau Metro: value beyond a threshold» ([ThresholdInspection]) in the editor: its problems in Java
/// and in Kotlin with the thresholds of the last used profile (the Quick health check here) or of the profile of its
/// options, only the errors if so chosen, suppressed with the mechanism of each language, and its options and
/// description.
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
        assertEquals(List.of("Wide: Complejidad ciclomática 22 en la inicialización de la clase: rebasa el "
                + "umbral de error (> 20)",
                "Wide: Complejidad cognitiva 21 en la inicialización de la clase: rebasa el umbral de aviso "
                + "(> 15)"),
                Languages.spanish(() -> highlight("Wide.kt", source.toString(), new ThresholdInspection())));
    }

    public void testOnlyErrors() {
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.onlyErrors = true;
        assertEquals(List.of("tangled: Cyclomatic Complexity is 22: beyond the error threshold (> 20)"),
                problems("Shop.java", JAVA, inspection));
    }

    // In a list of problems, and in the editor, the two levels of threshold do not look the same
    public void testAWarningThresholdGivesAWeakWarningAndAnErrorOneTheSeverityOfTheInspection() {
        final ThresholdInspection inspection = new ThresholdInspection();
        assertEquals(List.of("WEAK WARNING", "WEAK WARNING", "WEAK WARNING", "WEAK WARNING", "WARNING"),
                severities(inspection));
        inspection.weakWarnings = false;
        assertEquals(List.of("WARNING", "WARNING", "WARNING", "WARNING", "WARNING"), severities(inspection));
    }

    // The platform hides the weak warning that has the same name marked as an error, that of tangled
    public void testTheSeverityOfTheInspectionIsThatOfTheErrorThresholds() {
        final ThresholdInspection inspection = new ThresholdInspection();
        myFixture.enableInspections(inspection);
        setLevel(HighlightDisplayLevel.ERROR);
        assertEquals(List.of("WEAK WARNING", "WEAK WARNING", "WEAK WARNING", "ERROR"), severitiesNow());
        inspection.weakWarnings = false;
        assertEquals(List.of("ERROR", "ERROR", "ERROR", "ERROR", "ERROR"), severitiesNow());
    }

    // Who chose no highlighting for the inspection does not get weak warnings instead
    public void testWithoutHighlightingNoValueIsMarked() {
        myFixture.enableInspections(new ThresholdInspection());
        setLevel(HighlightDisplayLevel.DO_NOT_SHOW);
        assertEquals(List.of(), severitiesNow().stream().filter(severity -> !severity.equals("INFORMATION")).toList());
    }

    private void setLevel(HighlightDisplayLevel level) {
        InspectionProjectProfileManager.getInstance(getProject()).getCurrentProfile().setErrorLevel(
                Objects.requireNonNull(HighlightDisplayKey.find(ThresholdInspection.SHORT_NAME)), level, getProject());
    }

    private List<String> severities(ThresholdInspection inspection) {
        myFixture.enableInspections(inspection);
        return severitiesNow();
    }

    // The severity of each problem of the Java file, in the order of QUICK_HEALTH_CHECK_PROBLEMS
    private List<String> severitiesNow() {
        myFixture.configureByText("Shop.java", JAVA);
        return Languages.english(() -> infos(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK)).stream()
                .map(info -> info.getSeverity().getName())
                .toList());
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

    // Calculating once with it, or selecting it, turned the inspection off in silence
    public void testALastUsedProfileWithNothingForTheEditorIsReplacedByTheQuickHealthCheck() {
        assertEquals(QUICK_HEALTH_CHECK_PROBLEMS, Languages.english(() -> highlight("Shop.java", JAVA,
                new ThresholdInspection(), Profiles.prebuilt("dependencies"))));
    }

    // Chosen in the options, it is the profile of the inspection even if it checks nothing
    public void testAProfileOfTheOptionsWithNothingForTheEditorIsNotReplaced() {
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.profile = "prebuilt:dependencies";
        assertEquals(List.of(), problems("Shop.java", JAVA, inspection));
    }

    // The option says which profile that is now, and which one the editor uses if it is another
    public void testTheOptionOfTheLastUsedProfileNamesIt() {
        Profiles.withSelected(Profiles.prebuilt("complexity"), () -> {
            assertEquals("Last selected: Complexity metrics",
                    Languages.english(this::lastUsedLabel));
            assertEquals("El último elegido: Métricas de complejidad",
                    Languages.spanish(this::lastUsedLabel));
        });
        Profiles.withSelected(Profiles.prebuilt("dependencies"), () -> {
            assertEquals("Last selected (uses Quick health check instead)", Languages.english(this::lastUsedLabel));
            assertEquals("El último elegido (en su lugar, Revisión rápida de salud)", Languages.spanish(this::lastUsedLabel));
        });
    }

    // The list is as wide as its longest option, and with its arrow out of the pane it looks like a text field
    public void testALongNameOfAProfileDoesNotWidenTheOptions() throws IOException {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile profile = repository.createEmptyProfile(
                "The thresholds that every team of the department agreed on in the last quarter of the year");
        try {
            Profiles.withSelected(profile, () -> Languages.spanish(() -> {
                final OptDropdown profiles =
                        (OptDropdown) new ThresholdInspection().getOptionsPane().findControl("profile");
                for (OptDropdown.Option option : profiles.options()) {
                    assertTrue(option.label().label(), option.label().label().length() <= 60);
                }
            }));
        } finally {
            repository.deleteProfile(profile);
        }
    }

    private String lastUsedLabel() {
        final OptDropdown profiles = (OptDropdown) new ThresholdInspection().getOptionsPane().findControl("profile");
        return profiles.options().get(0).label().label();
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
                "tangled: Complejidad ciclomática 22: rebasa el umbral de error (> 20)"));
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
        assertTrue(pane.findControl("onlyErrors") instanceof OptCheckbox);
        assertEquals("Report values beyond a warning threshold as weak warnings",
                ((OptCheckbox) pane.findControl("weakWarnings")).label().label());

        inspection.profile = ProfileLimits.keyOf(profile);
        inspection.onlyErrors = true;
        inspection.weakWarnings = false;
        final Element settings = new Element("tool");
        inspection.writeSettings(settings);
        final ThresholdInspection read = new ThresholdInspection();
        read.readSettings(settings);
        assertEquals(profile.getName(), read.profile);
        assertTrue(read.onlyErrors);
        assertFalse(read.weakWarnings);
        final ThresholdInspection old = new ThresholdInspection();
        settings.removeContent(settings.getChildren().stream()
                .filter(option -> "weakWarnings".equals(option.getAttributeValue("name"))).findFirst().orElseThrow());
        old.readSettings(settings);
        assertTrue("the settings of before the option have it on", old.onlyErrors && old.weakWarnings);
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

    private List<String> highlight(String fileName, String text, ThresholdInspection inspection) {
        return highlight(fileName, text, inspection, Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK));
    }

    // The problems of the inspection in the file, as "<marked text>: <description>", by offset and description, with
    // that profile as the last used one
    private List<String> highlight(String fileName, String text, ThresholdInspection inspection,
                                   MetricsProfile lastUsed) {
        myFixture.configureByText(fileName, text);
        myFixture.enableInspections(inspection);
        return infos(lastUsed).stream().map(info -> info.getText() + ": " + info.getDescription()).toList();
    }

    // What the inspection highlights in the open file, by offset and description, with that profile as the last used one
    private List<HighlightInfo> infos(MetricsProfile lastUsed) {
        final List<HighlightInfo> infos = new ArrayList<>();
        Profiles.withSelected(lastUsed, () -> infos.addAll(myFixture.doHighlighting()));
        return infos.stream()
                .filter(info -> ThresholdInspection.SHORT_NAME.equals(info.getInspectionToolId()))
                .sorted(Comparator.comparingInt(HighlightInfo::getStartOffset)
                        .thenComparing(HighlightInfo::getDescription))
                .toList();
    }
}
