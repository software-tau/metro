package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptances;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.thresholds.Severity;

import java.io.IOException;
import java.io.PrintWriter;

/// Writes the hot spots of a run in the generic format of external issues of SonarQube (the JSON file that
/// `sonar.externalIssuesReportPaths` imports), in its layout of SonarQube 10.3 and later: `rules`, one for each metric
/// that has an issue (its stable id, and its English name and summary), and `issues`, one for each metric of each hot
/// spot beyond a threshold, worst first ([HotSpotIssues]), with a message with the value and the threshold and the file
/// and the lines of the element.
///
/// The format puts the severity in the rule, not in the issue: the rule of a metric is a maintainability issue of high
/// severity (`CRITICAL`, for the older modes) when one of its issues is beyond an error threshold, and of medium
/// severity (`MAJOR`) otherwise; the message of each issue says which threshold it crosses. Every rule has the
/// attribute `FOCUSED` of the Clean Code taxonomy, which SonarQube 10.3 to 10.7 require. The files are relative to
/// the root of the project, which is where `sonar.projectBaseDir` should point. Hot spots that have no file of their
/// own (packages, modules, file types, the project) are left out, and so are the values that an acceptance of the
/// project covers (the baseline, `.idea/stau-metro-baseline.xml`), as the Summary leaves them out; a value worse than
/// the one accepted is an issue. The layout is described in `docs/issues-export.md`.
public class SonarIssuesExporter implements Exporter {

    /// The engine of the rules and issues, as SonarQube shows it.
    @NonNls
    public static final String ENGINE_ID = "stau-metro";

    // What code beyond a threshold is not, in the Clean Code taxonomy: it does too much in one place, which is what
    // size, complexity and coupling measure. SonarQube 10.3 to 10.7 stop the analysis at a rule without the attribute
    // or with one that they do not know; it is optional in later versions
    @NonNls
    private static final String CLEAN_CODE_ATTRIBUTE = "FOCUSED";

    private final MetricsRun run;
    private final MetricsProfile profile;
    private final Acceptances acceptances;
    private final SourceLocator locator;

    /// Issues without acceptances: every value beyond a threshold is an issue.
    ///
    /// @param profile the profile the run was calculated with: its thresholds tell the hot spots
    /// @param locator where the elements of the run are declared
    public SonarIssuesExporter(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                               @NotNull SourceLocator locator) {
        this(run, profile, Acceptances.NONE, locator);
    }

    /// @param profile     the profile the run was calculated with: its thresholds tell the hot spots
    /// @param acceptances the acceptances of the project, whose values are left out
    /// @param locator     where the elements of the run are declared
    public SonarIssuesExporter(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                               @NotNull Acceptances acceptances, @NotNull SourceLocator locator) {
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
        json.name("rules").beginArray();
        for (HotSpotIssues.Rule rule : issues.rules()) {
            final boolean error = rule.worst() == Severity.ERROR;
            json.beginObject();
            json.name("id").value(rule.id());
            json.name("name").value(rule.name() + " (" + rule.abbreviation() + ")");
            json.name("description").value(rule.description());
            json.name("engineId").value(ENGINE_ID);
            json.name("cleanCodeAttribute").value(CLEAN_CODE_ATTRIBUTE);
            json.name("type").value("CODE_SMELL");
            json.name("severity").value(error ? "CRITICAL" : "MAJOR");
            json.name("impacts").beginArray();
            json.beginObject(true)
                    .name("softwareQuality").value("MAINTAINABILITY")
                    .name("severity").value(error ? "HIGH" : "MEDIUM")
                    .endObject();
            json.endArray();
            json.endObject();
        }
        json.endArray();
        json.name("issues").beginArray();
        for (HotSpotIssues.Issue issue : issues.issues()) {
            final SourceLocation location = issue.location();
            json.beginObject();
            json.name("ruleId").value(issue.metric().getId());
            json.name("primaryLocation").beginObject();
            json.name("message").value(HotSpotIssues.message(issue, issues.ruleOf(issue)));
            json.name("filePath").value(location.path());
            json.name("textRange").beginObject(true)
                    .name("startLine").value(location.startLine())
                    .name("endLine").value(location.endLine())
                    .endObject();
            json.endObject();
            json.endObject();
        }
        json.endArray();
        json.endObject();
        writer.flush();
        Exporter.checkWritten(writer);
    }
}
