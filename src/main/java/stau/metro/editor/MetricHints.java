package stau.metro.editor;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.thresholds.Assessment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The hints of a file: one per element with a value for a metric of the enabled options, above its declaration
/// ([EditorElements#hintOffset]), with the values in the order of the options and, for a value beyond a threshold of
/// the profile, the threshold and its level. What [MetricsInlayHintsProvider] shows, apart from the platform.
final class MetricHints {

    /// The hint of an element.
    ///
    /// @param offset  where it hangs from: it goes above the line of the offset, indented as that line
    /// @param text    `v(G) 12 > warning 10 · CogC 8`
    /// @param tooltip the same with the full names of the metrics and the profile of the thresholds
    record Hint(@NotNull PsiElement element, int offset, @NotNull @Nls String text, @NotNull @Nls String tooltip) {
    }

    private MetricHints() {
    }

    /// The hints of the file for the options, with the thresholds of the profile, in the order of their offsets. When
    /// only the values beyond a threshold are shown, one that the project accepted ([EditorAcceptances]) does not count
    /// as such until it gets worse; otherwise every value is shown, accepted or not.
    static @NotNull List<Hint> collect(@NotNull PsiFile file, @NotNull Set<HintOption> options,
                                       @NotNull ProfileLimits limits) {
        final List<Metric> metrics = metricsOf(options);
        if (metrics.isEmpty()) {
            return List.of();
        }
        final boolean onlyBeyond = options.contains(HintOption.ONLY_BEYOND_THRESHOLDS);
        final EditorAcceptances acceptances = onlyBeyond ? EditorAcceptances.of(file, false) : null;
        final Map<Metric, Map<PsiElement, Double>> values = FileValues.of(file).of(metrics);
        final LanguageSupport support = LanguageSupport.forFile(file);
        final List<Hint> hints = new ArrayList<>();
        for (final PsiElement row : FileValues.rows(values)) {
            ProgressManager.checkCanceled();
            final List<String> parts = new ArrayList<>();
            final List<String> tooltip = new ArrayList<>();
            final boolean isClass = EditorElements.isClass(row, support);
            for (final Metric metric : metrics) {
                final Double value = values.get(metric).get(row);
                // The <init> row of a Kotlin class is the class itself, and its method values are those of its
                // initialization, not of the class: they are not shown on it, whatever the options. Showing them
                // on the primary constructor or the first init block is left out: a class may have neither.
                if (value == null || isClass && metric.getLevel() == MetricLevel.METHOD) {
                    continue;
                }
                final Assessment assessment = limits.assess(metric, value);
                if (acceptances != null && (assessment.crossed() == null
                        || acceptances.covers(metric, row, value, assessment.crossed()))) {
                    continue;
                }
                parts.add(EditorTexts.hintPart(metric, value, assessment));
                tooltip.add(EditorTexts.tooltipPart(metric, value, assessment));
            }
            if (!parts.isEmpty()) {
                hints.add(new Hint(row, EditorElements.hintOffset(row), EditorTexts.hint(parts),
                        EditorTexts.tooltip(tooltip, limits.profileName())));
            }
        }
        return hints;
    }

    /// The metrics of the options, in the order of the options; a metric that no provider offers is left out.
    static @NotNull List<Metric> metricsOf(@NotNull Set<HintOption> options) {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final List<Metric> metrics = new ArrayList<>();
        for (final HintOption option : HintOption.values()) {
            if (options.contains(option)) {
                for (final String id : option.metricIds()) {
                    final Metric metric = repository.getMetric(id);
                    if (metric != null) {
                        metrics.add(metric);
                    }
                }
            }
        }
        return metrics;
    }
}
