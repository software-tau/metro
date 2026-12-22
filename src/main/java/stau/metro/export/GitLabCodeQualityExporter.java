package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptances;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.thresholds.Severity;

import java.io.IOException;
import java.io.PrintWriter;

/// Writes the hot spots of a run as a report of GitLab Code Quality (the JSON file that a job declares in
/// `artifacts:reports:codequality`), which GitLab shows in the merge requests: an array with an issue for each metric of
/// each hot spot beyond a threshold, worst first ([HotSpotIssues]). An issue has the fields that GitLab documents as
/// required: a message with the value and the threshold (`description`), the stable id of the metric (`check_name`), a
/// `fingerprint`, a `severity` (`major` beyond an error threshold, `minor` beyond a warning one) and the file and the
/// first line of the element (`location`). GitLab stops reading at the first issue that does not keep to its schema.
///
/// GitLab compares the report of a merge request with that of its target branch by the fingerprint alone, and keeps one
/// of the issues of a pipeline that have the same. It is made from the metric and the element, so an issue is the same
/// when its lines move or its value changes, and from the directory of the project in the repository, when it is not the
/// root, as the projects of one repository can have elements of the same name.
///
/// The files are relative to the root of the repository ([SourceLocator#directoryInRepository]), the only place where
/// GitLab looks for them, and not to that of the project, as in the other formats of issues. Hot spots that have no file of
/// their own (packages, modules, file types, the project) are left out, and so are the values that an acceptance of the
/// project covers (the baseline, `.idea/stau-metro-baseline.xml`), as the Summary leaves them out; a value worse than the
/// one accepted is an issue. Nothing depends on the language of the IDE. The layout is described in
/// `docs/issues-export.md`.
public class GitLabCodeQualityExporter implements Exporter {

    private final MetricsRun run;
    private final MetricsProfile profile;
    private final Acceptances acceptances;
    private final SourceLocator locator;

    /// @param profile     the profile the run was calculated with: its thresholds tell the hot spots
    /// @param acceptances the acceptances of the project, whose values are left out
    /// @param locator     where the elements of the run are declared, and where their files are in the repository
    public GitLabCodeQualityExporter(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                     @NotNull Acceptances acceptances, @NotNull SourceLocator locator) {
        this.run = run;
        this.profile = profile;
        this.acceptances = acceptances;
        this.locator = locator;
    }

    @Override
    public void export(PrintWriter writer) throws IOException {
        final HotSpotIssues issues = HotSpotIssues.of(run, profile, acceptances, locator);
        final String directory = locator.directoryInRepository();
        final JsonWriter json = new JsonWriter(writer);
        json.beginArray();
        for (HotSpotIssues.Issue issue : issues.issues()) {
            final HotSpotIssues.Rule rule = issues.ruleOf(issue);
            json.beginObject();
            json.name("description").value(HotSpotIssues.message(issue, rule));
            json.name("check_name").value(rule.id());
            json.name("fingerprint").value(fingerprint(issue, directory));
            json.name("severity").value(severity(issue.severity()));
            json.name("location").beginObject();
            json.name("path").value(directory.isEmpty() ? issue.location().path()
                    : directory + "/" + issue.location().path());
            json.name("lines").beginObject(true).name("begin").value(issue.location().startLine()).endObject();
            json.endObject();
            json.endObject();
        }
        json.endArray();
        writer.flush();
        Exporter.checkWritten(writer);
    }

    // The directory goes before the identity that SARIF uses too, which begins with the id of a metric
    private static @NonNls String fingerprint(HotSpotIssues.Issue issue, String directory) {
        return HotSpotIssues.hash(directory.isEmpty() ? issue.identity() : directory + "|" + issue.identity());
    }

    private static @NonNls String severity(Severity severity) {
        return severity == Severity.ERROR ? "major" : "minor";
    }
}
