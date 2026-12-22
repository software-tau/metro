package stau.metro.export;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;
import stau.metro.run.TimeStamp;
import stau.metro.testutil.TestMetric;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class JsonExporterTest extends BasePlatformTestCase {

    private static final Metric COMPLEXITY = new TestMetric("Cx", "Complexity of the method", "CX", MetricLevel.METHOD);
    private static final Metric SIZE = new TestMetric("Sz", "Size of the class", "SZ", MetricLevel.CLASS);

    // CX warns above 10 and fails above 20; SZ has no thresholds
    private static MetricsProfile profile() {
        final MetricInstance complexity = new MetricInstance(COMPLEXITY);
        complexity.setEnabled(true);
        complexity.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        complexity.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(20));
        final MetricInstance size = new MetricInstance(SIZE);
        size.setEnabled(true);
        return new MetricsProfile("Mine", List.of(complexity, size));
    }

    private static MetricsRun sampleRun() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("Mine");
        run.setProjectName("shop");
        run.setScopeName("Whole project");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.CLASS).postValue(SIZE, "p.Big", 1234.0);
        run.getResults(MetricLevel.CLASS).postValue(SIZE, "p.Small", 5.0);
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.fine()", 3.0);
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.slow()", 12.0);
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, "p.Big.broken()", 31.0);
        return run;
    }

    private static String text(MetricsRun run, MetricsProfile profile, ExportContent content) {
        try {
            final StringWriter out = new StringWriter();
            try (PrintWriter writer = new PrintWriter(out)) {
                new JsonExporter(run, profile, content).export(writer);
            }
            return out.toString();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static JsonObject json(MetricsRun run, MetricsProfile profile, ExportContent content) {
        return JsonParser.parseString(text(run, profile, content)).getAsJsonObject();
    }

    private static JsonObject json(ExportContent content) {
        return json(sampleRun(), profile(), content);
    }

    private static JsonObject object(JsonObject parent, String name) {
        return parent.getAsJsonObject(name);
    }

    private static JsonObject metric(JsonObject json, String id) {
        for (JsonElement element : json.getAsJsonArray("metrics")) {
            if (element.getAsJsonObject().get("id").getAsString().equals(id)) {
                return element.getAsJsonObject();
            }
        }
        throw new AssertionError("No metric " + id + " in " + json);
    }

    private static JsonObject level(JsonObject json, String name) {
        for (JsonElement element : json.getAsJsonArray("levels")) {
            if (element.getAsJsonObject().get("level").getAsString().equals(name)) {
                return element.getAsJsonObject();
            }
        }
        throw new AssertionError("No level " + name + " in " + json);
    }

    private static JsonObject element(JsonObject level, String name) {
        for (JsonElement element : level.getAsJsonArray("elements")) {
            if (element.getAsJsonObject().get("name").getAsString().equals(name)) {
                return element.getAsJsonObject();
            }
        }
        throw new AssertionError("No element " + name + " in " + level);
    }

    private static List<String> names(JsonObject level) {
        final List<String> names = new ArrayList<>();
        for (JsonElement element : level.getAsJsonArray("elements")) {
            names.add(element.getAsJsonObject().get("name").getAsString());
        }
        return names;
    }

    public void testTheDocumentSaysWhichFormatAndVersionItIs() {
        final JsonObject format = object(json(ExportContent.ALL), "format");

        assertEquals("stau-metro", format.get("name").getAsString());
        assertEquals(1, format.get("version").getAsInt());
        assertEquals(JsonExporter.FORMAT_NAME, format.get("name").getAsString());
        assertEquals(JsonExporter.FORMAT_VERSION, format.get("version").getAsInt());
    }

    public void testTheRunIsDescribed() {
        final JsonObject run = object(json(ExportContent.ALL), "run");

        assertEquals("shop", run.get("project").getAsString());
        assertEquals("Whole project", run.get("scope").getAsString());
        assertEquals("Mine", run.get("profile").getAsString());
        assertEquals(PluginVersion.get(), run.get("pluginVersion").getAsString());
        assertEquals("all", run.get("content").getAsString());
        // ISO 8601 with the offset: it parses
        assertNotNull(OffsetDateTime.parse(run.get("timestamp").getAsString()));
        assertEquals(0, run.getAsJsonArray("partialMetrics").size());
        assertEquals(0, run.getAsJsonArray("failedMetrics").size());
    }

    public void testAnUnknownProjectAndScopeAreNull() {
        final MetricsRun run = sampleRun();
        run.setProjectName(null);
        run.setScopeName(null);

        final JsonObject described = object(json(run, profile(), ExportContent.ALL), "run");

        assertTrue(described.has("project"));
        assertTrue(described.get("project").isJsonNull());
        assertTrue(described.get("scope").isJsonNull());
    }

    public void testThePartialAndFailedMetricsAreNamedById() {
        final MetricsRun run = sampleRun();
        run.setPartialMetrics(List.of(COMPLEXITY));
        run.setFailedMetrics(List.of(SIZE));

        final JsonObject described = object(json(run, profile(), ExportContent.ALL), "run");

        assertEquals("[\"Cx\"]", described.getAsJsonArray("partialMetrics").toString());
        assertEquals("[\"Sz\"]", described.getAsJsonArray("failedMetrics").toString());
    }

    public void testEachMetricHasItsIdLevelAbbreviationAndThresholds() {
        final JsonObject json = json(ExportContent.ALL);

        assertEquals(2, json.getAsJsonArray("metrics").size());
        final JsonObject complexity = metric(json, "Cx");
        assertEquals("Method", complexity.get("level").getAsString());
        assertEquals("CX", complexity.get("abbreviation").getAsString());
        assertEquals("sum", complexity.get("aggregation").getAsString());
        final JsonArray thresholds = complexity.getAsJsonArray("thresholds");
        assertEquals(2, thresholds.size());
        assertEquals("{\"level\":\"warning\",\"side\":\"above\",\"value\":10,\"source\":\"profile\"}",
                thresholds.get(0).toString());
        assertEquals("{\"level\":\"error\",\"side\":\"above\",\"value\":20,\"source\":\"profile\"}",
                thresholds.get(1).toString());
        assertEquals(0, metric(json, "Sz").getAsJsonArray("thresholds").size());
    }

    public void testTheDisplayNameOfAMetricIsNotWritten() {
        final String text = text(sampleRun(), profile(), ExportContent.ALL);

        assertFalse(text, text.contains("Complexity of the method"));
        assertFalse(text, text.contains("Size of the class"));
    }

    public void testThresholdsOfARatioAreFractions() {
        final MetricInstance ratio = new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED);
        ratio.setEnabled(true);
        ratio.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(50));
        ratio.setThreshold(Side.BELOW, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "a.B", 1.0, 4.0);

        final JsonObject json = json(run, new MetricsProfile("p", List.of(ratio)), ExportContent.ALL);

        final JsonObject metric = metric(json, ClassMetrics.PERCENT_METHODS_JAVADOCED.getId());
        assertEquals("ratio", metric.get("aggregation").getAsString());
        assertEquals("{\"level\":\"warning\",\"side\":\"below\",\"value\":0.5,\"source\":\"profile\"}",
                metric.getAsJsonArray("thresholds").get(0).toString());
        final JsonObject value = element(level(json, "Class"), "a.B").getAsJsonObject("values")
                .getAsJsonObject(ClassMetrics.PERCENT_METHODS_JAVADOCED.getId());
        assertEquals("{\"value\":0.25,\"severity\":\"warning\"}", value.toString());
    }

    public void testTheValuesAreNumbersWithTheirSeverity() {
        final JsonObject json = json(ExportContent.ALL);

        final JsonObject methods = level(json, "Method");
        assertEquals(List.of("p.Big.broken()", "p.Big.fine()", "p.Big.slow()"), names(methods));
        assertEquals("{\"value\":3,\"severity\":\"ok\"}",
                element(methods, "p.Big.fine()").getAsJsonObject("values").get("Cx").toString());
        assertEquals("{\"value\":12,\"severity\":\"warning\"}",
                element(methods, "p.Big.slow()").getAsJsonObject("values").get("Cx").toString());
        assertEquals("{\"value\":31,\"severity\":\"error\"}",
                element(methods, "p.Big.broken()").getAsJsonObject("values").get("Cx").toString());
        // no thresholds: no severity to give
        assertEquals("{\"value\":1234,\"severity\":\"none\"}",
                element(level(json, "Class"), "p.Big").getAsJsonObject("values").get("Sz").toString());
        // only the levels that have values
        assertEquals(2, json.getAsJsonArray("levels").size());
    }

    public void testAMetricWithoutAValueForAnElementIsLeftOutOfItsValues() {
        final MetricsRun run = sampleRun();
        final Metric other = new TestMetric("Other", "Other", "OT", MetricLevel.METHOD);
        run.getResults(MetricLevel.METHOD).postValue(other, "p.Big.fine()", 1.0);

        final JsonObject methods = level(json(run, profile(), ExportContent.ALL), "Method");

        assertEquals(2, element(methods, "p.Big.fine()").getAsJsonObject("values").size());
        assertEquals(1, element(methods, "p.Big.slow()").getAsJsonObject("values").size());
    }

    public void testTheSummaryListsTheHotSpotsWorstFirstWithTheThresholdTheyCross() {
        final JsonObject summary = object(json(ExportContent.ALL), "summary");

        assertTrue(summary.get("hasThresholds").getAsBoolean());
        assertEquals(5, summary.get("elementCount").getAsInt());
        final JsonArray hotSpots = summary.getAsJsonArray("hotSpots");
        assertEquals(2, hotSpots.size());
        assertEquals("{\"level\":\"Method\",\"element\":\"p.Big.broken()\",\"severity\":\"error\","
                + "\"crossings\":[{\"metric\":\"Cx\",\"value\":31,\"severity\":\"error\",\"side\":\"above\","
                + "\"limit\":20,\"excess\":0.55}]}", hotSpots.get(0).toString());
        assertEquals("p.Big.slow()", hotSpots.get(1).getAsJsonObject().get("element").getAsString());
        assertEquals("warning", hotSpots.get(1).getAsJsonObject().get("severity").getAsString());
    }

    // MTR-194: slow() was not counted, as a file outside the repositories
    public void testTheSummaryHasTheCommitsOfTheHotSpotsThatWereCounted() throws IOException {
        final ChangeFrequency frequency = new ChangeFrequency(LocalDate.of(2025, 12, 22),
                Map.of(MetricLevel.METHOD, Map.of("p.Big.broken()", 7)), List.of());
        final StringWriter out = new StringWriter();
        try (PrintWriter writer = new PrintWriter(out)) {
            new JsonExporter(sampleRun(), profile(), ExportContent.ALL, Acceptances.NONE, frequency).export(writer);
        }
        final JsonObject summary = object(JsonParser.parseString(out.toString()).getAsJsonObject(), "summary");

        assertEquals("2025-12-22", summary.get("commitsSince").getAsString());
        final JsonArray hotSpots = summary.getAsJsonArray("hotSpots");
        assertEquals(7, hotSpots.get(0).getAsJsonObject().get("commits").getAsInt());
        assertFalse(hotSpots.get(1).getAsJsonObject().has("commits"));
        // and nothing of it when they were not counted
        assertFalse(object(json(ExportContent.ALL), "summary").has("commitsSince"));
    }

    // MTR-195: the ids of the smells of a hot spot, and nothing in one without them
    public void testTheSummaryHasTheIdsOfTheDesignSmells() {
        final MetricsRun run = sampleRun();
        SmellyRun.postFeatureEnvyAndBrainMethod(run, "p.Big.broken()");
        final JsonArray hotSpots =
                object(json(run, profile(), ExportContent.SUMMARY), "summary").getAsJsonArray("hotSpots");

        assertEquals("[\"feature-envy\",\"brain-method\"]", hotSpots.get(0).getAsJsonObject().get("smells").toString());
        assertEquals("p.Big.broken()", hotSpots.get(0).getAsJsonObject().get("element").getAsString());
        assertFalse(hotSpots.get(1).getAsJsonObject().has("smells"));
    }

    public void testWithoutThresholdsTheSummaryHasNoHotSpotsAndSaysSo() {
        final MetricInstance size = new MetricInstance(SIZE);
        size.setEnabled(true);

        final JsonObject summary = object(json(sampleRun(), new MetricsProfile("Mine", List.of(size)),
                ExportContent.ALL), "summary");

        assertFalse(summary.get("hasThresholds").getAsBoolean());
        assertEquals(0, summary.getAsJsonArray("hotSpots").size());
    }

    public void testOnlyTheRowsShownHasTheLevelsAndNoSummary() {
        final JsonObject json = json(ExportContent.SHOWN_ROWS);

        assertEquals("shown-rows", object(json, "run").get("content").getAsString());
        assertTrue(json.has("levels"));
        assertTrue(json.has("metrics"));
        assertFalse(json.has("summary"));
    }

    public void testOnlyTheSummaryHasNoLevelsAndOnlyTheMetricsItNames() {
        final JsonObject json = json(ExportContent.SUMMARY);

        assertEquals("summary", object(json, "run").get("content").getAsString());
        assertFalse(json.has("levels"));
        assertEquals(2, json.getAsJsonObject("summary").getAsJsonArray("hotSpots").size());
        // SZ crosses nothing
        assertEquals(1, json.getAsJsonArray("metrics").size());
        assertEquals("Cx", json.getAsJsonArray("metrics").get(0).getAsJsonObject().get("id").getAsString());
    }

    public void testTheRowsOfAFilteredRunAreTheOnesExported() {
        final MetricsRun shown = ExportContent.SHOWN_ROWS.runToExport(sampleRun(),
                Map.of(MetricLevel.METHOD, List.of("p.Big.broken()", "p.Big.slow()")));

        final JsonObject json = json(shown, profile(), ExportContent.SHOWN_ROWS);

        assertEquals(List.of("p.Big.broken()", "p.Big.slow()"), names(level(json, "Method")));
        // SZ has no thresholds, so no class has a warning: no class level
        assertEquals(1, json.getAsJsonArray("levels").size());
    }

    // The file does not depend on the language of the IDE, whatever it names
    public void testTheTextIsTheSameInEveryLanguage() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setProjectName("proj");
        run.setScopeName("whole project");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "a.B.m()", 31.0);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, "a.B", 2.5);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "a.B", 1.0, 4.0);
        run.setPartialMetrics(List.of(ClassMetrics.AVERAGE_OPERATION_PARAMETERS));
        final MetricInstance complexity = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        complexity.setEnabled(true);
        complexity.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        final MetricInstance average = new MetricInstance(ClassMetrics.AVERAGE_OPERATION_PARAMETERS);
        average.setEnabled(true);
        final MetricInstance ratio = new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED);
        ratio.setEnabled(true);
        final MetricsProfile profile = new MetricsProfile("p", List.of(complexity, average, ratio));

        for (ExportContent content : ExportContent.values()) {
            final String english = english(() -> text(run, profile, content));
            final String spanish = spanish(() -> text(run, profile, content));
            assertEquals(content.name(), english, spanish);
            assertTrue(english, english.contains("\"" + MethodMetrics.CYCLOMATIC_COMPLEXITY.getId() + "\""));
        }
        // the names of the metrics do change with the language: they are not in the file
        assertFalse(english(() -> MethodMetrics.CYCLOMATIC_COMPLEXITY.getDisplayName())
                .equals(spanish(() -> MethodMetrics.CYCLOMATIC_COMPLEXITY.getDisplayName())));
        final String text = english(() -> text(run, profile, ExportContent.ALL));
        assertFalse(text, text.contains(english(() -> MethodMetrics.CYCLOMATIC_COMPLEXITY.getDisplayName())));
        assertFalse(text, text.contains(spanish(() -> MethodMetrics.CYCLOMATIC_COMPLEXITY.getDisplayName())));
    }

    public void testTheTextDoesNotDependOnTheJvmLocale() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "a.B.m()", 1234.0);
        methods.postValue(MethodMetrics.HALSTEAD_BUGS, "a.B.m()", 0.0005);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, "a.B", 2.5);
        final MetricsProfile profile = new MetricsProfile("p", List.of());
        final Locale original = Locale.getDefault();
        final String text;
        try {
            Locale.setDefault(Locale.of("es", "ES"));
            text = text(run, profile, ExportContent.ALL);
        } finally {
            Locale.setDefault(original);
        }

        // raw numbers: no grouping, '.' as the decimal separator, no scientific notation
        assertTrue(text, text.contains("\"value\": 1234,") || text.contains("\"value\": 1234}"));
        assertTrue(text, text.contains("\"value\": 0.0005"));
        assertTrue(text, text.contains("\"value\": 2.5"));
        assertFalse(text, text.contains("E-"));
        assertEquals(1234, JsonParser.parseString(text).getAsJsonObject().getAsJsonArray("levels").get(0)
                .getAsJsonObject().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("values")
                .getAsJsonObject(MethodMetrics.LINES_OF_CODE.getId()).get("value").getAsInt());
    }

    public void testTheValuesThatAreNotFiniteAreNullWithTheirName() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        final MetricsResult classes = run.getResults(MetricLevel.CLASS);
        classes.postValue(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, "a.B", Double.POSITIVE_INFINITY);
        classes.postValue(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, "a.C", Double.NaN);
        final MetricInstance average = new MetricInstance(ClassMetrics.AVERAGE_OPERATION_PARAMETERS);
        average.setEnabled(true);
        average.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(5));
        final MetricsProfile profile = new MetricsProfile("p", List.of(average));

        final String text = text(run, profile, ExportContent.ALL);

        // JSON has no NaN or Infinity
        assertFalse(text, text.contains(": NaN"));
        assertFalse(text, text.contains(": Infinity"));
        final JsonObject json = JsonParser.parseString(text).getAsJsonObject();
        final String id = ClassMetrics.AVERAGE_OPERATION_PARAMETERS.getId();
        final JsonObject classLevel = level(json, "Class");
        assertEquals("{\"value\":null,\"nonFinite\":\"Infinity\",\"severity\":\"warning\"}",
                element(classLevel, "a.B").getAsJsonObject("values").get(id).toString());
        assertEquals("{\"value\":null,\"nonFinite\":\"NaN\",\"severity\":\"none\"}",
                element(classLevel, "a.C").getAsJsonObject("values").get(id).toString());
        final JsonObject crossing = json.getAsJsonObject("summary").getAsJsonArray("hotSpots").get(0)
                .getAsJsonObject().getAsJsonArray("crossings").get(0).getAsJsonObject();
        assertTrue(crossing.get("value").isJsonNull());
        assertEquals("Infinity", crossing.get("nonFinite").getAsString());
        assertTrue(crossing.get("excess").isJsonNull());
    }

    public void testTextsAreEscaped() {
        final String nasty = "a\"b\\c\n\t\u0001 é😀</script>";
        final MetricsRun run = sampleRun();
        run.setProfileName(nasty);
        run.setProjectName(nasty);
        run.setScopeName(nasty);
        run.getResults(MetricLevel.CLASS).postValue(SIZE, nasty, 7.0);

        final String text = text(run, profile(), ExportContent.ALL);

        assertFalse(text, text.contains("\u0001"));
        assertFalse(text, text.contains(" "));
        final JsonObject json = JsonParser.parseString(text).getAsJsonObject();
        assertEquals(nasty, object(json, "run").get("profile").getAsString());
        assertEquals(nasty, object(json, "run").get("project").getAsString());
        assertEquals(nasty, object(json, "run").get("scope").getAsString());
        assertEquals(7, element(level(json, "Class"), nasty).getAsJsonObject("values").getAsJsonObject("Sz")
                .get("value").getAsInt());
    }

    public void testAKotlinKeyIsOneName() {
        final MetricsRun run = sampleRun();
        final String key = "p.KKt.m(Map<String, Int>, (Int) -> Unit)";
        run.getResults(MetricLevel.METHOD).postValue(COMPLEXITY, key, 1.0);

        final JsonObject methods = level(json(run, profile(), ExportContent.ALL), "Method");

        assertTrue(names(methods).contains(key));
    }

    public void testTheDocumentIsPrettyPrintedAndEndsWithALineBreak() {
        final String text = text(sampleRun(), profile(), ExportContent.ALL);

        assertTrue(text, text.startsWith("{\n  \"format\": {\"name\": \"stau-metro\", \"version\": 1},\n"
                + "  \"run\": {\n    \"project\": \"shop\",\n"));
        assertTrue(text, text.endsWith("}\n"));
        assertFalse(text, text.contains("\r"));
    }

    public void testAMissingProfileNameFailsBeforeAnythingIsWritten() throws IOException {
        final MetricsRun run = sampleRun();
        run.setProfileName(null);
        final Path target = Files.createTempFile("export", ".json");
        Files.writeString(target, "previous");
        try {
            new JsonExporter(run, profile()).export(target.toString());
            fail("Expected the export to fail");
        } catch (RuntimeException expected) {
            // the failure itself
        } finally {
            assertEquals("previous", Files.readString(target));
            Files.delete(target);
        }
    }

    public void testAnIncompleteWriteIsReported() {
        final PrintWriter failing = new PrintWriter(new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }
        });
        try {
            new JsonExporter(sampleRun(), profile()).export(failing);
            fail("Expected an IOException");
        } catch (IOException e) {
            assertEquals(stau.metro.i18n.MetroBundle.message("export.incomplete"), e.getMessage());
        }
    }

    public void testTheFileIsUtf8() throws IOException {
        final MetricsRun run = sampleRun();
        run.setProfileName("perfil ñ");
        final Path target = Files.createTempFile("export", ".json");
        try {
            new JsonExporter(run, profile()).export(target.toString());
            final JsonObject json = JsonParser.parseString(Files.readString(target, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertEquals("perfil ñ", object(json, "run").get("profile").getAsString());
        } finally {
            Files.delete(target);
        }
    }
}
