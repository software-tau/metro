package stau.metro.editor;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.thresholds.Limit;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The hints of a file: one per element with a value for a metric of the enabled options, above its declaration
/// ([EditorElements#hintOffset]), with the values in the order of the options and, for a value beyond a threshold of
/// the profile, the threshold and its level. What [MetricsInlayHintsProvider] shows, apart from the platform.
///
/// A value that the inspection reports is shown with its option off too: the name of the element is underlined for it,
/// and a hint that does not say it would seem wrong.
final class MetricHints {

    /// The hint of an element.
    ///
    /// @param offset  where it hangs from: it goes above the line of the offset, indented as that line
    /// @param values  the metrics that it shows, in the order of the options
    /// @param tooltip the HTML of the tooltip ([HintTooltip])
    record Hint(@NotNull PsiElement element, int offset, @NotNull List<Value> values, @NotNull @Nls String tooltip) {

        /// The hint as it is read: `▲ Cyclomatic 12 > 10 · Cognitive 8`
        @NotNull @Nls String text() {
            return EditorTexts.hint(values.stream().map(Value::text).toList());
        }
    }

    /// The value of a metric in a hint.
    ///
    /// @param text `▲ Cyclomatic 12 > 10`
    record Value(@NotNull Metric metric, @NotNull @Nls String text) {
    }

    private final Set<HintOption> options;
    private final ProfileLimits limits;
    private final @Nullable LanguageSupport support;
    private final EditorAcceptances acceptances;
    // the metrics whose option is on
    private final Set<Metric> chosen;
    private final Map<Metric, Map<PsiElement, Double>> values;

    private MetricHints(PsiFile file, Set<HintOption> options, ProfileLimits limits, List<Metric> chosen) {
        this.options = options;
        this.limits = limits;
        this.chosen = Set.copyOf(chosen);
        support = LanguageSupport.forFile(file);
        acceptances = EditorAcceptances.of(file, false);
        final List<Metric> metrics = new ArrayList<>(metricsOf(EnumSet.allOf(HintOption.class)));
        metrics.removeIf(metric -> !chosen.contains(metric) && !isAdded(metric));
        values = FileValues.of(file).of(metrics);
    }

    /// The hints of the file for the options, with the thresholds of the profile, in the order of their offsets. When
    /// only the values beyond a threshold are shown, one that the project accepted ([EditorAcceptances]) does not count
    /// as such until it gets worse; otherwise every value is shown, accepted or not, except those of an element whose
    /// values are all far from their thresholds, if the options skip it.
    ///
    /// The metrics whose option is off are those of methods if some metric of methods is on, and those of classes
    /// likewise: who has switched all of them off wants no hint there.
    static @NotNull List<Hint> collect(@NotNull PsiFile file, @NotNull Set<HintOption> options,
                                       @NotNull ProfileLimits limits) {
        final List<Metric> chosen = metricsOf(options);
        return chosen.isEmpty() ? List.of() : new MetricHints(file, options, limits, chosen).collect();
    }

    private boolean isAdded(Metric metric) {
        return !limits.limits(metric).isEmpty()
                && chosen.stream().anyMatch(each -> isOfMethods(each) == isOfMethods(metric));
    }

    private static boolean isOfMethods(Metric metric) {
        return metric.getLevel() == MetricLevel.METHOD;
    }

    private List<Hint> collect() {
        final List<Hint> hints = new ArrayList<>();
        for (final PsiElement row : FileValues.rows(values)) {
            ProgressManager.checkCanceled();
            final List<HintTooltip.Part> parts = partsOf(row);
            if (!parts.isEmpty() && !isSkipped(parts)) {
                hints.add(new Hint(row, EditorElements.hintOffset(row), parts.stream().map(this::valueOf).toList(),
                        HintTooltip.html(parts, limits.profileName())));
            }
        }
        return hints;
    }

    // In the order of the options. The <init> row of a Kotlin class is the class itself, and its method values are those
    // of its initialization, not of the class: they are not shown on it, whatever the options. Showing them on the
    // primary constructor or the first init block is left out: a class may have neither.
    private List<HintTooltip.Part> partsOf(PsiElement row) {
        final boolean isClass = EditorElements.isClass(row, support);
        final List<HintTooltip.Part> parts = new ArrayList<>();
        for (final Metric metric : values.keySet()) {
            final Double value = values.get(metric).get(row);
            if (value == null || isClass && isOfMethods(metric)) {
                continue;
            }
            final HintTooltip.Part part = new HintTooltip.Part(metric, value, limits.assess(metric, value));
            final boolean always = chosen.contains(metric) && !options.contains(HintOption.ONLY_BEYOND_THRESHOLDS);
            if (always || isReported(row, part)) {
                parts.add(part);
            }
        }
        return parts;
    }

    // Beyond a threshold and not accepted
    private boolean isReported(PsiElement row, HintTooltip.Part part) {
        final Limit crossed = part.assessment().crossed();
        return crossed != null && !acceptances.covers(part.metric(), row, part.value(), crossed);
    }

    private boolean isSkipped(List<HintTooltip.Part> parts) {
        return options.contains(HintOption.SKIP_FAR_FROM_THRESHOLDS)
                && parts.stream().allMatch(part -> limits.isFar(part.metric(), part.value()));
    }

    private Value valueOf(HintTooltip.Part part) {
        return new Value(part.metric(), EditorTexts.hintPart(part.metric(), part.value(), part.assessment(),
                options.contains(HintOption.ABBREVIATIONS)));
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
