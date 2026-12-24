package stau.metro.export;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// The SonarQube external issues of the run of [SarifExporterTest]: two methods beyond v(G) (an error and a warning), a
/// class with too few documented methods (a warning) and a package with too many files, which has no file to be in.
public class SonarIssuesExporterTest extends BasePlatformTestCase {

    // The fields of the generic issue import format of SonarQube 10.3 and later
    private static final Set<String> ROOT_FIELDS = Set.of("rules", "issues");
    private static final Set<String> RULE_FIELDS = Set.of("id", "name", "description", "engineId",
            "cleanCodeAttribute", "type", "severity", "impacts");
    // Those of the Clean Code taxonomy of SonarQube, which rejects the file for any other
    private static final Set<String> CLEAN_CODE_ATTRIBUTES = Set.of("CONVENTIONAL", "FORMATTED", "IDENTIFIABLE",
            "CLEAR", "COMPLETE", "EFFICIENT", "LOGICAL", "DISTINCT", "FOCUSED", "MODULAR", "TESTED", "LAWFUL",
            "RESPECTFUL", "TRUSTWORTHY");
    private static final Set<String> ISSUE_FIELDS = Set.of("ruleId", "effortMinutes", "primaryLocation",
            "secondaryLocations");
    private static final Set<String> LOCATION_FIELDS = Set.of("message", "filePath", "textRange");
    private static final Set<String> RANGE_FIELDS = Set.of("startLine", "endLine", "startColumn", "endColumn");

    private static String text(MetricsRun run, MetricsProfile profile, SourceLocator locator) {
        return text(run, profile, Acceptances.NONE, locator);
    }

    private static String text(MetricsRun run, MetricsProfile profile, Acceptances acceptances,
                               SourceLocator locator) {
        try {
            final StringWriter out = new StringWriter();
            try (PrintWriter writer = new PrintWriter(out)) {
                new SonarIssuesExporter(run, profile, acceptances, locator).export(writer);
            }
            return out.toString();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static JsonObject report() {
        return JsonParser.parseString(text(SarifExporterTest.sampleRun(), SarifExporterTest.profile(),
                SarifExporterTest.locator())).getAsJsonObject();
    }

    private static List<JsonObject> list(JsonObject report, String name) {
        final List<JsonObject> objects = new ArrayList<>();
        for (JsonElement element : report.getAsJsonArray(name)) {
            objects.add(element.getAsJsonObject());
        }
        return objects;
    }

    private static void assertFields(Set<String> allowed, JsonObject object, String... required) {
        for (String name : object.keySet()) {
            assertTrue(name + " in " + object, allowed.contains(name));
        }
        for (String name : required) {
            assertTrue(name + " missing in " + object, object.has(name));
        }
    }

    // Every field is one of the format, and those it requires are there: SonarQube 10.3 to 10.7 stop the analysis at a
    // rule without cleanCodeAttribute
    public void testTheReportKeepsToTheFormat() {
        final JsonObject report = report();
        assertFields(ROOT_FIELDS, report, "rules", "issues");
        final Set<String> ruleIds = new HashSet<>();
        for (JsonObject rule : list(report, "rules")) {
            assertFields(RULE_FIELDS, rule, "id", "name", "description", "engineId", "cleanCodeAttribute",
                    "impacts");
            assertTrue(ruleIds.add(rule.get("id").getAsString()));
            assertTrue(rule.toString(), CLEAN_CODE_ATTRIBUTES.contains(rule.get("cleanCodeAttribute").getAsString()));
            for (JsonElement impact : rule.getAsJsonArray("impacts")) {
                assertEquals("MAINTAINABILITY", impact.getAsJsonObject().get("softwareQuality").getAsString());
                assertTrue(Set.of("INFO", "LOW", "MEDIUM", "HIGH", "BLOCKER")
                        .contains(impact.getAsJsonObject().get("severity").getAsString()));
            }
        }
        for (JsonObject issue : list(report, "issues")) {
            assertFields(ISSUE_FIELDS, issue, "ruleId", "primaryLocation");
            assertTrue(issue.toString(), ruleIds.contains(issue.get("ruleId").getAsString()));
            final JsonObject location = issue.getAsJsonObject("primaryLocation");
            assertFields(LOCATION_FIELDS, location, "message", "filePath");
            final JsonObject range = location.getAsJsonObject("textRange");
            assertFields(RANGE_FIELDS, range, "startLine");
            assertTrue(range.get("startLine").getAsInt() >= 1);
            assertTrue(range.get("endLine").getAsInt() >= range.get("startLine").getAsInt());
        }
    }

    public void testEachMetricBeyondAThresholdIsAnIssueInItsFile() {
        final List<JsonObject> issues = list(report(), "issues");

        assertEquals(3, issues.size());
        final JsonObject broken = issues.get(0);
        assertEquals("method.cc", broken.get("ruleId").getAsString());
        final JsonObject location = broken.getAsJsonObject("primaryLocation");
        assertEquals("src/main/java/p/Big.java", location.get("filePath").getAsString());
        assertEquals(12, location.getAsJsonObject("textRange").get("startLine").getAsInt());
        assertEquals(40, location.getAsJsonObject("textRange").get("endLine").getAsInt());
        assertEquals("p.Big.broken(): Cyclomatic Complexity (v(G)) is 31, above the error threshold of 20.",
                location.get("message").getAsString());
        // the package has no file: it is left out
        assertFalse(report().toString(), report().toString().contains("Files"));
    }

    // The severity is the rule's: high (critical) for a metric with an error, medium (major) otherwise
    public void testTheRuleOfAMetricWithAnErrorIsOfHighSeverity() {
        final List<JsonObject> rules = list(report(), "rules");

        assertEquals(List.of("class.javadoc-method-coverage", "method.cc"),
                rules.stream().map(rule -> rule.get("id").getAsString()).toList());
        final JsonObject javadoced = rules.get(0);
        final JsonObject cyclomatic = rules.get(1);
        assertEquals("stau-metro", cyclomatic.get("engineId").getAsString());
        assertEquals("FOCUSED", cyclomatic.get("cleanCodeAttribute").getAsString());
        assertEquals("FOCUSED", javadoced.get("cleanCodeAttribute").getAsString());
        assertEquals("CODE_SMELL", cyclomatic.get("type").getAsString());
        assertEquals("CRITICAL", cyclomatic.get("severity").getAsString());
        assertEquals("HIGH", impactSeverity(cyclomatic));
        assertEquals("MAJOR", javadoced.get("severity").getAsString());
        assertEquals("MEDIUM", impactSeverity(javadoced));
        assertEquals("Cyclomatic Complexity (v(G))", cyclomatic.get("name").getAsString());
        assertEquals("Number of independent paths through the method.", cyclomatic.get("description").getAsString());
    }

    private static String impactSeverity(JsonObject rule) {
        final JsonArray impacts = rule.getAsJsonArray("impacts");
        assertEquals(1, impacts.size());
        return impacts.get(0).getAsJsonObject().get("severity").getAsString();
    }

    public void testTheReportDoesNotDependOnTheLanguage() {
        final String inEnglish = english(() -> text(SarifExporterTest.sampleRun(), SarifExporterTest.profile(),
                SarifExporterTest.locator()));
        final String inSpanish = spanish(() -> text(SarifExporterTest.sampleRun(), SarifExporterTest.profile(),
                SarifExporterTest.locator()));

        assertEquals(inEnglish, inSpanish);
        assertFalse(inSpanish, inSpanish.contains(spanish(MethodMetrics.CYCLOMATIC_COMPLEXITY::getDisplayName)));
    }

    private static JsonObject report(Acceptances acceptances) {
        return JsonParser.parseString(text(SarifExporterTest.sampleRun(), SarifExporterTest.profile(), acceptances,
                SarifExporterTest.locator())).getAsJsonObject();
    }

    private static List<String> messages(JsonObject report) {
        return list(report, "issues").stream()
                .map(issue -> issue.getAsJsonObject("primaryLocation").get("message").getAsString()).toList();
    }

    // MTR-117: broken() is accepted at its value and left out; slow(int), accepted at 11 and now 12, is an issue
    // again, as the Summary shows it; the rule of v(G) is no longer of high severity, as its error is accepted
    public void testTheValuesAcceptedInTheBaselineAreLeftOut() {
        final JsonObject report = report(SarifExporterTest.acceptances());

        final List<String> messages = messages(report);
        assertEquals(messages.toString(), 2, messages.size());
        assertTrue(messages.toString(), messages.stream().noneMatch(message -> message.startsWith("p.Big.broken()")));
        assertTrue(messages.toString(), messages.stream().anyMatch(message -> message.startsWith("p.Big.slow(int)")));
        final JsonObject cyclomatic = list(report, "rules").stream()
                .filter(rule -> rule.get("id").getAsString().equals("method.cc")).findFirst().orElseThrow();
        assertEquals("MAJOR", cyclomatic.get("severity").getAsString());
    }

    // MTR-117: a metric whose every issue is accepted has no rule
    public void testAMetricWhoseEveryValueIsAcceptedHasNoRule() {
        final Acceptances acceptances = SarifExporterTest.acceptances().with(List.of(
                new Acceptance(ClassMetrics.PERCENT_METHODS_JAVADOCED, "p.Big", 0.25, null)));

        final JsonObject report = report(acceptances);

        assertEquals(List.of("method.cc"), list(report, "rules").stream()
                .map(rule -> rule.get("id").getAsString()).toList());
        assertEquals(1, messages(report).size());
    }

    public void testWithoutPlacesTheReportIsEmpty() {
        final JsonObject report = JsonParser.parseString(text(SarifExporterTest.sampleRun(), SarifExporterTest.profile(),
                SourceLocator.NONE)).getAsJsonObject();

        assertEquals(0, report.getAsJsonArray("rules").size());
        assertEquals(0, report.getAsJsonArray("issues").size());
    }
}
