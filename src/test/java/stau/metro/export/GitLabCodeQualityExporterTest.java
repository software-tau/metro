package stau.metro.export;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// MTR-197: the GitLab Code Quality report of the run of [SarifExporterTest]: two methods beyond v(G) (an error and a
/// warning), a class with too few documented methods (a warning) and a package with too many files, which has no file to
/// be in.
public class GitLabCodeQualityExporterTest extends BasePlatformTestCase {

    // The fields that GitLab documents as required
    private static final Set<String> ISSUE_FIELDS =
            Set.of("description", "check_name", "fingerprint", "severity", "location");

    private static String text(MetricsRun run, MetricsProfile profile, Acceptances acceptances,
                               SourceLocator locator) {
        try {
            final StringWriter out = new StringWriter();
            try (PrintWriter writer = new PrintWriter(out)) {
                new GitLabCodeQualityExporter(run, profile, acceptances, locator).export(writer);
            }
            return out.toString();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static List<JsonObject> issues(MetricsRun run, MetricsProfile profile, Acceptances acceptances,
                                           SourceLocator locator) {
        final List<JsonObject> issues = new ArrayList<>();
        for (JsonElement issue : JsonParser.parseString(text(run, profile, acceptances, locator)).getAsJsonArray()) {
            issues.add(issue.getAsJsonObject());
        }
        return issues;
    }

    private static List<JsonObject> issues() {
        return issues(SarifExporterTest.sampleRun(), SarifExporterTest.profile(), Acceptances.NONE,
                SarifExporterTest.locator());
    }

    private static List<String> strings(List<JsonObject> issues, String field) {
        return issues.stream().map(issue -> issue.get(field).getAsString()).toList();
    }

    public void testEveryIssueHasTheFieldsOfGitLabWithTheirTypes() {
        for (JsonObject issue : issues()) {
            assertEquals(ISSUE_FIELDS, issue.keySet());
            for (String field : List.of("description", "check_name", "fingerprint", "severity")) {
                assertTrue(issue.toString(), issue.getAsJsonPrimitive(field).isString());
                assertFalse(issue.toString(), issue.get(field).getAsString().isBlank());
            }
            final JsonObject location = issue.getAsJsonObject("location");
            assertEquals(Set.of("path", "lines"), location.keySet());
            assertEquals(Set.of("begin"), location.getAsJsonObject("lines").keySet());
            // GitLab takes only an integer: neither "12" nor 12.0
            assertTrue(issue.toString(), location.getAsJsonObject("lines").get("begin").toString().matches("[1-9]\\d*"));
        }
    }

    public void testEachMetricBeyondAThresholdIsAnIssueWorstFirst() {
        final List<JsonObject> issues = issues();

        assertEquals(List.of("method.cc", "class.javadoc-method-coverage", "method.cc"), strings(issues, "check_name"));
        assertEquals(List.of("major", "minor", "minor"), strings(issues, "severity"));
        assertEquals(List.of("p.Big.broken(): Cyclomatic Complexity (v(G)) is 31, above the error threshold of 20.",
                "p.Big: Javadoc Method Coverage (JdocMthCov) is 25%, below the warning threshold of 50%.",
                "p.Big.slow(int): Cyclomatic Complexity (v(G)) is 12, above the warning threshold of 10."),
                strings(issues, "description"));
        final JsonObject location = issues.get(0).getAsJsonObject("location");
        assertEquals("src/main/java/p/Big.java", location.get("path").getAsString());
        assertEquals(12, location.getAsJsonObject("lines").get("begin").getAsInt());
    }

    // The three formats have the same issues in the same order
    public void testTheIssuesAreThoseOfSonarQube() throws IOException {
        final StringWriter out = new StringWriter();
        new SonarIssuesExporter(SarifExporterTest.sampleRun(), SarifExporterTest.profile(),
                SarifExporterTest.acceptances(), SarifExporterTest.locator()).export(new PrintWriter(out));
        final List<String> messages = new ArrayList<>();
        final JsonArray sonar = JsonParser.parseString(out.toString()).getAsJsonObject().getAsJsonArray("issues");
        for (JsonElement issue : sonar) {
            messages.add(issue.getAsJsonObject().getAsJsonObject("primaryLocation").get("message").getAsString());
        }

        assertEquals(2, messages.size());
        assertEquals(messages, strings(issues(SarifExporterTest.sampleRun(), SarifExporterTest.profile(),
                SarifExporterTest.acceptances(), SarifExporterTest.locator()), "description"));
    }

    // broken() is accepted at its value and left out; slow(int), accepted at 11 and now 12, is an issue
    public void testTheValuesAcceptedInTheBaselineAreLeftOut() {
        final List<String> texts = strings(issues(SarifExporterTest.sampleRun(), SarifExporterTest.profile(),
                SarifExporterTest.acceptances(), SarifExporterTest.locator()), "description");

        assertEquals(texts.toString(), 2, texts.size());
        assertTrue(texts.toString(), texts.stream().noneMatch(text -> text.startsWith("p.Big.broken()")));
        assertTrue(texts.toString(), texts.stream().anyMatch(text -> text.startsWith("p.Big.slow(int)")));
    }

    public void testWithoutIssuesTheReportIsAnEmptyArray() {
        assertEquals("[]\n", text(new MetricsRun(), SarifExporterTest.profile(), Acceptances.NONE,
                SarifExporterTest.locator()));
        assertEquals("[]\n", text(SarifExporterTest.sampleRun(), SarifExporterTest.profile(), Acceptances.NONE,
                SourceLocator.NONE));
        final Acceptances all = Acceptances.of(List.of(
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Big.broken()", 31, null),
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Big.slow(int)", 12, null),
                new Acceptance(ClassMetrics.PERCENT_METHODS_JAVADOCED, "p.Big", 0.25, null)));
        assertEquals("[]\n", text(SarifExporterTest.sampleRun(), SarifExporterTest.profile(), all,
                SarifExporterTest.locator()));
    }

    // GitLab compares the report of a merge request with that of its target branch by the fingerprint alone
    public void testTheFingerprintDependsOnNeitherThePlaceNorTheValue() {
        final MetricsRun worse = SarifExporterTest.sampleRun();
        // from a warning to an error, in another place of another file
        worse.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Big.slow(int)", 28.0);
        final SourceLocator moved = (level, element) -> level == MetricLevel.PACKAGE ? null
                : new SourceLocation("other/Big.java", 700, 800);

        final List<JsonObject> before = issues();
        final List<JsonObject> after = issues(worse, SarifExporterTest.profile(), Acceptances.NONE, moved);

        assertEquals(3, after.size());
        assertEquals(new HashSet<>(strings(before, "fingerprint")), new HashSet<>(strings(after, "fingerprint")));
        assertEquals(fingerprintOf(before, "p.Big.slow(int)"), fingerprintOf(after, "p.Big.slow(int)"));
        // it never changes once released: every issue would be a new one in the merge requests open then
        assertEquals(HotSpotIssues.hash("method.cc|Method|p.Big.broken()"), fingerprintOf(before, "p.Big.broken()"));
        assertEquals("65812b67179a69f7", fingerprintOf(before, "p.Big.broken()").substring(0, 16));
        assertTrue(fingerprintOf(before, "p.Big.broken()").matches("[0-9a-f]{64}"));
    }

    private static String fingerprintOf(List<JsonObject> issues, String element) {
        return issues.stream().filter(issue -> issue.get("description").getAsString().startsWith(element + ": "))
                .findFirst().orElseThrow().get("fingerprint").getAsString();
    }

    // Two metrics of one method, and the same method in two modules, which a run tells apart by the module
    public void testNoTwoIssuesHaveTheSameFingerprint() {
        final MetricsRun run = new MetricsRun();
        for (String element : List.of("p.Util.run() [app]", "p.Util.run() [lib]", "p.Util.run(int) [app]")) {
            run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, element, 31.0);
            run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, element, 31.0);
        }
        final SourceLocator locator = (level, element) -> new SourceLocation("Util.java", 3, 9);

        final List<JsonObject> issues = issues(run, new MetricsProfile("Gate", List.of(
                warningAbove10(new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY)),
                warningAbove10(new MetricInstance(MethodMetrics.LINES_OF_CODE)))), Acceptances.NONE, locator);

        assertEquals(6, issues.size());
        assertEquals(6, new HashSet<>(strings(issues, "fingerprint")).size());
    }

    private static MetricInstance warningAbove10(MetricInstance instance) {
        instance.setEnabled(true);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        return instance;
    }

    // The issues of the sample run in a project of that directory of the repository
    private static List<JsonObject> issuesIn(String directory) {
        return issues(SarifExporterTest.sampleRun(), SarifExporterTest.profile(), Acceptances.NONE,
                new SourceLocator() {
                    @Override
                    public SourceLocation locate(MetricLevel level, String element) {
                        return level == MetricLevel.PACKAGE ? null
                                : new SourceLocation("src/my dir/\u00d1and\u00fa \"1\".kt", 1, 2);
                    }

                    @Override
                    public String directoryInRepository() {
                        return directory;
                    }
                });
    }

    // The path is the one in the repository, as it is: GitLab encodes it when it makes the link
    public void testThePathIsTheOneOfTheRepository() {
        assertEquals(3, issuesIn("services/shop").size());
        for (JsonObject issue : issuesIn("services/shop")) {
            assertEquals("services/shop/src/my dir/\u00d1and\u00fa \"1\".kt",
                    issue.getAsJsonObject("location").get("path").getAsString());
        }
        for (JsonObject issue : issuesIn("")) {
            assertEquals("src/my dir/\u00d1and\u00fa \"1\".kt",
                    issue.getAsJsonObject("location").get("path").getAsString());
        }
    }

    // GitLab puts together the reports of all the jobs of a pipeline and keeps one issue of each fingerprint: two
    // projects of a repository with a method of the same name have an issue each
    public void testTheProjectsOfARepositoryDoNotShareFingerprints() {
        final Set<String> fingerprints = new HashSet<>(strings(issuesIn(""), "fingerprint"));
        fingerprints.addAll(strings(issuesIn("services/shop"), "fingerprint"));
        fingerprints.addAll(strings(issuesIn("services/billing"), "fingerprint"));

        assertEquals(9, fingerprints.size());
        assertEquals(HotSpotIssues.hash("services/shop|method.cc|Method|p.Big.broken()"),
                fingerprintOf(issuesIn("services/shop"), "p.Big.broken()"));
    }

    // GitLab does not take a byte order mark at the start of the file
    public void testTheFileIsUtf8WithoutAByteOrderMark() throws IOException {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                "p.\u00d1.<init>(List<String>)", 31.0);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Exporter.export(new GitLabCodeQualityExporter(run, SarifExporterTest.profile(), Acceptances.NONE,
                (level, element) -> new SourceLocation("N.java", 1, 2)), out);

        assertEquals('[', out.toByteArray()[0]);
        final String description = JsonParser.parseString(out.toString(StandardCharsets.UTF_8)).getAsJsonArray().get(0)
                .getAsJsonObject().get("description").getAsString();
        assertTrue(description, description.startsWith("p.\u00d1.<init>(List<String>): "));
    }

    public void testTheReportDoesNotDependOnTheLanguage() {
        final String inEnglish = english(() -> text(SarifExporterTest.sampleRun(), SarifExporterTest.profile(),
                Acceptances.NONE, SarifExporterTest.locator()));
        final String inSpanish = spanish(() -> text(SarifExporterTest.sampleRun(), SarifExporterTest.profile(),
                Acceptances.NONE, SarifExporterTest.locator()));

        assertEquals(inEnglish, inSpanish);
        assertTrue(inSpanish, inSpanish.contains("Cyclomatic Complexity"));
    }
}
