package stau.metro.export;

import com.intellij.testFramework.ExtensionTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.cli.QualityGate;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.hotspots.HotSpotTexts;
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

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Year;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// The Markdown summary of the CI command, over the run, profile and places of [SarifExporterTest]: `p.Big.broken()`
/// has v(G) 31 (an error above 20), `p.Big.slow(int)` 12 (a warning above 10), the class `p.Big` a quarter of its
/// methods documented (a warning below 50%) and the package `p` two files (a warning above 1). The failing values are
/// those the quality gate of the command gives, worst first.
public class MarkdownSummaryExporterTest extends BasePlatformTestCase {

    private static final Metric CYCLOMATIC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric JAVADOCED = ClassMetrics.PERCENT_METHODS_JAVADOCED;
    private static final String HEADING = "## Stau Metro " + PluginVersion.get() + "\n\n"
            + "**Project:** shop · **Scope:** project · **Profile:** Gate\n";
    private static final String INCOMPLETE_FAILS = "a metric failed or is partial, and --fail-on-incomplete was given "
            + "(exit code 4).**\n";
    private static final String TABLE_HEADER = """
            | Severity | Metric | Level | Element | File | Value | Threshold |
            | --- | --- | --- | --- | --- | ---: | ---: |
            """;

    private static String summary(MetricsRun run, @Nullable MetricsRun baseline, @Nullable String changedSince,
                                  boolean failOnWarnings, Acceptances acceptances, int maxListed) {
        return summary(run, baseline, new MarkdownSummaryExporter.Origin("project", changedSince, "Gate"),
                failOnWarnings, false, acceptances, maxListed);
    }

    private static String summary(MetricsRun run, @Nullable MetricsRun baseline,
                                  MarkdownSummaryExporter.Origin origin, boolean failOnWarnings,
                                  boolean failOnIncomplete, Acceptances acceptances, int maxListed) {
        return summary(run, baseline, origin, failOnWarnings, failOnIncomplete, acceptances, maxListed, null,
                SarifExporterTest.locator());
    }

    private static String summary(MetricsRun run, @Nullable MetricsRun baseline,
                                  MarkdownSummaryExporter.Origin origin, boolean failOnWarnings,
                                  boolean failOnIncomplete, Acceptances acceptances, int maxListed,
                                  @Nullable FileLinks links, SourceLocator locator) {
        final MetricsProfile profile = SarifExporterTest.profile();
        final boolean partial = origin.changedSince() != null;
        final QualityGate.Verdict verdict =
                QualityGate.judge(run, baseline, profile, failOnWarnings, acceptances, partial);
        final MarkdownSummaryExporter.Gate gate = new MarkdownSummaryExporter.Gate(verdict.failures(), maxListed,
                verdict.accepted(), verdict.notCompared(), failOnWarnings, failOnIncomplete);
        try {
            final StringWriter out = new StringWriter();
            try (PrintWriter writer = new PrintWriter(out)) {
                exporter(run, baseline, origin,
                        HotSpotFinder.find(run, baseline, profile, acceptances, false, partial, partial),
                        gate, links, locator).export(writer);
            }
            return out.toString();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static MarkdownSummaryExporter exporter(MetricsRun run, @Nullable MetricsRun baseline,
                                                    MarkdownSummaryExporter.Origin origin, HotSpotReport report,
                                                    MarkdownSummaryExporter.Gate gate) {
        return exporter(run, baseline, origin, report, gate, null, SarifExporterTest.locator());
    }

    private static MarkdownSummaryExporter exporter(MetricsRun run, @Nullable MetricsRun baseline,
                                                    MarkdownSummaryExporter.Origin origin, HotSpotReport report,
                                                    MarkdownSummaryExporter.Gate gate,
                                                    @Nullable FileLinks links, SourceLocator locator) {
        return new MarkdownSummaryExporter(run, baseline, origin, report, gate, locator, links);
    }

    private static String summary(MetricsRun run, boolean failOnWarnings) {
        return summary(run, null, null, failOnWarnings, Acceptances.NONE, 50);
    }

    private static String linked(@Nullable FileLinks links, SourceLocator locator) {
        return summary(SarifExporterTest.sampleRun(), null,
                new MarkdownSummaryExporter.Origin("project", null, "Gate"), true, false, Acceptances.NONE, 50,
                links, locator);
    }

    private static final String BASE = "https://github.com/acme/shop/blob/0123abc";

    // MTR-184: each File cell links to its line in the commit, with the path from the root of the repository
    public void testTheFilesLinkToTheCommit() {
        final String summary = linked(new FileLinks(BASE, ""), SarifExporterTest.locator());

        assertTrue(summary, summary.contains("| [src/main/java/p/Big.java:12](" + BASE
                + "/src/main/java/p/Big.java#L12) |"));
        assertTrue(summary, summary.contains("| [src/main/java/p/Big.java:42](" + BASE
                + "/src/main/java/p/Big.java#L42) |"));
        // an element without a place has no link
        assertTrue(summary, summary.contains(" | package | p |  | 2 | \\> 1 |\n"));
    }

    // The values of the messages of the issues: two decimals at most, and more than its limit for one that saturates
    public void testTheValuesOfTheTableAreForPeople() throws IOException {
        final MetricInstance index = new MetricInstance(MethodMetrics.MAINTAINABILITY_INDEX);
        index.setEnabled(true);
        index.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(20));
        final MetricInstance paths = new MetricInstance(MethodMetrics.NPATH_COMPLEXITY);
        paths.setEnabled(true);
        paths.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(1000));
        final MetricsProfile profile = new MetricsProfile("Gate", List.of(index, paths));
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(index.getMetric(), "p.Big.broken()", 14.241420267669056);
        run.getResults(MetricLevel.METHOD).postValue(paths.getMetric(), "p.Big.broken()", 1e9);
        final StringWriter out = new StringWriter();

        exporter(run, null, new MarkdownSummaryExporter.Origin("project", null, "Gate"),
                HotSpotFinder.find(run, null, profile, Acceptances.NONE, false),
                new MarkdownSummaryExporter.Gate(QualityGate.judge(run, null, profile, true, Acceptances.NONE)
                        .failures(), 50, 0, List.of(), true, false)).export(new PrintWriter(out));

        final String summary = out.toString();
        assertTrue(summary, summary.contains(" | src/main/java/p/Big.java:12 | 14.24 | \\< 20 |\n"));
        assertTrue(summary, summary.contains(
                " | src/main/java/p/Big.java:12 | more than 1000000000 | \\> 1000 |\n"));
    }

    // MTR-195: how many there are, and their names next to the values that fail, in English whatever the language
    public void testTheDesignSmellsAreCountedAndNamedNextToTheValuesThatFail() {
        final MetricsRun run = SarifExporterTest.sampleRun();
        SmellyRun.postFeatureEnvyAndBrainMethod(run, "p.Big.slow(int)");
        final String summary = spanish(() -> summary(run, true));

        assertTrue(summary, summary.contains("\n\nDesign smells: Feature Envy 1 · Brain Method 1\n\n"));
        assertTrue(summary, summary.contains("| Severity | Metric | Level | Element | File | Value | Threshold |"
                + " Smells |\n| --- | --- | --- | --- | --- | ---: | ---: | --- |\n"));
        assertTrue(summary, summary.contains("| p.Big.slow(int) | src/main/java/p/Big.java:42 | 12 | \\> 10 |"
                + " Feature Envy, Brain Method |\n"));
        assertTrue(summary, summary.contains("| p.Big.broken() | src/main/java/p/Big.java:12 | 31 | \\> 20 |  |\n"));
        // they make nothing fail: without the warnings slow() is not listed, nor is there a column for it
        final String errors = summary(run, false);
        assertTrue(errors, errors.contains("Design smells: Feature Envy 1 · Brain Method 1\n"));
        assertTrue(errors, errors.contains("### Values beyond an error threshold: 1\n\n" + TABLE_HEADER));
        assertFalse(summary(SarifExporterTest.sampleRun(), true).contains("mells"));
    }

    // Without a base the summary is what it was
    public void testWithoutABaseTheSummaryIsTheSame() {
        final MetricsRun run = SarifExporterTest.sampleRun();

        assertEquals(summary(run, true), linked(null, SarifExporterTest.locator()));
        assertFalse(summary(run, true), summary(run, true).contains("]("));
    }

    // The project may be a directory of the repository: its path goes before that of the file
    public void testAProjectInASubdirectoryOfTheRepository() {
        final String summary = linked(new FileLinks(BASE + "/", "services/shop"), SarifExporterTest.locator());

        assertTrue(summary, summary.contains("| [src/main/java/p/Big.java:12](" + BASE
                + "/services/shop/src/main/java/p/Big.java#L12) |"));
    }

    // Spaces, non-ASCII letters and the characters of a link are encoded in the address and escaped in the text
    public void testAPathWithSpacesAndNonAsciiLetters() {
        final SourceLocator locator =
                (level, element) -> new SourceLocation("src/My Dir/Ñandú (1)/Big_#1.java", 7, 9);

        final String summary = linked(new FileLinks(BASE, "my project"), locator);

        assertTrue(summary, summary.contains("| [src/My Dir/Ñandú (1)/Big\\_#\u20601.java:7](" + BASE
                + "/my%20project/src/My%20Dir/%C3%91and%C3%BA%20%281%29/Big_%231.java#L7) |"));
    }

    // The characters of Markdown, of a URL and a line break in a path stay in the address and are escaped in the text
    public void testAPathWithCharactersOfMarkdownAndOfAnAddress() {
        final SourceLocator locator = (level, element) -> new SourceLocation("a%b/c?d]e|f\ng.java", 1, 2);

        final String summary = linked(new FileLinks(BASE, ""), locator);

        assertTrue(summary, summary.contains("| [a%b/c?d\\]e\\|f g.java:1](" + BASE
                + "/a%25b/c%3Fd%5De%7Cf%0Ag.java#L1) |"));
    }

    // A base with a bar or a backtick is kept from breaking the cell and the link
    public void testABaseWithABarAndABacktick() {
        final String summary = linked(new FileLinks("https://example.com/a|b`c", ""), SarifExporterTest.locator());

        assertTrue(summary, summary.contains("](https://example.com/a%7Cb%60c/src/main/java/p/Big.java#L12)"));
    }

    // A base with a space or a parenthesis does not break the link
    public void testABaseIsKeptFromBreakingTheLink() {
        final String summary = linked(new FileLinks("https://example.com/a b/(x)", ""), SarifExporterTest.locator());

        assertTrue(summary, summary.contains("](https://example.com/a%20b/%28x%29/src/main/java/p/Big.java#L12)"));
    }

    public void testTheErrorsWorstFirst() {
        assertEquals(HEADING + """

                Hot spots: 4 of 5 elements · errors: 1

                ### Values beyond an error threshold: 1

                """ + TABLE_HEADER + """
                | ⛔ error | Cyclomatic Complexity (v(G)) | method | p.Big.broken() | src/main/java/p/Big.java:12 \
                | 31 | \\> 20 |
                """, summary(SarifExporterTest.sampleRun(), false));
    }

    // With --fail-on-warnings the warnings fail too: the package has no file, and the ratio is a percentage
    public void testTheWarningsWithTheOption() {
        final String summary = summary(SarifExporterTest.sampleRun(), true);

        assertTrue(summary, summary.contains("### Values beyond a warning or an error threshold: 4\n"));
        assertTrue(summary, summary.contains("\n| ⚠️ warning | Cyclomatic Complexity (v(G)) | method | "
                + "p.Big.slow(int) | src/main/java/p/Big.java:42 | 12 | \\> 10 |\n"));
        assertTrue(summary, summary.contains(" | class | p.Big | src/main/java/p/Big.java:5 | 25% | \\< 50% |\n"));
        assertTrue(summary, summary.contains(" | package | p |  | 2 | \\> 1 |\n"));
        // worst first: the error, then the warnings by their excess
        assertTrue(summary, summary.indexOf("p.Big.broken()") < summary.indexOf("p.Big.slow(int)"));
    }

    // At most the first values are listed, the others counted
    public void testTheFirstValuesAreListed() {
        final String summary = summary(SarifExporterTest.sampleRun(), null, null, true, Acceptances.NONE, 2);

        assertTrue(summary, summary.contains("### Values beyond a warning or an error threshold: 4\n"));
        // the error, then the package, 100% above its threshold; slow(int) is 20% above it
        assertTrue(summary, summary.contains("p.Big.broken()"));
        assertTrue(summary, summary.contains(" | package | p |"));
        assertFalse(summary, summary.contains("p.Big.slow(int)"));
        assertTrue(summary, summary.endsWith("|\n\n… and 2 more\n"));
    }

    // MTR-89: the values the acceptances cover are counted, not listed
    public void testTheAcceptedValuesAreCountedNotListed() {
        final Acceptances acceptances = Acceptances.of(List.of(
                new Acceptance(CYCLOMATIC, "p.Big.broken()", 31, "Generated parser")));

        final String summary = summary(SarifExporterTest.sampleRun(), null, null, false, acceptances, 50);

        assertEquals(HEADING + """

                Hot spots: 3 of 5 elements · errors: 0 · accepted, hidden: 1

                **No value fails.**

                Values beyond a threshold that do not fail because .idea/stau-metro-baseline.xml accepts them, not \
                listed: 1
                """, summary);
    }

    public void testNoHotSpots() {
        final MetricsRun run = SarifExporterTest.sampleRun();
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.broken()", 3.0);
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.slow(int)", 3.0);
        run.getResults(MetricLevel.CLASS).postValue(JAVADOCED, "p.Big", 4.0, 4.0);
        run.getResults(MetricLevel.PACKAGE).postValue(SarifExporterTest.FILES, "p", 1.0);

        assertEquals(HEADING + """

                No value is beyond a threshold · elements: 5

                **No value fails.**
                """, summary(run, true));
    }

    // With a baseline: the method new since it, and the class that was within the thresholds; slow(int) and the
    // package were already warnings
    public void testNewAndWorsenedWithABaseline() {
        final MetricsRun baseline = SarifExporterTest.sampleRun();
        baseline.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.broken()", 3.0);
        baseline.getResults(MetricLevel.CLASS).postValue(JAVADOCED, "p.Big", 4.0, 4.0);
        final MetricsRun run = SarifExporterTest.sampleRun();
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.fresh()", 25.0);

        final String summary = summary(run, baseline, null, true, Acceptances.NONE, 50);

        assertTrue(summary, summary.contains("Hot spots: 5 of 6 elements · errors: 2 · "
                + "no longer hot spots: 0\n"));
        assertTrue(summary, summary.contains("""

                ### Values beyond a threshold they were not beyond in the snapshot: 3

                #### New: 1

                """ + TABLE_HEADER + """
                | ⛔ error | Cyclomatic Complexity (v(G)) | method | p.Big.fresh() |  | 25 | \\> 20 |
                """));
        assertTrue(summary, summary.contains("""

                #### Worsened: 2

                | Severity | Metric | Level | Element | File | Value | Threshold | In the snapshot |
                | --- | --- | --- | --- | --- | ---: | ---: | --- |
                | ⛔ error | Cyclomatic Complexity (v(G)) | method | p.Big.broken() | src/main/java/p/Big.java:12 \
                | 31 | \\> 20 | within the thresholds |
                """));
        assertTrue(summary, summary.contains(" | 25% | \\< 50% | within the thresholds |\n"));
        assertFalse(summary, summary.contains("p.Big.slow(int)"));
    }

    // Each kind keeps the values of the first ones listed, and counts the others
    public void testNewAndWorsenedAreTheFirstOnesListed() {
        final MetricsRun baseline = SarifExporterTest.sampleRun();
        baseline.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.broken()", 3.0);
        final MetricsRun run = SarifExporterTest.sampleRun();
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.fresh()", 25.0);
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.newer()", 21.0);

        final String summary = summary(run, baseline, null, false, Acceptances.NONE, 2);

        // broken() (31) and fresh() (25) are listed, newer() (21) is not
        assertTrue(summary, summary.contains("#### New: 2\n"));
        assertTrue(summary, summary.contains("p.Big.fresh()"));
        assertFalse(summary, summary.contains("p.Big.newer()"));
        assertTrue(summary, summary.contains("|\n\n… and 1 more\n\n#### Worsened: 1\n"));
    }

    // Names are escaped: the cell separator, a code span, HTML, emphasis and a line break do not break the table
    public void testSpecialCharactersInNames() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("Gate");
        run.setProjectName("shop|main");
        run.setTimestamp(new TimeStamp());
        final String element = "p.Box<K, V>.get|`x`(\nList<String>)";
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, element, 25.0);

        final String summary = summary(run, null, new MarkdownSummaryExporter.Origin("directory:src/`gen`", null,
                "Gate *strict*"), false, false, Acceptances.NONE, 50);

        assertTrue(summary, summary.contains("**Project:** shop\\|main · **Scope:** directory:src/\\`gen\\` "
                + "· **Profile:** Gate \\*strict\\*\n"));
        assertTrue(summary, summary.contains(
                " | method | p.Box\\<K, V\\>.get\\|\\`x\\`( List\\<String\\>) |  | 25 | \\> 20 |\n"));
        for (String line : summary.split("\n")) {
            if (line.startsWith("|")) {
                assertEquals(line, 8, line.replace("\\|", "").chars().filter(c -> c == '|').count());
            }
        }
    }

    // MTR-162: a run of the changed files says so, and how many it measured
    public void testAPartialRun() {
        final MetricsRun run = SarifExporterTest.sampleRun();
        run.setSourceFiles(3);

        final String summary = summary(run, null, "origin/main", false, Acceptances.NONE, 50);

        assertTrue(summary, summary.startsWith(HEADING + """

                Only the files changed since origin/main, and those not committed, were measured: 3 files. Only \
                methods, classes and interfaces are judged: the values of packages, modules, file types and the \
                project cover only those files.

                Hot spots: 4 of 5"""));
        run.setSourceFiles(1);
        assertTrue(summary(run, null, "origin/main", false, Acceptances.NONE, 50).contains("were measured: 1 file."));
    }

    // MTR-162: a run of the changed files that measured none says only that
    public void testNothingMeasured() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("Gate");
        run.setProjectName("shop");
        run.setScopeName("Whole project");
        run.setTimestamp(new TimeStamp());
        run.setSourceFiles(0);

        assertEquals(HEADING + """

                No Java or Kotlin file to measure has changed since feature\\_base.
                """, summary(run, null, "feature_base", false, Acceptances.NONE, 50));

        // with the Kotlin plugin disabled, and Kotlin files among the changed ones
        ExtensionTestUtil.maskExtensions(LanguageSupport.EXTENSION_POINT_NAME, List.of(), getTestRootDisposable());
        run.setUnmeasuredLanguage(true);
        assertEquals(HEADING + """

                No Java file to measure has changed since feature\\_base, and the Kotlin files that changed are not \
                measured while the Kotlin plugin is disabled.
                """, summary(run, null, "feature_base", false, Acceptances.NONE, 50));
    }

    // MTR-164: the metrics that failed or are partial, in the run and in the snapshot, as the Summary lists them
    public void testIncompleteMetrics() {
        final MetricsRun baseline = SarifExporterTest.sampleRun();
        baseline.setPartialMetrics(List.of(JAVADOCED));
        baseline.setFailedMetrics(List.of(MethodMetrics.LOOP_NESTING_DEPTH));
        final MetricsRun run = SarifExporterTest.sampleRun();
        run.setFailedMetrics(List.of(MethodMetrics.NPATH_COMPLEXITY, MethodMetrics.LOOP_NESTING_DEPTH));
        run.setPartialMetrics(List.of(CYCLOMATIC));

        final String summary = summary(run, baseline, null, false, Acceptances.NONE, 50);

        assertTrue(summary, summary.contains("""

                - Metrics that failed in this run, without values: Loop Nesting Depth, NPath Complexity
                - Metrics that failed on some files in this run, with values that may be partial: Cyclomatic \
                Complexity
                - Metrics that failed in the snapshot, without values in it: Loop Nesting Depth
                - Metrics that failed on some files in the snapshot, with values that may be partial in it: \
                Javadoc Method Coverage

                **No value fails.**
                """));
    }

    // MTR-163: the same file in every language of the plugin and every locale of the JVM: English, and plain numbers
    public void testTheSummaryDoesNotDependOnTheLanguageOrTheLocale() {
        final Locale saved = Locale.getDefault();
        final String inEnglish;
        final String inSpanish;
        try {
            Locale.setDefault(Locale.GERMANY);
            inEnglish = english(() -> summary(SarifExporterTest.sampleRun(), true));
            Locale.setDefault(Locale.of("es", "ES"));
            inSpanish = spanish(() -> summary(SarifExporterTest.sampleRun(), true));
        } finally {
            Locale.setDefault(saved);
        }

        assertEquals(inEnglish, inSpanish);
        assertTrue(inSpanish, inSpanish.contains("Cyclomatic Complexity"));
        assertFalse(inSpanish, inSpanish.contains(spanish(CYCLOMATIC::getDisplayName)));
        assertTrue(inSpanish, inSpanish.contains(" | 25% | "));
    }

    // Nothing depends on the time of the run: two runs of the same code give the same file
    public void testTheSummaryHasNoTime() {
        final String first = summary(SarifExporterTest.sampleRun(), true);

        assertEquals(first, summary(SarifExporterTest.sampleRun(), true));
        assertFalse(first, first.contains(String.valueOf(Year.now().getValue())));
    }

    // MTR-164: with --fail-on-incomplete, a metric that failed makes the run fail although no value does
    public void testAnIncompleteRunFailsWithTheOption() {
        // warnings only: none fails without --fail-on-warnings
        final MetricsRun run = SarifExporterTest.sampleRun();
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.Big.broken()", 12.0);
        run.setFailedMetrics(List.of(MethodMetrics.NPATH_COMPLEXITY));
        final MarkdownSummaryExporter.Origin origin = new MarkdownSummaryExporter.Origin("project", null, "Gate");

        assertTrue(summary(run, null, origin, false, false, Acceptances.NONE, 50).endsWith("\n**No value fails.**\n"));
        assertTrue(summary(run, null, origin, false, true, Acceptances.NONE, 50)
                .endsWith("\n**No value fails, but the run does: " + INCOMPLETE_FAILS));
        // a failing value goes first: the exit code is then 1, and the table says why
        final String failing = summary(run, null, origin, true, true, Acceptances.NONE, 50);
        assertTrue(failing, failing.contains("### Values beyond a warning or an error threshold: 4\n"));
        assertFalse(failing, failing.contains("exit code 4"));
        // nothing measured since the reference, and a metric that failed even so
        final MetricsRun nothing = new MetricsRun();
        nothing.setProjectName("shop");
        nothing.setSourceFiles(0);
        nothing.setFailedMetrics(List.of(MethodMetrics.NPATH_COMPLEXITY));
        assertTrue(summary(nothing, null, new MarkdownSummaryExporter.Origin("project", "main", "Gate"), false, true,
                Acceptances.NONE, 50).endsWith("\n**The run fails: " + INCOMPLETE_FAILS));
    }

    // A name posted on GitHub does not mention anyone nor refer to an issue: a word joiner follows the @ or the #
    public void testNamesDoNotMentionAnyone() {
        final MetricsRun run = SarifExporterTest.sampleRun();
        run.setProjectName("team@acme");
        run.getResults(MetricLevel.METHOD).postValue(CYCLOMATIC, "p.@octocat.fix#12()", 25.0);

        final String summary = summary(run, null, new MarkdownSummaryExporter.Origin("project", "#7", "@team gate"),
                false, false, Acceptances.NONE, 50);

        assertTrue(summary, summary.contains("**Project:** team@⁠acme "));
        assertTrue(summary, summary.contains("**Profile:** @⁠team gate\n"));
        assertTrue(summary, summary.contains("changed since #⁠7, "));
        assertTrue(summary, summary.contains(" | p.@⁠octocat.fix#⁠12() | "));
        assertFalse(summary, Pattern.compile("[@#]\\p{Alnum}").matcher(summary).find());
    }

    // The global line in English is the one of the Summary of the IDE in English, in every case: hot spots, with what
    // was resolved and accepted; none; no thresholds; metrics not calculated, where "Calculate them again" says nothing to
    // a CI job; and metrics without values
    public void testTheGlobalLineIsTheOneOfTheSummaryInEnglish() {
        final MetricsRun run = SarifExporterTest.sampleRun();
        final HotSpotReport found = HotSpotFinder.find(run, null, SarifExporterTest.profile());
        final List<HotSpotReport> reports = List.of(found,
                new HotSpotReport(found.hotSpots(), 9, true, true, false, true, 2, 3, false),
                new HotSpotReport(found.hotSpots(), 9, true, true, false, false, 0, 1, true),
                new HotSpotReport(List.of(), 9, true, true, false, true, 2, 0, false),
                new HotSpotReport(List.of(), 9, true, true, false, true, 0, 3, false),
                new HotSpotReport(List.of(), 9, false, false, false, false, 0, 0, false),
                new HotSpotReport(List.of(), 9, false, true, true, false, 0, 0, false),
                new HotSpotReport(List.of(), 9, false, true, false, false, 0, 0, false));
        final MarkdownSummaryExporter.Gate gate =
                new MarkdownSummaryExporter.Gate(List.of(), 50, 0, List.of(), false, false);
        final MarkdownSummaryExporter.Origin origin = new MarkdownSummaryExporter.Origin("project", null, "Gate");
        for (HotSpotReport report : reports) {
            final String line = spanish(() -> exporter(run, null, origin, report, gate).globalLine());
            final String expected = english(() -> report.hasThresholds() && !report.hotSpots().isEmpty()
                    ? HotSpotTexts.globalLine(report) : HotSpotTexts.emptySummary(report));
            assertEquals(report.toString(), expected.replace(". Calculate them again", ""), line);
        }
    }
}
