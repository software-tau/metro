package stau.metro.export;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;
import stau.metro.run.TimeStamp;
import stau.metro.testutil.TestMetric;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class SarifExporterTest extends BasePlatformTestCase {

    private static final Metric CYCLOMATIC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric JAVADOCED = ClassMetrics.PERCENT_METHODS_JAVADOCED;
    static final Metric FILES = new TestMetric("Files", "Files of the package", "F", MetricLevel.PACKAGE);

    // v(G) warns above 10 and fails above 20; the Javadoc ratio warns below a half; the package files warn above 1
    static MetricsProfile profile() {
        final MetricInstance cyclomatic = new MetricInstance(CYCLOMATIC);
        cyclomatic.setEnabled(true);
        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(20));
        final MetricInstance javadoced = new MetricInstance(JAVADOCED);
        javadoced.setEnabled(true);
        javadoced.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(50));
        javadoced.setThreshold(Side.BELOW, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        final MetricInstance files = new MetricInstance(FILES);
        files.setEnabled(true);
        files.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(1));
        return new MetricsProfile("Gate", List.of(cyclomatic, javadoced, files));
    }

    // Two methods beyond v(G), one fine; a class with a quarter of its methods documented; a package with two files
    static MetricsRun sampleRun() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("Gate");
        run.setProjectName("shop");
        run.setScopeName("Whole project");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.broken()", 31.0);
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.slow(int)", 12.0);
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.fine()", 3.0);
        run.getResults(MetricLevel.CLASS).postValue(JAVADOCED, "p.Big", 1.0, 4.0);
        run.getResults(MetricLevel.PACKAGE).postValue(FILES, "p", 2.0);
        return run;
    }

    // The places of the elements, as the code of a project would give them; nothing for the package
    static SourceLocator locator() {
        final Map<String, SourceLocation> places = new HashMap<>();
        places.put("p.Big.broken()", new SourceLocation("src/main/java/p/Big.java", 12, 40));
        places.put("p.Big.slow(int)", new SourceLocation("src/main/java/p/Big.java", 42, 55));
        places.put("p.Big.fine()", new SourceLocation("src/main/java/p/Big.java", 57, 60));
        places.put("p.Big", new SourceLocation("src/main/java/p/Big.java", 5, 61));
        return (level, element) -> level == MetricLevel.PACKAGE ? null : places.get(element);
    }

    // The same place for every element, in a project of that directory of the repository
    static SourceLocator locatorIn(String directory) {
        return new SourceLocator() {
            @Override
            public SourceLocation locate(MetricLevel level, String element) {
                return level == MetricLevel.PACKAGE ? null
                        : new SourceLocation("src/my dir/\u00d1and\u00fa \"1\".kt", 1, 2);
            }

            @Override
            public String directoryInRepository() {
                return directory;
            }
        };
    }

    private static String text(MetricsRun run, MetricsProfile profile, SourceLocator locator) {
        return text(run, profile, Acceptances.NONE, locator);
    }

    private static String text(MetricsRun run, MetricsProfile profile, Acceptances acceptances,
                               SourceLocator locator) {
        try {
            final StringWriter out = new StringWriter();
            try (PrintWriter writer = new PrintWriter(out)) {
                new SarifExporter(run, profile, acceptances, locator).export(writer);
            }
            return out.toString();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static JsonObject log() {
        return JsonParser.parseString(text(sampleRun(), profile(), locator())).getAsJsonObject();
    }

    // GitHub looks for the files from the root of the repository, and the upload has no option for another one
    public void testThePathIsTheOneOfTheRepository() {
        final String file = "src/my%20dir/%C3%91and%C3%BA%20%221%22.kt";
        for (Map.Entry<String, String> each : Map.of("", file, "back end/shop", "back%20end/shop/" + file).entrySet()) {
            final List<JsonObject> results = results(JsonParser.parseString(
                    text(sampleRun(), profile(), locatorIn(each.getKey()))).getAsJsonObject());
            assertEquals(3, results.size());
            for (JsonObject result : results) {
                assertEquals(each.getValue(),
                        physical(result).getAsJsonObject("artifactLocation").get("uri").getAsString());
            }
        }
    }

    private static JsonObject theRun(JsonObject log) {
        final JsonArray runs = log.getAsJsonArray("runs");
        assertEquals(1, runs.size());
        return runs.get(0).getAsJsonObject();
    }

    private static List<JsonObject> results(JsonObject log) {
        final List<JsonObject> results = new ArrayList<>();
        for (JsonElement result : theRun(log).getAsJsonArray("results")) {
            results.add(result.getAsJsonObject());
        }
        return results;
    }

    private static JsonObject physical(JsonObject result) {
        return result.getAsJsonArray("locations").get(0).getAsJsonObject().getAsJsonObject("physicalLocation");
    }

    // MTR-117: broken() is accepted at its value, with a reason; slow(int) at 11, which it has gone beyond (12); the
    // package at its value
    static Acceptances acceptances() {
        return Acceptances.of(List.of(new Acceptance(CYCLOMATIC, "p.Big.broken()", 31, "Generated parser"),
                new Acceptance(CYCLOMATIC, "p.Big.slow(int)", 11, null),
                new Acceptance(FILES, "p", 2, null)));
    }

    private static JsonObject logWithAcceptances() {
        return JsonParser.parseString(text(sampleRun(), profile(), acceptances(), locator())).getAsJsonObject();
    }

    private static JsonObject resultOf(JsonObject log, String element) {
        for (JsonObject result : results(log)) {
            if (result.getAsJsonObject("message").get("text").getAsString().startsWith(element + ": ")) {
                return result;
            }
        }
        throw new AssertionError("No result for " + element);
    }

    // MTR-117: an accepted value is left out, as the Summary leaves it out: GitHub code scanning ignores suppressions
    // and would open an alert for it
    public void testAnAcceptedValueIsLeftOut() {
        final JsonObject log = logWithAcceptances();
        SarifChecks.assertValid(log);

        assertEquals(2, results(log).size());
        for (JsonObject result : results(log)) {
            final String text = result.getAsJsonObject("message").get("text").getAsString();
            assertFalse(text, text.startsWith("p.Big.broken(): "));
            assertFalse(result.toString(), result.has("suppressions"));
        }
    }

    // MTR-117: a value beyond the one accepted is a result again, as the Summary shows it; so is one never accepted
    public void testAValueWorseThanTheAcceptedOneIsAResult() {
        final JsonObject log = logWithAcceptances();

        assertEquals(resultOf(log(), "p.Big.slow(int)"), resultOf(log, "p.Big.slow(int)"));
        assertEquals(resultOf(log(), "p.Big"), resultOf(log, "p.Big"));
    }

    // MTR-117: a hot spot without a file whose every value is accepted is not counted as left out
    public void testAnAcceptedHotSpotWithoutAFileIsNotCounted() {
        final JsonObject properties = theRun(logWithAcceptances()).getAsJsonObject("properties");

        assertEquals(0, properties.get("hotSpotsWithoutLocation").getAsInt());
    }

    public void testTheLogKeepsToTheSarifSchema() {
        SarifChecks.assertValid(log());
    }

    public void testAnEmptyLogKeepsToTheSchemaToo() {
        final JsonObject log = JsonParser.parseString(text(new MetricsRun(), profile(), SourceLocator.NONE))
                .getAsJsonObject();

        SarifChecks.assertValid(log);
        assertEquals(0, theRun(log).getAsJsonArray("results").size());
    }

    public void testTheToolIsStauMetroWithItsVersion() {
        final JsonObject log = log();
        assertEquals("2.1.0", log.get("version").getAsString());
        assertEquals("https://json.schemastore.org/sarif-2.1.0.json", log.get("$schema").getAsString());
        final JsonObject driver = theRun(log).getAsJsonObject("tool").getAsJsonObject("driver");
        assertEquals("Stau Metro", driver.get("name").getAsString());
        assertEquals(PluginVersion.get(), driver.get("version").getAsString());
        assertEquals("https://github.com/software-tau/metro", driver.get("informationUri").getAsString());
    }

    // One result per metric of each located hot spot, worst first; the fine method and the package are not there
    public void testEachMetricBeyondAThresholdIsAResult() {
        final List<JsonObject> results = results(log());

        assertEquals(3, results.size());
        assertEquals(List.of("method.cc", "class.javadoc-method-coverage", "method.cc"),
                results.stream().map(result -> result.get("ruleId").getAsString()).toList());
        assertEquals(List.of("error", "warning", "warning"),
                results.stream().map(result -> result.get("level").getAsString()).toList());
    }

    public void testTheMessageHasTheValueAndTheThreshold() {
        final List<JsonObject> results = results(log());

        assertEquals("p.Big.broken(): Cyclomatic Complexity (v(G)) is 31, above the error threshold of 20.",
                results.get(0).getAsJsonObject("message").get("text").getAsString());
        assertEquals("p.Big: Javadoc Method Coverage (JdocMthCov) is 25%, below the warning threshold of 50%.",
                results.get(1).getAsJsonObject("message").get("text").getAsString());
        final JsonObject properties = results.get(0).getAsJsonObject("properties");
        assertEquals(31, properties.get("value").getAsInt());
        assertEquals(20, properties.get("threshold").getAsInt());
        assertEquals("above", properties.get("side").getAsString());
        assertEquals("Method", properties.get("metricLevel").getAsString());
    }

    public void testTheLocationIsRelativeToTheSourceRoot() {
        final JsonObject result = results(log()).get(0);
        final JsonObject physical = physical(result);

        final JsonObject artifact = physical.getAsJsonObject("artifactLocation");
        assertEquals("src/main/java/p/Big.java", artifact.get("uri").getAsString());
        assertEquals("%SRCROOT%", artifact.get("uriBaseId").getAsString());
        assertEquals(12, physical.getAsJsonObject("region").get("startLine").getAsInt());
        assertEquals(40, physical.getAsJsonObject("region").get("endLine").getAsInt());
        final JsonObject logical = result.getAsJsonArray("locations").get(0).getAsJsonObject()
                .getAsJsonArray("logicalLocations").get(0).getAsJsonObject();
        assertEquals("p.Big.broken()", logical.get("fullyQualifiedName").getAsString());
        assertEquals("function", logical.get("kind").getAsString());
        // the base is declared, but where it is on the machine that wrote the log is not
        final JsonObject base = theRun(log()).getAsJsonObject("originalUriBaseIds").getAsJsonObject("%SRCROOT%");
        assertFalse(base.toString(), base.has("uri"));
    }

    public void testTheHotSpotsWithoutAFileAreLeftOutAndCounted() {
        final JsonObject log = log();

        for (JsonObject result : results(log)) {
            assertFalse(result.toString(), result.toString().contains("Files"));
        }
        assertEquals(1, theRun(log).getAsJsonObject("properties").get("hotSpotsWithoutLocation").getAsInt());
        assertEquals("Gate", theRun(log).getAsJsonObject("properties").get("profile").getAsString());
    }

    public void testEachRuleIsAMetricWithItsStableIdAndEnglishTexts() {
        final JsonArray rules = theRun(log()).getAsJsonObject("tool").getAsJsonObject("driver")
                .getAsJsonArray("rules");

        assertEquals(2, rules.size());
        final JsonObject javadoced = rules.get(0).getAsJsonObject();
        final JsonObject cyclomatic = rules.get(1).getAsJsonObject();
        assertEquals("class.javadoc-method-coverage", javadoced.get("id").getAsString());
        assertEquals("method.cc", cyclomatic.get("id").getAsString());
        assertEquals("Cyclomatic Complexity (v(G))",
                cyclomatic.getAsJsonObject("shortDescription").get("text").getAsString());
        assertEquals("Number of independent paths through the method.",
                cyclomatic.getAsJsonObject("fullDescription").get("text").getAsString());
        assertEquals("Method", cyclomatic.getAsJsonObject("properties").get("metricLevel").getAsString());
        for (JsonObject result : results(log())) {
            final int index = result.get("ruleIndex").getAsInt();
            assertEquals(result.get("ruleId").getAsString(), rules.get(index).getAsJsonObject().get("id").getAsString());
        }
    }

    // The log is the same in every language of the plugin: English
    public void testTheLogDoesNotDependOnTheLanguage() {
        final String inEnglish = english(() -> text(sampleRun(), profile(), locator()));
        final String inSpanish = spanish(() -> text(sampleRun(), profile(), locator()));

        assertEquals(inEnglish, inSpanish);
        assertTrue(inSpanish, inSpanish.contains("Cyclomatic Complexity"));
        assertFalse(inSpanish, inSpanish.contains(spanish(CYCLOMATIC::getDisplayName)));
    }

    // A hot spot keeps its identity when its lines move: the fingerprint is the metric and the element
    public void testTheFingerprintDoesNotDependOnTheLines() {
        final SourceLocator moved = (level, element) -> {
            final SourceLocation place = locator().locate(level, element);
            return place == null ? null
                    : new SourceLocation(place.path(), place.startLine() + 3, place.endLine() + 3);
        };
        final JsonObject before = results(log()).get(0);
        final JsonObject after = results(JsonParser.parseString(text(sampleRun(), profile(), moved)).getAsJsonObject())
                .get(0);

        assertEquals(before.get("partialFingerprints"), after.get("partialFingerprints"));
        assertEquals("method.cc|Method|p.Big.broken()",
                before.getAsJsonObject("partialFingerprints").get("stauMetroElement/v1").getAsString());
    }

    // GitHub code scanning matches its alerts by this fingerprint only: it has the form of those that the upload
    // computes, and it changes only with the metric and the element
    public void testTheFingerprintOfGitHubIsTheOneOfTheMetricAndTheElement() {
        final Set<String> hashes = new HashSet<>();
        for (JsonObject result : results(log())) {
            final JsonObject fingerprints = result.getAsJsonObject("partialFingerprints");
            final String hash = fingerprints.get("primaryLocationLineHash").getAsString();
            assertTrue(hash, hash.matches("[0-9a-f]{16}:1"));
            assertEquals(SarifExporter.lineHash(fingerprints.get("stauMetroElement/v1").getAsString()), hash);
            assertTrue(hash, hashes.add(hash));
        }
        assertTrue(hashes.size() > 1);
        // it never changes once released: the alerts of a repository would all be closed and opened again
        assertEquals("65812b67179a69f7:1", SarifExporter.lineHash("method.cc|Method|p.Big.broken()"));
    }

    // The messages give a ratio as the results table does, in percent, but without the locale
    public void testARatioIsAPercentageInTheMessage() {
        assertEquals("25%", ExportNumbers.beyond(0.25, 0.5, true));
        assertEquals("10%", ExportNumbers.beyond(0.1, 0.5, true));
        assertEquals("33.33%", ExportNumbers.beyond(1.0 / 3, 0.5, true));
        assertEquals("0.5%", ExportNumbers.beyond(0.005, 0.5, true));
        assertEquals("Infinity", ExportNumbers.beyond(Double.POSITIVE_INFINITY, 0.5, true));
    }

    // The message has the value for people; the properties, the exact one for tools
    public void testTheMessageIsRoundedAndThePropertiesAreExact() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.CLASS).postValue(JAVADOCED, "p.Big", 1.0, 3.0);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.MAINTAINABILITY_INDEX, "p.Big.broken()",
                14.241420267669056);
        final MetricInstance index = new MetricInstance(MethodMetrics.MAINTAINABILITY_INDEX);
        index.setEnabled(true);
        index.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(20));
        final MetricInstance javadoced = new MetricInstance(JAVADOCED);
        javadoced.setEnabled(true);
        javadoced.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(50));

        final JsonObject log = JsonParser.parseString(text(run, new MetricsProfile("Gate", List.of(index, javadoced)),
                locator())).getAsJsonObject();

        final JsonObject broken = resultOf(log, "p.Big.broken()");
        final String message = broken.getAsJsonObject("message").get("text").getAsString();
        assertTrue(message, message.contains(" is 14.24, below the warning threshold of 20."));
        assertEquals("14.241420267669056", broken.getAsJsonObject("properties").get("value").getAsString());
        assertEquals("0.3333333333333333",
                resultOf(log, "p.Big").getAsJsonObject("properties").get("value").getAsString());
    }

    public void testPathsAreEncodedAsUris() {
        assertEquals("src/main/java/p/Big.java", SarifExporter.uri("src/main/java/p/Big.java"));
        assertEquals("my%20project/%C3%91and%C3%BA.java", SarifExporter.uri("my project/Ñandú.java"));
        assertEquals("a%25b/c%23d%3Fe.kt", SarifExporter.uri("a%b/c#d?e.kt"));
        // a first segment with a colon would be read as a scheme
        assertEquals("./c:dir/A.java", SarifExporter.uri("c:dir/A.java"));
        assertEquals("dir/c:A.java", SarifExporter.uri("dir/c:A.java"));
    }

    public void testAValueThatIsNotFiniteHasNoNumber() {
        final MetricsRun run = sampleRun();
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.broken()", Double.POSITIVE_INFINITY);

        final JsonObject log = JsonParser.parseString(text(run, profile(), locator())).getAsJsonObject();

        SarifChecks.assertValid(log);
        final JsonObject properties = results(log).get(0).getAsJsonObject("properties");
        assertTrue(properties.get("value").isJsonNull());
        assertEquals("Infinity", properties.get("nonFinite").getAsString());
    }
}
