package stau.metro.editor;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetricShortNames;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;

import java.util.List;

/// The texts of the hints and of the problems, in the language of the plugin. Values and limits are formatted as in
/// the results table.
///
/// A hint is read by who has never seen the plugin: it has the short name of each metric and not its abbreviation,
/// unless an option asks for it, and a value beyond a threshold says which one and has a mark before it, `▲` beyond a
/// warning threshold and `✖` beyond an error one, that does not depend on a color. The marks are those of the HTML
/// report. The fonts of the hints have no `✖`, and each system draws it with one of its own as a sign of the text, not as
/// a picture in color.
final class EditorTexts {

    private EditorTexts() {
    }

    /// One metric of a hint: `Cognitive 4`, or `▲ Cognitive 18 > 15` when the value goes beyond a threshold, `▲ Comment
    /// Ratio 5% < 20%` for a limit below; as the rest of the plugin says it.
    ///
    /// @param abbreviated whether the metric goes by its abbreviation: `▲ CogC 18 > 15`
    static @NotNull @Nls String hintPart(@NotNull Metric metric, double value, @NotNull Assessment assessment,
                                         boolean abbreviated) {
        final String name = abbreviated ? metric.getAbbreviation() : MetricShortNames.of(metric);
        final String shown = MetricValueFormat.formatInText(metric, value);
        final Limit crossed = assessment.crossed();
        if (crossed == null) {
            return MetroBundle.message("editor.hint.value", name, shown);
        }
        return marked(MetroBundle.message("editor.hint.beyond", name, shown, crossed.side().operator(),
                ThresholdTexts.formatLimit(metric, crossed.value())), assessment);
    }

    /// The text after the mark of the threshold that the value goes beyond, if it does.
    static @NotNull @Nls String marked(@NotNull @Nls String text, @NotNull Assessment assessment) {
        if (assessment.crossed() == null) {
            return text;
        }
        return MetroBundle.message(assessment.severity() == Severity.ERROR
                ? "editor.hint.mark.error" : "editor.hint.mark.warning", text);
    }

    /// The text of a hint: its parts joined.
    static @NotNull @Nls String hint(@NotNull List<String> parts) {
        return String.join(separator(), parts);
    }

    /// What goes between two parts of a hint: ` · `, as in the texts of the Summary.
    static @NotNull @Nls String separator() {
        return MetroBundle.message("summary.joined", "", "");
    }

    /// What the metric measures, in one sentence of plain text: the summary of its help, which is HTML, without the
    /// markup. `null` if the catalog does not have the metric.
    static @Nullable @Nls String summary(@NotNull Metric metric) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric.getId());
        final String summary = concept == null ? null : concept.summary();
        return summary == null ? null : MetricHelpRenderer.plainText(summary);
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
                metric.getDisplayName(), MetricValueFormat.formatInText(metric, value), crossed.side().operator(),
                ThresholdTexts.formatLimit(metric, crossed.value()));
        if (acceptance == null) {
            return problem;
        }
        if (!accepted) {
            return MetroBundle.message("inspection.threshold.problem.over.accepted", problem,
                    MetricValueFormat.formatInText(metric, acceptance.value()));
        }
        return acceptance.reason() == null
                ? MetroBundle.message("inspection.threshold.problem.accepted", problem)
                : MetroBundle.message("inspection.threshold.problem.accepted.reason", problem, acceptance.reason());
    }
}
