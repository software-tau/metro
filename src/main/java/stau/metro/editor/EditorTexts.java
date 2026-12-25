package stau.metro.editor;

import com.intellij.openapi.util.SystemInfo;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/// The texts of the hints and of the problems, in the language of the plugin. Values and limits are formatted as in
/// the results table; a crossing reads as in the Summary tab (`v(G) 12 > warning 10`).
final class EditorTexts {

    private EditorTexts() {
    }

    /// One metric of a hint: `v(G) 4`, or `v(G) 12 > warning 10` when the value goes beyond a threshold.
    static @NotNull @Nls String hintPart(@NotNull Metric metric, double value, @NotNull Assessment assessment) {
        final String shown = MetricValueFormat.format(metric, value);
        final Limit crossed = assessment.crossed();
        if (crossed == null) {
            return MetroBundle.message("editor.hint.value", metric.getAbbreviation(), shown);
        }
        return MetroBundle.message(assessment.severity() == Severity.ERROR ? "editor.hint.error" : "editor.hint.warning",
                metric.getAbbreviation(), shown, crossed.side().operator(),
                ThresholdTexts.formatLimit(metric, crossed.value()));
    }

    /// The text of a hint: its parts joined.
    static @NotNull @Nls String hint(@NotNull List<String> parts) {
        return String.join(separator(), parts);
    }

    /// What goes between two parts of a hint: ` · `, as in the texts of the Summary.
    static @NotNull @Nls String separator() {
        return MetroBundle.message("summary.joined", "", "");
    }

    /// One metric of the tooltip of a hint, in a line or two: its full name with the abbreviation that the hint has, its
    /// value and what its thresholds say of it, `Cyclomatic Complexity (v(G)) 12: beyond the warning threshold (> 10)`
    /// or `Cyclomatic Complexity (v(G)) 9: not beyond any threshold (warning > 10, error > 20)`; and what the metric
    /// measures, if the catalog has it.
    static @NotNull List<String> tooltipPart(@NotNull Metric metric, double value, @NotNull Assessment assessment) {
        final List<String> lines = new ArrayList<>();
        lines.add(tooltipValue(metric, value, assessment));
        final String summary = summary(metric);
        if (summary != null) {
            lines.add(summary);
        }
        return lines;
    }

    /// What the metric measures, in one sentence of plain text: the summary of its help, which is HTML, without the
    /// markup. `null` if the catalog does not have the metric.
    static @Nullable @Nls String summary(@NotNull Metric metric) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric.getId());
        final String summary = concept == null ? null : concept.summary();
        return summary == null ? null : MetricHelpRenderer.plainText(summary);
    }

    private static @Nls String tooltipValue(Metric metric, double value, Assessment assessment) {
        return MetroBundle.message("editor.hint.tooltip.value", MetricHelpRenderer.nameWithAbbreviation(metric),
                ThresholdTexts.valueSentence(metric, value, assessment));
    }

    /// The lines of the tooltip of a hint: those of each of its metrics, the profile whose thresholds it uses and, last,
    /// how to open the help of a metric ([ExplainMetricHandler]). An empty line goes after each metric.
    ///
    /// @param metrics the lines of each metric ([#tooltipPart])
    static @NotNull List<String> tooltip(@NotNull List<List<String>> metrics, @Nullable String profileName) {
        final List<String> lines = new ArrayList<>();
        for (List<String> metric : metrics) {
            lines.addAll(metric);
            lines.add("");
        }
        lines.add(profileName == null
                ? MetroBundle.message("editor.hint.tooltip.no-profile")
                : MetroBundle.message("editor.hint.tooltip.profile", profileName));
        lines.add(MetroBundle.message("editor.hint.tooltip.explain", SystemInfo.isMac ? "Cmd" : "Ctrl"));
        return lines;
    }

    /// The description of a problem: `Cyclomatic Complexity is 23: beyond the error threshold (> 20)`; for the
    /// initialization of a class (the `<init>` row of a Kotlin class), `Cyclomatic Complexity of the initialization of
    /// the class is 23: beyond the error threshold (> 20)`. A value that was accepted goes on with `; accepted` and the
    /// reason, if it has one, and one worse than accepted with `; accepted at 21`.
    ///
    /// @param acceptance the acceptance of the metric of the element, or `null`
    /// @param accepted   whether it covers the value
    static @NotNull @Nls String problem(@NotNull Metric metric, double value, @NotNull Limit crossed,
                                        @NotNull Severity severity, boolean initialization,
                                        @Nullable Acceptance acceptance, boolean accepted) {
        final boolean error = severity == Severity.ERROR;
        final String key = initialization
                ? error ? "inspection.threshold.problem.init.error" : "inspection.threshold.problem.init.warning"
                : error ? "inspection.threshold.problem.error" : "inspection.threshold.problem.warning";
        final String problem = MetroBundle.message(key,
                metric.getDisplayName(), MetricValueFormat.format(metric, value), crossed.side().operator(),
                ThresholdTexts.formatLimit(metric, crossed.value()));
        if (acceptance == null) {
            return problem;
        }
        if (!accepted) {
            return MetroBundle.message("inspection.threshold.problem.over.accepted", problem,
                    MetricValueFormat.format(metric, acceptance.value()));
        }
        return acceptance.reason() == null
                ? MetroBundle.message("inspection.threshold.problem.accepted", problem)
                : MetroBundle.message("inspection.threshold.problem.accepted.reason", problem, acceptance.reason());
    }
}
