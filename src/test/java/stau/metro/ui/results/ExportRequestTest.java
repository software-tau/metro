package stau.metro.ui.results;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.analysis.AnalysisScope;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.export.CsvOptions;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/// What the export writes of the results a view shows, with the filter of the tables on and off, for every format.
public class ExportRequestTest extends MetricsViewTestCase {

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

    // The formats of the results; SARIF and SonarQube write the hot spots of the code, which this run has none of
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

    // The view may change while the export runs in the background: the request keeps what it took
    public void testTheRequestKeepsTheStateOfTheViewWhenItWasTaken() throws IOException {
        final MetricsView view = viewShowing(false);
        final ExportAction.Request request = ExportAction.Request.of(view, getProject(), ExportFormat.JSON,
                ExportContent.SHOWN_ROWS, CsvOptions.DEFAULT);

        view.setShowOnlyWarnings(true);
        ResultsUpdates.waitForShown();

        assertFalse(request.onlyWarnings());
        final Path target = Files.createTempFile("export", ".json");
        try {
            request.writeTo(target.toString());
            assertEquals(List.of("A.bad()", "A.ok()"),
                    jsonElements(Files.readString(target, StandardCharsets.UTF_8), "Method"));
        } finally {
            Files.delete(target);
        }
    }
}
