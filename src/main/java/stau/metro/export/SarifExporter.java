package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptances;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Crossing;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;
import stau.metro.thresholds.Severity;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/// Writes the hot spots of a run as a SARIF 2.1.0 log (Static Analysis Results Interchange Format, OASIS), the format
/// that GitHub code scanning and the SARIF viewers read. The log has one run whose tool is Stau Metro, with a rule for
/// each metric that has a result (its stable id, and its English name and summary), and one result for each metric of
/// each hot spot beyond a threshold, worst first ([HotSpotIssues]): its level (`warning` or `error`), a message with the
/// value and the threshold, and the file and the lines of the element.
///
/// A value that an acceptance of the project covers (the baseline, `.idea/stau-metro-baseline.xml`) is left out, as the
/// Summary leaves it out: GitHub code scanning ignores the suppressions of a result and would open an alert for it, and
/// closes as fixed the alert of a value accepted since the last upload. A value worse than the one accepted is a
/// result.
///
/// The files are relative to the root of the repository ([SourceLocator#directoryInRepository]), or to that of the
/// project if it is in none, through the base `%SRCROOT%`; the log does not say where that root is on the machine that
/// wrote it. GitHub code scanning takes a relative path from the root of the repository, whatever the base is: the
/// `checkout_path` of its upload is only for the absolute ones.
///
/// Hot spots that have no file of their own (packages, modules, file types, the project) are left out, and counted in
/// the `hotSpotsWithoutLocation` property of the run. Nothing in the log depends on the language of the IDE. The layout
/// is described in `docs/issues-export.md`.
public class SarifExporter implements Exporter {

    @NonNls
    static final String SCHEMA = "https://json.schemastore.org/sarif-2.1.0.json";
    @NonNls
    static final String VERSION = "2.1.0";
    /// The base of the paths of the files: the root of the repository, or that of a project in none.
    @NonNls
    public static final String SOURCE_ROOT = "%SRCROOT%";
    // The key of the fingerprint that identifies a result across runs: the metric and the element, not the lines
    @NonNls
    static final String FINGERPRINT = "stauMetroElement/v1";
    // The only fingerprint that GitHub code scanning matches its alerts by. Without it, the upload computes one from
    // the text where the element starts, and another one when that text changes
    @NonNls
    static final String GITHUB_FINGERPRINT = "primaryLocationLineHash";
    // The characters other than letters and digits that a path in a URI keeps as they are
    @NonNls
    private static final String URI_PUNCTUATION = "-._~!$&'()*+,;=:@/";

    private final MetricsRun run;
    private final MetricsProfile profile;
    private final Acceptances acceptances;
    private final SourceLocator locator;

    /// A log without acceptances: every value beyond a threshold is an open result.
    ///
    /// @param profile the profile the run was calculated with: its thresholds tell the hot spots
    /// @param locator where the elements of the run are declared
    public SarifExporter(@NotNull MetricsRun run, @NotNull MetricsProfile profile, @NotNull SourceLocator locator) {
        this(run, profile, Acceptances.NONE, locator);
    }

    /// @param profile     the profile the run was calculated with: its thresholds tell the hot spots
    /// @param acceptances the acceptances of the project, whose values are left out
    /// @param locator     where the elements of the run are declared
    public SarifExporter(@NotNull MetricsRun run, @NotNull MetricsProfile profile, @NotNull Acceptances acceptances,
                         @NotNull SourceLocator locator) {
        this.run = run;
        this.profile = profile;
        this.acceptances = acceptances;
        this.locator = locator;
    }

    @Override
    public void export(PrintWriter writer) throws IOException {
        final HotSpotIssues issues = HotSpotIssues.of(run, profile, acceptances, locator);
        final JsonWriter json = new JsonWriter(writer);
        json.beginObject();
        json.name("$schema").value(SCHEMA);
        json.name("version").value(VERSION);
        json.name("runs").beginArray();
        json.beginObject();
        tool(json, issues);
        json.name("originalUriBaseIds").beginObject();
        json.name(SOURCE_ROOT).beginObject();
        json.name("description").beginObject(true).name("text")
                .value("The root directory of the repository, or of the project if it is in none.").endObject();
        json.endObject();
        json.endObject();
        final String directory = locator.directoryInRepository();
        json.name("results").beginArray();
        for (HotSpotIssues.Issue issue : issues.issues()) {
            result(json, issues, issue, SourceLocator.pathInRepository(directory, issue.location()));
        }
        json.endArray();
        properties(json, issues);
        json.endObject();
        json.endArray();
        json.endObject();
        writer.flush();
        Exporter.checkWritten(writer);
    }

    private static void tool(JsonWriter json, HotSpotIssues issues) {
        json.name("tool").beginObject();
        json.name("driver").beginObject();
        json.name("name").value(HotSpotIssues.TOOL_NAME);
        json.name("version").value(PluginVersion.get());
        json.name("informationUri").value(HotSpotIssues.TOOL_URI);
        json.name("rules").beginArray();
        for (HotSpotIssues.Rule rule : issues.rules()) {
            json.beginObject();
            json.name("id").value(rule.id());
            json.name("shortDescription").beginObject(true)
                    .name("text").value(rule.name() + " (" + rule.abbreviation() + ")").endObject();
            json.name("fullDescription").beginObject(true).name("text").value(rule.description()).endObject();
            json.name("defaultConfiguration").beginObject(true).name("level").value("warning").endObject();
            json.name("properties").beginObject(true)
                    .name("metricLevel").value(rule.metric().getLevel().exportName())
                    .name("tags").beginArray().value("maintainability").value("metrics").endArray()
                    .endObject();
            json.endObject();
        }
        json.endArray();
        json.endObject();
        json.endObject();
    }

    private static void result(JsonWriter json, HotSpotIssues issues, HotSpotIssues.Issue issue, String path) {
        final HotSpotIssues.Rule rule = issues.ruleOf(issue);
        final Crossing crossing = issue.crossing();
        final SourceLocation location = issue.location();
        json.beginObject();
        json.name("ruleId").value(rule.id());
        json.name("ruleIndex").value(issues.ruleIndexOf(issue));
        json.name("level").value(level(issue.severity()));
        json.name("message").beginObject(true).name("text").value(HotSpotIssues.message(issue, rule)).endObject();
        json.name("locations").beginArray();
        json.beginObject();
        json.name("physicalLocation").beginObject();
        json.name("artifactLocation").beginObject(true)
                .name("uri").value(uri(path))
                .name("uriBaseId").value(SOURCE_ROOT)
                .endObject();
        json.name("region").beginObject(true)
                .name("startLine").value(location.startLine())
                .name("endLine").value(location.endLine())
                .endObject();
        json.endObject();
        json.name("logicalLocations").beginArray();
        json.beginObject(true)
                .name("fullyQualifiedName").value(issue.element())
                .name("kind").value(issue.level() == MetricLevel.METHOD ? "function" : "type")
                .endObject();
        json.endArray();
        json.endObject();
        json.endArray();
        final String identity = issue.identity();
        json.name("partialFingerprints").beginObject(true)
                .name(GITHUB_FINGERPRINT).value(lineHash(identity))
                .name(FINGERPRINT).value(identity)
                .endObject();
        json.name("properties").beginObject(true);
        if (Double.isFinite(crossing.value())) {
            json.name("value").number(ExportNumbers.value(crossing.metric(), crossing.value()));
        } else {
            json.name("value").nullValue();
            json.name("nonFinite").value(Double.toString(crossing.value()));
        }
        json.name("threshold").number(ExportNumbers.decimal(crossing.limit().value()));
        json.name("side").value(crossing.limit().side().name().toLowerCase(Locale.ROOT));
        json.name("metricLevel").value(issue.level().exportName());
        json.endObject();
        json.endObject();
    }

    /// A hash of what identifies a result, in the form of the ones that the upload to GitHub computes: 16 hexadecimal
    /// digits, `:` and which of the results with that hash it is, always the first, as no two have the same identity.
    static @NonNls @NotNull String lineHash(@NotNull String identity) {
        return HotSpotIssues.hash(identity).substring(0, 16) + ":1";
    }

    private void properties(JsonWriter json, HotSpotIssues issues) {
        json.name("properties").beginObject();
        json.name("project").value(run.getProjectName());
        json.name("scope").value(run.getScopeName());
        json.name("profile").value(run.getProfileName() != null ? run.getProfileName() : profile.getName());
        json.name("hotSpotsWithoutLocation").value(issues.unlocated());
        json.endObject();
    }

    private static @NonNls String level(Severity severity) {
        return severity == Severity.ERROR ? "error" : "warning";
    }

    /// The path as a relative URI reference: each character other than the unreserved ones, the sub-delimiters, `:`,
    /// `@` and `/` is percent-encoded in UTF-8, and a first segment with a `:` gets a `./` before it, so that it is
    /// not taken for a scheme.
    static @NonNls @NotNull String uri(@NotNull String path) {
        final StringBuilder uri = new StringBuilder(path.length() + 8);
        final int slash = path.indexOf('/');
        if (path.substring(0, slash < 0 ? path.length() : slash).indexOf(':') >= 0) {
            uri.append("./");
        }
        for (byte b : path.getBytes(StandardCharsets.UTF_8)) {
            final int c = b & 0xFF;
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || URI_PUNCTUATION.indexOf(c) >= 0) {
                uri.append((char) c);
            } else {
                uri.append('%').append(String.format(Locale.ROOT, "%02X", c));
            }
        }
        return uri.toString();
    }
}
