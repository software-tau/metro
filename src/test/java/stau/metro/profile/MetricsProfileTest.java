package stau.metro.profile;

import com.intellij.openapi.util.JDOMUtil;
import org.jdom.Element;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.testutil.TestMetric;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.PlainTestCase;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

public class MetricsProfileTest extends PlainTestCase {

    private final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private final MetricRepository repository =
            id -> metric.getId().equals(id) ? metric : null;

    private static File tempFile() throws IOException {
        final File file = Files.createTempFile("profile", ".xml").toFile();
        file.deleteOnExit();
        return file;
    }

    private File profileWith(String metricAttributes) throws IOException {
        final File file = tempFile();
        Files.writeString(file.toPath(), "<METRICS_PROFILE name = \"mine\">\n\t<METRIC metricId = \""
                + metric.getId() + "\" enabled = \"true\" " + metricAttributes
                + " />\n</METRICS_PROFILE>\n");
        return file;
    }

    private MetricInstance load(File file) {
        final MetricsProfile profile = MetricsProfileXml.read(file, repository);
        assertNotNull(profile);
        final MetricInstance instance = profile.getMetricInstance(metric);
        assertNotNull(instance);
        return instance;
    }

    private File save(MetricInstance instance) throws IOException {
        final File file = tempFile();
        MetricsProfileXml.write(new MetricsProfile("mine", List.of(instance)), file);
        return file;
    }

    public void testWritesMetricIdAttribute() throws Exception {
        final Element element = JDOMUtil.load(save(new MetricInstance(metric)).toPath()).getChild("METRIC");

        assertEquals(metric.getId(), element.getAttributeValue("metricId"));
        assertNull(element.getAttributeValue("className"));
    }

    public void testKeepsUnknownMetricIdOnSave() throws Exception {
        final File file = tempFile();
        Files.writeString(file.toPath(), "<METRICS_PROFILE name = \"mine\">\n\t<METRIC metricId = \"NoSuchMetric\" "
                + "enabled = \"true\" warnAbove = \"7.0\" />\n</METRICS_PROFILE>\n");

        final MetricsProfile loaded = MetricsProfileXml.read(file, repository);
        assertNotNull(loaded);
        final File saved = tempFile();
        MetricsProfileXml.write(loaded, saved);

        final List<Element> elements = JDOMUtil.load(saved.toPath()).getChildren("METRIC");
        assertEquals(1, elements.size());
        assertEquals("NoSuchMetric", elements.get(0).getAttributeValue("metricId"));
        assertEquals("true", elements.get(0).getAttributeValue("enabled"));
        assertEquals("7.0", elements.get(0).getAttributeValue("warnAbove"));
    }

    public void testRoundTripKeepsEverySetting() throws IOException {
        final MetricInstance original = new MetricInstance(metric);
        original.setEnabled(true);
        original.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        original.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        original.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(1.5));

        final MetricInstance loaded = load(save(original));

        for (Side side : Side.values()) {
            for (ThresholdLevel level : ThresholdLevel.values()) {
                assertEquals(side + "/" + level, original.getThreshold(side, level), loaded.getThreshold(side, level));
            }
        }
        assertTrue(loaded.isEnabled());
    }

    public void testInvalidValueFallsBackToInherit() throws IOException {
        final MetricInstance instance = load(profileWith("warnAbove = \"ten\" errorAbove = \"25\""));

        assertEquals(ThresholdSetting.INHERIT, instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertEquals(new ThresholdSetting.Custom(25), instance.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
    }

    public void testNonFiniteValueFallsBackToInherit() throws IOException {
        final MetricInstance instance = load(profileWith("warnAbove = \"NaN\" errorAbove = \"Infinity\""));

        assertEquals(ThresholdSetting.INHERIT, instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertEquals(ThresholdSetting.INHERIT, instance.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
    }

    private static List<String> problems(MetricsProfile profile) {
        return profile.getProblems().stream()
                .map(problem -> problem.kind() + " " + problem.attribute() + " " + problem.value()).toList();
    }

    public void testWhatIsNotReadAsItIsWrittenIsKept() throws IOException {
        final MetricsProfile profile = MetricsProfileXml.read(profileWith(
                "warnAbove = \"20,5\" errorAbove = \"off\" warnBelow = \"1.5\" errorabove = \"30\""), repository);

        assertNotNull(profile);
        assertEquals(List.of("INVALID_VALUE warnAbove 20,5", "UNKNOWN_ATTRIBUTE errorabove "), problems(profile));
        assertEquals(List.of(), new MetricsProfile(profile).getProblems());
    }

    public void testAnEnabledThatIsNotABooleanOrIsMissingIsKept() throws IOException {
        for (final String enabled : List.of("enabled=\"True\"", "")) {
            final File file = tempFile();
            Files.writeString(file.toPath(), "<METRICS_PROFILE name=\"mine\"><METRIC metricId=\"" + metric.getId()
                    + "\" " + enabled + "/></METRICS_PROFILE>");
            final MetricsProfile profile = MetricsProfileXml.read(file, repository);
            assertNotNull(profile);
            assertFalse(profile.getMetricInstance(metric).isEnabled());
            assertEquals(List.of(enabled.isEmpty() ? "NO_ENABLED enabled " : "INVALID_VALUE enabled True"),
                    problems(profile));
        }
    }

    // Until a provider offers it, as that of the Kotlin metrics may do later
    public void testAMetricThatIsNotKnownIsKept() throws IOException {
        final MetricsProfile profile = loadProfileWithUnknownMetric();
        assertEquals(List.of(OUTSIDE), profile.getProblems().stream().map(ProfileProblem::metricId).toList());

        profile.addMetricInstance(new MetricInstance(TestMetric.outsideCatalog(MetricLevel.METHOD)));
        assertEquals(List.of(), profile.getProblems());
    }

    public void testASavedProfileHasNoProblems() throws IOException {
        final MetricInstance instance = new MetricInstance(metric);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        instance.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(1.5));
        final MetricsProfile loaded = MetricsProfileXml.read(save(instance), repository);
        assertNotNull(loaded);
        assertEquals(List.of(), loaded.getProblems());
    }

    public void testNameWithXmlSpecialCharactersSurvivesRoundTrip() throws IOException {
        final String name = "Tamaño & \"complejidad\" <2>";
        final File file = tempFile();
        MetricsProfileXml.write(new MetricsProfile(name, List.of(new MetricInstance(metric))), file);

        final MetricsProfile loaded = MetricsProfileXml.read(file, repository);

        assertNotNull(loaded);
        assertEquals(name, loaded.getName());
        assertNotNull(loaded.getMetricInstance(metric));
    }

    public void testFileWithAnotherRootIsNotAProfile() throws IOException {
        final File file = tempFile();
        Files.writeString(file.toPath(), "<METRICS profile=\"p\" timestamp=\"t\"/>\n");

        assertNull(MetricsProfileXml.read(file, repository));
    }

    public void testProfileWithoutNameIsIgnored() throws IOException {
        final File file = tempFile();
        Files.writeString(file.toPath(), "<METRICS_PROFILE/>\n");

        assertNull(MetricsProfileXml.read(file, repository));
    }

    private static final String OUTSIDE = TestMetric.outsideCatalog(MetricLevel.METHOD).getId();

    private MetricsProfile loadProfileWithUnknownMetric() throws IOException {
        final File file = tempFile();
        Files.writeString(file.toPath(), "<METRICS_PROFILE name = \"mine\">\n\t<METRIC metricId = \""
                + metric.getId() + "\" enabled = \"true\" />\n\t<METRIC metricId = \"" + OUTSIDE
                + "\" enabled = \"true\" warnAbove = \"7.0\" />\n</METRICS_PROFILE>\n");
        final MetricsProfile loaded = MetricsProfileXml.read(file, repository);
        assertNotNull(loaded);
        return loaded;
    }

    private static List<Element> outsideElements(MetricsProfile profile) throws Exception {
        final File file = tempFile();
        MetricsProfileXml.write(profile, file);
        return JDOMUtil.load(file.toPath()).getChildren("METRIC").stream()
                .filter(element -> OUTSIDE.equals(element.getAttributeValue("metricId"))).toList();
    }

    public void testMetricsOfAProviderThatIsNotLoadedSurviveASave() throws Exception {
        final List<Element> elements = outsideElements(loadProfileWithUnknownMetric());

        assertEquals(1, elements.size());
        assertEquals("true", elements.get(0).getAttributeValue("enabled"));
        assertEquals("7.0", elements.get(0).getAttributeValue("warnAbove"));
    }

    public void testACopyKeepsTheMetricsOfAProviderThatIsNotLoaded() throws Exception {
        final List<Element> elements = outsideElements(new MetricsProfile(loadProfileWithUnknownMetric()));

        assertEquals(1, elements.size());
        assertEquals("true", elements.get(0).getAttributeValue("enabled"));
        assertEquals("7.0", elements.get(0).getAttributeValue("warnAbove"));
    }

    public void testAMetricThatComesBackIsWrittenOnceWithItsCurrentSettings() throws Exception {
        final MetricsProfile loaded = loadProfileWithUnknownMetric();
        final MetricInstance back = new MetricInstance(TestMetric.outsideCatalog(MetricLevel.METHOD));
        back.setEnabled(false);
        loaded.addMetricInstance(back);

        final List<Element> elements = outsideElements(loaded);

        assertEquals(1, elements.size());
        assertEquals("false", elements.get(0).getAttributeValue("enabled"));
    }
}
