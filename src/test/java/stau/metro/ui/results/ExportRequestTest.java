package stau.metro.ui.results;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.NioFiles;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import org.jdom.Element;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.export.CsvOptions;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.export.SourceLocation;
import stau.metro.export.SourceLocator;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.testutil.ShownBalloons;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static stau.metro.testutil.Languages.english;

/// What the export writes of the results a view shows, with the filter of the tables on and off, for every format.
public class ExportRequestTest extends MetricsViewTestCase {

    @Override
    protected void tearDown() throws Exception {
        try {
            // the light project is shared by the tests
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    // A run with one method over the warning threshold of v(G) (10) and one under it
    private static MetricsRun badAndOkRun(String profileName, Metric cyclomatic) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profileName);
        run.setProjectName("shop");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "A.bad()", 25.0);
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "A.ok()", 1.0);
        return run;
    }

    private MetricsView viewShowing(boolean onlyWarnings) {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricsView view = new MetricsView(getProject());
        view.show(badAndOkRun(profile.getName(), cyclomatic.getMetric()), profile, new AnalysisScope(getProject()),
                onlyWarnings);
        ResultsUpdates.waitForShown();
        return view;
    }

    // The formats of the results; those of issues write the hot spots of the code, which this run has none of
    private static List<ExportFormat> resultFormats() {
        return Arrays.stream(ExportFormat.values()).filter(format -> !format.isIssues()).toList();
    }

    private String export(MetricsView view, ExportFormat format, ExportContent content) throws IOException {
        final Path target = Files.createTempFile("export", "." + format.extension());
        try {
            ExportAction.Request.of(view, getProject(), format, content, CsvOptions.DEFAULT)
                    .writeTo(target.toString());
            return Files.readString(target, StandardCharsets.UTF_8);
        } finally {
            Files.delete(target);
        }
    }

    // MTR-156: the file is written with java.nio, so the Project view shows it only if the VFS is told
    public void testTheExportedFileIsInTheVfsRightAway() throws IOException {
        final MetricsView view = viewShowing(false);
        final Path directory = Files.createTempDirectory("stau-metro-vfs");
        try {
            final VirtualFile parent = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory);
            assertNotNull(parent);
            assertEquals(0, parent.getChildren().length);
            final Path target = directory.resolve("report.csv");

            ExportAction.Request.of(view, getProject(), ExportFormat.CSV, ExportContent.ALL, CsvOptions.DEFAULT)
                    .writeTo(target.toString());

            PlatformTestUtil.waitWithEventsDispatching("The exported file is not in the VFS",
                    () -> LocalFileSystem.getInstance().findFileByNioFile(target) != null, 20);
        } finally {
            NioFiles.deleteRecursively(directory);
        }
    }

    // CMP-05: the export used to end without a word
    public void testAnExportSaysWhereTheFileIs() throws IOException {
        final MetricsView view = viewShowing(false);
        final Path directory = Files.createTempDirectory("stau-metro-notice");
        final ExportAction.Request request =
                ExportAction.Request.of(view, getProject(), ExportFormat.HTML, ExportContent.ALL, CsvOptions.DEFAULT);
        final Disposable shown = Disposer.newDisposable();
        final ShownBalloons balloons = ShownBalloons.of(getProject(), shown);
        try {
            final Path target = directory.resolve("report.html");
            final ExportAction.Writing writing =
                    new ExportAction.Writing(getProject(), request, target.toString());
            writing.run(new EmptyProgressIndicator());
            english(writing::onSuccess);

            assertTrue(Files.exists(target));
            assertEquals(List.of(MetricsView.TOOL_WINDOW_ID), balloons.toolWindows());
            final String text = balloons.texts().get(0);
            assertTrue(text, text.startsWith("Exported to ") && text.contains("report.html")
                    && text.endsWith("Open in Browser</a>"));
        } finally {
            Disposer.dispose(shown);
            NioFiles.deleteRecursively(directory);
        }
    }

    private static List<String> jsonElements(String json, String level) {
        final List<String> names = new ArrayList<>();
        for (JsonElement l : JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("levels")) {
            final JsonObject object = l.getAsJsonObject();
            if (object.get("level").getAsString().equals(level)) {
                for (JsonElement element : object.getAsJsonArray("elements")) {
                    names.add(element.getAsJsonObject().get("name").getAsString());
                }
            }
        }
        return names;
    }

    // The check of the card: with the filter of the warnings on, "only the rows shown" has only those rows
    public void testWithTheFilterOnTheRowsShownAreOnlyThoseWithAWarning() throws IOException {
        final MetricsView view = viewShowing(false);
        view.setShowOnlyWarnings(true);
        ResultsUpdates.waitForShown();

        final String csv = export(view, ExportFormat.CSV, ExportContent.SHOWN_ROWS);
        assertTrue(csv, csv.contains("A.bad()"));
        assertFalse(csv, csv.contains("A.ok()"));

        final String xml = export(view, ExportFormat.XML, ExportContent.SHOWN_ROWS);
        assertTrue(xml, xml.contains("measured=\"A.bad()\""));
        assertFalse(xml, xml.contains("A.ok()"));

        final String html = export(view, ExportFormat.HTML, ExportContent.SHOWN_ROWS);
        assertTrue(html, html.contains("A.bad()"));
        assertFalse(html, html.contains("A.ok()"));

        final String json = export(view, ExportFormat.JSON, ExportContent.SHOWN_ROWS);
        assertEquals(List.of("A.bad()"), jsonElements(json, "Method"));
    }

    // From the Summary, with a filter of its own, the rows shown are those of the hot spots it shows; from a table, those
    // of the tables, whatever the Summary shows
    public void testWithAFilterOfTheSummaryTheRowsShownAreItsHotSpots() throws IOException {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricsRun run = badAndOkRun(profile.getName(), cyclomatic.getMetric());
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic.getMetric(), "A.worse()", 40.0);
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        assertTrue(view.getMetricsDisplay().isSummarySelected());
        assertFalse(view.showsFilteredSummary());
        assertEquals("without a filter, the rows of the tables", List.of("A.bad()", "A.ok()", "A.worse()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.SHOWN_ROWS), "Method"));

        view.getMetricsDisplay().getSummaryPanel().filters().nameField().setText("worse");
        assertTrue(view.showsFilteredSummary());
        assertEquals(List.of("A.worse()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.SHOWN_ROWS), "Method"));
        final String html = english(() -> exportUnchecked(view, ExportContent.SHOWN_ROWS));
        assertTrue(html, html.contains("<dt>Content</dt><dd>Only the rows of the hot spots shown in the Summary</dd>"));
        assertEquals("everything is everything", List.of("A.bad()", "A.ok()", "A.worse()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.ALL), "Method"));

        view.getMetricsDisplay().getTabbedPane().setSelectedIndex(1);
        assertFalse(view.showsFilteredSummary());
        assertTrue(english(() -> exportUnchecked(view, ExportContent.SHOWN_ROWS))
                .contains("<dd>Only the rows shown in the tables</dd>"));
        assertEquals(List.of("A.bad()", "A.ok()", "A.worse()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.SHOWN_ROWS), "Method"));
    }

    private String exportUnchecked(MetricsView view, ExportContent content) {
        try {
            return export(view, ExportFormat.HTML, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void testWithTheFilterOffTheRowsShownAreEveryRow() throws IOException {
        final MetricsView view = viewShowing(false);

        assertEquals(List.of("A.bad()", "A.ok()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.SHOWN_ROWS), "Method"));
        assertEquals(export(view, ExportFormat.CSV, ExportContent.ALL),
                export(view, ExportFormat.CSV, ExportContent.SHOWN_ROWS));
    }

    public void testEverythingKeepsEveryRowWithTheFilterOn() throws IOException {
        final MetricsView view = viewShowing(true);

        for (ExportFormat format : resultFormats()) {
            final String text = export(view, format, ExportContent.ALL);
            assertTrue(format + text, text.contains("A.ok()"));
            assertTrue(format + text, text.contains("A.bad()"));
        }
    }

    public void testTheSummaryIsTheSameWithTheFilterOnOrOff() throws IOException {
        for (ExportFormat format : resultFormats()) {
            if (format == ExportFormat.HTML) {
                continue;
            }
            final String on = export(viewShowing(true), format, ExportContent.SUMMARY);
            final String off = export(viewShowing(false), format, ExportContent.SUMMARY);

            assertTrue(format + on, on.contains("A.bad()"));
            assertFalse(format + on, on.contains("A.ok()"));
            // the date is the only thing that differs between two runs
            assertEquals(format.name(), withoutDates(off), withoutDates(on));
        }
    }

    private static String withoutDates(String text) {
        return text.replaceAll("(?m)^.*(timestamp|20\\d\\d).*$", "").replaceAll("timestamp=\"[^\"]*\"", "");
    }

    public void testTheSummaryHasOnlyTheHotSpotsInEveryFormat() throws IOException {
        final MetricsView view = viewShowing(false);

        final String csv = export(view, ExportFormat.CSV, ExportContent.SUMMARY);
        assertTrue(csv, csv.contains("A.bad(),Method,"));
        assertFalse(csv, csv.contains("A.ok()"));
        final String json = export(view, ExportFormat.JSON, ExportContent.SUMMARY);
        assertFalse(json, JsonParser.parseString(json).getAsJsonObject().has("levels"));
        assertTrue(json, json.contains("\"element\": \"A.bad()\""));
        final String xml = export(view, ExportFormat.XML, ExportContent.SUMMARY);
        assertTrue(xml, xml.contains("<HOTSPOT category=\"Method\" measured=\"A.bad()\""));
        assertFalse(xml, xml.contains("<VALUE"));
    }

    // MTR-117: A.bad() (25) is accepted at its value, A.worse() (30) at 15, which it has gone beyond since
    private MetricsView viewWithAcceptances(boolean onlyWarnings) {
        final Metric cyclomatic = enabledCyclomatic(profile).getMetric();
        final MetricsRun run = badAndOkRun(profile.getName(), cyclomatic);
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "A.worse()", 30.0);
        ProjectBaseline.getInstance(getProject()).accept(List.of(
                new Acceptance(cyclomatic, "A.bad()", 25, "Legacy parser"),
                new Acceptance(cyclomatic, "A.worse()", 15, null)));
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), onlyWarnings);
        ResultsUpdates.waitForShown();
        return view;
    }

    // The request of the view, with the methods of the run placed in a file: they are not in the code of the project
    private JsonElement exportIssues(MetricsView view, ExportFormat format) throws IOException {
        final ExportAction.Request taken =
                ExportAction.Request.of(view, getProject(), format, ExportContent.ALL, CsvOptions.DEFAULT);
        final SourceLocator locator = (level, element) -> new SourceLocation("src/A.java", 1, 2);
        final ExportAction.Request request = new ExportAction.Request(taken.run(), taken.profile(),
                taken.shownRows(), format, taken.content(), taken.csvOptions(), taken.acceptances(), locator,
                taken.frequency());
        final Path target = Files.createTempFile("export", "." + format.extension());
        try {
            request.writeTo(target.toString());
            return JsonParser.parseString(Files.readString(target, StandardCharsets.UTF_8));
        } finally {
            Files.delete(target);
        }
    }

    // MTR-117: SARIF gets no result for a value the baseline of the project accepts; one gone worse is a result
    public void testSarifLeavesOutTheHotSpotsAcceptedInTheBaseline() throws IOException {
        final JsonObject sarif = exportIssues(viewWithAcceptances(false), ExportFormat.SARIF).getAsJsonObject();

        final JsonObject run = sarif.getAsJsonArray("runs").get(0).getAsJsonObject();
        final List<String> texts = new ArrayList<>();
        for (JsonElement element : run.getAsJsonArray("results")) {
            final JsonObject result = element.getAsJsonObject();
            assertFalse(result.toString(), result.has("suppressions"));
            texts.add(result.getAsJsonObject("message").get("text").getAsString());
        }
        assertEquals(texts.toString(), 1, texts.size());
        assertTrue(texts.get(0), texts.get(0).startsWith("A.worse(): "));
    }

    // MTR-117: SonarQube gets no issue for a value the baseline of the project accepts; one gone worse is an issue
    public void testSonarQubeLeavesOutTheHotSpotsAcceptedInTheBaseline() throws IOException {
        final JsonObject sonar = exportIssues(viewWithAcceptances(false), ExportFormat.SONAR).getAsJsonObject();

        final List<String> messages = new ArrayList<>();
        for (JsonElement issue : sonar.getAsJsonArray("issues")) {
            messages.add(issue.getAsJsonObject().getAsJsonObject("primaryLocation").get("message").getAsString());
        }
        assertEquals(messages.toString(), 1, messages.size());
        assertTrue(messages.get(0), messages.get(0).startsWith("A.worse(): "));
    }

    // MTR-197: and so does the report of GitLab
    public void testGitLabLeavesOutTheHotSpotsAcceptedInTheBaseline() throws IOException {
        final JsonElement report = exportIssues(viewWithAcceptances(false), ExportFormat.CODE_QUALITY);

        assertEquals(report.toString(), 1, report.getAsJsonArray().size());
        final JsonObject issue = report.getAsJsonArray().get(0).getAsJsonObject();
        assertTrue(issue.toString(), issue.get("description").getAsString().startsWith("A.worse(): "));
        assertEquals("src/A.java", issue.getAsJsonObject("location").get("path").getAsString());
    }

    // The issues of a method of the code of the project, with the places that the export of the IDE itself finds
    public void testTheIssuesAreAtThePlacesOfTheCodeOfTheProject() throws IOException {
        final PsiFile file = myFixture.addFileToProject("p/A.java", """
                package p;

                class A {
                    void bad() {
                    }
                }
                """);
        final Metric cyclomatic = enabledCyclomatic(profile).getMetric();
        final MetricsRun run = badAndOkRun(profile.getName(), cyclomatic);
        run.getResults(MetricLevel.METHOD).setElementForMeasuredObject("A.bad()",
                PsiTreeUtil.findChildOfType(file, PsiMethod.class));
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();

        final JsonArray gitLab = JsonParser.parseString(export(view, ExportFormat.CODE_QUALITY, ExportContent.ALL))
                .getAsJsonArray();
        final JsonArray sonar = JsonParser.parseString(export(view, ExportFormat.SONAR, ExportContent.ALL))
                .getAsJsonObject().getAsJsonArray("issues");

        assertEquals(gitLab.toString(), 1, gitLab.size());
        final JsonObject place = gitLab.get(0).getAsJsonObject().getAsJsonObject("location");
        assertEquals("p/A.java", place.get("path").getAsString());
        assertEquals(4, place.getAsJsonObject("lines").get("begin").getAsInt());
        assertEquals(sonar.toString(), 1, sonar.size());
        assertEquals("p/A.java", sonar.get(0).getAsJsonObject().getAsJsonObject("primaryLocation").get("filePath")
                .getAsString());
    }

    // MTR-117: only the Summary leaves out what the baseline of the project accepts, as the Summary tab does
    public void testTheSummaryLeavesOutTheHotSpotsAcceptedInTheBaseline() throws IOException {
        final MetricsView view = viewWithAcceptances(false);

        // the HTML report names a method under its class
        for (ExportFormat format : resultFormats()) {
            final String text = export(view, format, ExportContent.SUMMARY);
            assertTrue(format + text, text.contains("worse()"));
            assertFalse(format + text, text.contains("bad()"));
        }
        final JsonObject summary = JsonParser.parseString(export(view, ExportFormat.JSON, ExportContent.SUMMARY))
                .getAsJsonObject().getAsJsonObject("summary");
        assertEquals(1, summary.get("acceptedCount").getAsInt());
        assertEquals(1, summary.getAsJsonArray("hotSpots").size());
    }

    // The rows shown are those of the tables, which hide what is accepted unless Show Accepted Hot Spots is on
    public void testTheRowsShownFollowTheAcceptancesAsTheTablesDo() throws IOException {
        final MetricsView view = viewWithAcceptances(true);

        assertEquals(List.of("A.worse()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.SHOWN_ROWS), "Method"));

        view.setShowAccepted(true);
        ResultsUpdates.waitForShown();
        assertEquals(List.of("A.bad()", "A.worse()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.SHOWN_ROWS), "Method"));
    }

    // MTR-120: the rows shown are those of the tab, also in the rows the filter by name of a tab leaves out
    private MetricsView viewFilteredByName(String text, boolean onlyWarnings) {
        final Metric cyclomatic = enabledCyclomatic(profile).getMetric();
        final MetricsRun run = badAndOkRun(profile.getName(), cyclomatic);
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "Order.total()", 40.0);
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "Order.id()", 2.0);
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), onlyWarnings);
        ResultsUpdates.waitForShown();
        view.getFilterField(MetricLevel.METHOD).setText(text);
        ResultsUpdates.waitForShown();
        return view;
    }

    public void testTheRowsShownFollowTheFilterByNameOfTheTabInEveryFormat() throws IOException {
        final MetricsView view = viewFilteredByName("Order", false);

        assertEquals(List.of("Order.id()", "Order.total()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.SHOWN_ROWS), "Method"));
        for (ExportFormat format : List.of(ExportFormat.CSV, ExportFormat.XML, ExportFormat.HTML)) {
            final String text = export(view, format, ExportContent.SHOWN_ROWS);
            assertTrue(format + text, text.contains("Order.total()"));
            assertTrue(format + text, text.contains("Order.id()"));
            assertFalse(format + text, text.contains("A.bad()"));
            assertFalse(format + text, text.contains("A.ok()"));
        }
    }

    public void testTheRowsShownFollowTheFilterByNameAndTheOneOfWarningsTogether() throws IOException {
        final MetricsView view = viewFilteredByName("Order", true);

        assertEquals(List.of("Order.total()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.SHOWN_ROWS), "Method"));
    }

    public void testEverythingAndTheSummaryIgnoreTheFilterByName() throws IOException {
        final MetricsView view = viewFilteredByName("Order", false);

        final String all = export(view, ExportFormat.JSON, ExportContent.ALL);
        assertEquals(List.of("A.bad()", "A.ok()", "Order.id()", "Order.total()"), jsonElements(all, "Method"));
        final String summary = export(view, ExportFormat.CSV, ExportContent.SUMMARY);
        assertTrue(summary, summary.contains("A.bad()"));
        assertTrue(summary, summary.contains("Order.total()"));
    }

    // The view may change while the export runs in the background: the request keeps what it took
    public void testTheRequestKeepsTheStateOfTheViewWhenItWasTaken() throws IOException {
        final MetricsView view = viewShowing(false);
        final ExportAction.Request request = ExportAction.Request.of(view, getProject(), ExportFormat.JSON,
                ExportContent.SHOWN_ROWS, CsvOptions.DEFAULT);

        view.setShowOnlyWarnings(true);
        ResultsUpdates.waitForShown();

        assertEquals(List.of("A.bad()", "A.ok()"), request.shownRows().get(MetricLevel.METHOD));
        final Path target = Files.createTempFile("export", ".json");
        try {
            request.writeTo(target.toString());
            assertEquals(List.of("A.bad()", "A.ok()"),
                    jsonElements(Files.readString(target, StandardCharsets.UTF_8), "Method"));
        } finally {
            Files.delete(target);
        }
    }

    private static boolean isEnabled(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event.getPresentation().isEnabled();
    }

    // MTR-120: until the first results are worked out off the EDT the tables are empty, and there is nothing to export
    public void testNothingIsExportedBeforeTheFirstResultsAreShown() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricsView view = new MetricsView(getProject());
        view.show(badAndOkRun(profile.getName(), cyclomatic.getMetric()), profile, new AnalysisScope(getProject()),
                false);

        assertNull(view.shown());
        assertFalse(isEnabled(view.exportAction()));

        ResultsUpdates.waitForShown();
        assertNotNull(view.shown());
        assertTrue(isEnabled(view.exportAction()));
    }

    // MTR-120: while the tables wait for the rows of a new run they still show those of the run before, and the export
    // writes that run, the one of the rows, with whatever content
    public void testWhileANewRunIsWorkedOutTheExportWritesTheRunShown() throws IOException {
        final MetricsView view = viewShowing(false);
        final MetricsRun before = view.getCurrentRun();
        final MetricsRun next = new MetricsRun();
        next.setProfileName(profile.getName());
        next.setProjectName("shop");
        next.setTimestamp(new TimeStamp());
        next.getResults(MetricLevel.METHOD).postValue(enabledCyclomatic(profile).getMetric(), "B.next()", 2.0);

        view.update(next);
        assertSame(next, view.getCurrentRun());

        assertSame(before, ExportAction.Request.of(view, getProject(), ExportFormat.JSON, ExportContent.SHOWN_ROWS,
                CsvOptions.DEFAULT).run());
        assertEquals(List.of("A.bad()", "A.ok()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.SHOWN_ROWS), "Method"));
        assertEquals(List.of("A.bad()", "A.ok()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.ALL), "Method"));

        ResultsUpdates.waitForShown();
        assertEquals(List.of("B.next()"),
                jsonElements(export(view, ExportFormat.JSON, ExportContent.SHOWN_ROWS), "Method"));
    }
}
