package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.hotspots.SmellTexts;
import stau.metro.run.MeasurementTexts;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;
import stau.metro.run.UnmeasuredLanguages;
import stau.metro.thresholds.Severity;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/// The summary of a run of the CI command in GitHub Flavored Markdown, for the summary of a GitHub Actions job
/// (`$GITHUB_STEP_SUMMARY`) or a comment on a pull request: what was measured, the global line of the Summary, the
/// metrics that failed or are partial, and the values that fail, worst first, the same ones the command lists on its
/// standard output, as a table with the metric, the element, the file and line of the element (relative to the project
/// directory, as in the SARIF log), the value and the threshold. With a snapshot to compare with they are split into
/// those of elements the snapshot did not measure (new) and those that went beyond a higher threshold than they were in
/// it (worsened); with a snapshot of the files changed since a reference, those of the files it did not measure, which
/// were judged by the thresholds alone, are listed apart. The values that an acceptance of the project covers are
/// counted, not listed.
///
/// When the run has design smells ([DesignSmell]) it says how many hot spots have each one, and the tables name those
/// of the elements they list. They make no value fail.
///
/// The texts are in English whatever the language of the plugin and the numbers do not depend on the locale, as in the
/// SARIF log ([HotSpotIssues]). The scope and the profile are named as the caller gives them ([Origin]), in English:
/// the names that the run keeps follow the language of the plugin. Nothing depends on the time of the run, so the same
/// code measured twice gives the same file. Every name is escaped ([MarkdownTable]), so that `Map<K, V>` or `a|b`
/// shows as it is, and an `@` or a `#` in it is kept from mentioning someone or referring to an issue when the file is
/// posted on GitHub.
///
/// With a base for the links ([FileLinks]) the file and line of each value are a link to that line of the file in the
/// commit measured, whose address does not depend on the project directory but on the root of the repository.
///
/// A run of the files changed since a reference (`--changed-since`) says so and how many files it measured; one that
/// measured none says only that.
///
/// With `--update-baseline` ([BaselineUpdate]) it says whether `.idea/stau-metro-baseline.xml` was updated from the run;
/// when it was not, no value is listed, as the values are not judged then.
public final class MarkdownSummaryExporter implements Exporter {

    @NonNls
    private static final String SEPARATOR = " · ";
    @NonNls
    private static final String INCOMPLETE_FAILS = "a metric failed or is partial, and --fail-on-incomplete was given "
            + "(exit code 4).";
    @NonNls
    private static final String OTHER_VALUES = "This run uses another version, so some values can differ although the "
            + "code has not changed.";
    @NonNls
    private static final String BASELINE_FILE = ".idea/stau-metro-baseline.xml";
    // An @ before a user name, or a # before a number, as GitHub links them in the text of a comment, whatever escapes
    // them: a word joiner (U+2060), which shows nothing, goes between them
    private static final Pattern GITHUB_REFERENCE = Pattern.compile("([@#])(?=[\\p{Alnum}])");

    /// A value that fails the run, as the quality gate of the command judges it.
    public interface FailingValue {

        @NotNull MetricLevel level();

        /// The key of the element in the run.
        @NotNull String element();

        /// The value and the threshold it is beyond.
        @NotNull Crossing crossing();

        /// How the value of the element compared with the thresholds in the baseline: [Severity#NONE] when the
        /// baseline has no value for it, or when there is no baseline.
        @NotNull Severity baseline();

        /// Whether the value was judged against the baseline: `false` without one, and for an element of a file that a
        /// baseline of changed files did not measure, which was judged by the thresholds alone.
        boolean compared();
    }

    /// What was measured, as the summary names it, in English.
    ///
    /// @param scope        the scope, as the command line gives it (`project`, `module:core`)
    /// @param changedSince the reference of a run of the files changed since it, or `null` for a run of the whole scope
    /// @param profile      the English name of an included profile, or the name of any other as it was written
    public record Origin(@NotNull String scope, @Nullable String changedSince, @NotNull String profile) {
    }

    /// What the quality gate of the command made of the run.
    ///
    /// @param failures         the values that fail, worst first
    /// @param maxListed        how many of them are listed at most, the first ones; the rest are counted
    /// @param accepted         the values that would fail and do not because an acceptance covers them
    /// @param notCompared      the metrics with thresholds that the baseline has no value of, which were not judged
    /// @param failOnWarnings   whether a value beyond a warning threshold fails, not only one beyond an error threshold
    /// @param failOnIncomplete whether a run where a metric failed or is partial fails
    /// @param baselineUpdate   what `--update-baseline` did with the baseline of the project
    /// @param otherVersion     the version of the plugin that last updated the baseline of the project, when it is
    ///                         another one and some value fails, or `null`
    public record Gate(@NotNull List<? extends FailingValue> failures, int maxListed, int accepted,
                       @NotNull Collection<Metric> notCompared, boolean failOnWarnings, boolean failOnIncomplete,
                       @NotNull BaselineUpdate baselineUpdate, @Nullable OtherVersion otherVersion) {

        public Gate {
            failures = List.copyOf(failures);
            notCompared = List.copyOf(notCompared);
        }

        /// A gate of a run without `--update-baseline`.
        public Gate(@NotNull List<? extends FailingValue> failures, int maxListed, int accepted,
                    @NotNull Collection<Metric> notCompared, boolean failOnWarnings, boolean failOnIncomplete) {
            this(failures, maxListed, accepted, notCompared, failOnWarnings, failOnIncomplete,
                    BaselineUpdate.NOT_ASKED, null);
        }
    }

    /// Another version of the plugin than the one that is running.
    ///
    /// @param version the version, or `null` for one from before the file had it
    public record OtherVersion(@Nullable String version) {

        private @NonNls String text() {
            return version == null ? "an earlier version of Stau Metro"
                    : "Stau Metro " + MarkdownSummaryExporter.text(version);
        }
    }

    /// What `--update-baseline` did with the accepted hot spots of the project.
    public enum BaselineUpdate {
        /// Not given: the values are judged.
        NOT_ASKED,
        /// Every value beyond a threshold was accepted in the file, which the summary follows.
        UPDATED,
        /// The file was left as it was, as a metric failed or is partial and `--fail-on-incomplete` was given; the
        /// values are not judged.
        NOT_UPDATED
    }

    private final MetricsRun run;
    private final @Nullable MetricsRun baseline;
    private final Origin origin;
    private final @Nullable String changedSince;
    private final HotSpotReport report;
    private final Gate gate;
    private final SourceLocator locator;
    private final @Nullable FileLinks links;
    // The English names of the design smells of each hot spot that has some
    private final Map<ElementKey, String> smells;

    private record ElementKey(MetricLevel level, String element) {
    }

    /// @param baseline the snapshot the run was compared with, or `null`
    /// @param report   the hot spots of the run, compared with the baseline: its global line is written
    /// @param locator  where the elements of the run are declared, relative to the project directory
    /// @param links where the files are in an online repository, to link each file and line of the table to it, or
    ///              `null` to write them as plain text
    public MarkdownSummaryExporter(@NotNull MetricsRun run, @Nullable MetricsRun baseline, @NotNull Origin origin,
                                   @NotNull HotSpotReport report, @NotNull Gate gate, @NotNull SourceLocator locator,
                                   @Nullable FileLinks links) {
        this.links = links;
        this.run = run;
        this.baseline = baseline;
        this.origin = origin;
        changedSince = origin.changedSince();
        this.report = report;
        this.gate = gate;
        this.locator = locator;
        smells = report.hotSpots().stream().filter(hotSpot -> !hotSpot.smells().isEmpty())
                .collect(Collectors.toMap(hotSpot -> new ElementKey(hotSpot.level(), hotSpot.element()),
                        hotSpot -> hotSpot.smells().stream().map(smell -> SmellTexts.englishName(smell.smell()))
                                .collect(Collectors.joining(", "))));
    }

    @Override
    public void export(PrintWriter writer) throws IOException {
        Exporter.line(writer, "## Stau Metro " + MarkdownTable.escape(PluginVersion.get()));
        Exporter.line(writer, "");
        Exporter.line(writer, "**Project:** " + text(Objects.toString(run.getProjectName(), "?")) + SEPARATOR
                + "**Scope:** " + text(origin.scope()) + SEPARATOR + "**Profile:** " + text(origin.profile()));
        final boolean nothingMeasured = changedSince != null && run.getSourceFiles() == 0;
        if (changedSince != null) {
            paragraph(writer, nothingMeasured ? nothingChanged(changedSince) : partial(changedSince));
        }
        if (run.getExcludedFiles() > 0) {
            paragraph(writer, "Java and Kotlin files not measured because the project excludes them from the metrics: "
                    + run.getExcludedFiles());
        }
        if (!nothingMeasured) {
            paragraph(writer, MarkdownTable.paragraph(globalLine()));
            final Map<DesignSmell, Integer> counts = SmellTexts.count(report.hotSpots());
            if (!counts.isEmpty()) {
                paragraph(writer, MarkdownTable.paragraph("Design smells: " + counts.entrySet().stream()
                        .map(entry -> SmellTexts.englishName(entry.getKey()) + " " + entry.getValue())
                        .collect(Collectors.joining(SEPARATOR))));
            }
        }
        final List<String> incomplete = incompleteMetrics();
        if (!incomplete.isEmpty()) {
            Exporter.line(writer, "");
            for (String line : incomplete) {
                Exporter.line(writer, "- " + text(line));
            }
        }
        if (nothingMeasured) {
            if (failsIncomplete()) {
                paragraph(writer, "**The run fails: " + INCOMPLETE_FAILS + "**");
            }
        } else if (gate.baselineUpdate() == BaselineUpdate.NOT_UPDATED) {
            paragraph(writer, "**" + MarkdownTable.escape(BASELINE_FILE) + " was not updated: " + INCOMPLETE_FAILS
                    + "**");
        } else {
            if (gate.baselineUpdate() == BaselineUpdate.UPDATED) {
                paragraph(writer, MarkdownTable.escape(BASELINE_FILE) + " was updated from this run "
                        + "(--update-baseline): every value beyond a threshold is accepted.");
            }
            final String measurement = baseline == null ? null : MeasurementTexts.englishOfSnapshot(run, baseline);
            if (measurement != null) {
                paragraph(writer, text(measurement));
            }
            failures(writer);
            if (gate.otherVersion() != null) {
                paragraph(writer, MarkdownTable.escape(BASELINE_FILE) + " was last updated with "
                        + gate.otherVersion().text() + ". " + OTHER_VALUES);
            }
            if (gate.accepted() > 0) {
                paragraph(writer, "Values beyond a threshold that do not fail because "
                        + MarkdownTable.escape(BASELINE_FILE) + " accepts them, not listed: " + gate.accepted());
            }
            if (!gate.notCompared().isEmpty()) {
                paragraph(writer, "Metrics with thresholds that the snapshot has no values of, so they were not "
                        + "compared: " + text(names(gate.notCompared())));
            }
        }
        writer.flush();
        Exporter.checkWritten(writer);
    }

    // A paragraph after a blank line
    private static void paragraph(PrintWriter writer, String markdown) {
        Exporter.line(writer, "");
        Exporter.line(writer, markdown);
    }

    /// @return the text, escaped, with nothing in it that GitHub would take for a mention or a reference to an issue
    static @NotNull String text(@NotNull String text) {
        return MarkdownTable.escape(unlinked(text));
    }

    // Before it is escaped, as MarkdownTable.of escapes its cells
    private static String unlinked(String text) {
        return GITHUB_REFERENCE.matcher(text).replaceAll("$1\u2060");
    }

    // Whether the run fails with --fail-on-incomplete when no value fails: a metric of the run failed or is partial
    private boolean failsIncomplete() {
        return gate.failOnIncomplete() && (!run.getFailedMetrics().isEmpty() || !run.getPartialMetrics().isEmpty());
    }

    private String nothingChanged(String reference) {
        return UnmeasuredLanguages.mayLackKotlin(run)
                ? "No Java file to measure has changed since " + text(reference) + ", and the Kotlin files that "
                + "changed are not measured while the Kotlin plugin is disabled."
                : "No Java or Kotlin file to measure has changed since " + text(reference) + ".";
    }

    private String partial(String reference) {
        final int files = run.getSourceFiles();
        final String measured = files < 0 ? "" : ": " + files + (files == 1 ? " file" : " files");
        return "Only the files changed since " + text(reference) + ", and those not committed, were "
                + "measured" + measured + ". Only methods, classes and interfaces are judged: the values of packages, "
                + "modules, file types and the project cover only those files.";
    }

    /// The global line of the Summary, in English: the line the command prints on its standard output.
    @NonNls
    @NotNull String globalLine() {
        if (report.hasThresholds() && !report.hotSpots().isEmpty()) {
            final String line = "Hot spots: " + report.hotSpots().size() + " of "
                    + report.elementCount() + " elements" + SEPARATOR + "errors: " + report.errorCount();
            return withAccepted(withResolved(line, report.hasSnapshot()));
        }
        if (report.hasThresholds()) {
            final String line = (report.hidesAccepted() ? "No hot spots besides the accepted ones"
                    : "No value is beyond a threshold") + SEPARATOR + "elements: " + report.elementCount();
            return withAccepted(withResolved(line, report.hasSnapshot() && report.resolvedCount() > 0));
        }
        if (!report.profileHasThresholds()) {
            return "The metrics of this profile have no thresholds, so there are no hot spots";
        }
        return (report.needsRecalculation() ? "The metrics with thresholds were not calculated in this run"
                : "None of the metrics with thresholds got values in the measured scope")
                + SEPARATOR + "elements: " + report.elementCount();
    }

    private String withResolved(String line, boolean show) {
        return show ? line + SEPARATOR + "no longer hot spots: " + report.resolvedCount() : line;
    }

    private String withAccepted(String line) {
        if (report.acceptedCount() == 0) {
            return line;
        }
        return line + SEPARATOR + (report.acceptedShown() ? "accepted: " : "accepted, hidden: ")
                + report.acceptedCount();
    }

    /// The metrics that failed or are partial in the run and in the baseline, as the Summary lists them, in English.
    private List<String> incompleteMetrics() {
        final List<String> lines = new ArrayList<>(4);
        addNames(lines, "Metrics that failed in this run, without values: ", run.getFailedMetrics());
        addNames(lines, "Metrics that failed on some files in this run, with values that may be partial: ",
                run.getPartialMetrics());
        if (baseline != null) {
            addNames(lines, "Metrics that failed in the snapshot, without values in it: ",
                    baseline.getFailedMetrics());
            addNames(lines, "Metrics that failed on some files in the snapshot, with values that may be partial in "
                    + "it: ", baseline.getPartialMetrics());
        }
        return lines;
    }

    private static void addNames(List<String> lines, @NonNls String text, Collection<Metric> metrics) {
        if (!metrics.isEmpty()) {
            lines.add(text + names(metrics));
        }
    }

    // The English names, sorted
    private static String names(Collection<Metric> metrics) {
        return metrics.stream().map(HotSpotIssues::englishName).sorted().collect(Collectors.joining(", "));
    }

    // The first values that fail, as the command lists them, under the heading the command gives them
    private void failures(PrintWriter writer) {
        final List<? extends FailingValue> failures = gate.failures();
        if (failures.isEmpty()) {
            paragraph(writer, failsIncomplete() ? "**No value fails, but the run does: " + INCOMPLETE_FAILS + "**"
                    : "**No value fails.**");
            return;
        }
        final List<? extends FailingValue> listed = failures.subList(0, Math.min(failures.size(), gate.maxListed()));
        final int count = failures.size();
        if (baseline == null) {
            paragraph(writer, "### " + (gate.failOnWarnings() ? "Values beyond a warning or an error threshold: "
                    : "Values beyond an error threshold: ") + count);
            table(writer, listed, count, false);
            return;
        }
        final int compared = (int) failures.stream().filter(FailingValue::compared).count();
        if (compared > 0) {
            paragraph(writer, "### Values beyond a threshold they were not beyond in the snapshot: " + compared);
            final Predicate<FailingValue> isNew = failure -> failure.compared() && failure.baseline() == Severity.NONE;
            section(writer, "#### New: ", failures, listed, isNew, false);
            section(writer, "#### Worsened: ", failures, listed,
                    failure -> failure.compared() && failure.baseline() != Severity.NONE, true);
        }
        // Those of the files a baseline of changed files did not measure, judged as without a baseline
        final Predicate<FailingValue> notCompared = failure -> !failure.compared();
        section(writer, "### " + (gate.failOnWarnings()
                        ? "Values beyond a warning or an error threshold in files the snapshot did not measure: "
                        : "Values beyond an error threshold in files the snapshot did not measure: "),
                failures, listed, notCompared, false);
    }

    private void section(PrintWriter writer, @NonNls String heading, List<? extends FailingValue> failures,
                         List<? extends FailingValue> listed, Predicate<FailingValue> kind, boolean withBaseline) {
        final int count = (int) failures.stream().filter(kind).count();
        if (count == 0) {
            return;
        }
        paragraph(writer, heading + count);
        table(writer, listed.stream().filter(kind).toList(), count, withBaseline);
    }

    // The rows listed and, if there are more, how many
    private void table(PrintWriter writer, List<? extends FailingValue> listed, int count, boolean withBaseline) {
        if (!listed.isEmpty()) {
            final List<String> header = new ArrayList<>(List.of("Severity", "Metric", "Level", "Element", "File",
                    "Value", "Threshold"));
            if (withBaseline) {
                header.add("In the snapshot");
            }
            final boolean withSmells = listed.stream().anyMatch(failure -> !smellsOf(failure).isEmpty());
            if (withSmells) {
                header.add("Smells");
            }
            final boolean[] alignedRight = new boolean[header.size()];
            alignedRight[5] = true;
            alignedRight[6] = true;
            final List<String[]> rows = listed.stream().map(failure -> row(failure, withBaseline, withSmells))
                    .toList();
            Exporter.line(writer, "");
            final boolean[] markdown = new boolean[header.size()];
            markdown[4] = links != null;
            writer.append(MarkdownTable.of(header.toArray(String[]::new), alignedRight, markdown, rows));
        }
        if (count > listed.size()) {
            paragraph(writer, "… and " + (count - listed.size()) + " more");
        }
    }

    // The English names of the design smells of the element; empty when it has none
    private String smellsOf(FailingValue failure) {
        return smells.getOrDefault(new ElementKey(failure.level(), failure.element()), "");
    }

    private String[] row(FailingValue failure, boolean withBaseline, boolean withSmells) {
        final Crossing crossing = failure.crossing();
        final SourceLocation location = locator.locate(failure.level(), failure.element());
        final List<String> cells = new ArrayList<>(List.of(
                severity(crossing.severity()),
                unlinked(HotSpotIssues.englishName(crossing.metric()) + " ("
                        + HotSpotIssues.englishAbbreviation(crossing.metric()) + ")"),
                level(failure.level()),
                unlinked(failure.element()),
                fileCell(location),
                HotSpotIssues.value(crossing),
                crossing.limit().side().operator() + " " + HotSpotIssues.limit(crossing)));
        if (withBaseline) {
            cells.add(severity(failure.baseline()));
        }
        if (withSmells) {
            cells.add(smellsOf(failure));
        }
        return cells.toArray(String[]::new);
    }

    // The file and line as plain text or, with links, as a link to that line in the commit
    private String fileCell(@Nullable SourceLocation location) {
        if (location == null) {
            return "";
        }
        final String text = unlinked(location.path() + ":" + location.startLine());
        return links == null ? text : "[" + MarkdownTable.escape(text) + "](" + links.url(location) + ")";
    }

    // "⛔ error", "⚠️ warning"; for the snapshot also "within the thresholds" and "not measured"
    private static @NonNls String severity(Severity severity) {
        return switch (severity) {
            case ERROR -> MarkdownTable.ERROR_MARK + " error";
            case WARNING -> MarkdownTable.WARNING_MARK + " warning";
            case OK -> "within the thresholds";
            case NONE -> "not measured";
        };
    }

    private static @NonNls String level(MetricLevel level) {
        return switch (level) {
            case METHOD -> "method";
            case CLASS -> "class";
            case INTERFACE -> "interface";
            case PACKAGE -> "package";
            case MODULE -> "module";
            case FILE_TYPE -> "file type";
            case PROJECT -> "project";
        };
    }
}
